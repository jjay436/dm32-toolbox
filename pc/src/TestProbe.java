package com.dm32.toolbox;

import com.dm32.toolbox.I18n;
import com.fazecast.jSerialComm.SerialPort;
import java.io.*;

/**
 * 独立探测程序：把 COM 口上「每种请求电台到底回什么字节」原样记下来。
 * 只读、不写电台，安全。结果写到桌面 DM32-PC\probe.txt。
 * 用法：java -jar probe.jar [COM3]
 */
public class TestProbe {

    static PrintWriter w;
    static SerialPort p;

    static void log(String s) {
        System.out.println(s);
        if (w != null) { w.println(s); w.flush(); }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x ", x));
        return sb.toString().trim();
    }

    static class Mini implements Port {
        final SerialPort sp;
        Mini(SerialPort sp) { this.sp = sp; }
        public void write(byte[] b) throws FlashError {
            int rc = sp.writeBytes(b, b.length);
            if (rc < 0) throw new FlashError("write rc=" + rc);
        }
        public byte[] readExact(int n, int ms) {
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            byte[] tmp = new byte[1024];
            long end = System.currentTimeMillis() + ms;
            while (acc.size() < n) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                int got = sp.readBytes(tmp, Math.min(tmp.length, n - acc.size()));
                if (got > 0) acc.write(tmp, 0, got);
            }
            return acc.toByteArray();
        }
        public void resetInput() {
            try { sp.flushIOBuffers(); } catch (Throwable ignored) { }
        }
        public boolean setBaud(int b) {
            try { return sp.setBaudRate(b); } catch (Throwable t) { return false; }
        }
    }

    /** 收 waitMs 毫秒内所有字节（不发东西时用来听电台有没有主动说话）。 */
    static String listen(int waitMs) {
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        byte[] tmp = new byte[512];
        long end = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < end) {
            int got = p.readBytes(tmp, tmp.length);
            if (got > 0) acc.write(tmp, 0, got);
        }
        byte[] b = acc.toByteArray();
        return b.length == 0 ? I18n.t("s0116","(安静)") : b.length + "B: " + hex(b);
    }

    static String raw(String label, byte[] req, int waitMs) {
        try {
            p.flushIOBuffers();
            int rc = p.writeBytes(req, req.length);
            if (rc < 0) return label + I18n.t("s0568"," -> 写失败 rc=") + rc;
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            byte[] tmp = new byte[512];
            long end = System.currentTimeMillis() + waitMs;
            while (System.currentTimeMillis() < end) {
                int got = p.readBytes(tmp, tmp.length);
                if (got > 0) acc.write(tmp, 0, got);
            }
            byte[] b = acc.toByteArray();
            return label + " -> " + (b.length == 0 ? I18n.t("s0117","(无回应)") : b.length + "B: " + hex(b));
        } catch (Throwable t) {
            return label + I18n.t("s0569"," -> 异常 ") + t;
        }
    }

    /** 逐字节慢发（有的固件要字节间隔，一次 8 字节会整条丢）。 */
    static String slow(String label, byte[] req, int gapMs, int waitMs) {
        try {
            p.flushIOBuffers();
            for (byte b : req) {
                p.writeBytes(new byte[]{b}, 1);
                Thread.sleep(gapMs);
            }
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            byte[] tmp = new byte[512];
            long end = System.currentTimeMillis() + waitMs;
            while (System.currentTimeMillis() < end) {
                int got = p.readBytes(tmp, tmp.length);
                if (got > 0) acc.write(tmp, 0, got);
            }
            byte[] b = acc.toByteArray();
            return label + " -> " + (b.length == 0 ? I18n.t("s0117","(无回应)") : b.length + "B: " + hex(b));
        } catch (Throwable t) {
            return label + I18n.t("s0569"," -> 异常 ") + t;
        }
    }

    static void dtr(boolean d, boolean r) {
        try { if (d) p.setDTR(); else p.clearDTR(); } catch (Throwable ignored) { }
        try { if (r) p.setRTS(); else p.clearRTS(); } catch (Throwable ignored) { }
    }

    public static void main(String[] args) throws Exception {
        String out = System.getProperty("user.home") + "\\Desktop\\DM32-PC\\probe.txt";
        w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(out), "UTF-8"), true);

        String name = args.length > 0 ? args[0] : "COM3";
        log(I18n.t("s0570","== 探测开始 ") + new java.util.Date() + " ==");
        log(I18n.t("s0571","端口 ") + name);

        p = SerialPort.getCommPort(name);
        p.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        p.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 200, 0);
        if (!p.openPort()) {
            log(I18n.t("s0118","打开失败 code=") + p.getLastErrorCode() + " @" + p.getLastErrorLocation());
            w.close();
            return;
        }
        log(I18n.t("s0119","打开 OK · 115200 8N1"));

        Mini m = new Mini(p);
        boolean[][] combos = {{false, false}, {true, true}, {true, false}, {false, true}};
        for (boolean[] c : combos) {
            dtr(c[0], c[1]);
            log("");
            log("=========== DTR=" + c[0] + " RTS=" + c[1] + " ===========");
            Thread.sleep(300);
            log(I18n.t("s0120","空闲监听 1.5s：") + listen(1500));
            log(raw(I18n.t("s0121","52 区9 @0 要64B"), new byte[]{0x52, 9, 0, 0, 0, 0, 0, 0x40}, 1500));
            log(raw(I18n.t("s0122","52 区1 @0x1000 要32B"), new byte[]{0x52, 1, 0, 0, 0x10, 0, 0, 0x20}, 1500));
            log(raw(I18n.t("s0123","52 区1 @0 要16B"), new byte[]{0x52, 1, 0, 0, 0, 0, 0, 0x10}, 1500));
            log(raw(I18n.t("s0124","57（单字节）"), new byte[]{0x57}, 900));
            log(raw("44 59 = 'DY'", new byte[]{0x44, 0x59}, 900));
            log(slow(I18n.t("s0125","52 区9 慢发（5ms/字节）"), new byte[]{0x52, 9, 0, 0, 0, 0, 0, 0x40}, 5, 1500));
            try {
                String v = new DebugLink(m, 1500).version();
                log("A5 5A VERSION -> " + (v == null ? "null" : v.replace("\r", "\\r").replace("\n", "\\n")));
            } catch (Throwable t) {
                log(I18n.t("s0572","A5 5A VERSION -> 异常: ") + t.getMessage());
            }
        }

        log("");
        log(I18n.t("s0126","== 探测结束 =="));
        try { p.closePort(); } catch (Throwable ignored) { }
        w.close();
    }
}
