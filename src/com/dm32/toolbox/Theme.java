package com.dm32.toolbox;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 配色：iOS 风格两套（白天 / 夜晚），也能跟随系统。
 * 全 App 的颜色都从这里取，切模式只要 Theme.save() + 重建界面。
 */
public class Theme {

    public static final String AUTO = "auto";
    public static final String LIGHT = "light";
    public static final String DARK = "dark";

    public static String mode = AUTO;
    public static boolean dark = true;

    /** 皮肤：0 跟外观（白天/夜晚），1 深色磨砂，2 纯黑 OLED，3 浅色精修，4 渐变玻璃，5 工业仪表。 */
    public static int skin = 0;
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
        skin = sp.getInt("skin", 0);
        apply(c, m);
    }

    public static void save(Context c, String m) {
        c.getSharedPreferences("dm32", Context.MODE_PRIVATE).edit().putString("theme", m == null ? AUTO : m).apply();
        apply(c, m);
    }

    /** 换皮肤：0 回到跟外观，1~5 是五套固定配色。 */
    public static void saveSkin(Context c, int k) {
        skin = k < 0 || k > 5 ? 0 : k;
        c.getSharedPreferences("dm32", Context.MODE_PRIVATE).edit().putInt("skin", skin).apply();
        apply(c, mode);
    }

    public static String skinLabel() {
        switch (skin) {
            case 1: return "深色磨砂";
            case 2: return "纯黑 OLED";
            case 3: return "浅色精修";
            case 4: return "渐变玻璃";
            case 5: return "工业仪表";
            default: return "跟外观";
        }
    }

    public static int[] gradient() { return GRAD; }

    public static void apply(Context c, String m) {
        mode = (m == null || m.isEmpty()) ? AUTO : m;
        dark = DARK.equals(mode) || (AUTO.equals(mode) && night(c));
        if (dark) {
            BG = 0xFF000000;
            BG2 = 0xFF0A0A0C;
            INNER = 0xFF2C2C2E;
            CARD = 0xFF1C1C1E;
            ROW = 0xFF1C1C1E;
            SEP = 0xFF38383A;
            ZEBRA = 0xFF141416;
            HEADROW = 0xFF232325;
            ROWON = 0xFF0F2C4D;
            ROWONB = 0xFF123A66;
            OKBG = 0xFF0E2A18;
            WARNBG = 0xFF2E2410;
            TXT = 0xFFFFFFFF;
            SUB = 0xFFEBEBF5;
            SUB2 = 0xFF8E8E93;
            SUB3 = 0xFF6C6C70;
            OK = 0xFF30D158;
            WARN = 0xFFFF9F0A;
            STAR = 0xFFFFD60A;
            ACC = 0xFF0A84FF;
            WHITE = 0xFFFFFFFF;
            GREEN = 0xFF30D158;
            BLUE = 0xFF0A84FF;
            GREY = 0xFF2C2C2E;
            RED = 0xFFFF453A;
            REDBG = 0xFF3A1214;
            REDTX = 0xFFFF6961;
            GLASS = 0xCC141416;      // 日志面板：比卡片再透一点，背后的页面还能看见
        } else {
            BG = 0xFFF2F2F7;
            BG2 = 0xFFF7F7FA;
            INNER = 0xFFF2F2F7;
            CARD = 0xFFFFFFFF;
            ROW = 0xFFFFFFFF;
            SEP = 0xFFC6C6C8;
            ZEBRA = 0xFFFBFBFD;
            HEADROW = 0xFFF2F2F7;
            ROWON = 0xFFE5F0FF;
            ROWONB = 0xFFD6E8FF;
            OKBG = 0xFFE9F9EF;
            WARNBG = 0xFFFFF6E5;
            TXT = 0xFF000000;
            SUB = 0xFF3C3C43;
            SUB2 = 0xFF8A8A8E;
            SUB3 = 0xFFAEAEB2;
            OK = 0xFF248A3D;
            WARN = 0xFFC93400;
            STAR = 0xFFFF9F0A;
            ACC = 0xFF007AFF;
            WHITE = 0xFFFFFFFF;
            GREEN = 0xFF34C759;
            BLUE = 0xFF007AFF;
            GREY = 0xFFE5E5EA;
            RED = 0xFFFF3B30;
            REDBG = 0xFFFFECEB;
            REDTX = 0xFFD70015;
            GLASS = 0xCCFFFFFF;
        }
        GRAD = null;
        if (skin > 0) applySkin(skin);
    }

    /** 五套皮肤：把上面那套白天/夜晚整体盖掉。加皮肤只动这里。 */
    static void applySkin(int k) {
        if (k == 1) {                    // 深色磨砂
            dark = true;
            BG = 0xFF0B1015; BG2 = 0xFF0F1620; INNER = 0xFF212B37; CARD = 0xFF1A222C; ROW = 0xFF1A222C;
            SEP = 0xFF2E3A49; ZEBRA = 0xFF141C25; HEADROW = 0xFF202A36;
            ROWON = 0xFF12385E; ROWONB = 0xFF164A78; OKBG = 0xFF0F2C1F; WARNBG = 0xFF2E2410;
            TXT = 0xFFF2F4F7; SUB = 0xFFDAE0E8; SUB2 = 0xFF8B95A3; SUB3 = 0xFF6E7A88;
            OK = 0xFF34C759; WARN = 0xFF3E9BFF; STAR = 0xFFFFD60A; ACC = 0xFF2E7BFF;
            WHITE = 0xFFFFFFFF; GREEN = 0xFF34C759; BLUE = 0xFF2E7BFF; GREY = 0xFF212B37;
            RED = 0xFFFF5C5C; REDBG = 0xFF3A1A1E; REDTX = 0xFFFF7A7A; GLASS = 0xCC0F1620;
        } else if (k == 2) {             // 纯黑 OLED + 荧光绿
            dark = true;
            BG = 0xFF000000; BG2 = 0xFF060608; INNER = 0xFF141416; CARD = 0xFF0B0B0C; ROW = 0xFF0B0B0C;
            SEP = 0xFF1E1E20; ZEBRA = 0xFF08080A; HEADROW = 0xFF101012;
            ROWON = 0xFF06301C; ROWONB = 0xFF0A4026; OKBG = 0xFF0A2A18; WARNBG = 0xFF102636;
            TXT = 0xFFFFFFFF; SUB = 0xFFE6E8EC; SUB2 = 0xFF8C9098; SUB3 = 0xFF606468;
            OK = 0xFF00E676; WARN = 0xFF00AAFF; STAR = 0xFFFFD60A; ACC = 0xFF00E676;
            WHITE = 0xFFFFFFFF; GREEN = 0xFF00E676; BLUE = 0xFF00AAFF; GREY = 0xFF202024;
            RED = 0xFFFF5252; REDBG = 0xFF2A0A0A; REDTX = 0xFFFF8080; GLASS = 0xCC0B0B0C;
        } else if (k == 3) {             // 浅色精修
            dark = false;
            BG = 0xFFF2F2F7; BG2 = 0xFFF7F7FA; INNER = 0xFFF7F7F9; CARD = 0xFFFFFFFF; ROW = 0xFFFFFFFF;
            SEP = 0xFFE5E5EA; ZEBRA = 0xFFFBFBFD; HEADROW = 0xFFF2F2F7;
            ROWON = 0xFFE5F0FF; ROWONB = 0xFFD6E8FF; OKBG = 0xFFE9F9EF; WARNBG = 0xFFE8F2FF;
            TXT = 0xFF1C1C1E; SUB = 0xFF3C3C43; SUB2 = 0xFF8A8A8E; SUB3 = 0xFFAEAEB2;
            OK = 0xFF34C759; WARN = 0xFF0A84FF; STAR = 0xFFFF9F0A; ACC = 0xFF0A84FF;
            WHITE = 0xFFFFFFFF; GREEN = 0xFF34C759; BLUE = 0xFF0A84FF; GREY = 0xFFE5E5EA;
            RED = 0xFFFF3B30; REDBG = 0xFFFFECEB; REDTX = 0xFFD70015; GLASS = 0xCCFFFFFF;
        } else if (k == 4) {             // 渐变玻璃
            dark = true;
            BG = 0xFF18204A; BG2 = 0xFF1E2657; INNER = 0xFF4A4880; CARD = 0xFF38365E; ROW = 0xFF38365E;
            SEP = 0xFF5A5A92; ZEBRA = 0xFF32305A; HEADROW = 0xFF444271;
            ROWON = 0xFF2F4F86; ROWONB = 0xFF3A6098; OKBG = 0xFF23402F; WARNBG = 0xFF2A3457;
            TXT = 0xFFFFFFFF; SUB = 0xFFD6DCF0; SUB2 = 0xFFB2BAE0; SUB3 = 0xFF97A1CC;
            OK = 0xFF4EE086; WARN = 0xFF8CD7FF; STAR = 0xFFFFD60A; ACC = 0xFF8CD7FF;
            WHITE = 0xFFFFFFFF; GREEN = 0xFF4EE086; BLUE = 0xFF8CD7FF; GREY = 0xFF4A4880;
            RED = 0xFFFF8080; REDBG = 0xFF43203A; REDTX = 0xFFFF9AA8; GLASS = 0xCC38365E;
            GRAD = new int[]{0xFF1A224E, 0xFF4C2262};
        } else if (k == 5) {             // 工业仪表
            dark = true;
            BG = 0xFF101417; BG2 = 0xFF141A1E; INNER = 0xFF1E272C; CARD = 0xFF171E22; ROW = 0xFF171E22;
            SEP = 0xFF2C383E; ZEBRA = 0xFF141A1D; HEADROW = 0xFF1A2327;
            ROWON = 0xFF3A2A12; ROWONB = 0xFF4A3416; OKBG = 0xFF14291C; WARNBG = 0xFF2E2410;
            TXT = 0xFFE8F1F2; SUB = 0xFFCAD6D8; SUB2 = 0xFF96A4AA; SUB3 = 0xFF6C7A80;
            OK = 0xFF2ECC71; WARN = 0xFFFFB43C; STAR = 0xFFFFC93C; ACC = 0xFFFF7A1A;
            WHITE = 0xFFFFFFFF; GREEN = 0xFF2ECC71; BLUE = 0xFF4EA8DE; GREY = 0xFF1E272C;
            RED = 0xFFFF5C4D; REDBG = 0xFF381A14; REDTX = 0xFFFF8A72; GLASS = 0xCC171E22;
        }
    }

    static boolean night(Context c) {
        if (c == null) return true;
        int n = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return n == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 名字给人看的。 */
    public static String label() {
        if (LIGHT.equals(mode)) return "白天";
        if (DARK.equals(mode)) return "夜晚";
        return dark ? "跟随系统（现在夜晚）" : "跟随系统（现在白天）";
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
        int r = (fill >> 16) & 0xFF, g = (fill >> 8) & 0xFF, b = fill & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        return lum > 0.72 ? 0xFF000000 : 0xFFFFFFFF;
    }
}
