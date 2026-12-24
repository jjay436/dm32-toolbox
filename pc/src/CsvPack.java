import com.dm32.toolbox.ChannelPack;
import com.dm32.toolbox.CodeplugCsv;
import com.dm32.toolbox.Cps;
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.OpenFw;
import com.dm32.toolbox.Radio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 码表 CSV 包：网页写频工具那一套 6 张 csv 的 zip，PC 侧的导入导出。
 *
 * <pre>
 * channels.csv        信道（35 列）
 * contacts.csv        联系人
 * zones.csv           区域
 * rx-group-lists.csv  接收组
 * dtmf-contacts.csv   DTMF
 * aprs.csv            APRS 台站
 * </pre>
 *
 * 导出一份 = 把 Radio 里现在读到的码表翻成 {@link ChannelPack.Pack} 再写 6 张表；
 * 导入一份 = 6 张表翻回 Pack 暂存，然后把信道逐条对到 Radio.channels 上（多出来的按新增），
 * 标 dirty 之后走原来那条「写回电台」。联系人 / 区域 / 接收组 / DTMF 这一版只解析出来报告条数，
 * 不一起写（写进去要先补齐这些表的位图与地址，留给下一版）。
 */
public final class CsvPack {

    /** 刚从 zip 读进来、还没写到电台的那一份。 */
    public static ChannelPack.Pack pend = null;
    public static String pendName = "";
    public static List<String> pendNotes = new ArrayList<String>();
    /** 最近一次动作的结果说明，界面直接显示。 */
    public static String note = "";

    // ------------------------------------------------------------------ 导出

    /** Radio 里的码表 → 一份 Pack（导出用）。 */
    public static ChannelPack.Pack fromRadio() {
        ChannelPack.Pack p = new ChannelPack.Pack();
        p.kind = Radio.kind == OpenFw.KIND_RF ? 3 : 1;
        p.fw = Radio.family.isEmpty() ? "DM-32UV" : Radio.family;
        p.at = System.currentTimeMillis();
        for (OpenFw.Ch c : Radio.channels) {
            ChannelPack.Ch x = new ChannelPack.Ch();
            x.name = c.name;
            x.rxHz = c.rxHz;
            x.txHz = c.txHz;
            x.modeWord = c.modeName();
            x.digital = OpenFw.digital(c.kind, c.mode);
            x.sub = (!x.digital && !"FM".equals(x.modeWord)) ? x.modeWord : "";
            x.colour = c.colour;
            x.slot = c.slot;
            x.power = c.power;
            x.squelch = c.squelch;
            x.tot = c.tot;
            x.wide = c.wide;
            x.rxOnly = c.rxOnly;
            x.allSkip = c.allSkip;
            x.zoneSkip = c.zoneSkip;
            x.vox = c.vox;
            x.rxTone = c.rxTone;
            x.txTone = c.txTone;
            x.dmrId = c.dmrId;
            x.contact = contactName(c.contact);
            x.rxList = rxListName(c.rxList);
            p.ch.add(x);
        }
        for (Cps.Contact ct : Radio.contacts) {
            ChannelPack.Ct x = new ChannelPack.Ct();
            x.name = ct.name;
            x.id = ct.id;
            x.type = ct.type;
            x.ts2 = ct.ts == 2;
            p.ct.add(x);
        }
        for (Cps.Zone z : Radio.zones) {
            ChannelPack.Zn x = new ChannelPack.Zn();
            x.name = z.name;
            for (int n : z.channels) {
                String nm = chanName(n);
                if (nm != null) x.chans.add(nm);
            }
            p.zn.add(x);
        }
        for (Cps.RxList rl : Radio.rxLists) {
            ChannelPack.Rl x = new ChannelPack.Rl();
            x.name = rl.name;
            for (int n : rl.contacts) {
                String nm = contactName(n);
                if (!nm.isEmpty()) x.cts.add(nm);
            }
            p.rl.add(x);
        }
        for (Cps.Dtmf d : Radio.dtmf) {
            ChannelPack.Dt x = new ChannelPack.Dt();
            x.name = d.name;
            x.code = d.code;
            p.dt.add(x);
        }
        if (!Radio.aprs.isEmpty()) p.aprsRows = Radio.aprs;
        return p;
    }

    static String contactName(int n) {
        if (n <= 0) return "";
        for (Cps.Contact ct : Radio.contacts) if (ct.index + 1 == n) return ct.name;
        return "";
    }

    static String rxListName(int n) {
        if (n <= 0) return "";
        for (Cps.RxList rl : Radio.rxLists) if (rl.index + 1 == n) return rl.name;
        return "";
    }

    static String chanName(int n) {
        for (OpenFw.Ch c : Radio.channels) if (c.number == n) return c.name;
        return null;
    }

    /** 选个地方存 zip，6 张表一起写进去。 */
    public static void exportZip() {
        if (Radio.channels.isEmpty()) {
            Ui.alert(I18n.t("s1331","还没有码表可导：先在「码表」页读一遍电台。"));
            return;
        }
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
        fc.setDialogTitle(I18n.t("s1332","导出 CSV 包（6 张表）"));
        fc.setSelectedFile(new File("dm32-codeplug.zip"));
        if (fc.showSaveDialog(App.INST) != javax.swing.JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".zip")) f = new File(f.getParentFile(), f.getName() + ".zip");
        try {
            Map<String, String> files = CodeplugCsv.write(fromRadio());
            ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f));
            try {
                for (Map.Entry<String, String> e : files.entrySet()) {
                    z.putNextEntry(new ZipEntry(e.getKey()));
                    z.write(e.getValue().getBytes("UTF-8"));
                    z.closeEntry();
                }
            } finally {
                z.close();
            }
            note = I18n.t("s1333","已导出 ") + files.size() + I18n.t("s1334"," 张表 → ") + f.getAbsolutePath();
            Ser.log("✔ " + note);
        } catch (Throwable t) {
            note = I18n.t("s1335","导出失败：") + t.getMessage();
            Ui.alert(note);
        }
        Ui.refresh();
    }

    // ------------------------------------------------------------------ 导入

    /** 选一个 zip 读进来暂存（不碰电台）。 */
    public static void importZip() {
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
        fc.setDialogTitle(I18n.t("s1336","导入 CSV 包（zip，6 张表）"));
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("zip / csv", "zip"));
        if (fc.showOpenDialog(App.INST) != javax.swing.JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            FileInputStream in = new FileInputStream(f);
            Map<String, String> files;
            try {
                files = CodeplugCsv.readZip(in);
            } finally {
                in.close();
            }
            List<String> notes = new ArrayList<String>();
            ChannelPack.Pack p = CodeplugCsv.parse(files, notes);
            pend = p;
            pendName = f.getName();
            pendNotes = notes;
            note = I18n.t("s1337","已读进 ") + pendName + "：" + p.ch.size() + I18n.t("s1338"," 条信道、")
                    + p.ct.size() + I18n.t("s1339"," 个联系人、") + p.zn.size() + I18n.t("s1340"," 个区域、")
                    + p.rl.size() + I18n.t("s1341"," 个接收组、") + p.dt.size() + I18n.t("s1342"," 条 DTMF、")
                    + (p.aprsRows == null ? 0 : p.aprsRows.size()) + I18n.t("s1343"," 个 APRS 台站。");
            Ser.log("✔ " + note);
        } catch (Throwable t) {
            note = I18n.t("s1344","读不进这个包：") + t.getMessage();
            Ui.alert(note);
        }
        Ui.refresh();
    }

    /**
     * 把暂存包里的信道逐条对到 Radio.channels 上：第 i 条对第 i 条，多出来的按空号新增。
     * 走 OpenFw.applyFull 把字段编进 56 字节记录，再标 dirty —— 真写还是「写回电台」那条路。
     */
    public static void applyPending() {
        if (pend == null) {
            Ui.alert(I18n.t("s1345","先导入一个 zip。"));
            return;
        }
        if (Radio.channels.isEmpty()) {
            Ui.alert(I18n.t("s1346","先读一遍码表：要对齐的是电台里现有的信道序号。"));
            return;
        }
        List<OpenFw.Ch> list = Radio.channels;
        List<Integer> used = new ArrayList<Integer>();
        for (OpenFw.Ch c : list) used.add(c.number);
        int same = 0, extra = 0, bad = 0;
        StringBuilder err = new StringBuilder();
        for (int i = 0; i < pend.ch.size(); i++) {
            ChannelPack.Ch s = pend.ch.get(i);
            OpenFw.Ch t;
            if (i < list.size()) {
                t = list.get(i);
                same++;
            } else {
                int no = 1;
                while (no <= 1024 && used.contains(no)) no++;
                if (no > 1024) break;
                used.add(no);
                t = newOpen(no);
                list.add(t);
                extra++;
            }
            String e = OpenFw.applyFull(t, s.name == null ? "" : s.name,
                    mhzText(t.rxHz, s.rxHz), mhzText(t.txHz, s.txHz), modeIndex(s),
                    String.valueOf(s.colour), s.slot <= 0 ? 1 : s.slot, s.wide,
                    s.rxTone, s.txTone, s.power, s.squelch, s.tot, s.rxOnly,
                    s.allSkip, s.zoneSkip, s.vox, contactIndex(s.contact), rxListIndex(s.rxList),
                    t.aprs < 0 ? 0 : t.aprs, 0, 0);
            if (e != null) {
                bad++;
                if (err.length() < 120) err.append(' ').append(i + 1).append(':').append(e);
                continue;
            }
            t.dirty = true;
        }
        note = I18n.t("s1347","对上了 ") + same + I18n.t("s1348"," 条、新增 ") + extra
                + I18n.t("s1349"," 条，都标成待写。点右上「写回电台」才真动电台，只写这些改过的。")
                + (bad > 0 ? I18n.t("s1365"," 另有 ") + bad + I18n.t("s1366"," 条填不进去（频率或色码不合法）") + err : "");
        Ser.log("✔ " + note);
        Ui.refresh();
    }

    /** CSV 里的 Hz → applyFull 要的 "439.45000" 字样。 */
    static String mhzText(int fallbackHz, int hz) {
        int v = hz > 0 ? hz : fallbackHz;
        return String.format(java.util.Locale.ROOT, "%.5f", v / 1e6);
    }

    static OpenFw.Ch newOpen(int number) {
        OpenFw.Ch t = new OpenFw.Ch();
        t.kind = Radio.kind;
        t.number = number;
        t.addr = Radio.base + OpenFw.channelAddr(number);
        t.raw = new byte[OpenFw.CH_SIZE];
        java.util.Arrays.fill(t.raw, (byte) -1);
        t.name = "";
        t.slot = 1;
        t.added = true;
        t.recode = false;
        return t;
    }

    static int modeIndex(ChannelPack.Ch s) {
        String[] m = OpenFw.modes(Radio.kind);
        String w = s.modeWord == null ? "" : s.modeWord.trim();
        for (int i = 0; i < m.length; i++) if (m[i].equalsIgnoreCase(w)) return i;
        if (s.digital) {
            for (int i = 0; i < m.length; i++) if ("DMR".equals(m[i])) return i;
            return Math.min(1, m.length - 1);
        }
        return 0;
    }

    static int contactIndex(String name) {
        if (name == null || name.isEmpty()) return 0;
        for (Cps.Contact ct : Radio.contacts) if (ct.name.equals(name)) return ct.index + 1;
        return 0;
    }

    static int rxListIndex(String name) {
        if (name == null || name.isEmpty()) return 0;
        for (Cps.RxList rl : Radio.rxLists) if (rl.name.equals(name)) return rl.index + 1;
        return 0;
    }

    /** 包里除了信道还带了什么：给界面写一行说明。 */
    public static String pendSummary() {
        if (pend == null) return I18n.t("s1350","还没导入。");
        Map<String, Integer> k = new LinkedHashMap<String, Integer>();
        k.put(I18n.t("s1351","信道"), pend.ch.size());
        k.put(I18n.t("s1352","联系人"), pend.ct.size());
        k.put(I18n.t("s1353","区域"), pend.zn.size());
        k.put(I18n.t("s1354","接收组"), pend.rl.size());
        k.put("DTMF", pend.dt.size());
        k.put("APRS", pend.aprsRows == null ? 0 : pend.aprsRows.size());
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : k.entrySet()) {
            if (b.length() > 0) b.append("  ·  ");
            b.append(e.getKey()).append(' ').append(e.getValue());
        }
        return b.toString();
    }
}
