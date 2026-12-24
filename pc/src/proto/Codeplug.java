package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/**
 * DM-32UV 原厂/中文优化系固件的信道表（docs/spec/dm32-stock-codeplug.md，移植自站点 codeplug/stock_baofeng.js）。
 *
 * 数据 flash 里从 0x1000 到 0xC9000 都是 4 KB 一页，每页最后一个字节是「这块是什么」；
 * 频道块 = 0x12：页首 u16 是条数，记录从 0x10 开始，每条 48 字节。
 *
 * 只动四样东西：名称、接收频率、发射频率、收发亚音。其余字节原样保留——
 * 功率/带宽/色码/时隙的位定义没有独立验证过，宁可不动。
 */
public final class Codeplug {
    public static final int PAGES_START = 0x1000, PAGES_END = 0xC9000, PAGE = 0x1000;
    public static final int BLK_CHANNELS = 0x12;
    public static final int CH = 0x30;

    public static final class Channel {
        public int index;            // 第几条（0 起）
        public String name = "";
        public int rxHz, txHz;
        public String rxTone = "", txTone = "";
        public boolean dmr;
        public int pageAddr;         // 所在页地址
        public int recOff;           // 记录在页内的偏移
        public byte[] raw;           // 原始 48 字节

        public String freqText() {
            return String.format("%.5f / %.5f", rxHz / 1e6, txHz / 1e6);
        }
    }

    public static final class Table {
        public int pageAddr;
        public byte[] page;          // 4 KB
        public final List<Channel> channels = new ArrayList<>();
    }

    // ---- 频率：8 位 BCD，单位 10 Hz -------------------------------------------------
    static int bcdToInt(int w) {
        int v = 0;
        for (int i = 7; i >= 0; i--) {
            int d = (w >>> (4 * i)) & 0xF;
            if (d > 9) return -1;
            v = v * 10 + d;
        }
        return v;
    }

    static int intToBcd(int v, int digits) {
        int w = 0;
        for (int i = 0; i < digits; i++) {
            w |= (v % 10) << (4 * i);
            v /= 10;
        }
        return w;
    }

    static int getFreq(byte[] b, int off) {
        int w = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
        int v = bcdToInt(w);
        return v <= 0 ? 0 : v * 10;
    }

    static void putFreq(byte[] b, int off, int hz) {
        int w = intToBcd(Math.round(hz / 10f), 8);
        b[off] = (byte) w;
        b[off + 1] = (byte) (w >>> 8);
        b[off + 2] = (byte) (w >>> 16);
        b[off + 3] = (byte) (w >>> 24);
    }

    // ---- 亚音：CTCSS 四位 BCD 十分之一 Hz；DCS = 0x8000 | 三位 BCD --------------------
    static String toneText(byte[] b, int off) {
        int v = (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
        if (v == 0xFFFF || v == 0) return "";
        if ((v & 0x8000) != 0) {
            int d1 = (v >> 8) & 0xF, d2 = (v >> 4) & 0xF, d3 = v & 0xF;
            if (d1 > 7 || d2 > 7 || d3 > 7) return "";
            return "D" + d1 + d2 + d3 + "N";
        }
        int t = 0;
        for (int i = 3; i >= 0; i--) {
            int d = (v >> (4 * i)) & 0xF;
            if (d > 9) return "";
            t = t * 10 + d;
        }
        if (t < 300 || t > 3000) return "";
        return String.format("%.1f", t / 10.0);
    }

    /** 返回 16 位字；解析不了就返回 -1。 */
    static int toneWord(String s) {
        if (s == null) return 0xFFFF;
        s = s.trim().toUpperCase();
        if (s.isEmpty()) return 0xFFFF;
        if (s.startsWith("D")) {
            String digits = s.substring(1).replaceAll("[^0-9]", "");
            if (digits.length() != 3) return -1;
            int v = 0x8000;
            for (int i = 0; i < 3; i++) {
                int d = digits.charAt(i) - '0';
                if (d > 7) return -1;
                v |= d << (4 * (2 - i));
            }
            return v;
        }
        try {
            double hz = Double.parseDouble(s);
            int tenths = (int) Math.round(hz * 10);
            if (tenths < 300 || tenths > 3000) return -1;
            return intToBcd(tenths, 4);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---- 解析 ----------------------------------------------------------------------
    public interface Progress { void at(int done, int total); }

    public static byte[] readAll(Port p, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        int size = PAGES_END - PAGES_START;
        byte[] out = new byte[size];
        int done = 0;
        while (done < size) {
            int n = Math.min(32768, size - done);
            byte[] part = dl.cpsReadBig(1, PAGES_START + done, n, 3);
            if (part == null || part.length == 0) {
                if (done == 0) throw new FlashError(I18n.t("s0599","电台拒绝读信道区（CPS 区 1）。这版固件可能没开 CPS 读。"));
                break;      // 读到哪算哪
            }
            int use = Math.min(part.length, n);
            System.arraycopy(part, 0, out, done, use);
            done += use;
            if (cb != null) cb.at(done, size);
        }
        if (done < size) {
            byte[] cut = new byte[done];
            System.arraycopy(out, 0, cut, 0, done);
            return cut;
        }
        return out;
    }

    /** 从整段数据里找频道块所在页，并解析记录。没找到返回 null。 */
    public static Table parse(byte[] flash) {
        for (int a = 0; a + PAGE <= flash.length; a += PAGE) {
            int id = flash[a + PAGE - 1] & 0xFF;
            if (id == 0x00 || id == 0xFF || id != BLK_CHANNELS) continue;
            Table t = new Table();
            t.pageAddr = PAGES_START + a;
            t.page = new byte[PAGE];
            System.arraycopy(flash, a, t.page, 0, PAGE);
            int n = (t.page[0] & 0xFF) | ((t.page[1] & 0xFF) << 8);
            int max = (PAGE - 1 - 0x10) / CH;
            for (int i = 0; i < Math.min(n, max); i++) {
                int off = 0x10 + i * CH;
                Channel c = new Channel();
                c.index = i;
                c.pageAddr = t.pageAddr;
                c.recOff = off;
                c.raw = new byte[CH];
                System.arraycopy(t.page, off, c.raw, 0, CH);
                c.name = Text.decode(t.page, off, 16);
                c.rxHz = getFreq(t.page, off + 0x10);
                c.txHz = getFreq(t.page, off + 0x14);
                c.dmr = (t.page[off + 0x18] & 0x10) != 0;
                c.rxTone = toneText(t.page, off + 0x21);
                c.txTone = toneText(t.page, off + 0x23);
                if (c.rxHz == 0 && c.txHz == 0) continue;
                t.channels.add(c);
            }
            return t;
        }
        return null;
    }

    // ---- 改一条 --------------------------------------------------------------------
    /** 只改名称/收发频率/收发亚音，其余位原样。返回错误提示，null = 成功。 */
    public static String apply(Table t, Channel c, String name, String rxMhz, String txMhz,
                               String rxTone, String txTone) {
        byte[] b = t.page;
        int off = c.recOff;
        byte[] nm = Text.encode(name);
        if (nm.length == 0) return I18n.t("s0600","名称不能为空");
        if (nm.length > 16) return Text.tooLong(nm.length, 16);
        int rx = mhzToHz(rxMhz), tx = mhzToHz(txMhz);
        if (rx < 0) return I18n.t("s0601","接收频率写错了（要 MHz，例如 145.500）");
        if (tx < 0) return I18n.t("s0602","发射频率写错了（要 MHz，例如 145.500）");
        int rt = toneWord(rxTone), tt = toneWord(txTone);
        if (rt < 0) return I18n.t("s0603","接收亚音写错了（例如 103.5 或 D023N，留空表示无）");
        if (tt < 0) return I18n.t("s0604","发射亚音写错了（例如 103.5 或 D023N，留空表示无）");

        for (int i = 0; i < 16; i++) b[off + i] = (byte) (i < nm.length ? nm[i] : 0);
        putFreq(b, off + 0x10, rx);
        putFreq(b, off + 0x14, tx);
        b[off + 0x21] = (byte) rt;
        b[off + 0x22] = (byte) (rt >> 8);
        b[off + 0x23] = (byte) tt;
        b[off + 0x24] = (byte) (tt >> 8);
        return null;
    }

    static int mhzToHz(String s) {
        if (s == null || s.trim().isEmpty()) return -1;
        try {
            double mhz = Double.parseDouble(s.trim());
            int hz = (int) Math.round(mhz * 1e6);
            if (hz < 30_000_000 || hz > 1_000_000_000) return -1;
            return hz;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 把整页写回去（4 KB = 一个 CPS 扇区），然后回读校验。 */
    public static void writeBack(Port p, Table t) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        if (!dl.writeSector(t.pageAddr, t.page)) {
            throw new FlashError(I18n.t("s0605","电台拒绝了写入（扇区 0x") + Integer.toHexString(t.pageAddr) + "）");
        }
        byte[] back = dl.cpsReadBig(1, t.pageAddr, PAGE, 3);
        if (back == null || back.length < PAGE) throw new FlashError(I18n.t("s0606","回读失败，无法确认写进去了"));
        for (int i = 0; i < PAGE; i++) {
            if (back[i] != t.page[i]) {
                throw new FlashError(I18n.t("s0607","回读校验不符：偏移 0x") + Integer.toHexString(i)
                        + I18n.t("s0608"," 写的是 ") + String.format("%02X", t.page[i]) + I18n.t("s0609","，读回来是 ") + String.format("%02X", back[i]));
            }
        }
    }

    /**
     * 整表导入用的版本：这一页在电台里本来就一样就不写（返回 false）。
     * 变了才整页写 + 回读校验（返回 true）。
     */
    public static boolean writeBackIfChanged(Port p, Table t) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        byte[] cur = dl.cpsReadBig(1, t.pageAddr, PAGE, 3);
        if (cur != null && cur.length >= PAGE) {
            boolean same = true;
            for (int i = 0; i < PAGE; i++) {
                if (cur[i] != t.page[i]) { same = false; break; }
            }
            if (same) return false;
        }
        writeBack(p, t);
        return true;
    }
}
