package com.dm32.toolbox;

/** 两条链路用的两种 CRC：更新模式用 XMODEM（初值 0），debug link 用 CCITT-FALSE（初值 0xFFFF）。 */
public final class Crc {
    private Crc() {}

    /** CRC-16/XMODEM：多项式 0x1021，初值 0，不反转，不异或。校验值 "123456789" = 0x31C3。 */
    public static int xmodem(byte[] data, int off, int len) {
        int crc = 0;
        for (int i = off; i < off + len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int b = 0; b < 8; b++) {
                crc = ((crc & 0x8000) != 0) ? ((crc << 1) ^ 0x1021) : (crc << 1);
                crc &= 0xFFFF;
            }
        }
        return crc;
    }

    public static int xmodem(byte[] data) {
        return xmodem(data, 0, data.length);
    }

    /** CRC-16/CCITT-FALSE：初值 0xFFFF。 */
    public static int ccittFalse(byte[] data, int off, int len) {
        int crc = 0xFFFF;
        for (int i = off; i < off + len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int b = 0; b < 8; b++) {
                crc = ((crc & 0x8000) != 0) ? ((crc << 1) ^ 0x1021) : (crc << 1);
                crc &= 0xFFFF;
            }
        }
        return crc;
    }
}
