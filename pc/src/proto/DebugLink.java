package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;

/**
 * 电台跑着固件时的调试链路（docs/spec/debuglink.md）：A5 5A 帧头、命令+序号+长度、CRC-16/CCITT-FALSE。
 * 只用只读命令（VERSION / INFO_CHIP / READ_MEM）加 CPS 的 R 读与 X 写扇区。
 */
public final class DebugLink {
    public static final int SOF1 = 0xA5, SOF2 = 0x5A;
    public static final int CMD_PING = 0x01, CMD_VERSION = 0x02, CMD_VIEW = 0x09,
            CMD_INFO_CHIP = 0x0B, CMD_READ_MEM = 0x0C, CMD_STORAGE = 0x0F,
            CMD_HWOPT = 0x21, CMD_SUPPORT = 0x25, CMD_SATELLITE = 0x26;

    private final Port port;
    private final int timeout;
    private int seq = 0x40;
    public String lastError;

    /** 现在这条线跑多少：115200 起，OpenDMR 提速后是 250k / 375k / 750k。 */
    private int baud = BAUD_BASE;
    /** 最后一次收到字节的时刻：电台确认过的高速，5 秒没请求会自己落回 115200。 */
    private long lastTalk = System.currentTimeMillis();
    /** 连续「没吭声」的次数：干净链路上不每扇区清缓冲（drain 一次就要 150 ms）。 */
    private int fails = 0;

    public DebugLink(Port port, int timeoutMs) { this.port = port; this.timeout = timeoutMs; }

    /** 给外面按「这条链路上的是哪个串口」去查块长缓存用。 */
    public Port port() { return port; }

    public static byte[] frame(int cmd, int seq, byte[] payload) {
        byte[] out = new byte[6 + payload.length + 2];
        out[0] = (byte) SOF1; out[1] = (byte) SOF2;
        out[2] = (byte) cmd; out[3] = (byte) seq;
        out[4] = (byte) payload.length; out[5] = (byte) (payload.length >> 8);
        System.arraycopy(payload, 0, out, 6, payload.length);
        int c = Crc.ccittFalse(out, 2, 4 + payload.length);
        out[6 + payload.length] = (byte) c;
        out[7 + payload.length] = (byte) (c >> 8);
        return out;
    }

    /** 从 buf 里找一条完整且 CRC 正确的帧：返回 {cmd, seq, payload长度}，实际数据另行取。 */
    private static int findFrame(byte[] buf, int[] meta, byte[][] payload) {
        int i = 0;
        while (i + 8 <= buf.length) {
            if ((buf[i] & 0xFF) != SOF1 || (buf[i + 1] & 0xFF) != SOF2) { i++; continue; }
            int n = (buf[i + 4] & 0xFF) | ((buf[i + 5] & 0xFF) << 8);
            int end = i + 6 + n + 2;
            if (end > buf.length) return -1;
            int got = (buf[i + 6 + n] & 0xFF) | ((buf[i + 7 + n] & 0xFF) << 8);
            if (got == Crc.ccittFalse(buf, i + 2, 4 + n)) {
                meta[0] = buf[i + 2] & 0xFF; meta[1] = buf[i + 3] & 0xFF; meta[2] = n; meta[3] = i + 6;
                byte[] p = new byte[n];
                System.arraycopy(buf, i + 6, p, 0, n);
                payload[0] = p;
                return end;
            }
            i++;
        }
        return -1;
    }

    /** 发一条命令等它的回应：cmd|0x80 或 0xFF，序号对上，第一个字节是状态（0 成功）。 */
    public byte[] request(int cmd, byte[] payload) throws FlashError {
        seq = (seq + 1) & 0xFF;
        port.resetInput();
        port.write(frame(cmd, seq, payload));
        long end = System.currentTimeMillis() + timeout;
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        while (System.currentTimeMillis() < end) {
            byte[] chunk = port.readExact(1100, 120);
            if (chunk.length > 0) acc.write(chunk, 0, chunk.length);
            byte[] buf = acc.toByteArray();
            int off = 0;
            while (true) {
                byte[] rest = new byte[buf.length - off];
                System.arraycopy(buf, off, rest, 0, rest.length);
                int[] meta = new int[4];
                byte[][] pl = new byte[1][];
                int used = findFrame(rest, meta, pl);
                if (used < 0) break;
                off += used;
                int rcmd = meta[0], rseq = meta[1];
                if (rseq == seq && (rcmd == (cmd | 0x80) || rcmd == 0xFF)) {
                    byte[] p = pl[0];
                    if (p.length == 0 || p[0] != 0) {
                        lastError = I18n.t("s0662","命令 0x") + Integer.toHexString(cmd) + I18n.t("s0663"," 状态 ")
                                + (p.length == 0 ? "?" : String.valueOf(p[0]));
                        throw new FlashError(lastError);
                    }
                    byte[] out = new byte[p.length - 1];
                    System.arraycopy(p, 1, out, 0, out.length);
                    return out;
                }
            }
        }
        lastError = I18n.t("s0662","命令 0x") + Integer.toHexString(cmd) + I18n.t("s0664"," 没有回应");
        throw new FlashError(lastError);
    }

    public String version() throws FlashError {
        return new String(request(CMD_VERSION, new byte[0]));
    }

    /** INFO_CHIP：idcode u32、flash_kb u16、uid 12 字节。 */
    public String chipUid() throws FlashError {
        byte[] r = request(CMD_INFO_CHIP, new byte[0]);
        if (r.length < 18) return null;
        StringBuilder s = new StringBuilder();
        for (int i = 6; i < 18; i++) s.append(String.format("%02x", r[i]));
        return s.toString();
    }

    public int flashKb() throws FlashError {
        byte[] r = request(CMD_INFO_CHIP, new byte[0]);
        if (r.length < 6) return 0;
        return (r[4] & 0xFF) | ((r[5] & 0xFF) << 8);
    }

    /** READ_MEM 按 1000 字节一段（内部 flash，连老 loader 都读得到）。 */
    public byte[] readMem(int addr, int size) throws FlashError {
        byte[] out = new byte[size];
        int done = 0;
        while (done < size) {
            int n = Math.min(1000, size - done);
            byte[] p = new byte[6];
            int a = addr + done;
            p[0] = (byte) a; p[1] = (byte) (a >> 8); p[2] = (byte) (a >> 16); p[3] = (byte) (a >>> 24);
            p[4] = (byte) n; p[5] = (byte) (n >> 8);
            byte[] r = request(CMD_READ_MEM, p);
            int back = (r.length >= 4) ? ((r[0] & 0xFF) | ((r[1] & 0xFF) << 8) | ((r[2] & 0xFF) << 16) | ((r[3] & 0xFF) << 24)) : -1;
            if (r.length != 4 + n || back != a) {
                throw new FlashError(I18n.t("s0665","READ_MEM 在 0x") + Integer.toHexString(a) + I18n.t("s0666"," 处回的内容不对（") + r.length + I18n.t("s0531"," 字节）"));
            }
            System.arraycopy(r, 4, out, done, n);
            done += n;
        }
        return out;
    }

    /**
     * 这台固件单条读的长度上限是 256 字节（0x0100）：所有「成功」的读请求都不超过它，
     * 4096/32768 这种它一声都不吭。要读大块就自己切成 256 一段，用 cpsReadBig。
     */
    public static final int CPS_MAX = 256;

    // ── 线上的速率：OpenDMR 的 'D' 'S' / 'D' 'Y'，跟电脑端 tools/common/cable_speed.py 同一套 ──
    /** 电台开机时的速率，也是回落的速率。 */
    public static final int BAUD_BASE = 115200;
    /** 电台 UART 时钟 84 MHz / 16：baud = 这个数 / divisor（固件 uart0_divisor()）。 */
    public static final int UART_CLOCK16 = 84000000 / 16;
    /**
     * 自动档依次试的分频：375000 / 250000（官方是 (7, 14, 21) 即 750k/375k/250k）。
     * 750k 这档真机栽过：「写串口失败 rc=-1」，官方注释也写明 CH340 在 375k 以上会丢长回话字节，
     * 所以 App 封顶 375k —— 提速 4 倍够用，稳当优先。
     */
    private static final int[] SPEED_DIVISORS = {14, 21};
    /** 一块最多 1520 字节：固件接收缓冲 1536 减 8 字节头（CABLE_LINK_BUFFER_SIZE），再多就整条丢掉。 */
    static final int CHUNK = 1520;

    public static int divisorOf(int baud) { return (UART_CLOCK16 + baud / 2) / baud; }

    /** 现在这条线的速率。 */
    public int baud() { return baud; }

    /** 提速通过后的速率；115200 = 这条线只跑得起原速。 */
    public interface Check { boolean ok(); }

    /**
     * 试一个速率：按原速发 'D' 'S' + 分频（回 'D' 'S' 1 才算收了）→ 本端切过去 → 在新速率上发 'D' 'Y'
     * （回 'D' 'Y' 才算电台认了）→ 用 check（一次短请求）连测 4 次。任何一步不成，回 115200 并返回 false。
     */
    private boolean setSpeed(int divisor, Check check) {
        if (divisor == divisorOf(baud)) return true;
        if (baud != BAUD_BASE) speedDown();
        if (divisor == divisorOf(BAUD_BASE)) return true;
        boolean asked;
        try { asked = speedAsk(divisor); } catch (Throwable t) { asked = false; }
        if (!asked) return false;
        Loader.sleep(20);
        if (!port.setBaud(UART_CLOCK16 / divisor)) {
            // 本端切不了：电台已经换了，它 0.4 秒没收着 'D' 'Y' 会自己回 115200，等它一下
            Loader.sleep(600);
            try { port.setBaud(BAUD_BASE); } catch (Throwable ignored) { }
            baud = BAUD_BASE;
            return false;
        }
        baud = UART_CLOCK16 / divisor;
        Loader.sleep(50);
        boolean confirmed;
        try { confirmed = speedConfirm(); } catch (Throwable t) { confirmed = false; }
        if (confirmed) {
            boolean allOk = true;
            for (int i = 0; i < 4 && allOk; i++) {
                try { allOk = check.ok(); } catch (Throwable t) { allOk = false; }
            }
            if (allOk) return true;
            speedDown();
            return false;
        }
        port.setBaud(BAUD_BASE);
        baud = BAUD_BASE;
        Loader.sleep(500);   // 没确认的：电台 0.4 秒后自己回 115200
        return false;
    }

    /** auto：从 750k 往下试，第一个两端都稳的就是它；全都不成就 115200。返回实际用的速率。 */
    public int speedUp(Check check) {
        for (int d : SPEED_DIVISORS) if (setSpeed(d, check)) return baud;
        if (baud != BAUD_BASE) speedDown();
        return baud;
    }

    /** 回 115200：先在这个速率上请它回去，再切本端；请不到就等它自己 5 秒后回落。 */
    public void speedDown() {
        if (baud == BAUD_BASE) return;
        boolean asked;
        try { asked = speedAsk(divisorOf(BAUD_BASE)); } catch (Throwable t) { asked = false; }
        Loader.sleep(20);
        try { port.setBaud(BAUD_BASE); } catch (Throwable ignored) { }
        baud = BAUD_BASE;
        Loader.sleep(50);
        boolean back = false;
        try { back = speedConfirm(); } catch (Throwable ignored) { }
        // 请到了却没确认：电台可能还停在高速（它确认过才等 5 秒），等它自己回落
        if (!asked || !back) Loader.sleep(5600);
    }

    /**
     * 电台卡在某个高速上时把它找回来。上一次写到一半断了、这边又一直按 115200 说话，
     * 电台就会一直「收到垃圾字节 → 忙着 → 不到 5 秒静默不回落」，结果谁说话它都不答。
     * 办法：挨个速率（750k/375k/250k）发一条「请回 115200」的 'D' 'S'，谁回了就走谁。
     */
    public boolean recover() {
        if (baud != BAUD_BASE) speedDown();
        int d = divisorOf(BAUD_BASE);
        for (int b : new int[]{750000, 375000, 250000}) {
            try {
                if (!port.setBaud(b)) continue;
                baud = b;
                Loader.sleep(30);
                port.resetInput();
                port.write(new byte[]{0x44, 0x53, (byte) (d >> 8), (byte) d});
                byte[] r = poll(400);
                if (r.length >= 3 && (r[0] & 0xFF) == 0x44 && (r[1] & 0xFF) == 0x53 && (r[2] & 0xFF) == 1) {
                    Loader.sleep(20);
                    port.setBaud(BAUD_BASE);
                    baud = BAUD_BASE;
                    Loader.sleep(50);
                    speedConfirm();
                    return true;
                }
            } catch (Throwable ignored) { }
        }
        try { port.setBaud(BAUD_BASE); } catch (Throwable ignored) { }
        baud = BAUD_BASE;
        return false;
    }

    /** 'D' 'S' + 分频（大端）：原速上问，回 'D' 'S' 1 才算收了。 */
    private boolean speedAsk(int divisor) throws FlashError {
        port.resetInput();
        port.write(new byte[]{0x44, 0x53, (byte) (divisor >> 8), (byte) divisor});
        byte[] r = poll(1000);
        return r.length >= 3 && (r[0] & 0xFF) == 0x44 && (r[1] & 0xFF) == 0x53 && (r[2] & 0xFF) == 1;
    }

    /** 'D' 'Y'：在新速率上确认，回 'D' 'Y' 就保留这个速率。 */
    private boolean speedConfirm() throws FlashError {
        port.resetInput();
        port.write(new byte[]{0x44, 0x59});
        byte[] r = poll(1000);
        return r.length >= 2 && (r[0] & 0xFF) == 0x44 && (r[1] & 0xFF) == 0x59;
    }

    /** 把线上残留的字节读干净：连着几轮没新字节就算干净。写命令前必须先来一下。 */
    public void drain() {
        try {
            port.resetInput();
            long end = System.currentTimeMillis() + 500;
            int quiet = 0;
            while (System.currentTimeMillis() < end) {
                byte[] c = port.readExact(256, 50);
                if (c.length > 0) quiet = 0; else if (++quiet >= 3) return;
            }
        } catch (Throwable ignored) { }
    }

    /**
     * 一次要多少字节都行，内部按 256 切；中途被拒就把已经读到的返回（null = 第一段就被拒）。
     *
     * 关键点：电台有时只把一段的前面几百字节送出来就停了（USB 那头一抖就断）。
     * 老写法是「这段整段丢掉重读」，于是 4 KB 的扇区备份在同一个地址上死循环三次还是失败；
     * 现在改成「回来多少先收多少，接着从断点往下读」，一断就只补几百字节，最后照样凑齐整片。
     */
    public byte[] cpsReadBig(int area, int addr, int len, int tries) throws FlashError {
        byte[] out = new byte[len];
        int done = 0, misses = 0;
        int maxMiss = Math.max(3, tries + 1);
        while (done < len) {
            int n = Math.min(CPS_MAX, len - done);
            byte[] part = cpsReadPart(area, addr + done, n, Math.max(1200, timeout));
            if (part.length == 0) {
                if (++misses >= maxMiss) {
                    if (done == 0) return null;
                    byte[] cut = new byte[done];
                    System.arraycopy(out, 0, cut, 0, done);
                    return cut;
                }
                Loader.sleep(150);
                continue;
            }
            misses = 0;
            int use = Math.min(part.length, n);
            System.arraycopy(part, 0, out, done, use);
            done += use;
        }
        return out;
    }

    /**
     * 只读一次、回多少算多少（0..len），不判长度也不重试 —— 给 cpsReadBig 断点续读用。
     * 拒读（'-'）返回空数组；电台回 ASCII 报错照样抛出去。
     */
    public byte[] cpsReadPart(int area, int addr, int len, int waitMs) throws FlashError {
        port.resetInput();
        byte[] req = new byte[8];
        req[0] = 0x52; req[1] = (byte) area;
        req[2] = (byte) (addr >>> 24); req[3] = (byte) (addr >> 16);
        req[4] = (byte) (addr >> 8); req[5] = (byte) addr;
        req[6] = (byte) (len >> 8); req[7] = (byte) len;
        port.write(req);
        byte[] buf = collect(waitMs);
        if (buf.length == 0) return new byte[0];
        if ((buf[0] & 0xFF) == 0x2D) return new byte[0];
        if (isAsciiLine(buf)) {
            throw new FlashError(I18n.t("s0667","电台回 ") + asciiText(buf) + I18n.t("s0668","（区 ") + area + I18n.t("s0669","、地址 0x")
                    + Integer.toHexString(addr) + I18n.t("s0670","、要 ") + len + I18n.t("s0671"," 字节）：这个区或这段地址它不给读。"));
        }
        if ((buf[0] & 0xFF) != 0x52 || buf.length < 3) return new byte[0];
        int n = ((buf[1] & 0xFF) << 8) | (buf[2] & 0xFF);
        int got = Math.min(n, buf.length - 3);
        if (got <= 0) return new byte[0];
        byte[] out = new byte[got];
        System.arraycopy(buf, 3, out, 0, got);
        return out;
    }

    /** CPS 的 R：52 区 地址(大端 4) 长度(大端 2) → 52 长度(大端 2) 数据；"-" 表示拒绝。null = 拒绝。 */
    public byte[] cpsRead(int area, int addr, int len, int tries) throws FlashError {
        return cpsRead(area, addr, len, tries, timeout);
    }

    /**
     * 同上，但等多久由调用方定：大块读（几十 KB）在 115200 上要好几秒，
     * 用固定 1.5 秒等会把尾巴截掉，回读核对就会假失败。
     */
    public byte[] cpsRead(int area, int addr, int len, int tries, int waitMs) throws FlashError {
        int[] waits = {150, 400, 1200, 3000};
        for (int i = 0; i < tries; i++) {
            if (i > 0) Loader.sleep(waits[Math.min(i, waits.length) - 1]);
            port.resetInput();
            byte[] req = new byte[8];
            req[0] = 0x52; req[1] = (byte) area;
            req[2] = (byte) (addr >>> 24); req[3] = (byte) (addr >> 16); req[4] = (byte) (addr >> 8); req[5] = (byte) addr;
            req[6] = (byte) (len >> 8); req[7] = (byte) len;   // 长度大端，地址也是大端
            port.write(req);
            byte[] buf = collect(waitMs);
            if (buf.length > 0 && (buf[0] & 0xFF) == 0x2D) return null;
            if (buf.length > 0 && isAsciiLine(buf)) {
                throw new FlashError(I18n.t("s0667","电台回 ") + asciiText(buf) + I18n.t("s0668","（区 ") + area + I18n.t("s0669","、地址 0x")
                        + Integer.toHexString(addr) + I18n.t("s0670","、要 ") + len + I18n.t("s0671"," 字节）：这个区或这段地址它不给读。"));
            }
            if (buf.length >= 3 && (buf[0] & 0xFF) == 0x52) {
                int n = ((buf[1] & 0xFF) << 8) | (buf[2] & 0xFF);
                if (buf.length >= 3 + n) {
                    byte[] out = new byte[n];
                    System.arraycopy(buf, 3, out, 0, n);
                    return out;
                }
            }
        }
        throw new FlashError(I18n.t("s0672","CPS 读 0x") + Integer.toHexString(addr) + I18n.t("s0664"," 没有回应"));
    }

    static boolean isAsciiLine(byte[] b) {
        int c = b[0] & 0xFF;
        return c == 0x0D || c == 0x0A || c == 'E' || c == 'X';
    }

    static boolean asciiLineDone(byte[] b) {
        return b.length >= 2 && (b[b.length - 1] & 0xFF) == 0x0A;
    }

    /** 电台的 ASCII 回应（这台固件对不认识的区/地址会回 "EXCEPTION n=0002BCD2"）。 */
    public static String asciiText(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            int c = x & 0xFF;
            if (c == 0x0D || c == 0x0A) { if (sb.length() > 0) break; else continue; }
            if (c < 0x20 || c > 0x7E) break;
            sb.append((char) c);
        }
        return sb.toString().trim();
    }

    private byte[] collect(int ms) {
        long end = System.currentTimeMillis() + ms;
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        while (System.currentTimeMillis() < end) {
            byte[] c = port.readExact(4096, 60);
            if (c.length > 0) {
                acc.write(c, 0, c.length);
                // 已经够长（"-" 或完整一条）就早点返回
                byte[] b = acc.toByteArray();
                if ((b[0] & 0xFF) == 0x2D) return b;
                if (isAsciiLine(b)) { if (asciiLineDone(b)) return b; continue; }
                if (b.length >= 3 && (b[0] & 0xFF) == 0x52) {
                    int n = ((b[1] & 0xFF) << 8) | (b[2] & 0xFF);
                    if (b.length >= 3 + n) return b;
                }
            }
        }
        return acc.toByteArray();
    }

    /** 这一台 CPS 一次最多肯给多少字节（实测出来就记住，整片备份全靠它提速）。 */
    public int chunk = 0;

    /**
     * 试出单条 R 能读多长：从 32 KB 往下试，回的长度和要的一样才算数。
     * 原厂固件封顶 2045，RadioFoundry 系能整段流回来；试不出来就按 256 走。
     */
    public int probeChunk(int area) throws FlashError {
        return probeChunk(area, null);
    }

    /**
     * 同上，但把每个候选的结果交给 note 一句一句说出来。
     * 只有「试多大、回多长、为什么不成」都能看见，才知道这台固件到底卡在哪一档。
     */
    public int probeChunk(int area, java.util.List<String> note) {
        if (chunk > 0) return chunk;
        int[] cand = {32768, 16384, 8192, 4096, 2048, 1024, 512, 256};
        for (int c : cand) {
            long t0 = System.currentTimeMillis();
            try {
                byte[] b = cpsRead(area, 0, c, 1, 1200 + c / 8);
                long ms = System.currentTimeMillis() - t0;
                if (b != null && b.length >= c) {
                    chunk = c;
                    if (note != null) note.add(I18n.t("s0673","试 ") + c + I18n.t("s0674"," → 回来了 ") + b.length + I18n.t("s0675"," 字节，用 ") + ms + " ms");
                    return c;
                }
                if (note != null) note.add(I18n.t("s0673","试 ") + c + I18n.t("s0676"," → 只回了 ") + (b == null ? 0 : b.length) + I18n.t("s0677"," 字节（要 ") + c + "），"
                        + ms + I18n.t("s0678"," ms → 这一档不行"));
            } catch (Throwable t) {
                if (note != null) note.add(I18n.t("s0673","试 ") + c + " → " + (t.getMessage() == null ? t.toString() : t.getMessage())
                        + "，" + (System.currentTimeMillis() - t0) + I18n.t("s0678"," ms → 这一档不行"));
            }
        }
        chunk = 256;
        return 256;
    }

    /**
     * 大块读出来的东西到底可不可信：同一段分别用 chunk 和 512 各读一遍，逐字节比。
     * 相等才敢让整片备份用它——不然「读得飞快但中间错了几百字节」比慢一百倍更糟。
     */
    public boolean chunkMatches(int area, int addr, int len, int chunk, int ref) {
        try {
            byte[] a = new byte[len];
            for (int off = 0; off < len; off += chunk) {
                int n = Math.min(chunk, len - off);
                byte[] p = cpsRead(area, addr + off, n, 2, 1200 + n / 8);
                if (p == null || p.length < n) return false;
                System.arraycopy(p, 0, a, off, n);
            }
            byte[] b = new byte[len];
            for (int off = 0; off < len; off += ref) {
                int n = Math.min(ref, len - off);
                byte[] p = cpsRead(area, addr + off, n, 2, 1200 + n / 8);
                if (p == null || p.length < n) return false;
                System.arraycopy(p, 0, b, off, n);
            }
            return java.util.Arrays.equals(a, b);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 同上，但不试探：直接按给定长度读，读多长算多长（整片备份中途也想调整块大小时用）。 */
    public byte[] readRange(int area, int addr, int len) throws FlashError {
        return cpsRead(area, addr, len, 2, 1200 + len / 8);
    }

    /**
     * 连续整片读用的快路径：不清输入缓冲，只发一条、等一条，回得对不对自己校验。
     * 清缓冲（purgeHwBuffers）每帧都要花十几毫秒，16 MB 读下来就是好几分钟白等。
     * 校验不过（首字节不是 0x52、或长度对不上）就返回 null，让调用方走带清缓冲的慢路径重来——
     * 宁可偶尔慢一次，也不拿错位的数据当备份。
     */
    public byte[] readRangeFast(int area, int addr, int len) {
        try {
            byte[] req = new byte[8];
            req[0] = 0x52; req[1] = (byte) area;
            req[2] = (byte) (addr >>> 24); req[3] = (byte) (addr >> 16);
            req[4] = (byte) (addr >> 8); req[5] = (byte) addr;
            req[6] = (byte) (len >> 8); req[7] = (byte) len;
            port.write(req);
            byte[] b = collect(1200 + len / 8);
            if (b.length >= 3 && (b[0] & 0xFF) == 0x52) {
                int n = ((b[1] & 0xFF) << 8) | (b[2] & 0xFF);
                if (n == len && b.length >= 3 + n) {
                    byte[] out = new byte[n];
                    System.arraycopy(b, 3, out, 0, n);
                    return out;
                }
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 直接发一条写 / 控制命令，返回它认不认（给 C 0 这类"回不给回都在意料内"的命令用）。 */
    public boolean ackFlag(byte[] req) throws FlashError {
        return ack(req);
    }

    /** 上一条写命令停在哪一步（给界面说人话用）。 */
    public String lastStep = "";

    /**
     * 一扇区里只发「和电台现有内容不一样的那几段」—— 官方网页 CPS（cpsWriteParts）就是这么写的：
     * 58 01 扇区 → 每段 58 02 地址 长度 数据（单片 ≤1024）→ 58 03。
     * offs/lens 是相对扇区起点的段表，数据从 src 里取（src 按扇区起点对齐）。
     * 一个扇区重试两次：明拒（回 '-'）等 200 ms、没吭声等 1.5 s，和官方一致。
     */
    public boolean writeRuns(int addr, int[] offs, int[] lens, byte[] src) throws FlashError {
        int sector = addr >>> 12;
        byte[] prep = {0x58, 1, (byte) (sector >> 16), (byte) (sector >> 8), (byte) sector};
        Boolean ready = null;
        String why = "";
        for (int i = 0; i < 2; i++) {
            drain();
            ready = prepAck(prep);
            if (Boolean.TRUE.equals(ready)) break;
            why = Boolean.FALSE.equals(ready) ? "refused" : "noanswer";
            if (i == 0) {
                // 上一轮留下的"待写扇区"先丢掉，再按官方节奏退避后重试
                try { ack(new byte[]{0x58, 3}); } catch (FlashError ignored) { }
                Loader.sleep("refused".equals(why) ? 200 : 1500);
                ready = null;
            }
        }
        if (!Boolean.TRUE.equals(ready)) {
            lastStep = "refused".equals(why)
                    ? I18n.t("s0679","准备扇区 x1（0x") + Integer.toHexString(addr) + I18n.t("s0680","）回 '-'，不让写")
                    : I18n.t("s0679","准备扇区 x1（0x") + Integer.toHexString(addr) + I18n.t("s0681","）没吭声");
            return false;
        }
        for (int i = 0; i < offs.length; i++) {
            int o = offs[i], len = lens[i];
            for (int k = 0; k < len; k += 1024) {
                int n = Math.min(1024, len - k);
                int a = addr + o + k;
                byte[] req = new byte[8 + n];      // 8 字节头 + 数据，别多带尾巴（多一个字节电台会当噪声回 '-'）
                req[0] = 0x58; req[1] = 2;
                req[2] = (byte) (a >>> 24); req[3] = (byte) (a >> 16); req[4] = (byte) (a >> 8); req[5] = (byte) a;
                req[6] = (byte) (n >> 8); req[7] = (byte) n;
                System.arraycopy(src, o + k, req, 8, n);
                try {
                    if (!ack(req)) { lastStep = I18n.t("s0682","送数据 x2（0x") + Integer.toHexString(a) + I18n.t("s0683","）回 '-'"); return false; }
                } catch (FlashError e) {
                    lastStep = I18n.t("s0682","送数据 x2（0x") + Integer.toHexString(a) + I18n.t("s0681","）没吭声"); return false;
                }
            }
        }
        try {
            Boolean ok = commitLong();
            if (Boolean.TRUE.equals(ok)) {
                lastStep = I18n.t("s0684","准备/送数据/提交都通了（只发了 ") + offs.length + I18n.t("s0685"," 段）");
                Loader.sleep(700);      // 电台内部还在擦写，这时候接着问下一个扇区会被它无视
                return true;
            }
            if (ok == null) {
                // 这版固件第一次提交有时要擦扇区，回话慢过半分钟也有过；交给外面的回读判真假
                lastStep = I18n.t("s0686","提交 x3 没吭声（靠回读核对）");
                return true;
            }
            lastStep = I18n.t("s0687","提交 x3 回 '-'（数据没落地）");
            return false;
        } catch (FlashError e) {
            lastStep = I18n.t("s0686","提交 x3 没吭声（靠回读核对）");
            return true;
        }
    }

    /** prepDiag 里上一次「准备扇区」到底认没认（true = 回了 58 01）。 */
    public boolean prepOk;

    /**
     * 带日志的一问一答：发「准备扇区」，把电台回的每个字节、什么时候回的都记下来，最后发一次 58 03 撤掉。
     * 不改电台内容，纯粹为了看清「到底是不吭声还是被拒、拒在第几毫秒」。
     */
    public String prepDiag(int addr, int waitMs) {
        int sector = addr >>> 12;
        byte[] prep = {0x58, 1, (byte) (sector >> 16), (byte) (sector >> 8), (byte) sector};
        StringBuilder sb = new StringBuilder();
        prepOk = false;
        try {
            drain();
            port.resetInput();
            long t0 = System.currentTimeMillis();
            port.write(prep);
            while (System.currentTimeMillis() - t0 < waitMs) {
                byte[] r = port.readExact(8, 60);
                if (r.length == 0) continue;
                sb.append(" +").append(System.currentTimeMillis() - t0).append(I18n.t("s0688","ms 回 ")).append(Loader.hex(r));
                if ((r[0] & 0xFF) == 0x2D) { prepOk = false; break; }
                prepOk = true;
                break;
            }
            if (sb.length() == 0) sb.append(" ").append(waitMs).append(I18n.t("s0689","ms 内一个字都没回"));
            port.resetInput();
            port.write(new byte[]{0x58, 3});
            byte[] c = port.readExact(4, 1500);
            sb.append(I18n.t("s0690","；撤销 ")).append(c.length == 0 ? I18n.t("s0691","没回") : Loader.hex(c));
        } catch (Throwable t) {
            sb.append(I18n.t("s0692"," 出错：")).append(t);
        }
        return sb.toString();
    }

    /**
     * 热身：只问「准备扇区」再撤掉，不落一个字。
     * 上一轮会话没收干净时，这台固件会先不吭声；把会话关一次、串口重开一次再问，多半就通了。
     */
    public boolean probeSector(int addr) {
        int sector = addr >>> 12;
        byte[] prep = {0x58, 1, (byte) (sector >> 16), (byte) (sector >> 8), (byte) sector};
        try {
            drain();
            Boolean r = prepAck(prep);
            if (!Boolean.TRUE.equals(r)) return false;
            port.resetInput();
            port.write(new byte[]{0x58, 3});
            port.readExact(1, 1500);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 提交（58 03）：擦扇区慢的时候回话会拖很久，所以单独给长超时；null = 一直没吭声。 */
    public Boolean commitLong() throws FlashError {
        // 提交要真擦真写，慢的时候一两秒才回；这里给到 15 秒，仍然收不到才算「没吭声」
        port.resetInput();
        port.write(new byte[]{0x58, 3});
        byte[] r = poll(15000);
        if (r.length == 0) return null;
        return (r[0] & 0xFF) == 0x2D ? Boolean.FALSE : Boolean.TRUE;
    }

    /** CPS 的 X：1 准备扇区、2 送数据（每片 ≤1024）、3 提交。一个 4 KB 扇区，扇区外的字节电台自己保留。 */
    public boolean writeSector(int addr, byte[] data) throws FlashError {
        return writeAt(addr >>> 12, addr, data);
    }

    /**
     * 同上，但扇区号最高位置 1：OpenDMR 约定这表示「外部 Flash 的原始地址」，
     * 只收 0x280000–0x68C000（语言槽、字库目录、字库本体）。供字库写入用。
     */
    public boolean writeSectorRaw(int addr, byte[] data) throws FlashError {
        return writeAt(0x800000 | (addr >>> 12), addr, data);
    }

    private boolean writeAt(int sector, int addr, byte[] data) throws FlashError {
        // 电台确认过的高速只留 5 秒。以前这里是「静默超 3 秒就直接落回 115200」，
        // 结果偶发一次重试就把整趟写入拖成慢速。现在先在本速上敲一条 44 4B 续命：
        // 通了就继续高速（宁快不错位，因为这条请求本身就证明链路和电台都在），不通过才降。
        if (baud != BAUD_BASE && System.currentTimeMillis() - lastTalk > 3000) {
            boolean alive;
            try { sectorCrc(addr); alive = true; } catch (Throwable t) { alive = false; }
            if (!alive) speedDown();
        }
        byte[] prep = {0x58, 1, (byte) (sector >> 16), (byte) (sector >> 8), (byte) sector};
        if (fails > 0) drain();   // 上一次没吭声才清缓冲；干净时省下 150 ms/扇区
        Boolean ready = null;
        for (int i = 0; i < 3; i++) {
            ready = prepAck(prep);
            if (ready != null) break;
            // 一声不吭：先把可能留着的"待写扇区"丢掉，再问一次
            lastStep = I18n.t("s0693","准备扇区 x1 没吭声");
            try { ack(new byte[]{0x58, 3}); } catch (FlashError ignored) { }
            Loader.sleep(400);
        }
        if (ready == null) { lastStep = I18n.t("s0679","准备扇区 x1（0x") + Integer.toHexString(addr) + I18n.t("s0681","）没吭声"); return false; }
        if (!ready) { lastStep = I18n.t("s0679","准备扇区 x1（0x") + Integer.toHexString(addr) + I18n.t("s0680","）回 '-'，不让写"); return false; }
        for (int o = 0; o < data.length; o += CHUNK) {
            int n = Math.min(CHUNK, data.length - o);
            int a = addr + o;
            byte[] req = new byte[8 + n];      // 8 字节头 + 数据，别多带尾巴（多一个字节电台会当噪声回 '-'）
            req[0] = 0x58; req[1] = 2;
            req[2] = (byte) (a >>> 24); req[3] = (byte) (a >> 16); req[4] = (byte) (a >> 8); req[5] = (byte) a;
            req[6] = (byte) (n >> 8); req[7] = (byte) n;
            System.arraycopy(data, o, req, 8, n);
            try {
                if (!ackChunk(req, (byte) 2)) { lastStep = I18n.t("s0682","送数据 x2（0x") + Integer.toHexString(a) + I18n.t("s0683","）回 '-'"); return false; }
            } catch (FlashError e) {
                lastStep = I18n.t("s0682","送数据 x2（0x") + Integer.toHexString(a) + I18n.t("s0681","）没吭声"); return false;
            }
        }
        try {
            boolean ok = ack(new byte[]{0x58, 3});
            lastStep = ok ? I18n.t("s0694","准备/送数据/提交都通了") : I18n.t("s0687","提交 x3 回 '-'（数据没落地）");
            return ok;
        } catch (FlashError e) {
            lastStep = I18n.t("s0695","提交 x3 没吭声"); return false;
        }
    }

    /**
     * 扇区 CRC（OpenDMR 的 'D' 'K' + 地址，地址最高位置 1 = 外部 Flash 原始地址）：
     * 回 6 字节 'D' 'K' crc32(大端)。官方 tools/lang/lang_tool.py 就是拿它验每一扇区的。
     */
    public long sectorCrc(int addr) throws FlashError {
        byte[] req = {0x44, 0x4B, (byte) ((addr >>> 24) | 0x80), (byte) (addr >>> 16), (byte) (addr >> 8), (byte) addr};
        port.resetInput();
        port.write(req);
        byte[] r = poll(6000);
        if (r.length < 6) {
            lastStep = I18n.t("s0696","扇区 CRC（0x") + Integer.toHexString(addr) + I18n.t("s0697","）没回全");
            throw new FlashError(I18n.t("s0698","扇区 CRC 没回全（0x") + Integer.toHexString(addr) + I18n.t("s0699","，收到 ") + r.length + I18n.t("s0531"," 字节）"));
        }
        return ((long) (r[2] & 0xFF) << 24) | ((long) (r[3] & 0xFF) << 16)
                | ((long) (r[4] & 0xFF) << 8) | (long) (r[5] & 0xFF);
    }

    /** 'C' 8：让电台重新读一遍语言/字库区（官方工具写完也这么收尾）。回什么都无所谓。 */
    public void reloadLang() {
        try {
            port.resetInput();
            port.write(new byte[]{0x43, 8});
            poll(1500);
        } catch (Throwable ignored) { }
    }

    /** 准备扇区：true = 收了，false = 明确回 '-'，null = 一声不吭（可能收也可能没收）。 */
    // 读回话统一按「一次最多 8 字节、60 毫秒轮询」——实测这套读法在这台 CH340 上最稳，
    // 按字节 readExact(1) 会碰到「电台明明回了、这边一个字节都没收到」的怪现象（2.18.2 真机日志）。
    /**
     * 等一条短回话（命令应答都是 2–6 字节）。
     *
     * 老写法 readExact(8, 60) 要凑够 8 字节才返回：电台只回 2 字节，于是每次都要等满 60 ms 超时。
     * 一个扇区 7 次来回 = 0.43 秒纯等待（占单扇区耗时四成）。现在改成「先读到第一个字节，再把同一批
     * 剩下的抓完」，一次来回 ~8 ms。
     */
    private byte[] poll(int waitMs) {
        long end = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < end) {
            byte[] first = port.readExact(1, 60);
            if (first.length == 0) continue;
            lastTalk = System.currentTimeMillis();
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            acc.write(first, 0, first.length);
            // 同一批字节跟着就到：逐字节抓到断为止（回话最长 6 字节，留余量抓到 8）
            for (int i = 0; i < 7; i++) {
                byte[] more = port.readExact(1, 6);
                if (more.length == 0) break;
                acc.write(more, 0, more.length);
            }
            return acc.toByteArray();
        }
        return new byte[0];
    }

    private Boolean prepAck(byte[] req) throws FlashError {
        port.resetInput();
        port.write(req);
        byte[] r = poll(6000);
        if (r.length == 0) { fails++; return null; }
        fails = 0;
        return (r[0] & 0xFF) == 0x2D ? Boolean.FALSE : Boolean.TRUE;
    }

    /**
     * 看写命令的回应：规范里成功回 2 字节（命令字节 + 子命令），失败回一个 '-'。
     * 两个字节都要收干净，不然第二个字节会跑到下一条回应的头上，后面所有读数都会错位。
     */
    private boolean ack(byte[] req) throws FlashError {
        port.resetInput();
        port.write(req);
        byte[] r = poll(Math.max(6000, timeout));
        if (r.length == 0) {
            fails++;
            throw new FlashError(I18n.t("s0700","CPS 写没有回应（命令 0x") + Integer.toHexString(req[0] & 0xFF) + "，"
                    + req.length + I18n.t("s0701"," 字节）：这版固件这条命令不应答"));
        }
        fails = 0;
        return (r[0] & 0xFF) != 0x2D;
    }

    /**
     * 送数据块的快应答（一扇区 3 块，块间不再清缓冲——purge 一次要几十毫秒，963 个扇区就是好几分钟）。
     * 只认「0x58 + 子命令」两字节：收不齐、或者头不对，就清一遍再补一次；还不行才算没吭声。
     */
    private boolean ackChunk(byte[] req, byte sub) throws FlashError {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (attempt > 0) drain();
            port.write(req);
            byte[] r = poll(Math.max(3000, timeout));
            if (r.length == 0) { fails++; continue; }
            if ((r[0] & 0xFF) == 0x2D) { fails = 0; return false; }
            byte[] two = r.length >= 2 ? r : poll(300);
            if (two.length >= 2) {
                // 正常是 0x58 + 子命令；差一个字节也让过（固件只回了头），缓冲有残渣交给下一次 drain
                fails = 0;
                return (r[0] & 0xFF) == 0x58 || (two[1] & 0xFF) == sub;
            }
            fails++;
        }
        throw new FlashError(I18n.t("s0702","送数据 x2 没有回应（") + req.length + I18n.t("s0531"," 字节）"));
    }

    /**
     * OpenGD77 / OpenDMR 这一族的码表写：57 地址(大端 4) 长度(大端 2) 数据 → 1 字节应答。
     * 实测这台 OpenDMR v0.12.8-zh 对原厂那套 58（准备扇区/送数据/提交）一声不吭，
     * 所以写码表先走这条；58 留着给原厂系。
     */
    public boolean cpsWriteMem(int addr, byte[] data) throws FlashError {
        byte[] req = new byte[7 + data.length];
        req[0] = 0x57;
        req[1] = (byte) (addr >>> 24); req[2] = (byte) (addr >> 16);
        req[3] = (byte) (addr >> 8); req[4] = (byte) addr;
        req[5] = (byte) (data.length >> 8); req[6] = (byte) data.length;
        System.arraycopy(data, 0, req, 7, data.length);
        return ack(req);
    }

    /**
     * 'C' 0：进编程态。RadioFoundry 这一族（中文优化版、HK6B、NXDN-P25 这些 fork 也算）只有先进过
     * 这一步，'C' 6 0 才真的重启；没进就只回一个 '-' 什么也不做（固件里记一笔 reboots_ignored）。
     * 回任意一个字节就算进去了。
     */
    public boolean cpsOpen() throws FlashError {
        port.resetInput();
        port.write(new byte[]{0x43, 0});
        long end = System.currentTimeMillis() + 800;
        while (System.currentTimeMillis() < end) {
            byte[] r = port.readExact(1, 100);
            if (r.length > 0) return true;
        }
        return false;
    }

    /**
     * 探活：读区 1 地址 0 的 4 个字节，能读回来就说明固件在跑。
     * 「回了一个 '-'」不等于它重启了（RadioFoundry 系会先回 '-' 再判断要不要重启），所以发完命令要靠这个看它到底停没停。
     */
    public boolean alive(int ms) {
        try {
            port.resetInput();
            port.write(new byte[]{0x52, 1, 0, 0, 0, 0, 0, 4});
            byte[] b = collect(ms);
            return b.length >= 7 && (b[0] & 0xFF) == 0x52;
        } catch (FlashError e) {
            return false;
        }
    }

    /**
     * 让电台自己重启：'C' 5 关 CPS 屏 → 'C' 6 0（存设置 → 回 '-' → 约 500 ms 后整机复位）。
     * 回任何一个字节就算固件收下了，但 RadioFoundry 系没进编程态时也照回 '-'，所以调用方要再用 alive() 确认。
     */
    public boolean cpsRestart() throws FlashError {
        // 只发两条：'C' 5 关掉 CPS 屏，'C' 6 0 存设置并重启。
        // 中间绝对不能再发 'C' 0（进编程态）：固件的 CPS 屏收到 close 以后要静默 2 秒才真的关
        // （cps_screen.c 的 CLOSE_DELAY_MS），多发一个字节就把这 2 秒重新计时，
        // 屏幕就一直挂在「CPS / Reading」上——看起来就是「还在编程界面，没回到正常收发」。
        cpsClose();
        Loader.sleep(300);
        port.resetInput();
        port.write(new byte[]{0x43, 6, 0});
        long end = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < end) {
            byte[] r = port.readExact(1, 120);
            if (r.length > 0) return true;
        }
        return false;
    }

    /**
     * RadioFoundry 这一族要真重启，顺序是 'C' 0（进编程态）→ 'C' 5（关 CPS 屏）→ 静默 2.1 秒 → 'C' 6 0。
     * 少了第一步，固件只回一个 '-' 就去干别的了（reboots_ignored 记一笔），电台根本不复位；
     * 而 'C' 6 0 又不能在 close 之后立刻发，否则那 2 秒静默被重新计时，屏幕会一直挂在「CPS」上。
     */
    public boolean cpsRestartProgrammed() throws FlashError {
        try { cpsOpen(); } catch (Throwable ignored) { }
        cpsClose();
        Loader.sleep(2100);
        port.resetInput();
        port.write(new byte[]{0x43, 6, 0});
        long end = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < end) {
            byte[] r = port.readExact(1, 120);
            if (r.length > 0) return true;
        }
        return false;
    }

    /**
     * 只当心跳用：发 'C' 5（关 CPS 屏）。固件对任何 'C' 都回 '-'，收到就说明电台在跑；
     * 绝对不能拿读码表（'R'）当心跳——固件的 CPS 屏是「收到第一笔码表数据就打开」
     * （cps_screen.c 的 cps_screen_transfer），用读码表探活会把屏重新打开，
     * 于是重启完了屏又挂回「CPS / Reading」，人看到的就是「还在编程界面」。
     */
    public boolean touch(int ms) {
        try {
            port.resetInput();
            port.write(new byte[]{0x43, 5});
            byte[] b = collect(ms);
            return b.length >= 1;
        } catch (FlashError e) {
            return false;
        }
    }

    public void cpsClose() {
        try {
            port.resetInput();
            port.write(new byte[]{0x43, 5});
            port.readExact(1, 500);
        } catch (FlashError ignored) { }
    }
}
