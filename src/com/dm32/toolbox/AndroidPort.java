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

    @Override public byte[] readExact(int n, int timeoutMs) {
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + timeoutMs;
        byte[] buf = new byte[Math.max(n, 1)];
        while (acc.size() < n) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            int want = Math.min(buf.length, n - acc.size());
            int got;
            try {
                got = port.read(buf, want, (int) Math.min(left, 100));
            } catch (Exception e) {
                break;
            }
            if (got > 0) acc.write(buf, 0, got);
        }
        return acc.toByteArray();
    }

    @Override public void resetInput() {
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
