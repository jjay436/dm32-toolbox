/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.Artwork;
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.Cps;
import com.dm32.toolbox.FwSim;
import com.dm32.toolbox.OpenFw;
import com.dm32.toolbox.Radio;
import com.dm32.toolbox.Remote;
import com.dm32.toolbox.Satellite;
import com.dm32.toolbox.SelfTest;
import com.dm32.toolbox.Text;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.File;
import java.lang.invoke.CallSite;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.prefs.Preferences;
import java.awt.Frame;
import java.awt.Image;
import java.io.InputStream;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JDialog;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JRadioButton;
import javax.swing.ButtonGroup;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;

class Ui {
    static String page = "home";
    /** 0.26：码表页六张表共用同一个 page（"cps"），这一行决定现在显示哪一张表。 */
    static String cpsTab = "cps";
    static List<Satellite.Record> satTle = new ArrayList<Satellite.Record>();
    static Set<Integer> satSel = new HashSet<Integer>();
    static Pill pillCable;
    static Pill pillRadio;
    static JPanel root;
    static JPanel content;
    static JPanel[] navs;
    static List<NavBtn> navBtns;
    static int mdSel;
    static final int CONTENT_MAX_W = 1040;
    static final int SUB_MAX_W = 820;
    static JLabel lblStage;

    Ui() {
    }


    // ================= 分栏骨架：左列表 + 右详情（PC 版人体工学）=================
    static final Map<String, String> splitSel = new HashMap<String, String>();
    static final Map<String, Integer> splitScroll = new HashMap<String, Integer>();
    static final int LIST_W = 328;

    /** 版本号只写这一处；关于卡、侧栏副标题、侧栏底都读它。 */
    static final String VER = "0.30.0";

    // ================= 0.27：点一行只重画右栏，不再整页重建 =================
    // 以前 pick() → refresh() → Ui.build() 重建整棵树（信道页 543 个控件、约 96 ms），
    // 点一条信道就卡半拍。现在各页把右栏容器和一个「怎么画出右栏」交上来，
    // pick 时只换那一块 + 翻行底色；没交的页（liveBuild == null）还回整页重建，行为不变。
    static JPanel liveBox;
    static java.util.function.Supplier<JComponent> liveBuild;
    static String liveSlot;
    static final List<LiveRow> liveRows = new ArrayList<LiveRow>();

    /** 一行列表的「选中 / 未选中」长相，交给 pick 就地翻。 */
    static final class LiveRow {
        final String key;
        final java.util.function.Consumer<Boolean> look;

        LiveRow(String key, java.util.function.Consumer<Boolean> look) {
            this.key = key;
            this.look = look;
        }
    }

    /** 某一页把右栏容器 + 重画它交给 Ui；之后点行只动这一块。 */
    static JPanel liveOn(JPanel box, java.util.function.Supplier<JComponent> build) {
        Ui.liveBox = box;
        Ui.liveBuild = build;
        Ui.liveSlot = Ui.slot();
        return box;
    }

    /** build() 开头清掉上一轮的注册，没注册的页自动退回整页重建。 */
    static void liveReset() {
        Ui.liveBox = null;
        Ui.liveBuild = null;
        Ui.liveSlot = null;
        Ui.liveRows.clear();
    }

    static boolean isCpsPage(String p) {
        return p.equals("cps") || p.equals("zones") || p.equals("contacts") || p.equals("rxl") || p.equals("dtmf") || p.equals("aprs");
    }

    static JPanel statCard(String label, String value, String pill, Color pillCol) {
        JPanel c = Ui.cardPill(label, pill, pillCol);
        c.setPreferredSize(new Dimension(100, 104));
        JLabel v = new JLabel(value);
        v.setFont(F.of(1, 17));
        v.setForeground(Theme.txt());
        v.setAlignmentX(0.0f);
        c.add(v);
        return c;
    }

    /** 首页状态条的一格：小标题 + 大值 + 右侧状态点，只占一行高，不抽大块。 */
    static JPanel statStrip(String label, String value, String pill, Color pillCol) {
        RoundPanel rp = new RoundPanel(Theme.card(), Theme.r());
        rp.setLayout(new BorderLayout(8, 0));
        rp.setBorder(new EmptyBorder(10, 16, 10, 14));
        rp.setAlignmentX(0.0f);
        JPanel tx = new JPanel();
        tx.setOpaque(false);
        tx.setLayout(new BoxLayout(tx, BoxLayout.Y_AXIS));
        JLabel l = new JLabel(label);
        l.setFont(F.of(0, 11));
        l.setForeground(Theme.sub2());
        l.setAlignmentX(0.0f);
        JLabel v = new JLabel(value);
        v.setFont(F.of(1, 15));
        v.setForeground(Theme.txt());
        v.setAlignmentX(0.0f);
        tx.add(l);
        tx.add(Box.createVerticalStrut(2));
        tx.add(v);
        rp.add((Component)tx, "Center");
        JPanel pr = new JPanel(new FlowLayout(2, 0, 0));
        pr.setOpaque(false);
        pr.add(new Pill(pill, pillCol == null ? Theme.sub2() : pillCol));
        rp.add((Component)pr, "East");
        return rp;
    }

    /** 首页右栏的竖排入口：一行一个，高度固定，用来替掉原来横排四张大卡。 */
    static JPanel entryRow(String title, String sub, String target) {
        RoundPanel rp = new RoundPanel(Theme.card(), Theme.r());
        rp.setLayout(new BorderLayout(8, 0));
        rp.setBorder(new EmptyBorder(10, 16, 10, 14));
        rp.setAlignmentX(0.0f);
        rp.setPreferredSize(new Dimension(100, 64));
        rp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        rp.setCursor(new Cursor(12));
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(F.of(1, 14));
        t.setForeground(Theme.txt());
        t.setAlignmentX(0.0f);
        JLabel sb = new JLabel(sub);
        sb.setFont(F.of(0, 11));
        sb.setForeground(Theme.sub2());
        sb.setAlignmentX(0.0f);
        txt.add(t);
        txt.add(Box.createVerticalStrut(3));
        txt.add(sb);
        rp.add((Component)txt, "Center");
        JLabel a = new JLabel("›");
        a.setFont(F.of(0, 15));
        a.setForeground(Theme.sub2());
        rp.add((Component)a, "East");
        final String tg = target;
        rp.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                Ui.page = tg;
                Ui.splitScroll.clear();
                Ui.refresh();
            }
        });
        return rp;
    }

    static JPanel entryCard(String title, String sub, String target) {
        RoundPanel rp = new RoundPanel(Theme.card(), Theme.r());
        rp.setLayout(new BorderLayout(8, 0));
        rp.setBorder(new EmptyBorder(16, 16, 16, 14));
        rp.setAlignmentX(0.0f);
        rp.setPreferredSize(new Dimension(100, 96));
        rp.setCursor(new Cursor(12));
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(F.of(1, 15));
        t.setForeground(Theme.txt());
        t.setAlignmentX(0.0f);
        JLabel sb = new JLabel(sub);
        sb.setFont(F.of(0, 11));
        sb.setForeground(Theme.sub2());
        sb.setAlignmentX(0.0f);
        txt.add(t);
        txt.add(Box.createVerticalStrut(4));
        txt.add(sb);
        rp.add(txt, BorderLayout.CENTER);
        JLabel a = new JLabel("›");
        a.setFont(F.of(0, 15));
        a.setForeground(Theme.sub2());
        rp.add(a, BorderLayout.EAST);
        final String tg = target;
        rp.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                Ui.page = tg;
                Ui.splitScroll.clear();
                Ui.refresh();
            }
        });
        return rp;
    }

    static void clickable(JComponent c, Runnable r) {
        c.setCursor(new Cursor(12));
        c.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                r.run();
            }
        });
    }

    static boolean isSplitPage(String p) {
        return p.equals("cps") || p.equals("zones") || p.equals("contacts") || p.equals("rxl") || p.equals("dtmf") || p.equals("aprs");
    }

    static boolean isSplitPage() {
        return Ui.isSplitPage(Ui.page);
    }

    /** 选中项 / 列表滚动位置的键：码表页里六张表各记各的，切页签不会互相踩。 */
    static String slot() {
        return Ui.isCpsPage(Ui.page) ? "cp:" + Ui.cpsTab : Ui.page;
    }

    static String sel() {
        String s = Ui.splitSel.get(Ui.slot());
        return s == null ? "" : s;
    }

    static boolean isSel(String key) {
        return key != null && key.equals(Ui.sel());
    }

    static void pick(String key) {
        Ui.splitSel.put(Ui.slot(), key);
        // 0.27：这一页交过右栏，就只换右栏 + 翻行底色（约 96 ms → 几毫秒）
        if (Ui.liveBox != null && Ui.liveBuild != null && Ui.slot().equals(Ui.liveSlot)) {
            for (LiveRow r : Ui.liveRows) {
                r.look.accept(Boolean.valueOf(r.key.equals(key)));
            }
            Ui.liveBox.removeAll();
            Ui.liveBox.add(Ui.liveBuild.get());
            Ui.liveBox.revalidate();
            Ui.liveBox.repaint();
            return;
        }
        Ui.refresh();
    }

    static JPanel toolsRow(JComponent... comps) {
        JPanel p = new JPanel(new FlowLayout(0, 8, 0));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(100, 32));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        for (JComponent c : comps) {
            if (c != null) p.add(c);
        }
        return p;
    }

    static Btn mdBtn(String label, Color bg, Color fg, int w) {
        Btn b = new Btn(label, bg, fg, false);
        b.setPreferredSize(new Dimension(w, 32));
        b.setMinimumSize(new Dimension(w, 32));
        b.setMaximumSize(new Dimension(w, 32));
        b.setAlignmentY(0.5f);
        return b;
    }

    static JPanel mdRow(String key, String title, String sub) {
        boolean on = Ui.isSel(key);
        RoundPanel rp = new RoundPanel(on ? Theme.inner() : Theme.card(), 8);
        rp.setLayout(new BorderLayout(8, 0));
        rp.setBorder(new EmptyBorder(6, 12, 6, 10));
        rp.setAlignmentX(0.0f);
        rp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
        rp.setPreferredSize(new Dimension(100, 50));
        rp.setCursor(new Cursor(12));
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(F.of(on ? 1 : 0, 13));
        t.setForeground(on ? Theme.acc() : Theme.txt());
        t.setAlignmentX(0.0f);
        JLabel s = new JLabel(sub);
        s.setFont(F.of(0, 11));
        s.setForeground(Theme.sub2());
        s.setAlignmentX(0.0f);
        txt.add(t);
        txt.add(Box.createVerticalStrut(2));
        txt.add(s);
        rp.add(txt, BorderLayout.CENTER);
        final JLabel arrow = new JLabel("›");
        arrow.setFont(F.of(0, 14));
        arrow.setForeground(Theme.acc());
        if (on) {
            rp.add(arrow, BorderLayout.EAST);
        }
        final String k = key;
        rp.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                Ui.pick(k);
            }
        });
        // 0.27：选中态就地翻（底色 / 粗体 / 强调色 / 右侧箭头），不再重建整页
        Ui.liveRows.add(new LiveRow(k, sel -> {
            boolean b = sel.booleanValue();
            rp.bg = Theme.tint(b ? Theme.inner() : Theme.card());
            t.setFont(F.of(b ? 1 : 0, 13));
            t.setForeground(b ? Theme.acc() : Theme.txt());
            if (b && arrow.getParent() == null) {
                rp.add(arrow, BorderLayout.EAST);
            } else if (!b && arrow.getParent() != null) {
                rp.remove(arrow);
            }
            rp.revalidate();
            rp.repaint();
        }));
        return rp;
    }

    static JPanel mdEmpty(String text) {
        JLabel l = new JLabel("<html><div style='text-align:center;width:250px'>" + text + "</div></html>");
        l.setFont(F.of(0, 12));
        l.setForeground(Theme.sub2());
        l.setHorizontalAlignment(0);
        l.setAlignmentX(0.0f);
        l.setBorder(new EmptyBorder(28, 6, 30, 6));
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setAlignmentX(0.0f);
        p.add(l);
        return p;
    }

    static JPanel listPane(String title, String pill, Color pillCol, JComponent tools, JPanel rows) {
        JPanel card = Ui.cardPill(title, pill, pillCol);
        card.setPreferredSize(new Dimension(LIST_W, 520));
        if (tools != null) {
            card.add(tools);
        }
        card.add(Box.createVerticalStrut(8));
        final JScrollPane sp = new JScrollPane(rows);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(31);
        sp.setVerticalScrollBarPolicy(20);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.setAlignmentX(0.0f);
        sp.setPreferredSize(new Dimension(100, 420));
        sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        final Integer keep = Ui.splitScroll.get(Ui.slot());
        if (keep != null && keep.intValue() > 0) {
            SwingUtilities.invokeLater(() -> sp.getVerticalScrollBar().setValue(keep.intValue()));
        }
        sp.getVerticalScrollBar().addAdjustmentListener(ev -> Ui.splitScroll.put(Ui.slot(), ev.getValue()));
        card.add(sp);
        return card;
    }

    static JPanel mdTabs(String active) {
        JPanel p = new JPanel(new FlowLayout(0, 8, 0));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(100, 34));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        String[][] tabs = new String[][]{{"cps", I18n.t("s0137","信道"), "ch"}, {"zones", I18n.t("s0138","区域"), "zn"}, {"contacts", I18n.t("s0139","联系人"), "ct"}, {"rxl", I18n.t("s0140","接收组"), "rx"}, {"dtmf", "DTMF", "df"}, {"aprs", "APRS", "ap"}};
        for (String[] t : tabs) {
            boolean on = t[0].equals(active);
            int cnt = 0;
            if (t[2].equals("ch")) {
                cnt = Radio.channels.size();
            } else if (t[2].equals("zn")) {
                cnt = Radio.zones.size();
            } else if (t[2].equals("ct")) {
                cnt = Radio.contacts.size();
            } else if (t[2].equals("rx")) {
                cnt = Radio.rxLists.size();
            } else if (t[2].equals("ap")) {
                cnt = Radio.aprs.size();
            } else {
                cnt = Radio.dtmf.size();
            }
            Btn b = new Btn(t[1] + (cnt > 0 ? "  " + cnt : ""), on ? Theme.acc() : Theme.inner(), on ? Color.WHITE : Theme.txt(), false);
            b.setAlignmentY(0.5f);
            b.addActionListener(actionEvent -> {
                Ui.cpsTab = t[0];
                Ui.page = "cps";
                Ui.refresh();
            });
            p.add(b);
        }
        return p;
    }

    static JPanel entryBtn(String name, int count, String target) {
        RoundPanel rp = new RoundPanel(Theme.inner(), 10);
        rp.setLayout(new BorderLayout(6, 0));
        rp.setBorder(new EmptyBorder(7, 12, 7, 10));
        JLabel l = new JLabel(name);
        l.setFont(F.of(0, 13));
        l.setForeground(Theme.txt());
        rp.add(l, BorderLayout.WEST);
        JPanel east = new JPanel(new FlowLayout(2, 4, 0));
        east.setOpaque(false);
        if (count > 0) {
            east.add(new Pill(String.valueOf(count), Theme.sub2()));
        }
        JLabel a = new JLabel("›");
        a.setForeground(Theme.sub2());
        east.add(a);
        rp.add(east, BorderLayout.EAST);
        rp.setCursor(new Cursor(12));
        rp.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                Ui.page = target;
                Ui.splitScroll.clear();
                Ui.refresh();
            }
        });
        return rp;
    }

    static void detailActs(JPanel card, JComponent... btns) {
        card.add(Box.createVerticalGlue());
        JPanel row = new JPanel(new FlowLayout(2, 8, 0));
        row.setOpaque(false);
        row.setAlignmentX(0.0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        row.setPreferredSize(new Dimension(100, 40));
        for (JComponent b : btns) {
            if (b != null) row.add(b);
        }
        card.add(row);
    }

    static JPanel splitBody(JComponent left, JComponent right) {
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setOpaque(false);
        JPanel colL = Ui.listCol();
        colL.add(left);
        colL.add(Box.createVerticalGlue());
        colL.setPreferredSize(new Dimension(LIST_W, 100));
        p.add((Component)colL, "West");
        JPanel col = Ui.listCol();
        col.add(right);
        col.add(Box.createVerticalGlue());
        p.add(col, BorderLayout.CENTER);
        return p;
    }

    static JPanel pageHead(String title, JComponent right) {
        JPanel p = new JPanel(new BorderLayout(12, 0));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(100, 40));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        JLabel l = new JLabel(title);
        l.setFont(F.of(1, 19));
        l.setForeground(Theme.txt());
        p.add(l, BorderLayout.WEST);
        if (right != null) {
            p.add(right, BorderLayout.EAST);
        }
        return p;
    }

    static JComponent splitShell(String title, String activeKey, JComponent body) {
        return Ui.splitShell(title, activeKey, null, body);
    }

    static JComponent splitShell(String title, String activeKey, JComponent headRight, JComponent body) {
        JPanel top = Ui.listCol();
        top.add(Ui.pageHead(title, headRight));
        top.add(Box.createVerticalStrut(10));
        top.add(Ui.mdTabs(activeKey));
        JPanel p = new JPanel(new BorderLayout(0, 14));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.add(top, BorderLayout.NORTH);
        p.add(body, BorderLayout.CENTER);
        return p;
    }

    static JPanel listCol() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setAlignmentX(0.0f);
        return p;
    }

    static void readCodeplug() {
        if (Ser.ensureOpen()) {
            Conn.start();
        } else {
            page = "serial";
            Ui.refresh();
        }
    }

    static void writeBack() {
        if (Radio.channels.isEmpty()) {
            Ui.alert(I18n.t("s0141","先读一次码表"));
            return;
        }
        int n = 0;
        for (OpenFw.Ch ch : Radio.channels) {
            if (ch.dirty) {
                ++n;
            }
        }
        if (n == 0) {
            Ui.alert(I18n.t("s0142","没有改动。点左边某一条信道，在右栏点「改这一条」改名、改收发频率。"));
            return;
        }
        int r = JOptionPane.showConfirmDialog(App.INST,
                I18n.t("s1524","把码表写回电台？") + "\n\n"
                + I18n.t("s1525","· 信道：只写改过的 ") + n + I18n.t("s1526"," 条，其余一个字节都不动")
                + "\n" + I18n.t("s1527","· 名字：写之前先按这台固件的编码（") + Text.nameKindText()
                + I18n.t("s1528","）把六张表整表重编译一遍，写法不一样的一起改掉")
                + "\n" + I18n.t("s1529","· 写完回读逐表比对，对不上当场报"),
                I18n.t("s1530","写入电台"), 2);
        if (r == 0) {
            Conn.writeChannels();
        }
    }

    static void kvRow(JPanel jPanel, String string, String string2) {
        RoundPanel roundPanel = new RoundPanel(Theme.inner(), 8);
        roundPanel.setLayout(new BorderLayout(10, 0));
        roundPanel.setBorder(new EmptyBorder(8, 12, 8, 12));
        roundPanel.setAlignmentX(0.0f);
        roundPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        roundPanel.setPreferredSize(new Dimension(100, 38));
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(0, 12));
        jLabel.setForeground(Theme.sub2());
        JLabel jLabel2 = new JLabel(string2);
        jLabel2.setFont(F.of(0, 13));
        jLabel2.setForeground(Theme.txt());
        roundPanel.add((Component)jLabel, "West");
        roundPanel.add((Component)jLabel2, "East");
        jPanel.add(roundPanel);
        jPanel.add(Box.createVerticalStrut(4));
    }

    static int dp(int n) {
        return Math.max(2, (int)Math.round(n * Theme.density));
    }

    static JPanel segRow(String label, String[] opts, int sel, java.util.function.IntConsumer onPick) {
        JPanel row = new JPanel(new FlowLayout(0, 6, 0));
        row.setOpaque(false);
        row.setAlignmentX(0.0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        JLabel lb = new JLabel(label);
        lb.setFont(F.of(0, 11));
        lb.setForeground(Theme.sub2());
        lb.setPreferredSize(new Dimension(76, 26));
        row.add(lb);
        for (int i = 0; i < opts.length; ++i) {
            final int k = i;
            boolean on = i == sel;
            Btn b = new Btn(opts[i], on ? Theme.acc() : Theme.inner(), on ? Theme.on() : Theme.txt(), false);
            b.setPreferredSize(new Dimension(52, 26));
            b.setMaximumSize(new Dimension(52, 26));
            b.setBorder(new EmptyBorder(2, 4, 2, 4));
            b.setFont(F.of(0, 12));
            b.addActionListener(actionEvent -> onPick.accept(k));
            row.add(b);
        }
        return row;
    }

    /** 赞赏码原图（打进 jar 的 assets/tip_jay.png）。读不到就返回 null，界面自己降级。 */
    static BufferedImage TIP_IMG;
    static boolean TIP_TRIED;

    static BufferedImage tipImg() {
        if (!TIP_TRIED) {
            TIP_TRIED = true;
            try (InputStream in = Ui.class.getResourceAsStream("/assets/tip_jay.png")) {
                if (in != null) TIP_IMG = ImageIO.read(in);
            } catch (Throwable ignored) {
            }
        }
        return TIP_IMG;
    }

    /** 关于卡里那张小码：居中，单击放大。 */
    static JComponent tipPic(int side) {
        BufferedImage im = tipImg();
        JLabel l = new JLabel();
        l.setAlignmentX(0.5f);
        if (im == null) return l;
        l.setIcon(new ImageIcon(im.getScaledInstance(side, side, Image.SCALE_SMOOTH)));
        l.setHorizontalAlignment(JLabel.CENTER);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(I18n.t("s1466", "单击放大"));
        l.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                tipDialog();
            }
        });
        return l;
    }

    /** 赞赏卡里的多行小字：自己量高度，别交给 BoxLayout 去猜。 */
    static JComponent tipNote(String txt, int w) {
        JTextArea t = new JTextArea(txt);
        t.setLineWrap(true);
        t.setWrapStyleWord(false);
        t.setEditable(false);
        t.setFocusable(false);
        t.setOpaque(false);
        t.setFont(F.of(0, 11));
        t.setForeground(Theme.sub2());
        t.setBorder(null);
        int fmW = t.getFontMetrics(t.getFont()).stringWidth(txt);
        int lines = Math.max(1, (int) Math.ceil((double) fmW / Math.max(40, w)));
        t.setPreferredSize(new Dimension(w, lines * t.getFontMetrics(t.getFont()).getHeight() + 4));
        return t;
    }

    /** 把一块内容钉在卡片里的左边或中间：外层铺满整宽，就不会被 BoxLayout 居中。 */
    static JComponent tipWrap(JComponent c, float align) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.add(c, align == 0.0f ? BorderLayout.WEST : BorderLayout.CENTER);
        int h = c.getPreferredSize().height;
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
        p.setPreferredSize(new Dimension(c.getPreferredSize().width, h));
        return p;
    }

    /** 放大窗：大图 + 一句话 + 存成图片 / 关掉。 */
    static void tipDialog() {
        final BufferedImage im = tipImg();
        if (im == null) {
            JOptionPane.showMessageDialog(null, I18n.t("s1529", "这个包里没带赞赏码图"));
            return;
        }
        final JDialog d = new JDialog((Frame) null, I18n.t("s1524", "谢谢你把它用起来"), true);
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(Theme.bg());
        box.setBorder(BorderFactory.createEmptyBorder(18, 22, 14, 22));

        JLabel head = new JLabel(I18n.t("s1524", "谢谢你把它用起来"));
        head.setFont(F.of(1, 17));
        head.setForeground(Theme.txt());
        head.setAlignmentX(0.5f);
        box.add(head);
        box.add(Box.createVerticalStrut(4));
        JLabel sub = new JLabel(I18n.t("s1525", "图里那台车是我常骑的那台，码也是这一路写出来的。"));
        sub.setFont(F.of(0, 12));
        sub.setForeground(Theme.sub());
        sub.setAlignmentX(0.5f);
        box.add(sub);
        box.add(Box.createVerticalStrut(10));

        JLabel pic = new JLabel(new ImageIcon(im.getScaledInstance(360, 360, Image.SCALE_SMOOTH)));
        pic.setAlignmentX(0.5f);
        box.add(pic);
        box.add(Box.createVerticalStrut(10));

        JLabel cap = new JLabel("<html><div style='width:320px;text-align:center'>"
                + I18n.t("s1526", "微信 / 支付宝「扫一扫」对着屏幕就行；想留着，就存成图片再长按识别。") + "</div></html>");
        cap.setFont(F.of(0, 12));
        cap.setForeground(Theme.sub());
        cap.setAlignmentX(0.5f);
        box.add(cap);
        box.add(Box.createVerticalStrut(12));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        row.setOpaque(false);
        row.setAlignmentX(0.5f);
        Btn save = new Btn(I18n.t("s1527", "存成图片"), Theme.acc(), Color.WHITE, false);
        save.setPreferredSize(new Dimension(140, 38));
        save.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File("DM32-赞赏码.png"));
            fc.setFileFilter(new FileNameExtensionFilter("PNG 图片", "png"));
            if (fc.showSaveDialog(d) != JFileChooser.APPROVE_OPTION) return;
            File f = fc.getSelectedFile();
            if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".png")) f = new File(f.getPath() + ".png");
            try {
                ImageIO.write(im, "png", f);
                JOptionPane.showMessageDialog(d, I18n.t("s1468", "已存到：") + f.getAbsolutePath());
            } catch (Throwable t) {
                JOptionPane.showMessageDialog(d, I18n.t("s1469", "没存成：") + t.getMessage());
            }
        });
        Btn close = new Btn(I18n.t("s1528", "关掉"), Theme.inner(), Theme.txt(), false);
        close.setPreferredSize(new Dimension(140, 38));
        close.addActionListener(e -> d.dispose());
        row.add(save);
        row.add(close);
        box.add(row);

        d.setContentPane(box);
        d.pack();
        d.setLocationRelativeTo(null);
        d.setVisible(true);
    }

    static JPanel cardPill(String string, String string2, Color color) {
        RoundPanel roundPanel = new RoundPanel(Theme.card(), Theme.r());
        roundPanel.setLayout(new BoxLayout(roundPanel, 1));
        roundPanel.setBorder(new EmptyBorder(Ui.dp(16), Ui.dp(16), Ui.dp(12), Ui.dp(16)));
        roundPanel.setAlignmentX(0.0f);
        JPanel jPanel = new JPanel(new BorderLayout(10, 0));
        jPanel.setOpaque(false);
        jPanel.setAlignmentX(0.0f);
        jPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        jPanel.setPreferredSize(new Dimension(Integer.MAX_VALUE, 24));
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(1, 15));
        jLabel.setForeground(Theme.txt());
        jPanel.add((Component)jLabel, "West");
        if (string2 != null) {
            JPanel jPanel2 = new JPanel(new FlowLayout(2, 0, 0));
            jPanel2.setOpaque(false);
            jPanel2.add(new Pill(string2, color == null ? Theme.sub2() : color));
            jPanel.add((Component)jPanel2, "East");
        }
        roundPanel.add(jPanel);
        roundPanel.add(Box.createVerticalStrut(10));
        return roundPanel;
    }

    static JPanel card(String string) {
        RoundPanel roundPanel = new RoundPanel(Theme.card(), Theme.r());
        roundPanel.setLayout(new BoxLayout(roundPanel, 1));
        roundPanel.setBorder(new EmptyBorder(Ui.dp(16), Ui.dp(16), Ui.dp(12), Ui.dp(16)));
        roundPanel.setAlignmentX(0.0f);
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(1, 15));
        jLabel.setForeground(Theme.txt());
        jLabel.setAlignmentX(0.0f);
        roundPanel.add(jLabel);
        roundPanel.add(Box.createVerticalStrut(12));
        return roundPanel;
    }

    static void addRow(JPanel jPanel, String string, String string2, String string3, Color color) {
        RoundPanel roundPanel = new RoundPanel(Theme.inner(), 10);
        roundPanel.setLayout(new BorderLayout(10, 0));
        roundPanel.setBorder(new EmptyBorder(Ui.dp(10), Ui.dp(12), Ui.dp(10), Ui.dp(12)));
        JPanel jPanel2 = new JPanel();
        jPanel2.setOpaque(false);
        jPanel2.setLayout(new BoxLayout(jPanel2, 1));
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(0, 13));
        jLabel.setForeground(Theme.txt());
        jLabel.setAlignmentX(0.0f);
        JLabel jLabel2 = new JLabel(string2);
        jLabel2.setFont(F.of(0, 11));
        jLabel2.setForeground(Theme.sub2());
        jLabel2.setAlignmentX(0.0f);
        jPanel2.add(jLabel);
        jPanel2.add(Box.createVerticalStrut(2));
        jPanel2.add(jLabel2);
        roundPanel.add((Component)jPanel2, "Center");
        if (string3 != null) {
            roundPanel.add((Component)new Pill(string3, color == null ? Theme.sub2() : color), "East");
        }
        roundPanel.setAlignmentX(0.0f);
        roundPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, Ui.dp(62)));
        roundPanel.setPreferredSize(new Dimension(100, Ui.dp(62)));
        jPanel.add(roundPanel);
        jPanel.add(Box.createVerticalStrut(8));
    }

    static void addNote(JPanel jPanel, String string) {
        Ui.addNote(jPanel, string, 330);
    }

    static void addNote(JPanel jPanel, String string, int n) {
        JTextArea t = new JTextArea(string);
        t.setLineWrap(true);
        t.setWrapStyleWord(false);
        t.setEditable(false);
        t.setFocusable(false);
        t.setOpaque(false);
        t.setFont(F.of(0, 11));
        t.setForeground(Theme.sub2());
        t.setBorder(null);
        t.setAlignmentX(0.0f);
        int fmW = t.getFontMetrics(t.getFont()).stringWidth(string);
        int lines = Math.max(1, (int) Math.ceil((double) fmW / Math.max(40, n)));
        int h = lines * t.getFontMetrics(t.getFont()).getHeight() + 4;
        t.setPreferredSize(new Dimension(n, h));
        t.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
        jPanel.add(Box.createVerticalStrut(6));
        jPanel.add(t);
    }

    static JPanel rowBtn(String string, String string2, String string3, Runnable runnable) {
        return Ui.rowBtn(string, string2, string3, runnable, null);
    }

    static JPanel rowBtn(String string, String string2, String string3, final Runnable runnable, Runnable runnable2) {
        RoundPanel roundPanel = new RoundPanel(Theme.inner(), 10);
        roundPanel.setLayout(new BorderLayout(10, 0));
        roundPanel.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel jPanel = new JPanel();
        jPanel.setOpaque(false);
        jPanel.setLayout(new BoxLayout(jPanel, 1));
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(0, 13));
        jLabel.setForeground(Theme.txt());
        jLabel.setAlignmentX(0.0f);
        jPanel.add(jLabel);
        if (string2 != null) {
            for (String string4 : string2.split("\n")) {
                JLabel jLabel2 = new JLabel(string4);
                jLabel2.setFont(F.of(0, 11));
                jLabel2.setForeground(Theme.sub2());
                jLabel2.setAlignmentX(0.0f);
                jPanel.add(Box.createVerticalStrut(2));
                jPanel.add(jLabel2);
            }
        }
        roundPanel.add((Component)jPanel, "Center");
        if (string3 != null || runnable2 != null) {
            JPanel jPanel2 = new JPanel(new GridBagLayout());
            jPanel2.setOpaque(false);
            GridBagConstraints gridBagConstraints = new GridBagConstraints();
            gridBagConstraints.gridy = 0;
            if (string3 != null) {
                gridBagConstraints.gridx = 0;
                jPanel2.add((Component)new Pill(string3, Theme.sub2()), gridBagConstraints);
            }
            if (runnable2 != null) {
                gridBagConstraints.gridx = 1;
                gridBagConstraints.insets = new Insets(0, 6, 0, 0);
                jPanel2.add((Component)Ui.miniBtn("×", Theme.red(), runnable2), gridBagConstraints);
            }
            roundPanel.add((Component)jPanel2, "East");
        }
        roundPanel.setAlignmentX(0.0f);
        roundPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
        roundPanel.setPreferredSize(new Dimension(100, 66));
        roundPanel.setCursor(new Cursor(12));
        roundPanel.addMouseListener(new MouseAdapter(){

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                runnable.run();
            }
        });
        return roundPanel;
    }

    static JPanel mainPlus(JComponent jComponent, JComponent jComponent2) {
        JPanel jPanel = new JPanel(new BorderLayout(10, 0));
        jPanel.setOpaque(false);
        jPanel.setAlignmentX(0.0f);
        jPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        jComponent.setPreferredSize(new Dimension(120, 44));
        jComponent.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        jPanel.add((Component)jComponent, "Center");
        if (jComponent2 != null) {
            jComponent2.setPreferredSize(new Dimension(200, 44));
            jComponent2.setMaximumSize(new Dimension(200, 44));
            jPanel.add((Component)jComponent2, "East");
        }
        return jPanel;
    }

    static JComponent miniBtn(String string, Color color, final Runnable runnable) {
        RoundPanel roundPanel = new RoundPanel(Theme.card(), 8);
        roundPanel.setLayout(new BorderLayout());
        roundPanel.setBorder(new EmptyBorder(3, 7, 3, 7));
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(0, 12));
        jLabel.setForeground(color);
        roundPanel.add((Component)jLabel, "Center");
        roundPanel.setCursor(new Cursor(12));
        roundPanel.addMouseListener(new MouseAdapter(){

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                mouseEvent.consume();
                runnable.run();
            }
        });
        return roundPanel;
    }

    static JPanel subHead(String string, String string2, String string3) {
        JPanel jPanel = new JPanel(new BorderLayout(14, 0));
        jPanel.setOpaque(false);
        Btn btn = new Btn("< " + string3, Theme.inner(), Theme.txt(), false);
        btn.setPreferredSize(new Dimension(104, 32));
        btn.setMaximumSize(new Dimension(104, 32));
        btn.addActionListener(actionEvent -> {
            page = string2;
            Ui.refresh();
        });
        JLabel jLabel = new JLabel(string);
        jLabel.setFont(F.of(1, 17));
        jLabel.setForeground(Theme.txt());
        jPanel.add((Component)btn, "West");
        jPanel.add((Component)jLabel, "Center");
        jPanel.setAlignmentX(0.0f);
        jPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        return jPanel;
    }

    static void addNode(JPanel jPanel, Component component) {
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
        if (component instanceof JComponent) {
            ((JComponent)component).setAlignmentX(0.0f);
        }
        jPanel.add(component);
    }

    static JPanel column() {
        JPanel jPanel = new JPanel(new GridBagLayout());
        jPanel.setOpaque(false);
        GridBagConstraints gridBagConstraints = new GridBagConstraints();
        gridBagConstraints.gridx = 0;
        gridBagConstraints.gridy = 999;
        gridBagConstraints.weighty = 1.0;
        gridBagConstraints.weightx = 1.0;
        gridBagConstraints.fill = 1;
        JPanel jPanel2 = new JPanel();
        jPanel2.setOpaque(false);
        jPanel.add((Component)jPanel2, gridBagConstraints);
        return jPanel;
    }

    static void addToCol(JPanel jPanel, Component component) {
        GridBagConstraints gridBagConstraints = new GridBagConstraints();
        gridBagConstraints.gridx = 0;
        gridBagConstraints.gridy = jPanel.getComponentCount() - 1;
        gridBagConstraints.weightx = 1.0;
        gridBagConstraints.fill = 2;
        gridBagConstraints.insets = new Insets(0, 0, 14, 0);
        gridBagConstraints.anchor = 11;
        jPanel.add(component, gridBagConstraints);
    }

    static JPanel twoCols(Component component, Component component2) {
        JPanel jPanel = new JPanel(new GridLayout(1, 2, 18, 0));
        jPanel.setOpaque(false);
        jPanel.add(component);
        jPanel.add(component2);
        return jPanel;
    }

    static JPanel glue() {
        JPanel jPanel = new JPanel();
        jPanel.setOpaque(false);
        GridBagConstraints gridBagConstraints = new GridBagConstraints();
        gridBagConstraints.gridx = 0;
        gridBagConstraints.weighty = 1.0;
        gridBagConstraints.fill = 3;
        return jPanel;
    }

    static JComponent page(String string) {
        if (!App.DEV && "sim".equals(string)) {
            string = "firmware";   // 发布版没有仿真页，直接回固件页
        }
        switch (string) {
            case "home": {
                return Ui.home();
            }
            case "serial": {
                return Ui.serial();
            }
            case "flash": {
                return Ui.flashPage();
            }
            case "firmware": {
                return Ui.firmwarePage();
            }
            case "fwlist": {
                return Ui.fwListPage();
            }
            case "cps": {
                return Ui.codeplugPage();
            }
            case "aprs": {
                Ui.cpsTab = "aprs";
                return Ui.codeplugPage();
            }
            case "sim": {
                return App.DEV ? Ui.simPage() : Ui.firmwarePage();
            }
            case "sat": {
                return Ui.satellitePage();
            }
            case "backup": {
                return Ui.backupPage();
            }
            case "adv": {
                return Ui.advPage();
            }
            case "zones": {
                Ui.cpsTab = "zones";
                return Ui.codeplugPage();
            }
            case "contacts": {
                Ui.cpsTab = "contacts";
                return Ui.codeplugPage();
            }
            case "rxl": {
                Ui.cpsTab = "rxl";
                return Ui.codeplugPage();
            }
            case "dtmf": {
                Ui.cpsTab = "dtmf";
                return Ui.codeplugPage();
            }
        }
        return Ui.home();
    }

    static JComponent home() {
        JPanel col = Ui.listCol();

        // 一行状态条：三块并排，比原来三张 104 高的大卡省一半高度，也不再有顶部空白
        JPanel strip = new JPanel(new GridLayout(1, 3, 10, 0));
        strip.setOpaque(false);
        strip.setAlignmentX(0.0f);
        strip.setPreferredSize(new Dimension(100, 62));
        strip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
        strip.add(Ui.statStrip(I18n.t("s0144","电台"), Radio.identified() ? Radio.versionText() : I18n.t("s0145","还没连"),
                Radio.identified() ? I18n.t("s0146","已认") : (Ser.open ? I18n.t("s0147","等握手") : I18n.t("s0148","待连")),
                Radio.identified() ? Theme.ok() : (Ser.open ? Theme.acc() : Theme.sub2())));
        strip.add(Ui.statStrip(I18n.t("s0149","码表"), Radio.ready ? Radio.channels.size() + I18n.t("s0452"," 条信道") : I18n.t("s0150","未读"),
                Radio.ready ? I18n.t("s0151","已读") : I18n.t("s0150","未读"), Radio.ready ? Theme.ok() : Theme.sub2()));
        strip.add(Ui.statStrip(I18n.t("s0152","写频线"), Ser.open ? (Ser.port == null ? I18n.t("s0153","已打开") : Ser.port.getSystemPortName()) : I18n.t("s0154","未打开"),
                Ser.open ? I18n.t("s0453","已开 ") + Ser.baud : I18n.t("s0155","未开"), Ser.open ? Theme.ok() : Theme.sub2()));
        col.add(strip);
        col.add(Box.createVerticalStrut(14));

        JPanel act = Ui.cardPill(Radio.ready ? I18n.t("s0156","码表已经在手里") : I18n.t("s0157","第一步：连上电台，把码表读出来"), null, null);
        Ui.addNote(act, Radio.ready
                ? I18n.t("s0158","上次读：") + Radio.atText() + (Radio.err.isEmpty() ? "。" : I18n.t("s0159","。上次失败：") + Radio.err + "。")
                : I18n.t("s0160","A5 5A 帧 + CRC16，跟手机版 DebugLink 一行没改。读完码表、卫星、备份各页就都能用了。"), 520);
        lblStage = new JLabel("");
        lblStage.setFont(F.of(0, 11));
        lblStage.setForeground(Theme.sub2());
        lblStage.setAlignmentX(0.0f);
        act.add(lblStage);
        Btn go = new Btn(Radio.busy ? I18n.t("s0161","正在读…") : (Radio.ready ? I18n.t("s0162","重读码表") : I18n.t("s0163","连接并读码表")), Theme.acc(), Color.WHITE, false);
        go.setPreferredSize(new Dimension(210, 44));
        go.setMaximumSize(new Dimension(210, 44));
        go.setEnabled(!Radio.busy);
        go.setAlignmentX(0.0f);
        go.addActionListener(actionEvent -> Ui.readCodeplug());
        act.add(Box.createVerticalStrut(14));
        act.add(go);
        Ui.addNote(act, I18n.t("s1012","读完就能：码表页改收发频率、卫星页补星历、备份页整区存一份。"), 520);

        JPanel links = Ui.listCol();
        links.setAlignmentX(0.0f);
        links.add(Ui.entryRow(I18n.t("s0149","码表"), Radio.ready ? Radio.channels.size() + I18n.t("s0452"," 条信道") : I18n.t("s0164","读码表后可用"), "cps"));
        links.add(Box.createVerticalStrut(8));
        links.add(Ui.entryRow(I18n.t("s0165","卫星"), Radio.sats.isEmpty() ? I18n.t("s0166","星历与 TLE") : Radio.sats.size() + I18n.t("s0454"," 颗"), "sat"));
        links.add(Box.createVerticalStrut(8));
        links.add(Ui.entryRow(I18n.t("s0167","备份"), I18n.t("s0168","信道区 / custom"), "backup"));
        links.add(Box.createVerticalStrut(8));
        links.add(Ui.entryRow(I18n.t("s0169","固件"), I18n.t("s0170","七家镜像"), "firmware"));
        links.add(Box.createVerticalGlue());

        JPanel side = new JPanel(new BorderLayout());
        side.setOpaque(false);
        side.setPreferredSize(new Dimension(306, 100));
        side.setMaximumSize(new Dimension(306, Integer.MAX_VALUE));
        side.add((Component)links, "North");

        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(false);
        row.setAlignmentX(0.0f);
        row.setPreferredSize(new Dimension(100, 280));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
        row.add((Component)act, "Center");
        row.add((Component)side, "East");
        col.add(row);
        col.add(Box.createVerticalGlue());
        return col;
    }

    /** 码表页那颗「读取电台」：认得出来就一次读六张表，认不出来先整段识别再读。 */
    static void readByFam() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            page = "serial";
            Ui.refresh();
            return;
        }
        if (Radio.identified() && Radio.kind == OpenFw.KIND_OPENDMR) {
            Conn.readAll();
            return;
        }
        Ui.readCodeplug();
    }

    static JComponent channelsBody() {
        JPanel rows = Ui.listCol();
        if (Radio.channels.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0171","正在读，稍等…") : I18n.t("s0172","还没有信道<br>点上面「读取电台」")));
        } else {
            int n = 0;
            for (OpenFw.Ch ch : Radio.channels) {
                if (n++ >= 200) {
                    break;
                }
                rows.add(Ui.mdRow("ch:" + ch.number,
                        String.format("%3d  ", ch.number) + (ch.name.isEmpty() ? I18n.t("s0173","（未命名）") : ch.name) + (ch.dirty ? "  *" : ""),
                        Ui.mhz(ch.rxHz) + "  →  " + Ui.mhz(ch.txHz) + "   " + ch.modeName()));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        Btn plus = new Btn(I18n.t("s0174","＋ 新增"), Theme.inner(), Theme.txt(), false);
        plus.setPreferredSize(new Dimension(84, 32));
        plus.setMaximumSize(new Dimension(84, 32));
        plus.setEnabled(!Radio.busy && !Radio.channels.isEmpty());
        plus.addActionListener(actionEvent -> Ui.newChannel());
        JPanel left = Ui.listPane(I18n.t("s0137","信道"), Radio.ready ? Radio.channels.size() + I18n.t("s0455"," 条") : I18n.t("s0150","未读"),
                Radio.ready ? Theme.ok() : Theme.sub2(), Ui.toolsRow(plus), rows);

        JPanel right = Ui.listCol();
        right.add(Ui.channelsDetail());
        Ui.liveOn(right, Ui::channelsDetail);
        return Ui.splitBody(left, right);
    }

    /** 右栏：选中的那条信道（0.27 起点行只重画这一块）。 */
    static JComponent channelsDetail() {
        OpenFw.Ch hit = null;
        for (OpenFw.Ch ch : Radio.channels) {
            if (("ch:" + ch.number).equals(Ui.sel())) {
                hit = ch;
            }
        }
        final OpenFw.Ch selCh = hit;
        JPanel detail;
        if (selCh == null) {
            detail = Ui.cardPill(Radio.ready ? I18n.t("s0175","选一条信道") : I18n.t("s0176","还没读码表"), null, null);
            Ui.addNote(detail, Radio.ready
                    ? I18n.t("s0177","左边点一条，右栏列出它的接收、发射、模式、色码时隙、功率静噪和槽位；改名、改频率、删除都在右栏底部做。")
                    : I18n.t("s0178","点上面「读取电台」连电台读一遍。带 * 的行是改过还没写回去的。"), 520);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(selCh.name.isEmpty() ? I18n.t("s0173","（未命名）") : selCh.name + (selCh.dirty ? "  *" : ""),
                    I18n.t("s0456","第 ") + selCh.number + I18n.t("s0455"," 条"), selCh.dirty ? Theme.acc() : Theme.sub2());
            Ui.kvRow(detail, I18n.t("s1023","频率（收 / 发）"), Ui.mhz(selCh.rxHz) + " / " + Ui.mhz(selCh.txHz) + " MHz"
                    + (selCh.rxTone.isEmpty() ? "" : "  " + selCh.rxTone)
                    + (selCh.txTone.isEmpty() ? "" : " / " + selCh.txTone));
            Ui.kvRow(detail, I18n.t("s0181","模式"), selCh.modeName() + (OpenFw.digital(selCh.kind, selCh.mode) ? I18n.t("s0457","  ·  数字") : I18n.t("s0458","  ·  模拟")) + (selCh.wide ? I18n.t("s0459","  ·  宽带") : ""));
            Ui.kvRow(detail, I18n.t("s0182","色码 / 时隙"), "CC " + selCh.colour + "   ·   TS" + selCh.slot);
            Ui.kvRow(detail, I18n.t("s0183","功率 / 静噪"), selCh.power + "   ·   " + selCh.squelch);
            Ui.kvRow(detail, I18n.t("s0184","槽位"), "0x" + Integer.toHexString(selCh.addr) + (selCh.added ? I18n.t("s0460","   ·   待新增") : ""));
            String[] an = new String[]{I18n.t("s1019","关"), "APRS", I18n.t("s1020","文本"), I18n.t("s1021","APRS+文本")};
            Ui.kvRow(detail, "APRS", selCh.aprs > 0 ? I18n.t("s1017","上报号 ") + selCh.aprs : I18n.t("s1019","关"));
            Ui.kvRow(detail, "Talker Alias", selCh.aliasTs1 < 0 ? I18n.t("s1053", "这家固件没这个字段")
                    : "TS1 " + an[Math.max(0, Math.min(selCh.aliasTs1, 3))] + "   ·   TS2 " + an[Math.max(0, Math.min(selCh.aliasTs2, 3))]);
            Ui.addNote(detail, I18n.t("s0185","改完点「改这一条」，改过的行带 *；点上面「写入电台」只写带 * 的几条。"), 640);
            Btn bEdit = Ui.mdBtn(I18n.t("s0186","改这一条"), Theme.acc(), Color.WHITE, 104);
            bEdit.addActionListener(actionEvent -> Ui.editChannel(selCh));
            Btn bUp = Ui.mdBtn("↑", Theme.inner(), Theme.txt(), 46);
            bUp.addActionListener(actionEvent -> Conn.moveChannel(selCh, -1));
            Btn bDn = Ui.mdBtn("↓", Theme.inner(), Theme.txt(), 46);
            bDn.addActionListener(actionEvent -> Conn.moveChannel(selCh, 1));
            Btn bDel = Ui.mdBtn(I18n.t("s0187","删除"), Theme.red(), Color.WHITE, 62);
            bDel.addActionListener(actionEvent -> Ui.confirmDeleteChannel(selCh));
            Ui.detailActs(detail, bEdit, bUp, bDn, bDel);
        }
        return detail;
    }

    // ================= 码表页（0.26）：一页一条动线 =================
    // 读/写并排 → 六张表一排页签 → 点哪张在下面就改哪张。
    // 以前六张表各有自己的页头和「读」，读齐要来回点六次；现在只有一个「读电台」和一个「写入电台」。
    static JComponent codeplugPage() {
        JPanel top = Ui.listCol();
        JPanel headRight = new JPanel(new FlowLayout(2, 8, 4));
        headRight.setOpaque(false);
        headRight.add(new Pill(Radio.ready ? I18n.t("s1494","读于 ") + Radio.atText() : I18n.t("s0150","未读"),
                Radio.ready ? Theme.ok() : Theme.sub2()));
        Btn bMore = Ui.mdBtn(I18n.t("s1495","⋯ 更多"), Theme.inner(), Theme.txt(), 76);
        bMore.setEnabled(!Radio.busy);
        bMore.addActionListener(actionEvent -> Ui.codeplugMore());
        headRight.add(bMore);
        top.add(Ui.pageHead(I18n.t("s0149","码表"), headRight));
        top.add(Box.createVerticalStrut(10));

        // 读 / 写并排：同一个强调色、同一高度，只有「能不能点」区分（跟卫星页那一对同一个口径）
        Btn bRead = new Btn(Radio.busy ? I18n.t("s0161","正在读…") : I18n.t("s1505","读取电台"), Theme.acc(), Color.WHITE, false);
        bRead.setEnabled(!Radio.busy);
        bRead.setPreferredSize(new Dimension(10, 40));
        bRead.addActionListener(actionEvent -> Ui.readByFam());
        int dirtyCh = 0;
        for (OpenFw.Ch ch : Radio.channels) {
            if (ch.dirty) ++dirtyCh;
        }
        Btn bWrite = new Btn(Radio.busy ? I18n.t("s0189","正在写…")
                : (dirtyCh > 0 ? I18n.t("s0190","写入电台") + "  " + dirtyCh : I18n.t("s0190","写入电台")),
                Theme.acc(), Color.WHITE, false);
        bWrite.setEnabled(!Radio.busy && Radio.ready);
        bWrite.setPreferredSize(new Dimension(10, 40));
        bWrite.addActionListener(actionEvent -> Ui.writeBack());
        JPanel rw = new JPanel(new GridLayout(1, 2, 8, 0));
        rw.setOpaque(false);
        rw.setAlignmentX(0.0f);
        rw.setPreferredSize(new Dimension(100, 40));
        rw.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        rw.add(bRead);
        rw.add(bWrite);
        top.add(rw);

        JLabel cap = new JLabel(I18n.t("s1496","读＝六张表一次读完（信道 / 联系人 / 接收组 / 区域 / DTMF / APRS）；"
                + "写＝信道改动先存 App，点这一下才进电台，写前按这台固件重编译名字"));
        cap.setFont(F.of(0, 11));
        cap.setForeground(Theme.sub2());
        cap.setAlignmentX(0.0f);
        cap.setBorder(new EmptyBorder(6, 2, 0, 0));
        top.add(cap);
        top.add(Box.createVerticalStrut(10));
        top.add(Ui.mdTabs(Ui.cpsTab));

        JComponent body;
        switch (Ui.cpsTab) {
            case "zones": body = Ui.zonesBody(); break;
            case "contacts": body = Ui.contactsBody(); break;
            case "rxl": body = Ui.rxlBody(); break;
            case "dtmf": body = Ui.dtmfBody(); break;
            case "aprs": body = Ui.aprsBody(); break;
            default: body = Ui.channelsBody();
        }
        JPanel wrap = new JPanel(new BorderLayout(0, 12));
        wrap.setOpaque(false);
        wrap.setAlignmentX(0.0f);
        wrap.add(top, BorderLayout.NORTH);
        wrap.add(body, BorderLayout.CENTER);
        return wrap;
    }

    /** 码表页右上「⋯ 更多」：低频入口都收在这里，主区只留读 / 写两颗。 */
    static void codeplugMore() {
        String[] opts = new String[]{I18n.t("s1497","只重读这一张表"), I18n.t("s1355","CSV 包"), I18n.t("s1459","名字编码")};
        int n = JOptionPane.showOptionDialog(App.INST,
                I18n.t("s1498","这一张表的工具") + "\n\n" + I18n.t("s1499","这一台的字库编码：") + Text.nameKindText()
                        + (Radio.nameFixNote.isEmpty() ? "" : "\n" + I18n.t("s1500","上次重编译：") + Radio.nameFixNote),
                I18n.t("s1495","⋯ 更多"), -1, 3, null, opts, opts[0]);
        if (n == 0) {
            Ui.reReadTab();
        } else if (n == 1) {
            Ui.csvPackDialog();
        } else if (n == 2) {
            Ui.nameFixDialog();
        }
    }

    /** 只把当前这一张表重读一遍（整页「读电台」中途某张表失败时用）。 */
    static void reReadTab() {
        if (!Radio.ready) {
            Ui.readCodeplug();
            return;
        }
        switch (Ui.cpsTab) {
            case "zones": Conn.readZones(); break;
            case "contacts": Conn.readContacts(); break;
            case "rxl": Conn.readRxLists(); break;
            case "dtmf": Conn.readDtmf(); break;
            case "aprs": Conn.readAll(); break;
            default: Conn.readAll();
        }
    }

    // ================= 仿真报告（七家 × 八项，不插电台）=================
    static JComponent simPage() {
        Fw.load();
        List<FwSim.Row> all = FwSim.run(Fw.man);
        List<String> fams = new ArrayList<String>();
        for (FwSim.Row r : all) {
            if (!fams.contains(r.fam)) fams.add(r.fam);
        }
        JPanel rows = Ui.listCol();
        for (String f : fams) {
            int pass = 0, tot = 0, warn = 0;
            for (FwSim.Row r : all) {
                if (!r.fam.equals(f)) continue;
                tot++;
                if (r.level == 0) pass++;
                if (r.level == 1) warn++;
            }
            rows.add(Ui.mdRow("sim:" + f, Fw.label(f),
                    pass + "/" + tot + I18n.t("s1115"," 通过") + (warn > 0 ? "   ·   " + I18n.t("s1116","注意 ") + warn : "")));
        }
        JPanel left = Ui.listPane(I18n.t("s1054", "七家仿真"), all.size() + I18n.t("s1117"," 项检查"),
                FwSim.count(all, 2) == 0 ? Theme.ok() : Theme.red(), null, rows);

        String selFam = null;
        String k = Ui.sel();
        if (k != null && k.startsWith("sim:")) selFam = k.substring(4);
        if (selFam == null || !fams.contains(selFam)) selFam = fams.isEmpty() ? null : fams.get(0);

        JPanel detail;
        if (selFam == null) {
            detail = Ui.cardPill(I18n.t("s1118","没有清单"), null, null);
            Ui.addNote(detail, I18n.t("s1119","jar 里没读到 assets/firmware/catalog.json"), 520);
            detail.add(Box.createVerticalGlue());
        } else {
            int pass = 0, tot = 0;
            for (FwSim.Row r : all) {
                if (!r.fam.equals(selFam)) continue;
                tot++;
                if (r.level == 0) pass++;
            }
            detail = Ui.cardPill(Fw.label(selFam), pass + " / " + tot, pass == tot ? Theme.ok() : Theme.acc());
            for (FwSim.Row r : all) {
                if (!r.fam.equals(selFam)) continue;
                String mark = r.level == 0 ? "✓  " : r.level == 1 ? "!  " : "✗  ";
                Ui.kvRow(detail, mark + r.check, r.note);
            }
            Ui.addNote(detail, I18n.t("s1120","逐项只看协议层和离线实测；真机能不能点亮，得插上电台刷一次才算。"), 640);
        }

        JPanel rightCol = Ui.listCol();
        rightCol.add(detail);
        rightCol.add(Box.createVerticalGlue());

        int fail = FwSim.count(all, 2), warn = FwSim.count(all, 1), pass = FwSim.count(all, 0);
        Btn bRun = Ui.mdBtn(I18n.t("s1057", "跑一遍仿真"), Theme.inner(), Theme.txt(), 104);
        bRun.addActionListener(actionEvent -> {
            Ser.log(I18n.t("s1058", "通过 ") + pass + I18n.t("s1059", " · 注意 ") + warn + I18n.t("s1060", " · 失败 ") + fail);
            Ui.refresh();
        });
        JPanel headRight = new JPanel(new FlowLayout(2, 8, 4));
        headRight.setOpaque(false);
        headRight.add(new Pill(pass + " / " + all.size(), fail == 0 ? Theme.ok() : Theme.red()));
        headRight.add(bRun);

        JPanel wrap = new JPanel(new BorderLayout(0, 14));
        wrap.setOpaque(false);
        wrap.setAlignmentX(0.0f);
        JPanel top = Ui.listCol();
        top.add(Ui.pageHead(I18n.t("s1121","仿真报告"), headRight));
        wrap.add(top, BorderLayout.NORTH);
        wrap.add(Ui.splitBody(left, rightCol), BorderLayout.CENTER);
        return wrap;
    }

    // ================= APRS 台站（码表页里的一个页签，不单独成页）=================
    static JComponent aprsBody() {
        JPanel rows = Ui.listCol();
        List<String[]> list = Radio.aprs;
        if (list.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0171","正在读，稍等…")
                    : (Radio.aprsNote.isEmpty() ? I18n.t("s1065","电台里没建 APRS 台站") : Radio.aprsNote)));
        } else {
            for (String[] r : list) {
                rows.add(Ui.mdRow("ap:" + r[0],
                        String.format("%2s  ", r[0]) + r[1] + "-" + r[2],
                        r[5] + r[6] + "   " + (r[8].isEmpty() ? I18n.t("s1093","频率跟信道") : r[8] + " MHz")
                                + (r[11].isEmpty() ? "" : "   " + r[11] + ", " + r[12])));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        Btn plus = new Btn(I18n.t("s1069","＋ 新建"), Theme.inner(), Theme.txt(), false);
        plus.setPreferredSize(new Dimension(84, 32));
        plus.setMaximumSize(new Dimension(84, 32));
        plus.setEnabled(!Radio.busy);
        plus.addActionListener(actionEvent -> Ui.editAprs(Ui.freeAprsSlot(), null));
        JPanel left = Ui.listPane("APRS", Radio.ready ? list.size() + I18n.t("s0455"," 条") : I18n.t("s0150","未读"),
                Radio.ready && !list.isEmpty() ? Theme.ok() : Theme.sub2(), Ui.toolsRow(plus), rows);

        String[] hit = null;
        for (String[] r : list) {
            if (("ap:" + r[0]).equals(Ui.sel())) hit = r;
        }
        final String[] sel = hit;
        JPanel detail;
        if (sel == null) {
            detail = Ui.cardPill(Radio.ready ? I18n.t("s1087","选一条台站") : I18n.t("s1089","还没读码表"), null, null);
            Ui.addNote(detail, Radio.ready
                    ? I18n.t("s1088","左边点一条，右栏列出它的呼号、中继路径、符号、注释、信标频率和定位；改和新建都在这里做。这一块只在 OpenDMR 系固件上有。")
                    : I18n.t("s0178","点上面「读取电台」连电台读一遍。带 * 的行是改过还没写回去的。"), 520);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(sel[1] + "-" + sel[2], I18n.t("s1070","APRS 台站") + " " + sel[0], Theme.acc());
            Ui.kvRow(detail, I18n.t("s1073","中继路径"), (sel[3].isEmpty() ? I18n.t("s1094","直发") : sel[3])
                    + (sel[4].isEmpty() ? "" : "  →  " + sel[4]));
            Ui.kvRow(detail, I18n.t("s1074","符号"), sel[5] + sel[6]);
            Ui.kvRow(detail, I18n.t("s1075","注释"), sel[7].isEmpty() ? "—" : sel[7]);
            Ui.kvRow(detail, I18n.t("s1076","信标频率"), sel[8].isEmpty() ? I18n.t("s1093","频率跟信道") : sel[8] + " MHz");
            Ui.kvRow(detail, I18n.t("s1082","纬度 / 经度"), (sel[11].isEmpty() || sel[12].isEmpty())
                    ? I18n.t("s1095","没写坐标") : sel[11] + "   /   " + sel[12]);
            StringBuilder fl = new StringBuilder();
            if ("Yes".equals(sel[9])) fl.append(I18n.t("s1078","300 波特")).append("   ");
            if ("Yes".equals(sel[10])) fl.append(I18n.t("s1077","固定位置")).append("   ");
            if ("Yes".equals(sel[13])) fl.append(I18n.t("s1079","发 QSY")).append("   ");
            if ("Yes".equals(sel[14])) fl.append(I18n.t("s1080","监听")).append("   ");
            fl.append(I18n.t("s1081","模糊")).append(" ").append(sel[15]);
            Ui.kvRow(detail, I18n.t("s1096","开关"), fl.toString().trim());
            Btn bEdit = Ui.mdBtn(I18n.t("s1084","改这一条"), Theme.acc(), Color.WHITE, 104);
            bEdit.addActionListener(actionEvent -> Ui.editAprs(Integer.parseInt(sel[0]), sel));
            Ui.detailActs(detail, bEdit);
        }

        JPanel rightCol = Ui.listCol();
        rightCol.add(detail);
        rightCol.add(Box.createVerticalGlue());

        return Ui.splitBody(left, rightCol);
    }

    /** 1..8 里第一个没建的槽。 */
    static int freeAprsSlot() {
        for (int k = 1; k <= OpenFw.APRS_MAX; k++) {
            boolean used = false;
            for (String[] r : Radio.aprs) {
                if (String.valueOf(k).equals(r[0])) used = true;
            }
            if (!used) return k;
        }
        return 1;
    }

    static void editAprs(int slot, String[] row) {
        OpenFw.Aprs a = OpenFw.aprsOf(row);
        JPanel jPanel = new JPanel(new GridLayout(0, 2, 10, 8));
        JTextField fName = new JTextField(a.name);
        JTextField fSsid = new JTextField(String.valueOf(a.ssid));
        JTextField fP1 = new JTextField(a.path1);
        JTextField fP2 = new JTextField(a.path2);
        JComboBox<String> fTbl = new JComboBox<String>(new String[]{"/", "\\"});
        fTbl.setSelectedIndex("\\".equals(a.iconTable) ? 1 : 0);
        JTextField fIcon = new JTextField(a.icon);
        JTextField fCmt = new JTextField(a.comment);
        JTextField fBeacon = new JTextField(a.beaconMhz);
        JTextField fLat = new JTextField(Double.isNaN(a.lat) ? "" : String.format(Locale.US, "%.4f", a.lat));
        JTextField fLon = new JTextField(Double.isNaN(a.lon) ? "" : String.format(Locale.US, "%.4f", a.lon));
        JCheckBox c300 = new JCheckBox(I18n.t("s1078","300 波特"), a.b300);
        JCheckBox cFix = new JCheckBox(I18n.t("s1077","固定位置"), a.fixed);
        JCheckBox cQsy = new JCheckBox(I18n.t("s1079","发 QSY"), a.qsy);
        JCheckBox cLis = new JCheckBox(I18n.t("s1080","监听"), a.listen);
        JComboBox<String> fVague = new JComboBox<String>(new String[]{"0", "1", "2", "3", "4", "5", "6", "7"});
        fVague.setSelectedIndex(Math.max(0, Math.min(a.vague, 7)));
        jPanel.add(new JLabel(I18n.t("s1071","名字")));
        jPanel.add(fName);
        jPanel.add(new JLabel("SSID"));
        jPanel.add(fSsid);
        jPanel.add(new JLabel(I18n.t("s1073","中继路径") + " 1"));
        jPanel.add(fP1);
        jPanel.add(new JLabel(I18n.t("s1073","中继路径") + " 2"));
        jPanel.add(fP2);
        jPanel.add(new JLabel(I18n.t("s1099","符号表")));
        jPanel.add(fTbl);
        jPanel.add(new JLabel(I18n.t("s1074","符号")));
        jPanel.add(fIcon);
        jPanel.add(new JLabel(I18n.t("s1075","注释")));
        jPanel.add(fCmt);
        jPanel.add(new JLabel(I18n.t("s1076","信标频率（MHz，空 = 用信道）")));
        jPanel.add(fBeacon);
        jPanel.add(new JLabel(I18n.t("s1081","位置模糊档")));
        jPanel.add(fVague);
        jPanel.add(c300);
        jPanel.add(cFix);
        jPanel.add(cQsy);
        jPanel.add(cLis);
        jPanel.add(new JLabel(I18n.t("s1082","纬度")));
        jPanel.add(fLat);
        jPanel.add(new JLabel(I18n.t("s1083","经度")));
        jPanel.add(fLon);
        int n = JOptionPane.showConfirmDialog(App.INST, jPanel,
                I18n.t("s1070","APRS 台站") + " " + slot + I18n.t("s1097","（名字 ≤ 8 字、注释 ≤ 24 字）"), 2, -1);
        if (n != 0) return;
        a.name = fName.getText().trim();
        a.ssid = (int) Ui.numOr(fSsid.getText(), 0);
        a.path1 = fP1.getText().trim();
        a.path2 = fP2.getText().trim();
        a.iconTable = fTbl.getSelectedIndex() == 1 ? "\\" : "/";
        a.icon = fIcon.getText().trim();
        a.comment = fCmt.getText().trim();
        a.beaconMhz = fBeacon.getText().trim();
        a.b300 = c300.isSelected();
        a.fixed = cFix.isSelected();
        a.qsy = cQsy.isSelected();
        a.listen = cLis.isSelected();
        a.vague = fVague.getSelectedIndex();
        a.lat = Ui.numOr(fLat.getText().trim(), Double.NaN);
        a.lon = Ui.numOr(fLon.getText().trim(), Double.NaN);
        if (a.name.isEmpty()) {
            Ui.alert(I18n.t("s1098","名字不能空"));
            return;
        }
        if (a.name.length() > 8) {
            Ui.alert(I18n.t("s1090","名字最多 8 个字符"));
            return;
        }
        if (a.comment.length() > 24) {
            Ui.alert(I18n.t("s1091","注释最多 24 个字符"));
            return;
        }
        Conn.writeAprs(slot, a);
    }

    static double numOr(String v, double dflt) {
        try {
            return Double.parseDouble(v.trim());
        } catch (Throwable throwable) {
            return dflt;
        }
    }

    static String joinInts(int[] nArray) {
        return Ui.joinInts(nArray, nArray.length);
    }

    static String joinInts(int[] nArray, int n) {
        StringBuilder stringBuilder = new StringBuilder();
        int n2 = Math.min(nArray.length, n);
        for (int i = 0; i < n2; ++i) {
            stringBuilder.append(i == 0 ? "" : ",").append(nArray[i]);
        }
        if (nArray.length > n2) {
            stringBuilder.append("…");
        }
        return stringBuilder.toString();
    }

    static int[] parseInts(String string) {
        if (string == null || string.trim().isEmpty()) {
            return new int[0];
        }
        ArrayList<Integer> arrayList = new ArrayList<Integer>();
        String[] objectArray = string.split("[,，\\s]+");
        int n = objectArray.length;
        for (int i = 0; i < n; ++i) {
            String string2 = objectArray[i];
            if (string2.trim().isEmpty()) continue;
            try {
                arrayList.add(Integer.parseInt(string2.trim()));
                continue;
            }
            catch (NumberFormatException numberFormatException) {
                return null;
            }
        }
        int[] nArray = new int[arrayList.size()];
        for (n = 0; n < nArray.length; ++n) {
            nArray[n] = (Integer)arrayList.get(n);
        }
        return nArray;
    }

    static JComponent zonesBody() {
        JPanel rows = Ui.listCol();
        if (Radio.zones.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0161","正在读…") : I18n.t("s0192","还没读区域表<br>点上面「读」")));
        } else {
            for (Cps.Zone z : Radio.zones) {
                String nm = z.name == null || z.name.trim().isEmpty() ? I18n.t("s0461","区域 ") + (z.index + 1) : z.name;
                rows.add(Ui.mdRow("zn:" + z.index, nm, I18n.t("s0456","第 ") + (z.index + 1) + I18n.t("s0462"," 个  ·  ") + z.channels.length + I18n.t("s0452"," 条信道")));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        Btn add = Ui.mdBtn(I18n.t("s0194","＋ 新建"), Theme.acc(), Color.WHITE, 84);
        add.setEnabled(!Radio.busy && Radio.ready);
        add.addActionListener(actionEvent -> Conn.newZone());
        JPanel left = Ui.listPane(I18n.t("s0138","区域"), Radio.zones.isEmpty() ? I18n.t("s0150","未读") : Radio.zones.size() + I18n.t("s0463"," 个"),
                Radio.zones.isEmpty() ? Theme.sub2() : Theme.ok(), Ui.toolsRow(add), rows);

        Cps.Zone hit = null;
        for (Cps.Zone z : Radio.zones) {
            if (("zn:" + z.index).equals(Ui.sel())) {
                hit = z;
            }
        }
        final Cps.Zone selZ = hit;
        JPanel detail;
        if (selZ == null) {
            detail = Ui.cardPill(I18n.t("s0195","选一个区域"), null, null);
            Ui.addNote(detail, I18n.t("s0196","左边点一个区，右栏列出它挂的信道序号；「改」改名字和成员，「删」把这条 176 字节记录清空、位图清零。"), 560);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(selZ.name == null || selZ.name.trim().isEmpty() ? I18n.t("s0461","区域 ") + (selZ.index + 1) : selZ.name,
                    I18n.t("s0456","第 ") + (selZ.index + 1) + I18n.t("s0463"," 个"), Theme.sub2());
            Ui.kvRow(detail, I18n.t("s0197","成员数"), selZ.channels.length + I18n.t("s0464"," 条（最多 80）"));
            Ui.kvRow(detail, I18n.t("s0137","信道"), selZ.channels.length == 0 ? I18n.t("s0198","空区") : Ui.joinInts(selZ.channels, 10));
            Ui.kvRow(detail, I18n.t("s0184","槽位"), "0x" + Integer.toHexString(selZ.addr));
            Ui.addNote(detail, I18n.t("s0199","一个区最多挂 80 条信道；新建挑位图第一个空格并置位。删除把这条 176 字节记录写 0xFF、位图清零，删掉就得重编。"), 470);
            Btn bEdit = Ui.mdBtn(I18n.t("s0200","改名字 / 成员"), Theme.acc(), Color.WHITE, 132);
            bEdit.addActionListener(actionEvent -> Ui.editZone(selZ));
            Btn bDel = Ui.mdBtn(I18n.t("s0201","删除这个区"), Theme.red(), Color.WHITE, 108);
            bDel.addActionListener(actionEvent -> Conn.deleteZone(selZ));
            Ui.detailActs(detail, bEdit, bDel);
        }
        return Ui.splitBody(left, detail);
    }

    static void editZone(Cps.Zone zone) {
        JPanel jPanel = new JPanel(new GridLayout(0, 1, 0, 7));
        JTextField jTextField = new JTextField(zone.name);
        JTextField jTextField2 = new JTextField(Ui.joinInts(zone.channels));
        jPanel.add(new JLabel(I18n.t("s0202","名字")));
        jPanel.add(jTextField);
        jPanel.add(new JLabel(I18n.t("s0203","成员：信道序号，逗号分隔（最多 80 条）")));
        jPanel.add(jTextField2);
        int n = JOptionPane.showConfirmDialog(App.INST, jPanel, I18n.t("s0044","区域「") + (String)(zone.name.isEmpty() ? I18n.t("s0461","区域 ") + (zone.index + 1) : zone.name) + "」", 2, -1);
        if (n != 0) {
            return;
        }
        int[] nArray = Ui.parseInts(jTextField2.getText());
        if (nArray == null) {
            Ui.alert(I18n.t("s0204","成员只填数字，用逗号分开"));
            return;
        }
        Conn.saveZone(zone, jTextField.getText(), nArray);
    }



    static JComponent contactsBody() {
        JPanel rows = Ui.listCol();
        if (Radio.contacts.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0205","正在读（1024 条 · 六趟）…") : I18n.t("s0206","还没读联系人表<br>点上面「读」")));
        } else {
            for (Cps.Contact c : Radio.contacts) {
                rows.add(Ui.mdRow("ct:" + c.index, c.name.isEmpty() ? I18n.t("s0173","（未命名）") : c.name,
                        c.id + "  ·  " + c.typeName() + "  ·  " + c.tsText()));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        Btn add = Ui.mdBtn(I18n.t("s0194","＋ 新建"), Theme.acc(), Color.WHITE, 84);
        add.setEnabled(!Radio.busy && Radio.ready);
        add.addActionListener(actionEvent -> Conn.newContact());
        JPanel left = Ui.listPane(I18n.t("s0139","联系人"), Radio.contacts.isEmpty() ? I18n.t("s0150","未读") : Radio.contacts.size() + I18n.t("s0463"," 个"),
                Radio.contacts.isEmpty() ? Theme.sub2() : Theme.ok(), Ui.toolsRow(add), rows);

        JPanel right = Ui.listCol();
        right.add(Ui.contactsDetail());
        Ui.liveOn(right, Ui::contactsDetail);
        return Ui.splitBody(left, right);
    }

    /** 右栏：选中的那个联系人（0.27 起点行只重画这一块）。 */
    static JComponent contactsDetail() {
        Cps.Contact hit = null;
        for (Cps.Contact c : Radio.contacts) {
            if (("ct:" + c.index).equals(Ui.sel())) {
                hit = c;
            }
        }
        final Cps.Contact selC = hit;
        JPanel detail;
        if (selC == null) {
            detail = Ui.cardPill(I18n.t("s0207","选一个联系人"), null, null);
            Ui.addNote(detail, I18n.t("s0208","左边点一条，右栏列出呼号 / 号码 / 类型 / 时隙；「改」改这几个字段，「删」整条 24 字节写 0xFF。"), 560);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(selC.name.isEmpty() ? I18n.t("s0173","（未命名）") : selC.name, I18n.t("s0456","第 ") + (selC.index + 1) + I18n.t("s0455"," 条"), Theme.sub2());
            Ui.kvRow(detail, I18n.t("s0209","呼号 / 名字"), selC.name.isEmpty() ? I18n.t("s0173","（未命名）") : selC.name);
            Ui.kvRow(detail, I18n.t("s0210","号码（DMR ID）"), String.valueOf(selC.id));
            Ui.kvRow(detail, I18n.t("s0211","类型"), selC.typeName());
            Ui.kvRow(detail, I18n.t("s0212","时隙"), selC.tsText());
            Ui.kvRow(detail, I18n.t("s0184","槽位"), I18n.t("s0456","第 ") + (selC.index + 1) + I18n.t("s0465"," 条  ·  0x") + Integer.toHexString(selC.addr));
            Ui.addNote(detail, I18n.t("s0213","24 字节一条，名字首字节 0xFF 就是空槽；新建挑第一个空槽。删除整条写 0xFF，删掉就得重填。"), 470);
            Btn bEdit = Ui.mdBtn(I18n.t("s0186","改这一条"), Theme.acc(), Color.WHITE, 110);
            bEdit.addActionListener(actionEvent -> Ui.editContact(selC));
            Btn bDel = Ui.mdBtn(I18n.t("s0187","删除"), Theme.red(), Color.WHITE, 66);
            bDel.addActionListener(actionEvent -> Conn.deleteContact(selC));
            Ui.detailActs(detail, bEdit, bDel);
        }
        return detail;
    }

    static void editContact(Cps.Contact contact) {
        JPanel jPanel = new JPanel(new GridLayout(0, 1, 0, 7));
        JTextField jTextField = new JTextField(contact.name);
        JTextField jTextField2 = new JTextField(String.valueOf(contact.id));
        JComboBox<String> jComboBox = new JComboBox<String>(Cps.Contact.TYPES);
        jComboBox.setSelectedIndex(Math.max(0, Math.min(contact.type, 2)));
        JComboBox<String> jComboBox2 = new JComboBox<String>(new String[]{I18n.t("s0214","不指定"), "TS1", "TS2"});
        jComboBox2.setSelectedIndex(Math.max(0, Math.min(contact.ts, 2)));
        jPanel.add(new JLabel(I18n.t("s0215","名字 / 呼号")));
        jPanel.add(jTextField);
        jPanel.add(new JLabel(I18n.t("s0216","号码（DMR ID，最长 8 位）")));
        jPanel.add(jTextField2);
        jPanel.add(new JLabel(I18n.t("s0211","类型")));
        jPanel.add(jComboBox);
        jPanel.add(new JLabel(I18n.t("s0212","时隙")));
        jPanel.add(jComboBox2);
        int n = JOptionPane.showConfirmDialog(App.INST, jPanel, I18n.t("s0466","联系人第 ") + (contact.index + 1) + I18n.t("s0455"," 条"), 2, -1);
        if (n != 0) {
            return;
        }
        Conn.saveContact(contact, jTextField.getText(), jTextField2.getText(), jComboBox.getSelectedIndex(), jComboBox2.getSelectedIndex());
    }

    static JComponent rxlBody() {
        JPanel rows = Ui.listCol();
        if (Radio.rxLists.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0161","正在读…") : I18n.t("s0217","还没读接收组表<br>点上面「读」")));
        } else {
            for (Cps.RxList l : Radio.rxLists) {
                rows.add(Ui.mdRow("rx:" + l.index, l.name.isEmpty() ? I18n.t("s0467","接收组 ") + (l.index + 1) : l.name,
                        I18n.t("s0456","第 ") + (l.index + 1) + I18n.t("s0462"," 个  ·  ") + l.contacts.length + I18n.t("s0468"," 个联系人")));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        Btn add = Ui.mdBtn(I18n.t("s0194","＋ 新建"), Theme.acc(), Color.WHITE, 84);
        add.setEnabled(!Radio.busy && Radio.ready);
        add.addActionListener(actionEvent -> Conn.newRxList());
        JPanel left = Ui.listPane(I18n.t("s0140","接收组"), Radio.rxLists.isEmpty() ? I18n.t("s0150","未读") : Radio.rxLists.size() + I18n.t("s0463"," 个"),
                Radio.rxLists.isEmpty() ? Theme.sub2() : Theme.ok(), Ui.toolsRow(add), rows);

        Cps.RxList hit = null;
        for (Cps.RxList l : Radio.rxLists) {
            if (("rx:" + l.index).equals(Ui.sel())) {
                hit = l;
            }
        }
        final Cps.RxList selL = hit;
        JPanel detail;
        if (selL == null) {
            detail = Ui.cardPill(I18n.t("s0218","选一个接收组"), null, null);
            Ui.addNote(detail, I18n.t("s0219","左边点一个组，右栏列出它挂的联系人序号；「改」改名字和成员，「删」记录写 0xFF、计数写 0。"), 560);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(selL.name.isEmpty() ? I18n.t("s0467","接收组 ") + (selL.index + 1) : selL.name,
                    I18n.t("s0456","第 ") + (selL.index + 1) + I18n.t("s0463"," 个"), Theme.sub2());
            Ui.kvRow(detail, I18n.t("s0197","成员数"), selL.contacts.length + I18n.t("s0469"," 个（最多 32）"));
            Ui.kvRow(detail, I18n.t("s0139","联系人"), selL.contacts.length == 0 ? I18n.t("s0220","空组") : Ui.joinInts(selL.contacts, 10));
            Ui.kvRow(detail, I18n.t("s0184","槽位"), "0x" + Integer.toHexString(selL.addr));
            Ui.addNote(detail, I18n.t("s0221","76 条 × 80 字节，每条最多挂 32 个联系人。信道里的「接收组号」就是这里的序号；删除写 0xFF、计数写 0。"), 470);
            Btn bEdit = Ui.mdBtn(I18n.t("s0200","改名字 / 成员"), Theme.acc(), Color.WHITE, 132);
            bEdit.addActionListener(actionEvent -> Ui.editRxList(selL));
            Btn bDel = Ui.mdBtn(I18n.t("s0222","删除这个组"), Theme.red(), Color.WHITE, 108);
            bDel.addActionListener(actionEvent -> Conn.deleteRxList(selL));
            Ui.detailActs(detail, bEdit, bDel);
        }
        return Ui.splitBody(left, detail);
    }

    static void editRxList(Cps.RxList rxList) {
        JPanel jPanel = new JPanel(new GridLayout(0, 1, 0, 7));
        JTextField jTextField = new JTextField(rxList.name);
        JTextField jTextField2 = new JTextField(Ui.joinInts(rxList.contacts));
        jPanel.add(new JLabel(I18n.t("s0202","名字")));
        jPanel.add(jTextField);
        jPanel.add(new JLabel(I18n.t("s0223","成员：联系人序号，逗号分隔（最多 32 个）")));
        jPanel.add(jTextField2);
        int n = JOptionPane.showConfirmDialog(App.INST, jPanel, I18n.t("s0046","接收组「") + (String)(rxList.name.isEmpty() ? I18n.t("s0467","接收组 ") + (rxList.index + 1) : rxList.name) + "」", 2, -1);
        if (n != 0) {
            return;
        }
        int[] nArray = Ui.parseInts(jTextField2.getText());
        if (nArray == null) {
            Ui.alert(I18n.t("s0204","成员只填数字，用逗号分开"));
            return;
        }
        Conn.saveRxList(rxList, jTextField.getText(), nArray);
    }

    static JComponent dtmfBody() {
        JPanel rows = Ui.listCol();
        if (Radio.dtmf.isEmpty()) {
            rows.add(Ui.mdEmpty(Radio.busy ? I18n.t("s0161","正在读…") : I18n.t("s0224","还没读 DTMF 码表<br>点上面「读」")));
        } else {
            for (Cps.Dtmf d : Radio.dtmf) {
                rows.add(Ui.mdRow("df:" + d.index, d.name.isEmpty() ? I18n.t("s0173","（未命名）") : d.name,
                        I18n.t("s0470","数码 ") + d.code + I18n.t("s0471","  ·  第 ") + (d.index + 1) + I18n.t("s0455"," 条")));
                rows.add(Box.createVerticalStrut(4));
            }
        }
        JPanel left = Ui.listPane(I18n.t("s0225","DTMF 码表"), Radio.dtmf.isEmpty() ? I18n.t("s0150","未读") : Radio.dtmf.size() + I18n.t("s0455"," 条"),
                Radio.dtmf.isEmpty() ? Theme.sub2() : Theme.ok(), null, rows);

        Cps.Dtmf hit = null;
        for (Cps.Dtmf d : Radio.dtmf) {
            if (("df:" + d.index).equals(Ui.sel())) {
                hit = d;
            }
        }
        final Cps.Dtmf selD = hit;
        JPanel detail;
        if (selD == null) {
            detail = Ui.cardPill(I18n.t("s0226","选一条 DTMF"), null, null);
            Ui.addNote(detail, I18n.t("s0227","左边点一条，右栏列出名字和数码；「改」改两个字段，「删」整条 32 字节写 0xFF。"), 560);
            detail.add(Box.createVerticalGlue());
        } else {
            detail = Ui.cardPill(selD.name.isEmpty() ? I18n.t("s0173","（未命名）") : selD.name, I18n.t("s0456","第 ") + (selD.index + 1) + I18n.t("s0455"," 条"), Theme.sub2());
            Ui.kvRow(detail, I18n.t("s0202","名字"), selD.name.isEmpty() ? I18n.t("s0173","（未命名）") : selD.name);
            Ui.kvRow(detail, I18n.t("s0228","数码"), selD.code.isEmpty() ? I18n.t("s0229","（空）") : selD.code);
            Ui.kvRow(detail, I18n.t("s0184","槽位"), I18n.t("s0456","第 ") + (selD.index + 1) + I18n.t("s0465"," 条  ·  0x") + Integer.toHexString(selD.addr));
            Ui.addNote(detail, I18n.t("s0230","63 条 × 32 字节，在 ecu 段 +0x2F88。一条 = 名字 16 字节 + 最多 16 位数码（0-9 A-D * #）。"), 470);
            Btn bEdit = Ui.mdBtn(I18n.t("s0186","改这一条"), Theme.acc(), Color.WHITE, 110);
            bEdit.addActionListener(actionEvent -> Ui.editDtmf(selD));
            Btn bDel = Ui.mdBtn(I18n.t("s0187","删除"), Theme.red(), Color.WHITE, 66);
            bDel.addActionListener(actionEvent -> Conn.deleteDtmf(selD));
            Ui.detailActs(detail, bEdit, bDel);
        }
        return Ui.splitBody(left, detail);
    }

    static void editDtmf(Cps.Dtmf dtmf) {
        JPanel jPanel = new JPanel(new GridLayout(0, 1, 0, 7));
        JTextField jTextField = new JTextField(dtmf.name);
        JTextField jTextField2 = new JTextField(dtmf.code);
        jPanel.add(new JLabel(I18n.t("s0202","名字")));
        jPanel.add(jTextField);
        jPanel.add(new JLabel(I18n.t("s0231","数码：0-9 A-D * #，最多 16 位")));
        jPanel.add(jTextField2);
        int n = JOptionPane.showConfirmDialog(App.INST, jPanel, I18n.t("s0472","DTMF 第 ") + (dtmf.index + 1) + I18n.t("s0455"," 条"), 2, -1);
        if (n != 0) {
            return;
        }
        Conn.saveDtmf(dtmf, jTextField.getText(), jTextField2.getText());
    }

    static boolean editChannel(OpenFw.Ch ch) {
        int n;
        JPanel jPanel = new JPanel(new GridLayout(0, 2, 10, 7));
        JTextField jTextField = new JTextField(ch.name);
        JTextField jTextField2 = new JTextField(String.format(Locale.US, "%.4f", (double)ch.rxHz / 1000000.0));
        JTextField jTextField3 = new JTextField(String.format(Locale.US, "%.4f", (double)ch.txHz / 1000000.0));
        String[] stringArray = OpenFw.modes(ch.kind);
        JComboBox<String> jComboBox = new JComboBox<String>(stringArray);
        jComboBox.setSelectedIndex(Math.max(0, Math.min(ch.mode, stringArray.length - 1)));
        JTextField jTextField4 = new JTextField(String.valueOf(ch.colour));
        JComboBox<String> jComboBox2 = new JComboBox<String>(new String[]{"1", "2"});
        jComboBox2.setSelectedIndex(ch.slot == 2 ? 1 : 0);
        JTextField jTextField5 = new JTextField(String.valueOf(ch.power));
        JTextField jAp = new JTextField(String.valueOf(ch.aprs));
        String[] aliasNames = new String[]{I18n.t("s1019","关"), "APRS", I18n.t("s1020","文本"), I18n.t("s1021","APRS+文本")};
        JComboBox<String> jAlias1 = new JComboBox<String>(aliasNames);
        jAlias1.setSelectedIndex(Math.max(0, Math.min(ch.aliasTs1, 3)));
        JComboBox<String> jAlias2 = new JComboBox<String>(aliasNames);
        jAlias2.setSelectedIndex(Math.max(0, Math.min(ch.aliasTs2, 3)));
        boolean hasAlias = ch.aliasTs1 >= 0;
        jAlias1.setEnabled(hasAlias);
        jAlias2.setEnabled(hasAlias);
        jPanel.add(new JLabel(I18n.t("s0202","名字")));
        jPanel.add(jTextField);
        jPanel.add(new JLabel(I18n.t("s0232","收（MHz）")));
        jPanel.add(jTextField2);
        jPanel.add(new JLabel(I18n.t("s0233","发（MHz）")));
        jPanel.add(jTextField3);
        jPanel.add(new JLabel(I18n.t("s0181","模式")));
        jPanel.add(jComboBox);
        jPanel.add(new JLabel(I18n.t("s0234","色码 0–15")));
        jPanel.add(jTextField4);
        jPanel.add(new JLabel(I18n.t("s0212","时隙")));
        jPanel.add(jComboBox2);
        jPanel.add(new JLabel(I18n.t("s0235","功率 0–255")));
        jPanel.add(jTextField5);
        jPanel.add(new JLabel(I18n.t("s1014","APRS 上报号（0 = 不用）")));
        jPanel.add(jAp);
        jPanel.add(new JLabel(I18n.t("s1015","Talker Alias · TS1")));
        jPanel.add(jAlias1);
        jPanel.add(new JLabel(I18n.t("s1016","Talker Alias · TS2")));
        jPanel.add(jAlias2);
        if (!hasAlias) {
            jPanel.add(new JLabel(I18n.t("s1053", "这家固件没这个字段")));
            jPanel.add(new JLabel(""));
        }
        int n2 = JOptionPane.showConfirmDialog(App.INST, jPanel, I18n.t("s0456","第 ") + ch.number + I18n.t("s0473"," 条 · 0x") + Integer.toHexString(ch.addr), 2, -1);
        if (n2 != 0) {
            return false;
        }
        try {
            n = Integer.parseInt(jTextField5.getText().trim());
        }
        catch (NumberFormatException numberFormatException) {
            Ui.alert(I18n.t("s0236","功率要填数字"));
            return false;
        }
        int apN = ch.aprs;
        if (!jAp.getText().trim().isEmpty()) {
            try {
                apN = Integer.parseInt(jAp.getText().trim());
            }
            catch (NumberFormatException numberFormatException) {
                Ui.alert(I18n.t("s1022","APRS 上报号要填数字（0–255，0 = 不用）"));
                return false;
            }
        }
        String string = OpenFw.applyFull(ch, jTextField.getText(), jTextField2.getText(), jTextField3.getText(), jComboBox.getSelectedIndex(), jTextField4.getText(), jComboBox2.getSelectedIndex() + 1, ch.wide, ch.rxTone, ch.txTone, n, ch.squelch, ch.tot, ch.rxOnly, ch.allSkip, ch.zoneSkip, ch.vox, ch.contact, ch.rxList, apN, jAlias1.getSelectedIndex(), jAlias2.getSelectedIndex());
        if (string != null) {
            Ui.alert(string);
            return false;
        }
        ch.dirty = true;
        Ser.log(I18n.t("s0474","改好第 ") + ch.number + I18n.t("s0475"," 条（还没写电台）：") + ch.name + "  " + Ui.mhz(ch.rxHz) + " / " + Ui.mhz(ch.txHz) + "  " + ch.modeName());
        Ui.refresh();
        return true;
    }

    static void newChannel() {
        int n;
        if (Radio.channels.isEmpty()) {
            Ui.alert(I18n.t("s0141","先读一次码表"));
            return;
        }
        HashSet<Integer> hashSet = new HashSet<Integer>();
        for (OpenFw.Ch c0 : Radio.channels) {
            hashSet.add(c0.number);
        }
        for (n = 1; n <= 1024 && hashSet.contains(n); ++n) {
        }
        if (n > 1024) {
            Ui.alert(I18n.t("s0237","1–1024 号都占满了，没有空槽"));
            return;
        }
        OpenFw.Ch ch2 = new OpenFw.Ch();
        ch2.kind = Radio.kind;
        ch2.number = n;
        ch2.addr = Radio.base + OpenFw.channelAddr(n);
        Arrays.fill(ch2.raw, (byte)-1);
        ch2.name = I18n.t("s0238","新信道");
        ch2.rxHz = 145500000;
        ch2.txHz = 145500000;
        ch2.slot = 1;
        if (!Ui.editChannel(ch2)) {
            return;
        }
        ch2.added = true;
        Radio.channels.add(ch2);
        Ser.log(I18n.t("s0476","新加一条待写：第 ") + n + I18n.t("s0477"," 号「") + ch2.name + I18n.t("s0239","」，点「写回电台」才落盘"));
        Ui.refresh();
    }

    // ================= 卫星页（0.26）：读 / 写并排 → 点一颗就改一颗 =================
    static JComponent satellitePage() {
        JPanel left = Ui.listCol();
        JPanel right = Ui.listCol();

        JPanel top = Ui.listCol();
        JPanel headRight = new JPanel(new FlowLayout(2, 8, 4));
        headRight.setOpaque(false);
        headRight.add(new Pill(Radio.identified() ? Radio.versionText() : I18n.t("s0145","还没连"),
                Radio.identified() ? Theme.ok() : Theme.sub2()));
        top.add(Ui.pageHead(I18n.t("s0261","卫星星历"), headRight));
        top.add(Box.createVerticalStrut(10));

        Btn bRead = new Btn(Radio.busy ? I18n.t("s0161","正在读…") : I18n.t("s1505","读取电台"), Theme.acc(), Color.WHITE, false);
        bRead.setEnabled(!Radio.busy);
        bRead.setPreferredSize(new Dimension(10, 40));
        bRead.addActionListener(actionEvent -> {
            if (Ser.ensureOpen()) {
                Conn.readSats();
            } else {
                page = "serial";
                Ui.refresh();
            }
        });
        String wl = satSel.isEmpty() ? I18n.t("s1506","写入电台")
                : I18n.t("s1507","写入 ") + satSel.size() + I18n.t("s1508"," 颗到电台");
        Btn bW = new Btn(Radio.busy ? I18n.t("s0189","正在写…") : wl, Theme.acc(), Color.WHITE, false);
        bW.setEnabled(!Radio.busy && !satSel.isEmpty());
        bW.setPreferredSize(new Dimension(10, 40));
        bW.addActionListener(actionEvent -> Ui.writePickedSats());
        JPanel rw = new JPanel(new GridLayout(1, 2, 8, 0));
        rw.setOpaque(false);
        rw.setAlignmentX(0.0f);
        rw.setPreferredSize(new Dimension(100, 40));
        rw.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        rw.add(bRead);
        rw.add(bW);
        top.add(rw);

        JLabel cap = new JLabel(I18n.t("s1509","读＝把电台里现在装着的那几颗连收发、亚音、信标频率一起读回来；"
                + "写＝先把星历块存一份，只写内容真变了的那几个扇区，写完回读逐字节核对"));
        cap.setFont(F.of(0, 11));
        cap.setForeground(Theme.sub2());
        cap.setAlignmentX(0.0f);
        cap.setBorder(new EmptyBorder(6, 2, 0, 0));
        top.add(cap);

        // ① 电台里这几颗：以电台为准，一行一颗，点一行右边就是那颗的编辑卡
        int n = Radio.sats.size();
        JPanel listCard = Ui.cardPill(I18n.t("s1510","电台里这几颗"),
                n > 0 ? n + I18n.t("s0454"," 颗") : I18n.t("s0150","未读"),
                n > 0 ? Theme.ok() : Theme.sub2());
        listCard.setPreferredSize(new Dimension(Ui.LIST_W, 470));
        if (n == 0) {
            Ui.addNote(listCard, Radio.busy ? I18n.t("s0171","正在读，稍等…")
                    : (Radio.satNote.isEmpty() ? I18n.t("s0257","点上面「读取电台」") : Radio.satNote), 440);
            listCard.add(Box.createVerticalGlue());
        } else {
            JPanel rows = new JPanel();
            rows.setOpaque(false);
            rows.setLayout(new BoxLayout(rows, 1));
            int k = 0;
            for (Satellite.InRadio sat : Radio.sats) {
                final int idx = k++;
                boolean on = Ui.isSel("sat:" + idx);
                RoundPanel rp = new RoundPanel(on ? Theme.tint(Theme.acc()) : Theme.inner(), 10);
                rp.setLayout(new BorderLayout(8, 0));
                rp.setBorder(new EmptyBorder(8, 10, 8, 10));
                rp.setAlignmentX(0.0f);
                rp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
                rp.setPreferredSize(new Dimension(100, 46));
                JLabel nm = new JLabel((idx + 1) + "  "
                        + (sat.name == null || sat.name.trim().isEmpty() ? I18n.t("s0173","（未命名）") : sat.name.trim()));
                nm.setFont(F.of(0, 13));
                nm.setForeground(Theme.txt());
                rp.add((Component) nm, "West");
                String hz = sat.rxHz > 0
                        ? String.format(Locale.US, "%.4f / %.4f", (double) sat.rxHz / 1000000.0, (double) sat.txHz / 1000000.0)
                        : "—";
                JLabel hzL = new JLabel(hz);
                hzL.setFont(new Font("Consolas", 0, 12));
                hzL.setForeground(Theme.sub());
                rp.add((Component) hzL, "Center");
                if (sat.aprsRxHz > 0) {
                    rp.add((Component) new Pill("APRS", Theme.acc()), "East");
                }
                Ui.clickable(rp, () -> Ui.pick("sat:" + idx));
                // 0.27：选中态就地翻底色，不再整页重建
                Ui.liveRows.add(new LiveRow("sat:" + idx, sel -> {
                    rp.bg = Theme.tint(sel.booleanValue() ? Theme.acc() : Theme.inner());
                    rp.repaint();
                }));
                rows.add(rp);
                rows.add(Box.createVerticalStrut(5));
            }
            JScrollPane sp = new JScrollPane(rows);
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setHorizontalScrollBarPolicy(31);
            sp.setVerticalScrollBarPolicy(20);
            sp.getVerticalScrollBar().setUnitIncrement(18);
            sp.setAlignmentX(0.0f);
            sp.setPreferredSize(new Dimension(100, 380));
            sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
            listCard.add(sp);
        }
        left.add(listCard);
        left.add(Box.createVerticalGlue());

        // ② 右：选中那一颗的编辑卡（点「改这一颗」改收发 / 亚音 / 信标，确定就写这一条）
        JPanel selBox = Ui.listCol();
        selBox.add(Ui.satDetailCard());
        Ui.liveOn(selBox, Ui::satDetailCard);
        right.add(selBox);

        // ③ 星历与工具：一行一个入口，不再一堆按钮挤在一张卡里
        JPanel tools = Ui.cardPill(I18n.t("s1517","星历与工具"), null, null);
        // 0.30：第一行就是在网取星历——点整行联网取一次，点右边「换源」换来源（和手机 2.34.4 同一套）
        tools.add(Ui.satFetchRow());
        tools.add(Box.createVerticalStrut(6));
        tools.add(Ui.rowBtn(I18n.t("s0252","导入 .tle 文件"), I18n.t("s1518","本地文件 · 逐颗问频率"), null, () -> Ui.pickTleFile()));
        tools.add(Box.createVerticalStrut(6));
        tools.add(Ui.rowBtn(I18n.t("s0253","粘贴 TLE 文本"), I18n.t("s1519","三行一组，可以多组"), null, () -> Ui.pasteTle()));
        tools.add(Box.createVerticalStrut(6));
        tools.add(Ui.rowBtn(I18n.t("s1520","待写清单"),
                satTle.isEmpty() ? I18n.t("s0249","还没导入 TLE")
                        : satTle.size() + I18n.t("s0479"," 颗 · 勾了 ") + satSel.size() + I18n.t("s0454"," 颗"),
                null, () -> Ui.alert(I18n.t("s1521","勾选就在下面那张列表里点方框；一点「写入 N 颗到电台」就按勾的写。"))));
        if (!satTle.isEmpty()) {
            JPanel rows2 = new JPanel();
            rows2.setOpaque(false);
            rows2.setLayout(new BoxLayout(rows2, 1));
            for (Satellite.Record rec : satTle) {
                int[] f = Conn.freqFor(rec);
                JCheckBox cb = new JCheckBox(rec.name + "   " + rec.catalogId + "   "
                        + String.format(Locale.US, "%.4f", (double) f[0] / 1000000.0));
                cb.setOpaque(false);
                cb.setFont(F.of(0, 12));
                cb.setForeground(Theme.txt());
                cb.setAlignmentX(0.0f);
                cb.setSelected(satSel.contains(Ui.keyOf(rec)));
                cb.addActionListener(arg_0 -> Ui.toggleSat(cb, rec, arg_0));
                rows2.add(cb);
                rows2.add(Box.createVerticalStrut(3));
            }
            JScrollPane sp2 = new JScrollPane(rows2);
            sp2.setBorder(null);
            sp2.setOpaque(false);
            sp2.getViewport().setOpaque(false);
            sp2.setHorizontalScrollBarPolicy(31);
            sp2.setPreferredSize(new Dimension(100, 150));
            sp2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 176));
            tools.add(sp2);
        }
        right.add(tools);
        right.add(Box.createVerticalGlue());

        JPanel wrap = new JPanel(new BorderLayout(0, 12));
        wrap.setOpaque(false);
        wrap.setAlignmentX(0.0f);
        wrap.add(top, BorderLayout.NORTH);
        wrap.add((Component) Ui.twoCols(left, right), "Center");
        return wrap;
    }

    /** 卫星页右栏：选中那颗的编辑卡（0.27 起点行只重画这一块）。 */
    static JComponent satDetailCard() {
        Satellite.InRadio selSat = null;
        String key = Ui.sel();
        if (key.startsWith("sat:")) {
            try {
                int i = Integer.parseInt(key.substring(4));
                if (i >= 0 && i < Radio.sats.size()) selSat = Radio.sats.get(i);
            } catch (Exception exception) {
                // 键坏了就当没选
            }
        }
        if (selSat == null) {
            JPanel hint = Ui.cardPill(I18n.t("s1511","选一颗卫星"), null, null);
            Ui.addNote(hint, I18n.t("s1512","左边点一颗，右栏就成了它的编辑卡：接收 / 发射频率、亚音、信标频率都能改，"
                    + "改完点「写这一颗」只动这一条的频率，名字和两行星历一个字节都不碰。"), 440);
            hint.add(Box.createVerticalGlue());
            return hint;
        }
        final Satellite.InRadio sat = selSat;
        final int idx = Radio.sats.indexOf(sat);
        JPanel d = Ui.cardPill((sat.name == null || sat.name.trim().isEmpty() ? I18n.t("s0173","（未命名）") : sat.name.trim()),
                I18n.t("s0456","第 ") + (idx + 1) + I18n.t("s0454"," 颗"), Theme.acc());
        Ui.kvRow(d, I18n.t("s1513","接收频率"), sat.rxHz > 0 ? String.format(Locale.US, "%.5f MHz", (double) sat.rxHz / 1000000.0) : "—");
        Ui.kvRow(d, I18n.t("s1514","发射频率"), sat.txHz > 0 ? String.format(Locale.US, "%.5f MHz", (double) sat.txHz / 1000000.0) : "—");
        Ui.kvRow(d, I18n.t("s0180","亚音"), sat.toneTenths > 0 ? String.format(Locale.US, "%.1f Hz", (double) sat.toneTenths / 10.0) : I18n.t("s0197","无"));
        Ui.kvRow(d, I18n.t("s1076","信标频率"), sat.aprsRxHz > 0 ? String.format(Locale.US, "%.5f MHz", (double) sat.aprsRxHz / 1000000.0) : I18n.t("s0197","无"));
        Ui.addNote(d, I18n.t("s1515","「改这一颗」只改这一条的频率 / 亚音 / 信标频率：按 4 KB 扇区写，只写变了的扇区，写完回读逐字节核对；整块的星历不会被洗掉。"), 440);
        Btn bEdit = Ui.mdBtn(I18n.t("s1516","改这一颗"), Theme.acc(), Color.WHITE, 110);
        bEdit.setEnabled(!Radio.busy);
        bEdit.addActionListener(actionEvent -> Ui.editSat(idx));
        Ui.detailActs(d, bEdit);
        return d;
    }

    /** 改一颗卫星：收 / 发 / 亚音 / 信标频率，确定就写这一条（名字与星历不动）。 */
    static void editSat(int idx) {
        if (idx < 0 || idx >= Radio.sats.size()) {
            return;
        }
        Satellite.InRadio sat = Radio.sats.get(idx);
        JPanel p = new JPanel(new GridLayout(0, 2, 10, 8));
        JTextField fRx = new JTextField(sat.rxHz > 0 ? String.format(Locale.US, "%.5f", (double) sat.rxHz / 1000000.0) : "");
        JTextField fTx = new JTextField(sat.txHz > 0 ? String.format(Locale.US, "%.5f", (double) sat.txHz / 1000000.0) : "");
        JTextField fTone = new JTextField(sat.toneTenths > 0 ? String.format(Locale.US, "%.1f", (double) sat.toneTenths / 10.0) : "");
        JTextField fAprs = new JTextField(sat.aprsRxHz > 0 ? String.format(Locale.US, "%.5f", (double) sat.aprsRxHz / 1000000.0) : "");
        p.add(new JLabel(I18n.t("s1513","接收频率") + "（MHz）"));
        p.add(fRx);
        p.add(new JLabel(I18n.t("s1514","发射频率") + "（MHz）"));
        p.add(fTx);
        p.add(new JLabel(I18n.t("s0180","亚音") + "（Hz，留空 = 无）"));
        p.add(fTone);
        p.add(new JLabel(I18n.t("s1076","信标频率") + "（MHz，留空 = 无）"));
        p.add(fAprs);
        int r = JOptionPane.showConfirmDialog(App.INST, p,
                I18n.t("s1516","改这一颗") + " · " + (idx + 1) + " " + (sat.name == null ? "" : sat.name), 2);
        if (r != 0) {
            return;
        }
        int rx = Ui.hzOf(fRx.getText());
        int tx = Ui.hzOf(fTx.getText());
        int ap = Ui.hzOf(fAprs.getText());
        if (rx <= 0) {
            Ui.alert(I18n.t("s1522","接收频率要填，例如 145.800"));
            return;
        }
        if (tx <= 0) {
            tx = rx;
        }
        int tone = 0;
        String ts = fTone.getText().trim();
        if (!ts.isEmpty()) {
            try {
                tone = (int) Math.round(Double.parseDouble(ts.replace(",", ".")) * 10.0);
            } catch (Exception exception) {
                Ui.alert(I18n.t("s1523","亚音要填数字，例如 67.0；没有就留空"));
                return;
            }
        }
        Conn.writeSatFreq(idx, rx, tx, tone, Math.max(0, ap), Math.max(0, ap));
    }

    /** "145.800" / "145,8" 这种填法都认，返回 Hz；填不出来返回 -1。 */
    static int hzOf(String s) {
        if (s == null) {
            return -1;
        }
        String t = s.trim().replace(",", ".");
        if (t.isEmpty()) {
            return -1;
        }
        try {
            double v = Double.parseDouble(t);
            if (v <= 0 || v > 2000) {
                return -1;
            }
            return (int) Math.round(v * 1000000.0);
        } catch (Exception exception) {
            return -1;
        }
    }

    static boolean named(OpenFw.Ch ch) {
        return ch.name != null && !ch.name.trim().isEmpty();
    }

    static void applyOrder() {
        ArrayList<Integer> arrayList = new ArrayList<Integer>();
        HashSet<Integer> hashSet = new HashSet<Integer>();
        for (OpenFw.Ch object : Radio.channels) {
            if (object.number <= 0 || !Ui.named(object) || !hashSet.add(object.number)) continue;
            arrayList.add(object.number);
        }
        Collections.sort(arrayList);
        int n = 0;
        for (OpenFw.Ch ch : Radio.channels) {
            int n2;
            if (!Ui.named(ch) || n >= arrayList.size()) continue;
            ch.number = n2 = ((Integer)arrayList.get(n++)).intValue();
            ch.addr = Radio.base + OpenFw.channelAddr(n2);
            ch.dirty = true;
        }
        if (!arrayList.isEmpty()) {
            Ser.log(I18n.t("s0262","顺序改了：") + arrayList.get(0) + "–" + arrayList.get(arrayList.size() - 1) + I18n.t("s0481"," 号已按新顺序重排，点「写回电台」才真正生效"));
        }
        Ui.refresh();
    }

    static void confirmDeleteChannel(OpenFw.Ch ch) {
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0482","删掉第 ") + ch.number + I18n.t("s0483"," 条「") + ch.name + I18n.t("s0263","」？\n\n· 先把这个 bank 位图里那一位清 0（回读核对）\n· 再把这条 56 字节记录整条写 FF（回读核对）\n· 删完不能撤销，但别的信道序号不会动"), I18n.t("s0055","确认删除"), 2, 2);
        if (n != 0) {
            return;
        }
        Conn.eraseChannel(ch);
    }

    static int keyOf(Satellite.Record record) {
        if (record.catalogId > 0) {
            return record.catalogId;
        }
        return record.name == null ? 0 : record.name.hashCode();
    }

    static void pickTleFile() {
        JFileChooser jFileChooser = new JFileChooser();
        jFileChooser.setDialogTitle(I18n.t("s0264","选 TLE 文件"));
        jFileChooser.setFileFilter(new FileNameExtensionFilter(I18n.t("s0265","TLE / 文本 (*.tle, *.txt)"), "tle", "txt"));
        if (jFileChooser.showOpenDialog(App.INST) != 0) {
            return;
        }
        try {
            String string = new String(Files.readAllBytes(jFileChooser.getSelectedFile().toPath()), StandardCharsets.UTF_8);
            Ui.loadTle(string);
        }
        catch (Exception exception) {
            Ui.alert(I18n.t("s0266","读文件失败：") + exception.getMessage());
        }
    }

    static void pasteTle() {
        JTextArea jTextArea = new JTextArea(14, 62);
        jTextArea.setFont(new Font("Consolas", 0, 12));
        int n = JOptionPane.showConfirmDialog(App.INST, new JScrollPane(jTextArea), I18n.t("s0267","粘贴 TLE：名称 / 1 行 / 2 行，可以多组"), 2, -1);
        if (n != 0) {
            return;
        }
        Ui.loadTle(jTextArea.getText());
    }

    // ---------- 0.30：在线拉取星历 + 换源（和手机 2.34.4 同一套口径，设置与勾选都落盘） ----------
    static Preferences satPref() {
        return Preferences.userNodeForPackage(Ui.class);
    }

    /** 0=默认三源轮流 1=AMSAT 优先 2=只用自定义网址（不回退别家） 3=不联网。 */
    static int satSrcKind() {
        try {
            return satPref().getInt("satSrcKind", 0);
        } catch (Throwable throwable) {
            return 0;
        }
    }

    static String satSrcUrl() {
        try {
            String string = satPref().get("satSrcUrl", "");
            return string == null ? "" : string;
        } catch (Throwable throwable) {
            return "";
        }
    }

    static void satSrcSet(int n, String string) {
        try {
            satPref().putInt("satSrcKind", n);
            satPref().put("satSrcUrl", string == null ? "" : string);
        } catch (Throwable throwable) {
            // 存不进去也不影响这次用
        }
    }

    /** 行里显示的那几个字：来源简称。 */
    static String satSrcShort() {
        switch (Ui.satSrcKind()) {
            case 1: return "AMSAT nasabare";
            case 3: return I18n.t("s1539","只用导入的 .tle");
            case 2: {
                String string = Ui.satSrcUrl();
                if (string.isEmpty()) return I18n.t("s1545","自定义网址");
                try {
                    String string2 = new URI(string).getHost();
                    return string2 == null ? string : string2;
                } catch (Throwable throwable) {
                    return string;
                }
            }
            default: return "CelesTrak amateur";
        }
    }

    static String satSrcLine() {
        return I18n.t("s1547","星历来源") + "：" + Ui.satSrcShort() + "\n"
                + I18n.t("s1549","点这一行联网取一次，取到的按上次勾选留着");
    }

    /** 「在线拉取星历」这一行：点整行联网取一次，右边「换源」胶囊换来源。 */
    static JPanel satFetchRow() {
        RoundPanel rp = new RoundPanel(Theme.inner(), 10);
        rp.setLayout(new BorderLayout(10, 0));
        rp.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, 1));
        JLabel t = new JLabel(I18n.t("s1537","在线拉取星历"));
        t.setFont(F.of(0, 13));
        t.setForeground(Theme.txt());
        t.setAlignmentX(0.0f);
        txt.add(t);
        for (String line : Ui.satSrcLine().split("\n")) {
            JLabel s = new JLabel(line);
            s.setFont(F.of(0, 11));
            s.setForeground(Theme.sub2());
            s.setAlignmentX(0.0f);
            txt.add(Box.createVerticalStrut(2));
            txt.add(s);
        }
        rp.add(txt, BorderLayout.CENTER);
        RoundPanel pill = new RoundPanel(Theme.card(), 12);
        pill.setLayout(new BorderLayout());
        pill.setBorder(new EmptyBorder(4, 10, 4, 10));
        JLabel pl = new JLabel(I18n.t("s1538","换源"));
        pl.setFont(F.of(1, 12));
        pl.setForeground(Theme.acc());
        pill.add(pl, BorderLayout.CENTER);
        pill.setCursor(new Cursor(12));
        pill.addMouseListener(new MouseAdapter(){

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                Ui.satSrcPick();
            }
        });
        rp.add(pill, BorderLayout.EAST);
        rp.setAlignmentX(0.0f);
        rp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 86));
        rp.setPreferredSize(new Dimension(100, 86));
        rp.setCursor(new Cursor(12));
        rp.addMouseListener(new MouseAdapter(){

            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                Ui.satFetchOnline();
            }
        });
        return rp;
    }

    static volatile boolean satNetBusy = false;

    static void satFetchOnline() {
        int n = Ui.satSrcKind();
        if (n == 3) {
            Ser.log(I18n.t("s1540","来源设成「只用导入的 .tle」，这次不联网；要联网就去「换源」改回来"));
            Ui.alert(I18n.t("s1540","来源设成「只用导入的 .tle」，这次不联网；要联网就去「换源」改回来"));
            return;
        }
        if (Ui.satNetBusy) {
            return;
        }
        Ui.satNetBusy = true;
        Ser.log(I18n.t("s1541","正在联网取星历…"));
        new Thread(() -> {
            ArrayList<String> arrayList = new ArrayList<String>();
            String cel = "https://celestrak.org/NORAD/elements/gp.php?GROUP=amateur&FORMAT=tle";
            String ams = "https://www.amsat.org/tle/current/nasabare.txt";
            if (n == 2) {
                String string = Ui.satSrcUrl();
                if (!string.isEmpty()) arrayList.add(string);
            } else if (n == 1) {
                arrayList.add(ams);
                arrayList.add(cel);
            } else {
                arrayList.add(cel);
                arrayList.add(ams);
            }
            List<Satellite.Record> got = null;
            String err = "";
            for (String url : arrayList) {
                try {
                    String text = Remote.fetchText(url, 12000, 25000);
                    List<Satellite.Record> list = Satellite.parseTle(text);
                    if (!list.isEmpty()) {
                        got = list;
                        Ser.log("✔ " + url + " · " + list.size() + I18n.t("s0454"," 颗"));
                        break;
                    }
                    err = I18n.t("s0268","没解析出 TLE。要标准三行一组：名称 / 1 行 / 2 行。");
                } catch (Throwable throwable) {
                    err = String.valueOf(throwable.getMessage());
                    Ser.log("✘ " + url + " · " + err);
                }
            }
            final List<Satellite.Record> done = got;
            final String lastErr = err;
            SwingUtilities.invokeLater(() -> {
                Ui.satNetBusy = false;
                if (done == null) {
                    Ser.log(I18n.t("s1542","网络没取到星历，上次那份留着不动"));
                    Ui.alert(I18n.t("s1542","网络没取到星历，上次那份留着不动") + "\n" + (lastErr == null ? "" : lastErr));
                    return;
                }
                Ui.adoptTle(done);
            });
        }, "dm32-tle").start();
    }

    /** 联网取回来的星历接上：勾选按「上次勾的」恢复，找不到的新列表才补勾。 */
    static void adoptTle(List<Satellite.Record> list) {
        Set<Integer> keep = new HashSet<Integer>(Ui.satPickLoad());
        if (keep.isEmpty()) keep = new HashSet<Integer>(Ui.satSel);
        satTle = list;
        satSel.clear();
        for (Satellite.Record record : list) {
            int k = Ui.keyOf(record);
            if (keep.contains(k)) satSel.add(k);
        }
        if (satSel.isEmpty()) {
            for (Satellite.Record record : list) {
                satSel.add(Ui.keyOf(record));
            }
        }
        Ui.satPickSave();
        Ser.log(I18n.t("s1551","取到") + " " + list.size() + " " + I18n.t("s1552","颗星历，勾选按上次的留着"));
        Ui.refresh();
    }

    /** 勾过的按 key 存一串（| 分隔），关机不丢。 */
    static Set<Integer> satPickLoad() {
        HashSet<Integer> hashSet = new HashSet<Integer>();
        try {
            String string = Ui.satPref().get("satSel", "");
            if (string != null && !string.isEmpty()) {
                for (String s : string.split("\\|")) {
                    try {
                        hashSet.add(Integer.valueOf(s));
                    } catch (Throwable throwable) {
                        // 坏值跳过
                    }
                }
            }
        } catch (Throwable throwable) {
            // 读不到就当没记过
        }
        return hashSet;
    }

    static void satPickSave() {
        try {
            StringBuilder b = new StringBuilder();
            for (Integer k : satSel) {
                if (b.length() > 0) b.append('|');
                b.append(k);
            }
            Ui.satPref().put("satSel", b.toString());
        } catch (Throwable throwable) {
            // 存不进去不影响这次
        }
    }

    /** 换源：四项单选 + 自定义网址，确定后存盘；自定义网址必须是 https:// 开头。 */
    static void satSrcPick() {
        final JRadioButton r0 = new JRadioButton(I18n.t("s1543","CelesTrak amateur（默认，三源轮流）"));
        final JRadioButton r1 = new JRadioButton(I18n.t("s1544","AMSAT nasabare 优先，CelesTrak 兜底"));
        final JRadioButton r2 = new JRadioButton(I18n.t("s1545","自定义网址"));
        final JRadioButton r3 = new JRadioButton(I18n.t("s1546","只用导入的 .tle（不联网）"));
        ButtonGroup group = new ButtonGroup();
        for (JRadioButton rb : new JRadioButton[]{r0, r1, r2, r3}) {
            rb.setOpaque(false);
            rb.setFont(F.of(0, 12));
            rb.setForeground(Theme.txt());
            group.add(rb);
        }
        int kind = Ui.satSrcKind();
        (kind == 1 ? r1 : kind == 2 ? r2 : kind == 3 ? r3 : r0).setSelected(true);
        final JTextField tf = new JTextField(Ui.satSrcUrl());
        tf.setFont(F.of(0, 12));
        tf.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        tf.setPreferredSize(new Dimension(360, 28));
        JLabel tip = new JLabel(I18n.t("s1550","要以 https:// 开头的完整地址"));
        tip.setFont(F.of(0, 11));
        tip.setForeground(Theme.sub2());
        tip.setAlignmentX(0.0f);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, 1));
        box.add(r0);
        box.add(Box.createVerticalStrut(2));
        box.add(r1);
        box.add(Box.createVerticalStrut(2));
        box.add(r2);
        box.add(Box.createVerticalStrut(4));
        box.add(tf);
        box.add(tip);
        box.add(Box.createVerticalStrut(6));
        box.add(r3);
        int n = JOptionPane.showConfirmDialog(App.INST, box, I18n.t("s1547","星历来源"), 2);
        if (n != 0) {
            return;
        }
        String url = tf.getText().trim();
        int picked = r1.isSelected() ? 1 : r2.isSelected() ? 2 : r3.isSelected() ? 3 : 0;
        if (picked == 2 && (!url.startsWith("https://") || url.length() < 12)) {
            Ui.alert(I18n.t("s1550","要以 https:// 开头的完整地址"));
            return;
        }
        Ui.satSrcSet(picked, url);
        Ser.log(I18n.t("s1548","星历来源 →") + " " + Ui.satSrcShort());
        Ui.refresh();
    }

    static void loadTle(String string) {
        try {
            List<Satellite.Record> list = Satellite.parseTle(string);
            if (list.isEmpty()) {
                Ui.alert(I18n.t("s0268","没解析出 TLE。要标准三行一组：名称 / 1 行 / 2 行。"));
                return;
            }
            satTle = list;
            satSel.clear();
            for (Satellite.Record record : list) {
                satSel.add(Ui.keyOf(record));
            }
            Ui.satPickSave();
            Ser.log(I18n.t("s0484","解析出 ") + list.size() + I18n.t("s0485"," 颗 TLE，默认全勾上"));
            Ui.refresh();
        }
        catch (Throwable throwable) {
            Ui.alert(I18n.t("s0269","解析失败：") + throwable.getMessage());
        }
    }

    static void writePickedSats() {
        ArrayList<Satellite.Record> arrayList = new ArrayList<Satellite.Record>();
        for (Satellite.Record record : satTle) {
            if (!satSel.contains(Ui.keyOf(record))) continue;
            arrayList.add(record);
        }
        if (arrayList.isEmpty()) {
            Ui.alert(I18n.t("s0270","一颗都没勾"));
            return;
        }
        if (arrayList.size() > 25) {
            Ui.alert(I18n.t("s0486","一次最多写 25 颗，现在勾了 ") + arrayList.size() + I18n.t("s0487"," 颗，先去几个勾"));
            return;
        }
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0488","把 ") + arrayList.size() + I18n.t("s0489"," 颗星历写进电台？\n\n· 先把电台里旧的星历块存一份到 backup\\\n· 只写内容真变了的那几个 4 KB 扇区\n· 写完回读逐字节核对"), I18n.t("s0271","确认写星历"), 2);
        if (n != 0) {
            return;
        }
        Conn.writeSats(arrayList);
    }

    // ================= 0.28：备份三样 + 我的备份（对齐手机版那套） =================
    /** 「我的备份」里选中的那个文件名；空 = 没选。 */
    static String backSel = "";

    static JComponent backupPage() {
        JPanel left = Ui.column();
        JPanel right = Ui.column();

        JPanel three = Ui.card(I18n.t("s2301", "备份三样"));
        Ui.addRow(three, I18n.t("s2302", "整机"), I18n.t("s2303", "整片 1 MB（含引导程序），装成一个 .zip"),
                I18n.t("s0275", "可备"), Theme.ok());
        Ui.addRow(three, I18n.t("s2304", "程序区"), I18n.t("s2305", "0x0C000–0xFFFFF · 976 KB"),
                I18n.t("s0275", "可备"), Theme.ok());
        Ui.addRow(three, I18n.t("s2306", "码表"), I18n.t("s2307", "0x00000–0x07FFF · 32 KB"),
                I18n.t("s0275", "可备"), Theme.ok());
        Btn bWhole = new Btn(Radio.busy ? I18n.t("s2309", "正在备份…") : I18n.t("s2308", "备份整机（1 MB）"),
                Theme.acc(), Color.WHITE, false);
        bWhole.setAlignmentX(0.0f);
        bWhole.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        bWhole.setEnabled(!Radio.busy);
        bWhole.addActionListener(actionEvent -> Back.saveWhole());
        Btn bProg = new Btn(I18n.t("s2312", "程序区"), Theme.inner(), Theme.txt(), false);
        bProg.setPreferredSize(new Dimension(10, 38));
        bProg.setEnabled(!Radio.busy);
        bProg.addActionListener(actionEvent -> Back.save(I18n.t("s2304", "程序区"), 1, 0xC000, 0x100000 - 0xC000));
        Btn bCp = new Btn(I18n.t("s2313", "码表 32 KB"), Theme.inner(), Theme.txt(), false);
        bCp.setPreferredSize(new Dimension(10, 38));
        bCp.setEnabled(!Radio.busy);
        bCp.addActionListener(actionEvent -> Back.save(I18n.t("s2306", "码表"), 1, 0, 32768));
        three.add(Box.createVerticalStrut(10));
        three.add(bWhole);
        three.add(Box.createVerticalStrut(8));
        three.add(Ui.pairRow(bProg, bCp));
        Ui.addNote(three, I18n.t("s2314", "存到「桌面\\DM32-PC\\backup\\」，文件名带时间戳。备份是纯读，不动电台一个字节。"
                + "整机那份写回去能把刷坏的电台救回来（引导程序也一起）。"), 330);
        left.add(three);
        left.add(Box.createVerticalGlue());

        JPanel mine = Ui.cardPill(I18n.t("s2310", "我的备份"), null, null);
        File[] fs = Back.list();
        if (fs.length == 0) {
            Ui.addNote(mine, I18n.t("s2311", "这个文件夹里还没有备份。左边点一下「备份整机」或「码表 32 KB」就有了。"), 330);
        } else {
            JPanel rows = new JPanel();
            rows.setOpaque(false);
            rows.setLayout(new BoxLayout(rows, 1));
            rows.setAlignmentX(0.0f);
            for (int i = 0; i < Math.min(fs.length, 7); i++) {
                rows.add(Ui.backRow(fs[i]));
            }
            JScrollPane sp = new JScrollPane(rows);
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setAlignmentX(0.0f);
            int rh = Math.min(fs.length, 7) * 44;
            sp.setPreferredSize(new Dimension(100, rh));
            sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, rh));
            mine.add(sp);
        }
        mine.add(Box.createVerticalStrut(12));
        File sel = Ui.backSelected();
        String where = sel == null ? I18n.t("s2262", "还没选") : I18n.t("s2315", "落点 ") + Back.placeText(sel);
        JPanel selWrap = new JPanel(new BorderLayout());
        selWrap.setOpaque(false);
        selWrap.setAlignmentX(0.0f);
        selWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        selWrap.setPreferredSize(new Dimension(100, 34));
        RoundPanel info = new RoundPanel(Theme.inner(), 8);
        info.setLayout(new BorderLayout(10, 0));
        info.setBorder(new EmptyBorder(7, 12, 7, 12));
        JLabel infoKey = new JLabel(I18n.t("s2316", "选中的这份"));
        infoKey.setFont(F.of(0, 12));
        infoKey.setForeground(Theme.sub2());
        info.add(infoKey, "West");
        JLabel infoVal = new JLabel(where);
        infoVal.setFont(F.of(0, 12));
        infoVal.setForeground(sel == null ? Theme.sub2() : Theme.txt());
        info.add(infoVal, "East");
        selWrap.add(info);
        mine.add(selWrap);
        Btn bRestore = new Btn(I18n.t("s2317", "写回电台"), Theme.red(), Color.WHITE, false);
        bRestore.setPreferredSize(new Dimension(10, 38));
        bRestore.setEnabled(!Radio.busy && sel != null);
        bRestore.addActionListener(actionEvent -> Ui.confirmRestore());
        Btn bDel = new Btn(I18n.t("s2318", "删除"), Theme.inner(), Theme.txt(), false);
        bDel.setPreferredSize(new Dimension(10, 38));
        bDel.setEnabled(sel != null);
        bDel.addActionListener(actionEvent -> Ui.confirmDeleteBackup());
        mine.add(Box.createVerticalStrut(10));
        mine.add(Ui.pairRow(bRestore, bDel));
        Ui.addNote(mine, I18n.t("s2319", "写回按文件名判落点：整机 → 0x0（解 zip 里的 .bin）、程序区 → 0xC000、码表 / custom data → 0x0 / 0x20000。"
                + "只按 4 KB 整块写，长度不对直接拒掉。"), 330);
        right.add(mine);
        right.add(Box.createVerticalGlue());

        JPanel wrap = new JPanel(new BorderLayout(0, 14));
        wrap.setOpaque(false);
        wrap.add(Ui.pageHead(I18n.t("s0298", "备份与还原"), null), BorderLayout.NORTH);
        wrap.add(Ui.twoCols(left, right), BorderLayout.CENTER);
        return wrap;
    }

    /** 「我的备份」一行：左边文件名，右边大小 + 时间，点一下选中（再点别的换）。 */
    static JComponent backRow(File f) {
        boolean on = f.getName().equals(Ui.backSel);
        RoundPanel row = new RoundPanel(Theme.inner(), 10);
        row.setLayout(new BorderLayout(10, 0));
        row.setBorder(new EmptyBorder(8, on ? 9 : 12, 8, 12));
        row.setAlignmentX(0.0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        row.setPreferredSize(new Dimension(100, 38));
        row.setCursor(new Cursor(12));
        if (on) {
            RoundPanel bar = new RoundPanel(Theme.acc(), 2);
            bar.setPreferredSize(new Dimension(4, 20));
            bar.setMaximumSize(new Dimension(4, 20));
            JPanel wrapBar = new JPanel();
            wrapBar.setOpaque(false);
            wrapBar.setLayout(new BoxLayout(wrapBar, 1));
            wrapBar.add(Box.createVerticalGlue());
            wrapBar.add(bar);
            wrapBar.add(Box.createVerticalGlue());
            row.add(wrapBar, "West");
        }
        JLabel name = new JLabel(f.getName());
        name.setFont(F.of(on ? 1 : 0, 12));
        name.setForeground(on ? Theme.acc() : Theme.txt());
        row.add(name, "Center");
        JLabel meta = new JLabel(Back.sizeText(f) + " · " + Back.timeText(f));
        meta.setFont(F.of(0, 10));
        meta.setForeground(on ? Theme.acc() : Theme.sub2());
        row.add(meta, "East");
        row.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent mouseEvent) {
                Ui.backSel = f.getName();
                Ui.refresh();
            }
        });
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, 1));
        box.setAlignmentX(0.0f);
        box.add(row);
        box.add(Box.createVerticalStrut(6));
        return box;
    }

    static File backSelected() {
        if (Ui.backSel == null || Ui.backSel.isEmpty()) return null;
        File f = new File(Back.dir(), Ui.backSel);
        return f.exists() ? f : null;
    }

    static void confirmRestore() {
        File f = Ui.backSelected();
        if (f == null) {
            Ui.alert(I18n.t("s0284", "先选一个文件"));
            return;
        }
        int n = JOptionPane.showConfirmDialog(App.INST,
                I18n.t("s2320", "把「") + f.getName() + I18n.t("s2321", "」写回电台？\n\n"
                        + "· 落点：" + Back.placeText(f) + "\n"
                        + "· 这是覆盖写入，建议先把现在的状态再备份一份\n"
                        + "· 写回期间不要断电、不要拔线"),
                I18n.t("s0143", "确认写回"), 2);
        if (n == 0) Back.restoreAuto(f);
    }

    static void confirmDeleteBackup() {
        File f = Ui.backSelected();
        if (f == null) return;
        int n = JOptionPane.showConfirmDialog(App.INST,
                I18n.t("s2322", "删掉这份备份？\n\n") + f.getName() + I18n.t("s2323", "\n\n删了不能撤销（电台里还有的不会被删）。"),
                I18n.t("s2318", "删除"), 2);
        if (n == 0 && f.delete()) {
            Ui.backSel = "";
            Ui.refresh();
        }
    }

    static JComponent flashPage() {
        JPanel jPanel = Ui.column();
        JPanel jPanel2 = Ui.column();
        JPanel wrapFw = new JPanel(new BorderLayout(0, 14));
        wrapFw.setOpaque(false);
        wrapFw.add(Ui.pageHead(I18n.t("s0169","固件"), null), BorderLayout.NORTH);
        Ui.addToCol(jPanel, Ui.fwTabs("flash"));
        JPanel jPanel3 = Ui.card(I18n.t("s0299","选固件"));
        File[] fileArray = new File[]{null};
        JLabel jLabel = new JLabel(I18n.t("s0281","还没选文件"));
        jLabel.setFont(F.of(0, 12));
        jLabel.setForeground(Theme.sub2());
        jLabel.setAlignmentX(0.0f);
        jPanel3.add(jLabel);
        jPanel3.add(Box.createVerticalStrut(8));
        Btn btn = new Btn(I18n.t("s0282","选一个 .bin") + " / .zip", Theme.acc(), Color.WHITE, false);
        btn.setAlignmentX(0.0f);
        btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        btn.addActionListener(actionEvent -> {
            JFileChooser jFileChooser = new JFileChooser();
            jFileChooser.setDialogTitle(I18n.t("s0300","选固件 .bin"));
            jFileChooser.setFileFilter(new FileNameExtensionFilter(I18n.t("s0301","固件镜像 (*.bin)") + " / *.zip", "bin", "zip"));
            if (jFileChooser.showOpenDialog(App.INST) == 0) {
                File sel = jFileChooser.getSelectedFile();
                fileArray[0] = sel;
                if (sel.getName().toLowerCase().endsWith(".zip")) {   // 上游包里自带数据镜像，一起解出来
                    try {
                        byte[] z = Files.readAllBytes(sel.toPath());
                        byte[] img = Remote.unzipImage(z, "", (n, n2, st) -> {});
                        String base = sel.getName().replaceAll("(?i)\\.zip$", "");
                        File out = new File(Fw.dir(), base + ".bin");
                        Files.write(out.toPath(), img, new OpenOption[0]);
                        if (Remote.zipData != null && Remote.zipData.length > 0) {
                            File dz = Fw.dataSibling(out);
                            Files.write(dz.toPath(), Remote.zipData, new OpenOption[0]);
                            Ser.log("zip 里带数据镜像 " + Remote.zipDataName + "：" + Remote.zipData.length
                                    + " 字节，存成 " + dz.getName());
                        }
                        fileArray[0] = out;
                        Ser.log("解包出 " + out.getName() + "：" + img.length + " 字节");
                    } catch (Throwable t) {
                        Ui.alert("这个 zip 解不开：" + String.valueOf(t.getMessage()));
                    }
                }
                File df = Fw.dataFor(fileArray[0]);
                jLabel.setText(fileArray[0].getName() + "  ·  " + fileArray[0].length() / 1024L + " KB"
                        + (df != null ? "  ·  数据镜像 " + df.getName() + " 配套 ✓" : "  ·  只有程序镜像（只写程序区）"));
            }
        });
        jPanel3.add(btn);
        Ui.addNote(jPanel3, I18n.t("s0302","应用区 0x0300C000–0x03100000（≈976 KB）。镜像超过这个尺寸会直接被拒。"));
        Ui.addToCol(jPanel, jPanel3);
        JPanel chk = Ui.card(I18n.t("s0303","刷完核对"));
        Ui.addNote(chk, I18n.t("s0304","刷完电台会自己重启，开机后版本号会变。回首页点「连接并读码表」，能读出 77 条信道、版本号对得上，就算成了。"));
        Btn btn3 = new Btn(I18n.t("s0305","刷完读一遍码表"), Theme.inner(), Theme.txt(), false);
        btn3.setAlignmentX(0.0f);
        btn3.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        btn3.addActionListener(actionEvent -> Ui.readCodeplug());
        chk.add(Box.createVerticalStrut(4));
        chk.add(btn3);
        Ui.addToCol(jPanel, chk);
        JPanel jPanel4 = Ui.card(I18n.t("s0306","刷入"));
        Ui.addRow(jPanel4, I18n.t("s2293", "① 先回答：现在能不能开机"), I18n.t("s2294", "能 → 读信息后在线升级"), null, null);
        Ui.addRow(jPanel4, I18n.t("s2289","不能开机时"), I18n.t("s0308","关机 → 按住 SK1 + PTT → 开机 → 等常亮绿灯"), null, null);
        Ui.addRow(jPanel4, I18n.t("s0311","③ 全程别断电"), I18n.t("s0312","刷到一半断了要走急救通道"), null, null);
        Btn btn2 = new Btn(Radio.busy ? I18n.t("s0313","正在刷…") : I18n.t("s0314","开始刷入"), Theme.red(), Color.WHITE, false);
        btn2.setAlignmentX(0.0f);
        btn2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        btn2.setEnabled(!Radio.busy);
        btn2.addActionListener(actionEvent -> {
            if (fileArray[0] == null) {
                Ui.alert(I18n.t("s0315","先选一个固件 .bin"));
                return;
            }
            Ui.askBootable(fileArray[0]);
        });
        jPanel4.add(Box.createVerticalStrut(4));
        jPanel4.add(btn2);
        Ui.addNote(jPanel4, I18n.t("s0319","Loader 用的是手机版同一套 YMODEM 方言：128 字节头块 → 1024 字节数据块 → EOT，块级 CRC 校验。"));
        Ui.addToCol(jPanel2, jPanel4);
        wrapFw.add(Ui.twoCols(jPanel, jPanel2), BorderLayout.CENTER);
        return wrapFw;
    }

    /** 0.30：固件清单状态一行 —— 在线拿到几家、哪几家连不上（连不上就继续用内置版本，界面不空白）。 */
    static JComponent fwStatusLine() {
        String text;
        Color color = Theme.sub2();
        if (Fw.man == null) {
            text = I18n.t("s1530","清单还没读进来");
        } else if (Fw.man.live <= 0) {
            text = I18n.t("s1531","内置清单 · 点右上「联网查各家最新版本号」拉最新版本");
        } else if (Fw.man.failed.isEmpty()) {
            text = I18n.t("s1532","在线最新") + " " + Fw.man.live + " " + I18n.t("s1533","家 · 全部连上");
            color = Theme.ok();
        } else {
            StringBuilder b = new StringBuilder();
            b.append(I18n.t("s1532","在线最新")).append(' ').append(Fw.man.live).append(' ')
                    .append(I18n.t("s1534","家 · 连不上")).append(' ').append(Fw.man.failed.size()).append(' ')
                    .append(I18n.t("s1535","家（"));
            for (int i = 0; i < Fw.man.failed.size(); i++) {
                if (i > 0) b.append(" / ");
                b.append(Fw.man.failed.get(i));
            }
            b.append(I18n.t("s1536","）· 这几家先用内置版本"));
            text = b.toString();
            color = Theme.acc();
        }
        JLabel label = new JLabel(text);
        label.setFont(F.of(0, 11));
        label.setForeground(color);
        label.setAlignmentX(0.0f);
        label.setBorder(new EmptyBorder(0, 2, 0, 0));
        return label;
    }

    static JComponent firmwarePage() {
        Fw.load();
        JPanel jPanel = Ui.column();
        JPanel jPanel2 = Ui.column();
        JPanel wrapFw = new JPanel(new BorderLayout(0, 14));
        wrapFw.setOpaque(false);
        wrapFw.setAlignmentX(0.0f);
        // 页头 + 页签放进同一列，和信道页（splitShell）同一套骨架，左边缘才对得齐
        Btn btn = new Btn(Fw.loading ? I18n.t("s0326","正在联网取…") : I18n.t("s0327","联网查各家最新版本号"), Theme.inner(), Theme.txt(), false);
        btn.setEnabled(!Fw.loading);
        btn.addActionListener(actionEvent -> Fw.refresh());
        JPanel headRight = new JPanel(new FlowLayout(2, 8, 4));
        headRight.setOpaque(false);
        headRight.add(btn);
        JPanel top = Ui.listCol();
        top.add(Ui.pageHead(I18n.t("s0169","固件"), headRight));
        top.add(Box.createVerticalStrut(10));
        top.add(Ui.fwTabs("firmware"));
        // 0.30：点右上「联网查各家最新版本号」之后这里会说人话——在线拿到几家、哪几家连不上（连不上的保留内置版本）
        top.add(Box.createVerticalStrut(8));
        top.add(Ui.fwStatusLine());
        wrapFw.add(top, BorderLayout.NORTH);
        JPanel jPanel3 = Ui.listCol();
        Ui.addToCol(jPanel, jPanel3);
        if (Fw.man != null) {
            for (String string : Fw.groups()) {
                List<Remote.Item> list = Fw.of(string);
                StringBuilder stringBuilder = new StringBuilder(list.size() + I18n.t("s0492"," 个版本"));
                if (!list.isEmpty() && list.get((int)0).version != null && !list.get((int)0).version.isEmpty()) {
                    stringBuilder.append(I18n.t("s0493"," · 最新 ")).append(list.get((int)0).version);
                }
                if ("radiofoundry".equals(string)) {
                    stringBuilder.append(I18n.t("s0494"," · 云端编译，不发现成镜像"));
                }
                String string2 = string;
                jPanel3.add(Box.createVerticalStrut(8));
                jPanel3.add(Ui.rowBtn(Fw.label(string), stringBuilder.toString(), String.valueOf(list.size()), () -> {
                    Fw.picked = string2;
                    page = "fwlist";
                    Ui.refresh();
                }));
            }
        }
        Ui.addNote(jPanel3, I18n.t("s0328","镜像不预下：点哪一行才下哪个。下载完先核字节数和 SHA-256，核不过当场丢掉，不给刷写页。"));
        JPanel famCard = Ui.card(I18n.t("s0170","七家镜像"));
        JScrollPane famSp = new JScrollPane(jPanel3);
        famSp.setBorder(null);
        famSp.setOpaque(false);
        famSp.getViewport().setOpaque(false);
        famSp.setHorizontalScrollBarPolicy(31);
        famSp.setVerticalScrollBarPolicy(20);
        famSp.getVerticalScrollBar().setUnitIncrement(18);
        famSp.setAlignmentX(0.0f);
        famSp.setPreferredSize(new Dimension(100, 384));
        famSp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 400));
        famCard.add(famSp);
        Ui.addToCol(jPanel, famCard);
        if (App.DEV) {
        JPanel simCard = Ui.card(I18n.t("s1054", "七家仿真"));
        Ui.addRow(simCard, I18n.t("s1055", "刷写 + 各自专属功能"), I18n.t("s1056", "六项 × 七家，不插电台"), null, null);
        Btn simBtn = new Btn(I18n.t("s1057", "跑一遍仿真"), Theme.inner(), Theme.txt(), false);
        simBtn.setAlignmentX(0.0f);
        simBtn.addActionListener(actionEvent -> {
            List<FwSim.Row> simRows = FwSim.run(Fw.man);
            String simTxt = I18n.t("s1058", "通过 ") + FwSim.count(simRows, 0)
                    + I18n.t("s1059", " · 注意 ") + FwSim.count(simRows, 1)
                    + I18n.t("s1060", " · 失败 ") + FwSim.count(simRows, 2);
            Ser.log(simTxt);
            page = "sim";
            Ui.splitSel.put("sim", "sim:hk6b");
            Ui.refresh();
        });
        Ui.addToCol(simCard, simBtn);
        Ui.addNote(simCard, I18n.t("s1061", "只看协议层；真机能不能点亮还得插上电台刷一次。"));
        Ui.addToCol(jPanel2, simCard);
        }
        JPanel jPanel4 = Ui.card(I18n.t("s0329","说明"));
        Ui.addRow(jPanel4, I18n.t("s0330","七家是什么"), I18n.t("s0331","HK6B、OpenDMR、中文版、NXDN-P25、WaveX、Mayhem"), null, null);
        Ui.addRow(jPanel4, I18n.t("s0332","自己的文件"), I18n.t("s1101","已有的 .bin 到「手动刷入」直接选；下载的存 桌面\\DM32-PC\\firmware\\"), null, null);
        Ui.addNote(jPanel4, I18n.t("s0336","RadioFoundry 与 DM32Mayhem 官方只在网页上刷，没有现成镜像；OpenDMR 的字库也在网页仓库里。其余六家是直链。"));
        Ui.addToCol(jPanel2, jPanel4);
        wrapFw.add(Ui.splitBody(jPanel, jPanel2), BorderLayout.CENTER);
        return wrapFw;
    }

    static JPanel fwTabs(String active) {
        JPanel p = new JPanel(new FlowLayout(0, 8, 0));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(100, 34));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        boolean onA = "firmware".equals(active);
        Btn a = new Btn(I18n.t("s0337","各家固件"), onA ? Theme.acc() : Theme.inner(), onA ? Color.WHITE : Theme.txt(), false);
        a.addActionListener(actionEvent -> {
            page = "firmware";
            Ui.refresh();
        });
        boolean onB = "flash".equals(active);
        Btn b = new Btn(I18n.t("s0338","手动刷入"), onB ? Theme.acc() : Theme.inner(), onB ? Color.WHITE : Theme.txt(), false);
        b.addActionListener(actionEvent -> {
            page = "flash";
            Ui.refresh();
        });
        p.add(a);
        p.add(b);
        return p;
    }

    static JComponent fwListPage() {
        Fw.load();
        JPanel jPanel = Ui.column();
        JPanel jPanel2 = Ui.column();
        Ui.addToCol(jPanel, Ui.subHead(Fw.picked.isEmpty() ? I18n.t("s0339","版本") : Fw.label(Fw.picked), "firmware", I18n.t("s0337","各家固件")));
        JPanel jPanel3 = Ui.card(I18n.t("s0339","版本"));
        List<Remote.Item> list = Fw.of(Fw.picked);
        if (list.isEmpty()) {
            Ui.addRow(jPanel3, I18n.t("s0340","这一家暂时没有条目"), Fw.err, null, null);
        }
        for (Remote.Item it : list) {
            StringBuilder sbTxt = new StringBuilder();
            if (it.date != null && !it.date.isEmpty()) {
                sbTxt.append(it.date).append(" · ");
            }
            if (it.bytes > 0L) {
                sbTxt.append(it.bytes / 1024L).append(" KB");
            }
            if (it.kind.equals("zip")) {
                sbTxt.append(I18n.t("s0495"," · zip 整包"));
            }
            if (it.note != null && !it.note.isEmpty()) {
                String string2 = it.note.length() > 46 ? it.note.substring(0, 46) + "…" : it.note;
                sbTxt.append("\n").append(string2);
            }
            jPanel3.add(Box.createVerticalStrut(8));
            jPanel3.add(Ui.rowBtn(it.name + (it.version == null || it.version.isEmpty() ? "" : "  " + it.version),
                    sbTxt.toString(), it.url == null || it.url.isEmpty() ? I18n.t("s0341","网页") : I18n.t("s0342","下载"), () -> Ui.fwPick(it)));
        }
        Ui.addNote(jPanel3, I18n.t("s0343","点一行选「下载并刷入」或「只下载」。刷入前电台要关机 → 按住 SK1+PTT → 开机，等常亮绿灯。"));
        Ui.addToCol(jPanel, jPanel3);
        JPanel jPanel4 = Ui.card(I18n.t("s0344","这一家的镜像"));
        File[] fileArray = Fw.dir().listFiles((file, string) -> string.toLowerCase().endsWith(".bin"));
        if (fileArray == null || fileArray.length == 0) {
            Ui.addRow(jPanel4, I18n.t("s0345","本地还没有下载过"), I18n.t("s0346","下载过的会列在这里，可直接刷"), null, null);
        } else {
            for (File file2 : fileArray) {
                Ui.addRow(jPanel4, file2.getName(), file2.length() / 1024L + " KB · " + new SimpleDateFormat("MM-dd HH:mm").format(new Date(file2.lastModified())), null, null);
            }
        }
        Ui.addNote(jPanel4, I18n.t("s0347","存档目录：") + Fw.dir().getAbsolutePath());
        Ui.addToCol(jPanel2, jPanel4);
        return Ui.twoCols(jPanel, jPanel2);
    }

    static void fwPick(Remote.Item item) {
        if (item.url == null || item.url.isEmpty()) {
            int n = JOptionPane.showConfirmDialog(App.INST, item.name + I18n.t("s0496"," 官方不发现成镜像，要去网页上当场生成。\n\n现在就打开这一页？\n") + item.page, I18n.t("s0348","打开网页"), 2);
            if (n == 0) {
                Ui.openPage(item.page);
            }
            return;
        }
        Object[] objectArray = new Object[]{I18n.t("s0349","下载并刷入"), I18n.t("s0350","只下载"), I18n.t("s0351","取消")};
        int n = JOptionPane.showOptionDialog(App.INST, item.name + "  " + item.version + "\n" + item.bytes / 1024L + " KB\n" + item.url + I18n.t("s0352","\n\n下载完会核大小和 SHA-256，核不过直接丢。"), I18n.t("s0353","拿这一版"), -1, -1, null, objectArray, objectArray[1]);
        if (n == 0) {
            Fw.get(item, true);
        } else if (n == 1) {
            Fw.get(item, false);
        }
    }

    static void openPage(String string) {
        if (string == null || string.isEmpty()) {
            Ui.alert(I18n.t("s0354","这一条没有网页地址"));
            return;
        }
        try {
            Desktop.getDesktop().browse(new URI(string));
        }
        catch (Throwable throwable) {
            Ui.alert(I18n.t("s0355","打不开浏览器：") + throwable.getMessage() + I18n.t("s0356","\n\n地址：") + string);
        }
    }

    static void runSelfTest() {
        new Thread(() -> {
            boolean bl2;
            Ser.log(I18n.t("s0357","—— 离线自检（不碰串口）——"));
            StringBuilder stringBuilder = new StringBuilder();
            ArrayList<String> arrayList = new ArrayList<String>();
            try {
                bl2 = SelfTest.run((string, bl) -> {
                    arrayList.add((bl ? "✔  " : "✘  ") + string);
                    Ser.log((bl ? "✔ " : "✘ ") + string);
                }, stringBuilder);
            }
            catch (Throwable throwable) {
                arrayList.add(I18n.t("s0358","✘ 自检本身崩了：") + throwable);
                Ser.log(I18n.t("s0358","✘ 自检本身崩了：") + throwable);
                bl2 = false;
            }
            Ser.log(bl2 ? I18n.t("s0359","✔ 自检 7 项全过") : I18n.t("s0360","✘ 自检有失败项，看上面的 ✘"));
            boolean bl3 = bl2;
            String string2 = String.join((CharSequence)"\n", arrayList) + (bl3 ? I18n.t("s0361","\n\n—— 7 项全过，工具本身没问题 ——") : I18n.t("s0362","\n\n—— 有失败项，把这段发我 ——"));
            SwingUtilities.invokeLater(() -> {
                JTextArea jTextArea = new JTextArea(string2);
                jTextArea.setEditable(false);
                jTextArea.setFont(new Font("Consolas", 0, 12));
                jTextArea.setBackground(Theme.bg2());
                jTextArea.setForeground(Theme.txt());
                JScrollPane jScrollPane = new JScrollPane(jTextArea);
                jScrollPane.setPreferredSize(new Dimension(680, 300));
                JOptionPane.showMessageDialog(App.INST, jScrollPane, bl3 ? I18n.t("s0363","自检全通过") : I18n.t("s0364","自检有失败项"), bl3 ? 1 : 2);
                Ui.refresh();
            });
        }, "dm32-selftest").start();
    }

    /** 设置页当前分段：look 外观 / link 连接 / about 关于。一屏一段，一级页不滚。 */
    static String advTab = "look";

    static JPanel advTabs() {
        JPanel p = new JPanel(new FlowLayout(0, 8, 0));
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(100, 38));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        String[][] t = new String[][]{{"look", I18n.t("s0369","外观")}, {"boot", I18n.t("s2240","开机画面")}, {"font", I18n.t("s1278","字库")}, {"link", I18n.t("s1004","连接")}, {"about", I18n.t("s1005","关于")}};
        for (String[] x : t) {
            boolean on = x[0].equals(Ui.advTab);
            Btn b = new Btn(x[1], on ? Theme.acc() : Theme.inner(), on ? Color.WHITE : Theme.txt(), false);
            b.setPreferredSize(new Dimension(92, 32));
            b.setMaximumSize(new Dimension(92, 32));
            b.addActionListener(actionEvent -> {
                Ui.advTab = x[0];
                Ui.refresh();
            });
            p.add(b);
        }
        return p;
    }

    static JComponent advPage() {
        JPanel left = Ui.listCol();
        JPanel right = Ui.listCol();
        String tab = Ui.advTab == null ? "look" : Ui.advTab;

        if ("link".equals(tab)) {
            JPanel conn = Ui.cardPill(I18n.t("s0365","连接与串口"), Ser.open ? I18n.t("s0453","已开 ") + Ser.baud : I18n.t("s0155","未开"), Ser.open ? Theme.ok() : Theme.sub2());
            Ui.kvRow(conn, I18n.t("s0152","写频线"), Ser.open ? (Ser.port == null ? I18n.t("s0153","已打开") : Ser.port.getSystemPortName()) : I18n.t("s0154","未打开"));
            Ui.kvRow(conn, I18n.t("s0144","电台"), Radio.identified() ? Radio.versionText() : I18n.t("s0366","未识别"));
            Btn b1 = new Btn(I18n.t("s0367","打开串口与链路"), Theme.acc(), Color.WHITE, false);
            b1.setPreferredSize(new Dimension(180, 40));
            b1.setMaximumSize(new Dimension(180, 40));
            b1.setAlignmentX(0.0f);
            b1.addActionListener(actionEvent -> {
                page = "serial";
                Ui.refresh();
            });
            conn.add(Box.createVerticalStrut(10));
            conn.add(b1);
            Ui.addNote(conn, I18n.t("s0368","选口、开关口、看原始收发字节都在这一页；顶栏那两个状态点一下也到这儿。"), 430);
            left.add(conn);
            left.add(Box.createVerticalStrut(14));

            JPanel log = Ui.cardPill(I18n.t("s0389","日志"), Ser.lines.size() + I18n.t("s0455"," 条"), Theme.sub2());
            Btn b3 = new Btn(I18n.t("s0390","导出成 .log"), Theme.inner(), Theme.txt(), false);
            b3.setPreferredSize(new Dimension(150, 38));
            b3.setMaximumSize(new Dimension(150, 38));
            b3.setAlignmentX(0.0f);
            b3.addActionListener(actionEvent -> {
                try {
                    File file = new File(System.getProperty("user.home"), "Desktop/DM32-PC/link_export_" + System.currentTimeMillis() + ".log");
                    Files.write(file.toPath(), String.join((CharSequence)"\n", Ser.lines).getBytes("UTF-8"), new OpenOption[0]);
                    Ui.alert(I18n.t("s0391","导出好了：\n") + file.getAbsolutePath());
                }
                catch (Exception exception) {
                    Ui.alert(I18n.t("s0392","导出失败：") + exception.getMessage());
                }
            });
            log.add(Box.createVerticalStrut(8));
            log.add(b3);
            Ui.addNote(log, I18n.t("s0393","每次连接、读、写、报错都逐行记在桌面 DM32-PC\\link.log 里。"), 430);
            left.add(log);
            left.add(Box.createVerticalGlue());

            JPanel info = Ui.cardPill(I18n.t("s0386","电台信息"), Radio.info.isEmpty() ? I18n.t("s0250","空") : I18n.t("s0387","已读到"), Radio.info.isEmpty() ? Theme.sub2() : Theme.ok());
            if (Radio.info.isEmpty()) {
                JLabel none = new JLabel(I18n.t("s0388","还没连过电台。回首页点「连接并读码表」。"));
                none.setFont(F.of(0, 12));
                none.setForeground(Theme.sub2());
                none.setAlignmentX(0.0f);
                none.setBorder(new EmptyBorder(12, 2, 14, 2));
                info.add(none);
            } else {
                JTextArea jTextArea = new JTextArea(Radio.info);
                jTextArea.setEditable(false);
                jTextArea.setLineWrap(true);
                jTextArea.setWrapStyleWord(false);
                jTextArea.setFont(new Font("Consolas", 0, 12));
                jTextArea.setBackground(Theme.inner());
                jTextArea.setForeground(Theme.sub());
                jTextArea.setBorder(new EmptyBorder(10, 12, 10, 12));
                JScrollPane spInfo = new JScrollPane(jTextArea);
                spInfo.setBorder(null);
                spInfo.setPreferredSize(new Dimension(100, 240));
                spInfo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 260));
                spInfo.setAlignmentX(0.0f);
                info.add(spInfo);
            }
            right.add(info);
            right.add(Box.createVerticalGlue());
        } else if ("about".equals(tab)) {
            JPanel st = Ui.cardPill(I18n.t("s0383","离线自检"), null, null);
            Ui.addNote(st, I18n.t("s0384","不碰串口：拿模拟 loader 把整条写入流程跑一遍（CRC、头块、数据帧、坏块重发、型号校验）。7 项全过说明写入器和协议层是好的。"), 430);
            Btn b2 = new Btn(I18n.t("s0385","跑一遍自检"), Theme.acc(), Color.WHITE, false);
            b2.setPreferredSize(new Dimension(170, 40));
            b2.setMaximumSize(new Dimension(170, 40));
            b2.setAlignmentX(0.0f);
            b2.addActionListener(actionEvent -> Ui.runSelfTest());
            st.add(Box.createVerticalStrut(10));
            st.add(b2);
            left.add(st);
            left.add(Box.createVerticalStrut(14));

        JPanel todo = Ui.cardPill(I18n.t("s0394", "开机画面怎么改"), null, null);
        Ui.addNote(todo, I18n.t("s0395", "OpenDMR 系改 custom data 里的 type-1 区块（240×320 / 16 色），RadioFoundry 系走 0x29 槽 0（120×160，灰度或 8 色）。两边都在「设置 → 开机画面」。壁纸槽还没接，等固件那边放开再说。"), 430);
            left.add(todo);
            left.add(Box.createVerticalGlue());

            JPanel ver = Ui.cardPill(I18n.t("s1006","版本"), "v" + Ui.VER, Theme.acc());
            Ui.kvRow(ver, I18n.t("s1007","界面"), I18n.t("s1008","照 APRSLocus 的十套配色与材质"));
            Ui.kvRow(ver, I18n.t("s1009","语言"), "简中 / 繁中 / EN / 日本語 / ES / ID");
            Ui.kvRow(ver, I18n.t("s1010","作者"), "BD7MSL");
            Ui.addNote(ver, I18n.t("s1011","串口用 jSerialComm，写频协议跟手机版逐字节一致；界面上每次改动都对应一次真机回读。"), 430);
            right.add(ver);
            right.add(Box.createVerticalStrut(14));

            // 赞赏卡不套 cardPill：那张卡的标题行是居中排的，一加长文案标题就跑到中线
            RoundPanel tipc = new RoundPanel(Theme.card(), Theme.r());
            tipc.setLayout(new BoxLayout(tipc, 1));
            tipc.setBorder(new EmptyBorder(Ui.dp(16), Ui.dp(16), Ui.dp(14), Ui.dp(16)));
            tipc.setAlignmentX(0.0f);
            JLabel tipHead = new JLabel(I18n.t("s1520", "赞赏 · 请我喝杯茶"));
            tipHead.setFont(F.of(1, 15));
            tipHead.setForeground(Theme.txt());
            tipHead.setAlignmentX(0.0f);
            tipc.add(tipHead);
            tipc.add(Box.createVerticalStrut(8));
            tipc.add(Ui.tipWrap(Ui.tipNote(I18n.t("s1521", "一个人写的工具箱，免费、开源、不联网、不上传、不插广告。哪天它替你救回一台刷坏的电台，或者省下半个晚上的折腾，就可以请我喝杯茶。"), 470), 0));
            tipc.add(Box.createVerticalStrut(6));
            tipc.add(Ui.tipWrap(Ui.tipNote(I18n.t("s1522", "不请也照样全功能——码表、卫星、刷机、字库，一个字节都不会锁。"), 470), 0));
            tipc.add(Box.createVerticalStrut(10));
            tipc.add(Ui.tipWrap(Ui.tipPic(112), 0.5f));
            tipc.add(Box.createVerticalStrut(6));
            JLabel tipHint = new JLabel(I18n.t("s1523", "单击放大 · 可存成图片"));
            tipHint.setFont(F.of(0, 11));
            tipHint.setForeground(Theme.sub());
            tipHint.setHorizontalAlignment(JLabel.CENTER);
            tipc.add(Ui.tipWrap(tipHint, 0.5f));
            right.add(tipc);
            right.add(Box.createVerticalGlue());
        } else if ("boot".equals(tab)) {
            Ui.bootPanels(left, right);
        } else if ("font".equals(tab)) {
            Ui.fontPanels(left, right);
        } else {
            JPanel langCard = Ui.cardPill(I18n.t("s0430","语言"), null, null);
            final String[] langs = new String[]{I18n.t("s0497","简中"), I18n.t("s0498","繁中"), "English", I18n.t("s0499","日本語"), "Español", "Bahasa"};
            final String[] codes = new String[]{"zh", "zh_tw", "en", "ja", "es", "id"};
            int li = I18n.index();
            langCard.add(Ui.segRow("", new String[]{langs[0], langs[1], langs[2]}, li < 3 ? li : -1,
                    k -> {
                        I18n.setLang(codes[k]);
                        Ui.refresh();
                    }));
            langCard.add(Box.createVerticalStrut(6));
            langCard.add(Ui.segRow("", new String[]{langs[3], langs[4], langs[5]}, li >= 3 ? li - 3 : -1,
                    k -> {
                        I18n.setLang(codes[k + 3]);
                        Ui.refresh();
                    }));
            Ui.addNote(langCard, I18n.t("s0431","六套语言逐项照搬 APRSLocus，点一下立刻换。"), 430);
            left.add(langCard);
            left.add(Box.createVerticalStrut(14));

            JPanel skin = Ui.cardPill(I18n.t("s0369","外观"), null, null);
            int perRow = 5;
            int rows = (Theme.NAMES.length + perRow - 1) / perRow;
            JPanel dots = new JPanel(new GridLayout(rows, perRow, 8, 6));
            dots.setOpaque(false);
            dots.setAlignmentX(0.0f);
            dots.setPreferredSize(new Dimension(100, rows * 46));
            dots.setMaximumSize(new Dimension(Integer.MAX_VALUE, rows * 46));
            for (int i = 0; i < Theme.NAMES.length; ++i) {
                final int n = i;
                JPanel cell = new JPanel();
                cell.setOpaque(false);
                cell.setLayout(new BoxLayout(cell, 1));
                cell.setCursor(new Cursor(12));
                JButton jButton = new JButton(){

                    @Override
                    protected void paintComponent(Graphics graphics) {
                        Graphics2D graphics2D = (Graphics2D)graphics.create();
                        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        graphics2D.setColor(Color.decode(Theme.DOT[n]));
                        graphics2D.fillOval(2, 2, this.getWidth() - 4, this.getHeight() - 4);
                        graphics2D.setColor(Theme.sep());
                        graphics2D.setStroke(new BasicStroke(1.0f));
                        graphics2D.drawOval(2, 2, this.getWidth() - 5, this.getHeight() - 5);
                        if (Theme.skin == n) {
                            graphics2D.setColor(Theme.acc());
                            graphics2D.setStroke(new BasicStroke(2.0f));
                            graphics2D.drawOval(0, 0, this.getWidth() - 1, this.getHeight() - 1);
                        }
                        graphics2D.dispose();
                    }
                };
                jButton.setPreferredSize(new Dimension(24, 24));
                jButton.setMaximumSize(new Dimension(24, 24));
                jButton.setAlignmentX(0.5f);
                jButton.setContentAreaFilled(false);
                jButton.setBorderPainted(false);
                jButton.setFocusPainted(false);
                jButton.setCursor(new Cursor(12));
                jButton.addActionListener(actionEvent -> {
                    Theme.skin = n;
                    Theme.save();
                    Ui.refresh();
                });
                JLabel tag = new JLabel(Theme.name(i));
                tag.setFont(F.of(0, 11));
                tag.setForeground(Theme.skin == n ? Theme.acc() : Theme.sub2());
                tag.setAlignmentX(0.5f);
                tag.setCursor(new Cursor(12));
                java.awt.event.MouseAdapter pickSkin = new java.awt.event.MouseAdapter(){

                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent mouseEvent) {
                        Theme.skin = n;
                        Theme.save();
                        Ui.refresh();
                    }
                };
                cell.addMouseListener(pickSkin);
                tag.addMouseListener(pickSkin);
                cell.add(jButton);
                cell.add(Box.createVerticalStrut(2));
                cell.add(tag);
                dots.add(cell);
            }
            skin.add(dots);
            Ui.addNote(skin, I18n.t("s0370","当前：") + Theme.name(Theme.skin) + I18n.t("s0371","。十套配色逐项照搬 APRSLocus，点一下立刻换。"), 430);
            left.add(skin);
            left.add(Box.createVerticalGlue());

            JPanel design = Ui.cardPill(I18n.t("s0372","显示设计"), null, null);
            design.add(Ui.segRow(I18n.t("s0373","圆角"), new String[]{I18n.t("s0374","跟随"), "8", "12", "16", "20"},
                    Theme.radiusOverride < 0 ? 0 : (Theme.radiusOverride == 8 ? 1 : (Theme.radiusOverride == 12 ? 2 : (Theme.radiusOverride == 16 ? 3 : 4))),
                    k -> {
                        Theme.radiusOverride = k == 0 ? -1 : new int[]{0, 8, 12, 16, 20}[k];
                        Theme.save();
                        Ui.refresh();
                    }));
            design.add(Box.createVerticalStrut(6));
            design.add(Ui.segRow(I18n.t("s0375","密度"), new String[]{I18n.t("s0376","紧凑"), I18n.t("s0377","标准"), I18n.t("s0378","宽松")},
                    Theme.density < 0.95 ? 0 : (Theme.density > 1.05 ? 2 : 1),
                    k -> {
                        Theme.density = k == 0 ? 0.85 : (k == 2 ? 1.2 : 1.0);
                        Theme.save();
                        Ui.refresh();
                    }));
            design.add(Box.createVerticalStrut(6));
            design.add(Ui.segRow(I18n.t("s0379","字号"), new String[]{I18n.t("s0380","小"), I18n.t("s0377","标准"), I18n.t("s0381","大")},
                    Theme.fontScale < 0.97 ? 0 : (Theme.fontScale > 1.03 ? 2 : 1),
                    k -> {
                        Theme.fontScale = k == 0 ? 0.92 : (k == 2 ? 1.08 : 1.0);
                        Theme.save();
                        Ui.refresh();
                    }));
            Ui.addNote(design, I18n.t("s0382","圆角管卡片和按钮，密度管内边距与行高，字号管全局文字；默认跟主题走。"), 430);
            right.add(design);
            right.add(Box.createVerticalStrut(14));

            JPanel mat = Ui.cardPill(I18n.t("s0432","界面材质"), null, null);
            mat.add(Ui.segRow(I18n.t("s0432","界面材质"), new String[]{I18n.t("s0433","无"), I18n.t("s0434","玻璃"), I18n.t("s0435","云母"), I18n.t("s0436","全玻璃")},
                    Theme.material,
                    k -> {
                        Theme.material = k;
                        Theme.save();
                        Ui.refresh();
                    }));
            mat.add(Box.createVerticalStrut(6));
            mat.add(Ui.segRow(I18n.t("s0437","铺法"), new String[]{I18n.t("s0438","铺满"), I18n.t("s0439","适应"), I18n.t("s0440","平铺")},
                    Theme.bgFit,
                    k -> {
                        Theme.bgFit = k;
                        Theme.save();
                        Ui.refresh();
                    }));
            mat.add(Box.createVerticalStrut(6));
            mat.add(Ui.segRow(I18n.t("s0441","不透明度"), new String[]{I18n.t("s0442","低"), I18n.t("s0443","中"), I18n.t("s0444","高")},
                    Theme.bgOpacity,
                    k -> {
                        Theme.bgOpacity = k;
                        Theme.save();
                        Ui.refresh();
                    }));
            mat.add(Box.createVerticalStrut(10));
            JPanel bgRow = new JPanel(new FlowLayout(0, 8, 0));
            bgRow.setOpaque(false);
            bgRow.setAlignmentX(0.0f);
            Btn bPick = new Btn(I18n.t("s0446","选图片…"), Theme.inner(), Theme.txt(), false);
            bPick.setPreferredSize(new Dimension(120, 36));
            bPick.addActionListener(actionEvent -> Ui.pickBg());
            Btn bClr = new Btn(I18n.t("s0447","清除"), Theme.inner(), Theme.sub(), false);
            bClr.setPreferredSize(new Dimension(72, 36));
            bClr.addActionListener(actionEvent -> {
                Theme.bgFile = "";
                Theme.loadBg();
                Theme.save();
                Ui.refresh();
            });
            bgRow.add(bPick);
            bgRow.add(bClr);
            JLabel bgName = new JLabel(Theme.bgFile == null || Theme.bgFile.length() == 0 ? I18n.t("s0445","背景图") : new java.io.File(Theme.bgFile).getName());
            bgName.setFont(F.of(0, 12));
            bgName.setForeground(Theme.sub2());
            bgRow.add(bgName);
            mat.add(bgRow);
            Ui.addNote(mat, I18n.t("s0448","材质决定卡片透多少；挑一张背景图，玻璃 / 云母才看得出磨砂感。"), 430);
            right.add(mat);
            right.add(Box.createVerticalGlue());
        }

        JPanel head = Ui.listCol();
        head.add(Ui.pageHead(I18n.t("s0396","设置"), null));
        head.add(Ui.advTabs());

        JPanel wrap = new JPanel(new BorderLayout(14, 8));
        wrap.setOpaque(false);
        wrap.add((Component)head, "North");
        wrap.add((Component)Ui.twoCols(left, right), "Center");
        return wrap;
    }

    /** 设置 → 字库：OpenDMR 的语言槽 / 字库目录 / 字库本体。左列看，右列取与写。 */
    static void fontPanels(JPanel left, JPanel right) {
        if (Fonts.busy) {
            JPanel run = Ui.cardPill(I18n.t("s1279","正在跑"), Fonts.pct < 0 ? I18n.t("s1280","准备中") : Fonts.pct + "%", Theme.acc());
            Ui.addNote(run, Radio.stage.isEmpty() ? I18n.t("s1281","等这一轮跑完，别拔线。") : Radio.stage, 430);
            left.add(run);
            left.add(Box.createVerticalStrut(12));
        }

        JPanel what = Ui.cardPill(I18n.t("s1282","这块区是什么"), "0x280000 – 0x68C000", Theme.acc());
        Ui.addRow(what, "0x280000", I18n.t("s1283","8 个语言槽，各 16 KB，自带 DM32LANG 头"), null, null);
        Ui.addRow(what, "0x2A0000", I18n.t("s1284","字库目录：一扇区，DM32FDIR，最多 16 条"), null, null);
        Ui.addRow(what, "0x2A1000", I18n.t("s1285","字库本体：cjk.bin 约 3.95 MB，DM32FNT1 头"), null, null);
        Ui.addNote(what, I18n.t("s1286","这块是 OpenDMR 0.10.1 以后才有的：中文优化版字库编在固件里不用写；原厂和 WaveX 没有这块空间。写的时候先本体、再目录、最后语言槽，中途断电最多界面回英文，重刷一遍就回来。"), 430);
        left.add(what);
        left.add(Box.createVerticalStrut(12));

        JPanel look = Ui.cardPill(I18n.t("s1287","① 看电台里现在有什么"), I18n.t("s1288","只读"), Theme.sub2());
        Btn bRead = new Btn(I18n.t("s1289","读 8 个语言槽 + 目录 + 字库头"), Theme.inner(), Theme.txt(), false);
        bRead.setAlignmentX(0.0f);
        bRead.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        bRead.setEnabled(!Fonts.busy);
        bRead.addActionListener(actionEvent -> Fonts.read());
        look.add(Box.createVerticalStrut(2));
        look.add(bRead);
        Ui.addNote(look, I18n.t("s1290","只读：8 个槽各读一扇区、目录一扇区、字库头一扇区，不写任何东西。大约三四秒。"), 430);
        left.add(look);
        left.add(Box.createVerticalStrut(12));

        JPanel st = Ui.cardPill(I18n.t("s1324","这一轮的说明"), Fonts.note.isEmpty() ? null : I18n.t("s1330","有内容"), Fonts.note.isEmpty() ? null : Theme.ok());
        if (Fonts.note.isEmpty()) {
            Ui.addNote(st, I18n.t("s1325","还没动。第一次用建议先点「① 读一遍」看清原来是什么，再决定写什么。"), 430);
        } else {
            JTextArea ta = new JTextArea(Fonts.note);
            ta.setEditable(false);
            ta.setLineWrap(true);
            ta.setWrapStyleWord(false);
            ta.setFont(F.of(0, 12));
            ta.setBackground(Theme.inner());
            ta.setForeground(Theme.sub());
            ta.setBorder(new EmptyBorder(8, 10, 8, 10));
            JScrollPane sp = new JScrollPane(ta);
            sp.setBorder(null);
            sp.setPreferredSize(new Dimension(100, 168));
            sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 190));
            sp.setAlignmentX(0.0f);
            st.add(sp);
            Ui.thinBar(sp);
        }
        left.add(st);
        left.add(Box.createVerticalGlue());

        JPanel src = Ui.cardPill(I18n.t("s1328","② 取 cjk.bin 和 zh.json"), null, null);
        Ui.fRow(src, I18n.t("s1292","字库 cjk.bin"), Fonts.fntRaw == null ? I18n.t("s1293","还没选") : Fonts.fntName + " · " + Fonts.mb(Fonts.fntRaw.length), Fonts.fntRaw == null ? null : Theme.ok());
        Ui.fRow(src, I18n.t("s1294","界面 zh.json"), Fonts.langRaw == null ? I18n.t("s1293","还没选") : Fonts.langName + " · " + Fonts.langRaw.length + I18n.t("s1295"," 字节"), Fonts.langRaw == null ? null : Theme.ok());
        JPanel r1 = new JPanel(new FlowLayout(0, 8, 0));
        r1.setOpaque(false);
        r1.setAlignmentX(0.0f);
        Btn bFnt = new Btn(I18n.t("s1296","选 cjk.bin…"), Theme.inner(), Theme.txt(), false);
        bFnt.setPreferredSize(new Dimension(160, 34));
        bFnt.addActionListener(actionEvent -> Ui.pickFontFile(true));
        Btn bLang = new Btn(I18n.t("s1297","选 zh.json…"), Theme.inner(), Theme.txt(), false);
        bLang.setPreferredSize(new Dimension(160, 34));
        bLang.addActionListener(actionEvent -> Ui.pickFontFile(false));
        r1.add(bFnt);
        r1.add(bLang);
        JPanel r2 = new JPanel(new FlowLayout(0, 8, 0));
        r2.setOpaque(false);
        r2.setAlignmentX(0.0f);
        Btn bDlF = new Btn(Fonts.fntRaw == null ? I18n.t("s1305","下 cjk.bin") : I18n.t("s1306","换一份 cjk.bin"), Theme.acc(), Color.WHITE, false);
        bDlF.setPreferredSize(new Dimension(160, 34));
        bDlF.setEnabled(!Fonts.busy);
        bDlF.addActionListener(actionEvent -> Fonts.download(true));
        Btn bDlL = new Btn(Fonts.langRaw == null ? I18n.t("s1307","下 zh.json") : I18n.t("s1308","换一份 zh.json"), Theme.acc(), Color.WHITE, false);
        bDlL.setPreferredSize(new Dimension(160, 34));
        bDlL.setEnabled(!Fonts.busy);
        bDlL.addActionListener(actionEvent -> Fonts.download(false));
        r2.add(bDlF);
        r2.add(bDlL);
        src.add(Box.createVerticalStrut(6));
        src.add(r1);
        src.add(Box.createVerticalStrut(6));
        src.add(r2);
        Ui.addNote(src, I18n.t("s1329","选完当场核头和 CRC-32，对不上就不写。在线依次试 raw / jsDelivr / ghproxy，下完存桌面 DM32-PC\\font。"), 430);
        right.add(src);
        right.add(Box.createVerticalStrut(12));

        JPanel wr = Ui.cardPill(I18n.t("s1310","③ 写到电台"), null, null);
        Ui.fRow(wr, I18n.t("s1311","字库 + 目录"), Fonts.fntRaw == null ? I18n.t("s1293","还没选") : I18n.t("s1312","先写 0x2A1000，再重建目录"), null);
        Ui.fRow(wr, I18n.t("s1313","界面语言"), Fonts.langRaw == null ? I18n.t("s1293","还没选") : I18n.t("s1314","写进空槽，已有同语言就覆盖"), null);
        Btn bW = new Btn(I18n.t("s1317","写入电台"), Theme.red(), Color.WHITE, false);
        bW.setAlignmentX(0.0f);
        bW.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        bW.setEnabled(!Fonts.busy && (Fonts.fntRaw != null || Fonts.langRaw != null));
        bW.addActionListener(actionEvent -> {
            StringBuilder q = new StringBuilder();
            if (Fonts.fntRaw != null) q.append(I18n.t("s1318","· 字库：")).append(Fonts.fntName).append(' ').append(Fonts.mb(Fonts.fntRaw.length)).append('\n');
            if (Fonts.langRaw != null) q.append(I18n.t("s1319","· 界面：")).append(Fonts.langName).append('\n');
            q.append('\n').append(I18n.t("s1320","只动 0x280000–0x68C000，程序区和码表一个字节不碰。\n中途别拔线：字库 3.95 MB 全速约 6 分钟，只跑得起 115200 时要二十多分钟。\n\n写完到电台「设置 → 界面语言」里选一次中文，界面才换过来。"));
            if (JOptionPane.showConfirmDialog(App.INST, q.toString(), I18n.t("s1321","确认写入字库"), 2) != 0) {
                return;
            }
            if (Fonts.fntRaw != null) {
                Fonts.writeFont();
            } else {
                Fonts.writeLang();
            }
        });
        wr.add(Box.createVerticalStrut(4));
        wr.add(bW);
        Btn bDir = new Btn(I18n.t("s1322","只重建目录"), Theme.inner(), Theme.txt(), false);
        bDir.setAlignmentX(0.0f);
        bDir.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        bDir.setEnabled(!Fonts.busy);
        bDir.addActionListener(actionEvent -> Fonts.rebuildDir());
        wr.add(Box.createVerticalStrut(2));
        wr.add(bDir);
        Ui.addNote(wr, I18n.t("s1323","写入前按实物判据确认这块区在，不看族名猜。"), 430);
        right.add(wr);
        right.add(Box.createVerticalGlue());
    }

    /** 码表页右上「名字编码」：把这台固件按哪个编码画字讲清楚，一键整表重编译名字。 */
    static void nameFixDialog() {
        if (!Radio.identified()) {
            Ui.alert(I18n.t("s1458","先连上电台、读一次码表：名字按这台固件的编码重编译，得先认出是哪家固件。"));
            return;
        }
        int n = 0;
        for (OpenFw.Ch ch : Radio.channels) if (ch.recode) ++n;
        for (Cps.Contact c : Radio.contacts) if (c.recode) ++n;
        for (Cps.RxList l : Radio.rxLists) if (l.recode) ++n;
        for (Cps.Zone z : Radio.zones) if (z.recode) ++n;
        for (Cps.Dtmf d : Radio.dtmf) if (d.recode) ++n;
        String p = "<body style='width:430px;font-family:sans-serif'>"
                + "<b>" + Radio.versionText() + "</b><br><br>"
                + I18n.t("s1460","这台固件的名字按 <b>") + Text.nameKindText() + I18n.t("s1461","</b> 存（GB2312 一个汉字 2 字节，UTF-8 一个汉字 3 字节）。")
                + "<br><br>"
                + I18n.t("s1462","点确定会整表重读一遍，把写法不一样的名字重编译后写回：")
                + I18n.t("s1463","信道 / 联系人 / 接收组 / 区域 / DTMF 五张表，只写真正变了的 4 KB 扇区，写完逐段回读比对，对不上就停。")
                + "<br><br>"
                + (n > 0
                    ? I18n.t("s1464","已经读到的记录里有 <b>") + n + I18n.t("s1465","</b> 条要改。")
                    : I18n.t("s1466","现在读到的记录里没有要对齐的（也可能这几张表还没读，整表重扫照样能查出）。"))
                + (Radio.nameFixNote.isEmpty() ? "" : "<br><br><span style='color:#888'>" + I18n.t("s1467","上一次：") + Radio.nameFixNote + "</span>")
                + "</body>";
        int r = JOptionPane.showConfirmDialog(App.INST, p, I18n.t("s1459","名字编码"), 2);
        if (r == 0) {
            Conn.fixNames();
        }
    }

    /** 码表页右上「CSV 包」：导入 / 导出网页写频工具那 6 张表。 */
    static void csvPackDialog() {
        Object[] opts = {I18n.t("s1356","导入 zip…"), I18n.t("s1357","导出 zip…"), I18n.t("s1358","对到信道"), I18n.t("s1359","关")};
        while (true) {
            JPanel p = new JPanel();
            p.setOpaque(false);
            p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
            p.setPreferredSize(new Dimension(430, 0));
            JLabel t = new JLabel(I18n.t("s1360","网页写频工具导出的 6 张表"));
            t.setFont(F.of(0, 13));
            t.setForeground(Theme.txt());
            t.setAlignmentX(0.0f);
            p.add(t);
            p.add(Box.createVerticalStrut(8));
            JLabel n = new JLabel("<html><body style='width:400px'>"
                    + (CsvPack.note.isEmpty() ? I18n.t("s1361","还没动。") : CsvPack.note) + "</body></html>");
            n.setFont(F.of(0, 12));
            n.setForeground(Theme.sub());
            n.setAlignmentX(0.0f);
            p.add(n);
            p.add(Box.createVerticalStrut(10));
            JLabel w = new JLabel("<html><body style='width:400px'>"
                    + I18n.t("s1362","包里现在：") + CsvPack.pendSummary() + "<br>"
                    + I18n.t("s1363","导入只把信道对进来（第 i 条对第 i 条，多出来的算新增），联系人 / 区域 / 接收组 / DTMF / APRS 这一版只解析报数，不一起写。对完之后还要点信道页右上「写回电台」才真动电台。")
                    + "</body></html>");
            w.setFont(F.of(0, 11));
            w.setForeground(Theme.sub2());
            w.setAlignmentX(0.0f);
            p.add(w);
            int r = JOptionPane.showOptionDialog(App.INST, p, I18n.t("s1364","CSV 包"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opts, opts[0]);
            if (r == 0) {
                CsvPack.importZip();
            } else if (r == 1) {
                CsvPack.exportZip();
            } else if (r == 2) {
                CsvPack.applyPending();
            } else {
                return;
            }
        }
    }

    /** 字库页的紧凑行：一行里左标题右状态，比常规 62dp 行省一半高。 */
    static void fRow(JPanel panel, String label, String value, Color color) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(6, 2, 6, 2));
        JLabel a = new JLabel(label);
        a.setFont(F.of(0, 13));
        a.setForeground(Theme.txt());
        JLabel b = new JLabel(value);
        b.setFont(F.of(0, 11));
        b.setForeground(color == null ? Theme.sub2() : color);
        row.add(a, "West");
        row.add(b, "East");
        row.setAlignmentX(0.0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        row.setPreferredSize(new Dimension(100, 34));
        panel.add(row);
    }
    static void pickFontFile(boolean font) {
        JFileChooser fc = new JFileChooser(new File(System.getProperty("user.home"), "Desktop/DM32-PC"));
        fc.setDialogTitle(font ? I18n.t("s1296","选 cjk.bin") : I18n.t("s1297","选 zh.json"));
        if (font) {
            fc.setFileFilter(new FileNameExtensionFilter(I18n.t("s1326","字库文件 (*.bin)"), "bin"));
        } else {
            fc.setFileFilter(new FileNameExtensionFilter(I18n.t("s1327","语言文件 (*.json)"), "json"));
        }
        if (fc.showOpenDialog(App.INST) != 0) {
            return;
        }
        File f = fc.getSelectedFile();
        if (font) {
            Fonts.takeFont(f);
        } else {
            Fonts.takeLang(f);
        }
    }

    static String mhz(int n) {
        if (n <= 0) {
            return "-----";
        }
        return String.format(Locale.US, "%.4f", (double)n / 1000000.0);
    }

    static JComponent serial() {
        JTextArea jTextArea;
        String[] stringArray;
        JPanel jPanel = Ui.column();
        JPanel jPanel2 = Ui.column();
        Ui.addToCol(jPanel, Ui.subHead(I18n.t("s0365","连接与串口"), "home", I18n.t("s0397","首页")));
        JPanel jPanel3 = Ui.card(I18n.t("s0398","端口与链路"));
        String[] stringArray2 = Ser.ports();
        if (stringArray2.length > 0) {
            JLabel jLabel = new JLabel(I18n.t("s0500","系统认出 ") + stringArray2.length + I18n.t("s0501"," 个串口"));
            jLabel.setFont(F.of(0, 12));
            jLabel.setForeground(Theme.sub2());
            jLabel.setAlignmentX(0.0f);
            jPanel3.add(jLabel);
            jPanel3.add(Box.createVerticalStrut(8));
        }
        if (stringArray2.length > 0) {
            stringArray = stringArray2;
        } else {
            String[] stringArray3 = new String[1];
            stringArray = stringArray3;
            stringArray3[0] = I18n.t("s0400","（未发现串口）");
        }
        JComboBox<String> jComboBox = new JComboBox<String>(stringArray);
        Ui.styleCombo(jComboBox);
        jComboBox.setAlignmentX(0.0f);
        jComboBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        Ser.portBox = jComboBox;
        if (Ser.preferred != null) {
            Ser.selectPort(Ser.preferred);
        }
        jPanel3.add(jComboBox);
        jPanel3.add(Box.createVerticalStrut(8));
        JComboBox<String> jComboBox2 = new JComboBox<String>(new String[]{"115200", "57600", "9600"});
        Ui.styleCombo(jComboBox2);
        jComboBox2.setAlignmentX(0.0f);
        jComboBox2.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        jComboBox2.setEnabled(!Ser.open);
        jPanel3.add(jComboBox2);
        jPanel3.add(Box.createVerticalStrut(12));
        JPanel jPanel4 = new JPanel(new FlowLayout(0, 8, 0));
        jPanel4.setOpaque(false);
        jPanel4.setAlignmentX(0.0f);
        Btn btn = new Btn(Ser.open ? I18n.t("s0153","已打开") : I18n.t("s0401","打开串口"), Theme.acc(), Color.WHITE, false);
        btn.setEnabled(!Ser.open);
        Btn btn2 = new Btn(I18n.t("s0402","关闭"), Theme.inner(), Theme.txt(), false);
        btn2.setEnabled(Ser.open);
        btn.addActionListener(actionEvent -> {
            Object object = jComboBox.getSelectedItem();
            if (object == null) {
                return;
            }
            String string = object.toString().split("\\s+")[0];
            Ser.baud = Integer.parseInt(jComboBox2.getSelectedItem().toString());
            Ser.open(string);
            Ui.refresh();
        });
        btn2.addActionListener(actionEvent -> {
            Ser.close();
            Ui.refresh();
        });
        jPanel4.add(btn);
        jPanel4.add(btn2);
        Btn btn3 = new Btn(Ser.open ? I18n.t("s0403","自动找线") : I18n.t("s0403","自动找线"), Theme.inner(), Theme.txt(), false);
        btn3.setEnabled(!Ser.open);
        btn3.addActionListener(actionEvent -> {
            btn3.setText(I18n.t("s0404","找线中…"));
            btn3.setEnabled(false);
            Ser.log(I18n.t("s0405","自动找线：挨个口问一遍 0x52，大约要几秒"));
            new Thread(() -> {
                String string = Ser.findRadio();
                SwingUtilities.invokeLater(() -> {
                    btn3.setText(I18n.t("s0403","自动找线"));
                    btn3.setEnabled(!Ser.open);
                    if (string != null) {
                        Ser.preferred = string;
                        Ser.selectPort(string);
                    }
                });
            }, "find-radio").start();
        });
        jPanel4.add(btn3);
        jPanel3.add(jPanel4);
        jPanel3.add(Box.createVerticalStrut(8));
        Ui.addNote(jPanel3, I18n.t("s0406","DM32 是 115200 8N1。写频线常见 PL2303 / CH340，设备名一般是 COM3 往后的一个口；打开前先关掉别的串口助手。"));
        Ui.addToCol(jPanel, jPanel3);
        JPanel jPanel5 = Ui.card(I18n.t("s0407","收发日志"));
        Ser.area = jTextArea = new JTextArea(String.join((CharSequence)"\n", Ser.lines));
        jTextArea.setEditable(false);
        jTextArea.setLineWrap(true);
        jTextArea.setWrapStyleWord(false);
        jTextArea.setFont(new Font("Consolas", 0, 12));
        jTextArea.setBackground(Theme.bg2());
        jTextArea.setForeground(Theme.sub());
        jTextArea.setBorder(new EmptyBorder(10, 12, 10, 12));
        JScrollPane jScrollPane = new JScrollPane(jTextArea);
        jScrollPane.setBorder(BorderFactory.createLineBorder(Theme.sep()));
        jScrollPane.setPreferredSize(new Dimension(100, 260));
        jScrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
        jScrollPane.setAlignmentX(0.0f);
        jPanel5.add(jScrollPane);
        jPanel5.add(Box.createVerticalStrut(10));
        JPanel jPanel6 = new JPanel(new BorderLayout(8, 0));
        jPanel6.setOpaque(false);
        jPanel6.setAlignmentX(0.0f);
        JTextField jTextField = new JTextField("41 54 0D 0A");
        jTextField.setFont(new Font("Consolas", 0, 12));
        jTextField.setBackground(Theme.inner());
        jTextField.setForeground(Theme.txt());
        jTextField.setCaretColor(Theme.txt());
        jTextField.setBorder(new EmptyBorder(8, 10, 8, 10));
        Btn btn4 = new Btn(I18n.t("s0408","发送"), Theme.inner(), Theme.txt(), false);
        btn4.addActionListener(actionEvent -> Ser.send(jTextField.getText()));
        jPanel6.add((Component)jTextField, "Center");
        jPanel6.add((Component)btn4, "East");
        jPanel5.add(jPanel6);
        Ui.addNote(jPanel5, I18n.t("s0409","发 AT + 回车通常能看到电台回话；看到回话说明线是通的，码表读写走的是自动握手，不用手发。"));
        Ui.addToCol(jPanel2, jPanel5);
        return Ui.twoCols(jPanel, jPanel2);
    }

    static void styleCombo(JComboBox<String> jComboBox) {
        jComboBox.setFont(F.of(0, 12));
        jComboBox.setBackground(Theme.inner());
        jComboBox.setForeground(Theme.txt());
        jComboBox.setBorder(BorderFactory.createLineBorder(Theme.sep()));
        jComboBox.setRenderer(new DefaultListCellRenderer(){

            @Override
            public Component getListCellRendererComponent(JList<?> jList, Object object, int n, boolean bl, boolean bl2) {
                JLabel jLabel = (JLabel)super.getListCellRendererComponent(jList, object, n, bl, bl2);
                jLabel.setBorder(new EmptyBorder(6, 8, 6, 8));
                jLabel.setBackground(bl ? Theme.on() : Theme.inner());
                jLabel.setForeground(Theme.txt());
                return jLabel;
            }
        });
    }

    static JComponent stub(String string, String string2) {
        JPanel jPanel = Ui.column();
        JPanel jPanel2 = Ui.column();
        JPanel jPanel3 = Ui.card(string);
        JLabel jLabel = new JLabel("<html><div style='text-align:center;width:300px'><b style='font-size:14px'>" + string + I18n.t("s0410","还没接到 PC 版</b><br><br>") + string2 + "</div></html>");
        jLabel.setFont(F.of(0, 12));
        jLabel.setForeground(Theme.sub2());
        jLabel.setHorizontalAlignment(0);
        jLabel.setAlignmentX(0.0f);
        jLabel.setBorder(new EmptyBorder(30, 10, 34, 10));
        jPanel3.add(jLabel);
        Ui.addToCol(jPanel, jPanel3);
        JPanel jPanel4 = Ui.card(I18n.t("s0411","接入顺序"));
        Ui.addRow(jPanel4, I18n.t("s0412","1 · 串口通道"), I18n.t("s0413","选口、开关、收发字节：已做"), I18n.t("s0414","可试"), Theme.ok());
        Ui.addRow(jPanel4, I18n.t("s0415","2 · 握手与识别"), I18n.t("s0416","照手机版 Loader 的探测帧"), I18n.t("s0417","第二期"), Theme.sub2());
        Ui.addRow(jPanel4, I18n.t("s0418","3 · 读写码表 / 刷写 / 卫星"), I18n.t("s0419","协议层从 Java 搬过来"), I18n.t("s0420","第三期"), Theme.sub2());
        Ui.addToCol(jPanel2, jPanel4);
        return Ui.twoCols(jPanel, jPanel2);
    }

    static JButton zeroBtn() {
        JButton b = new JButton();
        b.setPreferredSize(new Dimension(0, 0));
        b.setMinimumSize(new Dimension(0, 0));
        b.setMaximumSize(new Dimension(0, 0));
        return b;
    }

    static void thinBar(JScrollPane sp) {
        final JScrollBar bar = sp.getVerticalScrollBar();
        bar.setPreferredSize(new Dimension(8, 0));
        bar.setOpaque(false);
        bar.setUI(new javax.swing.plaf.basic.BasicScrollBarUI(){

            @Override
            protected JButton createDecreaseButton(int i) {
                return Ui.zeroBtn();
            }

            @Override
            protected JButton createIncreaseButton(int i) {
                return Ui.zeroBtn();
            }

            @Override
            protected void paintTrack(Graphics graphics, JComponent jComponent, Rectangle rectangle) {
            }

            @Override
            protected void paintThumb(Graphics graphics, JComponent jComponent, Rectangle rect) {
                if (!bar.isEnabled() || rect.height <= 0 || rect.width <= 0) {
                    return;
                }
                Graphics2D g = (Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.isDark() ? Theme.sub2() : Theme.sub());
                int w = 5;
                g.fillRoundRect(rect.x + (rect.width - w) / 2, rect.y + 1, w, Math.max(6, rect.height - 2), 5, 5);
                g.dispose();
            }
        });
    }

    static void tighten(Container c) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JScrollPane) {
                Ui.thinBar((JScrollPane)ch);
            }
            if (ch instanceof RoundPanel) {
                JComponent jc = (JComponent)ch;
                if (jc.getMaximumSize().height >= 30000) {
                    Dimension d = jc.getPreferredSize();
                    if (d.height > 40 && d.height < 2000) {
                        jc.setMaximumSize(new Dimension(Integer.MAX_VALUE, d.height + 6));
                    }
                }
            }
            if (ch instanceof Container) {
                Ui.tighten((Container)ch);
            }
        }
    }

    /** 只给离屏渲染用：塞几条假信道 / 卫星，让空态之外的样子也能出图，不碰串口。 */
    static void demoData() {
        Radio.ready = true;
        Radio.ver = "v0.12.9-zh";
        Radio.family = "OpenDMR";
        Radio.info = "OpenDMR v0.12.9-zh\nDM-32UV\ncodeplug 77 ch / 13 sat";
        Radio.channels.clear();
        String[][] d = new String[][]{{"本地直频", "438.5000", "438.5000", "3", "1"}, {"APRS 144.640", "144.6400", "144.6400", "1", "1"}, {"中继 R2", "439.8500", "434.8500", "2", "7"}};
        for (int i = 0; i < d.length; i++) {
            OpenFw.Ch c = new OpenFw.Ch();
            c.kind = Radio.kind;
            c.number = i + 1;
            c.addr = 0x400 + i * 0x38;
            c.name = d[i][0];
            c.rxHz = (int)Math.round(Double.parseDouble(d[i][1]) * 1000000.0);
            c.txHz = (int)Math.round(Double.parseDouble(d[i][2]) * 1000000.0);
            c.mode = Integer.parseInt(d[i][3]);
            c.slot = Integer.parseInt(d[i][4]);
            c.colour = 1;
            c.power = 255;
            c.squelch = 4;
            c.aprs = i == 0 ? 12 : 0;
            c.aliasTs1 = i == 0 ? 1 : 0;
            c.aliasTs2 = i == 1 ? 2 : 0;
            Radio.channels.add(c);
        }
        Radio.sats.clear();
        for (int i = 0; i < 3; i++) {
            Satellite.InRadio sat = new Satellite.InRadio();
            sat.name = new String[]{"ISS", "SO-50", "AO-91"}[i];
            sat.catalogId = new int[]{25544, 27607, 43017}[i];
            sat.rxHz = new int[]{145800000, 145850000, 145960000}[i];
            sat.txHz = new int[]{145800000, 436795000, 435250000}[i];
            sat.aprsRxHz = i == 0 ? 145825000 : 0;
            Radio.sats.add(sat);
        }
        // APRS 台站演示数据（离线出图用）
        Radio.aprs.clear();
        String[][] ap = {
                {"1", "N0CALL", "9", "WIDE2-1", "", "/", "[", "DM32 手持 / 144.640", "144.6400", "Yes", "No", "0.0000", "0.0000", "No", "Yes", "0"},
                {"2", "N0CALL", "7", "WIDE1-1", "", "/", ">", "车队信标", "", "No", "Yes", "0.0000", "0.0000", "Yes", "No", "2"}};
        for (String[] r : ap) Radio.aprs.add(r);
        Radio.aprsNote = "";
        Ui.splitSel.put("cps", "ch:1");
        Ui.splitSel.put("aprs", "ap:1");
    }

    static JPanel build() {
        Ui.liveReset();
        root = new JPanel(new BorderLayout()){

            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D graphics2D = (Graphics2D)graphics.create();
                Theme.paintBackdrop(graphics2D, this.getWidth(), this.getHeight());
                graphics2D.dispose();
            }
        };
        root.add((Component)Ui.sidebar(), "West");
        root.add((Component)Ui.main(), "Center");
        Ui.tighten(root);
        return root;
    }

    static JPanel sidebar() {
        final Color shell = Theme.skin == 4 ? Color.decode("#1E2657") : Theme.bg2();
        JPanel jPanel = new JPanel(new BorderLayout()){

            @Override
            protected void paintComponent(Graphics graphics) {
                if (Theme.material == 0) {
                    graphics.setColor(shell);
                    graphics.fillRect(0, 0, this.getWidth(), this.getHeight());
                    return;
                }
                Graphics2D graphics2D = (Graphics2D)graphics.create();
                graphics2D.setColor(Theme.alpha(shell, Theme.isDark() ? 196 : 212));
                graphics2D.fillRect(0, 0, this.getWidth(), this.getHeight());
                graphics2D.dispose();
            }
        };
        jPanel.setOpaque(Theme.material == 0);
        jPanel.setBackground(shell);
        jPanel.setPreferredSize(new Dimension(212, 100));
        jPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.sep()));
        JPanel jPanel2 = new JPanel();
        jPanel2.setOpaque(false);
        jPanel2.setLayout(new BoxLayout(jPanel2, 1));
        jPanel2.setBorder(new EmptyBorder(22, 18, 0, 18));
        JLabel jLabel = new JLabel("DM32");
        jLabel.setFont(F.of(1, 24));
        jLabel.setForeground(Theme.txt());
        jLabel.setAlignmentX(0.0f);
        JLabel jLabel2 = new JLabel(I18n.t("s0421","工具箱 · PC") + " " + Ui.VER);
        jLabel2.setFont(F.of(0, 11));
        jLabel2.setForeground(Theme.sub2());
        jLabel2.setAlignmentX(0.0f);
        jPanel2.add(jLabel);
        jPanel2.add(jLabel2);
        jPanel.add((Component)jPanel2, "North");
        JPanel jPanel3 = new JPanel();
        jPanel3.setOpaque(false);
        jPanel3.setLayout(new BoxLayout(jPanel3, 1));
        jPanel3.setBorder(new EmptyBorder(22, 10, 0, 10));
        String[][] stringArrayArray = new String[][]{{"home", I18n.t("s0397","首页")}, {"cps", I18n.t("s0149","码表")}, {"sat", I18n.t("s0165","卫星")}, {"backup", I18n.t("s0167","备份")}, {"firmware", I18n.t("s0169","固件")}, {"adv", I18n.t("s0396","设置")}};
        navBtns.clear();
        for (String[] stringArray : stringArrayArray) {
            NavBtn navBtn = new NavBtn(stringArray[1]);
            navBtn.setBorder(new EmptyBorder(10, 14, 10, 10));
            navBtn.setOn(stringArray[0].equals(page)
                    || stringArray[0].equals("cps") && Ui.isCpsPage(page)
                    || stringArray[0].equals("firmware") && (page.equals("firmware") || page.equals("fwlist") || page.equals("flash"))
                    || stringArray[0].equals("adv") && (page.equals("adv") || page.equals("serial")));
            navBtn.addActionListener(actionEvent -> {
                page = stringArray[0];
                Ui.splitScroll.clear();
                Ui.refresh();
            });
            navBtn.setAlignmentX(0.0f);
            navBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            jPanel3.add(navBtn);
            jPanel3.add(Box.createVerticalStrut(2));
            navBtns.add(navBtn);
        }
        jPanel.add((Component)jPanel3, "Center");
        JLabel jLabel3 = new JLabel("<html>v" + Ui.VER + " · BD7MSL</html>");
        jLabel3.setFont(F.of(0, 11));
        jLabel3.setForeground(Theme.sub2());
        jLabel3.setBorder(new EmptyBorder(0, 18, 18, 18));
        jPanel.add((Component)jLabel3, "South");
        return jPanel;
    }

    static boolean isSubPage(String string) {
        return string.equals("zones") || string.equals("contacts") || string.equals("rxl") || string.equals("dtmf");
    }

    static JPanel main() {
        JPanel jPanel = new JPanel(new BorderLayout());
        jPanel.setOpaque(false);
        jPanel.add((Component)Ui.topbar(), "North");
        content = new TrackPanel();
        content.setLayout(new BoxLayout(content, 1));
        content.setBorder(new EmptyBorder(20, 24, 20, 24));
        JPanel jPanel2 = new JPanel(new BorderLayout());
        jPanel2.setOpaque(false);
        jPanel2.setAlignmentX(0.5f);
        boolean split = Ui.isSplitPage();
        boolean fill = split || page.equals("home") || page.equals("firmware") || page.equals("fwlist");
        int maxW = split ? CONTENT_MAX_W : (Ui.isSubPage(page) ? SUB_MAX_W : CONTENT_MAX_W);
        jPanel2.setMaximumSize(new Dimension(maxW, Integer.MAX_VALUE));
        if (fill) {
            jPanel2.setPreferredSize(new Dimension(maxW - 40, 600));
            jPanel2.add((Component)Ui.page(page), "Center");
        } else {
            jPanel2.add((Component)Ui.page(page), "North");
        }
        content.add(jPanel2);
        // 一级页锁死不滚：内容按一屏设计，超出去也不给拉。只有串口详情这种"终端"页留滚动。
        if ("serial".equals(page)) {
            JScrollPane sp = new JScrollPane(content);
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(18);
            sp.setHorizontalScrollBarPolicy(31);
            jPanel.add((Component)sp, "Center");
        } else {
            JPanel host = new JPanel(new BorderLayout());
            host.setOpaque(false);
            host.add((Component)content, "North");
            jPanel.add((Component)host, "Center");
        }
        return jPanel;
    }

    static JPanel topbar() {
        final Color shell = Theme.skin == 4 ? Color.decode("#2A2C60") : Theme.bg();
        JPanel jPanel = new JPanel(new BorderLayout()){

            @Override
            protected void paintComponent(Graphics graphics) {
                if (Theme.material == 0) {
                    graphics.setColor(shell);
                    graphics.fillRect(0, 0, this.getWidth(), this.getHeight());
                    return;
                }
                Graphics2D graphics2D = (Graphics2D)graphics.create();
                graphics2D.setColor(Theme.alpha(shell, Theme.isDark() ? 190 : 206));
                graphics2D.fillRect(0, 0, this.getWidth(), this.getHeight());
                graphics2D.dispose();
            }
        };
        jPanel.setOpaque(Theme.material == 0);
        jPanel.setBackground(shell);
        jPanel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.sep()), new EmptyBorder(14, 24, 14, 24)));
        JPanel jPanel2 = new JPanel(new FlowLayout(0, 8, 0));
        jPanel2.setOpaque(false);
        pillCable = new Pill((String)(Ser.open ? I18n.t("s0502","● 串口已打开 ") + Ser.baud : I18n.t("s0423","● 写频线未接")), Ser.open ? Theme.ok() : Theme.sub2());
        pillRadio = new Pill((String)(Radio.identified() ? I18n.t("s0503","电台 ") + Radio.versionText() : (Ser.open ? I18n.t("s0424","电台：等待握手") : I18n.t("s0425","电台未识别"))), Radio.identified() ? Theme.ok() : (Ser.open ? Theme.acc() : Theme.sub2()));
        Ui.clickable(pillCable, () -> {
            page = "serial";
            Ui.refresh();
        });
        Ui.clickable(pillRadio, () -> {
            page = "serial";
            Ui.refresh();
        });
        jPanel2.add(pillCable);
        jPanel2.add(pillRadio);
        jPanel.add((Component)jPanel2, "West");
        JPanel jPanel3 = new JPanel(new FlowLayout(2, 8, 0));
        jPanel3.setOpaque(false);
        Btn btn = new Btn(Radio.busy ? I18n.t("s0426","读取中…") : (Radio.ready ? I18n.t("s0162","重读码表") : I18n.t("s0427","连接电台")), Theme.acc(), Color.WHITE, false);
        btn.setEnabled(!Radio.busy);
        btn.addActionListener(actionEvent -> {
            if (Ser.ensureOpen()) {
                Conn.start();
            } else {
                page = "serial";
                Ui.refresh();
            }
        });
        jPanel3.add(btn);
        jPanel.add((Component)jPanel3, "East");
        return jPanel;
    }

    static void pickBg() {
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
        fc.setDialogTitle(I18n.t("s0445","背景图"));
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG / JPG", new String[]{"png", "jpg", "jpeg", "bmp", "gif"}));
        if (fc.showOpenDialog(App.INST) == 0 && fc.getSelectedFile() != null) {
            Theme.bgFile = fc.getSelectedFile().getAbsolutePath();
            Theme.loadBg();
            Theme.save();
            Ui.refresh();
        }
    }

    static void refresh() {
        JPanel jPanel = Ui.build();
        if (App.INST != null) {
            App.INST.setContentPane(jPanel);
            App.INST.revalidate();
            App.INST.repaint();
        }
    }

    static void resize() {
    }

    static void alert(String string) {
        JOptionPane.showMessageDialog(App.INST, string, I18n.t("s0428","提示"), 1);
    }

    static void paintState() {
        SwingUtilities.invokeLater(() -> {
            if (pillCable != null) {
                pillCable.set((String)(Ser.open ? I18n.t("s0502","● 串口已打开 ") + Ser.baud : I18n.t("s0423","● 写频线未接")), Ser.open ? Theme.ok() : Theme.sub2());
            }
            if (pillRadio != null) {
                pillRadio.set((String)(Radio.identified() ? I18n.t("s0503","电台 ") + Radio.versionText() : (Ser.open ? I18n.t("s0424","电台：等待握手") : I18n.t("s0425","电台未识别"))), Radio.identified() ? Theme.ok() : (Ser.open ? Theme.acc() : Theme.sub2()));
            }
            if (lblStage != null) {
                if (Radio.busy) {
                    lblStage.setText(Radio.stage + (String)(Radio.pct > 0 ? "  " + Radio.pct + "%" : ""));
                } else if (!Radio.err.isEmpty()) {
                    lblStage.setText(I18n.t("s0429","上次失败：") + Radio.err);
                } else {
                    lblStage.setText("");
                }
            }
        });
    }

    static void shot(String string) throws Exception {
        if (!Theme.forced) {
            Theme.load();
        }
        JPanel jPanel = Ui.build();
        int n = Integer.getInteger("shot.w", 1180);
        int n2 = Integer.getInteger("shot.h", 760);
        jPanel.setSize(n, n2);
        Ui.layoutAll(jPanel);
        BufferedImage bufferedImage = new BufferedImage(n, n2, 1);
        Graphics2D graphics2D = bufferedImage.createGraphics();
        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics2D.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        jPanel.paint(graphics2D);
        graphics2D.dispose();
        ImageIO.write((RenderedImage)bufferedImage, "png", new File(string));
        System.out.println("shot -> " + string);
    }

    static void layoutAll(Container container) {
        container.doLayout();
        for (Component component : container.getComponents()) {
            if (!(component instanceof Container)) continue;
            Ui.layoutAll((Container)component);
        }
    }

    private static /* synthetic */ void toggleSat(JCheckBox jCheckBox, Satellite.Record record, ActionEvent actionEvent) {
        if (jCheckBox.isSelected()) {
            satSel.add(Ui.keyOf(record));
        } else {
            satSel.remove(Ui.keyOf(record));
        }
        // 0.30：勾一下就存一次，重启还记着
        Ui.satPickSave();
    }

    static {
        navs = new JPanel[0];
        navBtns = new ArrayList<NavBtn>();
        mdSel = -1;
    }

    static class TrackPanel
    extends JPanel
    implements Scrollable {
        TrackPanel() {
            this.setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return this.getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle rectangle, int n, int n2) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle rectangle, int n, int n2) {
            return 220;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return Ui.isSplitPage() || Ui.page.equals("home");
        }
    }
    // ================= 0.28：开机画面（设置 → 开机画面） =================
    // 手机版 2.28.0 起这块是「一张图两条通道」，PC 之前只有一句「暂不支持」。这里照手机那条动线搬：
    //   读电台现在这张 → 选图（立刻按 240×320 铺满裁给出预览）→ 写进电台 → 回读核对；写坏了点「恢复固件自带」。
    // 版式照 iOS inset 卡片：预览在左、值在右，一页只留一个主按钮（写进电台）。
    /** 挑进来还没写的那张：原始 ARGB + 宽高 */
    static int[] bootRaw = null;
    static int bootRawW = 0, bootRawH = 0;
    static String bootRawName = "";
    /** 按 240×320 铺满裁好后的预览像素（和真正写进去的完全一致） */
    static int[] bootFit = null;
    /** 预览框：240×320 的 0.45 倍，竖着放两个也不占一屏 */
    static final int PV_W = 108, PV_H = 144;

    /** 预览底板：圆角，没图就居中一行灰字。 */
    static JComponent artPreview(int[] px, int w, int h, int dw, int dh, String empty) {
        JPanel p = new JPanel() {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g2 = (Graphics2D) graphics.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.setColor(Theme.inner());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                if (px == null || px.length < w * h) {
                    g2.setColor(Theme.sub2());
                    g2.setFont(F.of(0, 10));
                    String s = empty == null ? "" : empty;
                    int tw = g2.getFontMetrics().stringWidth(s);
                    g2.drawString(s, Math.max(4, (getWidth() - tw) / 2), getHeight() / 2);
                } else {
                    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    img.setRGB(0, 0, w, h, px, 0, w);
                    g2.drawImage(img, 0, 0, getWidth(), getHeight(), null);
                    g2.setColor(Theme.sep());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                }
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setAlignmentX(0.0f);
        p.setPreferredSize(new Dimension(dw, dh));
        p.setMinimumSize(new Dimension(dw, dh));
        p.setMaximumSize(new Dimension(dw, dh));
        return p;
    }

    /** 两个动作并排、同宽同款式（读/恢复都走这条，别再各写一份）。 */
    static JPanel pairRow(Btn a, Btn b) {
        JPanel rw = new JPanel(new GridLayout(1, 2, 8, 0));
        rw.setOpaque(false);
        rw.setAlignmentX(0.0f);
        rw.setPreferredSize(new Dimension(100, 38));
        rw.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        rw.add(a);
        rw.add(b);
        return rw;
    }

    /** 预览在左、值在右的一行（两个预览都用这个，别一个左一个右）。 */
    static JPanel previewRow(JComponent preview, java.util.function.Consumer<JPanel> fill) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setAlignmentX(0.0f);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, PV_H));
        row.setPreferredSize(new Dimension(100, PV_H));
        row.add(preview, "West");
        JPanel values = new JPanel();
        values.setOpaque(false);
        values.setLayout(new BoxLayout(values, 1));
        fill.accept(values);
        row.add(values, "Center");
        return row;
    }

    static void bootPanels(JPanel left, JPanel right) {
        String route = Radio.bootRoute == null ? "" : Radio.bootRoute;
        boolean has = Radio.bootPx != null;

        JPanel now = Ui.cardPill(I18n.t("s2245", "电台里现在这张"),
                has ? I18n.t("s2242", "有图") : (route.isEmpty() ? I18n.t("s2243", "没读过") : I18n.t("s2244", "没设过")),
                has ? Theme.ok() : Theme.sub2());
        int pw = !has ? Artwork.BW : (Radio.bootPx.length == Artwork.BW * Artwork.BH ? Artwork.BW : Artwork.W);
        int ph = pw == Artwork.BW ? Artwork.BH : Artwork.H;
        String routeText = route.isEmpty() ? I18n.t("s2248", "按识别到的固件自动选")
                : ("block".equals(route) ? I18n.t("s2249", "OpenDMR 区块 240×320") : I18n.t("s2250", "0x29 槽 0 120×160"));
        now.add(Ui.previewRow(Ui.artPreview(Radio.bootPx, pw, ph, PV_W, PV_H,
                has ? null : I18n.t("s2246", "还没读")), values -> {
            Ui.kvRow(values, I18n.t("s2247", "通道"), routeText);
            Ui.kvRow(values, I18n.t("s2277", "这张图"), has ? I18n.t("s2278", "电台里有") : I18n.t("s2244", "没设过"));
        }));
        if (!Radio.bootNote.isEmpty()) Ui.addNote(now, Radio.bootNote, 300);
        Btn bRead = new Btn(I18n.t("s2252", "读电台这张"), Theme.inner(), Theme.txt(), false);
        bRead.setPreferredSize(new Dimension(10, 38));
        bRead.setEnabled(!Radio.busy);
        bRead.addActionListener(actionEvent -> Conn.readBoot());
        Btn bClear = new Btn(I18n.t("s2224", "恢复固件自带"), Theme.inner(), Theme.txt(), false);
        bClear.setPreferredSize(new Dimension(10, 38));
        bClear.setEnabled(!Radio.busy && has);
        bClear.addActionListener(actionEvent -> Ui.confirmClearBoot());
        now.add(Box.createVerticalStrut(10));
        now.add(Ui.pairRow(bRead, bClear));
        left.add(now);
        left.add(Box.createVerticalStrut(12));

        JPanel pick = Ui.cardPill(I18n.t("s2258", "换一张"), Ui.bootRaw == null ? null : I18n.t("s2259", "已选"),
                Ui.bootRaw == null ? Theme.sub2() : Theme.acc());
        pick.add(Ui.previewRow(Ui.artPreview(Ui.bootFit, Artwork.BW, Artwork.BH, PV_W, PV_H,
                I18n.t("s2260", "还没选图")), values -> {
            Ui.kvRow(values, I18n.t("s2261", "选的图"), Ui.bootRaw == null ? I18n.t("s2262", "还没选") : Ui.bootRawName);
            Ui.kvRow(values, I18n.t("s2272", "缩放"), I18n.t("s2273", "盖满、居中裁"));
        }));
        Btn bPick = new Btn(I18n.t("s2263", "选图片…"), Theme.inner(), Theme.txt(), false);
        bPick.setPreferredSize(new Dimension(10, 38));
        bPick.addActionListener(actionEvent -> Ui.pickBootImage());
        Btn bWrite = new Btn(Radio.busy ? I18n.t("s0189", "正在写…") : I18n.t("s2264", "写进电台"),
                Theme.acc(), Color.WHITE, false);
        bWrite.setPreferredSize(new Dimension(10, 38));
        bWrite.setEnabled(!Radio.busy && Ui.bootRaw != null);
        bWrite.addActionListener(actionEvent -> Ui.writeBootPick());
        pick.add(Box.createVerticalStrut(10));
        pick.add(Ui.pairRow(bPick, bWrite));
        left.add(pick);
        left.add(Box.createVerticalGlue());

        JPanel rules = Ui.cardPill(I18n.t("s2267", "两条通道"), null, null);
        Ui.kvRow(rules, I18n.t("s2268", "OpenDMR 系"), I18n.t("s2269", "区块 38432 字节"));
        Ui.kvRow(rules, I18n.t("s2270", "RadioFoundry 系"), I18n.t("s2271", "0x29 槽 0"));
        Ui.addNote(rules, I18n.t("s2274", "开机画面只在开机那一下显示；改坏了也不会变砖——固件自带那张始终还在，"
                + "点「恢复固件自带」就回去。写前会把要动的扇区存进「我的备份」，写完回读逐字节核对。"), 330);
        right.add(rules);
        right.add(Box.createVerticalStrut(12));

        JPanel tip = Ui.cardPill(I18n.t("s2275", "做好一张图的建议"), null, null);
        Ui.addNote(tip, I18n.t("s2276", "· 主体放中间：左右各约一成半会被裁掉\n"
                + "· 只有 16 个色，深色渐变会成色带，尽量纯色块或高对比\n"
                + "· 左边预览就是写进电台的真样子（已按 240×320 盖满裁过）"), 330);
        right.add(tip);
        right.add(Box.createVerticalGlue());
    }

    static void pickBootImage() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(I18n.t("s2253", "选一张图当开机画面"));
        fc.setFileFilter(new FileNameExtensionFilter(
                I18n.t("s2254", "图片 (*.png, *.jpg, *.bmp, *.gif)"), "png", "jpg", "jpeg", "bmp", "gif"));
        if (fc.showOpenDialog(App.INST) != 0) return;
        try {
            BufferedImage img = ImageIO.read(fc.getSelectedFile());
            if (img == null) {
                Ui.alert(I18n.t("s2255", "这张图读不出来（格式不支持）"));
                return;
            }
            int w = img.getWidth(), h = img.getHeight();
            int[] px = img.getRGB(0, 0, w, h, null, 0, w);
            Ui.bootRaw = px;
            Ui.bootRawW = w;
            Ui.bootRawH = h;
            Ui.bootRawName = fc.getSelectedFile().getName() + "（" + w + "×" + h + "）";
            Ui.bootFit = Artwork.fitBig(px, w, h);
            Ui.refresh();
        }
        catch (Throwable throwable) {
            Ui.alert(I18n.t("s2256", "选图失败：") + throwable.getMessage());
        }
    }

    static void writeBootPick() {
        if (Ui.bootRaw == null) {
            Ui.alert(I18n.t("s2266", "先选一张图"));
            return;
        }
        int[] big = Ui.bootFit != null ? Ui.bootFit : Artwork.fitBig(Ui.bootRaw, Ui.bootRawW, Ui.bootRawH);
        Conn.writeBoot(big);
    }

    /**
     * 刷之前那一问：能正常开机 → 读一遍电台信息、是 OpenDMR 就在线升级；不能 → 提示关机按住 SK1+PTT 进更新模式。
     * 这里必须给真按钮（不是只有一行字），因为两条路的操作完全不同。
     */
    static void askBootable(File f) {
        JPanel q = new JPanel();
        q.setOpaque(false);
        q.setLayout(new BoxLayout(q, 1));
        JLabel t = new JLabel(I18n.t("s2295", "刷入「") + f.getName() + I18n.t("s2296", "」前先回答一句"));
        t.setFont(F.of(1, 13));
        t.setForeground(Theme.txt());
        t.setAlignmentX(0.0f);
        q.add(t);
        q.add(Box.createVerticalStrut(6));
        JTextArea a = new JTextArea(I18n.t("s2297",
                "· 能正常开机：读一遍电台信息，是 OpenDMR 就直接在线升级（不用按键、不用关机）\n"
                        + "· 不能开机：提示你关机 → 按住 SK1 + PTT → 开机，进更新模式整片刷\n\n"
                        + "刷写期间不要断电、不要拔线。"));
        a.setLineWrap(true);
        a.setWrapStyleWord(false);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setFont(F.of(0, 11));
        a.setForeground(Theme.sub2());
        a.setPreferredSize(new Dimension(430, 92));
        a.setAlignmentX(0.0f);
        q.add(a);
        Object[] opts = new Object[]{I18n.t("s2288", "能正常开机"), I18n.t("s2289", "不能开机")};
        int r = JOptionPane.showOptionDialog(App.INST, q, I18n.t("s0318", "确认刷写"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        if (r == 0) {
            FlashJob.run(f, true);
        } else if (r == 1) {
            int n = JOptionPane.showConfirmDialog(App.INST,
                    I18n.t("s2298", "现在去电台上：关机 → 按住 SK1 + PTT → 开机，屏幕常亮绿灯后点「好了」。\n\n"
                            + "接上以后程序会在 45 秒内等 loader 应答。"),
                    I18n.t("s2299", "进更新模式"), 2);
            if (n == 0) FlashJob.run(f, false);
        }
    }

    static void confirmClearBoot() {
        int n = JOptionPane.showConfirmDialog(App.INST,
                I18n.t("s2257", "把电台里的开机画面清回固件自带那张？\n\n"
                        + "· OpenDMR 系：块体全填 FF（固件当成没设过）\n"
                        + "· RadioFoundry 系：清 0x29 槽 0\n"
                        + "· 写前会先把要动的扇区存进「我的备份」"),
                I18n.t("s2224", "恢复固件自带"), 2);
        if (n == 0) Conn.clearBoot();
    }
}
