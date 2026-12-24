package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 信道包：把「从一台固件里读出来的码表」按逻辑字段存成一份文本，换固件以后再按目标族的规则重新打包。
 *
 * 为什么不能直接搬二进制：两族的记录虽然都是 56 字节，但 0x25 那一字节在 OpenDMR 里是模式标记
 * （0xA0|n，管 AM/USB/LSB/P25/NXDN/M17/YSF/D-STAR），在 RadioFoundry 里是 SFR-A；联系人、
 * 接收组、区域的编号也不是同一套。原样搬过去，模式会被对方当别的东西读，索引指向别的条目。
 *
 * 所以这里只存「看得懂的东西」：名字、收发频率（Hz）、模拟/数字、子模式名、色码、时隙、功率、
 * 静噪、限时、带宽、只收、收发亚音、联系人名字、接收组名字、信道自己的 DMR ID。
 * 全是纯 Java、零依赖，离线能在 JVM 里跑（App 里那套 org.json 就不用了，包也顺便能人眼看）。
 *
 * 包是文本，Tab 分隔，字段顺序写死在 {@link #dump()} 和 {@link #parse(String)} 里：
 *
 * <pre>
 * dm32pack 1
 * fw=RadioFoundry
 * kind=3
 * at=1766111111111
 * call=BD7MSL
 * id=4612980
 * [ch]
 * 名称  收发…（19 列）
 * [ct] / [zn] / [rl] / [dt]
 * </pre>
 */
public final class ChannelPack {

    public static final String MAGIC = "dm32pack";
    public static final int VER = 1;
    public static final String EXT = ".dm32pack";

    // ------------------------------------------------------------------ 模型

    /** 一条信道（只有逻辑字段，没有任何族内偏移）。 */
    public static final class Ch {
        public String name = "";
        public int rxHz, txHz;
        public boolean digital;
        public String sub = "";                 // ""/AM/USB/LSB/P25/NXDN/M17/YSF/D-STAR
        public int colour, slot = 1, power, squelch, tot;
        public boolean wide, rxOnly, allSkip, zoneSkip, vox;
        public String rxTone = "", txTone = "";
        public String contact = "", rxList = ""; // 联系人 / 接收组：按名字存，导入时按名字找
        public int dmrId;

        /** 2.20.81：从电脑写频包（CSV）进来时，原样的 Mode 字样和整行原文。
         *  这台不认的列（APRS / Tone Burst / DMO / Talker Alias / SFR …）靠 raw 原样带回去。 */
        public String modeWord = "";
        public String[] raw;

        /** 名字里有没有非 ASCII（中文、全角）：目标族字库多半不带，导入时要提醒。 */
        public boolean cnName() {
            for (int i = 0; i < name.length(); i++) if (name.charAt(i) > 0x7E) return true;
            return false;
        }
    }

    public static final class Ct {
        public String name = "";
        public int id, type;                    // type 0 组呼 / 1 个呼 / 2 全呼
        public boolean ts2;
    }

    public static final class Zn {
        public String name = "";
        public final List<String> chans = new ArrayList<>();   // 按信道名字
    }

    public static final class Rl {
        public String name = "";
        public final List<String> cts = new ArrayList<>();     // 按联系人名字
    }

    public static final class Dt {
        public String name = "", code = "";
    }

    /** 一整份包。 */
    public static final class Pack {
        public String fw = "";
        public int kind;                        // 来源族：0 原厂 / 1 OpenDMR 系 / 2 WaveX / 3 RadioFoundry 系
        public long at;
        public String call = "";
        public long dmrId;
        public final List<Ch> ch = new ArrayList<>();
        public final List<Ct> ct = new ArrayList<>();
        public final List<Zn> zn = new ArrayList<>();
        public final List<Rl> rl = new ArrayList<>();
        public final List<Dt> dt = new ArrayList<>();
        /** 电脑写频包里的 aprs.csv 原文（原样带回去的兜底）。 */
        public String rawAprs = "";
        /** 2.20.94：aprs.csv 解出来的行（16 列，不含表头）。非空 = App 里能改，导出按这些行重写。 */
        public List<String[]> aprsRows;

        public String famName() {
            if (kind == 1) return "OpenDMR";
            if (kind == 2) return "WaveX";
            if (kind == 3) return "RadioFoundry";
            if (kind == 0) return "原厂";
            return "未识别";
        }
    }

    // ------------------------------------------------------------------ 写文本

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') b.append("\\\\");
            else if (c == '\t') b.append("\\t");
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else b.append(c);
        }
        return b.toString();
    }

    static String unesc(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) { b.append(c); continue; }
            char n = s.charAt(++i);
            if (n == 't') b.append('\t');
            else if (n == 'n') b.append('\n');
            else if (n == 'r') b.append('\r');
            else if (n == '\\') b.append('\\');
            else { b.append('\\').append(n); }
        }
        return b.toString();
    }

    static String b(boolean x) { return x ? "1" : "0"; }

    static int n(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    static boolean y(String s) { return "1".equals(s.trim()); }

    static long l(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Throwable t) { return def; }
    }

    public static String dump(Pack p) {
        StringBuilder o = new StringBuilder(4096);
        o.append(MAGIC).append(' ').append(VER).append('\n');
        o.append("fw=").append(esc(p.fw)).append('\n');
        o.append("kind=").append(p.kind).append('\n');
        o.append("at=").append(p.at).append('\n');
        o.append("call=").append(esc(p.call)).append('\n');
        o.append("id=").append(p.dmrId).append('\n');

        o.append("[ch]\n");
        for (Ch c : p.ch) {
            o.append(esc(c.name)).append('\t')
                    .append(c.rxHz).append('\t').append(c.txHz).append('\t')
                    .append(b(c.digital)).append('\t').append(esc(c.sub)).append('\t')
                    .append(c.colour).append('\t').append(c.slot).append('\t')
                    .append(c.power).append('\t').append(c.squelch).append('\t').append(c.tot).append('\t')
                    .append(b(c.wide)).append('\t').append(b(c.rxOnly)).append('\t')
                    .append(b(c.allSkip)).append('\t').append(b(c.zoneSkip)).append('\t').append(b(c.vox)).append('\t')
                    .append(esc(c.rxTone)).append('\t').append(esc(c.txTone)).append('\t')
                    .append(esc(c.contact)).append('\t').append(esc(c.rxList)).append('\t')
                    .append(c.dmrId).append('\n');
        }
        o.append("[ct]\n");
        for (Ct c : p.ct) {
            o.append(esc(c.name)).append('\t').append(c.id).append('\t')
                    .append(c.type).append('\t').append(b(c.ts2)).append('\n');
        }
        o.append("[zn]\n");
        for (Zn z : p.zn) {
            o.append(esc(z.name));
            for (String s : z.chans) o.append('\t').append(esc(s));
            o.append('\n');
        }
        o.append("[rl]\n");
        for (Rl r : p.rl) {
            o.append(esc(r.name));
            for (String s : r.cts) o.append('\t').append(esc(s));
            o.append('\n');
        }
        o.append("[dt]\n");
        for (Dt d : p.dt) o.append(esc(d.name)).append('\t').append(esc(d.code)).append('\n');
        return o.toString();
    }

    // ------------------------------------------------------------------ 读文本

    public static Pack parse(String text) throws Exception {
        if (text == null) throw new Exception("包是空的");
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        if (lines.length == 0) throw new Exception("包是空的");
        String head = lines[0].trim();
        if (!head.startsWith(MAGIC)) throw new Exception("这不是信道包（开头不是 " + MAGIC + "）");
        String[] hv = head.split("\\s+");
        int ver = hv.length > 1 ? n(hv[1], 0) : 0;
        if (ver <= 0 || ver > VER) throw new Exception("包的版本是 " + ver + "，这个 App 只认到 " + VER);

        Pack p = new Pack();
        String sect = "";
        for (int i = 1; i < lines.length; i++) {
            String ln = lines[i];
            if (ln.isEmpty()) continue;
            if (ln.startsWith("[") && ln.endsWith("]")) { sect = ln.substring(1, ln.length() - 1); continue; }
            if (sect.isEmpty()) {
                int eq = ln.indexOf('=');
                if (eq <= 0) continue;
                String k = ln.substring(0, eq).trim(), v = ln.substring(eq + 1);
                if ("fw".equals(k)) p.fw = unesc(v);
                else if ("kind".equals(k)) p.kind = n(v, 0);
                else if ("at".equals(k)) p.at = l(v, 0);
                else if ("call".equals(k)) p.call = unesc(v);
                else if ("id".equals(k)) p.dmrId = l(v, 0);
                continue;
            }
            String[] f = ln.split("\t", -1);
            if ("ch".equals(sect)) {
                if (f.length < 2) continue;
                Ch c = new Ch();
                c.name = unesc(f[0]);
                c.rxHz = n(at(f, 1), 0);
                c.txHz = n(at(f, 2), 0);
                c.digital = y(at(f, 3));
                c.sub = unesc(at(f, 4));
                c.colour = n(at(f, 5), 0);
                c.slot = n(at(f, 6), 1);
                c.power = n(at(f, 7), 0);
                c.squelch = n(at(f, 8), 0);
                c.tot = n(at(f, 9), 0);
                c.wide = y(at(f, 10));
                c.rxOnly = y(at(f, 11));
                c.allSkip = y(at(f, 12));
                c.zoneSkip = y(at(f, 13));
                c.vox = y(at(f, 14));
                c.rxTone = unesc(at(f, 15));
                c.txTone = unesc(at(f, 16));
                c.contact = unesc(at(f, 17));
                c.rxList = unesc(at(f, 18));
                c.dmrId = n(at(f, 19), 0);
                if (c.name.isEmpty()) continue;
                p.ch.add(c);
            } else if ("ct".equals(sect)) {
                if (f.length < 2) continue;
                Ct c = new Ct();
                c.name = unesc(f[0]);
                c.id = n(at(f, 1), 0);
                c.type = n(at(f, 2), 0);
                c.ts2 = y(at(f, 3));
                if (c.name.isEmpty()) continue;
                p.ct.add(c);
            } else if ("zn".equals(sect) || "rl".equals(sect)) {
                if (f.length < 1) continue;
                String nm = unesc(f[0]);
                if (nm.isEmpty()) continue;
                if ("zn".equals(sect)) {
                    Zn z = new Zn();
                    z.name = nm;
                    for (int k = 1; k < f.length; k++) {
                        String s = unesc(f[k]);
                        if (!s.isEmpty()) z.chans.add(s);
                    }
                    p.zn.add(z);
                } else {
                    Rl r = new Rl();
                    r.name = nm;
                    for (int k = 1; k < f.length; k++) {
                        String s = unesc(f[k]);
                        if (!s.isEmpty()) r.cts.add(s);
                    }
                    p.rl.add(r);
                }
            } else if ("dt".equals(sect)) {
                if (f.length < 2) continue;
                Dt d = new Dt();
                d.name = unesc(f[0]);
                d.code = unesc(f[1]);
                if (d.name.isEmpty()) continue;
                p.dt.add(d);
            }
        }
        if (p.ch.isEmpty() && p.ct.isEmpty() && p.zn.isEmpty() && p.rl.isEmpty() && p.dt.isEmpty())
            throw new Exception("包里什么都没有（没读到信道/联系人/区域）");
        return p;
    }

    static String at(String[] f, int i) { return i < f.length ? f[i] : ""; }

    // ------------------------------------------------------------------ 跨族转换

    /** 转换后的一条：字段名照 OpenFw.Ch 那套叫，填的时候一一对上。 */
    public static final class Out {
        public String src = "", name = "";
        public int rxHz, txHz;
        public int mode;                        // 目标族 modes(dstKind) 的下标
        public int colour, slot = 1, power, squelch, tot;
        public boolean wide, rxOnly, allSkip, zoneSkip, vox;
        public String rxTone = "", txTone = "";
        public int contact, rxList, dmrId;
        public String contactName = "", rxListName = "";   // 包里写的名字：目标族没有就照着新建
        public boolean cnName;
        public String warn = "";                // 非空 = 这条有降级/丢失，预览要标出来
        public boolean skip;                    // 频率不合法，这条根本不能写
    }

    /** 目标族能表达的子模式；空串 = 模拟，返回 -1 = 这一族没有。 */
    static int subIndex(int dstKind, boolean digital, String sub) {
        if (dstKind == OpenFw.KIND_RF) {
            if (!digital) return 0;                       // RF 只有 FM / DMR
            return "".equals(sub) ? 1 : -1;               // P25/NXDN/… 它表达不了
        }
        // OpenDMR 系：FM 加 8 个子模式
        String[] m = OpenFw.OD_MODES;
        if (!digital) {
            if ("AM".equals(sub)) return 7;
            if ("USB".equals(sub)) return 8;
            if ("LSB".equals(sub)) return 9;
            return 0;
        }
        if ("".equals(sub)) return 1;
        for (int i = 0; i < m.length; i++) if (m[i].equals(sub)) return i;
        return 1;
    }

    /**
     * 把包里每一条信道算成目标族的一条记录。
     *
     * @param ctByName 目标族现有联系人「名字 → 编号」，缩成小写比较；null = 还没读联系人
     * @param rlByName 目标族现有接收组「名字 → 编号」
     * @param notes    统计信息往这里追加（给预览页显示）
     */
    public static List<Out> convert(Pack p, int dstKind,
                                    Map<String, Integer> ctByName, Map<String, Integer> rlByName,
                                    List<String> notes) {
        List<Out> outs = new ArrayList<>();
        int cn = 0, lostCt = 0, lostRl = 0, downgrade = 0, bad = 0;
        for (Ch c : p.ch) {
            Out o = new Out();
            o.src = c.name;
            o.name = c.name;
            o.rxHz = c.rxHz;
            o.txHz = c.txHz;
            o.slot = c.slot == 2 ? 2 : 1;
            o.colour = Math.max(0, Math.min(15, c.colour));
            o.power = Math.max(0, Math.min(255, c.power));
            o.squelch = Math.max(0, Math.min(21, c.squelch));
            o.tot = Math.max(0, Math.min(3825, c.tot));
            o.wide = c.wide;
            o.rxOnly = c.rxOnly;
            o.allSkip = c.allSkip;
            o.zoneSkip = c.zoneSkip;
            o.vox = c.vox;
            o.rxTone = c.rxTone == null ? "" : c.rxTone;
            o.txTone = c.txTone == null ? "" : c.txTone;
            o.dmrId = Math.max(0, c.dmrId);
            o.cnName = c.cnName();

            int m = subIndex(dstKind, c.digital, c.sub == null ? "" : c.sub);
            if (m < 0) {
                downgrade++;
                o.warn = (c.digital ? (c.sub.isEmpty() ? "数字" : c.sub) : c.sub)
                        + " 在" + famWord(dstKind) + "里没有，按 " + (c.digital ? "DMR" : "FM") + " 写";
                m = c.digital ? 1 : 0;
            }
            o.mode = m;

            // 2.29.0：信道上记的是「1 基」的联系人号 / 接收组号（和固件 cps 里的编号一致，0 = 无），
            // 目标族里没有这个名字的就交给写回那一步照着新建，不再直接置空。
            if (!c.contact.isEmpty()) {
                o.contactName = c.contact;
                Integer v = ctByName == null ? null : ctByName.get(key(c.contact));
                if (v == null) { lostCt++; o.warn = add(o.warn, "联系人「" + c.contact + "」目标族里没有，写的时候会新建一条"); }
                else o.contact = v + 1;
            }
            if (!c.rxList.isEmpty()) {
                o.rxListName = c.rxList;
                Integer v = rlByName == null ? null : rlByName.get(key(c.rxList));
                if (v == null) { lostRl++; o.warn = add(o.warn, "接收组「" + c.rxList + "」目标族里没有，写的时候会新建一个"); }
                else o.rxList = v + 1;
            }

            if (c.rxHz <= 0 || c.txHz <= 0) { o.skip = true; bad++; o.warn = "收发频率缺失，跳过"; }
            if (o.cnName) cn++;
            outs.add(o);
        }
        if (notes != null) {
            notes.add("包里 " + p.ch.size() + " 条信道，可写 " + (p.ch.size() - bad) + " 条"
                    + (bad > 0 ? "（" + bad + " 条频率缺失跳过）" : ""));
            if (cn > 0) notes.add("有 " + cn + " 条名字是中文："
                    + (dstKind == 2
                    ? "RadioFoundry 的名字只认 Latin-1，字库不带中文字形，写进去是乱码 —— 建议点「换 CH 编号」"
                    : "OpenDMR 官方字库不带中文（dm32-zh 这类汉化版能显示）；不确定就点「换 CH 编号」"));
            if (downgrade > 0) notes.add(downgrade + " 条子模式目标族没有，已按 FM/DMR 降级");
            if (lostCt > 0) notes.add(lostCt + " 条的联系人在目标族里找不到：写回时会按名字新建联系人（号码照包里的）");
            if (lostRl > 0) notes.add(lostRl + " 条的接收组在目标族里找不到：写回时会按名字新建接收组（成员按联系人名对上）");
            if (ctByName == null || ctByName.isEmpty())
                notes.add("目标族还没读联系人：所有联系人都只能留空（可以先读一次联系人再来导入）");
        }
        return outs;
    }

    static String add(String a, String b) { return a == null || a.isEmpty() ? b : a + "；" + b; }

    static String key(String s) { return s == null ? "" : s.trim().toLowerCase(java.util.Locale.ROOT); }

    static String famWord(int kind) {
        if (kind == OpenFw.KIND_RF) return "RadioFoundry";
        if (kind == OpenFw.KIND_OPENDMR) return "OpenDMR";
        return "目标族";
    }

    /** 从内存里那份表组一个包（导入导出都走它）。 */
    public static Pack from(List<OpenFw.Ch> chans, List<Cps.Contact> contacts,
                            List<Cps.Zone> zones, List<Cps.RxList> rls, List<Cps.Dtmf> dtmfs,
                            int kind, int ofKind, String fw, String call, long dmrId) {
        Pack p = new Pack();
        p.kind = ofKind != 0 ? ofKind : kind;
        p.fw = fw == null ? "" : fw;
        p.at = System.currentTimeMillis();
        p.call = call == null ? "" : call;
        p.dmrId = dmrId;

        java.util.Map<Integer, String> chName = new java.util.HashMap<>();
        if (chans != null) for (OpenFw.Ch c : chans) chName.put(c.number, c.name);
        // 2.29.0：联系人 / 接收组编号 → 名字要先备好，信道上一并记名字，换族才找得回来
        java.util.Map<Integer, String> ctName = new java.util.HashMap<>();
        if (contacts != null) for (Cps.Contact c : contacts) ctName.put(c.index + 1, c.name);
        java.util.Map<Integer, String> rlName = new java.util.HashMap<>();
        if (rls != null) for (Cps.RxList r : rls) rlName.put(r.index + 1, r.name);

        if (chans != null) {
            for (OpenFw.Ch c : chans) {
                if (c.bad) continue;                    // 解不出频率的那条不往包里放，省得导回去还是坏
                Ch x = new Ch();
                x.name = c.name == null ? "" : c.name;
                x.rxHz = c.rxHz;
                x.txHz = c.txHz;
                x.digital = OpenFw.digital(c.kind, c.mode);
                x.sub = subName(c.kind, c.mode);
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
                x.rxTone = c.rxTone == null ? "" : c.rxTone;
                x.txTone = c.txTone == null ? "" : c.txTone;
                x.dmrId = c.dmrId;
                if (c.contact > 0) {
                    String nm = ctName.get(c.contact);
                    x.contact = nm == null || nm.trim().isEmpty() ? ("#" + c.contact) : nm;
                }
                if (c.rxList > 0) {
                    String nm = rlName.get(c.rxList);
                    x.rxList = nm == null || nm.trim().isEmpty() ? ("#" + c.rxList) : nm;
                }
                p.ch.add(x);
            }
        }
        if (contacts != null) {
            for (Cps.Contact c : contacts) {
                Ct x = new Ct();
                x.name = c.name == null ? "" : c.name;
                x.id = c.id;
                x.type = c.type;
                x.ts2 = c.ts == 2;
                p.ct.add(x);
            }
        }
        if (zones != null) {
            for (Cps.Zone z : zones) {
                Zn x = new Zn();
                x.name = z.name == null ? "" : z.name;
                if (z.channels != null) for (int no : z.channels) {
                    String nm = chName.get(no);
                    x.chans.add(nm == null || nm.isEmpty() ? ("#" + no) : nm);
                }
                p.zn.add(x);
            }
        }
        if (rls != null) {
            for (Cps.RxList r : rls) {
                Rl x = new Rl();
                x.name = r.name == null ? "" : r.name;
                if (r.contacts != null) for (int no : r.contacts) {
                    String nm = ctName.get(no);
                    x.cts.add(nm == null || nm.isEmpty() ? ("#" + no) : nm);
                }
                p.rl.add(x);
            }
        }
        if (dtmfs != null) {
            for (Cps.Dtmf d : dtmfs) {
                Dt x = new Dt();
                x.name = d.name == null ? "" : d.name;
                x.code = d.code == null ? "" : d.code;
                p.dt.add(x);
            }
        }
        return p;
    }

    /** 族内模式下标 → 子模式名（"", AM, P25 …）。 */
    static String subName(int kind, int mode) {
        if (kind == OpenFw.KIND_RF) return "";
        String[] m = OpenFw.OD_MODES;
        if (mode <= 0 || mode >= m.length) return "";
        String s = m[mode];
        return "DMR".equals(s) ? "" : s;         // DMR 就当「普通数字」，不单列子模式
    }

    /** 联系人名字表 → 「小写名字 → 编号」，导入时按它匹配。 */
    public static Map<String, Integer> indexByName(List<?> list) {
        Map<String, Integer> m = new java.util.HashMap<>();
        if (list == null) return m;
        for (Object o : list) {
            if (o instanceof Cps.Contact) {
                Cps.Contact c = (Cps.Contact) o;
                if (c.name != null && !c.name.trim().isEmpty()) m.put(key(c.name), c.index);
            } else if (o instanceof Cps.RxList) {
                Cps.RxList r = (Cps.RxList) o;
                if (r.name != null && !r.name.trim().isEmpty()) m.put(key(r.name), r.index);
            }
        }
        return m;
    }
}
