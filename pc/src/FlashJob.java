/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.Loader;
import com.dm32.toolbox.Radio;
import java.io.File;
import java.nio.file.Files;
import javax.swing.SwingUtilities;

class FlashJob {
    FlashJob() {
    }

    static void run(File file) {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0078","等进更新模式");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                byte[] byArray = Files.readAllBytes(file.toPath());
                Link link = new Link(Ser.port);
                Loader.Listener listener = new Loader.Listener(){

                    @Override
                    public void log(String string) {
                        Ser.log(string);
                    }

                    @Override
                    public void progress(int n, int n2) {
                        Radio.pct = n2 <= 0 ? 0 : n * 100 / n2;
                        Radio.stage = I18n.t("s0573","刷入 ") + n + "/" + n2 + I18n.t("s0565"," 块");
                        Ui.paintState();
                    }

                    @Override
                    public boolean cancelled() {
                        return false;
                    }
                };
                Loader loader = new Loader(link, Loader.DM32, listener);
                Ser.log(I18n.t("s0079","刷固件：现在去电台上关机，按住 SK1 + PTT 再开机，等常亮绿灯（90 秒内）"));
                loader.handshakeWaiting(90);
                Ser.log(I18n.t("s0574","loader 握手成功，开始写 ") + file.getName() + "（" + byArray.length + I18n.t("s0531"," 字节）"));
                loader.flash(byArray, file.getName());
                Ser.log(I18n.t("s0080","✔ 刷完了，电台会自己重启"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0081","✘ 刷写失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-flash").start();
    }
}

