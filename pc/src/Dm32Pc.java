/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.FwSim;
import com.dm32.toolbox.I18n;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

public class Dm32Pc {
    public static void main(String[] stringArray) throws Exception {
        if (stringArray.length > 0 && stringArray[0].equals("--selftest")) {
            I18n.load();
            Theme.load();
            SwingUtilities.invokeLater(() -> {
                App app = new App();
                app.setVisible(true);
                new Timer(900, actionEvent -> {
                    System.out.println("navCount=" + Ui.navBtns.size());
                    Ui.navBtns.get(1).doClick();
                }){
                    {
                        this.setRepeats(false);
                        this.start();
                    }
                };
                new Timer(2200, actionEvent -> {
                    System.out.println("PAGE_AFTER_CLICK=" + Ui.page);
                    System.exit(0);
                }){
                    {
                        this.setRepeats(false);
                        this.start();
                    }
                };
            });
            return;
        }
        if (stringArray.length > 1 && stringArray[0].equals("--sim")) {
            I18n.load();
            Fw.load();
            java.util.List<com.dm32.toolbox.FwSim.Row> rows = FwSim.run(Fw.man);
            System.out.print(FwSim.text(rows));
            System.out.println("PASS=" + FwSim.count(rows, 0) + " WARN=" + FwSim.count(rows, 1) + " FAIL=" + FwSim.count(rows, 2));
            return;
        }
        if (stringArray.length > 1 && stringArray[0].equals("--shot")) {
            if (stringArray.length > 2) {
                Ui.page = stringArray[2];
            }
            if (stringArray.length > 3) {
                Theme.skin = Integer.parseInt(stringArray[3]);
                Theme.forced = true;
            }
            if (stringArray.length > 4) {
                Fw.load();
                Fw.picked = stringArray[4];
            }
            String mv = System.getProperty("mat");
            if (mv != null) {
                Theme.material = Integer.parseInt(mv);
            }
            String av = System.getProperty("advTab");
            if (av != null) {
                Ui.advTab = av;
            }
            if (System.getProperty("demo") != null) {
                Ui.demoData();
            }
            String bv = System.getProperty("bg");
            if (bv != null) {
                Theme.bgFile = bv;
                Theme.loadBg();
            }
            if (stringArray.length > 5) {
                I18n.lang = stringArray[5];
                I18n.reload();
            }
            Ui.shot(stringArray[1]);
            return;
        }
        I18n.load();
        Theme.load();
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            }
            catch (Exception exception) {
                // empty catch block
            }
            new App().setVisible(true);
        });
        new Thread(() -> {
            try {
                Thread.sleep(1800L);
            }
            catch (InterruptedException interruptedException) {
                // empty catch block
            }
            String string = Ser.findRadio();
            if (string == null) {
                Ser.log(I18n.t("s0076","自动找线没找到电台：确认线插好、电台开着、原厂 CPS 已关闭；也可以在串口页点“自动找线”重试"));
                return;
            }
            Ser.preferred = string;
            SwingUtilities.invokeLater(() -> Ser.selectPort(string));
            Ser.log(I18n.t("s0575","✔ 已自动选中 ") + string + I18n.t("s0077","，点“打开串口”即可"));
        }, "auto-find").start();
    }
}

