package com.dm32.toolbox;

import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import java.io.ByteArrayOutputStream;

/** 把 usb-serial-for-android 的串口套成 Port：写、限时读、清空。DTR/RTS 一律拉低（写频线的 RTS 常接 PTT）。 */
public final class AndroidPort implements Port {
    private final UsbSerialPort port;

    public AndroidPort(UsbSerialPort p) { this.port = p; }

    @Override public void write(byte[] b) throws FlashError {
        try {
            port.write(b, 5000);
        } catch (Exception e) {
            throw new FlashError("写串口失败：" + e.getMessage(), e);
        }
    }

    /**
     * 收字节。**必须一次性按大缓冲读**：驱动（usb-serial-for-android）内部只按你给的 dest 长度拷贝，
     * 读小了他会把同一个 USB 包里剩下的字节直接丢掉。2.20.15 第一版把这里改成 readExact(1,60)，
     * 结果电台明明回了 6 字节、这边只留下 1 字节（甚至一个都没收到），44 4B / 58 01 全线「没吭声」。
     * 现在读进来先落在自己的池子里，短读再慢慢取，一个字节都不丢。
     */
    private final byte[] pool = new byte[4096];
    private int poolLen = 0;

    @Override public byte[] readExact(int n, int timeoutMs) {
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + timeoutMs;
        while (acc.size() < n) {
            if (poolLen > 0) {
                int take = Math.min(poolLen, n - acc.size());
                acc.write(pool, 0, take);
                if (poolLen > take) System.arraycopy(pool, take, pool, 0, poolLen - take);
                poolLen -= take;
                continue;
            }
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            int got;
            try {
                got = port.read(pool, pool.length, (int) Math.min(left, 100));
            } catch (Exception e) {
                break;
            }
            if (got > 0) poolLen = got;
        }
        return acc.toByteArray();
    }

    @Override public void resetInput() {
        poolLen = 0;
        try {
            port.purgeHwBuffers(true, false);
        } catch (Throwable t) {
            // 有的驱动不支持，就读掉一点算清空
            byte[] junk = new byte[512];
            for (int i = 0; i < 8; i++) {
                try { if (port.read(junk, junk.length, 5) <= 0) break; } catch (Exception e) { break; }
            }
        }
    }

    /** 换速率：CH340 支持任意分频，setParameters 会重算分频并清缓冲（OpenDMR 提速靠这个）。 */
    @Override public boolean setBaud(int baud) {
        try {
            port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            poolLen = 0;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void tune(UsbSerialPort p) throws Exception {
        p.setDTR(false);
        p.setRTS(false);

    }

    public static UsbSerialPort openFirst(UsbManager mgr, UsbDeviceConnection conn, UsbSerialPort p) throws Exception {
        p.open(conn);
        p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
        tune(p);
        return p;
    }
}
