/*
 * 配色来源：APRSLocus（github.com/dariondong/APRSLocus）
 * 十套内置预设逐项照搬自 lib/domain/theme/theme_controller.dart 的 builtinPresets，
 * 缺省 token 按该主题的 dark 标记取默认浅色 / 深色底表补全；圆角沿用每套自带的 radius。
 * 基础色 token 见 lib/model/theme.dart 的 kThemeColorTokens。
 *
 * 槽位顺序：bg / bg2 / card / inner / sep / txt / sub / sub2 / acc / ok / warn / red / on
 */
import com.dm32.toolbox.I18n;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.prefs.Preferences;

class Theme {
    static int skin = 4;
    static final String[] NAMES = new String[]{"默认", "海洋", "森林", "暗夜", "日落", "高对比", "石墨", "樱花", "终端", "琥珀"};
    static final String[] DOT = new String[]{"#2563EB", "#0E7490", "#15803D", "#818CF8", "#EA580C", "#0B5FFF", "#22D3EE", "#DB2777", "#4ADE80", "#B45309"};
    static final String[][] P = new String[][]{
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
    static final int[] SKIN_RADIUS = new int[]{16, 16, 16, 12, 16, 8, 10, 18, 4, 14};

    static int radiusOverride = -1;
    static double density = 1.0;
    static double fontScale = 1.0;

    static boolean forced = false;

    Theme() {
    }

    static Color bg() {
        return Color.decode(P[skin][0]);
    }

    static Color bg2() {
        return Color.decode(P[skin][1]);
    }

    static Color card() {
        return Color.decode(P[skin][2]);
    }

    static Color inner() {
        return Color.decode(P[skin][3]);
    }

    static Color sep() {
        return Color.decode(P[skin][4]);
    }

    static Color txt() {
        return Color.decode(P[skin][5]);
    }

    static Color sub() {
        return Color.decode(P[skin][6]);
    }

    static Color sub2() {
        return Color.decode(P[skin][7]);
    }

    static Color acc() {
        return Color.decode(P[skin][8]);
    }

    static Color ok() {
        return Color.decode(P[skin][9]);
    }

    static Color warn() {
        return Color.decode(P[skin][10]);
    }

    static Color red() {
        return Color.decode(P[skin][11]);
    }

    static Color on() {
        return Color.decode(P[skin][12]);
    }

    static int r() {
        return radiusOverride >= 0 ? radiusOverride : SKIN_RADIUS[skin];
    }


    static int material = 0;
    static final double[] MAT_ALPHA = new double[]{1.0, 0.55, 0.78, 0.42};
    static final int[] MAT_BLUR = new int[]{0, 16, 12, 28};
    static String bgFile = "";
    static int bgFit = 0;
    static int bgOpacity = 1;
    static final double[] BG_ALPHA = new double[]{0.46, 0.66, 0.86};
    static BufferedImage bgSrc;
    static BufferedImage bgCache;
    static int bgCacheW;
    static int bgCacheH;
    static int bgCacheBlur = -1;
    static String bgCacheFile = "";

    static float matAlpha() {
        if (material < 0 || material >= MAT_ALPHA.length) {
            return 1.0f;
        }
        double v = MAT_ALPHA[material];
        if (!isDark() && material > 0) {
            v = Math.min(0.93, v + 0.3);
        }
        return (float)v;
    }

    static int matBlur() {
        if (material < 0 || material >= MAT_BLUR.length) {
            return 0;
        }
        return MAT_BLUR[material];
    }

    static double bgAlpha() {
        if (bgOpacity < 0 || bgOpacity >= BG_ALPHA.length) {
            return 0.66;
        }
        return isDark() ? BG_ALPHA[bgOpacity] : BG_ALPHA[bgOpacity] * 0.62;
    }

    static Color tint(Color c) {
        if (material == 0 || c == null) {
            return c;
        }
        Color ca = card();
        Color in = inner();
        double a;
        if (c.getRGB() == ca.getRGB()) {
            a = matAlpha();
        } else if (c.getRGB() == in.getRGB()) {
            a = Math.min(1.0, matAlpha() + 0.16);
        } else {
            return c;
        }
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int)Math.round(a * 255.0));
    }

    static void loadBg() {
        bgSrc = null;
        bgCache = null;
        bgCacheBlur = -1;
        if (bgFile == null || bgFile.length() == 0) {
            return;
        }
        try {
            bgSrc = javax.imageio.ImageIO.read(new java.io.File(bgFile));
        }
        catch (Exception exception) {
            bgSrc = null;
        }
    }

    static BufferedImage blur(BufferedImage src, int radius) {
        if (radius <= 1 || src == null) {
            return src;
        }
        int div = Math.max(2, radius / 3);
        int w = Math.max(1, src.getWidth() / div);
        int h = Math.max(1, src.getHeight() / div);
        BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        BufferedImage big = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        g = big.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(small, 0, 0, src.getWidth(), src.getHeight(), null);
        g.dispose();
        return big;
    }

    static void paintBackdrop(Graphics2D g, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (material == 0 && bgSrc == null) {
            if (skin == 4) {
                g.setPaint(new GradientPaint(0.0f, 0.0f, Color.decode("#1A224E"), 0.0f, h, Color.decode("#4C2262")));
            } else {
                g.setColor(bg());
            }
            g.fillRect(0, 0, w, h);
            return;
        }
        g.setColor(bg());
        g.fillRect(0, 0, w, h);
        if (bgSrc != null) {
            java.awt.Composite old = g.getComposite();
            g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float)bgAlpha()));
            int blurR = matBlur();
            if (bgCache == null || bgCacheW != w || bgCacheH != h || bgCacheBlur != blurR || !bgFile.equals(bgCacheFile)) {
                bgCache = blur(bgSrc, blurR);
                bgCacheW = w;
                bgCacheH = h;
                bgCacheBlur = blurR;
                bgCacheFile = bgFile;
            }
            BufferedImage im = bgCache == null ? bgSrc : bgCache;
            int iw = im.getWidth();
            int ih = im.getHeight();
            if (bgFit == 2) {
                for (int y = 0; y < h; y += ih) {
                    for (int x = 0; x < w; x += iw) {
                        g.drawImage(im, x, y, null);
                    }
                }
            } else {
                double sc = bgFit == 0 ? Math.max((double)w / (double)iw, (double)h / (double)ih) : Math.min((double)w / (double)iw, (double)h / (double)ih);
                int dw = Math.max(1, (int)Math.round((double)iw * sc));
                int dh = Math.max(1, (int)Math.round((double)ih * sc));
                g.drawImage(im, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
            }
            g.setComposite(old);
            if (isDark()) {
                g.setColor(new Color(0, 0, 0, 74));
            } else {
                g.setColor(new Color(255, 255, 255, 118));
            }
            g.fillRect(0, 0, w, h);
        } else {
            Color a = acc();
            g.setPaint(new GradientPaint(0.0f, 0.0f, alpha(a, isDark() ? 60 : 42), (float)(w * 0.7f), (float)h, alpha(bg2(), 0)));
            g.fillRect(0, 0, w, h);
            g.setPaint(new RadialGradientPaint(new Point2D.Float((float)(w * 0.86f), (float)(h * 0.06f)), (float)(w * 0.65f), new float[]{0.0f, 1.0f}, new Color[]{alpha(a, isDark() ? 74 : 58), alpha(a, 0)}, MultipleGradientPaint.CycleMethod.NO_CYCLE));
            g.fillRect(0, 0, w, h);
            g.setColor(alpha(bg(), isDark() ? 60 : 40));
            g.fillRect(0, 0, w, h);
        }
    }

    static String name(int i) {
        if (i < 0 || i >= NAMES.length) {
            i = 0;
        }
        return I18n.t(String.format("s%04d", 127 + i), NAMES[i]);
    }

    static boolean isDark() {
        Color c = bg();
        return (c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114) / 1000 < 96;
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static void load() {
        try {
            Preferences p = Preferences.userNodeForPackage(Theme.class);
            skin = Integer.parseInt(p.get("skin", "4"));
            radiusOverride = Integer.parseInt(p.get("radius", "-1"));
            density = Double.parseDouble(p.get("density", "1.0"));
            fontScale = Double.parseDouble(p.get("fontScale", "1.0"));
            material = Integer.parseInt(p.get("material", "0"));
            bgFile = p.get("bgFile", "");
            bgFit = Integer.parseInt(p.get("bgFit", "0"));
            bgOpacity = Integer.parseInt(p.get("bgOpacity", "1"));
        }
        catch (Exception exception) {
            skin = 4;
            radiusOverride = -1;
            density = 1.0;
            fontScale = 1.0;
            material = 0;
            bgFile = "";
            bgFit = 0;
            bgOpacity = 1;
        }
        if (skin < 0 || skin >= NAMES.length) {
            skin = 4;
        }
        if (material < 0 || material > 3) {
            material = 0;
        }
        if (bgFit < 0 || bgFit > 2) {
            bgFit = 0;
        }
        if (bgOpacity < 0 || bgOpacity > 2) {
            bgOpacity = 1;
        }
        loadBg();
    }

    static void save() {
        try {
            Preferences p = Preferences.userNodeForPackage(Theme.class);
            p.put("skin", String.valueOf(skin));
            p.put("radius", String.valueOf(radiusOverride));
            p.put("density", String.valueOf(density));
            p.put("fontScale", String.valueOf(fontScale));
            p.put("material", String.valueOf(material));
            p.put("bgFile", bgFile == null ? "" : bgFile);
            p.put("bgFit", String.valueOf(bgFit));
            p.put("bgOpacity", String.valueOf(bgOpacity));
        }
        catch (Exception exception) {
            // empty catch block
        }
    }
}
