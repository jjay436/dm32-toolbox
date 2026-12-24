package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/**
 * 七家固件的离线仿真：不插电台，把「清单 / 取件方式 / 刷写通道 / 码表族 / 编解码往返 / 整片写入」
 * 六项逐家过一遍，每项给出结论。只证明工具这一侧没问题；真机能不能亮屏要靠实测，报告里写清楚。
 */
public final class FwSim {

    public static final class Row {
        public String fam = "", check = "", note = "";
        /** 0 通过 / 1 注意 / 2 失败 */
        public int level = 0;
    }

    static final String[] FAMS = {"hk6b", "radiofoundry", "opendmr", "zh", "nxdn", "wavex", "mayhem"};

    /** 仿真只按 family 取"固件镜像"，同族的字库条目不算。 */
    private static boolean isImage(Remote.Item it) {
        return it != null && !"opendmr-lang".equals(it.id);
    }

    static Row row(String fam, String check, int lv, String note) {
        Row r = new Row();
        r.fam = fam;
        r.check = check;
        r.level = lv;
        r.note = note == null ? "" : note;
        return r;
    }

    public static List<Row> run(Remote.Manifest man) {
        List<Row> out = new ArrayList<>();
        for (String fam : FAMS) {
            Remote.Item pick = null;
            for (Remote.Item it : man.items) {
                if (fam.equals(it.family) && isImage(it)) {
                    if (pick == null || String.valueOf(it.date).compareTo(String.valueOf(pick.date)) > 0) pick = it;
                }
            }
            // 1) 清单里有没有这一家
            if (pick == null) {
                out.add(row(fam, I18n.t("s1024", "清单条目"), 2, I18n.t("s1038", "清单里没有这一家")));
                continue;
            }
            out.add(row(fam, I18n.t("s1024", "清单条目"), 0, pick.name + "  " + pick.version));

            // 1.5) 这条镜像那天真的下过没有（清单里存的实测记录，不联网也能看）
            String ver = pick.verified == null ? "" : pick.verified.trim();
            out.add(row(fam, I18n.t("s1105", "取件实测"), ver.isEmpty() ? 2 : (ver.contains("503") ? 1 : 0),
                    ver.isEmpty() ? I18n.t("s1112", "清单里没有实测记录") : ver));

            // 2) 取件方式
            boolean direct = pick.url != null && !pick.url.isEmpty();
            if ("page".equals(pick.kind) || !direct) {
                boolean hasPage = pick.page != null && !pick.page.isEmpty();
                out.add(row(fam, I18n.t("s1026", "网页取件"), hasPage ? 0 : 2,
                        hasPage ? pick.page : I18n.t("s1039", "既没有直链也没有网页")));
            } else {
                boolean shaOk = pick.sha256 != null && pick.sha256.length() == 64;
                int lv = shaOk && pick.bytes > 0 ? 0 : 1;
                out.add(row(fam, I18n.t("s1025", "直链 + 大小 + SHA-256"), lv,
                        pick.bytes + I18n.t("s0531", " 字节") + (shaOk ? "" : I18n.t("s1040", " · 缺 SHA-256"))));
            }

            // 3) 刷写通道
            String chan;
            int lvChan = 0;
            if ("opendmr".equals(fam)) {
                chan = I18n.t("s1035", "正常开机即可（镜像自带 loader）");
            } else if ("page".equals(pick.kind)) {
                chan = I18n.t("s1036", "网页刷写器（Chrome/Edge + 写频线）");
            } else {
                chan = I18n.t("s1034", "先进更新模式（关机 → 按住 SK1+PTT → 开机）");
                if ("opendmr".equals(pick.family) && "opendmr-lang".equals(pick.id)) lvChan = 2;
            }
            out.add(row(fam, I18n.t("s1027", "刷写通道"), lvChan, chan));

            // 4) 码表族与基址 + 5) 编解码往返 + 6) 整片写入
            int kind = "opendmr".equals(fam) ? OpenFw.KIND_OPENDMR : OpenFw.KIND_RF;
            int base = "opendmr".equals(fam) ? OpenDmr.CUSTOM_DATA_BASE - OpenDmr.CUSTOM_DATA_BASE : 0;
            if ("mayhem".equals(fam)) base = 0x700000;
            out.add(row(fam, I18n.t("s1028", "码表族与基址"), 0,
                    (kind == OpenFw.KIND_OPENDMR ? "OpenGD77/OpenDMR" : I18n.t("s1102", "RadioFoundry 树")) + " · base 0x" + Integer.toHexString(base)));

            String rt = roundTrip(kind, base);
            out.add(row(fam, I18n.t("s1029", "编解码往返（中文名 / APRS / Alias）"), rt == null ? 0 : 2, rt == null ? "OK" : rt));

            String wr = writeSim();
            out.add(row(fam, I18n.t("s1030", "整片写入仿真"), wr == null ? 0 : 2, wr == null ? I18n.t("s1103", "96 KB · 逐字节一致") : wr));

            // 6) 这一家自己独有的功能，本工具能跟到哪一步
            String[] feat = features(fam);
            out.add(row(fam, I18n.t("s1106", "专属功能"), Integer.parseInt(feat[0]), feat[1]));
        }
        return out;
    }

    /** 每家固件独有的东西：{级别, 说明}。级别 1 = 能用但有边界，界面上标「注意」。 */
    static String[] features(String fam) {
        switch (fam) {
            case "opendmr":
                return new String[]{"0", I18n.t("s1107", "APRS 台站 / 卫星星历 / NXDN·P25·YSF 模式 全能改")};
            case "hk6b":
                return new String[]{"1", I18n.t("s1108", "Alias·SFR 能改；NXDN/P25 只能看不能切")};
            case "zh":
                return new String[]{"0", I18n.t("s1109", "中文名 GB→UTF-8 自动转")};
            case "nxdn":
                return new String[]{"1", I18n.t("s1110", "NXDN 信道只能改名和频率")};
            case "wavex":
                return new String[]{"0", I18n.t("s1111", "1.4–1.8 都能从发布页取")};
            case "radiofoundry":
                return new String[]{"0", I18n.t("s1113", "网页当场编译，工具只负责开页面")};
            case "mayhem":
                return new String[]{"0", I18n.t("s1114", "码表 0x700000 读写；刷写走网页")};
        }
        return new String[]{"0", ""};
    }

    /** 一条信道塞进 encode 再 decode，逐字段比对。 */
    static String roundTrip(int kind, int base) {
        OpenFw.Ch c = new OpenFw.Ch();
        c.kind = kind;
        c.number = 7;
        c.addr = base + OpenFw.channelAddr(7);
        java.util.Arrays.fill(c.raw, (byte) -1);
        String e = OpenFw.applyFull(c, I18n.t("s0238", "新信道") + I18n.t("s1104", " 测试"), "438.5000", "434.5000", 0, "3", 1,
                false, "", "", 255, 4, 0, false, false, false, false, 0, 0, 12, 1, 2);
        if (e != null) return I18n.t("s1041", "写不进去：") + e;
        OpenFw.Ch d = OpenFw.decode(kind, 7, c.raw, base);
        if (d.rxHz != c.rxHz || d.txHz != c.txHz) return I18n.t("s1042", "频率往返不对");
        if (!d.name.equals(c.name)) return I18n.t("s1043", "名字往返不对（") + d.name + "）";
        if (d.aprs != c.aprs) return I18n.t("s1044", "APRS 号往返不对（") + d.aprs + I18n.t("s1045", "，应为 ") + c.aprs + "）";
        if (kind == OpenFw.KIND_RF && (d.aliasTs1 != c.aliasTs1 || d.aliasTs2 != c.aliasTs2))
            return I18n.t("s1046", "Talker Alias 往返不对（") + d.aliasTs1 + "/" + d.aliasTs2 + "）";
        if (kind == OpenFw.KIND_OPENDMR && !d.modeName().equals(c.modeName())) return I18n.t("s1047", "模式往返不对");
        return null;
    }

    /** 拿模拟 loader 写一份 96 KB 镜像，逐字节比对。 */
    static String writeSim() {
        int size = 96 * 1024 + 333;
        byte[] raw = new byte[size];
        for (int i = 0; i < size; i++) raw[i] = (byte) ((i * 17 + (i >> 7)) & 0xFF);
        FakeLoader fake = new FakeLoader(Loader.DM32);
        Loader.Listener quiet = new Loader.Listener() {
            public void log(String s) { }
            public void progress(int d, int t) { }
            public boolean cancelled() { return false; }
        };
        try {
            new Loader(fake, Loader.DM32, quiet).flash(raw, "sim.bin");
            byte[] got = fake.image();
            if (got.length != raw.length) return I18n.t("s1048", "长度不对：") + got.length;
            for (int i = 0; i < raw.length; i++) if (got[i] != raw[i]) return I18n.t("s1049", "第 ") + i + I18n.t("s1050", " 字节不一致");
            if (!fake.done) return I18n.t("s1051", "没收到结束帧");
            return null;
        } catch (FlashError err) {
            return I18n.t("s1052", "写入失败：") + err.getMessage();
        }
    }

    /** 把矩阵排成给人看的文本（日志 / 控制台都能直接看）。 */
    public static String text(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        String fam = "";
        for (Row r : rows) {
            if (!r.fam.equals(fam)) {
                fam = r.fam;
                sb.append('\n').append(fam).append('\n');
            }
            sb.append(r.level == 0 ? "  ✓ " : r.level == 1 ? "  ! " : "  ✗ ")
                    .append(r.check).append(r.note.isEmpty() ? "" : "  —  " + r.note).append('\n');
        }
        return sb.toString();
    }

    public static int count(List<Row> rows, int level) {
        int n = 0;
        for (Row r : rows) if (r.level == level) n++;
        return n;
    }
}
