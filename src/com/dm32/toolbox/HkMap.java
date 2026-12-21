package com.dm32.toolbox;

/**
 * HK6B 的离线地图包（.hk6bmap），格式来自官方 mapas 页的 convert.js：
 *   +0x00  8   "HK6BMAP1"
 *   +0x08  2   版本（1）
 *   +0x0A  2   头长（64）
 *   +0x0C  4   总长（= 文件长度）
 *   +0x10  4   body 的 CRC32（从 +0x40 起）
 *   +0x14  4   lat0（1e-7 度）
 *   +0x18  4   lon0
 *   …       …  瓦片/段偏移
 *   +0x34  12  名字（ASCII，最多 11 字母，电台「ApRS Map」里就显示这个）
 *   +0x40  起  body
 *
 * 4 MiB 的地图区在电台数据 flash 的 0xB00000..0xF00000（官方 boards/dm32/board.c 的 MAP_ZONES）。
 * 固件要 HK6B V11 P130 以后才有 APRS Map 这个 app。
 */
public final class HkMap {
    private HkMap() {}

    public static final int ADDR = 0xB00000;
    public static final int END = 0xF00000;
    /** 4 MiB。 */
    public static final int MAX = END - ADDR;
    static final String MAGIC = "HK6BMAP1";

    public static final class Info {
        public int ver, head, total, crc, bytes;
        public String name = "";

        public String text() {
            return (name.isEmpty() ? "（没写名字）" : name) + " · " + Firmware.pretty(bytes);
        }
    }

    public static boolean isMap(byte[] b) {
        if (b == null || b.length < 8) return false;
        for (int i = 0; i < 8; i++) if (b[i] != (byte) MAGIC.charAt(i)) return false;
        return true;
    }

    static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    public static Info parse(byte[] b) {
        if (!isMap(b) || b.length < 64) return null;
        Info i = new Info();
        i.bytes = b.length;
        i.ver = (b[8] & 0xFF) | ((b[9] & 0xFF) << 8);
        i.head = (b[10] & 0xFF) | ((b[11] & 0xFF) << 8);
        i.total = le32(b, 12);
        i.crc = le32(b, 16);
        StringBuilder n = new StringBuilder();
        for (int k = 0x34; k < 0x34 + 12 && k < b.length; k++) {
            int c = b[k] & 0xFF;
            if (c == 0) break;
            n.append(c >= 0x20 && c < 0x7F ? (char) c : '.');
        }
        i.name = n.toString().trim();
        return i;
    }

    /** 写之前的自检：返回 null 表示可以写，否则一句话原因。 */
    public static String check(byte[] b) {
        if (b == null || b.length == 0) return "这个文件是空的";
        if (b.length < 64) return "只有 " + b.length + " 字节，连 64 字节的头都不够";
        if (!isMap(b)) {
            return "头 8 个字节不是 HK6BMAP1：这不是官方地图页导出的 .hk6bmap";
        }
        Info i = parse(b);
        if (i.ver != 1) return "版本 " + i.ver + "（只认 1）";
        if (i.head != 64) return "头长 " + i.head + "（应为 64）";
        if (i.total != b.length) return "头里写总长 " + i.total + " 字节，实际 " + b.length + " 字节（文件被截过或改过）";
        if (b.length > MAX) return "文件 " + Firmware.pretty(b.length) + "，超过地图区 4 MiB（"
                + Firmware.pretty(MAX) + "）";
        int calc = FontPack.crc32(b, 64, b.length - 64);
        if (calc != i.crc) {
            return "body 的 CRC32 对不上（头写 0x" + Integer.toHexString(i.crc).toUpperCase()
                    + "，算出 0x" + Integer.toHexString(calc).toUpperCase() + "），文件坏了";
        }
        return null;
    }
}
