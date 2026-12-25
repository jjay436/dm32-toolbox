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
        /** 用户动过这一条：整表同步只写 dirty 的，没动过的一个字节都不碰。 */
        public boolean dirty;
        /** 位图说这一条在用，可单读回来还是解不出频率：多半是读歪了，界面得说清楚，别当成空槽。 */
        public boolean bad;
        /** 界面上新加出来的一条：位图还没置位，写回时要先写记录再置位。 */
        public boolean added;
        /**
         * 这条的名字在电台里是 GB 编码存的（不是 UTF-8）：固件只认 3 字节 UTF-8，
         * GB 会一个字节一个字地画成乱码。读的时候已经就地改成 UTF-8，写回时必须一起写。
         */
        public boolean recode;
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
            c.added = added;
            c.recode = recode;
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

    // ---- 整机身份：呼号 / DMR ID（OpenDMR 源码 codeplug.c：ADDR_USER_CALLSIGN 0x00E0、ADDR_USER_DMRID 0x00E8）----
    public static final int ADDR_CALL = 0x00E0;
    public static final int ADDR_ID = 0x00E8;

    /** 8 字节 ASCII，0xFF 或 0 结尾。 */
    public static String readCall(Port p, int base) throws FlashError {
        byte[] b = new DebugLink(p, 3000).cpsRead(1, base + ADDR_CALL, 8, 2);
        if (b == null) throw new FlashError(I18n.t("s0849","读不到呼号（0x00E0）"));
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            int v = x & 0xFF;
            if (v == 0xFF || v == 0) break;
            sb.append(v >= 32 && v < 127 ? (char) v : '?');
        }
        return sb.toString().trim();
    }

    /** 4 字节大端 BCD（固件做的是 swap32(int_to_bcd(id))，落到 flash 上就是大端 BCD）。 */
    public static long readId(Port p, int base) throws FlashError {
        byte[] b = new DebugLink(p, 3000).cpsRead(1, base + ADDR_ID, 4, 2);
        if (b == null || b.length < 4) throw new FlashError(I18n.t("s0850","读不到 DMR ID（0x00E8）"));
        long v = 0;
        for (int i = 0; i < 4; i++) {
            int hi = (b[i] >> 4) & 0xF, lo = b[i] & 0xF;
            if (hi > 9 || lo > 9) return 0; // 全 0xFF / 空
            v = v * 100 + hi * 10 + lo;
        }
        return v;
    }

    static void bcd4(long id, byte[] out, int off) {
        for (int i = 3; i >= 0; i--) {
            int two = (int) (id % 100);
            id /= 100;
            out[off + i] = (byte) (((two / 10) << 4) | (two % 10));
        }
    }

    /**
     * 改呼号和 DMR ID：整扇区 0x0000 读回来、只动这 16 个字节、写回去、再回读比对。
     * 这一扇区里还有这台机器自己的设置，所以必须是「读—改—写」而不是「拼一页交上去」。
     */
    public static void writeUser(Port p, int base, String call, long id) throws FlashError {
        if (call != null && call.getBytes().length > 8) throw new FlashError(I18n.t("s0851","呼号最多 8 个字符"));
        DebugLink dl = new DebugLink(p, 3000);
        byte[] page = dl.cpsReadBig(1, base, 4096, 3);
        if (page == null || page.length < 4096) throw new FlashError(I18n.t("s0852","读不到 0x0000 扇区（改之前得先把它原样取回来）"));
        byte[] want = page.clone();
        if (call != null) {
            for (int i = 0; i < 8; i++) want[ADDR_CALL + i] = (byte) 0xFF;
            byte[] cb = call.trim().toUpperCase().getBytes();
            for (int i = 0; i < cb.length && i < 8; i++) want[ADDR_CALL + i] = cb[i];
        }
        if (id > 0) bcd4(id, want, ADDR_ID);
        boolean diff = false;
        for (int i = 0; i < 16; i++) if (want[ADDR_CALL + i] != page[ADDR_CALL + i]) { diff = true; break; }
        if (!diff) return;
        if (!putSector(dl, base, want)) throw new FlashError(I18n.t("s0605","电台拒绝了写入（扇区 0x") + Integer.toHexString(base) + "）");
        byte[] back = dl.cpsReadBig(1, base, 4096, 3);
        if (back == null || back.length < 4096) throw new FlashError(I18n.t("s0853","回读 0x0000 扇区失败"));
        for (int i = 0; i < 16; i++) {
            if (back[ADDR_CALL + i] != want[ADDR_CALL + i]) {
                throw new FlashError(I18n.t("s0854","回读不一致：0x") + Integer.toHexString(ADDR_CALL + i) + I18n.t("s0855"," 写 ")
                        + String.format("%02X", want[ADDR_CALL + i]) + I18n.t("s0856"," 读 ") + String.format("%02X", back[ADDR_CALL + i]));
            }
        }
    }

    public static byte[] readSector(Port p, int addr) throws FlashError {
        return new DebugLink(p, 3000).cpsReadBig(1, addr & ~0xFFF, 4096, 3);
    }

    // ---- 读信道表 ----------------------------------------------------------------------
    public static List<Ch> list(Port p, int kind, int base, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        List<Ch> out = new ArrayList<>();
        // 1–128 条这一段不靠「哪几条在用」的位图：位图偶尔会读歪一次，一歪就少几十条，
        // 而这一段总共才 7 KB，整段读回来本地切片更稳，耗时跟一条条问差不多。
        int banks = 1;
        for (int b = 1; b < BANKS; b++) if (bankUsed(dl, base, b)) banks++;
        final int cap = banks * BANK;
        if (cb != null) cb.at(0, cap);
        int[] done = {0};
        scanBank(dl, kind, base, 0, out, cb, done, cap);
        for (int b = 1; b < BANKS; b++) {
            if (!bankUsed(dl, base, b)) continue;
            scanBank(dl, kind, base, b, out, cb, done, cap);
        }
        if (cb != null) cb.at(cap, cap);
        fillMissed(dl, kind, base, out);
        return out;
    }

    /**
     * 整段读偶尔会错位：这 7 KB 是连着发的 28 个 256 字节请求，电台晚回一个包，
     * 后面切出来的记录就整段歪掉，界面上看着像「一阵空槽」。位图才是权威：
     * 位图说在用的，这里逐条单读补回来；单读还解不出的才标 bad，交给界面说「读歪了」。
     */
    static void fillMissed(DebugLink dl, int kind, int base, List<Ch> out) throws FlashError {
        java.util.Map<Integer, Ch> have = new java.util.HashMap<>();
        for (Ch c : out) have.put(c.number, c);
        for (int bank = 0; bank < BANKS; bank++) {
            byte[] bm;
            try { bm = bitmap(dl, base, bank); } catch (FlashError e) { continue; }
            if (bm == null || bm.length < 16) continue;
            boolean any = false;
            for (int i = 0; i < 16; i++) if (bm[i] != 0) { any = true; break; }
            if (!any) continue;
            for (int i = 0; i < BANK; i++) {
                if ((bm[i / 8] & (1 << (i % 8))) == 0) continue;
                int no = bank * BANK + i + 1;
                if (have.containsKey(no)) continue;
                byte[] rec;
                try { rec = dl.cpsRead(1, base + channelAddr(no), CH_SIZE, 3); }
                catch (FlashError e) { rec = null; }
                Ch c = rec == null ? null : decode(kind, no, rec, base);
                if (c != null) { out.add(c); have.put(no, c); continue; }
                Ch bad = new Ch();
                bad.kind = kind; bad.number = no; bad.addr = base + channelAddr(no); bad.bad = true;
                out.add(bad); have.put(no, bad);
            }
        }
        java.util.Collections.sort(out, new java.util.Comparator<Ch>() {
            public int compare(Ch a, Ch b) { return Integer.compare(a.number, b.number); }
        });
    }

    /** 位图读两遍取一致的那份；两次不一致再读第三遍取多数（位图一歪，整段判断就跟着歪）。 */
    static byte[] bitmap(DebugLink dl, int base, int bank) throws FlashError {
        byte[] a = dl.cpsRead(1, base + headerAddr(bank), 16, 3);
        byte[] b = dl.cpsRead(1, base + headerAddr(bank), 16, 3);
        if (a != null && b != null && java.util.Arrays.equals(a, b)) return a;
        byte[] c = dl.cpsRead(1, base + headerAddr(bank), 16, 3);
        if (a != null && c != null && java.util.Arrays.equals(a, c)) return a;
        if (b != null && c != null && java.util.Arrays.equals(b, c)) return b;
        return c != null ? c : (a != null ? a : b);
    }

    /** 这个 bank 有没有在用的条（头 16 字节位图非零）。读不动就当空。 */
    static boolean bankUsed(DebugLink dl, int base, int bank) {
        try {
            byte[] h = dl.cpsRead(1, base + headerAddr(bank), 16, 2);
            if (h == null || h.length < 16) return false;
            for (int i = 0; i < 16; i++) if ((h[i] & 0xFF) != 0) return true;
        } catch (Throwable ignored) { }
        return false;
    }

    /** 扫一个 bank：整段读进来再本地切 56 字节一条，空记录（频率解不出来）跳过。 */
    static void scanBank(DebugLink dl, int kind, int base, int bank,
                         List<Ch> out, Progress cb, int[] done, int cap) throws FlashError {
        int first = bank * BANK + 1;
        byte[] all = dl.cpsReadBig(1, base + channelAddr(first), BANK * CH_SIZE, 3);
        if (all == null) return;
        int n = Math.min(BANK, all.length / CH_SIZE);
        for (int i = 0; i < n; i++) {
            byte[] rec = new byte[CH_SIZE];
            System.arraycopy(all, i * CH_SIZE, rec, 0, CH_SIZE);
            Ch c = decode(kind, first + i, rec, base);
            if (c != null) out.add(c);
            done[0]++;
            if (cb != null) cb.at(done[0], cap);
        }
    }

    public static Ch decode(int kind, int number, byte[] rec, int base) {
        int rx = Codeplug.getFreq(rec, F_RX), tx = Codeplug.getFreq(rec, F_TX);
        if (rx <= 0 || tx <= 0) return null;            // 频率解不出来的记录等于没有

        Ch c = new Ch();
        c.kind = kind;
        c.number = number;
        c.addr = base + channelAddr(number);
        c.name = Text.decode(rec, F_NAME, 16);
        // 名字存的编码和这台固件要的不一样（GB 存进按 UTF-8 画字的固件）就地改过来，写回时一起带过去。
        if (Text.recodeName(rec, F_NAME, 16, c.name)) c.recode = true;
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
        // 0x30 的这两个两位组是 RadioFoundry 的 records.js 定义的（Talker Alias 上报方式）；
        // OpenDMR 的同一字节是别的用途，乱读会显示成随机值，所以那一家标成 -1 = 没有这个字段。
        c.aliasTs1 = kind == KIND_RF ? (f1 & 0x03) : -1;
        c.aliasTs2 = kind == KIND_RF ? ((f1 >> 2) & 0x03) : -1;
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
        if (c.mode < 0 || c.mode >= names.length) return I18n.t("s0857","模式越界");
        String nmS = c.name == null ? "" : c.name.trim();
        if (nmS.isEmpty()) return I18n.t("s0600","名称不能为空");
        byte[] nm = Text.encodeName(nmS);
        if (nm.length == 0) return I18n.t("s0600","名称不能为空");
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        if (c.rxHz <= 0 || c.txHz <= 0) return I18n.t("s0858","收发频率都要填");
        if (c.power < 0 || c.power > 255) return I18n.t("s0859","功率是 0–255 的字节");
        if (c.squelch < 0 || c.squelch > 21) return I18n.t("s0860","静噪 0–21");
        if (c.tot < 0 || c.tot > 3825) return I18n.t("s0861","发射限时 0–3825 秒（记录里按 15 秒一步）");
        if (c.colour < 0 || c.colour > 15) return I18n.t("s0234","色码 0–15");
        if (c.slot != 1 && c.slot != 2) return I18n.t("s0862","时隙只有 1 或 2");
        if (c.contact < 0 || c.contact > 65535) return I18n.t("s0863","联系人号 0–65535");
        if (c.rxList < 0 || c.rxList > 255) return I18n.t("s0661","接收组号 0–255");
        if (c.aprs < 0 || c.aprs > 255) return I18n.t("s0864","APRS 号 0–255");
        int rt = Codeplug.toneWord(c.rxTone), tt = Codeplug.toneWord(c.txTone);
        if (rt < 0 || tt < 0) return I18n.t("s0865","亚音写错了（103.5 / D023N / 留空）");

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
                if (c.dmrId < 1 || c.dmrId > 16776415) return I18n.t("s0866","信道 DMR ID 要在 1–16776415");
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
        if (mode < 0 || mode >= names.length) return I18n.t("s0857","模式越界");
        byte[] b = c.raw;
        String nmS = name == null ? "" : name.trim();
        byte[] nm = Text.encodeName(nmS);
        if (nm.length == 0) return I18n.t("s0600","名称不能为空");
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        int rx = Codeplug.mhzToHz(rxMhz), tx = Codeplug.mhzToHz(txMhz);
        if (rx < 0) return I18n.t("s0867","接收频率写错了（要 MHz）");
        if (tx < 0) return I18n.t("s0868","发射频率写错了（要 MHz）");
        int rt = Codeplug.toneWord(rxTone), tt = Codeplug.toneWord(txTone);
        if (rt < 0 || tt < 0) return I18n.t("s0865","亚音写错了（103.5 / D023N / 留空）");
        int cc = 0;
        if (colour != null && !colour.trim().isEmpty()) {
            try { cc = Integer.parseInt(colour.trim()); } catch (NumberFormatException e) { return I18n.t("s0869","色码要填 0–15 的数字"); }
            if (cc < 0 || cc > 15) return I18n.t("s0869","色码要填 0–15 的数字");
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
                                   boolean zoneSkip, boolean vox, int contact, int rxList, int aprs,
                                   int aliasTs1, int aliasTs2) {
        int rx = Codeplug.mhzToHz(rxMhz), tx = Codeplug.mhzToHz(txMhz);
        if (rx <= 0) return I18n.t("s0867","接收频率写错了（要 MHz）");
        if (tx <= 0) return I18n.t("s0868","发射频率写错了（要 MHz）");
        int cc = 0;
        if (colour != null && !colour.trim().isEmpty()) {
            try { cc = Integer.parseInt(colour.trim()); } catch (NumberFormatException e) { return I18n.t("s0869","色码要填 0–15 的数字"); }
            if (cc < 0 || cc > 15) return I18n.t("s0869","色码要填 0–15 的数字");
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
        c.aliasTs1 = Math.max(0, Math.min(3, aliasTs1));
        c.aliasTs2 = Math.max(0, Math.min(3, aliasTs2));
        return encode(c);
    }

    /** 写一页：电台偶尔在「提交」那一步不回话（连写同一扇区时见过），隔一下再来一次。 */
    static boolean putSector(DebugLink dl, int sector, byte[] page) throws FlashError {
        if (dl.writeSector(sector, page)) return true;
        try { Thread.sleep(700); } catch (InterruptedException ignored) { }
        return dl.writeSector(sector, page);
    }

    /**
     * 把一条 56 字节贴进它所在的 4 KB 扇区。麻烦在于 OpenGD77 的信道记录地址是连续的，
     * 第 39 条正好骑在扇区边界上（偏移 4064，本页只能放 32 字节），所以跨页时要读两页、
     * 分别贴、分别写。两边都和电台里一样就一个字节都不写（返回 false）。
     */
    static boolean putRecord(DebugLink dl, int addr, byte[] record) throws FlashError {
        return putRecord(dl, addr, record, false);
    }

    /** force=true：一样也照写（擦一次写一次），用于「强制全写」。 */
    static boolean putRecord(DebugLink dl, int addr, byte[] record, boolean force) throws FlashError {
        int sector = addr & ~0xFFF;
        int off = addr - sector;
        int n1 = Math.min(CH_SIZE, 4096 - off);
        int n2 = CH_SIZE - n1;
        byte[] pageA = dl.cpsReadBig(1, sector, 4096, 3);
        if (pageA == null || pageA.length < 4096) {
            throw new FlashError(I18n.t("s0870","读不到这条信道所在的扇区 0x") + Integer.toHexString(sector));
        }
        byte[] pageB = null;
        if (n2 > 0) {
            pageB = dl.cpsReadBig(1, sector + 4096, 4096, 3);
            if (pageB == null || pageB.length < 4096) {
                throw new FlashError(I18n.t("s0871","读不到这条信道跨过去的扇区 0x") + Integer.toHexString(sector + 4096));
            }
        }
        boolean diffA = false, diffB = false;
        for (int i = 0; i < n1; i++) if (pageA[off + i] != record[i]) { diffA = true; break; }
        for (int i = 0; i < n2; i++) if (pageB[i] != record[n1 + i]) { diffB = true; break; }
        if (force) { diffA = true; diffB = n2 > 0; }   // 强制全写：一样也写
        if (!diffA && !diffB) return false;
        if (diffA) {
            System.arraycopy(record, 0, pageA, off, n1);
            if (!putSector(dl, sector, pageA)) {
                throw new FlashError(I18n.t("s0605","电台拒绝了写入（扇区 0x") + Integer.toHexString(sector) + "）");
            }
        }
        if (diffB) {
            System.arraycopy(record, n1, pageB, 0, n2);
            if (!putSector(dl, sector + 4096, pageB)) {
                throw new FlashError(I18n.t("s0605","电台拒绝了写入（扇区 0x") + Integer.toHexString(sector + 4096) + "）");
            }
        }
        byte[] back = dl.cpsRead(1, addr, CH_SIZE, 3);
        if (back == null || back.length < CH_SIZE) throw new FlashError(I18n.t("s0872","回读失败"));
        for (int i = 0; i < CH_SIZE; i++) {
            if (back[i] != record[i]) {
                throw new FlashError(I18n.t("s0621","回读不一致：偏移 ") + i + I18n.t("s0855"," 写 ") + String.format("%02X", record[i])
                        + I18n.t("s0856"," 读 ") + String.format("%02X", back[i]));
            }
        }
        return true;
    }

    /** 单条写：值本来就一样就一个字节都不写。 */
    public static void write(Port p, Ch c, byte[] record) throws FlashError {
        putRecord(new DebugLink(p, 3000), c.addr, record);
    }

    /**
     * 整表导入用的版本：56 字节本来就一样就一个字节都不写（返回 false），
     * 变了才写、写完回读比对（返回 true）。
     */
    public static boolean writeIfChanged(Port p, Ch c, byte[] record) throws FlashError {
        return putRecord(new DebugLink(p, 3000), c.addr, record);
    }


    /**
     * 0.28.2：整表写回的批量版——同一个 4 KB 扇区只读一次、只写一次。
     * 一个 bank 的 128 条信道只占 2 个扇区，逐条 putRecord 就是 77 次 4 KB 读 + 77 次擦写 + 77 次回读；
     * 这里按扇区攒起来一次办完（底层复用 Cps.writeRecords，回读只核对真的写下去的字节）。
     * 只处理「记录已存在、只改内容」；新加/删除要动位图，仍走 add/erase。返回真正改动的条数。
     */
    public static int putRecords(Port p, List<Ch> chs, boolean force, Progress cb) throws FlashError {
        if (chs == null || chs.isEmpty()) return 0;
        List<Integer> addrs = new java.util.ArrayList<Integer>();
        List<byte[]> datas = new java.util.ArrayList<byte[]>();
        for (Ch c : chs) {
            byte[] rec = new byte[CH_SIZE];
            System.arraycopy(c.raw, 0, rec, 0, CH_SIZE);
            addrs.add(Integer.valueOf(c.addr));
            datas.add(rec);
        }
        return Cps.writeRecords(p, addrs, datas, force, null);
    }

    /**
     * 新增一条信道（erase 的逆操作）。
     * 顺序反过来：先把 56 字节记录写进去、回读比对，再置位图那一位。
     * 这样中途掉电最坏只是「记录写了、位图没置位」，电台当它不存在，重来一次就行；
     * 反过来先置位会留下「位图说在用、记录还是 FF」的空记录，电台会读出乱频率。
     */
    public static int[] add(Port p, Ch c) throws FlashError {
        return add(p, c, false);
    }

    /**
     * 2.20.77：force=true 就是「强制全写」——不看差异，这条的 56 字节原样擦一次写一次再回读。
     * 平时用不着，只在怀疑电台里那几条记录本身坏了、或上次写到一半拔线想整表重置时用。
     */
    public static int[] add(Port p, Ch c, boolean force) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        byte[] rec = new byte[CH_SIZE];
        System.arraycopy(c.raw, 0, rec, 0, CH_SIZE);
        // 2.20.74：putRecord 返回 false 只代表「56 字节和电台里一模一样，不需要写」，
        // 以前这里当成「电台拒绝」直接抛错 —— 于是「整表重写」在数据本来就对的时候必然失败，
        // 用户看到的就是「整表再写没有改动的话写不了」。一样就是好事：跳过记录写入，只补位图。
        boolean recChanged = putRecord(dl, c.addr, rec, force);
        byte[] back = dl.cpsRead(1, c.addr, CH_SIZE, 3);
        if (back == null || back.length < CH_SIZE) throw new FlashError(I18n.t("s0873","新增后回读这条失败，位图没动"));
        for (int i = 0; i < CH_SIZE; i++) {
            if (back[i] != rec[i]) {
                throw new FlashError(I18n.t("s0874","新增回读第 ") + (i + 1) + I18n.t("s0875"," 个字节对不上，位图没动（这条还不算存在）"));
            }
        }
        int index = c.number - 1;
        int bank = index / BANK;
        int bit = index % BANK;
        int hAddr = (c.addr - channelAddr(c.number)) + headerAddr(bank);
        int hSector = hAddr & ~0xFFF;
        int hAt = hAddr - hSector + bit / 8;
        byte[] hPage = dl.cpsReadBig(1, hSector, 4096, 3);
        if (hPage == null || hPage.length < 4096) {
            throw new FlashError(I18n.t("s0876","记录已经写好了，可读不到 bank 位图（0x") + Integer.toHexString(hSector) + I18n.t("s0877","），这次没置位"));
        }
        int before = hPage[hAt] & 0xFF;
        int after = before | (1 << (bit % 8));
        if (before != after) {
            hPage[hAt] = (byte) after;
            if (!putSector(dl, hSector, hPage)) throw new FlashError(I18n.t("s0878","记录已经写好了，位图写入被拒，这条还不算存在"));
            byte[] bk = dl.cpsRead(1, hAddr + bit / 8, 1, 3);
            if (bk == null || bk.length < 1 || (bk[0] & 0xFF) != after) {
                throw new FlashError(I18n.t("s0879","位图回读不一致，这条还不算存在"));
            }
        }
        return new int[]{recChanged ? 1 : 0, 1};
    }

    /**
     * 删掉一条信道。这族固件（OpenDMR / RadioFoundry）判断「有没有这条」看两处，缺一处就删不干净：
     * bank 前那 16 字节位图（codeplug_channel_in_use() 查的就是它），
     * 以及这条 56 字节记录本身（channel_erased() 认「全 0xFF」= 从来没写过）。
     *
     * 顺序是先清位图、再把记录整条写 0xFF：中途掉电最多变成「数据还在、但不算这条」（还能救回来）；
     * 反过来会留下一条位图说在用、记录却读不出频率的空记录。
     *
     * 返回 {位图是否真动了, 记录是否真写了}，调用方拿去写日志。
     */
    public static int[] erase(Port p, Ch c) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        int index = c.number - 1;
        int bank = index / BANK;
        int bit = index % BANK;
        int hAddr = (c.addr - channelAddr(c.number)) + headerAddr(bank);
        int hSector = hAddr & ~0xFFF;
        int hAt = hAddr - hSector + bit / 8;
        byte[] hPage = dl.cpsReadBig(1, hSector, 4096, 3);
        if (hPage == null || hPage.length < 4096) {
            throw new FlashError(I18n.t("s0880","读不到 bank 位图（0x") + Integer.toHexString(hSector) + I18n.t("s0881","），这条没动"));
        }
        int before = hPage[hAt] & 0xFF;
        int after = before & ~(1 << (bit % 8));
        boolean bitCleared = false;
        if (before != after) {
            hPage[hAt] = (byte) after;
            if (!putSector(dl, hSector, hPage)) {
                throw new FlashError(I18n.t("s0882","电台拒绝了位图写入（0x") + Integer.toHexString(hSector) + I18n.t("s0883","），记录没动"));
            }
            byte[] bk = dl.cpsRead(1, hAddr + bit / 8, 1, 3);
            if (bk == null || bk.length < 1 || (bk[0] & 0xFF) != after) {
                throw new FlashError(I18n.t("s0884","位图回读不一致，记录没动"));
            }
            bitCleared = true;
        }
        byte[] blank = new byte[CH_SIZE];
        java.util.Arrays.fill(blank, (byte) 0xFF);
        boolean recErased = putRecord(dl, c.addr, blank);
        byte[] back = dl.cpsRead(1, c.addr, CH_SIZE, 3);
        if (back == null || back.length < CH_SIZE) throw new FlashError(I18n.t("s0885","删完回读这条失败"));
        for (int i = 0; i < CH_SIZE; i++) {
            if ((back[i] & 0xFF) != 0xFF) {
                throw new FlashError(I18n.t("s0886","删完回读第 ") + (i + 1) + I18n.t("s0887"," 个字节不是 FF（")
                        + String.format("%02X", back[i]) + I18n.t("s0888","），别再拿这条上机"));
            }
        }
        return new int[]{bitCleared ? 1 : 0, recErased ? 1 : 0};
    }

    // ---------------------------------------------------------------- APRS 台站（2.20.96）

    /**
     * APRS 配置块在码表「EEPROM 区」0x1588 起，8 条 × 64 字节 —— 出处是 OpenDMR 源码
     * services/codeplug.c 的 ADDR_APRS_CONFIGS = 0x1588 与 codeplug_get_aprs_config()。
     *
     * 一条 64 字节（照 codeplug_aprs_config_t 的排布）：
     *   0..7   name[8]（名字，0xFF / 0 之后不看）
     *   8      sender_ssid
     *   9..11  latitude[3]、12..14 longitude[3]：24 位定点，bit23 符号、22:15 度、14:0 万分之一度
     *   15..21 path1{name[6],ssid}、22..28 path2{name[6],ssid}
     *   29     icon_table（0 = '/'，其它 = '\\'）、30 icon_index（符号 - '!'）
     *   31..54 comment[24]
     *   55..58 beacon_freq（10 Hz 小端，0 = 用信道的）
     *   59..60 reserved、61 flags、62..63 magic（0x4152 / 0x4153）
     * flags：bit0 300 波特、bit1 用固定位置、bit2 发 QSY、bit3 监听、7:4 位置模糊档。
     *
     * 跟固件一样的判空：名字首字节 0xFF，或版本号不是 0x4152/0x4153。
     */
    public static final int APRS_OFF = EE + 0x1588, APRS_MAX = 8, APRS_SIZE = 64;
    static final int APRS_MAGIC = 0x4152, APRS_MAGIC3 = 0x4153;

    static String apText(byte[] b, int at, int len) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < len; i++) {
            int c = b[at + i] & 0xFF;
            if (c == 0xFF || c == 0x00) break;
            s.append((char) c);
        }
        return s.toString().trim();
    }

    /**
     * 24 位定点坐标。空槽那种 FF FF FF 会解出 -258.2767 这种鬼值，所以解完先按经纬度的
     * 合法范围掐一遍：纬度 ±90、经度 ±180，出界就返回 NaN，调用方留空。
     */
    static double apCoord(byte[] b, int at) {
        int f = (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8) | ((b[at + 2] & 0xFF) << 16);
        double v = ((f & 0x7FFFFF) >> 15) + ((f & 0x7FFF) / 10000.0);
        if (f == 0xFFFFFF) return Double.NaN;
        return (f & 0x800000) != 0 ? -v : v;
    }

    /**
     * 0x37 那 32 位频率的单位，各家规范都没写死（RadioFoundry 的 7.3.8 只写「unaligned LE」，
     * qdmr/OpenGD77 的历史记录里两种都出现过）。所以不硬猜，按值反推：
     *   按 Hz 存  → 每 MHz 一百万，144.64 MHz 就是 144640000
     *   按 10 Hz 存 → 每 MHz 十万，144.64 MHz 就是 14464000
     * 两种各除一遍，谁落在 100~600 MHz 就用谁；都不落在这一段就留空，
     * 不编一个看起来像真的兆数出来。
     */
    static String apMhz(int v) {
        if (v <= 0) return "";
        String hz = apTryMhz(v, 1e6);
        if (hz != null) return hz;
        return apTryMhz(v, 1e5);
    }

    static String apTryMhz(int v, double div) {
        double mhz = v / div;
        if (mhz < 100 || mhz > 600) return null;
        String s = String.format(java.util.Locale.US, "%.5f", mhz);
        while (s.endsWith("0") && s.length() - s.indexOf('.') > 4) s = s.substring(0, s.length() - 1);
        return s;
    }

    static String apPath(byte[] b, int at) {
        String n = apText(b, at, 6);
        if (n.isEmpty()) return "";
        return n + "-" + (b[at + 6] & 0xFF);
    }

    /** 8 条配置 → aprs.csv 那 16 列（列序 = CodeplugCsv.APRS_HEAD）；空槽、读歪的不出行。 */
    public static java.util.List<String[]> parseAprs(byte[] b) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        if (b == null) return out;
        for (int k = 0; k < APRS_MAX; k++) {
            int at = k * APRS_SIZE;
            if (at + APRS_SIZE > b.length) break;
            if ((b[at] & 0xFF) == 0xFF) continue;
            int magic = (b[at + 62] & 0xFF) | ((b[at + 63] & 0xFF) << 8);
            if (magic != APRS_MAGIC && magic != APRS_MAGIC3) continue;
            String name = apText(b, at, 8);
            if (name.isEmpty()) continue;
            String[] r = new String[16];
            for (int i = 0; i < 16; i++) r[i] = "";
            int fl = b[at + 61] & 0xFF;
            r[0] = String.valueOf(k + 1);
            r[1] = name;
            r[2] = String.valueOf(b[at + 8] & 0xFF);
            r[3] = apPath(b, at + 15);
            r[4] = apPath(b, at + 22);
            // 0x1D 直接就是符号表字符（'/' 主表、'\\' 备用表），不是 0/1 的下标；
            // 0x1E 直接是符号的 ASCII 码（'!'..'~'），不是相对 '!' 的偏移 —— 照固件 codeplug_aprs() 的读法。
            int tbl = b[at + 29] & 0xFF;
            r[5] = tbl == '\\' ? "\\" : "/";
            int sym = b[at + 30] & 0xFF;
            r[6] = (sym >= '!' && sym <= '~') ? String.valueOf((char) sym) : "";
            r[7] = apText(b, at + 31, 24);
            r[8] = apMhz((b[at + 55] & 0xFF) | ((b[at + 56] & 0xFF) << 8)
                    | ((b[at + 57] & 0xFF) << 16) | ((b[at + 58] & 0xFF) << 24));
            r[9] = (fl & 0x01) != 0 ? "Yes" : "No";
            r[10] = (fl & 0x02) != 0 ? "Yes" : "No";
            double lat = apCoord(b, at + 9), lon = apCoord(b, at + 12);
            r[11] = (Double.isNaN(lat) || Math.abs(lat) > 90) ? ""
                    : String.format(java.util.Locale.US, "%.4f", lat);
            r[12] = (Double.isNaN(lon) || Math.abs(lon) > 180) ? ""
                    : String.format(java.util.Locale.US, "%.4f", lon);
            r[13] = (fl & 0x04) != 0 ? "Yes" : "No";
            r[14] = (fl & 0x08) != 0 ? "Yes" : "No";
            // 位置模糊档的位次随版本变：0x4153 在 bit5-7，老版 0x4152 整体低一位（bit4-6）
            r[15] = String.valueOf(magic == APRS_MAGIC3 ? ((fl >> 5) & 0x07) : ((fl >> 4) & 0x07));
            out.add(r);
        }
        return out;
    }

    // ---------------------------------------------------------------- APRS 台站：写回（2.24）

    /** 一条 APRS 配置的可编辑形态。空槽也能建：写的时候按全 FF 起一版新的。 */
    public static final class Aprs {
        public String name = "", path1 = "", path2 = "", comment = "", beaconMhz = "";
        public String iconTable = "/", icon = "[";
        public int ssid = 0, vague = 0;
        public boolean b300 = false, fixed = false, qsy = false, listen = false;
        public double lat = Double.NaN, lon = Double.NaN;
    }

    /** 16 列（parseAprs 的输出）→ 可编辑形态。 */
    public static Aprs aprsOf(String[] r) {
        Aprs a = new Aprs();
        if (r == null) return a;
        a.name = r[1];
        a.ssid = apInt(r[2], 0);
        a.path1 = r[3];
        a.path2 = r[4];
        a.iconTable = "\\".equals(r[5]) ? "\\" : "/";
        a.icon = r[6].isEmpty() ? "[" : r[6];
        a.comment = r[7];
        a.beaconMhz = r[8];
        a.b300 = "Yes".equals(r[9]);
        a.fixed = "Yes".equals(r[10]);
        if (!r[11].isEmpty()) a.lat = Double.parseDouble(r[11]);
        if (!r[12].isEmpty()) a.lon = Double.parseDouble(r[12]);
        a.qsy = "Yes".equals(r[13]);
        a.listen = "Yes".equals(r[14]);
        a.vague = Math.max(0, Math.min(7, apInt(r[15], 0)));
        return a;
    }

    /** 读整块 8 条 × 64 字节。读不到就直接抛，让界面显示「这家固件没有这一块」。 */
    public static byte[] readAprs(Port p) throws FlashError {
        byte[] b = new DebugLink(p, 3000).cpsReadBig(1, APRS_OFF, APRS_MAX * APRS_SIZE, 3);
        if (b == null || b.length < APRS_MAX * APRS_SIZE) {
            throw new FlashError(I18n.t("s1062", "APRS 配置块读不到（0x") + Integer.toHexString(APRS_OFF) + I18n.t("s1063", "）"));
        }
        return b;
    }

    static int apInt(String v, int dflt) {
        try {
            return Integer.parseInt(v == null ? "" : v.trim());
        } catch (Throwable throwable) {
            return dflt;
        }
    }

    static void apPutText(byte[] b, int at, int len, String v) {
        String t = v == null ? "" : v;
        for (int i = 0; i < len; i++) b[at + i] = (byte) (i < t.length() ? t.charAt(i) : 0xFF);
    }

    /** 24 位坐标，和 apCoord 一样按**小端**落（低字节在前）——用大端写进去回读就是一堆乱值。 */
    static void apPutCoord(byte[] b, int at, double x) {
        int[] h = coordBytes(x);
        b[at] = (byte) h[2];
        b[at + 1] = (byte) h[1];
        b[at + 2] = (byte) h[0];
    }

    /** "NAME-7" → 名字 + SSID；没有横杠就按给定默认。 */
    static String[] apSplitPath(String v, int dflt) {
        String t = v == null ? "" : v.trim();
        int cut = t.lastIndexOf('-');
        if (cut > 0 && cut < t.length() - 1) {
            try {
                return new String[]{t.substring(0, cut), String.valueOf(Integer.parseInt(t.substring(cut + 1).trim()))};
            } catch (Throwable throwable) {
                // 后面带 "-AB" 这种不是数字的，就当整串是名字
            }
        }
        return new String[]{t, String.valueOf(dflt)};
    }

    static void apPutPath(byte[] b, int at, String v, int dflt) {
        String[] h = apSplitPath(v, dflt);
        apPutText(b, at, 6, h[0]);
        b[at + 6] = (byte) Math.max(0, Math.min(15, apInt(h[1], dflt)));
    }

    /** 把一条编辑结果盖进整块（未编辑的字节原样留着）。 */
    public static byte[] encodeAprs(byte[] block, int idx, Aprs a) {
        byte[] b = block == null ? new byte[APRS_MAX * APRS_SIZE] : block;
        if (block == null) java.util.Arrays.fill(b, (byte) 0xFF);
        int at = idx * APRS_SIZE;
        int magic = (b[at + 62] & 0xFF) | ((b[at + 63] & 0xFF) << 8);
        if (magic != APRS_MAGIC && magic != APRS_MAGIC3) {
            // 空槽：整条擦成 FF，再填满要写的字段
            for (int i = 0; i < APRS_SIZE; i++) b[at + i] = (byte) 0xFF;
        }
        apPutText(b, at, 8, a.name);
        b[at + 8] = (byte) Math.max(0, Math.min(15, a.ssid));
        boolean hasPos = !Double.isNaN(a.lat) && !Double.isNaN(a.lon) && Math.abs(a.lat) <= 90 && Math.abs(a.lon) <= 180;
        if (hasPos) {
            apPutCoord(b, at + 9, a.lat);
            apPutCoord(b, at + 12, a.lon);
        } else {
            b[at + 9] = b[at + 10] = b[at + 11] = (byte) 0xFF;
            b[at + 12] = b[at + 13] = b[at + 14] = (byte) 0xFF;
        }
        apPutPath(b, at + 15, a.path1, 1);
        apPutPath(b, at + 22, a.path2, 2);
        b[at + 29] = (byte) ("\\".equals(a.iconTable) ? '\\' : '/');
        String sym = a.icon == null || a.icon.isEmpty() ? "[" : a.icon;
        int ch = sym.charAt(0);
        b[at + 30] = (byte) (ch >= '!' && ch <= '~' ? ch : '[');
        apPutText(b, at + 31, 24, a.comment);
        long hz = 0;
        try {
            double mhz = Double.parseDouble(a.beaconMhz == null || a.beaconMhz.trim().isEmpty() ? "0" : a.beaconMhz.trim());
            hz = Math.round(mhz * 1000000.0);
        } catch (Throwable throwable) {
            hz = 0;
        }
        int ten = (int) Math.max(0, Math.min(0xFFFFFFFFL, hz / 10));   // 单位 10 Hz
        b[at + 55] = (byte) (ten & 0xFF);
        b[at + 56] = (byte) ((ten >> 8) & 0xFF);
        b[at + 57] = (byte) ((ten >> 16) & 0xFF);
        b[at + 58] = (byte) ((ten >> 24) & 0xFF);
        int fl = 0;
        if (a.b300) fl |= 0x01;
        if (a.fixed && hasPos) fl |= 0x02;
        if (a.qsy) fl |= 0x04;
        if (a.listen) fl |= 0x08;
        fl |= (a.vague & 0x07) << 5;                                    // 0x4153 的模糊档在 bit5-7
        b[at + 61] = (byte) fl;
        b[at + 62] = (byte) (APRS_MAGIC3 & 0xFF);                       // 写新版标记 0x4153
        b[at + 63] = (byte) ((APRS_MAGIC3 >> 8) & 0xFF);
        return b;
    }

    /** 写一条：整块重算，只把这一条 64 字节落下去（底层是「读扇区 → 改 → 写 → 回读」）。 */
    public static void writeAprs(Port p, int idx, Aprs a) throws FlashError {
        if (idx < 0 || idx >= APRS_MAX) throw new FlashError(I18n.t("s1064", "APRS 槽位只有 1–8"));
        byte[] block = readAprs(p);
        encodeAprs(block, idx, a);
        byte[] one = new byte[APRS_SIZE];
        System.arraycopy(block, idx * APRS_SIZE, one, 0, APRS_SIZE);
        Cps.writeRecord(p, APRS_OFF + idx * APRS_SIZE, one);
    }
}
