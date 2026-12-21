package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * RadioFoundry 的在线生成：官方不发现成的 .bin（它的 releases.json 是空的），网页上是点了才当场编。
 *
 * 这里照它网页的同一套接口来，编出来的镜像直接进 App 的刷写流程：
 *   POST https://api.radiofoundry.org/v1/builds
 *        {"board":"dm32","ref":"main","features":[…],"options":{},
 *         "tool":"web","tool_version":"…","task":"install","id":"<UUID>"}
 *        → 202 {"id":"…","status":"queued","position":0}
 *   GET  https://api.radiofoundry.org/v1/builds/{id}
 *        → {"status":"queued|running|done|failed","manifest":"/v1/builds/{id}/manifest.json",
 *           "image":"/v1/builds/{id}/image.bin","error":"…"}
 *   manifest.json 里 image.{size,sha256} 就是要核的那两个数；image.bin 是裸镜像（没有 loader，只能更新模式刷）。
 *
 * features 只认 features.mk 里的开关名（不带 CONFIG_ 前缀），必须带上它们 requires 的那些；
 * 三档配置直接照抄 radios.json 里 dm32 的 config（full / amateur / commercial），
 * 免得自己拼出一套缺依赖的组合被服务器退回来。
 */
public final class RfBuild {
    public static final String API = "https://api.radiofoundry.org/v1/";
    public static final String BOARD = "dm32";
    public static final String REF = "main";

    /** radios.json → dm32.config.full：这台机器支持的全套（83 项）。 */
    public static final String[] FULL = {
            "AIR_RX_ADAPT", "AM_RX", "APRS", "APRS_AFSK", "APRS_IGATE", "APRS_RX", "BCAST_FM", "BEEP",
            "CHANNEL_EDIT", "CHANNEL_LIST", "CONTACT_EDIT", "CPS_FAST", "CPS_OPENFW", "CRASH_LOG", "CRASH_SCREEN",
            "DEBUGLINK", "DEBUG_MEM", "DIAG", "DMR", "DMR_AES", "DMR_ARS", "DMR_CONTROL_STATION", "DMR_EMERGENCY",
            "DMR_GPS", "DMR_IP_GATEWAY", "DMR_LRRP", "DMR_PRIVACY", "DMR_ROAMING", "DMR_SMS", "DMR_TMS", "DMR_TRUNK",
            "DMR_TRUNK_GW", "DMR_TRUNK_SUPL", "DMR_TRUNK_TX", "DMR_UDP_COMPRESS", "DTMF", "DUAL_WATCH",
            "FAULT_TRACE", "FM", "FM_TX_TONES", "FONT_AA", "FONT_BIG", "FONT_XL", "GPS", "GPS_SKY", "HOSTLINK",
            "HOTSPOT", "HOTSPOT_SPLIT", "IDDB_COMPACT", "KEY_ASSIGN", "LANG_ES", "MDNS", "NET_APRSIS", "NET_HTTP",
            "NET_KISS", "NET_PPP", "NET_RIGCTL", "NET_TCP", "NET_WEBCTL", "NXDN", "NXDN_SCRAMBLER", "P25",
            "P25_PHASE2", "P25_TRUNK", "REF_TRIM", "RX_EXT", "SATELLITE_TLE", "SCAN", "SFR", "SIG_TONES", "SNMP",
            "STUB_ENTRY", "SUBTONE", "SUPPORT_INFO", "TASK_STACKS", "TFTP", "TFTP_IDDB", "UI_COLOR", "UI_SETTINGS",
            "VFO", "YSF", "ZONE_EDIT", "ZONE_SHARE"
    };

    /** radios.json → dm32.config.amateur：去掉商用加密与调度那几项。 */
    public static final String[] AMATEUR = {
            "AIR_RX_ADAPT", "AM_RX", "APRS", "APRS_AFSK", "APRS_IGATE", "APRS_RX", "BCAST_FM", "BEEP",
            "CHANNEL_EDIT", "CHANNEL_LIST", "CONTACT_EDIT", "CPS_FAST", "CPS_OPENFW", "CRASH_LOG", "CRASH_SCREEN",
            "DEBUGLINK", "DEBUG_MEM", "DIAG", "DMR", "DMR_EMERGENCY", "DMR_GPS", "DMR_IP_GATEWAY", "DMR_ROAMING",
            "DMR_SMS", "DMR_TRUNK", "DMR_TRUNK_GW", "DMR_TRUNK_SUPL", "DMR_TRUNK_TX", "DMR_UDP_COMPRESS", "DTMF",
            "DUAL_WATCH", "FAULT_TRACE", "FM", "FM_TX_TONES", "FONT_AA", "FONT_BIG", "FONT_XL", "GPS", "GPS_SKY",
            "HOSTLINK", "HOTSPOT", "HOTSPOT_SPLIT", "IDDB_COMPACT", "KEY_ASSIGN", "LANG_ES", "MDNS", "NET_APRSIS",
            "NET_HTTP", "NET_KISS", "NET_PPP", "NET_RIGCTL", "NET_TCP", "NET_WEBCTL", "NXDN", "P25", "P25_PHASE2",
            "P25_TRUNK", "REF_TRIM", "RX_EXT", "SATELLITE_TLE", "SCAN", "SFR", "SIG_TONES", "STUB_ENTRY", "SUBTONE",
            "SUPPORT_INFO", "TASK_STACKS", "TFTP", "TFTP_IDDB", "UI_COLOR", "UI_SETTINGS", "VFO", "YSF", "ZONE_EDIT",
            "ZONE_SHARE"
    };

    /** radios.json → dm32.config.commercial：去掉业余专属（热点 / APRS / 卫星）。 */
    public static final String[] COMMERCIAL = {
            "AIR_RX_ADAPT", "AM_RX", "BCAST_FM", "BEEP", "CHANNEL_EDIT", "CHANNEL_LIST", "CONTACT_EDIT", "CPS_FAST",
            "CPS_OPENFW", "CRASH_LOG", "CRASH_SCREEN", "DEBUGLINK", "DEBUG_MEM", "DIAG", "DMR", "DMR_AES", "DMR_ARS",
            "DMR_CONTROL_STATION", "DMR_EMERGENCY", "DMR_GPS", "DMR_IP_GATEWAY", "DMR_LRRP", "DMR_PRIVACY",
            "DMR_ROAMING", "DMR_SMS", "DMR_TMS", "DMR_TRUNK", "DMR_TRUNK_GW", "DMR_TRUNK_SUPL", "DMR_TRUNK_TX",
            "DMR_UDP_COMPRESS", "DTMF", "DUAL_WATCH", "FAULT_TRACE", "FM", "FM_TX_TONES", "FONT_AA", "FONT_BIG",
            "FONT_XL", "GPS", "GPS_SKY", "HOSTLINK", "IDDB_COMPACT", "KEY_ASSIGN", "LANG_ES", "MDNS", "NET_HTTP",
            "NET_PPP", "NET_RIGCTL", "NET_TCP", "NET_WEBCTL", "NXDN", "NXDN_SCRAMBLER", "P25", "P25_PHASE2",
            "P25_TRUNK", "REF_TRIM", "RX_EXT", "SCAN", "SFR", "SIG_TONES", "SNMP", "STUB_ENTRY", "SUBTONE",
            "SUPPORT_INFO", "TASK_STACKS", "TFTP", "TFTP_IDDB", "UI_COLOR", "UI_SETTINGS", "VFO", "YSF", "ZONE_EDIT",
            "ZONE_SHARE"
    };

    /** 电台界面语言：中文要带字库，并把开机语言定成中文（网页上「start language」那一步）。 */
    public static final String[] ZH = {"CJK_GLYPHS", "LANG_DEFAULT_ZH", "LANG_ZH"};

    public interface Say {
        void at(String what);
    }

    public static final class Result {
        public byte[] image;
        public String version = "", sha256 = "", features = "", commit = "", buildId = "";

        /** 存到手机上的文件名：认得出是哪一档、哪种语言、哪一次编译。 */
        public String fileName(String variant, boolean zh) {
            String c = commit.length() >= 7 ? commit.substring(0, 7) : commit;
            String v = version.isEmpty() ? "custom" : version;
            int dash = v.lastIndexOf("custom-");
            if (dash > 0 && v.length() - dash > 12) v = v.substring(dash + 7);
            return "RadioFoundry-" + variant + (zh ? "-zh" : "") + "-" + c + (v.isEmpty() ? "" : "-" + v) + ".bin";
        }
    }

    public static final class BuildError extends IOException {
        public BuildError(String m) {
            super(m);
        }
    }

    /** 三档名字 → 特征数组；zh 为真时补上中文那三个开关。 */
    public static String[] features(String variant, boolean zh) {
        String[] base = "amateur".equals(variant) ? AMATEUR : "commercial".equals(variant) ? COMMERCIAL : FULL;
        List<String> out = new ArrayList<>();
        for (String f : base) out.add(f);
        if (zh) for (String f : ZH) if (!out.contains(f)) out.add(f);
        java.util.Collections.sort(out);
        return out.toArray(new String[0]);
    }

    public static String variantName(String id) {
        if ("amateur".equals(id)) return "业余版";
        if ("commercial".equals(id)) return "商用版";
        return "完整版";
    }

    // ---------------------------------------------------------------- 网络

    static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "DM32Toolbox/2.7.4 (Android)");
        c.setRequestProperty("Accept", "application/json");
        return c;
    }

    static String readBody(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        InputStream in = null;
        try {
            in = code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
        } catch (IOException ignored) {
        }
        String body = "";
        if (in != null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            body = o.toString("UTF-8");
        }
        if (code / 100 != 2) throw new BuildError(explain(code, body));
        return body;
    }

    /** 把服务器的报错翻成人话：至少要知道是「配置不对」还是「网/服务的问题」。 */
    static String explain(int code, String body) {
        String d = "";
        try {
            Object o = new Remote.Json(body).value();
            if (o instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                d = Remote.str(m, "detail");
            }
        } catch (Exception ignored) {
        }
        if (d.isEmpty()) {
            if (code == 403) return "编译服务器不让这次请求（HTTP 403），过一会儿再试；老是这样就先用「本机已有」或官方网页";
            return "编译服务器回了 HTTP " + code;
        }
        if (d.contains("at least one of CONFIG_FM and CONFIG_DMR")) return "这套配置里 FM 和 DMR 至少要留一样，现在两样都没有";
        if (d.startsWith("unknown feature")) return "这套配置里有这一版还不认识的开关：" + d;
        if (d.startsWith("unknown option")) return "这套配置里有这一版还不认识的选项：" + d;
        if (d.contains("must be a UUID")) return "请求格式不对（id 不是 UUID）";
        return d;
    }

    static String abs(String path) {
        String p = path == null ? "" : path.trim();
        if (p.startsWith("http")) return p;
        if (p.startsWith("/")) return "https://api.radiofoundry.org" + p;
        return API + p;
    }

    static Map<String, Object> obj(String json) throws IOException {
        Object o = new Remote.Json(json).value();
        if (!(o instanceof Map)) throw new BuildError("服务器回的不是 JSON 对象");
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) o;
        return m;
    }

    // ---------------------------------------------------------------- 主流程

    /** 提交 → 排队/编译 → done → 取清单和镜像 → 核大小与 SHA-256。say 可以给 null。 */
    public static Result build(String[] features, Say say) throws IOException {
        StringBuilder arr = new StringBuilder();
        for (String f : features) {
            if (f == null || f.isEmpty()) continue;
            if (arr.length() > 0) arr.append(',');
            arr.append('"').append(f).append('"');
        }
        String body = "{\"board\":\"" + BOARD + "\",\"ref\":\"" + REF + "\",\"features\":[" + arr + "],"
                + "\"options\":{},\"tool\":\"web\",\"tool_version\":\"2.7.4\",\"task\":\"install\","
                + "\"id\":\"" + java.util.UUID.randomUUID() + "\"}";
        if (say != null) say.at("正在把配置交给编译服务器…");

        HttpURLConnection c = open(API + "builds", "POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        byte[] payload = body.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(payload.length);
        Map<String, Object> b;
        try {
            OutputStream o = c.getOutputStream();
            o.write(payload);
            o.close();
            b = obj(readBody(c));
        } finally {
            c.disconnect();
        }

        String id = Remote.str(b, "id");
        if (id.isEmpty()) throw new BuildError("服务器没给编译任务号，没法往下等");
        String status = Remote.str(b, "status");
        int waited = 0;
        while (true) {
            status = Remote.str(b, "status");
            if ("done".equals(status)) break;
            if ("failed".equals(status) || "error".equals(status)) {
                String why = Remote.str(b, "error");
                throw new BuildError("编译失败：" + (why.isEmpty() ? status : explain(0, "{\"detail\":\"" + why.replace("\"", "'") + "\"}")));
            }
            long pos = Remote.num(b, "position");
            if (say != null) {
                if ("queued".equals(status)) say.at(pos > 0 ? "排队中，前面还有 " + pos + " 个任务…" : "排队中…");
                else say.at("正在编译（已等 " + waited + " 秒）…");
            }
            if (waited >= 600) throw new BuildError("等太久了（10 分钟还没编完），换个时间再来");
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                throw new BuildError("被中断了");
            }
            waited += 3;
            HttpURLConnection g = open(API + "builds/" + id, "GET");
            try {
                b = obj(readBody(g));
            } finally {
                g.disconnect();
            }
        }

        String mUrl = abs(Remote.str(b, "manifest"));
        String iUrl = abs(Remote.str(b, "image"));
        if (mUrl.isEmpty() || iUrl.isEmpty()) throw new BuildError("编译完成但没给镜像地址");
        if (say != null) say.at("编好了，取校验清单…");
        Map<String, Object> m = obj(Remote.fetchText(mUrl));
        Object im = m.get("image");
        long size = 0;
        String want = "";
        if (im instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> mm = (Map<String, Object>) im;
            size = Remote.num(mm, "size");
            want = Remote.str(mm, "sha256").toLowerCase();
        }
        final String sizeText = size > 0 ? Firmware.pretty((int) size) : "";
        if (say != null) say.at("下载镜像" + (sizeText.isEmpty() ? "…" : " " + sizeText + "…"));
        byte[] data = Remote.fetch(iUrl, (got, total, what) -> {
            if (say != null) say.at(what + "  " + (total > 0 ? (got * 100 / total) + "%" : Firmware.pretty(got)));
        });
        if (size > 0 && data.length != size) {
            throw new BuildError("镜像大小对不上：清单 " + size + " 字节，下到 " + data.length);
        }
        String got = Remote.sha256(data);
        if (!want.isEmpty() && !want.equals(got)) {
            throw new BuildError("镜像 SHA-256 对不上：清单 " + want.substring(0, 16) + "…，实际 " + got.substring(0, 16) + "…");
        }
        Result r = new Result();
        r.image = data;
        r.version = Remote.str(m, "version");
        r.features = Remote.str(m, "features");
        r.commit = Remote.str(m, "git");
        r.sha256 = got;
        r.buildId = id;
        if (say != null) say.at("下载完成，校验通过（" + Firmware.pretty(data.length) + "）");
        return r;
    }
}
