package com.dm32.toolbox;

import java.util.ArrayList;
import java.util.List;

/** 离线自检：拿模拟 loader 把整条写入流程跑一遍。线不认、电台不在手边时，至少能证明工具本身没坏。 */
public final class SelfTest {

    public interface Sink { void line(String s, boolean ok); }

    public static boolean run(Sink sink, StringBuilder log) {
        List<String> fails = new ArrayList<>();
        final StringBuilder buf = log;

        // 1. CRC 校验值（官方自带的向量）
        int c = Crc.xmodem("123456789".getBytes());
        if (c != 0x31C3) fails.add(I18n.t("s0967","CRC-16/XMODEM 校验值 ") + Integer.toHexString(c) + I18n.t("s0968","，应为 31C3"));
        sink.line(I18n.t("s0967","CRC-16/XMODEM 校验值 ") + String.format("%04X", c), c == 0x31C3);

        // 2. 头块与数据帧的形状
        byte[] hb = Loader.headerBlock("rfoundry_dm32_codec.bin", 870000);
        String hs = new String(hb, 0, 30).trim();
        boolean hbOk = hb.length == Loader.HEADER_BLOCK
                && hs.startsWith("rfoundry_dm32_codec.bin") && hs.contains("870000");
        if (!hbOk) fails.add(I18n.t("s0969","头块格式不对：[") + hs + "]");
        sink.line(I18n.t("s0970","头块 128 字节、文件名 + 十进制长度"), hbOk);

        byte[] f = Loader.dataFrame(256, new byte[]{1, 2}, 0, 2);
        boolean fOk = f.length == 1028 && f[0] == 0 && (f[1] & 0xFF) == 0xFF;
        if (!fOk) fails.add(I18n.t("s0971","数据帧长度/块号补码不对"));
        sink.line(I18n.t("s0972","数据帧 1028 字节，块号 256 回绕成 00 FF"), fOk);

        // 3. 整片写入：301 块（块号会回绕），逐字节比对
        final int size = 300 * 1024 + 517;
        byte[] raw = new byte[size];
        for (int i = 0; i < size; i++) raw[i] = (byte) ((i * 31 + (i >> 10)) & 0xFF);
        FakeLoader fake = new FakeLoader(Loader.DM32);
        Loader.Listener quiet = new Loader.Listener() {
            public void log(String s) { if (buf != null) buf.append(s).append('\n'); }
            public void progress(int d, int t) { }
            public boolean cancelled() { return false; }
        };
        try {
            new Loader(fake, Loader.DM32, quiet).flash(raw, "self-test.bin");
            byte[] got = fake.image();
            boolean same = got.length == raw.length;
            for (int i = 0; same && i < raw.length; i++) same = got[i] == raw[i];
            if (!same) fails.add(I18n.t("s0973","写进去的 ") + got.length + I18n.t("s0974"," 字节和原镜像不一致"));
            if (!fake.done) fails.add(I18n.t("s0975","没有收到 04 结束"));
            if (!fake.errors.isEmpty()) fails.add(I18n.t("s0976","电台侧报错：") + fake.errors.get(0));
            sink.line(I18n.t("s0977","300 KB 整片写入：") + Loader.blocksNeeded(size) + I18n.t("s0978"," 块，逐字节一致"), same && fake.done);
        } catch (FlashError e) {
            fails.add(I18n.t("s0979","整片写入失败：") + e.getMessage());
            sink.line(I18n.t("s0980","300 KB 整片写入失败：") + e.getMessage(), false);
        }

        // 4. 坏块重传：第 5 块第一次传输被打坏，应该 NAK 后自己重发成功
        FakeLoader bad = new FakeLoader(Loader.DM32).corruptAt(5);
        try {
            new Loader(bad, Loader.DM32, quiet).flash(raw, "nak.bin");
            boolean ok = bad.naks >= 1 && bad.image().length == size;
            if (!ok) fails.add(I18n.t("s0981","坏块没有走重发路径"));
            sink.line(I18n.t("s0982","坏块重发：NAK ") + bad.naks + I18n.t("s0983"," 次后仍成功"), ok);
        } catch (FlashError e) {
            fails.add(I18n.t("s0984","坏块重发失败：") + e.getMessage());
            sink.line(I18n.t("s0985","坏块重发失败"), false);
        }

        // 5. 电台不回应 → 必须报错，且提示更新模式
        try {
            new Loader(new FakeLoader(Loader.DM32).silent(), Loader.DM32, new Loader.Listener() {
                public void log(String s) { }
                public void progress(int d, int t) { }
                public boolean cancelled() { return false; }
            }).flash(raw, "silent.bin");
            fails.add(I18n.t("s0986","电台不回应时居然报成功"));
            sink.line(I18n.t("s0987","电台不回应时必须失败"), false);
        } catch (FlashError e) {
            boolean ok = "timeout".equals(e.tag) || "silent".equals(e.tag) || e.getMessage().contains("更新模式");
            sink.line(I18n.t("s0988","电台不回应 → 提示进更新模式"), ok);
            if (!ok) fails.add(I18n.t("s0989","不回应时的提示没写清怎么办"));
        }

        // 6. 型号不符 → 必须停
        try {
            new Loader(new FakeLoader(Loader.DM32).badStep2(), Loader.DM32, quiet).flash(raw, "m.bin");
            fails.add(I18n.t("s0990","型号不符时没有停"));
            sink.line(I18n.t("s0991","型号不符必须停"), false);
        } catch (FlashError e) {
            sink.line(I18n.t("s0992","型号不符 → 停止并说明"), true);
        }

        for (String s : fails) if (log != null) log.append(I18n.t("s0028","失败：")).append(s).append('\n');
        return fails.isEmpty();
    }
}
