package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 远程固件清单：不把镜像打进 APK，只存「从哪拿、多大、应该是什么校验和」。
 *
 * 清单是一段 JSON：
 *   {"updated":"2026-12-16","items":[
 *     {"id":"wavex-1.5","name":"WaveX 1.5","family":"wavex","kind":"bin","version":"1.5",
 *      "date":"2026-12-13","url":"https://…/wavex-dm32-1.5.bin","bytes":709924,"sha256":"1bcf…","note":"…"}]}
 *
 * kind：bin = 直接是镜像；zip = 包里装着镜像（OpenDMR 那种），可带 sumsUrl 指向发布页的
 * SHA256SUMS.txt，下载完先核 zip 再核取出来的那个 .bin；
 * page = 官方没有直链，只有网页（RadioFoundry 那种网页安装器），url 留空、page 指向那一页，
 * 界面里把网页本身开到手机上，页里点到的 .bin/.zip 链接由 App 接过来下载；
 * manual = 连网页都没有（只在群里/作者那边发），界面里只提示「自己下好，用『从手机里选』导入」。
 *
 * 校验顺序固定：长度 → SHA-256 → 解包 → 型号串/认亲（后两步在界面上做）。任何一步不过就把字节丢掉，
 * 不留半成品给刷写页。
 */
public final class Remote {
    public static final class Item {
        public String id = "", name = "", family = "", kind = "bin", version = "", date = "";
        public String url = "", sumsUrl = "", member = "", note = "", page = "";
        /** 作者自己写的「这一版改了什么」（原文，多为英文）；取不到就留空，界面退回 note。 */
        public String changes = "";
        public long bytes;
        public String sha256 = "";           // 下载回来的那一份（zip 就是整包）
        public String imageSha256 = "";      // 从 zip 里取出来的镜像

        /** 同一条「版本线」的键：同键的算同一份固件的不同版本（挑旧版本里展开）。 */
        public String line = "";
        /**
         * 在线清单：官方发了 releases.json 的（HK6B、NXDN…），这里存那份 JSON 的地址。
         * 拉到手就把这一条展开成「最新 + 若干旧版」，全走直链，不开网页。
         * 拉不到就退回下面 url/bytes/sha256 写死的那一份。
         */
        public String listUrl = "", listBoard = "dm32", listVariant = "";
        /** 在线站点数据：官方只发「预编译镜像 + site.json 里的版本信息」的（中文优化版）。 */
        public String siteUrl = "", siteKey = "", baseUrl = "";
        /**
         * 发布清单（rfoundry-release/1 那种 .json）：DM32Mayhem 官网把最新版的版本号、文件名、
         * 大小、SHA-256 全写在 firmware/dm32mayhem.json 里，拉一次就知道有没有新版、该下哪个文件。
         */
        public String mfn = "";
        /** 这条是不是从在线清单里现拉出来的（界面据此显示「在线」）。 */
        public boolean live;
        /** 发版那天离线核过的取件结果（"2026-12-24 · OK" 这种，语言无关）。只在清单里存着，不联网也有。 */
        public String verified = "";

        public String fileName() {
            String n = name.isEmpty() ? id : name;
            n = n.replaceAll("[\\\\/:*?\"<>|]", "_");
            return (version.isEmpty() ? n : n + "-" + version) + ".bin";
        }
    }

    public static final class Manifest {
        public String updated = "";
        public final List<Item> items = new ArrayList<>();
        /** 有几家的条目是刚从在线清单现拉的（界面拿来说「在线拿到最新」）。 */
        public int live;
        /** 这一轮没拉到在线清单的家族名（界面拿来说「N 家连不上，这几家先用内置版本」）。 */
        public final List<String> failed = new ArrayList<>();
    }

    public interface Progress {
        /** got/total 字节；what 是当前阶段（下载 / 校验 / 解包）。total < 0 表示未知。 */
        void at(int got, int total, String what);
    }

    public static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder s = new StringBuilder();
            for (byte b : d) s.append(String.format("%02x", b));
            return s.toString();
        } catch (Exception e) {
            return "?";
        }
    }

    // ---------------------------------------------------------------- 极简 JSON
    // 只为清单这种结构服务（对象、数组、字符串、数字、true/false/null）。不引 org.json，
    // 这样同一份代码在桌面上也能跑单测。
    static final class Json {
        private final String s;
        private int i;

        Json(String s) { this.s = s; }

        void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        char peek() { ws(); return i < s.length() ? s.charAt(i) : '\0'; }

        void expect(char c) throws IOException {
            ws();
            if (i >= s.length() || s.charAt(i) != c) throw new IOException(I18n.t("s0895","JSON 第 ") + i + I18n.t("s0896"," 字符应该是 '") + c + "'");
            i++;
        }

        public Object value() throws IOException {
            char c = peek();
            if (c == '{') return obj();
            if (c == '[') return arr();
            if (c == '"') return str();
            if (c == 't') { lit("true"); return Boolean.TRUE; }
            if (c == 'f') { lit("false"); return Boolean.FALSE; }
            if (c == 'n') { lit("null"); return null; }
            return num();
        }

        void lit(String w) throws IOException {
            if (!s.startsWith(w, i)) throw new IOException(I18n.t("s0897","JSON 里 '") + w + I18n.t("s0898","' 对不上"));
            i += w.length();
        }

        java.util.Map<String, Object> obj() throws IOException {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            expect('{');
            if (peek() == '}') { i++; return m; }
            for (;;) {
                String k = str();
                expect(':');
                m.put(k, value());
                char c = peek();
                if (c == ',') { i++; continue; }
                expect('}');
                return m;
            }
        }

        List<Object> arr() throws IOException {
            List<Object> a = new ArrayList<>();
            expect('[');
            if (peek() == ']') { i++; return a; }
            for (;;) {
                a.add(value());
                char c = peek();
                if (c == ',') { i++; continue; }
                expect(']');
                return a;
            }
        }

        String str() throws IOException {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u':
                        b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                        break;
                    default: b.append(e);
                }
            }
            throw new IOException(I18n.t("s0899","JSON 字符串没闭合"));
        }

        Object num() throws IOException {
            ws();
            int st = i;
            while (i < s.length() && "-+.eE0123456789".indexOf(s.charAt(i)) >= 0) i++;
            if (st == i) throw new IOException(I18n.t("s0895","JSON 第 ") + i + I18n.t("s0900"," 字符看不懂"));
            return Double.valueOf(s.substring(st, i));
        }
    }

    static String str(java.util.Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : String.valueOf(v);
    }

    static long num(java.util.Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v instanceof Double ? ((Double) v).longValue() : 0L;
    }

    public static Manifest parse(String json) throws IOException {
        Object root = new Json(json).value();
        if (!(root instanceof java.util.Map)) throw new IOException(I18n.t("s0901","清单最外层不是对象"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> top = (java.util.Map<String, Object>) root;
        Manifest m = new Manifest();
        m.updated = str(top, "updated");
        Object arr = top.get("items");
        if (!(arr instanceof List)) throw new IOException(I18n.t("s0902","清单里没有 items 数组"));
        for (Object o : (List<?>) arr) {
            if (!(o instanceof java.util.Map)) continue;
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> e = (java.util.Map<String, Object>) o;
            Item it = new Item();
            it.id = str(e, "id");
            it.name = str(e, "name");
            it.family = str(e, "family");
            it.kind = str(e, "kind").isEmpty() ? "bin" : str(e, "kind");
            it.version = str(e, "version");
            it.date = str(e, "date");
            it.url = str(e, "url");
            it.sumsUrl = str(e, "sumsUrl");
            it.member = str(e, "member");
            it.note = str(e, "note");
            it.verified = str(e, "verified");
            it.changes = str(e, "changes");
            it.page = str(e, "page");
            it.bytes = num(e, "bytes");
            it.sha256 = str(e, "sha256").toLowerCase();
            it.imageSha256 = str(e, "imageSha256").toLowerCase();
            it.line = str(e, "line");
            it.listUrl = str(e, "listUrl");
            String b = str(e, "listBoard");
            it.listBoard = b.isEmpty() ? "dm32" : b;
            it.listVariant = str(e, "listVariant");
            it.siteUrl = str(e, "siteUrl");
            it.siteKey = str(e, "siteKey");
            it.baseUrl = str(e, "baseUrl");
            it.mfn = str(e, "manifest");
            if (it.line.isEmpty()) it.line = it.family;
            // manual = 官方没发直链、也没挂网页，只能自己下好再导入；这种条目也得留在清单里
            if (!it.url.isEmpty() || !it.page.isEmpty() || "manual".equals(it.kind)) m.items.add(it);
        }
        return m;
    }

    // ---------------------------------------------------------------- 在线清单
    // 「不用开网页」的关键：官方页里那段刷写是浏览器的 WebUSB，App 用不上；
    // 真正要复用的只是页背后的取镜像方式，两家各有各的一套：
    //   ① releases.json（HK6B、NXDN-P25）——页直接发预编译镜像，一条一个版本，带 image/size/sha256；
    //   ② site.json（中文优化版）——页里 build_service=false，也只发预编译镜像，
    //      最新版的路径/大小/SHA-256 就写在站点数据里（普通版 artwork_base、卫星版 dm32_satellite.path）。
    // 两种都拉下来展开成普通 bin 条目，后面下载/校验/认族的流程一个字都不用改。

    static String abs(String base, String rel) {
        if (rel.isEmpty()) return "";
        if (rel.startsWith("http://") || rel.startsWith("https://")) return rel;
        if (base.endsWith("/")) return base + rel;
        return base + "/" + rel;
    }

    static String dateOf(Object gitTime) {
        long t = gitTime instanceof Double ? ((Double) gitTime).longValue() : 0L;
        if (t <= 0) return "";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(t * 1000L));
    }

    static String slug(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9.]+", "-").replaceAll("^-+|-+$", "");
    }

    /** releases.json → 这家 boards/variant 对得上的每一条，按文件里的顺序（最新在前）。 */
    static List<Item> fromReleases(Item it) throws IOException {
        Object root = new Json(fetchText(it.listUrl)).value();
        if (!(root instanceof java.util.Map)) throw new IOException(I18n.t("s0903","releases.json 最外层不是对象"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> top = (java.util.Map<String, Object>) root;
        Object arr = top.get("releases");
        if (!(arr instanceof List)) throw new IOException(I18n.t("s0904","releases.json 里没有 releases 数组"));
        List<Item> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Object o : (List<?>) arr) {
            if (!(o instanceof java.util.Map)) continue;
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> r = (java.util.Map<String, Object>) o;
            if (!str(r, "board").equals(it.listBoard)) continue;
            if (!it.listVariant.isEmpty() && !str(r, "variant").equals(it.listVariant)) continue;
            String rel = str(r, "image");
            String sha = str(r, "sha256").toLowerCase();
            long size = num(r, "size");
            String ver = str(r, "version");
            if (rel.isEmpty() || sha.isEmpty() || size <= 0) continue;
            if (ver.isEmpty() || !seen.add(ver)) continue;
            // dev-xxxx 是作者的自测构建（HK6B 清单末尾就有），不给用户摆上来
            String vl = ver.toLowerCase();
            if (vl.startsWith("dev-") || vl.startsWith("dev_") || vl.equals("dev")) continue;
            Item c = new Item();
            c.id = it.id + "-" + slug(ver);
            c.name = it.name;
            c.family = it.family;
            c.line = it.line;
            c.note = it.note;
            c.page = it.page;
            c.kind = "bin";
            c.version = ver;
            c.date = dateOf(r.get("git_time"));
            String base = it.baseUrl.isEmpty() ? it.listUrl : it.baseUrl;
            c.url = abs(base, rel);
            c.bytes = size;
            c.sha256 = sha;
            c.live = true;
            // HK6B / NXDN 的清单里每条都有 source_note，就是作者写的这一版改了什么
            c.changes = str(r, "source_note");
            out.add(c);
        }
        if (out.isEmpty()) throw new IOException(I18n.t("s0905","releases.json 里没有 ") + it.listBoard + I18n.t("s0906"," 的镜像"));
        return out;
    }

    /** site.json → 取 siteKey 那份（dm32_release / dm32_satellite）的版本、大小、SHA-256、路径。 */
    static List<Item> fromSite(Item it) throws IOException {
        Object root = new Json(fetchText(it.siteUrl)).value();
        if (!(root instanceof java.util.Map)) throw new IOException(I18n.t("s0907","site.json 最外层不是对象"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> top = (java.util.Map<String, Object>) root;
        Object o = top.get(it.siteKey);
        if (!(o instanceof java.util.Map)) throw new IOException(I18n.t("s0908","site.json 里没有 ") + it.siteKey);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> s = (java.util.Map<String, Object>) o;
        String path = str(s, "path");
        if (path.isEmpty() && "dm32_release".equals(it.siteKey)) path = str(top, "artwork_base");
        String sha = str(s, "sha256").toLowerCase();
        long size = num(s, "size");
        if (path.isEmpty() || sha.isEmpty() || size <= 0) throw new IOException(I18n.t("s0909","site.json 没给全镜像路径/大小/SHA-256"));
        Item c = new Item();
        c.id = it.id;
        c.name = it.name;
        c.family = it.family;
        c.line = it.line;
        c.note = it.note;
        c.page = it.page;
        c.kind = "bin";
        c.version = str(s, "version");
        c.date = str(top, "built");
        c.url = abs(it.baseUrl.isEmpty() ? it.siteUrl : it.baseUrl, path) + "?sha=" + sha;
        c.bytes = size;
        c.sha256 = sha;
        c.live = true;
        List<Item> out = new ArrayList<>();
        out.add(c);
        return out;
    }

    /**
     * 发布清单（DM32Mayhem 的 firmware/dm32mayhem.json，格式 rfoundry-release/1）：
     * 顶层 version/git_time，image 里是 {file, size, sha256}。镜像路径相对清单所在目录。
     */
    static List<Item> fromManifest(Item it) throws IOException {
        Object root = new Json(fetchText(it.mfn)).value();
        if (!(root instanceof java.util.Map)) throw new IOException(I18n.t("s0910","镜像清单最外层不是对象"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> top = (java.util.Map<String, Object>) root;
        String ver = str(top, "version");
        String file = "", sha = "";
        long size = 0;
        Object img = top.get("image");
        if (img instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> im = (java.util.Map<String, Object>) img;
            file = str(im, "file");
            sha = str(im, "sha256").toLowerCase();
            size = num(im, "size");
        }
        if (file.isEmpty() || sha.isEmpty() || size <= 0) throw new IOException(I18n.t("s0911","镜像清单里没有 image.file / size / sha256"));
        String base = it.baseUrl;
        if (base.isEmpty()) base = it.mfn.substring(0, it.mfn.lastIndexOf('/') + 1);
        Item c = new Item();
        c.id = it.id + (ver.isEmpty() ? "" : "-" + slug(ver));
        c.name = it.name;
        c.family = it.family;
        c.line = it.line;
        c.note = it.note;
        c.page = it.page;
        c.kind = "bin";
        c.version = ver.isEmpty() ? it.version : ver;
        c.date = dateOf(top.get("git_time"));
        c.url = abs(base, file);
        c.bytes = size;
        c.sha256 = sha;
        c.live = true;
        List<Item> out = new ArrayList<>();
        out.add(c);
        return out;
    }

    /**
     * 把清单里「在线清单」那几条换成现拉到的具体版本。一家拉失败就只影响那一家：
     * 留着 catalog 里写死的那一份（url/size/sha 都在），照样能下、能刷。
     * 返回成功现拉到的家数。
     */
    public static int resolve(Manifest m, Progress cb) {
        int n = 0;
        m.failed.clear();
        List<Item> out = new ArrayList<>();
        // OpenDMR 只有 GitHub Releases、WaveX 只有一张发布页，两家都没有 JSON 清单。
        // 先各抓一次，把整份版本列表生成出来；抓不到就保留清单里写死的那几条。
        Item odSeed = null, wxSeed = null;
        for (Item it : m.items) {
            if ("opendmr".equals(it.family) && odSeed == null) odSeed = it;
            if ("wavex".equals(it.family) && wxSeed == null) wxSeed = it;
        }
        List<Item> odLive = null, wxLive = null;
        if (odSeed != null) {
            try { odLive = fromOpendmr(odSeed); }
            catch (Exception e) {
                m.failed.add("OpenDMR");
                if (cb != null) cb.at(0, -1, I18n.t("s0912","OpenDMR：GitHub 连不上，这次用内置那份（换网络后点「重新联网取一次」拉最新）"));
            }
        }
        if (wxSeed != null) {
            try { wxLive = fromWavex(wxSeed); }
            catch (Exception e) {
                m.failed.add("WaveX");
                if (cb != null) cb.at(0, -1, I18n.t("s0913","WaveX：GitHub 连不上，这次用内置那份（换网络后点「重新联网取一次」拉最新）"));
            }
        }
        boolean odTaken = false, wxTaken = false;
        for (Item it : m.items) {
            if ("opendmr".equals(it.family) && odLive != null && !odLive.isEmpty()) {
                if (!odTaken) { out.addAll(odLive); odTaken = true; n++; }
                continue;
            }
            if ("wavex".equals(it.family) && wxLive != null && !wxLive.isEmpty()) {
                if (!wxTaken) { out.addAll(wxLive); wxTaken = true; n++; }
                continue;
            }
            List<Item> got = null;
            Exception last = null;
            // haking-test 那台机器时不时慢半拍：同一份清单最多试两次再退回内置那份
            for (int attempt = 0; attempt < 2 && got == null; attempt++) {
                try {
                    if (!it.listUrl.isEmpty()) got = fromReleases(it);
                    else if (!it.siteUrl.isEmpty()) got = fromSite(it);
                    else if (!it.mfn.isEmpty()) got = fromManifest(it);
                } catch (Exception e) {
                    last = e;
                    if (attempt == 0) {
                        try { Thread.sleep(1200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    }
                }
            }
            if (got == null) {
                m.failed.add(it.name);
                if (last != null && cb != null) {
                    cb.at(0, -1, it.name + I18n.t("s0914"," 在线清单没拉到（") + last.getMessage() + I18n.t("s0915","），先用内置那份"));
                }
            }
            if (got != null && !got.isEmpty()) {
                out.addAll(got);
                n++;
            } else {
                out.add(it);
            }
        }
        // WaveX 没有 JSON 清单，官方 releases 页把每版改了什么写成「What changed in 1.6 …」，抓一次按版本切开
        attachWavexChanges(out);
        attachGithubChanges(out);
        attachZhChanges(out);
        m.items.clear();
        m.items.addAll(out);
        m.live = n;
        // 同一家有好几条版本条目时会重复记名字，界面只要「哪几家连不上」，去个重
        List<String> uniq = new ArrayList<>();
        for (String s : m.failed) {
            if (!uniq.contains(s)) uniq.add(s);
        }
        m.failed.clear();
        m.failed.addAll(uniq);
        return n;
    }

    // ---------------------------------------------------------------- 更新说明

    /** WaveX 的 releases 页：抓一次，按「What changed in <版本>」切段，塞回各版本的 changes。 */
    public static void attachWavexChanges(List<Item> items) {
        boolean need = false;
        for (Item it : items) if ("wavex".equals(it.family) && it.changes.isEmpty()) need = true;
        if (!need) return;
        String page;
        try {
            page = fetchText("https://wavexradio.com/dm32/releases");
        } catch (Exception e) {
            return;                     // 抓不到就算了，界面按没有更新说明处理
        }
        String text = htmlToText(page);
        for (Item it : items) {
            if (!"wavex".equals(it.family) || !it.changes.isEmpty()) continue;
            String c = wavexSection(text, it.version);
            if (c != null) it.changes = c;
        }
    }

    /** 从「What changed in 1.6 …」切到下一个「What changed in」之前。 */
    static String wavexSection(String text, String version) {
        if (version == null || version.isEmpty()) return null;
        String key = "What changed in " + version;
        int i = text.indexOf(key);
        // 页面只写到 1.4、我们清单写 1.4.1 这种：退一级再找
        while (i < 0 && version.matches("\\d+(\\.\\d+)+")) {
            version = version.substring(0, version.lastIndexOf('.'));
            key = "What changed in " + version;
            i = text.indexOf(key);
        }
        if (i < 0) return null;
        int j = i + key.length();
        int end = text.indexOf("What changed in ", j);
        if (end < 0) end = Math.min(text.length(), j + 4000);
        String body = text.substring(j, end).trim();
        // 页脚那些导航词切进来就掐掉
        int cut = body.indexOf("Offline installer");
        if (cut > 20) body = body.substring(0, cut).trim();
        if (body.length() < 10) return null;
        return body.length() > 2000 ? body.substring(0, 2000) + "…" : body;
    }

    /** OpenDMR：GitHub Releases 的 atom 里挑出「OpenDMR x.y.z」，zip 与 SHA256SUMS.txt 按官方命名拼。 */
    static List<Item> fromOpendmr(Item seed) throws IOException {
        String xml = fetchText("https://github.com/va3bpf/OpenDMR/releases.atom");
        List<Item> out = new ArrayList<>();
        int p = 0;
        while (true) {
            int e = xml.indexOf("<entry>", p);
            if (e < 0) break;
            int end = xml.indexOf("</entry>", e);
            if (end < 0) end = xml.length();
            String one = xml.substring(e, end);
            p = end;
            String title = tag(one, "title");
            if (title == null) continue;
            String ver = numVer(title);
            if (ver == null) continue;
            String body = tag(one, "content");
            String html = body == null ? "" : unescape(body);
            String txt = htmlToText(html);
            // 作者的发布说明是中英各写一遍（中文在 <hr> 之后），能切出来就用中文
            String cn = chinesePart(html, txt);
            Item c = new Item();
            c.id = "opendmr-" + ver;
            c.name = seed.name;
            c.family = "opendmr";
            c.line = seed.line;
            c.kind = "zip";
            c.version = ver;
            String date = tag(one, "updated");
            if (date == null) date = tag(one, "published");
            c.date = date == null ? "" : (date.length() >= 10 ? date.substring(0, 10) : date);
            String base = "https://github.com/va3bpf/OpenDMR/releases/download/v" + ver + "/";
            c.url = base + "OpenDMR-" + ver + ".zip";
            c.sumsUrl = base + "SHA256SUMS.txt";
            c.member = seed.member;
            c.note = seed.note;
            c.page = seed.page;
            c.changes = cn.isEmpty() ? txt : cn;
            c.live = true;
            out.add(c);
        }
        return out.isEmpty() ? null : out;
    }

    /** WaveX：官方发布页一段一个版本（What changed in 1.6 …），镜像按 fw/wavex-dm32-<x.y>.bin 取。 */
    static List<Item> fromWavex(Item seed) throws IOException {
        String html = fetchText("https://wavexradio.com/dm32/releases");
        String text = htmlToText(html);
        List<Item> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        String key = "What changed in ";
        int p = 0;
        while (true) {
            int i = text.indexOf(key, p);
            if (i < 0) break;
            int j = i + key.length();
            int e = j;
            while (e < text.length() && (Character.isDigit(text.charAt(e)) || text.charAt(e) == '.')) e++;
            String ver = text.substring(j, e).trim();
            p = j;
            if (ver.isEmpty() || !ver.matches("\\d+(\\.\\d+)*") || seen.contains(ver)) continue;
            int next = text.indexOf(key, j);
            String body = text.substring(j + ver.length(), next < 0 ? Math.min(text.length(), j + 3000) : next).trim();
            int cut = body.indexOf("Offline installer");
            if (cut > 20) body = body.substring(0, cut).trim();
            if (body.length() > 2000) body = body.substring(0, 2000) + "…";
            String[] parts = ver.split("\\.");
            String file = parts.length >= 2 ? parts[0] + "." + parts[1] : ver;
            Item c = new Item();
            c.id = "wavex-" + ver;
            c.name = seed.name;
            c.family = "wavex";
            c.line = seed.line;
            c.kind = "bin";
            c.version = ver;
            c.url = "https://wavexradio.com/dm32/fw/wavex-dm32-" + file + ".bin";
            c.page = seed.page;
            c.note = seed.note;
            c.changes = body;
            c.live = true;
            seen.add(ver);
            out.add(c);
        }
        return out.isEmpty() ? null : out;
    }

    /** 从「OpenDMR 0.12.8」这种标题里取版本号。 */
    static String numVer(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+)").matcher(s == null ? "" : s);
        return m.find() ? m.group(1) : null;
    }

    /** 网页里的中文小节锚点。这几个串是用来切分**下载来的中文页面**的，永远保持中文原文，不能走 I18n。 */
    static final String CN_MARK = "中文说明在下面";
    static final String[] CUT_MARKS = new String[]{"支持 OpenDMR", "OpenDMR 支持", "官方网站", "请我喝杯咖啡", "Our codeplug", "WeChat"};

    /** 作者中英各写一遍：中文段在最后一个 <hr> 之后。只留「概述 + 新功能/修复」，去掉下载、升级那两条。 */
    static String chinesePart(String html, String allText) {
        String cn = "";
        int hr = html.lastIndexOf("<hr");
        if (hr >= 0) {
            String tail = htmlToText(html.substring(hr));
            if (cjkCount(tail) >= 20) cn = tail;
        }
        if (cn.isEmpty()) {
            int i = allText.indexOf(CN_MARK);
            if (i >= 0) cn = allText.substring(i + CN_MARK.length());
        }
        if (cn.isEmpty()) return "";
        // 去掉「下载了什么 / 怎么升级」——App 里已经替用户做完了
        int fw = cn.indexOf(".zip");
        int nx = cn.indexOf("新功能");
        if (nx < 0) nx = cn.indexOf("修复");
        if (fw >= 0 && nx > fw) cn = cn.substring(0, Math.max(0, cn.lastIndexOf("\n", fw) + 1)) + cn.substring(nx);
        // 到「支持/官网/请作者喝咖啡」就收尾
        for (String cut : CUT_MARKS) {
            int k = cn.indexOf(cut);
            if (k > 60) cn = cn.substring(0, k);
        }
        cn = cn.replaceAll("\n{3,}", "\n\n").trim();
        if (cn.length() > 2000) cn = cn.substring(0, 2000) + "…";
        return cn;
    }

    static int cjkCount(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) n++;
        }
        return n;
    }

    /** 中文优化版的站点首页有「更新日志」，按 beta x.y.z 分段，正好对得上清单里的版本。 */
    public static void attachZhChanges(List<Item> items) {
        boolean need = false;
        for (Item it : items) if ("zh".equals(it.family) && it.changes.isEmpty()) need = true;
        if (!need) return;
        String page;
        try {
            page = fetchText("https://bi1bif.github.io/dm32-zh/zh/index.html");
        } catch (Exception e) {
            return;
        }
        String text = htmlToText(page);
        for (Item it : items) {
            if (!"zh".equals(it.family) || !it.changes.isEmpty()) continue;
            String v = zhVersion(it.version);
            if (v == null) continue;
            String c = zhSection(text, v);
            if (c != null) it.changes = c;
        }
    }

    /** 「beta 0.1.5（普通版）」→「beta 0.1.5」。 */
    static String zhVersion(String version) {
        if (version == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("beta\\s*\\d+(\\.\\d+)*").matcher(version);
        return m.find() ? m.group().replaceAll("\\s+", " ") : null;
    }

    /** 从「beta 0.1.5」切到下一个「beta 」之前。 */
    static String zhSection(String text, String version) {
        // 页面前面那段是导航（「更新日志 历史版本与回退」），真正的正文从后面那个「更新日志」开始
        int nav = text.indexOf("更新日志");
        int bodyStart = nav < 0 ? 0 : text.indexOf("更新日志", nav + 1);
        if (bodyStart < 0) bodyStart = nav < 0 ? 0 : nav;
        // 这个版本号在页面里出现好几次（顶部「首次安装」、页脚「更新日志 · 日期」），
        // 只认后面跟着一段正经说明的那一处。
        int i = -1;
        int from = 0;
        while (true) {
            int k = text.indexOf(version, from);
            if (k < 0) break;
            from = k + version.length();
            String after = text.substring(from, Math.min(text.length(), from + 240));
            if (after.contains("首次安装") || after.contains("更新日志 ·") || after.contains("请我喝杯咖啡")) continue;
            if (after.indexOf('。') < 0) continue;
            i = k;
            break;
        }
        if (i < 0) return null;
        int j = i + version.length();
        int end = -1;
        int p = j;
        while (true) {
            int k = text.indexOf("beta ", p);
            if (k < 0) break;
            // 正文里会提到「beta 0.0.51」这种旧测试版，紧跟在版本号后面的不算下一段
            if (k > j + 40 && (text.startsWith("beta 0.", k) || text.startsWith("beta 1.", k))) { end = k; break; }
            p = k + 5;
        }
        if (end < 0) end = Math.min(text.length(), j + 2500);
        String body = text.substring(j, end).trim();
        int cut = body.indexOf("网页更新 ·");
        if (cut > 40) body = body.substring(0, cut).trim();
        if (body.length() < 10) return null;
        return body.length() > 1200 ? body.substring(0, 1200) + "…" : body;
    }

    /** OpenDMR 走 GitHub Releases：抓 releases.atom（不吃 API 限额），每版正文就是作者写的更新说明。 */
    public static void attachGithubChanges(List<Item> items) {
        boolean need = false;
        for (Item it : items) if ("opendmr".equals(it.family) && it.changes.isEmpty()) need = true;
        if (!need) return;
        String xml;
        try {
            xml = fetchText("https://github.com/va3bpf/OpenDMR/releases.atom");
        } catch (Exception e) {
            return;
        }
        for (Item it : items) {
            if (!"opendmr".equals(it.family) || !it.changes.isEmpty()) continue;
            String c = atomSection(xml, it.version);
            if (c != null) it.changes = c;
        }
    }

    /** atom 里按版本号找那一条，取 <content> 的正文。 */
    static String atomSection(String xml, String version) {
        if (version == null || version.isEmpty()) return null;
        int p = 0;
        while (true) {
            int e = xml.indexOf("<entry>", p);
            if (e < 0) return null;
            int end = xml.indexOf("</entry>", e);
            if (end < 0) end = xml.length();
            String one = xml.substring(e, end);
            p = end;
            String title = tag(one, "title");
            if (title == null) continue;
            if (!title.contains(version)) continue;
            String body = tag(one, "content");
            if (body == null) body = title;
            String text = htmlToText(body.replace("&lt;", "<").replace("&gt;", ">")
                                        .replace("&amp;", "&").replace("&quot;", "\""));
            if (text.length() < 5) text = title;
            return text.length() > 2000 ? text.substring(0, 2000) + "…" : text;
        }
    }

    static String tag(String s, String name) {
        String open = "<" + name;
        int i = s.indexOf(open);
        if (i < 0) return null;
        int gt = s.indexOf('>', i);
        if (gt < 0) return null;
        int close = s.indexOf("</" + name + ">", gt);
        if (close < 0) return null;
        return s.substring(gt + 1, close).trim();
    }

    static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&");
    }

    /** 粗粒度 HTML → 纯文本：去掉 script/style，块级标签变换行，实体解掉。 */
    static String htmlToText(String html) {
        String s = html.replaceAll("(?is)<script.*?</script>", " ")
                .replaceAll("(?is)<style.*?</style>", " ");
        s = s.replaceAll("(?i)</(p|div|li|h[1-6]|tr|section|article)>", "\n")
             .replaceAll("(?i)<br\\s*/?>", "\n")
             .replaceAll("<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
             .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
             .replace("&mdash;", "—").replace("&ndash;", "–").replace("&hellip;", "…");
        s = s.replaceAll("[ \\t\\u00A0]+", " ").replaceAll("\\n\\s*\\n+", "\n").trim();
        return s;
    }

    // ---------------------------------------------------------------- 网络
    static final int TIMEOUT = 8000;   // 连不上就别死等：清单类请求 8 秒定生死，页面上本来就有内置那份兜底

    // GitHub 在国内经常整段连不上。一次连不上就当这段时间它不通：后面同一轮里不再一家一家去试，
    // 直接把话说清楚（用户要的是「别干等」，不是「一直重试」）。换网络后点「重新联网取一次」会重置。
    static volatile long ghDownUntil = 0;

    static boolean isGithub(String url) {
        return url != null && url.toLowerCase().contains("github");
    }

    static boolean githubDown() {
        return System.currentTimeMillis() < ghDownUntil;
    }

    static void markGithubDown() {
        ghDownUntil = System.currentTimeMillis() + 10L * 60L * 1000L;
    }

    /** 用户主动要求重拉时调用：把「GitHub 不通」的记性清掉，再试一次。 */
    public static void resetGithubBlock() {
        ghDownUntil = 0;
    }

    static IOException ghSkipError() {
        return new IOException(I18n.t("s0921","GitHub 连不上（刚才试过就不再试了）。换手机流量或开代理后再点一次「重新联网取一次」"));
    }

    /** 由 MainActivity 在启动时填成真实的 versionName，别在这儿写死（写死就会随版本漂）。 */
    public static String appUa = "DM32Toolbox (Android)";

    static String ua() { return appUa; }

    static HttpURLConnection open(String url) throws IOException {
        return open(url, TIMEOUT, 45000);
    }

    static HttpURLConnection open(String url, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", ua());
        c.setRequestProperty("Accept", "*/*");
        return c;
    }

    public static String fetchText(String url) throws IOException {
        return fetchText(url, TIMEOUT, 15000);
    }

    /** 短超时版：给「点一下就想知道行不行」的联网用，别让界面干等。 */
    public static String fetchText(String url, int connectMs, int readMs) throws IOException {
        if (isGithub(url) && githubDown()) throw ghSkipError();
        HttpURLConnection c;
        try {
            c = open(url, connectMs, readMs);
        } catch (IOException e) {
            if (isGithub(url)) markGithubDown();
            throw e;
        }
        try {
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new IOException("HTTP " + code + "：" + url);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            return o.toString("UTF-8");
        } catch (IOException e) {
            if (isGithub(url)) markGithubDown();
            throw e;
        } finally {
            c.disconnect();
        }
    }

    public static byte[] fetch(String url, Progress cb) throws IOException {
        if (isGithub(url) && githubDown()) throw ghSkipError();
        // 大文件最容易在中途被掐断（手机上尤其常见）：卡住就重开连接再下一次，最多 3 遍。
        IOException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            if (attempt > 1 && cb != null) cb.at(0, 0, I18n.t("s0922","下到一半断了，重试 ") + (attempt - 1) + "/2");
            HttpURLConnection c = null;
            try {
                c = open(url, TIMEOUT, 20000);   // 读超时别给 45 秒：卡住就早点断、早点重来
                int code = c.getResponseCode();
                if (code / 100 != 2) throw new IOException("HTTP " + code + "：" + url);
                int total = c.getContentLength();
                InputStream in = c.getInputStream();
                ByteArrayOutputStream o = new ByteArrayOutputStream(Math.max(65536, total));
                byte[] b = new byte[16384];
                int n, got = 0;
                while ((n = in.read(b)) > 0) {
                    o.write(b, 0, n);
                    got += n;
                    if (cb != null) cb.at(got, Math.max(total, 0), I18n.t("s0342","下载"));
                }
                in.close();
                if (total > 0 && got != total) throw new IOException(I18n.t("s0923","只下到 ") + got + "/" + total + I18n.t("s0490"," 字节"));
                return o.toByteArray();
            } catch (IOException e) {
                last = e;
                // 连都连不上就别再来两遍：GitHub 挂了重试三次也只是多等 24 秒
                String msg = e.getMessage() == null ? "" : e.getMessage();
                if (isGithub(url) && (msg.contains("failed to connect") || msg.contains("Connection timed out")
                        || msg.contains("ETIMEDOUT"))) {
                    markGithubDown();
                    break;
                }
            } finally {
                if (c != null) c.disconnect();
            }
        }
        throw last == null ? new IOException(I18n.t("s0924","下载失败：") + url) : last;
    }

    /** SHA256SUMS.txt 里找某个文件名的校验值；找不到返回 null。 */
    public static String findSum(String sums, String fileName) {
        for (String line : sums.split("\n")) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] parts = l.split("\\s+\\*?");
            if (parts.length >= 1 && l.endsWith(fileName)) {
                String h = parts[0].trim().toLowerCase();
                if (h.matches("[0-9a-f]{64}")) return h;
            }
        }
        return null;
    }

    static String baseName(String url) {
        int q = url.indexOf('?');
        String p = q < 0 ? url : url.substring(0, q);
        int s = p.lastIndexOf('/');
        return s < 0 ? p : p.substring(s + 1);
    }

    /** 0.28.5：zip 里顺带解出来的固件数据镜像（opendmr_data.bin），和程序镜像是同一次发布的一对。 */
    public static byte[] zipData;
    public static String zipDataName = "";

    /** 这份 .bin 是不是固件数据镜像：头 8 字节是 ODMRDAT1，或者名字里带 _data / -data。 */
    public static boolean looksDataImage(String base, byte[] b) {
        if (b != null && b.length >= 8) {
            String m = new String(b, 0, 8, java.nio.charset.StandardCharsets.ISO_8859_1);
            if ("ODMRDAT1".equals(m)) return true;
        }
        if (base == null) return false;
        String low = base.toLowerCase();
        return low.endsWith(".bin") && (low.contains("_data") || low.contains("-data"));
    }

    /** zip 里取镜像：优先 member，否则取第一个 .bin（跳过 readme 之类）；顺带把数据镜像收进 zipData。 */
    public static byte[] unzipImage(byte[] zip, String member, Progress cb) throws IOException {
        zipData = null;
        zipDataName = "";
        ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(zip));
        try {
            ZipEntry e;
            byte[] only = null;                       // 包里只有一个 .bin 时才敢用它
            byte[] hit = null;                        // member 命中的那份
            java.util.List<String> names = new java.util.ArrayList<>();
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName();
                String base = n.contains("/") ? n.substring(n.lastIndexOf('/') + 1) : n;
                if (!n.toLowerCase().endsWith(".bin")) continue;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                int r;
                if (cb != null) cb.at(0, -1, I18n.t("s0925","解包 ") + base);
                while ((r = zin.read(b)) > 0) o.write(b, 0, r);
                byte[] data = o.toByteArray();
                if (looksDataImage(base, data)) {          // 数据镜像：收起来接着扫，不当程序镜像
                    zipData = data;
                    zipDataName = base;
                    continue;
                }
                if (!member.isEmpty() && base.equalsIgnoreCase(member) && hit == null) {
                    hit = data;                            // 先记下来，后面还有数据镜像要收
                    continue;
                }
                names.add(base);
                only = names.size() == 1 ? data : null;    // 出现第二个就丢弃，绝不瞎猜
            }
            if (hit != null) return hit;
            if (only != null) return only;
            if (names.size() > 1) {
                StringBuilder s = new StringBuilder();
                for (int i = 0; i < names.size() && i < 6; i++) {
                    if (i > 0) s.append("、");
                    s.append(names.get(i));
                }
                if (names.size() > 6) s.append(I18n.t("s0926"," 等 ")).append(names.size()).append(I18n.t("s0463"," 个"));
                throw new IOException(I18n.t("s0927","这个 zip 里有多个 .bin（") + s + I18n.t("s0928","），不知道该刷哪个。")
                        + I18n.t("s0929","先去下载页看清对应机型的那一份，或者手动导入那个 bin。"));
            }
            throw new IOException(I18n.t("s0930","zip 里没找到 .bin"));
        } finally {
            zin.close();
        }
    }

    /**
     * 拿一个条目的裸镜像：下载 → 长度 → SHA-256 →（zip）先核整包再解包。任何一步不过就抛。
     * 返回的字节还没过难度最高的两道：认亲与型号串，那两道在界面里做。
     */
    /** sha 串只取前 16 位给人看：串短了也不能抛。 */
    static String cut(String s) { return s == null ? "?" : (s.length() <= 16 ? s : s.substring(0, 16)); }

    public static byte[] imageOf(Item it, Progress cb) throws IOException {
        if (it.url.isEmpty()) throw new IOException(I18n.t("s0931","这条没有下载地址"));
        byte[] raw = fetch(it.url, cb);
        if (it.bytes > 0 && raw.length != it.bytes) {
            throw new IOException(I18n.t("s0932","大小对不上：清单 ") + it.bytes + I18n.t("s0933"," 字节，下到 ") + raw.length);
        }
        if (!it.sha256.isEmpty()) {
            String got = sha256(raw);
            if (!got.equals(it.sha256)) throw new IOException(I18n.t("s0934","SHA-256 对不上：清单 ") + cut(it.sha256) + I18n.t("s0935","…，实际 ") + cut(got) + "…");
        }
        if (cb != null) cb.at(raw.length, raw.length, I18n.t("s0936","校验通过"));
        if (!"zip".equals(it.kind)) return raw;

        if (!it.sumsUrl.isEmpty()) {
            String sums = fetchText(it.sumsUrl);
            String want = findSum(sums, baseName(it.url));
            if (want != null && !want.equals(sha256(raw))) {
                throw new IOException(I18n.t("s0937","发布页的 SHA-256 对不上整包：") + cut(want) + "…");
            }
        }
        byte[] image = unzipImage(raw, it.member, cb);
        if (!it.imageSha256.isEmpty()) {
            String got = sha256(image);
            if (!got.equals(it.imageSha256)) throw new IOException(I18n.t("s0938","解出来的镜像 SHA-256 对不上：") + cut(got) + "…");
        }
        if (!it.sumsUrl.isEmpty()) {
            String sums = fetchText(it.sumsUrl);
            String want = findSum(sums, it.member.isEmpty() ? "opendmr.bin" : it.member);
            if (want != null && !want.equals(sha256(image))) {
                throw new IOException(I18n.t("s0939","发布页的 SHA-256 对不上解出来的镜像"));
            }
        }
        if (cb != null) cb.at(image.length, image.length, I18n.t("s0940","解包完成"));
        return image;
    }
}
