package com.dm32.toolbox;

/**
 * 开机画面（RadioFoundry 系 / 中文优化版的「在线换图」，调试命令 0x29）。
 *
 * 图画在 0x29 里按槽位存：槽 0 = 开机画面，槽 1 = 桌面壁纸。像素一律 120×160（屏幕 240×320 的一半，
 * 固件放大一倍画），三种格式：
 *   format 1 = 4 级灰度、2 bp，4800 字节；
 *   format 2 = 4 色壁纸、2 bp，4800 字节 + 6 字节调色板（索引 0 固定是主题底色，所以只送后 3 个）；
 *   format 3 = 8 色开机画、3 bp，7200 字节 + 16 字节调色板 = 7216 字节。
 * 命令体（调试链路 A5 5A 帧）：{op, slot, 参数…}
 *   INFO[0]：{op=0, slot} → 9 字节 {format, u32 句柄, u32 crc}
 *   READ[1]：{op=1, slot, 句柄(4), 偏移 u16, 长度 u16} → 数据
 *   BEGIN[2]：{op=2, slot} → 4 字节 token
 *   APPEND[3]：{op=3, slot, token(4), 偏移 u16, 数据}
 *   COMMIT[4]：{op=4, slot, token(4), crc32(全幅)}
 *   CLEAR[5]：{op=5, slot}
 */
public final class Artwork {
    public static final int CMD = 0x29;
    public static final int OP_INFO = 0, OP_READ = 1, OP_BEGIN = 2, OP_APPEND = 3, OP_COMMIT = 4, OP_CLEAR = 5;

    public static final int W = 120, H = 160;
    public static final int CORE = W * H / 4;            // 4800：2 bp 的字节数，也是两种格式的「核心」长度
    public static final int WALL_BYTES = CORE + 6;        // 4806
    public static final int PIX3 = W * H * 3 / 8;              // 7200：3 bp 的像素字节数
    public static final int BOOT_BYTES = PIX3 + 16;            // 7216（7200 像素 + 8 个 565 调色板）

    public static final int SLOT_BOOT = 0, SLOT_WALL = 1;
    private static final int CHUNK = 56;

    private Artwork() { }

    public static final class Info {
        public int format, handle, crc;

        public String text() {
            if (format == 1) return "灰度画面";
            if (format == 2) return "彩色壁纸";
            if (format == 3) return "彩色画面";
            return "空（没设过）";
        }
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    /** 问槽位里现在是什么：9 字节 {format, 句柄 u32, crc u32}。 */
    public static Info info(DebugLink dl, int slot) throws FlashError {
        byte[] r = dl.request(CMD, new byte[]{(byte) OP_INFO, (byte) slot});
        if (r.length < 9) throw new FlashError("0x29 回的话看不懂（" + r.length + " 字节）");
        Info i = new Info();
        i.format = r[0] & 0xFF;
        i.handle = u32(r, 1);
        i.crc = u32(r, 5);
        return i;
    }

    /** 读回来整幅图；空槽返回 null。 */
    public static byte[] read(DebugLink dl, int slot) throws FlashError {
        Info in = info(dl, slot);
        if (in.format == 0) return null;
        int len = in.format == 3 ? BOOT_BYTES : in.format == 2 ? WALL_BYTES : CORE;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (out.size() < len) {
            int off = out.size();
            int n = Math.min(512, len - off);
            byte[] req = new byte[]{(byte) OP_READ, (byte) slot,
                    (byte) in.handle, (byte) (in.handle >> 8), (byte) (in.handle >> 16), (byte) (in.handle >> 24),
                    (byte) off, (byte) (off >> 8), (byte) n, (byte) (n >> 8)};
            byte[] part = dl.request(CMD, req);
            if (part.length == 0) break;
            out.write(part, 0, Math.min(part.length, n));
            if (part.length < n) break;
        }
        return out.toByteArray();
    }

    /** 整幅写进去：BEGIN → APPEND… → COMMIT，写完回读比对。对不上抛出来。 */
    public static byte[] write(DebugLink dl, int slot, byte[] art) throws FlashError {
        byte[] tok = dl.request(CMD, new byte[]{(byte) OP_BEGIN, (byte) slot});
        if (tok.length < 4) throw new FlashError("0x29 没给写入令牌（固件可能不支持在线换图）");
        int token = u32(tok, 0);
        if (token == 0) throw new FlashError("0x29 给的写入令牌是 0，这一版固件不收图");
        for (int off = 0; off < art.length; off += CHUNK) {
            int n = Math.min(CHUNK, art.length - off);
            byte[] req = new byte[8 + n];
            req[0] = (byte) OP_APPEND; req[1] = (byte) slot;
            req[2] = (byte) token; req[3] = (byte) (token >> 8);
            req[4] = (byte) (token >> 16); req[5] = (byte) (token >> 24);
            req[6] = (byte) off; req[7] = (byte) (off >> 8);
            System.arraycopy(art, off, req, 8, n);
            dl.request(CMD, req);
        }
        int c = crc32(art);
        dl.request(CMD, new byte[]{(byte) OP_COMMIT, (byte) slot,
                (byte) token, (byte) (token >> 8), (byte) (token >> 16), (byte) (token >> 24),
                (byte) c, (byte) (c >> 8), (byte) (c >> 16), (byte) (c >> 24)});
        byte[] back = read(dl, slot);
        if (back == null || back.length != art.length) throw new FlashError("写完读回来长度不对，图可能没落地");
        for (int i = 0; i < art.length; i++) {
            if (back[i] != art[i]) throw new FlashError("写完读回来第 " + i + " 字节对不上（0x"
                    + Integer.toHexString(back[i] & 0xFF) + " ≠ 0x" + Integer.toHexString(art[i] & 0xFF) + "）");
        }
        return back;
    }

    /** 清掉一个槽（开机画面回到固件自带的那张）。 */
    public static void clear(DebugLink dl, int slot) throws FlashError {
        dl.request(CMD, new byte[]{(byte) OP_CLEAR, (byte) slot});
        Info in = info(dl, slot);
        if (in.format != 0) throw new FlashError("清完它还报有图（format " + in.format + "），固件没清掉");
    }

    // ---------------------------------------------------------------- 图片处理

    /** 把任意大小的 ARGB 图片铺成 120×160：按比例缩到刚好盖住，居中裁。 */
    public static int[] fit(int[] src, int sw, int sh) {
        int[] out = new int[W * H];
        double scale = Math.max((double) W / sw, (double) H / sh);
        double ox = (sw * scale - W) / 2.0, oy = (sh * scale - H) / 2.0;
        for (int y = 0; y < H; y++) {
            int sy = (int) ((y + oy) / scale);
            if (sy < 0) sy = 0; else if (sy >= sh) sy = sh - 1;
            for (int x = 0; x < W; x++) {
                int sx = (int) ((x + ox) / scale);
                if (sx < 0) sx = 0; else if (sx >= sw) sx = sw - 1;
                out[y * W + x] = src[sy * sw + sx];
            }
        }
        return out;
    }

    /** 8 色开机画（format 3）：3 bp + 16 字节调色板。 */
    public static byte[] packBoot(int[] argb) {
        int[][] pal = palette(argb, 8);
        byte[] out = new byte[BOOT_BYTES];
        for (int i = 0; i < 8; i++) {
            int c = rgb565(pal[i]);
            out[PIX3 + i * 2] = (byte) c;
            out[PIX3 + i * 2 + 1] = (byte) (c >> 8);
        }
        for (int i = 0; i < 8; i++) pal[i] = unpack565(rgb565(pal[i]));
        for (int p = 0; p < W * H; p++) {
            int idx = nearest(pal, argb[p]);
            int bit = p * 3, by = bit >> 3, used = bit & 7;
            int word = idx << (16 - used - 3);
            out[by] |= (byte) (word >>> 8);
            if (used + 3 > 8) out[by + 1] |= (byte) (word & 255);
        }
        return out;
    }

    /** 4 级灰度（format 1）：2 bp，4800 字节。 */
    public static byte[] packGrey(int[] argb) {
        byte[] out = new byte[CORE];
        for (int p = 0; p < W * H; p++) {
            int c = argb[p];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            int y = (r * 54 + g * 183 + b * 19) / 256;
            int level = Math.round(y * 3 / 255f);
            out[p >> 2] |= (byte) (level << (6 - (p & 3) * 2));
        }
        return out;
    }

    /** 0x29 读回来的原始字节 → 120×160 ARGB（认 format 3 的 8 色和 format 1 的 4 级灰度）。 */
    public static int[] decodeBoot(byte[] art) {
        if (art == null) return null;
        int[] out = new int[W * H];
        if (art.length >= BOOT_BYTES) {
            int[][] pal = new int[8][];
            for (int i = 0; i < 8; i++) {
                int v = (art[PIX3 + i * 2] & 0xFF) | ((art[PIX3 + i * 2 + 1] & 0xFF) << 8);
                pal[i] = unpack565(v);
            }
            for (int p = 0; p < W * H; p++) {
                int bit = p * 3, by = bit >> 3, used = bit & 7;
                int v = (art[by] & 0xFF) << 8;
                if (by + 1 < PIX3) v |= art[by + 1] & 0xFF;
                int idx = (v >> (16 - used - 3)) & 7;
                int[] c = pal[idx];
                out[p] = 0xFF000000 | (c[0] << 16) | (c[1] << 8) | c[2];
            }
            return out;
        }
        if (art.length >= CORE) {
            for (int p = 0; p < W * H; p++) {
                int level = (art[p >> 2] >> (6 - (p & 3) * 2)) & 3;
                int g = level * 85;
                out[p] = 0xFF000000 | (g << 16) | (g << 8) | g;
            }
            return out;
        }
        return null;
    }

    // ---------------------------------------------------------------- 240×320、16 色（OpenDMR 的开机画面块）

    public static final int BW = 240, BH = 320;
    /** 32 字节调色板（16 × RGB565 小端）+ 38400 字节 4 bp（高半字节在前），和固件 boot_screen.c 一致 */
    public static final int BMP4_BYTES = 32 + BW * BH / 2;   // 38432

    /** 把任意大小的 ARGB 图铺成 240×320：按比例缩到刚好盖住，居中裁。 */
    public static int[] fitBig(int[] src, int sw, int sh) {
        int[] out = new int[BW * BH];
        double scale = Math.max((double) BW / sw, (double) BH / sh);
        double ox = (sw * scale - BW) / 2.0, oy = (sh * scale - BH) / 2.0;
        for (int y = 0; y < BH; y++) {
            int sy = (int) ((y + oy) / scale);
            if (sy < 0) sy = 0; else if (sy >= sh) sy = sh - 1;
            for (int x = 0; x < BW; x++) {
                int sx = (int) ((x + ox) / scale);
                if (sx < 0) sx = 0; else if (sx >= sw) sx = sw - 1;
                out[y * BW + x] = src[sy * sw + sx];
            }
        }
        return out;
    }

    /** 240×320 ARGB → 38432 字节：16 色调色板（RGB565）+ 4 bp 像素（高半字节在前）。 */
    public static byte[] packBmp4(int[] argb) {
        int[][] pal = palette(argb, 16);
        byte[] out = new byte[BMP4_BYTES];
        for (int i = 0; i < 16; i++) {
            int c = rgb565(pal[i]);
            out[i * 2] = (byte) c;
            out[i * 2 + 1] = (byte) (c >> 8);
        }
        for (int i = 0; i < 16; i++) pal[i] = unpack565(rgb565(pal[i]));
        for (int p = 0; p < BW * BH; p += 2) {
            int a = nearest(pal, argb[p]);
            int b = nearest(pal, argb[p + 1]);
            out[32 + (p >> 1)] = (byte) ((a << 4) | b);
        }
        return out;
    }

    /** 38432 字节 → 240×320 ARGB；调色板全 0xFF（没设过）返回 null。 */
    public static int[] unpackBmp4(byte[] img) {
        if (img == null || img.length < BMP4_BYTES) return null;
        int[][] pal = new int[16][];
        boolean blank = true;
        for (int i = 0; i < 16; i++) {
            int v = (img[i * 2] & 0xFF) | ((img[i * 2 + 1] & 0xFF) << 8);
            if (v != 0xFFFF) blank = false;
            pal[i] = unpack565(v);
        }
        if (blank) return null;
        int[] out = new int[BW * BH];
        for (int p = 0; p < BW * BH; p += 2) {
            int byteAt = img[32 + (p >> 1)] & 0xFF;
            int[] c0 = pal[byteAt >> 4], c1 = pal[byteAt & 0xF];
            out[p] = 0xFF000000 | (c0[0] << 16) | (c0[1] << 8) | c0[2];
            out[p + 1] = 0xFF000000 | (c1[0] << 16) | (c1[1] << 8) | c1[2];
        }
        return out;
    }

    private static int rgb565(int[] c) {
        return ((c[0] >> 3) << 11) | ((c[1] >> 2) << 5) | (c[2] >> 3);
    }

    private static int[] unpack565(int v) {
        return new int[]{(int) ((v >> 11) * 255 / 31), (int) ((v >> 5 & 63) * 255 / 63), (int) ((v & 31) * 255 / 31)};
    }

    /** 和网页那一套一样：先放一个黑，再一轮轮挑「离现有调色板最远」的颜色，最后 6 遍 k-means 收一收。 */
    private static int[][] palette(int[] argb, int colors) {
        int[][] pal = new int[colors][];
        pal[0] = new int[]{0, 0, 0};
        for (int n = 1; n < colors; n++) {
            int best = -1, bd = -1;
            int sr = 0, sg = 0, sb = 0;
            for (int p = 0; p < argb.length; p++) {
                int c = argb[p];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int d = dist2(pal, n, r, g, b);
                if (d > bd) { bd = d; best = p; sr = r; sg = g; sb = b; }
            }
            pal[n] = best < 0 ? new int[]{0, 0, 0} : new int[]{sr, sg, sb};
        }
        long[] cr = new long[colors], cg = new long[colors], cb = new long[colors], cn = new long[colors];
        for (int pass = 0; pass < 6; pass++) {
            java.util.Arrays.fill(cr, 0); java.util.Arrays.fill(cg, 0);
            java.util.Arrays.fill(cb, 0); java.util.Arrays.fill(cn, 0);
            for (int p = 0; p < argb.length; p++) {
                int c = argb[p];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int i = nearest(pal, c);
                cr[i] += r; cg[i] += g; cb[i] += b; cn[i]++;
            }
            for (int i = 0; i < colors; i++) {
                if (cn[i] == 0) continue;
                pal[i] = new int[]{(int) Math.round((double) cr[i] / cn[i]),
                        (int) Math.round((double) cg[i] / cn[i]), (int) Math.round((double) cb[i] / cn[i])};
            }
        }
        return pal;
    }

    private static int dist2(int[][] pal, int n, int r, int g, int b) {
        int d = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            int dr = r - pal[i][0], dg = g - pal[i][1], db = b - pal[i][2];
            int v = 2 * dr * dr + 4 * dg * dg + db * db;
            if (v < d) d = v;
        }
        return d;
    }

    private static int nearest(int[][] pal, int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int best = 0, bd = Integer.MAX_VALUE;
        for (int i = 0; i < pal.length; i++) {
            int dr = r - pal[i][0], dg = g - pal[i][1], db = b - pal[i][2];
            int d = 2 * dr * dr + 4 * dg * dg + db * db;
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    public static int crc32(byte[] b) {
        int c = 0xFFFFFFFF;
        for (byte x : b) {
            c ^= (x & 0xFF);
            for (int k = 0; k < 8; k++) c = (c >>> 1) ^ ((c & 1) != 0 ? 0xEDB88320 : 0);
        }
        return ~c;
    }
}
