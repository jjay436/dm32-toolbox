/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.Artwork;
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.Codeplug;
import com.dm32.toolbox.Cps;
import com.dm32.toolbox.DebugLink;
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.NameFix;
import com.dm32.toolbox.Text;
import com.dm32.toolbox.OpenDmr;
import com.dm32.toolbox.OpenFw;
import com.dm32.toolbox.Radio;
import com.dm32.toolbox.Satellite;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

class Conn {
    static volatile boolean running = false;

    Conn() {
    }

    static void start() {
        if (running) {
            return;
        }
        if (!Ser.open || Ser.port == null) {
            Ui.alert(I18n.t("s0010","先在「串口」页选一个口并打开"));
            return;
        }
        running = true;
        Radio.busy = true;
        Radio.err = "";
        Radio.pct = 0;
        Radio.stage = I18n.t("s0011","探通道");
        Radio.reset();
        Ser.log(I18n.t("s0012","开始连电台：先探 0x52 慢通道（原厂固件只开这个，A5 5A 调试口是关着的）"));
        Ui.paintState();
        Thread thread = new Thread(() -> {
            Ser.sniff = false;
            Link link = new Link(Ser.port);
            try {
                List<OpenFw.Ch> list;
                boolean[][] blArrayArray = new boolean[][]{{true, true}, {false, false}, {true, false}, {false, true}};
                boolean bl = false;
                String string = "";
                Integer n3 = null;
                try {
                    n3 = Conn.probe52(link, null);
                }
                catch (Throwable throwable) {
                    // empty catch block
                }
                if (n3 != null) {
                    Ser.log(I18n.t("s0504","通道通了（没动信号线 · 驱动默认）· 头一包 ") + n3 + I18n.t("s0490"," 字节"));
                    Radio.ver = I18n.t("s0013","原厂固件 · CPS 区 1");
                    bl = true;
                }
                for (boolean[] cand : blArrayArray) {
                    if (bl) break;
                    Conn.dtr(cand[0], cand[1]);
                    try {
                        Thread.sleep(80L);
                    }
                    catch (InterruptedException interruptedException) {
                        // empty catch block
                    }
                    Integer got = Conn.probe52(link, cand);
                    if (got == null) continue;
                    Ser.log(I18n.t("s0014","通道通了（DTR=") + cand[0] + " RTS=" + cand[1] + I18n.t("s0505","）· 头一包 ") + got + I18n.t("s0490"," 字节"));
                    Radio.ver = I18n.t("s0013","原厂固件 · CPS 区 1");
                    bl = true;
                    break;
                }
                if (!bl) {
                    for (boolean[] cand : blArrayArray) {
                        Conn.dtr(cand[0], cand[1]);
                        try {
                            link.resetInput();
                            String ver = new DebugLink(link, 1500).version();
                            if (ver == null || ver.trim().isEmpty()) continue;
                            Ser.log(I18n.t("s0015","A5 5A 调试口回话了（DTR=") + cand[0] + " RTS=" + cand[1] + "）：" + ver.trim());
                            throw new FlashError(I18n.t("s0016","这台是开放固件（版本「") + ver.trim() + I18n.t("s0017","」），码表结构跟原厂不一样。\n这一版先只认原厂码表，开放固件那套是下一步。")).withTag("open");
                        }
                        catch (FlashError flashError) {
                            if ("open".equals(flashError.tag) || String.valueOf(flashError.getMessage()).startsWith("这台是开放固件")) {
                                throw flashError;
                            }
                            string = String.valueOf(flashError.getMessage());
                        }
                        catch (Throwable throwable) {
                            string = String.valueOf(throwable.getMessage());
                        }
                    }
                    throw new FlashError(I18n.t("s0018","两个通道都没通（最后一句：") + string + I18n.t("s0019","）。\n先按这三条查：①电台开着、停在主界面；②线插的是写频口不是耳机口；③原厂 CPS 软件已关掉（同一个口不能被两个程序同时开）。\n细节都在 link.log 里。"));
                }
                Radio.stage = I18n.t("s0020","识别固件");
                Ui.paintState();
                long t0 = System.currentTimeMillis();
                long[] lArray = new long[]{0L};
                String od = null;
                try {
                    od = OpenDmr.probe(link);
                }
                catch (Throwable throwable) {
                    // empty catch block
                }
                if (od != null) {
                    Radio.family = "OpenDMR";
                    Radio.info = od;
                    Radio.ver = Conn.pickVer(od);
                    Radio.kind = 1;
                    Radio.cd = OpenDmr.customBase(0);
                    Radio.applyNameKind();          // 名字编码跟着这家固件走（OpenDMR = GB2312）
                    Ser.log(I18n.t("s0021","认出开放固件：") + Radio.versionText() + I18n.t("s0506"," · 码表按 OpenGD77 布局（custom data 0x") + Integer.toHexString(Radio.cd) + "）");
                    Radio.stage = I18n.t("s0022","读信道");
                    Ui.paintState();
                    list = OpenFw.list(link, Radio.kind, 0, (n, n2) -> {
                        long l = System.currentTimeMillis();
                        if (l - lArray[0] < 150L) {
                            return;
                        }
                        lArray[0] = l;
                        Radio.pct = n2 <= 0 ? 0 : (int)(100L * (long)n / (long)n2);
                        Radio.stage = I18n.t("s0507","读信道 ") + n + "/" + n2;
                        Ui.paintState();
                    });
                    Radio.channels = list;
                    Radio.ready = true;
                    Radio.at = System.currentTimeMillis();
                    Radio.pct = 100;
                    Radio.stage = "";
                    Ser.log(I18n.t("s0023","读信道完成：") + list.size() + I18n.t("s0508"," 条 · 用时 ") + (System.currentTimeMillis() - t0) / 1000L + I18n.t("s0509"," 秒"));
                    // APRS 台站（0x1588，8 条 × 64）跟着同一次连接一起读，免得为了它再连一遍
                    try {
                        Radio.aprsRaw = OpenFw.readAprs(link);
                        Radio.aprs = OpenFw.parseAprs(Radio.aprsRaw);
                        Radio.aprsNote = Radio.aprs.isEmpty() ? I18n.t("s1065","电台里没建 APRS 台站") : "";
                        Ser.log(I18n.t("s1066","读 APRS 台站：") + Radio.aprs.size() + I18n.t("s1067"," 条"));
                    }
                    catch (Throwable throwable) {
                        Radio.aprsRaw = null;
                        Radio.aprs = new ArrayList<>();
                        Radio.aprsNote = String.valueOf(throwable.getMessage());
                        Ser.log(I18n.t("s1068","APRS 台站没读出来：") + Radio.aprsNote.replace('\n', ' '));
                    }
                } else {
                    Radio.family = I18n.t("s0024","原厂");
                    Text.setNameKind(Text.NAME_GB);  // 原厂 CPS 就是 GB2312
                    Radio.stage = I18n.t("s0025","读码表");
                    Ui.paintState();
                    int n4 = 819200;
                    byte[] byArray = Codeplug.readAll(link, (n, n2) -> {
                        long l = System.currentTimeMillis();
                        if (l - lArray[0] < 150L) {
                            return;
                        }
                        lArray[0] = l;
                        Radio.pct = n2 <= 0 ? 0 : (int)(100L * (long)n / (long)n2);
                        Radio.stage = I18n.t("s0510","读码表 ") + n / 1024 + "/" + n2 / 1024 + " KB";
                        Ui.paintState();
                    });
                    if (byArray.length < 819200) {
                        Ser.log(I18n.t("s0511","注意：只读到 ") + byArray.length / 1024 + I18n.t("s0512"," KB（整段 800 KB），中途断了，按读到的那部分解析"));
                    }
                    Radio.stage = I18n.t("s0026","解析");
                    Ui.paintState();
                    Codeplug.Table table = Codeplug.parse(byArray);
                    if (table == null) {
                        throw new FlashError(I18n.t("s0513","读到 ") + byArray.length / 1024 + I18n.t("s0514"," KB，里面既不是 OpenGD77 布局，也没有原厂信道块（页尾 0x12）。把 link.log 给我，我按实测地址补一版。"));
                    }
                    Radio.table = table;
                    Radio.channels = new ArrayList<OpenFw.Ch>();
                    Radio.ready = true;
                    Radio.at = System.currentTimeMillis();
                    Radio.pct = 100;
                    Radio.stage = "";
                    Radio.flashKb = byArray.length / 1024;
                    Ser.log(I18n.t("s0027","读码表完成（原厂）：") + table.channels.size() + I18n.t("s0515"," 条信道 · 页 0x") + Integer.toHexString(table.pageAddr) + I18n.t("s0516"," · 用时 ") + (System.currentTimeMillis() - t0) / 1000L + I18n.t("s0509"," 秒"));
                }
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0028","失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                running = false;
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-link");
        thread.setDaemon(true);
        thread.start();
    }

    static String pickVer(String string) {
        for (String string2 : string.split("\n")) {
            String string3 = string2.trim();
            if (!string3.startsWith("版本：")) continue;
            return string3.substring(3).trim();
        }
        return I18n.t("s0029","OpenDMR 系");
    }

    static void readZones() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0030","读区域");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                List<Cps.Zone> list = Cps.zones(new Link(Ser.port), Radio.base);
                Radio.zones = list;
                Ser.log(I18n.t("s0031","读区域完成：") + list.size() + I18n.t("s0463"," 个"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0032","读区域失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-zone").start();
    }

    static void readContacts() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0033","读联系人");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                List<Cps.Contact> list = Cps.contacts(new Link(Ser.port), Radio.base, (n, n2) -> {
                    Radio.stage = I18n.t("s0517","读联系人 ") + n / 1024 + "/" + n2 / 1024 + " KB";
                    Ui.paintState();
                });
                Radio.contacts = list;
                Ser.log(I18n.t("s0034","读联系人完成：") + list.size() + I18n.t("s0463"," 个"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0035","读联系人失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-contact").start();
    }

    static void readRxLists() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0036","读接收组");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                List<Cps.RxList> list = Cps.rxLists(new Link(Ser.port), Radio.base, (n, n2) -> {
                    Radio.stage = I18n.t("s0518","读接收组 ") + n + "/" + n2;
                    Ui.paintState();
                });
                Radio.rxLists = list;
                Ser.log(I18n.t("s0037","读接收组完成：") + list.size() + I18n.t("s0463"," 个"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0038","读接收组失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-rxl").start();
    }

    static void readDtmf() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0039","读 DTMF");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                List<Cps.Dtmf> list = Cps.dtmfContacts(new Link(Ser.port), Radio.base);
                Radio.dtmf = list;
                Ser.log(I18n.t("s0040","读 DTMF 完成：") + list.size() + I18n.t("s0455"," 条"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0041","读 DTMF 失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-dtmf").start();
    }

    /**
     * 0.26 码表页唯一那颗「读电台」：信道 + APRS + 联系人 + 接收组 + 区域 + DTMF 一次读完，
     * 读的过程按 6 段报进度，读完让电台退出 PC 连接屏自己回信道页。
     * 以前六张表各有各的「读」，要读齐得来来回点六次、还要等六次。
     */
    static void readAll() {
        if (Radio.busy) {
            Ui.alert(I18n.t("s0042","正忙，等这一步做完再点"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s1480","读电台");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            long t0 = System.currentTimeMillis();
            int ok = 0;
            StringBuilder bad = new StringBuilder();
            try {
                Link link = new Link(Ser.port);
                if (!Radio.identified() || Radio.kind != OpenFw.KIND_OPENDMR) {
                    Radio.stage = I18n.t("s0020","识别固件");
                    Ui.paintState();
                    String od = null;
                    try { od = OpenDmr.probe(link); } catch (Throwable ignore) {}
                    if (od == null) {
                        throw new FlashError(I18n.t("s1481","这台不像是 OpenDMR 系。原厂固件请在首页点「连接并读码表」。"));
                    }
                    Radio.family = "OpenDMR";
                    Radio.info = od;
                    Radio.ver = Conn.pickVer(od);
                    Radio.kind = 1;
                    Radio.cd = OpenDmr.customBase(0);
                    Radio.applyNameKind();
                    Ser.log(I18n.t("s0021","认出开放固件：") + Radio.versionText());
                }
                // ① 信道
                Radio.stage = I18n.t("s1482","1/6 读信道");
                Ui.paintState();
                Radio.channels = OpenFw.list(link, Radio.kind, 0, (a, b) -> {
                    Radio.stage = I18n.t("s0507","读信道 ") + a + "/" + b;
                    Ui.paintState();
                });
                Radio.ready = true;
                ok++;
                Ser.log(I18n.t("s0023","读信道完成：") + Radio.channels.size() + I18n.t("s0508"," 条"));
                // ② APRS
                Radio.stage = I18n.t("s1483","2/6 读 APRS 台站");
                Ui.paintState();
                try {
                    Radio.aprsRaw = OpenFw.readAprs(link);
                    Radio.aprs = OpenFw.parseAprs(Radio.aprsRaw);
                    Radio.aprsNote = Radio.aprs.isEmpty() ? I18n.t("s1065","电台里没建 APRS 台站") : "";
                    ok++;
                } catch (Throwable t) {
                    Radio.aprs = new ArrayList<>();
                    Radio.aprsNote = String.valueOf(t.getMessage());
                    bad.append("APRS ").append(Radio.aprsNote.replace('\n', ' ')).append("；");
                }
                // ③ 联系人
                Radio.stage = I18n.t("s1484","3/6 读联系人");
                Ui.paintState();
                try {
                    Radio.contacts = Cps.contacts(link, Radio.base, (a, b) -> {
                        Radio.stage = I18n.t("s0517","读联系人 ") + a / 1024 + "/" + b / 1024 + " KB";
                        Ui.paintState();
                    });
                    ok++;
                } catch (Throwable t) {
                    bad.append("联系人 ").append(String.valueOf(t.getMessage()).replace('\n', ' ')).append("；");
                }
                // ④ 接收组
                Radio.stage = I18n.t("s1485","4/6 读接收组");
                Ui.paintState();
                try {
                    Radio.rxLists = Cps.rxLists(link, Radio.base, (a, b) -> {
                        Radio.stage = I18n.t("s0518","读接收组 ") + a + "/" + b;
                        Ui.paintState();
                    });
                    ok++;
                } catch (Throwable t) {
                    bad.append("接收组 ").append(String.valueOf(t.getMessage()).replace('\n', ' ')).append("；");
                }
                // ⑤ 区域
                Radio.stage = I18n.t("s1486","5/6 读区域");
                Ui.paintState();
                try {
                    Radio.zones = Cps.zones(link, Radio.base);
                    ok++;
                } catch (Throwable t) {
                    bad.append("区域 ").append(String.valueOf(t.getMessage()).replace('\n', ' ')).append("；");
                }
                // ⑥ DTMF
                Radio.stage = I18n.t("s1487","6/6 读 DTMF");
                Ui.paintState();
                try {
                    Radio.dtmf = Cps.dtmfContacts(link, Radio.base);
                    ok++;
                } catch (Throwable t) {
                    bad.append("DTMF ").append(String.valueOf(t.getMessage()).replace('\n', ' ')).append("；");
                }
                Radio.at = System.currentTimeMillis();
                Radio.pct = 100;
                Ser.log(I18n.t("s1488","✔ 读电台完成：") + ok + I18n.t("s1489","/6 张表 · 用时 ")
                        + (System.currentTimeMillis() - t0) / 1000L + I18n.t("s0509"," 秒")
                        + (bad.length() == 0 ? "" : I18n.t("s1490"," · 没读成的：") + bad));
                // 读完让电台自己退出「PC 连接」屏回信道页（跟手机版一个口径）
                try {
                    new DebugLink(link, 2000).cpsRestart();
                } catch (Throwable ignore) {}
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s1491","✘ 读电台失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-readall").start();
    }

    static void saveDtmf(Cps.Dtmf dtmf, String string, String string2) {
        String string3 = Cps.applyDtmf(dtmf, string, string2);
        if (string3 != null) {
            Ui.alert(string3);
            return;
        }
        Conn.writeOne("DTMF「" + dtmf.name + "」", () -> Cps.writeDtmf(new Link(Ser.port), dtmf));
    }

    static void writeOne(String string, Job job) {
        if (Radio.busy) {
            Ui.alert(I18n.t("s0042","正忙，等这一步做完再点"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0043","写入");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                job.run();
                Ser.log("✔ " + string + I18n.t("s0519"," 已写入，回读核对过"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log("✘ " + string + I18n.t("s0520"," 写失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-write1").start();
    }

    static void saveZone(Cps.Zone zone, String string, int[] nArray) {
        String string2 = Cps.applyZone(zone, string, nArray);
        if (string2 != null) {
            Ui.alert(string2);
            return;
        }
        boolean bl = zone.isNew;
        Conn.writeOne(I18n.t("s0044","区域「") + zone.name + "」", () -> {
            Link link = new Link(Ser.port);
            if (bl) {
                Cps.addZone(link, Radio.base, zone);
            } else {
                Cps.writeZone(link, zone);
            }
        });
    }

    static void saveContact(Cps.Contact contact, String string, String string2, int n, int n2) {
        String string3 = Cps.applyContact(contact, string, string2, n, n2);
        if (string3 != null) {
            Ui.alert(string3);
            return;
        }
        Conn.writeOne(I18n.t("s0045","联系人「") + contact.name + "」", () -> Cps.writeContactRecord(new Link(Ser.port), contact.addr, contact.raw));
    }

    static void saveRxList(Cps.RxList rxList, String string, int[] nArray) {
        String string2 = Cps.applyRxList(rxList, string, nArray);
        if (string2 != null) {
            Ui.alert(string2);
            return;
        }
        Conn.writeOne(I18n.t("s0046","接收组「") + rxList.name + "」", () -> Cps.writeRxList(new Link(Ser.port), Radio.base, rxList));
    }

    static void runProbe(String string, Probe probe) {
        if (Radio.busy) {
            Ui.alert(I18n.t("s0042","正忙，等这一步做完再点"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        if (!Radio.ready) {
            Ui.alert(I18n.t("s0047","先读一次码表：新条目要按当前固件族的基址落"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = string;
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            Object[] objectArray = new Object[1];
            String string2 = null;
            try {
                objectArray[0] = probe.run();
            }
            catch (Throwable throwable) {
                string2 = String.valueOf(throwable.getMessage());
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
            }
            String string3 = string2;
            SwingUtilities.invokeLater(() -> {
                Ui.refresh();
                if (string3 != null) {
                    Ser.log("✘ " + string + I18n.t("s0028","失败：") + string3.replace('\n', ' '));
                    Ui.alert(string3);
                    return;
                }
                if (objectArray[0] instanceof Cps.Zone) {
                    Ui.editZone((Cps.Zone)objectArray[0]);
                } else if (objectArray[0] instanceof Cps.Contact) {
                    Ui.editContact((Cps.Contact)objectArray[0]);
                } else if (objectArray[0] instanceof Cps.RxList) {
                    Ui.editRxList((Cps.RxList)objectArray[0]);
                }
            });
        }, "dm32-new").start();
    }

    static void newZone() {
        Conn.runProbe(I18n.t("s0048","找空区域"), () -> {
            int n = Cps.zoneFreeSlot(new Link(Ser.port), Radio.base);
            if (n < 0) {
                throw new FlashError(I18n.t("s0049","区域 68 格全满，先删一个再新建"));
            }
            Cps.Zone zone = new Cps.Zone();
            zone.index = n;
            zone.addr = Radio.base + 32816 + n * 176;
            zone.raw = new byte[176];
            Arrays.fill(zone.raw, (byte)-1);
            zone.channels = new int[0];
            zone.isNew = true;
            Ser.log(I18n.t("s0521","新区域用第 ") + (n + 1) + I18n.t("s0522"," 格 · 记录在 0x") + Integer.toHexString(zone.addr));
            return zone;
        });
    }

    static void newContact() {
        Conn.runProbe(I18n.t("s0050","找空联系人格"), () -> {
            int n = Cps.contactFreeSlot(new Link(Ser.port), Radio.base);
            if (n < 0) {
                throw new FlashError(I18n.t("s0051","联系人表 1024 格全满，先删几个再新建"));
            }
            Cps.Contact contact = new Cps.Contact();
            contact.index = n;
            contact.addr = Radio.base + 685600 + n * 24;
            contact.raw = new byte[24];
            Arrays.fill(contact.raw, (byte)-1);
            Ser.log(I18n.t("s0523","新联系人用第 ") + (n + 1) + I18n.t("s0524"," 号 · 记录在 0x") + Integer.toHexString(contact.addr));
            return contact;
        });
    }

    static void newRxList() {
        Conn.runProbe(I18n.t("s0052","找空接收组格"), () -> {
            int n = Cps.rxListFreeSlot(new Link(Ser.port), Radio.base);
            if (n < 0) {
                throw new FlashError(I18n.t("s0053","接收组 76 格全满，先删一个再新建"));
            }
            Cps.RxList rxList = new Cps.RxList();
            rxList.index = n;
            rxList.addr = Radio.base + 710304 + n * 80;
            Arrays.fill(rxList.raw, (byte)-1);
            rxList.contacts = new int[0];
            rxList.count = 1;
            Ser.log(I18n.t("s0525","新接收组用第 ") + (n + 1) + I18n.t("s0522"," 格 · 记录在 0x") + Integer.toHexString(rxList.addr));
            return rxList;
        });
    }

    static void deleteZone(Cps.Zone zone) {
        Object object = zone.name == null || zone.name.trim().isEmpty() ? I18n.t("s0461","区域 ") + (zone.index + 1) : zone.name;
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0054","删掉区域「") + (String)object + I18n.t("s0526","」？\n\n第 ") + (zone.index + 1) + I18n.t("s0527"," 格的 176 字节记录整条写 0xFF，位图上这一位置 0，写完回读。\n区里挂的信道本身不会被删，只是电台里不再有这个区。"), I18n.t("s0055","确认删除"), 2);
        if (n != 0) {
            return;
        }
        Conn.writeOne(I18n.t("s0056","删除区域「") + (String)object + "」", () -> {
            Cps.deleteZone(new Link(Ser.port), Radio.base, zone);
            SwingUtilities.invokeLater(() -> {
                Radio.zones.remove(zone);
                Ui.refresh();
            });
        });
    }

    static void deleteRxList(Cps.RxList rxList) {
        Object object = rxList.name == null || rxList.name.isEmpty() ? I18n.t("s0467","接收组 ") + (rxList.index + 1) : rxList.name;
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0057","删掉接收组「") + (String)object + I18n.t("s0526","」？\n\n第 ") + (rxList.index + 1) + I18n.t("s0528"," 格的 80 字节记录整条写 0xFF，计数写 0，写完回读。\n被它引用过的信道自己不受影响，只是这个组消失。"), I18n.t("s0055","确认删除"), 2);
        if (n != 0) {
            return;
        }
        Conn.writeOne(I18n.t("s0058","删除接收组「") + (String)object + "」", () -> {
            Cps.deleteRxList(new Link(Ser.port), Radio.base, rxList);
            SwingUtilities.invokeLater(() -> {
                Radio.rxLists.remove(rxList);
                Ui.refresh();
            });
        });
    }

    static void deleteContact(Cps.Contact contact) {
        Object object = contact.name == null || contact.name.isEmpty() ? I18n.t("s0456","第 ") + (contact.index + 1) + I18n.t("s0455"," 条") : contact.name;
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0059","删掉联系人「") + (String)object + I18n.t("s0060","」？\n\n整条 24 字节写 0xFF、号码清 0，写完回读确认。删掉就得重填。"), I18n.t("s0055","确认删除"), 2);
        if (n != 0) {
            return;
        }
        Conn.writeOne(I18n.t("s0061","删除联系人「") + (String)object + "」", () -> {
            Cps.deleteContactRecord(new Link(Ser.port), contact);
            SwingUtilities.invokeLater(() -> {
                Radio.contacts.remove(contact);
                Ui.refresh();
            });
        });
    }

    static void deleteDtmf(Cps.Dtmf d) {
        String nm = d.name == null || d.name.isEmpty() ? I18n.t("s0456","第 ") + (d.index + 1) + I18n.t("s0455"," 条") : d.name;
        int n = JOptionPane.showConfirmDialog(App.INST, I18n.t("s0062","删掉 DTMF「") + nm + I18n.t("s0063","」？\n\n整条 32 字节写 0xFF，写完回读确认。"), I18n.t("s0055","确认删除"), 2);
        if (n != 0) {
            return;
        }
        Conn.writeOne(I18n.t("s0064","删除 DTMF「") + nm + "」", () -> {
            Cps.deleteDtmf(new Link(Ser.port), d);
            SwingUtilities.invokeLater(() -> {
                Radio.dtmf.remove(d);
                Ui.refresh();
            });
        });
    }

    static void readSats() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.open || Ser.port == null) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0065","读卫星");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                Link link = new Link(Ser.port);
                if (!"OpenDMR".equals(Radio.family)) {
                    String od = OpenDmr.probe(link);
                    if (od == null) {
                        throw new FlashError(I18n.t("s0066","这台不是 OpenDMR 系，卫星块的布局对不上"));
                    }
                    Radio.family = "OpenDMR";
                    Radio.info = od;
                    Radio.ver = Conn.pickVer(od);
                    Radio.kind = 1;
                    Radio.cd = OpenDmr.customBase(0);
                    Radio.applyNameKind();
                }
                List<Satellite.InRadio> sats = OpenDmr.satelliteList(link, Radio.cd, (n, n2) -> {
                    Radio.stage = I18n.t("s0529","读卫星 ") + n + "/" + n2;
                    Ui.paintState();
                });
                Radio.sats = sats;
                Radio.satNote = sats.isEmpty() ? I18n.t("s0067","电台里没建卫星块") : "";
                Ser.log(I18n.t("s0068","读卫星完成：") + sats.size() + I18n.t("s0454"," 颗"));
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s0069","读卫星失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-sat").start();
    }

    static int[] freqFor(Satellite.Record record) {
        for (Satellite.InRadio inRadio : Radio.sats) {
            if (inRadio.catalogId <= 0 || inRadio.catalogId != record.catalogId || inRadio.rxHz <= 0) continue;
            return new int[]{inRadio.rxHz, inRadio.txHz, inRadio.toneTenths};
        }
        return new int[]{145800000, 145800000, 0};
    }

    static void writeSats(List<Satellite.Record> list) {
        Conn.writeOne(I18n.t("s0530","卫星星历 ") + list.size() + I18n.t("s0454"," 颗"), () -> {
            Link link = new Link(Ser.port);
            ArrayList<OpenDmr.SatIn> arrayList = new ArrayList<OpenDmr.SatIn>();
            for (Satellite.Record record : list) {
                OpenDmr.SatIn satIn = new OpenDmr.SatIn();
                satIn.name = record.name;
                satIn.line1 = record.line1;
                satIn.line2 = record.line2;
                int[] nArray = Conn.freqFor(record);
                satIn.rxHz = nArray[0];
                satIn.txHz = nArray[1];
                satIn.toneTenths = nArray[2];
                arrayList.add(satIn);
            }
            String string = OpenDmr.writeSatellites(link, Radio.cd, arrayList, (byArray, n) -> {
                File file = new File(Back.dir(), I18n.t("s0070","卫星旧块_") + Back.stamp() + ".bin");
                Files.write(file.toPath(), byArray, new OpenOption[0]);
                Ser.log(I18n.t("s0071","写前存了旧星历块：") + file.getAbsolutePath() + "（" + byArray.length + I18n.t("s0531"," 字节）"));
            });
            Ser.log(string);
            Radio.sats = OpenDmr.satelliteList(link, Radio.cd);
            Ser.log(I18n.t("s0532","写完回读：电台现在 ") + Radio.sats.size() + I18n.t("s0454"," 颗"));
            Conn.checkSats(arrayList);
        });
    }

    /** 0.26 卫星页「写这一颗」：只改这一颗的收/发/亚音/APRS 频率，名字和星历一个字节不动。 */
    static void writeSatFreq(int index, int rxHz, int txHz, int toneTenths, int aprsRxHz, int aprsTxHz) {
        Conn.writeOne(I18n.t("s1492","第 ") + (index + 1) + I18n.t("s1493"," 颗卫星的频率"), () -> {
            Link link = new Link(Ser.port);
            if (!"OpenDMR".equals(Radio.family)) {
                throw new FlashError(I18n.t("s0066","这台不是 OpenDMR 系，卫星块的布局对不上"));
            }
            String s = OpenDmr.patchSatFreq(link, Radio.cd, index, rxHz, txHz, toneTenths, aprsRxHz, aprsTxHz);
            Ser.log(s);
            Radio.sats = OpenDmr.satelliteList(link, Radio.cd);
            Ser.log(I18n.t("s0532","写完回读：电台现在 ") + Radio.sats.size() + I18n.t("s0454"," 颗"));
            Conn.checkSatAt(index, rxHz, txHz, toneTenths);
        });
    }

    /** 写一条 APRS 台站：整块重读 → 只改这一条 64 字节 → 扇区级写回并核对。 */
    static void writeAprs(int slot, OpenFw.Aprs a) {
        Conn.writeOne(I18n.t("s1070","APRS 台站") + " " + slot, () -> {
            Link link = new Link(Ser.port);
            OpenFw.writeAprs(link, slot - 1, a);
            Radio.aprsRaw = OpenFw.readAprs(link);
            Radio.aprs = OpenFw.parseAprs(Radio.aprsRaw);
            Ser.log(I18n.t("s1066","读 APRS 台站：") + Radio.aprs.size() + I18n.t("s1067"," 条"));
            Conn.checkAprs(slot - 1, a);
        });
    }

    // ================= 0.27：写完回读要跟「本来要写的」对一遍 =================
    // 以前写完只回读条数，真写失败日志里看不出来；现在逐项比对，不一致就记账 + 弹一次。

    static void checkSats(List<OpenDmr.SatIn> want) {
        StringBuilder diff = new StringBuilder();
        int bad = 0;
        for (int i = 0; i < want.size(); ++i) {
            OpenDmr.SatIn w = want.get(i);
            Satellite.InRadio g = i < Radio.sats.size() ? Radio.sats.get(i) : null;
            if (g != null && g.rxHz == w.rxHz && g.txHz == w.txHz && g.toneTenths == w.toneTenths) {
                continue;
            }
            ++bad;
            if (diff.length() < 160) {
                if (diff.length() > 0) {
                    diff.append(I18n.t("s1530","、"));
                }
                diff.append(I18n.t("s0456","第 ")).append(i + 1).append(I18n.t("s0454"," 颗"));
            }
        }
        if (bad > 0) {
            Conn.warn(I18n.t("s1531","⚠ 写完回读和要写的不一致：") + bad + I18n.t("s0454"," 颗")
                    + "（" + diff.toString() + "）" + I18n.t("s1532","，这几颗的频率 / 亚音没落地，建议再写一次"));
        }
    }

    static void checkSatAt(int index, int rxHz, int txHz, int toneTenths) {
        Satellite.InRadio g = index >= 0 && index < Radio.sats.size() ? Radio.sats.get(index) : null;
        if (g != null && g.rxHz == rxHz && g.txHz == txHz && g.toneTenths == toneTenths) {
            return;
        }
        Conn.warn(I18n.t("s1533","⚠ 第 ") + (index + 1) + I18n.t("s1534"," 颗回读和写进去的不一样：电台现在 ")
                + (g == null ? "—" : g.freqText()) + "，" + I18n.t("s1535","再写一次"));
    }

    static void checkAprs(int index, OpenFw.Aprs a) {
        if (index < 0 || index >= Radio.aprs.size()) {
            return;
        }
        String[] g = Radio.aprs.get(index);
        String want = a.name == null ? "" : a.name.trim();
        String got = g.length > 1 && g[1] != null ? g[1].trim() : "";
        if (want.equals(got)) {
            return;
        }
        Conn.warn(I18n.t("s1536","⚠ APRS 第 ") + (index + 1) + I18n.t("s1537"," 条回读对不上：要写 ") + want + I18n.t("s0455","，电台是 ") + got);
    }

    /** 一致就不吵，不一致才记日志 + 弹一次。 */
    static void warn(String text) {
        Ser.log(text);
        SwingUtilities.invokeLater(() -> Ui.alert(text));
    }

    static void moveChannel(OpenFw.Ch ch, int n) {
        int n2 = Radio.channels.indexOf(ch);
        int n3 = n2 + n;
        if (n2 < 0 || n3 < 0 || n3 >= Radio.channels.size()) {
            return;
        }
        Collections.swap(Radio.channels, n2, n3);
        Ui.applyOrder();
    }

    static void eraseChannel(OpenFw.Ch ch) {
        Conn.writeOne(I18n.t("s0072","删信道「") + ch.name + "」", () -> {
            int[] nArray = OpenFw.erase(new Link(Ser.port), ch);
            Ser.log(I18n.t("s0533","位图清了 = ") + (nArray[0] == 1) + I18n.t("s0534"," · 记录写 FF = ") + (nArray[1] == 1));
            SwingUtilities.invokeLater(() -> {
                Radio.channels.remove(ch);
                Ui.refresh();
            });
        });
    }

    static void writeChannels() {
        if (Radio.busy) {
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s0073","写回信道");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                Link link = new Link(Ser.port);
                // 写之前先把名字统一重编译一遍：这台固件按哪个编码画字，名字就按哪个编码落盘。
                // 以前这里只写信道记录，联系人 / 接收组 / 区域 / DTMF 的名字一个字节都不碰，
                // 于是「读一遍再写回」在乱码的台子上等于什么都没做（手机版 2.32.2 已同样处理）。
                Radio.applyNameKind();
                Radio.stage = I18n.t("s1455","先按这台固件的编码重编译名字");
                Ui.paintState();
                try {
                    NameFix.Res nf = NameFix.run(link, Radio.base, s -> {
                        Radio.stage = s;
                        Ui.paintState();
                    });
                    Radio.nameFixNote = nf.summary();
                    Ser.log(I18n.t("s1454","名字重编译：") + nf.summary());
                }
                catch (Throwable t) {
                    Radio.nameFixNote = String.valueOf(t.getMessage());
                    Ser.log(I18n.t("s1456","✘ 名字重编译没做完：") + String.valueOf(t.getMessage()).replace('\n', ' ')
                            + I18n.t("s1457","（下面的信道还是照写；这一项可以单独再点一次「重编译名字」）"));
                }
                int n = 0;
                for (OpenFw.Ch ch : Radio.channels) {
                    if (!ch.dirty) continue;
                    ++n;
                }
                int n2 = 0;
                int n3 = 0;
                // 0.28.2：只改内容的那些条先攒起来，出了循环按扇区一次办
                // （一个 bank 的 128 条只占 2 个扇区，逐条写就是 77 次「读 4 KB + 擦写 + 回读」）
                java.util.List<OpenFw.Ch> batchCh = new java.util.ArrayList<OpenFw.Ch>();
                for (OpenFw.Ch ch : Radio.channels) {
                    if (!ch.dirty) continue;
                    if (ch.added) {
                        OpenFw.add(link, ch);
                        ch.added = false;
                        ++n3;
                    } else {
                        batchCh.add(ch);
                    }
                    ch.dirty = false;
                    Radio.pct = n <= 0 ? 0 : ++n2 * 100 / n;
                    Radio.stage = I18n.t("s0535","写回 ") + n2 + "/" + n;
                    Ui.paintState();
                }
                if (!batchCh.isEmpty()) {
                    Radio.stage = I18n.t("s1458","按扇区批量写 ") + batchCh.size() + I18n.t("s1459"," 条信道");
                    Ui.paintState();
                    int wrote = OpenFw.putRecords(link, batchCh, false, null);
                    n3 += wrote;
                    Ser.log(I18n.t("s1460","按扇区批量写：") + batchCh.size() + I18n.t("s1461"," 条里 ")
                            + wrote + I18n.t("s1462"," 条内容真的变了，其余本来就一样没动"));
                }
                Ser.log(I18n.t("s0008","✔ 写回完成：") + n2 + I18n.t("s0536"," 条（其中 ") + n3 + I18n.t("s0537"," 条内容真的变了，其余本来就一样没动）"));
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
        }, "dm32-write").start();
    }

    /** 码表页右上「重编译名字」：五张带名字的表按这台固件的编码重写一遍，写完逐扇区回读比对。 */
    static void fixNames() {
        if (Radio.busy) {
            Ui.alert(I18n.t("s0042","正忙，等这一步做完再点"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002","先在「串口」页打开写频线"));
            return;
        }
        Conn.writeOne(I18n.t("s1453","名字重编译"), () -> {
            Link link = new Link(Ser.port);
            Radio.applyNameKind();
            NameFix.Res r = NameFix.run(link, Radio.base, s -> {
                Radio.stage = s;
                Ui.paintState();
            });
            Radio.nameFixNote = r.summary();
            Ser.log(I18n.t("s1454","名字重编译：") + r.summary());
        });
    }

    static void dtr(boolean bl, boolean bl2) {
        try {
            if (bl) {
                Ser.port.setDTR();
            } else {
                Ser.port.clearDTR();
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        try {
            if (bl2) {
                Ser.port.setRTS();
            } else {
                Ser.port.clearRTS();
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        try {
            Ser.log(I18n.t("s0074","信号线 → 要 DTR=") + bl + "/RTS=" + bl2 + I18n.t("s0075","，读回 DTR=") + Ser.port.getDTR() + "/RTS=" + Ser.port.getRTS());
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    static Integer probe52(Link link, boolean[] blArray) {
        byte[] byArray;
        try {
            link.resetInput();
            byArray = new DebugLink(link, 1500).cpsRead(9, 0, 64, 1, 900);
            if (byArray != null && byArray.length > 0) {
                return byArray.length;
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        try {
            link.resetInput();
            byArray = new DebugLink(link, 1500).cpsRead(1, 4096, 32, 1, 900);
            if (byArray != null && byArray.length > 0) {
                return byArray.length;
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        return null;
    }

    static interface Job {
        public void run() throws Exception;
    }

    static interface Probe {
        public Object run() throws Exception;
    }
    // ================= 0.28：开机画面（手机版 2.28.0 有，PC 一直缺） =================
    // 两条通道，按识别到的固件族自动选：
    //   OpenDMR 系 —— 码表自定义区里 type 1 块，240×320、16 色、38432 字节（Artwork.packBmp4）；
    //   RadioFoundry 系 —— 调试通道 0x29 槽 0，120×160（固件放大一倍画），8 色 7216 字节，不行退回 4 级灰度 4800。

    /** 读电台里现在这张开机画面。 */
    static void readBoot() {
        if (Radio.busy) return;
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s0002", "先在「串口」页打开写频线"));
            return;
        }
        Radio.busy = true;
        Radio.err = "";
        Radio.stage = I18n.t("s2230", "读开机画面");
        Ui.paintState();
        new Thread(() -> {
            Ser.sniff = false;
            try {
                Link link = new Link(Ser.port);
                boolean odm = "OpenDMR".equals(Radio.family);
                if (!odm) {
                    String od = OpenDmr.probe(link);
                    if (od != null) {
                        Radio.family = "OpenDMR";
                        Radio.info = od;
                        Radio.ver = Conn.pickVer(od);
                        Radio.kind = 1;
                        Radio.cd = OpenDmr.customBase(0);
                        Radio.applyNameKind();
                        odm = true;
                    }
                }
                if (odm) {
                    byte[] img = OpenDmr.bootImage(link, Radio.cd);
                    Radio.bootImg = Conn.bootBlank(img) ? null : img;
                    Radio.bootPx = Radio.bootImg == null ? null : Artwork.unpackBmp4(Radio.bootImg);
                    Radio.bootRoute = "block";
                    Radio.bootNote = Radio.bootImg == null
                            ? I18n.t("s2219", "电台里没存过开机画面（用的是固件自带那张）") : "";
                    Ser.log(Radio.bootImg == null ? Radio.bootNote
                            : I18n.t("s2232", "读到开机画面：38432 字节、240×320、16 色"));
                } else {
                    DebugLink dl = new DebugLink(link, 3000);
                    Artwork.Info in = Artwork.info(dl, Artwork.SLOT_BOOT);
                    Radio.bootRoute = "0x29";
                    if (in.format == 0) {
                        Radio.bootImg = null;
                        Radio.bootPx = null;
                        Radio.bootNote = I18n.t("s2219", "电台里没存过开机画面（用的是固件自带那张）");
                        Ser.log(Radio.bootNote);
                    } else {
                        byte[] art = Artwork.read(dl, Artwork.SLOT_BOOT);
                        Radio.bootImg = art;
                        Radio.bootPx = Artwork.decodeBoot(art);
                        Radio.bootNote = "";
                        Ser.log(I18n.t("s2235", "读到 0x29 槽 0 的开机画面：") + in.text()
                                + "（" + (art == null ? 0 : art.length) + I18n.t("s0531", " 字节）"));
                    }
                }
            }
            catch (Throwable throwable) {
                Radio.err = String.valueOf(throwable.getMessage());
                Ser.log(I18n.t("s2233", "读开机画面失败：") + Radio.err.replace('\n', ' '));
            }
            finally {
                Ser.sniff = true;
                Radio.busy = false;
                Radio.stage = "";
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-boot").start();
    }

    /** 块体全 0xFF（或压根没块）都当「没设过」。 */
    static boolean bootBlank(byte[] img) {
        if (img == null) return true;
        for (byte b : img) if (b != (byte) 0xFF) return false;
        return true;
    }

    /** 把一张 240×320 的 ARGB 写进电台当开机画面（族不同走不同通道，写完回读）。 */
    static void writeBoot(int[] argb240) {
        Conn.writeOne(I18n.t("s2221", "开机画面"), () -> {
            Link link = new Link(Ser.port);
            boolean odm = "OpenDMR".equals(Radio.family);
            if (!odm) {
                String od = OpenDmr.probe(link);
                if (od != null) {
                    Radio.family = "OpenDMR";
                    Radio.info = od;
                    Radio.ver = Conn.pickVer(od);
                    Radio.kind = 1;
                    Radio.cd = OpenDmr.customBase(0);
                    Radio.applyNameKind();
                    odm = true;
                }
            }
            if (odm) {
                byte[] img = Artwork.packBmp4(argb240);
                String s = OpenDmr.writeBoot(link, Radio.cd, img, Conn.keepOld(I18n.t("s2222", "开机画面旧扇区_")));
                Ser.log(s);
                byte[] back = OpenDmr.bootImage(link, Radio.cd);
                Radio.bootImg = Conn.bootBlank(back) ? null : back;
                Radio.bootPx = Radio.bootImg == null ? null : Artwork.unpackBmp4(Radio.bootImg);
                Radio.bootRoute = "block";
                Radio.bootNote = "";
            } else {
                DebugLink dl = new DebugLink(link, 3000);
                Artwork.Info in = Artwork.info(dl, Artwork.SLOT_BOOT);
                int[] small = Artwork.fit(argb240, Artwork.BW, Artwork.BH);
                byte[] art;
                try {
                    art = Artwork.packBoot(small);
                    Artwork.write(dl, Artwork.SLOT_BOOT, art);
                }
                catch (FlashError fe) {
                    Ser.log(I18n.t("s2236", "8 色这张这版固件没收（") + fe.getMessage() + I18n.t("s2237", "），退回 4 级灰度再试一次"));
                    art = Artwork.packGrey(small);
                    Artwork.write(dl, Artwork.SLOT_BOOT, art);
                }
                Radio.bootImg = art;
                Radio.bootPx = Artwork.decodeBoot(art);
                Radio.bootRoute = "0x29";
                Radio.bootNote = "";
                Ser.log(I18n.t("s2238", "写进 0x29 槽 0，原来那槽 ") + in.text());
            }
        });
    }

    /** 恢复固件自带那张。 */
    static void clearBoot() {
        Conn.writeOne(I18n.t("s2224", "恢复固件自带开机画面"), () -> {
            Link link = new Link(Ser.port);
            if ("OpenDMR".equals(Radio.family)) {
                Ser.log(OpenDmr.clearBoot(link, Radio.cd, Conn.keepOld(I18n.t("s2222", "开机画面旧扇区_"))));
            } else {
                DebugLink dl = new DebugLink(link, 3000);
                Artwork.clear(dl, Artwork.SLOT_BOOT);
                Ser.log(I18n.t("s2239", "0x29 槽 0 已清空，开机回到固件自带那张"));
            }
            Radio.bootImg = null;
            Radio.bootPx = null;
            Radio.bootNote = I18n.t("s2219", "电台里没存过开机画面（用的是固件自带那张）");
        });
    }

    /** 写前把要动的那几 KB 旧内容存到「我的备份」目录里。 */
    static OpenDmr.Peek keepOld(String prefix) {
        return (old, at) -> {
            File file = new File(Back.dir(), prefix + Back.stamp() + ".bin");
            Files.write(file.toPath(), old, new OpenOption[0]);
            Ser.log(I18n.t("s2223", "写前存了旧扇区：") + file.getAbsolutePath() + "（" + old.length + I18n.t("s0531", " 字节）"));
        };
    }

}
