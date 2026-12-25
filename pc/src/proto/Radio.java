package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/** PC 侧「电台现在是什么状态」的唯一存放处：连上没、认出什么固件、码表读到哪。 */
public final class Radio {
    public static String ver = "";
    /** OpenDMR / RadioFoundry / 原厂 */
    public static String family = "";
    /** 机型信息全文（OpenDmr.probe 返回的多行文本） */
    public static String info = "";
    /** OpenFw.KIND_OPENDMR / KIND_RF */
    public static int kind = OpenFw.KIND_OPENDMR;
    /** custom data 块基址（OpenDMR 就是 0x20000） */
    public static int cd = OpenDmr.CUSTOM_DATA_BASE;
    public static int flashKb = 0;
    public static String err = "";
    public static boolean busy = false;
    public static boolean ready = false;
    public static int pct = 0;
    public static long at = 0;
    public static String stage = "";

    public static Codeplug.Table table = null;
    public static List<OpenFw.Ch> channels = new ArrayList<>();
    public static List<Satellite.InRadio> sats = new ArrayList<>();
    /** APRS 台站：8 条 × 64 字节的整块原文 + 解析出来的 16 列 */
    public static byte[] aprsRaw = null;
    public static List<String[]> aprs = new ArrayList<>();
    public static String aprsNote = "";
    public static String satNote = "";
    /** 开机画面：电台里现在那张（OpenDMR 38432 字节块体 / 0x29 槽 0 原文；null = 没设过） */
    public static byte[] bootImg = null;
    /** 预览像素：240×320（OpenDMR）或 120×160（0x29 解码出来的） */
    public static int[] bootPx = null;
    /** "block" = OpenDMR 自定义区 type 1；"0x29" = RadioFoundry 在线换图；"" = 还没读 */
    public static String bootRoute = "";
    public static String bootNote = "";
    /** 上一次「重编译名字」的结果（一行话），码表页拿它当状态显示。 */
    public static String nameFixNote = "";

    /** 码表基址：OpenDMR 是 0，RadioFoundry 是探测出来的值 */
    public static int base = 0;
    /** 区域 / 联系人 / 接收组：开放固件这三张表（手机版 Cps.zones / contacts / rxLists） */
    public static List<Cps.Zone> zones = new ArrayList<>();
    public static List<Cps.Contact> contacts = new ArrayList<>();
    public static List<Cps.RxList> rxLists = new ArrayList<>();
    /** DTMF 码表（63 条 × 32 字节，ecu 段 +0x2F88） */
    public static List<Cps.Dtmf> dtmf = new ArrayList<>();

    public static boolean identified() { return ver != null && !ver.isEmpty(); }

    /**
     * 认出这台是哪个固件族之后必须调一次：名字编码跟着固件走。
     * 原厂 / OpenDMR / WaveX = GB2312；RadioFoundry（含 HK6B）= UTF-8。
     * 以前全仓库没有任何地方调 Text.setNameKind，默认 GB —— 往 UTF-8 族写名字必乱码。
     */
    public static void applyNameKind() {
        Text.setNameKind(kind == OpenFw.KIND_RF ? Text.NAME_UTF8 : Text.NAME_GB);
    }

    public static String versionText() {
        if (!identified()) return I18n.t("s0889","还没认出电台");
        String v = ver.replace("\r", " ").replace("\n", " ").trim();
        return v.length() > 40 ? v.substring(0, 40) : v;
    }

    public static String channelsText() {
        if (channels.isEmpty()) return ready ? I18n.t("s0890","这页没读到信道") : I18n.t("s0891","还没读");
        return channels.size() + I18n.t("s0892"," 条（") + channels.get(0).name + I18n.t("s0893"," 起）");
    }

    public static String satsText() {
        if (sats.isEmpty()) return satNote.isEmpty() ? I18n.t("s0891","还没读") : satNote;
        return sats.size() + I18n.t("s0454"," 颗");
    }

    public static String atText() {
        if (at == 0) return I18n.t("s0894","还没读过");
        return new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date(at));
    }

    public static void reset() {
        ready = false; table = null;
        channels = new ArrayList<>();
        sats = new ArrayList<>(); satNote = "";
        zones = new ArrayList<>(); contacts = new ArrayList<>(); rxLists = new ArrayList<>();
        dtmf = new ArrayList<>();
        err = ""; pct = 0; at = 0;
    }
}
