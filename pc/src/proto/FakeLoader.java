package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 电台那一侧的 13.2，做成一个 Port：每一步都按协议校验，记下写进去的每一块。
 * 用来在没有电台、没有线的情况下证明写入器本身是对的（官方 serial_loader.py 的 FakeBootloader 的移植）。
 */
public final class FakeLoader implements Port {
    private final byte[] magic;
    private final ByteArrayOutputStream in = new ByteArrayOutputStream();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private int state = 1;
    private final Set<Integer> corrupt = new HashSet<>();
    private boolean silent, badStep2;
    private int eraseReads = 5, delay, expectN = 1;
    private final List<byte[]> blocks = new ArrayList<>();
    private byte[] header;
    public int naks;
    public boolean done;
    public final List<String> errors = new ArrayList<>();

    public FakeLoader(Loader.Model model) { this.magic = model.magic.getBytes(); }

    public FakeLoader corruptAt(int blockNo) { corrupt.add(blockNo); return this; }
    public FakeLoader silent() { silent = true; return this; }
    public FakeLoader badStep2() { badStep2 = true; return this; }

    public byte[] image() {
        if (header == null) return new byte[0];
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] b : blocks) all.write(b, 0, b.length);
        byte[] a = all.toByteArray();
        int n = Math.min(a.length, ((header[0] & 0xFF) << 24 | (header[1] & 0xFF) << 16
                | (header[2] & 0xFF) << 8 | (header[3] & 0xFF)));
        byte[] r = new byte[n];
        System.arraycopy(a, 0, r, 0, n);
        return r;
    }

    @Override public void write(byte[] b) {
        if (silent) return;
        in.write(b, 0, b.length);
        while (step()) { /* 一条一条往下走 */ }
    }

    @Override public byte[] readExact(int n, int timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            if (delay > 0) {
                delay--;
                try { Thread.sleep(1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            } else if (out.size() > 0) {
                byte[] all = out.toByteArray();
                int take = Math.min(n, all.length);
                byte[] r = new byte[take];
                System.arraycopy(all, 0, r, 0, take);
                out.reset();
                out.write(all, take, all.length - take);
                return r;
            } else {
                try { Thread.sleep(1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            if (System.currentTimeMillis() >= end) return new byte[0];
        }
    }

    @Override public void resetInput() { out.reset(); }

    private boolean take(byte[] want) {
        byte[] ib = in.toByteArray();
        if (ib.length < want.length) return false;
        for (int i = 0; i < want.length; i++) if (ib[i] != want[i]) return false;
        in.reset();
        in.write(ib, want.length, ib.length - want.length);
        return true;
    }

    private void emit(int... bytes) { for (int b : bytes) out.write(b); }

    private boolean step() {
        byte[] ib = in.toByteArray();
        if (ib.length == 0) return false;
        if (state >= 1 && state <= 6) {
            byte[] want; byte[] answer;
            switch (state) {
                case 1: want = new byte[]{0x52}; answer = new byte[]{Loader.ACK}; break;
                case 2: want = new byte[]{0x4D, 0, 0, 0, 1}; answer = new byte[]{0x4D, 1, 9}; break;
                case 3: want = new byte[]{Loader.ACK}; answer = magic; break;
                case 4: want = new byte[]{0x45, 0, 0, 0, 0}; answer = new byte[]{Loader.ACK}; break;
                case 5: want = new byte[]{0x31}; answer = new byte[]{Loader.CRC_REQ}; break;
                default: want = new byte[]{Loader.SOH}; answer = new byte[]{Loader.CRC_REQ}; break;
            }
            if (ib.length < want.length) return false;
            if (!take(want)) {
                errors.add(I18n.t("s0456","第 ") + state + I18n.t("s0703"," 步收到 ") + Loader.hex(ib));
                in.reset();
                return false;
            }
            if (state == 2 && badStep2) answer = new byte[]{0x4D, 1, 8};
            for (byte b : answer) out.write(b);
            state++;
            return true;
        }
        if (state == 7) {
            int need = 2 + Loader.HEADER_BLOCK + 2;
            if (ib.length < need) return false;
            byte[] frame = new byte[need];
            System.arraycopy(ib, 0, frame, 0, need);
            in.reset();
            in.write(ib, need, ib.length - need);
            byte[] blk = new byte[Loader.HEADER_BLOCK];
            System.arraycopy(frame, 2, blk, 0, Loader.HEADER_BLOCK);
            int c = ((frame[need - 2] & 0xFF) << 8) | (frame[need - 1] & 0xFF);
            if ((frame[0] & 0xFF) != 0x00 || (frame[1] & 0xFF) != 0xFF || c != Crc.xmodem(blk)) {
                errors.add(I18n.t("s0704","头块 CRC"));
                out.write(Loader.NAK);
                return true;
            }
            int nul = 0;
            while (nul < blk.length && blk[nul] != 0) nul++;
            String name = new String(blk, 0, nul);
            int s = nul + 1, e = s;
            while (e < blk.length && blk[e] != 0) e++;
            int size = Integer.parseInt(new String(blk, s, e - s).trim());
            header = new byte[]{ (byte) (size >>> 24), (byte) (size >>> 16), (byte) (size >>> 8), (byte) size };
            delay = eraseReads;
            emit(Loader.ACK, Loader.CRC_REQ);
            state = 8;
            return true;
        }
        if (state == 8) {
            int c = ib[0] & 0xFF;
            in.reset();
            in.write(ib, 1, ib.length - 1);
            if (c == Loader.STX) { emit(Loader.CRC_REQ); state = 9; }
            else if (c == Loader.EOT) { emit(Loader.ACK); done = true; state = 10; }
            else errors.add(String.format(I18n.t("s0705","等 02 或 04，收到 %02X"), c));
            return true;
        }
        if (state == 9) {
            int need = 2 + Loader.BLOCK + 2;
            if (ib.length < need) return false;
            byte[] frame = new byte[need];
            System.arraycopy(ib, 0, frame, 0, need);
            in.reset();
            in.write(ib, need, ib.length - need);
            int n = frame[0] & 0xFF;
            if (corrupt.contains(n)) { corrupt.remove(n); frame[10] ^= 0x40; }
            byte[] data = new byte[Loader.BLOCK];
            System.arraycopy(frame, 2, data, 0, Loader.BLOCK);
            int c = ((frame[need - 2] & 0xFF) << 8) | (frame[need - 1] & 0xFF);
            boolean ok = (frame[1] & 0xFF) == (0xFF - n) && c == Crc.xmodem(data);
            if (ok && n != (expectN & 0xFF)) { errors.add(I18n.t("s0706","块号 ") + n + I18n.t("s0707","，应为 ") + (expectN & 0xFF)); ok = false; }
            if (ok) { blocks.add(data); expectN++; emit(Loader.ACK); }
            else { naks++; emit(Loader.NAK); }
            state = 8;
            return true;
        }
        in.reset();
        return false;
    }
}
