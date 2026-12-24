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
    public static final int ERASE_TIMEOUT = 45 * 1000;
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
            I18n.t("s0708","PTT 和 SK1（PTT 下面那个侧键）"), 0x0300C000, 0x03100000);

    public interface Listener {
        void log(String line);
        void progress(int done, int total);
        boolean cancelled();
    }

    /**
     * 控制 DTR / RTS 两根信号线。真机上一起改；自检时为 null（不改）。
     *
     * 为什么要扫描：RadioFoundry 的网页刷写器（WebSerial）压根不动这两根线，用驱动默认的「都高」，
     * 而它的 baofeng loader 协议和我们的字节级一致，却能在同一台机器上握手成功。
     * 我们的 AndroidPort.tune() 一打开就把两根都拉低（怕 RTS 接 PTT），这是两边唯一系统性的差异。
     */
    public interface Signals {
        void set(boolean dtr, boolean rts) throws Exception;
    }

    /** 试的顺序：先照网页刷写器的默认（都高），再三种组合。 */
    static final boolean[][] SIGNAL_COMBOS = {{true, true}, {true, false}, {false, true}, {false, false}};

    private final Port port;
    private final Model model;
    private final Listener cb;
    private final Signals sig;

    /**
     * 这颗 loader 每次上电只答一次 0x52。谁先问（识别电台 / 等 loader / 一键刷入的预检）就把那一次用掉了，
     * 后面再问就永远沉默 —— 所以「已经走到协议哪一步」记在这里，而不是记在某条串口对象上：
     * 电台的状态跟着电台走，App 关一次串口、换个页面，都不该让已经握过的手白费。
     *
     * stage：0 没握手　1 回过 06　2 回过 4D 01 09　3 拿到型号串　4 发过 45　5 发过 31　6 发过 01（等着收镜像）
     */
    private static int stage;
    private static long stageAt;
    static final long ARMED_TTL = 900000L;

    static int stage() { return stage; }

    static String stageText() {
        switch (stage) {
            case 1: return I18n.t("s0998","已答 0x52，还没问参数");
            case 2: return I18n.t("s0999","参数已答，还没问型号");
            case 3: return I18n.t("s1000","型号已认，还差收镜像前那两步");
            case 4: return I18n.t("s1001","第 4 步过了");
            case 5: return I18n.t("s1002","第 5 步过了");
            case 6: return I18n.t("s1003","已经准备好了，就等发镜像");
            default: return I18n.t("s0709","还没握手");
        }
    }

    /** 已经在第 6 步（电台正等着收镜像）：不必再问 0x52，直接发头块。 */
    static boolean armedFor(Port p) {
        return stage >= 6 && System.currentTimeMillis() - stageAt < ARMED_TTL;
    }

    /** 这一次上电的 0x52 已经用掉了（问过但没走完）：这时再说「不在更新模式」就是误导。 */
    static boolean answerUsed(Port p) {
        return stage >= 1 && System.currentTimeMillis() - stageAt < ARMED_TTL;
    }

    static void disarm() {
        stage = 0; stageAt = 0;
    }

    public Loader(Port port, Model model, Listener cb) {
        this(port, model, cb, null);
    }

    public Loader(Port port, Model model, Listener cb, Signals sig) {
        this.port = port; this.model = model; this.cb = cb; this.sig = sig;
    }

    /** 换一组信号线；失败就当这组不可用（有的驱动不认）。 */
    private boolean applySignals(boolean dtr, boolean rts) {
        if (sig == null) return false;
        try {
            sig.set(dtr, rts);
            sleep(120);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String comboText(boolean[] c) {
        return "DTR " + (c[0] ? I18n.t("s0654","高") : I18n.t("s0652","低")) + "、RTS " + (c[1] ? I18n.t("s0654","高") : I18n.t("s0652","低"));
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
            throw new FlashError(I18n.t("s0456","第 ") + step + I18n.t("s0710"," 步") + what + "：" + (timeout / 1000) + I18n.t("s0711"," 秒没有回应。")
                    + I18n.t("s0712","确认电台在更新模式：关机，按住 ") + model.keys + I18n.t("s0713","，开机；绿 LED 亮、屏幕是黑的不显示内容，那就是进去了。")).withTag("silent");
        }
        throw new FlashError(I18n.t("s0456","第 ") + step + I18n.t("s0710"," 步") + what + I18n.t("s0714","：电台回了 ") + hex(got)
                + I18n.t("s0707","，应为 ") + hex(want) + "。");
    }

    /** 上一次问 0x52 时线上多出来的字节，只用来把「为什么没成」说准。 */
    private String lastStray = "";
    private boolean sawDash;

    public void handshake() throws FlashError {
        if (armedFor(port)) return;
        // 前一次点按已经把 0x52 用掉了：别再问（再问必哑），从记下的那一步接着往下走
        if (stage >= 1 && stage < 6) {
            cb.log(I18n.t("s0715","loader 这次上电已经握过手（") + stageText() + I18n.t("s0716","），接着往下走，不再问 0x52"));
            try { chain(); cb.log(I18n.t("s0717","loader 已就绪（") + model.magic + "）"); return; }
            catch (FlashError e) { cb.log(I18n.t("s0718","接着走没成：") + brief(e.getMessage()) + I18n.t("s0719","，重新探一遍")); }
        }
        boolean acked = false;
        if (sig == null) {
            acked = ask52();
            if (acked) { stage = 1; stageAt = System.currentTimeMillis(); }
        } else {
            for (boolean[] c : SIGNAL_COMBOS) {
                if (cb.cancelled()) throw new FlashError(I18n.t("s0720","已取消"));
                if (!applySignals(c[0], c[1])) continue;
                cb.log(I18n.t("s0721","试信号线：") + comboText(c) + I18n.t("s0722","，问 loader……"));
                if (ask52()) {
                    acked = true; stage = 1; stageAt = System.currentTimeMillis();
                    cb.log(I18n.t("s0723","loader 认这组信号线：") + comboText(c));
                    break;
                }
                cb.log(I18n.t("s0724","这组没回 06"));
            }
        }
        if (!acked) {
            // 0x52 一个字都没回。不在更新模式、或者这次上电已经问过了 —— 按阶段往下探，别一句「不在」结案
            boolean resumed = false;
            if (sig == null) resumed = resumeStage();
            else for (boolean[] c : SIGNAL_COMBOS) {
                if (cb.cancelled()) throw new FlashError(I18n.t("s0720","已取消"));
                if (!applySignals(c[0], c[1])) continue;
                if (resumeStage()) { resumed = true; break; }
            }
            if (!resumed) throw new FlashError(noAckText(lastStray));
            cb.log(I18n.t("s0725","接上了：") + stageText() + I18n.t("s0726","（这次的 0x52 之前已经用过），接着走"));
        }
        chain();
        cb.log(I18n.t("s0717","loader 已就绪（") + model.magic + "）");
    }

    /** 问一次 0x52：回 06 = loader 在线；回 2D = 电台在跑固件；沉默 = 没进更新模式或已经问过了。 */
    private boolean ask52() {
        sawDash = false;
        lastStray = "";
        StringBuilder stray = new StringBuilder();
        for (int attempt = 0; attempt < 2; attempt++) {
            if (cb.cancelled()) return false;
            port.resetInput();
            try { port.write(new byte[]{0x52}); }
            catch (FlashError e) { lastStray = e.getMessage(); return false; }
            byte[] got = port.readExact(1, attempt == 0 ? 900 : 600);
            int n = 0;
            while (got.length > 0 && (got[0] & 0xFF) != ACK && n < STRAY_MAX) {
                if ((got[0] & 0xFF) == 0x2D) sawDash = true;
                stray.append(hex(got)).append(' ');
                n++;
                got = port.readExact(1, 150);
            }
            if (got.length > 0 && (got[0] & 0xFF) == ACK) { lastStray = stray.toString(); return true; }
            if (sawDash) break;                  // 在跑固件，再问一遍也一样
        }
        lastStray = stray.toString();
        return false;
    }

    /**
     * 0x52 哑了：多半是这一次上电已经答过。按协议顺序一级一级往下探，探到哪一级就从那一级接着走。
     * 每一级都是「发一条该级的命令、短等回音」，静默就当没到那一步 —— 任何一级都不会让电台开始擦写。
     */
    private boolean resumeStage() throws FlashError {
        if (stage < 2) {
            port.resetInput();
            port.write(new byte[]{0x4D, 0, 0, 0, 1});
            if (same(port.readExact(3, 700), new byte[]{0x4D, 0x01, 0x09})) { mark(2); return true; }
        }
        if (stage < 3) {
            port.resetInput();
            port.write(new byte[]{ACK});
            byte[] got = port.readExact(model.magic.length(), 700);
            if (same(got, model.magic.getBytes())) { mark(3); return true; }
        }
        if (stage < 4) {
            port.resetInput();
            port.write(new byte[]{0x45, 0, 0, 0, 0});
            if (same(port.readExact(1, 600), new byte[]{ACK})) { mark(4); return true; }
        }
        if (stage < 5) {
            port.resetInput();
            port.write(new byte[]{0x31});
            if (same(port.readExact(1, 600), new byte[]{CRC_REQ})) { mark(5); return true; }
        }
        if (stage < 6) {
            port.resetInput();
            port.write(new byte[]{SOH});
            if (same(port.readExact(1, 600), new byte[]{CRC_REQ})) { mark(6); return true; }
        }
        return false;
    }

    private static void mark(int s) {
        stage = s;
        stageAt = System.currentTimeMillis();
    }

    private static boolean same(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        return java.util.Arrays.equals(a, b);
    }

    /** 从记下的 stage 一路走到第 6 步。失败时 stage 停在最后一个成功的那一步，下次还能接着来。 */
    private void chain() throws FlashError {
        if (stage < 1) mark(1);
        if (stage < 2) {
            sleep(LATE_ACK_WAIT);           // 连着发的 0x52 带来的迟到 06 会被当成这一步的回音，先丢掉
            port.resetInput();
            exchange(2, new byte[]{0x4D, 0, 0, 0, 1}, new byte[]{0x4D, 0x01, 0x09}, STEP_TIMEOUT, I18n.t("s0727","（问 loader 参数）"));
            mark(2);
        }
        if (stage < 3) { exchangeModel(); mark(3); }
        if (stage < 4) { exchange(4, new byte[]{0x45, 0, 0, 0, 0}, new byte[]{ACK}, STEP_TIMEOUT, I18n.t("s0728","（准备收镜像）")); mark(4); }
        if (stage < 5) { exchange(5, new byte[]{0x31}, new byte[]{CRC_REQ}, STEP_TIMEOUT, I18n.t("s0728","（准备收镜像）")); mark(5); }
        if (stage < 6) { exchange(6, new byte[]{SOH}, new byte[]{CRC_REQ}, STEP_TIMEOUT, I18n.t("s0728","（准备收镜像）")); mark(6); }
        mark(6);
    }

    /**
     * 等 loader 自己出现：一直发 0x52，最多等 seconds 秒。
     * 电台还在跑固件时它回 2D（'-'，拒绝）或者不理，这都不算失败——正好用来判断「什么时候进了更新模式」。
     */
    public void handshakeWaiting(int seconds) throws FlashError {
        port.resetInput();
        long start = System.currentTimeMillis();
        long end = start + seconds * 1000L;
        String last = "";
        int combo = -1;
        long nextCombo = 0, nextResume = 0;
        int lastSec = -1;
        while (System.currentTimeMillis() < end && !cb.cancelled()) {
            if (sig != null && System.currentTimeMillis() >= nextCombo) {
                combo = (combo + 1) % SIGNAL_COMBOS.length;
                boolean[] c = SIGNAL_COMBOS[combo];
                if (applySignals(c[0], c[1])) cb.log(I18n.t("s0729","等 loader，这一轮用：") + comboText(c));
                port.resetInput();
                nextCombo = System.currentTimeMillis() + 8000;
            }
            if (ask52()) {
                mark(1);
                cb.log(I18n.t("s0730","接到 loader 了：电台答了 06"));
                chain();
                cb.log(I18n.t("s0717","loader 已就绪（") + model.magic + "）");
                return;
            }
            // 0x52 哑着：可能这次上电已经问过了，隔 5 秒按阶段探一次
            if (System.currentTimeMillis() >= nextResume) {
                if (resumeStage()) {
                    cb.log(I18n.t("s0725","接上了：") + stageText() + I18n.t("s0731","（这次的 0x52 之前已经用过）"));
                    chain();
                    cb.log(I18n.t("s0717","loader 已就绪（") + model.magic + "）");
                    return;
                }
                nextResume = System.currentTimeMillis() + 5000;
            }
            String cur = sawDash ? I18n.t("s0732","电台在跑固件（回 2D）")
                    : (lastStray.trim().isEmpty() ? I18n.t("s0733","板上没回音") : I18n.t("s0734","回了杂字节 ") + lastStray.trim());
            if (!cur.equals(last)) {
                cb.log(I18n.t("s0735","还在等：") + cur + I18n.t("s0736","　—— 继续，这会儿去断电、按住 PTT+SK1 再开机"));
                last = cur;
            }
            int sec = (int) ((System.currentTimeMillis() - start) / 1000);
            if (sec / 5 != lastSec) { lastSec = sec / 5; cb.log(I18n.t("s0737","已等 ") + sec + I18n.t("s0738"," 秒 / ") + seconds + I18n.t("s0509"," 秒")); }
            sleep(200);
        }
        if (cb.cancelled()) throw new FlashError(I18n.t("s0739","已停止等待"));
        throw new FlashError(I18n.t("s0740","等了 ") + seconds + I18n.t("s0741"," 秒还没进更新模式。按顺序来：")
                + I18n.t("s0742","① 把电台断电断干净（旋钮关不掉就拔电池）② 按住 ") + model.keys
                + I18n.t("s0743"," 不放 ③ 开机，等 1 秒再松手 —— 绿 LED 亮、屏幕全黑才算进去。")
                + I18n.t("s0744","另外 loader 每次上电只答一次 0x52，万一已经答过又没走完，断一次电重来即可。")).withTag("timeout");
    }

    /** 没握手成时，按线上看到的字节给出能照做的解释。2D = '-' = 电台在正常运行、拒绝了 CPS 命令。 */
    private String noAckText(String stray) {
        String s = stray == null ? "" : stray.trim();
        if (s.contains("2D")) {
            return I18n.t("s0745","电台在正常运行：它的串口协议回了 2D（'-'，拒绝），说明它此刻跑的是固件，不在更新模式。")
                    + I18n.t("s0746","按顺序来：① 断电断干净 ② 按住 ") + model.keys + I18n.t("s0747"," ③ 开机（绿 LED 亮、屏幕全黑），再用「等 loader」。");
        }
        if (s.isEmpty()) {
            return I18n.t("s0748","线上完全没有回应，四级探针也都没接上。两种可能：")
                    + I18n.t("s0749","① 电台不在更新模式 —— 断电断干净，按住 ") + model.keys + I18n.t("s0750"," 再开机（绿 LED 亮、屏幕全黑）；")
                    + I18n.t("s0751","② 这次上电的 0x52 已经答过、后面的步骤也没走完 —— 断一次电再进，就能重新问。");
        }
        return I18n.t("s0752","线上有杂字节（") + s + I18n.t("s0753","），一直没等到 06：多半是电台还在启动过程里，或者这条线只有单向。");
    }

    /** 第 3 步：电台回它的 loader 型号串。对不上时把对方真正说的写进错误里，方便判断是别的机型还是别的版本。 */
    private void exchangeModel() throws FlashError {
        port.write(new byte[]{ACK});
        byte[] got = port.readExact(model.magic.length(), STEP_TIMEOUT);
        if (java.util.Arrays.equals(got, model.magic.getBytes())) return;
        String s = new String(got).trim();
        throw new FlashError(I18n.t("s0754","第 3 步（型号）：电台说自己是「") + (s.isEmpty() ? hex(got) : s)
                + I18n.t("s0755","」，不是 ") + model.magic + "。"
                + I18n.t("s0756","如果这串也是 BFUV32 开头，说明是同系列不同版本，告诉我，我把它加进型号表。")).withTag("model");
    }

    /** 只读识别：跑到第 3 步就停，电台还没开始擦，什么都不会变。 */
    public String probe() throws FlashError {
        // 已经握过手（识别过 / 等过 loader / 刷过）：不用再问 0x52，直接回到记下的那一步
        if (stage >= 2) {
            String pre = I18n.t("s0757","这次上电之前就握过手（") + stageText() + "）";
            try { chain(); return pre + I18n.t("s0758","　loader 就绪：") + model.magic; }
            catch (FlashError e) {
                // 记着的进度对不上了（多半中间断过一次电）：清掉重来，别拿旧进度硬接
                cb.log(I18n.t("s0759","按旧进度没接上（") + brief(e.getMessage()) + I18n.t("s0760","），重新问一遍"));
                disarm();
                port.resetInput();
            }
        }
        if (stage < 1) {
            port.resetInput();
            if (ask52()) mark(1);
            else {
                if (resumeStage()) return I18n.t("s0761","这次的 0x52 之前已经用过，接在「") + stageText() + I18n.t("s0762","」，型号 ") + model.magic;
                throw new FlashError(noAckText(lastStray));
            }
        }
        sleep(LATE_ACK_WAIT);
        port.resetInput();
        port.write(new byte[]{0x4D, 0, 0, 0, 1});
        byte[] step2 = port.readExact(3, STEP_TIMEOUT);
        if (!same(step2, new byte[]{0x4D, 0x01, 0x09}))
            throw new FlashError(I18n.t("s0763","第 2 步（问参数）：电台回了 ") + hex(step2) + I18n.t("s0764","，应为 4D 01 09。")).withTag("param");
        mark(2);
        port.write(new byte[]{ACK});
        byte[] step3 = port.readExact(model.magic.length(), STEP_TIMEOUT);
        String id = new String(step3).trim();
        if (id.startsWith("BFUV32")) {
            // 认出来是 loader 就一次走到底（第 4/5/6 步只是「准备收镜像」，不擦不写），
            // 这样接着点「一键刷入」就不用再问、也不会哑。
            mark(3);
            try { chain(); } catch (FlashError ignored) { }
        }
        return "step2=" + hex(step2) + I18n.t("s0765","　型号=") + (id.isEmpty() ? hex(step3) : id)
                + (id.startsWith("BFUV32") ? "" : I18n.t("s0766","　（不是 DM-32UV 的型号串）"));
    }

    private void sendHeader(String name, int size) throws FlashError {
        byte[] blk = headerBlock(name, size);
        byte[] frame = new byte[2 + HEADER_BLOCK + 2];
        frame[0] = 0x00; frame[1] = (byte) 0xFF;
        System.arraycopy(blk, 0, frame, 2, HEADER_BLOCK);
        int c = Crc.xmodem(blk);
        frame[2 + HEADER_BLOCK] = (byte) (c >> 8);
        frame[3 + HEADER_BLOCK] = (byte) c;
        cb.log(I18n.t("s0767","第 7 步：头块已发，电台开始擦应用区（最长约 15 秒）……"));
        exchange(7, frame, new byte[]{ACK, CRC_REQ}, ERASE_TIMEOUT, I18n.t("s0768","（擦除）"));
    }

    private void sendBlock(int n, byte[] raw, int off, int len) throws FlashError {
        byte[] frame = dataFrame(n, raw, off, len);
        String last = null;
        for (int attempt = 0; attempt <= RETRIES; attempt++) {
            if (attempt > 0) cb.log(I18n.t("s0769","块 ") + n + "：" + last + I18n.t("s0770","，重发（第 ") + attempt + "/" + RETRIES + I18n.t("s0771"," 次）"));
            port.write(new byte[]{STX});
            byte[] got = port.readExact(1, STEP_TIMEOUT);
            if (!(got.length > 0 && (got[0] & 0xFF) == CRC_REQ)) {
                last = I18n.t("s0772","02 收到 ") + hex(got) + I18n.t("s0773"," 而不是 43");
                port.resetInput();
                continue;
            }
            port.write(frame);
            got = port.readExact(1, STEP_TIMEOUT);
            if (got.length > 0 && (got[0] & 0xFF) == ACK) return;
            last = (got.length > 0 && (got[0] & 0xFF) == NAK) ? I18n.t("s0774","被拒（NAK）") : I18n.t("s0775","回了 ") + hex(got);
            port.resetInput();
        }
        throw new FlashError(I18n.t("s0776","第 8 步块 ") + n + "：" + (RETRIES + 1) + I18n.t("s0777"," 次都没成（") + last
                + I18n.t("s0778","）。应用区已经擦了，电台现在开不起来——重新进更新模式再刷一次。"));
    }

    public void flash(byte[] raw, String name) throws FlashError {
        if (raw == null || raw.length == 0) throw new FlashError(I18n.t("s0779","镜像为空"));
        if (raw.length > model.appMax()) {
            throw new FlashError(I18n.t("s0780","镜像 ") + raw.length + I18n.t("s0781"," 字节，放不进 0x") + Integer.toHexString(model.appBase)
                    + "..0x" + Integer.toHexString(model.flashEnd) + "（" + model.appMax() + I18n.t("s0531"," 字节）"));
        }
        int blank = 0;
        for (int i = 0; i < 16 && i < raw.length; i++) if (raw[i] == (byte) 0xFF || raw[i] == 0) blank++;
        if (blank == 16) throw new FlashError(I18n.t("s0782","镜像开头 16 字节全空，这不是应用程序"));

        int total = blocksNeeded(raw.length);
        cb.log(I18n.t("s0780","镜像 ") + raw.length + I18n.t("s0783"," 字节，") + total + I18n.t("s0565"," 块"));
        if (armedFor(port)) {
            cb.log(I18n.t("s0784","loader 刚才已经握手过了（") + ((System.currentTimeMillis() - stageAt) / 1000)
                    + I18n.t("s0785"," 秒前，") + stageText() + I18n.t("s0786","），不再重复发 0x52，直接开写"));
        } else {
            try {
                handshake();
                cb.log(I18n.t("s0787","loader 已握手（") + model.magic + "）");
            } catch (FlashError e) {
                String m = String.valueOf(e.getMessage());
                // 型号/参数对不上：这台机器再怎么等也还是同一个型号，别白等 30 秒、更别拿着错型号往下写
                if ("model".equals(e.tag) || "param".equals(e.tag) || m.contains("型号") || m.contains("第 3 步") || m.contains("第 2 步")) throw e;
                // 线上还哑着：别直接判死。给 30 秒窗口，让用户此刻断电按键进更新模式，握手一成就接着写。
                cb.log(I18n.t("s0788","第一次握手没成（") + e.getMessage() + "）");
                cb.log(I18n.t("s0789","现在开始等 loader：断电 → 按住 ") + model.keys + I18n.t("s0790"," → 开机（绿 LED 亮、屏幕黑），最多等 30 秒，进去就自动接着写"));
                handshakeWaiting(30);
                cb.log(I18n.t("s0787","loader 已握手（") + model.magic + I18n.t("s0791","），开始写"));
            }
        }
        try {
            try {
                sendHeader(name, raw.length);
            } catch (FlashError he) {
                String m = String.valueOf(he.getMessage());
                // 头块完全没回音、而且一个字节都没收到：电台多半刚断过电（握手作废），重接一次再发，应用区还干净
                if (!("silent".equals(he.tag) || m.contains("没有回应"))) throw he;
                cb.log(I18n.t("s0792","头块没回应 —— 电台可能刚断过电，重新接一次 loader 再发头块"));
                disarm();
                handshake();
                sendHeader(name, raw.length);
            }
            for (int i = 0; i < total; i++) {
                if (cb.cancelled()) throw new FlashError(I18n.t("s0793","已取消（应用区已擦，重刷才能开机）"));
                int off = i * BLOCK;
                int len = Math.min(BLOCK, raw.length - off);
                sendBlock((i + 1) & 0xFF, raw, off, len);
                cb.progress(i + 1, total);
            }
            port.write(new byte[]{EOT});
            port.readExact(1, 500);  // 电台可能先回一个 ACK 再重启，不强制
        } catch (FlashError e) {
            disarm();                // 这一轮废了：下次从头握手，别拿旧状态硬写
            throw e;
        }
        disarm();
        cb.log(I18n.t("s0794","写完，电台正在重启"));
    }

    /** 日志里只留一句，别把整段「按住 PTT+SK1」的说明贴进扫描循环。 */
    static String brief(String s) {
        if (s == null) return I18n.t("s0795","（无）");
        int nl = s.indexOf('\n');
        String one = nl > 0 ? s.substring(0, nl) : s;
        return one.length() <= 46 ? one : one.substring(0, 46) + "…";
    }

    static String hex(byte[] b) {        if (b == null || b.length == 0) return I18n.t("s0229","（空）");
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < 24; i++) s.append(String.format("%02X ", b[i]));
        return s.toString().trim();
    }

    static void sleep(int ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
