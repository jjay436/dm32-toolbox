/*
 * Decompiled with CFR 0.152.
 */
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.List;

class F {
    static String FAM = F.pick();

    F() {
    }

    static String pick() {
        String[] stringArray = new String[]{"Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC", "Noto Sans SC", "Source Han Sans SC", "Segoe UI", "Dialog"};
        List<String> list = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        for (String string : stringArray) {
            if (!list.contains(string)) continue;
            return string;
        }
        return "Dialog";
    }

    static Font of(int n, int n2) {
        return new Font(FAM, n, Math.max(9, (int)Math.round(n2 * Theme.fontScale)));
    }
}

