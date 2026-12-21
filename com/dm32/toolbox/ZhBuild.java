package com.dm32.toolbox;

import java.io.IOException;

/**
 * DM32 中文优化版（BI1BIF）的在线清单与镜像下载。
 *
 * 它官方网页（bi1bif.github.io/dm32-zh/zh/flash）走的是同一份 data/site.json：
 *   dm32_release  = 普通版 {version, path, size, sha256}
 *   dm32_satellite= 卫星版 {version, path, size, sha256}
 * 镜像路径相对站点根，下载后核字节数 + SHA-256 再交给刷写。
 */
public final class ZhBuild {
    public static final String SITE = "https://bi1bif.github.io/dm32-zh/";
    public static final String INDEX = SITE + "data/site.json";

    public static final String MODE_NORMAL = "normal", MODE_SAT = "satellite";

    public static final class Info {
        public String version = "", path = "", sha = "";
        public long size = 0;
        public boolean sat;

        public String modeName() { return sat ? "卫星版" : "普通版"; }

        public String url() { return SITE + path; }
    }

    private ZhBuild() { }

    public static String modeName(String mode) {
        return MODE_SAT.equals(mode) ? "卫星版" : "普通版";
    }

    /** 读官方清单，拿某一档的最新版本。 */
    public static Info latest(String mode) throws IOException {
        String json = Remote.fetchText(INDEX, 12000, 25000);
        boolean sat = MODE_SAT.equals(mode);
        int at = json.indexOf(sat ? "\"dm32_satellite\"" : "\"dm32_release\"");
        if (at < 0) throw new IOException("清单里没有 " + (sat ? "dm32_satellite" : "dm32_release") + " 这一段");
        int open = json.indexOf('{', at);
        int close = json.indexOf('}', open);
        if (open < 0 || close < 0) throw new IOException("清单这一段不是对象");
        String body = json.substring(open, close + 1);
        Info in = new Info();
        in.sat = sat;
        in.version = str(body, "version");
        in.path = str(body, "path");
        in.sha = str(body, "sha256").toLowerCase(java.util.Locale.US);
        String sz = str(body, "size");
        try { in.size = Long.parseLong(sz); } catch (Exception ignored) { }
        if (in.path.isEmpty()) in.path = sat ? "downloads/dm32-zh-satellite.bin" : "downloads/dm32-zh-artwork.bin";
        if (in.size <= 0) throw new IOException("清单里没给镜像大小");
        if (in.sha.length() != 64) throw new IOException("清单里的 SHA-256 不像 SHA-256：" + in.sha);
        return in;
    }

    /** 下回来并核对：大小、SHA-256 都对才返回。 */
    public static byte[] download(Info in, Remote.Progress cb) throws IOException {
        byte[] img = Remote.fetch(in.url(), cb);
        if (img.length != in.size) {
            throw new IOException("下回来 " + img.length + " 字节，清单说 " + in.size + " 字节");
        }
        String sha = Firmware.sha256(img);
        if (!sha.equalsIgnoreCase(in.sha)) {
            throw new IOException("SHA-256 对不上：下回来 " + sha.substring(0, 16) + "…，清单说 " + in.sha.substring(0, 16) + "…");
        }
        return img;
    }

    private static String str(String body, String key) {
        int i = body.indexOf("\"" + key + "\"");
        if (i < 0) return "";
        int c = body.indexOf(':', i);
        if (c < 0) return "";
        int k = c + 1;
        while (k < body.length() && (body.charAt(k) == ' ' || body.charAt(k) == '\n'
                || body.charAt(k) == '\r' || body.charAt(k) == '\t')) k++;
        if (k < body.length() && body.charAt(k) == '"') {
            int q2 = body.indexOf('"', k + 1);
            return q2 < 0 ? "" : body.substring(k + 1, q2);
        }
        StringBuilder sb = new StringBuilder();
        for (; k < body.length(); k++) {
            char ch = body.charAt(k);
            if (ch >= '0' && ch <= '9') sb.append(ch);
            else if (sb.length() > 0) break;
        }
        return sb.toString();
    }
}
