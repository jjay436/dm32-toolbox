package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * 主机端模拟一颗 HR_C7000：boot ROM 打招呼 → 收 0x18 块 → 0x1B 启动 → 之后按 stub 的帧办事。
 * 用来在没有电台的情况下验证 RomLoader 的帧构造、校验、扇区写、读、软复位。
 */
public class RomTest {

    static class Fake implements Port {
        final ByteArrayOutputStream toHost = new ByteArrayOutputStream();
        final byte[] progmem = new byte[0x100000];
        int phase = 0;          // 0 等应答, 1 装块, 2 stub 在跑
        int blocks = 0;
        int board = 0, flags = 0;
        boolean reset = false;
        final StringBuilder log = new StringBuilder();

        boolean greeted = false;
        int empties = 0;

        Fake() {
            Arrays.fill(progmem, (byte) 0xFF);
            for (int i = 0; i < progmem.length; i++) progmem[i] = (byte) (i * 7);   // 有内容，逼它去写
        }

        void push(byte[] b) { toHost.write(b, 0, b.length); }

        @Override public void write(byte[] b) {
            if (phase == 0) {
                if (greeted && Arrays.equals(b, RomLoader.ROM_REPLY)) { phase = 1; push(RomLoader.ROM_ACK); }
                return;
            }
            if (phase == 1) {
                if (b.length >= 4 && b[0] == 0x02 && b[1] == 0x18) { blocks++; push(RomLoader.ROM_ACK); return; }
                if (b.length >= 4 && b[0] == 0x02 && b[1] == 0x1B) { phase = 2; push(RomLoader.ROM_ACK); return; }
                return;
            }
            stub(b);
        }

        void stub(byte[] f) {
            if (f.length < 6 || f[0] != 0x02 || f[5] != 0x03) { log.append("坏帧\n"); return; }
            int op = f[1] & 0xFF;
            int len = ((f[2] & 0xFF) << 8) | (f[3] & 0xFF);
            byte[] p = Arrays.copyOfRange(f, 6, 6 + len);
            int sum = 0;
            for (byte x : p) sum += x & 0xFF;
            if ((sum & 0xFF) != (f[4] & 0xFF)) { reply(0x0A, new byte[0]); return; }
            switch (op) {
                case 0x01: {
                    byte[] r = new byte[43];
                    byte[] magic = "C7STUB".getBytes();
                    System.arraycopy(magic, 0, r, 0, 6);
                    r[6] = 7;
                    r[7] = 0x04; r[8] = 0x00;
                    r[17] = (byte) board;
                    r[18] = (byte) flags;
                    reply(0x05, r);
                    return;
                }
                case 0x02: {                        // peek：回 4 字节「内存内容」
                    byte[] r = new byte[4];
                    // 冒充一个按真实时间倒数的 24 MHz 计时器
                    int v = (int) (-(System.currentTimeMillis() * 24000L));
                    r[0] = (byte) v; r[1] = (byte) (v >> 8); r[2] = (byte) (v >> 16); r[3] = (byte) (v >> 24);
                    reply(0x05, r);
                    return;
                }
                case 0x03:                          // poke
                    if (u32(p, 0) == 0x11000000) reset = true;
                    reply(0x05, new byte[0]);
                    return;
                case 0x0D:                          // CONFIG
                    board = 1; flags = 0;
                    reply(0x05, new byte[0]);
                    return;
                case 0x05: {                        // SPI
                    int rxLen = ((p[8] & 0xFF) << 8) | (p[9] & 0xFF);
                    byte[] r = new byte[rxLen];
                    if (rxLen == 3) { r[0] = (byte) 0xEF; r[1] = 0x40; r[2] = 0x18; }
                    reply(0x05, r);
                    return;
                }
                case 0x07: {                        // SUMS
                    int addr = u32(p, 6);
                    int count = ((p[10] & 0xFF) << 8) | (p[11] & 0xFF);
                    byte[] r = new byte[count * 5];
                    for (int i = 0; i < count; i++) {
                        byte[] sec = Arrays.copyOfRange(progmem, addr + i * 4096, addr + i * 4096 + 4096);
                        int crc = crc32(sec);
                        r[i * 5] = (byte) (crc >>> 24); r[i * 5 + 1] = (byte) (crc >> 16);
                        r[i * 5 + 2] = (byte) (crc >> 8); r[i * 5 + 3] = (byte) crc;
                        boolean blank = true;
                        for (byte x : sec) if (x != (byte) 0xFF) { blank = false; break; }
                        r[i * 5 + 4] = (byte) (blank ? 1 : 0);
                    }
                    reply(0x05, r);
                    return;
                }
                case 0x09: {                        // READ
                    int addr = u32(p, 6);
                    int count = p[8] & 0xFF;
                    for (int i = 0; i < count; i++) {
                        byte[] sec = Arrays.copyOfRange(progmem, addr + i * 4096, addr + i * 4096 + 4096);
                        byte[] r = new byte[7 + 4096];
                        int crc = crc32(sec);
                        r[0] = (byte) (crc >>> 24); r[1] = (byte) (crc >> 16);
                        r[2] = (byte) (crc >> 8); r[3] = (byte) crc;
                        r[4] = 0;               // 不压缩
                        r[5] = (byte) (4096 >> 8); r[6] = (byte) 4096;
                        System.arraycopy(sec, 0, r, 7, 4096);
                        reply(0x05, r);
                    }
                    return;
                }
                case 0x0E: {                        // WRITE
                    int addr = u32(p, 6);
                    int n = p.length - 10;
                    if (n == 4096) System.arraycopy(p, 10, progmem, addr, 4096);
                    else if (n == 0) for (int i = 0; i < 4096; i++) progmem[addr + i] = (byte) 0xFF;
                    else { reply(0x0E, new byte[0]); return; }
                    byte[] sec = Arrays.copyOfRange(progmem, addr, addr + 4096);
                    int crc = crc32(sec);
                    reply(0x05, new byte[]{(byte) (crc >>> 24), (byte) (crc >> 16), (byte) (crc >> 8), (byte) crc});
                    return;
                }
                default:
                    reply(0x0B, new byte[0]);
            }
        }

        void reply(int status, byte[] body) {
            int sum = 0;
            for (byte x : body) sum += x & 0xFF;
            byte[] f = new byte[6 + body.length];
            f[0] = 0x02; f[1] = (byte) status;
            f[2] = (byte) (body.length >> 8); f[3] = (byte) body.length;
            f[4] = (byte) sum; f[5] = 0x03;
            System.arraycopy(body, 0, f, 6, body.length);
            push(f);
        }

        @Override public byte[] readExact(int n, int timeoutMs) {
            byte[] all = toHost.toByteArray();
            int take = Math.min(n, all.length);
            if (take == 0) {
                // 上电后过一小会儿才打招呼（真实 ROM 就是这样，主机得在 48 ms 内回）
                if (!greeted && ++empties >= 2) { greeted = true; push(RomLoader.ROM_HELLO); empties = 0; }
                try { Thread.sleep(Math.min(timeoutMs, 2)); } catch (InterruptedException ignored) { }
                all = toHost.toByteArray();
                take = Math.min(n, all.length);
                if (take == 0) return new byte[0];
            }
            byte[] out = Arrays.copyOf(all, take);
            toHost.reset();
            toHost.write(all, take, all.length - take);
            return out;
        }

        @Override public void resetInput() { toHost.reset(); }
    }

    static int u32(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    static int crc32(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b, 0, b.length);
        return (int) c.getValue();
    }

    public static void main(String[] a) throws Exception {
        byte[] stub = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("assets/c7000-stub.bin"));
        Fake f = new Fake();
        RomLoader rl = new RomLoader(f, new RomLoader.Listener() {
            public void log(String s) { System.out.println("  " + s); }
            public void progress(int d, int t) { }
            public boolean cancelled() { return false; }
        });
        rl.enter(stub, 5);
        check("stub 版本", rl.version() == 7);
        rl.configure();
        check("flash ID", "EF4018".equals(rl.checkId()));

        // 读一段
        byte[] got = rl.readProgram(0xC000, 4096 * 3);
        check("读回的字节数", got.length == 4096 * 3);
        check("读回内容正确", got[100] == f.progmem[0xC000 + 100]);

        // 写：造 8 个扇区的镜像，其中两个扇区故意与电台相同
        byte[] img = new byte[4096 * 8];
        for (int i = 0; i < img.length; i++) img[i] = (byte) (i * 13 + 5);
        System.arraycopy(f.progmem, 0xC000 + 4096 * 2, img, 4096 * 2, 4096);
        System.arraycopy(f.progmem, 0xC000 + 4096 * 5, img, 4096 * 5, 4096);
        int written = rl.writeProgram(img, 0xC000, 0xC000, 0x100000);
        check("只写了 6 个扇区（2 个本来就一样）", written == 6);
        check("整段写进去了", crc32(img) == crc32(Arrays.copyOfRange(f.progmem, 0xC000, 0xC000 + img.length)));
        check("垫的块数合理", f.blocks == Math.ceil(stub.length / 256.0));

        rl.resetChip();
        check("软复位发了", f.reset);

        // 再写同一份：应该一个扇区都不写
        int again = rl.writeProgram(img, 0xC000, 0xC000, 0x100000);
        check("内容一致时零写入", again == 0);

        System.out.println("全部通过");
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + what);
        if (!ok) System.exit(1);
    }
}
