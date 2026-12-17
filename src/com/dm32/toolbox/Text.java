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
