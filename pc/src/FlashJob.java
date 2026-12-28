/*
 * 刷固件。两条路，和手机版 2.25.0 起那条动线一致。
 */
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.Loader;
import com.dm32.toolbox.OpenDmr;
import com.dm32.toolbox.Radio;
import com.dm32.toolbox.SerialUpdate;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import javax.swing.SwingUtilities;

/**
 * 刷固件。两条路，和手机版 2.25.0 起那条动线一样：
 *
 *  ① 能正常开机 → 先读一遍电台信息：
 *      · 认出来是 OpenDMR 系、镜像也带在线升级 loader → 走 0x91 在线升级（电台开着就能刷，不用按键）；
 *      · 不是 OpenDMR / 在线升级没通 → 不打扰用户，自己接着走更新模式。
 *  ② 不能开机（卡在刷机模式 / 不亮） → 直接更新模式：关机 → 按住 SK1 + PTT → 开机。
 */
class FlashJob {
    FlashJob() {
    }

    /** 老入口：不走在线升级，直接更新模式。 */
    static void run(File file) {
        FlashJob.run(file, false);
    }

    /** canBoot：刷之前用户对「这台现在能不能正常开机」的回答。 */
    static void run(File file, boolean canBoot) {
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
        Radio.stage = canBoot ? I18n.t("s2280", "读电台信息") : I18n.t("s0078", "等进更新模式");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            boolean done = false;
            try {
                byte[] image = Files.readAllBytes(file.toPath());
                byte[] fwData = null;
                File df = Fw.dataFor(file);
                if (df != null) {
                    try {
                        fwData = Files.readAllBytes(df.toPath());
                        Ser.log("找到配套的固件数据镜像：" + df.getName() + "（" + fwData.length
                                + " 字节，头里 build " + Fw.dataBuild(fwData) + "）——会一起写进数据区");
                    } catch (Throwable t) {
                        Ser.log("读 " + df.getName() + " 失败：" + String.valueOf(t.getMessage()) + "，这次只写程序区");
                        fwData = null;
                    }
                } else {
                    Ser.log("这份镜像没有配套的数据镜像：只写程序区（数据区保持电台里原来的内容）");
                }
                Link link = new Link(Ser.port);
                if (canBoot) {
                    Ser.log(I18n.t("s2281", "你选了「能正常开机」：先读一遍电台信息，认出 OpenDMR 就直接在线升级"));
                    String od = OpenDmr.probe(link);
                    if (od == null) {
                        Ser.log(I18n.t("s2282", "认不出 OpenDMR 系（这家没有在线升级通道），改走更新模式"));
                    } else {
                        Radio.family = "OpenDMR";
                        Radio.info = od;
                        Radio.ver = Conn.pickVer(od);
                        Radio.kind = 1;
                        Radio.cd = OpenDmr.customBase(0);
                        Radio.applyNameKind();
                        if (!SerialUpdate.hasUpdater(image)) {
                            Ser.log(I18n.t("s2290", "这份镜像里没带在线升级 loader（DUUPD!），改走更新模式"));
                        } else {
                            try {
                                Ser.log(I18n.t("s2291", "电台在跑 OpenDMR：走在线升级，电台开着就行、不用按键"));
                                FlashJob.online(link, image, file.getName(), fwData);
                                done = true;
                                Radio.ver = "";
                                Radio.family = "";
                                Radio.ready = false;
                                Ser.log(I18n.t("s2292", "✔ 在线升级完成，电台会自己重启进新固件"));
                            }
                            catch (Throwable throwable) {
                                Ser.log(I18n.t("s2283", "在线升级没通：") + I18n.t("s2300", "错误 ") + String.valueOf(throwable.getMessage()).replace('\n', ' '));
                                Ser.log(I18n.t("s2284", "电台多半停在 loader 里，不用再点一遍，接着走更新模式"));
                            }
                        }
                    }
                } else {
                    Ser.log(I18n.t("s2285", "这台开不了机：走更新模式（片内 boot ROM），不再试在线升级"));
                    if (fwData != null) {
                        Ser.log("✘ 更新模式只写程序区（片内 boot ROM 那一版不认数据区写入），"
                                + "数据镜像这次用不上；开机后要在 App 里走一次在线升级才会把数据区补上");
                    }
                }
                if (!done) {
                    FlashJob.updateMode(link, image, file.getName());
                }
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0081", "✘ 刷写失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-flash").start();
    }

    /** 0x91 在线升级：整片 [0xC000,0x100000) 按 4 KB 扇区写，扇区级回读校验。 */
    static void online(Link link, byte[] image, String name, byte[] fwData) throws Exception {
        byte[] upd = FlashJob.updater();
        if (upd == null) {
            throw new FlashError(I18n.t("s2286", "jar 里没有 assets/updater.bin，在线升级跑不起来"));
        }
        SerialUpdate.Listener listener = new SerialUpdate.Listener() {
            @Override
            public void log(String string) {
                Ser.log(string);
            }

            @Override
            public void progress(int done, int total, int written) {
                Radio.pct = total <= 0 ? 0 : done * 100 / total;
                Radio.stage = I18n.t("s2287", "在线升级 ") + done + "/" + total + I18n.t("s0565", " 块");
                Ui.paintState();
            }
        };
        SerialUpdate.Baud baud = b -> link.setBaud(b);
        Ser.log(I18n.t("s0574", "loader 握手成功，开始写 ") + name + "（" + image.length + I18n.t("s0531", " 字节）"));
        if (fwData != null && fwData.length > 0) {
            Ser.log("双镜像（程序+数据）：先写数据区、再写程序区、数据头扇区最后写");
        }
        new SerialUpdate(link, baud, listener).update(image, upd, false, fwData);
    }

    /** 更新模式：YMODEM 方言进片内 boot ROM 整片刷。 */
    static void updateMode(Link link, byte[] image, String name) throws Exception {
        Loader.Listener listener = new Loader.Listener() {
            @Override
            public void log(String string) {
                Ser.log(string);
            }

            @Override
            public void progress(int n, int n2) {
                Radio.pct = n2 <= 0 ? 0 : n * 100 / n2;
                Radio.stage = I18n.t("s0573", "刷入 ") + n + "/" + n2 + I18n.t("s0565", " 块");
                Ui.paintState();
            }

            @Override
            public boolean cancelled() {
                return false;
            }
        };
        Loader loader = new Loader(link, Loader.DM32, listener);
        Ser.log(I18n.t("s0079", "刷固件：现在去电台上关机，按住 SK1 + PTT 再开机，等常亮绿灯（45 秒内）"));
        loader.handshakeWaiting(45);
        Ser.log(I18n.t("s0574", "loader 握手成功，开始写 ") + name + "（" + image.length + I18n.t("s0531", " 字节）"));
        loader.flash(image, name);
        Ser.log(I18n.t("s0080", "✔ 刷完了，电台会自己重启"));
    }

    /** 从 jar 的 assets 里取那段 3.4 KB 的 RAM 更新程序。 */
    static byte[] updater() {
        try (InputStream in = FlashJob.class.getClassLoader().getResourceAsStream("assets/updater.bin")) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
        catch (Throwable throwable) {
            return null;
        }
    }
}
