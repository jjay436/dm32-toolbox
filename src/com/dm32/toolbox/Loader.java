package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;

/**
 * 电台自己的更新模式写入器（硬件手册 13.2，即官方 tools/serial_loader.py 的 Flasher）。
 *
 * 九个步骤：0x52 握手 → 型号 → 擦除整片应用区 → 每 1 KB 一块写入 + CRC → 0x04 结束。
 * 这段代码只碰应用区 0x0300C000..0x03100000，永远不写 loader 自己，所以任何情况下都还能再进更新模式。
 */
public final class Loader {
    // 线上控制字节
    static final int ACK = 0x06, NAK = 0x15, CRC_REQ = 0x43, SOH = 0x01, STX = 0x02, EOT = 0x04;

    public static final int BLOCK = 1024;
    public static final int HEADER_BLOCK = 128;
    public static final int STEP_TIMEOUT = 2000;
    public static final int ERASE_TIMEOUT = 30000;
    public static final int RETRIES = 4;
    public static final int STRAY_MAX = 8, STRAY_WAIT = 300, LATE_ACK_WAIT = 200;

    /** 一块板子的差异：握手第 3 步回什么字符串、应用区从哪到哪。 */
    public static final class Model {
        public final String id, name, magic, keys;
        public final int appBase, flashEnd;

        public Model(String id, String name, String magic, String keys, int appBase, int flashEnd) {
            this.id = id; this.name = name; this.magic = magic; this.keys = keys;
            this.appBase = appBase; this.flashEnd = flashEnd;
        }

        public int appMax() { return flashEnd - appBase; }
    }

    /** 已在官方 board registry 里确认的那台。 */
    public static final Model DM32 = new Model("dm32", "DM-32UV", "BFUV32-V2",
            "PTT 和 SK1（PTT 下面那个侧键）", 0x0300C000, 0x03100000);

    public interface Listener {
        void log(String line);
        void progress(int done, int total);
        boolean cancelled();
    }

    private final Port port;
    private final Model model;
    private final Listener cb;

    public Loader(Port port, Model model, Listener cb) {
        this.port = port; this.model = model; this.cb = cb;
    }

    // ---- 纯逻辑：帧构造 ----------------------------------------------------------------

    /** 步骤 7 的 128 字节块：文件名、NUL、十进制长度、补零（电台其实都不看）。 */
    public static byte[] headerBlock(String name, int size) {
        String n = name == null ? "firmware.bin" : name;
        if (n.length() > HEADER_BLOCK - 16) n = n.substring(0, HEADER_BLOCK - 16);
        byte[] body = (n + "\u0000" + size).getBytes();
        byte[] out = new byte[HEADER_BLOCK];
        System.arraycopy(body, 0, out, 0, Math.min(body.length, HEADER_BLOCK));
        return out;
    }

    /** 步骤 8 的一帧：块号、块号的补、1024 字节、CRC（大端）。 */
    public static byte[] dataFrame(int n, byte[] chunk, int off, int len) {
        byte[] data = new byte[BLOCK];
        System.arraycopy(chunk, off, data, 0, Math.min(len, BLOCK));
        byte[] out = new byte[2 + BLOCK + 2];
        out[0] = (byte) n;
        out[1] = (byte) (0xFF - (n & 0xFF));
        System.arraycopy(data, 0, out, 2, BLOCK);
        int c = Crc.xmodem(data, 0, BLOCK);
        out[2 + BLOCK] = (byte) (c >> 8);
        out[3 + BLOCK] = (byte) c;
        return out;
    }

    public static int blocksNeeded(int size) {
        return (size + BLOCK - 1) / BLOCK;
    }

    // ---- 九个步骤 ----------------------------------------------------------------------

    private void exchange(int step, byte[] send, byte[] want, int timeout, String what) throws FlashError {
        if (send != null && send.length > 0) port.write(send);
        byte[] got = port.readExact(want.length, timeout);
        if (java.util.Arrays.equals(got, want)) return;
        if (got.length == 0) {
            throw new FlashError("第 " + step + " 步" + what + "：" + (timeout / 1000) + " 秒没有回应。"
                    + "确认电台在更新模式：关机，按住 " + model.keys + "，开机；绿 LED 亮、屏幕是黑的不显示内容，那就是进去了。");
        }
        throw new FlashError("第 " + step + " 步" + what + "：电台回了 " + hex(got)
                + "，应为 " + hex(want) + "。");
    }

    public void handshake() throws FlashError {
        port.resetInput();
        boolean acked = false;
        StringBuilder stray = new StringBuilder();
        for (int attempt = 0; attempt < 3 && !acked; attempt++) {
            port.write(new byte[]{0x52});
            byte[] got = port.readExact(1, STEP_TIMEOUT);
            int n = 0;
            while (got.length > 0 && (got[0] & 0xFF) != ACK && n < STRAY_MAX) {
                stray.append(hex(got)).append(' ');
                n++;
                got = port.readExact(1, STRAY_WAIT);
            }
            if (got.length > 0 && (got[0] & 0xFF) == ACK) acked = true;
            if (cb.cancelled()) throw new FlashError("已取消");
        }
        if (!acked) throw new FlashError(noAckText(stray.toString()));
        afterAck();
    }

    /**
     * 等 loader 自己出现：一直发 0x52，最多等 seconds 秒。
     * 电台还在跑固件时它回 2D（'-'，拒绝）或者不理，这都不算失败——正好用来判断「什么时候进了更新模式」。
     */
    public void handshakeWaiting(int seconds) throws FlashError {
        port.resetInput();
        long end = System.currentTimeMillis() + seconds * 1000L;
        boolean acked = false;
        String last = "";
        int i = 0;
        while (!acked && System.currentTimeMillis() < end && !cb.cancelled()) {
            port.write(new byte[]{0x52});
            byte[] got = port.readExact(1, 400);
            int n = 0;
            while (got.length > 0 && (got[0] & 0xFF) != ACK && n < STRAY_MAX) {
                got = port.readExact(1, 120);
                n++;
            }
            if (got.length > 0 && (got[0] & 0xFF) == ACK) { acked = true; break; }
            String cur = got.length == 0 ? "（无回应）" : hex(got);
            if (!cur.equals(last)) {
                cb.log("还在固件里，回的是 " + cur + "　—— 继续等，这会儿按键开机");
                last = cur;
            }
            if (++i % 4 == 0) cb.log("已等 " + (i / 4) + " 秒……");
            sleep(250);
        }
        if (!acked) {
            throw new FlashError("等了 " + seconds + " 秒还没进更新模式。"
                    + "检查：SK1 是 PTT 下面那个侧键；要「先按住两个键、再开机」；绿 LED 亮了才算进去。");
        }
        afterAck();
    }

    private void afterAck() throws FlashError {
        sleep(LATE_ACK_WAIT);           // 重复发 0x52 带来的迟到 06 会被当成第 2 步的回应，先丢掉
        port.resetInput();
        exchange(2, new byte[]{0x4D, 0, 0, 0, 1}, new byte[]{0x4D, 0x01, 0x09}, STEP_TIMEOUT, "");
        exchangeModel();
        exchange(4, new byte[]{0x45, 0, 0, 0, 0}, new byte[]{ACK}, STEP_TIMEOUT, "");
        exchange(5, new byte[]{0x31}, new byte[]{CRC_REQ}, STEP_TIMEOUT, "");
        exchange(6, new byte[]{SOH}, new byte[]{CRC_REQ}, STEP_TIMEOUT, "");
    }

    /** 没握手成时，按线上看到的字节给出能照做的解释。2D = '-' = 电台在正常运行、拒绝了 CPS 命令。 */
    private String noAckText(String stray) {
        if (stray.contains("2D")) {
            return "电台在正常运行：它的串口协议回了 2D（'-'，拒绝），说明它此刻跑的是固件，不在更新模式。"
                    + "关机，按住 " + model.keys + "，再开机（绿 LED 亮、屏幕全黑），然后用「等 loader」那个按钮。";
        }
        if (stray.trim().isEmpty()) {
            return "线上完全没有回应。确认电台在更新模式：关机，按住 " + model.keys
                    + "，开机；绿 LED 亮、屏幕是黑的不显示内容，那就是进去了。";
        }
        return "线上有杂字节（" + stray.trim() + "），一直没等到 06：多半是电台还在启动，或者线是单向的。";
    }

    /** 第 3 步：电台回它的 loader 型号串。对不上时把对方真正说的写进错误里，方便判断是别的机型还是别的版本。 */
    private void exchangeModel() throws FlashError {
        port.write(new byte[]{ACK});
        byte[] got = port.readExact(model.magic.length(), STEP_TIMEOUT);
        if (java.util.Arrays.equals(got, model.magic.getBytes())) return;
        String s = new String(got).trim();
        throw new FlashError("第 3 步（型号）：电台说自己是「" + (s.isEmpty() ? hex(got) : s)
                + "」，不是 " + model.magic + "。"
                + "如果这串也是 BFUV32 开头，说明是同系列不同版本，告诉我，我把它加进型号表。");
    }

    /** 只读识别：跑到第 3 步就停，电台还没开始擦，什么都不会变。 */
    public String probe() throws FlashError {
        port.resetInput();
        boolean acked = false;
        StringBuilder stray = new StringBuilder();
        // 和握手一样容忍杂字节：线上噪声（尤其 PL2303）会先丢来几个字节，不能被当成「不认协议」
        for (int attempt = 0; attempt < 3 && !acked; attempt++) {
            port.write(new byte[]{0x52});
            byte[] got = port.readExact(1, STEP_TIMEOUT);
            int n = 0;
            while (got.length > 0 && (got[0] & 0xFF) != ACK && n < STRAY_MAX) {
                stray.append(hex(got)).append(' ');
                n++;
                got = port.readExact(1, STRAY_WAIT);
            }
            if (got.length > 0 && (got[0] & 0xFF) == ACK) acked = true;
        }
        if (!acked) {
            throw new FlashError(noAckText(stray.toString()));
        }
        port.write(new byte[]{0x4D, 0, 0, 0, 1});
        byte[] step2 = port.readExact(3, STEP_TIMEOUT);
        port.write(new byte[]{ACK});
        byte[] step3 = port.readExact(model.magic.length(), STEP_TIMEOUT);
        String id = new String(step3).trim();
        return "step2=" + hex(step2) + "　型号=" + (id.isEmpty() ? hex(step3) : id)
                + (id.startsWith("BFUV32") ? "" : "　（不是 DM-32UV 的型号串）");
    }

    private void sendHeader(String name, int size) throws FlashError {
        byte[] blk = headerBlock(name, size);
        byte[] frame = new byte[2 + HEADER_BLOCK + 2];
        frame[0] = 0x00; frame[1] = (byte) 0xFF;
        System.arraycopy(blk, 0, frame, 2, HEADER_BLOCK);
        int c = Crc.xmodem(blk);
        frame[2 + HEADER_BLOCK] = (byte) (c >> 8);
        frame[3 + HEADER_BLOCK] = (byte) c;
        cb.log("第 7 步：头块已发，电台开始擦应用区（最长约 15 秒）……");
        exchange(7, frame, new byte[]{ACK, CRC_REQ}, ERASE_TIMEOUT, "（擦除）");
    }

    private void sendBlock(int n, byte[] raw, int off, int len) throws FlashError {
        byte[] frame = dataFrame(n, raw, off, len);
        String last = null;
        for (int attempt = 0; attempt <= RETRIES; attempt++) {
            if (attempt > 0) cb.log("块 " + n + "：" + last + "，重发（第 " + attempt + "/" + RETRIES + " 次）");
            port.write(new byte[]{STX});
            byte[] got = port.readExact(1, STEP_TIMEOUT);
            if (!(got.length > 0 && (got[0] & 0xFF) == CRC_REQ)) {
                last = "02 收到 " + hex(got) + " 而不是 43";
                port.resetInput();
                continue;
            }
            port.write(frame);
            got = port.readExact(1, STEP_TIMEOUT);
            if (got.length > 0 && (got[0] & 0xFF) == ACK) return;
            last = (got.length > 0 && (got[0] & 0xFF) == NAK) ? "被拒（NAK）" : "回了 " + hex(got);
            port.resetInput();
        }
        throw new FlashError("第 8 步块 " + n + "：" + (RETRIES + 1) + " 次都没成（" + last
                + "）。应用区已经擦了，电台现在开不起来——重新进更新模式再刷一次。");
    }

    public void flash(byte[] raw, String name) throws FlashError {
        if (raw == null || raw.length == 0) throw new FlashError("镜像为空");
        if (raw.length > model.appMax()) {
            throw new FlashError("镜像 " + raw.length + " 字节，放不进 0x" + Integer.toHexString(model.appBase)
                    + "..0x" + Integer.toHexString(model.flashEnd) + "（" + model.appMax() + " 字节）");
        }
        int blank = 0;
        for (int i = 0; i < 16 && i < raw.length; i++) if (raw[i] == (byte) 0xFF || raw[i] == 0) blank++;
        if (blank == 16) throw new FlashError("镜像开头 16 字节全空，这不是应用程序");

        int total = blocksNeeded(raw.length);
        cb.log("镜像 " + raw.length + " 字节，" + total + " 块");
        handshake();
        cb.log("loader 已握手（" + model.magic + "）");
        sendHeader(name, raw.length);
        for (int i = 0; i < total; i++) {
            if (cb.cancelled()) throw new FlashError("已取消（应用区已擦，重刷才能开机）");
            int off = i * BLOCK;
            int len = Math.min(BLOCK, raw.length - off);
            sendBlock((i + 1) & 0xFF, raw, off, len);
            cb.progress(i + 1, total);
        }
        port.write(new byte[]{EOT});
        port.readExact(1, 500);      // 电台可能先回一个 ACK 再重启，不强制
        cb.log("写完，电台正在重启");
    }

    static String hex(byte[] b) {
        if (b == null || b.length == 0) return "（空）";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < 24; i++) s.append(String.format("%02X ", b[i]));
        return s.toString().trim();
    }

    static void sleep(int ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
