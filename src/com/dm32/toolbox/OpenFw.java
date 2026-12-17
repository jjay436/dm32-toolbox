package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/**
 * 开放固件码表（OpenGD77 / qdmr 布局）的共用引擎 —— OpenDMR 和 RadioFoundry 用的是同一套码表。
 *
 * 平铺映像：EEPROM 段在 0，信道 1–128 在 0x3790，每条 56 字节；flash 段在 +0x20000，
 * 从第 129 条起每 128 条一个 bank，bank 前面 16 字节是「哪几条在用」位图
 * （bank0 位图 0x3780，其它 bank 头 = 0x20000+0x7B1B0+(bank-1)*(16+128*56)）。
 *
 * 两族的差别只有两处，都收在 kind 里：
 *   OPENDMR    —— 基址 0（映像就在数据 flash 开头）；模式用 `mode` 字节 + 0x25 的 0xA0|n 标记，
 *                  能分 AM/USB/LSB 和 P25/NXDN/M17/YSF/D-STAR。
 *   RADIOFOUNDRY —— 基址由调用方探测（DM-32UV = 0x700000，只在线上加）；模式只有 FM/DMR（0x18 = 0/1），
 *                  0x25 那字节是 SFR-A，不能当作模式标记动它。
 *
 * 记录字段（两族一致）：名字 0..15、rx 0x10、tx 0x14（BCD，10 Hz）、功率 0x19、静噪 0x37、
 * 收发亚音 0x20/0x22、色码 0x2C 低 4 位、联系 0x2E、时隙 0x31 的 0x40、带宽 0x33 的 0x02（25 kHz）。
 */
public final class OpenFw {
    public static final int CH_SIZE = 56, BANK = 128, BANKS = 8;
    public static final int EE = 0x00000, FL = 0x20000;

    public static final int KIND_OPENDMR = 1, KIND_RF = 2;

    static final int F_NAME = 0, F_RX = 0x10, F_TX = 0x14, F_MODE = 0x18, F_POWER = 0x19,
            F_RX_TONE = 0x20, F_TX_TONE = 0x22, F_ODMODE = 0x25, F_CC = 0x2C,
            F_CONTACT = 0x2E, F_RXLIST = 0x2B, F_TS = 0x31, F_BW = 0x33, F_SQL = 0x37;

    /** OpenDMR 的模式表：后者是它的扩展，靠 0x25 的 0xA0|n 记下来。 */
    public static final String[] OD_MODES = {"FM", "DMR", "P25", "NXDN", "M17", "YSF", "D-STAR", "AM", "USB", "LSB"};
    static final int[] OD_DIGITAL = {0, 1, 1, 1, 1, 1, 1, 0, 0, 0};
    static final int[] OD_TAG = {0, 0, 0xA4, 0xA5, 0xA6, 0xA7, 0xA8, 0xA1, 0xA2, 0xA3};

    /** RadioFoundry 只有两种模式，0x18 = 0/1。 */
    public static final String[] RF_MODES = {"FM", "DMR"};

    public static String[] modes(int kind) { return kind == KIND_RF ? RF_MODES : OD_MODES; }

    /** 这个模式算不算数字模式（数字才显示色码/时隙/联系人那一组）。 */
    public static boolean digital(int kind, int mode) {
        if (kind == KIND_RF) return mode == 1;
        return mode >= 0 && mode < OD_DIGITAL.length && OD_DIGITAL[mode] == 1;
    }

    public interface Progress { void at(int done, int total); }

    public static final class Ch {
        public int kind, number, addr;
        public String name = "";
        public int rxHz, txHz;
        public int mode;                    // modes(kind) 的下标
        public int colour, slot = 1, power, squelch;
        public boolean wide, rxOnly;
        public int tot;                 // 发射限时（秒），记录里是 ×15
        public int contact, rxList, aprs;
        public boolean allSkip, zoneSkip, vox;
        public String rxTone = "", txTone = "";
        // 网站编辑器还认的这些（records.js 的 decodeChannel；只有 RadioFoundry 记录有把握，OpenDMR 那一族不动）
        public int dmrId;               // 0x26 位 7 + 0x27..0x29，0 = 用整机 ID
        public boolean noBeep, noEco, dmo, roam, sfr, toneBurst, acceptBadCrc, useLocation;
        public int aliasTs1, aliasTs2;   // 0 关 / 1 APRS / 2 文本 / 3 两者（0x30）
        public int sfrA, sfrB;          // 0x25 / 0x2A（SFR 的位都在这里）
        public double lat, lon;
        public byte[] raw = new byte[CH_SIZE];

        public Ch copy() {
            Ch c = new Ch();
            c.kind = kind; c.number = number; c.addr = addr; c.name = name;
            c.rxHz = rxHz; c.txHz = txHz; c.mode = mode; c.colour = colour; c.slot = slot;
            c.power = power; c.squelch = squelch; c.wide = wide; c.rxOnly = rxOnly; c.tot = tot;
            c.contact = contact; c.rxList = rxList; c.aprs = aprs;
            c.allSkip = allSkip; c.zoneSkip = zoneSkip; c.vox = vox;
            c.rxTone = rxTone; c.txTone = txTone;
            c.dmrId = dmrId; c.noBeep = noBeep; c.noEco = noEco; c.dmo = dmo; c.roam = roam;
            c.sfr = sfr; c.toneBurst = toneBurst; c.acceptBadCrc = acceptBadCrc; c.useLocation = useLocation;
            c.aliasTs1 = aliasTs1; c.aliasTs2 = aliasTs2; c.sfrA = sfrA; c.sfrB = sfrB;
            c.lat = lat; c.lon = lon;
            c.raw = raw.clone();
            return c;
        }

        public String modeName() {
            String[] m = modes(kind);
            return m[Math.max(0, Math.min(mode, m.length - 1))];
        }

        public String freqText() { return String.format("%.5f / %.5f", rxHz / 1e6, txHz / 1e6); }
    }

    // ---- 地址：映像内偏移；线上地址 = 基址 + 这里的值 --------------------------------------
    public static int headerAddr(int bank) {
        if (bank == 0) return EE + 0x3780;
        return FL + 0x7B1B0 + (bank - 1) * (16 + BANK * CH_SIZE);
    }

    public static int channelAddr(int number) {
        int index = number - 1;
        if (index < BANK) return EE + 0x3790 + index * CH_SIZE;
        index -= BANK;
        return FL + 0x7B1C0 + 16 * (index / BANK) + index * CH_SIZE;
    }

    public static byte[] readSector(Port p, int addr) throws FlashError {
        return new DebugLink(p, 3000).cpsRead(1, addr & ~0xFFF, 4096, 3);
    }

    // ---- 读信道表 ----------------------------------------------------------------------
    public static List<Ch> list(Port p, int kind, int base, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        List<Ch> out = new ArrayList<>();
        int[][] heads = new int[BANKS][];
        int total = 0;
        for (int b = 0; b < BANKS; b++) {
            byte[] h = dl.cpsRead(1, base + headerAddr(b), 16, 2);
            if (h == null || h.length < 16) { heads[b] = null; continue; }
            heads[b] = new int[16];
            for (int i = 0; i < 16; i++) heads[b][i] = h[i] & 0xFF;
            for (int i = 0; i < BANK; i++) if (((heads[b][i / 8] >> (i % 8)) & 1) != 0) total++;
        }
        if (total == 0) return out;
        if (cb != null) cb.at(0, total);
        int done = 0, number = 0;
        for (int b = 0; b < BANKS; b++) {
            if (heads[b] == null) { number += BANK; continue; }
            for (int i = 0; i < BANK; i++) {
                number++;
                if (((heads[b][i / 8] >> (i % 8)) & 1) == 0) continue;
                byte[] rec = dl.cpsRead(1, base + channelAddr(number), CH_SIZE, 3);
                if (rec == null || rec.length < CH_SIZE) continue;
                Ch c = decode(kind, number, rec, base);
                if (c != null) out.add(c);
                if (cb != null) cb.at(++done, total);
            }
        }
        return out;
    }

    public static Ch decode(int kind, int number, byte[] rec, int base) {
        int rx = Codeplug.getFreq(rec, F_RX), tx = Codeplug.getFreq(rec, F_TX);
        if (rx <= 0 || tx <= 0) return null;            // 频率解不出来的记录等于没有

        Ch c = new Ch();
        c.kind = kind;
        c.number = number;
        c.addr = base + channelAddr(number);
        c.name = Text.decode(rec, F_NAME, 16);
        c.rxHz = rx;
        c.txHz = tx;
        int digital = rec[F_MODE] & 0xFF, od = rec[F_ODMODE] & 0xFF;
        if (kind == KIND_RF) {
            c.mode = digital == 1 ? 1 : 0;
        } else if (digital != 0) {
            c.mode = od == 0xA4 ? 2 : od == 0xA5 ? 3 : od == 0xA6 ? 4 : od == 0xA7 ? 5 : od == 0xA8 ? 6 : 1;
        } else {
            int idx = (od ^ 0xA0) & 0xFF;
            c.mode = (idx >= 1 && idx <= 3) ? 7 + (idx - 1) : 0;
        }
        c.colour = rec[F_CC] & 0x0F;
        c.slot = (rec[F_TS] & 0x40) != 0 ? 2 : 1;
        c.wide = (rec[F_BW] & 0x02) != 0;
        c.rxOnly = (rec[F_BW] & 0x04) != 0;
        c.power = rec[F_POWER] & 0xFF;
        int sq = rec[F_SQL] & 0xFF;
        c.squelch = sq <= 21 ? sq : 10;
        c.tot = (rec[0x1B] & 0xFF) * 15;
        c.contact = (rec[F_CONTACT] & 0xFF) | ((rec[F_CONTACT + 1] & 0xFF) << 8);
        c.rxList = rec[F_RXLIST] & 0xFF;
        c.aprs = rec[0x2D] & 0xFF;
        int f4 = rec[F_BW] & 0xFF;
        c.allSkip = (f4 & 0x10) != 0;
        c.zoneSkip = (f4 & 0x20) != 0;
        c.vox = (f4 & 0x40) != 0;
        c.rxTone = Codeplug.toneText(rec, F_RX_TONE);
        c.txTone = Codeplug.toneText(rec, F_TX_TONE);
        int l1 = rec[0x26] & 0xFF, f1 = rec[0x30] & 0xFF, b2 = rec[0x2A] & 0xFF;
        c.dmrId = (l1 & 0x80) != 0 ? (((rec[0x27] & 0xFF) << 16) | ((rec[0x28] & 0xFF) << 8) | (rec[0x29] & 0xFF)) : 0;
        c.noBeep = (l1 & 0x40) != 0;
        c.noEco = (l1 & 0x20) != 0;
        c.useLocation = (l1 & 0x08) != 0;
        c.dmo = (l1 & 0x04) != 0;
        c.sfr = (l1 & 0x02) != 0;
        c.roam = (l1 & 0x01) != 0;
        c.aliasTs1 = f1 & 0x03;
        c.aliasTs2 = (f1 >> 2) & 0x03;
        c.lat = coord(rec[0x1D], rec[0x1C], rec[0x1A]);
        c.lon = coord(rec[0x24], rec[0x1F], rec[0x1E]);
        c.sfrA = rec[0x25] & 0xFF;
        c.sfrB = b2 & ~0x70;
        c.toneBurst = b2 != 0xFF && (b2 & 0x40) != 0;
        c.acceptBadCrc = (b2 & 0x30) == 0x20;
        c.raw = rec.clone();
        return c;
    }

    // ---- 坐标：fields.js getCoord / coordBytes（度 + 万分位，最高位是符号）------------------------
    static double coord(int hi, int mid, int lo) {
        int v = ((hi & 0xFF) << 16) | ((mid & 0xFF) << 8) | (lo & 0xFF);
        int deg = (v >> 15) & 0xFF;
        int frac = Math.min(v & 0x7FFF, 9999);
        double x = deg + frac / 10000.0;
        return (v & 0x800000) != 0 ? -x : x;
    }

    static int[] coordBytes(double x) {
        double a = Math.min(Math.abs(x), 255.9999);
        int deg = (int) Math.floor(a);
        int frac = (int) Math.round((a - deg) * 10000);
        if (frac > 9999) { deg++; frac = 0; }
        int v = (x < 0 ? 0x800000 : 0) | (deg << 15) | frac;
        return new int[]{(v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF};
    }

    /**
     * 把 Ch 里所有字段写进 raw —— 位定义逐条照抄 records.js 的 encodeChannel。
     * OpenDMR（kind 1）那一族 0x26/0x2A/0x30 是它自己的布局，只写有把握的核心字段；
     * RadioFoundry（kind 2）才写 DMR ID / 别名 / 定位 / SFR。返回错误提示，null = 成功。
     */
    public static String encode(Ch c) {
        byte[] b = c.raw;
        String[] names = modes(c.kind);
        if (c.mode < 0 || c.mode >= names.length) return "模式越界";
        String nmS = c.name == null ? "" : c.name.trim();
        if (nmS.isEmpty()) return "名称不能为空";
        byte[] nm = Text.encode(nmS);
        if (nm.length == 0) return "名称不能为空";
        if (nm.length > 16) return Text.tooLong(nm.length, 16);
        if (c.rxHz <= 0 || c.txHz <= 0) return "收发频率都要填";
        if (c.power < 0 || c.power > 255) return "功率是 0–255 的字节";
        if (c.squelch < 0 || c.squelch > 21) return "静噪 0–21";
        if (c.tot < 0 || c.tot > 3825) return "发射限时 0–3825 秒（记录里按 15 秒一步）";
        if (c.colour < 0 || c.colour > 15) return "色码 0–15";
        if (c.slot != 1 && c.slot != 2) return "时隙只有 1 或 2";
        if (c.contact < 0 || c.contact > 65535) return "联系人号 0–65535";
        if (c.rxList < 0 || c.rxList > 255) return "接收组号 0–255";
        if (c.aprs < 0 || c.aprs > 255) return "APRS 号 0–255";
        int rt = Codeplug.toneWord(c.rxTone), tt = Codeplug.toneWord(c.txTone);
        if (rt < 0 || tt < 0) return "亚音写错了（103.5 / D023N / 留空）";

        for (int i = 0; i < 16; i++) b[F_NAME + i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        Codeplug.putFreq(b, F_RX, c.rxHz);
        Codeplug.putFreq(b, F_TX, c.txHz);
        if (c.kind == KIND_RF) {
            b[F_MODE] = (byte) (c.mode == 1 ? 1 : 0);
            b[F_ODMODE] = (byte) c.sfrA;                  // RadioFoundry 的 0x25 是 SFR-A
        } else {
            b[F_MODE] = (byte) OD_DIGITAL[c.mode];
            b[F_ODMODE] = (byte) OD_TAG[c.mode];          // OpenDMR 的 0x25 是模式标记
        }
        b[F_POWER] = (byte) c.power;
        b[0x1B] = (byte) Math.min(255, (c.tot + 14) / 15);
        b[F_CC] = (byte) ((b[F_CC] & 0xF0) | (c.colour & 0x0F));
        b[F_TS] = (byte) (c.slot == 2 ? (b[F_TS] | 0x40) : (b[F_TS] & ~0x40));
        b[F_RX_TONE] = (byte) rt;
        b[F_RX_TONE + 1] = (byte) (rt >> 8);
        b[F_TX_TONE] = (byte) tt;
        b[F_TX_TONE + 1] = (byte) (tt >> 8);
        b[F_BW] = (byte) ((b[F_BW] & ~0x76) | (c.wide ? 0x02 : 0) | (c.rxOnly ? 0x04 : 0)
                | (c.allSkip ? 0x10 : 0) | (c.zoneSkip ? 0x20 : 0) | (c.vox ? 0x40 : 0));
        b[F_SQL] = (byte) c.squelch;
        b[F_CONTACT] = (byte) c.contact;
        b[F_CONTACT + 1] = (byte) (c.contact >> 8);
        b[F_RXLIST] = (byte) c.rxList;
        b[0x2D] = (byte) c.aprs;

        if (c.kind == KIND_RF) {
            int l1 = b[0x26] & 0xFF;
            l1 = (l1 & ~0xEF) | (c.dmrId != 0 ? 0x80 : 0) | (c.noBeep ? 0x40 : 0) | (c.noEco ? 0x20 : 0)
                    | (c.useLocation ? 0x08 : 0) | (c.dmo ? 0x04 : 0) | (c.sfr ? 0x02 : 0) | (c.roam ? 0x01 : 0);
            b[0x26] = (byte) l1;
            if (c.dmrId != 0) {
                if (c.dmrId < 1 || c.dmrId > 16776415) return "信道 DMR ID 要在 1–16776415";
                b[0x27] = (byte) ((c.dmrId >> 16) & 0xFF);
                b[0x28] = (byte) ((c.dmrId >> 8) & 0xFF);
                b[0x29] = (byte) (c.dmrId & 0xFF);
            } else if ((b[0x27] & 0xFF) != 0x00 || (b[0x28] & 0xFF) != 0x16 || (b[0x29] & 0xFF) != 0x00) {
                b[0x27] = 0x00; b[0x28] = 0x16; b[0x29] = 0x00;
            }
            b[0x30] = (byte) ((b[0x30] & ~0x0F) | (c.aliasTs1 & 3) | ((c.aliasTs2 & 3) << 2));
            b[0x2A] = (byte) ((c.sfrB & 0x8F) | (c.toneBurst ? 0x40 : 0) | (c.acceptBadCrc ? 0x20 : 0));
            double oldLat = coord(b[0x1D], b[0x1C], b[0x1A]), oldLon = coord(b[0x24], b[0x1F], b[0x1E]);
            if (Math.abs(oldLat - c.lat) > 0.00005 || Math.abs(oldLon - c.lon) > 0.00005) {
                int[] ah = coordBytes(c.lat), oh = coordBytes(c.lon);
                b[0x1D] = (byte) ah[0]; b[0x1C] = (byte) ah[1]; b[0x1A] = (byte) ah[2];
                b[0x24] = (byte) oh[0]; b[0x1F] = (byte) oh[1]; b[0x1E] = (byte) oh[2];
            }
        }
        c.name = nmS;
        return null;
    }

    /** 只改名称/收发频率/收发亚音/模式/色码/时隙/带宽，其余位原样保留。返回错误提示，null = 成功。 */
    public static String apply(Ch c, String name, String rxMhz, String txMhz, int mode,
                               String colour, int slot, boolean wide, String rxTone, String txTone) {
        String[] names = modes(c.kind);
        if (mode < 0 || mode >= names.length) return "模式越界";
        byte[] b = c.raw;
        byte[] nm = Text.encode(name);
        if (nm.length == 0) return "名称不能为空";
        if (nm.length > 16) return Text.tooLong(nm.length, 16);
        int rx = Codeplug.mhzToHz(rxMhz), tx = Codeplug.mhzToHz(txMhz);
        if (rx < 0) return "接收频率写错了（要 MHz）";
        if (tx < 0) return "发射频率写错了（要 MHz）";
        int rt = Codeplug.toneWord(rxTone), tt = Codeplug.toneWord(txTone);
        if (rt < 0 || tt < 0) return "亚音写错了（103.5 / D023N / 留空）";
        int cc = 0;
        if (colour != null && !colour.trim().isEmpty()) {
            try { cc = Integer.parseInt(colour.trim()); } catch (NumberFormatException e) { return "色码要填 0–15 的数字"; }
            if (cc < 0 || cc > 15) return "色码要填 0–15 的数字";
        }

        for (int i = 0; i < 16; i++) b[F_NAME + i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        Codeplug.putFreq(b, F_RX, rx);
        Codeplug.putFreq(b, F_TX, tx);
        if (c.kind == KIND_RF) {
            b[F_MODE] = (byte) (mode == 1 ? 1 : 0);       // 0x25 是 SFR-A，别动
        } else {
            b[F_MODE] = (byte) OD_DIGITAL[mode];
            b[F_ODMODE] = (byte) OD_TAG[mode];
        }
        b[F_CC] = (byte) ((b[F_CC] & 0xF0) | cc);
        b[F_TS] = (byte) (slot == 2 ? (b[F_TS] | 0x40) : (b[F_TS] & ~0x40));
        b[F_BW] = (byte) (wide ? (b[F_BW] | 0x02) : (b[F_BW] & ~0x02));
        b[F_RX_TONE] = (byte) rt;
        b[F_RX_TONE + 1] = (byte) (rt >> 8);
        b[F_TX_TONE] = (byte) tt;
        b[F_TX_TONE + 1] = (byte) (tt >> 8);
        c.mode = mode;
        return null;
    }

    /**
     * 网页端那一整排字段的入口：把参数塞进 Ch，再交给 encode 一次写完
     * （功率 0x19、TOT 0x1B、0x33 的五个位、静噪 0x37、联系 0x2E、接收组 0x2B、APRS 0x2D，位定义见 records.js）。
     */
    public static String applyFull(Ch c, String name, String rxMhz, String txMhz, int mode, String colour,
                                   int slot, boolean wide, String rxTone, String txTone,
                                   int power, int squelch, int totSec, boolean rxOnly, boolean allSkip,
                                   boolean zoneSkip, boolean vox, int contact, int rxList, int aprs) {
        int rx = Codeplug.mhzToHz(rxMhz), tx = Codeplug.mhzToHz(txMhz);
        if (rx <= 0) return "接收频率写错了（要 MHz）";
        if (tx <= 0) return "发射频率写错了（要 MHz）";
        int cc = 0;
        if (colour != null && !colour.trim().isEmpty()) {
            try { cc = Integer.parseInt(colour.trim()); } catch (NumberFormatException e) { return "色码要填 0–15 的数字"; }
            if (cc < 0 || cc > 15) return "色码要填 0–15 的数字";
        }
        c.name = name;
        c.rxHz = rx;
        c.txHz = tx;
        c.mode = mode;
        c.colour = cc;
        c.slot = slot;
        c.wide = wide;
        c.rxTone = rxTone == null ? "" : rxTone.trim();
        c.txTone = txTone == null ? "" : txTone.trim();
        c.power = power;
        c.squelch = squelch;
        c.tot = totSec;
        c.rxOnly = rxOnly;
        c.allSkip = allSkip;
        c.zoneSkip = zoneSkip;
        c.vox = vox;
        c.contact = contact;
        c.rxList = rxList;
        c.aprs = aprs;
        return encode(c);
    }

    /** 读整扇区 → 贴进这 56 字节 → 写回 → 回读逐字节比对（地址已带基址）。 */
    public static void write(Port p, Ch c, byte[] record) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        int sector = c.addr & ~0xFFF;
        int off = c.addr - sector;
        byte[] page = dl.cpsRead(1, sector, 4096, 3);
        if (page == null || page.length < 4096) {
            throw new FlashError("读不到这条信道所在的扇区 0x" + Integer.toHexString(sector));
        }
        System.arraycopy(record, 0, page, off, CH_SIZE);
        if (!dl.writeSector(sector, page)) {
            throw new FlashError("电台拒绝了写入（扇区 0x" + Integer.toHexString(sector) + "）");
        }
        byte[] back = dl.cpsRead(1, c.addr, CH_SIZE, 3);
        if (back == null || back.length < CH_SIZE) throw new FlashError("回读失败");
        for (int i = 0; i < CH_SIZE; i++) {
            if (back[i] != record[i]) {
                throw new FlashError("回读不一致：偏移 " + i + " 写 " + String.format("%02X", record[i])
                        + " 读 " + String.format("%02X", back[i]));
            }
        }
    }
}
