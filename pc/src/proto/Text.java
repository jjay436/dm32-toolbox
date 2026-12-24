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
            return I18n.t("s0993","名字太长：现在 ") + n + I18n.t("s0994"," 字节，上限 ") + max + I18n.t("s0995"," 字节（这台固件按 UTF-8 画字，一个汉字 3 字节，最多 ")
                    + (max / 3) + I18n.t("s0996"," 个汉字）");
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
        } else if (nameKind == NAME_UTF8) {
            // UTF-8 族：UTF-8 自校验，能严格解开就是对的；解不开才按 GB 兜底（刷回时被写成 GB 的那种）
            s = strict(U8, b, off, n);
            if (s == null) s = loose(GB, b, off, n);
            if (s == null) s = printable(b, off, n);
        } else {
            // GB 族：有些 GB 字节串凑巧也是合法 UTF-8（「状态」= D7B4CCAC、组合符之类），
            // 直接按 UTF-8 解会解成希伯来字母，再按 GB 重编码就成了一串垃圾。
            // 所以这里要求「解出来必须全是汉字/ASCII」才认 UTF-8，否则一律判 GB。
            s = strict(U8, b, off, n);
            if (s != null && !plainChinese(s)) s = null;
            if (s == null) s = loose(GB, b, off, n);
            if (s == null) s = printable(b, off, n);
        }
        return clean(s);
    }

    /** 全是 ASCII / 汉字（含全角、中文标点）才算「像中文名」；希伯来字母、组合符这类一律不认。 */
    static boolean plainChinese(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            boolean ok = cp < 0x80
                    || (cp >= 0x2E80 && cp <= 0x303F)      // CJK 部首、中文标点
                    || (cp >= 0x3400 && cp <= 0x9FFF)      // 扩展 A + 基本区
                    || (cp >= 0xFF00 && cp <= 0xFFEF);     // 全角
            if (!ok) return false;
            i += Character.charCount(cp);
        }
        return true;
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

    /** 名字要在 maxBytes 内；超了就给一句人话（中文一个字 2 字节）。 */
    public static String tooLong(int len, int maxBytes) {
        return I18n.t("s0993","名字太长：现在 ") + len + I18n.t("s0994"," 字节，上限 ") + maxBytes + I18n.t("s0997"," 字节（英文 1 字节、中文 2 字节，最多 ")
                + (maxBytes / 2) + I18n.t("s0996"," 个汉字）");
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
