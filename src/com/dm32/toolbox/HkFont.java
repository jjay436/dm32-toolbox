package com.dm32.toolbox;

import java.io.UnsupportedEncodingException;

/**
 * HK6B / RadioFoundry 系的「外挂点阵字库」镜像（魔数 'H' '6' 'F' 'N'）。
 *
 * 实测结构（拿 D:\下载\DM32UV\中文外挂字库.bin 反推出来的，233472 字节 = 0x39000）：
 *   +0x00  4   "H6FN"
 *   +0x04  1   版本（1）
 *   +0x05  1   每个字的字节数（0x20 = 32）
 *   +0x06  2   点阵边长（0x0010 = 16）
 *   +0x08  4   汉字数（0x1A6B = 6763，GB2312 全部）
 *   +0x0C  4   首个码点（0x4E00，低 16 位）
 *   +0x10  4   段1 的绝对地址（0xEC0020 = 基址 +0x20）
 *   +0x14  4   码表的绝对地址（0xEC0A62 = 基址 +0xA62）
 *   +0x18  4   点阵的绝对地址（0xEC3F38 = 基址 +0x3F38）
 *   +0x20  起  段1（符号/索引，2626 字节）
 *   +0xA62 起  汉字码点表，count 个 u16 升序
 *   其后       点阵，count × 32 字节（16×16、MSB 在左）
 *   末尾       27 个不在这张码表里的字形
 *
 * 三个指针都是绝对地址，且正好落在 0xEC0000 + 文件偏移上 —— 这份 bin 就是 0xEC0000
 * 那块闪存的镜像，写到别处等于白写，所以 check() 会逐个核对。
 */
public final class HkFont {
    private HkFont() {}

    /** 镜像的落点（HK6B 从这块读外挂字库）。 */
    public static final int ADDR = 0xEC0000;
    /** 0x39000 = 228 KB，正好 0xEC0000..0xEF8FF8。 */
    public static final int MAX = 0x39000;
    /** 头的长度。 */
    public static final int HEAD = 32;

    public static final class Info {
        public int ver, bpg, size, count, first, p1, p2, p3;
        public int bytes;
        public String text() {
            return "版本 " + ver + " · " + size + "×" + size + " 点阵 · " + bpg + " 字节/字 · "
                    + count + " 个字 · " + Firmware.pretty(bytes);
        }
    }

    public static boolean isHk(byte[] b) {
        return b != null && b.length >= 4
                && b[0] == 'H' && b[1] == '6' && b[2] == 'F' && b[3] == 'N';
    }

    public static Info parse(byte[] b) {
        if (!isHk(b) || b.length < HEAD) return null;
        Info i = new Info();
        i.bytes = b.length;
        i.ver = b[4] & 0xFF;
        i.bpg = b[5] & 0xFF;
        i.size = (b[6] & 0xFF) | ((b[7] & 0xFF) << 8);
        i.count = le32(b, 8);
        i.first = le32(b, 12) & 0xFFFF;
        i.p1 = le32(b, 16);
        i.p2 = le32(b, 20);
        i.p3 = le32(b, 24);
        return i;
    }

    /** 写入前的自检：返回 null 表示可以写；否则是一句话原因（直接给用户看）。 */
    public static String check(byte[] b) {
        if (b == null || b.length == 0) return "这个文件是空的";
        if (b.length < HEAD) return "只有 " + b.length + " 字节，连 32 字节的头都不够";
        if (!isHk(b)) {
            return "头 4 个字节是「" + ascii(b, 0, Math.min(4, b.length)) + "」，不是 H6FN："
                    + "这是 OpenDMR 的字库（DM32FNT1）还是别的文件，装不进 HK6B 这块";
        }
        Info i = parse(b);
        if (i.bpg != 32) return "头里写「每字 " + i.bpg + " 字节」，应为 32（16×16 点阵）";
        if (i.size != 16) return "头里写点阵 " + i.size + "×" + i.size + "，应为 16×16";
        if (i.count <= 0 || i.count > 7000) return "头里写汉字数 " + i.count + "，不合理（应 1..7000）";
        if (b.length > MAX) return "文件 " + Firmware.pretty(b.length) + "，超过这块的 0x39000（"
                + Firmware.pretty(MAX) + "），装不进 0x" + Integer.toHexString(ADDR).toUpperCase();
        int off1 = i.p1 - ADDR, off2 = i.p2 - ADDR, off3 = i.p3 - ADDR;
        if (off1 < HEAD || off1 >= b.length || off2 < HEAD || off2 >= b.length
                || off3 < HEAD || off3 >= b.length) {
            return "头里的三个指针是 0x" + Integer.toHexString(i.p1).toUpperCase()
                    + " / 0x" + Integer.toHexString(i.p2).toUpperCase()
                    + " / 0x" + Integer.toHexString(i.p3).toUpperCase()
                    + "，没落在 0x" + Integer.toHexString(ADDR).toUpperCase() + " + 本文件长度之内 —— "
                    + "说明这份不是给 0x" + Integer.toHexString(ADDR).toUpperCase() + " 做的";
        }
        // 码表：count 个 u16，必须升序（固件按二分查）
        if (off2 + 2 * i.count > b.length) return "码表长度越界：" + i.count + " 个码点要 "
                + Firmware.pretty(2 * i.count) + "，从 +0x" + Integer.toHexString(off2).toUpperCase()
                + " 起放不下";
        int prev = -1, bad = 0;
        for (int k = 0; k < i.count; k++) {
            int cp = u16(b, off2 + 2 * k);
            if (cp <= prev) bad++;
            prev = cp;
        }
        if (bad > 0) return "码表里有 " + bad + " 处没升序（第一个不对在 "
                + "第 " + idxOfNonAsc(b, off2, i.count) + " 个），固件会查不到字";
        // 点阵：count × 32 字节必须在这份文件里
        if (off3 + (long) i.count * i.bpg > b.length) {
            return "点阵区越界：" + i.count + " × 32 字节要 " + Firmware.pretty((int) ((long) i.count * i.bpg))
                    + "，从 +0x" + Integer.toHexString(off3).toUpperCase() + " 起放不下";
        }
        return null;
    }

    static int idxOfNonAsc(byte[] b, int off, int n) {
        int prev = -1;
        for (int k = 0; k < n; k++) {
            int cp = u16(b, off + 2 * k);
            if (cp <= prev) return k;
            prev = cp;
        }
        return -1;
    }

    /** 这份字库里有没有这个汉字（写之前/写完给用户看「你那条信道名能不能显示」）。 */
    public static boolean has(Info i, byte[] b, int cp) {
        int off2 = i.p2 - ADDR;
        int lo = 0, hi = i.count - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int v = u16(b, off2 + 2 * mid);
            if (v == cp) return true;
            if (v < cp) lo = mid + 1; else hi = mid - 1;
        }
        return false;
    }

    static String ascii(byte[] b, int off, int n) {
        StringBuilder s = new StringBuilder();
        for (int k = off; k < off + n && k < b.length; k++) {
            int c = b[k] & 0xFF;
            s.append(c >= 0x20 && c < 0x7F ? (char) c : '.');
        }
        return s.toString();
    }

    static int u16(byte[] b, int o) {
        if (o + 1 >= b.length) return -1;
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    /** 文件里第一个汉字的 UTF-8（日志里打一行给人看）。 */
    public static String firstChar(Info i) {
        int cp = i == null ? 0 : i.first;
        if (cp < 0x80) return String.valueOf((char) cp);
        try {
            return new String(new byte[]{(byte) (0xE0 | (cp >> 12)),
                    (byte) (0x80 | ((cp >> 6) & 0x3F)), (byte) (0x80 | (cp & 0x3F))}, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "?";
        }
    }
}
