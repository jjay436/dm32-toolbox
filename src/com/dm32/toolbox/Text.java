package com.dm32.toolbox;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;

/**
 * 名字字段的编解码。电台里名字是定长字节串（0x00 或 0xFF 补位）：
 *  - 原厂 CPS、中文优化版、网站前端都按 GB2312/GBK 存中文；
 *  - 纯英文名是 ASCII。
 *
 * 以前那一版要求「每个字节都在 0x20–0x7E」，一遇到汉字字节就把整条名字清空，
 * 原厂码表里还会把整条信道一起丢掉 —— 结果中文名的信道根本不显示。
 * 现在统一按「ASCII → 严格 UTF-8 → GB18030」的顺序解，解不出来也不丢记录。
 */
public final class Text {
    static final Charset ASCII = Charset.forName("US-ASCII");
    static final Charset U8 = Charset.forName("UTF-8");
    static final Charset GB = Charset.forName("GB18030");   // GB2312/GBK 的超集

    private Text() { }

    // ---- 名字编码：跟着「识别到的固件」走 ------------------------------------------------
    // 原厂、老一代开放固件按 GB2312/GBK 存中文；RadioFoundry / HK6B 这棵树按 UTF-8 画字
    // （core/ui/gfx.c 的 gfx_utf8_next 只认 3 字节，GB 会一个字节一个字地画成 ÉÍÝ,,»ÝÖÐ%Ï）。
    // 读的时候一律自动判（ASCII → 严格 UTF-8 → GB18030），写的时候用 setNameKind 定下来的编码。
    public static final int NAME_GB = 0, NAME_UTF8 = 1;
    static int nameKind = NAME_GB;

    /** 识别到哪一族固件就调一次，后面所有读写名字都按它走。 */
    public static void setNameKind(int k) { nameKind = k == NAME_UTF8 ? NAME_UTF8 : NAME_GB; }

    public static int nameKind() { return nameKind; }

    /** 这台固件的名字编码叫什么（给提示文案用）。 */
    public static String nameKindText() { return nameKind == NAME_UTF8 ? "UTF-8" : "GB"; }

    /** 按当前固件的编码打包名字（不加长度校验，超长由调用方按整字裁或报错）。 */
    public static byte[] encodeName(String s) {
        return nameKind == NAME_UTF8 ? encodeUtf8(s) : encode(s);
    }

    /**
     * 名字区（rec[off .. off+len)）和这台固件要的编码不一致就地改掉，空位补 0xFF。
     * 返回 true = 改过，调用方要把这条算成「写回时要一起写」。非 UTF-8 族一律不动。
     */
    public static boolean recodeName(byte[] rec, int off, int len, String name) {
        // 2.20.72：两个方向都要能改 —— HK6B(RF/UTF-8) 刷回 OpenDMR(GB) 时，电台里留的是 UTF-8 字节，
        // 这一族按 GB 画字，屏幕上一个字都画不出来（显示成 ？？）。以前只在 UTF-8 族才改，GB 族里
        // 一条都标不上，写入时全被当成「没改过」跳过，用户点了写也是「真写进去 0 条」。
        if (rec == null || off < 0 || len <= 0 || off + len > rec.length) return false;
        byte[] u = encodeNameFit(name, len);
        if (u.length == 0) return false;
        boolean same = true;
        for (int i = 0; i < len; i++) {
            byte want = i < u.length ? u[i] : (byte) 0xFF;
            if (rec[off + i] != want) { same = false; break; }
        }
        if (same) return false;
        for (int i = 0; i < len; i++) rec[off + i] = i < u.length ? u[i] : (byte) 0xFF;
        return true;
    }

    /** 名字超长的提示：UTF-8 族一个汉字 3 字节，得把「最多几个字」说清楚。 */
    public static String tooLongName(int n, int max) {
        if (nameKind == NAME_UTF8) {
            return "名字太长：现在 " + n + " 字节，上限 " + max + " 字节（这台固件按 UTF-8 画字，一个汉字 3 字节，最多 "
                    + (max / 3) + " 个汉字）";
        }
        return tooLong(n, max);
    }

    /** 解一段定长名字：到 0x00 / 0xFF 停，多余的控制字符压成空格，前后空白去掉。 */
    public static String decode(byte[] b, int off, int len) {
        if (b == null || off < 0 || len <= 0 || off >= b.length) return "";
        int end = Math.min(b.length, off + len);
        int n = 0;
        while (off + n < end) {
            int x = b[off + n] & 0xFF;
            if (x == 0 || x == 0xFF) break;
            n++;
        }
        if (n == 0) return "";
        boolean ascii = true;
        for (int i = 0; i < n; i++) {
            int x = b[off + i] & 0xFF;
            if (x < 0x20 || x > 0x7E) { ascii = false; break; }
        }
        String s;
        if (ascii) {
            s = new String(b, off, n, ASCII);
        } else {
            s = strict(U8, b, off, n);
            if (s == null) s = loose(GB, b, off, n);
            if (s == null) s = printable(b, off, n);
        }
        return clean(s);
    }

    /** 名字的字节形式：纯 ASCII 用 ASCII，含中文用 GB18030（电台那套）。 */
    public static byte[] encode(String s) {
        if (s == null) return new byte[0];
        String t = s.trim();
        if (t.isEmpty()) return new byte[0];
        boolean ascii = true;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 0x20 || c > 0x7E) { ascii = false; break; }
        }
        return t.getBytes(ascii ? ASCII : GB);
    }

    /**
     * 开放固件系（RadioFoundry / HK6B 这棵树）电台里的名字是 <b>UTF-8</b>：
     * core/ui/gfx.c 的 gfx_utf8_next 只认 3 字节序列，其它一个字节一个字。
     * 所以中文必须按 UTF-8 存，存 GBK 会一个字节一个字地画成 ÉÍÝ,,»ÝÖÐ%Ï 这种。
     */
    public static byte[] encodeUtf8(String s) {
        if (s == null) return new byte[0];
        String t = s.trim();
        return t.isEmpty() ? new byte[0] : t.getBytes(U8);
    }

    /** 按当前固件的编码打包名字，超长时按整字裁到 max 字节（GB 别切半个汉字）。 */
    public static byte[] encodeNameFit(String s, int max) {
        if (nameKind == NAME_UTF8) return encodeUtf8Fit(s, max);
        byte[] b = encode(s);
        if (b.length <= max) return b;
        int cut = Math.min(max, b.length);
        if (cut > 0 && cut < b.length && (b[cut - 1] & 0xFF) >= 0x81 && (b[cut - 1] & 0xFF) <= 0xFE) cut--;
        if (cut <= 0) return new byte[0];
        byte[] o = new byte[cut];
        System.arraycopy(b, 0, o, 0, cut);
        return o;
    }

    /** 同 encodeUtf8，但超长时按整字裁到 max 字节（宁可少一个字，不切半个字）。 */
    public static byte[] encodeUtf8Fit(String s, int max) {
        byte[] b = encodeUtf8(s);
        if (b.length <= max) return b;
        int cut = max;
        while (cut > 0 && (b[cut] & 0xC0) == 0x80) cut--;
        if (cut <= 0) return new byte[0];
        byte[] o = new byte[cut];
        System.arraycopy(b, 0, o, 0, cut);
        return o;
    }

    // ---- 2.31.0：名字编码不再「按族猜」，改成「按电台里现有的名字判」 -----------------------
    // 族名只能说明「通常是哪种」，但同一族的不同改版（中文版、二次编译版）会把名字存成另一种编码。
    // 猜错一次，写回电台就是一整屏乱码。这里改成：读一段电台里已有的名字字节，看它像 UTF-8 还是 GB。
    // GB2312 的双字节字（首字节 0xA1–0xF7、次字节 0xA1–0xFE）几乎不可能同时构成合法 UTF-8 序列，
    // 所以「严格 UTF-8 解得出」基本就等于「这族存的是 UTF-8」。

    /** 名字字段的有效长度（到 0x00 / 0xFF 停）。 */
    public static int nameSpan(byte[] b, int off, int len) {
        if (b == null || off < 0 || len <= 0 || off >= b.length) return 0;
        int end = Math.min(b.length, off + len), n = 0;
        while (off + n < end && (b[off + n] & 0xFF) != 0 && (b[off + n] & 0xFF) != 0xFF) n++;
        return n;
    }

    /**
     * 一段名字字节像哪种编码：+1 = 像 UTF-8，-1 = 像 GB，0 = 看不出来（纯 ASCII / 空 / 太短）。
     * 只判「有非 ASCII 字节」的那些，纯英文名两种编码一模一样，不参与投票。
     */
    public static int sniffName(byte[] b, int off, int len) {
        int n = nameSpan(b, off, len);
        if (n < 2) return 0;
        boolean nonAscii = false;
        for (int i = 0; i < n; i++) {
            int x = b[off + i] & 0xFF;
            if (x >= 0x80) { nonAscii = true; break; }
        }
        if (!nonAscii) return 0;
        if (strict(U8, b, off, n) != null) return 1;
        // 有非 ASCII 字节、又解不出 UTF-8：就是 GB 那一套（GB2312/GBK/GB18030 都是双字节为主）
        return -1;
    }

    /** 这段名字按「当前固件编码」写进去，是不是已经一模一样（只读，不改记录）。 */
    public static boolean nameMatches(byte[] rec, int off, int len, String name) {
        if (rec == null || off < 0 || len <= 0 || off + len > rec.length) return true;
        byte[] u = encodeNameFit(name, len);
        for (int i = 0; i < len; i++) {
            byte want = i < u.length ? u[i] : (byte) 0xFF;
            if (rec[off + i] != want) return false;
        }
        return true;
    }

    /** 名字要在 maxBytes 内；超了就给一句人话（中文一个字 2 字节）。 */
    public static String tooLong(int len, int maxBytes) {
        return "名字太长：现在 " + len + " 字节，上限 " + maxBytes + " 字节（英文 1 字节、中文 2 字节，最多 "
                + (maxBytes / 2) + " 个汉字）";
    }

    static String strict(Charset cs, byte[] b, int off, int n) {
        try {
            CharsetDecoder d = cs.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            String s = d.decode(ByteBuffer.wrap(b, off, n)).toString();
            return s.indexOf('\uFFFD') >= 0 ? null : s;
        } catch (CharacterCodingException e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    static String loose(Charset cs, byte[] b, int off, int n) {
        try {
            String s = new String(b, off, n, cs);
            int bad = 0;
            for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\uFFFD') bad++;
            return bad * 2 > s.length() ? null : s;
        } catch (Throwable t) {
            return null;
        }
    }

    static String printable(byte[] b, int off, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int x = b[off + i] & 0xFF;
            s.append(x >= 0x20 && x < 0x7F ? (char) x : '?');
        }
        return s.toString();
    }

    static String clean(String s) {
        if (s == null) return "";
        StringBuilder o = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\t') o.append(' ');
            else if (c < 0x20 || c == 0x7F) o.append(' ');
            else o.append(c);
        }
        return o.toString().trim();
    }
}
