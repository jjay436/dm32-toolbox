package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.zip.CRC32;

/**
 * HR_C7000 芯片自带的串行 boot ROM 通道（RadioFoundry 网页刷写器的 stub.js / hardware-dm32.md 13.3 移植）。
 *
 * 这条路和 flash 里存着什么完全无关：SoC 一上电，片内 ROM 先跑，它主动在串口上打招呼。
 *   1) 电台关机 → 插线 → 开机（不按键）：ROM 发 02 24 00 03
 *   2) 主机必须在约 48 ms 内回 02 14 00 03（回晚了 ROM 就放弃、直接启动 flash 里的固件，发 00 xx 00 03 那种地址帧）
 *   3) 之后按 256 字节一块、用命令 0x18 把 RAM stub 装进 SRAM，0x1B 从 load 地址启动
 *   4) stub 回 "C7STUB"，之后按 02 操作码 长度(2) 校验 03 的帧办事：读扇区、算 CRC、写扇区、软复位
 *
 * 和原厂更新模式（0x52）的区别：那条是 flash 里的厂商 loader，只能写不能读、零件坏了就没法用；
 * 这条在硅片里，两片 flash 都能读写，是唯一能救砖的通道。
 *
 * 已知门槛：CH340 这类线常常赶不上 48 ms 的窗口（官方推荐 FTDI / CP210x / PL2303），
 * 所以这里带「慢线模式」：开机前就不停地重复回 02 14 00 03，让应答早就在路上。
 */
public final class RomLoader {

    // ---- boot ROM 的四帧（4 字节，无负载） ----
    static final byte[] ROM_HELLO = {0x02, 0x24, 0x00, 0x03};   // 电台 → 主机：我在这儿
    static final byte[] ROM_REPLY = {0x02, 0x14, 0x00, 0x03};   // 主机 → 电台：收到，我来装程序
    static final byte[] ROM_ACK = {0x02, 0x05, 0x00, 0x03};     // 电台 → 主机：这块收下了
    static final byte[] ROM_NAK = {0x02, 0x0A, 0x00, 0x03};     // 电台 → 主机：这块不对

    static final int ROM_BLOCK = 256;
    static final int ROM_REPEAT_MS = 30;        // 慢线模式：每 30 ms 回一次
    static final int LOAD_ADDR = 0x10000;       // stub 装到 SRAM 哪里（0x10000，离运行地址 0x30000 不重叠）
    static final int SRAM_LO = 0x10000, SRAM_HI = 0x58000;

    // ---- stub 的帧：02 操作码 长(2) 校验 03 负载 ----
    static final int OK = 0x05, BADSUM = 0x0A, BADOP = 0x0B, SPITIMEOUT = 0x0C, TOOLONG = 0x0E, NOWEL = 0x0F;
    static final int OP_HELLO = 0x01, OP_PEEK = 0x02, OP_POKE = 0x03, OP_SPI = 0x05,
            OP_SUMS = 0x07, OP_READ = 0x09, OP_CONFIG = 0x0D, OP_WRITE = 0x0E;

    static final int PROGMEM = 0x04000000;      // 程序 flash（SSI 控制器基址）
    static final int DATAMEM = 0x140A0000;      // 数据 flash（片选 18）
    static final int DATA_CS = 18;
    static final int SECTOR = 4096;

    static final int TIMER2_VALUE = 0x14000018;
    static final int QUAD_ENABLE = 0x1100005C, LCSFC_BAUDR = 0x11000030, SYS_SOFT_RSTN = 0x11000000;
    static final int WDT_LOCK = 0x14010000, WDT_EN = 0x14010010, WDT_KEY = 0x5ADA7200;
    static final int CRASH_SOFT_MARK = 0x18007EF4, CRASH_BOOT_SOFT = 0x54464F53;

    // DM-32UV 的板级参数（flash-boards.json 的 c7000.boards.dm32.stub_board）
    static final int BOARD_ID = 1, BOARD_LATCH = 255, BOARD_KEY = 255, LED_RED = 33, LED_GREEN = 32;

    public interface Listener {
        void log(String line);

        /** done/total：装 stub 的块数，或写 flash 的扇区数 */
        void progress(int done, int total);

        boolean cancelled();
    }

    private final Port port;
    private final Listener cb;
    /** 读回来还没解析的字节（回帧可能和下一帧粘在一起，不能读一次就丢） */
    private final ByteArrayOutputStream rx = new ByteArrayOutputStream();
    private boolean echo;           // 线把发出去的东西回显回来
    private int version;
    private int maxPayload;
    private boolean v6;             // stub 带板级参数块（支持 CONFIG）
    private int stubBoard, stubFlags;
    private boolean configured;
    private int writeVersion = 7;   // 有 WRITE(0x0E) 的版本；低版本只能走 SPI 逐条

    public RomLoader(Port port, Listener cb) {
        this.port = port;
        this.cb = cb;
    }

    public int version() { return version; }

    // ================================================================ 一、等打招呼 + 装 stub

    /**
     * 一直听到 boot ROM 打招呼为止。
     * slow=true 用慢线模式：从一开始就不停地回 02 14 00 03（ROM 会扔掉打招呼之前收到的），
     * 这样 48 ms 的窗口再慢也总有应答在路上。要求开始这一刻电台是关着的。
     */
    public void listen(int seconds, boolean slow) throws FlashError {
        port.resetInput();
        rx.reset();
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + seconds * 1000L;
        boolean seen = false;
        int logged = 0;
        byte[] tail = new byte[0];
        while (System.currentTimeMillis() < end && !cb.cancelled()) {
            if (slow) {
                try { port.write(ROM_REPLY); } catch (FlashError ignored) { }
            }
            byte[] chunk = port.readExact(64, slow ? 26 : 40);
            if (chunk.length > 0) {
                acc.write(chunk, 0, chunk.length);
                if (!slow && logged < 8) {          // 静听阶段：听到什么就记什么
                    logged++;
                    cb.log("听到 " + chunk.length + " 字节：" + hexHead(chunk, 16));
                }
            }
            byte[] b = acc.toByteArray();
            int at = indexOf(b, ROM_HELLO);
            if (at >= 0) {
                seen = true;
                break;
            }
            // ROM 放弃等待时会发一个 00 xx 00 03 的启动地址帧：说明问候没赶上，主机回应答太晚
            if (signOff(b)) {
                tail = b;
                Loader.sleep(120);
                byte[] more = port.readExact(64, 60);
                if (more.length > 0) acc.write(more, 0, more.length);
                throw new FlashError("boot ROM 打过招呼，但没等到应答就自己启动固件了（收到 " + hex(tail)
                        + "）。这一版是「晚了一拍」：多半是线太慢或过了 USB 集线器。"
                        + "再试一次，或者换 FTDI / CP210x / PL2303 的线（CH340 常常赶不上这 48 毫秒）。");
            }
            if (b.length > 96) {          // 只留尾巴，别越攒越大
                byte[] keep = new byte[64];
                System.arraycopy(b, b.length - 64, keep, 0, 64);
                acc.reset();
                acc.write(keep, 0, 64);
            }
        }
        if (!seen) {
            byte[] heard = acc.toByteArray();
            if (heard.length > 0) {
                cb.log("这 " + seconds + " 秒里线上来了 " + heard.length + " 字节：" + hexHead(heard, 24)
                        + (heard.length > 24 ? " …" : "") + "（不是 boot ROM 的 02 24 00 03）");
            }
            throw new FlashError("等了 " + seconds + " 秒，boot ROM 没打招呼。"
                    + "顺序要对：电台先关掉 → 关机状态下把线插到底 → 再开机，开机时一个键都别按。"
                    + "（按了 PTT+SK1 进的是厂商更新模式，那条路不打招呼。）");
        }
        cb.log("boot ROM 打招呼了");
        if (slow) {
            // 慢线模式：打招呼之前发的应答 ROM 全扔掉，所以看见问候之后还要再补发一阵（官方是 150 ms）
            long until = System.currentTimeMillis() + 220;
            while (System.currentTimeMillis() < until) {
                port.write(ROM_REPLY);
                port.readExact(64, 25);
            }
        } else {
            port.write(ROM_REPLY);
        }
        Loader.sleep(50);
        // 收掉应答之后 ROM 可能回的话：回显（线在打环）或者 NAK（慢线模式下多发的应答被它拒了）
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        for (int quiet = 0; quiet < 30; quiet++) {
            byte[] r = port.readExact(64, 20);
            if (r.length == 0) { if (quiet > 3) break; continue; }
            reply.write(r, 0, r.length);
            quiet = 0;
        }
        byte[] rp = reply.toByteArray();
        if (indexOf(rp, ROM_REPLY) >= 0) {
            echo = true;
            cb.log("这根线会回显（发出去的字节又回来了），已经忽略");
        }
        if (signOff(rp)) {
            throw new FlashError("应答比 ROM 的耐心晚到了：它已经启动固件（收到 " + hex(rp) + "）。"
                    + "换一根 FTDI / CP210x / PL2303 的线，或者别过集线器。");
        }
        if (rp.length > 0) cb.log("应答之后线上还有：" + hex(rp));
    }

    /** 把 stub 按 256 字节一块装进 SRAM，然后从 load 地址启动，等它回 "C7STUB"。 */
    public void loadStub(byte[] stub) throws FlashError {
        if (stub == null || stub.length == 0) throw new FlashError("stub 镜像是空的");
        if (LOAD_ADDR < SRAM_LO || LOAD_ADDR + stub.length > SRAM_HI) {
            throw new FlashError("stub（" + stub.length + " 字节）放不进 SRAM 0x10000..0x58000");
        }
        int blocks = (stub.length + ROM_BLOCK - 1) / ROM_BLOCK;
        cb.log("装 stub：" + stub.length + " 字节，" + blocks + " 块");
        for (int i = 0; i < blocks; i++) {
            if (cb.cancelled()) throw new FlashError("已取消（电台还停在 boot ROM 里，关掉再开就恢复）");
            byte[] payload = new byte[8 + ROM_BLOCK];
            putBe32(payload, 0, LOAD_ADDR + i * ROM_BLOCK);
            payload[4] = 0; payload[5] = 0; payload[6] = 0; payload[7] = 0x40;
            for (int k = 0; k < ROM_BLOCK; k++) {
                int off = i * ROM_BLOCK + k;
                payload[8 + k] = off < stub.length ? stub[off] : (byte) 0xFF;
            }
            byte[] frame = romCmd(0x18, payload);
            boolean ok = false;
            String last = "没回应";
            for (int attempt = 0; attempt < 3 && !ok; attempt++) {
                port.resetInput();
                port.write(frame);
                byte[] got = romWait(frame, 1000);
                if (got == null) ok = true;
                else last = got.length == 0 ? "没回应" : hex(got);
                if (!ok && attempt < 2) cb.log("第 " + i + " 块没被确认（" + last + "），重发");
            }
            if (!ok) throw new FlashError("第 " + i + " 块没被确认（" + last + "）。"
                    + "boot ROM 这条路没走通，换线或改用厂商更新模式。");
            cb.progress(i + 1, blocks);
        }
        port.resetInput();
        byte[] go = romCmd(0x1B, be32(LOAD_ADDR));
        port.write(go);
        byte[] got = romWait(go, 1000);
        if (got != null) {
            throw new FlashError("启动命令没被确认（" + (got.length == 0 ? "没回应" : hex(got)) + "）");
        }
        helloWithin(3000);
    }

    private void helloWithin(int ms) throws FlashError {
        long end = System.currentTimeMillis() + ms;
        for (;;) {
            try {
                hello();
                return;
            } catch (FlashError e) {
                if (System.currentTimeMillis() > end) {
                    throw new FlashError("stub 启动了但不说话：" + e.getMessage()
                            + "。把电台关掉再开一次，重新走一遍。");
                }
                Loader.sleep(120);
            }
        }
    }

    /** 一条龙：等 ROM → 回应答 → 装 stub → 启动 → 打招呼。 */
    public void enter(byte[] stub, int seconds) throws FlashError {
        listen(seconds, true);
        loadStub(stub);
    }

    // ================================================================ 二、stub 的帧

    /** HELLO(0x01)：版本、最大负载、板级参数块。 */
    public void hello() throws FlashError {
        byte[] r = request(OP_HELLO, new byte[0], 1000, 0);
        if (r.length < 7 || !new String(r, 0, 6).equals("C7STUB")) {
            throw new FlashError("stub 的招呼不对：" + hex(r));
        }
        version = r[6] & 0xFF;
        maxPayload = ((r[7] & 0xFF) << 8) | (r[8] & 0xFF);
        v6 = r.length >= 43 && version >= 6;
        if (v6) {
            stubBoard = r[17] & 0xFF;
            stubFlags = r[18] & 0xFF;
        }
        configured = false;
        cb.log("stub v" + version + " 在跑（最大负载 " + maxPayload + " 字节）");
    }

    /** 时钟（APB，boot ROM 下是 24 MHz）+ 板级参数。写了才允许动 flash。 */
    public void configure() throws FlashError {
        if (!v6) {
            cb.log("这版 stub 没有板级参数块，跳过 CONFIG（写之前的保护靠驱动自己）");
            return;
        }
        if (stubBoard == BOARD_ID && stubFlags == 0) {
            configured = true;
            return;
        }
        int hz = timerHz(300);
        if (hz < 1000000 || hz > 400000000) {
            throw new FlashError("量出来的时钟不像话（" + hz + " Hz），不敢配置，也就不写 flash");
        }
        int round = Math.round(hz / 1000000f) * 1000000;
        byte[] p = new byte[16];
        putBe32(p, 0, round);
        putBe32(p, 4, round);
        p[8] = (byte) BOARD_LATCH;
        p[9] = (byte) BOARD_KEY;
        p[10] = (byte) LED_RED;
        p[11] = (byte) LED_GREEN;
        p[12] = (byte) BOARD_ID;
        p[13] = 0;              // nand = false
        p[14] = 3;
        p[15] = 0;
        request(OP_CONFIG, p, 1500, 3);
        hello();
        if (stubBoard != BOARD_ID || stubFlags != 0) {
            throw new FlashError("stub 没吃下板级参数（板 " + stubBoard + "，标志 " + stubFlags + "）：什么也没写");
        }
        configured = true;
        cb.log("板级参数已确认（板 " + BOARD_ID + "，时钟 " + (round / 1000000) + " MHz）");
    }

    /** 程序 flash 的 JEDEC ID：芯片不答话（ff/00）说明片选或线不对。 */
    public String checkId() throws FlashError {
        byte[] id = spi(PROGMEM, -1, new byte[]{(byte) 0x9F}, 3);
        StringBuilder s = new StringBuilder();
        boolean blank = true, zero = true;
        for (byte b : id) {
            s.append(String.format("%02X", b & 0xFF));
            if ((b & 0xFF) != 0xFF) blank = false;
            if ((b & 0xFF) != 0) zero = false;
        }
        if (blank || zero) throw new FlashError("程序 flash 不答话（ID " + s + "）：片选或线不对，一个字节都没写");
        return s.toString();
    }

    // ================================================================ 三、读 / 校验 / 写

    /** 让电台自己算 CRC：返回每个扇区的 {crc, blank}，数据不过线。 */
    public int[][] sums(int addr, int count) throws FlashError {
        byte[] p = new byte[12];
        putBe32(p, 0, PROGMEM);
        p[4] = 1; p[5] = 0;
        putBe32(p, 6, addr);
        putBe16(p, 10, count);
        byte[] r = request(OP_SUMS, p, 1000 + count * 150, 3);
        if (r.length != count * 5) throw new FlashError("扇区 CRC 的长度不对（" + r.length + "，应为 " + (count * 5) + "）");
        int[][] out = new int[count][2];
        for (int i = 0; i < count; i++) {
            out[i][0] = u32be(r, i * 5);
            out[i][1] = r[i * 5 + 4] & 0xFF;
        }
        return out;
    }

    /** 读一段程序区（压缩关掉，逐扇区校验 CRC，不对就整段重来）。 */
    public byte[] readProgram(int start, int len) throws FlashError {
        if (start % SECTOR != 0 || len % SECTOR != 0) throw new FlashError("读的起止要按 4 KB 对齐");
        byte[] out = new byte[len];
        int done = 0;
        while (done < len) {
            int count = Math.min(8, (len - done) / SECTOR);
            int addr = start + done;
            byte[] p = new byte[12];
            putBe32(p, 0, PROGMEM);
            p[4] = 1; p[5] = 0;
            putBe32(p, 6, addr);
            p[8] = (byte) count;
            p[9] = 0;                        // 不压缩
            port.resetInput();
            rx.reset();
            port.write(stubFrame(OP_READ, p, 0, p.length));
            for (int i = 0; i < count; i++) {
                int[] h = readFrame(i == 0 ? 3000 : 1500);
                if (h[0] != OK) throw new FlashError("读 0x" + Integer.toHexString(addr).toUpperCase() + "：stub 回状态 " + h[0]);
                byte[] body = readBody(h[1]);
                if (body.length < 7) throw new FlashError("扇区记录不完整");
                int crc = u32be(body, 0);
                int method = body[4] & 0xFF;
                int n = ((body[5] & 0xFF) << 8) | (body[6] & 0xFF);
                if (body.length != 7 + n) throw new FlashError("扇区记录长度不对");
                byte[] sec = new byte[SECTOR];
                if (method == 2) {
                    for (int k = 0; k < SECTOR; k++) sec[k] = (byte) 0xFF;
                } else if (method == 0 && n == SECTOR) {
                    System.arraycopy(body, 7, sec, 0, SECTOR);
                } else {
                    throw new FlashError("stub 用了没实现的压缩方式（" + method + "）");
                }
                if (crc32(sec) != crc) throw new FlashError("0x" + Integer.toHexString(addr + i * 4096).toUpperCase() + " 读回来的 CRC 不对");
                System.arraycopy(sec, 0, out, done + i * SECTOR, SECTOR);
            }
            done += count * SECTOR;
            cb.progress(done, len);
        }
        return out;
    }

    /**
     * 写程序区：先按 CRC 找出不一样的扇区，只写它们；每写一个立刻回读校验，最多三次；
     * 应用区第一个扇区（0xC000，固件的入口）留到最后写，这样中途断电电台也不会只剩半个入口；
     * 最后把整段再过一遍 CRC。
     */
    public int writeProgram(byte[] data, int start, int appStart, int appEnd) throws FlashError {
        if (data == null || data.length == 0 || data.length % SECTOR != 0) {
            throw new FlashError("写入的数据要按 4 KB 对齐");
        }
        if (start < appStart || start + data.length > appEnd) {
            throw new FlashError("拒绝写应用区（0x" + Integer.toHexString(appStart).toUpperCase()
                    + "..0x" + Integer.toHexString(appEnd).toUpperCase() + "）以外的地方");
        }
        if (v6 && !configured) throw new FlashError("板级参数没确认，拒绝写 flash");
        cb.log("程序 flash ID " + checkId());

        int sectors = data.length / SECTOR;
        boolean[] todo = new boolean[sectors];
        int n = 0;
        for (int base = 0; base < sectors; base += 16) {
            int count = Math.min(16, sectors - base);
            int[][] s = sums(start + base * SECTOR, count);
            for (int i = 0; i < count; i++) {
                byte[] sec = new byte[SECTOR];
                System.arraycopy(data, (base + i) * SECTOR, sec, 0, SECTOR);
                if (s[i][0] != crc32(sec)) { todo[base + i] = true; n++; }
            }
        }
        cb.log(sectors + " 个扇区里 " + n + " 个和电台上的不一样");
        if (n == 0) {
            cb.log("电台上的内容已经和这份镜像一致，一个扇区都没写");
            return 0;
        }

        int written = 0, done = 0;
        for (int i = 0; i < sectors; i++) {
            if (!todo[i] || start + i * SECTOR == appStart) continue;
            if (cb.cancelled()) throw new FlashError("已取消（已经写了 " + written + " 个扇区，重刷会接着写）");
            writeOne(start + i * SECTOR, data, i);
            written++;
            done++;
            cb.progress(done, n);
        }
        if (todo[0] && start == appStart) {
            writeOne(start, data, 0);
            written++;
            cb.progress(n, n);
        }

        int bad = 0;
        for (int base = 0; base < sectors; base += 16) {
            int count = Math.min(16, sectors - base);
            int[][] s = sums(start + base * SECTOR, count);
            for (int i = 0; i < count; i++) {
                byte[] sec = new byte[SECTOR];
                System.arraycopy(data, (base + i) * SECTOR, sec, 0, SECTOR);
                if (s[i][0] != crc32(sec)) bad++;
            }
        }
        if (bad > 0) throw new FlashError("写完复查还有 " + bad + " 个扇区不一样：再刷一次会补上");
        cb.log("全部扇区与镜像一致");
        return written;
    }

    private void writeOne(int addr, byte[] data, int index) throws FlashError {
        byte[] sec = new byte[SECTOR];
        System.arraycopy(data, index * SECTOR, sec, 0, SECTOR);
        boolean blank = true;
        for (byte b : sec) if (b != (byte) 0xFF) { blank = false; break; }
        if (version < writeVersion) {
            throw new FlashError("这版 stub（v" + version + "）没有整扇区写入命令，需要 v" + writeVersion + " 以上");
        }
        byte[] p = new byte[10 + (blank ? 0 : SECTOR)];
        putBe32(p, 0, PROGMEM);
        p[4] = 1; p[5] = 0;
        putBe32(p, 6, addr);
        if (!blank) System.arraycopy(sec, 0, p, 10, SECTOR);
        int want = crc32(sec);
        for (int attempt = 1; attempt <= 3; attempt++) {
            int timeout = 4000 + (p.length * 10 * 1000) / 115200;
            byte[] r = request(OP_WRITE, p, timeout, 1);
            if (r.length != 4) throw new FlashError("写 0x" + Integer.toHexString(addr).toUpperCase() + "：回的字节数不对（" + r.length + "）");
            if (u32be(r, 0) == want) return;
            cb.log("0x" + Integer.toHexString(addr).toUpperCase() + " 回读不一致，再写一次（第 " + attempt + "/3 次）");
        }
        throw new FlashError("0x" + Integer.toHexString(addr).toUpperCase() + " 写了三次回读还是不对");
    }

    // ================================================================ 四、收尾

    /** 软复位：看门狗关掉、XIP 关掉、清重启原因，然后拉 SYS_SOFT_RSTN，让 ROM 重新从 flash 启动固件。 */
    public void resetChip() {
        try {
            poke(CRASH_SOFT_MARK, le32(CRASH_BOOT_SOFT));
            poke(WDT_LOCK, le32(WDT_KEY));
            poke(WDT_EN, le32(0));
            poke(WDT_LOCK, le32(0));
            poke(QUAD_ENABLE, le32(0));
            poke(LCSFC_BAUDR, le32(4));
            byte[] p = new byte[8];
            putBe32(p, 0, SYS_SOFT_RSTN);
            System.arraycopy(le32(0), 0, p, 4, 4);
            port.resetInput();
            port.write(stubFrame(OP_POKE, p, 0, p.length));
            Loader.sleep(300);
            cb.log("已让电台软复位，正常的话它这会儿已经启动新固件了");
        } catch (Throwable t) {
            cb.log("软复位没发出去（" + t.getMessage() + "）：把电台关掉再开就行，内容已经写好了");
        }
    }

    private int timerHz(int spanMs) throws FlashError {
        long t0 = System.currentTimeMillis();
        int v0 = u32le(request(OP_PEEK, peekPayload(TIMER2_VALUE, 4), 1000, 3), 0);
        Loader.sleep(spanMs);
        long t1 = System.currentTimeMillis();
        int v1 = u32le(request(OP_PEEK, peekPayload(TIMER2_VALUE, 4), 1000, 3), 0);
        long d = ((v0 - v1) & 0xFFFFFFFFL);
        long ms = Math.max(1, t1 - t0);
        return (int) Math.round(d * 1000.0 / ms);
    }

    private void poke(int addr, byte[] data) throws FlashError {
        byte[] p = new byte[4 + data.length];
        putBe32(p, 0, addr);
        System.arraycopy(data, 0, p, 4, data.length);
        request(OP_POKE, p, 1000, 2);
    }

    private static byte[] peekPayload(int addr, int n) {
        byte[] p = new byte[6];
        putBe32(p, 0, addr);
        putBe16(p, 4, n);
        return p;
    }

    /** 一次 SPI 交换。cs < 0 表示不用额外片选。 */
    private byte[] spi(int base, int cs, byte[] tx, int rxLen) throws FlashError {
        int memArgs = cs >= 0 ? 3 : 1;
        byte[] p = new byte[4 + 2 + 2 + 2 + tx.length];
        putBe32(p, 0, base);
        p[4] = (byte) memArgs;
        p[5] = (byte) (cs >= 0 ? cs : 0);
        putBe16(p, 6, tx.length);
        putBe16(p, 8, rxLen);
        System.arraycopy(tx, 0, p, 10, tx.length);
        byte[] r = request(OP_SPI, p, 2000, 3);
        if (r.length != rxLen) throw new FlashError("SPI 回来的字节数不对（" + r.length + "，应为 " + rxLen + "）");
        return r;
    }

    // ================================================================ 五、底层帧

    private byte[] request(int op, byte[] payload, int timeout, int retries) throws FlashError {
        String why = "";
        for (int attempt = 0; attempt <= retries; attempt++) {
            port.resetInput();
            rx.reset();
            port.write(stubFrame(op, payload, 0, payload.length));
            try {
                int[] h = readFrame(timeout);
                byte[] body = readBody(h[1]);
                int status = h[0];
                if (status == OK) return body;
                if (status == BADSUM) why = "电台说请求校验错";
                else if (status == NOWEL) throw new FlashError("写使能没生效：flash 被写保护了？");
                else if (status == SPITIMEOUT) throw new FlashError("flash 擦/写超时");
                else throw new FlashError("stub 拒绝操作 0x" + Integer.toHexString(op) + "（状态 0x" + Integer.toHexString(status) + "）");
            } catch (FlashError e) {
                why = e.getMessage();
                if (e.getMessage() != null && e.getMessage().startsWith("stub 拒绝")) throw e;
            }
            if (attempt < retries) {
                cb.log("操作 0x" + Integer.toHexString(op) + "：" + why + "，重发（" + (attempt + 1) + "/" + retries + "）");
                Loader.sleep(20);
            }
        }
        throw new FlashError("操作 0x" + Integer.toHexString(op) + " 试了 " + (retries + 1) + " 次都没成（" + why + "）");
    }

    /** 读到一帧头：{状态, 负载长度}；负载用 readBody 取（可能已经在缓冲里了）。 */
    private int[] readFrame(int timeout) throws FlashError {
        long end = System.currentTimeMillis() + timeout;
        for (;;) {
            byte[] b = rx.toByteArray();
            boolean needMore = false;
            for (int i = 0; i + 6 <= b.length; i++) {
                if (b[i] != 0x02 || b[i + 5] != 0x03) continue;
                int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                if (len > 9000) continue;
                if (b.length < i + 6 + len) { needMore = true; break; }
                int sum = 0;
                for (int k = 0; k < len; k++) sum += b[i + 6 + k] & 0xFF;
                if ((sum & 0xFF) != (b[i + 4] & 0xFF)) continue;
                int status = b[i + 1] & 0xFF;
                rxDrop(i + 6);
                return new int[]{status, len};
            }
            if (needMore) { rxFill(50); continue; }
            if (System.currentTimeMillis() > end) throw new FlashError("没等到干净的回帧");
            rxFill(50);
        }
    }

    private byte[] readBody(int len) throws FlashError {
        long end = System.currentTimeMillis() + 500 + len;
        while (rx.size() < len) {
            if (System.currentTimeMillis() > end) {
                throw new FlashError("回帧的负载短了（" + rx.size() + "/" + len + "）");
            }
            rxFill(50);
        }
        byte[] all = rx.toByteArray();
        byte[] out = new byte[len];
        System.arraycopy(all, 0, out, 0, len);
        rxDrop(len);
        return out;
    }

    private boolean rxFill(int ms) {
        byte[] c = port.readExact(128, ms);
        if (c.length == 0) return false;
        rx.write(c, 0, c.length);
        return true;
    }

    private void rxDrop(int n) {
        byte[] b = rx.toByteArray();
        rx.reset();
        if (b.length > n) rx.write(b, n, b.length - n);
    }

    /**
     * 等 boot ROM 确认一帧：返回 null = 收到 ACK；否则返回它说的别的字节（空数组 = 什么都没听到）。
     */
    private byte[] romWait(byte[] sent, int timeout) {
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < end) {
            byte[] c = port.readExact(64, 30);
            if (c.length > 0) acc.write(c, 0, c.length);
            byte[] b = acc.toByteArray();
            // 线在打环：开头是发出去那一帧的原样拷贝，扔掉
            if (b.length >= sent.length && startsWith(b, sent)) {
                byte[] rest = new byte[b.length - sent.length];
                System.arraycopy(b, sent.length, rest, 0, rest.length);
                acc.reset();
                acc.write(rest, 0, rest.length);
                if (!echo) { echo = true; cb.log("这根线会回显，回显已忽略"); }
                continue;
            }
            if (indexOf(b, ROM_ACK) >= 0) return null;
            if (indexOf(b, ROM_NAK) >= 0) return new byte[]{(byte) 0x0A};
            if (signOff(b)) return b;
        }
        return acc.toByteArray();
    }

    static byte[] romCmd(int op, byte[] payload) {
        byte[] out = new byte[4 + payload.length];
        out[0] = 0x02;
        out[1] = (byte) op;
        out[2] = (byte) sum8(payload, 0, payload.length);
        out[3] = 0x03;
        System.arraycopy(payload, 0, out, 4, payload.length);
        return out;
    }

    static byte[] stubFrame(int op, byte[] payload, int off, int len) {
        byte[] out = new byte[6 + len];
        out[0] = 0x02;
        out[1] = (byte) op;
        out[2] = (byte) (len >> 8);
        out[3] = (byte) len;
        out[4] = (byte) sum8(payload, off, len);
        out[5] = 0x03;
        System.arraycopy(payload, off, out, 6, len);
        return out;
    }

    static int sum8(byte[] b, int off, int len) {
        int s = 0;
        for (int i = 0; i < len; i++) s += b[off + i] & 0xFF;
        return s & 0xFF;
    }

    /** ROM 放弃等待时发的启动地址帧：00 xx 00 03（0x0300xxxx，256 字节对齐）。 */
    static boolean signOff(byte[] b) {
        for (int i = 0; i + 4 <= b.length; i++) {
            if (b[i] == 0x00 && b[i + 3] == 0x03 && ((b[i + 1] | b[i + 2]) != 0)) return true;
        }
        return false;
    }

    static int indexOf(byte[] h, byte[] n) {
        outer:
        for (int i = 0; i + n.length <= h.length; i++) {
            for (int k = 0; k < n.length; k++) if (h[i + k] != n[k]) continue outer;
            return i;
        }
        return -1;
    }

    static boolean startsWith(byte[] h, byte[] n) {
        if (h.length < n.length) return false;
        for (int i = 0; i < n.length; i++) if (h[i] != n[i]) return false;
        return true;
    }

    static void putBe32(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >> 16); b[o + 2] = (byte) (v >> 8); b[o + 3] = (byte) v;
    }

    static void putBe16(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 8); b[o + 1] = (byte) v;
    }

    static byte[] be32(int v) { byte[] b = new byte[4]; putBe32(b, 0, v); return b; }

    static byte[] le32(int v) {
        return new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)};
    }

    static int u32be(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    static int u32le(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    static int crc32(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b, 0, b.length);
        return (int) c.getValue();
    }

    static String hexHead(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, b.length); i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02X", b[i]));
        }
        return sb.toString();
    }

    static String hex(byte[] b) {
        if (b == null || b.length == 0) return "（空）";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < 20; i++) s.append(String.format("%02X ", b[i] & 0xFF));
        return s.toString().trim();
    }
}
