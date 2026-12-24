import com.dm32.toolbox.DebugLink;
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.FontPack;
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.Radio;
import com.dm32.toolbox.Remote;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.SwingUtilities;

/**
 * 设置 → 字库与语言：OpenDMR 0.10.1 以后的外部 Flash 语言区。
 *
 * <pre>
 *   0x280000 + n×0x4000   8 个语言槽，每个 16 KB，自带头 DM32LANG
 *   0x2A0000              字库目录（一扇区，DM32FDIR，16 条 {名字, 地址, 长度, CRC-32}）
 *   0x2A1000 起           字库本体（cjk.bin，约 3.95 MB，DM32FNT1 头）
 * </pre>
 *
 * 写顺序照固件的检查顺序来：先本体、再目录、最后语言槽。中途断电最多是界面回英文，重刷一遍就回来。
 * 只动 0x280000–0x68C000；程序区和码表一个字节不碰。写之前按实物判据（0x2A1000 的头）确认这块区在，
 * 不看族名猜。
 */
class Fonts {
    static boolean busy;
    static int pct = -1;
    static String note = "";
    static byte[] fntRaw;
    static String fntName = "";
    static byte[] langRaw;
    static String langName = "";

    static final Charset ASCII = Charset.forName("US-ASCII");
    static final Charset UTF8 = Charset.forName("UTF-8");

    static File dir() {
        File f = new File(System.getProperty("user.home"), "Desktop/DM32-PC/font");
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    static void setStage(String s) {
        Radio.stage = s == null ? "" : s;
        Ui.paintState();
    }

    static void setNote(String s) {
        note = s == null ? "" : s;
        SwingUtilities.invokeLater(Ui::refresh);
    }

    static void setPct(int p) {
        pct = p;   // 进度只走顶栏状态，别每扇区重建一次界面
    }

    static String hex(int v) {
        return "0x" + Integer.toHexString(v).toUpperCase();
    }

    static String mb(long n) {
        return String.format(java.util.Locale.US, "%.2f MB", n / 1048576.0);
    }

    static boolean head(byte[] b, String magic) {
        if (b == null || b.length < magic.length()) return false;
        for (int i = 0; i < magic.length(); i++) if (b[i] != (byte) magic.charAt(i)) return false;
        return true;
    }

    static long crc(int v) {
        return ((long) v) & 0xFFFFFFFFL;
    }

    // ------------------------------------------------------------------ 读（只读）

    static void read() {
        if (busy) {
            Ui.alert(I18n.t("s1200", "正忙着，等这一轮写完"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s1201", "写频线没通：把线插到底、电台开着，再去「连接」页点一次自动找线"));
            return;
        }
        busy = true;
        Radio.busy = true;
        Radio.err = "";
        setStage(I18n.t("s1202", "读语言与字库"));
        setNote(I18n.t("s1203", "正在读 0x280000…（8 个语言槽 + 目录 + 字库头，只读）"));
        new Thread(() -> {
            Ser.sniff = false;
            StringBuilder sb = new StringBuilder();
            try {
                Link link = new Link(Ser.port);
                DebugLink dl = new DebugLink(link, 6000);
                try {
                    sb.append(I18n.t("s1204", "固件：")).append(dl.version()).append('\n');
                } catch (Throwable t) {
                    sb.append(I18n.t("s1205", "固件版本没问到（不影响后面）")).append('\n');
                }
                int used = 0;
                for (int i = 0; i < FontPack.SLOT_COUNT; i++) {
                    byte[] sec = dl.cpsReadBig(10, FontPack.slotAddr(i), 4096, 1);
                    int n = FontPack.slotCheck(sec);
                    if (n < 0) {
                        sb.append(I18n.t("s1206", "槽 ")).append(i + 1).append(I18n.t("s1207", "：空")).append('\n');
                    } else {
                        used++;
                        sb.append(I18n.t("s1206", "槽 ")).append(i + 1).append("：")
                                .append(FontPack.slotCode(sec)).append(" · ").append(FontPack.slotName(sec))
                                .append(" · ").append(n).append(I18n.t("s1208", " 条文字")).append('\n');
                    }
                }
                sb.append(I18n.t("s1209", "语言槽用了 ")).append(used).append("/8").append('\n');
                byte[] dsec = dl.cpsReadBig(10, FontPack.DIR_ADDR, 4096, 1);
                List<FontPack.DirEntry> es = FontPack.parseDir(dsec);
                if (es.isEmpty()) {
                    sb.append(I18n.t("s1210", "字库目录：空（或那一扇区不是 DM32FDIR）")).append('\n');
                } else {
                    sb.append(I18n.t("s1211", "字库目录：")).append(es.size()).append(I18n.t("s1212", " 条")).append('\n');
                    for (FontPack.DirEntry e : es) {
                        sb.append("    ").append(e.name).append(" · ").append(e.mb())
                                .append(" @").append(hex(e.addr)).append('\n');
                    }
                }
                byte[] head = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
                FontPack.DirEntry real = FontPack.entryFromHeader(head, FontPack.FONT_ADDR);
                if (real == null) {
                    sb.append(I18n.t("s1213", "字库本体：0x2A1000 上没有 DM32FNT1 头 —— 这台没有语言/字库区，或者字库还没写过"));
                } else {
                    sb.append(I18n.t("s1214", "字库本体：")).append(real.name).append(" · ").append(real.mb())
                            .append(I18n.t("s1215", "，可以写"));
                }
                Ser.log(I18n.t("s1216", "读语言/字库完成"));
                setNote(sb.toString());
            } catch (Throwable t) {
                sb.append('\n').append(I18n.t("s1217", "读到一半出错：")).append(String.valueOf(t.getMessage()));
                Radio.err = String.valueOf(t.getMessage());
                Ser.log(I18n.t("s1218", "读语言/字库失败：") + Radio.err);
                setNote(sb.toString());
            } finally {
                Ser.sniff = true;
                busy = false;
                Radio.busy = false;
                setStage("");
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-font-read").start();
    }

    // ------------------------------------------------------------------ 本地文件 / 下载

    static void takeFont(File f) {
        try {
            byte[] raw = Files.readAllBytes(f.toPath());
            FontPack.Fnt fnt = FontPack.parseFnt(raw);
            fntRaw = raw;
            fntName = f.getName();
            setNote(I18n.t("s1219", "字库就位：") + f.getName() + " · " + fnt.name + " · " + fnt.mb()
                    + I18n.t("s1220", "（头和 CRC-32 都对上了）"));
        } catch (Throwable t) {
            fntRaw = null;
            fntName = "";
            setNote(I18n.t("s1221", "这份字库不能用：") + t.getMessage());
        }
    }

    static void takeLang(File f) {
        try {
            byte[] raw = Files.readAllBytes(f.toPath());
            String json = new String(raw, UTF8);
            FontPack.Lang lang = FontPack.parseLang(json);
            byte[] sec = FontPack.buildSlot(lang);
            langRaw = raw;
            langName = f.getName();
            setNote(I18n.t("s1222", "语言就位：") + f.getName() + " · " + lang.code + " " + lang.name
                    + " · " + lang.strings.size() + I18n.t("s1223", " 条文字，编成 16 KB 槽没问题"));
        } catch (Throwable t) {
            langRaw = null;
            langName = "";
            setNote(I18n.t("s1224", "这份语言文件不能用：") + t.getMessage());
        }
    }

    /** 下 cjk.bin（font=true）或 zh.json，三条线路依次试。 */
    static void download(final boolean font) {
        if (busy) {
            Ui.alert(I18n.t("s1200", "正忙着，等这一轮写完"));
            return;
        }
        final String file = font ? "cjk.bin" : "zh.json";
        busy = true;
        setStage(I18n.t("s1225", "下载 ") + file);
        setNote(I18n.t("s1226", "正在下 ") + file + I18n.t("s1227", "（先直连，连不上自动换 jsDelivr / ghproxy）"));
        new Thread(() -> {
            try {
                String[] urls = FontPack.urlsFor(file);
                byte[] data = null;
                Throwable last = null;
                for (int i = 0; i < urls.length && data == null; i++) {
                    final int line = i;
                    Ser.log(I18n.t("s1228", "字库下载：") + urls[i]);
                    try {
                        data = Remote.fetch(urls[i], (got, total, what) -> {
                            if (total > 0 && (got / 262144) != ((got - 16384) / 262144)) {
                                setNote(I18n.t("s1226", "正在下 ") + file + "  " + (got * 100 / total) + "%（" + mb(got) + "）"
                                        + (line == 0 ? "" : I18n.t("s1229", " · 备线 ") + line));
                            }
                        });
                    } catch (Throwable t) {
                        last = t;
                        Ser.log(I18n.t("s1230", "这条没成：") + t.getMessage());
                    }
                }
                if (data == null) throw last != null ? last : new IllegalStateException(I18n.t("s1231", "三条线路都没拿到"));
                Files.write(new File(dir(), file).toPath(), data);
                if (font) {
                    FontPack.Fnt f = FontPack.parseFnt(data);
                    fntRaw = data;
                    fntName = file;
                    setNote(I18n.t("s1232", "下好了并核对通过：") + f.name + " · " + f.mb()
                            + I18n.t("s1233", "\n已存一份到 ") + new File(dir(), file).getAbsolutePath());
                } else {
                    String json = new String(data, UTF8);
                    FontPack.Lang lang = FontPack.parseLang(json);
                    byte[] sec = FontPack.buildSlot(lang);
                    langRaw = data;
                    langName = file;
                    setNote(I18n.t("s1232", "下好了并核对通过：") + lang.code + " " + lang.name + " · "
                            + lang.strings.size() + I18n.t("s1223", " 条文字，编成 16 KB 槽没问题")
                            + I18n.t("s1233", "\n已存一份到 ") + new File(dir(), file).getAbsolutePath());
                }
                Ser.log(I18n.t("s1234", "字库下载完成：") + data.length + I18n.t("s1235", " 字节"));
            } catch (Throwable t) {
                Radio.err = String.valueOf(t.getMessage());
                Ser.log(I18n.t("s1236", "字库下载失败：") + Radio.err);
                setNote(I18n.t("s1236", "字库下载失败：") + Radio.err
                        + I18n.t("s1237", "\n\n能做的：隔一会儿再点一次；或者从 opendmr-languages 仓库手动下载，再用「选本地文件」"));
            } finally {
                busy = false;
                setStage("");
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-font-dl").start();
    }

    /** 只重建目录：本体已经在电台里、只差目录那一步没过时用。 */
    static void rebuildDir() {
        if (busy) {
            Ui.alert(I18n.t("s1200", "正忙着，等这一轮写完"));
            return;
        }
        if (fntRaw == null) {
            Ui.alert(I18n.t("s1238", "先选一份 cjk.bin（只是拿它的名字对照，本体不动）"));
            return;
        }
        run(2);
    }

    static void writeFont() {
        if (fntRaw == null) {
            Ui.alert(I18n.t("s1239", "先选一份 cjk.bin，或者点「下一份」"));
            return;
        }
        run(0);
    }

    static void writeLang() {
        if (langRaw == null) {
            Ui.alert(I18n.t("s1240", "先选一份 zh.json，或者点「下一份」"));
            return;
        }
        run(1);
    }

    // ------------------------------------------------------------------ 写

    private static void run(final int mode) {
        if (busy) {
            Ui.alert(I18n.t("s1200", "正忙着，等这一轮写完"));
            return;
        }
        if (!Ser.ensureOpen()) {
            Ui.alert(I18n.t("s1201", "写频线没通：把线插到底、电台开着，再去「连接」页点一次自动找线"));
            return;
        }
        busy = true;
        Radio.busy = true;
        Radio.err = "";
        pct = -1;
        setStage(I18n.t("s1241", "写字库"));
        new Thread(() -> {
            Ser.sniff = false;
            StringBuilder sb = new StringBuilder();
            try {
                Link link = new Link(Ser.port);
                DebugLink dl = new DebugLink(link, 8000);

                byte[] head = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
                byte[] dsec = dl.cpsReadBig(10, FontPack.DIR_ADDR, 4096, 1);
                boolean region = head(head, "DM32FNT1") || head(dsec, "DM32FDIR");
                if (!region) {
                    throw new FlashError(I18n.t("s1242", "0x2A1000 头是「") + show8(head) + I18n.t("s1243", "」，0x2A0000 头是「")
                            + show8(dsec) + I18n.t("s1244", "」：这台没有 OpenDMR 的语言/字库区，一个字都没写。\n"
                            + "0x280000 那块是 OpenDMR 0.10.1 以后才有的；中文优化版字库编在固件里、原厂和 WaveX 没有这块空间。"));
                }
                try {
                    dl.speedUp(() -> {
                        try {
                            dl.sectorCrc(FontPack.FONT_ADDR);
                            return true;
                        } catch (Throwable t) {
                            return false;
                        }
                    });
                } catch (Throwable ignored) {
                }
                sb.append(I18n.t("s1245", "链路已通（现在 ") ).append(dl.baud()).append(I18n.t("s1246", "），开工")).append('\n');

                if (mode == 2) {
                    dirOnlyStep(dl, sb);
                } else if (mode == 0) {
                    writeFontStep(dl, sb);
                    if (langRaw != null) writeLangStep(dl, sb);
                } else {
                    writeLangStep(dl, sb);
                }
                try {
                    dl.reloadLang();
                } catch (Throwable ignored) {
                }
                sb.append('\n').append(I18n.t("s1247", "写完了。到电台「设置 → 界面语言」里选一次中文（或关机再开），界面就换过来；信道名里的中文也能显示。"));
                Radio.err = "";
                Ser.log(I18n.t("s1248", "字库与语言写完成"));
                pct = 100;
            } catch (Throwable t) {
                Radio.err = String.valueOf(t.getMessage());
                sb.append('\n').append(I18n.t("s1249", "没写成：")).append(Radio.err)
                        .append(I18n.t("s1250", "\n\n电台原来那份还在：字库区随时可以重刷，最多是界面回英文。"));
                Ser.log(I18n.t("s1251", "字库写入失败：") + Radio.err.replace('\n', ' '));
            } finally {
                Ser.sniff = true;
                busy = false;
                Radio.busy = false;
                setStage("");
                note = sb.toString();
                SwingUtilities.invokeLater(Ui::refresh);
            }
        }, "dm32-font-write").start();
    }

    static String show8(byte[] b) {
        if (b == null || b.length < 8) return I18n.t("s1252", "读不到");
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            int c = b[i] & 0xFF;
            s.append(c >= 0x20 && c <= 0x7E ? (char) c : '.');
        }
        return s.toString();
    }

    /** 一扇区一扇区写，写之前先比 CRC：一样的扇区跳过（省时间，也少磨损）。 */
    static int writeImage(DebugLink dl, int base, byte[] data, StringBuilder sb) throws FlashError {
        int pad = ((data.length + 4095) / 4096) * 4096;
        byte[] img = new byte[pad];
        Arrays.fill(img, (byte) 0xFF);
        System.arraycopy(data, 0, img, 0, data.length);
        int total = pad / 4096;
        int rewritten = 0;
        for (int i = 0; i < total; i++) {
            int addr = base + i * 4096;
            byte[] sec = Arrays.copyOfRange(img, i * 4096, (i + 1) * 4096);
            long want = crc(FontPack.crc32(sec, 0, sec.length));
            boolean same = false;
            try {
                same = dl.sectorCrc(addr) == want;
            } catch (Throwable ignored) {
            }
            if (!same) {
                if (!dl.writeSectorRaw(addr, sec)) {
                    throw new FlashError(I18n.t("s1253", "写 ") + hex(addr) + I18n.t("s1254", " 没成：") + dl.lastStep);
                }
                rewritten++;
            }
            int p = (i + 1) * 100 / total;
            if (p != pct) {
                setPct(p);
                setStage(I18n.t("s1255", "写字库 ") + p + "%（" + (i + 1) + "/" + total + I18n.t("s1256", " 扇区）"));
            }
        }
        sb.append(I18n.t("s1257", "本区共 ")).append(total).append(I18n.t("s1258", " 扇区，实写 "))
                .append(rewritten).append('\n');
        return rewritten;
    }

    static void writeFontStep(DebugLink dl, StringBuilder sb) throws FlashError {
        FontPack.Fnt f = FontPack.parseFnt(fntRaw);
        sb.append(I18n.t("s1259", "① 字库本体 ")).append(f.name).append(" · ").append(f.mb())
                .append(I18n.t("s1260", "：头和 CRC-32 都对上了，开始写 0x2A1000")).append('\n');
        setNote(sb.toString());
        writeImage(dl, FontPack.FONT_ADDR, fntRaw, sb);

        List<FontPack.DirEntry> list = new ArrayList<>();
        list.add(FontPack.entryOf(f, FontPack.FONT_ADDR));
        byte[] dir = FontPack.buildDir(list);
        String bad = FontPack.dirCheck(dir, f);
        if (!bad.isEmpty()) throw new FlashError(I18n.t("s1261", "目录自检没过：") + bad);
        sb.append(I18n.t("s1262", "② 字库目录：自检过了，改写 0x2A0000 那一扇区")).append('\n');
        setNote(sb.toString());
        if (!dl.writeSectorRaw(FontPack.DIR_ADDR, dir)) {
            throw new FlashError(I18n.t("s1263", "写目录没成：") + dl.lastStep);
        }
        long want = crc(FontPack.crc32(dir, 0, dir.length));
        long have = dl.sectorCrc(FontPack.DIR_ADDR);
        if (have != want) {
            throw new FlashError(I18n.t("s1264", "目录回读 CRC 对不上（写 ") + hex((int) want) + I18n.t("s1265", "，读 ") + hex((int) have) + "）");
        }
        sb.append(I18n.t("s1266", "   目录回读 CRC 一致")).append('\n');
    }

    static void writeLangStep(DebugLink dl, StringBuilder sb) throws FlashError {
        String json = new String(langRaw, UTF8);
        FontPack.Lang lang = FontPack.parseLang(json);
        byte[] sec = FontPack.buildSlot(lang);
        int slot = -1;
        int empty = -1;
        for (int i = 0; i < FontPack.SLOT_COUNT; i++) {
            byte[] s = dl.cpsReadBig(10, FontPack.slotAddr(i), 4096, 1);
            if (FontPack.slotCheck(s) < 0) {
                if (empty < 0) empty = i;
            } else if (lang.code.equals(FontPack.slotCode(s))) {
                slot = i;
                break;
            }
        }
        if (slot < 0) slot = empty;
        if (slot < 0) throw new FlashError(I18n.t("s1267", "8 个语言槽都占满了：先在电台里删掉一个语言，再写"));
        int addr = FontPack.slotAddr(slot);
        sb.append(I18n.t("s1268", "③ 语言槽 ")).append(slot + 1).append(I18n.t("s1269", " 号（")).append(hex(addr))
                .append("）：").append(lang.code).append(" ").append(lang.name).append(" · ")
                .append(lang.strings.size()).append(I18n.t("s1223", " 条文字")).append('\n');
        setNote(sb.toString());
        if (!dl.writeSectorRaw(addr, sec)) {
            throw new FlashError(I18n.t("s1270", "写语言槽没成：") + dl.lastStep);
        }
        long want = crc(FontPack.crc32(sec, 0, sec.length));
        long have = dl.sectorCrc(addr);
        if (have != want) {
            throw new FlashError(I18n.t("s1271", "语言槽回读 CRC 对不上（写 ") + hex((int) want) + I18n.t("s1265", "，读 ") + hex((int) have) + "）");
        }
        sb.append(I18n.t("s1272", "   语言槽回读 CRC 一致")).append('\n');
    }

    static void dirOnlyStep(DebugLink dl, StringBuilder sb) throws FlashError {
        FontPack.Fnt f = FontPack.parseFnt(fntRaw);
        byte[] headSec = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
        FontPack.DirEntry real = FontPack.entryFromHeader(headSec, FontPack.FONT_ADDR);
        if (real == null) {
            throw new FlashError(I18n.t("s1273", "电台 0x2A1000 上没有能认的字库头（不是 DM32FNT1）：得先整片写一次字库"));
        }
        sb.append(I18n.t("s1274", "电台里的字库头：")).append(real.name).append(" · ").append(real.mb())
                .append(I18n.t("s1275", "（目录照它写，本体不动）")).append('\n');
        List<FontPack.DirEntry> list = new ArrayList<>();
        list.add(real);
        byte[] dir = FontPack.buildDir(list);
        String bad = FontPack.dirCheckHead(dir, headSec);
        if (!bad.isEmpty()) throw new FlashError(I18n.t("s1276", "目录自检没过：") + bad);
        if (!dl.writeSectorRaw(FontPack.DIR_ADDR, dir)) {
            throw new FlashError(I18n.t("s1263", "写目录没成：") + dl.lastStep);
        }
        long want = crc(FontPack.crc32(dir, 0, dir.length));
        long have = dl.sectorCrc(FontPack.DIR_ADDR);
        if (have != want) {
            throw new FlashError(I18n.t("s1264", "目录回读 CRC 对不上（写 ") + hex((int) want) + I18n.t("s1265", "，读 ") + hex((int) have) + "）");
        }
        sb.append(I18n.t("s1277", "只重建了目录，回读 CRC 一致；字库本体一个字节没动")).append('\n');
    }
}


