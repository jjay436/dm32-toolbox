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

    // ---- 机型信息：区域 9，'R' 9 → 52 字节 ---------------------------------------------
    public static String info(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 2000);
        byte[] r = dl.cpsRead(AREA_INFO, 0, 64, 2);
        if (r == null || r.length < 32) throw new FlashError("区域 9 没有应答");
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
            byte[] r = dl.cpsRead(AREA_INFO, 0, 64, 1);
            if (r == null || r.length < 32) return null;
            int version = (r[0] & 0xFF) | ((r[1] & 0xFF) << 8) | ((r[2] & 0xFF) << 16) | ((r[3] & 0xFF) << 24);
            if (version != 3) return null;
            for (int i = 8; i < 24; i++) {
                int b = r[i] & 0xFF;
                if (b != 0 && (b < 0x20 || b > 0x7E)) return null;
            }
            return info(p);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- 卫星：custom data 块 type 3（TLE 压缩存储，每条 100 字节）----------------------
    static final int CD_FIRST = 12, CD_END = 0x10000, CD_TYPE_SATELLITE = 3;
    static final int SAT_RECORD = 100;

    /** 读电台里的卫星列表（只读；TLE 是 4 bit 压缩存的，写回去需要 CPS 的压缩规则，暂不动）。 */
    public static String satellites(Port p) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        byte[] head = dl.cpsRead(1, CUSTOM_DATA_BASE, 12, 2);
        if (head == null || head.length < 12) throw new FlashError("读不到码表头部");
        String magic = new String(head, 0, 8);
        if (!magic.startsWith("OpenGD77")) return "码表头部不是 OpenGD77（读到 " + magic.trim() + "），这套布局对不上。";

        int off = CD_FIRST;
        while (off + 8 <= CD_END) {
            byte[] h = dl.cpsRead(1, CUSTOM_DATA_BASE + off, 8, 2);
            if (h == null || h.length < 8) break;
            int type = (h[0] & 0xFF) | ((h[1] & 0xFF) << 8) | ((h[2] & 0xFF) << 16) | ((h[3] & 0xFF) << 24);
            int len = (h[4] & 0xFF) | ((h[5] & 0xFF) << 8) | ((h[6] & 0xFF) << 16) | ((h[7] & 0xFF) << 24);
            if (type == -1 || len < 0 || len > 0x8000) break;   // 0xFFFFFFFF：空块，后面不用看了
            if (type == CD_TYPE_SATELLITE && len >= SAT_RECORD) {
                return parseSatellites(dl, CUSTOM_DATA_BASE + off + 8, len);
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

    static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }
}
