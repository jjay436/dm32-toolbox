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
}

