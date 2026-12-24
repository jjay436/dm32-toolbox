package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 卫星列表写入（站点 static/js/satellite-radio.js 的移植）。
 *
 * 走调试链路 CMD 0x26，一条事务：INFO → REPLACE_BEGIN(条数/长度/CRC32) → DATA 每片 ≤59 字节
 * → PROFILE_STAGE(CHUNK) → COMMIT → 回读 LIST 与 PROFILE_VALUES_GET 校验。
 *
 * 前提：电台固件带 A5 5A 调试链路，且卫星协议版本 ≥5（超过 4 颗要 ≥6）。
 * 原厂 / 中文优化这类固件没有这条链路，也就不可能在线写卫星——只能刷进带卫星数据的镜像。
 */
public final class Satellite {
    static final int CMD = 0x26;
    static final int OP_INFO = 0, OP_LIST = 1, OP_DATA = 3, OP_COMMIT = 4, OP_ABORT = 5,
            OP_REPLACE_BEGIN = 9, OP_PROFILE_STAGE = 10, OP_PROFILE_VALUES_GET = 11, OP_PROFILE_STAGE_CHUNK = 12;

    public static final class Record {
        public int catalogId;
        public String name, line1, line2;
    }

    public static final class Profile {
        public int catalogId, rxHz, txHz, toneTenths;
    }

    public interface Log { void line(String s); }

    // ---- CRC32（zlib 那种，和站点 satelliteCrc32 一致） --------------------------------
    public static int crc32(byte[] b) {
        int crc = 0xFFFFFFFF;
        for (byte x : b) {
            crc ^= (x & 0xFF);
            for (int i = 0; i < 8; i++) crc = (crc >>> 1) ^ (0xEDB88320 & -(crc & 1));
        }
        return ~crc;
    }

    // ---- TLE 解析：三行一组（名称 / 1 行 / 2 行）---------------------------------------
    public static List<Record> parseTle(String text) {
        List<Record> out = new ArrayList<>();
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i + 2 < lines.length && out.size() < 200; ) {
            String a = lines[i].trim(), b = lines[i + 1].trim(), c = lines[i + 2].trim();
            if (!b.startsWith("1 ") || !c.startsWith("2 ")) { i++; continue; }
            Record r = new Record();
            r.name = a.startsWith("0 ") ? a.substring(2).trim() : a;
            r.line1 = b;
            r.line2 = c;
            try { r.catalogId = Integer.parseInt(b.substring(2, 7).trim()); } catch (Exception e) { i += 3; continue; }
            if (b.length() == 69 && c.length() == 69 && r.catalogId > 0 && r.name.length() > 0) out.add(r);
            i += 3;
        }
        return out;
    }

    /** 记录编码：id(4LE) + 名称长度(1) + 名称 + 1 行(69) + 2 行(69)。 */
    public static byte[] encodeRecords(List<Record> records) throws FlashError {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Record r : records) {
            byte[] nm = r.name.getBytes();
            if (nm.length == 0 || nm.length > 48) throw new FlashError("NORAD " + r.catalogId + I18n.t("s0941"," 名称长度不合法"));
            if (r.line1.length() != 69 || r.line2.length() != 69) throw new FlashError("NORAD " + r.catalogId + I18n.t("s0942"," 的 TLE 不是 69 字节一行"));
            byte[] rec = new byte[5 + nm.length + 138];
            rec[0] = (byte) r.catalogId; rec[1] = (byte) (r.catalogId >> 8);
            rec[2] = (byte) (r.catalogId >> 16); rec[3] = (byte) (r.catalogId >> 24);
            rec[4] = (byte) nm.length;
            System.arraycopy(nm, 0, rec, 5, nm.length);
            System.arraycopy(r.line1.getBytes(), 0, rec, 5 + nm.length, 69);
            System.arraycopy(r.line2.getBytes(), 0, rec, 5 + nm.length + 69, 69);
            out.write(rec, 0, rec.length);
        }
        return out.toByteArray();
    }

    static byte[] u16(int v) { return new byte[]{(byte) v, (byte) (v >> 8)}; }
    static int le16(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }
    static int le32(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24); }

    static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    static byte[] le32b(int v) { return new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}; }

    /** 只问版本和容量：返回 {ver, cap}。 */
    public static int[] caps(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] r = dl.request(CMD, new byte[]{OP_INFO});
        if (r.length != 5) throw new FlashError(I18n.t("s0943","电台回了个不认识的卫星信息（") + r.length + I18n.t("s0531"," 字节）"));
        int ver = r[0] & 0xFF, cap = le16(r, 1);
        if (ver < 5) throw new FlashError(I18n.t("s0944","固件卫星协议版本 ") + ver + I18n.t("s0945","，需要 ≥5"));
        return new int[]{ver, cap};
    }

    /** 固件支不支持：返回 "版本 x，可存 n 颗"，不支持就抛。 */
    public static String info(Port p, Log log) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] r = dl.request(CMD, new byte[]{OP_INFO});
        if (r.length != 5) throw new FlashError(I18n.t("s0943","电台回了个不认识的卫星信息（") + r.length + I18n.t("s0531"," 字节）"));
        int ver = r[0] & 0xFF, cap = le16(r, 1);
        if (ver < 5) throw new FlashError(I18n.t("s0944","固件卫星协议版本 ") + ver + I18n.t("s0945","，需要 ≥5"));
        return I18n.t("s0946","卫星协议 v") + ver + I18n.t("s0947","，最多存 ") + cap + I18n.t("s0454"," 颗");
    }

    public static List<Integer> inventory(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] r = dl.request(CMD, new byte[]{OP_LIST, 0, 0});
        if (r.length < 1) throw new FlashError(I18n.t("s0948","读卫星清单失败"));
        int n = r[0] & 0xFF;
        if (r.length != 1 + n * 8) throw new FlashError(I18n.t("s0949","卫星清单长度不对"));
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) ids.add(le32(r, 1 + i * 8));
        return ids;
    }

    /** 电台里现在装着的一颗：NORAD 号 + 它的收发频率（频率读不到时是 0）。 */
    public static final class InRadio {
        public int catalogId, rxHz, txHz, toneTenths;
        /** 2.23.15：OpenDMR 那套块链里存了名字（前 8 字节），读回来直接显示，不用靠频率反猜。 */
        public String name;
        /** OpenDMR 一条记录里还有第二组频率（APRS 用），0 表示没填。 */
        public int aprsRxHz, aprsTxHz;

        public String freqText() {
            if (rxHz <= 0 && txHz <= 0) return I18n.t("s0950","频率没读到");
            return String.format(java.util.Locale.US, I18n.t("s0951","收 %.5f / 发 %.5f"), rxHz / 1e6, txHz / 1e6);
        }
    }

    /**
     * 读电台里现在用着的那几颗，连频率一起读：
     * OP_LIST 给 NORAD 号，OP_PROFILE_VALUES_GET 给每颗的收/发/亚音。
     * 频率读不到不影响清单（老固件没这条命令），这时 InRadio 里的频率是 0。
     */
    public static List<InRadio> inventoryProfiles(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] list = dl.request(CMD, new byte[]{OP_LIST, 0, 0});
        if (list.length < 1) throw new FlashError(I18n.t("s0948","读卫星清单失败"));
        int n = list[0] & 0xFF;
        if (list.length != 1 + n * 8) throw new FlashError(I18n.t("s0949","卫星清单长度不对"));
        List<InRadio> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            InRadio r = new InRadio();
            r.catalogId = le32(list, 1 + i * 8);
            out.add(r);
        }
        if (out.isEmpty()) return out;
        try {
            byte[] vals = dl.request(CMD, new byte[]{OP_PROFILE_VALUES_GET});
            int m = vals.length < 1 ? 0 : (vals[0] & 0xFF);
            for (int i = 0; i < m && i < out.size(); i++) {
                int o = 1 + i * 14;
                if (o + 13 >= vals.length) break;
                out.get(i).rxHz = le32(vals, o + 4);
                out.get(i).txHz = le32(vals, o + 8);
                out.get(i).toneTenths = le16(vals, o + 12);
            }
        } catch (FlashError ignored) {
            // 老固件没这条：清单照用，频率留空
        }
        return out;
    }

    public static void push(Port p, List<Record> records, List<Profile> profiles, Log log) throws FlashError {
        // 2.23.33：上限不写死 10 了——真上限由固件 OP_INFO 报（下面那行 le16(info,1)）。
        if (records.isEmpty()) throw new FlashError(I18n.t("s0952","一颗都没勾，没东西可写"));
        if (profiles.size() != records.size()) throw new FlashError(I18n.t("s0953","频率条目数和卫星数不一致"));
        DebugLink dl = new DebugLink(p, 4000);

        byte[] info = dl.request(CMD, new byte[]{OP_INFO});
        if (info.length != 5 || (info[0] & 0xFF) < 5) throw new FlashError(I18n.t("s0954","固件卫星协议不满足要求（需 ≥5）"));
        int ver = info[0] & 0xFF;
        if (profiles.size() > 4 && ver < 6) throw new FlashError(I18n.t("s0955","超过 4 颗需要协议 v6，这台是 v") + ver);
        if (le16(info, 1) < records.size()) throw new FlashError(I18n.t("s0956","电台存不下这么多颗（上限 ") + le16(info, 1) + "）");

        byte[] data = encodeRecords(records);
        int crc = crc32(data);
        log.line(I18n.t("s0957","数据 ") + data.length + I18n.t("s0958"," 字节，CRC32 ") + String.format("%08X", crc));

        byte[] begin = cat(new byte[]{OP_REPLACE_BEGIN}, u16(records.size()), u16(data.length), le32b(crc));
        byte[] started = dl.request(CMD, begin);
        if (started.length != 2) throw new FlashError(I18n.t("s0959","电台没给事务号"));
        int tx = le16(started, 0);
        boolean committed = false;
        try {
            int offset = 0;
            while (offset < data.length) {
                int size = Math.min(59, data.length - offset);
                byte[] chunk = new byte[5 + size];
                chunk[0] = OP_DATA;
                chunk[1] = (byte) tx; chunk[2] = (byte) (tx >> 8);
                chunk[3] = (byte) offset; chunk[4] = (byte) (offset >> 8);
                System.arraycopy(data, offset, chunk, 5, size);
                byte[] r = dl.request(CMD, chunk);
                if (r.length != 2 || le16(r, 0) != offset + size) throw new FlashError(I18n.t("s0456","第 ") + offset + I18n.t("s0960"," 字节那片没被确认"));
                offset += size;
            }
            if (ver >= 6) {
                for (int start = 0; start < profiles.size(); start += 4) {
                    int cnt = Math.min(4, profiles.size() - start);
                    byte[] pl = new byte[6 + cnt * 14];
                    pl[0] = OP_PROFILE_STAGE_CHUNK;
                    pl[1] = (byte) tx; pl[2] = (byte) (tx >> 8);
                    pl[3] = (byte) profiles.size(); pl[4] = (byte) start; pl[5] = (byte) cnt;
                    for (int i = 0; i < cnt; i++) {
                        Profile pr = profiles.get(start + i);
                        int o = 6 + i * 14;
                        System.arraycopy(le32b(pr.catalogId), 0, pl, o, 4);
                        System.arraycopy(le32b(pr.rxHz), 0, pl, o + 4, 4);
                        System.arraycopy(le32b(pr.txHz), 0, pl, o + 8, 4);
                        pl[o + 12] = (byte) pr.toneTenths; pl[o + 13] = (byte) (pr.toneTenths >> 8);
                    }
                    dl.request(CMD, pl);
                }
            } else {
                byte[] pl = new byte[4 + profiles.size() * 14];
                pl[0] = OP_PROFILE_STAGE;
                pl[1] = (byte) tx; pl[2] = (byte) (tx >> 8);
                pl[3] = (byte) profiles.size();
                for (int i = 0; i < profiles.size(); i++) {
                    Profile pr = profiles.get(i);
                    int o = 4 + i * 14;
                    System.arraycopy(le32b(pr.catalogId), 0, pl, o, 4);
                    System.arraycopy(le32b(pr.rxHz), 0, pl, o + 4, 4);
                    System.arraycopy(le32b(pr.txHz), 0, pl, o + 8, 4);
                    pl[o + 12] = (byte) pr.toneTenths; pl[o + 13] = (byte) (pr.toneTenths >> 8);
                }
                dl.request(CMD, pl);
            }
            dl.request(CMD, cat(new byte[]{OP_COMMIT}, u16(tx), le32b(crc)));
            committed = true;
            log.line(I18n.t("s0961","已提交，回读校验……"));

            byte[] list = dl.request(CMD, new byte[]{OP_LIST, 0, 0});
            if (list.length < 1 || (list[0] & 0xFF) != records.size()) throw new FlashError(I18n.t("s0962","回读的卫星数不对"));
            for (int i = 0; i < records.size(); i++) {
                if (le32(list, 1 + i * 8) != records.get(i).catalogId) {
                    throw new FlashError(I18n.t("s0963","回读 NORAD 号不符：第 ") + (i + 1) + I18n.t("s0454"," 颗"));
                }
            }
            byte[] vals = dl.request(CMD, new byte[]{OP_PROFILE_VALUES_GET});
            if (vals.length < 1 || (vals[0] & 0xFF) != profiles.size()) throw new FlashError(I18n.t("s0964","回读频率条目数不对"));
            for (int i = 0; i < profiles.size(); i++) {
                int o = 1 + i * 14;
                Profile pr = profiles.get(i);
                if (le32(vals, o) != pr.catalogId || le32(vals, o + 4) != pr.rxHz || le32(vals, o + 8) != pr.txHz) {
                    throw new FlashError(I18n.t("s0965","回读频率不符：第 ") + (i + 1) + I18n.t("s0454"," 颗"));
                }
            }
            log.line(I18n.t("s0966","校验通过：清单与频率都一致"));
        } catch (FlashError e) {
            if (!committed) {
                try { dl.request(CMD, cat(new byte[]{OP_ABORT}, u16(tx))); } catch (FlashError ignored) { }
            }
            throw e;
        }
    }
}
