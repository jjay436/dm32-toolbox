/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import javax.swing.JFrame;

class App
extends JFrame {
    static App INST;
    /** 开发模式：-Ddm32.dev=1 或环境变量 DM32_DEV=1 才开。发布版里仿真这类调试入口全部不出现。 */
    static final boolean DEV = "1".equals(System.getProperty("dm32.dev", ""))
            || "1".equals(System.getenv("DM32_DEV"));

    App() {
        INST = this;
        this.setTitle(I18n.t("s0001","DM32 工具箱 · PC"));
        this.setDefaultCloseOperation(3);
        this.setMinimumSize(new Dimension(1000, 660));
        this.setSize(1180, 760);
        this.setLocationRelativeTo(null);
        this.setContentPane(Ui.build());
        this.addComponentListener(new ComponentAdapter(){

            @Override
            public void componentResized(ComponentEvent componentEvent) {
                Ui.resize();
            }
        });
    }
}

