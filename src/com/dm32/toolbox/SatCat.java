package com.dm32.toolbox;

/**
 * 2.34.8：卫星「用途 / 轨道」分类与多关键词搜索。
 *
 * TLE 本身只有名字和轨道根数，没有「用途」「星等」字段，所以：
 *  - 用途：按名字前缀 / 别名规则归类（可解释、可维护，认不出的落到「其他」）；
 *  - 轨道：从 TLE 第 2 行的平均运动 + 偏心率算（LEO / MEO / GEO / HEO）；
 *  - 星等：TLE 里真的没有亮度数据，这一轮不做假数据。
 */
final class SatCat {

    /** 国内镜像：Look4Sat 那份合并星历，7 家源每 6 小时合一次，1.6 万颗在轨物体。 */
    static final String SRC_ALL = "https://tledata.xanyi.eu.org/tledata/all.txt";

    static final String[] USE = {"全部", "业余", "气象", "导航", "载人", "通信", "星座", "遥感", "科学", "其他"};
    static final String[] ORB = {"全部", "LEO", "MEO", "GEO", "HEO"};

    /** 业余无线电：AO-91 / SO-50 / RS-44 / XW-2A 这类两字母前缀，以及常见别名。 */
    private static final String[] AMATEUR = {"AO-", "SO-", "FO-", "EO-", "RS-", "XW-", "CAS-", "PO-", "HO-",
            "BO-", "IO-", "UO-", "TO-", "MO-", "NO-", "LO-", "JO-", "KO-", "GO-", "ON-", "AMSAT", "OSCAR",
            "ARISS", "RADIOSAT", "LILACSAT", "FUNCUBE", "BIRDS", "TIANTO-", "ZHOU ENLAI",
            // 2.34.22：按 CelesTrak amateur 分组（94 颗）逐条比对，补齐漏认的命名系列。
            // 这些名字里没有 AO-/SO-/RS- 这种呼号式前缀（俄 RS…S 系列、欧美的立方星项目名都在内），
            // 以前全被归到「其他」，搜「业余」搜不出来。
            "CUTE-", "CUBESAT XI", "MOZHAETS", "SEEDS", "YUBILEINY", "KKS-", "SWISSCUBE", "BEESAT",
            "ITUPSAT", "XIWANG", "O/OREOS", "JUGNU", "SRMSAT", "STRAND-", "ZACUBE", "GOMX", "UWE-",
            "UNISAT", "QB50", "RADFXSAT", "DIWATA", "ES'HAIL", "ITASAT", "TIANYAN", "SALSAT", "UMKA",
            "CUBESX", "MONITOR-", "SVYATOBOR", "VIZARD", "POLYTECH", "UTMN", "KUZGTU", "SONATE",
            "GRBBETA", "OOV-", "COLIBRI", "HORS ", "SIT-", "ALTAIR", "SAMSAT", "LASARSAT", "CROCUBE",
            "TEVEL", "OTP-", "INNOSAT", "GEOSCAN", "239ALFEROV", "KNACKSAT", "MARINA", "KOSTKA",
            "RADIO ROSTO"};

    /** 载人 / 空间站。 */
    private static final String[] MANNED = {"ISS", "ZARYA", "TIANGONG", "CSS", "SHENZHOU", "SOYUZ",
            "PROGRESS", "CREW DRAGON", "DRAGON", "CYGNUS", "STARLINER", "MENGZHOU", "WENTIAN", "TIANHE"};

    private static final String[] WEATHER = {"NOAA", "METEOR", "FENGYUN", "FY-", "GOES", "ELEKTRO",
            "HIMAWARI", "SUOMI", "JPSS", "DMSP", "METOP", "ARKTIKA", "NPP", "INSAT", "OCEANSAT",
            "SCATSAT", "HY-", "HAIYANG", "METEOSAT", "MTG", "MSG"};

    private static final String[] NAV = {"GPS", "NAVSTAR", "GLONASS", "GALILEO", "BEIDOU", "BD-", "BDS",
            "IRNSS", "NAVIC", "QZS", "MICHIBIKI", "GSAT-"} ;

    /** 巨型星座（名字就能认出来那种）。 */
    private static final String[] CONST = {"STARLINK", "ONEWEB", "KUIPER", "QIANFAN", "HULIANWANG",
            "GUOWANG", "GEESAT", "CENTISPACE", "HONGYAN", "GALAXYSPACE", "SPACEBEE", "YAOGAN-?"};

    private static final String[] COMM = {"IRIDIUM", "GLOBALSTAR", "INTELSAT", "SES", "EUTELSAT",
            "ASTRA", "TURKSAT", "APSTAR", "CHINASAT", "ASIASAT", "THAICOM", "INMARSAT", "O3B",
            "VIASAT", "SKYNET", "TDRS", "MUOS", "AEHF", "WGS", "TELSTAR", "HOTBIRD", "HOT BIRD",
            "YAMAL", "EXPRESS", "KOREASAT", "JCSAT", "SUPERBIRD", "BSAT", "OPTUS", "SIRIUS",
            "ECHOSTAR", "DIRECTV", "AMAZONAS", "ABS-", "EUTELSAT", "TIANLIAN", "APSTAR"};

    private static final String[] EO = {"LANDSAT", "SENTINEL", "SPOT", "GAOFEN", "GF-", "JILIN",
            "SKYSAT", "ICEYE", "SITRO", "SUPERVIEW", "PLANET", "YAOGAN", "YG-", "SHIYAN", "SY-",
            "WORLDVIEW", "GEOEYE", "PLEIADES", "KOMPSAT", "EROS", "OFEQ", "HELIOS", "CARTOSAT",
            "RESURS", "KANOPUS", "AQUA", "TERRA", "CBERS", "ZY-", "ZIYUAN", "PAZ", "TANDEM",
            "HAWK", "FLOCK", "LEMUR", "IRIDE"};

    private static final String[] SCI = {"HUBBLE", "HST", "XMM", "INTEGRAL", "FERMI", "SWIFT",
            "GRACE", "SWARM", "CHANDRA", "CALIPSO", "CLOUDSAT", "ICESAT", "TESS", "JWST", "EINSTEIN",
            "XUNTIAN", "KEPLER", "NUSTAR", "SOHO", "STEREO", "CLUSTER", "THEMIS", "MMS", "GAIA",
            "CHEOPS", "PLANCK", "WMAP", "COSMIC", "IXPE", "LISA", "SMILE", "DAMPE", "HXMT", "GECAM"};

    static String up(String s) { return s == null ? "" : s.toUpperCase(java.util.Locale.US).trim(); }

    private static boolean has(String n, String[] keys) {
        for (String k : keys) {
            if (k.endsWith("-?")) {                       // 只作占位，不参与匹配
                continue;
            }
            // 合并星历里的名字常写成「FOX-1B (AO-91)」「SAUDISAT-1C (SO-50)」，
            // 别名在括号里，所以除了行首还要认空格后、左括号后这两种写法。
            if (n.startsWith(k) || n.contains(" " + k) || n.contains("(" + k)) return true;
        }
        return false;
    }

    /** 用途分类：返回 USE 的下标（0 全部、1 业余…9 其他）。0 不会作为结果返回。 */
    static int useOf(String name) {
        String n = up(name);
        if (n.isEmpty()) return 9;
        if (has(n, AMATEUR)) return 1;
        if (has(n, MANNED)) return 4;
        if (has(n, WEATHER)) return 2;
        if (has(n, NAV)) return 3;
        if (has(n, CONST)) return 6;
        if (has(n, COMM)) return 5;
        if (has(n, EO)) return 7;
        if (has(n, SCI)) return 8;
        return 9;
    }

    /** 轨道分类：返回 ORB 的下标（1 LEO / 2 MEO / 3 GEO / 4 HEO），判断不了给 0。 */
    static int orbOf(String line2) {
        try {
            if (line2 == null || line2.length() < 63) return 0;
            double n = Double.parseDouble(line2.substring(52, 63).trim());       // 平均运动 rev/天
            double ecc = Double.parseDouble("0." + line2.substring(26, 33).trim());
            if (ecc > 0.25 && n < 11.25) return 4;                               // 大偏心率：Molniya 一类
            if (Math.abs(n - 1.0027) < 0.25) return 3;                           // 24 小时附近：地球静止
            if (n >= 11.25) return 1;                                            // < 2 小时：低轨
            if (n >= 1.8) return 2;                                              // 半同步：中轨
            return 4;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 多关键词：空格分开，每个都命中才算（名字包含，或 NORAD 号前缀）。 */
    static boolean hit(String name, int catalogId, String q) {
        if (q == null || q.isEmpty()) return true;
        String n = up(name), id = String.valueOf(catalogId);
        for (String w : q.split("\\s+")) {
            if (w.isEmpty()) continue;
            if (!n.contains(w) && !id.startsWith(w)) return false;
        }
        return true;
    }

    /** 一行里的分类串，例：业余 · LEO。 */
    static String tag(String name, String line2) {
        String u = USE[useOf(name)];
        String o = ORB[orbOf(line2)];
        return "全部".equals(o) ? u : u + " · " + o;
    }

    /** 用途分类（带缓存）：同一条记录只算一次。 */
    static int useCode(Satellite.Record r) {
        if (r == null) return 9;
        int v = r.uc;
        if (v >= 0) return v;
        v = useOf(r.name);
        r.uc = v;
        return v;
    }

    /** 轨道分类（带缓存）。0 = 判不出来，也是有效结果，存下来下次直接命中。 */
    static int orbCode(Satellite.Record r) {
        if (r == null) return 0;
        int v = r.oc;
        if (v >= 0) return v;
        v = orbOf(r.line2);
        r.oc = v;
        return v;
    }

    /** 一条记录的「业余 · LEO」分类串（走缓存）。 */
    static String tagOf(Satellite.Record r) {
        String u = USE[useCode(r)];
        String o = ORB[orbCode(r)];
        return "全部".equals(o) ? u : u + " · " + o;
    }

    private SatCat() { }
}
