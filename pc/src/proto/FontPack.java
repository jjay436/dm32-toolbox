package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenDMR 的「界面语言 + 字库」文件（docs/i18n.md 第 2、4 节）。
 *
 * 外部 Flash 布局（0x280000–0x68C000）：
 *   0x280000 + n×0x4000  语言槽，8 个，每个 16 KB，自带头 "DM32LANG"
 *   0x2A0000             字库目录（一个扇区）："DM32FDIR"、个数、16 条 {名字, 地址, 长度, CRC-32}
 *   0x2A1000 起          字库本体（cjk.bin 3.95 MB）
 * 写字库用 'X' 命令，扇区号最高位置 1（0x800000）表示「外部 Flash 原始地址」，固件只收 0x280000–0x68C000。
 */
public final class FontPack {
    public static final int SLOT_BASE = 0x280000, SLOT_SIZE = 0x4000, SLOT_COUNT = 8;
    public static final int DIR_ADDR = 0x2A0000, FONT_ADDR = 0x2A1000, FONT_END = 0x68C000;
    public static final String LANG_REPO = "https://raw.githubusercontent.com/va3bpf/opendmr-languages/main/languages/";
    public static final String LANG_JSON = LANG_REPO + "zh.json";
    public static final String LANG_BIN = LANG_REPO + "cjk.bin";

    /** 同一个文件的三条线路：国内直连 raw.githubusercontent 常年超时，后面两条是镜像。 */
    public static final String[] MIRRORS = {
            "https://raw.githubusercontent.com/va3bpf/opendmr-languages/main/languages/",
            "https://cdn.jsdelivr.net/gh/va3bpf/opendmr-languages@main/languages/",
            "https://ghproxy.net/https://raw.githubusercontent.com/va3bpf/opendmr-languages/main/languages/"
    };

    /** 一个文件的三条候选地址，按顺序试。 */
    public static String[] urlsFor(String file) {
        String[] out = new String[MIRRORS.length];
        for (int i = 0; i < MIRRORS.length; i++) out[i] = MIRRORS[i] + file;
        return out;
    }

    private FontPack() { }

    public static int slotAddr(int i) { return SLOT_BASE + i * SLOT_SIZE; }

    // ---------------------------------------------------------------- 字库文件

    public static final class Fnt {
        public String name = "";
        public long len;
        public int crc;
        public byte[] raw;

        public String mb() { return String.format(java.util.Locale.US, "%.2f MB", raw == null ? 0 : raw.length / 1048576.0); }
    }

    /** 校验 cjk.bin 这类字库文件：头、长度、CRC-32（第 64 字节起）。 */
    public static Fnt parseFnt(byte[] b) throws IllegalArgumentException {
        if (b == null || b.length < 128) throw new IllegalArgumentException("文件太短，不是字库");
        if (!"DM32FNT1".equals(new String(b, 0, 8, java.nio.charset.Charset.forName("US-ASCII")))) {
            throw new IllegalArgumentException("头不是 DM32FNT1，这不是这一版固件的字库文件");
        }
        long len = u32(b, 8);
        int crc = (int) u32(b, 12);
        if (len != b.length) throw new IllegalArgumentException("头里写 " + len + " 字节，文件实际 " + b.length + " 字节");
        int calc = crc32(b, 64, b.length - 64);
        if (calc != crc) throw new IllegalArgumentException("CRC-32 对不上（头里 " + hex(crc) + "，算下来 " + hex(calc) + "），文件可能没下全");
        Fnt f = new Fnt();
        f.name = asciiZ(b, 16, 8);
        f.len = len;
        f.crc = crc;
        f.raw = b;
        if (f.name.isEmpty()) throw new IllegalArgumentException("字库里没有名字（头第 16 字节起的 8 个字符）");
        return f;
    }

    // ---------------------------------------------------------------- 字库目录

    public static final class DirEntry {
        public String name = "";
        public int addr, len, crc;

        public String mb() { return String.format(java.util.Locale.US, "%.2f MB", len / 1048576.0); }
    }

    /** 读目录扇区；不是 DM32FDIR 就当成空目录。 */
    public static List<DirEntry> parseDir(byte[] sector) {
        List<DirEntry> out = new ArrayList<>();
        if (sector == null || sector.length < 32) return out;
        if (!"DM32FDIR".equals(new String(sector, 0, 8, java.nio.charset.Charset.forName("US-ASCII")))) return out;
        int n = sector[8] & 0xFF;
        for (int i = 0; i < Math.min(n, 16); i++) {
            int at = 12 + i * 20;
            DirEntry e = new DirEntry();
            e.name = asciiZ(sector, at, 8);
            e.addr = (int) u32(sector, at + 8);
            e.len = (int) u32(sector, at + 12);
            e.crc = (int) u32(sector, at + 16);
            if (!e.name.isEmpty() && e.addr > 0) out.add(e);
        }
        return out;
    }

    /** 造一整扇区的新目录。扇区填 0：固件拿文件头第 16 字节起的 8 字节和目录项逐字节比，
     *  名字后面必须是 0，填 0xFF 会让它认不出字库（195 版之前就是这样，电台中文全变 "?"）。 */
    public static byte[] buildDir(List<DirEntry> list) {
        byte[] s = new byte[4096];
        put(s, 0, "DM32FDIR");
        s[8] = (byte) Math.min(list.size(), 16);
        s[9] = 0; s[10] = 0; s[11] = 0;
        for (int i = 0; i < Math.min(list.size(), 16); i++) {
            DirEntry e = list.get(i);
            int at = 12 + i * 20;
            putName(s, at, e.name);
            w32(s, at + 8, e.addr);
            w32(s, at + 12, e.len);
            w32(s, at + 16, e.crc);
        }
        return s;
    }

    /** 名字写满 8 字节，后面补 0（固件按 8 字节定长比）。 */
    static void putName(byte[] b, int at, String s) {
        for (int i = 0; i < 8; i++) b[at + i] = 0;
        put(b, at, s == null ? "" : s.length() > 8 ? s.substring(0, 8) : s);
    }

    /** 照固件 font_cjk.c:read_file() 的判据把目录和字库头对一遍，返回 "" 表示能认。
     *  头用手机里那份文件的（刚整片写完、本体就是它时用）。 */
    public static String dirCheck(byte[] dir, Fnt f) {
        byte[] head = new byte[24];
        System.arraycopy(f.raw, 0, head, 0, 24);
        return dirCheckHead(dir, head);
    }

    /** 同上，但字库头来自电台里读回来的那一扇区（只改目录时用这个，见 entryFromHeader 的说明）。 */
    public static String dirCheckHead(byte[] dir, byte[] head) {
        if (dir == null || dir.length < 4096) return "目录不是一整扇区";
        if (!"DM32FDIR".equals(new String(dir, 0, 8, java.nio.charset.Charset.forName("US-ASCII"))))
            return "目录头不是 DM32FDIR";
        if ((dir[8] & 0xFF) == 0) return "目录里一条都没有";
        if (head == null || head.length < 24) return "字库头读不到";
        int at = 12;
        int addr = (int) u32(dir, at + 8), len = (int) u32(dir, at + 12);
        if (!"DM32FNT1".equals(new String(head, 0, 8, java.nio.charset.Charset.forName("US-ASCII"))))
            return "字库头不是 DM32FNT1";
        if ((int) u32(head, 8) != len) return "目录写 " + len + " 字节，字库头写 " + u32(head, 8);
        for (int i = 0; i < 8; i++)
            if (head[16 + i] != dir[at + i]) return "目录名字和字库头第 16 字节起的不一致";
        if (addr < 0x2A1000 || len <= 0 || addr + len > 0x68C000) return "地址/长度超出字库区";
        return "";
    }

    public static DirEntry entryOf(Fnt f, int addr) {
        DirEntry e = new DirEntry();
        e.name = f.name;
        e.addr = addr;
        e.len = (int) f.len;
        e.crc = f.crc;
        return e;
    }

    /** 从电台里读回来的字库头（0x2A1000 那一扇区）造目录项；头不合法返回 null。
     *  固件 read_file() 硬性要求目录项的长度等于字库头第 8 字节写的长度，所以「只重建目录」必须照
     *  电台里的头写，不能照手机里那份文件写：两份不是同一版本时（例如手机里是 3.93 MB 那份、
     *  电台里是 3.77 MB 那份），照文件写会让固件的长度校验对不上，字库被判无效，界面中文全变「?」。 */
    public static DirEntry entryFromHeader(byte[] head, int addr) {
        if (head == null || head.length < 48) return null;
        if (!"DM32FNT1".equals(new String(head, 0, 8, java.nio.charset.Charset.forName("US-ASCII")))) return null;
        DirEntry e = new DirEntry();
        e.name = asciiZ(head, 16, 8);
        e.len = (int) u32(head, 8);
        e.crc = (int) u32(head, 12);
        e.addr = addr;
        if (e.name.isEmpty() || e.len < 128) return null;
        return e;
    }

    // ---------------------------------------------------------------- 语言槽

    public static final class Lang {
        public String code = "", name = "", english = "", font = "";
        public final LinkedHashMap<String, String> strings = new LinkedHashMap<>();

        public int need() { return 92 + strings.size() * 6; }
    }

    /** 语言槽第一条：头是不是合法的 DM32LANG。返回条数，非法返回 -1。 */
    public static int slotCheck(byte[] sector) {
        if (sector == null || sector.length < 96) return -1;
        if (!"DM32LANG".equals(new String(sector, 0, 8, java.nio.charset.Charset.forName("US-ASCII")))) return -1;
        long len = u32(sector, 8);
        if (len < 96 || len > SLOT_SIZE) return -1;
        int crc = (int) u32(sector, 12);
        if (sector.length >= len && crc32(sector, 16, (int) len - 16) != crc) return -1;
        return (sector[88] & 0xFF) | ((sector[89] & 0xFF) << 8);
    }

    public static String slotCode(byte[] sector) { return sector == null ? "" : asciiZ(sector, 16, 8); }

    public static String slotName(byte[] sector) {
        if (sector == null) return "";
        int end = 24;
        while (end < 56 && sector[end] != 0) end++;
        return new String(sector, 24, end - 24, java.nio.charset.Charset.forName("UTF-8"));
    }

    /** 把 zh.json 编成一个 16 KB 的槽。 */
    public static byte[] buildSlot(Lang l) throws IllegalArgumentException {
        if (l.strings.isEmpty()) throw new IllegalArgumentException("语言文件里一条文字都没有");
        int head = 92 + l.strings.size() * 6;
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        List<int[]> idx = new ArrayList<>();   // {hash, offsetInSlot}
        List<String> keys = new ArrayList<>(l.strings.keySet());
        java.util.Collections.sort(keys);
        for (String k : keys) {
            int off = head + text.size();
            byte[] s = l.strings.get(k).getBytes(java.nio.charset.Charset.forName("UTF-8"));
            text.write(s, 0, s.length);
            text.write(0);
            idx.add(new int[]{fnv1a(k), off});
        }
        int len = head + text.size();
        if (len > SLOT_SIZE) throw new IllegalArgumentException("编出来 " + len + " 字节，一个槽只有 16384 字节");
        byte[] out = new byte[SLOT_SIZE];
        put(out, 0, "DM32LANG");
        w32(out, 8, len);
        put(out, 16, l.code);
        putUtf8(out, 24, 32, l.name);
        putUtf8(out, 56, 24, l.english);
        put(out, 80, l.font);
        out[88] = (byte) l.strings.size();
        out[89] = (byte) (l.strings.size() >> 8);
        // 条目按哈希升序：固件查表按哈希二分，顺序错了就查不到
        java.util.Collections.sort(idx, (a, b) -> Integer.compareUnsigned(a[0], b[0]));
        for (int i = 0; i < idx.size(); i++) {
            w32(out, 92 + i * 6, idx.get(i)[0]);
            out[92 + i * 6 + 4] = (byte) idx.get(i)[1];
            out[92 + i * 6 + 5] = (byte) (idx.get(i)[1] >> 8);
        }
        byte[] t = text.toByteArray();
        System.arraycopy(t, 0, out, head, t.length);
        w32(out, 12, crc32(out, 16, len - 16));
        return out;
    }

    /** 极简 JSON 解析：只认 opendmr-languages 那种 {code,name,english_name,font,strings:{…}}。 */
    public static Lang parseLang(String json) throws IllegalArgumentException {
        Lang l = new Lang();
        l.code = topString(json, "code");
        l.name = topString(json, "name");
        l.english = topString(json, "english_name");
        l.font = topString(json, "font");
        if (l.code.isEmpty()) throw new IllegalArgumentException("语言文件里没有 code");
        int at = json.indexOf("\"strings\"");
        if (at < 0) throw new IllegalArgumentException("语言文件里没有 strings 段");
        int open = json.indexOf('{', at);
        int close = matchBrace(json, open);
        if (open < 0 || close < 0) throw new IllegalArgumentException("strings 段不是对象");
        String body = json.substring(open + 1, close);
        int i = 0;
        while (i < body.length()) {
            while (i < body.length() && body.charAt(i) != '"') i++;
            if (i >= body.length()) break;
            int[] e = new int[1];
            String k = readStr(body, i, e);
            i = e[0];
            while (i < body.length() && (body.charAt(i) == ' ' || body.charAt(i) == ':' || body.charAt(i) == '\n'
                    || body.charAt(i) == '\r' || body.charAt(i) == '\t')) i++;
            if (i >= body.length() || body.charAt(i) != '"') break;
            String v = readStr(body, i, e);
            i = e[0];
            if (k != null && v != null) l.strings.put(k, v);
        }
        if (l.font.isEmpty()) l.font = "cjk";
        return l;
    }

    private static String topString(String json, String key) {
        int at = json.indexOf("\"" + key + "\"");
        if (at < 0) return "";
        int c = json.indexOf(':', at);
        int q = c < 0 ? -1 : json.indexOf('"', c);
        if (q < 0) return "";
        int[] e = new int[1];
        String s = readStr(json, q, e);
        return s == null ? "" : s;
    }

    /** 从 q（指向开引号）读一个 JSON 字符串，e[0] 停在收引号之后。 */
    private static String readStr(String s, int q, int[] e) {
        StringBuilder b = new StringBuilder();
        for (int i = q + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') { e[0] = i + 1; return b.toString(); }
            if (c != '\\') { b.append(c); continue; }
            if (++i >= s.length()) break;
            char x = s.charAt(i);
            switch (x) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        try {
                            b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (Exception ignored) { }
                    }
                    break;
                default: b.append(x);
            }
        }
        e[0] = s.length();
        return null;
    }

    private static int matchBrace(String s, int open) {
        int d = 0;
        boolean in = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (in) {
                if (c == '\\') i++;
                else if (c == '"') in = false;
                continue;
            }
            if (c == '"') in = true;
            else if (c == '{') d++;
            else if (c == '}') { if (--d == 0) return i; }
        }
        return -1;
    }

    public static int fnv1a(String s) {
        int h = 0x811C9DC5;
        for (byte b : s.getBytes(java.nio.charset.Charset.forName("UTF-8"))) {
            h ^= (b & 0xFF);
            h *= 0x01000193;
        }
        return h;
    }

    // ---------------------------------------------------------------- 小工具

    static void put(byte[] b, int at, String s) {
        byte[] x = s.getBytes(java.nio.charset.Charset.forName("US-ASCII"));
        for (int i = 0; i < x.length && at + i < b.length; i++) b[at + i] = x[i];
    }

    static void putUtf8(byte[] b, int at, int cap, String s) {
        byte[] x = s.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        System.arraycopy(x, 0, b, at, Math.min(x.length, cap - 1));
    }

    static String asciiZ(byte[] b, int at, int cap) {
        StringBuilder s = new StringBuilder();
        for (int i = at; i < at + cap && i < b.length; i++) {
            int c = b[i] & 0xFF;
            if (c == 0 || c == 0xFF) break;
            s.append((char) c);
        }
        return s.toString().trim();
    }

    static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }

    static void w32(byte[] b, int o, int v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }

    static String hex(int v) { return String.format(java.util.Locale.US, "%08x", v); }

    public static int crc32(byte[] b, int off, int len) {
        int c = 0xFFFFFFFF;
        for (int i = off; i < off + len && i < b.length; i++) {
            c ^= (b[i] & 0xFF);
            for (int k = 0; k < 8; k++) c = (c >>> 1) ^ ((c & 1) != 0 ? 0xEDB88320 : 0);
        }
        return ~c;
    }
}

