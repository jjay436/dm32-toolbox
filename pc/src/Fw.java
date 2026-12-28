/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.Radio;
import com.dm32.toolbox.Remote;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

class Fw {
    /** 七家的 id，顺序就是界面上的顺序。名字一律走 label() 现翻，别在类加载时定死（那时语言还是中文）。 */
    static final String[] ORDER = new String[]{"hk6b", "radiofoundry", "opendmr", "zh", "nxdn", "wavex", "mayhem"};

    static String label(String id) {
        switch (id == null ? "" : id) {
            case "hk6b": return "HK6B";
            case "radiofoundry": return I18n.t("s0082","RadioFoundry（官方安装页）");
            case "opendmr": return I18n.t("s0083","OpenDMR（整包发行版）");
            case "zh": return I18n.t("s0084","DM32 中文优化版（BI1BIF）");
            case "nxdn": return "NXDN-P25-DM32";
            case "wavex": return "WaveX";
            case "mayhem": return I18n.t("s1100","DM32Mayhem（SarahRose）");
        }
        return id == null || id.isEmpty() ? I18n.t("s0085","其它") : id;
    }
    static Remote.Manifest man;
    static boolean loading;
    static String err;
    static String picked;

    Fw() {
    }

    static String groupOf(Remote.Item item) {
        switch (item.family) {
            case "hk6b": {
                return "hk6b";
            }
            case "radiofoundry": {
                return "radiofoundry";
            }
            case "opendmr":
            case "opendmr-lang": {
                // 字库 / 语言包仓库也挂在 OpenDMR 这一组里，免得单独多出一个"其它"组
                return "opendmr";
            }
            case "zh": {
                return "zh";
            }
            case "nxdn": {
                return "nxdn";
            }
            case "wavex": {
                return "wavex";
            }
            case "mayhem": {
                return "mayhem";
            }
        }
        return item.family == null || item.family.isEmpty() ? "other" : item.family;
    }

    static List<String> groups() {
        ArrayList<String> arrayList = new ArrayList<String>();
        if (man == null) {
            return arrayList;
        }
        block0: for (String string : ORDER) {
            for (Remote.Item item : Fw.man.items) {
                if (!Fw.groupOf(item).equals(string)) continue;
                arrayList.add(string);
                continue block0;
            }
        }
        return arrayList;
    }

    static List<Remote.Item> of(String string) {
        ArrayList<Remote.Item> arrayList = new ArrayList<Remote.Item>();
        if (man == null) {
            return arrayList;
        }
        for (Remote.Item item3 : Fw.man.items) {
            if (!Fw.groupOf(item3).equals(string)) continue;
            arrayList.add(item3);
        }
        arrayList.sort((item, item2) -> {
            int n = String.valueOf(item2.date).compareTo(String.valueOf(item.date));
            return n != 0 ? n : String.valueOf(item2.version).compareTo(String.valueOf(item.version));
        });
        return arrayList;
    }

    static String catalog() throws IOException {
        int n;
        InputStream inputStream = Fw.class.getClassLoader().getResourceAsStream("assets/firmware/catalog.json");
        if (inputStream == null) {
            throw new IOException(I18n.t("s0086","jar 里没有 assets/firmware/catalog.json"));
        }
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] byArray = new byte[8192];
        while ((n = inputStream.read(byArray)) > 0) {
            byteArrayOutputStream.write(byArray, 0, n);
        }
        inputStream.close();
        return byteArrayOutputStream.toString("UTF-8");
    }

    static void load() {
        if (man != null || loading) {
            return;
        }
        loading = true;
        try {
            man = Remote.parse(Fw.catalog());
            Ser.log(I18n.t("s0547","固件清单：内置 catalog.json · ") + Fw.man.items.size() + I18n.t("s0491"," 条 · 更新于 ") + Fw.man.updated);
        }
        catch (Throwable throwable) {
            err = String.valueOf(throwable.getMessage());
            Ser.log(I18n.t("s0087","✘ 读固件清单失败：") + err);
        }
        finally {
            loading = false;
        }
    }

    static void refresh() {
        if (loading) {
            return;
        }
        Fw.load();
        if (man == null) {
            return;
        }
        loading = true;
        Ser.log(I18n.t("s0088","联网查各家最新版本号（七家，慢的话一分多钟）…"));
        new Thread(() -> {
            try {
                Remote.Manifest manifest = Remote.parse(Fw.catalog());
                long l = System.currentTimeMillis();
                int n3 = Remote.resolve(manifest, (n, n2, string) -> {
                    if (string != null && !string.isEmpty()) {
                        Ser.log("  " + string);
                    }
                });
                man = manifest;
                Ser.log(I18n.t("s0548","✔ 联网清单：共 ") + manifest.items.size() + I18n.t("s0549"," 条，在线取到 ") + n3 + I18n.t("s0550"," 家（") + (System.currentTimeMillis() - l) / 1000L + I18n.t("s0551"," 秒）"));
            }
            catch (Throwable throwable) {
                Ser.log(I18n.t("s0089","✘ 联网刷新失败：") + throwable.getMessage() + I18n.t("s0090","（继续用内置清单）"));
            }
            finally {
                loading = false;
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-fwrefresh").start();
    }

    static File dir() {
        File file = new File(System.getProperty("user.home"), "Desktop/DM32-PC/firmware");
        if (!file.exists()) {
            file.mkdirs();
        }
        return file;
    }

    static void get(Remote.Item item, boolean bl) {
        if (Radio.busy) {
            return;
        }
        if (item.url == null || item.url.isEmpty()) {
            Ui.alert(I18n.t("s0091","这一家没有直链（官方只给网页），先在网页上生成镜像。"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0552","下载 ") + item.name;
        Ui.paintState();
        new Thread(() -> {
            try {
                Object object;
                Ser.log(I18n.t("s0552","下载 ") + item.name + " " + item.version + "：" + item.url);
                byte[] byArray = Remote.fetch(item.url, (n, n2, string) -> {
                    Radio.stage = string + " " + (n2 > 0 ? n * 100 / n2 + "%" : n / 1024 + " KB");
                    Ui.paintState();
                });
                if (item.bytes > 0L && (long)byArray.length != item.bytes) {
                    throw new FlashError(I18n.t("s0092","大小不对：") + byArray.length + I18n.t("s0553"," 字节，清单写的是 ") + item.bytes);
                }
                String string2 = Remote.sha256(byArray);
                if (item.sha256 != null && !item.sha256.isEmpty() && !string2.equalsIgnoreCase(item.sha256)) {
                    throw new FlashError(I18n.t("s0554","SHA-256 不对，字节丢了。拿到 ") + string2 + I18n.t("s0555","，清单写 ") + item.sha256);
                }
                Ser.log(I18n.t("s0093","✔ 校验通过：") + byArray.length + I18n.t("s0556"," 字节 · SHA-256 ") + string2.substring(0, 16) + "…");
                byte[] byArray2 = byArray;
                if ("zip".equals(item.kind)) {
                    Object object2 = object = item.member == null ? "" : item.member;
                    if (((String)object).isEmpty()) {
                        object = "opendmr_BFUV32.bin";
                    }
                    byArray2 = Remote.unzipImage(byArray, (String)object, (n, n2, string) -> {});
                    Ser.log(I18n.t("s0557","解包出 ") + (String)object + "：" + byArray2.length + I18n.t("s0490"," 字节"));
                    if (Remote.zipData != null && Remote.zipData.length > 0) {
                        File df = dataSibling(new File(Fw.dir(), item.fileName()));
                        Files.write(df.toPath(), Remote.zipData, new OpenOption[0]);
                        Ser.log("包里还带着固件数据镜像 " + Remote.zipDataName + "（" + Remote.zipData.length
                                + " 字节），已存成 " + df.getName() + "，刷的时候会一起写进数据区");
                    }
                }
                File fOut = new File(Fw.dir(), item.fileName());
                object = fOut;
                Files.write(fOut.toPath(), byArray2, new OpenOption[0]);
                Ser.log(I18n.t("s0094","✔ 存好了：") + fOut.getAbsolutePath() + "（" + byArray2.length + I18n.t("s0531"," 字节）"));
                if (bl) {
                    SwingUtilities.invokeLater(() -> Fw.flashPicked(fOut));
                }
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0095","✘ 下载失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-fw").start();
    }

    /** 数据镜像的落盘名：程序镜像名去掉 .bin 加 -data.bin。 */
    static File dataSibling(File prog) {
        String n = prog.getName();
        if (n.toLowerCase().endsWith(".bin")) n = n.substring(0, n.length() - 4);
        return new File(prog.getParentFile(), n + "-data.bin");
    }

    static boolean isDataImage(byte[] b) {
        if (b == null || b.length < 0x40) return false;
        return b[0]=='O' && b[1]=='D' && b[2]=='M' && b[3]=='R' && b[4]=='D' && b[5]=='A' && b[6]=='T' && b[7]=='1';
    }

    /** 数据镜像头里的 build 号（offset 8，小端 u32）。 */
    static long dataBuild(byte[] b) {
        if (!isDataImage(b)) return -1;
        return (b[8] & 0xFFL) | ((b[9] & 0xFFL) << 8) | ((b[10] & 0xFFL) << 16) | ((b[11] & 0xFFL) << 24);
    }

    /** 程序镜像里能不能搜到这 4 个字节——同一个 build 才会命中，用来判断两份是不是一套。 */
    static boolean contains4(byte[] prog, byte[] d) {
        byte a = d[8], b = d[9], c = d[10], e = d[11];
        for (int i = 0; i + 4 <= prog.length; i++) {
            if (prog[i] == a && prog[i + 1] == b && prog[i + 2] == c && prog[i + 3] == e) return true;
        }
        return false;
    }

    /**
     * 给这份程序镜像找配套的数据镜像（跟手机版同一套判定）：
     * 1) 同目录的 <名>-data.bin / <名>_data.bin；2) 同目录任何 ODMRDAT1 头且 build 在程序镜像里找得到的 .bin。
     * 找到返回那个文件，找不到返回 null（说明只能写程序区）。
     */
    static File dataFor(File prog) {
        if (prog == null || !prog.isFile()) return null;
        byte[] pb;
        try { pb = Files.readAllBytes(prog.toPath()); } catch (Throwable t) { return null; }
        File dir = prog.getParentFile();
        String n = prog.getName();
        if (n.toLowerCase().endsWith(".bin")) n = n.substring(0, n.length() - 4);
        File[] first = new File[]{new File(dir, n + "-data.bin"), new File(dir, n + "_data.bin")};
        for (File f : first) {
            if (!f.isFile()) continue;
            try {
                byte[] d = Files.readAllBytes(f.toPath());
                if (!isDataImage(d)) continue;
                if (d.length > 0x80000) continue;
                if (contains4(pb, d)) return f;
                Ser.log("✘ " + f.getName() + " 的头写着 build " + dataBuild(d)
                        + "，和这份程序镜像不是一套（可能是上一次的旧数据），不自动配对");
            } catch (Throwable ignored) {}
        }
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) {
            String low = f.getName().toLowerCase();
            if (!low.endsWith(".bin")) continue;
            if (f.getAbsolutePath().equals(prog.getAbsolutePath())) continue;
            if (low.contains("_data") || low.contains("-data")) continue;   // 上面已经试过
            try {
                byte[] d = Files.readAllBytes(f.toPath());
                if (!isDataImage(d) || d.length > 0x80000) continue;
                if (contains4(pb, d)) return f;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static /* synthetic */ void flashPicked(File file) {
        Radio.busy = false;
        Radio.stage = "";
        Ui.paintState();
        FlashJob.run(file);
    }

    static {
        err = "";
        picked = "";
    }
}

