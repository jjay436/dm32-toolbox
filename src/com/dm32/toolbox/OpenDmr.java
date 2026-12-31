package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/**
 * OpenDMR（va3bpf/OpenDMR）独有的那部分：机型信息（区域 9）和 custom data 里的卫星块。
 * 信道码表的读写不在这里——它和 RadioFoundry 共用 {@link OpenFw}（同一个 OpenGD77 布局）。
 *
 * 布局备忘：
 *
 * 数据 flash 里，"EEPROM 段" 从 0 开始，信道 1–128 在 0x3790，每条 56 字节；
 * "flash 段" 从 0x20000 开始，信道 129 起每 128 条一"bank"，bank 前面有 16 字节的"哪几条在用"位图。
 * 位图 bank0 在 0x3780，其它在 0x7B1B0 + 0x20000 + (bank-1)*(128*56+16)。
 *
 * 一条记录：名字 16 字节（0xFF 填满）、rx/tx 各 4 字节 BCD（单位 10 Hz，和原厂那套一样）、
 * mode 0=模拟 1=数字、opendmr_mode 用 0xA0|n 标出模拟侧（1 AM 2 USB 3 LSB）和数字侧（4 P25 5 NXDN 6 M17 7 YSF 8 D-STAR）。
 */
public final class OpenDmr {
    /** 机型信息区（'R' 9）：结构版本、机型代码、git 版本、构建时间、功能位。 */
    public static final int AREA_INFO = 9;
    /** custom data 块在 flash 段开头（0x20000）。 */
    public static final int CUSTOM_DATA_BASE = OpenFw.FL;
    /** 这一族的自定义数据区实际地址：OpenDMR 就是 0x20000，RadioFoundry 要加它自己的码表基址 0x700000。 */
    public static int customBase(int ofBase) { return ofBase + OpenFw.FL; }

    // ---- 机型信息：区域 9，'R' 9 → 52 字节 ---------------------------------------------
    public static String info(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] r = dl.cpsRead(AREA_INFO, 0, 64, 2);
        if (r == null || r.length < 32) throw new FlashError("区域 9 没有应答");
        return infoFrom(r);
    }

    /** 已经拿到区域 9 那 46 字节，就照着拼，不再回头读第二次。 */
    static String infoFrom(byte[] r) {
        int version = (r[0] & 0xFF) | ((r[1] & 0xFF) << 8) | ((r[2] & 0xFF) << 16) | ((r[3] & 0xFF) << 24);
        int type = (r[4] & 0xFF) | ((r[5] & 0xFF) << 8) | ((r[6] & 0xFF) << 16) | ((r[7] & 0xFF) << 24);
        String git = new String(r, 8, 16).trim();
        String build = r.length >= 40 ? new String(r, 24, 16).trim() : "";
        int features = r.length >= 46 ? ((r[44] & 0xFF) | ((r[45] & 0xFF) << 8)) : 0;
        return "OpenDMR 系固件\n  结构版本 " + version + "，机型代码 " + type
                + "\n  版本：" + git + (build.isEmpty() ? "" : "\n  构建：" + build)
                + String.format("\n  功能位 0x%04X", features);
    }

    /** 是不是 OpenDMR 系：区域 9 的结构版本必须是 3，git 字段得是可读文本。不是就返回 null。 */
    public static String probe(Port p) {
        try {
            DebugLink dl = new DebugLink(p, 1500);
            byte[] r = dl.cpsRead(AREA_INFO, 0, 64, 2);
            if (r == null || r.length < 32) return null;
            int version = (r[0] & 0xFF) | ((r[1] & 0xFF) << 8) | ((r[2] & 0xFF) << 16) | ((r[3] & 0xFF) << 24);
            if (version != 3) return null;
            for (int i = 8; i < 24; i++) {
                int b = r[i] & 0xFF;
                if (b != 0 && (b < 0x20 || b > 0x7E)) return null;
            }
            // 2.24.2：以前这里再调一次 info(p)，等于把区域 9 又读一遍；冷线上（刚把电台从
            // 「PC 连接」放回信道页、端口重开）第二次读常被回 '-'，于是 probe 判成「不是 OpenDMR 系」，
            // 卫星页就报「块链没读到卫星块」。手上这份数据已经够了，直接拼。
            return infoFrom(r);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- 卫星：custom data 块 type 3（TLE 压缩存储，每条 100 字节）----------------------
    static final int CD_FIRST = 12, CD_END = 0x10000, CD_TYPE_SATELLITE = 3;
    static final int SAT_RECORD = 100;

    /**
     * 查这台 OpenDMR 的卫星块在不在、多长、能放几颗。
     * OpenDMR 用的是 OpenGD77 的 custom data 块链，不是 RadioFoundry 那套 A5 5A 0x26，
     * 所以对 OpenDMR 发 0x26 一定被回 0x2D（拒），不能拿它当"这台不支持卫星"的证据。
     */
    public static String protocol(Port p, int cd) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        byte[] head = dl.cpsRead(1, cd, 12, 2);
        if (head == null || head.length < 12) throw new FlashError("读不到自定义数据区头部");
        String magic = new String(head, 0, 8);
        if (!magic.startsWith("OpenGD77"))
            throw new FlashError("自定义数据区（0x" + Integer.toHexString(cd) + "）不是 OpenGD77 头（读到 " + magic.trim() + "）");

        int off = CD_FIRST, seen = 0, satOff = -1, satLen = 0, emptyAt = -1;
        StringBuilder list = new StringBuilder();
        while (off + 8 <= CD_END) {
            byte[] h = dl.cpsRead(1, cd + off, 8, 2);
            if (h == null || h.length < 8) break;
            int type = le32(h, 0), len = le32(h, 4);
            if (len == 0 || type == -1) { emptyAt = off; break; }   // 空块：链到头了
            if (len < 0 || len > 0x10000) break;
            seen++;
            if (type == CD_TYPE_SATELLITE && satOff < 0) { satOff = off; satLen = len; }
            if (seen <= 8) {
                list.append("  type=");
                if (type == CD_TYPE_SATELLITE) list.append("3");
                else if (type > 0xFF) list.append("0x").append(String.format("%08X", type));
                else list.append(type);
                list.append("  长 ").append(len).append(" 字节");
                if (type == CD_TYPE_SATELLITE) list.append("  ← 卫星块");
                list.append('\n');
            }
            off += 8 + len;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("OpenDMR 系：卫星放在自定义数据区 0x")
                .append(Integer.toHexString(cd))
                .append(" 的块链里，用 'R 1' 直读 flash，不走 A5 5A 的 0x26 命令。\n");
        if (seen == 0) sb.append("  这条链是空的：这份码表还没建自定义数据。\n");
        else sb.append("  链上 ").append(seen).append(" 个块：\n").append(list);
        if (satOff >= 0) {
            sb.append("卫星块在 +0x").append(Integer.toHexString(satOff))
                    .append("，长 ").append(satLen).append(" 字节，最多 ")
                    .append(satLen / SAT_RECORD).append(" 颗（一条 ").append(SAT_RECORD).append(" 字节）。");
        } else if (emptyAt >= 0) {
            sb.append("还没建卫星块：+0x").append(Integer.toHexString(emptyAt))
                    .append(" 有空位，写卫星时就地建块。");
        } else {
            sb.append("没找到卫星块，也没有空位：自定义数据区满了。");
        }
        return sb.toString().trim();
    }

    /** 读电台里的卫星列表（只读；TLE 是 4 bit 压缩存的，写回去需要 CPS 的压缩规则，暂不动）。 */
    public static String satellites(Port p, int cd) throws FlashError {        DebugLink dl = new DebugLink(p, 3000);
        byte[] head = dl.cpsRead(1, cd, 12, 2);
        if (head == null || head.length < 12) throw new FlashError("读不到码表头部");
        String magic = new String(head, 0, 8);
        if (!magic.startsWith("OpenGD77")) return "码表头部不是 OpenGD77（读到 " + magic.trim() + "），这套布局对不上。";

        int off = CD_FIRST;
        while (off + 8 <= CD_END) {
            byte[] h = dl.cpsRead(1, cd + off, 8, 2);
            if (h == null || h.length < 8) break;
            int type = (h[0] & 0xFF) | ((h[1] & 0xFF) << 8) | ((h[2] & 0xFF) << 16) | ((h[3] & 0xFF) << 24);
            int len = (h[4] & 0xFF) | ((h[5] & 0xFF) << 8) | ((h[6] & 0xFF) << 16) | ((h[7] & 0xFF) << 24);
            if (len == 0 || type == -1 || len < 0 || len > 0x8000) break;   // 空块/链尾：后面不用看了
            if (type == CD_TYPE_SATELLITE && len >= SAT_RECORD) {
                return parseSatellites(dl, cd + off + 8, len);
            }
            off += 8 + len;
        }
        return "这个码表里没有卫星块（type 3）。";
    }

    static String parseSatellites(DebugLink dl, int addr, int len) throws FlashError {
        List<String> lines = new ArrayList<>();
        for (int at = 0; at + SAT_RECORD <= len && lines.size() < 25; at += SAT_RECORD) {
            byte[] r = dl.cpsRead(1, addr + at, SAT_RECORD, 2);
            if (r == null || r.length < SAT_RECORD) break;
            if (r[0] == 0 || (r[0] & 0xFF) == 0xFF) break;
            StringBuilder nm = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                int b = r[i] & 0xFF;
                if (b == 0 || b == 0xFF) break;
                nm.append((char) b);
            }
            int rx1 = le32(r, 48), tx1 = le32(r, 52), rx2 = le32(r, 60), tx2 = le32(r, 64);
            StringBuilder sb = new StringBuilder("  ").append(lines.size() + 1).append(". ").append(nm);
            if (rx1 != 0) sb.append(String.format("  语音 %.5f / %.5f", rx1 / 1e6, tx1 / 1e6));
            if (rx2 != 0) sb.append(String.format("  APRS %.5f / %.5f", rx2 / 1e6, tx2 / 1e6));
            lines.add(sb.toString());
        }
        if (lines.isEmpty()) return "卫星块是空的。";
        return "电台里有 " + lines.size() + " 颗卫星：\n" + String.join("\n", lines);
    }

    /**
     * 2.23.15：把电台里的卫星表读成结构化数据，界面直接按行显示（名字 / 收 / 发 / 亚音 / APRS）。
     * 一条 100 字节：名字 8、TLE1 压缩 12（+8）、TLE2 压缩 28（+20）、收 +48、发 +52、亚音 +56、
     * 第二组频率 +60/+64。只读，一点不写。
     */
    /** 2.23.22：读的过程中报一声「第几颗」，界面上才有进度可看。 */
    public interface SatProgress { void at(int done, int max); }

    public static List<Satellite.InRadio> satelliteList(Port p, int cd) throws FlashError {
        return satelliteList(p, cd, null);
    }

    public static List<Satellite.InRadio> satelliteList(Port p, int cd, SatProgress cb) throws FlashError {
        List<Satellite.InRadio> out = new ArrayList<>();
        DebugLink dl = new DebugLink(p, 3000);
        byte[] head = dl.cpsRead(1, cd, 12, 2);
        if (head == null || head.length < 12) throw new FlashError("读不到码表头部");
        String magic = new String(head, 0, 8);
        if (!magic.startsWith("OpenGD77")) {
            throw new FlashError("码表头部不是 OpenGD77（读到 " + magic.trim() + "），这套布局对不上");
        }
        int off = CD_FIRST;
        while (off + 8 <= CD_END) {
            byte[] h = dl.cpsRead(1, cd + off, 8, 2);
            if (h == null || h.length < 8) break;
            int type = le32(h, 0), len = le32(h, 4);
            if (len == 0 || type == -1 || len < 0 || len > 0x8000) break;
            if (type == CD_TYPE_SATELLITE && len >= SAT_RECORD) {
                // 2.34.23：容量按这块实际放得下几颗算（块长 ÷ 一条 100 字节），不再写死 25
                final int cap = Math.max(1, Math.min(len / SAT_RECORD, 25));
                for (int at = 0; at + SAT_RECORD <= len && out.size() < cap; at += SAT_RECORD) {
                    byte[] r = dl.cpsRead(1, cd + off + 8 + at, SAT_RECORD, 2);
                    if (r == null || r.length < SAT_RECORD) break;
                    if (r[0] == 0 || (r[0] & 0xFF) == 0xFF) break;
                    Satellite.InRadio in = new Satellite.InRadio();
                    StringBuilder nm = new StringBuilder();
                    for (int i = 0; i < 8; i++) {
                        int b = r[i] & 0xFF;
                        if (b == 0 || b == 0xFF) break;
                        nm.append((char) b);
                    }
                    in.name = nm.toString().trim();
                    in.rxHz = le32(r, 48);
                    in.txHz = le32(r, 52);
                    in.toneTenths = (r[56] & 0xFF) | ((r[57] & 0xFF) << 8);
                    in.aprsRxHz = le32(r, 60);
                    in.aprsTxHz = le32(r, 64);
                    out.add(in);
                    if (cb != null) cb.at(out.size(), cap);
                }
                return out;
            }
            off += 8 + len;
        }
        return out;
    }

    static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    // ---- 卫星写入：照 OpenDMR 官方 tools/satellite/write_keps.py 的格式来 ------------------
    static final int BLOCK_LEN = 2520;      // 固件里的结构体就是 2520：25 颗 × 100 字节 + 20 字节尾部对齐
    static final int CD_SPAN = 0x3000;                 // 自定义数据区前 12 KB 就够放块链
    static final String TLE_CHARS = "0123456789. +-*"; // 固件解压用的字符表，一个字符 4 bit

    /** 一条要写进去的卫星：名字 + 两行 TLE + 一对频率。 */
    public static final class SatIn {
        public String name, line1, line2;
        public int rxHz, txHz, toneTenths;
    }

    /** 写之前把旧内容交出去存一份（写坏了能贴回来）。 */
    public interface Peek {
        void beforeWrite(byte[] oldRegion, int blockAt) throws Exception;
    }

    /**
     * 把卫星写进 custom data 的 type 3 块。
     * 只改块头 8 字节 + 2520 字节块体，并且只写内容真的变了的 4 KB 扇区，写完回读逐字节核对。
     */
    public static String writeSatellites(Port p, int cd, List<SatIn> list, Peek cb) throws FlashError {
        if (list == null || list.isEmpty()) throw new FlashError("没有要写的卫星");
        if (list.size() > 25) throw new FlashError("一次最多写 25 颗，这里有 " + list.size());
        DebugLink dl = new DebugLink(p, 3000);
        byte[] region = dl.cpsReadBig(1, cd, CD_SPAN, 3);
        if (region == null || region.length < CD_SPAN) {
            throw new FlashError("读不到自定义数据区（0x" + Integer.toHexString(cd) + " 起 12 KB）");
        }
        String magic = new String(region, 0, 8);
        if (!magic.startsWith("OpenGD77")) {
            throw new FlashError("自定义数据区（0x" + Integer.toHexString(cd) + "）不是 OpenGD77 头（读到 " + magic.trim() + "），不敢写");
        }

        int pos = CD_FIRST;
        while (true) {
            if (pos + 8 > region.length) throw new FlashError("块链越界，找不到放卫星的地方");
            int type = le32(region, pos), len = le32(region, pos + 4);
            if (type == CD_TYPE_SATELLITE) {
                if (len != BLOCK_LEN) {
                    throw new FlashError("电台里的卫星块是 " + len + " 字节，不是 " + BLOCK_LEN + "，格式对不上，不写");
                }
                break;
            }
            if (len == 0 || len == -1) break;          // 空位：就在这儿建
            pos += 8 + len;
            if (pos + 8 + BLOCK_LEN > region.length) {
                throw new FlashError("自定义数据区放不下卫星块（只剩 " + (region.length - pos) + " 字节）");
            }
        }

        if (cb != null) {
            try { cb.beforeWrite(region.clone(), pos); }
            catch (Exception e) { throw new FlashError("旧卫星块没存下来，没往下写：" + e.getMessage()); }
        }

        byte[] next = region.clone();
        put32(next, pos, CD_TYPE_SATELLITE);
        put32(next, pos + 4, BLOCK_LEN);
        java.util.Arrays.fill(next, pos + 8, pos + 8 + BLOCK_LEN, (byte) 0);
        int n = 0;
        for (SatIn s : list) {
            if (n >= 25) break;
            byte[] rec = record(s);
            System.arraycopy(rec, 0, next, pos + 8 + n * SAT_RECORD, SAT_RECORD);
            n++;
        }

        int sectors = 0;
        for (int i = 0; i < CD_SPAN; i += 4096) {
            boolean diff = false;
            for (int j = 0; j < 4096 && !diff; j++) if (next[i + j] != region[i + j]) diff = true;
            if (!diff) continue;
            byte[] page = new byte[4096];
            System.arraycopy(next, i, page, 0, 4096);
            if (!dl.writeSector(cd + i, page)) {
                throw new FlashError("电台拒绝了扇区 0x"
                        + Integer.toHexString(cd + i) + " 的写入（" + dl.lastStep + "）");
            }
            sectors++;
        }

        byte[] back = dl.cpsReadBig(1, cd + pos, 8 + BLOCK_LEN, 3);
        if (back == null || back.length < 8 + BLOCK_LEN) throw new FlashError("写完回读失败");
        for (int i = 0; i < 8 + BLOCK_LEN; i++) {
            if (back[i] != next[pos + i]) {
                throw new FlashError("回读不一致（块内偏移 " + i + "）：别拔线，重新点「② 读电台现有卫星列表」看一眼");
            }
        }
        return "写了 " + n + " 颗卫星，块在 0x" + Integer.toHexString(cd + pos)
                + "，动了 " + sectors + " 个 4 KB 扇区，回读逐字节一致。";
    }

    // ---- 开机画面：custom data 块 type 1（32 字节调色板 + 240×320×4bp = 38432 字节）----------
    static final int CD_TYPE_BOOT = 1;
    static final int BOOT_IMG_BYTES = 38432;

    /** 块链里找一块：返回 {块头相对 cd 的偏移, 块体长度}；没有就是 {-1, 0}。 */
    static int[] findCdBlock(DebugLink dl, int cd, int type) throws FlashError {
        int off = CD_FIRST;
        while (off + 8 <= CD_END) {
            byte[] h = dl.cpsRead(1, cd + off, 8, 2);
            if (h == null || h.length < 8) break;
            int t = le32(h, 0), len = le32(h, 4);
            if (len == 0 || t == -1 || len < 0 || len > 0x10000) break;
            if (t == type) return new int[]{off, len};
            off += 8 + len;
        }
        return new int[]{-1, 0};
    }

    static void checkMagic(DebugLink dl, int cd) throws FlashError {
        byte[] head = dl.cpsRead(1, cd, 12, 2);
        if (head == null || head.length < 12) throw new FlashError("读不到码表自定义数据区头部");
        String magic = new String(head, 0, 8);
        if (!magic.startsWith("OpenGD77"))
            throw new FlashError("自定义数据区（0x" + Integer.toHexString(cd) + "）不是 OpenGD77 头（读到 "
                    + magic.trim() + "），这套布局对不上");
    }

    /** 读开机画面块；这台没存过（或长度不对）返回 null。 */
    public static byte[] bootImage(Port p, int cd) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        checkMagic(dl, cd);
        int[] at = findCdBlock(dl, cd, CD_TYPE_BOOT);
        if (at[0] < 0 || at[1] != BOOT_IMG_BYTES) return null;
        byte[] img = dl.cpsReadBig(1, cd + at[0] + 8, BOOT_IMG_BYTES, 3);
        if (img == null || img.length < BOOT_IMG_BYTES) throw new FlashError("开机画面块读不全");
        return img;
    }

    /**
     * 写开机画面：块在就原地换，块不在就在链尾空位建一块（顺带写链尾标记）。
     * 只写内容真的变了的 4 KB 扇区，写完回读逐字节核对。
     */
    public static String writeBoot(Port p, int cd, byte[] img, Peek cb) throws FlashError {
        if (img == null || img.length != BOOT_IMG_BYTES) {
            throw new FlashError("开机画面要 38432 字节（这里是 " + (img == null ? 0 : img.length) + "）");
        }
        DebugLink dl = new DebugLink(p, 3000);
        checkMagic(dl, cd);
        int[] at = findCdBlock(dl, cd, CD_TYPE_BOOT);
        int pos;
        boolean fresh = at[0] < 0;
        if (fresh) {
            int off = CD_FIRST;
            while (off + 8 <= CD_END) {
                byte[] h = dl.cpsRead(1, cd + off, 8, 2);
                if (h == null || h.length < 8) throw new FlashError("块链读到一半断了，不敢写");
                int t = le32(h, 0), len = le32(h, 4);
                if (len == 0 || t == -1) break;                      // 链尾空位
                if (len < 0 || len > 0x10000) throw new FlashError("块链长度不对，不敢写");
                off += 8 + len;
            }
            pos = off;
            if (pos + 8 + BOOT_IMG_BYTES > CD_END) {
                throw new FlashError("自定义数据区放不下这张图（只剩 " + (CD_END - pos - 8) + " 字节，要 38432）");
            }
        } else {
            if (at[1] != BOOT_IMG_BYTES) {
                throw new FlashError("电台里的开机画面块是 " + at[1] + " 字节，不是 38432，格式对不上，不写");
            }
            pos = at[0];
        }

        int blockEnd = pos + 8 + BOOT_IMG_BYTES;
        int secA = (pos / 4096) * 4096;
        int secB = Math.min(CD_END, ((blockEnd + 4095) / 4096) * 4096);
        byte[] region = dl.cpsReadBig(1, cd + secA, secB - secA, 3);
        if (region == null || region.length < (secB - secA)) throw new FlashError("读不到要改的那几 KB（怕写坏别的块）");

        if (cb != null) {
            try { cb.beforeWrite(region.clone(), pos - secA); }
            catch (Exception e) { throw new FlashError("旧内容没存下来，没往下写：" + e.getMessage()); }
        }

        byte[] next = region.clone();
        put32(next, pos - secA, CD_TYPE_BOOT);
        put32(next, pos - secA + 4, BOOT_IMG_BYTES);
        System.arraycopy(img, 0, next, pos - secA + 8, BOOT_IMG_BYTES);
        if (blockEnd + 8 <= secB) {                 // 链尾标记：免得下一条被当成块头
            java.util.Arrays.fill(next, blockEnd - secA, blockEnd - secA + 8, (byte) 0xFF);
        }

        int sectors = 0;
        for (int i = 0; i + 4096 <= next.length; i += 4096) {
            boolean diff = false;
            for (int j = 0; j < 4096 && !diff; j++) if (next[i + j] != region[i + j]) diff = true;
            if (!diff) continue;
            byte[] page = new byte[4096];
            System.arraycopy(next, i, page, 0, 4096);
            if (!dl.writeSector(cd + secA + i, page)) {
                throw new FlashError("电台拒绝了扇区 0x" + Integer.toHexString(cd + secA + i) + " 的写入（" + dl.lastStep + "）");
            }
            sectors++;
        }

        byte[] back = dl.cpsReadBig(1, cd + pos, 8 + BOOT_IMG_BYTES, 3);
        if (back == null || back.length < 8 + BOOT_IMG_BYTES) throw new FlashError("写完回读失败");
        for (int i = 0; i < 8 + BOOT_IMG_BYTES; i++) {
            if (back[i] != next[pos - secA + i]) {
                throw new FlashError("回读不一致（块内偏移 " + i + "）：别拔线，重新点「读电台现在那张」看一眼");
            }
        }
        return (fresh ? "建了开机画面块" : "换了开机画面") + "，块在 0x" + Integer.toHexString(cd + pos)
                + "，动了 " + sectors + " 个 4 KB 扇区，回读逐字节一致。关机再开就能看到。";
    }

    /** 恢复固件自带那张：把块内容全填 0xFF（固件认成「没设过」），块头保留，不动别的东西。 */
    public static String clearBoot(Port p, int cd, Peek cb) throws FlashError {
        byte[] blank = new byte[BOOT_IMG_BYTES];
        java.util.Arrays.fill(blank, (byte) 0xFF);
        return writeBoot(p, cd, blank, cb);
    }

    /**
     * 2.28.0：只改电台里第 index 颗卫星的频率与亚音（星历原样留着）。
     *
     * 逐颗改不能走 writeSatellites——那条要重发 TLE，而块里存的是 4 bit 压缩过的，解不回原文，
     * 重发就等于把星历写坏。所以这里直接改记录里的档位字段：收 +48、发 +52、亚音 +56/+57、
     * APRS 收 +60、APRS 发 +64，只写内容真的变了的 4 KB 扇区，写完把这一条记录回读逐字节核对。
     *
     * toneTenths：0 = 无亚音；670 = 67.0 Hz（固件里就按 0.1 Hz 存）。
     */
    public static String patchSatProfile(Port p, int cd, int index, int rxHz, int txHz, int toneTenths,
                                        int aprsRxHz, int aprsTxHz, Peek cb) throws FlashError {
        if (index < 0 || index >= 25) throw new FlashError("第 " + (index + 1) + " 颗超出上限（25 颗）");
        if (rxHz < 0 || txHz < 0 || aprsRxHz < 0 || aprsTxHz < 0) throw new FlashError("频率不能是负数");
        if (toneTenths < 0 || toneTenths > 2600) throw new FlashError("亚音超出范围（0–260 Hz）");
        DebugLink dl = new DebugLink(p, 3000);
        byte[] region = dl.cpsReadBig(1, cd, CD_SPAN, 3);
        if (region == null || region.length < CD_SPAN) {
            throw new FlashError("读不到自定义数据区（0x" + Integer.toHexString(cd) + " 起 12 KB）");
        }
        String magic = new String(region, 0, 8);
        if (!magic.startsWith("OpenGD77")) {
            throw new FlashError("自定义数据区不是 OpenGD77 头（读到 " + magic.trim() + "），不敢写");
        }
        int pos = CD_FIRST;
        boolean found = false;
        while (true) {
            if (pos + 8 > region.length) throw new FlashError("块链越界，找不到卫星块");
            int type = le32(region, pos), len = le32(region, pos + 4);
            if (type == CD_TYPE_SATELLITE) {
                if (len != BLOCK_LEN) {
                    throw new FlashError("电台里的卫星块是 " + len + " 字节，不是 " + BLOCK_LEN + "，格式对不上，不写");
                }
                found = true;
                break;
            }
            if (len == 0 || len == -1) break;
            pos += 8 + len;
        }
        if (!found) throw new FlashError("电台里还没有卫星块：先用整表写入写一次，之后才能逐颗改");
        int at = pos + 8 + index * SAT_RECORD;
        if (at + SAT_RECORD > pos + 8 + BLOCK_LEN) throw new FlashError("第 " + (index + 1) + " 颗超出块长度");
        int first = region[at] & 0xFF;
        if (first == 0 || first == 0xFF) throw new FlashError("第 " + (index + 1) + " 颗是空的：先整表写一次");

        if (cb != null) {
            try { cb.beforeWrite(region.clone(), pos); }
            catch (Exception e) { throw new FlashError("旧卫星块没存下来，没往下写：" + e.getMessage()); }
        }

        byte[] next = region.clone();
        put32(next, at + 48, rxHz);
        put32(next, at + 52, txHz);
        next[at + 56] = (byte) (toneTenths & 0xFF);
        next[at + 57] = (byte) ((toneTenths >> 8) & 0xFF);
        put32(next, at + 60, aprsRxHz);
        put32(next, at + 64, aprsTxHz);

        int sectors = 0;
        for (int i = 0; i < CD_SPAN; i += 4096) {
            boolean diff = false;
            for (int j = 0; j < 4096 && !diff; j++) if (next[i + j] != region[i + j]) diff = true;
            if (!diff) continue;
            byte[] page = new byte[4096];
            System.arraycopy(next, i, page, 0, 4096);
            if (!dl.writeSector(cd + i, page)) {
                throw new FlashError("电台拒绝了扇区 0x" + Integer.toHexString(cd + i)
                        + " 的写入（" + dl.lastStep + "）");
            }
            sectors++;
        }
        if (sectors == 0) return "一个字节都没变（第 " + (index + 1) + " 颗本来就是这些值）";

        byte[] back = dl.cpsRead(1, cd + at, SAT_RECORD, 2);
        if (back == null || back.length < SAT_RECORD) throw new FlashError("写完回读失败");
        for (int i = 44; i < 68; i++) {
            if (back[i] != next[at + i]) {
                throw new FlashError("回读不一致（记录内偏移 " + i + "）：别拔线，回这一页重新点「重读电台」看一眼");
            }
        }
        return "改好了第 " + (index + 1) + " 颗、块在 0x" + Integer.toHexString(cd + pos)
                + "，动了 " + sectors + " 个 4 KB 扇区，这一条记录回读逐字节一致。";
    }

    /** 一条 100 字节记录：名字 8 + TLE1 压缩 12 + TLE2 压缩 28 + 频率/亚音 28 + APRS 24。 */
    static byte[] record(SatIn s) {
        byte[] r = new byte[SAT_RECORD];
        String nm = s.name == null ? "" : s.name;
        for (int i = 0; i < 8; i++) {
            char ch = i < nm.length() ? nm.charAt(i) : ' ';
            r[i] = (byte) (ch > 0x7E ? '?' : ch);
        }
        String l1 = s.line1 == null ? "" : s.line1.trim();
        String l2 = s.line2 == null ? "" : s.line2.trim();
        // 只存会变的那几段：line1 的 epoch/decay，line2 的倾角/RAAN/偏心率/近地点幅角/平近点角/平均运动/圈数
        String t1 = cut(l1, 18, 20) + cut(l1, 20, 32) + cut(l1, 33, 43);
        String t2 = cut(l2, 8, 16) + cut(l2, 17, 25) + cut(l2, 26, 33) + cut(l2, 34, 42)
                + cut(l2, 43, 51) + cut(l2, 52, 63) + cut(l2, 63, 68);
        System.arraycopy(compress(t1, 12), 0, r, 8, 12);
        System.arraycopy(compress(t2, 28), 0, r, 20, 28);
        put32(r, 48, s.rxHz);
        put32(r, 52, s.txHz);
        r[56] = (byte) (s.toneTenths & 0xFF);
        r[57] = (byte) ((s.toneTenths >> 8) & 0xFF);
        r[58] = 0;
        r[59] = 0;
        // 60–75 是第二组/第三组频率（APRS 用），76–99 是 APRS 路径，都留 0
        return r;
    }

    /** 取 TLE 的一截；越界补空格（官方脚本用 Python 切片，短了也不报错）。 */
    static String cut(String s, int a, int b) {
        StringBuilder sb = new StringBuilder();
        for (int i = a; i < b; i++) sb.append(i < s.length() ? s.charAt(i) : ' ');
        return sb.toString();
    }

    /** 两个字符塞一个字节，高 4 bit 在前，字符表就是固件解压用的那张。 */
    static byte[] compress(String text, int length) {
        byte[] out = new byte[length];
        StringBuilder sb = new StringBuilder(text == null ? "" : text);
        while (sb.length() < length * 2) sb.append(' ');
        for (int i = 0; i < length; i++) {
            int hi = TLE_CHARS.indexOf(sb.charAt(i * 2));
            int lo = TLE_CHARS.indexOf(sb.charAt(i * 2 + 1));
            if (hi < 0) hi = 0;
            if (lo < 0) lo = 0;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    static void put32(byte[] b, int o, int v) {
        b[o] = (byte) (v & 0xFF);
        b[o + 1] = (byte) ((v >> 8) & 0xFF);
        b[o + 2] = (byte) ((v >> 16) & 0xFF);
        b[o + 3] = (byte) ((v >> 24) & 0xFF);
    }
}