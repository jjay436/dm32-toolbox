/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.DebugLink;
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.Radio;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import javax.swing.SwingUtilities;

class Back {
    Back() {
    }

    static File dir() {
        File file = new File(System.getProperty("user.home"), "Desktop/DM32-PC/backup");
        if (!file.exists() && !file.mkdirs()) {
            return new File(System.getProperty("user.home"));
        }
        return file;
    }

    static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
    }

    static void save(String string, int n, int n2, int n3) {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0558","备份 ") + string;
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                Link link = new Link(Ser.port);
                DebugLink debugLink = new DebugLink(link, 5000);
                Ser.log(I18n.t("s0558","备份 ") + string + I18n.t("s0559","：区 ") + n + " 0x" + Integer.toHexString(n2) + I18n.t("s0560"," 起 ") + n3 + I18n.t("s0490"," 字节"));
                byte[] byArray = debugLink.cpsReadBig(n, n2, n3, 3);
                if (byArray == null || byArray.length < n3) {
                    throw new FlashError(I18n.t("s0561","只读到 ") + (byArray == null ? 0 : byArray.length) + "/" + n3 + I18n.t("s0562"," 字节，这次不存"));
                }
                File file = new File(Back.dir(), "DM32_" + string + "_" + Back.stamp() + ".bin");
                Files.write(file.toPath(), byArray, new OpenOption[0]);
                Ser.log(I18n.t("s0003","✔ 备份好了：") + file.getAbsolutePath() + "（" + byArray.length + I18n.t("s0531"," 字节）"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0004","✘ 备份失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-backup").start();
    }

    static void restore(File file, int n) {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0535","写回 ") + file.getName();
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                byte[] byArray = Files.readAllBytes(file.toPath());
                if (byArray.length == 0) {
                    throw new FlashError(I18n.t("s0005","文件是空的"));
                }
                if ((n & 0xFFF) != 0) {
                    throw new FlashError(I18n.t("s0006","起始地址必须 4 KB 对齐"));
                }
                if (byArray.length % 4096 != 0) {
                    throw new FlashError(I18n.t("s0563","文件 ") + byArray.length + I18n.t("s0564"," 字节不是 4 KB 整数倍，不敢写"));
                }
                Link link = new Link(Ser.port);
                DebugLink debugLink = new DebugLink(link, 5000);
                int n2 = byArray.length / 4096;
                for (int i = 0; i < n2; ++i) {
                    byte[] byArray2 = new byte[4096];
                    System.arraycopy(byArray, i * 4096, byArray2, 0, 4096);
                    int n3 = n + i * 4096;
                    if (!debugLink.writeSector(n3, byArray2)) {
                        throw new FlashError(I18n.t("s0007","电台拒写扇区 0x") + Integer.toHexString(n3) + "（" + debugLink.lastStep + "）");
                    }
                    Radio.pct = (i + 1) * 100 / n2;
                    Radio.stage = I18n.t("s0535","写回 ") + (i + 1) + "/" + n2 + I18n.t("s0565"," 块");
                    Ui.paintState();
                }
                Ser.log(I18n.t("s0008","✔ 写回完成：") + n2 + I18n.t("s0566"," 块 · 从 0x") + Integer.toHexString(n) + I18n.t("s0567"," 起"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0009","✘ 写回失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-restore").start();
    }
    // ================= 0.28：整机备份（zip）+ 我的备份列表 =================

    /** backup 目录里的备份，按时间从新到旧。 */
    static File[] list() {
        File[] fs = Back.dir().listFiles((d, n) -> {
            String s = n.toLowerCase();
            return s.endsWith(".bin") || s.endsWith(".zip");
        });
        if (fs == null) {
            return new File[0];
        }
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return fs;
    }

    static String sizeText(File f) {
        long b = f.length();
        if (b >= 1048576L) {
            return String.format("%.1f MB", b / 1048576.0);
        }
        return Math.max(1, b / 1024) + " KB";
    }

    static String timeText(File f) {
        return new SimpleDateFormat("MM-dd HH:mm").format(new Date(f.lastModified()));
    }

    /** 按文件名判落点：整机 → 0x0、程序区 → 0xC000、custom data → 0x20000、其余当码表 0x0。 */
    static int addrOf(File f) {
        String n = f.getName();
        if (n.contains("程序区")) {
            return 0xC000;
        }
        if (n.contains("customdata")) {
            return 0x20000;
        }
        return 0;
    }

    static String placeText(File f) {
        if (f.getName().toLowerCase().endsWith(".zip")) {
            return I18n.t("s2324", "0x00000 · 整片 1 MB（解 zip）");
        }
        int a = Back.addrOf(f);
        String tag = a == 0xC000 ? I18n.t("s2304", "程序区")
                : a == 0x20000 ? "custom data" : I18n.t("s2306", "码表");
        return "0x" + Integer.toHexString(a).toUpperCase() + " · " + tag;
    }

    /** 整机：整片 1 MB 读出来，装成一个 zip（里面一个 .bin + 一份 meta.txt）。 */
    static void saveWhole() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002", "先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.pct = 0;
        Radio.stage = I18n.t("s2325", "备份整机 1 MB");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                Link link = new Link(Ser.port);
                DebugLink dl = new DebugLink(link, 5000);
                byte[] whole = new byte[0x100000];
                for (int off = 0; off < 0x100000; off += 0x10000) {
                    byte[] part = dl.cpsReadBig(1, off, 0x10000, 3);
                    if (part == null || part.length < 0x10000) {
                        throw new FlashError(I18n.t("s2326", "0x") + Integer.toHexString(off)
                                + I18n.t("s2327", " 这一段没读全，这次不存"));
                    }
                    System.arraycopy(part, 0, whole, off, 0x10000);
                    Radio.pct = (off + 0x10000) * 100 / 0x100000;
                    Radio.stage = I18n.t("s2325", "备份整机 1 MB") + " " + Radio.pct + "%";
                    Ui.paintState();
                }
                String stamp = Back.stamp();
                File out = new File(Back.dir(), "DM32_整机_" + stamp + ".zip");
                java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(
                        new java.io.BufferedOutputStream(Files.newOutputStream(out.toPath())));
                try {
                    z.putNextEntry(new java.util.zip.ZipEntry("DM32_整机_" + stamp + ".bin"));
                    z.write(whole);
                    z.closeEntry();
                    z.putNextEntry(new java.util.zip.ZipEntry("meta.txt"));
                    String meta = I18n.t("s2328", "型号") + ": " + Radio.versionText() + "\n"
                            + I18n.t("s2329", "时间") + ": " + stamp + "\n"
                            + I18n.t("s2330", "长度") + ": " + whole.length + I18n.t("s0490", " 字节") + "\n";
                    z.write(meta.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    z.closeEntry();
                }
                finally {
                    z.close();
                }
                Radio.pct = 0;
                Ser.log(I18n.t("s0003", "✔ 备份好了：") + out.getAbsolutePath()
                        + "（" + whole.length + I18n.t("s0531", " 字节）"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0004", "✘ 备份失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-backup-full").start();
    }

    /** 写回：zip 先解出里面那个 .bin，落点按文件名判。 */
    static void restoreAuto(File f) {
        if (!f.getName().toLowerCase().endsWith(".zip")) {
            Back.restore(f, Back.addrOf(f));
            return;
        }
        try {
            byte[] bin = null;
            String entryName = "";
            java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(Files.newInputStream(f.toPath()));
            try {
                java.util.zip.ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    if (e.getName().toLowerCase().endsWith(".bin")) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = z.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                        bin = out.toByteArray();
                        entryName = e.getName();
                        break;
                    }
                }
            }
            finally {
                z.close();
            }
            if (bin == null) {
                throw new FlashError(I18n.t("s2331", "这个 zip 里没有 .bin"));
            }
            File tmp = new File(System.getProperty("java.io.tmpdir"),
                    "dm32_restore_" + System.currentTimeMillis() + ".bin");
            Files.write(tmp.toPath(), bin, new OpenOption[0]);
            Ser.log(I18n.t("s2332", "从 zip 里取出 ") + entryName + "（" + bin.length + I18n.t("s0531", " 字节）"));
            Back.restore(tmp, 0);
            tmp.deleteOnExit();
        }
        catch (FlashError fe) {
            Ui.alert(fe.getMessage());
        }
        catch (Throwable throwable) {
            Ui.alert(I18n.t("s2333", "解 zip 失败：") + throwable.getMessage());
        }
    }
}
