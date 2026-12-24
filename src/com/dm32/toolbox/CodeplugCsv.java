package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 电脑网页写频工具导出的 codeplug 包（一个 zip，里面 6 张 csv）。
 *
 * <pre>
 * channels.csv        信道（35 列，本 App 没做的列原样带着走）
 * contacts.csv        联系人
 * zones.csv           区域
 * rx-group-lists.csv  接收组
 * dtmf-contacts.csv   DTMF
 * aprs.csv            APRS 台站（本 App 不改，原样带回去）
 * </pre>
 *
 * 读进来先翻成 App 自己的 {@link ChannelPack.Pack}，之后走原来那条
 * 「暂存 → ② 写入电台」的路；导出时再从 Pack 翻回 6 张表。
 * 认不出的列（APRS / Tone Burst / No Beep / DMO / Talker Alias / SFR …）
 * 不丢：整行原样留在 {@code Ch.raw} 里，导出时按表头名字填回去。
 */
public final class CodeplugCsv {

    public static final String CHANNELS = "channels.csv";
    public static final String CONTACTS = "contacts.csv";
    public static final String ZONES = "zones.csv";
    public static final String RX_LISTS = "rx-group-lists.csv";
    public static final String DTMF = "dtmf-contacts.csv";
    public static final String APRS = "aprs.csv";

    public static final String[] CH_HEAD = {
            "Number", "Name", "Mode", "RX Frequency (MHz)", "TX Frequency (MHz)", "Power",
            "Timeout (s)", "Bandwidth (kHz)", "RX Tone", "TX Tone", "Squelch", "Color Code",
            "Timeslot", "TX Contact", "RX Group List", "APRS", "DMR ID", "RX Only", "All Skip",
            "Zone Skip", "VOX", "Tone Burst", "No Beep", "No Eco", "DMO", "Accept Invalid CRC",
            "Roaming", "Talker Alias TS1", "Talker Alias TS2", "Use Location", "Latitude",
            "Longitude", "SFR", "SFR A", "SFR B"};

    static final String[] CT_HEAD = {"Number", "Name", "ID", "Call Type", "Timeslot"};
    static final String[] ZN_HEAD = {"Name", "Channels"};
    static final String[] RL_HEAD = {"Number", "Name", "Contacts"};
    static final String[] DT_HEAD = {"Number", "Name", "Code"};
    static final String[] APRS_HEAD = {"Number", "Name", "SSID", "Path 1", "Path 2", "Symbol Table",
            "Symbol", "Comment", "TX Frequency (MHz)", "300 Baud", "Fixed Position", "Latitude",
            "Longitude", "QSY", "Silent", "Ambiguity"};

    // ---------------------------------------------------------------- 读

    /**
     * 2.31.0：CSV 按内容的编码解，不再死按 UTF-8。
     *
     * 这台机器上栽过的坑：表在 Excel 里存一遍就变成 GBK（中文 Windows 的「CSV（逗号分隔）」默认就是
     * ANSI），再用 UTF-8 去读，联系人和接收组的中文名整条变成「锟斤拷」，写进电台当然是一屏乱码；
     * 信道名是英文所以看不出问题 —— 用户看到的就是「只有联系人和分组乱码」。
     * 顺序：UTF-16 BOM → UTF-8（严格）→ GB18030。
     */
    static String decodeText(byte[] b) {
        if (b == null || b.length == 0) return "";
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            try { return new String(b, 2, b.length - 2, "UTF-16LE"); } catch (Throwable ignored) { }
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            try { return new String(b, 2, b.length - 2, "UTF-16BE"); } catch (Throwable ignored) { }
        }
        String u8 = null;
        try {
            java.nio.charset.CharsetDecoder d = java.nio.charset.Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            u8 = d.decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (Throwable ignored) { }
        if (u8 != null && u8.indexOf('\uFFFD') < 0) return u8;
        try { return new String(b, "GB18030"); } catch (Throwable ignored) { }
        return u8 == null ? "" : u8;
    }

    /** 把 zip 里的文本表全读出来（键是小写文件名）。只认 csv，其它条目跳过。 */
    public static Map<String, String> readZip(InputStream in) throws Exception {        Map<String, String> out = new LinkedHashMap<>();
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(in);
        try {
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                String nm = e.getName();
                int slash = nm.lastIndexOf('/');
                if (slash >= 0) nm = nm.substring(slash + 1);
                nm = nm.toLowerCase(Locale.ROOT);
                if (!nm.endsWith(".csv")) continue;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                int n;
                while ((n = z.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 16 * 1024 * 1024) throw new Exception("这个 csv 太大了");
                }
                String txt = decodeText(bo.toByteArray());
                if (txt.startsWith("\uFEFF")) txt = txt.substring(1);   // 有的表带 BOM，头一列会认不出来
                out.put(nm, txt);
            }
        } finally {
            try { z.close(); } catch (Throwable ignored) { }
        }
        if (out.isEmpty()) throw new Exception("zip 里没有 csv（要网页写频工具导出的那 6 张表）");
        return out;
    }

    /** 六张表 → 一份 Pack。notes 里记"哪几列这台不认"。 */
    public static ChannelPack.Pack parse(Map<String, String> files, List<String> notes) throws Exception {
        ChannelPack.Pack p = new ChannelPack.Pack();
        p.fw = "电脑写频包";
        p.kind = 1;                     // 这套表是开放固件（OpenGD77 系）那边的
        p.at = System.currentTimeMillis();

        String chTxt = pick(files, CHANNELS);
        if (chTxt == null) throw new Exception("包里没有 channels.csv");
        List<String[]> rows = rows(chTxt);
        if (rows.isEmpty()) throw new Exception("channels.csv 是空的");
        Map<String, Integer> idx = head(rows.get(0));
        if (!idx.containsKey("name")) throw new Exception("channels.csv 没有 Name 这一列");

        int unknown = 0;
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (r.length == 0) continue;
            String nm = col(r, idx, "name");
            if (nm.isEmpty()) continue;
            ChannelPack.Ch c = new ChannelPack.Ch();
            c.name = nm;
            String mode = col(r, idx, "mode");
            c.modeWord = mode;
            c.digital = "DMR".equalsIgnoreCase(mode) || mode.toUpperCase(Locale.ROOT).contains("DMR");
            c.rxHz = hz(col(r, idx, "rx frequency (mhz)"));
            c.txHz = hz(col(r, idx, "tx frequency (mhz)"));
            if (c.txHz == 0) c.txHz = c.rxHz;
            c.power = power(col(r, idx, "power"));
            c.tot = num(col(r, idx, "timeout (s)"), 0);
            c.wide = !col(r, idx, "bandwidth (khz)").startsWith("12");
            c.rxTone = col(r, idx, "rx tone");
            c.txTone = col(r, idx, "tx tone");
            c.squelch = num(col(r, idx, "squelch"), 0);
            c.colour = num(col(r, idx, "color code"), 1);
            c.slot = num(col(r, idx, "timeslot"), 1);
            c.contact = col(r, idx, "tx contact");
            c.rxList = col(r, idx, "rx group list");
            c.sub = "";
            c.rxOnly = yes(col(r, idx, "rx only"));
            c.allSkip = yes(col(r, idx, "all skip"));
            c.zoneSkip = yes(col(r, idx, "zone skip"));
            c.vox = yes(col(r, idx, "vox"));
            c.dmrId = num(col(r, idx, "dmr id"), 0);
            c.raw = r;                  // 不认识的列原样留着，导出时照表头填回去
            p.ch.add(c);
        }
        for (String h : idx.keySet()) if (!known(h)) unknown++;
        if (p.ch.isEmpty()) throw new Exception("channels.csv 里一条带名字的信道都没有");
        if (unknown > 0 && notes != null) {
            notes.add("有些列这台用不上（APRS / Tone Burst / DMO / Talker Alias / SFR 这些），"
                    + "写不进电台，但会原样留在包里——从 App 再导出，它们还在。");
        }

        String ctTxt = pick(files, CONTACTS);
        if (ctTxt != null) {
            List<String[]> rs = rows(ctTxt);
            if (!rs.isEmpty()) {
                Map<String, Integer> h = head(rs.get(0));
                for (int i = 1; i < rs.size(); i++) {
                    String nm = col(rs.get(i), h, "name");
                    if (nm.isEmpty()) continue;
                    ChannelPack.Ct c = new ChannelPack.Ct();
                    c.name = nm;
                    c.id = num(col(rs.get(i), h, "id"), 0);
                    String ty = col(rs.get(i), h, "call type");
                    c.type = "Private".equalsIgnoreCase(ty) ? 1 : "All".equalsIgnoreCase(ty) ? 2 : 0;
                    c.ts2 = "2".equals(col(rs.get(i), h, "timeslot"));
                    p.ct.add(c);
                }
            }
        }

        String znTxt = pick(files, ZONES);
        if (znTxt != null) {
            List<String[]> rs = rows(znTxt);
            if (!rs.isEmpty()) {
                Map<String, Integer> h = head(rs.get(0));
                for (int i = 1; i < rs.size(); i++) {
                    String nm = col(rs.get(i), h, "name");
                    if (nm.isEmpty()) continue;
                    ChannelPack.Zn z = new ChannelPack.Zn();
                    z.name = nm;
                    split(col(rs.get(i), h, "channels"), z.chans);
                    p.zn.add(z);
                }
            }
        }

        String rlTxt = pick(files, RX_LISTS);
        if (rlTxt != null) {
            List<String[]> rs = rows(rlTxt);
            if (!rs.isEmpty()) {
                Map<String, Integer> h = head(rs.get(0));
                for (int i = 1; i < rs.size(); i++) {
                    String nm = col(rs.get(i), h, "name");
                    if (nm.isEmpty()) continue;
                    ChannelPack.Rl r = new ChannelPack.Rl();
                    r.name = nm;
                    split(col(rs.get(i), h, "contacts"), r.cts);
                    p.rl.add(r);
                }
            }
        }

        String dtTxt = pick(files, DTMF);
        if (dtTxt != null) {
            List<String[]> rs = rows(dtTxt);
            if (!rs.isEmpty()) {
                Map<String, Integer> h = head(rs.get(0));
                for (int i = 1; i < rs.size(); i++) {
                    String nm = col(rs.get(i), h, "name");
                    if (nm.isEmpty()) continue;
                    ChannelPack.Dt d = new ChannelPack.Dt();
                    d.name = nm;
                    d.code = col(rs.get(i), h, "code");
                    p.dt.add(d);
                }
            }
        }

        p.rawAprs = pick(files, APRS);      // 原样留着兜底
        // 2.20.94：顺便把台站解成行 —— 用户要的是「APRS 有自己的编写入口」，
        // 解不出来就还是原样带回去，不会把人家的表弄丢。
        if (p.rawAprs != null && !p.rawAprs.trim().isEmpty()) {
            List<String[]> rs = rows(p.rawAprs);
            if (rs.size() > 1) {
                List<String[]> out = new java.util.ArrayList<>();
                for (int i = 1; i < rs.size(); i++) {
                    String[] r = rs.get(i);
                    boolean blank = true;
                    for (String v : r) if (v != null && !v.trim().isEmpty()) { blank = false; break; }
                    if (!blank) out.add(r);
                }
                if (!out.isEmpty()) p.aprsRows = out;
            }
        }
        return p;
    }

    // ---------------------------------------------------------------- 写

    /** 2.20.95：单独解析一张 aprs.csv（APRS 页的「读电脑包」只取这一张，不碰别的表）。 */
    public static List<String[]> parseAprs(String csv) {
        List<String[]> out = new ArrayList<>();
        if (csv == null || csv.trim().isEmpty()) return out;
        List<String[]> rs = rows(csv);
        for (int i = 1; i < rs.size(); i++) {
            String[] r = rs.get(i);
            boolean blank = true;
            for (String v : r) if (v != null && !v.trim().isEmpty()) { blank = false; break; }
            if (!blank) out.add(r);
        }
        return out;
    }

    /** 一份 Pack → 六张表（键是文件名，值是整张 csv）。 */
    public static Map<String, String> write(ChannelPack.Pack p) {
        Map<String, String> out = new LinkedHashMap<>();

        StringBuilder b = new StringBuilder();
        line(b, CH_HEAD);
        int no = 0;
        for (ChannelPack.Ch c : p.ch) {
            no++;
            String[] r = new String[CH_HEAD.length];
            for (int i = 0; i < r.length; i++) r[i] = "";
            // 先把原行里认不出的列填回去（按表头名字对）
            if (c.raw != null) {
                // raw 没有表头信息，只能按下标对；原表就是按 CH_HEAD 的顺序导的
                for (int i = 0; i < c.raw.length && i < r.length; i++) r[i] = c.raw[i];
            }
            set(r, "Number", String.valueOf(no));
            set(r, "Name", c.name);
            set(r, "Mode", modeWord(c));
            set(r, "RX Frequency (MHz)", mhz(c.rxHz));
            set(r, "TX Frequency (MHz)", mhz(c.txHz == 0 ? c.rxHz : c.txHz));
            set(r, "Power", powerWord(c.power));
            set(r, "Timeout (s)", String.valueOf(c.tot));
            set(r, "Bandwidth (kHz)", c.wide ? "25" : "12.5");
            set(r, "RX Tone", c.rxTone == null ? "" : c.rxTone);
            set(r, "TX Tone", c.txTone == null ? "" : c.txTone);
            set(r, "Squelch", String.valueOf(c.squelch));
            set(r, "Color Code", String.valueOf(c.colour == 0 ? 1 : c.colour));
            set(r, "Timeslot", String.valueOf(c.slot <= 0 ? 1 : c.slot));
            set(r, "TX Contact", c.contact == null ? "" : c.contact);
            set(r, "RX Group List", c.rxList == null ? "" : c.rxList);
            set(r, "DMR ID", c.dmrId == 0 ? "" : String.valueOf(c.dmrId));
            set(r, "RX Only", yn(c.rxOnly));
            set(r, "All Skip", yn(c.allSkip));
            set(r, "Zone Skip", yn(c.zoneSkip));
            set(r, "VOX", yn(c.vox));
            line(b, r);
        }
        out.put(CHANNELS, b.toString());

        b = new StringBuilder();
        line(b, CT_HEAD);
        no = 0;
        for (ChannelPack.Ct c : p.ct) {
            no++;
            line(b, new String[]{String.valueOf(no), c.name, String.valueOf(c.id),
                    c.type == 1 ? "Private" : c.type == 2 ? "All" : "Group",
                    c.ts2 ? "2" : ""});
        }
        out.put(CONTACTS, b.toString());

        b = new StringBuilder();
        line(b, ZN_HEAD);
        for (ChannelPack.Zn z : p.zn) line(b, new String[]{z.name, join(z.chans)});
        out.put(ZONES, b.toString());

        b = new StringBuilder();
        line(b, RL_HEAD);
        no = 0;
        for (ChannelPack.Rl r : p.rl) {
            no++;
            line(b, new String[]{String.valueOf(no), r.name, join(r.cts)});
        }
        out.put(RX_LISTS, b.toString());

        b = new StringBuilder();
        line(b, DT_HEAD);
        no = 0;
        for (ChannelPack.Dt d : p.dt) {
            no++;
            line(b, new String[]{String.valueOf(no), d.name, d.code});
        }
        out.put(DTMF, b.toString());

        String ap = null;
        if (p.aprsRows != null && !p.aprsRows.isEmpty()) {
            StringBuilder ab = new StringBuilder();
            line(ab, APRS_HEAD);
            int k = 0;
            for (String[] r : p.aprsRows) {
                k++;
                String[] row = new String[APRS_HEAD.length];
                for (int i = 0; i < row.length; i++) row[i] = i < r.length && r[i] != null ? r[i] : "";
                row[0] = String.valueOf(k);      // 号总是从 1 排，跟电脑那张一样
                line(ab, row);
            }
            ap = ab.toString();
        }
        if (ap == null) ap = p.rawAprs;
        if (ap == null || ap.trim().isEmpty()) {
            StringBuilder ab = new StringBuilder();
            line(ab, APRS_HEAD);
            ap = ab.toString();
        }
        out.put(APRS, ap);
        return out;
    }

    // ---------------------------------------------------------------- 小工具

    static String pick(Map<String, String> files, String name) {
        return files == null ? null : files.get(name);
    }

    static boolean known(String h) {
        for (String k : CH_HEAD) if (k.toLowerCase(Locale.ROOT).equals(h)) return true;
        return false;
    }

    static void set(String[] r, String head, String v) {
        for (int i = 0; i < CH_HEAD.length; i++) {
            if (!CH_HEAD[i].equalsIgnoreCase(head)) continue;
            r[i] = v == null ? "" : v;
            return;
        }
    }

    static String modeWord(ChannelPack.Ch c) {
        if (c.modeWord != null && !c.modeWord.isEmpty()) return c.modeWord;
        if (c.digital) return "DMR";
        return "FM";
    }

    static String powerWord(int p) {
        return p >= 2 ? "Max" : p == 1 ? "Default" : "Low";
    }

    static int power(String s) {
        String w = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        if (w.isEmpty()) return 1;
        if (w.startsWith("max") || w.startsWith("hig") || w.equals("+")) return 2;
        if (w.startsWith("low") || w.equals("-") || w.startsWith("min")) return 0;
        return num(w, 1);
    }

    static String yn(boolean b) { return b ? "Yes" : "No"; }

    static boolean yes(String s) {
        String w = s == null ? "" : s.trim();
        return "Yes".equalsIgnoreCase(w) || "1".equals(w) || "True".equalsIgnoreCase(w);
    }

    static int num(String s, int def) {
        try {
            String t = s == null ? "" : s.trim();
            if (t.isEmpty()) return def;
            return (int) Math.round(Double.parseDouble(t));
        } catch (Throwable t) {
            return def;
        }
    }

    /** "144.640" → 144640000 */
    static int hz(String s) {
        try {
            String t = s == null ? "" : s.trim().replace(" ", "");
            if (t.isEmpty()) return 0;
            double m = Double.parseDouble(t);
            return (int) Math.round(m * 1000000d);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 144640000 → "144.640"（至少三位小数，多了才去掉） */
    static String mhz(int hz) {
        if (hz <= 0) return "";
        String s = String.format(Locale.US, "%.4f", hz / 1000000d);
        while (s.endsWith("0") && s.length() - s.indexOf('.') > 4) s = s.substring(0, s.length() - 1);
        return s;
    }

    static void split(String s, List<String> to) {
        if (s == null) return;
        for (String q : s.split("\\|")) {
            String t = q.trim();
            if (!t.isEmpty()) to.add(t);
        }
    }

    static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) {
            if (b.length() > 0) b.append('|');
            b.append(s);
        }
        return b.toString();
    }

    // ---- csv：逗号分隔、双引号包起来、里面 "" 是一个引号

    static List<String[]> rows(String text) {
        List<String[]> out = new ArrayList<>();
        if (text == null) return out;
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        List<String> cur = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (q) {
                if (c == '"') {
                    if (i + 1 < t.length() && t.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else q = false;
                } else f.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { cur.add(f.toString()); f.setLength(0); }
            else if (c == '\n') {
                cur.add(f.toString());
                f.setLength(0);
                if (!allEmpty(cur)) out.add(cur.toArray(new String[0]));
                cur.clear();
            } else f.append(c);
        }
        if (f.length() > 0 || !cur.isEmpty()) {
            cur.add(f.toString());
            if (!allEmpty(cur)) out.add(cur.toArray(new String[0]));
        }
        return out;
    }

    static boolean allEmpty(List<String> l) {
        for (String s : l) if (!s.trim().isEmpty()) return false;
        return true;
    }

    static Map<String, Integer> head(String[] r) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < r.length; i++) {
            String k = r[i].trim().toLowerCase(Locale.ROOT);
            if (k.startsWith("\uFEFF")) k = k.substring(1);
            m.put(k, i);
        }
        return m;
    }

    static String col(String[] r, Map<String, Integer> h, String name) {
        Integer i = h.get(name);
        if (i == null || i >= r.length) return "";
        return r[i] == null ? "" : r[i].trim();
    }

    static void line(StringBuilder b, String[] r) {
        for (int i = 0; i < r.length; i++) {
            if (i > 0) b.append(',');
            String v = r[i] == null ? "" : r[i];
            if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0) {
                b.append('"').append(v.replace("\"", "\"\"")).append('"');
            } else b.append(v);
        }
        b.append('\n');
    }
}
