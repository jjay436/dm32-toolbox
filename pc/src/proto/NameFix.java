package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/**
 * 「按这台固件的编码，把码表里所有名字重编译一遍」。
 *
 * 背景：名字字段的编码是跟着固件走的（原厂 / OpenDMR / WaveX = GB2312，RadioFoundry / HK6B =
 * UTF-8）。{@link Text#recodeName} 在读的时候就把「这条名字的字节和这台固件要的编码不一致」标了
 * recode，但以前 PC 侧没有任何写路径去消费这个标记 —— 于是「读一遍、点写回」根本不会碰名字，
 * 屏幕上该乱码还是乱码。手机版 2.32.2 已经把这一步并进「写入电台」，这里对齐。
 *
 * 顺序（对每一张表都一样的）：
 *   ① 整表读回来（4 KB 一段，走 CPS 0x52）；
 *   ② 逐条 decode → 按这台固件 encode → 只改名字那 16 字节；
 *   ③ 只把「字节真变了的」4 KB 扇区整页写回（0x58），写完把整段回读比对；
 *   ④ 失败就抛错，调用方留着旧页还能重试，绝不静默跳过。
 */
public final class NameFix {

    /** 进度回调：参数是人话（「重编译联系人」这种），UI 直接往状态栏挂。 */
    public interface Step { void at(String what); }

    public static final class Res {
        public int ch, ct, rl, zn, dt;
        public int sectors, failed;
        public final List<String> notes = new ArrayList<String>();

        public int total() { return ch + ct + rl + zn + dt; }

        public String text() {
            return I18n.t("s1420","信道 ") + ch
                    + I18n.t("s1421"," · 联系人 ") + ct
                    + I18n.t("s1422"," · 接收组 ") + rl
                    + I18n.t("s1423"," · 区域 ") + zn
                    + I18n.t("s1424"," · DTMF ") + dt;
        }

        public String summary() {
            if (total() == 0) {
                return I18n.t("s1425","没有要改的：这五张表里的名字本来就是 ")
                        + Text.nameKindText() + I18n.t("s1426"," 写法。");
            }
            return I18n.t("s1427","改好了 ") + total() + I18n.t("s1428"," 条（")
                    + text() + I18n.t("s1429","），写了 ") + sectors
                    + I18n.t("s1430"," 个 4 KB 扇区，回读全部一致。");
        }
    }

    private NameFix() { }

    // ---- 一张带名字的表 ------------------------------------------------------------------
    private static final class Table {
        final String label;
        final int addr, recSize, nameLen;
        final byte[] data, orig;

        Table(String label, int addr, byte[] data, int recSize, int nameLen) {
            this.label = label;
            this.addr = addr;
            this.data = data;
            this.orig = data.clone();
            this.recSize = recSize;
            this.nameLen = nameLen;
        }

        int count() { return recSize <= 0 ? 0 : data.length / recSize; }

        /** 逐条重编译；used 为 null 就按「首字节不是 0x00/0xFF」判在用。返回改了几条。 */
        int fix(boolean[] used) {
            int n = 0;
            for (int i = 0; i < count(); i++) {
                int off = i * recSize;
                if (off + nameLen > data.length) break;
                if (used != null) {
                    if (i >= used.length || !used[i]) continue;
                } else {
                    int b0 = data[off] & 0xFF;
                    if (b0 == 0x00 || b0 == 0xFF) continue;
                }
                String name = Text.decode(data, off, nameLen);
                if (name.isEmpty()) continue;
                if (Text.recodeName(data, off, nameLen, name)) n++;
            }
            return n;
        }

        /** 把变了的扇区整页写回，再整段回读比对。 */
        void flush(DebugLink dl, Res r) throws FlashError {
            int first = addr & ~0xFFF;
            int last = (addr + data.length - 1) & ~0xFFF;
            for (int sector = first; sector <= last; sector += 0x1000) {
                int from = Math.max(sector, addr);
                int to = Math.min(sector + 0x1000, addr + data.length);
                int off = from - addr;
                boolean diff = false;
                for (int i = off; i < off + (to - from); i++) {
                    if (data[i] != orig[i]) { diff = true; break; }
                }
                if (!diff) continue;
                byte[] page = dl.cpsReadBig(1, sector, 0x1000, 3);
                if (page == null || page.length < 0x1000) {
                    throw new FlashError(I18n.t("s1431","读不到 ") + label + I18n.t("s1432"," 所在的扇区 0x")
                            + Integer.toHexString(sector));
                }
                System.arraycopy(data, off, page, from - sector, to - from);
                boolean ok = dl.writeSector(sector, page);
                if (!ok) {
                    try { Thread.sleep(700L); } catch (InterruptedException ignored) { }
                    ok = dl.writeSector(sector, page);
                }
                if (!ok) {
                    r.failed++;
                    throw new FlashError(I18n.t("s1433","电台拒绝写入 ") + label + I18n.t("s1434"," 的扇区 0x")
                            + Integer.toHexString(sector));
                }
                byte[] back = readFast(dl, from, to - from);
                if (back == null) back = dl.cpsReadBig(1, from, to - from, 3);
                if (back == null || back.length < to - from) {
                    r.failed++;
                    throw new FlashError(I18n.t("s1435","写完回读不到 ") + label + I18n.t("s1436"," 的 0x")
                            + Integer.toHexString(from));
                }
                for (int i = 0; i < to - from; i++) {
                    if (back[i] != data[off + i]) {
                        r.failed++;
                        throw new FlashError(I18n.t("s1437","回读不一致：") + label + I18n.t("s1438"," 0x")
                                + Integer.toHexString(from + i)
                                + I18n.t("s0855"," 写 ") + String.format("%02X", data[off + i])
                                + I18n.t("s0856"," 读 ") + String.format("%02X", back[i]));
                    }
                }
                r.sectors++;
            }
        }
    }

    /**
     * 读一整段：先试大块（这台固件 0x52 单条能回 1 KB，实测 24 KB 从 30 秒降到 7 秒，
     * 而且和 256 一段读出来逐字节一致），大块不成再退回「256 一包、断点续读」的慢路径。
     */
    private static byte[] read(DebugLink dl, int addr, int len, String what) throws FlashError {
        byte[] fast = readFast(dl, addr, len);
        if (fast != null) return fast;
        byte[] b = dl.cpsReadBig(1, addr, len, 3);
        if (b == null || b.length < len) {
            throw new FlashError(I18n.t("s1439","读不到") + what + I18n.t("s1440","（0x")
                    + Integer.toHexString(addr) + I18n.t("s1441","，要 ") + len + I18n.t("s1442"," 字节，只回 ")
                    + (b == null ? 0 : b.length) + "）");
        }
        return b;
    }

    /** 大块读；任何一包不对就返回 null，交给慢路径重来（不拿可能错位的数据当结果）。 */
    private static byte[] readFast(DebugLink dl, int addr, int len) {
        int chunk;
        try {
            chunk = dl.probeChunk(1);
        }
        catch (Throwable t) {
            return null;
        }
        if (chunk <= 256) return null;
        byte[] out = new byte[len];
        int done = 0;
        while (done < len) {
            int n = Math.min(chunk, len - done);
            try {
                byte[] p = dl.cpsRead(1, addr + done, n, 2, 1200 + n / 8);
                if (p == null || p.length < n) return null;
                System.arraycopy(p, 0, out, done, n);
            }
            catch (Throwable t) {
                return null;
            }
            done += n;
        }
        return out;
    }

    private static boolean blank(byte[] b) {
        if (b == null) return true;
        for (byte x : b) {
            int v = x & 0xFF;
            if (v != 0x00 && v != 0xFF) return false;
        }
        return true;
    }

    /**
     * 五张表一次过。base = 码表基址（OpenDMR 是 0），names 用 {@link Text#setNameKind} 定的编码。
     * 返回每张表改了几条 + 写了几个扇区；中途出错直接抛，前面已写的扇区是好的。
     */
    public static Res run(Port p, int base, Step cb) throws FlashError {
        Res r = new Res();
        DebugLink dl = new DebugLink(p, 3000);
        List<Table> tables = new ArrayList<Table>();

        // ① 信道：bank0 在 ecu 段 0x3790，bank1..7 各带 16 字节头
        if (cb != null) cb.at(I18n.t("s1443","重编译信道名"));
        String chName = I18n.t("s1444","信道");
        Table t0 = new Table(chName, OpenFw.EE + 0x3790,
                read(dl, OpenFw.EE + 0x3790, OpenFw.BANK * OpenFw.CH_SIZE, chName),
                OpenFw.CH_SIZE, 16);
        r.ch += t0.fix(null);
        tables.add(t0);
        for (int b = 1; b < OpenFw.BANKS; b++) {
            int hdr = OpenFw.headerAddr(b);
            byte[] h = dl.cpsRead(1, hdr, 16, 2);
            if (blank(h)) continue;
            int addr = hdr + 16;
            Table tb = new Table(chName, addr,
                    read(dl, addr, OpenFw.BANK * OpenFw.CH_SIZE, chName), OpenFw.CH_SIZE, 16);
            r.ch += tb.fix(null);
            tables.add(tb);
        }

        // ② 联系人：24 字节 × 1024，首字节 0xFF 是空槽
        if (cb != null) cb.at(I18n.t("s1445","重编译联系人名"));
        String ctName = I18n.t("s1446","联系人");
        Table tc = new Table(ctName, base + Cps.CONTACTS_OFF,
                read(dl, base + Cps.CONTACTS_OFF, Cps.N_CONTACTS * Cps.CONTACT_SIZE, ctName),
                Cps.CONTACT_SIZE, 16);
        r.ct += tc.fix(null);
        tables.add(tc);

        // ③ 接收组：80 字节 × 76
        if (cb != null) cb.at(I18n.t("s1447","重编译接收组名"));
        String rlName = I18n.t("s1448","接收组");
        Table tr = new Table(rlName, base + Cps.LISTS,
                read(dl, base + Cps.LISTS, Cps.N_LISTS * Cps.LIST_SIZE, rlName),
                Cps.LIST_SIZE, 16);
        r.rl += tr.fix(null);
        tables.add(tr);

        // ④ 区域：位图点过的才算，一条 0xB0
        if (cb != null) cb.at(I18n.t("s1449","重编译区域名"));
        String znName = I18n.t("s1450","区域");
        byte[] map = dl.cpsReadBig(1, base + Cps.ZONE_BITMAP, 16, 2);
        if (map != null && map.length >= 9) {
            boolean[] used = new boolean[Cps.N_ZONES];
            int any = 0;
            for (int i = 0; i < Cps.N_ZONES; i++) {
                used[i] = ((map[i / 8] >> (i % 8)) & 1) != 0;
                if (used[i]) any++;
            }
            if (any > 0) {
                Table tz = new Table(znName, base + Cps.ZONE_DATA,
                        read(dl, base + Cps.ZONE_DATA, Cps.N_ZONES * Cps.ZONE_RECORD, znName),
                        Cps.ZONE_RECORD, 16);
                r.zn += tz.fix(used);
                tables.add(tz);
            }
        }

        // ⑤ DTMF：32 字节 × 63
        if (cb != null) cb.at(I18n.t("s1451","重编译 DTMF 名"));
        String dtName = "DTMF";
        Table td = new Table(dtName, base + Cps.DTMF_BASE,
                read(dl, base + Cps.DTMF_BASE, Cps.N_DTMF * Cps.DTMF_SIZE, dtName),
                Cps.DTMF_SIZE, 16);
        r.dt += td.fix(null);
        tables.add(td);

        // 落盘：只写有变化的扇区
        if (cb != null) cb.at(I18n.t("s1452","写回电台"));
        for (Table t : tables) t.flush(dl, r);
        return r;
    }
}
