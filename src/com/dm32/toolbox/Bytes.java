package com.dm32.toolbox;

/**
 * 2.34.8：位运算小工具只留这一份。
 *
 * 以前 CRC32 在 Satellite / Artwork / FontPack / RomLoader / SerialUpdate 各抄一遍，
 * 十六进制打印在 FontPack / Loader / RomLoader / SerialUpdate / MainActivity 各抄一遍。
 * 算法本来就一样，这里收成一个实现，各处的本地同名方法改成一行转发 —— 调用点一个没动，
 * 输出格式（截断、换行、大小写）也按各自原来那份保留，免得日志和校验值跟着变。
 */
public final class Bytes {

    private Bytes() {}

    /** 标准 CRC32（多项式 0xEDB88320，与 java.util.zip.CRC32 等价）。 */
    public static int crc32(byte[] b) {
        if (b == null) return 0;
        return crc32(b, 0, b.length);
    }

    public static int crc32(byte[] b, int off, int len) {
        int c = 0xFFFFFFFF;
        for (int i = off; i < off + len && i < b.length; i++) {
            c ^= (b[i] & 0xFF);
            for (int k = 0; k < 8; k++) c = (c >>> 1) ^ ((c & 1) != 0 ? 0xEDB88320 : 0);
        }
        return ~c;
    }

    /** 十六进制，字节间空格，整段打。 */
    public static String hexFull(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02X ", x & 0xFF));
        return sb.toString().trim();
    }

    /** 只打前 n 个字节（日志里防刷屏用）。 */
    public static String hexShort(byte[] b, int n) {
        if (b == null || b.length == 0) return "（空）";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < n; i++) s.append(String.format("%02X ", b[i] & 0xFF));
        return s.toString().trim();
    }

    /** 每 16 字节一行（dump 用）。 */
    public static String hexLines(byte[] b, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n && i < b.length; i++) {
            if (i > 0 && i % 16 == 0) s.append('\n');
            s.append(String.format("%02X ", b[i] & 0xFF));
        }
        return s.toString().trim();
    }

    /** 大端 32 位读取（SerialUpdate 那边一直按大端读，别混）。 */
    public static int u32be(byte[] b, int o) {
        if (b == null || o < 0 || o + 4 > b.length) return 0;
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16)
                | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    /** 小端 32 位读取。 */
    public static int u32(byte[] b, int o) {
        if (b == null || o < 0 || o + 4 > b.length) return 0;
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8)
                | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }
}
