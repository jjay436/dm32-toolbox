package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;

/**
 * WaveX（wavexradio.com/dm32）自己的码表与串口协议，移植自它站点 CPS 的 wx-core.js。
 *
 * 帧：AB CD cmd lenLo lenHi payload… sum，sum = 从 cmd 到 payload 末字节的累加和低 8 位；
 * 回应：AB CD (cmd|0x80) lenLo lenHi payload… sum，同样从 cmd|0x80 开始累加。
 *
 * 命令：I 认亲（名字 24 字节 + 设置块长度/layout/flashId/电缆），N 容量与计数，
 * L 读一个 4 KB 扇区的 1 KB 分片，H 写一个分片，Y 清空分区（写之前必须），
 * U 写卫星扇区的一个分片，V 恢复固件自带卫星表。
 *
 * 信道区 = 48 个 4 KB 扇区（196,608 字节）：扇区 0 是头，magic "WXC1"；
 * 分区表 16 + 24*n；分区成员表在 4096 起（u16 记录号）；记录在 12288 起，每条 40 字节。
 */
public final class WaveX {
    public static final int SEC = 4096, SECS = 48, SIZE = SEC * SECS;
    public static final int MEMB = SEC, RECS = 3 * SEC, REC = 40, RXG_AT = 0xC20;

    public static final int[] MODE_V = {0, 100, 101, 1, 3, 2, 4, 5, 6, 7, 8};
    public static final String[] MODE_NAMES = {"FM", "AM", "SSB", "DMR", "P25", "NXDN", "NXDN 9600", "dPMR", "YSF", "M17", "D-STAR"};

    public static final class Info {
        public String name = "", version = "";
        public int settingsSize, layout, flashId, cable;
        public int ids, zones, sats;
        public boolean channels, readInto, zonesAll, hash, satFromList;
    }

    public static final class Rec {
        public int index;          // 记录号
        public String name = "";
        public int rx, tx;
        public String rxTone = "", txTone = "";
        public int mode;           // MODE_NAMES 下标
        public int cc, ts, power, sq, rxg;
        public long tg;
        public boolean wide, group, skip;
        public byte[] raw = new byte[REC];
        public boolean changed;

        public String modeName() { return MODE_NAMES[mode]; }
        public String freqText() { return String.format("%.5f / %.5f", rx / 1e6, tx == 0 ? rx / 1e6 : tx / 1e6); }
    }

    // ---------------------------------------------------------------- 链路

    public static final class Link {
        private final Port port;
        private final int timeout;

        public Link(Port port, int timeoutMs) { this.port = port; this.timeout = timeoutMs; }

        static byte[] frame(int cmd, byte[] payload) {
            byte[] f = new byte[6 + payload.length];
            f[0] = (byte) 0xAB; f[1] = (byte) 0xCD; f[2] = (byte) cmd;
            f[3] = (byte) (payload.length & 0xFF); f[4] = (byte) (payload.length >> 8);
            System.arraycopy(payload, 0, f, 5, payload.length);
            int s = 0;
            for (int i = 2; i < 5 + payload.length; i++) s += f[i] & 0xFF;
            f[5 + payload.length] = (byte) (s & 0xFF);
            return f;
        }

        /** 在收到的字节里找一帧；找不到返回 null。 */
        static byte[] take(ByteArrayOutputStream buf, int want, int needLen) {
            byte[] b = buf.toByteArray();
            for (int i = 0; i + 6 <= b.length; i++) {
                if ((b[i] & 0xFF) != 0xAB || (b[i + 1] & 0xFF) != 0xCD || (b[i + 2] & 0xFF) != (want & 0xFF)) continue;
                int n = (b[i + 3] & 0xFF) | ((b[i + 4] & 0xFF) << 8);
                if (n > 1100 || (needLen > 0 && n != needLen) || i + 6 + n > b.length) continue;
                int s = 0;
                for (int k = i + 2; k < i + 5 + n; k++) s += b[k] & 0xFF;
                if ((s & 0xFF) != (b[i + 5 + n] & 0xFF)) continue;
                byte[] out = new byte[n];
                System.arraycopy(b, i + 5, out, 0, n);
                buf.reset();
                if (i + 6 + n < b.length) buf.write(b, i + 6 + n, b.length - (i + 6 + n));
                return out;
            }
            return null;
        }

        public byte[] request(int cmd, byte[] payload, int needLen) throws FlashError {
            return request(cmd, payload, needLen, 3, timeout);
        }

        public byte[] request(int cmd, byte[] payload, int needLen, int tries, int ms) throws FlashError {
            byte[] f = frame(cmd, payload);
            for (int a = 0; a < tries; a++) {
                port.resetInput();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                if (f.length <= 64) {
                    port.write(f);
                } else {
                    for (int i = 0; i < f.length; i += 16) {     // 长帧分 16 字节发，1.1.1 的固件全速会丢字节
                        int n = Math.min(16, f.length - i);
                        byte[] part = new byte[n];
                        System.arraycopy(f, i, part, 0, n);
                        port.write(part);
                        try { Thread.sleep(3); } catch (InterruptedException ignored) { }
                    }
                }
                long deadline = System.currentTimeMillis() + ms;
                while (System.currentTimeMillis() < deadline) {
                    byte[] r = take(buf, cmd | 0x80, needLen);
                    if (r != null) return r;
                    byte[] chunk = port.readExact(2048, 120);
                    if (chunk != null && chunk.length > 0) buf.write(chunk, 0, chunk.length);
                }
                byte[] r = take(buf, cmd | 0x80, needLen);
                if (r != null) return r;
            }
            throw new FlashError("电台没回应命令 '" + (char) cmd + "'");
        }
    }

    // ---------------------------------------------------------------- 认亲 / 计数

    public static Info hello(Port p) throws FlashError {
        Link l = new Link(p, 1500);
        Info i = parseInfo(l.request('I', new byte[0], 0));
        byte[] n = l.request('N', new byte[0], 0);
        fillCounts(i, n);
        return i;
    }

    /** 快速认亲：只发一次 I，700 ms 等；不像 WaveX 就返回 null。 */
    public static Info probeQuick(Port p) {
        try {
            Info i = parseInfo(new Link(p, 700).request('I', new byte[0], 0, 1, 700));
            return i;
        } catch (Throwable t) {
            return null;
        }
    }

    static Info parseInfo(byte[] r) throws FlashError {
        if (r.length < 27) throw new FlashError("回应太短");
        StringBuilder nm = new StringBuilder();
        for (int i = 0; i < 24 && i < r.length && r[i] != 0; i++) nm.append((char) (r[i] & 0xFF));
        Info i = new Info();
        i.name = nm.toString().trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+\\.\\d+(\\.\\d+)?)").matcher(i.name);
        if (m.find()) i.version = m.group(1);
        i.settingsSize = (r[24] & 0xFF) | ((r[25] & 0xFF) << 8);
        i.layout = r[26] & 0xFF;
        if (r.length >= 32) i.flashId = le32(r, 28);
        if (r.length > 32) i.cable = r[32] & 0xFF;
        if (!i.name.startsWith("WAVEX DM-32")) throw new FlashError("回应的不是 WaveX：" + i.name);
        return i;
    }

    static void fillCounts(Info i, byte[] n) {
        if (n.length >= 12) {
            i.ids = le32(n, 0);
            i.zones = n[11] & 0xFF;
            i.channels = n.length > 12 && n[12] == 1;
            if (n.length >= 13) i.sats = n[8] & 0xFF;
            if (n.length >= 14) {
                i.readInto = (n[13] & 1) != 0;
                i.zonesAll = (n[13] & 2) != 0;
                i.hash = (n[13] & 4) != 0;
            }
        }
    }

    /** 只认亲，不抛异常：是 WaveX 返回 Info，不是返回 null。 */
    public static Info probe(Port p) {
        try { return hello(p); } catch (Throwable t) { return null; }
    }

    // ---------------------------------------------------------------- 读整片信道区

    /** 读一个 4 KB 扇区（4 个 1 KB 分片）。 */
    static void readSector(Link l, byte[] img, int s) throws FlashError {
        for (int part = 0; part < 4; part++) {
            byte[] chunk = l.request('L', new byte[]{(byte) (s & 0xFF), (byte) (s >> 8), (byte) part}, 1024);
            System.arraycopy(chunk, 0, img, s * SEC + part * 1024, 1024);
        }
    }

    /**
     * 读整片信道区，但按官方 CPS 的读法只碰该碰的扇区：
     * 先读 0、1 两个扇区（头 + 分区成员表），按头里的分区表算出真正被点到的记录在哪些扇区，只读这些。
     * 全拉 48 个扇区是 192 次请求，二三十分钟的慢线上会读到一半就超时，读出来的也不比这多。
     * 没读到的扇区留在 0xFF：写回时和读到的基线一比就知道该不该动，绝不会拿 0xFF 去覆盖电台。
     */
    public static byte[] readImage(Port p, Progress cb) throws FlashError {
        Link l = new Link(p, 3000);
        byte[] img = new byte[SIZE];
        java.util.Arrays.fill(img, (byte) 0xFF);
        readSector(l, img, 0);
        readSector(l, img, 1);
        int done = 2;
        java.util.TreeSet<Integer> need = new java.util.TreeSet<>();
        int mx = 0;
        if (isImage(img)) {
            int nz = Math.min(128, le16(img, 4));
            for (int z = 0; z < nz; z++) {
                int e = 16 + 24 * z;
                int f = le16(img, e + 16), n = le16(img, e + 18);
                if (f < 4096 && f + n <= 4096) mx = Math.max(mx, f + n);
            }
            if (mx > 2048) need.add(2);
            int last = mx > 2048 ? 2 : 1;
            for (int i = 0; i < Math.min(mx, 4096); i++) {
                int sec = 1 + (i >> 11);
                if (sec > last) break;
                int rec = le16(img, sec * SEC + 2 * (i & 2047));
                if (rec < 0 || rec >= 1024) continue;
                need.add(3 + (rec * REC) / SEC);
                need.add(3 + (rec * REC + REC - 1) / SEC);
            }
        }
        if (cb != null) cb.at(done, done + need.size());
        for (int s : need) {
            if (s <= 2 || s >= SECS) continue;
            readSector(l, img, s);
            if (cb != null) cb.at(++done, done + (need.size() - 1));
        }
        return img;
    }

    public interface Progress { void at(int done, int total); }

    public static boolean isImage(byte[] img) {
        return img != null && img.length == SIZE && (img[0] & 0xFF) == 0x57 && (img[1] & 0xFF) == 0x58
                && (img[2] & 0xFF) == 0x43 && (img[3] & 0xFF) == 0x31;
    }

    static int le16(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }
    static int le32(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24); }

    /** 从映像里把「用到的」记录挑出来：分区里点到的记录号，按首次出现排序。 */
    public static java.util.List<Rec> parse(byte[] img) {
        java.util.List<Rec> out = new java.util.ArrayList<>();
        if (!isImage(img)) return out;
        int nz = Math.min(128, le16(img, 4));
        java.util.LinkedHashSet<Integer> seen = new java.util.LinkedHashSet<>();
        for (int z = 0; z < nz; z++) {
            int e = 16 + 24 * z;
            int first = le16(img, e + 16), count = le16(img, e + 18);
            if (first >= 4096 || first + count > 4096) continue;
            for (int i = 0; i < count; i++) {
                int rec = le16(img, MEMB + 2 * (first + i));
                if (rec < 0 || rec * REC + REC > SIZE) continue;
                seen.add(rec);
            }
        }
        for (int rec : seen) {
            byte[] r = new byte[REC];
            System.arraycopy(img, RECS + REC * rec, r, 0, REC);
            Rec c = decode(rec, r);
            if (c != null) out.add(c);
        }
        return out;
    }

    static String txt(byte[] b, int o, int n) {
        return Text.decode(b, o, n);
    }

    static Rec decode(int index, byte[] r) {
        if (le32(r, 14) == -1) return null;
        Rec c = new Rec();
        c.index = index;
        c.raw = r.clone();
        c.name = txt(r, 0, 14);
        c.rx = le32(r, 14);
        int tx = le32(r, 18);
        c.tx = (tx == -1 || tx < 16_000_000) ? 0 : tx;
        int rt = le16(r, 22), tt = le16(r, 24);
        c.rxTone = rt == 0xFFFF ? "" : toneText(rt);
        c.txTone = tt == 0xFFFF ? "" : toneText(tt);
        int f = r[26] & 0xFF, dg = r[27] & 0xFF;
        int mode = dg;
        if (dg <= 8) {
            boolean ff = f == 0xFF;
            int am = (ff || dg != 0) ? 0 : (f >> 2) & 3;
            mode = am == 1 ? 100 : am == 2 ? 101 : dg;
        } else {
            mode = 1000 + dg;
        }
        int idx = 0;
        for (int i = 0; i < MODE_V.length; i++) if (MODE_V[i] == mode) idx = i;
        c.mode = idx;
        c.wide = (f & 1) != 0;
        c.group = (f & 2) != 0;
        c.skip = (f & 0x40) != 0;
        c.power = (f >> 4) & 3;
        c.cc = (r[28] & 0xFF) & 15;
        c.ts = (r[28] & 0x10) != 0 ? 2 : 1;
        c.sq = (r[29] & 0xFF) <= 10 ? (r[29] & 0xFF) : 0;
        c.tg = le32(r, 30) == -1 ? 0 : (le32(r, 30) & 0xFFFFFFFFL);
        c.rxg = (r[34] & 0xFF) <= 16 ? (r[34] & 0xFF) : 0;
        return c;
    }

    static String toneText(int v) {
        if ((v & 0x8000) != 0) {
            String d = Integer.toOctalString(v & 0x1FF);
            while (d.length() < 3) d = "0" + d;
            return "D" + d + ((v & 0x4000) != 0 ? "I" : "N");
        }
        return String.format(java.util.Locale.US, "%.1f", v / 10.0);
    }

    static int toneWord(String s) {
        if (s == null) return 0;
        s = s.trim().toUpperCase();
        if (s.isEmpty()) return 0;
        if (s.startsWith("D")) {
            String d = s.substring(1).replaceAll("[^0-7]", "");
            if (d.length() != 3) return -1;
            int v = 0x8000 | Integer.parseInt(d, 8);
            if (s.endsWith("I") || s.endsWith("R")) v |= 0x4000;
            return v;
        }
        try {
            int tenths = (int) Math.round(Double.parseDouble(s) * 10);
            if (tenths < 300 || tenths > 3000) return -1;
            return tenths;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 把一条记录写回映像的对应位置。返回错误提示，null = 成功。 */
    public static String apply(byte[] img, Rec c, String name, String rxMhz, String txMhz, int mode,
                               String cc, int ts, boolean wide, String rxTone, String txTone) {
        if (name == null || name.trim().isEmpty()) return "名称不能为空";
        byte[] nameBytes = Text.encode(name);
        if (nameBytes.length > 14) return Text.tooLong(nameBytes.length, 14);
        int rx = mhzToHz(rxMhz), tx = mhzToHz(txMhz);
        if (rx < 0) return "接收频率写错了（MHz，16–1300）";
        if (tx < 0) return "发射频率写错了（MHz，留空表示只收）";
        int rt = toneWord(rxTone), tt = toneWord(txTone);
        if (rt < 0 || tt < 0) return "亚音写错了（103.5 / D023N / 留空）";
        int ccn = 0;
        if (cc != null && !cc.trim().isEmpty()) {
            try { ccn = Integer.parseInt(cc.trim()); } catch (NumberFormatException e) { return "色码要 0–15"; }
            if (ccn < 0 || ccn > 15) return "色码要 0–15";
        }
        byte[] r = c.raw;
        int o = RECS + REC * c.index;
        // 先把记录区清成 0，再照固件的写法填回去
        for (int i = 0; i < REC; i++) img[o + i] = 0;
        byte[] nm = nameBytes;
        for (int i = 0; i < 14; i++) img[o + i] = i < nm.length ? nm[i] : 0;
        put32(img, o + 14, rx);
        put32(img, o + 18, tx == 0 ? 0 : tx);
        put16(img, o + 22, rt == 0 ? 0xFFFF : rt);
        put16(img, o + 24, tt == 0 ? 0xFFFF : tt);
        int mv = MODE_V[mode];
        int am = mv == 100 ? 1 : mv == 101 ? 2 : 0;
        img[o + 26] = (byte) ((wide ? 1 : 0) | (c.group ? 2 : 0) | (am << 2) | ((c.power & 3) << 4) | (c.skip ? 0x40 : 0));
        img[o + 27] = (byte) (am != 0 ? 0 : (mv >= 1000 ? mv - 1000 : mv));
        img[o + 28] = (byte) ((ccn & 15) | (ts == 2 ? 0x10 : 0));
        img[o + 29] = (byte) Math.min(10, c.sq);
        put32(img, o + 30, (int) c.tg);
        img[o + 34] = (byte) Math.min(16, c.rxg);
        // 未用的尾字节（35–39）按原样带回，免得丢掉固件自己放的东西
        for (int i = 35; i < 40; i++) img[o + i] = r[i];
        return null;
    }

    static void put16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }

    static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }

    static int mhzToHz(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        try {
            int hz = (int) Math.round(Double.parseDouble(s.trim()) * 1e6);
            if (hz < 16_000_000 || hz > 1_300_000_000) return -1;
            return hz;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 只写变了的扇区：先 Y 清分区表，再按扇区号升序（1..47），最后写扇区 0。 */
    public static void writeImage(Port p, byte[] img, byte[] before, Progress cb) throws FlashError {
        if (!isImage(img)) throw new FlashError("这不是完整的信道区映像");
        Link l = new Link(p, 4000);
        byte[] y = l.request('Y', new byte[0], 0, 1, 4000);
        if (y.length < 1 || y[0] == 0) throw new FlashError("电台拒绝清空分区表");
        java.util.List<Integer> order = new java.util.ArrayList<>();
        for (int s = 1; s < SECS; s++) if (before == null || diff(img, before, s)) order.add(s);
        order.add(0);
        int done = 0;
        for (int s : order) {
            for (int part = 0; part < 4; part++) {
                byte[] f = new byte[3 + 1024];
                f[0] = (byte) (s & 0xFF); f[1] = (byte) (s >> 8); f[2] = (byte) part;
                System.arraycopy(img, s * SEC + part * 1024, f, 3, 1024);
                byte[] r = l.request('H', f, 0, 1, 4000);
                if (r.length < 1 || r[0] == 0) throw new FlashError("第 " + s + " 个扇区没存进去");
            }
            if (cb != null) cb.at(++done, order.size());
        }
    }

    static boolean diff(byte[] a, byte[] b, int sector) {
        int base = sector * SEC;
        for (int i = 0; i < SEC; i++) if (a[base + i] != b[base + i]) return true;
        return false;
    }

    // ---------------------------------------------------------------- 卫星（"WXTL" 扇区，176 字节一条，最多 10 条）

    public static final int SAT_REC = 176, SAT_MAX = 10;

    public static final class Sat {
        public String name = "", l1 = "", l2 = "", note = "";
        public int down, up, tone;

        public String num() {
            try { return l2.substring(2, 7).trim(); } catch (Exception e) { return "?"; }
        }
    }

    public static byte[] buildSats(java.util.List<Sat> list) throws FlashError {
        if (list.size() > SAT_MAX) throw new FlashError("电台只能存 " + SAT_MAX + " 颗");
        byte[] sec = new byte[SEC];
        java.util.Arrays.fill(sec, (byte) 0xFF);
        sec[0] = 0x57; sec[1] = 0x58; sec[2] = 0x54; sec[3] = 0x4C;
        sec[4] = (byte) list.size();
        sec[8] = (byte) SAT_REC;
        for (int i = 0; i < list.size(); i++) {
            Sat s = list.get(i);
            if (s.l1.length() < 69 || s.l2.length() < 69) throw new FlashError("NORAD " + s.num() + "：TLE 不是 69 字符一行");
            if (s.down < 16_000_000 || s.down > 1_300_000_000) throw new FlashError("NORAD " + s.num() + "：下行频率不对");
            int o = 16 + SAT_REC * i;
            putText(sec, o, s.name, 16);
            putText(sec, o + 16, s.l1, 70);
            putText(sec, o + 86, s.l2, 70);
            put32(sec, o + 156, s.down);
            put32(sec, o + 160, s.up);
            put16(sec, o + 164, s.tone);
            putText(sec, o + 166, s.note, 10);
        }
        return sec;
    }

    static void putText(byte[] b, int o, String s, int n) {
        for (int i = 0; i < n; i++) b[o + i] = (byte) (i < s.length() ? (s.charAt(i) & 0x7F) : 0);
    }

    public static void writeSats(Port p, java.util.List<Sat> list, Progress cb) throws FlashError {
        byte[] sec = buildSats(list);
        Link l = new Link(p, 4000);
        for (int part = 0; part < 4; part++) {
            byte[] f = new byte[1 + 1024];
            f[0] = (byte) part;
            System.arraycopy(sec, part * 1024, f, 1, 1024);
            byte[] r = l.request('U', f, 0, 1, 4000);
            if (r.length < 1 || r[0] == 0) throw new FlashError("电台没接收卫星表（第 " + part + " 片）");
            if (cb != null) cb.at(part + 1, 4);
        }
    }

    /** 恢复固件自带的卫星表。 */
    public static void resetSats(Port p) throws FlashError {
        byte[] r = new Link(p, 4000).request('V', new byte[0], 0, 1, 4000);
        if (r.length < 1 || r[0] == 0) throw new FlashError("电台没有恢复自带卫星表");
    }
}
