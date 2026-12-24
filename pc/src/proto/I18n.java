package com.dm32.toolbox;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.Preferences;

/*
 * 多语言：中文（内置原文兜底）、繁體中文、English、日本語、Español、Indonesia。
 * 译文放在 jar 内 /assets/i18n/<code>.tsv，一行一条 key<TAB>译文。
 * t(key, 中文原文)：当前是中文直接给原文，其它语言查表，查不到退回中文。
 */
public class I18n {
    static final String[] CODES = new String[]{"zh", "zh_tw", "en", "ja", "es", "id"};
    static final String[] LABELS = new String[]{"简体中文", "繁體中文", "English", "日本語", "Español", "Indonesia"};
    public static String lang = "zh";
    static final Map<String, String> M = new HashMap<String, String>();

    public static int index() {
        for (int i = 0; i < CODES.length; ++i) {
            if (CODES[i].equals(lang)) {
                return i;
            }
        }
        return 0;
    }

    public static void load() {
        try {
            lang = Preferences.userNodeForPackage(I18n.class).get("lang", "zh");
        }
        catch (Exception exception) {
            lang = "zh";
        }
        boolean ok = false;
        for (String c : CODES) {
            if (c.equals(lang)) {
                ok = true;
            }
        }
        if (!ok) {
            lang = "zh";
        }
        reload();
    }

    public static void setLang(String code) {
        boolean ok = false;
        for (String c : CODES) {
            if (c.equals(code)) {
                ok = true;
            }
        }
        if (!ok) {
            return;
        }
        lang = code;
        try {
            Preferences.userNodeForPackage(I18n.class).put("lang", code);
        }
        catch (Exception exception) {
            // empty catch block
        }
        reload();
    }

    public static void reload() {
        I18n.M.clear();
        if ("zh".equals(lang)) {
            return;
        }
        InputStream in = I18n.class.getResourceAsStream("/assets/i18n/" + lang + ".tsv");
        if (in == null) {
            return;
        }
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t <= 0) {
                    continue;
                }
                I18n.M.put(line.substring(0, t), unesc(line.substring(t + 1)));
            }
            br.close();
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    static String unesc(String s) {
        if (s.indexOf("\\n") < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && s.charAt(i + 1) == 'n') {
                b.append('\n');
                ++i;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    public static String t(String key, String zh) {
        if ("zh".equals(lang)) {
            return zh;
        }
        String v = I18n.M.get(key);
        return v == null ? zh : v;
    }
}
