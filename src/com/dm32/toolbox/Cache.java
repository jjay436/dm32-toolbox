package com.dm32.toolbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 把「上次从电台上读到的码表」留在 App 自己的目录里。
 *
 * 为什么要它：读一遍信道要 60–80 秒，读联系人还要十几秒。以前退出 App、误触返回、
 * 或者系统把进程杀了，回来就得从头再读一遍。现在读完就随手存一份，下次开机直接从这份恢复：
 * 信道（含改了还没写的、标记待删的）、联系人、接收组、DTMF、区域，连没写的改动都还在。
 *
 * 存的是原始记录字节 + 几个解析出来的字段：
 * 信道/联系人一律存 raw，恢复时走各自的 decode，字段解析规则只写在一处，不会两边跑偏。
 * 老的缓存（版本号对不上、或者解析不出来）就当没有，静默丢掉，绝不拿它去写电台。
 */
public final class Cache {
    static final String NAME = "codeplug-cache.json";
    static final int VER = 2;

    static String b64(byte[] b) {
        if (b == null) return "";
        return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
    }

    static byte[] unb64(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return android.util.Base64.decode(s, android.util.Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    static byte[] copy(byte[] b) {
        if (b == null) return null;
        byte[] o = new byte[b.length];
        System.arraycopy(b, 0, o, 0, b.length);
        return o;
    }

    // ------------------------------------------------------------------ 存
    /** 背景线程调用：把现在内存里这份表写成 JSON（先写 .part 再改名，掉电不会留半截）。 */
    public static void save(MainActivity a, File dir) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", VER);
            o.put("at", System.currentTimeMillis());
            o.put("chKind", a.chKind);
            o.put("ofKind", a.ofKind);
            o.put("ofBase", a.ofBase);
            o.put("fw", a.fwNow == null ? "" : a.fwNow);

            JSONArray ch = new JSONArray();
            if (a.ofList != null) {
                for (OpenFw.Ch c : a.ofList) {
                    // 改过的那几条：先把它现在的字段编码回 raw，存的才是「界面上看到的这条」
                    if (c.dirty || c.added) {
                        byte[] keep = copy(c.raw);
                        if (OpenFw.encode(c) != null) c.raw = keep;   // 填得不全就别用这份编码过的
                    }
                    JSONObject x = new JSONObject();
                    x.put("n", c.number);
                    x.put("a", c.addr);
                    x.put("d", c.dirty);
                    x.put("ad", c.added);
                    x.put("b", c.bad);
                    x.put("r", b64(c.raw));
                    ch.put(x);
                }
            }
            o.put("ch", ch);

            JSONArray del = new JSONArray();
            for (OpenFw.Ch c : a.chDelList) {
                JSONObject x = new JSONObject();
                x.put("n", c.number);
                x.put("a", c.addr);
                x.put("nm", c.name == null ? "" : c.name);
                del.put(x);
            }
            o.put("del", del);

            JSONArray ct = new JSONArray();
            if (a.ctList != null) {
                for (Cps.Contact c : a.ctList) {
                    JSONObject x = new JSONObject();
                    x.put("i", c.index);
                    x.put("a", c.addr);
                    x.put("r", b64(c.raw));
                    ct.put(x);
                }
            }
            o.put("ct", ct);

            JSONArray zn = new JSONArray();
            if (a.znList != null) {
                for (Cps.Zone z : a.znList) {
                    JSONObject x = new JSONObject();
                    x.put("i", z.index);
                    x.put("a", z.addr);
                    x.put("nm", z.name == null ? "" : z.name);
                    JSONArray cs = new JSONArray();
                    if (z.channels != null) for (int n : z.channels) cs.put(n);
                    x.put("c", cs);
                    x.put("r", b64(z.raw));
                    zn.put(x);
                }
            }
            o.put("zn", zn);

            JSONArray rl = new JSONArray();
            if (a.rlList != null) {
                for (Cps.RxList r : a.rlList) {
                    JSONObject x = new JSONObject();
                    x.put("i", r.index);
                    x.put("a", r.addr);
                    x.put("nm", r.name == null ? "" : r.name);
                    x.put("cnt", r.count);
                    JSONArray cs = new JSONArray();
                    if (r.contacts != null) for (int n : r.contacts) cs.put(n);
                    x.put("c", cs);
                    x.put("r", b64(r.raw));
                    rl.put(x);
                }
            }
            o.put("rl", rl);

            JSONArray dt = new JSONArray();
            if (a.dtList != null) {
                for (Cps.Dtmf d : a.dtList) {
                    JSONObject x = new JSONObject();
                    x.put("i", d.index);
                    x.put("a", d.addr);
                    x.put("nm", d.name == null ? "" : d.name);
                    x.put("cd", d.code == null ? "" : d.code);
                    x.put("r", b64(d.raw));
                    dt.put(x);
                }
            }
            o.put("dt", dt);

            byte[] body = o.toString().getBytes("UTF-8");
            File dst = new File(dir, NAME);
            File tmp = new File(dir, NAME + ".part");
            FileOutputStream f = new FileOutputStream(tmp);
            try {
                f.write(body);
                f.flush();
                f.getFD().sync();
            } finally {
                f.close();
            }
            if (dst.exists() && !dst.delete()) throw new java.io.IOException("旧缓存删不掉");
            if (!tmp.renameTo(dst)) throw new java.io.IOException("缓存改名失败");
        } catch (Throwable t) {
            // 缓存坏了不算事：下次重读就行，别搅了正在做的事
            a.say("这份缓存没写成（" + t.getMessage() + "），不影响电台和这次操作");
        }
    }

    // ------------------------------------------------------------------ 读
    /** UI 线程调用（只读本地文件）。成功恢复返回 true；没有缓存/版本不对/读坏了都是 false。 */
    public static boolean load(MainActivity a, File dir) {
        try {
            File f = new File(dir, NAME);
            if (!f.exists() || f.length() == 0) return false;
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            } finally {
                in.close();
            }
            JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            if (o.optInt("v", 0) != VER) return false;
            int chKind = o.optInt("chKind", a.chKind);
            if (chKind != 1 && chKind != 3) return false;    // 只有开放固件这份表有意义
            int base = o.optInt("ofBase", a.ofBase);
            int kind = o.optInt("ofKind", a.ofKind);

            List<OpenFw.Ch> chans = new ArrayList<>();
            JSONArray ch = o.optJSONArray("ch");
            if (ch != null) {
                for (int i = 0; i < ch.length(); i++) {
                    JSONObject x = ch.getJSONObject(i);
                    byte[] rec = unb64(x.optString("r", ""));
                    if (rec == null || rec.length < OpenFw.CH_SIZE) continue;
                    int no = x.optInt("n", 0);
                    if (no < 1) continue;
                    OpenFw.Ch c = OpenFw.decode(kind, no, rec, base);
                    if (c == null) {                      // 解不出频率：照样占着编号，别让编号跳
                        c = new OpenFw.Ch();
                        c.kind = kind;
                        c.number = no;
                        c.addr = x.optInt("a", base + OpenFw.channelAddr(no));
                        c.bad = true;
                        byte[] r2 = new byte[OpenFw.CH_SIZE];
                        System.arraycopy(rec, 0, r2, 0, OpenFw.CH_SIZE);
                        c.raw = r2;
                    }
                    c.dirty = x.optBoolean("d", false);
                    c.added = x.optBoolean("ad", false);
                    if (x.optBoolean("b", false)) c.bad = true;
                    chans.add(c);
                }
            }

            List<OpenFw.Ch> dels = new ArrayList<>();
            JSONArray del = o.optJSONArray("del");
            if (del != null) {
                for (int i = 0; i < del.length(); i++) {
                    JSONObject x = del.getJSONObject(i);
                    OpenFw.Ch c = new OpenFw.Ch();
                    c.kind = kind;
                    c.number = x.optInt("n", 0);
                    c.addr = x.optInt("a", 0);
                    c.name = x.optString("nm", "");
                    if (c.number > 0) dels.add(c);
                }
            }

            List<Cps.Contact> cts = new ArrayList<>();
            JSONArray ct = o.optJSONArray("ct");
            if (ct != null) {
                for (int i = 0; i < ct.length(); i++) {
                    JSONObject x = ct.getJSONObject(i);
                    byte[] rec = unb64(x.optString("r", ""));
                    if (rec == null) continue;
                    Cps.Contact c = Cps.decodeContact(x.optInt("i", i), x.optInt("a", 0), rec);
                    if (c != null) cts.add(c);
                }
            }

            List<Cps.Zone> zns = new ArrayList<>();
            JSONArray zn = o.optJSONArray("zn");
            if (zn != null) {
                for (int i = 0; i < zn.length(); i++) {
                    JSONObject x = zn.getJSONObject(i);
                    Cps.Zone z = new Cps.Zone();
                    z.index = x.optInt("i", i);
                    z.addr = x.optInt("a", 0);
                    z.name = x.optString("nm", "");
                    JSONArray cs = x.optJSONArray("c");
                    if (cs != null) {
                        z.channels = new int[cs.length()];
                        for (int k = 0; k < cs.length(); k++) z.channels[k] = cs.optInt(k, 0);
                    }
                    z.raw = unb64(x.optString("r", ""));
                    if (z.raw == null) z.raw = new byte[Cps.ZONE_RECORD];
                    zns.add(z);
                }
            }

            List<Cps.RxList> rls = new ArrayList<>();
            JSONArray rl = o.optJSONArray("rl");
            if (rl != null) {
                for (int i = 0; i < rl.length(); i++) {
                    JSONObject x = rl.getJSONObject(i);
                    Cps.RxList r = new Cps.RxList();
                    r.index = x.optInt("i", i);
                    r.addr = x.optInt("a", 0);
                    r.name = x.optString("nm", "");
                    r.count = x.optInt("cnt", 0);
                    JSONArray cs = x.optJSONArray("c");
                    if (cs != null) {
                        r.contacts = new int[cs.length()];
                        for (int k = 0; k < cs.length(); k++) r.contacts[k] = cs.optInt(k, 0);
                    }
                    byte[] raw = unb64(x.optString("r", ""));
                    if (raw != null && raw.length == Cps.LIST_SIZE) r.raw = raw;
                    rls.add(r);
                }
            }

            List<Cps.Dtmf> dts = new ArrayList<>();
            JSONArray dt = o.optJSONArray("dt");
            if (dt != null) {
                for (int i = 0; i < dt.length(); i++) {
                    JSONObject x = dt.getJSONObject(i);
                    Cps.Dtmf d = new Cps.Dtmf();
                    d.index = x.optInt("i", i);
                    d.addr = x.optInt("a", 0);
                    d.name = x.optString("nm", "");
                    d.code = x.optString("cd", "");
                    byte[] raw = unb64(x.optString("r", ""));
                    if (raw != null && raw.length == d.raw.length) d.raw = raw;
                    dts.add(d);
                }
            }

            if (chans.isEmpty() && cts.isEmpty() && zns.isEmpty() && rls.isEmpty() && dts.isEmpty()
                    && dels.isEmpty()) {
                return false;     // 空缓存就当没有，别把界面弄成「读过了」
            }

            a.chKind = chKind;
            a.ofKind = kind;
            a.ofBase = base;
            if (chans.isEmpty() && dels.isEmpty()) {
                // 这份缓存里本来就没有信道（只读了联系人）：保留原来的 ofList
            } else {
                a.ofList = chans;
                a.chDelList.clear();
                a.chDelList.addAll(dels);
            }
            if (!cts.isEmpty()) a.ctList = cts;
            if (!zns.isEmpty()) a.znList = zns;
            if (!rls.isEmpty()) a.rlList = rls;
            if (!dts.isEmpty()) a.dtList = dts;
            a.cacheAt = o.optLong("at", 0);
            return true;
        } catch (Throwable t) {
            try { a.say("上次那份缓存读不出来（" + t.getMessage() + "），按没读过处理"); } catch (Throwable ignored) { }
            return false;
        }
    }

    /** 清掉缓存（在「重读」成功以后、或者用户手动清的时候）。 */
    public static void drop(File dir) {
        try {
            File f = new File(dir, NAME);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
    }
}
