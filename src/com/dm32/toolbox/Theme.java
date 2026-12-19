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

    // 背景层级
    static int BG, BG2, INNER, CARD, ROW, SEP, ZEBRA, HEADROW, ROWON, ROWONB, OKBG, WARNBG, GLASS;
    // 文字
    static int TXT, SUB, SUB2, SUB3, OK, WARN, STAR, ACC, WHITE;
    // 按钮 / 强调
    static int GREEN, BLUE, GREY, RED, REDBG, REDTX;

    public static void load(Context c) {
        String m = c.getSharedPreferences("dm32", Context.MODE_PRIVATE).getString("theme", AUTO);
        apply(c, m);
    }

    public static void save(Context c, String m) {
        c.getSharedPreferences("dm32", Context.MODE_PRIVATE).edit().putString("theme", m == null ? AUTO : m).apply();
        apply(c, m);
    }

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
