package com.dm32.toolbox;

/**
 * RadioFoundry（radiofoundry.org）在 DM-32UV 上独有的那部分：认亲，和码表基址的探测。
 *
 * 它的码表和 OpenDMR 是同一套（开放固件 / OpenGD77 布局），信道读写全在 {@link OpenFw}，
 * 差别只有：映像落在数据 flash 的 0x700000（线上地址要加这个基址），模式只有 FM/DMR。
 *
 * 认亲靠调试链路：RadioFoundry 的 ROM 里带 A5 5A 那套（docs/spec/debuglink.md），
 * 所以正常开机、不用按键就能被识别，这也是它页面上写的「无需按键或关机即可被检测到」。
 */
public final class RadioFoundry {
    /** DM-32UV 的码表基址；0 表示这台机器的映像就在数据 flash 开头。 */
    public static final int DEFAULT_BASE = 0x700000;

    /** 调试链路 A5 5A 在答 → 返回版本 KV 文本（可能为空）；不答返回 null。 */
    public static String probe(Port p) {
        try {
            DebugLink dl = new DebugLink(p, 1500);
            dl.request(DebugLink.CMD_PING, new byte[0]);
            String kv = "";
            try { kv = dl.version(); } catch (FlashError ignored) { }
            return kv == null ? "" : kv.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 两个候选基址各读一遍第 1 条信道，哪个读得出合理频率就用哪个；都不像就返回 DEFAULT_BASE。 */
    public static int detectBase(Port p, StringBuilder log) throws FlashError {
        DebugLink dl = new DebugLink(p, 3000);
        int[] cand = {DEFAULT_BASE, 0x0};
        int best = DEFAULT_BASE, bestScore = -1;
        for (int base : cand) {
            int score = 0;
            byte[] head = dl.cpsRead(1, base + OpenFw.headerAddr(0), 16, 1);
            if (head == null || head.length < 16) {
                if (log != null) log.append("  基址 0x").append(Integer.toHexString(base)).append("：bank0 位图读不到\n");
                continue;
            }
            for (int i = 0; i < 16; i++) if (head[i] != 0xFF) score += 2;
            byte[] rec = dl.cpsRead(1, base + OpenFw.channelAddr(1), OpenFw.CH_SIZE, 2);
            if (rec != null && rec.length >= OpenFw.CH_SIZE) {
                int hz = Codeplug.getFreq(rec, 0x10);
                if (hz > 50_000_000 && hz < 1_300_000_000) score += 10;
                if (log != null) {
                    log.append("  基址 0x").append(Integer.toHexString(base)).append("：第 1 条读成 ")
                            .append(hz > 0 ? String.format("%.5f MHz", hz / 1e6) : "（频率字段无效）").append('\n');
                }
            }
            if (score > bestScore) { bestScore = score; best = base; }
        }
        return bestScore <= 0 ? DEFAULT_BASE : best;
    }
}
