package com.dm32.toolbox;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;

/** 内置固件库 + 镜像文件的规矩（厂商外壳的 256 字节头剥掉、ELF 拒收、开头的空白拒收）。 */
public final class Firmware {

    public static final class Entry {
        public final String id, name, asset, note;
        public Entry(String id, String name, String asset, String note) {
            this.id = id; this.name = name; this.asset = asset; this.note = note;
        }
    }

    /**
     * App 只自带官方原厂这一份。别的来源（HK6B、RadioFoundry / OpenDMR、中文优化 dm32-zh、
     * NXDN-P25-DM32、WaveX）一律走「在线下载 / 官方网页 / 手动导入」，不占 APK 体积，
     * 也不会替你决定刷哪家。清单见 assets/firmware/catalog.json。
     */
    public static final Entry[] CATALOG = {
            new Entry("stock", "官方原厂 v1.01.048", "firmware/stock-1.01.048.bin",
                    "宝锋原厂，唯一自带的一份。刷回它就是完全出厂状态。"),
    };

    public static Entry byId(String id) {
        for (Entry e : CATALOG) if (e.id.equals(id)) return e;
        return null;
    }

    public static byte[] loadAsset(Context ctx, Entry e) throws IOException {
        if (e.asset == null) throw new IOException(e.name + " 没有内置镜像");
        InputStream in = ctx.getAssets().open(e.asset);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    public static final int FILE_HEADER = 0x100;

    /**
     * 厂商固件文件（前 256 字节是外观头：型号串开头、0xFD 处 "END"）剥成裸应用镜像。
     * 返回 {镜像, "vendor"|"raw"}；不合规就抛，绝不把半个文件写进去。
     */
    public static Object[] unwrap(byte[] data, Loader.Model model) throws FlashError {
        if (data == null || data.length == 0) throw new FlashError("文件是空的");
        byte[] magic = model.magic.getBytes();
        boolean hasMagic = data.length > magic.length;
        for (int i = 0; hasMagic && i < magic.length; i++) if (data[i] != magic[i]) hasMagic = false;
        if (hasMagic) {
            if (data.length <= FILE_HEADER
                    || data[FILE_HEADER - 3] != 'E' || data[FILE_HEADER - 2] != 'N' || data[FILE_HEADER - 1] != 'D') {
                throw new FlashError("开头是 " + model.magic + " 但 0xFD 处没有 END：文件坏了");
            }
            byte[] raw = new byte[data.length - FILE_HEADER];
            System.arraycopy(data, FILE_HEADER, raw, 0, raw.length);
            return new Object[]{raw, "vendor"};
        }
        if (data.length > 3 && data[0] == 0x7F && data[1] == 'E' && data[2] == 'L' && data[3] == 'F') {
            throw new FlashError("这是 ELF 文件，要的是 .bin");
        }
        if (data.length > 3 && data[0] == 'B' && data[1] == 'F' && data[2] == 'U') {
            throw new FlashError("这是别的宝锋版本外壳（BFU…），不是 " + model.magic);
        }
        return new Object[]{data, "raw"};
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

    public static String pretty(int bytes) {
        if (bytes >= 1024 * 1024) return String.format("%.1f MB", bytes / 1048576.0);
        if (bytes >= 1024) return String.format("%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    // ---------------------------------------------------------------- 镜像认亲
    // 一个 .bin 到底是哪一族，直接在里面找各家签名串。找到第一个就算——顺序按特异性排，
    // RadioFoundry 的镜像里也有 OpenGD77 字样，所以它必须排在 OpenDMR 前面。
    public static final class Ident {
        public final String key, label, note;
        public Ident(String key, String label, String note) {
            this.key = key; this.label = label; this.note = note;
        }
        public String line() { return label + "  —— " + note; }
    }

    // 顺序就是优先级：特异串在前。注意 dm32-zh、HK6B、NXDN-P25-DM32 都是基于 RadioFoundry 做的
    // 定制构建，镜像里一样有 "RadioFoundry"/"rfoundry" 字样，所以它们必须排在 RadioFoundry 前面，
    // 否则几个镜像会被认成同一族。
    static final String[][] SIGNS = {
            {"hk6b", "HK6B（RadioFoundry 的 fork）", "第三方构建，原厂+开放固件混合布局", "HK6B-RadioFoundry-DM32UV"},
            {"zh", "中文优化（dm32-zh，基于 RadioFoundry）", "中文界面 + 卫星表，布局仍是开放固件那一套", "DM32-ZH", "dm32-zh"},
            {"nxdn", "NXDN-P25-DM32（RadioFoundry 的 fork）", "码表仍按 RadioFoundry 那套，多出 NXDN / P25 / P25 集群", "DM32-NXDN-P25"},
            // WaveX 排在 OpenDMR 前面：WaveX 镜像里可能带 OpenDMR 字样，而它的 WXC1 / ABCD 帧是独一份的
            {"wavex", "WaveX", "ABCD 帧，自己的 48 扇区信道区（WXC1）", "WXC1", "WaveRadio", "WAVEX", "WaveX"},
            {"opendmr", "OpenDMR 系", "区域 9 机型信息，OpenGD77 码表，基址 0", "va3bpf/OpenDMR", "OpenDMR", "opendmr"},
            // DM32Mayhem 也是 RadioFoundry 树上的 fork，镜像里同样有 RadioFoundry 字样，必须排在它前面
            {"mayhem", "DM32Mayhem", "App 网格（SAME / OOK / MDC-1200 / P25 CC / APRS / RTTY）+ 开机确认码；码表仍是 RadioFoundry 那套（基址 0x700000），这份镜像不含 DMR 语音编解码", "DM32Mayhem"},
            {"radiofoundry", "RadioFoundry", "调试链路 A5 5A，开放固件码表，基址 0x700000", "RadioFoundry/RadioFoundry", "rfoundry-debug", "The RadioFoundry Authors"},
            {"stock", "原厂 / 宝锋系", "原厂 CPS 布局（0x12 频道页）", "BFUV32", "BaoFeng"},
    };

    /**
     * 认这个镜像属于哪一族；认不出返回 null（照刷，只是提醒一句）。
     * 按 SIGNS 顺序取第一个命中的族（特异串在前），但会顺手数一遍其它族有没有也命中——
     * 有就写进 note，让人知道这不是「百分百只有一个答案」。
     */
    public static Ident identify(byte[] data) {
        if (data == null || data.length < 64) return null;
        String[] first = null;
        java.util.List<String> also = new java.util.ArrayList<>();
        for (String[] row : SIGNS) {
            boolean hit = false;
            for (int i = 3; i < row.length && !hit; i++) if (indexOf(data, row[i]) >= 0) hit = true;
            if (!hit) continue;
            if (first == null) first = row;
            else also.add(row[1]);
        }
        if (first == null) return null;
        String note = first[2];
        if (!also.isEmpty()) {
            StringBuilder s = new StringBuilder();
            for (String a : also) {
                if (s.length() > 0) s.append("、");
                s.append(a);
            }
            note = note + "（镜像里还带 " + s + " 的标识，按先命中的这一族算）";
        }
        return new Ident(first[0], first[1], note);
    }

    /** 内置固件按目录 id 直接给结论，不用扫。 */
    public static Ident identOfCatalog(String id) {
        for (String[] row : SIGNS) if (row[0].equals(id)) return new Ident(row[0], row[1], row[2]);
        return null;
    }

    static int indexOf(byte[] hay, String needle) {
        byte[] n = needle.getBytes();
        outer:
        for (int i = 0; i + n.length <= hay.length; i++) {
            for (int j = 0; j < n.length; j++) if (hay[i + j] != n[j]) continue outer;
            return i;
        }
        return -1;
    }

}
