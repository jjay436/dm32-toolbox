package com.dm32.toolbox;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 配色：跟 PC 版同一张表（10 套预设，色值逐项照搬 PC 侧 Theme.java，
 * 来源 APRSLocus 的 builtinPresets），每套自带圆角。
 *
 * 槽位：bg / bg2 / card / inner / sep / txt / sub / sub2 / acc / ok / warn / red / on
 *
 * 皮肤 0 = 跟外观（白天的系统走「海洋」，夜里的系统走「暗夜」），1~10 = 那一套整套盖掉。
 * 全 App 的颜色都从这里取，切皮肤只要 Theme.saveSkin() + applyTheme()。
 */
public class Theme {

    public static final String AUTO = "auto";
    public static final String LIGHT = "light";
    public static final String DARK = "dark";

    public static String mode = AUTO;
    public static boolean dark = true;

    /** 0 跟外观；1~10 = PC 那 10 套预设（顺序与 PC 的 NAMES 一致）。 */
    public static int skin = 0;

    static final String[] SKIN_NAME = {"跟外观", "默认", "海洋", "森林", "暗夜", "日落", "高对比", "石墨", "樱花", "终端", "琥珀"};

    /** 和 PC 的 P 表一模一样：bg / bg2 / card / inner / sep / txt / sub / sub2 / acc / ok / warn / red / on */
    static final String[][] P = {
        {"#F3F5F9", "#EDF1F7", "#FFFFFF", "#EDF0F5", "#E5E9F0", "#253044", "#637083", "#94A0B2", "#2563EB", "#16A34A", "#D97706", "#E11D48", "#FFFFFF"},
        {"#F0F6F9", "#E4EFF4", "#FFFFFF", "#EDF0F5", "#E5E9F0", "#17313A", "#48646E", "#94A0B2", "#0E7490", "#16A34A", "#D97706", "#E11D48", "#FFFFFF"},
        {"#F1F7F2", "#E6F0E8", "#FFFFFF", "#EDF0F5", "#E5E9F0", "#1B2E20", "#4C6552", "#94A0B2", "#15803D", "#15803D", "#D97706", "#E11D48", "#FFFFFF"},
        {"#0B1017", "#151D2B", "#131A26", "#232B39", "#232C3D", "#E8ECF5", "#9AA7BC", "#7A8699", "#818CF8", "#16A34A", "#D97706", "#E11D48", "#FFFFFF"},
        {"#FBF4EE", "#F6E8DC", "#FFFFFF", "#EDF0F5", "#E5E9F0", "#3A2416", "#6B5346", "#94A0B2", "#EA580C", "#16A34A", "#C2410C", "#E11D48", "#FFFFFF"},
        {"#FFFFFF", "#F2F4F8", "#FFFFFF", "#EDF0F5", "#6B7686", "#000000", "#2B3445", "#4A5568", "#0B5FFF", "#0F7A38", "#A65A00", "#C4103A", "#FFFFFF"},
        {"#0E1116", "#171C23", "#171B21", "#1F242C", "#39424E", "#E7EBF0", "#9BA6B4", "#6B7684", "#22D3EE", "#16A34A", "#D97706", "#E11D48", "#0B1017"},
        {"#FDF4F8", "#FAE8F1", "#FFFFFF", "#F7E9F0", "#E0C3D1", "#3B1F2B", "#7A5566", "#A98C99", "#DB2777", "#16A34A", "#D97706", "#E11D48", "#FFFFFF"},
        {"#080B08", "#101710", "#101510", "#182018", "#2F4030", "#D7F5DE", "#86A88E", "#5E7A66", "#4ADE80", "#16A34A", "#D97706", "#E11D48", "#0B1017"},
        {"#FBF6EE", "#F5EAD8", "#FFFDF8", "#F3E7D3", "#D8C6A6", "#33240F", "#6B5333", "#9A8666", "#B45309", "#16A34A", "#D97706", "#E11D48", "#FFFFFF"}
    };
    /** 每套自带圆角，与 PC 的 SKIN_RADIUS 一致。 */
    static final int[] SKIN_RADIUS = {16, 16, 16, 12, 16, 8, 10, 18, 4, 14};
    /** 当前这套的基准圆角，round() 按它整体缩放。 */
    static int RAD = 16;

    /** 渐变玻璃那套的底色（root 背景用），其它皮肤是 null。 */
    static int[] GRAD = null;

    // 背景层级
    static int BG, BG2, INNER, CARD, ROW, SEP, ZEBRA, HEADROW, ROWON, ROWONB, OKBG, WARNBG, GLASS;
    // 文字
    static int TXT, SUB, SUB2, SUB3, OK, WARN, STAR, ACC, WHITE;
    // 按钮 / 强调
    static int GREEN, BLUE, GREY, RED, REDBG, REDTX;

    public static void load(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences("dm32", Context.MODE_PRIVATE);
        String m = sp.getString("theme", AUTO);
        skin = sp.getInt("skin10", 5);   // 默认「日落」（用户 2.24.5 定的）；旧键 skin 不再读，免得把 3 读成「森林」
        apply(c, m);
    }

    public static void save(Context c, String m) {
        c.getSharedPreferences("dm32", Context.MODE_PRIVATE).edit().putString("theme", m == null ? AUTO : m).apply();
        apply(c, m);
    }

    /** 换皮肤：0 跟外观，1~10 对应「默认/海洋/森林/暗夜/日落/高对比/石墨/樱花/终端/琥珀」。 */
    public static void saveSkin(Context c, int k) {
        skin = (k < 0 || k > 10) ? 0 : k;
        c.getSharedPreferences("dm32", Context.MODE_PRIVATE).edit().putInt("skin10", skin).apply();
        apply(c, mode);
    }

    public static String skinLabel() {
        if (skin < 0 || skin >= SKIN_NAME.length) return SKIN_NAME[0];
        return SKIN_NAME[skin];
    }

    public static int[] gradient() { return GRAD; }

    /** 当前这套的圆角缩放系数：PC 各套 4~18 px，手机按 16 为基准整体缩放。 */
    public static double radiusFactor() { return RAD / 16.0; }

    public static void apply(Context c, String m) {
        mode = (m == null || m.isEmpty()) ? AUTO : m;
        boolean wantDark = DARK.equals(mode) || (AUTO.equals(mode) && night(c));
        dark = wantDark;
        if (skin >= 1 && skin <= 10) {
            applyPreset(skin - 1);                 // 选定的那一套整套盖掉
        } else {
            applyPreset(wantDark ? 3 : 1);         // 跟外观：白天「海洋」，夜里「暗夜」（PC 默认也是海洋）
        }
    }

    /** 照 PC 那张表铺一套。 */
    static void applyPreset(int i) {
        if (i < 0 || i >= P.length) i = 1;
        String[] q = P[i];
        int bg = c(q[0]), bg2 = c(q[1]), card = c(q[2]), inner = c(q[3]), sep = c(q[4]), txt = c(q[5]),
                sub = c(q[6]), sub2 = c(q[7]), acc = c(q[8]), ok = c(q[9]), warn = c(q[10]), red = c(q[11]), on = c(q[12]);
        dark = lum(bg) < 0.5;

        BG = bg; BG2 = bg2; INNER = inner; CARD = card; ROW = card; SEP = sep;
        ZEBRA = mix(card, bg2, 0.62); HEADROW = inner;
        ROWON = mix(card, acc, 0.16); ROWONB = mix(card, acc, 0.30);
        OKBG = mix(card, ok, 0.18); WARNBG = mix(card, warn, 0.18); REDBG = mix(card, red, 0.18);

        TXT = txt; SUB = sub; SUB2 = sub2; SUB3 = mix(sub2, bg, 0.55);
        OK = ok; WARN = warn; STAR = warn; ACC = acc; WHITE = on;
        GREEN = ok; BLUE = acc; GREY = inner; RED = red; REDTX = red;
        GLASS = (card & 0x00FFFFFF) | 0xCC000000;

        RAD = SKIN_RADIUS[i];
        GRAD = null;
    }

    static int c(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        return (int) (0xFF000000L | Long.parseLong(h, 16));
    }

    static int mix(int a, int b, double t) {
        if (t < 0) t = 0; if (t > 1) t = 1;
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) Math.round(ar + (br - ar) * t);
        int g = (int) Math.round(ag + (bg - ag) * t);
        int bl = (int) Math.round(ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static double lum(int argb) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
    }

    static boolean night(Context c) {
        if (c == null) return true;
        int n = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return n == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 名字给人看的。 */
    public static String label() {
        if (skin >= 1 && skin <= 10) return SKIN_NAME[skin];
        if (LIGHT.equals(mode)) return "白天";
        if (DARK.equals(mode)) return "夜晚";
        return dark ? "跟随系统（现在夜晚 · 暗夜）" : "跟随系统（现在白天 · 海洋）";
    }

    public static int bg() { return BG; }
    public static int bg2() { return BG2; }
    public static int inner() { return INNER; }
    public static int card() { return CARD; }
    /** 半透明卡片：日志面板用，压在页面上面还能看见底下。 */
    public static int glass() { return GLASS; }
    public static int row() { return ROW; }
    public static int sep() { return SEP; }
    public static int zebra() { return ZEBRA; }
    public static int headRow() { return HEADROW; }
    public static int rowOn() { return ROWON; }
    public static int rowOnB() { return ROWONB; }
    public static int okBg() { return OKBG; }
    public static int warnBg() { return WARNBG; }
    public static int txt() { return TXT; }
    public static int sub() { return SUB; }
    public static int sub2() { return SUB2; }
    public static int sub3() { return SUB3; }
    public static int ok() { return OK; }
    public static int warn() { return WARN; }
    public static int star() { return STAR; }
    public static int acc() { return ACC; }
    public static int white() { return WHITE; }
    public static int green() { return GREEN; }
    public static int blue() { return BLUE; }
    public static int grey() { return GREY; }
    public static int red() { return RED; }
    public static int redBg() { return REDBG; }
    public static int redTx() { return REDTX; }

    /** 底色亮了就配黑字（iOS 的浅灰按钮就是这样），暗底配白字。 */
    public static int onColor(int fill) {
        return lum(fill) > 0.72 ? 0xFF000000 : 0xFFFFFFFF;
    }
}
