package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.zip.CRC32;

/**
 * 电台开着就跑的固件升级（OpenDMR 的「在线升级」，协议见固件 src/services/serial_update.c 与
 * tools/debug/updater/updater.c、tools/debug/fw_update.py）。
 *
 * 三步：
 *   1) 'D' 'U' "UPD!"：固件停下接收机、按键、旋钮、PTT、电源键（中断全关），把 RAM 0x44400 这片交给 PC 的更新程序，
 *      回 'D' 'U' ok(1) 区(4) 大小(4)，接着由 loader 主动发 "UPL1" 区(4) 大小(4)。ok=0 表示它现在不能刷（在发射）。
 *   2) 'L' 区(4) 长(4) 数据 长数据的 crc32(4)：把更新程序传进那片 RAM，回 'K'；再 'J' 区(4) 跳进去，回 'J' 后
 *      更新程序发 "UPD1" 表示自己在跑了。
 *   3) 更新程序（从 RAM 跑，自己按 4 KB 扇区操作 SPI Flash）：
 *        'H'                    → "UPD1"
 *        'C' 址(4)             → 'C' 该扇区 crc32(4)
 *        'W' 址(4) 数据(4096) crc32(4) → 'K' 写完且回读一致，或 'E' 错码(1)
 *        'P' done(2) total(2)   → 'P'，电台屏幕上那根进度条
 *        'S' 分频(2)            → 'S'（还在旧速率），之后新速率下 'H' → "UPD1"、'Y' → 'Y' 才算换成功
 *        'B'                    → 'B'，然后看门狗复位，进新固件
 * 只写 [0xC000, 0x100000) 这段应用区：引导程序在下面，刷坏了照样能用更新模式救回来。
 *
 * 注意：一旦 'DUUPD!' 被接受，电台就停在 loader 里不再理 CPS（要刷完或拔电池）。所以这条路只在
 * 镜像里带 "DM32-SERIAL-UPDATE-LOADER-1" 标记、并且确实认出它是 OpenDMR 系时才走。
 */
public final class SerialUpdate {

    public static final int FLASH_BASE = 0xC000, FLASH_END = 0x100000, SECTOR = 4096;
    public static final int UPDATER_AREA = 0x44400;
    public static final String MARKER = "DM32-SERIAL-UPDATE-LOADER-1";
    // 固件数据（opendmr_data.bin）落在数据 flash 的 0x200000：地址按 updater.c 的约定把 bit31 打上
    public static final int DATA_FLAG = 0x80000000, DATA_BASE = 0x200000, DATA_END = 0x280000;
    static final int UART_CLOCK = 84000000 / 16;   // 84 MHz APB / 16：波特率 = 这个 / 分频
    static final int BASE_DIVISOR = 46;            // 115200
    static final int[] ERRORS = {0, 1, 2, 3, 4, 5};

    public interface Listener {
        void log(String s);
        void progress(int done, int total, int written);
    }

    /** 换波特率（真机上是 UsbSerialPort.setParameters）；测试时为 null，只用 115200。 */
    public interface Baud {
        void set(int baud) throws Exception;
    }

    private final Port port;
    private final Baud baud;
    private final Listener cb;
    private int speed = 115200;
    private int area, areaSize;
    private boolean inUpdater;

    public SerialUpdate(Port port, Baud baud, Listener cb) {
        this.port = port;
        this.baud = baud;
        this.cb = cb;
    }

    // ---------------------------------------------------------------- 镜像准备

    /** 这个镜像带不带在线升级的 loader（固件里那句标记串）。 */
    public static boolean hasMarker(byte[] image) {
        if (image == null) return false;
        byte[] m = bs(MARKER);
        for (int i = 0; i + m.length <= image.length; i++) {
            boolean same = true;
            for (int k = 0; k < m.length; k++) if (image[i + k] != m[k]) { same = false; break; }
            if (same) return true;
        }
        return false;
    }

    /** 一句话说清这份镜像会落在哪、写多长、剩下的不动：给确认卡用。 */
    public static String shape(byte[] raw) {
        if (raw == null || raw.length == 0) return "空镜像";
        int total = (raw.length + SECTOR - 1) / SECTOR;
        int end = FLASH_BASE + total * SECTOR;
        int rest = Math.max(0, FLASH_END - end);
        String s = "程序区镜像 " + total + " 个 4 KB 扇区，落点 0x" + Integer.toHexString(FLASH_BASE).toUpperCase()
                + "–0x" + Integer.toHexString(end).toUpperCase();
        if (rest > 0) s += "；0x" + Integer.toHexString(end).toUpperCase() + " 以上 " + (rest / 1024) + " KB 原样不动";
        if (raw.length > FLASH_END - FLASH_BASE) s += "（超出程序区，会被拒绝）";
        return s;
    }

    /** 镜像里有没有 'DUUPD!' 这段字符串：有，说明它自己也支持在线升级，刷进去以后在线通道还在。 */
    public static boolean hasUpdater(byte[] image) {
        if (image == null) return false;
        byte[] m = bs("DUUPD!");
        for (int i = 0; i + m.length <= image.length; i++) {
            boolean same = true;
            for (int k = 0; k < m.length; k++) if (image[i + k] != m[k]) { same = false; break; }
            if (same) return true;
        }
        return false;
    }

    /** 厂商外观头（BFUV32-V2 开头那 256 字节）剥掉，再补齐到 4 KB（要求镜像自带在线升级 loader）。 */
    public static byte[] prepare(byte[] data) throws FlashError {
        return prepare(data, true);
    }

    /**
     * 同上，但 canBorrow=true 时允许镜像里没有 loader 标记：这时借电台正在跑的那份固件自带的
     * 写入器（updater.bin 是独立的扇区写入程序，不挑目标镜像），只写 [0xC000, 0x100000) 这段。
     */
    public static byte[] prepare(byte[] data, boolean requireMarker) throws FlashError {
        if (data == null || data.length == 0) throw new FlashError("文件是空的");
        byte[] img = data;
        if (img.length > 0x100 && new String(img, 0, 9).equals("BFUV32-V2")) {
            img = new byte[data.length - 0x100];
            System.arraycopy(data, 0x100, img, 0, img.length);
        }
        if (requireMarker && !hasMarker(img)) {
            throw new FlashError("这个镜像里没有在线升级的 loader 标记（" + MARKER + "）：这台固件刷不了它。");
        }
        int pad = (SECTOR - (img.length % SECTOR)) % SECTOR;
        if (pad != 0) {
            byte[] p = new byte[img.length + pad];
            System.arraycopy(img, 0, p, 0, img.length);
            for (int i = img.length; i < p.length; i++) p[i] = (byte) 0xFF;
            img = p;
        }
        if (FLASH_BASE + img.length > FLASH_END) {
            throw new FlashError("镜像 " + img.length + " 字节，超出应用区（最多 " + (FLASH_END - FLASH_BASE) + "）");
        }
        return img;
    }

    // ---------------------------------------------------------------- 1) 进 loader

    /** 'DUUPD!'：让固件把 0x44400 那片 RAM 交给更新程序。回来时 inUpdater 说明已经在更新程序里。 */
    public void enterLoader() throws FlashError {
        port.resetInput();
        cb.log("发 'DUUPD!'：固件会停下接收机、按键和旋钮（屏幕黑一下是正常的）");
        port.write(bs("DUUPD!"));
        byte[] d = waitFor(bs("DU"), 2000);   // 2.30.0：固件是立刻答的，等 2 秒够了
        int k = idx(d, bs("DU"));
        if (k < 0) {
            if (probe()) {          // 上一次更新中断，电台本来就停在 loader / 更新程序里
                cb.log(inUpdater ? "电台本来就在更新程序里（上次没刷完）" : "电台本来就在 loader 里（上次没刷完）");
                return;
            }
            throw new FlashError("电台没答 'DU'：确认它正常开着、写频线插到底、跑的是带在线升级 loader 的 OpenDMR 系。"
                    + "（别的固件请走更新模式：关机 → 按住 PTT+SK1 → 开机。）");
        }
        int status = (k + 2 < d.length) ? (d[k + 2] & 0xFF) : -1;
        if (status == 0) {
            throw new FlashError("电台拒绝在线升级：它正在发射。等它停下来（松开 PTT、别按着）再试一次。");
        }
        int[] hs = helloOf(d, k);
        if (hs == null) {                       // loader 的 "UPL1" 可能晚一点才到
            port.write(new byte[]{'H'});
            d = waitFor(bs("UPL1"), 1200);
            hs = helloOf(d, 0);
        }
        if (hs == null) throw new FlashError("loader 没报更新区：电台半路掉线了。拔电池重装、重新开机再来。");
        area = hs[0];
        areaSize = hs[1];
        inUpdater = false;
        cb.log("固件给的更新区 0x" + Integer.toHexString(area).toUpperCase() + "（" + areaSize + " 字节）");
    }

    /** 把更新程序（assets/updater.bin）传进那片 RAM 并跳进去。 */
    public void startUpdater(byte[] updater) throws FlashError {
        if (updater == null || updater.length == 0) throw new FlashError("更新程序（updater.bin）是空的");
        if (area != UPDATER_AREA || updater.length + SECTOR + 256 > areaSize) {
            throw new FlashError(String.format("固件给的更新区是 0x%X（%d 字节），更新程序要 0x%X（%d 字节）——对不上，不写。",
                    area, areaSize, UPDATER_AREA, updater.length));
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write('L');
        putU32(req, area);
        putU32(req, updater.length);
        req.write(updater, 0, updater.length);
        putU32(req, crc32(updater));
        port.resetInput();
        port.write(req.toByteArray());
        byte[] r = port.readExact(1, 4000);
        if (r.length == 0 || r[0] != 'K') {
            byte[] e = port.readExact(1, 500);
            throw new FlashError("loader 拒收更新程序（回 " + (r.length == 0 ? "没声音" : hex(r))
                    + (e.length > 0 ? " 错码 " + (e[0] & 0xFF) : "") + "）");
        }
        cb.log("更新程序已进 RAM（" + updater.length + " 字节），跳过去");
        req = new ByteArrayOutputStream();
        req.write('J');
        putU32(req, area);
        port.resetInput();
        port.write(req.toByteArray());
        byte[] j = port.readExact(1, 2000);
        if (j.length == 0 || j[0] != 'J') throw new FlashError("跳转没被接受（loader 回 " + hex(j) + "）");
        if (idx(waitFor(bs("UPD1"), 2000), bs("UPD1")) < 0) {
            throw new FlashError("更新程序没起来（没等到 UPD1）。电台此刻停在 loader：拔电池重装再来。");
        }
        inUpdater = true;
    }

    /** 'H' 问一遍：认出是 loader 还是更新程序（顺便把上次中断留下的状态接上）。 */
    public boolean probe() throws FlashError {
        int[] bauds = {115200, UART_CLOCK / 14, UART_CLOCK / 21};
        StringBuilder heard = new StringBuilder();
        for (int b : bauds) {
            if (!setSpeed(b)) continue;
            for (int attempt = 0; attempt < 2; attempt++) {
                port.resetInput();
                port.write(new byte[]{'H'});
                byte[] d = waitFor(bs("UP"), 900);
                if (d.length > 0) heard.append(b).append(" baud 收到 ").append(hex(d)).append("；");
                if (idx(d, bs("UPD1")) >= 0) { inUpdater = true; return true; }
                int[] hs = helloOf(d, 0);
                if (hs != null) {
                    area = hs[0]; areaSize = hs[1];
                    inUpdater = false;
                    return true;
                }
            }
        }
        setSpeed(115200);
        if (heard.length() > 0) cb.log("试握手听到的：" + heard);
        return false;
    }

    // ---------------------------------------------------------------- 2) 提速 / 3) 按扇区写

    /** 试 375000、250000：'S' 换过去、'H' 还在、'Y' 认下来才算数；不成回 115200 继续。 */
    public void speedUp() {
        if (baud == null) return;
        int[] divisors = {14, 21};              // 375000、250000
        for (int div : divisors) {
            int b = UART_CLOCK / div;
            if (b <= speed) continue;              // 只往更快的试（以前写反了，提速从来没跑过）
            try {
                port.resetInput();
                port.write(new byte[]{'S', (byte) (div >> 8), (byte) div});
                byte[] r = port.readExact(1, 3000);
                if (r.length == 0 || r[0] != 'S') continue;
                Loader.sleep(30);
                if (!setSpeed(b)) return;
                Loader.sleep(60);
                port.resetInput();
                port.write(new byte[]{'H'});
                if (idx(waitFor(bs("UPD1"), 500), bs("UPD1")) >= 0) {
                    port.write(new byte[]{'Y'});
                    if (idx(waitFor(bs("Y"), 500), bs("Y")) >= 0) {
                        speed = b;
                        cb.log("线路提速到 " + b + " baud");
                        return;
                    }
                }
                // 这个速率线吃不下：电台 0.4 秒内自己退回旧速率
                setSpeed(115200);
                Loader.sleep(500);
                port.resetInput();
                port.write(new byte[]{'H'});
                if (idx(waitFor(bs("UPD1"), 600), bs("UPD1")) < 0) {
                    cb.log("提速失败后电台没应答，保持 115200");
                    return;
                }
            } catch (FlashError e) {
                cb.log("提速不成（" + e.getMessage() + "），就按 115200 刷");
                return;
            }
        }
        // 2.33.7：两个分频都问过、电台一个 'S' 都没答应 —— 以前这里一声不吭，只能看进度条猜
        cb.log("这条线只认 115200（375000 / 250000 都问过，电台没答应），整片会慢一些");
    }

    public int sectorCrc(int addr) throws FlashError {
        for (int i = 0; i < 4; i++) {
            port.resetInput();
            port.write(new byte[]{'C', (byte) (addr >>> 24), (byte) (addr >> 16), (byte) (addr >> 8), (byte) addr});
            byte[] r = port.readExact(5, 1200);
            if (r.length == 5 && r[0] == 'C') return u32(r, 1);
            Loader.sleep(50);
        }
        throw new FlashError("扇区 0x" + Integer.toHexString(addr).toUpperCase() + " 的 CRC 没答");
    }

    public void writeSector(int addr, byte[] data) throws FlashError {
        int want = crc32(data);
        int err = -1;
        for (int attempt = 0; attempt < 4; attempt++) {
            byte[] req = new byte[1 + 4 + data.length + 4];
            req[0] = 'W';
            req[1] = (byte) (addr >>> 24); req[2] = (byte) (addr >> 16);
            req[3] = (byte) (addr >> 8); req[4] = (byte) addr;
            System.arraycopy(data, 0, req, 5, data.length);
            int o = 5 + data.length;
            req[o] = (byte) (want >>> 24); req[o + 1] = (byte) (want >> 16);
            req[o + 2] = (byte) (want >> 8); req[o + 3] = (byte) want;
            port.resetInput();
            port.write(req);
            byte[] r = port.readExact(1, 12000);
            int c = r.length > 0 ? (r[0] & 0xFF) : -1;
            if (c == 'K') return;
            if (c == 'E') {
                byte[] e = port.readExact(1, 1000);
                err = e.length > 0 ? (e[0] & 0xFF) : 5;
                if (err != 1 && err != 5) {
                    throw new FlashError("扇区 0x" + Integer.toHexString(addr).toUpperCase() + "：" + errorText(err));
                }
                continue;                       // 路上被弄坏：重发
            }
            Loader.sleep(50);                   // 回话丢了：看这个扇区到底写成没有
            try {
                if (sectorCrc(addr) == want) return;
            } catch (FlashError ignored) { }
        }
        throw new FlashError("扇区 0x" + Integer.toHexString(addr).toUpperCase() + " 写不进去（"
                + (err < 0 ? "没回应" : errorText(err)) + "）");
    }

    static String errorText(int code) {
        switch (code) {
            case 1: return "数据在路上被弄坏了";
            case 2: return "地址不在它能写的区（程序区 / 数据区之外）";
            case 3: return "回读不一致";
            case 4: return "Flash 一直忙";
            case 5: return "请求被截断";
            default: return "错码 " + code;
        }
    }

    /** 电台屏幕上的进度条（丢一个回应不要紧）。 */
    public void screenProgress(int done, int total) {
        try {
            port.resetInput();
            port.write(new byte[]{'P', (byte) (done >> 8), (byte) done, (byte) (total >> 8), (byte) total});
            port.readExact(1, 500);
        } catch (FlashError ignored) { }
    }

    /** 'B'：看门狗复位，进新固件。 */
    public void restart() throws FlashError {
        port.resetInput();
        port.write(new byte[]{'B'});
        port.readExact(1, 3000);
        setSpeed(115200);
    }

    // ---------------------------------------------------------------- 整条流程

    /** 试一遍握手：进 loader、把更新程序送进去跑起来，然后直接 'B' 重启——一个扇区都不写。 */
    public String dryRun(byte[] updater) throws FlashError {
        enterLoader();
        boolean wasUpdater = inUpdater;
        if (!inUpdater) startUpdater(updater);
        restart();
        return wasUpdater
                ? "电台本来就在更新程序里（上次中断），已经让它重启，没写任何东西。"
                : "这条路通：固件交出了 0x" + Integer.toHexString(area).toUpperCase() + " 那片 " + areaSize
                        + " 字节 RAM，更新程序已经在电台里跑起来了。一个扇区都没写，电台正在重启。";
    }

    /** 从「电台正常开着」到「新固件在跑」，返回真正写下去的扇区数。 */
    public int update(byte[] raw, byte[] updater) throws FlashError {
        return update(raw, updater, true, null);
    }

    /** 借电台当前固件自带的写入器刷任意镜像（目标镜像可以没有 loader 标记）。 */
    public int update(byte[] raw, byte[] updater, boolean requireMarker) throws FlashError {
        return update(raw, updater, requireMarker, null);
    }

    /**
     * 程序 + 固件数据一起写。fwData 就是 opendmr_data.bin（4 KB 对齐后落 0x200000，地址带 DATA_FLAG）。
     * 顺序照上游 fw_update.py：数据区（除头扇区）→ 程序区 → 数据头扇区最后写——中途断了也不会留下
     * 一个「头是新版、内容还是旧版」的数据区。
     */
    public int update(byte[] raw, byte[] updater, boolean requireMarker, byte[] fwData) throws FlashError {
        byte[] image = prepare(raw, requireMarker);
        byte[] fd = (fwData != null && fwData.length > 0) ? prepareData(fwData) : null;
        int progN = image.length / SECTOR;
        int dataN = fd == null ? 0 : fd.length / SECTOR;

        Object[] planArr = planSectors(image, fd);
        int[] addrs = (int[]) planArr[0];
        byte[][] chunks = (byte[][]) planArr[1];
        int total = addrs.length;

        if (dataN > 0) {
            cb.log("镜像 " + image.length + " 字节（程序 " + progN + " 个扇区）+ 固件数据 " + fd.length
                    + " 字节（" + dataN + " 个扇区），共 " + total + " 个扇区");
            cb.log("顺序：数据区 → 程序区 → 数据头扇区（最后写，中断也不会留下半套数据）");
        } else {
            cb.log("镜像 " + image.length + " 字节，" + total + " 个 4 KB 扇区（只写不一样的那些）");
        }

        enterLoader();
        if (!inUpdater) startUpdater(updater);
        speedUp();

        int written = 0;
        for (int i = 0; i < total; i++) {
            int addr = addrs[i];
            byte[] data = chunks[i];
            int want = crc32(data);
            boolean different;
            try {
                different = sectorCrc(addr) != want;
            } catch (FlashError e) {
                different = true;
            }
            if (different) {
                writeSector(addr, data);
                written++;
            }
            screenProgress(i + 1, total);
            cb.progress(i + 1, total, written);
        }

        // 收尾再比一遍：路上弄坏的补上
        for (int round = 0; round < 2; round++) {
            int bad = 0;
            for (int i = 0; i < total; i++) {
                int addr = addrs[i];
                byte[] data = chunks[i];
                if (sectorCrc(addr) != crc32(data)) {
                    writeSector(addr, data);
                    bad++;
                }
            }
            if (bad == 0) break;
            if (round == 1) throw new FlashError("还有 " + bad + " 个扇区回读不一样：电台停在更新程序里，重跑一次会接着刷。");
            cb.log("回读有 " + bad + " 个扇区不一样，补写一遍");
        }
        cb.log("全部扇区回读一致，让电台重启（" + written + " 个扇区是新写的）");
        restart();
        return written;
    }

    /**
     * 这一次要写的扇区清单：{地址数组, 数据数组}。顺序照上游 fw_update.py——
     * 数据区（除头扇区）→ 程序区 → 数据头扇区最后。没有固件数据时就是纯程序区。
     * 抽成静态方法是为了离线逐条核顺序（test/T9）。
     */
    public static Object[] planSectors(byte[] image, byte[] fd) {
        int progN = image.length / SECTOR;
        int dataN = fd == null ? 0 : fd.length / SECTOR;
        int[] addrs = new int[progN + dataN];
        byte[][] chunks = new byte[progN + dataN][];
        int k = 0;
        if (dataN > 0) {
            for (int i = 1; i < dataN; i++) {
                addrs[k] = DATA_FLAG | (DATA_BASE + i * SECTOR);
                chunks[k] = slice(fd, i);
                k++;
            }
        }
        for (int i = 0; i < progN; i++) {
            addrs[k] = FLASH_BASE + i * SECTOR;
            chunks[k] = slice(image, i);
            k++;
        }
        if (dataN > 0) {
            addrs[k] = DATA_FLAG | DATA_BASE;
            chunks[k] = slice(fd, 0);
            k++;
        }
        return new Object[]{addrs, chunks};
    }

    /** 固件数据镜像：补齐到 4 KB（0xFF 填）、核一遍别超出 0x200000..0x280000。 */
    public static byte[] prepareData(byte[] fd) throws FlashError {
        if (fd == null || fd.length < 0x40) throw new FlashError("固件数据镜像太小，不像 opendmr_data.bin");
        int pad = (SECTOR - (fd.length % SECTOR)) % SECTOR;
        byte[] q = new byte[fd.length + pad];
        System.arraycopy(fd, 0, q, 0, fd.length);
        for (int i = fd.length; i < q.length; i++) q[i] = (byte) 0xFF;
        if (DATA_BASE + q.length > DATA_END) {
            throw new FlashError("固件数据 " + q.length + " 字节，超过数据区（最多 " + (DATA_END - DATA_BASE) + "）");
        }
        return q;
    }

    static byte[] slice(byte[] b, int i) {
        byte[] d = new byte[SECTOR];
        System.arraycopy(b, i * SECTOR, d, 0, SECTOR);
        return d;
    }

    // ---------------------------------------------------------------- 底层小工具

    private boolean setSpeed(int b) {
        if (b == speed) return true;
        if (baud != null) {
            try {
                baud.set(b);
            } catch (Exception e) {
                return false;
            }
        } else if (b != 115200) {
            return false;
        }
        speed = b;
        return true;
    }

    /** 读到达标串为止（返回这一轮收到的全部字节，调用方自己找）。 */
    private byte[] waitFor(byte[] marker, int ms) {
        long end = System.currentTimeMillis() + ms;
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        while (System.currentTimeMillis() < end) {
            byte[] c = port.readExact(256, 40);
            if (c.length > 0) {
                acc.write(c, 0, c.length);
                if (idx(acc.toByteArray(), marker) >= 0) break;
            }
        }
        return acc.toByteArray();
    }

    /** "UPL1" 后面 8 字节（区、大小），没有就 null。 */
    static int[] helloOf(byte[] d, int from) {
        int k = idx(d, bs("UPL1"), from);
        if (k < 0 || k + 12 > d.length) return null;
        return new int[]{u32(d, k + 4), u32(d, k + 8)};
    }

    static byte[] bs(String s) { return s.getBytes(); }

    static int idx(byte[] h, byte[] n) { return idx(h, n, 0); }

    static int idx(byte[] h, byte[] n, int from) {
        outer:
        for (int i = Math.max(0, from); i + n.length <= h.length; i++) {
            for (int k = 0; k < n.length; k++) if (h[i + k] != n[k]) continue outer;
            return i;
        }
        return -1;
    }

    static int u32(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    static void putU32(ByteArrayOutputStream o, int v) {
        o.write((v >>> 24) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    static int crc32(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b, 0, b.length);
        return (int) c.getValue();
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02X ", x & 0xFF));
        return sb.toString().trim();
    }
}
