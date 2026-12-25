package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 码表里除了「信道」之外的几张表，以及信道记录的**全字段**编码。
 *
 * 字段定义全部照抄两家官方前端的写法：
 *   · 开放固件（OpenDMR / RadioFoundry）—— RadioFoundry 站点的 static/js/codeplug/records.js
 *     信道：功率 0x19、TOT 0x1B（×15 秒）、0x33 的位 0x02/0x04/0x10/0x20/0x40 = 25k/只收/全部跳过/区域跳过/VOX、
 *     静噪 0x37、色码 0x2C 低 4 位、时隙 0x31 的 0x40、联系 0x2E（u16）、接收组 0x2B、APRS 0x2D。
 *     联系人：24 字节 @ FL+0x87620 —— 名字 0..15、BCD 号码 0x10（8 位）、类型 0x14（0 组呼/1 个呼/2 全呼）、
 *     时隙 0x17（(ts-1)<<1，0x01 = 不指定）。
 *     区域：位图 EE+0x8010（68 位）、数据 EE+0x8030，每条 0xB0 —— 名字 0..15、成员信道号 u16 从 16 起，0 结束。
 *   · 原厂（stock_baofeng.js）—— 信道 48 字节：0x18 位 4 = 数字、位 1-2 = 功率档（Low/Mid/High），
 *     0x19 位 7 = 25k、位 2-6 = 扫描表号，0x1D 位 4 = 时隙 2、低 4 位 = 色码，0x1F = 接收组号。
 */
public final class Cps {

    // ---- 开放固件：联系人 ------------------------------------------------------------
    public static final int CONTACT_SIZE = 24, N_CONTACTS = 1024;
    public static final int CONTACTS_OFF = OpenFw.FL + 0x87620;

    public static final class Contact {
        public int index, addr;
        public String name = "";
        public int id;
        public int type;         // 0 组呼 / 1 个呼 / 2 全呼
        public int ts;           // 0 不指定 / 1 / 2
        public byte[] raw;
        /** 名字原来是 GB 存的、读的时候已按这台固件改成 UTF-8：写回要一起写。 */
        public boolean recode;

        public static final String[] TYPES = {I18n.t("s0610","组呼"), I18n.t("s0611","个呼"), I18n.t("s0612","全呼")};

        public String typeName() { return TYPES[Math.max(0, Math.min(type, 2))]; }
        public String tsText() { return ts == 0 ? I18n.t("s0214","不指定") : "TS" + ts; }
        public String line() { return name + "　" + id + "　" + typeName() + " " + tsText(); }
    }

    static int bcd8(byte[] b, int off) {
        int v = 0;
        for (int i = 0; i < 8; i++) {
            int d = (b[off + i / 2] >> (i % 2 == 0 ? 4 : 0)) & 0xF;
            if (d > 9) return -1;
            v = v * 10 + d;
        }
        return v;
    }

    static void putBcd8(byte[] b, int off, int id) {
        int[] d = new int[8];
        int v = id;
        for (int i = 7; i >= 0; i--) { d[i] = v % 10; v /= 10; }
        for (int i = 0; i < 4; i++) b[off + i] = (byte) ((d[2 * i] << 4) | d[2 * i + 1]);
    }

    public static Contact decodeContact(int index, int addr, byte[] r) {
        if (r.length < CONTACT_SIZE) return null;
        if ((r[0] & 0xFF) == 0xFF) return null;
        int type = r[0x14] & 0xFF;
        if (type > 2) return null;
        int id = type == 2 ? 0xFFFFFF : bcd8(r, 0x10);
        if (id <= 0) return null;
        Contact c = new Contact();
        c.index = index;
        c.addr = addr;
        c.name = Text.decode(r, 0, 16);
        if (Text.recodeName(r, 0, 16, c.name)) c.recode = true;
        c.id = id;
        c.type = type;
        int tsb = r[0x17] & 0xFF;
        c.ts = (tsb != 0xFF && (tsb & 1) == 0) ? ((tsb & 2) != 0 ? 2 : 1) : 0;
        c.raw = r.clone();
        return c;
    }

    /** 只改名字/号码/类型/时隙，其余字节原样。返回错误提示，null = 成功。 */
    public static String applyContact(Contact c, String name, String idText, int type, int ts) {
        if (name == null || name.trim().isEmpty()) return I18n.t("s0613","名字不能为空");
        byte[] nm = Text.encodeName(name);
        if (nm.length == 0) return I18n.t("s0613","名字不能为空");
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        int id;
        if (type == 2) id = 0xFFFFFF;
        else {
            try { id = Integer.parseInt(idText.trim()); } catch (NumberFormatException e) { return I18n.t("s0614","号码要填数字"); }
            if (id < 1 || id > 16776415) return I18n.t("s0615","号码范围 1–16776415");
        }
        byte[] b = c.raw;
        for (int i = 0; i < 16; i++) b[i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        putBcd8(b, 0x10, id);
        b[0x14] = (byte) type;
        if ((b[0x15] & 0xFF) == 0xFF) b[0x15] = 0;
        if ((b[0x16] & 0xFF) == 0xFF) b[0x16] = 0;
        b[0x17] = (byte) (ts == 0 ? 0x01 : (ts - 1) << 1);
        c.name = name.trim();
        c.id = id;
        c.type = type;
        c.ts = ts;
        c.recode = false;
        return null;
    }

    public static List<Contact> contacts(Port p, int base, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        int total = N_CONTACTS * CONTACT_SIZE;
        byte[] all = new byte[total];
        int done = 0;
        while (done < total) {
            int n = Math.min(4096, total - done);
            byte[] part = dl.cpsReadBig(1, base + CONTACTS_OFF + done, n, 2);
            if (part == null || part.length == 0) throw new FlashError(I18n.t("s0616","联系人表读到 0x") + Integer.toHexString(done) + I18n.t("s0617"," 就断了"));
            System.arraycopy(part, 0, all, done, Math.min(part.length, n));
            done += part.length;
            if (cb != null) cb.at(done, total);
            if (part.length < n) break;
        }
        List<Contact> out = new ArrayList<>();
        for (int i = 0; i < N_CONTACTS && (i + 1) * CONTACT_SIZE <= done; i++) {
            int addr = base + CONTACTS_OFF + i * CONTACT_SIZE;
            byte[] rec = new byte[CONTACT_SIZE];
            System.arraycopy(all, i * CONTACT_SIZE, rec, 0, CONTACT_SIZE);
            Contact c = decodeContact(i, addr, rec);
            if (c != null) out.add(c);
        }
        return out;
    }

    // ---- 开放固件：联系人 新建 / 删除 ------------------------------------------------
    // 依据固件 codeplug.c：24 字节一条，名字首字节 0xFF 就是空槽（没有位图），
    // 删除 = 整条写 0xFF、号码 4 字节清 0（codeplug_delete_contact 就是这么干的）。

    /** 造一条新联系人的 24 字节记录（名字 0xFF 补满、号码 BCD、类型、时隙覆盖）。 */
    public static byte[] contactRecord(String name, int id, int type, int ts) {
        byte[] rec = new byte[CONTACT_SIZE];
        java.util.Arrays.fill(rec, (byte) 0xFF);
        byte[] nm = Text.encodeName(name == null ? "" : name.trim());
        for (int i = 0; i < 16; i++) rec[i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        putBcd8(rec, 0x10, id);
        rec[0x14] = (byte) type;
        rec[0x15] = 0;                                  // 收亚音：没有
        rec[0x16] = 0;                                  // 提示音：默认
        rec[0x17] = (byte) (ts == 0 ? 0x01 : (ts - 1) << 1);
        return rec;
    }

    /** 第一个空槽的序号（0 基）；全满返回 -1。只读名字首字节，按 4 KB 一段扫。 */
    public static int contactFreeSlot(Port p, int base) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        for (int done = 0; done < N_CONTACTS * CONTACT_SIZE; done += 4096) {
            int n = Math.min(4096, N_CONTACTS * CONTACT_SIZE - done);
            byte[] part = dl.cpsReadBig(1, base + CONTACTS_OFF + done, n, 2);
            if (part == null || part.length == 0) throw new FlashError(I18n.t("s0618","找空槽时读到 0x") + Integer.toHexString(done) + I18n.t("s0617"," 就断了"));
            for (int i = 0; i + CONTACT_SIZE <= part.length; i += CONTACT_SIZE) {
                if ((part[i] & 0xFF) == 0xFF) return (done + i) / CONTACT_SIZE;
            }
            if (part.length < n) break;
        }
        return -1;
    }

    /** 写一条联系人记录：读扇区、换 24 字节、整扇区写回、再回读比对。调用方负责先存扇区备份。 */
    public static void writeContactRecord(Port p, int addr, byte[] rec) throws FlashError {
        int sector = addr & ~0xFFF, off = addr - sector;
        byte[] page = new DebugLink(p, 3000).cpsReadBig(1, sector, 4096, 3);
        if (page == null || page.length < 4096) throw new FlashError(I18n.t("s0619","读不到联系人所在扇区（0x") + Integer.toHexString(sector) + "）");
        System.arraycopy(rec, 0, page, off, CONTACT_SIZE);
        if (!new DebugLink(p, 3000).writeSector(sector, page)) throw new FlashError(I18n.t("s0620","电台拒绝写入联系人扇区"));
        byte[] back = new DebugLink(p, 3000).cpsReadBig(1, addr, CONTACT_SIZE, 3);
        for (int i = 0; i < CONTACT_SIZE; i++) {
            if (back == null || back.length < CONTACT_SIZE || back[i] != rec[i])
                throw new FlashError(I18n.t("s0621","回读不一致：偏移 ") + i);
        }
    }

    /** 删除 = 整条 0xFF、号码清 0，跟固件 codeplug_delete_contact 一致。 */
    public static void deleteContactRecord(Port p, Contact c) throws FlashError {
        byte[] rec = new byte[CONTACT_SIZE];
        java.util.Arrays.fill(rec, (byte) 0xFF);
        for (int i = 0; i < 4; i++) rec[0x10 + i] = 0;
        writeContactRecord(p, c.addr, rec);
    }

    // ---- 开放固件：区域 --------------------------------------------------------------
    public static final int ZONE_BITMAP = 0x8010, ZONE_DATA = 0x8030, ZONE_RECORD = 0xB0, N_ZONES = 68;

    public static final class Zone {
        public int index, addr;
        public String name = "";
        public int[] channels = new int[0];
        public byte[] raw;
        public boolean recode;
        public boolean isNew;     // 2.23.10：新建的区，写的时候还要把位图这一位置 1
    }

    public static List<Zone> zones(Port p, int base) throws FlashError {
        DebugLink dl = new DebugLink(p, 4000);
        byte[] map = dl.cpsReadBig(1, base + ZONE_BITMAP, 16, 2);
        if (map == null || map.length < 9) throw new FlashError(I18n.t("s0622","读不到区域位图"));
        List<Zone> out = new ArrayList<>();
        // 0.28.2：68 条本来是逐条读（68 个来回、每条只要 176 字节），改成一次把 0x8030 起的
        // 11,968 字节读回来再本地切；整段没读全才退回逐条。
        byte[] bulk = dl.cpsReadBig(1, base + ZONE_DATA, N_ZONES * ZONE_RECORD, 2);
        if (bulk != null && bulk.length < N_ZONES * ZONE_RECORD) bulk = null;
        for (int i = 0; i < N_ZONES; i++) {
            if (((map[i / 8] >> (i % 8)) & 1) == 0) continue;
            int addr = base + ZONE_DATA + i * ZONE_RECORD;
            byte[] r;
            if (bulk != null) {
                r = new byte[ZONE_RECORD];
                System.arraycopy(bulk, i * ZONE_RECORD, r, 0, ZONE_RECORD);
            } else {
                r = dl.cpsReadBig(1, addr, ZONE_RECORD, 2);
            }
            if (r == null || r.length < ZONE_RECORD) continue;
            Zone z = new Zone();
            z.index = i;
            z.addr = addr;
            z.name = Text.decode(r, 0, 16);
            if (Text.recodeName(r, 0, 16, z.name)) z.recode = true;
            List<Integer> ch = new ArrayList<>();
            for (int k = 0; k < 80; k++) {
                int n = (r[16 + 2 * k] & 0xFF) | ((r[17 + 2 * k] & 0xFF) << 8);
                if (n == 0) break;
                ch.add(n);
            }
            z.channels = new int[ch.size()];
            for (int k = 0; k < ch.size(); k++) z.channels[k] = ch.get(k);
            z.raw = r;
            out.add(z);
        }
        return out;
    }

    // ---- 通用：写任意小段（读回整扇区 → 改几个字节 → 整扇区写回 → 回读核对） --------------
    /** 写小段数据：先把所在 4 KB 扇区读回来，改掉这几个字节，再整扇区写回并回读核对。 */
    public static void writeRecord(Port p, int addr, byte[] data) throws FlashError {
        int sector = addr & ~0xFFF, off = addr - sector;
        DebugLink dl = new DebugLink(p, 3000);
        byte[] page = dl.cpsReadBig(1, sector, 0x1000, 3);
        if (page == null || page.length < 0x1000) {
            throw new FlashError(I18n.t("s0623","读不到扇区 0x") + Integer.toHexString(sector));
        }
        System.arraycopy(data, 0, page, off, Math.min(data.length, 0x1000 - off));
        if (!dl.writeSector(sector, page)) throw new FlashError(I18n.t("s0624","电台拒绝写入扇区 0x") + Integer.toHexString(sector));
        byte[] back = dl.cpsReadBig(1, addr, data.length, 3);
        if (back == null || back.length < data.length) throw new FlashError(I18n.t("s0625","回读不到刚写的这一段"));
        for (int i = 0; i < data.length; i++) {
            if (back[i] != data[i]) throw new FlashError(I18n.t("s0621","回读不一致：偏移 ") + i);
        }
    }

    // ---- 批量写：一个 4 KB 扇区只读一次、只写一次、只核对一次 --------------------------------
    /** 只认「读一个扇区 / 写一个扇区」两件事的口子：真机上是 DebugLink，冒烟里是内存数组。 */
    public interface SectorIo {
        byte[] read(int sector) throws FlashError;
        boolean write(int sector, byte[] page) throws FlashError;
    }

    /**
     * 逐条 writeRecord 的老问题：同一个扇区被反复读、反复擦写。
     * 1024 条联系人只占 6 个扇区、一个 bank 的 128 条信道只占 2 个、68 个区域只占 3 个——
     * 改 77 条信道就是 77 次 4 KB 读 + 77 次擦写 + 77 次回读，时间全花在重复搬运上。
     * 这里按扇区攒起来：每扇区读一次影子页、所有条目贴进去、写一次，最后把改动过的段读回来核对。
     * force=true 时和电台里一样的条也照写（「强制全写」）。返回真正改动的条数。
     */
    public static int writeRecords(Port p, List<Integer> addrs, List<byte[]> datas) throws FlashError {
        return writeRecords(p, addrs, datas, false, null);
    }

    public static int writeRecords(Port p, List<Integer> addrs, List<byte[]> datas,
                                   boolean force, Progress cb) throws FlashError {
        final DebugLink dl = new DebugLink(p, 3000);
        return writeRecords(new SectorIo() {
            public byte[] read(int sector) throws FlashError { return dl.cpsReadBig(1, sector, 0x1000, 3); }
            public boolean write(int sector, byte[] page) throws FlashError { return putSectorPage(dl, sector, page); }
        }, addrs, datas, force, cb);
    }

    public static int writeRecords(SectorIo io, List<Integer> addrs, List<byte[]> datas,
                                   boolean force, Progress cb) throws FlashError {
        if (addrs == null || datas == null || addrs.size() != datas.size()) return 0;
        java.util.TreeMap<Integer, byte[]> pages = new java.util.TreeMap<>();
        java.util.TreeMap<Integer, List<int[]>> spans = new java.util.TreeMap<>();
        int changed = 0;
        for (int i = 0; i < addrs.size(); i++) {
            int addr = addrs.get(i);
            byte[] data = datas.get(i);
            if (data == null || data.length == 0) continue;
            int sector = addr & ~0xFFF, off = addr - sector;
            int n1 = Math.min(data.length, 0x1000 - off);
            boolean diff = false;
            for (int pass = 0; pass < 2; pass++) {
                int seg = pass == 0 ? 0 : n1;
                int segLen = pass == 0 ? n1 : data.length - n1;
                if (segLen <= 0) continue;
                int segAddr = pass == 0 ? addr : sector + 0x1000;
                int segSector = segAddr & ~0xFFF;
                int at = segAddr - segSector;
                byte[] page = pages.get(segSector);
                if (page == null) {
                    byte[] got = io.read(segSector);
                    if (got == null || got.length < 0x1000) {
                        throw new FlashError(I18n.t("s0623","读不到扇区 0x") + Integer.toHexString(segSector));
                    }
                    page = got.clone();
                    pages.put(segSector, page);
                }
                boolean segDiff = false;
                for (int k = 0; k < segLen; k++) {
                    if (page[at + k] != data[seg + k]) { page[at + k] = data[seg + k]; segDiff = true; }
                }
                if (segDiff) {
                    diff = true;
                    List<int[]> l = spans.get(segSector);
                    if (l == null) { l = new ArrayList<>(); spans.put(segSector, l); }
                    l.add(new int[]{segAddr, segLen});
                }
            }
            if (force && !diff) {
                List<int[]> l = spans.get(sector);
                if (l == null) { l = new ArrayList<>(); spans.put(sector, l); }
                l.add(new int[]{addr, n1});
                if (data.length > n1) {
                    List<int[]> l2 = spans.get(sector + 0x1000);
                    if (l2 == null) { l2 = new ArrayList<>(); spans.put(sector + 0x1000, l2); }
                    l2.add(new int[]{sector + 0x1000, data.length - n1});
                }
                diff = true;
            }
            if (diff) changed++;
            if (cb != null) cb.at(i + 1, addrs.size());
        }
        for (Integer sec : new ArrayList<>(spans.keySet())) {
            byte[] page = pages.get(sec);
            if (page == null) continue;
            if (!io.write(sec.intValue(), page)) {
                throw new FlashError(I18n.t("s0624","电台拒绝写入扇区 0x") + Integer.toHexString(sec.intValue()));
            }
        }
        for (java.util.Map.Entry<Integer, List<int[]>> e : spans.entrySet()) {
            List<int[]> l = e.getValue();
            if (l.isEmpty()) continue;
            int lo = Integer.MAX_VALUE, hi = 0;
            for (int[] sp : l) { lo = Math.min(lo, sp[0]); hi = Math.max(hi, sp[0] + sp[1]); }
            byte[] back = readSpan(io, lo, hi - lo);
            if (back == null || back.length < hi - lo) {
                throw new FlashError(I18n.t("s0625","回读不到刚写的这一段") + " (0x" + Integer.toHexString(lo) + ")");
            }
            byte[] page = pages.get(e.getKey());
            for (int[] sp : l) {
                int at = sp[0] - lo;
                for (int k = 0; k < sp[1]; k++) {
                    byte want = page[sp[0] - e.getKey().intValue() + k];
                    if (back[at + k] != want) {
                        throw new FlashError(I18n.t("s0621","回读不一致：偏移 ") + Integer.toHexString(sp[0] + k));
                    }
                }
            }
        }
        return changed;
    }

    /** 跨扇区读一段（回读核对用）。 */
    static byte[] readSpan(SectorIo io, int addr, int len) throws FlashError {
        byte[] out = new byte[len];
        int got = 0;
        while (got < len) {
            int at = addr + got;
            int sector = at & ~0xFFF, off = at - sector;
            byte[] page = io.read(sector);
            if (page == null || page.length < 0x1000) return null;
            int n = Math.min(len - got, 0x1000 - off);
            System.arraycopy(page, off, out, got, n);
            got += n;
        }
        return out;
    }

    /** 写一页；电台偶尔在「提交」那一步不回话，隔一下再来一次。 */
    static boolean putSectorPage(DebugLink dl, int sector, byte[] page) throws FlashError {
        if (dl.writeSector(sector, page)) return true;
        try { Thread.sleep(700); } catch (InterruptedException ignored) { }
        return dl.writeSector(sector, page);
    }

    // ---- 开放固件：接收组列表（LIST_COUNTS 一字节一条计数，记录 80 字节） -------------------
    public static final int LIST_COUNTS = OpenFw.FL + 0x8D620, LISTS = OpenFw.FL + 0x8D6A0,
            LIST_SIZE = 80, N_LISTS = 76, LIST_MEMBERS = 32;

    public static final class RxList {
        public int index, addr, count;
        public String name = "";
        public int[] contacts = new int[0];
        public byte[] raw = new byte[LIST_SIZE];
        public boolean recode;

        public String line() {
            StringBuilder sb = new StringBuilder((index + 1) + ". " + (name.isEmpty() ? I18n.t("s0173","（未命名）") : name)
                    + "　" + contacts.length + I18n.t("s0463"," 个"));
            if (contacts.length > 0) {
                sb.append("：");
                int n = Math.min(10, contacts.length);
                for (int i = 0; i < n; i++) sb.append(contacts[i]).append(i + 1 < n ? "," : "");
                if (contacts.length > n) sb.append("…");
            }
            return sb.toString();
        }
    }

    public static List<RxList> rxLists(Port p, int base, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        byte[] counts = dl.cpsReadBig(1, base + LIST_COUNTS, N_LISTS, 2);
        if (counts == null || counts.length < N_LISTS) throw new FlashError(I18n.t("s0626","读不到接收组计数表（flash 段 +0x8D620）"));
        // 0.28.2：76 条记录一次读完再本地切（逐条读是 76 个来回）
        byte[] bulk = dl.cpsReadBig(1, base + LISTS, N_LISTS * LIST_SIZE, 2);
        if (bulk != null && bulk.length < N_LISTS * LIST_SIZE) bulk = null;
        List<RxList> out = new ArrayList<>();
        for (int i = 0; i < N_LISTS; i++) {
            int c = counts[i] & 0xFF;
            if (cb != null) cb.at(i + 1, N_LISTS);
            if (c == 0 || c == 0xFF) continue;
            int addr = base + LISTS + i * LIST_SIZE;
            byte[] r;
            if (bulk != null) {
                r = new byte[LIST_SIZE];
                System.arraycopy(bulk, i * LIST_SIZE, r, 0, LIST_SIZE);
            } else {
                r = dl.cpsReadBig(1, addr, LIST_SIZE, 2);
            }
            if (r == null || r.length < LIST_SIZE) continue;
            RxList l = new RxList();
            l.index = i;
            l.addr = addr;
            l.count = c;
            l.name = Text.decode(r, 0, 16);
            if (Text.recodeName(r, 0, 16, l.name)) l.recode = true;
            List<Integer> mem = new ArrayList<>();
            for (int k = 0; k < Math.min(c - 1, LIST_MEMBERS); k++) {
                int n = (r[16 + 2 * k] & 0xFF) | ((r[17 + 2 * k] & 0xFF) << 8);
                if (n == 0 || n > N_CONTACTS) break;
                mem.add(n);
            }
            l.contacts = new int[mem.size()];
            for (int k = 0; k < mem.size(); k++) l.contacts[k] = mem.get(k);
            l.raw = r;
            out.add(l);
        }
        return out;
    }

    /** 只改名字与成员，其余字节原样。返回错误提示，null = 成功。 */
    public static String applyRxList(RxList l, String name, int[] contacts) {
        if (name == null || name.trim().isEmpty()) return I18n.t("s0613","名字不能为空");
        byte[] nm = Text.encodeName(name);
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        if (contacts.length > LIST_MEMBERS) return I18n.t("s0627","成员最多 ") + LIST_MEMBERS + I18n.t("s0463"," 个");
        for (int n : contacts) {
            if (n < 1 || n > N_CONTACTS) return I18n.t("s0628","成员要填「联系人」的序号 1–") + N_CONTACTS;
        }
        byte[] r = l.raw;
        for (int i = 0; i < 16; i++) r[i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        // 只写到「新成员数 + 1 个 0 结束符」和「原成员数」里较大的那个，后面的字节原样保留
        int touch = Math.min(LIST_MEMBERS, Math.max(l.contacts.length, contacts.length) + 1);
        for (int k = 0; k < touch; k++) {
            int v = k < contacts.length ? contacts[k] : 0;
            r[16 + 2 * k] = (byte) v;
            r[17 + 2 * k] = (byte) (v >> 8);
        }
        l.name = name.trim();
        l.contacts = contacts.clone();
        l.count = contacts.length + 1;
        l.recode = false;
        return null;
    }

    /** 写回：列表记录和它那一字节计数分别在两个位置，各自读扇区改完写回。 */
    public static void writeRxList(Port p, int base, RxList l) throws FlashError {
        writeRecord(p, base + LISTS + l.index * LIST_SIZE, l.raw);
        writeRecord(p, base + LIST_COUNTS + l.index, new byte[]{(byte) (l.contacts.length + 1)});
    }

    /** 删一条接收组：80 字节记录整条 0xFF，计数写 0。 */
    public static void deleteRxList(Port p, int base, RxList l) throws FlashError {
        byte[] bb = new byte[LIST_SIZE];
        java.util.Arrays.fill(bb, (byte) 0xFF);
        writeRecord(p, base + LISTS + l.index * LIST_SIZE, bb);
        writeRecord(p, base + LIST_COUNTS + l.index, new byte[]{0});
    }

    // ---- 开放固件：DTMF 联系人（32 字节一条，名字 16 + 数码 16 个键位下标） -------------------
    public static final int DTMF_BASE = OpenFw.EE + 0x2F88, DTMF_SIZE = 32, N_DTMF = 63;
    public static final String DTMF_KEYS = "0123456789ABCD*#";

    public static final class Dtmf {
        public int index, addr;
        public String name = "", code = "";
        public byte[] raw = new byte[DTMF_SIZE];
        public boolean recode;

        public String line() { return (index + 1) + ". " + (name.isEmpty() ? I18n.t("s0173","（未命名）") : name) + "　" + code; }
    }

    public static List<Dtmf> dtmfContacts(Port p, int base) throws FlashError {
        int total = N_DTMF * DTMF_SIZE;
        byte[] all = new DebugLink(p, 3000).cpsReadBig(1, base + DTMF_BASE, total, 2);
        if (all == null || all.length < total) {
            throw new FlashError(I18n.t("s0629","读不到 DTMF 联系人区（ecu 段 +0x2F88，只读到 ")
                    + (all == null ? 0 : all.length) + "/" + total + I18n.t("s0531"," 字节）"));
        }
        List<Dtmf> out = new ArrayList<>();
        for (int i = 0; i < N_DTMF; i++) {
            byte[] r = new byte[DTMF_SIZE];
            System.arraycopy(all, i * DTMF_SIZE, r, 0, DTMF_SIZE);
            if ((r[0] & 0xFF) == 0xFF || (r[0] & 0xFF) == 0x00) continue;
            Dtmf d = new Dtmf();
            d.index = i;
            d.addr = base + DTMF_BASE + i * DTMF_SIZE;
            d.name = Text.decode(r, 0, 16);
            if (Text.recodeName(r, 0, 16, d.name)) d.recode = true;
            d.code = decodeDtmfCode(r);
            d.raw = r;
            out.add(d);
        }
        return out;
    }

    /** 32 字节记录里的数码：16 起每字节一个键位下标，0xFF/0x00 收尾。 */
    static String decodeDtmfCode(byte[] r) {
        StringBuilder code = new StringBuilder();
        for (int k = 16; k < DTMF_SIZE && k < r.length && (r[k] & 0xFF) < 16; k++) {
            // 有些固件把没用到的数码位写成 0x00（不是 0xFF）：这时 0 只是补位，不是真的拨号「0」
            if ((r[k] & 0xFF) == 0 && tailBlank(r, k + 1)) break;
            code.append(DTMF_KEYS.charAt(r[k] & 0xFF));
        }
        return code.toString();
    }

    /** 后面全是 0x00 / 0xFF 就算补位。 */
    static boolean tailBlank(byte[] b, int from) {
        for (int i = from; i < b.length; i++) {
            int v = b[i] & 0xFF;
            if (v != 0x00 && v != 0xFF) return false;
        }
        return true;
    }

    public static String applyDtmf(Dtmf d, String name, String code) {
        if (name == null || name.trim().isEmpty()) return I18n.t("s0613","名字不能为空");
        byte[] nm = Text.encodeName(name);
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        String c = code == null ? "" : code.trim().toUpperCase(Locale.US);
        if (c.isEmpty()) return I18n.t("s0630","数码不能为空");
        if (c.length() > 16) return I18n.t("s0631","数码最多 16 位（现在 ") + c.length() + I18n.t("s0632"," 位）");
        for (int i = 0; i < c.length(); i++) {
            if (DTMF_KEYS.indexOf(c.charAt(i)) < 0) return I18n.t("s0633","数码只能用 0-9 A-D * #（第 ") + (i + 1) + I18n.t("s0634"," 位是 ") + c.charAt(i) + "）";
        }
        byte[] r = d.raw;
        for (int i = 0; i < 16; i++) r[i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        for (int i = 16; i < DTMF_SIZE; i++) r[i] = (byte) 0xFF;
        for (int i = 0; i < c.length(); i++) r[16 + i] = (byte) DTMF_KEYS.indexOf(c.charAt(i));
        d.name = name.trim();
        d.code = c;
        d.recode = false;
        return null;
    }

    /** 删一条 DTMF：整条 32 字节写 0xFF（名字首字节 0xFF 即空槽）。 */
    public static void deleteDtmf(Port p, Dtmf d) throws FlashError {
        byte[] z = new byte[DTMF_SIZE];
        java.util.Arrays.fill(z, (byte) 0xFF);
        writeRecord(p, d.addr, z);
    }

    public static void writeDtmf(Port p, Dtmf d) throws FlashError {
        writeRecord(p, d.addr, d.raw);
    }

    // ---- 开放固件：区域改名 / 改成员 ------------------------------------------------------
    /** 只改名字与成员信道号，记录里 16+2×80 之后的字节原样保留。 */
    public static String applyZone(Zone z, String name, int[] channels) {
        if (name == null || name.trim().isEmpty()) return I18n.t("s0613","名字不能为空");
        byte[] nm = Text.encodeName(name);
        if (nm.length > 16) return Text.tooLongName(nm.length, 16);
        if (channels.length > 80) return I18n.t("s0635","一个区最多 80 条信道");
        for (int n : channels) if (n < 1 || n > 1024) return I18n.t("s0636","成员要填信道序号 1–1024");
        byte[] r = z.raw;
        for (int i = 0; i < 16; i++) r[i] = (byte) (i < nm.length ? nm[i] : 0xFF);
        // 同接收组：只写到新旧成员数里较大的那个 + 一个 0，记录尾部其它字节不动
        int touch = Math.min(80, Math.max(z.channels.length, channels.length) + 1);
        for (int k = 0; k < touch; k++) {
            int v = k < channels.length ? channels[k] : 0;
            r[16 + 2 * k] = (byte) v;
            r[17 + 2 * k] = (byte) (v >> 8);
        }
        z.name = name.trim();
        z.channels = channels.clone();
        z.recode = false;
        return null;
    }

    public static void writeZone(Port p, Zone z) throws FlashError {
        writeRecord(p, z.addr, z.raw);
    }

    /** 2.23.10：新加一个区 —— 记录写进去，还要把位图上这一位置 1（不置位电台不认这个区）。 */
    public static void addZone(Port p, int base, Zone z) throws FlashError {
        writeRecord(p, z.addr, z.raw);
        int baddr = base + ZONE_BITMAP + z.index / 8;
        byte[] one = new DebugLink(p, 3000).cpsReadBig(1, baddr, 1, 2);
        if (one == null || one.length < 1) throw new FlashError(I18n.t("s0622","读不到区域位图"));
        int b = (one[0] & 0xFF) | (1 << (z.index % 8));
        writeRecord(p, baddr, new byte[]{(byte) b});
    }

    /** 删一个区：记录整条 0xFF，位图那一位置 0（addZone 反着来）。 */
    public static void deleteZone(Port p, int base, Zone z) throws FlashError {
        byte[] ff = new byte[ZONE_RECORD];
        java.util.Arrays.fill(ff, (byte) 0xFF);
        writeRecord(p, z.addr, ff);
        int baddr = base + ZONE_BITMAP + z.index / 8;
        byte[] one = new DebugLink(p, 3000).cpsReadBig(1, baddr, 1, 2);
        if (one == null || one.length < 1) throw new FlashError(I18n.t("s0622","读不到区域位图"));
        int b = (one[0] & 0xFF) & ~(1 << (z.index % 8));
        writeRecord(p, baddr, new byte[]{(byte) b});
    }

    /** 第一个空区（位图上这一位是 0 就算空）。-1 = 满了。 */
    public static int zoneFreeSlot(Port p, int base) throws FlashError {
        byte[] map = new DebugLink(p, 3000).cpsReadBig(1, base + ZONE_BITMAP, 16, 2);
        if (map == null || map.length < 9) throw new FlashError(I18n.t("s0622","读不到区域位图"));
        for (int i = 0; i < N_ZONES; i++) if (((map[i / 8] >> (i % 8)) & 1) == 0) return i;
        return -1;
    }

    /** 第一条空 DTMF 格（首字节 0xFF 或 0x00 算空）。-1 = 满了。 */
    public static int dtmfFreeSlot(Port p, int base) throws FlashError {
        int total = N_DTMF * DTMF_SIZE;
        byte[] all = new DebugLink(p, 3000).cpsReadBig(1, base + DTMF_BASE, total, 2);
        if (all == null || all.length < total) throw new FlashError(I18n.t("s0637","读不到 DTMF 联系人区"));
        for (int i = 0; i < N_DTMF; i++) {
            int b = all[i * DTMF_SIZE] & 0xFF;
            if (b == 0xFF || b == 0x00) return i;
        }
        return -1;
    }

    /** 第一个空接收组（计数 0 或 0xFF 算空）。-1 = 满了。 */
    public static int rxListFreeSlot(Port p, int base) throws FlashError {
        byte[] counts = new DebugLink(p, 3000).cpsReadBig(1, base + LIST_COUNTS, N_LISTS, 2);
        if (counts == null || counts.length < N_LISTS) throw new FlashError(I18n.t("s0638","读不到接收组计数表"));
        for (int i = 0; i < N_LISTS; i++) {
            int v = counts[i] & 0xFF;
            if (v == 0 || v == 0xFF) return i;
        }
        return -1;
    }

    // ---- 原厂：台站信息（settings 块 0x04 的开机两行、ids 块 0x67 的 DMR ID/呼号） ------------
    public static final int STK_SETTINGS = 0x04, STK_IDS = 0x67, STK_NAME = 14, STK_CALL = 13;

    public static final class StockGeneral {
        public String boot1 = "", boot2 = "", callsign = "";
        public int dmrId;
        public int settingsAddr = -1, idsAddr = -1;
        public byte[] settingsPage, idsPage;
        public boolean hasSettings, hasIds;
    }

    /** 每页最后一个字节是它的逻辑块号：只读 1 字节探标签，命中再读整页。 */
    public static int[] findStockBlock(Port p, int block, Progress cb) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        int pages = (Codeplug.PAGES_END - Codeplug.PAGES_START) / Codeplug.PAGE;
        for (int i = 0; i < pages; i++) {
            int a = Codeplug.PAGES_START + i * Codeplug.PAGE;
            byte[] tag = dl.cpsReadBig(1, a + Codeplug.PAGE - 1, 1, 2);
            if (cb != null) cb.at(i + 1, pages);
            if (tag == null || tag.length < 1) continue;
            if ((tag[0] & 0xFF) == block) return new int[]{a};
        }
        return null;
    }

    static String asciiN(byte[] b, int off, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n && off + i < b.length; i++) {
            int c = b[off + i] & 0xFF;
            if (c == 0x00 || c == 0xFF) break;
            if (c < 0x20 || c > 0x7E) return "";
            sb.append((char) c);
        }
        return sb.toString();
    }

    /** 读原厂台站信息：开机两行在 settings 页 0x01/0x0F（各 14 字节），DMR ID 在 ids 页的记录里。 */
    public static StockGeneral stockGeneral(Port p, Progress cb) throws FlashError {
        StockGeneral g = new StockGeneral();
        int[] st = findStockBlock(p, STK_SETTINGS, cb);
        if (st != null) {
            byte[] page = new DebugLink(p, 3000).cpsReadBig(1, st[0], Codeplug.PAGE, 3);
            if (page != null && page.length == Codeplug.PAGE) {
                g.hasSettings = true;
                g.settingsAddr = st[0];
                g.settingsPage = page;
                g.boot1 = asciiN(page, 0x01, STK_NAME);
                g.boot2 = asciiN(page, 0x0F, STK_NAME);
            }
        }
        int[] id = findStockBlock(p, STK_IDS, null);
        if (id != null) {
            byte[] page = new DebugLink(p, 3000).cpsReadBig(1, id[0], Codeplug.PAGE, 3);
            if (page != null && page.length == Codeplug.PAGE) {
                g.hasIds = true;
                g.idsAddr = id[0];
                g.idsPage = page;
                int n = Math.min(page[0] & 0xFF, 255);
                for (int i = 0; i < n; i++) {
                    int a = 0x10 + i * 0x10;
                    if (a + 0x10 > Codeplug.PAGE - 1) break;
                    int v = (page[a] & 0xFF) | ((page[a + 1] & 0xFF) << 8) | ((page[a + 2] & 0xFF) << 16);
                    if (v >= 1 && v <= 16776415) {
                        g.dmrId = v;
                        g.callsign = asciiN(page, a + 3, STK_CALL);
                        break;
                    }
                }
            }
        }
        if (!g.hasSettings && !g.hasIds) {
            throw new FlashError(I18n.t("s0639","没找到 settings(0x04) / ids(0x67) 页——这台的数据区不像原厂布局"));
        }
        return g;
    }

    static String putAscii(byte[] page, int off, String text, int maxBytes) {
        String t = text == null ? "" : text.trim();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 0x20 || c > 0x7E) return I18n.t("s0640","原厂这一栏只支持 ASCII（英文、数字、空格），第 ") + (i + 1) + I18n.t("s0641"," 个字符是「") + c + "」";
        }
        if (t.length() > maxBytes) return I18n.t("s0642","最多 ") + maxBytes + I18n.t("s0643"," 个字符（现在 ") + t.length() + I18n.t("s0644"," 个）");
        for (int i = 0; i < maxBytes; i++) page[off + i] = (byte) (i < t.length() ? t.charAt(i) : 0x00);
        return null;
    }

    /** 写原厂台站信息：两行各 14 字节（NUL 结尾，短了就补 0），DMR ID 写回它原来那条记录。 */
    public static String applyStockGeneral(StockGeneral g, String boot1, String boot2, String callsign, String idText) {
        if (g.hasSettings) {
            String e = putAscii(g.settingsPage, 0x01, boot1, STK_NAME);
            if (e != null) return I18n.t("s0645","开机第一行：") + e;
            e = putAscii(g.settingsPage, 0x0F, boot2, STK_NAME);
            if (e != null) return I18n.t("s0646","开机第二行：") + e;
        }
        if (g.hasIds) {
            int id;
            try { id = Integer.parseInt(idText == null ? "" : idText.trim()); }
            catch (NumberFormatException ex) { return I18n.t("s0647","DMR ID 要填数字"); }
            if (id < 1 || id > 16776415) return I18n.t("s0648","DMR ID 范围 1–16776415");
            if (g.dmrId <= 0) return I18n.t("s0649","这台的 ids 页里没有现成的 DMR ID 记录，先别加——我不清楚它这条记录的其它字节怎么填");
            int a = -1;
            int n = Math.min(g.idsPage[0] & 0xFF, 255);
            for (int i = 0; i < n; i++) {
                int o = 0x10 + i * 0x10;
                if (o + 0x10 > Codeplug.PAGE - 1) break;
                int v = (g.idsPage[o] & 0xFF) | ((g.idsPage[o + 1] & 0xFF) << 8) | ((g.idsPage[o + 2] & 0xFF) << 16);
                if (v == g.dmrId) { a = o; break; }
            }
            if (a < 0) return I18n.t("s0650","找不到原来那条 DMR ID 记录");
            g.idsPage[a] = (byte) id;
            g.idsPage[a + 1] = (byte) (id >> 8);
            g.idsPage[a + 2] = (byte) (id >> 16);
            String e = putAscii(g.idsPage, a + 3, callsign, STK_CALL);
            if (e != null) return I18n.t("s0651","呼号：") + e;
            g.dmrId = id;
            g.callsign = callsign == null ? "" : callsign.trim();
        }
        if (g.hasSettings) {
            g.boot1 = boot1 == null ? "" : boot1.trim();
            g.boot2 = boot2 == null ? "" : boot2.trim();
        }
        return null;
    }

    public static void writeStockGeneral(Port p, StockGeneral g) throws FlashError {
        if (g.hasSettings && g.settingsPage != null) writeRecord(p, g.settingsAddr, g.settingsPage);
        if (g.hasIds && g.idsPage != null) writeRecord(p, g.idsAddr, g.idsPage);
    }

    // ---- 原厂：信道全字段 -------------------------------------------------------------
    /** 原厂功率档：0x18 位 1-2 的档位名（stock_baofeng.js 的 POWER = [Low, Mid, High]）。 */
    public static final String[] STOCK_POWER = {I18n.t("s0652","低"), I18n.t("s0653","中"), I18n.t("s0654","高")};

    public interface Progress { void at(int done, int total); }

    /** 原厂信道记录的功率档（0–2）。 */
    public static int stockPower(byte[] r) {
        int i = (r[0x18] >> 1) & 3;
        return i <= 2 ? i : 2;
    }

    /** 原厂信道记录：数字/模拟、带宽、扫描表、时隙、色码、接收组、发射联系人号。 */
    public static String stockSummary(byte[] r) {
        boolean dmr = (r[0x18] & 0x10) != 0;
        int bw = (r[0x19] & 0x80) != 0 ? 25 : 12;
        int scan = (r[0x19] >> 2) & 0x1F;
        int ts = (r[0x1D] & 0x10) != 0 ? 2 : 1;
        int cc = r[0x1D] & 0x0F;
        int list = r[0x1F] & 0xFF;
        return (dmr ? "DMR" : I18n.t("s0655","模拟")) + "　" + bw + "k　" + STOCK_POWER[stockPower(r)] + I18n.t("s0656","功率")
                + (dmr ? "　CC" + cc + " TS" + ts : "")
                + (scan != 0 ? I18n.t("s0657","　扫描表") + scan : "")
                + (list != 0 ? I18n.t("s0658","　接收组") + list : "");
    }

    /**
     * 原厂记录全字段写回：数字/模拟、功率档、带宽、扫描表、时隙、色码、接收组。
     * 这些位移自 stock_baofeng.js 的读法，写的时候只动它读的那几位，别处不动。
     */
    public static String applyStock(byte[] page, int off, boolean dmr, int power, boolean wide,
                                    int scanList, int ts, int colour, int rxList) {
        byte[] r = new byte[Codeplug.CH];
        System.arraycopy(page, off, r, 0, Codeplug.CH);
        String err = applyStock(r, dmr, power, wide, scanList, ts, colour, rxList);
        if (err != null) return err;
        System.arraycopy(r, 0, page, off, Codeplug.CH);
        return null;
    }

    public static String applyStock(byte[] r, boolean dmr, int power, boolean wide, int scanList,
                                    int ts, int colour, int rxList) {
        if (power < 0 || power > 2) return I18n.t("s0659","功率档只有 低/中/高");
        if (scanList < 0 || scanList > 31) return I18n.t("s0660","扫描表号 0–31");
        if (colour < 0 || colour > 15) return I18n.t("s0234","色码 0–15");
        if (rxList < 0 || rxList > 255) return I18n.t("s0661","接收组号 0–255");
        r[0x18] = (byte) ((r[0x18] & ~0x16) | (dmr ? 0x10 : 0) | (power << 1));
        r[0x19] = (byte) ((r[0x19] & ~0xFC) | (wide ? 0x80 : 0) | ((scanList & 0x1F) << 2));
        r[0x1D] = (byte) ((r[0x1D] & ~0x1F) | (ts == 2 ? 0x10 : 0) | (colour & 0x0F));
        r[0x1F] = (byte) rxList;
        return null;
    }

    // ---- 原厂：台站信息（settings 块 0x04 的开机两行、ids 块 0x67 的 DMR ID）------------
    public static final int BLK_SETTINGS = 0x04, BLK_IDS = 0x67, BLK_TXCONTACTS = 0x42, BLK_CONTACTS = 0x44;

    /** 从整段 dump 里找某个逻辑块所在页（4 KB），没找到返回 null。 */
    public static byte[] blockPage(byte[] dump, int block) {
        for (int a = 0; a + Codeplug.PAGE <= dump.length; a += Codeplug.PAGE) {
            int id = dump[a + Codeplug.PAGE - 1] & 0xFF;
            if (id == block) {
                byte[] p = new byte[Codeplug.PAGE];
                System.arraycopy(dump, a, p, 0, Codeplug.PAGE);
                return p;
            }
        }
        return null;
    }
}
