package com.dm32.toolbox;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.SpannableString;
import android.text.style.AbsoluteSizeSpan;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    static final String ACTION_USB = "com.dm32.toolbox.USB_PERMISSION";

    UsbManager usb;
    UsbSerialPort sp;
    Port port;
    String cable = "未连接";

    LinearLayout body;
    TextView status, logView, hint;
    LinearLayout busyBar;             // 顶在标题下面那条「正在读…」提示，不跟着页面滚
    TextView busyText;
    ProgressBar busySpin;
    ProgressBar bar;
    ScrollView logScroll;
    /** 日志收起来时露在最下面的那一行：任何提示都不会「点了没反应」。 */
    TextView logTail;
    String lastSay = "";

    int tab = 0;
    String selFw = null;              // 默认不预选：刷机包必须由人自己点一个（原来的「官方原厂」预选太容易误点成降级）
    byte[] picked;
    String pickedName;
    boolean picking;                  // 刷写页里是不是正在「挑固件」那一屏
    boolean rfScreen;                 // 刷写页里正在「RadioFoundry 在线生成」那一屏
    boolean rfBusy;                   // 正在云端编（挡住重复点）
    String rfVariant = "full";        // full / amateur / commercial
    boolean rfZh = true;              // 生成的固件要不要中文界面
    TextView rfOut;                   // 生成进度 / 结果那一行
    Button rfBtn;                     // 「开始生成」按钮（生成时改文案）
    Remote.Manifest rman;             // 远程清单（每次进刷写/挑选页都重拉一次）
    boolean rmanLoading;
    long rmanAt;                      // 上次联网取清单的时刻
    String rmanNote = "";             // 上次取的结果（「4 家在线取到最新」这种）
    String manifestUrl = "";          // 空 = 用 APK 里内置的 catalog.json
    /**
     * 上一次从 App 里刷进去的是哪一族（键名同 Firmware.SIGNS）。调试链路不带 repo= 的 fork
     * （DM32Mayhem / HK6B / dm32-zh）光看 version 认不出是哪家，用它把族名说准；刷了别家就跟着换。
     */
    String lastFlashedKey = "";
    java.util.List<File> localFws;    // 本地已下载的镜像
    File markedLocal;                 // 本地第一个带在线升级 loader 的镜像（扫一次就记住）
    boolean fwChosenByUser;           // 用户自己点过镜像（之后就不再自动替他换）
    boolean autoSwitchTried;          // 自动改选本地镜像只试一次
    boolean markedScanned;
    java.util.List<Cps.Contact> ctList;   // 开放固件的联系人表
    java.util.List<Cps.Zone> znList;      // 开放固件的区域表
    java.util.List<Cps.RxList> rlList;    // 开放固件的接收组列表
    java.util.List<Cps.Dtmf> dtList;      // 开放固件的 DTMF 联系人
    Cps.StockGeneral stGen;               // 原厂台站信息（开机两行 + DMR ID）
    volatile boolean cancel;
    volatile boolean flashBusy;      // 正在刷：再点一次不许起第二条线程（两条线程抢同一个串口必花）
    String radioMode;     // 更新模式 / 运行固件 / null
    String radioDetail;
    int cpsChunk = 0;        // CPS 单条能读多长（试出来的）
    int cpsChipKb = 0;       // 区 9 报的芯片容量
    boolean area5No = false; // 这台固件不接「读 MCU 程序区」
    int cpBaseOff = Integer.MIN_VALUE;      // 码表在区 1 里的基址（老构建 0、新构建 0x700000），探出来就记住
    String fwNow;         // 从电台上读到的「现在装的是什么」（型号+版本），首页直接显示
    TextView fwNowView;   // 首页那句「现在装的：…」，读的时候先当进度提示用
    boolean readingFw;    // 首页在后台补读固件版本（防重入）
    String chipUid;
    byte[] lastFlash;

    /** 自己置顶的常用固件（清单 id）：挑选页最上面单列一段，存 SharedPreferences，重开 App 还在。 */
    final java.util.LinkedHashSet<String> pins = new java.util.LinkedHashSet<>();

    boolean isPinned(String id) {
        return pins.contains(id);
    }

    /** 星标是按「条」算的：一条里的任一版本被置顶，点星就是整条取消。 */
    void togglePinLine(Remote.Item head, java.util.List<Remote.Item> older, boolean on) {
        if (on) pins.remove(head.id);
        else pins.add(head.id);
        if (older != null) for (Remote.Item o : older) pins.remove(o.id);   // 统一挂到头一条上
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putStringSet("pins", new java.util.LinkedHashSet<>(pins)).apply();
        say(on ? "已取消置顶：" + head.name : "已置顶：" + head.name
                + (head.version.isEmpty() ? "" : " " + head.version) + "，以后放在挑选页最上面");
        refreshFlash();
    }

    /** 点一下 ☆ / ★ 就把这条挪到（或挪出）最上面的「常用」。 */
    void togglePin(Remote.Item it) {
        if (pins.contains(it.id)) pins.remove(it.id);
        else pins.add(it.id);
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putStringSet("pins", new java.util.LinkedHashSet<>(pins)).apply();
        say(pins.contains(it.id)
                ? "已置顶：" + it.name + (it.version.isEmpty() ? "" : " " + it.version) + "，以后放在挑选页最上面"
                : "已取消置顶：" + it.name + (it.version.isEmpty() ? "" : " " + it.version));
        refreshFlash();
    }


    final StringBuilder logBuf = new StringBuilder();
    File logFile;
    FileOutputStream logOut;
    long lastUi;
    int logWrites;

    /**
     * 等着抄到文件的日志行。真正的磁盘写在 logDrain 那条线程里做，一行都不在 logLock 里写。
     * 以前是在 say() 的锁里 directly 写文件：Android 14 的 Android/data 走 FUSE，一次写卡住两三秒
     * 很常见；主线程那会儿正好要刷日志文本，就得干等这把锁，等够 5 秒系统直接判 ANR
     * （14:51 那次就是这么把整片读打死的）。
     */
    final java.util.ArrayDeque<String> logQ = new java.util.ArrayDeque<>();
    boolean logDrainOn;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        usb = (UsbManager) getSystemService(Context.USB_SERVICE);
        IntentFilter f = new IntentFilter(ACTION_USB);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(usbRx, f, Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_NOT_EXPORTED : 0);
        manifestUrl = getSharedPreferences("dm32", MODE_PRIVATE).getString("manifestUrl", "");
        lastFlashedKey = getSharedPreferences("dm32", MODE_PRIVATE).getString("lastFlashedKey", "");
        rfVariant = getSharedPreferences("dm32", MODE_PRIVATE).getString("rfVariant", "full");
        pins.clear();
        try {
            java.util.Set<String> got = getSharedPreferences("dm32", MODE_PRIVATE).getStringSet("pins", null);
            if (got != null) pins.addAll(got);
        } catch (Exception ignored) {
        }
        loadKind();
        loadBkPrefs();
        try {                                   // 网络请求里的 UA 用真实版本号，别写死（写死会随版本漂）
            Remote.appUa = "DM32Toolbox/" + getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName + " (Android)";
        } catch (Throwable ignored) {
        }
        bkProgAt = getSharedPreferences("dm32", MODE_PRIVATE).getLong("bkProgAt", 0);
        bkFlashAt = getSharedPreferences("dm32", MODE_PRIVATE).getLong("bkFlashAt", 0);
        bkCpAt = getSharedPreferences("dm32", MODE_PRIVATE).getLong("bkCpAt", 0);
        flashNoRead = getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("flashNoRead", false);
        area5No = getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("area5No", false);
        cpsWinBytes = getSharedPreferences("dm32", MODE_PRIVATE).getInt("cpsWin", 0);
        android.content.SharedPreferences sp0 = getSharedPreferences("dm32", MODE_PRIVATE);
        bkProgName = sp0.getString("bkProgName", "");
        bkFlashName = sp0.getString("bkFlashName", "");
        bkProgSize = sp0.getLong("bkProgSize", 0);
        bkFlashSize = sp0.getLong("bkFlashSize", 0);
        applyTheme();                // 白天 / 夜晚先定下来，后面画界面才有颜色
        installCrashLog();           // 再闪退也要在 logs/ 里留一份堆栈，别靠猜
        loadPrevLog();               // 上一次的日志尾巴接在前面：退出再进来还能看见上次跑到哪
        scanLocal();
        buildUi();
        restoreCache();              // 上次读过的表直接接回来，不用重读（60 多秒谁都不想再来一遍）
        // 网页上的「用 DM32 工具箱刷」按钮会带 dm32toolbox://flash?url=… 进来：直接下、认族、问一次
        handleDeepLink(getIntent());
        // 开机（App 启动）就自己更新一次状态：线在就直接开串口问一遍固件，不用先点「静听/识别」
        getWindow().getDecorView().postDelayed(this::autoIdentify, 400);
        onlineRefresh();             // 开机就在后台把各家最新版本号取回来
        startUiWatch();              // 主线程卡住的哨兵：再出现「卡死」，日志里能留下当时在哪
    }

    @Override protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        handleDeepLink(it);
    }

    /**
     * deep link：dm32toolbox://flash?url=<固件直链>
     * 网页那边放一颗「用 DM32 工具箱刷」的按钮，点一下跳进本 App，自动下载 → 认族 → 二次确认 → 刷，
     * 省掉「开网页 → 复制直链 → 回 App 粘一遍」三步。
     */
    void handleDeepLink(Intent it) {
        if (it == null) return;
        final Uri u = it.getData();
        if (u == null) return;
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        if (!"dm32toolbox".equals(scheme)) return;
        String link = u.getQueryParameter("url");
        if (link == null || link.trim().isEmpty()) link = u.getQueryParameter("fw");
        if ((link == null || link.trim().isEmpty())) {
            String p = u.getPath();   // dm32toolbox:///flash/… 这种把地址放在路径里的写法
            if (p != null && p.length() > 1) link = android.net.Uri.decode(p.substring(1));
        }
        if (link == null || link.trim().isEmpty()) {
            say("这条链接里没有固件地址：应该是 dm32toolbox://flash?url=https://…某种.bin");
            return;
        }
        final String url = link.trim();
        if (!url.toLowerCase(Locale.ROOT).startsWith("http")) {
            say("链接里的地址要 http / https 开头，收到的是：" + url);
            return;
        }
        say("网页把固件地址交过来了：" + url + "（自动下载，下完会先问你一次）");
        runOnUiThread(() -> {
            showTab(1);
            if (hint != null) hint.setText("网页交过来一个地址，正在下载…");
            grabUrl(url, null);
        });
    }

    TextView identifyOut;   // 识别页那句「还没识别 / 已识别：…」

    void setIdentifyOut(String line) {
        final TextView t = identifyOut;
        if (t != null) t.post(() -> t.setText(line));
    }

    /** 启动/插线时自动做的一次轻量识别：只问 WaveX、OpenDMR、CPS 三条，不进 loader 等待，也不切页签。 */
    /**
     * 认出固件以后，「现在这台能做什么」那张卡是按 radioMode 现算的；不重建的话它会一直停在
     * 「还没识别 / 只能进更新模式」的老文案。只在人正看着识别页时重画，别处不打扰。
     */
    void refreshIdentifyPage() {
        if (tab != 0) return;
        runOnUiThread(() -> {
            if (tab == 0) showTab(0);
        });
    }

    void autoIdentify() {
        if (famProbing) return;          // 页面那边正在探，别开第二条线程抢串口
        famProbing = true;
        bgLine("读写电台", () -> {
          try {
            if (port == null && UsbSerialProber.getDefaultProber().findAllDrivers(usb).isEmpty()) {
                say("自动识别：还没插写频线，插上会自动认。");
                return;
            }
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (radioMode != null) { refreshStatus(); return; }
            if (p instanceof TracePort) ((TracePort) p).echoHits = 0;
            say("自动识别：问一遍固件……");
            try {
                WaveX.Info wx = WaveX.probeQuick(p);
                if (wx != null) {
                    radioMode = "运行固件 · WaveX " + wx.version;
                    chKind = 2;
                    saveKind();
                    refreshStatus();
                    refreshIdentifyPage();
                    setIdentifyOut("已自动识别：WaveX " + wx.version + "（不用再点 ②）");
                    say("自动识别：WaveX " + wx.version);
                    return;
                }
                String od = OpenDmr.probe(p);
                if (od != null) {
                    adoptOpenDmr(p, od);
                    refreshIdentifyPage();
                    setIdentifyOut("已自动识别：运行固件 · " + famOf() + "（不用再点 ②）");
                    say("自动识别：" + famOf() + "（" + odShown(od).replace('\n', ' ') + "）");
                    return;
                }
                byte[] info = new DebugLink(p, 2000).cpsRead(9, 0, 64, 1);
                if (info != null) {
                    radioMode = "运行固件 · CPS 在线";
                    refreshStatus();
                    refreshIdentifyPage();
                    setIdentifyOut("已自动识别：运行固件 · CPS 在线（不用再点 ②）");
                    say("自动识别：CPS 在线");
                    return;
                }
                loopCheck(p);
            } catch (FlashError e) {
                if (!loopCheck(p)) say("自动识别没成：" + e.getMessage());
            }
          } finally {
            famProbing = false;
          }
        });
    }

    /** 线上在回环（发出去的原样弹回来）：说明信号没进电台，不是固件也不是 App 的事。 */
    boolean loopCheck(Port p) {
        int echo = (p instanceof TracePort) ? ((TracePort) p).echoHits : 0;
        if (echo < 2) return false;
        linkLoop = true;
        say("自动识别：这条线在回环 —— App 发出去的字节原样弹回来了 " + echo + " 次，信号根本没进电台。");
        say("回环最常见三种：① 2.5/3.5 插头只插进一半（要听到第二声「咔」）② 插在耳机孔而不是写频口 ③ 线是充电/耳机线，里面没有串口那两根。换一条写频线或插到底再试。");
        refreshStatus();
        refreshIdentifyPage();
        return true;
    }

    /** 横竖屏切换：configChanges 已经拦下，不重建 Activity，只把骨架按新方向重搭一遍（日志、页签都不丢）。 */
    /** 当前开着的对话框：换方向时直接关掉，免得横屏排好的两列表单挤进竖屏。 */
    AlertDialog curDlg;

    /** 这台的底稿存到过什么（0 = 还没存）：程序区 1 MB / 整片 / 码表。刷前那道闸门按它说话，重开 App 也还在。 */
    long bkProgAt, bkFlashAt, bkCpAt;
    /** 这台整片读不动（原厂固件没有 A5 5A 调试通道）：闸门里就别再逼人存整片了。 */
    boolean flashNoRead;
    /** 这次真的跟 A5 5A 调试通道对上话了才为 true——固件是开放系不等于通道开着，别乱许愿。 */
    boolean dbgOk;
    /** 刚读完/写过码表：这台固件可能还停在读取画面，完成卡上要提醒用户看一眼电台。 */
    boolean needRadioRestart;
    /** 收尾时电台收下了重启命令，并且探活确认它真的停了又回来：完成卡就不用再让人手动关机。 */
    boolean radioRebooted;
    /**
     * 重启最后是个什么结果：0 没试 / 1 确认重启并回来了 / 2 回了 '-' 但没真停 /
     * 3 这版没这条命令（原厂、WaveX）/ 4 停了还没回来。完成卡的文案按它说实话，不许一律让人关机。
     */
    int rebootState;

    /** 底稿的文件名和大小：刷前闸门拿它去核对「东西还在不在」，光有时间戳不算数。 */
    String bkProgName = "", bkFlashName = "";
    long bkProgSize, bkFlashSize;

    /** 备份时的全屏锁定层：盖住整个界面，返回键、页签都点不到。 */
    FrameLayout lock;
    TextView lockTag, lockTitle, lockBig, lockPct, lockSync, lockWarn;
    ProgressBar lockBar;
    Button lockAct;
    Runnable lockActRun;
    boolean lockCancel, lockBusy;
    /** 发出去的字节原样弹回来：线/插头没进电台（回环）。 */
    boolean linkLoop;
    int loopEcho;
    long lockDone, lockTotal;

    @Override public void onBackPressed() {
        if (lockBusy) {
            say("备份还在跑：要停就点屏上的「停止」，别按返回键");
            return;
        }
        // 结果卡（没写成 / 完成了）盖在最上面：先把它收起来，别一键退出 App
        if (lock != null && lock.getVisibility() == View.VISIBLE) {
            lock.setVisibility(View.GONE);
            return;
        }
        // 二级页（高级页里点进来的那些小页）先退回高级页，别一键把 App 关了
        if (subBack) {
            int home = subHome;
            subBack = false;
            showTab(home);
            return;
        }
        // 刷写页里「中文优化版 · 选模式」那一屏，同样先退回刷写页
        if (zhScreen) {
            zhScreen = false;
            showTab(1);
            return;
        }
        super.onBackPressed();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // 横屏这套布局是早期留的，边角没打磨：旋转一律按竖屏走（Manifest 已锁 portrait），
        // 分屏/多窗口把窗口拉成横的也不重画，免得半路重建把正在跑的刷写/备份带走。
        if (land()) {
            say("现在是横屏窗口：界面仍按竖屏排版，功能不受影响");
            return;
        }
        try {
            if (curDlg != null && curDlg.isShowing()) curDlg.dismiss();
            // 跟随系统时，系统换了日夜要跟着换；手动选过白天/夜晚的不动
            boolean wasDark = Theme.dark;
            applyTheme();
            buildUi();
            if (wasDark != Theme.dark) say("系统换了" + (Theme.dark ? "夜晚" : "白天") + "，外观跟着换");
        } catch (Throwable e) {
            say("重建界面出错（已忽略，继续用旧界面）：" + e);
        }
    }

    boolean land() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(usbRx); } catch (Throwable ignored) { }
        try { if (logOut != null) logOut.close(); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    /**
     * 整片读的时候置上：一帧 512 字节、一秒七八帧，每帧都往日志栏塞 TX/RX 两行的话，
     * 主线程被刷屏拖住，日志文件也能涨到几 MB。整片读期间不记帧，只在进度行和出错时说话。
     */
    volatile boolean quietBulk;

    /** 把收发原样记进日志的 Port 包装：TX/RX 各一行，长的只记头尾。 */
    final class TracePort implements Port {
        private final Port in;
        TracePort(Port p) { in = p; }

        static final int HEAD = 16, TAIL = 8;

        String dump(byte[] b) {
            if (b == null || b.length == 0) return "（空）";
            if (b.length <= HEAD + TAIL + 8) return Loader.hex(b);
            byte[] head = new byte[HEAD], tail = new byte[TAIL];
            System.arraycopy(b, 0, head, 0, HEAD);
            System.arraycopy(b, b.length - TAIL, tail, 0, TAIL);
            return Loader.hex(head) + " …(" + b.length + " 字节)… " + Loader.hex(tail);
        }

        /** 在线升级一个扇区 = 三条小包 + 一条 4 KB，几百个扇区全打出来日志栏会被刷爆：只留开头和错。 */
        boolean quietSectors;

        byte[] lastTx;
        int echoHits;

        @Override public void write(byte[] b) throws FlashError {
            if (b != null && b.length > 0) lastTx = b.clone();
            if (quietBulk) { in.write(b); return; }
            if (quietSectors && b.length >= 512) { in.write(b); return; }
            say("TX " + dump(b));
            long t0 = System.currentTimeMillis();
            in.write(b);
            long dt = System.currentTimeMillis() - t0;
            if (dt > 200) say("   （写这一包用了 " + dt + " ms）");
        }

        @Override public byte[] readExact(int n, int timeoutMs) {
            long t0 = System.currentTimeMillis();
            byte[] r = in.readExact(n, timeoutMs);
            if (quietBulk) return r;
            if (quietSectors && n <= 5) return r;
            if (r.length > 0) {
                say("RX " + dump(r) + "  [等 " + (System.currentTimeMillis() - t0) + " ms，要 " + n + " 字节]");
                if (lastTx != null && r.length == lastTx.length && java.util.Arrays.equals(r, lastTx)) echoHits++;
            }
            return r;
        }

        @Override public void resetInput() {
            if (!quietBulk) say("清空输入缓冲");   // 整片读一帧一次，别拿它刷屏刷盘
            in.resetInput();
        }

        /** 提速要穿过这层包装：不然 DebugLink 以为切了速率，实际串口还在原来的。 */
        @Override public boolean setBaud(int baud) {
            return in.setBaud(baud);
        }
    }

    // ---------------------------------------------------------------- USB

    final BroadcastReceiver usbRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTION_USB.equals(i.getAction())) {
                boolean ok = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                say(ok ? "USB 访问已允许，自动接着认" : "USB 访问被拒绝");
                if (ok) autoIdentify();
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction())) {
                say("线插上了，自动认电台");
                autoIdentify();
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) {
                closePort();
            }
        }
    };

    boolean portOpen() { return port != null; }

    /**
     * 把「在这台机器上试出来的答案」全忘掉。
     * 一台手机换电台、刷完一家固件再测另一家，上一台的块长、码表基址、写偏移都不再成立：
     * 留着它们最坏会把码表写到错地址，所以关线就清。
     */
    void resetProbe() {
        cpsChunk = 0;
        cpsChunk2 = 0;
        cpArea = 0;
        cpBaseOff = Integer.MIN_VALUE;
        area5No = false;
        markedScanned = false;
        markedLocal = null;
        dbgOk = false;
    }

    void closePort() {
        try { if (sp != null) sp.close(); } catch (Throwable ignored) { }
        sp = null; port = null; cable = "未连接";
        resetProbe();
        refreshStatus();
    }

    /** 只要有一次真把整片/程序区读下来，那个「读不动」的旧标记就该没了 —— 别让它一直挂着吓人。 */
    void clearFlashNoRead() {
        if (!flashNoRead) return;
        flashNoRead = false;
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("flashNoRead", false).apply();
        say("这次读下来了：清掉之前记的「读不动」");
    }

    /** 找到写频线并打开；没有就返回 null 并把原因写进日志。 */
    Port cable() {
        try {
            return cableInner();
        } catch (Throwable t) {
            say("打开串口这条路出错：" + t);
            return null;
        }
    }

    Port cableInner() {
        if (port != null) return port;
        List<UsbSerialDriver> ds = UsbSerialProber.getDefaultProber().findAllDrivers(usb);
        if (ds.isEmpty()) {
            StringBuilder sb = new StringBuilder("没有发现串口线。");
            for (UsbDevice d : usb.getDeviceList().values()) {
                sb.append("\n· 看到一个设备 ").append(String.format("%04X:%04X", d.getVendorId(), d.getProductId()))
                        .append(" ").append(d.getProductName() == null ? "" : d.getProductName());
            }
            sb.append("\n如果上面只有 0000:0000 之类的转接头，说明它只供电、没有串口芯片：换 CH340 / FTDI / CP210x / PL2303 的写频线。");
            say(sb.toString());
            return null;
        }
        UsbSerialDriver d = ds.get(0);
        UsbDevice dev = d.getDevice();
        if (!usb.hasPermission(dev)) {
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_USB).setPackage(getPackageName()),
                    PendingIntent.FLAG_IMMUTABLE);
            usb.requestPermission(dev, pi);
            say("系统会弹窗问是否允许访问 USB 设备，允许后再点一次。");
            return null;
        }
        try {
            UsbDeviceConnection conn = usb.openDevice(dev);
            if (conn == null) { say("打不开设备：可能被别的程序占着"); return null; }
            sp = d.getPorts().get(0);
            // CH340 偶尔会在上一次连接刚关掉时拒绝 init（Failed send cmd [init #1]）：关掉连接歇一下再开一次
            for (int attempt = 0; ; attempt++) {
                try {
                    sp.open(conn);
                    break;
                } catch (Exception e) {
                    try { sp.close(); } catch (Throwable ignored) { }
                    try { conn.close(); } catch (Throwable ignored) { }
                    if (attempt >= 1) throw e;
                    say("串口第一次没打开（" + e.getMessage() + "），歇 0.4 秒再试一次。");
                    Loader.sleep(400);
                    conn = usb.openDevice(dev);
                    if (conn == null) { say("重开设备也没成：可能被别的程序占着"); return null; }
                    sp = d.getPorts().get(0);
                }
            }
            sp.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            sp.setDTR(false);
            sp.setRTS(false);
            port = new TracePort(new AndroidPort(sp));
            cable = d.getClass().getSimpleName().replace("SerialDriver", "")
                    + String.format(" %04X:%04X", dev.getVendorId(), dev.getProductId());
            // 关键：打开串口这一刻线路会抖出一个字节，loader 会把它当第 1 步吃下去，而它每次开机只答一次。
            // 官方因此固定静置 0.5 秒再发第一条，这里给 0.6 秒。
            Loader.sleep(600);
            port.resetInput();
            say("线已打开：" + cable + "（线路静置 0.6 秒）");
            refreshStatus();
            return port;
        } catch (Exception e) {
            say("打开失败：" + e.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------- UI 骨架

    LinearLayout tabRow;
    LinearLayout logBox;
    FrameLayout logOverlay;           // 竖屏：日志浮层（盖住内容，不挤页面）
    FrameLayout wrapRoot, pageOverlay; // 二级页（长列表）盖在最上面，和日志浮层同级
    TextView logHead;
    String pickProject;               // 挑固件二级菜单：null=来源列表，非空=正在看这一家的版本

    View vline2() {
        View v = new View(this);
        v.setBackgroundColor(Theme.sep());
        return v;
    }

    /** iOS 风格的圆角底：卡片、按钮、输入框都走这个。 */
    android.graphics.drawable.GradientDrawable round(int fill, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(r));
        return g;
    }

    // ---- 对话框统一皮肤：系统那套深色主题在浅色页里太扎眼，这里按 Theme 重上一遍 ----

    /** 建对话框统一走这里：create() 之后自动套皮，浅色白卡 / 夜间深卡，一次都不用记。 */
    AlertDialog.Builder themed() {
        return new AlertDialog.Builder(this) {
            @Override public AlertDialog create() {
                AlertDialog d = super.create();
                skin(d);
                return d;
            }
        };
    }

    /** 多选结果回调。 */
    interface Picked { void on(boolean[] sel); }

    /**
     * 通用「多项勾选」弹框。
     * 系统的 setMultiChoiceItems 在这套圆角卡片主题下列表会被压成 0 高（只看得见标题和按钮，勾选项一个都不出来），
     * 所以这里自己用 CheckBox 排一列塞进 setView，行距和字色跟全站一致。
     */
    void multiPick(String title, String msg, String[] items, boolean[] def,
                   String neg, String pos, final Picked done) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(6), dp(20), dp(2));
        if (msg != null && !msg.isEmpty()) {
            TextView tip = new TextView(this);
            tip.setText(msg);
            tip.setTextColor(Theme.sub());
            tip.setTextSize(14);
            tip.setLineSpacing(dp(3), 1f);
            box.addView(tip);
            View gap = new View(this);
            gap.setLayoutParams(new LinearLayout.LayoutParams(1, dp(10)));
            box.addView(gap);
        }
        final CheckBox[] cs = new CheckBox[items.length];
        for (int i = 0; i < items.length; i++) {
            CheckBox c = new CheckBox(this);
            c.setText(items[i]);
            c.setTextColor(Theme.txt());
            c.setTextSize(16);
            c.setChecked(def == null || i >= def.length || def[i]);
            c.setPadding(dp(2), dp(7), 0, dp(7));
            box.addView(c);
            cs[i] = c;
        }
        themed().setTitle(title).setView(box)
                .setNegativeButton(neg, null)
                .setPositiveButton(pos, (dd, w) -> {
                    boolean[] sel = new boolean[items.length];
                    for (int i = 0; i < items.length; i++) sel[i] = cs[i].isChecked();
                    done.on(sel);
                })
                .show();
    }

    /** 给对话框刷上当前主题：卡片底色、标题、正文、三个按钮的字色。 */
    /** 对话框皮肤：圆角卡片 + iOS 的字色。
     *  AlertDialog 的标题和按钮是 show() 时才建出来的，create() 之后取不到，
     *  所以同一套上色要挂在显示之后补两遍（等按钮真正挂上去）。 */
    /** 会动电台内容的按钮（刷、写、写回、清空、恢复、删）按危险色走，别的用主题蓝。 */
    static boolean dangerLabel(CharSequence cs) {
        if (cs == null) return false;
        String t = cs.toString().trim();
        return t.equals("刷") || t.equals("刷吧") || t.equals("写") || t.equals("写回电台")
                || t.startsWith("清空") || t.startsWith("恢复") || t.startsWith("刷写")
                || t.startsWith("强行") || t.startsWith("覆盖") || t.startsWith("删");
    }

    void skin(final AlertDialog d) {
        if (d == null) return;
        Runnable fix = () -> {
            try {
                int tid = getResources().getIdentifier("alertTitle", "id", "android");
                TextView t = tid == 0 ? null : d.findViewById(tid);
                if (t != null) t.setTextColor(Theme.txt());
                TextView msg = d.findViewById(android.R.id.message);
                if (msg != null) msg.setTextColor(Theme.sub());
                for (int b : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE,
                        AlertDialog.BUTTON_NEUTRAL}) {
                    Button bb = d.getButton(b);
                    if (bb == null) continue;
                    bb.setTextColor(dangerLabel(bb.getText()) ? Theme.red() : Theme.acc());
                    bb.setAllCaps(false);
                    bb.setTypeface(android.graphics.Typeface.DEFAULT,
                            b == AlertDialog.BUTTON_POSITIVE
                                    ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                }
            } catch (Throwable ignored) { }
        };
        try {
            android.view.Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(round(Theme.card(), 16));
                w.getDecorView().post(fix);
                w.getDecorView().postDelayed(fix, 120);
            }
        } catch (Throwable ignored) { }
        fix.run();
    }


    View hair(int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        return v;
    }

    /** 换主题后把几颗按钮底色（静态字段）重算一遍，再把整页重画。 */
    void applyTheme() {
        Theme.load(this);
        C_GREEN = Theme.green();
        C_BLUE = Theme.blue();
        C_GREY = Theme.grey();
        C_RED = Theme.red();
        C_RED_BG = Theme.redBg();
        C_RED_TEXT = Theme.redTx();
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Theme.bg());
            getWindow().setNavigationBarColor(Theme.card());
        }
    }

    /** 白天 / 夜晚 / 跟随系统：存一下，整页重画，马上能看到。 */
    void setTheme(String m) {
        Theme.save(this, m);
        applyTheme();
        buildUi();
        showTab(tab);
        say("外观换成：" + Theme.label());
    }

    /**
     * 骨架（iOS 风格）。竖屏：大标题 → 内容 → 日志栏 → 底部页签栏。
     * 横屏：标题一行 → 左边竖排页签 → 中间内容 → 右边日志。
     */
    void buildUi() {
        final boolean l = land();

        // 状态栏/导航栏跟着主题走：白天要黑图标，不然浅底上白字看不见
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            android.view.Window w = getWindow();
            w.setStatusBarColor(Theme.bg());
            w.setNavigationBarColor(Theme.bg());
            int vis = w.getDecorView().getSystemUiVisibility();
            if (Theme.dark) vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                if (Theme.dark) vis &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else vis |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(vis);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg());
        // 手势条那条白线会直接压在内容上（横屏最明显，卡片底边被切）：把系统底栏高度补成根布局的底部内边距
        final int padBase = dp(l ? 4 : 6);
        root.setPadding(0, 0, 0, padBase);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            int want = padBase + Math.max(0, ins.getSystemWindowInsetBottom());
            if (v.getPaddingBottom() != want) {
                v.setPadding(0, 0, 0, want);
                v.requestLayout();
            }
            return ins;
        });

        // 大标题 + 右边一枚状态胶囊
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(8), dp(14), dp(l ? 6 : 0));

        TextView title = new TextView(this);
        title.setText("DM32 工具箱");
        title.setTextColor(Theme.txt());
        title.setTextSize(l ? 17 : 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        status = new TextView(this);
        status.setTextSize(11);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(9), dp(4), dp(9), dp(4));
        head.addView(status);
        root.addView(head);

        refreshStatus();

        // 「正在读/写着……」提示条：钉在标题下面，不跟正文一起滚，点了直接开日志。
        busyBar = new LinearLayout(this);
        busyBar.setOrientation(LinearLayout.HORIZONTAL);
        busyBar.setGravity(Gravity.CENTER_VERTICAL);
        busyBar.setBackground(round(Theme.rowOn(), 11));
        busyBar.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(12);
        blp.rightMargin = dp(12);
        blp.bottomMargin = dp(l ? 2 : 5);
        busyBar.setLayoutParams(blp);
        busySpin = new ProgressBar(this);
        busySpin.setIndeterminate(true);
        busyBar.addView(busySpin, new LinearLayout.LayoutParams(dp(16), dp(16)));
        busyText = new TextView(this);
        busyText.setTextSize(12);
        busyText.setTextColor(Theme.acc());
        busyText.setPadding(dp(8), 0, dp(6), 0);
        busyBar.addView(busyText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView busyTip = new TextView(this);
        busyTip.setText("看日志 \u203A");
        busyTip.setTextSize(11);
        busyTip.setTextColor(Theme.sub2());
        busyBar.addView(busyTip);
        busyBar.setVisibility(View.GONE);
        busyBar.setOnClickListener(v -> openLogPanel());
        root.addView(busyBar);

        // 页签：竖屏放底部（iOS 页签栏），横屏放左边竖栏
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(l ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(Theme.card());
        String[][] names = {{"\u2302", "首页"}, {"\u21E9", "刷写"}, {"\u2630", "电台"}, {"\u2699", "高级"}};
        for (int i = 0; i < names.length; i++) {
            final int idx = NAVPAGE[i];
            TextView t = new TextView(this);
            if (l) {
                t.setText(names[i][1]);
                t.setTextSize(14);
            } else {
                // 竖屏：图标和文字分别给字号（原来两者都是 10sp，图标看着像个小点）
                SpannableString ss = new SpannableString(names[i][0] + "\n" + names[i][1]);
                ss.setSpan(new AbsoluteSizeSpan(22, true), 0, 1, SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
                ss.setSpan(new AbsoluteSizeSpan(11, true), 2, ss.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
                t.setText(ss);
                t.setTextSize(11);
            }
            t.setGravity(Gravity.CENTER);
            t.setLineSpacing(dp(2), 1f);
            t.setPadding(dp(l ? 14 : 0), dp(l ? 12 : 6), dp(l ? 10 : 0), dp(l ? 12 : 7));
            t.setLayoutParams(l
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            t.setOnClickListener(v -> showTab(idx));
            tabs.addView(t);
        }
        tabRow = tabs;

        final ScrollView sv = new PageScroll(this);
        sv.setFillViewport(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        // 全站纵向密度：容器 6/10、卡片 10/12、卡间距 8（见 UI开发规则 第 1、8 条）
        body.setPadding(dp(12), dp(6), dp(12), dp(10));
        sv.addView(body);

        logView = new TextView(this);
        logView.setTextColor(Theme.sub2());
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(dp(12), dp(6), dp(12), dp(6));
        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(Theme.glass());
        logScroll.addView(logView);

        logBox = new LinearLayout(this);
        logBox.setOrientation(LinearLayout.VERTICAL);
        logBox.setBackgroundColor(Theme.glass());
        TextView lh = new TextView(this);
        lh.setText(l ? "看日志  \u25BE" : "看日志  \u25B8");
        lh.setTextColor(Theme.sub2());
        lh.setTextSize(12);
        lh.setPadding(dp(14), dp(7), dp(14), dp(7));
        logHead = lh;
        lh.setOnClickListener(v -> {
            if (!land()) {
                // 竖屏：日志是浮层，点开盖在内容上；再点一下收起。不占正文高度。
                FrameLayout ov = logOverlay;
                if (ov == null) return;
                boolean show = ov.getVisibility() != View.VISIBLE;
                ov.setVisibility(show ? View.VISIBLE : View.GONE);
                lh.setText(show ? "看日志  \u25BE" : "看日志  \u25B8");
                if (logToolRow != null) logToolRow.setVisibility(show ? View.VISIBLE : View.GONE);
                if (logTail != null) logTail.setVisibility(show ? View.GONE : (lastSay.isEmpty() ? View.GONE : View.VISIBLE));
                if (show) refreshLogView();
                return;
            }
            boolean vis = logScroll.getVisibility() == View.VISIBLE;
            logScroll.setVisibility(vis ? View.GONE : View.VISIBLE);
            lh.setText(vis ? "看日志  \u25B8" : "看日志  \u25BE");
            if (logToolRow != null) logToolRow.setVisibility(vis ? View.GONE : View.VISIBLE);
            if (!vis) refreshLogView();
        });
        if (!l) {
            // 竖屏日志默认收起：这一行就是「刚才那句话」，点它直接展开日志
            logTail = new TextView(this);
            logTail.setTextColor(Theme.sub2());
            logTail.setTextSize(11);
            logTail.setSingleLine(true);
            logTail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            logTail.setPadding(dp(14), dp(6), dp(14), 0);
            logTail.setVisibility(lastSay.isEmpty() ? View.GONE : View.VISIBLE);
            if (!lastSay.isEmpty()) logTail.setText("\u203A " + lastSay);
            logTail.setOnClickListener(v -> {
                FrameLayout ov = logOverlay;
                if (ov == null) return;
                ov.setVisibility(View.VISIBLE);
                if (logHead != null) logHead.setText("看日志  \u25BE");
                if (logToolRow != null) logToolRow.setVisibility(View.VISIBLE);
                logTail.setVisibility(View.GONE);
                refreshLogView();
            });
            logBox.addView(logTail, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        logBox.addView(lh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        logToolRow = logTools();
        logBox.addView(logToolRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 竖屏默认就是收起的：只留「看日志 ▸」这一行，工具行也一起藏起来，别占着正文的地。
        if (!l) logToolRow.setVisibility(View.GONE);
        if (l) {
            logBox.addView(logScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            logScroll.setVisibility(View.VISIBLE);   // 横屏右边那条本来就是留给它的
        } else {
            // 竖屏：正文区不再被日志挤压，日志做成从底部弹上来的浮层
            logOverlay = new FrameLayout(this);
            logOverlay.setVisibility(View.GONE);
            View scrim = new View(this);
            scrim.setBackgroundColor(0x99000000);
            scrim.setOnClickListener(x -> {
                logOverlay.setVisibility(View.GONE);
                if (logHead != null) logHead.setText("看日志  \u25B8");
                if (logTail != null && !lastSay.isEmpty()) {
                    logTail.setText("\u203A " + lastSay);
                    logTail.setVisibility(View.VISIBLE);
                }
            });
            logOverlay.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout panel = new FrameLayout(this);
            panel.setBackgroundColor(Theme.glass());
            panel.setPadding(0, dp(6), 0, dp(6));
            panel.addView(logScroll, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // 竖屏浮层：留出顶部一指宽，剩下全是日志，能一眼看完整段
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM);
            plp.topMargin = dp(64);
            logOverlay.addView(panel, plp);
        }

        if (l) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            row.addView(tabs, new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(vline2(), new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            row.addView(vline2(), new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(logBox, new LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(row);
        } else {
            root.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            root.addView(hair(Theme.sep()), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            root.addView(logBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(hair(Theme.sep()), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            root.addView(tabs, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        FrameLayout wrap = new FrameLayout(this);
        wrapRoot = wrap;
        wrap.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (logOverlay != null) {
            wrap.addView(logOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        lock = buildLock();
        wrap.addView(lock, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        lock.setVisibility(lockBusy ? View.VISIBLE : View.GONE);
        if (lockBusy) {                      // 转屏重画时不把进度丢了
            int pct = (int) Math.min(1000, lockDone * 1000 / Math.max(1, lockTotal));
            lockTag.setText("正在备份 · 别动线");
            lockTitle.setText("备份还在跑");
            lockBar.setProgress(pct);
            lockBig.setText((pct / 10) + "%");
            lockPct.setText(lockDone > 0
                    ? Firmware.pretty((int) lockDone) + " / " + Firmware.pretty((int) lockTotal)
                    : "刚开始，先探一下电台");
            lockSync.setText("● 电台 · 正在读（只读，不会改电台）");
            lockSync.setTextColor(Theme.ok());
            lockWarn.setText("别拔线、别切 App、别人为关机。转屏不影响，进度还在走。");
            lockAct.setText("停止（不存了）");
            lockActRun = () -> { lockCancel = true; lockPct.setText("正在停……别再点"); };
        }
        setContentView(wrap);
        logView.setText(logBuf.length() == 0
                ? "（识别、读码表、刷写的每一步都会记在这里）"
                : logBuf.toString());
        showTab(tab);
    }

    /** 底部四个页签对应的内部页号：首页 / 刷写（1 刷入 + 4 备份）/ 电台（2 信道 + 3 卫星）/ 高级。 */
    static final int[] NAVPAGE = {0, 1, 2, 5};

    /** 某个内部页号算在哪个页签上（-1 = 不亮）。 */
    static int navSlot(int page) {
        if (page == 3) return 2;      // 卫星归「电台」
        if (page == 4) return 1;      // 备份归「刷写」
        for (int k = 0; k < NAVPAGE.length; k++) if (NAVPAGE[k] == page) return k;
        return -1;
    }

    /** 电台页 = 信道 + 卫星，竖着两大块，都直接铺开，不折、不点。 */
    void tabChannels() {
        familyCard("电台");
        plainSection("码表", "信道 · 联系人 · 接收组 · DTMF · 区域 · 台站信息", this::channelsCards);
    }

    void tabSatellite() {
        plainSection("卫星", "拉星历 · 勾几颗 · 一次写入", this::satelliteCards);
    }

    /** 只当小标题用的大类头：没有箭头、不能点，内容紧接着铺开到底。 */
    void plainSection(String title, String sub, Runnable fill) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(12), dp(4), dp(8));
        TextView name = new TextView(this);
        name.setText(title);
        name.setTextSize(19);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Theme.txt());
        head.addView(name);
        TextView note = new TextView(this);
        note.setText(sub);
        note.setTextSize(11);
        note.setTextColor(Theme.sub2());
        note.setPadding(dp(8), dp(4), 0, 0);
        head.addView(note, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(head);
        fill.run();
    }

    /** 一级分区（大类）标题行 + 可折叠内容。里面的卡片是二级、foldArea 是三级、菜单是四级。 */
    void addSection(boolean open, String title, String sub, Runnable fill) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(10), dp(4), dp(8));

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextSize(19);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Theme.txt());
        head.addView(name);

        TextView note = new TextView(this);
        note.setText(sub);
        note.setTextSize(11);
        note.setTextColor(Theme.sub2());
        note.setPadding(dp(8), dp(4), 0, 0);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(note, nlp);

        final TextView arrow = new TextView(this);
        arrow.setText(open ? "\u25BE" : "\u25B8");
        arrow.setTextSize(15);
        arrow.setTextColor(Theme.sub2());
        arrow.setPadding(dp(6), 0, dp(4), 0);
        head.addView(arrow);
        body.addView(head);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int before = body.getChildCount();
        fill.run();
        // 把 fill 往 body 里加的那几块整体搬进容器，之后就是收/展一个容器的事
        while (body.getChildCount() > before) {
            View v = body.getChildAt(before);
            body.removeViewAt(before);
            box.addView(v);
        }
        box.setVisibility(open ? View.VISIBLE : View.GONE);
        body.addView(box);

        head.setOnClickListener(v -> {
            boolean show = box.getVisibility() != View.VISIBLE;
            box.setVisibility(show ? View.VISIBLE : View.GONE);
            arrow.setText(show ? "\u25BE" : "\u25B8");
        });
    }

    void showTab(int i) {
        picking = false;
        rfScreen = false;
        zhScreen = false;
        subBack = false;
        subHome = 5;
        pickProject = null;
        tab = i;
        if (tabRow != null) {
            for (int k = 0; k < tabRow.getChildCount(); k++) {
                TextView t = (TextView) tabRow.getChildAt(k);
                boolean on = k == navSlot(i);
                t.setTextColor(on ? Theme.acc() : Theme.sub2());
                t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
        if (body == null) return;
        // 换页就把日志浮层收起来：切页以后人在看新页面，别让上面那层挡着
        if (logOverlay != null && logOverlay.getVisibility() == View.VISIBLE) {
            logOverlay.setVisibility(View.GONE);
            if (logHead != null) logHead.setText("看日志  \u25B8");
        }
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        if (i == 0) tabHome();
        else if (i == 1) {
            tabFlash();
            onlineRefresh();          // 每次进刷写页都联网取一次最新版本号
        }
        else if (i == 2 || i == 3) { tabChannels(); tabSatellite(); autoFamForPage(2); }
        else if (i == 4) { tabBackup(); autoFamForPage(4); }
        else tabAdvanced();
    }

    void refreshStatus() {
        if (toMain(this::refreshStatus)) return;
        if (status == null) return;
        String r;
        if (radioMode == null) r = "没认出来";
        else if (radioMode.contains("更新模式")) r = "更新模式";
        else if (radioMode.contains("\u00B7")) r = radioMode.substring(radioMode.indexOf("\u00B7") + 1).trim();
        else r = radioMode;
        boolean bad = radioMode == null;
        if (bad && linkLoop) r = "线在回环（信号没进电台）";
        boolean cableIn = false;
        try { cableIn = !UsbSerialProber.getDefaultProber().findAllDrivers(usb).isEmpty(); } catch (Throwable ignored) { }
        String pre = port != null ? "\u25CF 线通了" : (cableIn ? "\u25CB 线在·未连" : "\u25CB 线没插");
        status.setText(pre + " \u00B7 " + r);
        status.setTextColor(bad ? Theme.warn() : Theme.ok());
        status.setBackground(round(bad ? Theme.warnBg() : Theme.okBg(), 11));
    }

    // 小工具
    int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    TextView text(String s, int color, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    LinearLayout card(String title, String desc) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Theme.card(), 16));
        boolean lnd = land();
        c.setPadding(dp(lnd ? 12 : 13), dp(lnd ? 8 : 10), dp(lnd ? 12 : 13), dp(lnd ? 10 : 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(lnd ? 6 : 8);
        c.setLayoutParams(lp);
        if (title != null) {
            TextView t = text(title, Theme.txt(), 15);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            c.addView(t);
        }
        if (desc != null) {
            TextView d = text(desc, Theme.sub2(), 12);
            d.setPadding(0, dp(6), 0, 0);
            c.addView(d);
        }
        return c;
    }

    Button button(String label, View.OnClickListener r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(Theme.acc());
        b.setBackground(round(Theme.grey(), 12));
        b.setMinHeight(dp(44));
        b.setPadding(dp(14), dp(9), dp(14), dp(9));
        b.setOnClickListener(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(7);
        b.setLayoutParams(lp);
        return b;
    }

    /** 小白用的大按钮：底色自己给，白字、够大、够好按。 */
    Button bigButton(String label, int color, View.OnClickListener r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(Theme.onColor(color));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(color, 14));
        b.setMinHeight(dp(48));   // 收窄留白也不许低于 48dp：手感优先
        boolean lnd = land();
        b.setPadding(dp(12), dp(lnd ? 10 : 13), dp(12), dp(lnd ? 10 : 13));
        b.setOnClickListener(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(lnd ? 6 : 8);
        b.setLayoutParams(lp);
        return b;
    }

    static int C_GREEN = 0xFF34C759;
    static int C_BLUE = 0xFF007AFF;
    static int C_GREY = 0xFFE5E5EA;
    /** 危险操作专用：红底按钮 + 暗红卡片。 */
    static int C_RED = 0xFFFF3B30;
    static int C_RED_BG = 0xFFFFECEB;
    static int C_RED_TEXT = 0xFFD70015;

    android.graphics.drawable.GradientDrawable oval(int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /**
     * 功能名 + 一个「!」小圆点：说明默认收着，点圆点才展开，页面上只留功能名。
     * danger=true 时名字和圆点都用红色（危险操作）。
     */
    void stepHead(LinearLayout c, String label, String help) { stepHead(c, label, help, false); }

    void stepHead(LinearLayout c, String label, String help, boolean danger) {
        headRow(c, label, help, danger, 15);
    }

    /**
     * 一行「标题 + !」。标题字号由调用方给（卡片 15、首页大字 21）。
     * 「!」一律淡：灰底灰字，危险卡才用淡红底红字 —— 它是入口，不是按钮，别用高饱和蓝抢视线。
     */
    void headRow(LinearLayout c, String label, String help, boolean danger, int size) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(4);
        row.setLayoutParams(rlp);
        c.addView(row);

        TextView lab = text(label, danger ? C_RED_TEXT : Theme.txt(), size);
        lab.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(lab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (help == null || help.isEmpty()) return;

        final TextView bang = new TextView(this);
        bang.setText("!");
        bang.setTextSize(11);
        bang.setTextColor(danger ? C_RED_TEXT : Theme.sub2());
        bang.setTypeface(Typeface.DEFAULT_BOLD);
        bang.setGravity(Gravity.CENTER);
        int sz = dp(22);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(sz, sz);
        blp.leftMargin = dp(8);
        bang.setLayoutParams(blp);
        bang.setBackground(oval(danger ? C_RED_BG : Theme.grey()));
        row.addView(bang);

        final TextView body = text(help, Theme.sub(), 13);
        body.setPadding(dp(12), dp(10), dp(12), dp(10));
        body.setBackground(round(Theme.inner(), 12));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(6);
        body.setLayoutParams(hlp);
        body.setVisibility(View.GONE);
        c.addView(body);
        bang.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            bang.setText(show ? "–" : "!");
        });
    }

    /** 带「!」说明的卡片：标题旁一个圆点，说明点开才看。 */
    LinearLayout cardH(String title, String help) { return cardH(title, help, false); }

    LinearLayout cardH(String title, String help, boolean danger) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(danger ? C_RED_BG : Theme.card(), 16));
        boolean lnd = land();
        c.setPadding(dp(lnd ? 12 : 13), dp(lnd ? 8 : 10), dp(lnd ? 12 : 13), dp(lnd ? 10 : 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(lnd ? 6 : 8);
        c.setLayoutParams(lp);
        if (title != null) stepHead(c, title, help, danger);
        return c;
    }

    /**
     * 卡片里的折叠区：默认收起，只留一行「打开 XXX ›」，点开才铺内容。
     * 打开状态不做记住 —— 换页重画就回到收起，页面始终是干净的一屏。
     */
    LinearLayout foldArea(LinearLayout card, String label) {
        final Button toggle = button("打开 " + label + "  \u203A", null);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setVisibility(View.GONE);
        toggle.setOnClickListener(v -> {
            boolean show = box.getVisibility() != View.VISIBLE;
            box.setVisibility(show ? View.VISIBLE : View.GONE);
            toggle.setText((show ? "收起 " + label + "  \u25B4" : "打开 " + label + "  \u203A"));
        });
        card.addView(toggle);
        card.addView(box);
        return box;
    }

    /** 两列并排的大按钮：刷写页「固件选择」的四宫格。 */
    /** 横屏一行四个（竖屏两行太占高，底下「一键刷入」会被挤到屏外）。 */
    LinearLayout quadRow4(Button a, Button b, Button c2, Button d) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        row.setLayoutParams(rlp);
        Button[] bs = {a, b, c2, d};
        for (int i = 0; i < 4; i++) {
            bs[i].setTextSize(13);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            if (i < 3) lp.rightMargin = dp(4);
            row.addView(bs[i], lp);
        }
        return row;
    }

    LinearLayout quadRow(Button a, Button b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boolean lnd = land();
        rlp.topMargin = dp(lnd ? 5 : 8);
        row.setLayoutParams(rlp);
        a.setTextSize(lnd ? 14 : 16);
        b.setTextSize(lnd ? 14 : 16);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = dp(6);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.leftMargin = dp(6);
        row.addView(a, l1);
        row.addView(b, l2);
        return row;
    }

    /** 从一段多行文本里取「键：值」那一行的值（读 OpenDMR 的「版本：」用）。 */
    static String after(String textSrc, String key) {
        if (textSrc == null) return "";
        int i = textSrc.indexOf(key);
        if (i < 0) return "";
        int j = i + key.length();
        int k = textSrc.indexOf('\n', j);
        return (k < 0 ? textSrc.substring(j) : textSrc.substring(j, k)).trim();
    }

    /** 压成一行、去掉不可打印字符，太长截断。 */
    static String oneLine(String s, int max) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x20 && ch != 0x7F) sb.append(ch);
        }
        String r = sb.toString().trim().replaceAll("\\s+", " ");
        return r.length() <= max ? r : r.substring(0, max) + "…";
    }

    String ts() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    /** 日志锁：读写日志的线程有好几个（UI、备份、刷写），不加锁会把行写串、把 StringBuilder 写坏。 */
    final Object logLock = new Object();

    /** 每一行都同时写进文件（Android/data/com.dm32.toolbox/files/logs），闪退也不丢；界面刷新做节流，刷机时不卡。 */
    /** 一条短提示，不打断操作。 */
    void toastLong(String msg) {
        try { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show(); }
        catch (Throwable ignored) { }
    }

    /** 日志目录：私有 files/logs（不用权限，拔卡也在）。 */
    File logDir() {
        File d = new File(getExternalFilesDir(null), "logs");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 最上面那颗「!」旁边的两颗小按钮：导出到 Download、分享这段文字。 */
    LinearLayout logTools() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(10), dp(4), dp(10), dp(4));
        TextView a = logToolBtn("导出到 Download");
        a.setOnClickListener(v -> exportLogs());
        TextView b = logToolBtn("分享这段");
        b.setOnClickListener(v -> shareLogText());
        TextView c = logToolBtn("清空屏幕");
        c.setOnClickListener(v -> {
            logBuf.setLength(0);
            logView.setText("");
            say("（屏幕上的日志已清空，文件里那份还在）");
        });
        TextView d = logToolBtn("复制全部");
        d.setOnClickListener(v -> {
            String all = logBuf.toString();
            if (all.trim().isEmpty()) { toastLong("还没有日志"); return; }
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("DM32 日志", all));
            toastLong("整段日志已复制，可以去粘给别人");
        });
        TextView e = logToolBtn("收起 \u25BE");
        e.setOnClickListener(v -> {
            if (logOverlay != null) logOverlay.setVisibility(View.GONE);
            if (logScroll != null) logScroll.setVisibility(View.GONE);
            if (row != null) row.setVisibility(View.GONE);
            if (logHead != null) logHead.setText("看日志  \u25B8");
        });
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(d, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    TextView logToolBtn(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(11.5f);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Theme.acc());
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        return t;
    }

    /** 把 logs/ 里所有日志复制一份到 Download/DM32：文件管理器、电脑 adb 都能直接拿走。 */
    void exportLogs() {
        bg(() -> {
            int n = 0;
            String last = "";
            File[] fs = logDir().listFiles();
            if (fs != null) {
                java.util.Arrays.sort(fs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
                for (File f : fs) {
                    if (!f.isFile()) continue;
                    try {
                        byte[] d = new byte[(int) f.length()];
                        java.io.FileInputStream in = new java.io.FileInputStream(f);
                        int off = 0, k;
                        while (off < d.length && (k = in.read(d, off, d.length - off)) > 0) off += k;
                        in.close();
                        last = savePublic(f.getName(), d);
                        n++;
                    } catch (Throwable e) {
                        say("这份抄不出去：" + f.getName() + " · " + e);
                    }
                }
            }
            say(n == 0 ? "logs/ 里还没有文件" : "已导出 " + n + " 份日志 → " + last);
            final String msg = n == 0 ? "logs/ 里还没有文件" : "已导出 " + n + " 份 → " + last;
            ui(() -> toastLong(msg));
        });
    }

    /** 分享最近这段日志的纯文本：微信 / 邮件 / 备忘录都能收，不用先找文件。 */
    void shareLogText() {
        String txt;
        synchronized (logLock) {
            txt = logBuf.length() > 12000 ? logBuf.substring(logBuf.length() - 12000) : logBuf.toString();
        }
        if (txt.trim().isEmpty()) { toastLong("日志是空的"); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "DM32 工具箱日志");
        i.putExtra(Intent.EXTRA_TEXT, txt);
        try {
            startActivity(Intent.createChooser(i, "把日志发到…"));
        } catch (Throwable e) {
            toastLong("没有可分享的应用，先点「导出到 Download」");
        }
    }

    /** 启动时把上一次的日志尾巴接在缓冲最前面。 */
    void loadPrevLog() {
        try {
            File[] fs = logDir().listFiles();
            if (fs == null) return;
            File last = null;
            for (File f : fs) {
                String n = f.getName();
                if (f.isFile() && n.startsWith("dm32-") && n.endsWith(".log"))
                    if (last == null || f.lastModified() > last.lastModified()) last = f;
            }
            if (last == null) return;
            java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(last), "UTF-8"));
            for (String one; (one = r.readLine()) != null; ) {
                lines.addLast(one);
                if (lines.size() > 300) lines.removeFirst();
            }
            r.close();
            StringBuilder b = new StringBuilder();
            b.append("—— 上次运行 · ").append(last.getName()).append("（尾巴 ").append(lines.size()).append(" 行）——\n");
            for (String one : lines) b.append(one).append('\n');
            b.append("—— 这次运行 ——\n");
            synchronized (logLock) { logBuf.insert(0, b.toString()); }
        } catch (Throwable ignored) {
        }
    }

    /** 未捕获异常也落一份 crash-*.log：横屏闪退这类问题，下次能直接把文件发给我。 */
    void installCrashLog() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                File f = new File(logDir(), "crash-" + stamp() + ".log");
                java.io.PrintWriter w = new java.io.PrintWriter(
                        new java.io.OutputStreamWriter(new java.io.FileOutputStream(f, true), "UTF-8"));
                w.println("CRASH " + stamp() + "  thread=" + t.getName());
                w.println("land=" + land() + "  tab=" + tab + "  sdk=" + Build.VERSION.SDK_INT);
                e.printStackTrace(w);
                w.println("--- 最近日志 ---");
                synchronized (logLock) { w.print(logBuf.toString()); }
                w.close();
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    /** 展开日志时按现在的缓冲重排一遍，免得页面重建后看到一片空白。 */
    void refreshLogView() {
        String txt;
        synchronized (logLock) {
            txt = logBuf.length() > 6000 ? logBuf.substring(logBuf.length() - 6000) : logBuf.toString();
        }
        logView.setText(txt);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    /**
     * 失败要看得见：日志里照写一份，同时弹一个只带「知道了」的小框。
     * 以前这些错只进日志，而日志默认收起，用户看到的就是「点了没反应」。
     */
    void fail(String title, String msg) {
        say(title + "：" + msg);
        final String body = (msg == null || msg.trim().isEmpty()) ? "电台没应答，或者这一步被拒了。" : msg;
        runOnUiThread(() -> {
            try {
                themed()
                        .setTitle(title)
                        .setMessage(body + "\n\n要看前因后果，点底下「看日志」——那几行已经写进去了。")
                        .setPositiveButton("知道了", null)
                        .show();
            } catch (Throwable t) {
                toastLong(title);
            }
        });
    }

    void say(String raw) {
        String line = ts() + "  " + raw;
        lastSay = raw;
        boolean needPost = false;
        long wait = 0;
        synchronized (logLock) {
            logBuf.append(line).append('\n');
            if (logBuf.length() > 24000) logBuf.delete(0, logBuf.length() - 18000);
            // 只排队，不在这里碰磁盘：写文件由 logDrain 干，锁里绝不做 I/O
            if (logQ.size() < 4000) logQ.add(line); else logQ.poll();
            logDrain();

            // 界面只排一次刷新：写回时一秒钟能来几十行，一行一刷会把主线程压死（真机上直接 ANR）
            if (!logPending) {
                logPending = true;
                needPost = true;
                wait = Math.max(0, 250 - (System.currentTimeMillis() - lastUi));
            }
        }
        if (!needPost) return;
        final long w = wait;
        logView.postDelayed(() -> {
            // 竖屏日志是浮层：看得见与否要看浮层，不是看里面那个 ScrollView（它一直 VISIBLE）
            boolean show = logOverlay != null
                    ? logOverlay.getVisibility() == View.VISIBLE
                    : logScroll.getVisibility() == View.VISIBLE;
            String txt = null;
            synchronized (logLock) {
                logPending = false;
                lastUi = System.currentTimeMillis();
                if (show) txt = logBuf.length() > 6000 ? logBuf.substring(logBuf.length() - 6000) : logBuf.toString();
            }
            // 日志面板收起来时不碰 TextView：备份跑着的时候没人看它，6 KB 重排一次就是几十毫秒白干
            if (txt != null) {
                logView.setText(txt);
                logScroll.fullScroll(View.FOCUS_DOWN);
                if (logTail != null) logTail.setVisibility(View.GONE);
            } else if (logTail != null) {
                // 日志是收起的：正文底下那一行「最后提示」跟着走，别让人以为按钮没反应
                logTail.setVisibility(View.VISIBLE);
                logTail.setText("\u203A " + lastSay);
            }
        }, w);
    }

    /** 主线程卡顿哨兵：再出现「软件卡死」，日志里能留下主线程当时停在哪一行，别猜。 */
    void startUiWatch() {
        Thread t = new Thread(() -> {
            long lastOk = System.currentTimeMillis();
            long lastWarn = 0;
            for (;;) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                final boolean[] answered = {false};
                logView.post(() -> answered[0] = true);
                try { Thread.sleep(1200); } catch (InterruptedException e) { return; }
                long now = System.currentTimeMillis();
                if (answered[0]) { lastOk = now; continue; }
                if (now - lastWarn < 15000) continue;
                lastWarn = now;
                StringBuilder sb = new StringBuilder("主线程卡住 " + (now - lastOk) + " ms，当时的栈：");
                try {
                    StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
                    for (int i = 0; i < st.length && i < 14; i++) sb.append("\n    ").append(st[i]);
                } catch (Throwable e) {
                    sb.append("（取不到栈）");
                }
                say(sb.toString());
            }
        }, "ui-watch");
        t.setDaemon(true);
        t.start();
    }

    /** 日志最多留几份。 */
    static final int logsKeep = 20;

    /** 目录里名字以 pre 开头、以 suf 结尾的文件只留最新 keep 份（其余删掉）。删不动就算了，不抛。 */
    static void pruneOld(int keep, String pre, String suf, File dir) {
        try {
            File[] all = dir.listFiles();
            if (all == null) return;
            java.util.List<File> hit = new java.util.ArrayList<File>();
            for (File f : all) {
                String n = f.getName();
                if (f.isFile() && n.startsWith(pre) && n.endsWith(suf)) hit.add(f);
            }
            if (hit.size() <= keep) return;
            java.util.Collections.sort(hit, new java.util.Comparator<File>() {
                public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
            });
            for (int i = keep; i < hit.size(); i++) hit.get(i).delete();
        } catch (Throwable ignored) { }
    }

    /** 把排队的日志行抄进文件。整条线程里做 I/O，谁也别在 logLock 里等磁盘。 */    void logDrain() {
        if (logDrainOn) return;
        logDrainOn = true;
        Thread t = new Thread(() -> {
            for (;;) {
                String one;
                synchronized (logLock) {
                    one = logQ.poll();
                    if (one == null) { logDrainOn = false; break; }
                }
                try {
                    if (logOut == null) {
                        File d = new File(getExternalFilesDir(null), "logs");
                        d.mkdirs();
                        logFile = new File(d, "dm32-" + stamp() + ".log");
                        pruneOld(logsKeep, "dm32-", ".log", d);   // 只留最近几份，别让日志把手机塞满
                        logOut = new FileOutputStream(logFile, true);
                        logOut.write(("DM32 工具箱 " + Build.MANUFACTURER + " " + Build.MODEL
                                + " Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n").getBytes("UTF-8"));
                    }
                    logOut.write((one + "\n").getBytes("UTF-8"));
                    if ((++logWrites % 20) == 0) logOut.flush();
                } catch (Throwable ignored) { }
            }
            try { if (logOut != null) logOut.flush(); } catch (Throwable ignored) { }
        }, "log-drain");
        t.setDaemon(true);
        t.start();
    }

    boolean logPending;

    void bg(Runnable r) {
        new Thread(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                say("出错：" + t);
            }
        }).start();
    }

    // ---------------------------------------------------------------- 串口闸
    // 一根写频线，同一时刻只能有一件事在说话。两条线程一起发帧，回应一定对不上，
    // 后一条还会把前一条的串口关掉 —— 日志里那一串「Connection closed」「开始读信道区」
    // 就是几件事同时抢同一根线抢出来的。
    final Object lineGate = new Object();
    volatile String lineOwner;

    /** 拿闸（不排队）：拿不到就说明有人正在用这根线，直接告诉用户，不开第二条线程。 */
    boolean lineTake(String why) {
        synchronized (lineGate) {
            if (lineOwner != null) {
                say("正在" + lineOwner + "，等它做完再点。两条任务一起用这根线，帧一定串。");
                return false;
            }
            lineOwner = why;
            return true;
        }
    }

    void lineGive() { synchronized (lineGate) { lineOwner = null; } }

    boolean lineFree() { synchronized (lineGate) { return lineOwner == null; } }

    String lineWhy() { synchronized (lineGate) { return lineOwner; } }

    /** 碰电台的活一律从这里起：拿不到闸就只提示一句，不会第二条线程一起发帧。 */
    void bgLine(String why, Runnable r) {
        if (!lineTake(why)) return;
        busyShow(busyLabel(why));
        new Thread(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                say("出错：" + t);
            } finally {
                lineGive();
                busyHide();
            }
        }).start();
    }

    /** 一句人话：这次后台在干什么（顶栏那条提示用的）。 */
    static String busyLabel(String why) {
        if (why == null || why.isEmpty()) return "正在和电台通信……";
        switch (why) {
            case "读写电台": return "正在和电台通信（读/写数据）……";
            case "读信道": return "正在读取信道表……";
            case "写信道": return "正在把信道写进电台……";
            case "识别电台": return "正在识别固件……";
            case "自动识别": return "正在自动识别电台……";
            case "刷固件": return "正在刷写固件（别动线、别断电）……";
            case "等 loader": return "正在等 loader（90 秒窗口）……";
            case "重启电台": return "正在让电台重启……";
            case "读写卫星": return "正在读写卫星……";
            case "写回码表": return "正在把码表写回电台……";
            default: return "正在" + why + "……";
        }
    }

    /** 顶栏提示：干活时亮起来，配上「读到第几条」这种细进度。 */
    void busyShow(String s) {
        if (busyBar == null) return;
        runOnUiThread(() -> {
            if (busyBar == null) return;
            if (s != null && busyText != null) busyText.setText(s);
            if (busyBar.getVisibility() != View.VISIBLE) busyBar.setVisibility(View.VISIBLE);
        });
    }

    void busyStep(String s) {
        if (s == null) return;
        runOnUiThread(() -> { if (busyText != null && busyBar != null
                && busyBar.getVisibility() == View.VISIBLE) busyText.setText(s); });
    }

    void busyHide() {
        if (busyBar == null) return;
        runOnUiThread(() -> { if (busyBar != null) busyBar.setVisibility(View.GONE); });
    }

    /** 把日志面板拉出来（顶栏提示条点一下就走这里）。 */
    void openLogPanel() {
        runOnUiThread(() -> {
            if (land()) {
                if (logScroll == null) return;
                logScroll.setVisibility(View.VISIBLE);
                if (logToolRow != null) logToolRow.setVisibility(View.VISIBLE);
                if (logHead != null) logHead.setText("看日志  \u25BE");
            } else {
                if (logOverlay == null) return;
                logOverlay.setVisibility(View.VISIBLE);
                if (logToolRow != null) logToolRow.setVisibility(View.VISIBLE);
                if (logHead != null) logHead.setText("看日志  \u25BE");
            }
            refreshLogView();
        });
    }

    // ---------------------------------------------------------------- 识别

    /** 被动听：不发送任何字节，只数线上来了多少。用来分开「插头没接触/线坏」和「电台在说话但不跟这套协议」。 */
    byte[] listen(Port p, int ms) {
        p.resetInput();
        java.io.ByteArrayOutputStream acc = new java.io.ByteArrayOutputStream();
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            byte[] c = p.readExact(256, 100);
            if (c.length > 0) acc.write(c, 0, c.length);
        }
        return acc.toByteArray();
    }

    String hexHead(byte[] b, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length && i < max; i++) sb.append(String.format("%02X ", b[i]));
        return sb.toString().trim();
    }

    /** 刷完这族的镜像，这台会变成什么、信道还能不能按老法子读。 */
    String switchHint(Firmware.Ident id) {
        if (id == null) return "刷之前建议先在「备份」页把整片映像存一份；认不出的镜像我只能按型号串校验，别的保不了。";
        String how;
        if ("mayhem".equals(id.key)) how = "刷完就是 DM32Mayhem（RadioFoundry 树上的 fork）：开机先过责任确认页，"
                + "输入屏上那串六位码才进 App 网格（SAME / OOK / MDC-1200 / P25 CC / APRS / RTTY / FM 收发）。"
                + "码表还是开放固件那套（基址 0x700000），信道、联系人、卫星照常读写。"
                + "这份镜像不带 AMBE 语音编解码：FM 和分组正常，DMR 语音不会出声（固件本身就没带，不是刷坏了）。";
        else if ("radiofoundry".equals(id.key)) how = "刷完就是 RadioFoundry 系：开机不用按键就能识别，信道按开放固件码表读（基址 0x700000），卫星走 0x26。";
        else if ("opendmr".equals(id.key)) how = "刷完就是 OpenDMR 系：区域 9 报机型，信道按 OpenGD77 码表读，卫星只能读不能写。";
        else if ("wavex".equals(id.key)) how = "刷完就是 WaveX：信道区变成它自己的 48 扇区（WXC1），原来的码表不再适用，得用 WaveX 那套重新写。";
        else if ("hk6b".equals(id.key)) how = "刷完还是原厂布局这一类：信道仍按 0x12 频道页读。";
        else if ("zh".equals(id.key)) how = "刷完是中文优化版：原厂布局，信道仍按 0x12 频道页读，界面中文。";
        else if ("nxdn".equals(id.key)) how = "刷完是 NXDN-P25 那个分支：码表还是 RadioFoundry 那套（基址 0x700000），多出 NXDN、P25 和 P25 集群。";
        else how = "刷完回到原厂布局：信道按 0x12 频道页读，出厂状态。";
        return how + "\n跨族刷写会连码表一起换掉——现在电台里的信道先备份再刷。";
    }

    /** 这份镜像里带不带「在线升级」那段程序（带的话电台开着就能刷）。 */
    boolean hasLoader(byte[] data) {
        if (data == null) return false;
        try {
            byte[] raw = (byte[]) Firmware.unwrap(data, Loader.DM32)[0];
            return SerialUpdate.hasMarker(raw);
        } catch (Exception e) {
            return false;
        }
    }

    void capRow(LinearLayout box, String what, String how, int color) {
        TextView t = text(what + "  " + how, color, 12);
        t.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.addView(t);
    }

    /** 「现在这台能做什么」：卡面只留一行摘要，四条明细收进「!」。 */
    LinearLayout capabilityCard() {
        String m = radioMode == null ? "" : radioMode;
        boolean loader = "更新模式".equals(m);
        boolean wx = m.startsWith("运行固件 · WaveX");
        boolean rf = m.startsWith("运行固件 · RadioFoundry");
        boolean od = m.startsWith("运行固件 · OpenDMR");
        boolean cps = m.startsWith("运行固件 · CPS") || m.startsWith("运行固件 · 支持");

        String flash = loader ? "可以的——loader 就在线，直接去刷写页（三族镜像都能写）"
                : (od || wx || rf) ? "不用关机：刷写页点「一键刷入」，它开着就能刷（也还能进更新模式刷）"
                : "要先进更新模式：关机 → 按住 PTT+SK1 → 开机（绿 LED、黑屏）→ 松手 → 回这页点识别";
        String online = (od || wx || rf)
                ? "能：固件自带更新 loader，开着就能刷（刷写页最上面那个「一键刷入」），不用关机、不用按键"
                : (loader ? "电台正停在 loader：直接刷就行，不用走在线升级"
                          : "这类固件没带更新 loader，只能进更新模式（PTT+SK1）刷");
        String chan;
        if (wx) chan = "能读能写（WaveX 48 扇区，WXC1 布局）";
        else if (rf) chan = "能读能写（开放固件码表，基址 0x700000）";
        else if (od) chan = "能读能写（OpenGD77 布局，含 P25/NXDN/M17/YSF/D-STAR）";
        else if (cps) chan = "能读能写（原厂 0x12 频道页，只改名称与收发频率亚音）";
        else if (!loader) chan = "还没识别就别急着读：回去点 ② 识别电台";
        else chan = "更新模式下读不到（loader 只认程序区），回正常开机再来";
        String sat;
        if (wx) sat = "能写（WXTL 扇区）";
        else if (rf) sat = "能写（调试链路 0x26）";
        else if (od) sat = "只能读（TLE 是 4 bit 压缩存的，压缩规则没拿到，写回去会写歪）";
        else if (loader) sat = "更新模式下不能写，回正常开机";
        else sat = "这类固件没有卫星区（刷成中文优化版/OpenDMR/WaveX 才有）";

        String help = "· 刷固件：" + flash + "\n"
                + "· 在线升级：" + online + "\n"
                + "· 信道：" + chan + "\n"
                + "· 卫星：" + sat + "\n\n"
                + "镜像认亲在刷写页：选好 .bin 会告诉你这是哪一族、刷完整台变成什么。";
        if (radioDetail != null && !radioDetail.trim().isEmpty()) help += "\n\n" + radioDetail.trim();
        if (chipUid != null) help += "\n\n芯片 UID：" + chipUid;

        String summary;
        if (loader) summary = "在更新模式：只能刷固件，读不了信道";
        else if (wx || rf || od || cps) summary = "信道能读能写 · 刷固件" + ((od || wx || rf) ? "不用关机" : "要进更新模式");
        else summary = "还没认出来：先回上面识别一次";

        LinearLayout c = cardH("现在这台能做什么", help);
        TextView sum = text(summary, (loader || od || wx || rf) ? Theme.txt() : Theme.warn(), 13);
        sum.setPadding(0, dp(6), 0, dp(2));
        c.addView(sum);
        // 版本号只在这张卡上说一次（高级页不再单开一张「已识别」卡）
        if (radioMode != null) {
            String ver = "";
            if (radioDetail != null) {
                java.util.regex.Matcher mt = java.util.regex.Pattern
                        .compile("v[0-9]+\\.[0-9]+[^\\s，]*").matcher(radioDetail);
                if (mt.find()) ver = "固件 " + mt.group();
            }
            if (chipUid != null && chipUid.length() > 8) {
                ver += (ver.isEmpty() ? "" : " · ") + "芯片 " + chipUid.substring(0, 8) + "…";
            }
            if (!ver.isEmpty()) {
                TextView vt = text(ver, Theme.sub2(), 12);
                vt.setPadding(0, dp(4), 0, 0);
                c.addView(vt);
            }
            if ("更新模式".equals(radioMode)) c.addView(button("去刷写页 →", v -> showTab(1)));
            else if (cps || od || wx || rf) c.addView(button("去信道页读码表 →", v -> showTab(2)));
        }
        return c;
    }

    /** 电台状态的白话版：不写 CPS / loader 这些词。 */
    String friendlyRadio() {
        if (radioMode == null) return "还没认出来";
        if (radioMode.contains("更新模式")) return "在更新模式（这时只能刷固件，读不了信道）";
        if (radioMode.startsWith("运行固件")) {
            String tail = radioMode.replace("运行固件 · ", "").replace("运行固件", "").trim();
            return "正常开机中 · " + (tail.isEmpty() ? "运行固件" : tail);
        }
        return radioMode;
    }

    /** 首页：只放「看状态 → 三步走 → 挑一件事」，术语和排查都在「高级」里。 */
    void tabHome() {
        final boolean wired = port != null;
        final boolean known = radioMode != null;
        final boolean loop = wired && !known && linkLoop;

        LinearLayout st = new LinearLayout(this);
        st.setOrientation(LinearLayout.VERTICAL);
        // 颜色只表达一件事：认到了才是绿；线没通 / 回环是黄；连上了还没读是中性灰
        st.setBackground(round((known && wired && !loop) ? Theme.okBg()
                : (!wired || loop) ? Theme.warnBg() : Theme.card(), 16));
        st.setPadding(dp(14), dp(11), dp(14), dp(12));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.bottomMargin = dp(8);
        st.setLayoutParams(stlp);

        String bigTxt = known ? "电台认到了"
                : (loop ? "线通了，信号没进电台"
                : (wired ? "线插好了，还差一步" : "还没插写频线"));
        String stHelp = "· 写频线：" + (!wired ? "没连上" : loop ? "插着，但字节原样弹回来了（回环）" : "已连上（" + cable + "）")
                + "\n· 现在装的：" + nowFwText()
                + (chipUid != null && chipUid.length() > 8 ? "\n· 芯片 UID：" + chipUid : "")
                + (radioDetail != null && !radioDetail.trim().isEmpty() ? "\n· 详细：" + radioDetail.trim() : "")
                + "\n\n"
                + (!wired ? "写频线一头插电台侧面，另一头插手机，插到底会「咔」一声。插上以后这里会自己变成「线插好了」。"
                        : loop ? "回环一般是 2.5 / 3.5 两个插头没插到底，或者这条线只有充电针脚、没有数据线。"
                        : "插着线就会自己认；换过固件以后再点一次「重读」。读完 / 写完电台会自己重启，不用你关机。");
        headRow(st, bigTxt, stHelp, false, 21);

        // 一行摘要：只说读到没有 + 版本；写频线细节、芯片、排查全在「!」里
        TextView sum = text("现在装的：" + fwShort(), known ? Theme.txt() : Theme.warn(), 15);
        sum.setTypeface(Typeface.DEFAULT_BOLD);
        sum.setPadding(0, dp(6), 0, 0);
        fwNowView = sum;
        st.addView(sum);
        if ("更新模式".equals(radioMode)) st.addView(button("去刷写页 →", v -> showTab(1)));
        body.addView(st);

        // ---- 两步：状态收成一行，动作写在按钮上，步骤解释进「!」
        LinearLayout steps = cardH("先做这两步",
                "第 1 步 插线：写频线插到底（电台侧面那个口），另一头插手机。\n"
                + "第 2 步 读固件：电台正常开机、插着线，点「读固件」，1~3 秒读出机型和版本，同时判断这台该走哪条刷写路（在线升级还是更新模式）。\n\n"
                + "记住三句：\n"
                + "· 在线升级：电台照现在这样开着，插着线点一下就行，不用关机、不用按键。\n"
                + "· 更新模式：关掉，按住 PTT+SK1（PTT 下面那个侧键）再开机，屏幕黑、绿灯亮，就是进去了。\n"
                + "· 不管走哪条，引导程序都在 0xC000 以下，不会被写坏 —— 真出问题还有更新模式能救。");
        steps.addView(text((wired ? (loop ? "线插着，但在回环" : "✔ 线已连通") : "线还没通")
                        + " · " + (known ? "固件已读" : "固件还没读"),
                (wired && !loop) ? Theme.ok() : Theme.warn(), 13));
        if (!wired) {
            steps.addView(bigButton("① 插好线，检查一次", C_GREY, v -> bgLine("读写电台", () -> {
                cable();
                linkLoop = false;
                autoIdentify();
                runOnUiThread(this::showTab0);
            })));
        }
        steps.addView(bigButton(known ? "② 重读一次固件" : "② 读固件 · 约 1~3 秒", known ? C_GREY : C_BLUE, v -> bgLine("识别电台", () -> {
            Port p = cable();
            TextView out = fwNowView;
            if (p == null) {
                if (out != null) out.post(() -> out.setText("现在装的：写频线还没通，先做第 1 步"));
                return;
            }
            if (out != null) out.post(() -> out.setText("现在装的：正在读……"));
            identify(out);
        })));
        body.addView(steps);

        // ---- 入口卡：认完电台，接下来要做哪件事
        LinearLayout todo = cardH("接下来做哪件事",
                "· 刷固件：去刷写页挑一份，官方原厂 / 开源固件 / 自定义·直链 / 本机已有 四个入口；选完再问你一次才动手。\n"
                + "· 备份电台：把现在这颗电台的东西整份存到手机里，刷坏了能救回来，第一次先做这个。\n"
                + "· 读 / 写信道：看、改名字频率模式，改完写回电台。\n"
                + "· 卫星：看、改这颗星历表。");
        todo.addView(bigButton("刷固件", C_GREY, v -> showTab(1)));
        todo.addView(bigButton(known ? "备份电台（第一次先做这个）" : "备份电台", known ? C_GREEN : C_GREY, v -> showTab(4)));
        todo.addView(quadRow(bigButton("读 / 写信道", C_GREY, v -> showTab(2)),
                bigButton("卫星", C_GREY, v -> showTab(3))));
        TextView advLink = text("看不懂的术语、认不出电台 → 去「高级」", Theme.acc(), 12);
        advLink.setPadding(dp(6), dp(8), 0, 0);
        advLink.setOnClickListener(v -> showTab(5));
        todo.addView(advLink);
        body.addView(todo);

        // ---- 最近：把「上次干了什么」摆出来，既让人放心，也把这一页底下那片空填上
        LinearLayout recent = cardH("最近",
                "· 上次备份 / 上次刷入都记在这里，时间来自备份文件的修改时间，删掉文件这里会自动变回「还没」。\n"
                + "· 「现在装的」是最近一次识别读到的固件版本，读不到就显示上一次记住的那份。");
        recent.addView(text("上次备份：" + (bkFlashAt > 0 ? hhmm(bkFlashAt) + (bkGone() ? "（文件不在了）" : "") : "还没"),
                bkFlashAt > 0 ? Theme.sub() : Theme.sub2(), 13));
        recent.addView(text("上次刷入：" + (lastFlash != null
                        ? Firmware.pretty(lastFlash.length) + " · " + Firmware.sha256(lastFlash).substring(0, 8)
                        : "这次启动还没刷过"),
                lastFlash != null ? Theme.sub() : Theme.sub2(), 13));
        recent.addView(text("现在装的：" + (fwNow == null || fwNow.isEmpty() ? "还没读到" : fwNow),
                Theme.sub(), 13));
        body.addView(recent);

        // 认到了族、但还没读到具体版本（比如从别的页认的）：后台补读一次，读完自己刷这一页
        if (known && (fwNow == null || fwNow.isEmpty()) && !readingFw) {
            readingFw = true;
            bgLine("识别电台", () -> {
                try {
                    if (cable() != null) identify(null);
                } catch (Throwable ignored) {
                } finally {
                    readingFw = false;
                }
            });
        }
    }

    /** 首页那句「现在装的：…」：真读到版本就用它，没读到就明说。 */
    /** 首页那行「现在装的」只留短名：完整版本号在「!」里，别在卡面上折成两行。 */
    String fwShort() {
        if (radioMode == null) return "还没读到";
        String f = nowFwText();
        int i = f.indexOf('（');
        if (i > 0) f = f.substring(0, i);
        if (f.length() > 18) f = f.substring(0, 18) + "…";
        return f;
    }

    String nowFwText() {
        if (radioMode == null) return "还没读到（插着线点下面的「读固件」）";
        if (fwNow != null && !fwNow.isEmpty()) return fwNow;
        return friendlyRadio();
    }
    void showTab0() { showTab(0); }

    /** 高级页：只放两件事 —— 外观，和一张「排查与工具」的入口卡。 */
    void tabAdvanced() {
        appearanceCard();
        toolsCard();
        body.addView(aboutCard());
    }

    /** 二级页：顶上一条「← 返回高级」，下面铺原来的内容，返回就重画高级页。 */
    void advSub(Runnable build) {
        advSub(5, build);
    }

    /** 二级页：从哪一页进来就退回哪一页（刷写页进来的退刷写页）。 */
    void advSub(int home, Runnable build) {
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        subBack = true;
        subHome = home;
        TextView back = text("← 返回" + (home == 1 ? "刷写" : "高级"), Theme.acc(), 14);
        back.setPadding(dp(6), dp(2), 0, dp(8));
        back.setOnClickListener(v -> showTab(home));
        body.addView(back);
        build.run();
    }

    /** 排查与工具：五行入口，具体内容都进二级页。 */
    void toolsCard() {
        LinearLayout c = cardH("排查与工具",
                "平时用不到，出问题才进来。每一项点进去都是一个单独的小页，看完点「← 返回高级」回来。\n"
                + "· 识别与排查：三条链路（厂商更新模式 / 调试链路 A5 5A / CPS 串口）分别怎么试，术语和报错都在那里；\n"
                + "· 退出编程界面：读完 / 写完电台停在 CPS 屏时用，按顺序关屏再重启；\n"
                + "· CPS 探测：发一次完整读请求，看这台肯不肯聊；\n"
                + "· 离线自检：不用电台，验 App 自己的解包、校验、协议拼帧；\n"
                + "· 内置固件清单：App 自带那一份原厂的来历、大小、SHA-256。");
        c.addView(button("识别与排查 · 三条链路  \u203A", v -> advSub(this::tabIdentify)));
        c.addView(button("退出编程界面 / 重启电台  \u203A", v -> advSub(() -> body.addView(cpsExitCard()))));
        c.addView(button("CPS 探测 · 肯不肯聊  \u203A", v -> advSub(() -> body.addView(cpsProbeCard()))));
        c.addView(button("离线自检 · 不用电台  \u203A", v -> advSub(this::tabSelfTest)));
        c.addView(button("内置固件清单  \u203A", v -> advSub(this::manifestCard)));
        body.addView(c);
    }

    /** 收尾：读/写结束以后电台还停在 CPS 屏，这里一键把它送回正常界面。 */
    LinearLayout cpsExitCard() {
        LinearLayout c = cardH("让电台退回正常界面",
                "读或写结束以后，电台屏幕有时还停在「CPS / Reading / Writing / PC 连接」这类画面上，"
                + "这时候它不能收发。这一颗按顺序做两件事：\n"
                + "· 'C' 5 关掉 CPS 屏——固件要静默 2 秒才真的关，所以这里会等够再放手；\n"
                + "· 'C' 6 0 让它存设置并重启（OpenDMR / RadioFoundry 及各家 fork 都认这条）。\n"
                + "还是没有反应：按一下电台任意键，或者关机再开。信道数据早就存好了，这一步只影响屏幕。");
        c.addView(button("让电台退出编程界面并重启", v -> bgLine("重启电台", () -> {
            say("收尾：先关 CPS 屏，再让它存设置重启……");
            releaseRadio();
            say(radioIdleTip().trim());
        })));
        return c;
    }

    /** CPS 探测：整条读一次，看电台肯不肯聊。诊断用，所以放在「高级」里。 */
    LinearLayout cpsProbeCard() {
        LinearLayout c0 = cardH("CPS 探测（看电台肯不肯聊）",
                "用一次完整的读请求问它；能读到字节，就说明信道可以直接读、直接写。\n"
                + "读不到不代表线坏：更新模式、或者固件不开放这条命令，都会读不到。");
        TextView cout = text("", Theme.sub(), 12);
        cout.setPadding(0, dp(8), 0, 0);
        c0.addView(cout);
        c0.addView(button("探测 CPS 是否可达", v -> bgLine("读写电台", () -> {
            Port p = cable();
            if (p == null) { noCable(); return; }
            DebugLink dl = new DebugLink(p, 2000);
            StringBuilder sb = new StringBuilder();
            int best = -1;
            for (int area : new int[]{9, 1, 5}) {
                sb.append("区 ").append(area).append(" @0x0：");
                try {
                    byte[] r = dl.cpsRead(area, 0, 32, 1);
                    if (r == null) {
                        sb.append("拒绝（-）\n");
                    } else {
                        sb.append(r.length).append(" 字节 ").append(Loader.hex(r)).append('\n');
                        if (best < 0 && area != 9) best = area;
                    }
                } catch (FlashError e) {
                    sb.append(e.getMessage()).append('\n');
                }
            }
            sb.append("（这台一次只肯给 256 字节：要更大的它不回话，不是链路坏）");
            if (best > 0) sb.append("\n→ 这台固件的码表在区 ").append(best).append("。");
            final String m = sb.toString();
            runOnUiThread(() -> cout.setText(m));
            say("CPS 探测：\n" + m);
        })));
        c0.addView(button("地址体检（只读 + 试探扇区，不改内容）", v -> bgLine("读写电台", () -> {
            Port p = cable();
            if (p == null) { noCable(); return; }
            StringBuilder sb = new StringBuilder();
            sb.append(rawTry(p, "① 区 2 @0（EEPROM 镜像：回 - 就说明这块固件没有板级 map）", new byte[]{0x52, 2, 0, 0, 0, 0, 0, 16}, 900));
            sb.append(rawTry(p, "② 区 1 @0x0（按物理地址应是低区/启动区）", new byte[]{0x52, 1, 0, 0, 0, 0, 0, 16}, 900));
            sb.append(rawTry(p, "③ 区 1 @0x700000（物理码表起点）", new byte[]{0x52, 1, 0, 0x70, 0, 0, 0, 16}, 900));
            sb.append(rawTry(p, "④ 区 1 @0x3790（镜像码表/信道 1）", new byte[]{0x52, 1, 0, 0, 0x37, (byte) 0x90, 0, 16}, 900));
            sb.append(rawTry(p, "⑤ 区 1 @0x703790（物理码表/信道 1）", new byte[]{0x52, 1, 0, 0x70, 0x37, (byte) 0x90, 0, 16}, 900));
            sb.append(rawTry(p, "⑥ 区 9 电台信息", new byte[]{0x52, 9, 0, 0, 0, 0, 0, 64}, 900));
            String[][] secs = {{"0x700", "0x700000"}, {"0x703", "0x703000"}, {"0x720", "0x720000"}, {"0x003", "0x3000"}};
            for (String[] t : secs) {
                int sn = Integer.parseInt(t[0].substring(2), 16);
                Loader.sleep(700);
                sb.append(rawTry(p, "试写扇区 " + t[1], new byte[]{0x58, 1, (byte) (sn >> 16), (byte) (sn >> 8), (byte) sn}, 2500));
                sb.append(rawTry(p, "   收尾 X 3", new byte[]{0x58, 3}, 800));
            }
            final String m2 = sb.toString();
            runOnUiThread(() -> cout.setText(m2));
            say("地址体检：\n" + m2);
        })));
        return c0;
    }

    /** 发一条原始请求，把收到的字节原样打出来（诊断写通道用，绝不带内容改写）。 */
    String rawTry(Port p, String label, byte[] req, int waitMs) {
        if (req[0] == 0x58 || req[0] == 0x57) { /* 不抢锁，直接发 */ }
        try {
            p.resetInput();
            p.write(req);
            long end = System.currentTimeMillis() + Math.max(500, waitMs);
            java.io.ByteArrayOutputStream acc = new java.io.ByteArrayOutputStream();
            while (System.currentTimeMillis() < end) {
                byte[] r = p.readExact(64, 60);
                if (r.length > 0) acc.write(r, 0, r.length);
            }
            byte[] b = acc.toByteArray();
            return label + " → " + (b.length == 0 ? "没有任何回应" : b.length + " 字节 " + Loader.hex(b)) + "\n";
        } catch (Throwable t) {
            return label + " → 出错：" + t.getMessage() + "\n";
        }
    }

    /** 外观：白天 / 夜晚 / 跟随系统，点一下马上换，选过的记在手机上。 */
    void appearanceCard() {
        LinearLayout c = cardH("外观",
                "· 白天：白底黑字，太阳底下看得清；\n"
                + "· 夜晚：黑底白字，晚上不刺眼；\n"
                + "· 跟随系统：手机开深色就夜晚，关掉就白天（推荐，不用管）。\n"
                + "选过的会记住，下次打开还是这套。");
        c.addView(text("现在：" + Theme.label(), Theme.sub2(), 13));
        c.addView(button("换外观  \u203A", v -> appearanceSheet()));
        body.addView(c);
    }

    /** 外观三选一：菜单里点，点完立刻整套换掉。 */
    void appearanceSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("跟随系统", "手机开深色就夜晚、关掉就白天。推荐，不用管。", C_GREY, () -> setTheme(Theme.AUTO)));
        items.add(new MenuItem("白天", "白底黑字，太阳底下看得清。", C_GREY, () -> setTheme(Theme.LIGHT)));
        items.add(new MenuItem("夜晚", "黑底白字，晚上不刺眼。", C_GREY, () -> setTheme(Theme.DARK)));
        menuSheet("外观", "现在：" + Theme.label() + "。选过的会记住，下次打开还是这套。", items);
    }

    void tabIdentify() {
        // 原来这里还单开一张「已识别」绿卡，跟下面「现在这台能做什么」说的是同一件事：
        // 版本、芯片、去刷写/去信道的入口现在都并进那张卡了。
        body.addView(capabilityCard());

        LinearLayout c = cardH("先认电台，再动手",
                "三条路依次问：① 更新模式（loader，只能刷）② 调试链路 A5 5A（RadioFoundry 系）"
                        + " ③ CPS 串口协议（原厂/中文优化/OpenDMR，开机就能读信道；OpenDMR 系还能在线升级）。正常开机和更新模式都能认。\n"
                        + "认出来以后，上面那张「现在这台能做什么」会跟着变。");
        TextView out = text(radioMode == null ? "还没识别：点下面 ① 静听 3 秒。" : "已经认过了，不用再点。", Theme.sub2(), 12);
        identifyOut = out;
        out.setPadding(0, dp(10), 0, 0);
        c.addView(out);

        c.addView(button("① 静听 3 秒（电台关机再开机）", v -> bgLine("读写电台", () -> {
            Port p = cable();
            if (p == null) { out.post(() -> out.setText("现在装的：线没通")); return; }
            out.post(() -> out.setText("正在听……这时候把电台关掉再开机。"));
            say("静听开始：请把电台关机，等 2 秒再开机");
            byte[] got = listen(p, 4000);
            final String verdict;
            if (got.length == 0) {
                verdict = "4 秒里一个字节都没有。\n说明线路上完全安静：插头没插到底、线坏了，或者电台根本没在上电。\n先换插到底 / 换线，再试。";
            } else {
                verdict = "听到 " + got.length + " 字节。\n前几个：" + hexHead(got, 24)
                        + "\n线上是通的，能收到电台说话。下一步看它说的是不是这套协议——去点 ②。";
            }
            say("静听结果：" + got.length + " 字节 " + hexHead(got, 16));
            out.post(() -> out.setText(verdict));
        })));

        c.addView(button("② 识别电台（开机状态也能认）", v -> bgLine("识别电台", () -> identify(out))));

        c.addView(button("③ 等 loader（90 秒窗口 · 先点这里，再去断电按键开机）", v -> bgLine("等 loader", () -> {
            Port p = cable();
            if (p == null) { out.post(() -> out.setText("现在装的：线没通")); return; }
            out.post(() -> out.setText("已经在等了（90 秒）。现在去：\n"
                    + "① 断电断干净（旋钮关不掉就拔电池）\n② 按住 PTT+SK1 不放\n③ 开机，等 1 秒再松手\n"
                    + "绿 LED 亮、屏幕全黑就是进去了，App 会自己接上。"));
            say("开始等 loader，最长 90 秒：断电 → 按住 PTT+SK1 → 开机");
            try {
                new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(90);
                radioMode = "更新模式";
                radioDetail = "loader 已握手（" + Loader.stageText() + "）。\n现在可以去刷写了。";
                say("loader 握手成功");
                out.post(() -> out.setText("接上了：loader 在线，电台已经准备收镜像。\n去刷写页点「一键刷入」。"));
                runOnUiThread(this::refreshStatus);
            } catch (FlashError e) {
                say("没等到 loader：" + e.getMessage());
                final String m = e.getMessage();
                runOnUiThread(() -> out.setText(m));
            }
        })));
        body.addView(c);

        LinearLayout c2 = cardH("进更新模式的正确动作",
                "官方安装手册的顺序（片内 boot ROM，最稳，两片 flash 都能读写）：\n"
                + "① 写频线插进电台，要插到底\n"
                + "② 电台关到底 —— 旋钮关不掉就拔电池再装（跑着固件时旋钮常常没反应）\n"
                + "③ 先点上面的按钮让 App 开始听（屏幕出现“正等片内 ROM 打招呼”）\n"
                + "④ 再开旋钮，一个键都别按\n"
                + "⑤ 屏幕黑、绿灯不亮 —— 这才对，ROM 已经接管，进度条会自己走\n\n"
                + "厂商更新模式（0x52）是另一条：断电 → 按住 PTT+SK1 → 开机，绿 LED 亮、屏幕全黑。\n"
                + "这条路只写不读。而且 loader 每次上电只答一次 0x52：那一次被谁问走，后面再问就没声了。\n"
                + "所以顺序是「先在 App 里点开始等，再去断电按键」—— App 会一直问；万一那一次已经被前面的点按用掉，"
                + "App 会按阶段往下探（0x52 → 参数 → 型号 → 收镜像前两步），能接着走就接着走，不用你反复断电。\n"
                + "电台真断过电、App 还记着旧进度时，也会自己重接一次，不会硬发。\n\n"
                + "为什么它不读电台：更新模式只写不读。要读固件、信道、校准，得让电台正常开机跑支持调试链路的固件。");
        body.addView(c2);

        LinearLayout c2b = cardH("两边都没反应怎么办",
                "先确认电是断干净的：跑着固件时旋钮经常关不掉，屏幕看着灭了其实没断电，只能拔电池。\n"
                + "· 片内 ROM 只有开机后那 48 毫秒的窗口，CH340 这类线常常赶不上 —— App 会一直重复应答来抢这个窗口，"
                + "还是不行就换 FTDI / CP210x / PL2303 的线，别过 USB 集线器\n"
                + "· SK1 是 PTT 下面那个侧键，不是上面那个；要「先按住、再开机」\n"
                + "· 电池电量太低时 loader 也可能不启动，换个满电电池试");
        body.addView(c2b);

    }

    /**
     * 三条路依次问，谁先答就是谁：
     *  1) loader（0x52/06）：只在更新模式有
     *  2) 调试链路（A5 5A）：RadioFoundry / OpenDMR 系，开机就能在线升级
     *  3) CPS（52 区 地址 长度）：原厂 / 中文优化系，开机也能读信道
     */
    void identify(TextView out) {
        Port p = cable();
        if (p == null) { if (out != null) out.post(() -> out.setText("现在装的：线没通")); return; }
        WaveX.Info wx = WaveX.probeQuick(p);
        if (wx != null) {
            radioMode = "运行固件 · WaveX " + wx.version;
            fwNow = "WaveX " + wx.version + (wx.name == null || wx.name.trim().isEmpty() ? "" : "（" + wx.name.trim() + "）");
            radioDetail = "WaveX " + wx.version + "（" + wx.name + "）\n"
                    + "设置块 " + wx.settingsSize + " 字节，layout " + wx.layout + "，flashId 0x"
                    + Integer.toHexString(wx.flashId) + "\n分区 " + wx.zones + " 个，DMR ID " + wx.ids
                    + "，卫星 " + wx.sats + " 颗"
                    + (wx.channels ? "，支持逐区读写" : "，这版不支持信道区")
                    + "\n\n这类固件开机就能读信道（「信道」页）和写卫星（「卫星」页）。\n"
                    + "它走的是 WaveX 自己的 ABCD 帧，不是原厂 CPS 那套。\n"
                    + "如果它经常不答话：Settings > Scan & more > Cable 必须设成 PC link。";
            say("WaveX 认亲成功：" + wx.name);
            runOnUiThread(this::showFwNow);
            return;
        }

        if (out != null) out.post(() -> out.setText("现在装的：正在读……"));

        try {
            String probe = new Loader(p, Loader.DM32, quiet()).probe();
            radioMode = "更新模式";
            fwNow = "更新模式（引导程序在线，这时读不到固件版本）";
            radioDetail = "loader 在线：" + probe + "\n\n可以刷写。";
            say("loader 识别成功：" + probe);
            runOnUiThread(this::showFwNow);
            return;
        } catch (FlashError e) {
            say("loader 没应答：" + e.getMessage());
        }

        if (out != null) out.post(() -> out.setText("现在装的：正在读……"));
        try {
            DebugLink dl = new DebugLink(p, 1500);
            String kv = dl.version();
            String uid = null;
            try { uid = dl.chipUid(); } catch (FlashError ignored) { }
            String kvT = kv.trim();
            String kvL = kvT.toLowerCase();
            boolean rf = kvL.contains("radiofoundry") || kvL.contains("rfoundry") || kvL.contains("dm-32")
                    || kvL.contains("dm32");
            radioMode = rf ? "运行固件 · RadioFoundry" : "运行固件 · 支持在线升级";
            fwNow = (rf ? "RadioFoundry 系" : "支持在线升级的固件")
                    + (kvT.isEmpty() ? "（这版不报版本号）" : " · " + oneLine(kvT, 44));
            String baseNote = "";
            if (rf) {
                chKind = 3; ofKind = OpenFw.KIND_RF;
                try {
                    StringBuilder log = new StringBuilder();
                    int base = RadioFoundry.detectBase(p, log);
                    baseNote = "\n码表基址探测：0x" + Integer.toHexString(base)
                            + (log.length() > 0 ? "\n" + log.toString().trim() : "");
                    ofBase = base;
                } catch (FlashError ignored) { ofBase = RadioFoundry.DEFAULT_BASE; }
                saveKind();
            }
            dbgOk = true;
            if (flashNoRead) {          // 上次被误判成「通道关着」的，这次通了就自动解开
                flashNoRead = false;
                getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("flashNoRead", false).apply();
                say("调试链路这次通了：清掉上次记的「读不动」");
            }
            radioDetail = (kvT.isEmpty() ? "调试链路应答，但没给版本信息" : kvT)
                    + "\n\n这类固件（RadioFoundry / OpenDMR）开机就能直接升级，不必进更新模式。"
                    + (rf ? "\n「信道」页会按开放固件码表（信道 1–128 在 0x3790，之后每 bank 128 条）读写。" : "")
                    + baseNote;
            chipUid = uid;
            say("调试链路 OK：" + kvT.replace('\n', ' '));
            runOnUiThread(this::showFwNow);
            return;
        } catch (FlashError e2) {
            dbgOk = false;
            say("调试链路没应答：" + e2.getMessage());
        }

        if (out != null) out.post(() -> out.setText("现在装的：正在读……"));
        try {
            DebugLink dl = new DebugLink(p, 2000);
            byte[] info = dl.cpsRead(9, 0, 64, 3);
            for (int i = 0; i < 2 && isBlank(info); i++) {
                // 刚上电、刚重启的电台，头一次读区 9 常拿回一段空的：等一下再读，
                // 别拿空数据去判族（判成原厂就会按原厂那套地址去读信道，机器其实是 OpenDMR）。
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                info = dl.cpsRead(9, 0, 64, 3);
            }
            if (info == null) {
                radioMode = null;
                radioDetail = null;
                final String m = "三条都不通。\n\nloader 回了拒绝（2D）、调试链路没回应、CPS 也拒绝了读。\n"
                        + "最可能是电台不在更新模式，且这版固件没开 CPS 读。进更新模式再试。";
                runOnUiThread(() -> { refreshStatus(); if (out != null) out.setText(m); });
                say("CPS 也拒绝");
                return;
            }
            String rf = RadioFoundry.probe(p);
            if (rf != null) {
                chKind = 3;
                say("调试链路在答，是 RadioFoundry 系" + (rf.isEmpty() ? "" : "：" + rf.replace('\n', ' ')));
                StringBuilder log = new StringBuilder();
                int base = RadioFoundry.detectBase(p, log);
                if (log.length() > 0) say(log.toString().trim());
                say("码表基址 0x" + Integer.toHexString(base) + "（DM-32UV 应该是 0x700000）");
                ofKind = OpenFw.KIND_RF;
                ofBase = base;
                java.util.List<OpenFw.Ch> list = OpenFw.list(p, ofKind, ofBase,
                        (d, tot) -> {
                            busyStep("正在读取信道 " + d + "/" + tot + " 条");
                            if (d % 8 == 0 || d == tot) say("  信道 " + d + "/" + tot);
                        });
                fwNow = "RadioFoundry 系" + (rf == null || rf.trim().isEmpty() ? "" : " · " + oneLine(rf, 40));
                ofList = list;
                chDelList.clear();
                say("读出 " + list.size() + " 条信道");
                runOnUiThread(this::showFwNow);
                renderChannels();
                return;
            }
            String od = OpenDmr.probe(p);
            if (od == null) {
                // 刚上电/刚重启的电台，第一次读区 9 常拿回一段空的：再确认一次，别急着判成原厂。
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                od = OpenDmr.probe(p);
            }
            if (od != null) {
                adoptOpenDmr(p, od);
                return;
            }
            radioMode = "运行固件 · CPS 在线";
            if (isBlank(info)) {
                radioMode = null;
                fwNow = null;
                final String mb = "CPS 通了，但区 9 读回来是空的（" + info.length + " 字节全 0 或全 FF）。\n\n"
                        + "多半是电台刚重启、还没准备好：等两秒再点一次「识别」。\n"
                        + "这一次故意不判族——万一这台其实是 OpenDMR / RadioFoundry，"
                        + "按原厂那套地址去读写会动错地方，宁可让你多点一次。";
                runOnUiThread(() -> { refreshStatus(); if (out != null) out.setText(mb); });
                say("区 9 读回来是空的，这次不判族（再点一次识别）");
                return;
            }
            fwNow = "原厂 / 中文优化系（这款固件不报版本号）";
            radioDetail = "串口协议可达，区 9 读到 " + info.length + " 字节：\n" + Loader.hex(info)
                    + "\n\n这是原厂/中文优化系固件。它能在线读信道（去「备份」页），"
                    + "但要刷固件仍需进更新模式——它没有在线升级那条路。";
            say("CPS OK：" + Loader.hex(info));
            runOnUiThread(this::showFwNow);
        } catch (FlashError e3) {
            radioMode = null;
            fwNow = null;
            final String m = "三条都不通。\n\nloader 拒绝、调试链路无回应、CPS 无回应：" + e3.getMessage()
                    + "\n先跑 ① 静听，确认线上有没有数据。";
            runOnUiThread(() -> { refreshStatus(); if (out != null) out.setText(m); });
            say("CPS 也没应答：" + e3.getMessage());
        }
    }

    /** 读回来一段空的（全 0 或全 FF）就不算数：刚上电的电台常这样。 */
    static boolean isBlank(byte[] b) {
        if (b == null || b.length == 0) return true;
        boolean all0 = true, allF = true;
        for (byte x : b) {
            if (x != 0) all0 = false;
            if ((x & 0xFF) != 0xFF) allF = false;
            if (!all0 && !allF) return false;
        }
        return true;
    }

    /** 认定这是 OpenDMR 系，把首页/状态栏那几行一起写好（识别中途和重试命中都走这里）。 */
    void adoptOpenDmr(Port p, String od) {
        String ver = after(od, "版本：");
        String build = after(od, "构建：");
        String prod = openProduct(p);
        if ("RadioFoundry".equals(prod) || "Mayhem".equals(prod) || "RF-fork".equals(prod)) {
            // 区 9 那套都长一样，真身靠调试链路的 version 分：RadioFoundry 树的 fork（DM32Mayhem 等）也是
            // 码表在 0x700000、FM/DMR 那套，只是各自多了自己的界面/应用
            boolean mayhem = "Mayhem".equals(prod)
                    || ("RF-fork".equals(prod) && "mayhem".equals(lastFlashedKey));
            radioMode = mayhem ? "运行固件 · RadioFoundry · DM32Mayhem" : "运行固件 · RadioFoundry";
            chKind = 3; ofKind = OpenFw.KIND_RF;
            try { ofBase = RadioFoundry.detectBase(p, new StringBuilder()); }
            catch (Throwable ignored) { ofBase = RadioFoundry.DEFAULT_BASE; }
            fwNow = (mayhem ? "DM32Mayhem" : "RadioFoundry 系") + (ver.isEmpty() ? "" : " " + ver)
                    + (build.isEmpty() ? "" : "（" + build + "）");
            String why = "Mayhem".equals(prod) ? "调试链路里带 mayhem 字样，所以这是 DM32Mayhem"
                    : mayhem ? "调试链路没有 repo= 字段，认不出具体哪家 fork；按上次从 App 刷进去的镜像认作 DM32Mayhem"
                    + "（刷过别家固件就点「重识别」，或按下面那行自己看）"
                    : "RadioFoundry".equals(prod) ? "调试链路报的是 repo=RadioFoundry，所以这是 RadioFoundry 系"
                    : "调试链路用的是 RadioFoundry 那套 version 字段（board=/preset=/features=），但没有 repo=："
                    + "这是 RadioFoundry 树上的第三方 fork（DM32Mayhem、HK6B、dm32-zh 都是这样）";
            radioDetail = odShown(od) + "\n\n" + why + "（不是 OpenDMR，不能按基址 0 读）。\n"
                    + "码表在数据 flash 的 0x" + Integer.toHexString(ofBase) + "，开机不用按键就能读写、也能在线升级。"
                    + (mayhem ? "\nDM32Mayhem 这一份没有 AMBE 语音编解码：FM 和分组照常，DMR 语音不出声是固件本身就没带。" : "");
            say("开放固件基座，" + (mayhem ? "DM32Mayhem" : "RadioFoundry 系") + "：码表基址 0x" + Integer.toHexString(ofBase));
        } else {
            radioMode = "运行固件 · OpenDMR 系";
            chKind = 1; ofKind = OpenFw.KIND_OPENDMR;
            try { ofBase = probeOfBase(p); } catch (Throwable ignored) { }
            fwNow = "OpenDMR 系" + (ver.isEmpty() ? "" : " " + ver)
                    + (build.isEmpty() ? "" : "（" + build + "）");
            radioDetail = od + "\n\n这条固件开机就能读码表、也能在线升级（CPS 与调试链路都在）。"
                    + "信道去「信道」页编辑，模式/色码/时隙都能改。";
            say("CPS OK，且是 OpenDMR 系：" + od.replace('\n', ' '));
        }
        saveKind(); refreshStatus();
        runOnUiThread(this::showFwNow);
    }

    // ------------------------------------------------ 自动识别（备份 / 信道 / 卫星 共用同一套）

    /** 自动识别结果的一句话；三页顶上那张「当前固件」卡显示的就是它。 */
    String famAuto = "";
    /** 正在探：挡住重入（一页只探一条）。 */
    boolean famProbing;
    long famLastAt;                 // 上一次自动探族的时刻：页面重画很勤，别每帧都去问一次电台
    /** 这次会话已经自动试过一轮：失败就不再自己重试，免得原地打转；手动点「重新识别」会清掉。 */
    boolean famTried;

    /** 当前固件族，给人看的一句话。 */
    String famOf() {
        String m = radioMode == null ? "" : radioMode;
        if (m.isEmpty()) return "还没识别";
        if (m.contains("更新模式")) return "更新模式（loader 在线）";
        if (m.contains("WaveX")) return "WaveX";
        if (m.contains("OpenDMR")) return "OpenDMR 系";
        if (m.contains("Mayhem")) return "DM32Mayhem";
        if (m.contains("RadioFoundry")) return "RadioFoundry 系";
        if (m.contains("CPS")) return "原厂 / 中文优化";
        return m;
    }

    /**
     * 开放固件这一支里到底是哪一套：OpenDMR 和 RadioFoundry 的区 9 长得一模一样（结构版本 3），
     * 只能问调试链路的 version：repo=RadioFoundry/RadioFoundry 才是真身。
     * 判不出来返回空串，调用方就按通用的「OpenDMR 系」显示。
     */
    /**
     * 区 9 那段说明文字是 OpenDmr.probe() 拼的，开头永远写「OpenDMR 系固件」。
     * 真身是 RadioFoundry 时照原样显示会自相矛盾，显示前把这一句换掉。
     */
    String odShown(String od) {
        if (od == null) return "";
        if (famKind() != 3) return od;
        return od.replace("OpenDMR 系固件", "RadioFoundry 固件")
                .replace("OpenDMR 系", "RadioFoundry 系");
    }

    String openProduct(Port p) {
        if (p == null) return "";
        String kv;
        try { kv = new DebugLink(p, 1200).version(); } catch (Throwable t) { return ""; }
        if (kv == null) return "";
        String l = kv.toLowerCase(java.util.Locale.US);
        if (l.contains("mayhem")) return "Mayhem";
        if (l.contains("radiofoundry") || l.contains("rfoundry")) return "RadioFoundry";
        if (l.contains("opendmr")) return "OpenDMR";
        // 第三方 fork（DM32Mayhem、HK6B、dm32-zh、NXDN…）都在 RadioFoundry 树上，version 里有 board=/preset= 这套字段，
        // 但 repo= 那行不一定带：认不出具体哪家也算 RadioFoundry 系，绝不能当 OpenDMR 按基址 0 去读。
        if (l.contains("board=") && (l.contains("preset=") || l.contains("features="))) return "RF-fork";
        return "";
    }

    /** 族编号：0 原厂 / 1 OpenDMR / 2 WaveX / 3 RadioFoundry（含 DM32Mayhem 等 fork）；-1 = 还没认出来（含更新模式）。 */
    int famKind() {
        String m = radioMode == null ? "" : radioMode;
        if (m.isEmpty() || m.contains("更新模式")) return -1;
        if (m.contains("WaveX")) return 2;
        if (m.contains("OpenDMR")) return 1;
        if (m.contains("RadioFoundry")) return 3;
        if (m.contains("Mayhem")) return 3;
        if (m.contains("CPS")) return 0;
        return -1;
    }

    /** 这台是不是 DM32Mayhem：码表、卫星、刷写全走 RadioFoundry 那套，只是界面和功能不一样。 */
    boolean isMayhem() {
        return radioMode != null && radioMode.contains("Mayhem");
    }

    /**
     * 同步探一圈固件：WaveX → OpenDMR → RadioFoundry → 原厂（区 9）。
     * 只问「你是哪一族」，不读整张码表，几秒就回。认出族就把 chKind / ofKind / ofBase 一起定好。
     * 认不出来就一条都不定 —— 宁可不读写，也不拿错的地址去动区块。
     */
    boolean probeFamily(Port p) {
        try {
            // 前面几条链路（loader、0x2、识别）失败时会往串口里丢脏字节，
            // 直接探会把「认不出」当成「不是这一族」，先清干净再问。
            try { new DebugLink(p, 1200).drain(); } catch (Throwable ignored) { }
            WaveX.Info wx = WaveX.probeQuick(p);
            if (wx == null && chKind == 2) {
                for (int i = 0; i < 2 && wx == null; i++) {
                    try { new DebugLink(p, 1200).drain(); } catch (Throwable ignored) { }
                    Loader.sleep(400);
                    wx = WaveX.probeQuick(p);
                }
            }
            if (wx != null) {
                radioMode = "运行固件 · WaveX " + wx.version;
                chKind = 2; ofBase = 0;
                saveKind(); refreshStatus();
                famAuto = "WaveX " + wx.version + (wx.name == null ? "" : "（" + wx.name + "）");
                return true;
            }
            String od = OpenDmr.probe(p);
            if (od == null) {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                od = OpenDmr.probe(p);
            }
            if (od != null) {
                adoptOpenDmr(p, od);
                famAuto = famOf() + (after(od, "版本：").isEmpty() ? "" : " " + after(od, "版本："));
                return true;
            }
            String rf = RadioFoundry.probe(p);
            if (rf != null) {
                radioMode = "运行固件 · RadioFoundry";
                chKind = 3; ofKind = OpenFw.KIND_RF;
                try { ofBase = RadioFoundry.detectBase(p, new StringBuilder()); } catch (FlashError ignored) { }
                saveKind(); refreshStatus();
                famAuto = "RadioFoundry 系" + (rf.trim().isEmpty() ? "" : " " + oneLine(rf, 36));
                return true;
            }
            byte[] info = new DebugLink(p, 2000).cpsRead(9, 0, 64, 2);
            for (int i = 0; i < 2 && isBlank(info); i++) {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                info = new DebugLink(p, 2000).cpsRead(9, 0, 64, 2);
            }
            if (info != null && !isBlank(info)) {
                radioMode = "运行固件 · CPS 在线";
                chKind = 0; ofBase = 0;
                saveKind(); refreshStatus();
                famAuto = "原厂 / 中文优化（区 9 有数据，但没有开放固件签名）";
                return true;
            }
            famAuto = isBlank(info) ? "区 9 读回来是空的（电台可能刚上电），这次不判族，过两秒再点一次"
                    : "三条都不通：loader 拒绝、调试链路无回应、CPS 也没给数据";
            return false;
        } catch (FlashError e) {
            famAuto = "识别没成：" + e.getMessage();
            return false;
        }
    }

    /** 页面上那个「当前固件」卡车开过没有；没插线就只提示，不去连。 */
    void ensureFamily(final int pageTab, final Runnable after) {
        if (famKind() >= 0) { if (after != null) after.run(); return; }
        if (famProbing) {
            // 首页那一次自动识别正在跑（同一根串口不能两条线程同时问）：等它出结果再决定要不要重画。
            View anchor = body != null ? body : status;
            if (anchor != null) anchor.postDelayed(() -> {
                if (famKind() >= 0 && after != null) after.run();
            }, 1200);
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (nowMs - famLastAt < 6000) return;   // 刚探过：6 秒内不再问，页面重画多少次都不碰线
        famLastAt = nowMs;
        famProbing = true;
        famAuto = "正在自动识别固件……";
        bgLine("自动识别", () -> {
            try {
                boolean cableIn = false;
                try { cableIn = !UsbSerialProber.getDefaultProber().findAllDrivers(usb).isEmpty(); } catch (Throwable ignored) { }
                if (port == null && !cableIn) {
                    famAuto = "写频线没插：插上（听到第二声「咔」）这一页会自动认固件。";
                } else {
                    Port p = port != null ? port : cable();
                    if (p == null) {
                        famAuto = "串口没开起来：把线拔了重插一次。";
                    } else {
                        String pg = pageTab == 2 ? "信道" : pageTab == 3 ? "卫星" : "备份";
                        say("自动识别（" + pg + "页）：问一遍固件……");
                        if (!probeFamily(p)) say("自动识别：" + famAuto);
                    }
                }
            } catch (Throwable t) {
                famAuto = "自动识别出错：" + t;
            } finally {
                famProbing = false;
                if (after != null) runOnUiThread(after);
            }
        });
    }

    /** 进这两页时先看一眼：还没认出族就自动探一次（每页每轮只探一次）。 */
    void autoFamForPage(int i) {
        if (famKind() >= 0 || famTried) return;
        famTried = true;
        ensureFamily(i, () -> { if (tab == i && famKind() >= 0) showTab(i); });
    }

    /** 这一族在这一页能干什么、哪些区块绝对不碰。 */
    String famScope(String page) {
        int k = famKind();
        String mh = isMayhem() ? "DM32Mayhem 是 RadioFoundry 树上的 fork：码表、卫星地址一模一样，只是界面换成 App 网格"
                + "（SAME / OOK / MDC-1200 / P25 CC / APRS / RTTY），这份镜像没带 DMR 语音编解码。\n" : "";
        if ("备份".equals(page)) {
            if (k == 1) return "这一族：码表 32 KB 走区 1 / 区 2，程序区 1 MB 走 A5 5A，整片按芯片容量读。"
                    + "备份只读不写；写回只碰你选的那几段码表，引导和别的块不碰。";
            if (k == 3) return mh + "这一族：码表在数据 flash 基址 0x" + Integer.toHexString(ofBase) + "（自动探测），程序区 / 整片走 A5 5A。"
                    + "备份只读不写。";
            if (k == 2) return "这一族：信道区是 WaveX 自己的 48 扇区（WXC1），设置块单独读；"
                    + "整片和程序区没有它自己的快通道，只能试 CPS 慢通道，读不动就不硬来。";
            if (k == 0) return "这一族没有 A5 5A 调试通道：码表 32 KB 肯定读得到；"
                    + "程序区 / 整片只能试 CPS 慢通道，有的版本会直接拒，拒了就是拒了，不会写任何东西。";
            return "还没认出族：认出来才决定读哪块。现在只会「插线 → 识别」，不读写。";
        }
        if ("电台".equals(page)) {
            if (k == 1) return "信道按 OpenGD77 码表（0x3790 起，之后每 128 条一个 bank）；"
                    + "卫星在数据区 0x20000 的块链（type=3、长 2520、最多 25 颗）。改一条信道只重写它那一页 4 KB。";
            if (k == 3) return mh + "码表基址 0x" + Integer.toHexString(ofBase) + "（自动探测），字段布局同 OpenGD77；"
                    + "卫星块在同一基址 +0x20000 的块链里。";
            if (k == 2) return "信道走 WaveX 自己的 WXC1（48 扇区），卫星用 WXTL（176 字节一条，最多 10 颗）。";
            if (k == 0) return "原厂固件：信道只能改名称、收发频率、收发亚音；没有 A5 5A 调试链路，"
                    + "卫星写不进去，只能刷一份带卫星库的镜像。";
            return "还没认出族：认出来才按那一族的地址读；认不出来就不读 —— 按错地址动错区块比读不到更糟。";
        }
        if ("信道".equals(page)) {
            if (k == 1) return "按 OpenGD77 码表：信道 1–128 在 0x3790，之后每 128 条一个 bank；"
                    + "联系人 +0x87620、接收组 +0x8D6A0、DTMF +0x2F88、区域 +0x8010。改一条只重写它所在的 4 KB 页。";
            if (k == 3) return mh + "码表基址 0x" + Integer.toHexString(ofBase) + "（自动探测），字段布局同 OpenGD77；"
                    + "改一条只重写它所在的 4 KB 页。";
            if (k == 2) return "走 WaveX 自己的 WXC1 信道区（48 扇区），字段按 WaveX 的表，不是 OpenGD77 那套。";
            if (k == 0) return "原厂码表只能改名称、收发频率、收发亚音；联系人 / 接收组 / DTMF / 区域这些表在原厂固件里不存在，这一页不显示。";
            return "还没认出族：认出来才按那一族的地址读。认不出来就不读 —— 按错地址动错区块比读不到更糟。";
        }
        if (k == 1) return "卫星走数据区 0x20000 的块链（type=3、长 2520、最多 25 颗），"
                + "只写有变化的那几个 4 KB 扇区，写前自动把旧块存一份到 下载/DM32。";
        if (k == 2) return "WaveX 用 WXTL 扇区（176 字节一条，最多 10 颗）：写用 'U'，恢复自带表用 'V'。";
        if (k == 3) return mh + "卫星块在码表基址 +0x20000 的自定义数据块链里（和 OpenDMR 同一套）："
                + "只写有变化的那几个 4 KB 扇区，写前把旧块存到 下载/DM32，写完回读核对。";
        if (k == 0) return "这一族没有卫星写入通道（没有 A5 5A / 0x26），卫星只能靠刷带卫星库的镜像；"
                + "这一页的写入按钮会留灰，点了也不会发命令。";
        return "还没认出族：认出来才知道卫星块在哪、能不能写。";
    }

    /** 三页顶上那张「当前固件 · 自动识别」卡：族名 + 这一族在本页的读写范围 + 重新识别。 */
    void familyCard(String page) {
        int k = famKind();
        LinearLayout c = cardH("当前固件 · " + famOf(), famScope(page));
        String note;
        int color;
        if (k >= 0) {
            note = "已认出来，这一页按它的地址和块结构走";
            color = Theme.ok();
        } else if (famProbing) {
            note = "正在自动识别……（几秒）";
            color = Theme.sub2();
        } else {
            note = famAuto.isEmpty() ? "还没识别" : famAuto;
            color = Theme.warn();
        }
        // 一行到底：状态点 + 一句话 + 右边小字「重识别」。不再占一整块按钮的位置。
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(2));
        row.addView(text(note, color, 12), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView again = text("重识别 \u203A", Theme.acc(), 13);
        again.setPadding(dp(10), dp(6), dp(2), dp(6));
        row.addView(again);
        row.setOnClickListener(v -> {
            // 认过的也要清：换过固件以后 radioMode 是过期的，不清就永远不会重新探。
            radioMode = null;
            radioDetail = null;
            fwNow = null;
            famAuto = "";
            famProbing = false;
            famTried = false;
            refreshStatus();
            showTab(tab);
        });
        c.addView(row);
        body.addView(c);
    }

    /** 认完/读完以后，把「现在装的：…」写回首页那一行（首页开着才看得到）。 */
    void showFwNow() {
        final String f = nowFwText();
        runOnUiThread(() -> {
            if (fwNowView != null) fwNowView.setText("现在装的：" + fwShort());
            refreshStatus();
            if (tab == 0) showTab(0);
        });
    }

    Loader.Listener quiet() {
        return new Loader.Listener() {
            public void log(String s) { say(s); }
            public void progress(int d, int t) { }
            public boolean cancelled() { return cancel; }
        };
    }

    // ---------------------------------------------------------------- 刷写

    /** 固件列表的一行：名字大一号、说明单独一行，别再挤在一个按钮里。 */
    LinearLayout fwRow(Firmware.Entry e, boolean on) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(round(on ? Theme.rowOnB() : Theme.row(), 12));
        row.setPadding(dp(13), dp(9), dp(13), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);

        TextView name = text((on ? "● " : "○ ") + e.name, on ? Theme.onColor(Theme.rowOnB()) : Theme.txt(), 16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(name);

        TextView note = text(e.note, Theme.sub(), 13);
        note.setPadding(dp(20), dp(5), 0, 0);
        row.addView(note);

        row.setOnClickListener(v -> {
            Firmware.Ident id = Firmware.identOfCatalog(e.id);
            String fam = id == null ? null : id.label + " —— " + id.note;
            pickConfirm(e.name, null, fam, id == null ? null : switchHint(id), () -> {
                selFw = e.id;
                picked = null;
                pickedName = null;
                fwChosenByUser = true;
                autoSwitchTried = true;
                showTab(1);
            });
        });
        return row;
    }

    void tabFlash() {
        Firmware.Entry cur = picked != null ? null : Firmware.byId(selFw);
        String target = picked != null ? pickedName : (cur == null ? null : cur.name);
        boolean um = radioMode != null && radioMode.contains("更新模式");

        // ---------- ① 固件选择：一行状态 + 一个入口 ----------
        LinearLayout c = cardH("① 固件选择",
                "点「挑一份固件」弹出来四类入口，点哪个就只列哪一类，不用在一条长里翻：\n"
                + "· 官方原厂：App 自带的那一份（宝锋原厂），不联网也能刷，刷回去就是出厂状态；\n"
                + "· 开源固件：HK6B、RadioFoundry、DM32 中文优化版、NXDN-P25、WaveX 五家，全部在 App 里直接下、直接刷（不用开网页），中文界面固件也在这类里；\n"
                + "· 每次打开这一页都会联网取一次最新版本号；镜像不预下，点哪一行才下哪个，旧版要点「挑旧版本」再选；\n"
                + "· 自定义 / 直链：别人给的、自己编的 .bin，从手机里挑一个，或者粘一个 http/https 直链；\n"
                + "· 本机已有：手机上已经下好的固件，直接点一行。\n"
                + "不管从哪进，选完都会再问你一次「就选这个？」，点了才回刷写页。\n"
                + "选中的那一行后面会标出这份镜像属于哪一族（认不出族就是签名串没找到，可能是自编译或改过的）。");
        Firmware.Ident idSel = picked != null ? Firmware.identify(picked) : Firmware.identOfCatalog(selFw);
        TextView cur1 = text(target == null ? "还没选固件"
                        : shortName(target, 24) + (idSel == null ? "" : " · " + idSel.label),
                target == null ? Theme.warn() : Theme.ok(), 15);
        cur1.setTypeface(Typeface.DEFAULT_BOLD);
        cur1.setPadding(0, dp(6), 0, 0);
        c.addView(cur1);

        c.addView(button("挑一份固件  \u203A", v -> pickFirmwareSheet()));

        // 清单状态只留一行小字，点一下重取；不占卡面
        TextView ost = text(rmanLoading ? "清单：正在取最新版本…"
                        : rmanNote.isEmpty() ? "清单：还没取" : "清单：" + rmanNote,
                rmanLoading ? Theme.warn() : Theme.sub2(), 11);
        ost.setPadding(dp(4), dp(6), 0, 0);
        ost.setOnClickListener(v -> {
            rmanAt = 0;
            onlineRefresh();
            body.postDelayed(this::refreshFlash, 2500);
        });
        c.addView(ost);
        body.addView(c);

        // ---------- ② 固件刷入 ----------
        LinearLayout one = cardH("② 固件刷入",
                "点「一键刷入」→ 确认底稿 → 确认走向，然后进度条自己走，不用再去别的页面点第二遍。\n"
                + "能在线升级的直接写；不能的，App 会按官方顺序等：电台关到底 → 开旋钮，一个键都别按（片内 ROM 自己会打招呼），一接上就开写。\n"
                + "全程别拔线、别断电。", true);
        if (target == null) {
            TextView tl = text("还没选固件：先点上面四个里的一个", Theme.warn(), 15);
            tl.setTypeface(Typeface.DEFAULT_BOLD);
            tl.setPadding(0, dp(6), 0, dp(2));
            one.addView(tl);
        }
        if (target != null) {
            String route;
            if (um) route = "已在更新模式 · 整片写入 · 约 1 分钟";
            else if (radioMode == null) route = "还没认电台 · 点了自动判断走哪条";
            else if (cur != null && cur.asset != null) route = "内置原厂 · 点了自动等你进更新模式";
            else if (picked != null && !hasLoader(picked)) route = "这份没带在线升级 · 点了自动等你进更新模式";
            else route = "走在线升级 · 不用关机";
            one.addView(text(route, Theme.sub(), 13));
        }

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        lp.topMargin = dp(8);
        bar.setLayoutParams(lp);
        one.addView(bar);
        hint = text("", Theme.ok(), 14);
        hint.setPadding(0, dp(6), 0, 0);
        one.addView(hint);

        // 现在这份选中的（或什么都没选时）要是刷不了在线，本机又有一份带 loader 的，就给条换路的入口。
        // 条件挂「选中的是内置原厂」太死：默认不再预选以后它会消失，正好是新手最需要它的时候。
        final File mk = picked == null && !um && radioMode != null ? bestMarkedLocal() : null;
        if (mk != null) {
            one.addView(bigButton("改用 " + shortName(mk.getName(), 26), C_GREY, v -> bg(() -> {
                try {
                    byte[] d = readAll(mk);
                    picked = d;
                    pickedName = mk.getName();
                    selFw = null;
                    fwChosenByUser = true;
                    say("已选中本地镜像：" + mk.getName() + " " + d.length + " 字节");
                    runOnUiThread(() -> showTab(1));
                } catch (Exception e) {
                    say("读不了：" + e.getMessage());
                }
            })));
        }
        TextView zhIn = text("要刷中文界面？→ 中文固件入口  \u203A", Theme.acc(), 13);
        zhIn.setPadding(dp(6), dp(6), 0, dp(2));
        zhIn.setOnClickListener(v -> pickZhFirmware());
        one.addView(zhIn);
        one.addView(bigButton(target == null ? "先选固件" : "一键刷入 · " + shortName(target, 18),
                target == null ? C_GREY : C_RED, v -> {
            if (picked == null && Firmware.byId(selFw) == null) {
                say("还没选固件：先点上面四个里的一个");
                showTab(1);
                return;
            }
            askBackupThen(this::confirmOneClick);
        }));
        // 当前固件没有在线通道时，把话说在这一页，别等点了才弹「刷不了」
        if (radioMode != null && !radioMode.contains("OpenDMR") && !radioMode.contains("更新模式")) {
            TextView noOn = text("没有在线升级通道 · 只能进更新模式刷",
                    Theme.warn(), 12);
            noOn.setPadding(dp(4), dp(6), 0, 0);
            one.addView(noOn);
        }
        // 底稿状态就写在这一页：没存的两项标红，点一下直接去备份页，不用自己去找
        boolean bp = progOk(), bf = flashOk();
        String bkLine = "底稿 程序区 " + (bp ? hhmm(bkProgAt) + " ✓" : bkProgAt > 0 ? "文件不在了" : flashNoRead ? "还没存（走慢通道）" : "还没存")
                + " · 整片 " + (bf ? hhmm(bkFlashAt) + " ✓" : bkFlashAt > 0 ? "文件不在了" : flashNoRead ? "还没存（走慢通道）" : "还没存")
                + ((bp && bf) ? "" : "　→ 去备份");
        TextView bkv = text(bkLine, (bp && bf) ? Theme.sub() : Theme.red(), 12);
        bkv.setPadding(dp(4), dp(6), 0, 0);
        bkv.setOnClickListener(x -> showTab(4));
        one.addView(bkv);
        body.addView(one);
        // ---------- 电台里的字与图：跟刷写是同一件事，收在刷写页 ----------
        LinearLayout fontGo = cardH("电台里的字与图",
                "跟刷写配套的两件小事：\n"
                + "· OpenDMR 字库与界面语言：只有 OpenDMR 0.10.1 以后才有那块区（0x280000 语言槽 / 0x2A0000 字库目录 / 0x2A1000 字库本体），"
                + "所以认到 OpenDMR 才显示这一项；进去点 ① 一读就知道装没装；\n"
                + "· 开机画面：RadioFoundry 系（含中文优化版、HK6B、Mayhem）认 0x29 那条调试命令，可以不开机换图。");
        if (famKind() == 1) {
            fontGo.addView(button("OpenDMR 字库与界面语言  \u203A", v -> advSub(1, this::tabFont)));
        } else {
            TextView noFont = text("现在这台是「" + famOf() + "」，没有 OpenDMR 那块语言/字库区：这一项不显示",
                    Theme.sub2(), 12);
            noFont.setPadding(dp(4), dp(6), 0, dp(2));
            fontGo.addView(noFont);
        }
        fontGo.addView(button("开机画面 · 换图 / 恢复默认  \u203A", v -> advSub(1, this::tabArt)));
        body.addView(fontGo);
        // ---------- 备份与还原：同一件事的两端，不再单独占一个页签 ----------
        LinearLayout bkGo = cardH("备份与还原",
                "整机 zip（约 12 分钟）、码表 32 KB（10 秒）、从备份写回，都在这一页。\n"
                + "刷之前会自动检查底稿在不在；没存过的会先把你送到那里。");
        bkGo.addView(button("打开备份与还原  \u203A", v -> showTab(4)));
        body.addView(bkGo);
        // ---------- 救急通道：收成一行，点开才是那几条 ----------
        LinearLayout rescue = cardH("刷不动时",
                "正常流程已经会自己切到更新模式，这里只在刷坏了、或者想单独试通道时才用。\n\n"
                + "· 更新模式：厂商 loader，只能写不能读，写前先擦应用区；\n"
                + "· boot ROM：芯片片内的引导，flash 里刷坏了也能进；门槛是开机那约 48 ms，CH340 常常赶不上。");
        rescue.addView(button("两条通道 · 更新模式 / boot ROM  \u203A", v -> rescueSheet()));
        body.addView(rescue);
    }

    /** 挑固件：四类入口 + 中文界面固件，全部在这一张二级菜单里。 */
    void pickFirmwareSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("官方原厂", "App 自带的那一份（宝锋原厂），不联网也能刷，刷回去就是出厂状态。",
                C_GREY, () -> openPicker("official")));
        items.add(new MenuItem("开源固件", "HK6B、RadioFoundry、DM32 中文优化版、NXDN-P25、WaveX 五家，全部在 App 里直接下、直接刷。\n"
                + "每次进来都会联网取一次最新版本号；镜像不预下，点哪一行才下哪个。",
                C_GREY, () -> openPicker("open")));
        items.add(new MenuItem("自定义 / 直链", "别人给的、自己编的 .bin：从手机里挑一个，或者粘一个 http/https 直链。",
                C_GREY, () -> openPicker("custom")));
        scanLocal();
        items.add(new MenuItem(localFws == null || localFws.isEmpty() ? "本机已有 · 还没有"
                        : "本机已有 · " + localFws.size() + " 份",
                "手机上已经下好的固件，直接点一行；长按一行可以删掉手机上那份文件。",
                C_GREY, () -> openPicker("local")));
        items.add(new MenuItem("中文界面固件", "要中文菜单 / 中文显示就点这里：直接给中文优化版那几条，不用自己去开源那一长串里找。",
                C_GREY, this::pickZhFirmware));
        Firmware.Entry c0 = picked == null ? Firmware.byId(selFw) : null;
        String nowSel = picked != null ? shortName(pickedName, 20)
                : (c0 == null ? "还没选" : c0.name);
        menuSheet("挑一份固件", "现在选的是：" + nowSel + "。\n四类入口 + 中文界面，点哪类就只列哪类；选完再问你一次「就选这个？」，点了才回刷写页。", items);
    }

    /** 救急：手动更新模式、只试握手、boot ROM 两条。 */
    void rescueSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("更新模式（厂商 loader）", "关机 → 按住 PTT+SK1 → 开机，绿 LED 亮、屏幕黑。这条路只能写、不能读，\u0030x52 握手。",
                C_GREY, false, () -> updateModeSheet(), null));
        items.add(new MenuItem("boot ROM（芯片内）", "芯片自带的引导 ROM，跟 flash 里的固件无关。刷坏了、更新模式也进不去时，只剩这条路。",
                C_GREY, false, () -> romSheet(), null));
        menuSheet("救急通道", "两条完全不同的通道，选一条进去看它自己的做法。", items);
    }

    /** 更新模式这一个模式下的东西，别和 boot ROM 混在一张单子。 */
    void updateModeSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("让它自己接上，然后刷", "点完先别急着按键：App 先听片内 ROM（官方顺序，电台关到底 → 开旋钮不按键），"
                + "接不上再等厂商 loader（按住 PTT+SK1 开机）。哪条先答就走哪条。",
                C_RED, false, () -> { showTab(1); doFlash(); }, null));
        items.add(new MenuItem("已经在更新模式，直接刷", "电台此时是绿 LED 全黑屏：跳过等待，立刻整片写入应用区。",
                C_RED, true, () -> askBackupThen(this::startFlash), null));
        items.add(new MenuItem("只试握手，不写一个字节", "验证这条路通不通。电台停在更新程序里时别点 —— 它会重启，可能把半张镜像启动上去。",
                C_GREY, this::doOnlineDryRun));
        menuSheet("更新模式", "厂商 loader：只能写，不能读。按键顺序：关机 → 按住 PTT+SK1 → 开机，绿 LED 亮、屏幕黑。", items);
    }

    /** boot ROM 这一个模式下的东西。 */
    void romSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("试连通（零写入）", "把片内小程序搬进 RAM，一个扇区都不写。电台关机 → 插线 → 开机，不按键，ROM 只等约 48 ms。",
                C_GREY, () -> doRom(false)));
        items.add(new MenuItem("刷入（急救）", "先按 CRC 比一遍，只写不一样的扇区，写完再复查。引导程序和校准区都不动。",
                C_RED, true, () -> askBackupThen(() -> confirmRomFlash()), null));
        menuSheet("boot ROM", "芯片片内引导：flash 里刷坏了也能进来。要配合开机时机，慢半拍就重来。", items);
    }

    /** 刷写页四个入口：进挑选页时只展开对应的那一类。 */
    void openPicker(String mode) {
        picking = true;
        pickerMode = mode;
        rmanAt = 0;                  // 明确进「挑固件」，不算 20 秒内的重复进入
        onlineRefresh();
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        tabFwPicker(mode);
    }

    String pickerMode = "open";

    /** 长名字截一下，别把按钮撑成两行。 */
    static String shortName(String n, int max) {
        if (n == null) return "";
        if (n.length() <= max) return n;
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 ? n.substring(dot) : "";
        String base = dot > 0 ? n.substring(0, dot) : n;
        String keep = base.substring(0, Math.max(4, max - ext.length() - 1));
        // 别把名字截在「.」上，截成 OpenDMR-0.12.…bin 这种看着像坏了
        while (keep.length() > 4 && (keep.endsWith(".") || keep.endsWith("-") || keep.endsWith("_")))
            keep = keep.substring(0, keep.length() - 1);
        return keep + "…" + ext;
    }

    TextView sectionTitle(String t) {
        TextView v = text(t, Theme.sub2(), 12);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(4), dp(18), 0, dp(7));
        return v;
    }

    /** 一行 iOS 列表项：标题 + 右边 chevron，整行可点。 */
    LinearLayout listRow(String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(Theme.row(), 12));
        row.setPadding(dp(14), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = text(title, Theme.txt(), 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView d = text(sub, Theme.sub2(), 12);
            d.setPadding(0, dp(3), 0, 0);
            col.addView(d);
        }
        TextView ch = text("\u203A", Theme.sub3(), 22);
        ch.setPadding(dp(10), 0, 0, 0);
        row.addView(ch);
        if (click != null) row.setOnClickListener(click);
        return row;
    }

    /** 选完固件的「二次提醒」：说清这是哪个、多大、刷完会变成什么，点「就选它」才真正选中。 */
    void pickConfirm(String name, byte[] data, String fam, String howNote, Runnable apply) {
        StringBuilder sb = new StringBuilder();
        sb.append("名字：").append(name).append('\n');
        if (data != null) sb.append("大小：").append(Firmware.pretty(data.length)).append('\n');
        if (fam != null && !fam.isEmpty()) sb.append("这是：").append(fam).append('\n');
        if (howNote != null && !howNote.isEmpty()) sb.append('\n').append(howNote).append('\n');
        sb.append("\n到这里只是「选好」，还没往电台里写。要真写，回下面点「一键刷入」。");
        themed()
                .setTitle("就选这个？")
                .setMessage(sb.toString())
                .setNegativeButton("换一个", null)
                .setPositiveButton("就选它", (d, w) -> apply.run())
                .show();
    }

    /** 存过一份底稿就记一笔（写在 SharedPreferences 里，App 重启、手机重启都还在）。 */
    void markBackup(String what, String name, long size) {
        long now = System.currentTimeMillis();
        if ("prog".equals(what)) { bkProgAt = now; bkProgName = name; bkProgSize = size; }
        else if ("flash".equals(what)) { bkFlashAt = now; bkFlashName = name; bkFlashSize = size; }
        else if ("cp".equals(what)) { bkCpAt = now; }
        else if ("whole".equals(what)) {
            bkFlashAt = now; bkProgAt = now;
            bkFlashName = name; bkFlashSize = size;
            bkProgName = name; bkProgSize = size;
        }
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putLong("bkProgAt", bkProgAt).putLong("bkFlashAt", bkFlashAt).putLong("bkCpAt", bkCpAt)
                .putString("bkProgName", bkProgName).putString("bkFlashName", bkFlashName)
                .putLong("bkProgSize", bkProgSize).putLong("bkFlashSize", bkFlashSize).apply();
    }

    /** 底稿还算不算数：时间戳有、文件也真的在手机里、大小对得上。删了文件就自动作废。 */
    boolean bkFileOk(String name, long size) {
        if (name == null || name.isEmpty() || size <= 0) return false;
        File f = new File(privDir(), name);
        return f.isFile() && f.length() == size;
    }

    boolean progOk() { return bkProgAt > 0 && bkFileOk(bkProgName, bkProgSize); }
    boolean flashOk() { return bkFlashAt > 0 && bkFileOk(bkFlashName, bkFlashSize); }
    /** 记过时间戳、文件却没了：闸门里要说出来，并且不许拿它当底稿。 */
    boolean bkGone() { return (bkProgAt > 0 && !progOk()) || (bkFlashAt > 0 && !flashOk()); }

    /** 底稿的另一份存在 App 自己的目录里（卸载前都在），既是核对依据，也防手滑删掉。 */
    File privDir() {
        File d = new File(getExternalFilesDir(null), "backup");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 任何线程都能调：内部转到 UI 线程再动控件（备份在后台线程跑）。 */
    void ui(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else runOnUiThread(r);
    }

    /** 备份时压在最上面的一层：整屏压暗，只留进度、状态和一个「停止」。 */
    FrameLayout buildLock() {
        lockCancel = false;
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xE6000000);      // 白夜都压暗：一备份，别的什么都点不到
        f.setClickable(true);
        f.setFocusable(true);
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(oval2(Theme.card(), 20));
        p.setPadding(dp(18), dp(16), dp(18), dp(14));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                land() ? dp(460) : ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        lp.leftMargin = dp(18); lp.rightMargin = dp(18);
        f.addView(p, lp);

        lockTag = text("", 0xFFFFFFFF, 12);
        lockTag.setTypeface(Typeface.DEFAULT_BOLD);
        lockTag.setBackground(oval2(0xFFD32F2F, 20));
        lockTag.setPadding(dp(12), dp(5), dp(12), dp(5));
        p.addView(lockTag);

        lockTitle = text("", Theme.txt(), 21);
        lockTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lockTitle.setPadding(0, dp(12), 0, 0);
        p.addView(lockTitle);

        lockBig = text("", Theme.txt(), 40);
        lockBig.setTypeface(Typeface.DEFAULT_BOLD);
        lockBig.setGravity(Gravity.CENTER);
        lockBig.setPadding(0, dp(8), 0, 0);
        p.addView(lockBig);

        lockBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        lockBar.setMax(1000);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12));
        lb.topMargin = dp(10);
        lockBar.setLayoutParams(lb);
        p.addView(lockBar);

        lockPct = text("", Theme.sub(), 13);
        lockPct.setGravity(Gravity.CENTER);
        lockPct.setPadding(0, dp(8), 0, 0);
        p.addView(lockPct);

        lockSync = text("", Theme.ok(), 12);
        lockSync.setGravity(Gravity.CENTER);
        lockSync.setTypeface(Typeface.DEFAULT_BOLD);
        lockSync.setPadding(0, dp(8), 0, 0);
        p.addView(lockSync);

        lockWarn = text("", Theme.warn(), 13);
        lockWarn.setPadding(0, dp(10), 0, 0);
        lockWarn.setLineSpacing(dp(4), 1f);
        p.addView(lockWarn);

        lockAct = new Button(this);
        lockAct.setAllCaps(false);
        lockAct.setTextSize(15);
        lockAct.setTextColor(Theme.sub());
        lockAct.setBackground(round(Theme.row(), 12));
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        la.topMargin = dp(12);
        lockAct.setLayoutParams(la);
        lockAct.setOnClickListener(v -> {
            if (lockActRun != null) lockActRun.run();
        });
        p.addView(lockAct);
        return f;
    }

    /** 圆角矩形（不描边）。 */
    android.graphics.drawable.GradientDrawable oval2(int color, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    /** 开始备份：压暗整屏，红色标签 + 大号进度 + 一句「别动线」。任何线程可调。 */
    void lockOpen(String tag, String title, String warn) {
        needRadioRestart = false;
        radioRebooted = false;
        lockBusy = true;
        lockCancel = false;
        lockDone = 0;
        lockTotal = 0;
        lockStartAt = System.currentTimeMillis();
        lockLastUi = 0;
        if (lock == null) return;
        ui(() -> {
            lockTag.setText(tag);
            lockTag.setBackground(oval2(0xFFD32F2F, 20));
            lockTag.setTextColor(0xFFFFFFFF);
            lockTitle.setText(title);
            lockBig.setText("0%");
            lockBig.setTextColor(Theme.txt());
            lockBar.setVisibility(View.VISIBLE);
            lockBar.setProgress(0);
            lockPct.setText("刚开始，先探一下电台");
            lockSync.setText("● 电台 · 正在读（只读，不会改电台）");
            lockSync.setTextColor(Theme.ok());
            lockWarn.setText(warn);
            lockWarn.setTextColor(Theme.warn());
            lockAct.setText("停止（不存了）");
            lockAct.setTextColor(Theme.sub());
            lockAct.setBackground(round(Theme.row(), 12));
            lockActRun = () -> {
                lockCancel = true;
                lockPct.setText("正在停……别再点");
                say("用户点了停止：置位 lockCancel");
            };
            lock.setVisibility(View.VISIBLE);
            lock.postDelayed(() -> {           // 三秒半还没进度：多半电台没回话，直接说出来
                if (!lockBusy || lockCancel || lockDone > 0) return;
                lockSync.setText("● 电台 · 还没回话（正常开机了吗？）");
                lockSync.setTextColor(Theme.warn());
            }, 3500);
        });
    }

    /** 进度：done / total 字节。后台线程调，内部自己转 UI 线程。 */
    void lockAt(long done, long total) {
        lockDone = done;
        lockTotal = total;
        if (lock == null) return;
        // 串口一帧只有几百字节，一秒能来七八次。每帧都往主线程塞一次刷新，主线程会被喂死，
        // 表现就是「备份跑起来以后「停止」怎么点都没反应」。这里限到 4 次/秒，点停止立刻能进。
        long now = System.currentTimeMillis();
        if (done < total && now - lockLastUi < 250) return;
        lockLastUi = now;
        if (lockCancel) return;             // 已经点了停止：别再刷进度去盖掉「正在停……」
        final int pct = (int) Math.min(1000, done * 1000 / Math.max(1, total));
        final long sec = etaSec(done, total);
        final String txt = Firmware.pretty((int) done) + " / " + Firmware.pretty((int) total)
                + (sec > 0 ? " · 还要约 " + (sec >= 60 ? (sec / 60) + " 分 " + (sec % 60) + " 秒" : sec + " 秒")
                           : " · 正在估时间");
        ui(() -> {
            if (lock == null || lock.getVisibility() != View.VISIBLE) return;
            lockBar.setProgress(pct);
            lockBig.setText((pct / 10) + "%");
            lockPct.setText(txt);
            if (done > 0 && !"● 电台 · 正在读（只读，不会改电台）".contentEquals(lockSync.getText())) {
                lockSync.setText("● 电台 · 正在读（只读，不会改电台）");
                lockSync.setTextColor(Theme.ok());
            }
        });
    }

    /** 按已读速度估个剩余时间；刚起步不瞎猜。 */
    long etaSec(long done, long total) {
        if (done <= 0 || total <= done) return 0;
        long ms = System.currentTimeMillis() - lockStartAt;
        if (ms < 3000) return 0;
        return Math.max(1, (total - done) * ms / done / 1000);
    }

    long lockStartAt;
    long lockLastUi;

    /** 结束（ok=true 走完成卡，false 走失败卡）。任何线程可调。 */
    void lockEnd(String tag, String title, String body, boolean ok, Runnable after) {
        lockEnd(tag, title, body, ok, null, after);
    }

    /** 同上的重载：actText 自己定按钮文字（失败卡上「再试一次」「改存信道」不一样）。 */
    void lockEnd(String tag, String title, String body, boolean ok, String actText, Runnable after) {
        lockBusy = false;
        lockCancel = false;
        if (lock == null) return;
        ui(() -> {
            lockTag.setText(tag);
            lockTag.setBackground(oval2(ok ? Theme.ok() : 0xFFD32F2F, 20));
            lockTag.setTextColor(0xFFFFFFFF);
            lockTitle.setText(title);
            lockBig.setText(ok ? "✓ 完成" : "✕ 没读成");
            lockBig.setTextColor(ok ? Theme.ok() : C_RED);
            lockBar.setProgress(ok ? 1000 : 0);
            lockPct.setText("");
            lockSync.setText(rebootLine(ok));
            lockSync.setTextColor(ok ? Theme.ok() : Theme.sub());
            lockWarn.setTextColor(ok ? Theme.sub() : C_RED);
            lockWarn.setText(ok
                    ? body + "\n\n「" + bkWhere() + "」和 App 自己的备份目录里各存了一份。"
                    : body);
            lockAct.setText(actText != null ? actText
                    : (after == null ? "知道了" : (ok ? "回刷写页" : "再试一次")));
            lockAct.setTextColor(ok ? 0xFFFFFFFF : Theme.acc());
            lockAct.setBackground(oval2(ok ? Theme.ok() : Theme.row(), 12));
            lockActRun = () -> {
                lock.setVisibility(View.GONE);
                if (after != null) after.run();
            };
            lock.setVisibility(View.VISIBLE);
        });
    }

    void lockClose() {
        lockBusy = false;
        lockCancel = false;
        if (lock != null) ui(() -> lock.setVisibility(View.GONE));
    }

    /**
     * 这版固件收尾时能怎么让它退出读取画面。首页那行直接写出来，换固件就不用猜。
     * 依据：OpenDMR 的 cable_link.c 与 RadioFoundry 系的 cps_openfw.c 都有 'C' 6 0；原厂 CPS 协议表里没有；
     * WaveX 是自成一家的 AB CD 帧。
     */
    String rebootSupport() {
        String m = radioMode == null ? "" : radioMode;
        if (m.isEmpty()) return "收尾：认出来以后这里会写它读完能不能自己退出";
        if (m.contains("WaveX")) return "收尾：只放开串口 —— WaveX 那套帧没有重启命令，读完整机得关一下再开";
        if (m.contains("RadioFoundry")) return "收尾：读完自动让电台重启（先进 C 0，再 C 6 0），不用你关机";
        if (m.contains("OpenDMR")) return "收尾：读完自动让电台重启（C 6 0 存设置后复位），不用你关机";
        if (m.contains("更新模式")) return "收尾：更新模式不涉及，刷完新固件它自己重启";
        if (m.contains("CPS")) return "收尾：只放开串口 —— 原厂 CPS 协议里没有重启命令，读完得关机再开";
        return "收尾：只放开串口（这版对不上重启命令）";
    }

    /** 完成卡顶上那行「● 电台 · …」：按收尾结果说实话，不许一律让人关机再开。 */    String rebootLine(boolean ok) {
        // 收尾结果按「真做了什么」说：成功/失败都看 rebootState，只有压根没碰电台才说「没动它」。
        if (rebootState == 0) return ok ? "● 电台 · 已经放开（可以正常用了）" : "● 电台 · 这次没动它";
        switch (rebootState) {
            case 1: return "● 电台 · 已自己重启（屏幕黑一下再亮）";
            case 4: return "● 电台 · 正在重启（等屏幕亮回来）";
            case 2: return "● 重启被这版固件忽略了 · 看一眼屏幕";
            case 3: return "● 这版固件没有重启命令 · 串口已放开";
            case 5: return "● 串口收尾出错 · 命令没发出去";
            default: return needRadioRestart
                    ? "● 串口已放开 · 看一眼电台屏幕（可能要关机再开）"
                    : "● 电台 · 已经放开（可以正常用了）";
        }
    }

    /** 一次读写码表收尾：先让电台自己重启（能重启的固件族占了绝大多数），再放开串口。 */
    void releaseRadio() {
        needRadioRestart = true;
        rebootState = 0;
        radioRebooted = false;
        String fam = radioMode == null ? "" : radioMode;
        if (fam.contains("WaveX")) {
            rebootState = 3;
            say("WaveX 走自己那套 AB CD 帧，没有核对过的重启命令，这回只放开串口。");
            closePort();
            try { Thread.sleep(800); } catch (InterruptedException ignored) { }
            return;
        }
        DebugLink dl = null;
        boolean acked = false;
        for (int attempt = 0; attempt < 2 && !acked; attempt++) {
            // 刚读完/写完，串口偶尔会脏一下（CH340 报 rc=-1）：先关掉重开，再发一次
            if (attempt > 0) {
                closePort();
                try { Thread.sleep(400); } catch (InterruptedException ignored) { }
            }
            Port p = cable();
            if (p == null) { rebootState = 5; say("收尾时串口打不开了，重启命令没发出去。"); break; }
            try {
                dl = new DebugLink(p, 1500);
                // 开放固件（RadioFoundry / OpenDMR 系）不先进编程态，'C' 6 0 只回 '-' 不真重启，白等 2.4 秒
                boolean open = fam.contains("RadioFoundry") || fam.contains("OpenDMR");
                if (open) {
                    say("重启按这族的正序来：'C' 0 进编程态 → 'C' 5 关屏 → 静默 2.1 秒 → 'C' 6 0");
                    acked = dl.cpsRestartProgrammed();
                } else {
                    acked = dl.cpsRestart();
                }
            } catch (Throwable t) {
                dl = null;
                say("第 " + (attempt + 1) + " 次发重启命令没成：" + t);
            }
        }
        if (rebootState == 5) {
            closePort();
            try { Thread.sleep(600); } catch (InterruptedException ignored) { }
            return;
        }
        if (dl == null) {
            rebootState = 5;
            say("重启命令一直发不出去（串口在收尾时反复出错），这次只能放开串口。");
        } else if (!acked) {
            rebootState = 3;
            say("电台一个字节都没回（'C' 6 0）：这版固件没有重启命令，原厂系本来就没有。");
            // 退而求其次：至少把 CPS 屏关掉（'C' 5），屏会在 2 秒没新数据后自己关。
            try { dl.cpsClose(); } catch (Throwable ignored) { }
            try { Thread.sleep(2400); } catch (InterruptedException ignored) { }
        } else {
            boolean openFam = fam.contains("RadioFoundry") || fam.contains("OpenDMR");
            say(openFam
                    ? "发了重启命令：'C' 0 进编程态 → 'C' 5 关屏 → 静默 2.1 秒 → 'C' 6 0 重启。"
                    : "发了重启命令：'C' 5 关掉 CPS 屏，'C' 6 0 存设置并重启。");
            long t0 = System.currentTimeMillis();
            boolean down = false;
            while (System.currentTimeMillis() - t0 < 2400) {
                if (!dl.touch(220)) { down = true; break; }
                try { Thread.sleep(80); } catch (InterruptedException ignored) { }
            }
            if (!down) {
                // 回了 '-' 但一直没停：RadioFoundry 系没进编程态时就是这样，原厂系则是没这条命令
                rebootState = 2;
                say("它回了个 '-'，但电台一直没停：这条命令被这版固件忽略了（2.4 秒内探活都正常）。"
                        + "改成只关 CPS 屏：屏会在 2 秒没新数据后自己关。");
                // 光发 close 不够：屏要静默 2 秒才关，这里就得真的等够，不然一放开串口人还是看到「CPS」挂着。
                try { dl.cpsClose(); } catch (Throwable ignored) { }
                try { Thread.sleep(2400); } catch (InterruptedException ignored) { }
            } else {
                long stopped = System.currentTimeMillis();
                boolean up = false;
                while (System.currentTimeMillis() - stopped < 9000) {
                    try { Thread.sleep(250); } catch (InterruptedException ignored) { }
                    if (dl.touch(300)) { up = true; break; }
                }
                rebootState = up ? 1 : 4;
                radioRebooted = up;
                if (up) {
                    say("电台真重启了：停话约 " + (System.currentTimeMillis() - stopped) + " ms 后又答话，已经是正常开机态。");
                } else {
                    say("电台停了，但 9 秒还没答话——可能还在启动，盯一眼屏幕。");
                }
            }
        }
        // 收尾最后一手：屏收到 'C' 5 之后要静默 2 秒才真的关（cps_screen.c 的 CLOSE_DELAY_MS 2000），
        // 这一段时间一个字节都不能发，否则计时重来、屏又挂住。
        try { dl.cpsClose(); } catch (Throwable ignored) { }
        try { Thread.sleep(2300); } catch (InterruptedException ignored) { }
        closePort();
        try { Thread.sleep(800); } catch (InterruptedException ignored) { }
    }

    /** 收尾提醒：按「到底重启成没成」说实话，别一律让人关机再开。 */
    String radioIdleTip() {
        if (rebootState == 1) {
            return "\n\n✓ 电台已经自己重启了：屏幕会黑一下再亮，等它回到信道界面就能正常收发，不用你动手。"
                    + "\n（App 也把串口放开了，下次点任何功能会自动重连。）";
        }
        if (rebootState == 4) {
            return "\n\n… 电台停话了但还没回来：它在启动，等屏幕亮回信道界面就行。"
                    + "要是十几秒还黑着，拔一下写频线再开机。";
        }
        if (rebootState == 2) {
            return "\n\n△ 重启命令它回了个 '-'，可电台没真的重启（这版固件把 'C' 6 0 忽略了）。"
                    + "\n先按一下电台任意键：OpenGD77 这一族（OpenDMR / RadioFoundry 及各家 fork）的「PC 连接」画面"
                    + "本来就是按键才退出的。按了还停着，再关机开一次。App 这边串口已经放开。";
        }
        if (rebootState == 5) {
            return "\n\n⚠ 收尾时串口反复出错，重启命令没发出去（数据本身都存好了）。"
                    + "\n先按一下电台任意键；还停在「PC 连接」就关机再开一次。";
        }
        if (rebootState == 3) {
            return "\n\n⚠ 这版固件没有重启命令（原厂系就是没有，WaveX 是另一套帧），读完它不会自己退。"
                    + "\n看一眼电台屏幕，还停在「读取 / PC 连接 / 等待电脑」就关机再开一次。"
                    + "\nApp 这边串口已经放开，下次点任何功能都会自动重连。";
        }
        return "\n\n⚠ 看一眼电台屏幕：要是还停在「读取 / PC 连接 / 等待电脑」这类画面，"
                + "把电台关机再开一次就回到正常收发。\n"
                + "App 这边已经把串口放开了，下次点任何功能都会自动重连。";
    }


    String hhmm(long t) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(t));
    }

    /**
     * 刷之前的备份闸门。程序区和整片是这台机器独一份的，刷了就再也回不来，
     * 所以这一关不许「一路点确定」过：没存过底稿就先把人往备份页推，存过了也要再亲口确认一次。
     */
    void askBackupThen(Runnable next) {
        boolean hasProg = progOk(), hasFlash = flashOk();
        // 这台固件根本不开放「读 MCU 程序区」：拿它当门槛等于逼人闭眼过闸，所以只认真整片。
        boolean needProg = !area5No;
        if ((hasProg || !needProg) && hasFlash) {
            AlertDialog d = themed()
                    .setTitle("底稿在，可以刷")
                    .setMessage((needProg
                            ? "程序区 " + hhmm(bkProgAt) + "\n整片 " + hhmm(bkFlashAt) + "\n\n"
                            : "整片 " + hhmm(bkFlashAt) + "（程序区这台不肯给读）\n\n")
                            + "刷完以后，只有这两份文件能把这台带回现在。")
                    .setNeutralButton("取消", null)
                    .setNegativeButton("再存一份", (dd, w) -> showTab(4))
                    .setPositiveButton("继续刷入", (dd, w) -> next.run())
                    .create();
            d.setOnShowListener(x -> {
                if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_RED);
            });
            d.show();
            return;
        }
        StringBuilder miss = new StringBuilder();
        if (needProg) miss.append(hasProg ? "程序区：已存\n" : "程序区：还没存\n");
        if (hasFlash) miss.append("整片：已存\n");
        else miss.append("整片：" + (flashNoRead ? "还没存（慢通道，约 " + wholeMin(cpsWinBytes > 0 ? cpsWinBytes : 9 * 1024 * 1024) + " 分钟）" : "还没存") + "\n");
        AlertDialog step1 = themed()
                .setTitle("这台的底稿还没存")
                .setMessage(miss
                        + "\n序列号、型号校准、出厂参数只在这台机器里，刷进去就没了，官方也不会按序列号补发。\n"
                        + (bkGone() ? "\n上次存的文件已经不在手机里了，那份不算数。\n" : "")
                        + "\n已经把整机备份到电脑、或者卖家给过这台的原厂 bin，就点右边。")
                .setNegativeButton("去备份", (d, w) -> showTab(4))
                .setPositiveButton("存在别处了", (d, w) -> askBackupAgain(next))
                .create();
        step1.setOnShowListener(x -> {
            if (bkGone() && step1.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
                Button b = step1.getButton(AlertDialog.BUTTON_POSITIVE);
                b.setEnabled(false);                 // 文件都没了，别想混过去
                b.setTextColor(Theme.sub3());
                b.setText("文件不在了");
            }
        });
        step1.show();
    }

    /** 第二道：自己说「别处存过了」，得明确知道这句话的意思才放行。 */
    void askBackupAgain(Runnable next) {
        AlertDialog d = themed()
                .setTitle("那两份真的在别处？")
                .setMessage("刷完以后，它们就是唯一能回到现在的路。\n找不到文件就点左边，回备份页现存一份。")
                .setNegativeButton("回去备份", (dd, w) -> showTab(4))
                .setPositiveButton("在，开始刷", (dd, w) -> {
                    say("刷前确认：用户声明这台的程序区 + 整片已在别处备份（" + stamp() + "）");
                    next.run();
                })
                .create();
        d.setOnShowListener(x -> {
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_RED);
        });
        d.show();
    }

    /** 一键刷入：一句话说清走向，两个按钮；确认完直接进进度，不再叠第三层弹窗。 */
    void confirmOneClick() {
        final Firmware.Entry e = picked != null ? null : Firmware.byId(selFw);
        if (picked == null && e == null) {
            say("还没选刷机包：先在「① 固件选择」里挑一份");
            showTab(1);
            return;
        }
        final String name = picked != null ? pickedName : e.name;
        bgLine("读写电台", () -> {
            boolean marker = false, keepsOnline = false;
            String shape = "";
            String err = null;
            try {
                byte[] data = picked != null ? picked : Firmware.loadAsset(this, Firmware.byId(selFw));
                byte[] raw = (byte[]) Firmware.unwrap(data, Loader.DM32)[0];
                marker = SerialUpdate.hasMarker(raw);
                keepsOnline = SerialUpdate.hasUpdater(raw);
                shape = SerialUpdate.shape(raw);
            } catch (FlashError fe) {
                err = fe.getMessage();
            } catch (Exception ex) {
                err = String.valueOf(ex);
            }
            final boolean mk = marker;
            final String bad = err;
            runOnUiThread(() -> {
                if (bad != null) {
                    themed().setTitle("这份文件用不了")
                            .setMessage(bad)
                            .setPositiveButton("知道了", null)
                            .show();
                    return;
                }
                boolean um = radioMode != null && radioMode.contains("更新模式");
                // 在线升级靠的是「电台现在跑的那份固件」里的写入器：实测只有 OpenDMR 系带。
                boolean srcOnline = radioMode != null && radioMode.contains("OpenDMR");
                final boolean online = !um && srcOnline;
                String msg;
                if (um) {
                    msg = "走更新模式：整片写入应用区，约 1 分钟。\n\n写的时候别拔线、别断电，也别关机。";
                } else if (online) {
                    msg = "走在线升级：电台开着就行，不用关机、不用按键。\n\n"
                            + "· 只写和现在不一样的扇区，约 1 分钟\n"
                            + "· 屏幕会黑一下、按键暂时没反应，是正常的\n"
                            + (mk ? "" : "· 这份没带升级程序，借现成的写入器写\n")
                            + "· 要是电台已经停在更新模式（绿 LED、黑屏），App 自己改走更新模式，不用你再点\n"
                            + "\n别拔线、别断电，别把 App 切走。";
                } else {
                    msg = "这台现在不是 OpenDMR，只能走更新模式。\n\n"
                            + "点「开始」以后 App 自己等，你不用来回点：\n"
                            + "① 电台关掉　② 按住 PTT + SK1　③ 开机\n"
                            + "绿 LED 亮、屏幕全黑就松手，它接上就自动开写。\n\n"
                            + "最长等 3 分钟。";
                }
                String title = "刷入 " + name;
                if (!mk && !um) title = "刷入 " + name + "（会盖掉现在这份）";
                themed()
                        .setTitle(title)
                        .setMessage(msg)
                        .setNegativeButton("取消", null)
                        .setPositiveButton("开始", (d, w) -> {
                            if (online) doOnlineFlash();
                            else doFlash();      // 在更新模式就直接写，不在就自动等
                        })
                        .show();
            });
        });
    }

    // ---------------------------------------------------------------- 远程清单 / 本地库

    File fwDir() {
        File d = new File(getExternalFilesDir(null), "firmware");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    void scanLocal() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] fs = fwDir().listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && f.getName().toLowerCase().endsWith(".bin")) out.add(f);
        java.util.Collections.sort(out, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        localFws = out;
    }

    /** 本地已下载里第一个「带在线升级」的镜像：新手在有它的前提下，就不用被推进更新模式。 */
    File bestMarkedLocal() {
        if (markedScanned) return markedLocal;
        markedScanned = true;
        if (localFws == null) scanLocal();
        for (File f : localFws) {
            try {
                byte[] d = readAll(f);
                byte[] raw = (byte[]) Firmware.unwrap(d, Loader.DM32)[0];
                if (SerialUpdate.hasMarker(raw)) { markedLocal = f; break; }
            } catch (Exception ignored) {
            }
        }
        return markedLocal;
    }

    boolean hasLocal(Remote.Item it) {
        if (localFws == null) return false;
        for (File f : localFws) if (f.getName().equals(it.fileName())) return true;
        return false;
    }

    void loadManifest(boolean force) {
        if (rmanLoading) return;
        if (rman != null && !force) return;
        rmanLoading = true;
        bg(() -> {
            try {
                String url = manifestUrl == null ? "" : manifestUrl.trim();
                String text;
                if (url.isEmpty()) {
                    java.io.InputStream in = getAssets().open("firmware/catalog.json");
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    in.close();
                    text = o.toString("UTF-8");
                    say("清单来源：APK 内置 catalog.json");
                } else {
                    say("清单来源：" + url);
                    text = Remote.fetchText(url);
                }
                Remote.Manifest m = Remote.parse(text);
                say("清单拉到 " + m.items.size() + " 条，更新于 " + (m.updated.isEmpty() ? "未标" : m.updated));
                // 在线清单（HK6B / NXDN 的 releases.json、中文优化版的 site.json）现拉一遍：
                // 拉到就换成最新那版的直链，拉不到就用清单里写死的那份，绝不空着。
                int live = Remote.resolve(m, (got, total, what) -> say("  " + what));
                say(live > 0 ? "其中 " + live + " 家在线拿到最新版本（不用开网页）" : "在线清单都没拉到，先用清单里内置的版本");
                rman = m;
                rmanAt = System.currentTimeMillis();
                rmanNote = live > 0
                        ? live + " 家已经在线取到最新版本（含说明和旧版）"
                        : "在线没连上，先用内置版本";
            } catch (Exception e) {
                say("拉清单失败：" + e.getMessage());
            } finally {
                rmanLoading = false;
                runOnUiThread(() -> {
                    scanLocal();
                    // 正在挑固件、而且已经往下翻了：别把人家正在看的那一屏重画掉
                    boolean scrolled = body.getParent() instanceof ScrollView
                            && ((ScrollView) body.getParent()).getScrollY() > dp(60);
                    if (!picking || !scrolled) refreshFlash();
                    else if (hint != null) hint.setText("在线清单：" + rmanNote);
                });
            }
        });
    }

    /**
     * 进刷写页 / 挑选页就联网重取一次：最新版本号、新出的版本当场反映出来。
     * 打开时不预下任何镜像——最新版也要人点了那一行才下，旧版还得点「挑旧版本」再选。
     * 20 秒内重复进入不重复拉（选完固件回刷写页那种不算一次「打开」）。
     */
    void onlineRefresh() {
        if (rmanLoading) return;
        if (rman != null && System.currentTimeMillis() - rmanAt < 20000) return;
        loadManifest(true);
    }

    /** 清单拉完了、或者选了东西回来：正在挑固件就重画挑选页，否则重画刷写页。 */
    void refreshFlash() {
        if (tab != 1) return;   // 清单是后台拉回来的：人已经翻到别的页，就别把人拽回刷写页
        if (rfScreen) {
            tabRfBuild();
        } else if (zhScreen) {
            tabZhBuild();
        } else if (picking) {
            body.removeAllViews();
            if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
            tabFwPicker(pickerMode);
        } else {
            showTab(1);
        }
    }

    // ---------------------------------------------------------------- DM32 中文优化版：选模式 → 下载

    boolean zhScreen;                 // 刷写页里正在「中文优化版 · 选模式」那一屏
    boolean subBack;
    int subHome = 5;                  // 现在停在高级页点进来的二级小页上（返回键先回高级页）
    boolean zhBusy, zhFetched;
    String zhMode = ZhBuild.MODE_NORMAL;
    ZhBuild.Info zhNorm, zhSat;
    TextView zhOut;
    Button zhBtn;

    void zhOpen(String mode) {
        zhMode = ZhBuild.MODE_SAT.equals(mode) ? ZhBuild.MODE_SAT : ZhBuild.MODE_NORMAL;
        zhScreen = true;
        picking = false;
        tabZhBuild();
        if (!zhFetched && !zhBusy) zhFetch();
    }

    ZhBuild.Info zhPickInfo() {
        return ZhBuild.MODE_SAT.equals(zhMode) ? zhSat : zhNorm;
    }

    void zhFetch() {
        zhFetched = true;
        bg(() -> {
            ZhBuild.Info a = null, b = null;
            String err = "";
            try { a = ZhBuild.latest(ZhBuild.MODE_NORMAL); } catch (Throwable t) { err = em(t); }
            try { b = ZhBuild.latest(ZhBuild.MODE_SAT); } catch (Throwable t) { if (err.isEmpty()) err = em(t); }
            zhNorm = a;
            zhSat = b;
            final String fe = err;
            if (!err.isEmpty()) say("中文优化版清单没读到：" + err);
            else say("中文优化版清单：普通版 " + (a == null ? "?" : a.version) + " · 卫星版 " + (b == null ? "?" : b.version));
            runOnUiThread(() -> {
                if (zhScreen && tab == 1) tabZhBuild();
            });
        });
    }

    String em(Throwable t) {
        return t.getMessage() == null ? String.valueOf(t) : t.getMessage();
    }

    void tabZhBuild() {
        zhScreen = true;
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);

        LinearLayout top = cardH("DM32 中文优化版 · 选模式下载",
                "这一家（BI1BIF）官方不让人自己编，只给两份现成镜像：普通版和卫星版。这一页不用开网页：\n"
                + "① 选普通版还是卫星版；\n"
                + "② 点「下载并选它」：当场读官方清单（data/site.json），下镜像，核字节数和 SHA-256；\n"
                + "③ 再问你一次「就选这个？」，选了回刷写页点「一键刷入」。\n\n"
                + "它和 RadioFoundry 是同一棵树（码表基址 0x700000），认族、刷法、码表读法都一样；"
                + "区别是界面文字和字库都编进镜像了，没有语言可选。");
        top.addView(button("← 回挑固件", v -> {
            zhScreen = false;
            body.removeAllViews();
            tabFwPicker("open");
        }));
        body.addView(top);

        LinearLayout c1 = cardH("① 选模式",
                "两档就是官网上那两个镜像：卫星版多带一套卫星库和卫星界面，镜像大约大 12 KB。"
                + "刷哪一档，卫星功能就在哪一档里；两档都能写码表、都能在线换开机画面。");
        ZhBuild.Info n = zhNorm, s = zhSat;
        c1.addView(optRow("普通版" + (n == null ? "" : "  " + n.version),
                n == null ? "版本号还没读到（下面可以重读清单）"
                        : Firmware.pretty((int) n.size) + " · sha256 " + safeSha(n.sha),
                ZhBuild.MODE_NORMAL.equals(zhMode), v -> {
                    if (zhBusy) { say("正在下，等这一次完了再换模式"); return; }
                    zhMode = ZhBuild.MODE_NORMAL;
                    tabZhBuild();
                }));
        c1.addView(optRow("卫星版" + (s == null ? "" : "  " + s.version),
                s == null ? "版本号还没读到（下面可以重读清单）"
                        : Firmware.pretty((int) s.size) + " · sha256 " + safeSha(s.sha),
                ZhBuild.MODE_SAT.equals(zhMode), v -> {
                    if (zhBusy) { say("正在下，等这一次完了再换模式"); return; }
                    zhMode = ZhBuild.MODE_SAT;
                    tabZhBuild();
                }));
        body.addView(c1);

        LinearLayout c2 = cardH("② 下载并选中", null);
        ZhBuild.Info cur = zhPickInfo();
        zhOut = text(zhBusy ? "正在下载，别退出这一页…"
                        : cur == null ? "还没读到清单：点下面那颗，会先读清单再下"
                        : "现在选的是：" + cur.modeName() + " " + cur.version + " · " + Firmware.pretty((int) cur.size),
                zhBusy ? Theme.warn() : Theme.sub(), 13);
        zhOut.setPadding(0, dp(10), 0, 0);
        c2.addView(zhOut);
        zhBtn = bigButton(zhBusy ? "正在下载…" : "下载并选它", C_GREEN, v -> zhStart());
        c2.addView(zhBtn);
        c2.addView(button("重读官方清单（看有没有新版）", v -> {
            if (zhBusy) { say("正在下，等这一次完了再重读"); return; }
            zhNorm = null;
            zhSat = null;
            zhFetched = false;
            tabZhBuild();
            zhFetch();
        }));
        body.addView(c2);
    }

    String safeSha(String sha) {
        if (sha == null || sha.isEmpty()) return "—";
        return sha.substring(0, Math.min(12, sha.length())) + "…";
    }

    void zhSetOut(String s) {
        runOnUiThread(() -> {
            if (zhOut != null && zhScreen) zhOut.setText(s);
        });
    }

    void zhStart() {
        if (zhBusy) {
            say("还在下，等这一次完了再来");
            return;
        }
        final String mode = zhMode;
        zhBusy = true;
        ZhBuild.Info cur = zhPickInfo();
        if (zhOut != null) zhOut.setText("正在读官方清单…");
        if (zhBtn != null) zhBtn.setText("正在下载…");
        say("中文优化版：开始（" + ZhBuild.modeName(mode) + "）");
        bg(() -> {
            try {
                ZhBuild.Info in = ZhBuild.latest(mode);
                zhSetOut("正在下载 " + in.modeName() + " " + in.version + "（" + Firmware.pretty((int) in.size) + "）…");
                say("清单：" + in.modeName() + " " + in.version + " · " + in.size + " 字节 · sha256 " + safeSha(in.sha));
                byte[] img = ZhBuild.download(in, (got, total, what) -> {
                    if (total > 0 && (got / 65536) != ((got - 16384) / 65536)) {
                        zhSetOut("下载中 " + (got * 100 / total) + "%（" + Firmware.pretty(got) + " / "
                                + Firmware.pretty(total) + "）");
                    }
                });
                final String fname = "dm32-zh-" + (in.sat ? "satellite" : "normal") + "-"
                        + in.version.replace(' ', '-') + ".bin";
                try {
                    File f = new File(fwDir(), fname);
                    FileOutputStream o = new FileOutputStream(f);
                    o.write(img);
                    o.close();
                    say("已存 " + fname + "（" + Firmware.pretty(img.length) + "）到 " + fwDir().getAbsolutePath());
                } catch (Exception e) {
                    say("存盘失败（不影响这次选中）：" + em(e));
                }
                say("下好了并核对通过：" + fname + " " + Firmware.pretty(img.length) + " · sha256 " + safeSha(in.sha));
                final byte[] data = img;
                final ZhBuild.Info info = in;
                runOnUiThread(() -> {
                    zhBusy = false;
                    if (zhBtn != null) zhBtn.setText("重新下载");
                    if (zhOut != null) zhOut.setText("下好了，校验通过：" + info.modeName() + " " + Firmware.pretty(data.length));
                    picking = false;
                    pickConfirm(fname, data,
                            "DM32 中文优化版 · " + info.modeName() + "（" + info.version + "）",
                            switchHint(Firmware.identify(data)) + "\n官方清单和 SHA-256 都对上了；"
                                    + "这一份不带在线升级，刷的时候要进更新模式（关机 → 按住 PTT+SK1 → 开机）。",
                            () -> {
                                picked = data;
                                pickedName = fname;
                                selFw = null;
                                fwChosenByUser = true;
                                autoSwitchTried = true;
                                zhScreen = false;
                                scanLocal();
                                showTab(1);
                                say("已选中：" + fname + "，回下面「一键刷入」才会写");
                            });
                });
            } catch (Throwable t) {
                final String msg = em(t);
                say("中文优化版下载失败：" + msg);
                runOnUiThread(() -> {
                    zhBusy = false;
                    if (zhBtn != null) zhBtn.setText("重试");
                    if (zhOut != null) zhOut.setText("失败：" + msg);
                    themed()
                            .setTitle("没下成")
                            .setMessage("原因：\n" + msg + "\n\n"
                                    + "能做的：\n"
                                    + "· 隔一会儿再点「重试」（官方站点偶尔抽风）；\n"
                                    + "· 换另一档试试（普通 / 卫星）；\n"
                                    + "· 回挑固件里「DM32 中文优化版」那一行，还有它自己的直链可以下。")
                            .setPositiveButton("知道了", null)
                            .show();
                });
            }
        });
    }

    // ---------------------------------------------------------------- 开机画面（0x29 在线换图）

    boolean artBusy;
    int[] artPixels;                 // 120×160、已就位的 ARGB
    String artSrc = "";
    ImageView artView;
    TextView artOut;

    void tabArt() {
        LinearLayout c = cardH("开机画面 · 在线换图",
                "RadioFoundry 系（包括中文优化版、HK6B、NXDN-P25、DM32Mayhem）的固件认 0x29 这条调试命令，"
                + "可以不开机改图。屏幕是 240×320，图按 120×160 存、固件放大一倍画，所以一像素对四像素。\n"
                + "· 存成 8 色调色板（3 bp），换色会有色块，照片类不太吃香，图标 / 字 / Logo 很干净；\n"
                + "· 写完当场回读整幅比对，对不上会告诉你哪个字节错了；\n"
                + "· 「恢复固件自带」只是把这一槽清掉，不动固件。\n\n"
                + "原厂、OpenDMR、WaveX 没有这条命令：那几家只能刷自带画面的镜像。");
        c.addView(sectionTitle("① 选一张图"));
        artOut = text(artPixels == null ? "还没选图。点下面从相册挑一张，会缩成 120×160、居中裁。"
                : "已选：" + artSrc + "（缩成 120×160、8 色）", artPixels == null ? Theme.sub() : Theme.txt(), 13);
        artOut.setPadding(0, dp(8), 0, 0);
        c.addView(artOut);
        artView = new ImageView(this);
        artView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams ivp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        ivp.topMargin = dp(10);
        artView.setLayoutParams(ivp);
        artView.setBackground(round(Theme.inner(), 12));
        if (artPixels != null) artView.setImageBitmap(previewBmp(artPixels));
        c.addView(artView);
        c.addView(button("从相册选一张图", v -> pickArtImage()));
        body.addView(c);

        LinearLayout c2 = cardH("② 写到电台", null);
        c2.addView(button("换图到电台（开机画面）", v -> artWrite()));
        c2.addView(button("恢复固件自带的开机画面", v -> artClear()));
        c2.addView(button("只看电台现在存的是哪一档（只读）", v -> artProbe()));
        body.addView(c2);
    }

    void pickArtImage() {
        if (artBusy) {
            say("正在写，等这一次完了再换图");
            return;
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        startActivityForResult(Intent.createChooser(i, "选一张开机画面"), 1003);
    }

    void loadArtImage(Uri u) {
        say("正在读这张图…");
        bg(() -> {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(u);
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 2;
                android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeStream(in, null, o);
                if (in != null) in.close();
                if (b == null) throw new IllegalArgumentException("这张图解不开（格式不认识？）");
                int sw = b.getWidth(), sh = b.getHeight();
                int[] px = new int[sw * sh];
                b.getPixels(px, 0, sw, 0, 0, sw, sh);
                b.recycle();
                final int[] fitted = Artwork.fit(px, sw, sh);
                artPixels = fitted;
                artSrc = sw + "×" + sh;
                say("图就位：" + sw + "×" + sh + " → 120×160（居中裁、8 色）");
                runOnUiThread(() -> tabArt());
            } catch (Throwable t) {
                final String msg = em(t);
                say("这张图没读成：" + msg);
                runOnUiThread(() -> textSheet("图没读成", msg + "\n\n换一张常见格式的（JPG / PNG）再来。"));
            }
        });
    }

    android.graphics.Bitmap previewBmp(int[] px) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Artwork.W, Artwork.H,
                android.graphics.Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, Artwork.W, 0, 0, Artwork.W, Artwork.H);
        return b;
    }

    void artWrite() {
        if (artBusy) {
            say("还在写，等这一次完了再来");
            return;
        }
        final int[] px = artPixels;
        if (px == null) {
            say("先选一张图");
            textSheet("先选图", "点「① 选一张图 → 从相册选一张图」，图会缩成 120×160 放在上面给你看，再点「换图到电台」。");
            return;
        }
        artBusy = true;
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                artBusy = false;
                noCable();
                return;
            }
            try {
                DebugLink dl = new DebugLink(p, 4000);
                say("问一下这台支持不支持在线换图…");
                Artwork.Info in = Artwork.info(dl, Artwork.SLOT_BOOT);
                say("开机画面槽现在：" + in.text() + (in.format == 0 ? "" : " · " + in.crc));
                byte[] art = Artwork.packBoot(px);
                say("图编好了：7216 字节（8 色 / 3 bp / 120×160），开始写…");
                try {
                    Artwork.write(dl, Artwork.SLOT_BOOT, art);
                    say("写完了，整幅回读一致。关机再开就是这张图。");
                    runOnUiThread(() -> lockEnd("开机画面", "换好了",
                            "开机画面已经写进电台，整幅回读比对一致。\n\n关机再开机就能看到新图。"
                                    + "想换回固件自带的那张，回这一页点「恢复固件自带的开机画面」。", true, null));
                } catch (FlashError e) {
                    // 老一点的固件只认灰度那一种，退一步写 4 级灰度
                    say("按 8 色写没成（" + em(e) + "），退一步试 4 级灰度…");
                    byte[] grey = Artwork.packGrey(px);
                    Artwork.write(dl, Artwork.SLOT_BOOT, grey);
                    say("灰度版写完了，整幅回读一致。");
                    runOnUiThread(() -> lockEnd("开机画面", "换好了（灰度）",
                            "这台固件只收 4 级灰度，已经按灰度写进去了，回读一致。\n\n"
                                    + "想要彩色，把固件升到带 8 色开机画的那一版（中文优化版 0.1.5 / RadioFoundry 新版都行）再来一次。", true, null));
                }
            } catch (Throwable t) {
                final String msg = em(t);
                say("换图失败：" + msg);
                runOnUiThread(() -> lockEnd("开机画面", "没换成",
                        "原因：\n" + msg + "\n\n"
                                + "· 报「命令 0x29 状态 …」通常是这一版固件没有在线换图（原厂 / OpenDMR / WaveX 没有）；\n"
                                + "· 报「写入令牌是 0」是固件认这条命令但不给写；\n"
                                + "· 报「没吭声」多半是写频线松了或电台正在收发。\n\n"
                                + "电台原来那张图没动。", false, null));
            } finally {
                artBusy = false;
            }
        });
    }

    void artClear() {
        if (artBusy) {
            say("正在写，等这一次完了再来");
            return;
        }
        themed()
                .setTitle("恢复固件自带的开机画面？")
                .setMessage("只清掉 0 号槽里存的图，不动固件、不动码表。清完电台开机就是固件自己那张。")
                .setNegativeButton("算了", null)
                .setPositiveButton("清掉", (d, w) -> {
                    artBusy = true;
                    bgLine("读写电台", () -> {
                        Port p = port != null ? port : cable();
                        if (p == null) {
                            artBusy = false;
                            noCable();
                            return;
                        }
                        try {
                            Artwork.clear(new DebugLink(p, 4000), Artwork.SLOT_BOOT);
                            say("清掉了，开机画面回到固件自带那张。");
                            runOnUiThread(() -> lockEnd("开机画面", "已恢复默认", "0 号槽已经清空，关机再开就是固件自带的画面。", true, null));
                        } catch (Throwable t) {
                            final String msg = em(t);
                            say("清不掉：" + msg);
                            runOnUiThread(() -> lockEnd("开机画面", "没清掉", msg, false, null));
                        } finally {
                            artBusy = false;
                        }
                    });
                })
                .show();
    }

    void artProbe() {
        if (artBusy) {
            say("正在写，等这一次完了再看");
            return;
        }
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            try {
                DebugLink dl = new DebugLink(p, 3000);
                Artwork.Info boot = Artwork.info(dl, Artwork.SLOT_BOOT);
                Artwork.Info wall = Artwork.info(dl, Artwork.SLOT_WALL);
                String m = "开机画面槽（0）：" + boot.text() + (boot.format == 0 ? "" : " · crc " + Integer.toHexString(boot.crc))
                        + "\n壁纸槽（1）：" + wall.text() + (wall.format == 0 ? "" : " · crc " + Integer.toHexString(wall.crc));
                say(m);
                runOnUiThread(() -> textSheet("电台里现在存的图", m));
            } catch (Throwable t) {
                final String msg = em(t);
                say("问不到：" + msg);
                runOnUiThread(() -> lockEnd("在线换图", "这一版固件没有这条命令",
                        "0x29 没答应：\n" + msg + "\n\n"
                                + "在线换图是 RadioFoundry 系（含中文优化版）才有的。原厂、OpenDMR、WaveX 都没有，"
                                + "那几家只能刷自带画面的镜像。", false, null));
            }
        });
    }

    // ---------------------------------------------------------------- OpenDMR 字库与界面语言

    boolean fontBusy;
    TextView fontOut;

    void tabFont() {
        LinearLayout c = cardH("OpenDMR 字库与界面语言",
                "OpenDMR 从 0.10.1 起把「界面文字」和「字库」放到外部 Flash 的 0x280000 之后：\n"
                + "· 0x280000 起 8 个语言槽，一个 16 KB，槽里自带「DM32LANG」头；\n"
                + "· 0x2A0000 是字库目录（「DM32FDIR」那一扇区）；\n"
                + "· 0x2A1000 起是字库本体（中文 cjk.bin 3.95 MB，GB2312 全部 + 一级字粗体）。\n\n"
                + "这一页把 opendmr-languages 仓库里的 zh.json / cjk.bin 写进去：先写字库数据和它的目录，"
                + "最后写语言槽的头那一页，中途断电也不会留下半个能用的语言。\n"
                + "只对 OpenDMR 有效：中文优化版（RadioFoundry 树）自带字库，不读这一块；原厂没有这块空间。");
        fontOut = text("", Theme.sub(), 12);
        fontOut.setPadding(0, dp(8), 0, 0);
        c.addView(fontOut);
        c.addView(button("① 读电台里的语言与字库（只读）", v -> fontRead()));
        c.addView(button("② 写入中文字库 cjk.bin（3.95 MB，约 12 分钟）", v -> fontAsk("font")));
        c.addView(button("③ 写入中文界面 zh.json（16 KB，几秒）", v -> fontAsk("lang")));
        c.addView(button("④ 从手机里选字库 .bin（选过会存到手机）", v -> pickFontFile(1004)));
        c.addView(button("⑤ 从手机里选语言 .json（选过会存到手机）", v -> pickFontFile(1005)));
        c.addView(button("⑥ 只重建字库目录（字库本体已经在电台里时用）", v -> fontAsk("dir")));
        body.addView(c);

        LinearLayout c2 = cardH("写入期间要注意",
                "· 3.95 MB 走 115200 要二十多分钟（每扇区都读 CRC 对账，丢包自动重写那一段），屏幕上会报进度；别拔线、别锁屏太久（锁屏会被系统挂起线程）；\n"
                + "· 先写字库、再改目录、最后写语言槽的头，顺序不会把电台写成半截；\n"
                + "· 写完到电台「设置 → 界面语言」里选一次中文（或者重启一次），界面就变中文，信道名里的中文也能显示；\n"
                + "· 写错了还能再写一遍覆盖：这块空间随时可以重刷，写坏也只是界面回英文。");
        body.addView(c2);
    }

    void fontSetOut(String s) {
        runOnUiThread(() -> {
            if (fontOut != null) fontOut.setText(s);
        });
    }

    void pickFontFile(int req) {
        if (fontBusy) {
            say("正在写，等这一次完了再选");
            return;
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        startActivityForResult(Intent.createChooser(i, req == 1004 ? "选字库 .bin" : "选语言 .json"), req);
    }

    /** 手机里存着的那份（files/fonts/cjk.bin、zh.json）：下过一次就一直留着，下次直接写。 */
    File fontFile(String name) {
        File d = new File(getExternalFilesDir(null), "fonts");
        if (!d.isDirectory()) d.mkdirs();
        return new File(d, name);
    }

    byte[] fontLocal(String name) {
        File f = fontFile(name);
        if (!f.isFile() || f.length() < 1024) return null;
        try {
            return readAll(f);
        } catch (Throwable t) {
            say("手机里那份读不出来（" + em(t) + "），改走下载");
            return null;
        }
    }

    void fontKeep(String name, byte[] data) {
        try {
            File f = fontFile(name);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(data);
            out.close();
            say("已存到手机：" + f.getAbsolutePath() + "（下次直接用，不用再下）");
        } catch (Throwable t) {
            say("存到手机没成功（这次写入不受影响）：" + em(t));
        }
    }

    void fontAsk(final String kind) {
        if (fontBusy) {
            say("正在写，等这一次完了再来");
            return;
        }
        final boolean font = !"lang".equals(kind);
        final String file = font ? "cjk.bin" : "zh.json";
        final byte[] local = fontLocal(file);
        if (local != null) {
            File lf = fontFile(file);
            themed().setTitle("手机里有 " + file + "，直接用？")
                    .setMessage("上次下好的存着了：" + Firmware.pretty(local.length) + "，"
                            + android.text.format.DateFormat.format("MM-dd HH:mm", lf.lastModified()) + "。\n\n"
                            + "「用这份」不联网，直接开始写；「重新下载」走仓库三条线路换一份最新的（旧的会被覆盖）。\n\n"
                            + "都存在手机的 " + lf.getParentFile().getAbsolutePath() + "，App 不卸载就一直留着。")
                    .setNegativeButton("算了", null)
                    .setNeutralButton("重新下载", (d, w) -> fontDownloadAsk(kind, font, file))
                    .setPositiveButton("用这份", (d, w) -> bg(() -> {
                        fontSetOut("用手机里那份 " + file + "（" + Firmware.pretty(local.length) + "）…");
                        say("用手机里那份 " + file + "：" + Firmware.pretty(local.length));
                        fontWrite(kind, local);
                    }))
                    .show();
            return;
        }
        fontDownloadAsk(kind, font, file);
    }

    void fontDownloadAsk(final String kind, final boolean font, final String file) {
        final boolean dir = "dir".equals(kind);
        themed()
                .setTitle(dir ? "只重建字库目录？" : (font ? "写入中文字库 cjk.bin？" : "写入中文界面 zh.json？"))
                .setMessage(dir
                        ? "上一次字库本体已经写进去了、但目录那一步没过（或者目录里的名字对不上），就用这一条：\n\n"
                        + "只下 cjk.bin 核头，不动 0x2A1000 那 3.95 MB，只把 0x2A0000 那一扇区重写一遍并对 CRC。\n\n"
                        + "几十秒。适合「本体已写完、只差目录」的情况。"
                        : (font
                        ? "从 opendmr-languages 仓库下 cjk.bin（3.95 MB）：先直连，连不上自动走 jsDelivr / ghproxy 两条镜像。"
                        + "拿到后核头和 CRC-32，还会在手机上存一份（下次不用再下），然后写进 0x2A1000、改字库目录。\n\n"
                        + "真机实测 11 分 46 秒（含 23 次重写；提速通了约 6 分钟）。每扇区都读 CRC 对账，丢包会自动重写那一段，中途别拔线。"
                        + "电台里原来的字库会被覆盖（只保留一套字库，这是固件自己的规矩）。\n\n"
                        + "手机完全连不上外网就点「④ 从手机里选字库 .bin」，用存好的文件写。"
                        : "从 opendmr-languages 仓库下 zh.json（连不上会自动走镜像），编成 16 KB 的语言槽，写进空槽（已经有 zh 就覆盖它）。\n\n"
                        + "十几秒就好。写之前会先看这一族是不是 OpenDMR。"))
                .setNegativeButton("算了", null)
                .setPositiveButton("开始", (d, w) -> bg(() -> {
                    try {
                        fontSetOut("正在下载 " + file + "…");
                        String[] urls = FontPack.urlsFor(file);
                        byte[] data = null;
                        Throwable last = null;
                        for (int k = 0; k < urls.length && data == null; k++) {
                            say("下载 " + urls[k] + (k == 0 ? "" : "（备线 " + k + "）") + " …");
                            final int line = k;
                            try {
                                data = Remote.fetch(urls[k], (got, total, what) -> {
                                    if (total > 0 && (got / 262144) != ((got - 16384) / 262144)) {
                                        fontSetOut("下载中 " + (got * 100 / total) + "%（" + Firmware.pretty(got) + "）"
                                                + (line == 0 ? "" : " · 备线 " + line));
                                    }
                                });
                            } catch (Throwable t) {
                                last = t;
                                say("这条没成（" + em(t) + "），换下一条");
                            }
                        }
                        if (data == null) throw last != null ? last : new IllegalStateException("三条线路都没拿到");
                        say("下好了 " + Firmware.pretty(data.length) + "，开始往电台写");
                        fontKeep(file, data);
                        fontWrite(kind, data);
                    } catch (Throwable t) {
                        final String msg = em(t);
                        say("下载失败：" + msg);
                        runOnUiThread(() -> lockEnd("字库", "没下成", msg, false, null));
                    }
                }))
                .show();
    }

    void fontWrite(final String kind, final byte[] data) {
        fontBusy = true;
        try {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            if (famKind() != 1) {
                say("现在这台认到的是「" + famOf() + "」，不是 OpenDMR：字库区只对 OpenDMR 有效。");
                fontSetOut("这一族没有语言/字库区（现在：" + famOf() + "）");
                runOnUiThread(() -> textSheet("这一族用不上字库写入",
                        "现在认到的是「" + famOf() + "」。\n\n"
                                + "0x280000 那块语言/字库区是 OpenDMR 0.10.1 以后才有的：\n"
                                + "· 中文优化版（RadioFoundry 树）字库编在固件里，刷完就有，不用写；\n"
                                + "· 原厂、WaveX 没有这块空间。\n\n"
                                + "电台一点都没动。"));
                return;
            }
            DebugLink dl = new DebugLink(p, 6000);
            try {
            speedUpForWrite(dl, "字库");
            if ("dir".equals(kind)) {
                FontPack.Fnt f = FontPack.parseFnt(data);
                say("字库 " + f.name + "：" + f.mb() + "，头和 CRC-32 都对上了，只重建目录");
                // 目录只能照「电台里那份字库的头」写：固件要求目录项长度 == 头第 8 字节。
                // 照手机里那份文件写，两份不是同一版本时就会让字库被判无效（中文全变「?」）。
                fontSetOut("先读电台里的字库头…");
                byte[] head = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
                FontPack.DirEntry real = FontPack.entryFromHeader(head, FontPack.FONT_ADDR);
                if (real == null) throw new FlashError(
                        "电台 0x2A1000 上没有能认的字库头（头不是 DM32FNT1），得先整片写一次字库（②）");
                final boolean same = real.name.equals(f.name) && real.len == f.len;
                if (same) say("电台里的字库头是 " + real.name + " · " + real.mb() + "，和手机里这份一致");
                else say("注意：手机里这份是 " + f.name + " · " + f.mb() + "（" + f.len + " 字节），电台里那份是 "
                        + real.name + " · " + real.mb() + "（" + real.len + " 字节）；目录照电台里的写，本体一点不动");
                List<FontPack.DirEntry> dir = new java.util.ArrayList<>();
                dir.add(real);
                byte[] sec = FontPack.buildDir(dir);
                String bad = FontPack.dirCheckHead(sec, head);
                if (!bad.isEmpty()) throw new FlashError("目录自检没过：" + bad);
                fontSetOut("改字库目录…");
                int tries = writeSectorVerified(dl, FontPack.DIR_ADDR, sec);
                dl.speedDown();
                dl.reloadLang();
                byte[] back = dl.cpsReadBig(10, FontPack.DIR_ADDR, 4096, 2);
                List<FontPack.DirEntry> after = FontPack.parseDir(back);
                if (after.isEmpty() || !real.name.equals(after.get(0).name)) {
                    throw new FlashError("目录扇区 CRC 对上了，但回读解析不对（读到 " + (back == null ? 0 : back.length)
                            + " 字节，解析出 " + after.size() + " 条）");
                }
                String bad2 = FontPack.dirCheckHead(back, head);
                if (!bad2.isEmpty()) throw new FlashError("回读的目录固件认不出：" + bad2);
                say("目录已重建：" + after.get(0).name + " · " + after.get(0).mb() + (tries > 0 ? "（重写 " + tries + " 次）" : ""));
                fontSetOut("目录已更新（" + after.get(0).name + " · " + after.get(0).mb() + "）");
                final String rName = real.name, rMb = real.mb();
                runOnUiThread(() -> lockEnd("字库", "目录重建好了",
                        "0x2A0000 现在指向 0x" + Integer.toHexString(FontPack.FONT_ADDR) + " 的 " + rName
                                + "（" + rMb + "），长度和字库头对上了，回读一致。\n\n"
                                + (same ? "" : "手机里那份和电台里这份不是同一版本，这次只对齐了目录，字库本体没动。\n\n")
                                + "接着点「③ 写入中文界面 zh.json」，再到电台里选一次中文。", true, null));
                return;
            }
            if ("font".equals(kind)) {
                FontPack.Fnt f = FontPack.parseFnt(data);
                say("字库 " + f.name + "：" + f.mb() + "，头和 CRC-32 都对上了，开始写 0x"
                        + Integer.toHexString(FontPack.FONT_ADDR) + " …");
                writeRange(dl, FontPack.FONT_ADDR, data, "字库");
                // 目录照「写完回读的字库头」写：只有本体真写对了，头里的长度/CRC 才会和文件对上。
                dl.speedDown();
                fontSetOut("核对字库头…");
                byte[] head = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
                FontPack.DirEntry real = FontPack.entryFromHeader(head, FontPack.FONT_ADDR);
                if (real == null) throw new FlashError("写完回读 0x2A1000，头不是 DM32FNT1 —— 本体没写对，先别改目录");
                if (real.len != f.len || !real.name.equals(f.name))
                    throw new FlashError("写完回读的字库头对不上：电台 " + real.name + " · " + real.len
                            + " 字节，文件 " + f.name + " · " + f.len + " 字节");
                List<FontPack.DirEntry> dir = new java.util.ArrayList<>();
                dir.add(real);
                byte[] sec = FontPack.buildDir(dir);
                String bad = FontPack.dirCheckHead(sec, head);
                if (!bad.isEmpty()) throw new FlashError("目录自检没过：" + bad);
                fontSetOut("改字库目录…");
                writeSectorVerified(dl, FontPack.DIR_ADDR, sec);
                dl.reloadLang();
                byte[] back = dl.cpsReadBig(10, FontPack.DIR_ADDR, 4096, 2);
                List<FontPack.DirEntry> after = FontPack.parseDir(back);
                if (after.isEmpty() || !f.name.equals(after.get(0).name)) throw new FlashError("目录写完回读不对");
                String bad2 = FontPack.dirCheckHead(back, head);
                if (!bad2.isEmpty()) throw new FlashError("回读的目录固件认不出：" + bad2);
                say("字库写完了：目录里现在是 " + after.get(0).name + " · " + after.get(0).mb());
                fontSetOut("字库写完，目录已更新（" + after.get(0).name + " · " + after.get(0).mb() + "）");
                runOnUiThread(() -> lockEnd("字库", "字库写好了",
                        "cjk.bin 已经写进 0x" + Integer.toHexString(FontPack.FONT_ADDR) + "（" + f.mb() + "），"
                                + "字库目录改成只有它一条，回读一致。\n\n"
                                + "接下来写界面文字：点「③ 写入中文界面 zh.json」，之后到电台里选一次中文。", true, null));
            } else {
                FontPack.Lang l = FontPack.parseLang(new String(data, "UTF-8"));
                byte[] slot = FontPack.buildSlot(l);
                say("语言 " + l.code + "（" + l.name + "）：" + l.strings.size() + " 条，编成 " + slot.length + " 字节的槽");
                int at = writeSlot(dl, slot);
                say("语言槽 #" + at + " 写完了，回读头合法。");
                fontSetOut("界面文字写完（" + l.code + " · " + l.strings.size() + " 条，槽 #" + at + "）");
                runOnUiThread(() -> lockEnd("界面语言", "界面文字写好了",
                        "「" + l.name + "」（" + l.code + "）" + l.strings.size() + " 条写进语言槽 #" + at + "，头回读合法。\n\n"
                                + "到电台「设置 → 界面语言」里选一次它；没装对应字库的话，字会显示成「??」——那就再点「②」把字库写进去。", true, null));
            }
            } finally {
                dl.speedDown();   // 收尾一定回 115200（电脑端工具也是这么收的）
            }
        } catch (Throwable t) {
            final String msg = em(t);
            say("写失败：" + msg);
            fontSetOut("失败：" + msg);
            runOnUiThread(() -> lockEnd("字库", "没写成", "原因：\n" + msg + "\n\n"
                    + "· 报「回 '-'」是电台拒写这一段（地址超出 0x280000–0x68C000，或者这版固件还没做语言区）；\n"
                    + "· 报「没吭声」多半是线松了、或者电台正在收发；\n"
                    + "· 已经写进去的部分不会让电台变砖：语言槽头没写之前不会被认，字库目录没改之前也不会被用。", false, null));
        } finally {
            fontBusy = false;
        }
    }

    /**
     * 写前把线提到这台电台和这条线都跑得起的最高速：OpenDMR 的 'D' 'S' / 'D' 'Y'，
     * 分频、试档顺序、失败降档都和电脑端 tools/common/cable_speed.py 一模一样。
     * 读取一律回 115200（CH340 在高速上收长回话会丢字节）。
     */
    void speedUpForWrite(DebugLink dl, String what) {
        // 先敲一下：电台要是还停在上次的高速上（写了半截断了），这里能自己找回来
        try {
            dl.sectorCrc(FontPack.DIR_ADDR);
        } catch (FlashError e) {
            say("电台没答话，先把它从高速上找回来…");
            say(dl.recover() ? "找回来了：电台回到 115200"
                    : "没找回来：关一下电台再开（或者拔插写频线）再点一次");
        }
        try {
            int b = dl.speedUp(() -> {
                try { dl.sectorCrc(FontPack.DIR_ADDR); return true; } catch (FlashError e) { return false; }
            });
            say(b == DebugLink.BAUD_BASE
                    ? what + "：这条线只跑得起 115200（提速没成，慢一点但稳）"
                    : what + "：写速度提到 " + b + "（'D' 'S' / 'D' 'Y' 都通了，和电脑端一致）");
        } catch (Throwable t) {
            say(what + "：提速没成（" + em(t) + "），按 115200 写");
        }
    }

    /** 写一个 4 KB 扇区，再用 'D' 'K' 读该扇区 CRC-32 对账；最多重写 5 次。返回重写次数，失败抛。
     *  已经是这份数据（CRC 先对上了）就直接返回 -1：断点续写、重刷同一份几乎不用写。 */
    int writeSectorVerified(DebugLink dl, int at, byte[] page) throws FlashError {
        long want = FontPack.crc32(page, 0, 4096) & 0xFFFFFFFFL;
        try {
            if (dl.sectorCrc(at) == want) return -1;
        } catch (FlashError ignored) {
            // 问不到 CRC（这版没做 'D' 'K' / 线上抖了一下）：照常写，末尾还会再核一次
        }
        String why = "";
        for (int attempt = 0; attempt < 5; attempt++) {
            if (attempt > 0) {
                say("  0x" + Integer.toHexString(at) + " 对不上（" + why + "），第 " + (attempt + 1) + " 次重写");
                Loader.sleep(300);
            }
            boolean sent;
            try {
                sent = dl.writeSectorRaw(at, page);
            } catch (FlashError e) {
                why = em(e);
                // 线在高速上顶不住了（USB 写失败）：立刻降回 115200 再重试这一扇区
                if (why.contains("写串口失败") && dl.baud() != DebugLink.BAUD_BASE) {
                    say("  线在 " + dl.baud() + " 上顶不住了，降回 115200 再试");
                    dl.speedDown();
                }
                continue;
            }
            if (!sent) { why = dl.lastStep; continue; }
            try {
                long got = dl.sectorCrc(at);
                if (got == want) return attempt;
                why = "CRC 回读 " + hex32(got) + "，要 " + hex32(want);
            } catch (FlashError e) {
                why = em(e);
            }
        }
        throw new FlashError("0x" + Integer.toHexString(at) + " 写了 5 次还是不对（" + why + "）");
    }

    /**
     * 一页一页写 [addr, addr+len)：4 KB 一扇区、原始地址标志。
     * 每扇区写完用 'D' 'K' 读一次扇区 CRC 对账（官方 lang_tool.py 也是这么验的）：
     * 电台偶尔会把某个扇区「收下了但没落地」，CRC 不对就整扇区重写，最多 5 次。
     */
    void writeRange(DebugLink dl, int addr, byte[] data, String what) throws FlashError {
        byte[] page = new byte[4096];
        int done = 0, n = 0, retries = 0, skipped = 0;
        long t0 = System.currentTimeMillis();
        for (int off = 0; off < data.length; off += 4096) {
            java.util.Arrays.fill(page, (byte) 0xFF);
            int len = Math.min(4096, data.length - off);
            System.arraycopy(data, off, page, 0, len);
            int at = addr + off;
            try {
                int r = writeSectorVerified(dl, at, page);
                if (r < 0) skipped++; else retries += r;
            } catch (FlashError e) {
                throw new FlashError(what + " " + em(e) + "\n"
                        + "这一块闪存像是写不进去（坏块 / 写保护），字库没法完整装进去；"
                        + "语言槽还没写，电台照旧用英文，什么都没坏。");
            }
            done += len;
            n++;
            if (n % 16 == 0 || off + 4096 >= data.length) {
                long ms = Math.max(1, System.currentTimeMillis() - t0);
                long left = (long) (data.length - done) * ms / Math.max(1, done) / 1000;
                fontSetOut(what + " " + (done * 100 / data.length) + "%（" + Firmware.pretty(done) + " / "
                        + Firmware.pretty(data.length) + "）· 还剩约 " + left / 60 + " 分 " + left % 60 + " 秒"
                        + (retries > 0 ? " · 重写 " + retries + " 次" : ""));
            }
        }
        say(what + "：写完 " + Firmware.pretty(done) + "，每扇区 CRC 都对上了"
                + (skipped > 0 ? "（" + skipped + " 个扇区本来就是对的不重复写）" : "")
                + (retries > 0 ? "（中途重写 " + retries + " 次）" : ""));
    }

    static String hex32(long v) {
        String s = Long.toHexString(v & 0xFFFFFFFFL);
        while (s.length() < 8) s = "0" + s;
        return s;
    }

    /** 语言槽：同 code 的就地覆盖，否则找空的；先写后三页，最后写头那一页。返回槽号。 */
    int writeSlot(DebugLink dl, byte[] slot) throws FlashError {
        dl.speedDown();   // 先在 115200 上找空槽（读不能跑高速）
        String code = FontPack.slotCode(slot);
        int pick = -1;
        for (int i = 0; i < FontPack.SLOT_COUNT && pick < 0; i++) {
            byte[] s = dl.cpsReadBig(10, FontPack.slotAddr(i), 4096, 1);
            if (s == null || s.length < 96) continue;
            if (FontPack.slotCheck(s) >= 0 && code.equals(FontPack.slotCode(s))) pick = i;
        }
        for (int i = 0; i < FontPack.SLOT_COUNT && pick < 0; i++) {
            byte[] s = dl.cpsReadBig(10, FontPack.slotAddr(i), 4096, 1);
            boolean blank = s == null || s.length < 96;
            if (!blank) {
                blank = true;
                for (byte b : s) if ((b & 0xFF) != 0xFF) { blank = false; break; }
            }
            if (blank) pick = i;
        }
        if (pick < 0) throw new FlashError("8 个语言槽都占满了，先在 CPS 里删一个再来");
        int base = FontPack.slotAddr(pick);
        say("语言写进槽 #" + pick + "（0x" + Integer.toHexString(base) + "），先写后三页、最后写头");
        speedUpForWrite(dl, "语言槽");
        for (int off = 4096; off < FontPack.SLOT_SIZE; off += 4096) {
            byte[] page = new byte[4096];
            System.arraycopy(slot, off, page, 0, 4096);
            writeSectorVerified(dl, base + off, page);
            Loader.sleep(40);
        }
        byte[] head = new byte[4096];
        System.arraycopy(slot, 0, head, 0, 4096);
        writeSectorVerified(dl, base, head);
        dl.speedDown();   // 回 115200 再读回来对头
        dl.reloadLang();
        byte[] back = dl.cpsReadBig(10, base, 4096, 2);
        if (back == null || FontPack.slotCheck(back) < 0) throw new FlashError("语言槽写完回读头不合法");
        return pick;
    }

    void fontRead() {
        if (fontBusy) {
            say("正在写，等这次的完了再看");
            return;
        }
        fontSetOut("正在读…");
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            StringBuilder sb = new StringBuilder();
            try {
                DebugLink dl = new DebugLink(p, 4000);
                dl.reloadLang();
                sb.append("字库目录 0x2A0000：");
                try {
                    byte[] dir = dl.cpsReadBig(10, FontPack.DIR_ADDR, 4096, 2);
                    if (dir == null || dir.length < 4096) sb.append("读不到（这版固件可能还没做语言区）\n");
                    else {
                        List<FontPack.DirEntry> es = FontPack.parseDir(dir);
                        if (es.isEmpty()) sb.append("空的（还没装字库）\n");
                        else {
                            sb.append('\n');
                            for (FontPack.DirEntry e : es) {
                                sb.append("  ").append(e.name).append(" · ").append(e.mb())
                                        .append(" @0x").append(Integer.toHexString(e.addr)).append('\n');
                            }
                            // 固件要求目录项长度 == 字库头第 8 字节，对不上字库会被判无效、界面中文全变「?」
                            byte[] hd = dl.cpsReadBig(10, FontPack.FONT_ADDR, 4096, 1);
                            FontPack.DirEntry real = FontPack.entryFromHeader(hd, FontPack.FONT_ADDR);
                            if (real == null) sb.append("  ⚠ 0x2A1000 上没有合法字库头（不是 DM32FNT1），固件会用不了这份字库\n");
                            else if (real.len != es.get(0).len || !real.name.equals(es.get(0).name))
                                sb.append("  ⚠ 目录写的是 ").append(es.get(0).name).append(" · ").append(es.get(0).len)
                                        .append(" 字节，字库头写的是 ").append(real.name).append(" · ").append(real.len)
                                        .append(" 字节 —— 对不上，固件会认不出，中文会变「?」；点「⑥ 只重建字库目录」修\n");
                            else sb.append("  ✓ 目录和字库头对得上（").append(real.len).append(" 字节）\n");
                        }
                    }
                } catch (FlashError e) {
                    sb.append(em(e)).append('\n');
                }
                sb.append("语言槽：");
                for (int i = 0; i < FontPack.SLOT_COUNT; i++) {
                    try {
                        byte[] s = dl.cpsReadBig(10, FontPack.slotAddr(i), 4096, 1);
                        if (s == null || s.length < 96) {
                            sb.append("\n  #").append(i).append(" 读不到");
                            continue;
                        }
                        int cnt = FontPack.slotCheck(s);
                        if (cnt < 0) sb.append("\n  #").append(i).append(" 空");
                        else sb.append("\n  #").append(i).append(' ').append(FontPack.slotCode(s))
                                .append(" · ").append(FontPack.slotName(s)).append(" · ").append(cnt).append(" 条");
                    } catch (FlashError e) {
                        sb.append("\n  #").append(i).append(' ').append(em(e));
                    }
                }
            } catch (Throwable t) {
                sb.append("读不了：").append(em(t));
            }
            final String m = sb.toString();
            fontSetOut(m);
            say("字库 / 语言：\n" + m);
        });
    }

    // ---------------------------------------------------------------- RadioFoundry 在线生成

    /** 进「RadioFoundry 在线生成」那一屏（从挑选页点 RadioFoundry 那一行进来）。 */
    void rfOpen() {
        rfScreen = true;
        picking = false;
        tabRfBuild();
    }

    /** 一张能点的选项行：选中的左边是 ○ 变 ●、底色亮一点。 */
    LinearLayout optRow(String title, String desc, boolean on, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(on ? Theme.rowOn() : Theme.row(), 12));
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        TextView dot = text(on ? "●" : "○", on ? Theme.ok() : Theme.sub3(), 16);
        dot.setPadding(0, 0, dp(10), 0);
        row.addView(dot);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(title, on ? Theme.ok() : Theme.txt(), 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);
        if (desc != null && !desc.isEmpty()) {
            TextView d = text(desc, Theme.sub2(), 12);
            d.setPadding(0, dp(3), 0, 0);
            col.addView(d);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(click);
        return row;
    }

    /**
     * RadioFoundry 官方不发现成的 .bin（releases.json 是空的），网页上是点了才当场编。
     * 这一屏走同一个接口：选配置 → 云端编译 → 下回来核一遍 → 存进本机 → 再问一次。
     */
    void tabRfBuild() {
        rfScreen = true;
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);

        LinearLayout top = cardH("RadioFoundry 在线生成",
                "RadioFoundry 官方不发现成的 .bin，它网页上是点了才当场编。这一页走的是同一个接口，不用开网页：\n"
                + "① 选一套配置和电台界面语言；\n"
                + "② 点「开始生成」，服务器编（一般十几秒，排队时可能几分钟）；\n"
                + "③ 编好自动下回来，核字节数和 SHA-256；\n"
                + "④ 再问你一次「就选这个？」，选了回刷写页点「一键刷入」。\n\n"
                + "注意：编出来的固件不带在线升级那一段，只能进更新模式整片刷（关机 → 按住 PTT+SK1 → 开机）。");
        top.addView(button("← 回刷写页", v -> {
            rfScreen = false;
            showTab(1);
        }));
        body.addView(top);

        LinearLayout c1 = cardH("① 选配置",
                "三档就是官网页上那三档，名字一样、开关也一样：\n"
                + "· 完整版：这台机器支持的全打开（80 多项，镜像最大，约 900 KB）；\n"
                + "· 业余版：去掉商用加密和调度那几项（DMR 加密 / AES / TMS / ARS / LRRP / SNMP）；\n"
                + "· 商用版：去掉业余专属（MMDVM 热点、APRS、卫星）。");
        c1.addView(optRow("完整版（推荐，先试这个）", "功能全开，镜像约 900 KB",
                "full".equals(rfVariant), v -> rfPick("full")));
        c1.addView(optRow("业余版", "去掉商用加密与调度", "amateur".equals(rfVariant), v -> rfPick("amateur")));
        c1.addView(optRow("商用版", "去掉热点 / APRS / 卫星", "commercial".equals(rfVariant), v -> rfPick("commercial")));
        body.addView(c1);

        LinearLayout c2 = cardH("② 电台界面语言",
                "中文要一起编字库，镜像会大一点；英文是官方默认，镜像小一点。刷完这两样都在电台的「设置」里还能改。");
        c2.addView(optRow("中文界面", "菜单和信道名显示中文（多带一份字库）", rfZh, v -> {
            if (rfBusy) return;
            rfZh = true;
            tabRfBuild();
        }));
        c2.addView(optRow("英文界面", "官方默认，镜像更小一点", !rfZh, v -> {
            if (rfBusy) return;
            rfZh = false;
            tabRfBuild();
        }));
        body.addView(c2);

        LinearLayout c3 = cardH("③ 生成并选它", null);
        rfOut = text(rfBusy ? "正在生成，别退出这一页…" : "现在选的是：" + RfBuild.variantName(rfVariant)
                + (rfZh ? " · 中文界面" : " · 英文界面"), rfBusy ? Theme.warn() : Theme.sub(), 13);
        rfOut.setPadding(0, dp(10), 0, 0);
        c3.addView(rfOut);
        rfBtn = bigButton(rfBusy ? "正在生成…" : "开始生成（云端编译）", C_GREEN, v -> startRfBuild());
        c3.addView(rfBtn);
        body.addView(c3);
    }

    void rfPick(String variant) {
        if (rfBusy) {
            say("正在编，等这一次完了再换配置");
            return;
        }
        rfVariant = variant;
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putString("rfVariant", variant).apply();
        tabRfBuild();
    }

    void startRfBuild() {
        if (rfBusy) {
            say("还在编，等这一次完了再来");
            return;
        }
        final String variant = rfVariant;
        final boolean zh = rfZh;
        rfBusy = true;
        if (rfOut != null) rfOut.setText("正在把配置交给编译服务器…");
        if (rfBtn != null) rfBtn.setText("正在生成…");
        say("RadioFoundry 在线生成：开始（" + RfBuild.variantName(variant) + (zh ? " · 中文界面" : " · 英文界面")
                + "，共 " + RfBuild.features(variant, zh).length + " 个开关）");
        bg(() -> {
            try {
                RfBuild.Result r = RfBuild.build(RfBuild.features(variant, zh), what -> {
                    if (rfOut != null) rfOut.post(() -> rfOut.setText(what));
                    say("  " + what);
                });
                final String fname = r.fileName(variant, zh);
                try {
                    java.io.File f = new java.io.File(fwDir(), fname);
                    java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                    o.write(r.image);
                    o.close();
                    say("已存 " + fname + "（" + Firmware.pretty(r.image.length) + "）到 " + fwDir().getAbsolutePath());
                } catch (Exception e) {
                    say("存盘失败（不影响这次选中）：" + e.getMessage());
                }
                say("编好了：" + fname + " " + Firmware.pretty(r.image.length) + "，sha256 "
                        + r.sha256.substring(0, 16) + "…");
                final RfBuild.Result res = r;
                runOnUiThread(() -> {
                    rfBusy = false;
                    if (rfBtn != null) rfBtn.setText("重新生成");
                    if (rfOut != null) rfOut.setText("编好了：" + Firmware.pretty(res.image.length) + "，校验通过");
                    pickConfirm(fname, res.image,
                            "RadioFoundry（" + res.version + "）" + (zh ? " · 中文界面" : ""),
                            switchHint(Firmware.identify(res.image)) + "\n这份是按你选的配置现编的，没带在线升级，刷的时候要进更新模式。",
                            () -> {
                                picked = res.image;
                                pickedName = fname;
                                selFw = null;
                                fwChosenByUser = true;
                                autoSwitchTried = true;
                                rfScreen = false;
                                scanLocal();
                                showTab(1);
                                say("已选中：" + fname + "，回下面「一键刷入」才会写");
                            });
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
                say("在线生成失败：" + msg);
                runOnUiThread(() -> {
                    rfBusy = false;
                    if (rfBtn != null) rfBtn.setText("重试");
                    if (rfOut != null) rfOut.setText("失败：" + msg);
                    themed()
                            .setTitle("没编出来")
                            .setMessage("原因：\n" + msg + "\n\n"
                                    + "能做的：\n"
                                    + "· 隔一会儿再点「重试」（服务器排队或忙的时候会拒）；\n"
                                    + "· 换一档配置试试（业余 / 商用），有的开关这一版还不支持；\n"
                                    + "· 实在不行回刷写页，普通版 / 卫星版那几家都能直接下，或者用「本机已有」挑一份别人下好的镜像。")
                            .setPositiveButton("知道了", null)
                            .show();
                });
            }
        });
    }

    /** 挑固件这一屏：内置原厂 / 在线来源 / 手机上已经有的，一层层往下看。 */
    void tabFwPicker(String mode) {
        pickerMode = mode;
        String label, help;
        if ("official".equals(mode)) {
            label = "官方原厂";
            help = "App 自带的那一份，不联网也能刷。刷回去就是宝锋出厂状态（信道和设置都是空的）。";
        } else if ("custom".equals(mode)) {
            label = "自定义 / 直链";
            help = "来源清单里都没有的固件从这儿进：手机上已经有 .bin 就点第一个；拿到的是 http/https 直链（GitHub、群文件、网盘）就粘第二个。选完一样认族、再问你一次。";
        } else if ("local".equals(mode)) {
            label = "本机已有";
            help = "手机上（App 的 firmware 目录）已经下好的固件，点一行就选它；长按一行可以删掉那份镜像。想加新的，回刷写页点「自定义 / 直链」。";
        } else if (pickProject != null) {
            label = pickProject;
            help = "这一家的全部版本都在下面，最新那条排最上面、标着「最新」。\n"
                    + "镜像一个都不预下：点哪一行才下哪个，下完核大小、核 SHA-256、认族，再问你一次「就选这个？」。\n"
                    + "点左上角「← 换一家」回去看别的固件。";
        } else {
            label = "开源固件";
            help = "两层：先在下面点一家固件，进去才列它的版本——一屏只放一家，不会翻半天。\n"
                    + "· HK6B / DM32 中文优化版 / NXDN-P25 会顺手读官方在线清单，出了新版这里自动是最新的；\n"
                    + "· RadioFoundry 官方不发现成镜像，点进去在 App 里选配置、云端编好直接下回来；\n"
                    + "· WaveX 有好几个版本，点进去才把它们列出来；\n"
                    + "· 常刷的那条点行尾 ☆ 置顶，以后在「★ 我的常用」里第一个看到。";
        }

        LinearLayout top = cardH("挑一份固件 · " + label, help);
        hint = text(rman == null ? (rmanLoading ? "在线清单：正在联网取最新版本…" : "在线清单：还没取")
                        : (rmanNote.isEmpty() ? "在线清单：已读内置那份" : "在线清单：" + rmanNote),
                Theme.sub2(), 12);
        hint.setPadding(0, dp(8), 0, 0);
        top.addView(hint);
        if ("open".equals(mode) && pickProject != null) {
            top.addView(button("← 换一家固件", v -> {
                pickProject = null;
                body.removeAllViews();
                tabFwPicker("open");
            }));
        } else {
            top.addView(button("← 回刷写页", v -> {
                picking = false;
                showTab(1);
            }));
        }
        body.addView(top);

        if ("official".equals(mode)) {
            LinearLayout c = cardH("App 自带（不用联网）", null);
            for (Firmware.Entry e : Firmware.CATALOG) c.addView(fwRow(e, e.id.equals(selFw) && picked == null));
            body.addView(c);
        } else if ("custom".equals(mode)) {
            LinearLayout cus = cardH("从手机挑 / 粘直链",
                    "别人给的、自己编的、群文件里的都从这儿进。手机上已经有这个 .bin 就点第一个；拿到的是 http/https 直链就粘第二个。");
            Button pk = bigButton("① 从手机里挑一个 .bin", C_GREEN, v -> pickFile());
            pk.setTextSize(16);
            cus.addView(pk);
            cus.addView(sectionTitle("② 或者粘一个直链"));
            EditText cl = field("https://…/xxx.bin（.zip 也行）", "");
            cus.addView(cl);
            cus.addView(button("下这个地址", v -> downloadFromField(cl)));
            body.addView(cus);
        } else if ("local".equals(mode)) {
            LinearLayout c = cardH("已经下好的固件", "App 的 firmware 目录里的 .bin，点一行就选它；长按一行删掉它（只删手机上的文件，电台不碰）。"
                    + "\n要清一堆旧的，点下面那颗「多选删除」。");
            localInto(c);
            if (localFws != null && !localFws.isEmpty()) {
                c.addView(bigButton("多选删除镜像（" + localFws.size() + " 份）", C_RED, v -> {
                    final java.util.List<File> fs = new java.util.ArrayList<>(localFws);
                    multiDelete("多选删掉镜像", fs, false, () -> {
                        body.removeAllViews();
                        tabFwPicker("local");
                    });
                }));
            }
            body.addView(c);
        } else {
            if (pickProject == null) projectListInto();
            else projectInto(pickProject);
        }
    }

    /** 挑固件一级：六家的固定顺序（常刷的在前，没列到的按清单里的先后补在后面）。 */
    static final String[] PROJECT_ORDER = {"HK6B", "RadioFoundry（官方安装页）", "OpenDMR（整包发行版）",
            "DM32 中文优化版（BI1BIF）", "NXDN-P25-DM32", "WaveX"};

    /** 清单里的「条」：一条 = 一家的一个固件（含它的所有版本）。 */
    java.util.List<java.util.List<Remote.Item>> allLines() {
        if (rman == null) return new java.util.ArrayList<>();
        return versionLines(rman.items);
    }

    java.util.List<java.util.List<Remote.Item>> linesOf(String project) {
        java.util.List<java.util.List<Remote.Item>> out = new java.util.ArrayList<>();
        for (java.util.List<Remote.Item> ln : allLines())
            if (groupOf(ln.get(0)).equals(project)) out.add(ln);
        return out;
    }

    /** 一级：只放「选哪一家」，四五个大行，点进去再看版本。 */
    void projectListInto() {
        java.util.List<java.util.List<Remote.Item>> lines = allLines();
        if (lines.isEmpty()) {
            LinearLayout c = card("各家固件", rmanLoading ? "正在联网取各家最新版本号……" : "清单还没拉下来。");
            c.addView(button("重新联网取一次", v -> {
                rmanAt = 0;
                onlineRefresh();
                body.postDelayed(this::refreshFlash, 1600);
            }));
            body.addView(c);
            if (rman == null) loadManifest(false);
            return;
        }

        int pinLines = 0, pinVers = 0;
        for (java.util.List<Remote.Item> ln : lines) {
            if (linePinned(ln)) {
                pinLines++;
                pinVers += ln.size();
            }
        }
        if (pinLines > 0) {
            body.addView(sectionTitle("★ 我的常用"));
            body.addView(listRow("常用固件", pinLines + " 条 · " + pinVers + " 个版本", v -> {
                pickProject = "★";
                body.removeAllViews();
                tabFwPicker("open");
            }));
        }

        body.addView(sectionTitle("选一家固件"));
        java.util.LinkedHashSet<String> order = new java.util.LinkedHashSet<>();
        for (String p : PROJECT_ORDER) if (!linesOf(p).isEmpty()) order.add(p);
        for (java.util.List<Remote.Item> ln : lines) order.add(groupOf(ln.get(0)));

        for (final String p : order) {
            java.util.List<java.util.List<Remote.Item>> mine = linesOf(p);
            int vers = 0;
            for (java.util.List<Remote.Item> ln : mine) vers += ln.size();
            Remote.Item newest = mine.isEmpty() ? null : mine.get(0).get(0);
            StringBuilder sub = new StringBuilder();
            sub.append(mine.size()).append(" 条 · ").append(vers).append(" 个版本");
            if (newest != null && !newest.version.isEmpty()) sub.append(" · 最新 ").append(newest.version);
            if ("RadioFoundry（官方安装页）".equals(p)) sub.append(" · 云端编译，不发现成镜像");
            body.addView(listRow(p, sub.toString(), v -> {
                pickProject = p;
                body.removeAllViews();
                tabFwPicker("open");
            }));
        }
        body.addView(text("点一家进去才列版本；镜像不预下，点哪一行才下哪个。", Theme.sub2(), 12));
    }

    /** 二级：这一家的全部版本（新的在上，带「最新」徽章），点哪行下哪个。 */
    void projectInto(String p) {
        boolean all = "★".equals(p);
        java.util.List<java.util.List<Remote.Item>> mine = new java.util.ArrayList<>();
        for (java.util.List<Remote.Item> ln : allLines())
            if (all ? linePinned(ln) : groupOf(ln.get(0)).equals(p)) {
                // 中文优化版的卫星版不再单独列一行：它在「选模式」里当一档
                if (!"zh-satellite".equals(ln.get(0).id) && !"zh-sat".equals(ln.get(0).line)) mine.add(ln);
            }

        if (mine.isEmpty()) {
            body.addView(text("这一家暂时没有条目。", Theme.sub2(), 13));
            return;
        }
        boolean multi = mine.size() > 1;
        for (java.util.List<Remote.Item> ln : mine) {
            if (multi) body.addView(sectionTitle(lineLabel(ln)));
            for (int i = 0; i < ln.size(); i++) body.addView(versionRow(ln.get(i), i == 0));
        }
        body.addView(text("旧版同样要点行下载；下完会核大小和 SHA-256，再问你一次。", Theme.sub2(), 12));
    }

    /** 同一家的两条线（中文版的普通版 / 卫星版）分开标一下。 */
    static String lineLabel(java.util.List<Remote.Item> line) {
        Remote.Item h = line.get(0);
        String l = h.line == null ? "" : h.line;
        if ("zh".equals(l)) return "普通版";
        if ("zh-sat".equals(l)) return "卫星版";
        if (h.name.contains("卫星")) return "卫星版";
        return h.name;
    }

    /** 一行版本的「更新了什么」：默认两行摘要 + 「展开全部」，点这一小块不会触发下载。 */
    void noteBlock(LinearLayout row, final String note) { noteBlock(row, null, note); }

    void noteBlock(LinearLayout row, String tag, final String note) {
        if (note == null || note.isEmpty()) return;
        if (tag != null && !tag.isEmpty()) {
            TextView h = text(tag, Theme.sub3(), 11);
            h.setPadding(0, dp(7), 0, 0);
            row.addView(h);
        }
        final TextView n = text(note, Theme.sub(), 12);
        n.setPadding(0, dp(5), 0, 0);
        n.setMaxLines(2);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(n);
        if (note.length() <= 70) return;
        final TextView more = text("展开全部 ▾", Theme.acc(), 12);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(12), dp(7), dp(12), dp(7));
        more.setBackground(round(Theme.inner(), 10));
        more.setOnClickListener(v -> {
            boolean open = n.getMaxLines() == 2;
            n.setMaxLines(open ? 200 : 2);
            n.setEllipsize(open ? null : android.text.TextUtils.TruncateAt.END);
            more.setText(open ? "收起 ▴" : "展开全部 ▾");
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(6);
        row.addView(more, mlp);
        // 量完之后真要是两行装得下，就把这行链接撤了
        n.post(() -> {
            android.text.Layout lay = n.getLayout();
            if (lay == null || n.getMaxLines() != 2) return;
            int last = lay.getLineCount() - 1;
            boolean cut = last >= 0 && lay.getEllipsisCount(last) > 0;
            if (!cut) more.setVisibility(View.GONE);
        });
    }

    /** 二级里的一行版本：版本号 + 「最新」徽章 + ☆ 置顶 + 日期 / 大小 / 已下载。 */
    LinearLayout versionRow(final Remote.Item it, boolean newest) {
        final boolean isRf = "radiofoundry".equals(it.family);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(round(newest ? Theme.row() : Theme.zebra(), 12));
        row.setPadding(dp(14), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(head);

        TextView name = text(it.version.isEmpty() ? it.name : it.version, Theme.txt(), 16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (newest) {
            TextView badge = text("最新", Theme.ok(), 11);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(8), dp(2), dp(8), dp(2));
            badge.setBackground(round(Theme.okBg(), 9));
            head.addView(badge);
        }
        final boolean on = isPinned(it.id);
        TextView star = text(on ? "★" : "☆", on ? Theme.star() : Theme.sub3(), 17);
        star.setPadding(dp(12), 0, 0, 0);
        star.setOnClickListener(v -> togglePin(it));
        head.addView(star);

        StringBuilder meta = new StringBuilder();
        if (!it.date.isEmpty()) meta.append(it.date).append(" · ");
        if (it.bytes > 0) meta.append(Firmware.pretty((int) Math.min(Integer.MAX_VALUE, it.bytes)));
        else meta.append("大小未知");
        if ("zip".equals(it.kind)) meta.append(" · 压缩包");
        if (hasLocal(it)) meta.append(" · 已下载");
        if (isRf) meta.setLength(0);
        TextView m = text(isRf ? "官方不发现成镜像 · 选配置后云端编好直接下回来" : meta.toString(), Theme.sub2(), 12);
        m.setPadding(0, dp(4), 0, 0);
        row.addView(m);

        if (newest) {
            noteBlock(row, it.note);
            if (it.changes == null || it.changes.isEmpty()) {
                TextView z = text("作者没写这一版改了什么（这一版只放了固件包）", Theme.sub3(), 11);
                z.setPadding(0, dp(6), 0, 0);
                row.addView(z);
            } else {
                noteBlock(row, "作者写的这一版改了什么", it.changes);
            }
        }
        if (newest && it.note != null && it.note.contains("更新模式")) {
            TextView w = text("注意：这份要关机进更新模式（按住 PTT+SK1 再开机）才能刷", Theme.redTx(), 12);
            w.setPadding(0, dp(7), 0, 0);
            row.addView(w);
        }
        if (!newest) {
            if (it.changes == null || it.changes.isEmpty()) {
                TextView z = text("作者没写这一版改了什么（他只发了固件包）", Theme.sub3(), 11);
                z.setPadding(0, dp(5), 0, 0);
                row.addView(z);
            }
            noteBlock(row, it.changes);
            TextView o = text("旧版本 · 点了才开始下载", Theme.warn(), 11);
            o.setPadding(0, dp(5), 0, 0);
            row.addView(o);
        }
        row.setOnClickListener(v -> {
            if ("zh".equals(it.family)) {
                say("DM32 中文优化版：进「选模式下载」，普通版 / 卫星版在那儿挑");
                zhOpen("zh-sat".equals(it.line) ? ZhBuild.MODE_SAT : ZhBuild.MODE_NORMAL);
                return;
            }
            if (isRf) {
                say("RadioFoundry 官方只给网页、不发现成镜像：进 App 内的在线生成，编好直接刷");
                rfOpen();
            } else grabRemote(it);
        });
        return row;
    }
    /** 清单里一条属于哪一家：挑选页按这个分组显示，别把几家的版本混成一长串。 */
    static String groupOf(Remote.Item it) {
        String f = it.family == null ? "" : it.family;
        if ("hk6b".equals(f)) return "HK6B";
        if ("radiofoundry".equals(f)) return "RadioFoundry（官方安装页）";
        if ("opendmr".equals(f)) return "OpenDMR（整包发行版）";
        if ("zh".equals(f)) return "DM32 中文优化版（BI1BIF）";
        if ("nxdn".equals(f)) return "NXDN-P25-DM32";
        if ("wavex".equals(f)) return "WaveX";
        if ("mayhem".equals(f)) return "DM32Mayhem（SarahRose）";
        return it.name;
    }

    void remoteInto(LinearLayout c) {
        if (rman == null) {
            c.addView(text(rmanLoading ? "正在拉清单……" : "还没拉清单，先只列内置那几条。", Theme.sub2(), 12));
            loadManifest(false);
        } else {
            c.addView(text("清单更新于 " + (rman.updated.isEmpty() ? "未标" : rman.updated)
                    + "，共 " + rman.items.size() + " 条" + (manifestUrl.trim().isEmpty() ? "（APK 内置）" : "（自定义地址）")
                    + (rman.live > 0 ? " · " + rman.live + " 家已在线取到最新" : ""),
                    Theme.sub2(), 11));
            // 先把清单切成「一条 = 一家的一种固件 + 它的若干旧版」，再决定这条摆哪儿：
            // 家里人点过 ☆ 的整条进最上面的常用段，其余按来源分组。
            java.util.List<java.util.List<Remote.Item>> lines = versionLines(rman.items);

            String last = null;
            for (java.util.List<Remote.Item> ln : lines) {
                if (!linePinned(ln)) continue;
                if (!"★ 我的常用（置顶）".equals(last)) {
                    c.addView(sectionTitle("★ 我的常用（置顶）"));
                    last = "★ 我的常用（置顶）";
                }
                c.addView(remoteRow(ln.get(0), ln.size() > 1 ? ln.subList(1, ln.size()) : null));
            }
            last = null;   // 置顶段后面重新开分组标题
            for (java.util.List<Remote.Item> ln : lines) {
                if (linePinned(ln)) continue;
                String g = groupOf(ln.get(0));
                if (!g.equals(last)) {
                    c.addView(sectionTitle(g));
                    last = g;
                }
                c.addView(remoteRow(ln.get(0), ln.size() > 1 ? ln.subList(1, ln.size()) : null));
            }
        }
    }


    /** 把清单切成「条」：同一条里的就是同一家的同一个固件的不同版本（清单里最新的在前）。 */
    static java.util.List<java.util.List<Remote.Item>> versionLines(java.util.List<Remote.Item> items) {
        java.util.List<java.util.List<Remote.Item>> out = new java.util.ArrayList<>();
        for (Remote.Item it : items) {
            if (!out.isEmpty()) {
                java.util.List<Remote.Item> lastLine = out.get(out.size() - 1);
                if (sameVersionLine(lastLine.get(0), it)) {
                    lastLine.add(it);
                    continue;
                }
            }
            java.util.List<Remote.Item> ln = new java.util.ArrayList<>();
            ln.add(it);
            out.add(ln);
        }
        return out;
    }

    /** 这一条里有任何一个版本被 ☆ 置顶，整条都算常用（免得置顶了 1.6，分组里却冒出 1.5 当“最新”）。 */
    boolean linePinned(java.util.List<Remote.Item> line) {
        for (Remote.Item it : line) if (isPinned(it.id)) return true;
        return false;
    }

    /**
     * 同一家、同一种（都是 bin / 都是 zip）算「同一条的多个版本」：list 里只摆最新那条，
     * 旧版本收进这一行的「还有 N 个旧版」，点那一行才展开——不让 WaveX 的三四个版本把整页撑长。
     */
    static boolean sameVersionLine(Remote.Item a, Remote.Item b) {
        if (!groupOf(a).equals(groupOf(b))) return false;
        String la = a.line == null ? "" : a.line, lb = b.line == null ? "" : b.line;
        if (!la.isEmpty() || !lb.isEmpty()) {
            // 同一家也可能有两条独立的线（中文优化版的普通版 / 卫星版），线不同就不合并。
            return la.equals(lb) && ("bin".equals(a.kind) || "zip".equals(a.kind)) && a.kind.equals(b.kind);
        }
        if (a.kind == null || !a.kind.equals(b.kind)) return false;
        boolean binary = "bin".equals(a.kind) || "zip".equals(a.kind);
        if (binary) return true;
        return (a.page == null ? "" : a.page).equals(b.page == null ? "" : b.page);
    }

    /** 输入框里的地址 → 下载（刷写页那张卡和挑选页的「自定义固件」共用）。 */
    void downloadFromField(EditText link) {
        String u = link.getText().toString().trim();
        if (u.isEmpty()) {
            say("先粘一个地址：http 或 https 开头的");
            return;
        }
        if (!u.toLowerCase().startsWith("http")) {
            say("地址要 http / https 开头的");
            return;
        }
        grabUrl(u, null);
    }

    /** 手上有直链就粘这儿：放在刷写页最后，谁的地址都行，下完自动认族。 */
    void directLinkCard() {
        LinearLayout c = cardH("有直链？粘这儿直接下",
                "GitHub、群文件、网盘给的直链都能用：http / https 开头，指向 .bin 或 .zip。"
                        + "下完自动认族、核一遍，再问你一次才换上。不用开网页、不用先去下载管理器。");
        EditText link = field("https://…/xxx.bin（.zip 也行）", "");
        c.addView(link);
        c.addView(button("下这个地址", v -> downloadFromField(link)));
        body.addView(c);
    }

    /** 进阶：换清单地址（放在「高级」页）。清单是刷写页「① 固件选择」里那些条目的来源。 */
    void manifestCard() {
        LinearLayout c = cardH("进阶：换清单地址",
                "平时不用管。刷写页「① 固件选择」里列的那些，都来自下面这份清单；手上有固件直链的话，去刷写页最下面那格粘就行。");
        c.addView(sectionTitle("清单地址"));
        c.addView(button("刷新清单", v -> loadManifest(true)));
        EditText u = field("清单地址（留空用 APK 内置的那份）", manifestUrl);
        c.addView(u);
        c.addView(button("保存地址并重拉", v -> {
            manifestUrl = u.getText().toString().trim();
            getSharedPreferences("dm32", MODE_PRIVATE).edit().putString("manifestUrl", manifestUrl).apply();
            rman = null;
            loadManifest(true);
        }));
        body.addView(c);
    }

    LinearLayout remoteRow(Remote.Item it) {
        return remoteRow(it, null);
    }

    /** older 不为空时，这一行底下多一条「还有 N 个旧版」，点它才展开挑版本。 */
    LinearLayout remoteRow(Remote.Item it, java.util.List<Remote.Item> older) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundColor(Theme.row());
        row.setPadding(dp(13), dp(9), dp(13), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);

        String head = it.name + (it.version.isEmpty() ? "" : " " + it.version);
        boolean isPage = "page".equals(it.kind);
        boolean isManual = "manual".equals(it.kind);
        boolean isRf = "radiofoundry".equals(it.family);                  // 官方只给网页当场编，走 App 内的编译入口
        boolean opensPage = !isRf && (isPage || (isManual && !it.page.isEmpty()));   // 没有直链的一律开官方网页，让人在页里自己下
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text((isRf ? "⚙ " : opensPage ? "↗ " : isManual ? "✋ " : hasLocal(it) ? "↓ " : "☁ ") + head, Theme.txt(), 16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean lineOn = isPinned(it.id);
        if (older != null) for (Remote.Item o : older) if (isPinned(o.id)) lineOn = true;
        TextView star = text(lineOn ? "★ 已置顶" : "☆ 置顶", lineOn ? Theme.star() : Theme.sub3(), 13);
        star.setPadding(dp(10), dp(2), 0, dp(2));
        final boolean on0 = lineOn;
        star.setOnClickListener(v -> togglePinLine(it, older, on0));
        line.addView(star);
        row.addView(line);

        String meta = (it.date.isEmpty() ? "" : it.date + " · ")
                + (it.live ? "在线清单 · 直接下（不用开网页） · " : "")
                + (isRf ? "在 App 里选配置 → 云端编译 → 直接刷（不用开网页）"
                        : "zh".equals(it.family) ? "在 App 里选普通版 / 卫星版 → 直接下（不用开网页）"
                        : isPage ? "官方网页（在手机里打开）"
                        : isManual ? "没有直链 · 开官方页手动下载"
                        : (it.bytes > 0 ? Firmware.pretty((int) Math.min(Integer.MAX_VALUE, it.bytes)) : "大小未知"))
                + ("zip".equals(it.kind) ? " · 压缩包" : "")
                + (hasLocal(it) ? " · 已下载" : "");
        TextView m = text(meta, Theme.sub2(), 12);
        m.setPadding(dp(20), dp(4), 0, 0);
        row.addView(m);
        if (!it.note.isEmpty()) {
            TextView n = text(it.note, Theme.sub(), 12);
            n.setPadding(dp(20), dp(4), 0, 0);
            row.addView(n);
        }
        // 既有直链、又有官方页的（HK6B、中文优化、NXDN、WaveX 都这样）：给一条看页的入口，
        // 想先看版本说明/校验值再去下载的人有地方点。
        if (!isRf && !it.page.isEmpty() && !it.url.isEmpty()) {
            TextView pv = text("↗ 先看官方页（版本说明、校验值）", Theme.acc(), 12);
            pv.setPadding(dp(20), dp(8), 0, 2);
            row.addView(pv);
            pv.setOnClickListener(v -> openFwPage(it));
        }
        if (isRf) {
            TextView pv = text("↗ 想自己编的话，开官方网页", Theme.acc(), 12);
            pv.setPadding(dp(20), dp(8), 0, 2);
            row.addView(pv);
            pv.setOnClickListener(v -> openFwPage(it));
        }
        if (older != null && !older.isEmpty()) {
            StringBuilder vs = new StringBuilder();
            for (int i = 0; i < older.size() && i < 2; i++) {
                vs.append(vs.length() == 0 ? "" : " / ").append(older.get(i).version);
            }
            if (older.size() > 2) vs.append(" 等 ").append(older.size() + 1).append(" 个版本");
            Button ov = bigButton("挑旧版本：" + vs, C_GREY, v -> versionDialog(it, older));
            ov.setTextSize(15);
            ov.setTypeface(Typeface.DEFAULT);
            ov.setTextColor(Theme.warn());
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = dp(12);
            ov.setLayoutParams(olp);
            row.addView(ov);
        }
        row.setOnClickListener(v -> {
            if ("zh".equals(it.family)) {
                say("DM32 中文优化版：进「选模式下载」，普通版 / 卫星版在那儿挑");
                zhOpen("zh-sat".equals(it.line) ? ZhBuild.MODE_SAT : ZhBuild.MODE_NORMAL);
                return;
            }
            if (isRf) {
                say("RadioFoundry 官方只给网页、不发现成镜像：进 App 内的在线生成，编好直接刷");
                rfOpen();
            } else if (opensPage) openFwPage(it);
            else if (isManual) {
                say("这一份没有公开直链：先把 .bin 下到手机上，然后在弹出来的选择器里挑它");
                hint.post(() -> hint.setText("挑一个 .bin：选好了会自动认族、再问你一次"));
                pickFile();
            } else grabRemote(it);
        });
        return row;
    }

    /** 点「还有 N 个旧版」才展开：一行一个版本，点了就照那条去下/去选。 */
    void versionDialog(Remote.Item head, java.util.List<Remote.Item> older) {
        final java.util.List<Remote.Item> all = new java.util.ArrayList<>();
        all.add(head);
        all.addAll(older);
        String[] labels = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Remote.Item o = all.get(i);
            labels[i] = o.version + (i == 0 ? "（最新）" : "")
                    + (o.date.isEmpty() ? "" : "  ·  " + o.date)
                    + (o.bytes > 0 ? "  ·  " + Firmware.pretty((int) Math.min(Integer.MAX_VALUE, o.bytes)) : "")
                    + (hasLocal(o) ? "  ·  已下载" : "");
        }
        themed()
                .setTitle("挑 " + head.name + " 的版本（点了才开始下载）")
                .setItems(labels, (d, w) -> grabRemote(all.get(w)))
                .setNegativeButton("取消", null)
                .show();
    }

    void grabRemote(Remote.Item it) {
        bg(() -> {
            File f = new File(fwDir(), it.fileName());
            try {
                byte[] image;
                if (f.isFile() && f.length() > 0) {
                    byte[] cached = readAll(f);
                    String idl = Firmware.identify(cached) == null ? "" : Firmware.identify(cached).label;
                    say("本地已有 " + f.getName() + "（" + Firmware.pretty(cached.length) + "）" + (idl.isEmpty() ? "" : "，" + idl));
                    image = cached;
                } else {
                    say("开始下载 " + it.name + " " + it.version + " → " + f.getName());
                    image = Remote.imageOf(it, (got, total, what) -> {
                        String s2 = what + (total > 0 ? "  " + (got * 100 / total) + "%" : "  " + Firmware.pretty(got));
                        hint.post(() -> hint.setText(s2));
                        if (got % (256 * 1024) < 16384) say("  " + s2);
                    });
                    Firmware.Ident id = Firmware.identify(image);
                    if (id == null) {
                        say("下载的镜像认不出是哪一族，先存着不刷：" + f.getName());
                    } else if (!id.key.equals(it.family) && !it.family.isEmpty()) {
                        say("提示：清单说这是「" + it.family + "」，但镜像认成「" + id.label + "」");
                    }
                    java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                    o.write(image);
                    o.close();
                    say("已存 " + f.getName() + "（" + Firmware.pretty(image.length) + "），sha256 " + Remote.sha256(image).substring(0, 16) + "…");
                    save("固件备份_" + f.getName(), image);
                }
                final byte[] img = image;
                final String fname = f.getName();
                runOnUiThread(() -> {
                    Firmware.Ident id = Firmware.identify(img);
                    pickConfirm(fname, img, id == null ? null : id.label,
                            switchHint(id), () -> {
                                picked = img;
                                pickedName = fname;
                                selFw = null;
                                fwChosenByUser = true;
                                autoSwitchTried = true;
                                scanLocal();
                                showTab(1);
                                say("已选中：" + fname + "，回下面「一键刷入」才会写");
                            });
                });
            } catch (Exception e) {
                say("下载/校验失败：" + e.getMessage());
                hint.post(() -> hint.setText("下载/校验失败：" + e.getMessage()));
            }
        });
    }

    // ---------------------------------------------------------------- 网页发布页 / 直链

    /** 从 URL 取个能当文件名用的名字。 */
    static String nameOfUrl(String url) {
        String p = url == null ? "" : url;
        int q = p.indexOf('?');
        if (q > 0) p = p.substring(0, q);
        int s = p.lastIndexOf('/');
        String n = s < 0 ? p : p.substring(s + 1);
        if (n.isEmpty()) n = "firmware.bin";
        n = n.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!n.toLowerCase().endsWith(".bin")) {
            int dot = n.lastIndexOf('.');
            if (dot > 0 && n.length() - dot <= 6) n = n.substring(0, dot);
            n = n + ".bin";
        }
        return n;
    }

    /** 像不像一个固件文件链接（页里点到的、下载器收到的都拿这个判）。 */
    static boolean isFwLink(String u) {
        if (u == null) return false;
        String l = u.toLowerCase();
        if (l.startsWith("mailto:") || l.startsWith("javascript:")) return false;
        int q = l.indexOf('?');
        if (q > 0) l = l.substring(0, q);
        return l.endsWith(".bin") || l.endsWith(".zip") || l.endsWith(".dfu") || l.endsWith(".img");
    }

    /**
     * 官方只给网页（RadioFoundry 那种网页安装器）时走这条：把那一页原样开到手机上，
     * 让人看版本、看说明；页里点到 .bin/.zip 就由 App 接过来下载。
     */

    void openFwPage(Remote.Item it) {
        final String url = it.page.isEmpty() ? it.url : it.page;
        if (url.isEmpty()) {
            say("这条没有网页地址");
            return;
        }
        if (port != null) {
            themed()
                    .setTitle("网页要自己占那条线")
                    .setMessage("网页刷机是浏览器直接连电台，它得独占串口。\n"
                            + "本 App 现在还连着电台（" + cable + "），你到网页里点「连接」会找不到设备。\n\n"
                            + "只想看说明、下固件：直接打开就行，不影响；真要网页里刷，先把线插电脑上刷最省事——"
                            + "本 App 里点「一键刷入」也能刷，不用退出去。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("直接打开", (d2, w) -> openFwPageNow(it, url))
                    .show();
            return;
        }
        openFwPageNow(it, url);
    }

    void openFwPageNow(Remote.Item it, final String url) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Theme.inner());
        box.setPadding(dp(10), dp(8), dp(10), dp(8));

        TextView top = text("这是官方那页（" + (it.name.isEmpty() ? "网页" : it.name) + "）。页里的 .bin / .zip 链接点一下，App 会接过来下载、认出是哪一族，再问你一次。手机上的网页写不了串口，真正刷还是这里刷。", Theme.sub2(), 11);
        box.addView(top);

        android.webkit.WebView w = new android.webkit.WebView(this);
        android.webkit.WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setUseWideViewPort(true);
        st.setLoadWithOverviewMode(true);
        st.setBuiltInZoomControls(true);
        st.setDisplayZoomControls(false);
        st.setAllowFileAccess(false);
        w.setBackgroundColor(Theme.inner());
        w.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(android.webkit.WebView v, String u) {
                if (isFwLink(u)) {
                    grabUrl(u, null);
                    return true;
                }
                return false;
            }
        });
        w.setDownloadListener((u, ua, cd, mime, len) -> grabUrl(u, null));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        wlp.topMargin = dp(6);
        box.addView(w, wlp);

        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(box);
        d.setOnDismissListener(x -> {
            try {
                w.stopLoading();
                w.destroy();
            } catch (Throwable ignored) {
            }
        });

        // 只留一颗关闭：网页页里的按钮已经够多了，底部再放两颗容易点错
        Button close = button("关掉这一页，回去选固件", v -> d.dismiss());
        close.setTextSize(16);
        box.addView(close);

        d.show();
        android.view.Window win = d.getWindow();
        if (win != null) {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            win.setBackgroundDrawable(round(Theme.card(), 16));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (dm.heightPixels * 0.88));
        }
        say("打开网页：" + url);
        w.loadUrl(url);
    }

    /** 网页里点到的、或手粘的直链：下载 →（是包就解）→ 存进 firmware → 同一个二次确认。 */
    void grabUrl(String url, String nameHint) {
        final String u = url;
        bg(() -> {
            try {
                say("开始下载 " + u);
                byte[] raw = Remote.fetch(u, (got, total, what) -> {
                    String s2 = what + (total > 0 ? "  " + (got * 100 / total) + "%" : "  " + Firmware.pretty(got));
                    hint.post(() -> hint.setText(s2));
                });
                say("下到 " + Firmware.pretty(raw.length) + "，sha256 " + Remote.sha256(raw).substring(0, 16) + "…");
                byte[] image = raw;
                String low = u.toLowerCase();
                int q = low.indexOf('?');
                if (q > 0) low = low.substring(0, q);
                if (low.endsWith(".zip")) {
                    say("这是压缩包，从里面取 .bin");
                    image = Remote.unzipImage(raw, "", null);
                    say("取出镜像 " + Firmware.pretty(image.length));
                }
                storeAndConfirm(nameHint != null && !nameHint.isEmpty() ? nameHint : nameOfUrl(u), image, "从网页下下来的");
            } catch (Exception e) {
                say("下载失败：" + e.getMessage());
                hint.post(() -> hint.setText("下载失败：" + e.getMessage()));
            }
        });
    }

    /** 把一份镜像落进 firmware 目录，再弹「就选这个？」。四条下载路共用这一处。 */
    void storeAndConfirm(String fname, byte[] image, String how) {
        try {
            File f = new File(fwDir(), fname);
            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
            o.write(image);
            o.close();
            save("固件备份_" + f.getName(), image);
            final String fn = f.getName();
            final byte[] img = image;
            final String sum = Remote.sha256(image).substring(0, 16) + "…";
            runOnUiThread(() -> {
                Firmware.Ident id = Firmware.identify(img);
                String note = (how == null ? "" : how + "，") + "已存进 firmware。sha256 " + sum;
                String base = switchHint(id);
                pickConfirm(fn, img, id == null ? null : id.label,
                        (base == null ? "" : base + "\n") + note, () -> {
                            picked = img;
                            pickedName = fn;
                            selFw = null;
                            fwChosenByUser = true;
                            autoSwitchTried = true;
                            markedScanned = false;
                            markedLocal = null;
                            scanLocal();
                            showTab(1);
                            say("已选中：" + fn + "，回下面「一键刷入」才会写");
                        });
            });
        } catch (Exception e) {
            say("存不下来：" + e.getMessage());
        }
    }

    /** 一次读进内存的上限：整片最大 32 MB，再大就不是固件，别把内存撑爆。 */
    static final long READ_MAX = 32L * 1024 * 1024;

    byte[] readAll(File f) throws java.io.IOException {
        long len = f.length();
        if (len > READ_MAX) {
            throw new java.io.IOException("这个文件 " + Firmware.pretty((int) Math.min(len, Integer.MAX_VALUE))
                    + "，比 32 MB 还大，不像是固件（多半选错了）。");
        }
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] b = new byte[(int) len];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return b;
        } finally {
            in.close();
        }
    }

    /** 本地已下载的镜像，直接铺进选固件那张卡里。 */
    void localInto(LinearLayout c) {
        scanLocal();
        if (localFws == null || localFws.isEmpty()) {
            c.addView(text("firmware 目录里还没有镜像。用上面「从手机里选」挑一个，或下面在线下载一份。", Theme.sub2(), 12));
            return;
        }
        for (File f : localFws) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(14), dp(10), dp(12), dp(10));
            row.setBackground(round(Theme.row(), 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            row.setLayoutParams(lp);
            final byte[] data;
            String fam;
            try {
                data = readAll(f);
                Firmware.Ident id = Firmware.identify(data);
                fam = id == null ? "认不出族" : id.label;
            } catch (Exception e) {
                row.addView(text(f.getName() + "（读不了）", Theme.warn(), 14));
                c.addView(row);
                continue;
            }
            row.addView(text(f.getName(), Theme.txt(), 14));
            row.addView(text(Firmware.pretty(data.length) + " · " + fam, Theme.sub2(), 11));
            final String family = fam;
            row.setOnClickListener(v -> pickConfirm(f.getName(), data, family,
                    switchHint(Firmware.identify(data)), () -> {
                        picked = data;
                        pickedName = f.getName();
                        selFw = null;
                        fwChosenByUser = true;
                        autoSwitchTried = true;
                        say("已选中本地镜像：" + f.getName());
                        showTab(1);
                    }));
            // 长按删掉这份镜像：本机固件越攒越多，占地方又碍事；删的只是手机上的文件
            final File lf = f;
            row.setOnLongClickListener(v -> {
                delLocalFw(lf);
                return true;
            });
            c.addView(row);
        }
    }

    /** 删掉 firmware 目录里的一份镜像。只动手机上的文件，电台一点不碰。 */
    void delLocalFw(final File f) {
        themed()
                .setTitle("删掉这份镜像？")
                .setMessage("文件：" + f.getName() + "\n大小：" + Firmware.pretty((int) f.length())
                        + "\n\n以后再刷它得重新下。电台里的固件和信道都不受影响。")
                .setNegativeButton("算了", null)
                .setPositiveButton("删除", (d, w) -> {
                    boolean ok = f.delete();
                    say((ok ? "删了本地镜像：" : "删不掉：") + f.getName());
                    if (!ok) {
                        lockEnd("删不掉", "文件删不动", "可能被系统占着，过一会儿再试。", false, null);
                        return;
                    }
                    scanLocal();
                    body.removeAllViews();
                    tabFwPicker("local");
                })
                .show();
    }

    void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        startActivityForResult(Intent.createChooser(i, "选固件 .bin"), 1001);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1003) {
            if (res == RESULT_OK && data != null && data.getData() != null) loadArtImage(data.getData());
            else say("没选图，保持原样");
            return;
        }
        if ((req == 1004 || req == 1005) && res == RESULT_OK && data != null && data.getData() != null) {
            final boolean font = req == 1004;
            final Uri fu = data.getData();
            bg(() -> {
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(fu);
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    in.close();
                    byte[] raw = o.toByteArray();
                    say((font ? "字库" : "语言") + "文件读进来了：" + Firmware.pretty(raw.length));
                    // 挑进来的文件先核一遍头，对就顺手存进手机（files/fonts），下次「②/③」不用联网
                    try {
                        if (font) {
                            FontPack.parseFnt(raw);
                            fontKeep("cjk.bin", raw);
                        } else {
                            FontPack.parseLang(new String(raw, "UTF-8"));
                            fontKeep("zh.json", raw);
                        }
                    } catch (Throwable ig) {
                        say("这份头不对，没存进手机（写入那边会再说原因）");
                    }
                    fontWrite(font ? "font" : "lang", raw);
                } catch (Throwable t) {
                    final String msg = em(t);
                    say("读文件失败：" + msg);
                    runOnUiThread(() -> lockEnd("字库", "文件读不进来", msg, false, null));
                }
            });
            return;
        }
        if (req == REQ_BK_DIR) {
            if (res != RESULT_OK || data == null || data.getData() == null) {
                say("没换目录，保持：" + bkWhere());
                final Runnable g0 = askReopenGo;
                final String w0 = askReopenWhat;
                askReopenGo = null;
                askReopenWhat = "";
                if (g0 != null) showSaveAsk(w0, g0);
                return;
            }
            Uri tu = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tu,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Throwable ignored) { }
            bkTreeUri = tu.toString();
            bkTreeName = treeName(tu);
            saveBkPrefs();
            say("备份改存到：" + bkWhere());
            final Runnable go = askReopenGo;
            final String what = askReopenWhat;
            askReopenGo = null;
            askReopenWhat = "";
            if (go != null) showSaveAsk(what, go);
            else showTab(4);
            return;
        }
        if (req == 1002 && res == RESULT_OK && data != null && data.getData() != null) {
            // 族没认出来、或者这一族根本没有卫星通道：文件都不解析，直接说清（别让人填完频率才发现写不了）。
            if (famKind() != 1 && famKind() != 2) {
                say("这一族（" + famOf() + "）没有卫星写入通道，TLE 不解析也不发命令。");
                runOnUiThread(() -> textSheet("这一族写不了卫星",
                        "现在认到的固件是「" + famOf() + "」。\n\n"
                                + "在线写卫星要有 A5 5A 调试链路 + 0x26 卫星命令（OpenDMR / WaveX 有）。\n"
                                + "原厂、中文优化、RadioFoundry 这类固件没有这条通道，写不进去——"
                                + "要卫星就刷一份自带卫星库的镜像。\n\n"
                                + "电台一点都没动。"));
                return;
            }
            loadTle(data.getData());
            return;
        }
        if (req == 1001 && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            bg(() -> {
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(u);
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    in.close();
                    final byte[] bytes = o.toByteArray();
                    final String nm = u.getLastPathSegment();
                    say("读到文件：" + nm + " " + bytes.length + " 字节");
                    runOnUiThread(() -> {
                        Firmware.Ident id2 = Firmware.identify(bytes);
                        pickConfirm(nm, bytes, id2 == null ? null : id2.label, switchHint(id2), () -> {
                            picked = bytes;
                            pickedName = nm;
                            selFw = null;
                            fwChosenByUser = true;
                            autoSwitchTried = true;
                            say("已选中：" + nm + " " + bytes.length + " 字节");
                            showTab(1);
                        });
                    });
                } catch (Exception e) {
                    say("读文件失败：" + e.getMessage());
                }
            });
        }
    }


    /**
     * 一键刷入的入口。电台已经在更新模式就直接写；不在就先等用户按键进去，
     * 握上以后同一根进度条接着走 —— 不让用户自己去找「救急通道」再点一次。
     */
    void doFlash() {
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        if (picked == null && Firmware.byId(selFw) == null) {
            say("还没选刷机包：先在「① 固件选择」里挑一份");
            showTab(1);
            return;
        }
        if (radioMode != null && radioMode.contains("更新模式")) startFlash();
        else startWaitThenFlash();
    }

    /** 已经在更新模式：直接整片写。 */
    void startFlash() {
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        flashBusy = true;
        cancel = false;
        bar.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        hint.setText("准备中……");
        bgLine("刷固件", this::flashWork);
    }

    /** 选好的刷机包 → 4 KB 对齐、0xFF 补齐的程序区镜像（boot ROM 和厂商 loader 两条路共用）。 */
    byte[] rawImage() throws Exception {
        byte[] data = picked != null ? picked : Firmware.loadAsset(this, Firmware.byId(selFw));
        Object[] uw = Firmware.unwrap(data, Loader.DM32);
        byte[] raw = (byte[]) uw[0];
        int pad = (4096 - (raw.length % 4096)) % 4096;
        if (pad != 0) {
            byte[] q = new byte[raw.length + pad];
            System.arraycopy(raw, 0, q, 0, raw.length);
            for (int i = raw.length; i < q.length; i++) q[i] = (byte) 0xFF;
            raw = q;
        }
        say("镜像 " + raw.length + " 字节（" + uw[1] + "），sha256 "
                + Firmware.sha256(raw).substring(0, 16) + "……");
        return raw;
    }

    /**
     * 不在更新模式：按 OpenDMR 安装手册的顺序等 ——
     * ① 电台关到底（旋钮关不掉就拔电池）② App 已经在听 ③ 开旋钮，一个键都别按。
     * 片内 boot ROM 会自己打招呼（02 24 00 03），接上就直接写；
     * 接不上再退回厂商更新模式（PTT+SK1，0x52）那条老路。
     */
    void startWaitThenFlash() {
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        flashBusy = true;
        cancel = false;
        bar.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        hint.setText("① 电台关到底（拔电池最稳）　② 开旋钮，一个键都别按 · 点这行可以停");
        hint.setOnClickListener(v -> { cancel = true; say("已点停止等待"); });
        bgLine("刷固件", () -> {
            Port p = null;
            try {
                p = cable();
                if (p == null) {
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底，再点一次"); });
                    return;
                }
                // ① 电台也许已经停在厂商 loader 里：问一声，答了就直接写，最快
                try {
                    new Loader(p, Loader.DM32, quiet(), sigs()).handshake();
                    say("电台已经在厂商更新模式里，直接写");
                    radioMode = "更新模式";
                    radioDetail = "更新模式（loader 已握手）";
                    ui(() -> { hint.setOnClickListener(null); hint.setText("电台已就绪，开始写入……"); refreshStatus(); });
                    flashWork();
                    return;
                } catch (FlashError ignored) { }

                // ② 官方那条：片内 ROM。工具先开着听，电台再开机，按键一个都别碰
                byte[] stub = assetFile("c7000-stub.bin");
                String why = "没走到这一步";
                if (stub != null && stub.length > 0 && !cancel) {
                    try {
                        ui(() -> hint.setText("正等片内 ROM 打招呼：现在开旋钮，一个键都别按"));
                        say("按官方顺序：电台关到底 → App 已经在听 → 开旋钮，一个键都别按（最多 3 分钟）");
                        RomLoader rl = new RomLoader(p, new RomLoader.Listener() {
                            public void log(String s) { say(s); }
                            public void progress(int done, int total) {
                                final int pct = total <= 0 ? 0 : done * 100 / total;
                                bar.post(() -> bar.setProgress(pct));
                                hint.post(() -> hint.setText("写扇区 " + done + " / " + total));
                            }
                            public boolean cancelled() { return cancel; }
                        });
                        // 先静听 20 秒：一个字节都不发，看电台自己会不会按官方格式打招呼
                        try {
                            rl.listen(90, false);
                            say("静听就等到了：boot ROM 在打招呼");
                        } catch (FlashError quietFail) {
                            say("静听没等到：" + Loader.brief(quietFail.getMessage()));
                            say("改成慢线模式：App 每 30 ms 补发一次应答，抢那 48 毫秒的窗口");
                            ui(() -> hint.setText("慢线模式：电台关掉再开一次，别按键"));
                            rl.listen(90, true);
                        }
                        rl.loadStub(stub);
                        say("片内 ROM 接上了（stub v" + rl.version() + "）");
                        ui(() -> hint.setText("片内 ROM 已接管，正在认 flash"));
                        rl.configure();
                        say("程序 flash：" + rl.checkId());
                        byte[] raw = rawImage();
                        int written = rl.writeProgram(raw, 0xC000, 0xC000, 0x100000);
                        lastFlash = raw;
                        rl.resetChip();
                        radioMode = "更新模式";
                        radioDetail = "刚写完，还没关机重开";
                        final int n = written;
                        say("写完：" + n + " 个扇区是新写的，整段回读一致；电台已软复位");
                        ui(() -> {
                            hint.setOnClickListener(null);
                            bar.setVisibility(View.GONE);
                            hint.setText("写完了（" + n + " 个扇区），电台会自己起；没起就把旋钮关到底再开");
                            refreshStatus();
                        });
                        return;
                    } catch (FlashError fe) {
                        why = fe.getMessage();
                        say("片内 ROM 没接上：" + Loader.brief(why));
                    } catch (Exception ex) {
                        why = String.valueOf(ex.getMessage());
                        say("片内 ROM 这条路出错：" + why);
                    }
                }
                if (cancel) {
                    try { closePort(); } catch (Throwable ignored) { }
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("已停止等待"); });
                    return;
                }

                // ③ 退回厂商更新模式：要真断干净电，按住 PTT+SK1 再开机
                say("改成厂商更新模式那条路：先断干净电（旋钮关不掉就拔电池），按住 PTT+SK1 再开机，绿 LED 亮、屏幕黑");
                ui(() -> hint.setText("换一条路：断干净电 → 按住 PTT+SK1 → 开机（绿 LED、屏幕黑）"));
                long end = System.currentTimeMillis() + 150_000L;
                boolean ok = false;
                String last = why;
                while (!cancel && System.currentTimeMillis() < end) {
                    try {
                        new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(30);
                        ok = true;
                        break;
                    } catch (FlashError e) {
                        last = e.getMessage();
                        say("还没等到：" + Loader.brief(last));
                        ui(() -> hint.setText("还在等：断干净电 → 按住 PTT+SK1 → 开机"));
                    }
                }
                if (!ok) {
                    final String m = cancel ? "已停止等待" : "两条路都没接上（" + Loader.brief(last) + "）";
                    try { closePort(); } catch (Throwable ignored) { }
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText(m); refreshStatus(); });
                    return;
                }
                radioMode = "更新模式";
                radioDetail = "更新模式（App 自己等到的，loader 已握手）";
                say("loader 握手成功，接着写，不再重发 0x52");
                ui(() -> { hint.setOnClickListener(null); hint.setText("电台已在更新模式，开始写入……"); refreshStatus(); });
                flashWork();      // 同一个端口，Loader 会认出「已经握过手」
            } catch (Throwable t) {
                final String m = String.valueOf(t.getMessage());
                say("等待中出错：" + m);
                ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("出错：" + m); });
            } finally {
                flashBusy = false;
            }
        });
    }

    /**
     * 在线升级不通时自己接着走的那条路（2.19.82）：不弹框、不再让用户去别的页面点第二遍。
     * 先问一次 0x52 —— 电台已经停在 loader 里就直接写；不在就边等边说怎么按键，读到就开写。
     */
    void loaderFallbackFlash() {
        try {
            Port p = cable();
            if (p == null) {
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底，再点一次"); });
                return;
            }
            try {
                new Loader(p, Loader.DM32, quiet(), sigs()).handshake();
                say("loader 已经在等：直接写，不用关机、不用按键");
            } catch (FlashError e2) {
                say("这一问也没抓到 loader：" + Loader.brief(e2.getMessage()));
                say("现在开始等：电台关机 → 按住 PTT+SK1 → 开机（绿 LED 亮、屏幕黑），接上就自己写");
                ui(() -> {
                    bar.setVisibility(View.VISIBLE);
                    bar.setProgress(0);
                    hint.setText("① 电台关机　② 按住 PTT+SK1　③ 开机（绿 LED、屏幕黑）· 点这行可以停");
                });
                hint.setOnClickListener(v -> { cancel = true; say("已点停止等待"); });
                try {
                    new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(150);
                } finally {
                    ui(() -> hint.setOnClickListener(null));
                }
                say("loader 握手成功，接着写");
            }
            radioMode = "更新模式";
            radioDetail = "更新模式（App 自己接上的，loader 已握手）";
            ui(this::refreshStatus);
            flashWork();
        } catch (FlashError e) {
            say("更新模式也没成：" + e.getMessage());
            ui(() -> {
                bar.setVisibility(View.GONE);
                hint.setText("两条路都不通：" + e.getMessage());
                refreshStatus();
            });
            try { closePort(); } catch (Throwable ignored) { }
        } catch (Exception e) {
            say("更新模式出错：" + e);
            ui(() -> { bar.setVisibility(View.GONE); hint.setText("出错：" + e.getMessage()); });
            try { closePort(); } catch (Throwable ignored) { }
        }
    }

    /** 真正写的那段：两条路共用，进度画在同一根条上。 */
    void flashWork() {
        try {
            byte[] data = picked != null ? picked : Firmware.loadAsset(this, Firmware.byId(selFw));
            Object[] uw = Firmware.unwrap(data, Loader.DM32);
            byte[] raw = (byte[]) uw[0];
            say("镜像 " + raw.length + " 字节（" + uw[1] + "），sha256 " + Firmware.sha256(raw).substring(0, 16) + "……");
            Port p = cable();
            if (p == null) {
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底、电台开机再试"); });
                return;
            }
            Loader.Listener cb = new Loader.Listener() {
                public void log(String s) { say(s); }
                public void progress(int done, int total) {
                    final int pct = done * 100 / total;
                    bar.post(() -> bar.setProgress(pct));
                    hint.post(() -> hint.setText("写入 " + done + " / " + total + " 块"));
                }
                public boolean cancelled() { return cancel; }
            };
            if (Loader.armedFor(p)) {
                say("loader 已经握手（刚认上），头块马上发，中间不插任何延迟");
            } else {
                Loader.sleep(500);      // 打开端口后线路要静一下，官方也是 0.5 秒
                p.resetInput();
            }
            new Loader(p, Loader.DM32, cb, sigs()).flash(raw, nameOf(selFw));
            lastFlash = raw;
            rememberFlashed(raw, picked != null ? "" : selFw);
            radioMode = "更新模式";
            radioDetail = "更新模式（刚写完，还没关机重开）";
            hint.post(() -> hint.setText("写完了：把电台关机再开一次（旋钮拧到底关，再开）就进新固件。"));
            say("结束。更新模式写完后电台不会自己重启：旋钮拧到底关机、再开机，然后回首页点「重读一次固件」看版本。");
            ui(this::refreshStatus);
        } catch (FlashError e) {
            say("失败：" + e.getMessage());
            ui(() -> {
                bar.setVisibility(View.GONE);
                hint.setText("失败：" + e.getMessage());
                refreshStatus();
            });
        } catch (Exception e) {
            say("失败：" + e);
            ui(() -> {
                bar.setVisibility(View.GONE);
                hint.setText("失败：" + e.getMessage());
                refreshStatus();
            });
        } finally {
            // 和在线升级那条路保持一致：收尾一律放开串口，让电台自己重启
            try { closePort(); } catch (Throwable ignored) { }
            flashBusy = false;
        }
    }

    /** 记下这次刷进去的是哪一族：认不出具体 fork 时，族名按它说，不瞎猜也不装认得。 */
    void rememberFlashed(byte[] raw, String id) {
        try {
            Firmware.Ident fit = id == null || id.isEmpty() ? Firmware.identify(raw) : Firmware.identOfCatalog(id);
            lastFlashedKey = fit == null ? "" : fit.key;
            getSharedPreferences("dm32", MODE_PRIVATE).edit().putString("lastFlashedKey", lastFlashedKey).apply();
            if (!lastFlashedKey.isEmpty()) say("记下这次刷的是 " + lastFlashedKey + "，识别时按它认 fork");
        } catch (Throwable ignored) { }
    }

    String nameOf(String id) {
        return picked != null ? "picked.bin" : id + ".bin";
    }

    // ---------------------------------------------------------------- boot ROM（片内串行 ROM，救砖通道）

    /** DTR/RTS 回调：网页刷写器压根不动这两根线，用驱动默认（都高）。 */
    Loader.Signals sigs() {
        return (d, r) -> {
            if (sp != null) { sp.setDTR(d); sp.setRTS(r); }
        };
    }

    /** 读 assets 里的一个文件。 */
    byte[] assetFile(String name) throws Exception {
        java.io.InputStream in = getAssets().open(name);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    void confirmRomFlash() {
        if (picked == null && Firmware.byId(selFw) == null) {
            say("还没选刷机包：先在「① 固件选择」里点一行，再从手机里挑一个 .bin 也行");
            showTab(1);
            return;
        }
        Firmware.Entry e = Firmware.byId(selFw);
        final String name = picked != null ? pickedName : (e == null ? "?" : e.name);
        themed().setTitle("boot ROM 刷入 " + name)
                .setMessage("走片内 ROM：电台先被重启进 ROM，再由 App 把内存程序装进去，按扇区写程序区。\n\n"
                        + "要你动手的一步：点「刷」以后 App 开始等，日志说「现在开机」时把电台开机 —— 一个键都别按。\n\n"
                        + "· 只写程序区 0xC000–0x100000：引导程序在下面、校准区在另一片，都不动\n"
                        + "· 只写和镜像不一样的扇区，应用区第一个扇区留到最后\n"
                        + "· 全程别拔线、别断电\n\n"
                        + "这条路不认 flash 里的固件，所以是唯一能救砖的通道。")
                .setNegativeButton("取消", null)
                .setPositiveButton("刷", (d, w) -> doRom(true))
                .show();
    }

    /** write=false：只走到「stub 在跑、认了 flash」就软复位，一个扇区都不写。 */
    void doRom(final boolean write) {
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        if (write && picked == null && Firmware.byId(selFw) == null) {
            say("还没选刷机包：先在「① 固件选择」里点一行");
            showTab(1);
            return;
        }
        flashBusy = true;
        ui(() -> getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        ui(() -> {
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(0);
            hint.setText("准备中……");
        });
        cancel = false;
        bgLine("读写电台", () -> {
            try {
                byte[] stub = assetFile("c7000-stub.bin");
                byte[] raw = null;
                if (write) {
                    raw = rawImage();
                }
                Port p = cable();
                if (p == null) {
                    ui(() -> { bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底再试"); });
                    return;
                }
                if (sp != null) {
                    try { sp.setDTR(true); sp.setRTS(true); } catch (Throwable ignored) { }
                }
                RomLoader.Listener cb = new RomLoader.Listener() {
                    public void log(String s) { say(s); }
                    public void progress(int done, int total) {
                        final int pct = total <= 0 ? 0 : done * 100 / total;
                        bar.post(() -> bar.setProgress(pct));
                        hint.post(() -> hint.setText(write ? "写扇区 " + done + " / " + total : "装内存程序 " + done + " / " + total));
                    }
                    public boolean cancelled() { return cancel; }
                };
                RomLoader rl = new RomLoader(p, cb);
                hint.post(() -> hint.setText("现在开机（不按键）"));
                say("按这个顺序：① 电台关掉　② 线插到底　③ 开机，一个键都别按；最多等 90 秒");
                rl.enter(stub, 90);
                hint.post(() -> hint.setText("ROM 已接管，正在认 flash"));
                rl.configure();
                String id = rl.checkId();
                say("程序 flash：" + id);
                if (!write) {
                    say("只搬了内存程序、认了 flash 和片选：一个扇区都没写。");
                    rl.resetChip();
                    final String msg = "boot ROM 通了：stub v" + rl.version() + "，flash " + id + "，没写任何东西";
                    ui(() -> { bar.setVisibility(View.GONE); hint.setText(msg); });
                    return;
                }
                int written = rl.writeProgram(raw, 0xC000, 0xC000, 0x100000);
                say("写完：" + written + " 个扇区是新写的，整段回读一致");
                lastFlash = raw;
                rl.resetChip();
                ui(() -> {
                    bar.setVisibility(View.GONE);
                    hint.setText("写完了（" + written + " 个扇区），电台已软复位，正常的话已经在跑新固件");
                });
            } catch (FlashError e) {
                say("失败：" + e.getMessage());
                final String m = e.getMessage();
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("失败：" + Loader.brief(m)); refreshStatus(); });
            } catch (Exception e) {
                say("失败：" + e);
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("失败：" + e.getMessage()); refreshStatus(); });
            } finally {
                try { closePort(); } catch (Throwable ignored) { }
                flashBusy = false;
            }
        });
    }

    // ---------------------------------------------------------------- 在线升级（开机状态）

    /** 更新程序（从 RAM 跑的 updater，3.4 KB）：固件把它放进 0x44400 那片 RAM 再跳过去。 */
    byte[] updaterBin() throws Exception {
        java.io.InputStream in = getAssets().open("updater.bin");
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    void doOnlineFlash() {
        if (radioMode != null && !radioMode.contains("OpenDMR") && !radioMode.contains("更新模式")) {
            say("当前固件不是 OpenDMR 系，没有在线升级通道，这次不写。");
            hint.post(() -> hint.setText("当前固件不支持在线升级，要用更新模式"));
            return;
        }
        if (picked == null && Firmware.byId(selFw) == null) {
            say("还没选刷机包：先在「① 固件选择」里点一行，再从手机里挑一个 .bin 也行");
            showTab(1);
            return;
        }
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        flashBusy = true;
        ui(() -> getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));   // 刷的时候屏幕别锁
        bar.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        hint.setText("准备中……");
        cancel = false;
        bgLine("读写电台", () -> {
            boolean quiet = false;
            try {
                byte[] data = picked != null ? picked : Firmware.loadAsset(this, Firmware.byId(selFw));
                Object[] uw = Firmware.unwrap(data, Loader.DM32);
                byte[] raw = (byte[]) uw[0];
                byte[] upd = updaterBin();
                boolean marked = SerialUpdate.hasMarker(raw);
                if (!marked) say("这个镜像自己没带在线升级 loader，借电台现在跑的那份固件自带的写入器来写（扇区级回读校验照做）");
                say("镜像 " + raw.length + " 字节（" + uw[1] + "），sha256 "
                        + Firmware.sha256(raw).substring(0, 16) + "……");
                Port p = cable();
                if (p == null) {
                    ui(() -> { bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底、电台开机再试"); });
                    return;
                }
                SerialUpdate.Listener cb = new SerialUpdate.Listener() {
                    int last = -100;
                    public void log(String s) { say(s); }
                    public void progress(int done, int total, int written) {
                        final int pct = done * 100 / total;
                        bar.post(() -> bar.setProgress(pct));
                        hint.post(() -> hint.setText("在线升级 " + done + " / " + total + " 扇区（新写 " + written + "）"));
                        if (done - last >= 16 || done == total) {
                            last = done;
                            say("进度 " + done + "/" + total + " 扇区，写了 " + written + " 个");
                        }
                    }
                };
                if (port instanceof TracePort) ((TracePort) port).quietSectors = true;
                quiet = true;
                SerialUpdate.Baud bset = b -> {
                    if (sp != null) sp.setParameters(b, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                };
                Loader.sleep(300);
                new SerialUpdate(p, bset, cb).update(raw, upd, false);
                lastFlash = raw;
                rememberFlashed(raw, picked != null ? "" : selFw);
                radioMode = null;                 // 刷完是新固件，重新认一遍
                chKind = 0;
                refreshStatus();
                ui(() -> {
                    bar.setProgress(100);
                    bar.setVisibility(View.GONE);
                    hint.setText("刷完了，电台正在重启……");
                });
                say("结束。等它重启完，这里会自动重新识别一次（约 10 秒）。");
                Loader.sleep(9000);
                autoIdentify();
            } catch (FlashError e) {
                if (!cancel) {
                    say("在线升级没通：" + Loader.brief(e.getMessage()));
                    say("电台多半就停在更新模式里（loader 只认 0x52，不认 'DU'）。不用你再点一遍，接着走更新模式。");
                    ui(() -> hint.setText("在线升级不通 → 转更新模式，正在接 loader……"));
                    try { closePort(); } catch (Throwable ignored) { }
                    loaderFallbackFlash();
                    return;
                }
                say("已取消，电台没被动过");
                ui(() -> {
                    bar.setVisibility(View.GONE);
                    hint.setText("已取消，电台没被动过");
                    refreshStatus();
                });
                try { closePort(); } catch (Throwable ignored) { }
            } catch (Exception e) {
                say("失败：" + e);
                ui(() -> {
                    bar.setVisibility(View.GONE);
                    hint.setText("失败：" + e.getMessage());
                    refreshStatus();
                });
                try { closePort(); } catch (Throwable ignored) { }
            } finally {
                if (quiet && port instanceof TracePort) ((TracePort) port).quietSectors = false;
                flashBusy = false;
                ui(() -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            }
        });
    }

    /** 试握手：进 loader + 让更新程序跑起来，然后立刻 'B' 重启，一个扇区都不写。 */
    void doOnlineDryRun() {
        hint.setText("试握手中……");
        bgLine("读写电台", () -> {
            try {
                byte[] upd = updaterBin();
                Port p = cable();
                if (p == null) { hint.post(() -> hint.setText("线没通")); return; }
                SerialUpdate.Listener cb = new SerialUpdate.Listener() {
                    public void log(String s) { say(s); }
                    public void progress(int done, int total, int written) { }
                };
                if (port instanceof TracePort) ((TracePort) port).quietSectors = true;
                SerialUpdate.Baud bset = b -> {
                    if (sp != null) sp.setParameters(b, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                };
                Loader.sleep(300);
                String msg = new SerialUpdate(p, bset, cb).dryRun(upd);
                say(msg);
                hint.post(() -> hint.setText(msg));
                radioMode = null;
                chKind = 0;
                refreshStatus();
                Loader.sleep(9000);
                autoIdentify();
            } catch (FlashError e) {
                say("试握手没成：" + e.getMessage());
                say("这不代表不能刷：多半是这台固件没带在线升级 loader，那就只能关机按住 PTT+SK1 进更新模式刷。电台没被动过。");
                hint.post(() -> hint.setText("在线升级不通，改走更新模式。"));
            } catch (Exception e) {
                say("试握手失败：" + e);
                hint.post(() -> hint.setText("失败：" + e.getMessage()));
            } finally {
                if (port instanceof TracePort) ((TracePort) port).quietSectors = false;
            }
        });
    }

    // ---------------------------------------------------------------- 备份

    void tabBackup() {
        TextView back = text("\u2039 备份与还原 · 回刷写", Theme.acc(), 13);
        back.setPadding(dp(6), dp(4), 0, dp(4));
        back.setOnClickListener(v -> showTab(1));
        body.addView(back);
        familyCard("备份");

        LinearLayout one = cardH("备份电台",
                "存在「" + bkWhere() + "」，刷坏了、改乱了拿它回来。\n"
                + "· 备份信道（推荐，10 秒）：只读码表那一块 32 KB —— 信道、设置、接收组、卫星表都在里面。改之前点一次就够。\n"
                + "· 整机备份（基线存档，约 " + wholeMin(cpsWinBytes > 0 ? cpsWinBytes : 9 * 1024 * 1024)
                + " 分钟）：把固件肯给的数据区整片读满，加码表打成一个 zip，附 info.txt（型号、固件、芯片、SHA-256）。\n"
                + "两条路的落点不一样，不会互相踩：\n"
                + "  刷机只写 MCU 程序区（0xC000–0x100000 那 1 MB），一个字节都不进数据区；\n"
                + "  写信道、写卫星、改设置只写数据区（物理 0x700000 起那 9 MB），碰不到程序区。\n"
                + "所以日常只要「备份信道」；整机备份做一次留基线，要在数据区做大批量改写之前再补一份。\n"
                + "点下去会先问「存到哪、叫什么名」，定了才开始读。");
        one.addView(bigButton(famKind() == 2 ? "备份信道 · WaveX 48 扇区" : "备份信道 · 32 KB · 约 10 秒（推荐）",
                C_GREEN, v -> preBackup("信道", this::doBackupChannel)));
        one.addView(button("整机备份 · 约 " + wholeMin(cpsWinBytes > 0 ? cpsWinBytes : 9 * 1024 * 1024)
                        + " 分钟 · 基线存档", v -> preBackup("整机", this::backupWhole)));
        // 程序区是 MCU 自己那 1 MB 固件，整机包里没有它：单留一条低调的入口，日常不用碰。
        TextView exp = new TextView(this);
        exp.setText(area5No ? "导出当前固件（程序区 1 MB）· 这台固件不给读  \u203A"
                            : "导出当前固件（程序区 1 MB）  \u203A");
        exp.setTextColor(Theme.acc());
        exp.setTextSize(13);
        exp.setPadding(dp(14), dp(10), dp(14), dp(10));
        exp.setOnClickListener(v -> preBackup("程序区", () -> doBackupProgram(1024)));
        one.addView(exp);
        body.addView(one);

        final int n = myBackupFiles().size();
        final java.util.List<File> whs = myWholeBackups();
        long whBytes = 0;
        for (File f : whs) whBytes += f.length();
        final java.util.List<File> snaps = autoSnaps();
        final long snapBytes = totalBytes(snaps);
        LinearLayout mine = cardH("我的备份",
                "App 自己存过的码表备份都在这儿（现在 " + n + " 份，都在 App 自己的备份目录里）。\n"
                + "点一条看信息卡：哪台、什么固件、几条信道、SHA-256。长按一条可以改名或删除；"
                + "每张列表顶上还有「多选删除」，勾一串一次删完。\n"
                + "整机备份的 .zip 另有一栏：每份 5～6 MB，旧的可以从那儿删。\n"
                + "自动快照（写回、改设置、改写卫星前 App 自己留的）单独一栏：平时不列在这里，攒多了点它清。");
        mine.addView(bigButton(n == 0 ? "还没有备份" : "看我的备份（" + n + " 份）",
                n == 0 ? C_GREY : C_GREY, v -> pickMyBackup()));
        mine.addView(bigButton(whs.isEmpty() ? "还没有整机包"
                        : "看整机备份（" + whs.size() + " 份 · " + Firmware.pretty((int) whBytes) + "）",
                C_GREY, v -> pickWholeBackups()));
        mine.addView(bigButton(snaps.isEmpty() ? "自动快照：暂时没有"
                        : "自动快照 " + snaps.size() + " 份 · " + Firmware.pretty((int) snapBytes) + " · 清掉",
                C_GREY, v -> pickAutoSnaps()));
        body.addView(mine);

        LinearLayout red = cardH("危险操作",
                "只在「以前存过、现在要盖回去」时才用。点下去会直接改电台里的信道和设置，改错了电台就是另一台了。\n"
                + "写之前 App 会先把电台现在的码表读出来另存一份，写失败、写歪了还能拿它救回来。", true);
        red.addView(bigButton("从备份写回码表", C_RED, v -> pickCpRestore()));
        body.addView(red);
    }

    // ---------------------------------------------------------------- 二级菜单（统一 UI 规则）

    /** 二级菜单的一项：文字、叹号说明、颜色、点了干什么、长按干什么。 */
    static class MenuItem {
        String label, help;
        int color;
        boolean danger;
        Runnable act, longAct;

        MenuItem(String label, String help, int color, boolean danger, Runnable act, Runnable longAct) {
            this.label = label;
            this.help = help;
            this.color = color;
            this.danger = danger;
            this.act = act;
            this.longAct = longAct;
        }

        MenuItem(String label, String help, int color, Runnable act) {
            this(label, help, color, false, act, null);
        }

        MenuItem(String label, String help, int color, Runnable act, Runnable longAct) {
            this(label, help, color, false, act, longAct);
        }
    }

    /** 二级菜单行尾那颗「!」：跟页面上的同一套淡色，28dp 内可点。 */
    TextView bangDot(boolean danger) {
        TextView bang = new TextView(this);
        bang.setText("!");
        bang.setTextSize(11);
        bang.setTextColor(danger ? C_RED_TEXT : Theme.sub2());
        bang.setTypeface(Typeface.DEFAULT_BOLD);
        bang.setGravity(Gravity.CENTER);
        bang.setBackground(oval(danger ? C_RED_BG : Theme.grey()));
        return bang;
    }

    /**
     * 二级菜单：标题带「!」，每一项是「功能名（按钮）＋ 右边的『!』」，说明点开才看。
     * 一级页只放入口，选择、参数、列表都放这里。
     */
    void menuSheet(String title, String help, final java.util.List<MenuItem> items) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(6));
        box.setBackground(round(Theme.bg(), 20));
        stepHead(box, title, help);

        final AlertDialog[] holder = new AlertDialog[1];
        for (final MenuItem it : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(8);
            row.setLayoutParams(rlp);

            Button b = bigButton(it.label, it.color, v -> {
                if (holder[0] != null) holder[0].dismiss();
                it.act.run();
            });
            if (it.color == C_RED || it.color == C_RED_BG) b.setTextColor(0xFFFFFFFF);
            b.setTextSize(16);
            row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (it.longAct != null) {
                b.setOnLongClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    it.longAct.run();
                    return true;
                });
            }
            box.addView(row);

            if (it.help != null && !it.help.isEmpty()) {
                final TextView bang = bangDot(it.danger);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(24), dp(24));
                blp.leftMargin = dp(8);
                row.addView(bang, blp);

                final TextView body = text(it.help, Theme.sub(), 13);
                body.setPadding(dp(14), dp(12), dp(14), dp(12));
                body.setBackground(round(Theme.inner(), 12));
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = dp(8);
                body.setLayoutParams(hlp);
                body.setVisibility(View.GONE);
                box.addView(body);
                bang.setOnClickListener(v -> {
                    boolean show = body.getVisibility() != View.VISIBLE;
                    body.setVisibility(show ? View.VISIBLE : View.GONE);
                    bang.setText(show ? "–" : "!");
                });
            }
        }
        TextView close = text("算了", Theme.sub(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(16), 0, dp(10));
        close.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        box.addView(close);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        holder[0] = themed().setView(sv).create();
        holder[0].setOnShowListener(x -> {
            if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        holder[0].show();
    }

    /** 只显示一段读回来的东西（卫星清单这类）：可滚、可选字，和 menuSheet 一个风格。 */
    void textSheet(String title, String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(6));
        box.setBackground(round(Theme.bg(), 20));
        stepHead(box, title, null);

        TextView tv = text(msg, Theme.txt(), 14);
        tv.setPadding(dp(14), dp(12), dp(14), dp(12));
        tv.setBackground(round(Theme.inner(), 12));
        tv.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        tv.setLayoutParams(lp);
        box.addView(tv);

        final AlertDialog[] holder = new AlertDialog[1];
        TextView close = text("知道了", Theme.blue(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(16), 0, dp(10));
        close.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        box.addView(close);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        holder[0] = themed().setView(sv).create();
        holder[0].setOnShowListener(x -> {
            if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        holder[0].show();
    }

    // ---------------------------------------------------------------- 备份前：问存到哪、叫什么

    Runnable askReopenGo = null;
    String askReopenWhat = "";

    /** 所有备份入口都先走这里：先定目录和名字，再读。 */
    void preBackup(String what, Runnable read) {
        if (lockBusy) { say("还有活儿在跑，等它完再点"); return; }
        showSaveAsk(what, read);
    }

    void showSaveAsk(final String what, final Runnable read) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(4));
        box.setBackground(round(Theme.bg(), 20));
        stepHead(box, "存到哪、叫什么名",
                "这一份「" + what + "」存在哪儿、叫什么，现在定；下一份默认沿用这一次。\n"
                + "文件名后面会自动加时间戳，重名不会互相盖掉。");

        final AlertDialog[] holder = new AlertDialog[1];

        LinearLayout dirRow = bkRow("存放目录：" + bkWhere(),
                "点一下换文件夹（走系统的「选择文件夹」）",
                () -> {
                    if (holder[0] != null) holder[0].dismiss();
                    askReopenGo = read;
                    askReopenWhat = what;
                    pickBackupDir();
                });
        box.addView(dirRow);

        TextView lab = text("文件名（时间戳自动加在后面）", Theme.sub2(), 13);
        lab.setPadding(0, dp(10), 0, dp(4));
        box.addView(lab);

        final EditText et = new EditText(this);
        et.setText(bkPrefix);
        et.setHint("留空 = 默认（DM32…备份_时间）");
        et.setSingleLine(true);
        box.addView(et);

        holder[0] = themed()
                .setView(box)
                .setNegativeButton("算了", null)
                .setPositiveButton("开始备份", (d, w) -> {
                    bkPrefix = et.getText().toString().trim().replace("/", "_").replace("\\", "_");
                    saveBkPrefs();
                    bg(read);
                })
                .create();
        holder[0].setOnShowListener(x -> {
            if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
            Button ok = holder[0].getButton(AlertDialog.BUTTON_POSITIVE);
            if (ok != null) { ok.setTextColor(C_GREEN); ok.setTypeface(Typeface.DEFAULT_BOLD); }
            Button no = holder[0].getButton(AlertDialog.BUTTON_NEGATIVE);
            if (no != null) no.setTextColor(Theme.sub());
        });
        holder[0].show();
    }

    /** 我的备份：二级菜单列出来，点开看信息卡，长按改名。 */
    void pickMyBackup() {
        final java.util.List<File> all = myBackupFiles();
        if (all.isEmpty()) {
            lockEnd("还没有备份", "一份都还没有",
                    "先点「备份信道」存第一份，回来这里就能看到了。\n\n电台一点都没动。", false, null);
            return;
        }
        // 只先铺最近 20 份：再多就一屏塞不下、容易点错；剩下的收进一条「更早的」
        if (all.size() <= 20) {
            java.util.List<MenuItem> only = new java.util.ArrayList<>();
            only.add(multiEntry("多选删除", all, true, this::pickMyBackup));
            only.addAll(backupItems(all));
            menuSheet("我的备份（" + all.size() + " 份）", MYBK_HELP, only);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(multiEntry("多选删除", all, true, this::pickMyBackup));
        items.addAll(backupItems(all.subList(0, 20)));
        final int rest = all.size() - 20;
        items.add(new MenuItem("还有 " + rest + " 份更早的 · 点开看全部",
                "这里只先列最近 20 份，免得一长条滑不到底。更早的一份都没删，点开就在下一层。\n长按单条仍然可以改名。",
                C_GREY,
                () -> menuBackups(all.subList(20, all.size()), "更早的备份（" + rest + " 份）",
                        "排在最近 20 份之后的老备份。一样能点开看信息卡，长按改名。"),
                null));
        menuSheet("我的备份（" + all.size() + " 份）", MYBK_HELP, items);
    }

    final String MYBK_HELP = "都是 App 自己存过的码表备份。「写回前_码表_…」这种自动保底快照不列在这儿，它们只在写回时自动生成。";

    /** 长按一条码表备份：改名 / 删除。两件都只动手机上的文件，电台一点不碰。 */
    // ---------------------------------------------------------------- 多选删除 / 自动快照清理

    /** 自动保底快照：写回、改设置、改写卫星前 App 自己留的那几类，故意不进「我的备份」列表。 */
    java.util.List<File> autoSnaps() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] all = privDir().listFiles((dir, n) -> {
            if (!n.toLowerCase().endsWith(".bin")) return false;
            return n.startsWith("写回前_") || n.startsWith("设置区_")
                    || n.contains("扇区_") || n.contains("卫星块旧内容_");
        });
        if (all != null) {
            java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(java.util.Arrays.asList(all));
        }
        return out;
    }

    long totalBytes(java.util.List<File> fs) {
        long b = 0;
        for (File f : fs) b += f.length();
        return b;
    }

    /** 列表顶上那条「多选删除」：一次勾一串，一起删。 */
    MenuItem multiEntry(String label, final java.util.List<File> fs, final boolean withPublic,
                        final Runnable refresh) {
        return new MenuItem(label + "（共 " + fs.size() + " 份）",
                "勾一串一次删掉，适合清老的和测试包。\n只删手机上的文件"
                        + (withPublic ? "；「下载/DM32」里同名的副本也一起删" : "") + "；电台里的东西一点不碰。",
                C_RED, () -> multiDelete(label, fs, withPublic, refresh));
    }

    void markRow(TextView r, File f, boolean on) {
        r.setText((on ? "☑  " : "☐  ") + f.getName() + " · " + Firmware.pretty((int) f.length()));
        r.setTextColor(on ? Theme.red() : Theme.txt());
    }

    int pickedCount(boolean[] on) {
        int n = 0;
        for (boolean b : on) if (b) n++;
        return n;
    }

    long pickedBytes(boolean[] on, java.util.List<File> fs) {
        long b = 0;
        for (int i = 0; i < on.length && i < fs.size(); i++) if (on[i]) b += fs.get(i).length();
        return b;
    }

    void refreshDelBtn(Button b, boolean[] on, java.util.List<File> fs) {
        int n = pickedCount(on);
        b.setText(n == 0 ? "删除已选（还没勾）"
                : "删除已选（" + n + " 份 · " + Firmware.pretty((int) pickedBytes(on, fs)) + "）");
    }

    /** 删一串文件：顺带删「下载/DM32」里同名的副本（删不掉就算了），删完报个实数。 */
    void deleteFiles(final java.util.List<File> fs, final boolean withPublic, final Runnable after) {
        int ok = 0, pub = 0;
        long bytes = 0;
        for (File f : fs) {
            long len = f.length();
            String n = f.getName();
            if (f.delete()) {
                ok++;
                bytes += len;
                if (withPublic && deletePublicCopy(n)) pub++;
            } else {
                say("删不掉：" + n);
            }
        }
        say("删了 " + ok + "/" + fs.size() + " 个 · " + Firmware.pretty((int) bytes)
                + (pub > 0 ? " · 下载区带走 " + pub + " 个" : ""));
        say("（只动了手机上的文件，电台一点没碰）");
        if (after != null) ui(after);
    }

    /** 多选删除：一屏勾选，勾完一次删。只动手机上的文件，电台一点不碰。 */
    void multiDelete(String title, final java.util.List<File> files,
                     final boolean withPublic, final Runnable after) {
        if (files.isEmpty()) {
            lockEnd("没有可删的", "一份都没有", "回到上一层看看。", false, null);
            return;
        }
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(6));
        box.setBackground(round(Theme.bg(), 20));
        stepHead(box, title, "勾上要删的，最后点一次「删除已选」。\n只删手机上的文件"
                + (withPublic ? "，「下载/DM32」里同名的副本也一起删" : "") + "；电台里的东西一点不碰。");

        final boolean[] on = new boolean[files.size()];
        final java.util.List<TextView> rows = new java.util.ArrayList<>();

        TextView sel = text("全选", Theme.acc(), 13);
        sel.setPadding(dp(2), dp(2), 0, dp(8));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < files.size(); i++) {
            final int idx = i;
            final File f = files.get(i);
            final TextView r = new TextView(this);
            r.setTextSize(14);
            r.setPadding(dp(14), dp(12), dp(14), dp(12));
            r.setBackground(round(Theme.inner(), 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            r.setLayoutParams(lp);
            markRow(r, f, false);
            rows.add(r);
            list.addView(r);
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        slp.topMargin = dp(4);
        sv.setLayoutParams(slp);
        box.addView(sv);

        final AlertDialog[] holder = new AlertDialog[1];
        final Button del = bigButton("删除已选（还没勾）", C_RED, null);
        del.setTextColor(0xFFFFFFFF);

        for (int i = 0; i < rows.size(); i++) {
            final int idx = i;
            rows.get(i).setOnClickListener(v -> {
                on[idx] = !on[idx];
                markRow(rows.get(idx), files.get(idx), on[idx]);
                refreshDelBtn(del, on, files);
            });
        }

        sel.setOnClickListener(v -> {
            boolean allOn = false;
            for (boolean b : on) if (!b) allOn = true;
            for (int i = 0; i < on.length; i++) {
                on[i] = allOn;
                markRow(rows.get(i), files.get(i), allOn);
            }
            sel.setText(allOn ? "全不选" : "全选");
            refreshDelBtn(del, on, files);
        });
        box.addView(sel);

        del.setOnClickListener(v -> {
            final java.util.List<File> pick = new java.util.ArrayList<>();
            for (int i = 0; i < on.length; i++) if (on[i]) pick.add(files.get(i));
            if (pick.isEmpty()) {
                say("还没勾任何一份");
                return;
            }
            final long bytes = pickedBytes(on, files);
            themed()
                    .setTitle("删掉选中的 " + pick.size() + " 份？")
                    .setMessage("共 " + Firmware.pretty((int) bytes) + "。\n\n"
                            + "删了就找不回来；电台里的东西一点不受影响。")
                    .setNegativeButton("算了", null)
                    .setPositiveButton("删除", (d, w) -> {
                        if (holder[0] != null) holder[0].dismiss();
                        bg(() -> deleteFiles(pick, withPublic, after));
                    })
                    .show();
        });
        box.addView(del);

        TextView close = text("算了", Theme.sub(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(12), 0, dp(8));
        close.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        box.addView(close);

        holder[0] = themed().setView(box).create();
        holder[0].setOnShowListener(x -> {
            if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        holder[0].show();
    }

    /** 自动快照那一栏：列出来、单条删、多选删、按「留最新几份」一键清。 */
    void pickAutoSnaps() {
        final java.util.List<File> all = autoSnaps();
        if (all.isEmpty()) {
            lockEnd("没有自动快照", "一份都没有",
                    "写回码表、改设置、改写卫星时 App 才会顺手留一份，现在还没留过。", false, null);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(multiEntry("多选清掉", all, true, () -> {
            body.removeAllViews();
            showTab(4);
        }));
        if (all.size() > 3) {
            final int keep = 3;
            items.add(new MenuItem("只清旧的（留最近 " + keep + " 份）",
                    "按时间排，最近 " + keep + " 份留着，其余一次删掉。\n最新的那几份离现在最近，真要回退时最有用。",
                    C_RED, () -> clearAutoSnaps(all, keep)));
        }
        items.add(new MenuItem("全清掉（" + all.size() + " 份 · " + Firmware.pretty((int) totalBytes(all)) + "）",
                "一份不留，全删。\n这些只是 App 自己的保底快照；电台里的东西一点不受影响。",
                C_RED, () -> clearAutoSnaps(all, 0)));
        for (File f : all) {
            items.add(new MenuItem(f.getName() + " · " + Firmware.pretty((int) f.length()),
                    "存于 " + new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()))
                            + "\n写回 / 改设置 / 改写卫星前顺手存的那一份。点一下删掉它。",
                    C_GREY, () -> delBackup(f)));
        }
        menuSheet("自动快照（" + all.size() + " 份）",
                "写回码表、改呼号、改写卫星前 App 自己留的保底快照，加起来 " + Firmware.pretty((int) totalBytes(all))
                        + "。\n它们不进「我的备份」，但一样能点、能长按删，也能多选一起清。", items);
    }

    /** 按「留最新 keep 份」清自动快照。keep=0 就是全清。 */
    void clearAutoSnaps(final java.util.List<File> all, final int keep) {
        final java.util.List<File> gone = new java.util.ArrayList<>();
        for (int i = keep; i < all.size(); i++) gone.add(all.get(i));
        if (gone.isEmpty()) {
            lockEnd("不用清", "没有旧的",
                    "现在一共就 " + all.size() + " 份，都留着吧。", false, null);
            return;
        }
        themed()
                .setTitle(keep > 0 ? "清掉旧的 " + gone.size() + " 份？" : "全清掉这 " + gone.size() + " 份？")
                .setMessage("共 " + Firmware.pretty((int) totalBytes(gone)) + "。\n"
                        + (keep > 0 ? "最近 " + keep + " 份留着。\n" : "")
                        + "\n删了就找不回来；电台里的东西一点不受影响。")
                .setNegativeButton("算了", null)
                .setPositiveButton("删", (d, w) -> bgLine("读写电台", () -> deleteFiles(gone, true, () -> {
                    body.removeAllViews();
                    showTab(4);
                })))
                .show();
    }

    /** 中文固件入口：中文编进镜像的（中文优化版）／云端编带中文界面的（RadioFoundry）。 */
    void pickZhFirmware() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("DM32 中文优化版（BI1BIF）",
                "中文界面直接编在镜像里，刷完菜单就是中文，不用另外写字库。\n"
                        + "点进去挑版本 → 下回来 → 回刷写页点「一键刷入」。",
                C_GREEN, () -> {
            // 进「这一家的全部版本」那一屏（和刷写页「挑一份固件」走同一条路：
            // 必须把 picking 立起来，否则清单在后台拉回来时会把这一屏重画回刷写页）
            pickProject = "DM32 中文优化版（BI1BIF）";
            openPicker("open");
        }));
        items.add(new MenuItem("RadioFoundry 云端编一份带中文的",
                "官方不发现成镜像：在 App 里选好配置，勾上「中文界面」，云端编好直接下。\n"
                        + "镜像会比英文的大一点（多带一份字库），刷法和别的镜像一样。",
                C_GREY, () -> {
            pickProject = "RadioFoundry（官方安装页）";
            openPicker("open");
        }));
        menuSheet("中文固件",
                "两条路刷完都是中文界面：\n"
                        + "· 中文优化版：中文编在镜像里，直接刷；\n"
                        + "· RadioFoundry：编的时候勾「中文界面」，刷完就是中文。\n\n"
                        + "刷的都是程序区（1 MB），和刷英文镜像一个流程：先备份底稿，再点「一键刷入」。", items);
    }

    void backupActions(final File f) {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("改名", "只改文件名，内容和「哪台、几信道」这些信息都不动。", C_GREY,
                () -> renameBackup(f)));
        items.add(new MenuItem("删除这份", "删掉 " + f.getName() + "（" + Firmware.pretty((int) f.length()) + "）。\n"
                + "删了就找不回来（没有回收站）；电台里的信道和设置不受影响。", C_RED,
                () -> delBackup(f)));
        menuSheet("这一条怎么办", "「" + f.getName() + "」", items);
    }

    void delBackup(final File f) {
        themed()
                .setTitle("删除这份备份？")
                .setMessage("文件：" + f.getName() + "\n大小：" + Firmware.pretty((int) f.length())
                        + "\n\n删了就找不回来；电台里的信道和设置一点不受影响。")
                .setNegativeButton("算了", null)
                .setPositiveButton("删除", (d, w) -> {
                    boolean ok = f.delete();
                    say((ok ? "删了备份：" : "删不掉：") + f.getName());
                    if (!ok) {
                        lockEnd("删不掉", "文件删不动", "可能被系统占着，过一会儿或重启 App 再试。", false, null);
                        return;
                    }
                    pickMyBackup();
                })
                .show();
    }

    /** App 自己目录里的整机包（.zip）：整机备份 / 部分备份压出来的那些。 */
    java.util.List<File> myWholeBackups() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] zs = privDir().listFiles((dir, n) -> n.toLowerCase().endsWith(".zip"));
        if (zs != null) {
            java.util.Arrays.sort(zs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(java.util.Arrays.asList(zs));
        }
        return out;
    }

    void pickWholeBackups() {
        final java.util.List<File> all = myWholeBackups();
        if (all.isEmpty()) {
            lockEnd("还没有整机包", "一份都没有", "回上一页点「整机备份」存一份，回来这里就能删旧的。", false, null);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : all) {
            items.add(new MenuItem(f.getName() + " · " + Firmware.pretty((int) f.length()),
                    "存于 " + new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()))
                            + "\n点开看包里有什么、在哪个目录；长按直接删（一份 5～6 MB，旧的删掉腾地方）。",
                    C_GREY,
                    () -> bg(() -> showWholeCard(f)),
                    () -> delWhole(f)));
        }
        items.add(0, multiEntry("多选删除整机包", all, true, this::pickWholeBackups));
        menuSheet("整机备份（" + all.size() + " 份）",
                "「整机备份 / 部分备份」压出来的 .zip，每份 5～6 MB。最早那份留作基线，中间的可按需删。\n"
                        + "顶上那条「多选删除」能一次勾一串，勾完一起删（「下载/DM32」里的副本也一起走）。", items);
    }

    void showWholeCard(final File f) {
        StringBuilder sb = new StringBuilder();
        sb.append("大小：").append(Firmware.pretty((int) f.length())).append('\n');
        sb.append("时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                .format(new Date(f.lastModified()))).append('\n');
        sb.append("目录：").append(f.getParentFile() == null ? "?" : f.getParentFile().getAbsolutePath()).append('\n');
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(f)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> es = z.entries();
            sb.append("\n包里：\n");
            while (es.hasMoreElements()) {
                java.util.zip.ZipEntry e = es.nextElement();
                sb.append("· ").append(e.getName()).append("  ").append(Firmware.pretty((int) e.getSize())).append('\n');
            }
        } catch (Throwable t) {
            sb.append("\n（包打不开：").append(t.getMessage()).append("）");
        }
        themed()
                .setTitle(f.getName())
                .setMessage(sb.toString())
                .setNegativeButton("算了", null)
                .setPositiveButton("删除这份", (d, w) -> delWhole(f))
                .show();
    }

    void delWhole(final File f) {
        themed()
                .setTitle("删除整机包？")
                .setMessage("文件：" + f.getName() + "\n大小：" + Firmware.pretty((int) f.length())
                        + "\n\n删了就找不回来；电台一点不受影响。")
                .setNegativeButton("算了", null)
                .setPositiveButton("删除", (d, w) -> {
                    boolean ok = f.delete();
                    boolean pub = ok && deletePublicCopy(f.getName());
                    say((ok ? "删了整机包：" : "删不掉：") + f.getName() + (pub ? "（下载/DM32 那份也一起删了）" : ""));
                    if (!ok) {
                        lockEnd("删不掉", "文件删不动", "可能被系统占着，过一会儿或重启 App 再试。", false, null);
                        return;
                    }
                    pickWholeBackups();
                })
                .show();
    }

    /** 顺手把「下载/DM32」里同名的那份也删掉（29 以上走 MediaStore，删不掉就算了）。 */
    boolean deletePublicCopy(String name) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                String sel = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                        + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                String[] args = {name, Environment.DIRECTORY_DOWNLOADS + "/DM32%"};
                int n = getContentResolver().delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, sel, args);
                return n > 0;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** 把一批备份文件变成菜单条目（点开看信息卡、长按改名）。 */
    java.util.List<MenuItem> backupItems(java.util.List<File> list) {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : list) {
            String base = f.getName().replaceAll("(?i)\\.bin$", "");
            String label = base.startsWith("DM32码表备份_")
                    ? new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()))
                    : base;
            items.add(new MenuItem(label + " · " + Firmware.pretty((int) f.length()),
                    "点开看信息卡：哪台存的、什么固件、几条信道、SHA-256。\n长按这一条：改名或删除。",
                    C_GREY,
                    () -> bg(() -> showCpCard(f)),
                    () -> backupActions(f)));
        }
        return items;
    }

    void menuBackups(java.util.List<File> list, String title, String help) {
        if (list.isEmpty()) {
            lockEnd("没有备份", "这一层是空的", "回到上一层看看。", false, null);
            return;
        }
        menuSheet(title, help, backupItems(list));
    }

    /** 备份段里前 128 条信道，认出几条、名字预览（给信息卡和完成卡用）。 */
    String[] cpChannels(byte[] data) {
        String[] none = {"0", ""};
        if (data == null) return none;
        int base = OpenFw.EE + 0x3790;
        if (data.length < base + OpenFw.CH_SIZE) return none;
        int n = 0;
        StringBuilder names = new StringBuilder();
        for (int i = 1; i <= OpenFw.BANK; i++) {
            int off = base + (i - 1) * OpenFw.CH_SIZE;
            if (off + OpenFw.CH_SIZE > data.length) break;
            byte[] rec = new byte[OpenFw.CH_SIZE];
            System.arraycopy(data, off, rec, 0, OpenFw.CH_SIZE);
            OpenFw.Ch c;
            try {
                c = OpenFw.decode(OpenFw.KIND_OPENDMR, i, rec, OpenFw.EE);
            } catch (Throwable t) {
                c = null;
            }
            if (c == null) continue;
            n++;
            if (n <= 5) {
                if (names.length() > 0) names.append(" / ");
                names.append(i).append(" ").append(c.name == null || c.name.isEmpty() ? "（无名）" : c.name);
            }
        }
        return new String[]{String.valueOf(n), names.toString()};
    }

    /** 一份备份的 SHA-256（十六进制小写）。 */
    String sha256(byte[] b) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Throwable t) {
            return "（算不出来：" + t.getMessage() + "）";
        }
    }

    /** 固件那一行：拼成「OpenDMR 系 · v0.12.8-zh · 构建 … · 机型 11」。 */
    String fwLine() {
        if (radioDetail == null || radioDetail.trim().isEmpty()) return "没记下（存的时候没认到版本）";
        String flat = radioDetail.replace("\n", " · ");
        String fam;
        if (radioDetail.contains("OpenDMR")) fam = "OpenDMR 系";
        else if (radioDetail.contains("WaveX")) fam = "WaveX";
        else if (radioDetail.contains("原厂") || radioDetail.contains("官方")) fam = "官方固件";
        else fam = radioDetail.split("\n")[0].trim();
        String ver = grabAfter(flat, "版本：");
        if (ver == null) ver = grabAfter(flat, "版本:");
        String bld = grabAfter(flat, "构建：");
        String mdl = grabAfter(flat, "机型代码");
        StringBuilder sb = new StringBuilder(fam);
        if (ver != null) sb.append(" · ").append(ver);
        if (bld != null) sb.append(" · 构建 ").append(bld);
        if (mdl != null) sb.append(" · 机型 ").append(mdl);
        return sb.toString();
    }

    /** 取「键」后面那一小段（到空格、·、，、括号为止）。 */
    String grabAfter(String src, String key) {
        int i = src.indexOf(key);
        if (i < 0) return null;
        String t = src.substring(i + key.length()).trim();
        int j = t.length();
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == ' ' || c == '·' || c == '，' || c == ',' || c == '（' || c == '(' || c == '\n') { j = k; break; }
        }
        t = t.substring(0, j).trim();
        return t.isEmpty() ? null : t;
    }

    /** 备份文件旁边的信息卡：哪台、什么固件、几条信道、SHA-256。拷到电脑上也看得懂。 */
    String cpCard(byte[] data, String fileName, String where, String when, String note) {
        String[] ch = cpChannels(data);
        String fw = fwLine();
        StringBuilder sb = new StringBuilder();
        sb.append("存下来的时间：").append(when).append("\n");
        sb.append("电台状态：").append(friendlyRadio()).append("\n");
        sb.append("固件：").append(fw).append("\n");
        if (chipUid != null && !chipUid.trim().isEmpty()) sb.append("芯片 UID：").append(chipUid).append("\n");
        sb.append("文件：").append(fileName).append("\n");
        sb.append("大小：").append(data.length).append(" 字节（").append(Firmware.pretty(data.length)).append("）\n");
        sb.append("SHA-256：").append(sha256(data)).append("\n");
        sb.append("信道：备份段里前 128 条中有 ").append(ch[0]).append(" 条\n");
        if (!ch[1].isEmpty()) sb.append("      前几条：").append(ch[1]).append("\n");
        sb.append("存在：").append(where).append("\n");
        if (note != null && !note.isEmpty()) sb.append("备注：").append(note).append("\n");
        sb.append("—\n");
        sb.append("这份是「区 1 的 0x0–0x8000」共 32 KB：0x0–0x3790 设置、0x3790–0x6000 信道 1–128、0x6000–0x8000 选项。\n");
        sb.append("码表基址：").append(cpBaseOff == Integer.MIN_VALUE ? "（这次没探）"
                : "0x" + Integer.toHexString(cpBaseOff)).append("（老构建 0、新构建 0x700000，写会按探到的走）\n");
        sb.append("用途：在「从备份写回码表」里勾要写的那几块，只写变了的字节；设置尾巴 0x604B–0x6060 永不写。\n");
        sb.append("怎么核对是不是同一台：SHA-256 对不上就是不同内容；换台机器会连信道名都不一样。\n");
        return sb.toString();
    }

    /** App 备份目录里真正的码表备份（不含写回前自动保底快照），新的在前。 */
    java.util.List<File> myBackupFiles() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] all = privDir().listFiles((dir, n) -> {
            if (!n.toLowerCase().endsWith(".bin")) return false;
            if (n.startsWith("写回前_")) return false;
            return new File(dir, n).length() == 0x8000;
        });
        if (all != null) {
            java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(java.util.Arrays.asList(all));
        }
        return out;
    }

    /** 收一份备份的信息：有卡就读卡，没卡现算一张。 */
    void showCpCard(File f) {
        byte[] data;
        try {
            data = readAll(f);
        } catch (Exception e) {
            say("这份读不了：" + e);
            lockEnd("读不了", "文件打不开", "文件：" + f.getName() + "\n\n" + e.getMessage(), false, null);
            return;
        }
        String card = null;
        try {
            File c = new File(privDir(), f.getName().replace(".bin", "") + "_信息卡.txt");
            if (c.exists()) card = new String(readAll(c), java.nio.charset.Charset.forName("UTF-8"));
        } catch (Exception ignored) { }
        if (card == null) card = cpCard(data, f.getName(), "App 备份目录",
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(f.lastModified())),
                "这份是老版本存的，没带信息卡，这些是刚才按文件内容现算的。");
        final String txt = card;
        runOnUiThread(() -> {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(round(Theme.card(), 14));
            int pad = dp(14);
            box.setPadding(pad, pad, pad, pad);
            TextView hd = text("这份备份的来历", Theme.txt(), 17);
            hd.setTypeface(Typeface.DEFAULT_BOLD);
            box.addView(hd);
            TextView hs = text("要分清是哪台电台存的，看下面的 SHA-256 和信道名。", Theme.sub3(), 11);
            hs.setPadding(0, dp(2), 0, dp(8));
            box.addView(hs);
            TextView tv = text(txt, Theme.txt(), 12);
            tv.setTextIsSelectable(true);
            tv.setLineSpacing(dp(2), 1f);
            box.addView(tv);
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(box);
            AlertDialog d = themed()
                    .setView(sv)
                    .setPositiveButton("知道了", null)
                    .create();
            d.setOnShowListener(x -> {
                if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
            });
            d.show();
        });
    }

    /** 写回的第一步：挑一份本机存过的码表备份。 */
    void pickCpRestore() {
        if (lockBusy) { say("还有活儿在跑，等它完再点"); return; }
        if (cable() == null) { lockNoRadio("写回码表", this::pickCpRestore); return; }
        final File[] all = privDir().listFiles((dir, n) ->
                n.toLowerCase().endsWith(".bin") && new File(dir, n).length() == 0x8000);
        if (all == null || all.length == 0) {
            lockEnd("还没有备份", "没有能写回的码表",
                    "App 的备份目录里一份 32 KB 的码表备份都没有。\n\n"
                            + "先去点「备份信道」存一份，再来这里写回。\n\n电台一点都没动。", false, null);
            return;
        }
        java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        String[] items = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            String n = all[i].getName().replaceAll("(?i)\\.bin$", "").replace("DM32码表备份_", "");
            items[i] = n + " · " + Firmware.pretty((int) all[i].length());
        }
        themed()
                .setTitle("写回哪一份？")
                .setItems(items, (d, w) -> chooseRestoreRegions(all[w]))
                .setNegativeButton("算了", null).show();
    }

    /** 写回前把这份备份讲清楚，再让人明确点「确定写回」。 */
    void chooseRestoreRegions(File f) {
        byte[] data;
        try {
            data = readAll(f);
        } catch (Exception e) {
            lockEnd("这份读不了", "文件打不开", "文件：" + f.getName() + "\n\n" + e.getMessage() + "\n\n电台一点都没动。", false, null);
            return;
        }
        if (data.length != 0x8000) {
            lockEnd("这份不能用", "大小不对",
                    "文件：" + f.getName() + "\n大小：" + Firmware.pretty(data.length) + "（应该是 32 KB）\n\n"
                            + "不是「备份信道」存出来的码表文件，写下去会把电台写歪，所以不写。\n\n电台一点都没动。",
                    false, null);
            return;
        }
        String n1 = "";
        try { n1 = Text.decode(data, OpenFw.EE + 0x3790, 16).trim(); } catch (Throwable ignored) { }
        if (n1.isEmpty()) {
            lockEnd("这份不能用", "里面没有信道数据",
                    "文件：" + f.getName() + "\n\n这份 32 KB 里 0x3790 是空的，不像一份真码表。\n\n电台一点都没动。",
                    false, null);
            return;
        }
        if (bkCpAt == 0) {
            lockEnd("先存现在的", "写回之前得给现在留一份",
                    "写回是拿旧的盖新的：盖下去以后，电台现在这套信道就找不回来了。\n\n"
                            + "所以先点「备份信道」把现在存一份，存完再回来写回。\n\n电台一点都没动。",
                    false, "去备份信道", this::doBackupChannel);
            return;
        }
        final byte[] cp = data;
        final String fn = f.getName();
        final String name1 = n1;
        // 官方网页 CPS 写码表也只碰码表那几段、只发变了的字节，从不整片照抄。
        // 这里让用户自己勾：想要的效果不一样，要写回去的块也不一样。
        final String[] items = {
                "信道 1–128（0x3790–0x6000）· 只动信道表，最常用",
                "设置与其余（0x3000–0x3790 + 0x6000–0x8000）· 频率/联系人/选项",
                "整块码表（0x1000–0x8000）· 含设置与选项；0x0–0x1000 是电台的元数据指针区，永不写",
        };
        final boolean[] pick = {true, false, false};
        multiPick("写回哪几块？", "只勾要动的部分；没勾的那段电台里原样不动。", items, pick, "算了", "下一步",
                sel -> {
                    int[][] rg = restoreRanges(sel);
                    if (rg.length == 0) { say("一块都没勾，这次没写"); return; }
                    confirmRestore(cp, fn, name1, rg);
                });
    }

    /** 勾的选项 → 要写的字节范围（成对：[起, 止)）。 */
    int[][] restoreRanges(boolean[] pick) {
        java.util.ArrayList<int[]> rs = new java.util.ArrayList<>();
        if (pick.length > 0 && pick[0]) rs.add(new int[]{0x3790, 0x6000});
        if (pick.length > 1 && pick[1]) { rs.add(new int[]{0x3000, 0x3790}); rs.add(new int[]{0x6000, 0x8000}); }
        if (pick.length > 2 && pick[2]) { rs.clear(); rs.add(new int[]{0x1000, 0x8000}); }
        return rs.toArray(new int[0][]);
    }

    /** 范围写成一句人话（确认框里给人再核对一遍）。 */
    String rangesText(int[][] rg) {
        StringBuilder sb = new StringBuilder();
        for (int[] r : rg) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("· 0x").append(Integer.toHexString(r[0])).append(" – 0x").append(Integer.toHexString(r[1]));
            if (r[0] == 0x3790) sb.append("（信道 1–128）");
            else if (r[0] == 0x3000) sb.append("（设置区上半）");
            else if (r[0] == 0x6000) sb.append("（设置/选项）");
            else if (r[0] == 0 && r[1] == 0x8000) sb.append("（整块 32 KB）");
            else if (r[0] == 0x1000 && r[1] == 0x8000) sb.append("（整块码表，0x0–0x1000 不动）");
        }
        return sb.toString();
    }

    /** 最后一道确认：红按钮、把要写的范围、信道名、保底文件都说清楚。 */
    void confirmRestore(byte[] cp, String fileName, String ch1, int[][] rg) {
        boolean risky = false;
        for (int[] r : rg) if (r[0] < 0x3000) risky = true;
        AlertDialog d = themed()
                .setTitle(risky ? "再想一下：这一块不该动" : "确定写回这一份？")
                .setMessage("要写回去的备份：\n" + fileName + "\n"
                        + "里面信道 1 叫：「" + ch1 + "」\n\n"
                        + "这次要写的范围：\n" + rangesText(rg) + "\n\n"
                        + (risky ? "0x1000–0x3000 是设置区上半（含开机信息、DMR ID 一类），写歪了电台可能开不了机，只能靠整片备份救。\n0x0–0x1000 是电台自己的元数据指针区（V 帧），App 一律不写。\n\n" : "")
                        + "写之前 App 会先把这 32 KB 现状另存一份（写回前_码表_*.bin）。\n"
                        + "不确定就点左边。")
                .setNegativeButton("算了", null)
                .setPositiveButton(risky ? "还是写" : "确定写回",
                        (dd, w) -> bgLine("写回码表", () -> writeCpBackup(cp, fileName, rg)))
                .create();
        d.setOnShowListener(x -> {
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_RED);
        });
        d.show();
    }

    /**
     * 真写。照官方网页 CPS（cpsWriteParts / transport.write）的做法：
     * ① 先按探出来的码表基址把现状 32 KB 读一遍 —— 既当保底，也用来算"到底哪些字节变了"；
     * ② 每个 4 KB 扇区只发变了的字节段，设置尾巴 0x604B–0x6060 永不写；
     * ③ 一扇区失败按官方节奏退避（明拒 200 ms / 没吭声 1.5 s）后整扇区重写一次；
     * ④ 收尾发 C 5（43 05）关会话；校验时跳过被电台活 VFO 覆盖的 0x7590–0x7600。
     */
    void writeCpBackup(byte[] data, String srcName, int[][] ranges) {
        Port p = cable();
        if (p == null) { lockNoRadio("写回码表", this::pickCpRestore); return; }
        lockOpen("正在写回 · 别动线", "正在把码表写回电台",
                "只写勾选的那几块，而且只发变了的字节。别拔线、别关电台。");
        DebugLink dl = new DebugLink(p, 4000);
        try {
            if (data.length != 0x8000) throw new FlashError("这份不是 32 KB 码表，不写");
            say("先把现状 32 KB 读一遍，当保底也当差异底稿……");
            cpArea = 0;
            byte[] have = readCp(dl, 0, 0x8000);
            if (have == null || have.length < 0x8000) throw new FlashError("现状没读全，不敢动");
            String snapWhere = save("写回前_码表_" + stamp() + ".bin", have);
            say("保底存到：" + snapWhere);
            // 注意：不要发 C 0（进编程屏）。实测这版固件收到 C 0 之后 0x58 一声不吭。
            lockAt(0, 8);
            // CPS 的「准备扇区」只认【物理地址】的扇区号：新构建把码表放在 0x700000，老构建放在 0，
            // 所以先拿「第一个要改的扇区」在两个入口各问一声，谁回 58 01 就按谁写。
            int warmOff = -1;
            for (int off = 0; off < 0x8000; off += 0x1000) {
                if (diffRuns(data, off, have, 0x1000, ranges).length > 0) { warmOff = off; break; }
            }
            int PHYS = -1;
            if (warmOff < 0) {
                say("勾的这几块和电台现有一模一样，一个字都不用写");
            } else {
                for (int round = 0; round < 3 && PHYS < 0 && !lockCancel; round++) {
                    if (round > 0) {
                        say("  会话和串口都重开一次，再问");
                        try { dl.cpsClose(); } catch (Throwable ignored) { }
                        closePort();
                        Loader.sleep(600);
                        Port p2 = cable();
                        if (p2 == null) throw new FlashError("串口重开失败，写回没开始");
                        dl = new DebugLink(p2, 4000);
                        Loader.sleep(400);
                    }
                    int fallback = -1;
                    for (int cand : new int[]{0x700000, 0x0}) {
                        int sn = (cand + warmOff) >>> 12;
                        // 先看内容：同一个偏移从哪个入口读出来才和镜像（码表真身）一样
                        boolean same = false;
                        try {
                            byte[] c1 = dl.cpsRead(1, cand + warmOff, 64, 2);
                            if (c1 != null && c1.length >= 64) {
                                same = true;
                                for (int k = 0; k < 64; k++) {
                                    if (c1[k] != have[warmOff + k]) { same = false; break; }
                                }
                            }
                        } catch (Throwable ignored) { }
                        String d = dl.prepDiag(cand + warmOff, 4000);
                        say("  入口 0x" + Integer.toHexString(cand) + " · 扇区 0x" + Integer.toHexString(sn)
                                + "：内容" + (same ? "和码表一致" : "和码表对不上") + "；" + d);
                        if (!dl.prepOk) continue;
                        if (same) { PHYS = cand; break; }
                        if (fallback < 0) fallback = cand;
                    }
                    if (PHYS < 0 && fallback >= 0) {
                        PHYS = fallback;
                        say("  没有哪个入口的内容完全一致，先按能写的这个入口试（写完逐个扇区回读核对）");
                    }
                }
                if (PHYS < 0) throw new FlashError("写通道问不上：这版固件对「准备扇区」一直不吭声。\n"
                        + "电台关一次机再开，然后回来点写回就行。");
                say("这台的写入口是 0x" + Integer.toHexString(PHYS) + "（准备扇区认这个地址）");
                Loader.sleep(900);      // 热身刚撤掉一个扇区，等电台把那次擦写做完
            }

            int skipSectors = 0, wroteSectors = 0, sameSectors = 0;
            boolean[] touched = new boolean[8];
            for (int off = 0; off < 0x8000; off += 0x1000) {
                if (lockCancel) throw new FlashError("你点了停止，写回停在中途——去电台里核对一下信道");
                int n = 0x1000;
                int[][] runs = diffRuns(data, off, have, n, ranges);
                if (runs.length == 0) { sameSectors++; continue; }
                byte[] sec = new byte[n];
                System.arraycopy(data, off, sec, 0, n);
                int at = PHYS + off;
                int[] offs = new int[runs.length], lens = new int[runs.length];
                for (int i = 0; i < runs.length; i++) { offs[i] = runs[i][0]; lens[i] = runs[i][1]; }
                boolean ok = dl.writeRuns(at, offs, lens, sec);
                say("  扇区 0x" + Integer.toHexString(off) + "（" + runs.length + " 段不同）：" + dl.lastStep);
                if (!ok) {
                    boolean refused = dl.lastStep.contains("回 '-'");
                    say("  第一次没成，退避 " + (refused ? "200 毫秒" : "1.5 秒") + " 后整扇区重写一次");
                    Loader.sleep(refused ? 200 : 1500);
                    ok = dl.writeRuns(at, offs, lens, sec);
                    say("  再试：" + dl.lastStep);
                }
                if (!ok) {
                    if (dl.lastStep.contains("回 '-'")) {
                        skipSectors++;
                        say("  这个扇区固件不让写（多半是设置/日志/自家数据区），跳过");
                        continue;
                    }
                    throw new FlashError("写到 0x" + Integer.toHexString(at) + " 时电台不吭声了：" + dl.lastStep + "\n"
                            + "已经写进去 " + wroteSectors + " 个扇区。这版固件只要有一条写命令不应答，后面的全都不理，"
                            + "得把电台关机再开一次才能继续。");
                }
                wroteSectors++;
                touched[off / 0x1000] = true;
                lockAt(wroteSectors, 8);
                byte[] rb = readCp(dl, off, n);
                if (rb == null || rb.length < n) throw new FlashError("0x" + Integer.toHexString(at) + " 写完回读读不全");
                for (int i = 0; i < n; i++) {
                    int abs = off + i;
                    if (!inRanges(abs, ranges) || noWrite(abs)) continue;
                    if (rb[i] != data[abs]) {
                        throw new FlashError("0x" + Integer.toHexString(abs) + " 写进去的值和备份不一样，停手了\n"
                                + "（这一扇区写入后回读不一致：固件收了命令却没真写，或地址对不上）");
                    }
                }
            }
            lockAt(8, 8);
            byte[] back = readCp(dl, 0, 0x8000);
            String n1 = "";
            try { n1 = back == null ? "" : Text.decode(back, 0x3790, 16).trim(); } catch (Throwable ignored) { }
            boolean same = back != null && back.length >= 0x8000;
            int firstDiff = -1;
            if (same) {
                for (int i = 0; i < 0x8000; i++) {
                    if (!touched[i / 0x1000]) continue;                      // 没动过的扇区不参与比对
                    if (!inRanges(i, ranges) || noCompare(i)) continue;  // 没勾的字节、设置尾巴、活 VFO 都不比
                    if (back[i] != data[i]) { same = false; firstDiff = i; break; }
                }
            }
            if (!same) say("整块回读有差异" + (firstDiff >= 0 ? "，第一处 0x" + Integer.toHexString(firstDiff) : ""));
            dl.cpsClose();                 // 官方收尾：43 05 关会话，免得电台留一个 pending 扇区
            releaseRadio();
            lockEnd(same ? "写回完成" : "写完了但没核对上", same ? "码表已经写回电台" : "回读没看到信道数据",
                    "用的备份：" + srcName + "\n"
                            + "写回范围：\n" + rangesText(ranges) + "\n"
                            + "电台现在的信道 1 叫：「" + n1 + "」\n"
                            + "真改了 " + wroteSectors + " 个扇区，"
                            + sameSectors + " 个扇区和电台现有一模一样（没动）"
                            + (skipSectors > 0 ? "，" + skipSectors + " 个扇区固件不让写（设置/日志区），那几个保持原样" : "") + "。\n"
                            + "保底另存了一份：" + snapWhere + "\n"
                            + "\n"
                            + (same ? "新码表要关机再开一次才全部生效。" : "先别关机，去「信道」页读一次看看对不对。")
                            + (same ? radioIdleTip() : ""),
                    same, same ? null : "去信道页看看", this::doReadChannels);
        } catch (Throwable t) {
            say("写回失败：" + t);
            String why = String.valueOf(t.getMessage());
            boolean noWrite = why.contains("不接 0x58");
            lockEnd(noWrite ? "这版固件不让写" : "写回没成",
                    noWrite ? "写通道是关着的" : "中途停下了",
                    (noWrite ? "这台固件（" + friendlyRadio() + "）读是能读，写不接：\n"
                            + "· 0x58 准备扇区 / 送数据 / 提交 —— 电台不认\n\n"
                            + "所以这次一个字都没写进去，电台还是原样（信道页读一遍就能确认）。\n"
                            + "改信道可以先用固件自己的菜单，或者在「刷写」页刷整片固件。\n\n"
                            + "写前那份现状也存好了：下载/DM32 里的 写回前_码表_*.bin。\n\n"
                            : "停下来的原因：\n" + why + "\n\n"
                            + "写前那份现状已经存好了（下载/DM32 里的 写回前_码表_*.bin）。\n"
                            + "去「信道」页读一次，看这台还正常不；不对就拿那份再写回来。\n\n"),
                    false, noWrite ? "知道了" : "再试一次", noWrite ? null : this::pickCpRestore);
        }
    }

    // ---------------------------------------------------------- 码表差异写（照官方 CPS）

    /** abs 这个字节在不在勾选的范围里。 */
    boolean inRanges(int abs, int[][] ranges) {
        if (ranges == null) return false;
        for (int[] r : ranges) if (abs >= r[0] && abs < r[1]) return true;
        return false;
    }

    /** 官方 KEEP_OUT：这一小段是电台自己的设置尾巴，永远不写。 */
    boolean noWrite(int abs) {
        if (abs < 0x1000) return true;                 // 0x0–0x1000：电台自己的元数据指针区，谁都别碰
        if (abs >= 0x7590 && abs < 0x7600) return true; // 活 VFO：电台读的时候会替换成当前 VFO，写回去等于拿旧值盖它
        return abs >= 0x604B && abs < 0x6060;
    }

    /** 校验时要跳过：不写的段 + 被电台活 VFO 覆盖的 0x7590–0x7600（读回来本就不是写进去的值）。 */
    boolean noCompare(int abs) {
        return noWrite(abs) || (abs >= 0x7590 && abs < 0x7600);
    }

    /**
     * 这一扇区里「勾中的、和电台现有不一样、又不属于设置尾巴」的字节，连成段。
     * 官方就是只发这些段，电台里没变的字节一个都不碰。
     */
    int[][] diffRuns(byte[] want, int sectorOff, byte[] have, int n, int[][] ranges) {
        java.util.ArrayList<int[]> runs = new java.util.ArrayList<>();
        int i = 0;
        while (i < n) {
            int abs = sectorOff + i;
            if (!inRanges(abs, ranges) || noWrite(abs) || want[abs] == have[abs]) { i++; continue; }
            int s = i;
            while (i < n) {
                int a = sectorOff + i;
                if (!inRanges(a, ranges) || noWrite(a) || want[a] == have[a]) break;
                i++;
            }
            runs.add(new int[]{s, i - s});
        }
        return runs.toArray(new int[0][]);
    }

    /**
     * 码表在区 1 里的基址：老构建是 0（这台 v0.12.8-zh 就是这样，0x3790 读得出 MMDVM），
     * 新构建按官方 radios.json 是 0x700000（wire = base + 镜像地址）。两边都读一条信道出来比。
     */
    int cpBaseOf(DebugLink dl) {
        if (cpBaseOff != Integer.MIN_VALUE) return cpBaseOff;
        int best = 0, bestScore = -1;
        // 0x700000 排前面且用 >=：两个基址都“像信道”时按新构建选（写入口 0x700000 才是真的，
        // 0 那一份是原厂码表留下来的旧拷贝，写它电台根本不认）
        for (int b : new int[]{0, 0x700000}) {
            int sc = -1, hit = 0;
            // 只试第 1 条不够：第 1 条被用户删掉（整条 FF）时这一处必然「不像信道」，
            // 于是两个基址都判 0 分，回落到 0 全靠运气。前 4 条里有一条像就算这一边有码表。
            for (int k = 0; k < 4; k++) {
                int off = 0x3790 + OpenFw.CH_SIZE * k;
                try {
                    byte[] r = dl.cpsRead(1, b + off, OpenFw.CH_SIZE, 2);
                    if (r != null && r.length >= OpenFw.CH_SIZE) {
                        int s1 = chScore(r);
                        if (s1 > sc) sc = s1;
                        if (s1 > 0) hit++;
                    }
                } catch (Throwable t) {
                    say("  码表基址试 0x" + Integer.toHexString(b) + "：" + t.getMessage());
                    break;
                }
            }
            say("  码表基址试 0x" + Integer.toHexString(b) + " → "
                    + (sc < 0 ? "前 4 条都不像信道" : "前 4 条里 " + hit + " 条像信道（最好 " + sc + "）"));
            if (sc > bestScore) { bestScore = sc; best = b; }
        }
        if (bestScore < 0) { best = 0; say("两个基址都不像信道，先按 0 处理"); }
        cpBaseOff = best;
        say("码表基址 0x" + Integer.toHexString(best));
        return best;
    }

    /**
     * 信道页、刷写页、备份页必须用同一颗基址：备份走的是 cpBaseOf（会探 0 / 0x700000），
     * 信道页以前写死 0，于是「备份读得到、信道页读出来一片空槽」——读错地方只是难看，
     * 写到错地方就是事故，所以这里统一走探测。
     */
    int probeOfBase(Port p) {
        for (int i = 0; i < 2; i++) {
            try { return cpBaseOf(new DebugLink(p, 2200)); }
            catch (Throwable t) {
                if (i == 1) say("码表基址没探成（" + t.getMessage() + "），先按 0 走");
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            }
        }
        return 0;
    }

    /** 一条 56 字节记录像不像信道：收发频率都得落在 30 MHz–1 GHz，名字得是可读字符。 */
    int chScore(byte[] rec) {
        if (rec == null || rec.length < OpenFw.CH_SIZE) return -1;
        int rx = Codeplug.getFreq(rec, OpenFw.F_RX), tx = Codeplug.getFreq(rec, OpenFw.F_TX);
        if (rx < 30000000 || rx > 1000000000) return -1;
        if (tx < 30000000 || tx > 1000000000) return -1;
        int name = 0;
        for (int i = 0; i < 16; i++) {
            int c = rec[i] & 0xFF;
            if (c >= 0x20 && c < 0x7F) name++;
            else if (c == 0 || c == 0xFF) continue;
            else return -1;
        }
        return name >= 2 ? name : -1;
    }

    /** 备份页的一行：左边名字，下面一句说明，整行可点。 */
    LinearLayout bkRow(String name, String sub, Runnable act) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackground(round(Theme.row(), 12));
        r.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(3);
        r.setLayoutParams(lp);
        TextView t = text(name, Theme.acc(), 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(t);
        r.addView(text(sub, Theme.sub2(), 11));
        r.setOnClickListener(v -> act.run());
        return r;
    }

    /** 这台固件带不带调试链路（能读程序区 / 整片）。 */
    boolean canReadFlash() {
        if (radioMode == null) return false;
        boolean open = radioMode.contains("OpenDMR") || radioMode.contains("RadioFoundry");
        return open && dbgOk && !flashNoRead;
    }

    // ---------------------------------------------------------- CPS 慢通道（读整片 / 写码表）

    /** 这一台 CPS 单条 R 能读多长。试出来就记住，整片备份全靠它。 */
    /** 区 2（EEPROM 镜像）能一次读多长：和区 1 不是同一个限制，单独记一份。 */
    int cpsChunk2 = 0;

    int cpsChunkOf(Port p) { return cpsChunkOf(p, 1); }

    /**
     * 块长按区分别缓存：区 1（外挂 flash）和区 2（EEPROM 镜像）上限不同，
     * 探一次就记住，别每读一块都从 32768 重试到 256（读 32 KB 码表要白等好几秒）。
     */
    int cpsChunkOf(Port p, int area) {
        if (area == 2 && cpsChunk2 > 0) return cpsChunk2;
        if (area != 2 && cpsChunk > 0) return cpsChunk;
        int c;
        DebugLink dl = new DebugLink(p, 3000);
        try {
            java.util.List<String> note = new java.util.ArrayList<>();
            c = dl.probeChunk(area, note);
            for (String n : note) say("  " + n);
        } catch (Throwable t) {
            say("试大块读没成：" + t.getMessage());
            c = 256;
        }
        if (c <= 0) c = 256;
        // 一档比 512 大，就得先证明它读得对：同一段跟 512 各读一遍，逐字节比。
        // 快是好事，快而错位是灾难——不一致就老老实实退回 512。
        if (c > 512) {
            boolean same = dl.chunkMatches(area, 0, 8192, c, 512);
            say(same ? "  大块自校验通过：和 512 分块逐字节一致" : "  大块自校验不一致 → 退回 512（慢但不读错）");
            if (!same) c = 512;
        }
        if (area == 2) cpsChunk2 = c; else cpsChunk = c;
        say("这台 CPS 区 " + area + " 一次能读 " + c + " 字节");
        return c;
    }

    /** 芯片容量：问区 9 的第 40–43 字节（JEDEC 容量），问不到按 16 MB。 */
    int cpsChipKbOf(Port p) {
        if (cpsChipKb > 0) return cpsChipKb;
        int kb = 0;
        try {
            byte[] r = new DebugLink(p, 2000).cpsRead(9, 0, 64, 2);
            if (r != null && r.length >= 44) {
                int j = (r[40] & 0xFF) | ((r[41] & 0xFF) << 8) | ((r[42] & 0xFF) << 16) | ((r[43] & 0xFF) << 24);
                if ((j >> 16) == 0x40) {                       // JEDEC 容量码：0x14=8 Mbit … 0x18=128 Mbit
                    int mbit = 1 << ((j & 0xFFFF) - 0x11);     // 0x11=2 Mbit
                    kb = mbit / 8 * 1024;
                    say("电台报的 flash 容量码 0x" + Integer.toHexString(j) + " → " + mbit + " Mbit（" + (kb / 1024) + " MB）");
                }
            }
        } catch (Throwable t) {
            say("问芯片容量没成：" + t.getMessage());
        }
        if (kb < 512 || kb > 32768) kb = 16384;
        cpsChipKb = kb;
        return kb;
    }

    /**
     * 写命令的地址跟读不一样：这台 DM32 上读用"镜像地址"（码表在 0x3790），
     * 而固件判"这扇区让不让写"用的是芯片里的物理地址（0x700000 起）。
     * 所以拿一扇本来就没变化的扇区当试验田，分别按 0 / 0x700000 偏移写一遍再回读比对，
     * 哪条能写通就用哪条。写的内容都是原样，不会改掉任何东西。
     */
    /** 大哥一句话一次只给 256 字节：大块要自己按块要回来。 */
    int cpArea = 0;     // 0 还没定，1 = 区 2（EEPROM 镜像）好使，-1 = 只能读区 1 + 基址

    /**
     * 读码表：先用区 2（EEPROM 镜像）—— 它按码表偏移寻址，固件自己把 openfw_eeprom 加进去，
     * 所以不管这台固件把码表放 0 还是 0x700000 都读得对。区 2 不给读才退回区 1 + 探出来的基址。
     */
    byte[] readCp(DebugLink dl, int off, int len) throws FlashError {
        if (cpArea == 0) {
            boolean ok = false;
            try {
                byte[] t = dl.cpsRead(2, 0x3790, OpenFw.CH_SIZE, 2);
                ok = t != null && t.length >= OpenFw.CH_SIZE && chScore(t) >= 0;
                say("  区 2（镜像）" + (ok ? "里有码表，按它读" : "里没有码表，改用区 1 + 基址"));
            } catch (Throwable t) {
                say("  区 2（镜像）读不了：" + t.getMessage() + "　改用区 1 + 基址");
            }
            cpArea = ok ? 1 : -1;
        }
        if (cpArea == 1) return readChunked(dl, 2, off, len);
        return readChunked(dl, 1, cpBaseOf(dl) + off, len);
    }

    byte[] readChunked(DebugLink dl, int area, int addr, int len) throws FlashError {
        byte[] out = new byte[len];
        int got = 0;
        int chunk = cpsChunkOf(dl.port(), area);
        while (got < len) {
            int n = Math.min(chunk, len - got);
            byte[] b = dl.readRange(area, addr + got, n);
            if (b == null || b.length < n) throw new FlashError("读到 0x" + Integer.toHexString(addr + got) + " 就断头了");
            System.arraycopy(b, 0, out, got, n);
            got += n;
        }
        return out;
    }


    /** 这台现在靠哪条通道读整片：dbg = 调试链路（快），cps = 串口协议（慢但能吃），空 = 读不动。 */
    String readPath() {
        if (radioMode == null) return "";
        boolean open = radioMode.contains("OpenDMR") || radioMode.contains("RadioFoundry");
        if (open && dbgOk && !flashNoRead) return "dbg";
        if (open) return "cps";
        return "";
    }

    /**
     * 用 CPS 的 R 命令读一大片（区 1 = 外挂 flash，区 5 = MCU 程序区）。
     * 块大小先试到最大，读回来的短一截就按实际长度往后挪；连读两次都不给才报错。
     */
    byte[] readFlashCps(Port p, int area, int base, int total, Prog cb) throws FlashError {
        return readFlashCpsFrom(p, area, base, total, 0, cb, null);
    }

    /**
     * 从 from 处接着读，读到的每 128 KB 顺手写进 part（断点文件），这样线掉了也不白读。
     * 返回的是「from 往后读到的这一段」，拼不拼成整片由调用方决定。
     */
    byte[] readFlashCpsFrom(Port p, int area, int base, int total, int from, Prog cb,
                            java.io.RandomAccessFile partFile) throws FlashError {
        quietBulk = true;              // 整片读期间不记每一帧，只管进度和出错
        try {
            return readFlashCpsBulk(p, area, base, total, from, cb, partFile);
        } finally {
            quietBulk = false;
        }
    }

    byte[] readFlashCpsBulk(Port p, int area, int base, int total, int from, Prog cb,
                            java.io.RandomAccessFile partFile) throws FlashError {
        final java.io.RandomAccessFile part2 = partFile;
        DebugLink dl = new DebugLink(p, 3000);
        int chunk = cpsChunkOf(p);
        // 上限不能等于「上一次降档后的块长」：以前这里写的是 chunk，256 被存下来以后
        // 就再也没机会升回去（14:51 那次整片读整整 768 KB 都卡在 256 字节/帧，只有 3 KB/s）。
        final int chunkMax = Math.max(chunk, 512);
        int bad = 0, good = 0;
        long t0 = System.currentTimeMillis();
        byte[] out = new byte[Math.max(1, total - from)];
        int done = 0, miss = 0, fastMiss = 0;
        while (done < total - from) {
            if (lockCancel) throw new FlashError("你自己点了停止，这次什么都没存");
            int want = Math.min(chunk, total - from - done);
            int at = base + from + done;
            byte[] part = null;
            try {
                // 先走不清缓冲的快路径；它自己校验首字节和长度，不对就返回 null，再退回慢路径
                part = dl.readRangeFast(area, at, want);
                if (part == null) { fastMiss++; part = dl.readRange(area, at, want); }
            } catch (FlashError e) {
                String m = String.valueOf(e.getMessage());
                // 线掉了 / 串口写不出去：降块长救不了，直接往上报，交给断点续读
                if (m.contains("写串口失败") || m.contains("Error writing") || m.contains("USB")
                        || m.contains("串口掉线")) throw e;
                if (want <= 256) throw e;
                // 真是「这一档读不下来」才降档；而且必须连着两次，偶发一次超时不该把速度砍半。
                bad++;
                if (bad >= 2) {
                    chunk = Math.max(256, chunk / 2);
                    if (area == 2) cpsChunk2 = chunk; else cpsChunk = chunk;
                    say("  大块连着两次没成，降到 " + chunk + " 字节（稳一阵会自动升回去）");
                    bad = 0;
                    good = 0;
                }
                Loader.sleep(120);
                continue;                        // 下一轮按当前块长重试，快路径优先
            }
            if (part == null || part.length == 0) {
                miss++;
                if (miss >= 3) {
                    // 走到固件窗口尽头（或电台真不理了）。已经读到的部分是干净的，留着比整份作废有用：
                    // 调用方按实际长度存，info.txt 里也会写清读到哪。
                    if (done > 0) {
                        say("  0x" + Integer.toHexString(at) + " 往后不给了：按固件窗口尽头处理，已读的 "
                                + (done / 1024) + " KB 留着");
                        return java.util.Arrays.copyOf(out, done);
                    }
                    throw new FlashError("区 " + area + " 读到 0x" + Integer.toHexString(at)
                            + " 就不给了（连着三次没答）");
                }
                Loader.sleep(400);
                continue;
            }
            miss = 0;
            bad = 0;
            good++;
            if (chunk < chunkMax && good >= 128) {          // 连着 128 帧都顺：试着升回来
                chunk = Math.min(chunkMax, chunk * 2);
                if (area == 2) cpsChunk2 = chunk; else cpsChunk = chunk;
                say("  连续顺了 128 帧，块长升回 " + chunk + " 字节");
                good = 0;
            }
            int use = Math.min(part.length, want);
            System.arraycopy(part, 0, out, done, use);
            done += use;
            if (cb != null) cb.at(from + done, total);
            if (done % 0x20000 < chunk || done >= total - from) {   // 每 128 KB 报一次，既看得出快慢也不刷瀑布
                long ms = System.currentTimeMillis() - t0;
                long kbs = ms <= 0 ? 0 : (long) done * 1000 / ms / 1024;
                say("  读到 " + ((from + done) / 1024) + " / " + (total / 1024) + " KB（平均 " + kbs + " KB/s，"
                        + "每帧 " + chunk + " 字节）");
                if (part2 != null) {                                  // 顺手落断点，线掉了也不白读
                    try {
                        part2.seek(from);
                        part2.write(out, 0, done);
                    } catch (Throwable ignored) { }
                }
            }
        }
        if (fastMiss > 0) say("  快路径有 " + fastMiss + " 帧没对上，都退回慢路径补齐了");
        // 区 1 的 0x7590–0x75FF 是电台在回包里替换掉的"活 VFO"，大块读会把它带进来。
        // 想拿到 flash 里的原字节，得按 32 字节一条读这一小段，再把它们贴回去。
        int patch = 0x7590 - base - from;
        if (area == 1 && patch >= 0 && patch + 0x70 <= out.length) {
            byte[] raw = new byte[0x70];
            boolean okAll = true;
            // 0x7590–0x75FF 正好 0x70 字节：3 整帧 32 字节 + 最后 16 字节。
            // 以前按 o < 0x70 循环、每帧拷 0x20，最后一帧要从 0x60 拷 32 字节到 112 字节的数组里，必然越界。
            for (int o = 0; o < 0x70; o += 0x20) {
                int n = Math.min(0x20, 0x70 - o);
                byte[] q = dl.cpsRead(1, 0x7590 + o, 0x20, 2);
                if (q == null || q.length < n) {
                    say("  0x7590 那 112 字节没读全（0x" + Integer.toHexString(o) + " 处缺 " + n + "），按电台给的原样存");
                    okAll = false;
                    break;
                }
                System.arraycopy(q, 0, raw, o, n);
            }
            if (okAll) {
                System.arraycopy(raw, 0, out, patch, 0x70);
                say("  0x7590–0x75FF 按 32 字节重读了一遍（避开电台替换的活 VFO）");
            }
        }
        return out;
    }

    /** 读一大片，每 64 KB 在日志里报一次进度（整片要十几分钟，不然看着像卡死）。 */
    byte[] readWithProgress(DebugLink dl, int base, int total) throws FlashError {
        return readWithProgress(dl, base, total, null);
    }

    byte[] readWithProgress(DebugLink dl, int base, int total, Prog cb) throws FlashError {
        byte[] out = new byte[total];
        int step = 0x10000;
        for (int done = 0; done < total; done += step) {
            if (lockCancel) throw new FlashError("你自己点了停止，这次什么都没存");
            int n = Math.min(step, total - done);
            byte[] part = dl.readMem(base + done, n);
            System.arraycopy(part, 0, out, done, n);
            if (cb != null) cb.at(done + n, total);
            say("  读到 " + (done + n) / 1024 + " / " + (total / 1024) + " KB");
        }
        return out;
    }

    /** 进度回调：读整片/程序区时用来喂锁定层。 */
    interface Prog { void at(long done, long total); }

    /** 只把码表那一块（区 1 的 0–0x8000）读出来，不存盘。 */
    byte[] readChannelArea() {
        return readChannelArea(null);
    }

    byte[] readChannelArea(Prog cb) {
        Port p = cable();
        if (p == null) return null;
        DebugLink dl = new DebugLink(p, 2000);
        // 先探几个关键地址，日志里能看出这台固件的码表到底落在哪一段（只读，不动电台）
        for (int probe : new int[]{0x0, 0x3790, 0x7B1C0, 0x9B1C0}) {
            try {
                byte[] h = dl.cpsRead(1, probe, 32, 1);
                say("  探 0x" + Integer.toHexString(probe) + " → "
                        + (h == null || h.length == 0 ? "没回" : h.length + "B " + hexHead(h, 16)));
            } catch (Throwable t) {
                say("  探 0x" + Integer.toHexString(probe) + " → " + t.getMessage());
            }
        }
        // 码表各家落点不同：原厂/中文优化在区 1 的 0x1000 一带，OpenDMR 系在 0x1600（设置）和
        // 0x3790（前 128 条信道）。统一读区 1 开头这 32 KB，两族都在里面，一台机器十来秒。
        int start = 0, max = 0x8000, block = 4096;
        int base = 0;
        cpArea = 0;
        try { base = cpBaseOf(dl); } catch (Throwable t) { say("  探码表基址没成：" + t.getMessage()); }
        java.io.ByteArrayOutputStream acc = new java.io.ByteArrayOutputStream();
        for (int off = 0; off < max; off += block) {
            int addr = base + start + off;
            byte[] part;
            try {
                part = readCp(dl, off, Math.min(block, max - off));
            } catch (FlashError e) {
                say("  0x" + Integer.toHexString(addr) + " 处读不动：" + e.getMessage());
                break;
            }
            if (part == null || part.length == 0) { say("  0x" + Integer.toHexString(addr) + " 处被拒，停。"); break; }
            acc.write(part, 0, part.length);
            if (cb != null) cb.at(acc.size(), max);
            say("  读到 0x" + Integer.toHexString(addr + part.length)
                    + (blankBlock(part) ? "（这一页没内容）" : ""));
            if (part.length < block) break;
            if (lockCancel) { say("  你点了停止，就存到这儿"); break; }
        }
        return acc.size() == 0 ? null : acc.toByteArray();
    }

    /** 整段几乎全是 0xFF / 0x00：等于没读到东西（常见于码表地址猜错），别当成备份存下来。
     *  OpenDMR 这类码表是一格一格的（空隙全是 FF），所以阈值不能按 90% 判，只要有 256 字节实数就算有货。 */
    boolean blankBlock(byte[] b) {
        if (b == null || b.length == 0) return true;
        int ff = 0, zero = 0;
        for (byte x : b) {
            if ((x & 0xFF) == 0xFF) ff++;
            else if (x == 0) zero++;
        }
        int live = b.length - Math.max(ff, zero);
        return live < 256;
    }

    /** 线没通/没认到电台：也在锁定层里说清楚（只在日志里说，等于没说）。 */
    void lockNoRadio(String what, Runnable retry) {
        lockEnd("线没通", "手机没认到电台",
                "查这三条，改好点下面按钮：\n"
                        + "① 写频线两头插到底（USB 端、对讲机那端都要到底）\n"
                        + "② 电台正常开机（关机、更新模式都不行）\n"
                        + "③ 手机弹「允许访问 USB 设备」时点允许\n\n"
                        + "这次的「" + what + "」还没开始，电台一点都没动。",
                false, "再试一次", retry);
    }

    /**
     * 这次读失败，能不能算「这版固件把 A5 5A 调试通道关着」？
     * 只有「没认出调试链路（dbgOk=false）+ 电台明确回 2D 拒绝」才算。
     * 通道本来是通的、只是这次超时/拔线/点停止 —— 一律不算：不能因为一次偶发失败
     * 就把这台机器永久降成慢通道（那个标记会写进手机，重启也不消）。
     */
    boolean dbgClosed(Throwable t) {
        if (dbgOk) return false;
        String m = String.valueOf(t == null ? null : t.getMessage());
        return m.contains("2D") || m.contains("'-'");
    }

    /**
     * 这台能读整片吗、走哪条路？
     * App 刚开、用户还没点「读固件」时 radioMode 是空的，但 CPS 通常照样能读整片——
     * 以前这里直接按「没认电台」放弃，结果整机备份悄悄只剩码表。现在只要调试链路没确认通，就走 CPS。
     */
    boolean useCps() {
        return "cps".equals(readPath()) || !dbgOk;
    }

    /**
     * 区 1 到底能读多长（固件窗口）。OpenDMR 系的窗口从物理 0x700000 起，16 MB 的芯片只剩 9 MB
     * （0x900000）；地址一过界固件直接回 '-'。按芯片容量死读会让整片读到 9 MB 就断、整份作废，
     * 所以这里先二分探一遍，再按探到的长度读。
     */
    int cpsWindow(Port p, DebugLink dl, int chipBytes) {
        if (chipBytes <= 0x1000) return chipBytes;
        int lo = 0, hi = chipBytes;                  // lo 读得到、hi 读不到
        for (int i = 0; i < 14 && hi - lo > 0x1000; i++) {
            int mid = ((lo + hi) / 2) & ~0xFFF;
            if (mid <= lo) break;
            byte[] q = null;
            try { q = dl.cpsRead(1, mid, 0x20, 1); } catch (Throwable ignored) { }
            if (q != null && q.length >= 0x20) lo = mid; else hi = mid;
        }
        int win = hi > 0 ? hi : chipBytes;
        if (win < chipBytes) {
            say("这版固件区 1 只开放 0x0–0x" + Integer.toHexString(win) + "（" + Firmware.pretty(win)
                    + "），再往上回 '-'；下面 " + Firmware.pretty(chipBytes - win) + " 是原厂数据区，固件不给读");
        }
        if (win != cpsWinBytes) {
            cpsWinBytes = win;
            getSharedPreferences("dm32", MODE_PRIVATE).edit().putInt("cpsWin", win).apply();
        }
        return win;
    }

    /** 区 1 窗口（0 = 还没探过）。整片相关的文案按它说话，别写死 16 MB。 */
    int cpsWinBytes;

    /** 按实测 7.8 KB/s 估整片要读多久（分钟）。 */
    int wholeMin(int bytes) {
        if (bytes <= 0) return 1;
        return (int) Math.max(1, (bytes / 8000L + 59) / 60);
    }

    /** 芯片容量：先按当前通道问；问不到再用 CPS 问一次（没认电台时 A5 问不出来，CPS 往往能）。 */
    int chipKb(Port p, DebugLink dl) {
        int kb = 0;
        if (useCps()) {
            kb = cpsChipKbOf(p);
        } else {
            try { kb = dl.flashKb(); } catch (FlashError ignored) { }
            if (kb <= 0) {
                kb = cpsChipKbOf(p);
                if (kb > 0) say("调试链路问不到容量，改用 CPS 问：" + kb + " KB");
            }
        }
        return kb;
    }

    /** 备份整片：先问芯片多大，再按实际大小读（这台机器可能是 8 MB）。 */
    void doBackupWholeFlash() {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return; }
        Port p = cable();
        if (p == null) { say("线没通，插好再来"); lockNoRadio("整片备份", this::doBackupWholeFlash); return; }
        DebugLink dl = new DebugLink(p, 2000);
        int kb = chipKb(p, dl);
        if (kb <= 0 || kb > 32768) kb = 16384;
        int total = kb * 1024;
        if (useCps()) total = cpsWindow(p, dl, total);
        say("电台报的芯片容量 " + kb + " KB，这次能读 " + Firmware.pretty(total) + "，开始读（别断电、别拔线）……");
        lockOpen("正在备份 · 别动线", "正在读整片 " + Firmware.pretty(total),
                "这次是这台机器能拿到的最全一份，约 " + wholeMin(total) + " 分钟。读完之前别拔线、别切 App、别人为关机。");
        try {
            byte[] mem = useCps()
                    ? readFlashCps(p, 1, 0, total, this::lockAt)
                    : readWithProgress(dl, 0x03000000, total, this::lockAt);
            clearFlashNoRead();                 // 读下来了就说明它不成立，顺手把这个旧标记清掉
            String name = bkFileName("整片备份", "bin");
            String where = save(name, mem);
            String sha = Firmware.sha256(mem);
            say("存到：" + where);
            say("sha256 " + sha);
            markBackup("flash", name, mem.length);
            releaseRadio();
            lockEnd("备份完成", "整片已经存到手机",
                    "文件：" + name + "\n大小：" + Firmware.pretty(mem.length)
                            + "\nSHA-256：" + sha.substring(0, 16) + "…\n存到：" + where
                            + radioIdleTip(), true, () -> showTab(1));
        } catch (FlashError e) {
            say("读失败：" + e.getMessage());
            String why = e.getMessage() == null ? "" : e.getMessage();
            if (why.contains("停止")) {
                lockEnd("已停止", "这次没存", "点「停止」时还没读完，为了不留半截文件，这次什么都没写。想存就再来一次。",
                        false, () -> doBackupWholeFlash());
            } else if (dbgClosed(e)) {
                say("这台固件的 A5 5A 调试通道没开（回 2D 拒绝）。OpenDMR 有些构建是关着的，RadioFoundry 全量版一般能读；关着的时候只有码表（32 KB）读得出来。");
                flashNoRead = true;
                getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("flashNoRead", true).apply();
                lockEnd("读不动", "整片读不出来",
                        why + "\n\n这台固件的调试通道没开，只能先备份信道（码表 32 KB）。"
                                + "\n\n点下面按钮，改存信道。"
                                + "\n\n（这个「读不动」的标记会在下次认电台时重新判一次："
                                + "要是换了固件、通道通了，它会自动消掉，不用手动清。）",
                        false, "改存信道", this::doBackupChannel);
            } else {
                say("这次没读完：" + why + "（调试通道是通的，不算固件不让读）");
                lockEnd("这次没读完", "一个字节都没存",
                        why + "\n\n调试通道本身是通的，这次多半是线松了、电台被碰了或者中途超时。\n"
                                + "电台一点都没动，插好线再来一次就行。",
                        false, "再试一次", () -> doBackupWholeFlash());
            }
        }
    }

    /** 备份整机：能读的全读（整片 + 码表），打成一个 zip，附 info.txt。 */
    void backupWhole() {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return; }
        Port p = cable();
        if (p == null) { say("线没通，插好再来"); lockNoRadio("整机备份", this::backupWhole); return; }
        say("整机备份：先看这台能读什么……");
        DebugLink dl = new DebugLink(p, 2000);
        byte[] flash = null;
        int kb = chipKb(p, dl);
        int total = (kb > 0 && kb <= 32768) ? kb * 1024 : 0;
        // 区 1 只开放一段（这台 0x900000 = 9 MB）。不先问清楚，读到边界就整份作废。
        if (total > 0 && useCps()) total = cpsWindow(p, dl, total);
        lockOpen("正在备份 · 别动线", "正在整机备份",
                "能读的全读一遍再打包（" + (total > 0 ? Firmware.pretty(total) + "，约 " + wholeMin(total) + " 分钟"
                        : "按固件肯给的范围") + "，这版固件一次只肯给一小段）。别拔线、别切 App、别人为关机。");
        if (kb <= 0) say("两条路都问不到芯片容量，跳过整片，只存码表");
        if (total > 0) {
            // 断点文件：20 分钟的读里线掉一次不该白读。上次读到哪，这次就从哪接着读。
            final java.io.File pfile = new java.io.File(getFilesDir(), "整片.part");
            int got = 0;
            boolean partFull = false;              // 断点文件里已经是一整片（上次读满才出错的情况）
            if (pfile.exists()) {
                long pl = pfile.length();
                int pt = getSharedPreferences("dm32", MODE_PRIVATE).getInt("partTotal", 0);
                if (pl == total && pt == total) {
                    partFull = true;
                    got = (int) pl;
                    say("断点文件里已经是一整片（" + (total / 1024) + " KB 都在），这次不用再读一遍");
                } else if (pl > 0 && pl < total && pt == total) {
                    got = (int) pl;
                    say("找到断点：上次读到 " + (got / 1024) + " / " + (total / 1024) + " KB，从这儿接着读");
                } else {
                    pfile.delete();
                    got = 0;
                }
            }
            getSharedPreferences("dm32", MODE_PRIVATE).edit().putInt("partTotal", total).apply();
            java.io.RandomAccessFile raf = null;
            try {
                if (!partFull) {
                    say("读整片 " + (total / 1024) + " KB（区 1 窗口 0x0–0x" + Integer.toHexString(total) + "）"
                            + (got > 0 ? "，从 " + (got / 1024) + " KB 接着读" : "")
                            + "，按实测速度要 " + wholeMin(total - got) + " 分钟，别断电……");
                }
                if (useCps()) {
                    try {
                        raf = new java.io.RandomAccessFile(pfile, "rw");
                    } catch (java.io.IOException io) {
                        throw new FlashError("断点文件打不开：" + io.getMessage());
                    }
                    byte[] tail = partFull ? new byte[0]
                            : readFlashCpsFrom(p, 1, 0, total, got, this::lockAt, raf);
                    byte[] all = new byte[got + tail.length];
                    if (got > 0) {
                        try { raf.seek(0); raf.readFully(all, 0, got); }
                        catch (java.io.IOException io) { throw new FlashError("断点文件读不回来：" + io.getMessage()); }
                    }
                    System.arraycopy(tail, 0, all, got, tail.length);
                    flash = all;
                    if (flash.length >= total) {
                        pfile.delete();                        // 读全了，断点文件作废
                        say("整片读完 " + flash.length + " 字节，断点文件已清");
                    } else {
                        pfile.delete();                        // 正常收尾（走到窗口尽头）也别留着，免得下次误续
                        say("整片只拿到 " + flash.length + " 字节（按固件窗口的尽头算）");
                    }
                } else {
                    flash = readWithProgress(dl, 0x03000000, total, this::lockAt);
                    say("整片读到 " + flash.length + " 字节");
                }
            } catch (FlashError e) {
                String why = e.getMessage() == null ? "" : e.getMessage();
                long have = 0;
                try { have = pfile.exists() ? pfile.length() : 0; } catch (Throwable ignored) { }
                if (have > 0 && !why.contains("停止") && !dbgClosed(e)) {
                    say("整片这次断了：" + why);
                    say("已读的 " + (have / 1024) + " KB 已经在断点文件里；插好线再点「备份整机」会自己接着读，不重头来");
                    lockEnd("读断了 · 断点留着", "已经读到 " + (have / 1024) + " KB",
                            "这次不是固件不给读，是线/串口这边断了：\n" + why + "\n\n"
                                    + "已读的 " + Firmware.pretty((int) have) + " 已经落到断点文件里，没白读。\n\n"
                                    + "① 写频线两头插到底，手机那头的接头别晃\n"
                                    + "② 电台保持正常开机\n"
                                    + "③ 好了点下面「接着读」，从 " + (have / 1024) + " KB 处续上，剩下的约 "
                                    + wholeMin((int) Math.max(0, total - have)) + " 分钟。",
                            true, "接着读", this::backupWhole);
                    return;
                }
                if (why.contains("停止")) {
                    // 用户自己按了停止：这是一次明确的中止，不能接着"只存码表"糊一份半截包出来
                    say("你点了停止：整机备份中止，这次什么都不存");
                    lockEnd("已停止", "这次什么都没存",
                            "点「停止」时整片还没读完。为了不留一个半截的包，这次一个字节都没写。\n\n"
                                    + "想存就再来一次（这份 " + Firmware.pretty(total > 0 ? total : 9 * 1024 * 1024)
                                    + "，约 " + wholeMin(total > 0 ? total : 9 * 1024 * 1024) + " 分钟，中途别拔线）。电台一点都没动。",
                            false, () -> backupWhole());
                    return;
                }
                if (dbgClosed(e)) {
                    say("整片没读动：" + why + "——这台不带调试链路，只存码表");
                    flashNoRead = true;
                    getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("flashNoRead", true).apply();
                } else {
                    say("整片这次没读成：" + e.getMessage() + "——调试通道是通的，按偶发失败处理，这次只存码表");
                }
            } catch (Throwable t) {
                // 读这段里除了 FlashError 还可能有别的运行时异常（以前 0x7590 补丁越界就是这样）。
                // 那种情况下界面会一直挂着 100% 不结束，人以为读完了其实什么都没存。
                say("整片读到收尾这一步出错：" + t);
                long have = 0;
                try { have = pfile.exists() ? pfile.length() : 0; } catch (Throwable ignored) { }
                if (have > 0 && !lockCancel) {
                    lockEnd("读完了但收尾出错 · 断点留着", "已经读到 " + (have / 1024) + " KB",
                            "整片的字节已经落到断点文件里了，出错的是收尾那一步：\n" + t + "\n\n"
                                    + "点「接着读」会直接用断点文件里的数据，不用再花 "
                                    + wholeMin(total) + " 分钟重读。",
                            false, "接着读", this::backupWhole);
                    return;
                }
            } finally {
                if (raf != null) { try { raf.close(); } catch (Throwable ignored) { } }
            }
        } else {
            say("这台问不到芯片容量（多半不带调试链路），跳过整片，只存码表");
        }
        byte[] cp = null;
        try {
            cp = readChannelArea(this::lockAt);
            if (cp != null) say("码表读到 " + cp.length + " 字节");
        } catch (Exception e) {
            say("码表没读动：" + e.getMessage());
        }
        if (flash == null && cp == null) {
            say("一片都没读到，这次什么都没存");
            releaseRadio();                     // 读失败也要放电台回来，别让它一直挂在「CPS / 读取」
            lockEnd("没读到", "这次什么都没存",
                    "这台的程序区和信道都没读出来：多半是固件把调试通道关着，而且串口没认到电台（正常开机、线插到底再试）。"
                            + radioIdleTip(), false, null);
            return;
        }

        // 码表这块正常是 32 KB（区 1 的 0–0x8000）。只读到一半必须说清楚：
        // 半截码表拿去写回，等于拿残缺数据盖电台，比压根没备份更糟。
        final boolean cpShort = cp != null && cp.length < 0x8000;
        if (cpShort) say("码表只读到 " + cp.length + " 字节（正常 32768），这份不完整，不能拿去写回");

        // 官方备份里除了整片和码表，还有两小块：区 9 的 radio-info 和区 10 的安全寄存器。
        // 它们不占多少时间，却是"这台机器独一份"的凭据，一并收进包里。
        byte[] radioInfo = readSmall(dl, 9, 0, 128);
        byte[] security = null;
        int secGot = 0;
        java.io.ByteArrayOutputStream secBuf = new java.io.ByteArrayOutputStream();
        for (int a : new int[]{0x1000, 0x2000, 0x3000}) {
            byte[] q = readSmall(dl, 10, a, 256);
            if (q == null) { say("  区 10 的 0x" + Integer.toHexString(a) + " 没给（这版固件不开放安全寄存器）"); continue; }
            secBuf.write(q, 0, q.length);
            secGot++;
        }
        // 所有读都在上面做完了：先把电台放回来（'C' 5 关掉 CPS 屏、'C' 6 0 存设置后复位），再慢慢打包。
        // 以前这里漏了这一步，读完整机屏幕就一直挂在「CPS / Reading」，只能手动关机再开。
        releaseRadio();
        if (secGot > 0) security = secBuf.toByteArray();

        StringBuilder info = new StringBuilder();
        info.append("DM32 工具箱 · 整机备份\n");
        info.append("时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append('\n');
        info.append("电台：").append(friendlyRadio()).append('\n');
        info.append("芯片容量：").append(kb > 0 ? kb + " KB" : "问不到").append('\n');
        if (cpsWinBytes > 0 && kb > 0 && cpsWinBytes < kb * 1024) {
            info.append("固件窗口：区 1 只开放 0x0–0x").append(Integer.toHexString(cpsWinBytes)).append("（")
                    .append(Firmware.pretty(cpsWinBytes)).append("）；再往上固件回 '-'，下面 ")
                    .append(Firmware.pretty(kb * 1024 - cpsWinBytes)).append(" 是原厂数据区，这套固件不给读\n");
        }
        info.append("芯片 UID：").append(chipUid == null ? "未知" : chipUid).append('\n');
        info.append("\n文件：\n");
        if (flash != null) info.append("  flash.bin                ").append(flash.length).append(" 字节  sha256 ").append(Firmware.sha256(flash)).append('\n');
        if (cp != null) {
            info.append("  codeplug.bin             ").append(cp.length).append(" 字节  sha256 ").append(Firmware.sha256(cp)).append('\n');
            info.append("    段：0x0–0x3790 设置 / 0x3790–0x6000 信道 1–128 / 0x6000–0x8000 选项\n");
            info.append("    写回时只写变了的字节，设置尾巴 0x604B–0x6060 永不写\n");
        }
        if (radioInfo != null) info.append("  radio-info.bin           ").append(radioInfo.length).append(" 字节  sha256 ").append(Firmware.sha256(radioInfo)).append('\n');
        if (security != null) info.append("  security-registers.bin   ").append(security.length).append(" 字节（区 10 的 ")
                .append(secGot).append(" 段）  sha256 ").append(Firmware.sha256(security)).append('\n');
        info.append("  backup.json              每个文件的地址、大小、SHA-256（机器可读）\n");
        info.append("\n说明：flash.bin 是数据 flash 能得到的那一段（区 1 的 0 起，物理 0x700000 起）；")
            .append("芯片是 16 MB，低 7 MB 是原厂数据区，这版固件的 CPS 不给读，要读就得进下载模式直读，风险太大，App 不做。\n")
            .append("     codeplug.bin 是码表那一块（区 1 的 0–0x8000）。\n");
        info.append("radio-info.bin / security-registers.bin 是这台机器独一份的凭据，官方网页工具也一并收。\n");
        info.append("要还原：码表用「备份」页的「从备份写回码表」（可以只勾信道）；整片只能刷回同一族的固件。\n");

        try {
            // 直接流式写进私有目录的 .part：整机包里有 16 MB 整片，先在内存里拼
            // ByteArrayOutputStream 会再翻一倍（低端机直接 OOM），而且中途被杀还会留半截。
            String zn = bkFileName(flash != null ? "整机备份" : "部分备份", "zip");
            File tmp = new File(privDir(), zn + ".part");
            long size;
            java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(
                    new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp), 65536));
            try {
                if (flash != null) putZip(zo, "flash.bin", flash);
                if (cp != null) putZip(zo, "codeplug.bin", cp);
                if (radioInfo != null) putZip(zo, "radio-info.bin", radioInfo);
                if (security != null) putZip(zo, "security-registers.bin", security);
                putZip(zo, "backup.json", manifestJson(flash, cp, radioInfo, security, kb, secGot).getBytes("UTF-8"));
                putZip(zo, "info.txt", info.toString().getBytes("UTF-8"));
                putZip(zo, "README.txt", readmeTxt().getBytes("UTF-8"));
            } finally {
                zo.close();
            }
            size = tmp.length();
            File dst = new File(privDir(), zn);
            if (dst.exists() && !dst.delete()) throw new java.io.IOException("旧包删不掉");
            if (!tmp.renameTo(dst)) throw new java.io.IOException("包改不成正式名");
            String zw = saveFile(zn, dst);
            say("存到：" + zw);
            say("包里：" + (flash != null ? "整片 + " : "") + (cp != null ? "码表 + " : "")
                    + (radioInfo != null ? "radio-info + " : "") + (security != null ? "安全寄存器 + " : "")
                    + "backup.json + info.txt + README.txt");
            if (flash != null) markBackup("whole", zn, size);
            if (cp != null && !cpShort) markBackup("cp", zn, size);
            lockEnd(cpShort ? "备份不全" : "备份完成", cpShort ? "码表只读到一半" : "整机已经打包存好",
                    "文件：" + zn + "\n大小：" + Firmware.pretty((int) size)
                            + "\n包里：" + (flash != null ? "整片 + " : "") + (cp != null ? "码表 + " : "")
                            + (radioInfo != null ? "radio-info + " : "") + (security != null ? "安全寄存器 + " : "")
                            + "清单和说明"
                            + "\n存到：" + zw
                            + (cpShort ? "\n\n⚠ 码表只读到 " + cp.length + " 字节（正常 32768）：串口这次掉了包。"
                            + "这份存着看可以，别拿它写回电台。拔插一次线再备份一遍。"
                            : "\n\n以后要写回：备份页「从备份写回码表」里勾要写的那几块。")
                            + radioIdleTip(),
                    !cpShort, cpShort ? (Runnable) null : () -> showTab(1));
        } catch (Exception e) {
            say("打包失败：" + e.getMessage());
        }
    }

    /** 读一小块，读不到就是 null（不算失败）：官方备份里的 radio-info / 安全寄存器就这么取。 */
    byte[] readSmall(DebugLink dl, int area, int addr, int len) {
        try {
            byte[] b = dl.cpsRead(area, addr, len, 2);
            return (b != null && b.length >= len) ? b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 备份包里的 machine-readable 清单（对应官方的 backup.json）。 */
    String manifestJson(byte[] flash, byte[] cp, byte[] radioInfo, byte[] security, int kb, int secGot) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"format\": \"dm32-toolbox-backup/1\",\n");
        sb.append("  \"when\": \"").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append("\",\n");
        sb.append("  \"radio\": \"").append(jsonEsc(friendlyRadio())).append("\",\n");
        sb.append("  \"chip_kb\": ").append(kb).append(",\n");
        sb.append("  \"chip_uid\": \"").append(chipUid == null ? "" : jsonEsc(chipUid)).append("\",\n");
        sb.append("  \"codeplug_base\": ").append(cpBaseOff == Integer.MIN_VALUE ? 0 : cpBaseOff).append(",\n");
        sb.append("  \"parts\": [\n");
        java.util.ArrayList<String> ps = new java.util.ArrayList<>();
        if (flash != null) ps.add(part("spi-flash", "flash.bin", 0, flash));
        if (cp != null) ps.add(part("codeplug", "codeplug.bin", 0, cp));
        if (radioInfo != null) ps.add(part("radio-info", "radio-info.bin", 0, radioInfo));
        if (security != null) ps.add(part("security-registers", "security-registers.bin", 0x1000, security));
        for (int i = 0; i < ps.size(); i++) sb.append("    ").append(ps.get(i)).append(i + 1 < ps.size() ? ",\n" : "\n");
        sb.append("  ],\n");
        sb.append("  \"security_blocks\": ").append(secGot).append("\n");
        sb.append("}\n");
        return sb.toString();
    }

    String part(String what, String file, int addr, byte[] data) {
        return "{\"what\": \"" + what + "\", \"file\": \"" + file + "\", \"addr\": " + addr
                + ", \"size\": " + data.length + ", \"sha256\": \"" + Firmware.sha256(data) + "\", \"complete\": true}";
    }

    String jsonEsc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " / ");
    }

    /** 包里的 README：给人看的，说清每个文件是什么、怎么还原。 */
    String readmeTxt() {
        return "DM32 原生工具箱 · 整机备份包\n"
                + "==============================\n\n"
                + "包里有什么：\n"
                + "  flash.bin                数据 flash 的可得段（区 1 的 0 起，物理 0x700000 起，9 MB）。\n"
                + "                           芯片是 16 MB；低 7 MB 是原厂数据区，这版固件不给读，强读要进下载模式，会弄成砖，不做。\n"
                + "  codeplug.bin             码表 32 KB。0x0–0x3790 设置、0x3790–0x6000 信道 1–128、0x6000–0x8000 选项。\n"
                + "  radio-info.bin           区 9 的电台信息（机型、固件版本、芯片容量）。\n"
                + "  security-registers.bin   区 10 的安全寄存器 3×256 字节（出厂校准，换台就没了）。\n"
                + "  backup.json              每个文件的地址、大小、SHA-256。\n"
                + "  info.txt                 同一份内容，给人看的中文版。\n\n"
                + "怎么还原：\n"
                + "  码表 → App「备份」页 →「从备份写回码表」，可以只勾「信道 1–128」这一块；\n"
                + "         App 只写和电台现有内容不一样的字节，设置尾巴 0x604B–0x6060 永不写。\n"
                + "  整片 → 用「刷写」页刷回同一族的固件；跨族（原厂 ↔ OpenDMR 系）刷之前先确认这台的校准区能保住。\n\n"
                + "注意：\n"
                + "  换电台别串着用。SHA-256 不一样就是内容不一样；security-registers 和 radio-info 对不上就不是同一台。\n";
    }

    void putZip(java.util.zip.ZipOutputStream zo, String name, byte[] data) throws java.io.IOException {
        zo.putNextEntry(new java.util.zip.ZipEntry(name));
        zo.write(data);
        zo.closeEntry();
    }

    /** 一键备份：按电台类型挑一条能走的路，失败就换下一条。 */
    void backupAuto() {
        Port p = cable();
        if (p == null) { say("线没通，插好再来"); lockNoRadio("整机备份", this::backupAuto); return; }
        say("开始备份（先按信道区试）……");
        boolean ok = doBackupChannel();
        if (!ok && radioMode != null && radioMode.contains("RadioFoundry")) {
            say("信道区没读动，换程序区这条路（先读 4 MB）");
            doBackupProgram(4096);
        } else if (!ok) {
            say("这次没读到：可能电台不在开放固件上，或者线没插到底。也可以在上面单独点「备份程序区」试试。");
        }
    }

    boolean doBackupChannel() {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return false; }
        Port p = cable();
        if (p == null) { lockNoRadio("信道备份", this::doBackupChannel); return false; }
        lockOpen("正在备份 · 别动线", "正在读信道（码表）",
                "约半分钟。别拔线、别切 App。这一步只读，不改电台。");
        byte[] all = readChannelArea(this::lockAt);
        if (all == null) {
            int echo = (port instanceof TracePort) ? ((TracePort) port).echoHits : 0;
            if (echo >= 2) {
                linkLoop = true;
                say("一个字都没读到：发出去的字节原样弹回来 " + echo + " 次，这条线在回环，信号没进电台。");
                refreshStatus();
                lockEnd("线在回环", "信号没进电台",
                        "App 发出去的字节原样弹回来了 " + echo + " 次 —— 数据根本没走进电台。\n"
                                + "不是固件的问题，也不是 App 的问题。\n\n"
                                + "按这三条查：\n"
                                + "① 2.5/3.5 两个插头都要插到底（要听到第二声「咔」）\n"
                                + "② 插的是写频口，不是耳机口\n"
                                + "③ 这条线里得有串口那两根（有些线只供电/只有音频）\n\n"
                                + "这次什么都没存，电台一点都没动。",
                        false, "再试一次", this::doBackupChannel);
                return false;
            }
            say("一个字都没读到。按这三条查：① 电台正常开机（不是关机或更新模式，更新模式只能刷不能读）；② 写频线两头插到底；③ 手机没把这条线给别的 App 占着。");
            lockEnd("没读到", "信道没读出来",
                    "电台一个字都没回。查这三条，改好点下面按钮：\n"
                            + "① 电台正常开机（关机、更新模式都不行——更新模式只能刷不能读）\n"
                            + "② 写频线两头插到底\n"
                            + "③ 手机没把这条线让给别的 App\n\n"
                            + "这次什么都没存，电台一点都没动。", false, "再试一次", this::doBackupChannel);
            return false;
        }
        if (blankBlock(all)) {                 // 全 FF / 全 0：地址对不上，别拿它当备份
            say("读到 " + all.length + " 字节，但整段是空的（全 FF/全 0），说明码表不在这儿，不当备份。");
            lockEnd("读到的是空白", "这次没存任何东西",
                    "从区 1 的 0x0 读了 " + Firmware.pretty(all.length) + "，但整段是空的（全 FF 或全 0）。\n\n"
                            + "意思是这版固件的码表不在这个地址，读出来的不是你的信道。\n"
                            + "所以这次没有存文件、也没记成「已备份」——免得以后拿空白底稿去刷。\n\n"
                            + "电台一点都没动。",
                    false, "再试一次", this::doBackupChannel);
            return false;
        }
        say("读到 " + all.length + " 字节（区 1 开头 32 KB）");
        String cpName = bkFileName("码表备份", "bin");
        String cpWhere = save(cpName, all);
        say("存到：" + cpWhere);
        markBackup("cp", cpName, all.length);
        String proof = "";
        try {
            if (all.length > OpenFw.EE + 0x3790 + 16) {
                String n1 = Text.decode(all, OpenFw.EE + 0x3790, 16).trim();
                if (n1.length() > 0) proof = "\n\n核对：信道 1 的名字读出来是「" + n1 + "」，和电台屏幕上的一致就没问题。";
            }
        } catch (Throwable ignored) { }
        String cardName = cpName.replace(".bin", "") + "_信息卡.txt";
        String cardTxt = cpCard(all, cpName, cpWhere,
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()), null);
        save(cardName, cardTxt.getBytes(java.nio.charset.Charset.forName("UTF-8")));
        say("信息卡一并存好：" + cardName);
        String[] chSum = cpChannels(all);
        releaseRadio();
        lockEnd("备份完成", "码表已经存到手机",
                "文件：" + cpName + "\n大小：" + Firmware.pretty(all.length) + "\n存到：" + cpWhere + proof
                        + "\n\n备份段里前 128 条信道，认出 " + chSum[0] + " 条"
                        + (chSum[1].isEmpty() ? "" : "：\n" + chSum[1])
                        + "\n\n信息卡（同目录 " + cardName + "）里记了这台机型、固件版本、SHA-256，以后一眼能分清是哪台存的。"
                        + (flashNoRead
                        ? "\n固件本体（程序区）：这台调试链路关着，只能走 CPS 慢通道，几分钟能存。"
                        : "\n固件本体（程序区）：想留一份就在「备份电台」卡最下面点「导出当前固件」。")
                        + radioIdleTip(), true, null);
        Codeplug.Table t = Codeplug.parse(all);
        if (t != null) say("这份备份里能找到频道块（0x" + Integer.toHexString(t.pageAddr) + "），" + t.channels.size() + " 条，能当还原底稿。");
        else say("这份备份按原始字节存着（这版固件不是原厂码表布局，这不影响还原）。");
        return true;
    }

    void doBackupProgram(int kb) {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return; }
        Port p = cable();
        if (p == null) { say("线没通，插好再来"); final int kk = kb; lockNoRadio("程序区备份", () -> doBackupProgram(kk)); return; }
        lockOpen("正在备份 · 别动线", "正在读程序区 " + (kb / 1024) + " MB",
                "读完之前别拔线、别切 App、别人为关机。这一步只读，不改电台。");
        say("开始读 " + kb + " KB，约 " + Math.max(1, kb / 1024) + " 分钟……");
        try {
            DebugLink dl = new DebugLink(p, 1500);
            byte[] mem;
            if (useCps()) {
                say("调试链路没开，改走 CPS 慢通道（区 5，MCU 程序区）……");
                mem = readFlashCps(p, 5, 0, kb * 1024, this::lockAt);
            } else {
                mem = readWithProgress(dl, 0x03000000, kb * 1024, this::lockAt);
            }
            clearFlashNoRead();
            String name = bkFileName("程序区备份", "bin");
            String where = save(name, mem);
            String sha = Firmware.sha256(mem);
            say("存到：" + where);
            say("sha256 " + sha);
            if (kb >= 1024) markBackup("prog", name, mem.length);
            releaseRadio();
            lockEnd("备份完成", "程序区已经存到手机",
                    "文件：" + name + "\n大小：" + Firmware.pretty(mem.length)
                            + "\nSHA-256：" + sha.substring(0, 16) + "…\n存到：" + where
                            + radioIdleTip(), true, () -> showTab(1));
        } catch (FlashError e) {
            say("读失败：" + e.getMessage());
            String why = e.getMessage() == null ? "" : e.getMessage();
            if (why.contains("停止")) {
                lockEnd("已停止", "这次没存", "点「停止」时还没读完，为了不留半截文件，这次什么都没写。想存就再来一次。",
                        false, () -> doBackupProgram(kb));
            } else if (why.contains("区 5") || why.contains("就不给了")) {
                area5No = true;
                getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("area5No", true).apply();
                say("这台固件不接「读 MCU 程序区」（CPS 区 5）——不是线的问题，是固件没开这条。");
                lockEnd("这台不给读程序区", "固件没开「读 MCU 程序区」这条",
                        why + "\n\n换一条路：外挂 flash 的整片（区 1）它给读，就用那条备份整片。\n"
                                + "整片里含着码表、设置和全部数据，刷坏救砖也够用；只有 MCU 自己的程序区读不出来。",
                        false, "改读整片", this::doBackupWholeFlash);
            } else if (dbgClosed(e)) {
                say("这台固件的 A5 5A 调试通道没开（回 2D 拒绝）。OpenDMR 有些构建是关着的，RadioFoundry 全量版一般能读；关着的时候只有码表（32 KB）读得出来。");
                flashNoRead = true;
                getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("flashNoRead", true).apply();
                lockEnd("读不动", "这台的程序区读不出来",
                        why + "\n\n这台固件的调试通道没开（原厂、OpenDMR 某些构建），只能先备份信道（码表 32 KB）。"
                                + "\n\n点下面按钮，改存信道。"
                                + "\n\n（这个「读不动」的标记会在下次认电台时重新判一次："
                                + "要是换了固件、通道通了，它会自动消掉，不用手动清。）",
                        false, "改存信道", this::doBackupChannel);
            } else {
                say("这次没读完：" + why + "（调试通道是通的，不算固件不让读）");
                lockEnd("这次没读完", "一个字节都没存",
                        why + "\n\n调试通道本身是通的，这次多半是线松了、电台被碰了或者中途超时。\n"
                                + "电台一点都没动，插好线再来一次就行。",
                        false, "再试一次", () -> doBackupProgram(kb));
            }
        }
    }

    String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    // ---------------------------------------------------------------- 备份存哪、叫什么
    String bkPrefix = "";       // 自定义文件名前缀；空 = 用默认的「DM32…备份_时间」
    String bkTreeUri = "";      // 自选存放目录（系统文件选择器给的 SAF 授权）；空 = 存「下载/DM32」
    String bkTreeName = "";     // 那个目录在人眼里的名字

    void loadBkPrefs() {
        android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
        bkPrefix = sp.getString("bkPrefix", "");
        bkTreeUri = sp.getString("bkTreeUri", "");
        bkTreeName = sp.getString("bkTreeName", "");
    }

    void saveBkPrefs() {
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putString("bkPrefix", bkPrefix)
                .putString("bkTreeUri", bkTreeUri)
                .putString("bkTreeName", bkTreeName).apply();
    }

    String bkWhere() {
        return bkTreeUri.isEmpty() ? "下载/DM32" : (bkTreeName.isEmpty() ? "自选目录" : bkTreeName);
    }

    /** 备份文件名：改过名就按「自定义名_时间」，没改就按「DM32码表备份_时间」。 */
    String bkFileName(String kind, String ext) {
        String p = bkPrefix == null ? "" : bkPrefix.trim();
        if (!p.isEmpty()) return p + "_" + stamp() + "." + ext;
        return "DM32" + kind + "_" + stamp() + "." + ext;
    }

    static final int REQ_BK_DIR = 4242;

    void pickBackupDir() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_BK_DIR);
        } catch (Throwable t) {
            lockEnd("换不了目录", "这台没有文件选择器", "系统里找不到「选择文件夹」这个界面。\n\n"
                    + "备份照旧存到「下载/DM32」，不耽误用。", false, null);
        }
    }

    /** 那个目录叫什么：从授权里问一句，问不到就用路径尾巴。 */
    String treeName(Uri tree) {
        try {
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            Uri doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id);
            android.database.Cursor c = getContentResolver().query(doc,
                    new String[]{android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && !n.trim().isEmpty()) return n;
                    }
                } finally { c.close(); }
            }
            return id;
        } catch (Throwable t) {
            return "自选目录";
        }
    }

    /** 把备份改名（文件留在原地，只换名字）。 */
    void renameBackup(File f) {
        String base = f.getName();
        if (base.toLowerCase().endsWith(".bin")) base = base.substring(0, base.length() - 4);
        EditText et = new EditText(this);
        et.setText(base);
        et.setSingleLine(true);
        themed()
                .setTitle("改名")
                .setMessage("只改这份备份的文件名，内容和「哪台、几信道」这些信息都不动。")
                .setView(et)
                .setNegativeButton("算了", null)
                .setPositiveButton("改名", (d, w) -> {
                    String nn = et.getText().toString().trim().replace("/", "_").replace("\\", "_");
                    if (nn.isEmpty()) return;
                    if (!nn.toLowerCase().endsWith(".bin")) nn = nn + ".bin";
                    File to = new File(f.getParentFile(), nn);
                    if (to.exists()) { lockEnd("改不了", "这个名字已经有了", "换一个名字再试。", false, null); return; }
                    if (f.renameTo(to)) { say("改名：" + f.getName() + " → " + nn); showTab(4); }
                    else lockEnd("改不了", "文件改不动", "这个目录不给改名（可能被系统占着）。", false, null);
                })
                .show();
    }

    /** 写进用户自选的那个文件夹（SAF）。写不进去返回 null，外面会退回到「下载/DM32」。 */
    String saveToTree(String name, byte[] data) {
        Uri doc = null;
        try {
            Uri tree = Uri.parse(bkTreeUri);
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            Uri dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id);
            String mime = name.toLowerCase().endsWith(".zip") ? "application/zip" : "application/octet-stream";
            doc = android.provider.DocumentsContract.createDocument(getContentResolver(), dir, mime, name);
            if (doc == null) { say("自选目录建不了文件，改存 下载/DM32"); return null; }
            OutputStream o = getContentResolver().openOutputStream(doc);
            o.write(data);
            o.close();
            return bkWhere() + "/" + name;
        } catch (Throwable t) {
            say("自选目录写不进去（" + t.getMessage() + "），改存 下载/DM32");
            // 建了却没写成的空文档要删掉：留着会让人以为「备份成功、只是 0 字节」
            if (doc != null) {
                try { android.provider.DocumentsContract.deleteDocument(getContentResolver(), doc); } catch (Throwable ignored) { }
            }
            return null;
        }
    }

    String save(String name, byte[] data) {
        String where = savePublic(name, data);
        savePriv(name, data);                  // 私有目录再存一份：既当核对依据，也防手滑删掉
        return where;
    }

    /**
     * 私有目录那份先写 名字.part，落盘（fsync）完再改名成正式名。
     * 备份中途被系统杀、掉电、拔线，都不会留下一个「大小对得上、内容却是半截」的文件。
     */
    boolean savePriv(String name, byte[] data) {
        File dst = new File(privDir(), name);
        File tmp = new File(privDir(), name + ".part");
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            try {
                o.write(data);
                o.flush();
                o.getFD().sync();
            } finally {
                o.close();
            }
            if (dst.exists() && !dst.delete()) throw new java.io.IOException("旧文件删不掉");
            if (!tmp.renameTo(dst)) throw new java.io.IOException("改不成正式名");
            return true;
        } catch (Throwable t) {
            say("私有目录这份没写成（" + t.getMessage() + "）");
            tmp.delete();
            return false;
        }
    }

    /** 把已经在磁盘上的整份文件送到公共目录（SAF / 下载）—— 流式复制，不把 16 MB 再读进内存。 */
    String saveFile(String name, File src) {
        long size = src.length();
        if (bkTreeUri != null && !bkTreeUri.isEmpty()) {
            try {
                Uri tree = Uri.parse(bkTreeUri);
                String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
                Uri dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id);
                Uri doc = android.provider.DocumentsContract.createDocument(
                        getContentResolver(), dir, "application/zip", name);
                if (doc != null) {
                    copyTo(src, getContentResolver().openOutputStream(doc));
                    return bkWhere() + "/" + name;
                }
            } catch (Throwable t) {
                say("自选目录写不进去（" + t.getMessage() + "），改存 下载/DM32");
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DM32");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return "写入失败（MediaStore 拒绝）";
                copyTo(src, getContentResolver().openOutputStream(u));
                return "下载/DM32/" + name;
            }
            File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DM32");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            copyTo(src, new FileOutputStream(f));
            return f.getAbsolutePath();
        } catch (Exception e) {
            return "保存失败（" + Firmware.pretty((int) size) + "）：" + e.getMessage();
        }
    }

    /** 8 KB 一搬，源和目的都关掉。 */
    void copyTo(File src, OutputStream out) throws java.io.IOException {
        if (out == null) throw new java.io.IOException("拿不到输出流");
        java.io.FileInputStream in = new java.io.FileInputStream(src);
        try {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            out.flush();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
            try { out.close(); } catch (Throwable ignored) { }
        }
    }

    String savePublic(String name, byte[] data) {
        if (bkTreeUri != null && !bkTreeUri.isEmpty()) {
            String r = saveToTree(name, data);
            if (r != null) return r;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DM32");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return "写入失败（MediaStore 拒绝）";
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(data);
                o.close();
                return "下载/DM32/" + name;
            }
            File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DM32");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            FileOutputStream o = new FileOutputStream(f);
            o.write(data);
            o.close();
            return f.getAbsolutePath();
        } catch (Exception e) {
            return "保存失败：" + e.getMessage();
        }
    }


    // ---------------------------------------------------------------- 信道

    Codeplug.Table cpTable;
    /** 一键全读时读到的整机身份：打包时一起带上，导入时只作参考（不改别人的呼号）。 */
    String userCall = "";
    long userDmrId = 0L;
    java.util.List<OpenFw.Ch> ofList;  // 开放固件码表的信道（OpenDMR 与 RadioFoundry 共用）
    /** 这份表是从磁盘缓存恢复的（> 0 = 那份缓存的时间戳）；当场从电台读上来就是 0。 */
    long cacheAt;
    volatile boolean cacheDirty, cacheSaving;

    /** 表变了：攒一下再写盘（连点几下编辑也只写一次）。后台线程，不挡界面。 */
    void saveCacheSoon() {
        cacheAt = 0;
        cacheDirty = true;
        if (cacheSaving) return;
        cacheSaving = true;
        new Thread(() -> {
            try {
                while (true) {
                    if (!cacheDirty) break;
                    cacheDirty = false;
                    Thread.sleep(500);
                    Cache.save(this, privDir());
                }
            } catch (Throwable ignored) {
            } finally {
                cacheSaving = false;
            }
        }, "cache-save").start();
    }

    /** 开机时把上次那份表接回来：退出 App、误触返回都不用重读。 */
    void restoreCache() {
        try {
            if (!Cache.load(this, privDir())) return;
            if (mBtnList != null) refreshMbLabels();
            renderChannels();
            showContacts();
            showRxLists();
            showDtmf();
            showZones();
            if (cacheAt > 0) {
                String t = new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new java.util.Date(cacheAt));
                toastLong("接上了上次读到的表（" + t + "）：信道 " + (ofList == null ? 0 : ofList.size()) + " 条"
                        + (ctList == null ? "" : "、联系人 " + ctList.size() + " 个"));
                say("恢复上次读到的表（" + t + "）：信道 " + (ofList == null ? 0 : ofList.size()) + " 条，点 ① 重新读就是电台现在的样子");
            }
        } catch (Throwable t) {
            say("接上次那份表没成：" + t.getMessage());
        }
    }
    int chKind;                       // 0 = 原厂/中文优化，1 = OpenDMR 系，2 = WaveX，3 = RadioFoundry
    int ofKind = OpenFw.KIND_OPENDMR;  // 开放固件码表的族

    /** 把认出来的固件族记到本地：下次开 App 不用再读一遍信道，接收组/DTMF/区域 也能直接读。 */
    void saveKind() {
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putInt("chKind", chKind).putInt("ofBase", ofBase).putInt("ofKind", ofKind).apply();
    }

    void loadKind() {
        android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
        chKind = sp.getInt("chKind", 0);
        ofBase = sp.getInt("ofBase", 0);
        ofKind = sp.getInt("ofKind", OpenFw.KIND_OPENDMR);
    }
    int ofBase = 0;                    // 码表基址（RadioFoundry/DM-32UV = 0x700000，OpenDMR = 0）
    byte[] wxImg;                     // WaveX 信道区整片映像
    java.util.List<WaveX.Rec> wxList;
    LinearLayout chBox;
    EditText chSearch;                 // 信道表上的筛输入框
    String chFilter = "";              // 当前筛的内容（换页保留）

    void channelsCards() {
        // 信道、卫星共用一张族卡（页面顶上），别两处各来一遍

        final int fk = famKind();
        LinearLayout c = cardH("码表",
                "这里就是电台里的「码表」：信道、联系人、接收组、DTMF、区域、台站信息，每一项都在这张卡里。\n"
                        + "上面一排按钮选一项，下面只铺这一项的内容 —— 读、改、写都跟着它，不会一次铺满一屏。\n"
                        + "信道：信存在数据 flash 的 0x1000–0xC9000，4 KB 一页；原厂固件只能改名称/收发频率/亚音，"
                        + "开放固件（OpenDMR / RadioFoundry / WaveX）能改全字段。写之前自动存 4 KB 快照到「下载/DM32」。\n"
                        + "② 写入电台：把这张表按当前固件写回去，逐条回读比对，写完让电台重启。改单条是点表格里那一行。");

        // 一键全读 / 信道包：摆在这一排页签上面，不占任何一项的内容区
        c.addView(bigButton("⇩ 一键全读（信道 + 联系人 + 区域…）", C_BLUE, v -> readAllPick()));
        LinearLayout packRow = new LinearLayout(this);
        packRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(6);
        packRow.setLayoutParams(prlp);
        Button pkSave = button("打包存一份", v -> packExport());
        Button pkLoad = button("导入信道包", v -> packPickImport());
        if (fk == 0 || fk == 2) {
            // 原厂 / WaveX 的码表结构不同，包这套只对开放固件有意义：只留一键全读
            pkSave.setVisibility(View.GONE);
            pkLoad.setVisibility(View.GONE);
        } else {
            packRow.addView(pkSave, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ilp.leftMargin = dp(6);
            packRow.addView(pkLoad, ilp);
            c.addView(packRow);
        }

        // 一排按钮选一项、下面只铺这一项：一屏永远只有一块内容
        final String[] labels = fk == 0 ? new String[]{"信道表", "台站信息"}
                : fk == 2 ? new String[]{"信道表"}
                : new String[]{"信道表", "联系人", "接收组", "DTMF", "区域"};
        mBlockList = new java.util.ArrayList<>();
        mBtnList = new java.util.ArrayList<>();
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(i == 0 ? 8 : 6);
            row.setLayoutParams(rlp);
            for (int k = i; k < Math.min(i + 2, labels.length); k++) {
                Button b = new Button(this);
                b.setText(labels[k]);
                b.setAllCaps(false);
                b.setTextSize(14);
                b.setTextColor(Theme.txt());
                b.setBackground(round(Theme.inner(), 12));
                b.setMinHeight(dp(42));
                b.setPadding(dp(6), dp(8), dp(6), dp(8));
                final int idx = k;
                b.setOnClickListener(v -> mbPick(idx));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (k % 2 == 1) lp.leftMargin = dp(6);
                row.addView(b, lp);
                mBtnList.add(b);
            }
            if ((Math.min(i + 2, labels.length) - i) == 1) {
                View ph = new View(this);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, 1, 1f);
                plp.leftMargin = dp(6);
                row.addView(ph, plp);
            }
            grid.addView(row);
        }
        c.addView(grid);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout blk = new LinearLayout(this);
            blk.setOrientation(LinearLayout.VERTICAL);
            blk.setVisibility(View.GONE);
            mBlockList.add(blk);
            c.addView(blk);
        }
        final LinearLayout bChan = mBlockList.get(0);
        bChan.addView(button("① 读取信道表（" + famOf() + "）", v -> bgLine("读信道", () -> {
            busyShow("正在读取信道表（" + famOf() + "）……");
            doReadChannels();
            releaseRadio();
            say(rebootState == 1
                    ? "读完已经把串口放开，也让电台重启了（'C' 5 关掉 CPS 屏，'C' 6 0 存设置后复位）：屏幕黑一下再亮，回到信道界面就能正常收发。"
                    : (rebootState == 4
                    ? "读完已经把串口放开，电台正在重启，等屏幕亮回信道界面。"
                    : (rebootState == 2
                    ? "读完已经把串口放开。重启命令回了 '-' 但没真停：先按一下电台任意键退出「PC 连接」画面，还停着再关机开。"
                    : (rebootState == 5
                    ? "读完已经把串口放开。收尾时串口反复出错，重启命令没发出去；先按一下任意键，还停着再关机开。"
                    : "读完已经把串口放开。这版固件没有重启命令，按一下电台任意键就能退出「PC 连接」画面。"))));
        })));
        chWriteBtn = bigButton("② 写入电台 · 按 " + famOf() + " 写", C_RED,
                v -> confirmWriteChannels());
        bChan.addView(chWriteBtn);
        // 一张表几十上百条，先给一条「筛一下」：输名字、频率或编号都行，清空就恢复
        EditText sf = new EditText(this);
        sf.setHint("筛一下：名称 / 频率 / 编号（留空 = 全显示）");
        sf.setTextSize(13);
        sf.setTextColor(Theme.txt());
        sf.setHintTextColor(Theme.sub3());
        sf.setSingleLine(true);
        sf.setBackground(round(Theme.inner(), 10));      // 跟卡片协调，不用系统那条下划线
        sf.setPadding(dp(12), dp(10), dp(12), dp(10));
        sf.setText(chFilter);
        sf.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable e) {
                String v = e == null ? "" : e.toString();
                if (v.equals(chFilter)) return;
                chFilter = v;
                renderChannels();
            }
        });
        chSearch = sf;
        bChan.addView(sf, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        chBox = new LinearLayout(this);
        chBox.setOrientation(LinearLayout.VERTICAL);
        chBox.setPadding(0, dp(10), 0, 0);
        bChan.addView(chBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(c);

        // 开放固件才有的四张表：原厂 / 中文优化里根本没有这些结构，认成原厂就不铺这一屏。
        if (fk == 1 || fk == 3) {

        final LinearLayout cb3 = mBlockList.get(1);
        cb3.addView(button("① 读联系人", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先在上面读一次信道，让它认出是 OpenDMR 还是 RadioFoundry。"); return; }
            try {
                int base = ofBase;
                say("开始读联系人表（24 KB，按 256 字节一段）……");
                busyShow("正在读取联系人表……");
                ctList = Cps.contacts(p, base, (d, t) -> {
                    busyStep("正在读取联系人表 " + (t <= 0 ? 0 : (d * 100 / t)) + "%（" + d + "/" + t + " 字节）");
                    if (d % 4096 == 0 || d == t) say("  " + d + "/" + t);
                });
                say("读出 " + ctList.size() + " 个联系人");
                saveCacheSoon();
                showContacts();
            } catch (FlashError e) {
                say("读联系人失败：" + e.getMessage());
            }
        })));
        ctBox = new LinearLayout(this);
        ctBox.setOrientation(LinearLayout.VERTICAL);
        cb3.addView(ctBox);

        final LinearLayout cb3b = mBlockList.get(2);
        cb3b.addView(button("① 读接收组", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先在上面读一次信道，确认固件族。"); return; }
            if (p == null) { say("先插线、允许 USB，再读。"); return; }
            try {
                busyShow("正在读取接收组列表……");
                rlList = Cps.rxLists(p, ofBase,
                        (d, t) -> {
                            busyStep("正在读取接收组 第 " + d + "/" + t + " 条");
                            if (d % 8 == 0 || d == t) say("  第 " + d + "/" + t + " 条");
                        });
                say("读出 " + rlList.size() + " 个接收组");
                saveCacheSoon();
                showRxLists();
            } catch (FlashError e) {
                say("读接收组失败：" + e.getMessage());
            }
        })));
        rlBox = new LinearLayout(this);
        rlBox.setOrientation(LinearLayout.VERTICAL);
        cb3b.addView(rlBox);

        final LinearLayout cb3c = mBlockList.get(3);
        cb3c.addView(button("① 读 DTMF 联系人", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先在上面读一次信道，确认固件族。"); return; }
            if (p == null) { say("先插线、允许 USB，再读。"); return; }
            try {
                busyShow("正在读取 DTMF 联系人……");
                dtList = Cps.dtmfContacts(p, ofBase);
                say("读出 " + dtList.size() + " 个 DTMF 联系人");
                saveCacheSoon();
                showDtmf();
            } catch (FlashError e) {
                say("读 DTMF 失败：" + e.getMessage());
            }
        })));
        dtBox = new LinearLayout(this);
        dtBox.setOrientation(LinearLayout.VERTICAL);
        cb3c.addView(dtBox);

        final LinearLayout cb4 = mBlockList.get(4);
        cb4.addView(button("① 读区域", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道，确认固件族。"); return; }
            if (p == null) { say("先插线、允许 USB，再读。"); return; }
            try {
                busyShow("正在读取区域表……");
                znList = Cps.zones(p, ofBase);
                say("读出 " + znList.size() + " 个区域");
                saveCacheSoon();
                showZones();
            } catch (FlashError e) {
                say("读区域失败：" + e.getMessage());
            }
        })));
        znBox = new LinearLayout(this);
        znBox.setOrientation(LinearLayout.VERTICAL);
        cb4.addView(znBox);

        }   // 开放固件的四张表（联系人 / 接收组 / DTMF / 区域）

        if (fk == 0) {

        final LinearLayout cb5 = mBlockList.get(1);
        cb5.addView(button("① 读台站信息", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { say("先插线、允许 USB，再读。"); return; }
            if (chKind == 1 || chKind == 2 || chKind == 3) {
                say("这台是开放固件（" + (chKind == 2 ? "WaveX" : chKind == 3 ? "RadioFoundry" : "OpenDMR")
                        + "），没有原厂 settings/ids 块，这块跳过（等 15 秒也读不到）。");
                return;
            }
            try {
                say("逐页探块号（settings 0x04 / ids 0x67）……");
                busyShow("正在读取台站信息（逐页探块，约 200 次单字节读）……");
                stGen = Cps.stockGeneral(p, (d, t) -> {
                    busyStep("正在读取台站信息 第 " + d + "/" + t + " 页");
                    if (d % 20 == 0 || d == t) say("  第 " + d + "/" + t + " 页");
                });
                say("读到：第一行「" + stGen.boot1 + "」，第二行「" + stGen.boot2 + "」，DMR ID " + stGen.dmrId
                        + (stGen.callsign.isEmpty() ? "" : "（" + stGen.callsign + "）"));
                showStockGen();
            } catch (FlashError e) {
                say("读台站信息失败：" + e.getMessage());
            }
        })));
        stBox = new LinearLayout(this);
        stBox.setOrientation(LinearLayout.VERTICAL);
        cb5.addView(stBox);

        }   // 原厂的台站信息

        // 呼号 / DMR ID 只有开放固件这一族有固定的两个地址；原厂和 WaveX 不走这段。
        if (fk == 1 || fk == 3) body.addView(userCard());

        mbPick(0);          // 默认停在「信道表」

        // 换了页、或者识别完重画：已经把表读出来的，按当前族再铺一遍，别让人白读。
        if (fk == 2 && wxList != null) renderChannels();
        else if ((fk == 1 || fk == 3) && ofList != null) renderChannels();
        else if (fk == 0 && cpTable != null) renderChannels();
    }

    /** 整机身份：呼号 / DMR ID，位置在 EEPROM 0x00E0 / 0x00E8（这两条是 OpenDMR 源码写死的）。 */
    LinearLayout userCard() {
        LinearLayout c = cardH("电台信息（呼号 / DMR ID）",
                "呼号在这台机器的 EEPROM 0x00E0（8 个字符），DMR ID 在 0x00E8（7 位数字）。"
                + "这两个地址是 OpenDMR / RadioFoundry 源码里写死的，改完电台会自己重启生效。\n"
                + "写入只动这 16 个字节：先把整个 0x0000 扇区读回来，改完原样写回去，再逐字节核对。");
        TextView out = text("还没读——点下面那颗读一下。", Theme.sub2(), 12);
        out.setPadding(0, dp(8), 0, 0);
        c.addView(out);
        c.addView(button("① 读电台信息", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                busyShow("正在读取呼号 / DMR ID……");
                final int base = ofBase;
                String call = OpenFw.readCall(p, base);
                long id = OpenFw.readId(p, base);
                final String m = "呼号：" + (call.isEmpty() ? "（空）" : call) + "\nDMR ID：" + (id == 0 ? "（空）" : id)
                        + "\n（读的是基址 0x" + Integer.toHexString(base) + " 的 0x00E0 / 0x00E8）";
                runOnUiThread(() -> out.setText(m));
                say("读电台信息（基址 0x" + Integer.toHexString(base) + "）：" + m.replace('\n', ' '));
            } catch (Throwable t) {
                say("读电台信息没成：" + t.getMessage());
            }
        })));
        // 这颗以前在 UI 线程上直接读串口：主线程被串口卡住，看着就是「点了没反应」
        c.addView(button("② 改呼号 / DMR ID", v -> bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                String call = OpenFw.readCall(p, ofBase);
                long id = OpenFw.readId(p, ofBase);
                runOnUiThread(() -> editUser(call, id, out));
            } catch (Throwable t) {
                say("要先读一遍：" + t.getMessage());
            }
        })));
        return c;
    }

    void editUser(String call, long id, TextView out) {
        Form f = new Form(this);
        Form.Group g = f.group("这台机器");
        EditText cE = g.text("呼号", call, "最多 8 个字符，例如 BD7MSL");
        EditText iE = g.num("DMR ID", id == 0 ? "" : String.valueOf(id), "7 位数字，留空 = 不改");
        g.note("写的是 0x0000 扇区里的 16 个字节；写前 App 会先把整扇区存一份到「下载/DM32」。");

        final AlertDialog dlg = themed()
                .setTitle("改这台电台的呼号 / DMR ID")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写进电台", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String nc = cE.getText().toString().trim();
            final String idTxt = iE.getText().toString().trim();
            long nid;
            if (idTxt.isEmpty()) nid = 0;
            else {
                try { nid = Long.parseLong(idTxt); } catch (Exception e) { say("DMR ID 只能是数字"); return; }
                if (nid < 0 || nid > 9999999L) { say("DMR ID 是 7 位数字"); return; }
            }
            if (nc.length() > 8) { say("呼号最多 8 个字符"); return; }
            if (nc.equalsIgnoreCase(call) && (nid == 0 || nid == id)) { say("没改，一个字节都没写。"); return; }
            dlg.dismiss();
            AlertDialog sure = themed()
                    .setTitle("写进 0x" + Integer.toHexString(ofBase) + " 扇区？")
                    .setMessage("这一扇区里除了呼号和 DMR ID，还有这台机器自己的设置。\n"
                            + "· 写前先把整扇区存一份到「下载/DM32/设置区_0x" + Integer.toHexString(ofBase) + "_*.bin」；\n"
                            + "· 只改 0x00E0–0x00EF 这 16 个字节，别的一个都不动；\n"
                            + "· 写完逐字节回读核对，然后让电台重启。\n\n"
                            + "呼号：" + (nc.isEmpty() ? "（空）" : nc) + "\n"
                            + "DMR ID：" + (nid == 0 ? "（不改）" : String.valueOf(nid)))
                    .setNegativeButton("先不写", null)
                    .setPositiveButton("写", (d, w) -> bgLine("读写电台", () -> {
                        Port p = port != null ? port : cable();
                        if (p == null) { noCable(); return; }
                        try {
                            final int userBase = ofBase;
                            byte[] snap = OpenFw.readSector(p, userBase);
                            String fn = "设置区_0x" + Integer.toHexString(userBase)
                                    + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".bin";
                            String where = savePublic(fn, snap);
                            say("写前存了一份：" + where);
                            OpenFw.writeUser(p, ofBase, nc, nid);
                            say("写好了，回读核对过：呼号「" + nc + "」，DMR ID " + (nid == 0 ? "没动" : String.valueOf(nid)));
                            runOnUiThread(() -> out.setText("呼号：" + (nc.isEmpty() ? "（空）" : nc)
                                    + "\nDMR ID：" + (nid == 0 ? "（没动）" : String.valueOf(nid))));
                            releaseRadio();
                            say(radioIdleTip().trim());
                        } catch (Throwable t) {
                            fail("呼号 / DMR ID 没写进去", String.valueOf(t));
                        }
                    }))
                    .create();
            sure.show();
        }));
        dlg.show();
    }

    // ------------------------------------------------ 一键全读 + 信道包

    /** 一键全读：勾选要读的几项。能读哪几项按当前认出来的族自动增减。 */
    void readAllPick() {
        final int fk = famKind();
        final String[] names = fk == 0 || fk == 2
                ? new String[]{"信道表"}
                : new String[]{"信道表", "联系人", "接收组", "DTMF 联系人", "区域", "呼号 / DMR ID"};
        final boolean[] sel = new boolean[names.length];
        for (int i = 0; i < sel.length; i++) sel[i] = true;
        multiPick("一键全读",
                fk == 0 || fk == 2
                        ? "这版固件只有信道表可读，其它几张表它没有。"
                        : "默认全勾。信道 60–80 秒，联系人十几秒；读完自动存一份，退出再进来不用重读。",
                names, sel, "先不读", "开始读", this::readAllRun);
    }

    void readAllRun(final boolean[] sel) {
        bgLine("一键全读", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            final java.util.List<String> ok = new java.util.ArrayList<>();
            final java.util.List<String> bad = new java.util.ArrayList<>();
            busyShow("一键全读：先读信道表……");
            try {
                doReadChannels();          // 它自己认族，再分派到 OpenDMR / RF / WaveX / 原厂
            } catch (Throwable t) {
                bad.add("信道表（" + t.getMessage() + "）");
            }
            int fk = famKind();
            boolean gotCh = fk == 0 ? cpTable != null
                    : fk == 2 ? (wxList != null && !wxList.isEmpty())
                    : (ofList != null && !ofList.isEmpty());
            if (gotCh) ok.add("信道表" + ((fk == 1 || fk == 3) ? " " + ofList.size() + " 条" : ""));
            else bad.add("信道表");

            if ((fk == 1 || fk == 3) && gotCh) {
                if (sel[1]) {
                    try {
                        busyStep("正在读联系人……");
                        ctList = Cps.contacts(p, ofBase, (d, t) -> busyStep("联系人 " + d + "/" + t + " 字节"));
                        ok.add("联系人 " + ctList.size() + " 个");
                    } catch (Throwable t) { bad.add("联系人（" + t.getMessage() + "）"); }
                }
                if (sel[2]) {
                    try {
                        busyStep("正在读接收组……");
                        rlList = Cps.rxLists(p, ofBase, (d, t) -> busyStep("接收组 第 " + d + "/" + t + " 条"));
                        ok.add("接收组 " + rlList.size() + " 个");
                    } catch (Throwable t) { bad.add("接收组（" + t.getMessage() + "）"); }
                }
                if (sel[3]) {
                    try {
                        busyStep("正在读 DTMF 联系人……");
                        dtList = Cps.dtmfContacts(p, ofBase);
                        ok.add("DTMF " + dtList.size() + " 个");
                    } catch (Throwable t) { bad.add("DTMF（" + t.getMessage() + "）"); }
                }
                if (sel[4]) {
                    try {
                        busyStep("正在读区域……");
                        znList = Cps.zones(p, ofBase);
                        ok.add("区域 " + znList.size() + " 个");
                    } catch (Throwable t) { bad.add("区域（" + t.getMessage() + "）"); }
                }
                if (sel[5]) {
                    try {
                        userCall = OpenFw.readCall(p, ofBase);
                        userDmrId = OpenFw.readId(p, ofBase);
                        ok.add("呼号 " + (userCall.isEmpty() ? "（空）" : userCall)
                                + " / ID " + (userDmrId == 0 ? "（空）" : String.valueOf(userDmrId)));
                    } catch (Throwable t) { bad.add("呼号（" + t.getMessage() + "）"); }
                }
            }
            releaseRadio();
            saveCacheSoon();
            runOnUiThread(() -> {
                renderChannels();
                showContacts();
                showRxLists();
                showDtmf();
                showZones();
                refreshStatus();
                StringBuilder m = new StringBuilder();
                for (String s : ok) m.append("✓ ").append(s).append('\n');
                for (String s : bad) m.append("✗ ").append(s).append('\n');
                m.append("\n读完已经存进 App，退出再进来不用重读。");
                if (fk == 1 || fk == 3)
                    m.append("\n要换固件：先点「打包存一份」，刷完另一家再「导入信道包」。");
                textSheet("一键全读完成", m.toString());
                say("一键全读完成：" + ok + (bad.isEmpty() ? "" : "；没读成：" + bad));
            });
        });
    }

    /** 信道包放哪：App 外部私有目录 packs/（文件管理器能看到，卸载才清）。 */
    java.io.File packsDir() {
        java.io.File d = new java.io.File(getExternalFilesDir(null), "packs");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    ChannelPack.Pack buildPack() {
        return ChannelPack.from(ofList, ctList, znList, rlList, dtList,
                chKind, ofKind, fwNow, userCall, userDmrId);
    }

    void packExport() {
        if (chKind != 1 && chKind != 3) {
            say("打包只对开放固件（OpenDMR / RadioFoundry）有意义：原厂和 WaveX 的表结构不同，先读一次信道确认族。");
            return;
        }
        if (ofList == null || ofList.isEmpty()) { say("先「一键全读」或 ① 读取信道表，再来打包。"); return; }
        try {
            ChannelPack.Pack p = buildPack();
            String txt = ChannelPack.dump(p);
            String nm = "信道包_" + (ofKind == OpenFw.KIND_RF ? "RF" : "OD") + "_" + stamp() + ChannelPack.EXT;
            java.io.File f = new java.io.File(packsDir(), nm);
            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
            try {
                o.write(txt.getBytes("UTF-8"));
                o.flush();
                o.getFD().sync();
            } finally {
                o.close();
            }
            String pub = save(nm, txt.getBytes("UTF-8"));
            final String msg = "信道 " + p.ch.size() + " 条"
                    + (p.ct.isEmpty() ? "" : "、联系人 " + p.ct.size() + " 个")
                    + (p.zn.isEmpty() ? "" : "、区域 " + p.zn.size() + " 个")
                    + (p.rl.isEmpty() ? "" : "、接收组 " + p.rl.size() + " 个")
                    + "\n\nApp 里一份：" + f.getAbsolutePath()
                    + "\n另存一份：" + pub
                    + "\n\n刷成别家固件后，回这一页点「导入信道包」选它，就会按新固件的规则重新打包。";
            runOnUiThread(() -> textSheet("已打包", msg));
            say("打包完成：" + nm);
        } catch (Throwable t) {
            say("打包失败：" + t);
        }
    }

    /** 公共「下载/DM32」里的信道包（换机 / 重装后 packs 空了，这里还能找到它们）。 */
    java.util.List<Object[]> publicPacks() {
        java.util.List<Object[]> r = new java.util.ArrayList<>();
        try {
            Uri q = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            String[] proj = {MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.SIZE, MediaStore.Downloads.DATE_MODIFIED};
            android.database.Cursor c = getContentResolver().query(q, proj,
                    MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
                    new String[]{"%" + Environment.DIRECTORY_DOWNLOADS + "/DM32%"}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String nm = c.getString(1);
                        if (nm == null || !nm.toLowerCase().endsWith(ChannelPack.EXT)) continue;
                        long id = c.getLong(0);
                        r.add(new Object[]{android.content.ContentUris.withAppendedId(q, id), nm,
                                c.getLong(3) * 1000L, c.getLong(2)});
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) { }
        return r;
    }

    void packPickImport() {
        if (chKind != 1 && chKind != 3) {
            say("导入写的是开放固件码表（OpenDMR / RadioFoundry）。先把电台刷成这两家、读一次信道，再来导入。");
            return;
        }
        // src 是 File（App 私有 packs / 私有下载）或 Uri（公共 下载/DM32）；name、at(毫秒)
        final java.util.List<Object[]> srcs = new java.util.ArrayList<>();
        final java.util.Set<String> seen = new java.util.HashSet<>();   // 同一个包三处都在，只留一份
        java.io.File[] a = packsDir().listFiles((d, n) -> n.endsWith(ChannelPack.EXT));
        if (a != null) for (java.io.File f : a)
            if (seen.add(f.getName().toLowerCase()))
                srcs.add(new Object[]{f, f.getName(), f.lastModified(), f.length()});
        java.io.File dl = new java.io.File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DM32");
        java.io.File[] b = dl.listFiles((d, n) -> n.endsWith(ChannelPack.EXT));
        if (b != null) for (java.io.File f : b)
            if (seen.add(f.getName().toLowerCase()))
                srcs.add(new Object[]{f, f.getName(), f.lastModified(), f.length()});
        for (Object[] o : publicPacks())
            if (seen.add(String.valueOf(o[1]).toLowerCase())) srcs.add(o);
        if (srcs.isEmpty()) {
            say("本机还没有信道包：先在原来那家固件里点「打包存一份」。");
            runOnUiThread(() -> textSheet("没有找到信道包",
                    "信道包存在 App 的 packs 目录（也会另存一份到 下载/DM32，换机重装都还在）。\n\n"
                            + "正确顺序：\n① 在原固件下「一键全读」→「打包存一份」\n"
                            + "② 刷成另一家固件\n③ 回这一页「导入信道包」→ 选那份包 → 「② 写入电台」"));
            return;
        }
        srcs.sort((x, y) -> Long.compare((Long) y[2], (Long) x[2]));
        final String[] names = new String[srcs.size()];
        for (int i = 0; i < srcs.size(); i++) {
            Object[] o = srcs.get(i);
            String nm = String.valueOf(o[1]);
            if (nm.toLowerCase().endsWith(ChannelPack.EXT))
                nm = nm.substring(0, nm.length() - ChannelPack.EXT.length());
            names[i] = nm + " · " + Firmware.pretty((int) ((Long) o[3]).longValue());
        }
        themed().setTitle("选一份信道包")
                .setItems(names, (d, w) -> packOpen(srcs.get(w)[0], String.valueOf(srcs.get(w)[1])))
                .setNegativeButton("算了", null)
                .show();
    }

    /** 从 File 或 Uri 读整份文本（上限 8 MB，信道包远小于它）。 */
    String readText(Object src) throws Exception {
        java.io.InputStream in = src instanceof java.io.File
                ? new java.io.FileInputStream((java.io.File) src)
                : getContentResolver().openInputStream((Uri) src);
        if (in == null) throw new java.io.IOException("打不开这个文件");
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 8 * 1024 * 1024) throw new java.io.IOException("文件太大");
            }
            return new String(bo.toByteArray(), "UTF-8");
        } finally { in.close(); }
    }

    void packOpen(final Object src, final String fn) {
        if (ofList == null || ofList.isEmpty()) {
            say("先「一键全读」或「① 读取信道表」——导入要按现有号位往后放，没读就不知道哪些号位是空的。");
            runOnUiThread(() -> textSheet("先读一次信道表",
                    "导入不会覆盖你电台里现有的信道：它要找空号位往后放，所以得先知道现在占用了哪些号。\n\n"
                            + "先点上面「⇩ 一键全读」（或「① 读取信道表」），读到了再来导入。"));
            return;
        }
        bgLine("读信道包", () -> {
            try {
                ChannelPack.Pack p = ChannelPack.parse(readText(src));
                // 目标族的联系人 / 接收组：没读过就先读一次，不然名字匹配不上
                Port pp = port != null ? port : cable();
                if (pp != null && (ctList == null || ctList.isEmpty())) {
                    try {
                        busyStep("读目标族的联系人……");
                        ctList = Cps.contacts(pp, ofBase, (d, t) -> { });
                    } catch (Throwable ignored) { }
                }
                if (pp != null && (rlList == null || rlList.isEmpty())) {
                    try {
                        busyStep("读目标族的接收组……");
                        rlList = Cps.rxLists(pp, ofBase, (d, t) -> { });
                    } catch (Throwable ignored) { }
                }
                java.util.Map<String, Integer> ct = ChannelPack.indexByName(ctList);
                java.util.Map<String, Integer> rl = ChannelPack.indexByName(rlList);
                final java.util.List<String> notes = new java.util.ArrayList<>();
                final java.util.List<ChannelPack.Out> outs = ChannelPack.convert(p, ofKind, ct, rl, notes);
                runOnUiThread(() -> previewPack(fn, p, outs, notes));
            } catch (Throwable t) {
                say("这个包读不了：" + t.getMessage());
            }
        });
    }

    void previewPack(String fn, ChannelPack.Pack p, final java.util.List<ChannelPack.Out> outs,
                     java.util.List<String> notes) {
        StringBuilder m = new StringBuilder();
        m.append("来自 ").append(p.famName()).append(p.fw.isEmpty() ? "" : " · " + p.fw).append('\n');
        m.append("包里 ").append(p.ch.size()).append(" 条信道");
        if (!p.ct.isEmpty()) m.append("、").append(p.ct.size()).append(" 个联系人");
        if (!p.zn.isEmpty()) m.append("、").append(p.zn.size()).append(" 个区域");
        m.append("\n\n");
        for (String s : notes) m.append("· ").append(s).append('\n');
        int warn = 0;
        for (ChannelPack.Out o : outs) if (!o.warn.isEmpty()) warn++;
        if (warn > 0) m.append("\n其中 ").append(warn).append(" 条带提醒，导入后可在列表里逐条看。\n");
        m.append("\n「按原名暂存」= 名字照抄（中文名在 RadioFoundry 上会乱码，OpenDMR 汉化版能显示）；"
                + "\n「换 CH 编号」= 有中文名的换成 CH 号位。");
        m.append("\n\n导入只是「暂存进 App」，要点「② 写入电台」才真的写。");
        themed().setTitle("导入 " + fn)
                .setMessage(m.toString())
                .setNegativeButton("算了", null)
                .setNeutralButton("换 CH 编号", (d, w) -> applyPack(outs, true))
                .setPositiveButton("按原名暂存", (d, w) -> applyPack(outs, false))
                .show();
    }

    void applyPack(java.util.List<ChannelPack.Out> outs, boolean fixCn) {
        if (ofList == null) ofList = new java.util.ArrayList<>();
        final int dst = ofKind != 0 ? ofKind : (chKind == 3 ? OpenFw.KIND_RF : OpenFw.KIND_OPENDMR);
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (OpenFw.Ch c : ofList) used.add(c.number);
        int no = 1, added = 0, skipped = 0;
        StringBuilder why = new StringBuilder();
        for (ChannelPack.Out o : outs) {
            if (o.skip) { skipped++; continue; }
            while (no <= 1024 && used.contains(no)) no++;
            if (no > 1024) { why.append("号位满了（1024 条），后面的没进来\n"); break; }
            OpenFw.Ch c = new OpenFw.Ch();
            c.kind = dst;
            c.number = no;
            c.addr = ofBase + OpenFw.channelAddr(no);
            java.util.Arrays.fill(c.raw, (byte) 0xFF);
            c.name = (fixCn && o.cnName) ? ("CH" + no) : o.name;
            c.rxHz = o.rxHz;
            c.txHz = o.txHz;
            c.mode = o.mode;
            c.colour = o.colour;
            c.slot = o.slot;
            c.power = o.power;
            c.squelch = o.squelch;
            c.tot = o.tot;
            c.wide = o.wide;
            c.rxOnly = o.rxOnly;
            c.allSkip = o.allSkip;
            c.zoneSkip = o.zoneSkip;
            c.vox = o.vox;
            c.rxTone = o.rxTone;
            c.txTone = o.txTone;
            c.contact = o.contact;
            c.rxList = o.rxList;
            c.dmrId = o.dmrId;
            String err = OpenFw.encode(c);
            if (err != null) {
                why.append("第 ").append(no).append(" 号「").append(o.name).append("」：").append(err).append('\n');
                skipped++;
                continue;
            }
            c.dirty = true;
            c.added = true;
            ofList.add(c);
            used.add(no);
            added++;
        }
        renderChannels();
        saveCacheSoon();
        final String tail = why.length() == 0 ? "" : "\n没进来的：\n" + why;
        final int ad = added, sk = skipped;
        runOnUiThread(() -> textSheet("已暂存 " + ad + " 条",
                "这 " + ad + " 条只是进了 App 的列表（标着「新」，还没写进电台）。\n"
                        + (sk > 0 ? "另有 " + sk + " 条没能进来。\n" : "")
                        + tail
                        + "\n核对一遍没问题，点「② 写入电台」统一写进去 —— 它会给新号位置位图，写完逐条回读。"));
    }

    void doReadChannels() {
        Port p = port != null ? port : cable();
        if (p == null) { say("先插线、允许 USB，再读。"); return; }
        if (radioMode != null && !radioMode.startsWith("运行固件")) {
            say("提示：现在电台被认成「" + radioMode + "」，读信道一般要在正常开机态。");
        }
        try {
            WaveX.Info wx = WaveX.probeQuick(p);
            if (wx != null) {
                chKind = 2;
                say("这是 WaveX " + wx.version + "，按它自己的信道区读（先读头，再读真正用到的那几个扇区）");
                radioMode = "运行固件 · WaveX " + wx.version;
                refreshStatus();
                saveKind();
                if (!wx.channels) {
                    say("这版 WaveX 没有「分区信道」这项（要 1.1 以上），读不出信道表。");
                    return;
                }
                byte[] img;
                try {
                    img = WaveX.readImage(p, (d, tot) -> {
                        busyStep("正在读取 WaveX 信道区 扇区 " + d + "/" + tot);
                        say("  扇区 " + d + "/" + tot);
                    });
                } catch (FlashError e) {
                    say("WaveX 信道区读不动：" + e.getMessage() + "（这条线要在「PC link」，再点一次通常就好）");
                    return;
                }
                if (!WaveX.isImage(img)) {
                    say("这台电台在 WaveX 里还没有「你自己的分区」：信道区第 0 扇区开头是 "
                            + hexHead(new byte[]{img[0], img[1], img[2], img[3], img[4], img[5], img[6], img[7]}, 8)
                            + "，不是 WXC1。");
                    say("意思是：这版固件里没存过用户信道（从没在 wavexradio.com/dm32/cps 写过分区，或者被清空过），"
                            + "所以这里没有可读的码表。先用官方在线 CPS 写一次分区，回来这里就能读、能改、能写回。");
                    return;
                }
                wxImg = img;
                wxBaseline = img.clone();
                wxList = WaveX.parse(img);
                say("读出 " + wxList.size() + " 条信道，分区 " + wx.zones + " 个"
                        + (wx.readInto ? "（逐区读）" : "") );
                renderChannels();
                return;
            }
            String od = OpenDmr.probe(p);
            if (od == null && (chKind == 1 || chKind == 3)) {
                for (int i = 0; i < 2 && od == null; i++) {
                    try { new DebugLink(p, 1200).drain(); } catch (Throwable ignored) { }
                    Loader.sleep(400);
                    od = OpenDmr.probe(p);
                }
            }
            if (od != null) {
                // 区 9 只说明「这是开放固件」，到底是 RadioFoundry 还是 OpenDMR 得再问调试链路的 repo=。
                // 之前这里直接写死 chKind=1，RadioFoundry 的电台会被当成 OpenDMR，写回时编码就错了。
                adoptOpenDmr(p, od);
                say("按 " + (ofKind == OpenFw.KIND_RF ? "RadioFoundry" : "OpenGD77")
                        + " 码表读，基址 0x" + Integer.toHexString(ofBase)
                        + (ofKind == OpenFw.KIND_RF ? "（每条记录按 RF 的编码解）" : ""));
                java.util.List<OpenFw.Ch> list = OpenFw.list(p, ofKind, ofBase,
                        (d, tot) -> {
                            busyStep("正在读取信道 " + d + "/" + tot + " 条");
                            if (d % 8 == 0 || d == tot) say("  信道 " + d + "/" + tot);
                        });
                ofList = list;
                cacheAt = 0;
                if (!chDelList.isEmpty()) {
                    final int was = chDelList.size();
                    chDelList.clear();
                    runOnUiThread(() -> toastLong("重读信道表：之前标记待删的 " + was + " 条作废（电台没动过，原样回来了）"));
                }
                say("读出 " + list.size() + " 条信道");
                renderChannels();
                saveCacheSoon();
                return;
            }
            if (chKind == 1 || chKind == 3) {
                // 上一轮已经认定是开放固件了，这时探不到码表多半是串口没同步，
                // 绝不能顺势按原厂去读 800 KB —— 读错区的数据对谁都没用，写回去更危险。
                say("这一族刚才认成 OpenDMR 系，可现在探不到码表区（多半是串口没同步）。"
                        + "点上面的「重新识别」再来一次；这一页不会按原厂去读。");
                return;
            }
            chKind = 0;
            say("开始读信道区，共 " + ((Codeplug.PAGES_END - Codeplug.PAGES_START) / 1024) + " KB");
            final int[] tick = {0};
            byte[] flash = Codeplug.readAll(p, (done, total) -> {
                busyStep("正在读取码表区 " + (done / 1024) + " / " + (total / 1024) + " KB");
                if (++tick[0] % 4 == 0 || done >= total) say("  " + (done / 1024) + " / " + (total / 1024) + " KB");
            });
            if (flash.length < 0x2000) {
                say("只读到 " + flash.length + " 字节，电台中途不答了。信道区可能不在这个固件里。");
                return;
            }
            Codeplug.Table t = Codeplug.parse(flash);
            if (t == null) {
                say("读完 " + flash.length / 1024 + " KB，但没找到标号 0x12 的频道页。这版固件的码表布局可能不同。");
                runOnUiThread(() -> {
                    chBox.removeAllViews();
                    chBox.addView(text("没找到频道块。可以把这段原始数据存下来发我：", Theme.warn(), 12));
                    chBox.addView(button("存原始码表快照", v -> say("存到：" + save("码表快照_" + stamp() + ".bin", flash))));
                });
                return;
            }
            cpTable = t;
            radioMode = "运行固件 · CPS 在线";
            refreshStatus();
            say("频道块在 0x" + Integer.toHexString(t.pageAddr) + "，解析出 " + t.channels.size() + " 条信道");
            renderChannels();
        } catch (FlashError e) {
            say(e.getMessage());
        } catch (Throwable t) {
            say("读信道出错：" + t);
        }
    }

    // ------------------------------------------------ 信道写回（按当前固件族）

    /** 点了「② 写入电台」先问一句：写哪块、写之前会存什么、写完谁来重启。 */
    void confirmWriteChannels() {
        if (chKind == 2 && wxImg == null) { say("先在 ① 读一次信道：WaveX 要整片映像才能写。"); return; }
        if ((chKind == 1 || chKind == 3) && (ofList == null || (ofList.isEmpty() && chDelList.isEmpty()))) {
            say("先在 ① 读一次信道表：没有底稿不写。");
            return;
        }
        if (chKind == 0 && cpTable == null) { say("先在 ① 读一次信道表：没有底稿不写。"); return; }
        String what = chKind == 2 ? "WaveX 自己的信道区（48 扇区，只写变了的扇区）"
                : chKind == 0 ? "原厂码表那一页（4 KB 整页）"
                : "OpenGD77 码表（" + ofList.size() + " 条，逐条比对）";
        // 写之前先把「这次到底会动什么」摊开：改了几条、几条原样、有没有空的
        String diff = "";
        if (chKind == 1 || chKind == 3) {
            int touched = 0;
            for (OpenFw.Ch c : ofList) if (c.dirty) touched++;
            diff = "\n· 这次会改 " + touched + " 条，另外 " + (ofList.size() - touched) + " 条原样不动";
            if (touched == 0) diff += "（现在一条都没改过，点下去也不会写任何字节）";
        } else if (chKind == 0) {
            diff = "\n· 这一页 4 KB 整页比对：和电台里一样就一个字节都不写";
        } else {
            diff = "\n· 整片按扇区比对：只写和电台不一样的那几块";
        }
        if ((chKind == 1 || chKind == 3) && !chDelList.isEmpty()) {
            StringBuilder ns = new StringBuilder();
            for (OpenFw.Ch dc : chDelList) ns.append(ns.length() == 0 ? "" : "、").append(dc.number);
            diff += "\n· 另外删掉 " + chDelList.size() + " 条（第 " + ns + " 条）：位图那一位清 0 + 整条 0xFF，删完回读核对";
        }
        String tail = chKind == 0 || chKind == 2
                ? "写完只放开串口（这一族没有重启命令，可能要手动关一下再开）。"
                : "写完按这台固件的方式让它重启。";
        themed()
                .setTitle("把信道写进电台？")
                .setMessage("会写：" + what + "。" + diff + "\n\n"
                        + "· 写之前先把电台现在的信道读出来存一份到「" + bkWhere() + "」，写坏了拿它回；\n"
                        + "· 只有真变了的扇区才写，不盲写；每条写完回读逐字节比对；\n"
                        + "· " + tail)
                .setNegativeButton("先不写", null)
                .setPositiveButton("写", (d, w) -> doWriteChannels())
                .show();
    }

    void doWriteChannels() {
        if (lockBusy) { say("有一条任务在跑，等它完再写。"); return; }
        // 用识别结果校准 chKind：本地记的可能是上一台固件的族，按旧族写就是按错地址写。
        int fk = famKind();
        if (fk >= 0) chKind = fk;
        if (chKind == 2) { writeWaveXChannels(); return; }
        if (chKind == 0) { writeStockChannels(); return; }
        writeOpenFwChannels();
    }

    /** OpenDMR / RadioFoundry：逐条只写变了的扇区，写完回读比对。 */
    void writeOpenFwChannels() {
        if (ofList == null || (ofList.isEmpty() && chDelList.isEmpty())) {
            say("先在 ① 读一次信道表。");
            return;
        }
        final Port p = port != null ? port : cable();
        if (p == null) { say("先插线、允许 USB，再写。"); return; }
        lockOpen("写入信道", "把信道表写回电台", "只写真的变了的扇区；每条写完回读比对。中途别拔线。");
        bgLine("写信道", () -> {
            try {
                final int n = ofList.size();
                int touched = 0;
                for (int i = 0; i < n; i++) if (ofList.get(i).dirty) touched++;
                final java.util.List<OpenFw.Ch> del = new java.util.ArrayList<>(chDelList);
                if (touched == 0 && del.isEmpty()) {
                    lockClose();
                    runOnUiThread(() -> textSheet("没改成，一条都没写",
                            "这 " + n + " 条和电台里读出来的一模一样，也没有标记要删的，"
                                    + "所以一个字节都没碰。\n\n要改就先点列表里那一行改，改完再来点 ②。"));
                    return;
                }
                say("这次改过 " + touched + " 条" + (del.isEmpty() ? "" : "、要删 " + del.size() + " 条")
                        + "，只写动到的那几个扇区。");
                // 先把动过的每一条都编码一遍：有一条填错就一条都不写，别写一半停在半截状态。
                for (int i = 0; i < n; i++) {
                    OpenFw.Ch c = ofList.get(i);
                    if (!c.dirty) continue;
                    String err = OpenFw.encode(c);
                    if (err != null) throw new FlashError("第 " + c.number + " 条填得不对：" + err);
                    if (lockCancel) throw new FlashError("你点了停止，一条都没写");
                    lockAt(i, n);
                }
                String snap = "没存";
                try {
                    byte[] have = readChannelArea(null);
                    if (have != null && have.length > 0) snap = save("写回前_信道_" + stamp() + ".bin", have);
                } catch (Throwable ignored) { }
                say("写前快照：" + snap);
                int wrote = 0, skipped = 0;
                for (int i = 0; i < n; i++) {
                    if (lockCancel) { say("停了：已经写了 " + wrote + " 条"); break; }
                    OpenFw.Ch c = ofList.get(i);
                    if (!c.dirty) { skipped++; lockAt(i + 1, n); continue; }
                    if (c.added) {
                        OpenFw.add(p, c);       // 新加的：写记录 + 置位图
                        c.added = false;
                        wrote++;
                    } else if (OpenFw.writeIfChanged(p, c, c.raw)) wrote++;
                    else skipped++;
                    c.dirty = false;
                    lockAt(i + 1, n);
                }
                // 待删的那几条：位图清位 + 整条 0xFF，删完回读核对；删不掉的留在待删里，下次还能再点
                int delOk = 0;
                for (int j = 0; j < del.size(); j++) {
                    if (lockCancel) { say("停了：还差 " + (del.size() - j) + " 条没删"); break; }
                    OpenFw.Ch dc = del.get(j);
                    try {
                        OpenFw.erase(p, dc);
                        delOk++;
                        chDelList.remove(dc);
                        say("删掉第 " + dc.number + " 条「" + nmText(dc.name) + "」（位图 + 记录都回读过）");
                    } catch (FlashError e) {
                        say("第 " + dc.number + " 条没删掉：" + e.getMessage() + "（仍留在待删里）");
                    }
                    lockAt(j + 1, del.size());
                }
                releaseRadio();
                final int w = wrote, s = skipped, dl = delOk, dn = del.size();
                final String sp = snap;
                lockClose();
                runOnUiThread(() -> { renderChannels();
                    saveCacheSoon();
                    textSheet("信道已写回电台",
                        "真写进去 " + w + " 条；另外 " + s + " 条没动过（读出来什么样就什么样，一个字节没碰）。\n"
                                + (dn > 0 ? "删掉 " + dl + " / " + dn + " 条（位图清位 + 整条 0xFF，都回读核对）"
                                + (dl < dn ? "；没删掉的那几条还留在待删里，可以再点一次 ②" : "") + "。\n" : "")
                                + "每条都回读比对过，一致才算过。\n"
                                + "写前快照：" + sp + "\n"
                                + "收尾：" + rebootLine(true).replace("● ", "") + "\n\n"
                                + "现在回 ① 再读一遍，就能看到电台里实际生效的表。"); });
            } catch (FlashError e) {
                lockClose();
                final String m = e.getMessage();
                runOnUiThread(() -> textSheet("没写成", m + "\n\n"
                        + "电台没有变样：写之前先读扇区、只有变了才写，每条都回读比对。\n"
                        + "如果是「填得不对」，回 ① 重新读一次再改那条。"));
            } catch (Throwable t) {
                lockClose();
                final String m = String.valueOf(t);
                runOnUiThread(() -> textSheet("写入出错", m));
            }
        });
    }

    /** 原厂：整页 4 KB，一样就不写。 */
    void writeStockChannels() {
        if (cpTable == null) { say("先在 ① 读一次信道表。"); return; }
        final Port p = port != null ? port : cable();
        if (p == null) { say("先插线、允许 USB，再写。"); return; }
        lockOpen("写入信道", "把信道页写回电台", "整页 4 KB；一样就不写。中途别拔线。");
        bgLine("写信道", () -> {
            try {
                String snap = save("写回前_信道页_0x" + Integer.toHexString(cpTable.pageAddr)
                        + "_" + stamp() + ".bin", cpTable.page.clone());
                say("写前快照：" + snap);
                lockAt(1, 2);
                boolean wrote = Codeplug.writeBackIfChanged(p, cpTable);
                lockAt(2, 2);
                releaseRadio();
                lockClose();
                runOnUiThread(() -> textSheet("信道已写回电台",
                        (wrote ? "整页写下去了，回读逐字节一致。" : "这一页在电台里本来就一样，一个字节都没写。")
                                + "\n写前快照：" + snap
                                + "\n收尾：" + rebootLine(true).replace("● ", "")));
            } catch (FlashError e) {
                lockClose();
                final String m = e.getMessage();
                runOnUiThread(() -> textSheet("没写成", m));
            } catch (Throwable t) {
                lockClose();
                final String m = String.valueOf(t);
                runOnUiThread(() -> textSheet("写入出错", m));
            }
        });
    }

    /** WaveX：整片映像按扇区差异写。 */
    void writeWaveXChannels() {
        if (wxImg == null) { say("先在 ① 读一次信道：WaveX 要整片映像才能写。"); return; }
        final Port p = port != null ? port : cable();
        if (p == null) { say("先插线、允许 USB，再写。"); return; }
        if (wxBaseline == null) wxBaseline = wxImg.clone();
        lockOpen("写入信道", "把 WaveX 信道区写回电台", "只写变了的扇区；写完回读整片核对。中途别拔线。");
        bgLine("写信道", () -> {
            try {
                String snap = save("写回前_WaveX信道_" + stamp() + ".bin", wxBaseline.clone());
                say("写前快照：" + snap);
                WaveX.writeImage(p, wxImg, wxBaseline, (d, tot) -> lockAt(d, tot));
                wxBaseline = wxImg.clone();
                releaseRadio();
                lockClose();
                runOnUiThread(() -> textSheet("信道已写回电台",
                        "WaveX 信道区写完了（只动变了的扇区）。\n写前快照：" + snap
                                + "\n收尾：" + rebootLine(true).replace("● ", "")
                                + "\n\n回 ① 再读一遍可以看到实际生效的表。"));
            } catch (FlashError e) {
                lockClose();
                final String m = e.getMessage();
                runOnUiThread(() -> textSheet("没写成", m));
            } catch (Throwable t) {
                lockClose();
                final String m = String.valueOf(t);
                runOnUiThread(() -> textSheet("写入出错", m));
            }
        });
    }

    /** 这几个渲染方法全是从后台线程里调的：统一先扔回主线程，免得 CalledFromWrongThread。 */
    boolean toMain(Runnable r) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return false;
        runOnUiThread(r);
        return true;
    }

    /** 码表卡里换一项：只留这一块可见，按钮高亮当前这项。 */
    void mbPick(int i) {
        if (mBlockList == null || mBtnList == null || i < 0 || i >= mBlockList.size()) return;
        mbSel = i;
        refreshMbLabels();
        for (int k = 0; k < mBlockList.size(); k++) {
            boolean on = k == i;
            mBlockList.get(k).setVisibility(on ? View.VISIBLE : View.GONE);
            Button b = mBtnList.get(k);
            b.setTextColor(on ? Theme.onColor(Theme.acc()) : Theme.txt());
            b.setBackground(round(on ? Theme.acc() : Theme.inner(), 12));
        }
    }

    /** 按钮上带数量：读出来多少条，一眼能在按钮上看到，不用点进去数。 */
    void refreshMbLabels() {
        if (mBtnList == null || mBtnList.isEmpty()) return;
        final String[] names = mBtnList.size() == 2 ? new String[]{"信道表", "台站信息"}
                : mBtnList.size() == 5 ? new String[]{"信道表", "联系人", "接收组", "DTMF", "区域"}
                : new String[]{"信道表"};
        for (int i = 0; i < mBtnList.size(); i++) {
            String n = names[i], cnt = "";
            if (n.equals("信道表")) {
                int c = ofList == null ? 0 : ofList.size();
                if (c > 0) cnt = " · " + c + " 条";
            } else if (n.equals("联系人")) {
                int c = ctList == null ? 0 : ctList.size();
                if (c > 0) cnt = " · " + c + " 个";
            } else if (n.equals("接收组")) {
                int c = rlList == null ? 0 : rlList.size();
                if (c > 0) cnt = " · " + c + " 组";
            } else if (n.equals("DTMF")) {
                int c = dtList == null ? 0 : dtList.size();
                if (c > 0) cnt = " · " + c + " 个";
            } else if (n.equals("区域")) {
                int c = znList == null ? 0 : znList.size();
                if (c > 0) cnt = " · " + c + " 个";
            } else if (n.equals("台站信息")) {
                if (stGen != null) cnt = " · 已读";
            }
            mBtnList.get(i).setText(n + cnt);
        }
    }

    void renderChannels() {
        if (toMain(this::renderChannels)) return;
        syncChWriteBtn();
        if (chKind == 0) { renderStockChannels(); return; }
        if (chKind == 2) { renderWaveX(); return; }
        renderOpenFw();
    }

    /** ② 那颗按钮跟着「待写 N 条」改字：改了几条、还没写，一眼能看出来。 */
    void syncChWriteBtn() {
        if (chWriteBtn == null) return;
        int n = 0;
        if ((chKind == 1 || chKind == 3) && ofList != null) {
            for (OpenFw.Ch c : ofList) if (c.dirty) n++;
        }
        int d = (chKind == 1 || chKind == 3) ? chDelList.size() : 0;
        String ex = (n > 0 && d > 0) ? "（改 " + n + " 条 · 删 " + d + " 条）"
                : n > 0 ? "（待写 " + n + " 条改动）"
                : d > 0 ? "（待删 " + d + " 条）" : "";
        chWriteBtn.setText(ex.isEmpty()
                ? "② 写入电台 · 按 " + famOf() + " 写"
                : "② 写入电台" + ex);
    }

    Spinner spinner(String[] items, int selected) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(Form.themedAdapter(this, items));
        sp.setSelection(selected);
        return sp;
    }

    /**
     * 套在页面里的表格滚动框。
     * 外层页面本身是 ScrollView，它一看到竖直拖动就在 onInterceptTouchEvent 里抢走手势，
     * 内层这层就再也收不到 MOVE —— 表现就是「表划不动，页面反而自己跑掉」。
     * 所以按下的那一刻先对父级 requestDisallowInterceptTouchEvent(true)，抬手再放开：
     * 手指落在表里只滚表；要翻页就在表外拖。滑到表头/表尾时同样先停住，不会连着把页面带跑。
     */
    /**
     * 页面这一层。外层 ScrollView 一看到竖直拖动就 onInterceptTouchEvent 抢手势，内层表再拦也来不及，
     * 所以这里先算一件事：这一下是按在表里的吗？按在表里，整段手势一律不拦，全交给表；
     * 按在表外照常滚页面。
     */
    static class PageScroll extends ScrollView {
        private boolean onInner;

        PageScroll(android.content.Context c) { super(c); }

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                onInner = hitsInner(this, e.getX(), e.getY());
            }
            if (onInner) return false;
            return super.onInterceptTouchEvent(e);
        }

        /** 从落点往下找：这一路上有没有碰到表（InnerScroll）。 */
        static boolean hitsInner(ViewGroup g, float x, float y) {
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() != View.VISIBLE) continue;
                float cx = x + g.getScrollX() - ch.getLeft();
                float cy = y + g.getScrollY() - ch.getTop();
                if (cx < 0 || cy < 0 || cx > ch.getWidth() || cy > ch.getHeight()) continue;
                if (ch instanceof InnerScroll) return true;
                if (ch instanceof ViewGroup && hitsInner((ViewGroup) ch, cx, cy)) return true;
            }
            return false;
        }
    }

    static class InnerScroll extends ScrollView {
        InnerScroll(android.content.Context c) { super(c); }

        @Override
        public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            int a = e.getActionMasked();
            android.view.ViewParent p = getParent();
            if (p != null) {
                if (a == android.view.MotionEvent.ACTION_DOWN) p.requestDisallowInterceptTouchEvent(true);
                else if (a == android.view.MotionEvent.ACTION_UP
                        || a == android.view.MotionEvent.ACTION_CANCEL
                        || a == android.view.MotionEvent.ACTION_POINTER_UP) p.requestDisallowInterceptTouchEvent(false);
            }
            return super.dispatchTouchEvent(e);
        }
    }

    /** 一个频率：MHz，五位小数；0 表示没填。 */
    String mhz(int hz) { return hz <= 0 ? "—" : String.format(Locale.US, "%.5f", hz / 1e6); }

    // ---- 信道表：三家固件共用一套显示（表头 + 对齐的单行 + 显示更多） ----------------

    /** 表格实测可用宽度（px），第一次布局后才有值；没有就按屏幕宽估算。 */
    int chPx;
    /** 码表卡：一排按钮 + 一次只铺一块内容（信道 / 联系人 / 接收组 / DTMF / 区域 / 台站信息）。 */
    java.util.List<LinearLayout> mBlockList;
    java.util.List<Button> mBtnList;
    int mbSel;
    /** 列表页每行末尾的「✕」：与当前 rows 对齐，null 表示这行不能删（空槽 / 读歪的）。 */
    java.util.List<Runnable> rowDelTaps;
    /** 待删的信道：列表里点 ✕ 只在这里记一笔，点 ② 写入电台 才真动电台。 */
    final java.util.List<OpenFw.Ch> chDelList = new java.util.ArrayList<>();
    int pageScrollRestore = -1;   // 二级页关掉时记下滚动位置，再开同一页时回到原处
    Button chWriteBtn;         // 信道页那颗「② 写入电台」，待写条数变了要改字

    /**
     * 列宽按「真正能用的宽度」算：序号 22、接收/发射各 72（够放 145.50000）、模式 38，
     * 名称吃掉剩下的；剩得够多才加「附加」列（带宽 / CC-TS），不够就砍掉，
     * 保证频率永远完整、名字不被挤成两个点。
     */
    int[] chWidths(boolean l) {
        int avail = chPx > 0 ? chPx
                : getResources().getDisplayMetrics().widthPixels - dp(l ? 470 : 62);
        int cols = l ? 6 : 5;
        int idx = dp(22), rx = dp(72), tx = dp(72), mode = dp(38);
        int gap = dp(4) * cols, extra = dp(92);
        if (avail - (idx + rx + tx + mode + gap + extra) < dp(104)) extra = 0;
        return extra > 0 ? new int[]{idx, 0, rx, tx, mode, extra} : new int[]{idx, 0, rx, tx, mode, 0};
    }

    /** 模式列只用短标签：FM / DMR / P25 / NXDN，数字模式靠颜色区分。 */
    static String shortMode(String mode) {
        if (mode == null) return "";
        String m = mode.trim();
        if (m.startsWith("数字 ")) m = m.substring(3);
        if (m.equals("模拟 FM")) m = "FM";
        return m;
    }

    /** wpx：单元格宽度（像素），0 表示吃掉剩下的空间。 */
    TextView chCell(String s, int color, int wpx, boolean mono) {
        TextView t = new TextView(this);
        t.setText(s == null ? "" : s);
        t.setTextSize(12);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (mono) t.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                wpx == 0 ? 0 : wpx, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (wpx == 0) lp.weight = 1f;
        lp.leftMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    View chHeader(boolean l) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(6), dp(6), dp(6), dp(6));
        h.setBackground(round(Theme.headRow(), 10));
        int[] w = chWidths(l);
        String[] cols = w[5] > 0 ? new String[]{"#", "名称", "接收", "发射", "模式", "附加"}
                : new String[]{"#", "名称", "接收", "发射", "模式"};
        for (int i = 0; i < cols.length; i++) {
            TextView t = chCell(cols[i], Theme.sub2(), w[i], false);
            t.setTextSize(10);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            h.addView(t);
        }
        return h;
    }

    View chRow(String[] f, int i, Runnable tap) {
        final boolean l = land();
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(6), dp(l ? 6 : 9), dp(6), dp(l ? 6 : 9));
        r.setBackgroundColor(i % 2 == 0 ? Theme.zebra() : Theme.bg2());
        String mode = shortMode(f[5]);
        boolean digital = !(mode.equals("FM") || mode.isEmpty());
        int[] w = chWidths(l);
        r.addView(chCell(f[0], Theme.sub3(), w[0], true));
        r.addView(chCell(f[1], Theme.txt(), 0, false));
        r.addView(chCell(f[2], Theme.sub2(), w[2], true));
        r.addView(chCell(f[3], Theme.sub2(), w[3], true));
        r.addView(chCell(mode, digital ? Theme.acc() : Theme.sub(), w[4], false));
        if (l && w[5] > 0) r.addView(chCell(f[6], Theme.sub2(), w[5], false));
        if (rowDelTaps != null && i < rowDelTaps.size() && rowDelTaps.get(i) != null) {
            final Runnable del = rowDelTaps.get(i);
            TextView x = text("\u2715", Theme.red(), 14);
            x.setGravity(Gravity.CENTER);
            x.setLayoutParams(new LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT));
            x.setOnClickListener(v -> del.run());
            r.addView(x);
        }
        r.setOnClickListener(v -> tap.run());
        return r;
    }

    /** 一屏先画 80 条，剩下的点「显示更多」，1024 条也不会一次堆出来卡住。 */
    void chChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 int[] from, TextView more) {
        int end = Math.min(rows.size(), from[0] + 80);
        for (int i = from[0]; i < end; i++) {
            list.addView(chRow(rows.get(i), i, taps.get(i)), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        from[0] = end;
        if (end >= rows.size()) {
            ViewGroup gp = (ViewGroup) more.getParent();
            if (gp != null) gp.removeView(more);
        } else {
            more.setText("显示更多（还有 " + (rows.size() - end) + " 条）");
        }
    }

    /** 名字空着的记录还是要显示出来（电台里确实有没起名的信道）。 */
    static String nmText(String name) { return name == null || name.trim().isEmpty() ? "（未命名）" : name; }

    void chTable(java.util.List<String[]> allRows, java.util.List<Runnable> allTaps) {
        chTable(allRows, allTaps, null);
    }

    /** dels 和 rows 对齐：null = 这行不能删。传了非 null 才在列表页显示「＋ 新增」和行尾「✕」。 */
    void chTable(java.util.List<String[]> allRows, java.util.List<Runnable> allTaps,
                 java.util.List<Runnable> allDels) {
        chBox.removeAllViews();
        refreshMbLabels();          // 信道读完，按钮上要立刻显示「· 79 条」
        if (allRows.isEmpty()) {
            chBox.addView(text("没有可显示的信道。", Theme.warn(), 12));
            return;
        }
        // 筛：名称 / 频率 / 编号任意对得上就留；筛空了不报错，只说清怎么恢复
        final String q = chFilter == null ? "" : chFilter.trim().toLowerCase(Locale.US);
        java.util.List<String[]> rows = allRows;
        java.util.List<Runnable> taps = allTaps;
        java.util.List<Runnable> dels = allDels;
        if (!q.isEmpty()) {
            java.util.List<String[]> fr = new java.util.ArrayList<>();
            java.util.List<Runnable> ft = new java.util.ArrayList<>();
            java.util.List<Runnable> fd = allDels == null ? null : new java.util.ArrayList<Runnable>();
            for (int i = 0; i < allRows.size(); i++) {
                String[] f = allRows.get(i);
                String hay = (f[0] + " " + f[1] + " " + f[2] + " " + f[3] + " " + f[5]).toLowerCase(Locale.US);
                if (hay.contains(q)) {
                    fr.add(f); ft.add(allTaps.get(i));
                    if (fd != null) fd.add(allDels.get(i));
                }
            }
            if (fr.isEmpty()) {
                chBox.addView(text("没有名称、频率或编号里有「" + chFilter.trim() + "」的信道。把上面的筛清空就全回来。",
                        Theme.warn(), 12));
                return;
            }
            rows = fr;
            taps = ft;
            dels = fd;
        }
        final java.util.List<String[]> showRows = rows;
        final java.util.List<Runnable> showTaps = taps;
        String line = q.isEmpty() ? ("全部 " + rows.size() + " 条")
                : ("筛出 " + rows.size() + " 条（筛：" + chFilter.trim() + "）");
        if (cacheAt > 0) line = "这份是 " + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US)
                .format(new java.util.Date(cacheAt)) + " 读的（App 里存着）\n" + line;
        // 空槽是补出来的行，不算信道：按钮上把「真信道」和「空槽行」分开写，免得跟上面「· N 条」对不上
        int empties = 0;
        for (String[] f : rows) if (f[1] != null && f[1].startsWith("（空槽")) empties++;
        Button open = new Button(this);
        open.setText("打开信道列表（" + (rows.size() - empties) + " 条"
                + (empties > 0 ? " · 空槽 " + empties + " 行" : "") + "）  \u203A");
        open.setAllCaps(false);
        open.setTextSize(14);
        open.setTextColor(Theme.acc());
        open.setBackground(round(Theme.inner(), 12));
        open.setPadding(0, dp(13), 0, dp(13));
        final java.util.List<Runnable> showDels = dels;
        final String subLine = line + " · 点一行改";
        open.setOnClickListener(v -> openListPage("信道表", subLine, showRows, showTaps, showDels, true));
        chBox.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chBox.addView(text("列表在单独一页里滚：整页只有一个滚动区，外层页面不动，返回后位置还在。",
                Theme.sub2(), 11));
    }

    /** 关掉二级页。 */
    void closePage() {
        rowDelTaps = null;
        if (pageOverlay != null) {
            // 关之前记一下滚到哪了：删掉一行、刷新这一页回来，不该又被扔回最顶上
            ScrollView sv = findSV(pageOverlay);
            if (sv != null) pageScrollRestore = sv.getScrollY();
            ViewGroup gp = (ViewGroup) pageOverlay.getParent();
            if (gp != null) gp.removeView(pageOverlay);
            pageOverlay = null;
        }
    }

    /** 在一棵视图里找那个滚动区（二级页只有一层 ScrollView）。 */
    static ScrollView findSV(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                ScrollView r = findSV(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /**
     * 二级页：整屏列表。长列表（信道 100+、联系人几十上百）全放这里滚，
     * 外面那层页面完全不参与手势 —— 不会再出现「手指落偏一点就变成划整页」或「划不到底」。
     * chan=true 按信道表七列画（带表头和筛选框），false 按一行一条联系人文案画。
     */
    void openListPage(final String title, final String sub,
                      final java.util.List<String[]> allRows, final java.util.List<Runnable> allTaps,
                      final boolean chan) {
        openListPage(title, sub, allRows, allTaps, null, chan);
    }

    void openListPage(final String title, final String sub,
                      final java.util.List<String[]> allRows, final java.util.List<Runnable> allTaps,
                      final java.util.List<Runnable> allDels, final boolean chan) {
        openListPage(title, sub, allRows, allTaps, allDels, chan, null, null);
    }

    /** addAction = 标题栏「＋ 新增」干什么；onBack = 点返回除了关页还要做什么（比如回到编辑弹窗）。 */
    void openListPage(final String title, final String sub,
                      final java.util.List<String[]> allRows, final java.util.List<Runnable> allTaps,
                      final java.util.List<Runnable> allDels, final boolean chan,
                      final Runnable addAction, final Runnable onBack) {
        if (wrapRoot == null) return;
        closePage();
        final FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(0xE60A0C10);
        ov.setClickable(true);
        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(Theme.card(), 16));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.setMargins(dp(5), dp(52), dp(5), dp(5));
        ov.addView(panel, plp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(6), dp(8), dp(10), dp(4));
        TextView back = text("\u2039 返回", Theme.acc(), 15);
        back.setPadding(dp(8), dp(8), dp(12), dp(8));
        back.setOnClickListener(v -> {
            closePage();
            if (onBack != null) onBack.run();
        });
        head.addView(back);
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t1 = text(title, Theme.txt(), 16);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        tt.addView(t1);
        if (sub != null && !sub.isEmpty()) tt.addView(text(sub, Theme.sub2(), 11));
        head.addView(tt);
        head.addView(text("共 " + allRows.size() + " 条", Theme.sub2(), 11));
        final java.util.List<Runnable> delSrc = allDels;
        if (delSrc != null) {
            TextView add = text("\uFF0B 新增", Theme.acc(), 14);
            add.setTypeface(Typeface.DEFAULT_BOLD);
            add.setPadding(dp(10), dp(6), dp(4), dp(6));
            add.setOnClickListener(v -> {
                if (addAction != null) addAction.run();
                else if (chan) newOfChannel(-1);
            });
            head.addView(add);
        }
        panel.addView(head);

        final java.util.ArrayList<String[]> rows = new java.util.ArrayList<>(allRows);
        final java.util.ArrayList<Runnable> taps = new java.util.ArrayList<>(allTaps);
        final java.util.ArrayList<Runnable> dels = delSrc == null ? null : new java.util.ArrayList<>(delSrc);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final TextView more = text("", Theme.acc(), 12);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(8), dp(12), dp(8), dp(16));
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(more);
        ScrollView sv = new ScrollView(this);      // 整页只有这一个滚动区
        sv.setFillViewport(false);
        sv.setBackgroundColor(Theme.bg());
        sv.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] from = {0};
        final Runnable paint = () -> {
            list.removeAllViews();
            from[0] = 0;
            if (more.getParent() == null) col.addView(more);
            if (chan) {
                int w = wrapRoot.getWidth();
                if (w <= 0) w = getResources().getDisplayMetrics().widthPixels;
                chPx = w - dp(26);
                rowDelTaps = dels;
                list.addView(chHeader(land()), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                chChunk(list, rows, taps, from, more);
            } else {
                ctChunk(list, rows, taps, dels, from, more);
            }
            sv.scrollTo(0, 0);
        };
        more.setOnClickListener(v -> {
            if (chan) chChunk(list, rows, taps, from, more);
            else ctChunk(list, rows, taps, dels, from, more);
        });

        if (chan) {
            EditText f = field("筛：名称 / 频率 / 编号（留空 = 全部）", "");
            f.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s2, int a, int b, int c) { }
                public void onTextChanged(CharSequence s2, int a, int b, int c) { }
                public void afterTextChanged(android.text.Editable e) {
                    String q = e == null ? "" : e.toString().trim().toLowerCase(Locale.US);
                    rows.clear();
                    taps.clear();
                    if (dels != null) dels.clear();
                    for (int i = 0; i < allRows.size(); i++) {
                        String[] f2 = allRows.get(i);
                        if (q.isEmpty()) {
                            rows.add(f2); taps.add(allTaps.get(i));
                            if (dels != null) dels.add(allDels.get(i));
                            continue;
                        }
                        String hay = (f2[0] + " " + f2[1] + " " + f2[2] + " " + f2[3] + " "
                                + (f2.length > 5 ? f2[5] : "")).toLowerCase(Locale.US);
                        if (hay.contains(q)) {
                            rows.add(f2); taps.add(allTaps.get(i));
                            if (dels != null) dels.add(allDels.get(i));
                        }
                    }
                    paint.run();
                }
            });
            panel.addView(f, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        panel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrapRoot.addView(ov, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pageOverlay = ov;
        paint.run();
        if (pageScrollRestore >= 0) {
            final int y = pageScrollRestore;
            pageScrollRestore = -1;
            sv.post(() -> {
                // 一次只铺 80 条：要回到很靠后的位置，先把前面的批次补齐，否则滚不到位
                int guard = 0;
                while (guard++ < 24 && more.getParent() != null && from[0] < rows.size()
                        && col.getHeight() < y + sv.getHeight()) {
                    if (chan) chChunk(list, rows, taps, from, more);
                    else ctChunk(list, rows, taps, dels, from, more);
                }
                sv.scrollTo(0, y);
            });
        }
    }

    /** 联系人那种「一行一整句」的列表也按 80 条一批画，几百个联系人也不会卡。 */
    void ctChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 int[] from, TextView more) {
        ctChunk(list, rows, taps, null, from, more);
    }

    /** 一行一整句的列表；dels 非空时行尾多一个红色 ✕（联系人删条目用）。 */
    void ctChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 java.util.List<Runnable> dels, int[] from, TextView more) {
        int end = Math.min(rows.size(), from[0] + 80);
        for (int i = from[0]; i < end; i++) {
            boolean zebra = i % 2 == 0;
            final Runnable tap = taps.get(i);
            Runnable del = (dels != null && i < dels.size()) ? dels.get(i) : null;
            if (del == null) {
                TextView row = text(rows.get(i)[0], Theme.txt(), 13);
                row.setPadding(dp(10), dp(11), dp(10), dp(11));
                row.setBackgroundColor(zebra ? Theme.zebra() : Theme.bg2());
                row.setOnClickListener(v -> tap.run());
                list.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                final Runnable delTap = del;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(11), dp(6), dp(11));
                row.setBackgroundColor(zebra ? Theme.zebra() : Theme.bg2());
                TextView t = text(rows.get(i)[0], Theme.txt(), 13);
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView x = text("\u2715", Theme.red(), 14);
                x.setGravity(Gravity.CENTER);
                x.setLayoutParams(new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));
                x.setOnClickListener(v -> delTap.run());
                row.addView(x);
                row.setOnClickListener(v -> tap.run());
                list.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        from[0] = end;
        if (end >= rows.size()) {
            ViewGroup gp = (ViewGroup) more.getParent();
            if (gp != null) gp.removeView(more);
        } else {
            more.setText("显示更多（还有 " + (rows.size() - end) + " 条）");
        }
    }

    /** 开放固件码表（OpenDMR / RadioFoundry 共用）：chKind 1 和 3 都走这里。 */
    void renderOpenFw() {
        if (chBox == null) return;
        chBox.removeAllViews();
        if (ofList == null || ofList.isEmpty()) {
            chBox.addView(text(chDelList.isEmpty()
                    ? "电台里没有信道（bank 位图全空）。"
                    : "表里没有信道了；还有 " + chDelList.size() + " 条标记待删，点 ② 写入电台 才真删。",
                    Theme.warn(), 12));
            return;
        }
        String fam = ofKind == OpenFw.KIND_RF ? "RadioFoundry" : "OpenDMR";
        int maxNo = 0, blank = 0, prev = 0, bad = 0;
        for (OpenFw.Ch c : ofList) {
            if (c.number > maxNo) maxNo = c.number;
            if (c.number > prev + 1) blank += c.number - prev - 1;
            if (c.bad) bad++;
            prev = c.number;
        }
        int pend = 0;
        for (OpenFw.Ch c : ofList) if (c.dirty) pend++;
        chBox.addView(text(fam + " · 基址 0x" + Integer.toHexString(ofBase) + " · 共 " + ofList.size()
                + " 条 · 编号 1–" + maxNo + (blank > 0 ? " · 空槽 " + blank : "")
                + (bad > 0 ? " · 读歪 " + bad : "")
                + (pend > 0 ? " · ✎ 待写 " + pend + " 条" : "")
                + (chDelList.isEmpty() ? "" : " · ✕ 待删 " + chDelList.size() + " 条")
                + " · 点一行改", (pend > 0 || !chDelList.isEmpty()) ? Theme.acc() : Theme.sub2(), 11));
        if (cacheAt > 0) {
            chBox.addView(text("这张表是 " + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US)
                    .format(new java.util.Date(cacheAt)) + " 从电台上读的，App 里存着（退出去再进来还在）；"
                    + "点 ① 重新读一遍就是电台现在的样子。", Theme.sub2(), 11));
        }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        chBuildRows(rows, taps, dels);
        chTable(rows, taps, dels);
    }

    /** 按现在这份 ofList 现算信道表的行；主卡和列表页共用，删掉一条后两边都能就地重算。 */
    void chBuildRows(java.util.List<String[]> rows, java.util.List<Runnable> taps,
                     java.util.List<Runnable> dels) {
        int last = 0;
        for (final OpenFw.Ch c : ofList) {
            // 删过的那几号还留着空位：补一行灰的，别让编号跳着看着像丢了数据
            for (int g = last + 1; g < c.number; g++) {
                final int slot = g;
                rows.add(new String[]{String.valueOf(slot), "（空槽 · 点这行新建）", "—", "—", "", "", ""});
                taps.add(() -> newOfChannel(slot));
                dels.add(null);
            }
            last = c.number;
            if (c.bad) {
                dels.add(null);
                rows.add(new String[]{String.valueOf(c.number), "（读歪了）", "—", "—", "", "", "点这行看怎么办"});
                taps.add(() -> say("第 " + c.number + " 号：位图说这一条在用，可读回来解不出频率（串口偶尔会掉一个包）。"
                        + "数据多半还在，点上面「① 读取信道表」再读一遍就行。"));
                continue;
            }
            String tone = c.rxTone.isEmpty() && c.txTone.isEmpty() ? "无"
                    : c.rxTone + "/" + (c.txTone.isEmpty() ? "无" : c.txTone);
            String extra = (OpenFw.digital(c.kind, c.mode) ? "CC" + c.colour + "/TS" + c.slot + " " : "")
                    + (c.wide ? "25k" : "12.5k") + (c.rxOnly ? " 只收" : "");
            rows.add(new String[]{(c.dirty ? "✎" : "") + c.number, nmText(c.name), mhz(c.rxHz), mhz(c.txHz),
                    tone, c.modeName(), c.dirty ? "待写" : extra});
            taps.add(() -> editOfChannel(c));
            dels.add(() -> confirmDeleteChannel(c));
        }
    }

    /** 标记删掉一条之后重开列表页：行按现在这份表重算，滚动位置沿用关页时记下的那个。 */
    void openChListPage() {
        if (ofList == null || ofList.isEmpty()) { renderChannels(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        chBuildRows(rows, taps, dels);
        int empties = 0;
        for (String[] f : rows) if (f[1] != null && f[1].startsWith("（空槽")) empties++;
        String sub = "全部 " + (rows.size() - empties) + " 条 · 点一行改，✕ 只是先标记";
        if (!chDelList.isEmpty()) sub += " · 待删 " + chDelList.size() + " 条";
        if (cacheAt > 0) {
            sub = "这份是 " + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US)
                    .format(new java.util.Date(cacheAt)) + " 读的（App 里存着）· 点 ① 才是电台现在的样子\n" + sub;
        }
        openListPage("信道表", sub, rows, taps, dels, true);
    }

    void renderStockChannels() {
        runOnUiThread(() -> {
            if (chBox == null) return;
            chBox.removeAllViews();
            if (cpTable == null) return;
            chBox.addView(text("原厂码表 · 页 0x" + Integer.toHexString(cpTable.pageAddr) + " · 共 "
                    + cpTable.channels.size() + " 条 · 点一行改", Theme.sub2(), 11));
            java.util.List<String[]> rows = new java.util.ArrayList<>();
            java.util.List<Runnable> taps = new java.util.ArrayList<>();
            for (final Codeplug.Channel ch : cpTable.channels) {
                String tone = ch.rxTone.isEmpty() && ch.txTone.isEmpty() ? "无"
                        : ch.rxTone + "/" + (ch.txTone.isEmpty() ? "无" : ch.txTone);
                rows.add(new String[]{String.valueOf(ch.index + 1), nmText(ch.name), mhz(ch.rxHz), mhz(ch.txHz),
                        tone, ch.dmr ? "DMR" : "模拟 FM", "12.5k"});
                taps.add(() -> editChannel(ch));
            }
            chTable(rows, taps);
        });
    }

    CheckBox check(String label, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setTextSize(13);
        c.setTextColor(Theme.txt());
        c.setChecked(on);
        return c;
    }

    /** 字段多的时候套一层滚动，不然底下的框会被挤出屏幕。 */
    /** 对话框：竖屏铺到 94% 宽（高度随内容），横屏 72% 宽 × 92% 高，长表单靠滚动，四个角都留得下按钮。 */
    void sizeDialog(AlertDialog dlg) {
        if (dlg.getWindow() == null) return;
        View decor = getWindow().getDecorView();
        int winW = decor.getWidth();
        if (winW <= 0) winW = getResources().getDisplayMetrics().widthPixels;
        int w = (int) (winW * (land() ? 0.72f : 0.94f));
        if (w > dp(680)) w = dp(680);
        WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
        lp.width = w;
        // 横屏把对话框窗口撑满（不然 AlertDialog 会把内容区自己压到只剩几百像素），竖屏随内容
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        dlg.getWindow().setAttributes(lp);
        curDlg = dlg;
        dlg.setOnDismissListener(d -> { if (curDlg == dlg) curDlg = null; });
    }

    /** 对话框里的滚动区：高度按方向给上限（竖屏半屏、横屏 62%），内容比上限矮就按内容收，长表单靠滚。 */
    View scroll(View inner) {
        // 注意：getResources().getDisplayMetrics() 在这里返回的是「自然方向」的 1080x2262，
        // 横屏时判断不出来，所以按自绘骨架的方向 + 真实窗口高度算。
        boolean l = land();
        int wh = getWindow().getDecorView().getHeight();
        if (wh <= 0) wh = getResources().getDisplayMetrics().heightPixels;
        final int winH = wh;
        final int maxH = (int) (winH * (l ? 0.62f : 0.60f));
        final ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        sv.addView(inner);
        sv.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        sv.post(() -> {
            View c = sv.getChildAt(0);
            int want = c == null ? 0 : c.getHeight();
            if (want > 0 && want < maxH) {
                ViewGroup.LayoutParams lp = sv.getLayoutParams();
                lp.height = want;
                sv.setLayoutParams(lp);
            }
        });
        android.widget.FrameLayout holder = new android.widget.FrameLayout(this);
        holder.addView(sv, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        return holder;
    }

    EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setTextSize(14);
        e.setTextColor(Theme.txt());
        e.setHintTextColor(Theme.sub3());
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        return e;
    }

    /** 原厂（宝锋 DM-32UV）信道编辑：照网站上「信道 / 模拟 FM / 数字 / 扫描」的分组。 */
    void editChannel(Codeplug.Channel ch) {
        Form f = new Form(this);

        Form.Group g1 = f.group("信道");
        EditText name = g1.text("名称", ch.name, "ASCII，最多 16 字节");
        Spinner kind = g1.spin("类型", new String[]{"模拟 FM", "数字 DMR"}, (ch.raw[0x18] & 0x10) != 0 ? 1 : 0);
        Spinner pow = g1.spin("功率", Cps.STOCK_POWER, Cps.stockPower(ch.raw));
        Spinner bw = g1.spin("带宽", new String[]{"12.5 kHz", "25 kHz"}, (ch.raw[0x19] & 0x80) != 0 ? 1 : 0);
        EditText[] ft = g1.pair("接收 MHz", "发射 MHz", mhz(ch.rxHz), mhz(ch.txHz));

        Form.Group ga = f.group("模拟 FM");
        EditText rtn = ga.text("接收亚音", ch.rxTone, "103.5 / D023N / 留空");
        EditText ttn = ga.text("发射亚音", ch.txTone, "留空表示无");

        Form.Group gd = f.group("数字 DMR");
        Spinner ts = gd.spin("时隙", new String[]{"时隙 1", "时隙 2"}, (ch.raw[0x1D] & 0x10) != 0 ? 1 : 0);
        EditText cc = gd.num("色码 CC", String.valueOf(ch.raw[0x1D] & 0x0F), "0–15");
        EditText rl = gd.num("接收组号", String.valueOf(ch.raw[0x1F] & 0xFF), "0 = 无，0–255");
        gd.note("原厂的发射联系人不在这条记录里（在 0x42 联系人块，按 2×频道序号+1 排），这版先不动它。");

        Form.Group gs = f.group("扫描");
        EditText scan = gs.num("扫描表号", String.valueOf((ch.raw[0x19] >> 2) & 0x1F), "0 = 不扫，0–31");

        Runnable refresh = () -> {
            boolean dig = kind.getSelectedItemPosition() == 1;
            ga.show(!dig);
            gd.show(dig);
        };
        kind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a, View v, int p, long id) { refresh.run(); }
            public void onNothingSelected(AdapterView<?> a) { }
        });
        refresh.run();

        AlertDialog dlg = themed()
                .setTitle("第 " + (ch.index + 1) + " 条信道")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存到电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Integer scanN = Form.parseInt(scan), ccN = Form.parseInt(cc), rlN = Form.parseInt(rl);
            if (scanN == null || ccN == null || rlN == null) { say("扫描表号 / 色码 / 接收组号要填数字"); return; }
            String err = Codeplug.apply(cpTable, ch, name.getText().toString(), ft[0].getText().toString(),
                    ft[1].getText().toString(), rtn.getText().toString(), ttn.getText().toString());
            if (err != null) { say(err); return; }
            err = Cps.applyStock(cpTable.page, ch.recOff, kind.getSelectedItemPosition() == 1,
                    pow.getSelectedItemPosition(), bw.getSelectedItemPosition() == 1, scanN,
                    ts.getSelectedItemPosition() + 1, ccN, rlN);
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("写信道", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                try {
                    say("先备份这一页：存到 " + save("信道页备份_0x" + Integer.toHexString(cpTable.pageAddr) + "_" + stamp() + ".bin",
                            cpTable.page.clone()));
                    Codeplug.writeBack(p, cpTable);
                    say("写入并回读校验通过：「" + name.getText() + "」 " + ft[0].getText() + " / " + ft[1].getText());
                    doReadChannels();
                } catch (FlashError e) {
                    say("写入失败：" + e.getMessage());
                } catch (Throwable t) {
                    say("写入出错：" + t);
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    LinearLayout ctBox, znBox, rlBox, dtBox, stBox;

    /** 联系人整屏列表（新建/删除/改完都重开一遍，页头的「共 N 条」才不会停在上一次的数）。 */
    void openContactsPage() {
        if (ctList == null) return;
        final java.util.List<String[]> rows = new java.util.ArrayList<>();
        final java.util.List<Runnable> taps = new java.util.ArrayList<>();
        final java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (final Cps.Contact c : ctList) {
            rows.add(new String[]{(c.index + 1) + ". " + c.name + "\u3000" + c.id + "\u3000"
                    + c.typeName() + " " + c.tsText()});
            taps.add(() -> editContact(c));
            dels.add(() -> confirmDeleteContact(c));
        }
        openListPage("联系人表", "点一个人改，✕ 删掉", rows, taps, dels, false, this::newContact, null);
    }

    void showContacts() {
        runOnUiThread(() -> {
            refreshMbLabels();
            if (ctBox == null) return;
            ctBox.removeAllViews();
            if (ctList == null) return;
            ctBox.addView(text("共 " + ctList.size() + " 个（点一个改，✕ 删掉）", Theme.sub2(), 11));
            final java.util.List<String[]> rows = new java.util.ArrayList<>();
            final java.util.List<Runnable> taps = new java.util.ArrayList<>();
            final java.util.List<Runnable> dels = new java.util.ArrayList<>();
            for (final Cps.Contact c : ctList) {
                rows.add(new String[]{(c.index + 1) + ". " + c.name + "　" + c.id + "　"
                        + c.typeName() + " " + c.tsText()});
                taps.add(() -> editContact(c));
                dels.add(() -> confirmDeleteContact(c));
            }
            ctBox.addView(button("＋ 新建联系人（写进电台）", v -> newContact()),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            Button open = new Button(this);
            open.setText("打开联系人列表（" + rows.size() + " 个）  \u203A");
            open.setAllCaps(false);
            open.setTextSize(14);
            open.setTextColor(Theme.acc());
            open.setBackground(round(Theme.inner(), 12));
            open.setPadding(0, dp(13), 0, dp(13));
            open.setOnClickListener(v -> openContactsPage());
            ctBox.addView(open, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        });
    }

    /** 写之前把目标扇区整片存到 下载/DM32（出错能还原），返回是否存成功。 */
    boolean saveSector(Port p, int addr) {
        int sector = addr & ~0xFFF;
        String why = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                byte[] page = new DebugLink(p, 3000).cpsReadBig(1, sector, 0x1000, 3);
                if (page != null && page.length >= 0x1000) {
                    say("扇区备份：存到 " + save("扇区_0x" + Integer.toHexString(sector) + "_" + stamp() + ".bin", page));
                    return true;
                }
                why = "只读到 " + (page == null ? 0 : page.length) + " 字节（要 4096）";
            } catch (Throwable t) {
                why = String.valueOf(t.getMessage() == null ? t : t.getMessage());
            }
            if (attempt == 1) {
                say("扇区备份第一次没读全（" + why + "），重连一次再读。");
            } else {
                say("扇区备份第 " + attempt + " 次还是没读全（" + why + "），稍等一下再读。");
            }
            // 电台的 CPS 口有时候会半死不活：重新握一次手 + 把线上残字节清干净，再读就好。
            try {
                DebugLink d = new DebugLink(p, 3000);
                d.cpsOpen();
                Loader.sleep(300);
                d.drain();
            } catch (Throwable ignored) { }
            Loader.sleep(400 * attempt);
        }
        say("扇区备份失败：" + why + "，为安全起见不写。");
        return false;
    }

    /** 逗号/空格分隔的数字串 → int[]；有非数字就返回 null。 */
    static int[] parseNums(String s) {
        if (s == null) return new int[0];
        String t = s.trim();
        if (t.isEmpty()) return new int[0];
        String[] parts = t.split("[,，、\\s]+");
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        for (String x : parts) {
            if (x.isEmpty()) continue;
            try { out.add(Integer.parseInt(x)); } catch (NumberFormatException e) { return null; }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    static String joinNums(int[] a) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) sb.append(i > 0 ? "," : "").append(a[i]);
        return sb.toString();
    }

    // ---- 接收组列表（开放固件） --------------------------------------------------------

    void showRxLists() {
        runOnUiThread(() -> {
            refreshMbLabels();
            if (rlBox == null) return;
            rlBox.removeAllViews();
            if (rlList == null) return;
            if (rlList.isEmpty()) { rlBox.addView(text("电台里没有接收组（+0x8D620 全是 0/0xFF）。", Theme.warn(), 12)); return; }
            rlBox.addView(text("共 " + rlList.size() + " 个（点一个改名字/成员）", Theme.sub2(), 11));
            for (Cps.RxList l : rlList) {
                StringBuilder sb = new StringBuilder("组 " + (l.index + 1) + "　"
                        + (l.name.isEmpty() ? "（未命名）" : l.name) + "　" + l.contacts.length + " 个");
                if (l.contacts.length == 0) {
                    sb.append("（空组）");
                } else {
                    sb.append("：");
                    int n = 0;
                    for (int no : l.contacts) {
                        if (n >= 6) { sb.append(" …（共 " + l.contacts.length + " 个）"); break; }
                        if (n > 0) sb.append("、");
                        sb.append(ctLabel(no));
                        n++;
                    }
                }
                TextView row = text(sb.toString(), Theme.txt(), 13);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                row.setBackgroundColor(Theme.bg());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(3);
                row.setLayoutParams(lp);
                row.setOnClickListener(v -> editRxList(l));
                rlBox.addView(row);
            }
        });
    }

    /** 联系人号换名字（只在「已经是第几条」这种地方用；没有联系人表就退成 #号）。 */
    String ctLabel(int no) {
        if (ctList != null) {
            for (Cps.Contact c : ctList) {
                if (c.index + 1 == no) {
                    return c.name == null || c.name.trim().isEmpty() ? ("#" + no) : c.name.trim();
                }
            }
        }
        return "#" + no;
    }

    /** 成员行右边那三颗小按钮（↑ ↓ ✕）。 */
    TextView memBtn(String s, View.OnClickListener r) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(Theme.acc());
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9), dp(5), dp(9), dp(5));
        t.setOnClickListener(r);
        return t;
    }

    /** 接收组成员：一行一个，↑↓ 调先后，✕ 删掉。 */
    /** 挑信道之前必须有信道表：没读就先问一句，读完接着刚才那步（不让人对着没反应发呆）。 */
    void ensureChTable(final Runnable after) {
        if (ofList != null && !ofList.isEmpty()) { if (after != null) after.run(); return; }
        themed().setTitle("先把信道表读上来")
                .setMessage("还没读信道表，这里只能看到信道序号，挑不了名字。\n现在读一遍？大约 1 分钟，读完接着刚才那步。")
                .setNegativeButton("先不读", null)
                .setPositiveButton("现在就读", (d, w) -> bgLine("读信道", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    busyShow("正在读取信道表（" + famOf() + "）……");
                    doReadChannels();
                    releaseRadio();
                    runOnUiThread(() -> { if (after != null) after.run(); });
                })).show();
    }

    /** 挑联系人之前必须有联系人表，同上（没认出固件就先读信道表认出基站）。 */
    void ensureContacts(final Runnable after) {
        if (ctList != null && !ctList.isEmpty()) { if (after != null) after.run(); return; }
        if (chKind != 1 && chKind != 3) { ensureChTable(() -> ensureContacts(after)); return; }
        themed().setTitle("先把联系人读上来")
                .setMessage("还没读联系人表，不知道电台里有哪些联系人。\n现在读一遍？大约十几秒，读完接着刚才那步。")
                .setNegativeButton("先不读", null)
                .setPositiveButton("现在就读", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    busyShow("正在读取联系人表……");
                    final int base = ofBase;
                    try {
                        ctList = Cps.contacts(p, base, (dd, t) -> { });
                    } catch (FlashError e) {
                        say("读联系人失败：" + e.getMessage());
                        return;
                    }
                    runOnUiThread(() -> {
                        showContacts();
                        if (after != null) after.run();
                    });
                })).show();
    }

    /** 调顺序的小菜单：点一行弹「上移一位 / 下移一位」。 */
    void moveMenu(String title, boolean canUp, boolean canDown, Runnable up, Runnable down) {
        final java.util.List<String> items = new java.util.ArrayList<>();
        if (canUp) items.add("上移一位");
        if (canDown) items.add("下移一位");
        if (items.isEmpty()) return;
        themed().setTitle(title)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (items.get(which).startsWith("上")) up.run();
                    else down.run();
                })
                .setNegativeButton("不改", null)
                .show();
    }

    /** 接收组成员：整屏二级页。点一行调顺序，✕ 从组里删掉，右上「＋」勾人加进来。 */
    void rxMemberPage(final Cps.RxList l, final java.util.ArrayList<Integer> mem, final String nameDraft) {
        final java.util.List<String[]> rows = new java.util.ArrayList<>();
        final java.util.List<Runnable> taps = new java.util.ArrayList<>();
        final java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (int i = 0; i < mem.size(); i++) {
            final int at = i;
            final int no = mem.get(i);
            String rn = ctLabel(no);
            rows.add(new String[]{(i + 1) + ". " + (rn.startsWith("#") ? ("\u8054\u7cfb\u4eba " + no) : rn)});
            taps.add(() -> moveMenu("第 " + (at + 1) + " 个 · " + ctLabel(no), at > 0, at < mem.size() - 1,
                    () -> { java.util.Collections.swap(mem, at, at - 1); rxMemberPage(l, mem, nameDraft); },
                    () -> { java.util.Collections.swap(mem, at, at + 1); rxMemberPage(l, mem, nameDraft); }));
            dels.add(() -> { mem.remove(at); rxMemberPage(l, mem, nameDraft); });
        }
        if (mem.isEmpty()) {
            rows.add(new String[]{"（这个组还是空的 · 点右上「＋」勾几个联系人进来）"});
            taps.add(() -> { });
            dels.add(null);
        }
        boolean noCt = (ctList == null || ctList.isEmpty());
        openListPage("接收组 " + (l.index + 1) + " · 成员",
                mem.size() + "/32 个 · " + (noCt ? "未读联系人，只有编号" : "点一行调顺序，✕ 删"),
                rows, taps, dels, false,
                () -> pickRxContacts(mem, () -> rxMemberPage(l, mem, nameDraft)),
                () -> editRxList(l, nameDraft, mem));
    }

    /** 勾选式加联系人：只列还没进这个组的，勾上的接到尾巴上。 */
    void pickRxContacts(final java.util.ArrayList<Integer> mem, final Runnable after) {
        if (ctList == null || ctList.isEmpty()) { ensureContacts(() -> pickRxContacts(mem, after)); return; }
        final java.util.List<CheckBox> boxes = new java.util.ArrayList<>();
        final java.util.List<Integer> nos = new java.util.ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(4), dp(14), dp(6));
        final TextView cnt = text("", Theme.sub2(), 12);
        cnt.setPadding(0, dp(2), 0, dp(6));
        box.addView(cnt);
        for (Cps.Contact c : ctList) {
            if (mem.contains(c.index + 1)) continue;
            CheckBox cb = new CheckBox(this);
            cb.setText((c.index + 1) + "　" + (c.name == null || c.name.trim().isEmpty() ? "（没名字）" : c.name.trim())
                    + "　" + c.id);
            cb.setTextSize(13);
            cb.setTextColor(Theme.txt());
            cb.setPadding(0, dp(3), 0, dp(3));
            box.addView(cb);
            boxes.add(cb);
            nos.add(c.index + 1);
        }
        if (boxes.isEmpty()) {
            say("联系人表里的人都已在这个组里了。");
            toastLong("能加的联系人都已经在这个组里了");
            if (after != null) after.run();
            return;
        }
        final Runnable upd = () -> {
            int n = 0;
            for (CheckBox b : boxes) if (b.isChecked()) n++;
            cnt.setText("已勾 " + n + " 个（组里现有 " + mem.size() + " 个，最多 32 个）");
        };
        for (CheckBox b : boxes) b.setOnCheckedChangeListener((x, y) -> upd.run());
        upd.run();
        ScrollView sc = new ScrollView(this);
        sc.addView(box);
        AlertDialog d = themed()
                .setTitle("勾上要加进这个组的联系人")
                .setView(sc)
                .setNegativeButton("取消", null)
                .setPositiveButton("好了", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int add = 0;
            for (int i = 0; i < boxes.size(); i++) {
                if (!boxes.get(i).isChecked()) continue;
                if (mem.size() >= 32) { say("一个接收组最多 32 个联系人，加不下了。"); return; }
                mem.add(nos.get(i));
                add++;
            }
            d.dismiss();
            say(add == 0 ? "一个都没勾，组没动。" : ("加了 " + add + " 个联系人进这个组（还没写电台）"));
            if (after != null) after.run();
        }));
        d.show();
        sizeDialog(d);
    }

    /** 熟手用的：直接填联系人序号，顺序就是组里的先后。 */
    void rxMemByText(final java.util.ArrayList<Integer> mem, final Runnable after) {
        Form f = new Form(this);
        Form.Group g = f.group("按序号填（高级）");
        int[] cur = new int[mem.size()];
        for (int i = 0; i < cur.length; i++) cur[i] = mem.get(i);
        final EditText e = g.text("联系人序号", joinNums(cur), "1,3,5 … 顺序＝组里的先后");
        g.note("填「联系人表」里的序号（联系人列表左边的数字），不是信道号。");
        AlertDialog d = themed()
                .setTitle("直接填成员序号")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("好了", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] a = parseNums(e.getText().toString().replace('\n', ','));
            if (a == null) { say("只能填数字（逗号或换行隔开）。"); return; }
            java.util.ArrayList<Integer> nl = new java.util.ArrayList<>();
            for (int no : a) if (no > 0 && !nl.contains(no)) nl.add(no);
            if (nl.size() > 32) { say("一个接收组最多 32 个，你填了 " + nl.size() + " 个。"); return; }
            mem.clear();
            mem.addAll(nl);
            d.dismiss();
            say("成员按你填的顺序排好了：" + mem.size() + " 个（还没写电台）");
            if (after != null) after.run();
        }));
        d.show();
        sizeDialog(d);
    }

    void editRxList(Cps.RxList l) { editRxList(l, l.name, null); }

    /** 接收组弹窗：只剩名字与「成员」入口，成员在整屏二级页里调（不再塞在弹窗里滚）。 */
    void editRxList(final Cps.RxList l, final String nameDraft, java.util.ArrayList<Integer> memDraft) {
        final java.util.ArrayList<Integer> mem = memDraft != null ? memDraft : new java.util.ArrayList<>();
        if (memDraft == null) for (int c : l.contacts) if (c > 0 && !mem.contains(c)) mem.add(c);

        Form f = new Form(this);
        Form.Group g = f.group("填名字、调成员");
        final EditText name = g.text("名字", nameDraft, "≤16 字节（8 个汉字）");
        final AlertDialog[] ref = new AlertDialog[1];
        g.box.addView(button("成员 " + mem.size() + " 个 · 点开整页调顺序 \u203A", v -> {
            final String nm = name.getText().toString();
            if (ref[0] != null) ref[0].dismiss();
            rxMemberPage(l, mem, nm);
        }));
        g.box.addView(button("高级：按序号一次填完", v -> {
            final String nm = name.getText().toString();
            if (ref[0] != null) ref[0].dismiss();
            rxMemByText(mem, () -> rxMemberPage(l, mem, nm));
        }));
        g.note("成员在下一页里点：点一行调顺序，✕ 从组里删掉，右上「＋」加人。\n"
                + "回来点「写回电台」，这一条接收组才真写进电台。");

        AlertDialog dlg = themed()
                .setTitle("接收组 " + (l.index + 1))
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        ref[0] = dlg;
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] ms2 = new int[mem.size()];
            int i = 0;
            for (int no : mem) ms2[i++] = no;
            String err = Cps.applyRxList(l, name.getText().toString(), ms2);
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                int base = ofBase;
                if (!saveSector(p, base + Cps.LISTS + l.index * Cps.LIST_SIZE)) return;
                try {
                    Cps.writeRxList(p, base, l);
                    say("写入并回读通过：" + l.line());
                    saveCacheSoon();
                    showRxLists();
                } catch (FlashError e) {
                    say("写接收组失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    // ---- DTMF 联系人（开放固件） -------------------------------------------------------

    void showDtmf() {
        refreshMbLabels();
        runOnUiThread(() -> {
            if (dtBox == null) return;
            dtBox.removeAllViews();
            if (dtList == null) return;
            if (dtList.isEmpty()) { dtBox.addView(text("电台里没有 DTMF 联系人。", Theme.warn(), 12)); return; }
            dtBox.addView(text("共 " + dtList.size() + " 个（点一个改名字/数码）", Theme.sub2(), 11));
            for (Cps.Dtmf d : dtList) {
                TextView row = text(d.line(), Theme.txt(), 13);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                row.setBackgroundColor(Theme.bg());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(3);
                row.setLayoutParams(lp);
                row.setOnClickListener(v -> editDtmf(d));
                dtBox.addView(row);
            }
        });
    }

    void editDtmf(Cps.Dtmf d) {
        Form f = new Form(this);
        Form.Group g = f.group("DTMF " + (d.index + 1));
        EditText name = g.text("名字", d.name, "≤16 字节（8 个汉字）");
        EditText code = g.text("数码", d.code, "0-9 A-D * #，最长 16 位");
        g.note("数码只能有 0-9、A-D、*、#，大写自动转。电台拨号时按这个名字找码。");
        AlertDialog dlg = themed()
                .setTitle("DTMF 联系人 " + (d.index + 1))
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        dlg.setOnShowListener(dd -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String err = Cps.applyDtmf(d, name.getText().toString(), code.getText().toString());
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                if (!saveSector(p, d.addr)) return;
                try {
                    Cps.writeDtmf(p, d);
                    say("写入并回读通过：" + d.line());
                    saveCacheSoon();
                    showDtmf();
                } catch (FlashError e) {
                    say("写 DTMF 失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    // ---- 区域：改名 / 改成员 -----------------------------------------------------------

    /** 一条信道在勾选列表里怎么叫：序号 + 名字 + 收发频率。 */
    String chPickLabel(OpenFw.Ch c) {
        String f = mhz(c.rxHz);
        if (c.txHz > 0 && c.txHz != c.rxHz) f += " / " + mhz(c.txHz);
        String nm = c.name == null || c.name.trim().isEmpty() ? "（没名字）" : c.name.trim();
        return c.number + "\u3000" + nm + "\u3000" + f;
    }

    /** 只拿信道号换名字（区域 / 接收组列表里给人看的那一行）。 */
    String chLabel(int no) {
        if (ofList != null) {
            for (OpenFw.Ch c : ofList) {
                if (c.number == no) {
                    return c.name == null || c.name.trim().isEmpty() ? ("#" + no) : c.name.trim();
                }
            }
        }
        return "#" + no;
    }

    /** 区域成员：整屏二级页。点一行调顺序，✕ 从区里删掉，右上「＋」勾信道加进来。 */
    void zoneMemberPage(final Cps.Zone z, final java.util.ArrayList<Integer> mem, final String nameDraft) {
        final java.util.List<String[]> rows = new java.util.ArrayList<>();
        final java.util.List<Runnable> taps = new java.util.ArrayList<>();
        final java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (int i = 0; i < mem.size(); i++) {
            final int at = i;
            final int no = mem.get(i);
            String zn = chLabel(no);
            rows.add(new String[]{(i + 1) + ". \u4FE1\u9053 " + no + (zn.startsWith("#") ? "" : ("\u3000" + zn))});
            taps.add(() -> moveMenu("第 " + (at + 1) + " 条 · " + chLabel(no), at > 0, at < mem.size() - 1,
                    () -> { java.util.Collections.swap(mem, at, at - 1); zoneMemberPage(z, mem, nameDraft); },
                    () -> { java.util.Collections.swap(mem, at, at + 1); zoneMemberPage(z, mem, nameDraft); }));
            dels.add(() -> { mem.remove(at); zoneMemberPage(z, mem, nameDraft); });
        }
        if (mem.isEmpty()) {
            rows.add(new String[]{"（这个区还是空的 · 点右上「＋」勾几条信道进来）"});
            taps.add(() -> { });
            dels.add(null);
        }
        boolean noCh = (ofList == null || ofList.isEmpty());
        openListPage("区 " + (z.index + 1) + " · 成员",
                mem.size() + "/80 条 · " + (noCh ? "未读信道表，只有序号" : "点一行调顺序，✕ 删"),
                rows, taps, dels, false,
                () -> pickZoneChannels(mem, () -> zoneMemberPage(z, mem, nameDraft)),
                () -> editZone(z, nameDraft, mem));
    }

    /** 勾选式加信道：只列还不在这个区里的，勾上的按信道号顺序接到尾巴上。 */
    void pickZoneChannels(final java.util.ArrayList<Integer> mem, final Runnable after) {
        if (ofList == null || ofList.isEmpty()) { ensureChTable(() -> pickZoneChannels(mem, after)); return; }
        final java.util.List<CheckBox> boxes = new java.util.ArrayList<>();
        final java.util.List<Integer> nos = new java.util.ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(4), dp(14), dp(6));
        final TextView cnt = text("", Theme.sub2(), 12);
        cnt.setPadding(0, dp(2), 0, dp(6));
        box.addView(cnt);
        for (OpenFw.Ch c : ofList) {
            if (c.rxHz <= 0 && c.txHz <= 0) continue;          // 空槽不列
            if (mem.contains(c.number)) continue;              // 已经在区里的不重复列
            CheckBox cb = new CheckBox(this);
            cb.setText(chPickLabel(c));
            cb.setTextSize(13);
            cb.setTextColor(Theme.txt());
            cb.setPadding(0, dp(3), 0, dp(3));
            box.addView(cb);
            boxes.add(cb);
            nos.add(c.number);
        }
        if (boxes.isEmpty()) {
            say("信道表里能加的都加到这个区里了。");
            toastLong("信道表里的信道都已经在这个区里了");
            if (after != null) after.run();
            return;
        }
        final Runnable upd = () -> {
            int n = 0;
            for (CheckBox b : boxes) if (b.isChecked()) n++;
            cnt.setText("已勾 " + n + " 条（区里现有 " + mem.size() + " 条，最多 80 条）");
        };
        for (CheckBox b : boxes) b.setOnCheckedChangeListener((x, y) -> upd.run());
        upd.run();
        ScrollView sc = new ScrollView(this);
        sc.addView(box);
        AlertDialog d = themed()
                .setTitle("勾上要加进这个区的信道")
                .setView(sc)
                .setNegativeButton("取消", null)
                .setPositiveButton("好了", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int add = 0;
            for (int i = 0; i < boxes.size(); i++) {
                if (!boxes.get(i).isChecked()) continue;
                if (mem.size() >= 80) { say("一个区最多 80 条信道，加不下了。"); return; }
                mem.add(nos.get(i));
                add++;
            }
            d.dismiss();
            say(add == 0 ? "一条都没勾，区没动。" : ("加了 " + add + " 条信道进这个区（还没写电台）"));
            if (after != null) after.run();
        }));
        d.show();
        sizeDialog(d);
    }

    /** 熟手用的：直接填信道序号，顺序就是旋钮顺序。 */
    void zoneMemByText(final java.util.ArrayList<Integer> mem, final Runnable after) {
        Form f = new Form(this);
        Form.Group g = f.group("按序号填（高级）");
        int[] cur = new int[mem.size()];
        for (int i = 0; i < cur.length; i++) cur[i] = mem.get(i);
        final EditText e = g.text("信道序号", joinNums(cur), "2,4,3,5 … 顺序＝旋钮顺序");
        g.note("填信道表里的序号（信道列表左边的数字），排在前面的先转。");
        AlertDialog d = themed()
                .setTitle("直接填成员序号")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("好了", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] a = parseNums(e.getText().toString().replace('\n', ','));
            if (a == null) { say("只能填数字（逗号或换行隔开）。"); return; }
            java.util.ArrayList<Integer> nl = new java.util.ArrayList<>();
            for (int no : a) if (no > 0 && !nl.contains(no)) nl.add(no);
            if (nl.size() > 80) { say("一个区最多 80 条信道，你填了 " + nl.size() + " 条。"); return; }
            mem.clear();
            mem.addAll(nl);
            d.dismiss();
            say("成员按你填的顺序排好了：" + mem.size() + " 条（还没写电台）");
            if (after != null) after.run();
        }));
        d.show();
        sizeDialog(d);
    }

    void editZone(Cps.Zone z) { editZone(z, z.name, null); }

    /** 区域弹窗：只剩名字与「成员」入口，成员在整屏二级页里调。 */
    void editZone(final Cps.Zone z, final String nameDraft, java.util.ArrayList<Integer> memDraft) {
        final java.util.ArrayList<Integer> mem = memDraft != null ? memDraft : new java.util.ArrayList<>();
        if (memDraft == null) for (int c : z.channels) if (c > 0 && !mem.contains(c)) mem.add(c);

        Form f = new Form(this);
        Form.Group g = f.group("填名字、调成员");
        final EditText name = g.text("名字", nameDraft, "≤16 字节（8 个汉字）");
        final AlertDialog[] ref = new AlertDialog[1];
        g.box.addView(button("成员 " + mem.size() + " 条 · 点开整页调顺序 \u203A", v -> {
            final String nm = name.getText().toString();
            if (ref[0] != null) ref[0].dismiss();
            zoneMemberPage(z, mem, nm);
        }));
        g.box.addView(button("高级：按序号一次填完", v -> {
            final String nm = name.getText().toString();
            if (ref[0] != null) ref[0].dismiss();
            zoneMemByText(mem, () -> zoneMemberPage(z, mem, nm));
        }));
        g.note("成员在下一页里点：点一行调顺序，✕ 从区里删掉，右上「＋」加信道。\n"
                + "回来点「写回电台」，这一条区才真写进电台（区域表是单独一块，不走信道那边的「② 写入电台」）。");

        AlertDialog dlg = themed()
                .setTitle("区域 " + (z.index + 1))
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        ref[0] = dlg;
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] ms2 = new int[mem.size()];
            int i = 0;
            for (int no : mem) ms2[i++] = no;
            String err = Cps.applyZone(z, name.getText().toString(), ms2);
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                if (!saveSector(p, z.addr)) return;
                try {
                    Cps.writeZone(p, z);
                    say("写入并回读通过：区 " + (z.index + 1) + " " + z.name + " " + z.channels.length + " 条");
                    saveCacheSoon();
                    showZones();
                } catch (FlashError e) {
                    say("写区域失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    // ---- 台站信息（原厂） --------------------------------------------------------------

    void showStockGen() {
        refreshMbLabels();
        runOnUiThread(() -> {
            if (stBox == null) return;
            stBox.removeAllViews();
            if (stGen == null) return;
            String txt = "开机第一行：" + (stGen.hasSettings ? "「" + stGen.boot1 + "」" : "（没找到 settings 页）")
                    + "\n开机第二行：" + (stGen.hasSettings ? "「" + stGen.boot2 + "」" : "—")
                    + "\nDMR ID：" + (stGen.hasIds ? (stGen.dmrId > 0 ? String.valueOf(stGen.dmrId) : "（无有效记录）")
                    + "　呼号：" + stGen.callsign : "（没找到 ids 页）")
                    + "\n页地址：settings " + (stGen.settingsAddr < 0 ? "—" : "0x" + Integer.toHexString(stGen.settingsAddr))
                    + "，ids " + (stGen.idsAddr < 0 ? "—" : "0x" + Integer.toHexString(stGen.idsAddr));
            TextView t = text(txt, Theme.txt(), 13);
            t.setPadding(dp(10), dp(9), dp(10), dp(9));
            t.setBackgroundColor(Theme.bg());
            t.setOnClickListener(v -> editStockGen());
            stBox.addView(t);
            stBox.addView(button("② 改台站信息", v -> editStockGen()));
        });
    }

    void editStockGen() {
        if (stGen == null) { say("先点「① 读台站信息」。"); return; }
        Form f = new Form(this);
        Form.Group g = f.group("台站信息（原厂）");
        EditText b1 = g.text("开机第一行", stGen.boot1, "ASCII ≤14 字符");
        EditText b2 = g.text("开机第二行", stGen.boot2, "ASCII ≤14 字符，留空 = 不显示");
        EditText idt = g.num("DMR ID", stGen.dmrId > 0 ? String.valueOf(stGen.dmrId) : "", "1–16776415");
        EditText call = g.text("呼号", stGen.callsign, "ASCII ≤13 字符");
        g.note("原厂这两栏是 ASCII 定长字段，中文写进去电台会显示乱码，所以这里只收英文/数字/空格。"
                + (stGen.hasSettings ? "" : "\n（没找到 settings 页，两行改动会被忽略）")
                + (stGen.hasIds ? "" : "\n（没找到 ids 页，ID/呼号改动会被忽略）"));
        AlertDialog dlg = themed()
                .setTitle("台站信息")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String err = Cps.applyStockGeneral(stGen, b1.getText().toString(), b2.getText().toString(),
                    call.getText().toString(), idt.getText().toString());
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                if (stGen.hasSettings && !saveSector(p, stGen.settingsAddr)) return;
                if (stGen.hasIds && !saveSector(p, stGen.idsAddr)) return;
                try {
                    Cps.writeStockGeneral(p, stGen);
                    say("台站信息写入并回读通过：\"" + stGen.boot1 + "\" / \"" + stGen.boot2 + "\" / ID " + stGen.dmrId);
                    showStockGen();
                } catch (FlashError e) {
                    say("写台站信息失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    /** 新建联系人：找第一个空槽（名字首字节 0xFF）写 24 字节，写前存扇区备份、写完回读比对。 */
    void newContact() {
        if (ofBase <= 0) { say("先点「① 读取信道表」认出基站，再新建联系人。"); ensureChTable(this::newContact); return; }
        Form f = new Form(this);
        Form.Group g = f.group("填这几项");
        final EditText name = g.text("名字", "新联系人", "≤16 字节（8 个汉字，中文写 GB18030）");
        final EditText id = g.text("号码 DMR ID", "1000001", "1–16776415；全呼不用填");
        final Spinner type = g.spin("类型", Cps.Contact.TYPES, 0);
        final Spinner ts = g.spin("时隙", new String[]{"不指定", "时隙 1", "时隙 2"}, 0);
        g.note("写进第一个空格（固件认定的空槽＝名字首字节 0xFF，联系人表没有位图）。\n"
                + "写之前先把这一格所在的 4 KB 扇区存到 下载/DM32，写完回读比对；不满意可以用那份备份还原。");
        final AlertDialog dlg = themed()
                .setTitle("新建联系人")
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写进电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String nm = name.getText().toString().trim();
            if (nm.isEmpty()) { say("名字不能为空。"); return; }
            if (Text.encode(nm).length > 16) { say(Text.tooLong(Text.encode(nm).length, 16)); return; }
            final int ty = type.getSelectedItemPosition();
            int parsed = 0xFFFFFF;
            if (ty != 2) {
                try { parsed = Integer.parseInt(id.getText().toString().trim()); }
                catch (NumberFormatException e) { say("号码要填数字。"); return; }
                if (parsed < 1 || parsed > 16776415) { say("号码范围 1–16776415。"); return; }
            }
            final int fid = parsed, fts = ts.getSelectedItemPosition();
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                try {
                    int base = ofBase;
                    int slot = Cps.contactFreeSlot(p, base);
                    if (slot < 0) throw new FlashError("联系人表 1024 格全满，先删掉几个再新建。");
                    final int addr = base + Cps.CONTACTS_OFF + slot * Cps.CONTACT_SIZE;
                    if (!saveSector(p, addr)) return;
                    byte[] rec = Cps.contactRecord(nm, fid, ty, fts);
                    Cps.writeContactRecord(p, addr, rec);
                    Cps.Contact c = Cps.decodeContact(slot, addr, rec);
                    if (c != null) {
                        if (ctList == null) ctList = new java.util.ArrayList<>();
                        ctList.add(c);
                        java.util.Collections.sort(ctList, (a, b) -> Integer.compare(a.index, b.index));
                    }
                    say("新建好了：第 " + (slot + 1) + " 号 " + nm + "　" + fid + "（回读通过）");
                    saveCacheSoon();
                    showContacts();
                    runOnUiThread(() -> { if (pageOverlay != null) openContactsPage(); });
                } catch (FlashError e) {
                    say("新建联系人失败：" + e.getMessage());
                } catch (Throwable t) {
                    say("新建联系人出错：" + t);
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    /** 删联系人前先看接收组：固件自己也不让删被组引用的人。 */
    /** 读一遍接收组：删联系人前要先知道谁被哪个组引用（固件自己也会拒删被引用的人）。 */
    void readRxListsNow(Port p) throws FlashError {
        busyShow("正在读取接收组列表……");
        rlList = Cps.rxLists(p, ofBase, (d, t) -> busyStep("正在读取接收组 第 " + d + "/" + t + " 条"));
        showRxLists();
    }

    void confirmDeleteContact(final Cps.Contact c) {
        if (rlList == null) {     // 还没读过接收组：自己先读一遍，别让用户去别处翻按钮
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                if (chKind != 1 && chKind != 3) { say("先读一次信道表，让它认出固件族。"); return; }
                try {
                    readRxListsNow(p);
                    say("先读出 " + rlList.size() + " 个接收组：看看有没有组在用这个人。");
                } catch (FlashError e) {
                    say("读接收组失败，没敢删：" + e.getMessage());
                    return;
                }
                confirmDeleteContact(c);
            });
            return;
        }
        for (Cps.RxList l : rlList) {
            for (int no : l.contacts) {
                if (no == c.index + 1) {
                    String ln = (l.name == null || l.name.trim().isEmpty()) ? ("第 " + (l.index + 1) + " 组") : l.name;
                    say("第 " + (c.index + 1) + " 号还在接收组「" + ln + "」里：先把它从那个组删掉，再删联系人。");
                    return;
                }
            }
        }
        runOnUiThread(() -> themed().setTitle("删掉第 " + (c.index + 1) + " 号？")
                .setMessage(c.line() + "\n\n删了就是把这一格清成空槽（整条 0xFF、号码清 0，跟电台自己删一样）。\n"
                        + "写之前先把这一格所在的 4 KB 扇区存到 下载/DM32。")
                .setNegativeButton("不删", null)
                .setPositiveButton("删掉", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    try {
                        if (!saveSector(p, c.addr)) return;
                        Cps.deleteContactRecord(p, c);
                        if (ctList != null) ctList.remove(c);
                        say("第 " + (c.index + 1) + " 号删掉了（回读确认整条 0xFF）");
                        saveCacheSoon();
                        showContacts();
                        runOnUiThread(() -> { if (pageOverlay != null) openContactsPage(); });
                    } catch (FlashError e) {
                        say("删联系人失败：" + e.getMessage());
                    } catch (Throwable t) {
                        say("删联系人出错：" + t);
                    }
                }))
                .show());
    }

    void editContact(Cps.Contact c) {
        Form f = new Form(this);
        Form.Group g = f.group("填这几项");
        EditText name = g.text("名字", c.name, "≤16 字节（8 个汉字，中文写 GB18030）");
        EditText id = g.text(c.type == 2 ? "号码（全呼固定）" : "号码 DMR ID", String.valueOf(c.id), "4600000");
        Spinner type = g.spin("类型", Cps.Contact.TYPES, Math.max(0, Math.min(2, c.type)));
        Spinner ts = g.spin("时隙", new String[]{"不指定", "时隙 1", "时隙 2"}, Math.max(0, Math.min(2, c.ts)));

        AlertDialog dlg = themed()
                .setTitle("联系人 " + (c.index + 1))
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String err = Cps.applyContact(c, name.getText().toString(), id.getText().toString(),
                    type.getSelectedItemPosition(), ts.getSelectedItemPosition());
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("读写电台", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                try {
                    int sector = c.addr & ~0xFFF;
                    int off = c.addr - sector;
                    byte[] page = new DebugLink(p, 3000).cpsReadBig(1, sector, 4096, 3);
                    if (page == null || page.length < 4096) throw new FlashError("读不到联系人所在扇区");
                    say("扇区备份：存到 " + save("联系人扇区_0x" + Integer.toHexString(sector) + "_" + stamp() + ".bin", page.clone()));
                    System.arraycopy(c.raw, 0, page, off, Cps.CONTACT_SIZE);
                    if (!new DebugLink(p, 3000).writeSector(sector, page)) throw new FlashError("电台拒绝写入");
                    byte[] back = new DebugLink(p, 3000).cpsReadBig(1, c.addr, Cps.CONTACT_SIZE, 3);
                    for (int i = 0; i < Cps.CONTACT_SIZE; i++) {
                        if (back == null || back.length < Cps.CONTACT_SIZE || back[i] != c.raw[i]) {
                            throw new FlashError("回读不一致：偏移 " + i);
                        }
                    }
                    say("写入并回读通过：" + c.line());
                    saveCacheSoon();
                    showContacts();
                    runOnUiThread(() -> { if (pageOverlay != null) openContactsPage(); });
                } catch (FlashError e) {
                    say("写联系人失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    void showZones() {
        runOnUiThread(() -> {
            refreshMbLabels();
            if (znBox == null) return;
            znBox.removeAllViews();
            if (znList == null) return;
            if (znList.isEmpty()) { znBox.addView(text("电台里没有区域。", Theme.warn(), 12)); return; }
            znBox.addView(text("共 " + znList.size() + " 个（点一个改名字/成员）", Theme.sub2(), 11));
            if (ofList == null || ofList.isEmpty())
                znBox.addView(text("还没读信道表，这里只能看到序号；先点上面「① 读取信道表」就能看到名字。",
                        Theme.sub2(), 11));
            for (Cps.Zone z : znList) {
                StringBuilder sb = new StringBuilder("区 " + (z.index + 1) + "　" + z.name + "　" + z.channels.length + " 条");
                if (z.channels.length == 0) {
                    sb.append("（空区）");
                } else {
                    sb.append("：");
                    int n = 0;
                    for (int no : z.channels) {
                        if (n >= 6) { sb.append(" …（共 " + z.channels.length + " 条）"); break; }
                        if (n > 0) sb.append("、");
                        sb.append(chLabel(no));
                        n++;
                    }
                }
                TextView row = text(sb.toString(), Theme.txt(), 13);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                row.setBackgroundColor(Theme.bg());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(3);
                row.setLayoutParams(lp);
                row.setOnClickListener(v -> editZone(z));
                znBox.addView(row);
            }
        });
    }

    static final int[] POW_VALUES = {0, 1, 3, 6, 9, 10};
    static final String[] POW_NAMES = {"跟随整机", "最小", "低", "中", "高", "最大"};
    static final String[] ALIAS_NAMES = {"关", "APRS", "文本", "APRS+文本"};
    static final String[] SFR_ROLE = {"关", "标准中继用户", "ERDM 中继用户", "标准中继", "ERDM 式中继"};
    static final String[] SFR_FRAME = {"自动", "MS 同步", "TS1/TS2 同步", "BS 同步"};
    static final String[] SFR_CCSET = {"与信道相同", "单独设置"};
    static final String[] NUM16 = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15"};

    /**
     * 开放固件（OpenDMR / RadioFoundry）信道编辑。
     * 布局照网站上码表编辑器的分组：信道 → 模拟 FM → 数字 → 扫描与省电 → 定位/APRS → 单频中继 SFR，
     * 模式一切换就把用不上的那组收起来。字段取 records.js 的 decodeChannel/encodeChannel 全集。
     */
    /**
     * 新建一条信道：空槽那行点进来 = 就建在这一号；列表页顶上「＋ 新增」= 自动找最小的空号。
     * 先给一份能用的模板（145.500 收发、FM、跟随整机功率），用户在编辑框里改；
     * 保存只进 App 的待写表，点 ② 写入电台 才真动电台（写记录 → 置位图，见 OpenFw.add）。
     */
    void newOfChannel(int slot) {
        if (ofList == null || ofList.isEmpty()) {
            say("先点 ① 读取信道表，才知道哪些号是空的。");
            toastLong("先读一次信道表");
            return;
        }
        if (slot <= 0) {
            slot = 1;
            while (slot <= 1024) {
                boolean used = false;
                for (OpenFw.Ch c : ofList) if (c.number == slot) { used = true; break; }
                if (!used) break;
                slot++;
            }
            if (slot > 1024) { say("1–1024 号都占满了，没有空槽。"); return; }
        }
        final OpenFw.Ch c = new OpenFw.Ch();
        c.kind = ofKind;
        c.number = slot;
        c.addr = ofBase + OpenFw.channelAddr(slot);
        java.util.Arrays.fill(c.raw, (byte) 0xFF);
        c.name = "新信道";
        c.rxHz = 145500000;
        c.txHz = 145500000;
        c.mode = 0;
        c.power = 0;
        c.slot = 1;
        String err = OpenFw.encode(c);
        if (err != null) { say("模板填不出来：" + err); return; }
        c.dirty = true;
        c.added = true;
        say("新建第 " + slot + " 条：默认 145.50000 收发、FM。改好点「保存（先存 App）」，再点 ② 写入电台。");
        editOfChannel(c);
    }

    void editOfChannel(OpenFw.Ch c) {
        final boolean rf = c.kind == OpenFw.KIND_RF;
        Form f = new Form(this);

        // ---- 信道 ----
        Form.Group g1 = f.group("信道");
        EditText name = g1.text("名称", c.name, "≤16 字节");
        Spinner mode = g1.spin("模式", OpenFw.modes(c.kind), c.mode);
        Spinner power = g1.spin("功率", POW_NAMES, Form.spinIndex(POW_VALUES, c.power));
        EditText[] ft = g1.pair("接收 MHz", "发射 MHz", mhz(c.rxHz), mhz(c.txHz));
        EditText tot = g1.num("发射限时 s", String.valueOf(c.tot), "0 = 不限，15 秒一步");
        CheckBox rxOnly = g1.check("只接收（不许发射）", c.rxOnly);

        // ---- 模拟 FM ----
        Form.Group gFm = f.group("模拟 FM");
        Spinner bw = gFm.spin("带宽", new String[]{"12.5 kHz", "25 kHz"}, c.wide ? 1 : 0);
        EditText rtn = gFm.text("接收亚音", c.rxTone, "103.5 / D023N / 留空");
        EditText ttn = gFm.text("发射亚音", c.txTone, "留空表示无");
        String[] sqs = new String[22];
        sqs[0] = "跟随整机";
        for (int i = 1; i <= 21; i++) sqs[i] = String.valueOf(i);
        Spinner sq = gFm.spin("静噪", sqs, Math.max(0, Math.min(21, c.squelch)));
        CheckBox vox = gFm.check("VOX 声控发射", c.vox);
        CheckBox tb = gFm.check("1750 Hz 突发音", c.toneBurst);

        // ---- 数字 ----
        Form.Group gD = f.group(rf ? "数字 DMR" : "数字（DMR / P25 / NXDN / M17…）");
        Spinner cc = gD.spin(rf ? "色码 CC" : "色码 / RAN / NAC / CAN", NUM16, Math.max(0, Math.min(15, c.colour)));
        Spinner ts = gD.spin("时隙", new String[]{"时隙 1", "时隙 2"}, c.slot == 2 ? 1 : 0);
        Spinner ctS = null;
        EditText ctT = null;
        if (ctList != null && !ctList.isEmpty()) {
            String[] items = new String[ctList.size() + 1];
            items[0] = "无";
            int sel = 0;
            for (int i = 0; i < ctList.size(); i++) {
                Cps.Contact k = ctList.get(i);
                items[i + 1] = (k.index + 1) + " · " + k.name + " " + k.id;
                if ((k.index + 1) == c.contact) sel = i + 1;
            }
            ctS = gD.spin("发射联系人", items, sel);
        } else {
            ctT = gD.num("联系人号", String.valueOf(c.contact), "0 = 无（先在上面读联系人表可见名字）");
        }
        EditText rl = gD.num("接收组号", String.valueOf(c.rxList), "0 = 无，0–255");
        EditText mid = null;
        CheckBox dmo = null, crc = null, nb = null;
        Spinner a1 = null, a2 = null;
        if (rf) {
            mid = gD.num("信道 DMR ID", c.dmrId == 0 ? "" : String.valueOf(c.dmrId), "空 = 用整机 ID");
            dmo = gD.check("直通模式 DMO（不经中继）", c.dmo);
            crc = gD.check("接受无效 CRC", c.acceptBadCrc);
            a1 = gD.spin("别名 TS1", ALIAS_NAMES, Math.max(0, Math.min(3, c.aliasTs1)));
            a2 = gD.spin("别名 TS2", ALIAS_NAMES, Math.max(0, Math.min(3, c.aliasTs2)));
            nb = gD.check("无提示音", c.noBeep);
        } else {
            gD.note("这族固件的 0x26 以后是它自己的布局（0x25 还兼作模式标记），DMR ID / 别名 / CRC / SFR 这几项没敢写。");
        }

        // ---- 扫描与省电 ----
        Form.Group gS = f.group("扫描与省电");
        CheckBox zs = gS.check("本区扫描跳过", c.zoneSkip);
        CheckBox as = gS.check("全信道扫描跳过", c.allSkip);
        CheckBox ne = null, roam = null;
        if (rf) {
            ne = gS.check("禁用省电", c.noEco);
            roam = gS.check("漫游站点", c.roam);
        }

        // ---- 定位 / APRS ----
        Form.Group gL = f.group("定位 / APRS");
        EditText ap = gL.num("APRS 上报号", String.valueOf(c.aprs), "0 = 不用");
        CheckBox useLoc = null;
        EditText lat = null, lon = null;
        if (rf) {
            useLoc = gL.check("用固定坐标", c.useLocation);
            lat = gL.text("纬度", String.format(Locale.US, "%.4f", c.lat), "22.1234");
            lon = gL.text("经度", String.format(Locale.US, "%.4f", c.lon), "113.5678");
        }

        // ---- 单频中继 ----
        Form.Group gSf = f.group("单频中继 SFR");
        final CheckBox[] sfrOn = new CheckBox[1];
        final Spinner[] sf = new Spinner[6];
        if (rf) {
            sfrOn[0] = gSf.check("启用 SFR", c.sfr);
            sf[0] = gSf.spin("角色", SFR_ROLE, (c.sfrA >> 0) & 7);
            sf[1] = gSf.spin("帧格式", SFR_FRAME, (c.sfrA >> 3) & 3);
            sf[2] = gSf.spin("上行时隙", new String[]{"TS1", "TS2"}, (c.sfrA >> 5) & 1);
            sf[3] = gSf.spin("保持时间", new String[]{"1 s", "2 s", "4 s", "不保持"}, (c.sfrA >> 6) & 3);
            sf[4] = gSf.spin("出向色码", SFR_CCSET, (c.sfrB >> 7) & 1);
            sf[5] = gSf.spin("出向色码值", NUM16, c.sfrB & 0x0F);
            Runnable sfrRows = () -> {
                boolean on = sfrOn[0].isChecked();
                for (Spinner sp : sf) Form.showRow(sp, on);
            };
            sfrOn[0].setOnCheckedChangeListener((v, on) -> sfrRows.run());
            sfrRows.run();
        }

        final CheckBox locBox = useLoc;
        final EditText[] ll = {lat, lon};
        Runnable refresh = () -> {
            boolean dig = OpenFw.digital(c.kind, mode.getSelectedItemPosition());
            gFm.show(!dig);
            gD.show(dig);
            gSf.show(rf && dig);
            if (locBox != null && ll[0] != null) {
                Form.showRow(ll[0], locBox.isChecked());
                Form.showRow(ll[1], locBox.isChecked());
            }
        };
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a, View v, int p, long id) { refresh.run(); }
            public void onNothingSelected(AdapterView<?> a) { }
        });
        if (locBox != null) locBox.setOnCheckedChangeListener((v, on) -> refresh.run());
        refresh.run();

        final Spinner ctSpin = ctS;
        final EditText ctText = ctT;
        final EditText midF = mid, latF = lat, lonF = lon;
        final CheckBox dmoF = dmo, crcF = crc, nbF = nb, neF = ne, roamF = roam, sfrF2 = sfrOn[0];
        final Spinner a1F = a1, a2F = a2, roleF = sf[0], frameF = sf[1], inbF = sf[2], hangF = sf[3],
                ccSetF = sf[4], ccOutF = sf[5];

        // 删除不放系统按钮栏（系统按钮只留「取消 / 保存到电台」两个），
        // 改成表单最上面一行红字：真要删的人会看到它，随手点的人不会误触。
        final AlertDialog[] dlgRef = new AlertDialog[1];
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        TextView delRow = text("删除这条（第 " + c.number + " 条）", Theme.red(), 13);
        delRow.setGravity(Gravity.END);
        delRow.setPadding(dp(6), dp(4), dp(6), dp(10));
        delRow.setOnClickListener(v -> {
            AlertDialog cur = dlgRef[0];
            if (cur != null) cur.dismiss();
            confirmDeleteChannel(c);
        });
        if (!c.added) {      // 还没写进电台的一条，谈不上「删除」
            shell.addView(delRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        shell.addView(f.view(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dlg = themed()
                .setTitle((rf ? "RadioFoundry" : "OpenDMR") + (c.added ? " 新建第 " : " 信道 ") + c.number)
                .setView(scroll(shell))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存（先存 App）", null)
                .create();
        dlgRef[0] = dlg;
        dlg.setOnShowListener(d -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            OpenFw.Ch w = c.copy();
            w.name = name.getText().toString();
            int rx = Codeplug.mhzToHz(ft[0].getText().toString()), tx = Codeplug.mhzToHz(ft[1].getText().toString());
            if (rx <= 0 || tx <= 0) { say("收发频率要填 MHz，例如 145.500"); return; }
            w.rxHz = rx;
            w.txHz = tx;
            w.mode = mode.getSelectedItemPosition();
            w.power = POW_VALUES[Math.max(0, Math.min(POW_NAMES.length - 1, power.getSelectedItemPosition()))];
            Integer totN = Form.parseInt(tot);
            if (totN == null || totN < 0) { say("发射限时要填数字（秒，0 = 不限）"); return; }
            w.tot = totN;
            w.rxOnly = rxOnly.isChecked();
            w.wide = bw.getSelectedItemPosition() == 1;
            w.rxTone = rtn.getText().toString();
            w.txTone = ttn.getText().toString();
            w.squelch = sq.getSelectedItemPosition();
            w.vox = vox.isChecked();
            w.toneBurst = tb.isChecked();
            w.colour = cc.getSelectedItemPosition();
            w.slot = ts.getSelectedItemPosition() + 1;
            if (ctSpin != null) {
                int pos = ctSpin.getSelectedItemPosition();
                w.contact = pos <= 0 ? 0 : ctList.get(pos - 1).index + 1;
            } else {
                Integer ctN = Form.parseInt(ctText);
                if (ctN == null || ctN < 0) { say("联系人号要填数字（0 = 无）"); return; }
                w.contact = ctN;
            }
            Integer rlN = Form.parseInt(rl), apN = Form.parseInt(ap);
            if (rlN == null || apN == null || rlN < 0 || apN < 0) { say("接收组号 / APRS 号要填数字（0 = 无）"); return; }
            w.rxList = rlN;
            w.aprs = apN;
            if (rf) {
                w.dmrId = 0;
                if (midF != null && !midF.getText().toString().trim().isEmpty()) {
                    Integer idN = Form.parseInt(midF);
                    if (idN == null || idN < 1 || idN > 16776415) { say("信道 DMR ID 要在 1–16776415，留空 = 用整机 ID"); return; }
                    w.dmrId = idN;
                }
                w.dmo = dmoF.isChecked();
                w.acceptBadCrc = crcF.isChecked();
                w.noBeep = nbF.isChecked();
                w.noEco = neF.isChecked();
                w.roam = roamF.isChecked();
                w.aliasTs1 = a1F.getSelectedItemPosition();
                w.aliasTs2 = a2F.getSelectedItemPosition();
                w.sfr = sfrF2.isChecked();
                w.sfrA = ((roleF.getSelectedItemPosition() & 7) | ((frameF.getSelectedItemPosition() & 3) << 3)
                        | ((inbF.getSelectedItemPosition() & 1) << 5) | ((hangF.getSelectedItemPosition() & 3) << 6)) & 0xFF;
                w.sfrB = ((ccSetF.getSelectedItemPosition() & 1) << 7) | (ccOutF.getSelectedItemPosition() & 0x0F);
                w.useLocation = locBox.isChecked();
                try {
                    w.lat = Double.parseDouble(latF.getText().toString().trim().isEmpty() ? "0" : latF.getText().toString().trim());
                    w.lon = Double.parseDouble(lonF.getText().toString().trim().isEmpty() ? "0" : lonF.getText().toString().trim());
                } catch (NumberFormatException e) { say("纬度 / 经度要填数字，例如 22.1234"); return; }
                if (Math.abs(w.lat) > 90 || Math.abs(w.lon) > 180) { say("纬度 −90~90、经度 −180~180"); return; }
            }
            String err = OpenFw.encode(w);
            if (err != null) { say(err); return; }
            w.dirty = true;                    // 待写标记：点了「② 写入电台」才会真动电台
            dlg.dismiss();
            // 保存 = 只改 App 手里这张表，标成「待写」；真写电台等 ② 那一下
            int at = ofList == null ? -1 : ofList.indexOf(c);
            if (at >= 0) {
                w.added = c.added;
                ofList.set(at, w);
            } else if (ofList != null) {
                w.added = true;
                w.dirty = true;
                ofList.add(w);
                java.util.Collections.sort(ofList, (x, y) -> x.number - y.number);
            }
            saveCacheSoon();
            say((at >= 0 ? "先存在 App 里：" : "新信道先存在 App 里：") + "第 " + w.number + " 条「" + w.name + "」"
                    + ft[0].getText() + " / " + ft[1].getText()
                    + "（还没写电台）。改够了点「② 写入电台」一次刷进去。");
            renderChannels();
            });
        });
        dlg.show();
        sizeDialog(dlg);
    }

    /** 删一条之前先问：这族固件「有没有这条」看位图 + 记录全 FF 两处，两处都得动才算真删。 */
    /** 列表里的 ✕：只把这条记成待删，电台一个字节都不动，点 ② 写入电台 才真删。 */
    void confirmDeleteChannel(OpenFw.Ch c) {
        int dm = chDelList.size();
        themed()
                .setTitle("把第 " + c.number + " 条标记删掉？")
                .setMessage("「" + nmText(c.name) + "」  " + c.freqText() + "\n\n"
                        + "点「标记删掉」只在这里记一笔：这条从列表里拿掉，电台一个字节都不碰。"
                        + (dm > 0 ? "（现在已经有 " + dm + " 条待删）" : "") + "\n\n"
                        + "等你把要改的、要删的都弄好，点 ② 写入电台，才一次刷进去 —— "
                        + "删法是这台固件自己的：bank 位图那一位清 0 + 这条 56 字节整条写 0xFF，写完逐条回读核对。\n\n"
                        + "后悔了就点 ① 读取信道表 重新读一遍：待删的那几条就都回来了（电台里还一直是原样）。")
                .setNegativeButton("算了", null)
                .setPositiveButton("标记删掉", (d, w) -> stageDeleteChannel(c))
                .setNeutralButton("看它在不在区里", (d, w) -> say("信道和区的关系：删掉一条信道，区里引用它的那一位会变成空位；"
                        + "要清成员请到「区域」页进那个区的成员页删。"))
                .show();
    }

    /** 真把一条从 App 的表里摘掉、记进待删；插线不插线都无所谓，等写入时一起做。 */
    void stageDeleteChannel(OpenFw.Ch c) {
        if (ofList != null) ofList.remove(c);
        chDelList.add(c);
        say("记下待删：第 " + c.number + " 条「" + nmText(c.name) + "」，点 ② 写入电台 才真删。");
        toastLong("已记下待删：第 " + c.number + " 条（点 ② 写入电台 才真删）");
        renderChannels();
        saveCacheSoon();
        if (pageOverlay != null) openChListPage();
    }

    void renderWaveX() {
        runOnUiThread(() -> {
            if (chBox == null) return;
            chBox.removeAllViews();
            if (wxList == null || wxList.isEmpty()) {
                chBox.addView(text("这个码表里没有分区，也就没有信道。", Theme.warn(), 12));
                return;
            }
            chBox.addView(text("WaveX · 共 " + wxList.size() + " 条 · 点一行改", Theme.sub2(), 11));
            java.util.List<String[]> rows = new java.util.ArrayList<>();
            java.util.List<Runnable> taps = new java.util.ArrayList<>();
            for (final WaveX.Rec c : wxList) {
                String tone = c.rxTone.isEmpty() && c.txTone.isEmpty() ? "无"
                        : c.rxTone + "/" + (c.txTone.isEmpty() ? "无" : c.txTone);
                String mn = c.modeName();
                boolean digital = mn.equals("DMR") || mn.equals("P25") || mn.equals("NXDN");
                rows.add(new String[]{String.valueOf(c.index + 1), nmText(c.name), mhz(c.rx), mhz(c.tx),
                        tone, mn, (digital ? "CC" + c.cc + "/TS" + c.ts + " " : "") + (c.wide ? "25k" : "12.5k")});
                taps.add(() -> editWaveX(c));
            }
            chTable(rows, taps);
        });
    }

    void editWaveX(WaveX.Rec c) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), 0);
        box.addView(text("名称（≤14 字符）", Theme.sub2(), 11));
        EditText name = field("CH-1", c.name);
        box.addView(name);
        box.addView(text("接收 MHz（16–1300）", Theme.sub2(), 11));
        EditText rx = field("145.500", String.format(Locale.US, "%.5f", c.rx / 1e6));
        box.addView(rx);
        box.addView(text("发射 MHz（留空 = 只收）", Theme.sub2(), 11));
        EditText tx = field("", c.tx == 0 ? "" : String.format(Locale.US, "%.5f", c.tx / 1e6));
        box.addView(tx);
        box.addView(text("模式", Theme.sub2(), 11));
        Spinner mode = spinner(WaveX.MODE_NAMES, c.mode);
        box.addView(mode);
        box.addView(text("色码（0–15）", Theme.sub2(), 11));
        EditText cc = field("0", String.valueOf(c.cc));
        box.addView(cc);
        box.addView(text("时隙", Theme.sub2(), 11));
        Spinner ts = spinner(new String[]{"时隙 1", "时隙 2"}, c.ts == 2 ? 1 : 0);
        box.addView(ts);
        box.addView(text("带宽", Theme.sub2(), 11));
        Spinner bw = spinner(new String[]{"12.5 kHz", "25 kHz"}, c.wide ? 1 : 0);
        box.addView(bw);
        box.addView(text("接收亚音（103.5 / D023N / 留空）", Theme.sub2(), 11));
        EditText rtn = field("留空", c.rxTone);
        box.addView(rtn);
        box.addView(text("发射亚音（103.5 / D023N / 留空）", Theme.sub2(), 11));
        EditText ttn = field("留空", c.txTone);
        box.addView(ttn);

        AlertDialog dlg = themed()
                .setTitle("WaveX 信道 " + (c.index + 1))
                .setView(scroll(box))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存到电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String err = WaveX.apply(wxImg, c, name.getText().toString(), rx.getText().toString(), tx.getText().toString(),
                    mode.getSelectedItemPosition(), cc.getText().toString(), ts.getSelectedItemPosition() + 1,
                    bw.getSelectedItemPosition() == 1, rtn.getText().toString(), ttn.getText().toString());
            if (err != null) { say(err); return; }
            dlg.dismiss();
            bgLine("写信道", () -> {
                Port p = port != null ? port : cable();
                if (p == null) { noCable(); return; }
                try {
                    say("只写变了的那几个扇区；分区表最后写。");
                    WaveX.writeImage(p, wxImg, wxBefore(), (done, tot) -> say("  扇区 " + done + "/" + tot));
                    say("写入完成，回读核对……");
                    int sec = (WaveX.RECS + WaveX.REC * c.index) / WaveX.SEC;
                    byte[] back = WaveX.readImage(p, null);
                    if (back == null || back.length != WaveX.SIZE) throw new FlashError("回读失败");
                    for (int i = 0; i < WaveX.REC; i++) {
                        int at = WaveX.RECS + WaveX.REC * c.index + i;
                        if (back[at] != wxImg[at]) {
                            throw new FlashError("第 " + sec + " 个扇区回读不一致（偏移 " + i + "）");
                        }
                    }
                    say("核对通过：第 " + (c.index + 1) + " 条「" + name.getText() + "」已写入");
                    doReadChannels();
                } catch (FlashError e) {
                    say("写入失败：" + e.getMessage());
                } catch (Throwable t) {
                    say("写入出错：" + t);
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    /** 上一次读到的映像快照：用来只写变了的扇区。第一次写就全写。 */
    byte[] wxBaseline;

    byte[] wxBefore() { return wxBaseline; }
    // ---------------------------------------------------------------- 卫星

    java.util.List<Satellite.Record> tleRecs;
    final java.util.List<Satellite.Profile> tleProfiles = new java.util.ArrayList<>();

    // ---------------- 卫星：直接展开的可视列表（不设二级菜单）

    /** 选中的卫星名（就是 SAT_FREQ 里的那一列键）。默认 ISS / SO-50 / AO-91，和网站一致。 */
    final java.util.LinkedHashSet<String> satPick = new java.util.LinkedHashSet<>();
    /**
     * 名字对得上才算。要同时照顾三种写法：
     * CelesTrak "OSCAR 7 (AO-7)" / "ISS (ZARYA)"、AMSAT "AO-07"、站点里直接写 "AO-7"。
     * 判定的是「独立的一个 token」：AO-7 不能吃掉 AO-73 的星历。
     */
    static boolean satNameHit(String name, String key) {
        if (name == null || key == null || key.isEmpty()) return false;
        String nm = name.toUpperCase().trim();
        String k = key.toUpperCase();
        if (satTokenHit(nm, k)) return true;
        // AO-7 也认 AO-07 这种写法
        if (k.matches(".*-\\d$")) {
            String alt = k.replaceAll("-(\\d)$", "-0$1");
            if (satTokenHit(nm, alt)) return true;
        }
        return false;
    }

    static boolean satTokenHit(String nm, String k) {
        int idx = 0;
        while ((idx = nm.indexOf(k, idx)) >= 0) {
            boolean leftOk = idx == 0 || !Character.isLetterOrDigit(nm.charAt(idx - 1));
            int end = idx + k.length();
            boolean rightOk = end >= nm.length() || !Character.isLetterOrDigit(nm.charAt(end));
            if (leftOk && rightOk) return true;
            idx = end;
        }
        return false;
    }

    /** 名字 → 已经拉到手的 TLE（在线拉取 / 选文件都填到这里）。 */
    final java.util.Map<String, Satellite.Record> satTle = new java.util.HashMap<>();
    LinearLayout satListBox;
    LinearLayout satExtraBox;      // 二级：本次拉到的全部卫星（默认收起）
    TextView satExtraHead;
    boolean satFoldOpen;           // 二级列表展开没
    final java.util.List<Satellite.Record> satAll = new java.util.ArrayList<>();
    final java.util.LinkedHashSet<String> satPick2 = new java.util.LinkedHashSet<>();  // 二级里勾的
    LinearLayout logToolRow;       // 日志那排工具按钮（收起时一起藏）
    TextView satWriteBtn;
    TextView satEntry;             // 一级那颗「卫星星历 ›」入口
    String satTleNote = "";

    void satelliteCards() {
        final int fk = famKind();
        // RadioFoundry 的卫星块也在开放固件的 custom data（码表基址 + 0x20000），一样能写
        boolean can = fk == 1 || fk == 2 || fk == 3;
        if (satPick.isEmpty()) {
            satPick.add("ISS");
            satPick.add("SO-50");
            satPick.add("AO-91");
        }
        LinearLayout c = cardH("卫星",
                "写的是电台里那张星历表 + 每颗的一对频率，频率取内置常用值，不用一颗一颗填。\n"
                + "具体勾哪几颗在下面「卫星星历 ›」那一页里（常用 17 颗 + 本次拉到的全量）。\n"
                + "要求固件带 A5 5A 调试链路、卫星协议 ≥5（超过 4 颗要 ≥6）。");
        c.addView(text(can ? "这一族有卫星通道，可以在线写。"
                        : "这一族没有卫星通道：写了也发不出去，只能刷自带星历的镜像。",
                can ? Theme.ok() : Theme.warn(), 12));

        c.addView(bigButton(satTleNote.isEmpty() ? "在线拉取星历（CelesTrak 业余卫星）" : satTleNote,
                C_BLUE, v -> satFetchTle()));

        satWriteBtn = bigButton(can ? "写入选中的 " + satCount() + " 颗" : "这一族没有卫星通道，写不了",
                can ? C_RED : C_GREY,
                v -> {
                    if (!can) {
                        say("这一族（" + famOf() + "）没有卫星通道：写了发不出去，只能刷自带星历的镜像。");
                        toastLong("这一族没有卫星通道");
                        return;
                    }
                    satWritePicked();
                });
        c.addView(satWriteBtn);

        // 星历本身（常用 17 行 + 拉到的全量）收进二级页，功能按钮留在这一级
        satEntry = button(satEntryText(), v -> satAlmanac());
        c.addView(satEntry);

        // 只在下面三行，不再收进菜单
        c.addView(satLink("查固件卫星协议（只读）", v -> satProbeProtocol()));
        c.addView(satLink("读电台现有卫星列表（只读）", v -> satReadList()));
        if (fk == 2) c.addView(satLink("恢复固件自带的卫星表", v -> satResetWavex()));
        c.addView(satLink("从 .tle 文件写入（逐颗问频率）", v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            startActivityForResult(Intent.createChooser(i, "选 TLE 文件"), 1002);
        }));
        body.addView(c);

        if (fk == 0 || fk < 0) {
            LinearLayout w = cardH(fk < 0 ? "卫星写入 · 先识别" : "卫星写入 · 这一族没有通道",
                    fk < 0 ? "还没认出固件族，不知道卫星块在哪，所以不写。\n"
                            + "上面「当前固件」认出以后，这一页会自己换成对应那一族的样子。"
                            : "这一族（" + famOf() + "）没有 A5 5A 调试链路 / 0x26 卫星命令，"
                            + "在线写卫星发不出去。\n"
                            + "要卫星就刷一份自带卫星库的镜像（OpenDMR 的镜像里就带），刷完回这一页还能改频率重写。", true);
            body.addView(w);
        }
    }

    TextView satLink(String label, android.view.View.OnClickListener act) {
        TextView t = new TextView(this);
        t.setText(label + "  \u203A");
        t.setTextSize(13);
        t.setTextColor(Theme.acc());
        t.setPadding(dp(6), dp(9), 0, dp(9));
        t.setOnClickListener(act);
        return t;
    }

    /** 重画列表：一行一颗，左边名字 + 频率，右边 TLE 状态 + 勾。 */
    void refillSatList() {
        if (satListBox == null) return;
        satListBox.removeAllViews();
        for (final String[] f : SAT_FREQ) {
            boolean picked = satPick.contains(f[0]);
            Satellite.Record r = satTle.get(f[0]);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(8), dp(6), dp(8));
            row.setBackground(round(picked ? Theme.rowOn() : Theme.inner(), 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(4);
            row.setLayoutParams(rlp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView nm = text(f[0] + (r == null ? "" : "　NORAD " + r.catalogId), Theme.txt(), 14);
            nm.setTypeface(picked ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            col.addView(nm);
            String fr = "收 " + f[1] + " / 发 " + f[2] + (f[3].isEmpty() ? "" : " · 亚音 " + f[3]);
            col.addView(text(fr + (r == null ? "　· 无星历" : "　· 星历 " + tleAge(r.line1)),
                    r == null ? Theme.sub3() : Theme.sub2(), 11));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tick = new TextView(this);
            tick.setText(picked ? "\u2713" : "\u25CB");
            tick.setTextSize(17);
            tick.setGravity(Gravity.CENTER);
            tick.setTextColor(picked ? Theme.acc() : Theme.sub3());
            tick.setPadding(dp(10), 0, dp(4), 0);
            row.addView(tick, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> {
                if (!satPick.remove(f[0])) satPick.add(f[0]);
                refillSatList();
                satCountsRefresh();
            });
            satListBox.addView(row);
        }
    }

    int satCount() {
        return satPick.size() + satPick2.size();
    }

    String satEntryText() {
        int n;
        synchronized (satAll) { n = satAll.size(); }
        return "卫星星历 · 常用 " + SAT_FREQ.length + " 颗 · 已勾 " + satCount()
                + (n == 0 ? " · 还没拉星历" : " · 拉到 " + n + " 颗") + "  \u203A";
    }

    /** 没有可用串口时不要再闷着不动：说一句、弹一下，用户才知道是线的问题。 */
    void noCable() {
        say("还没插写频线（或者系统没认出来）：插上再点一次。");
        runOnUiThread(() -> toastLong("还没插写频线，插上再来"));
    }

    void satCountsRefresh() {
        if (satEntry != null) satEntry.setText(satEntryText());
        if (satWriteBtn != null) satWriteBtn.setText("写入选中的 " + satCount() + " 颗");
    }

    /** 二级页：卫星星历（常用表 + 本次拉到的全量），「‹ 卫星 · 回上一层」回来。 */
    void satAlmanac() {
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        TextView back = text("\u2039 卫星 · 回上一层", Theme.acc(), 14);
        back.setPadding(dp(6), dp(2), 0, dp(8));
        back.setOnClickListener(v -> showTab(tab == 3 ? 3 : 2));
        body.addView(back);

        LinearLayout c1 = cardH("常用 " + SAT_FREQ.length + " 颗",
                "一行一颗，点一行就勾 / 取消：右边 ✓ 选中、○ 没选。\n"
                + "标「无星历」的要先回上一层拉一次星历才有 TLE 可写；频率用内置常用值。");
        satListBox = new LinearLayout(this);
        satListBox.setOrientation(LinearLayout.VERTICAL);
        c1.addView(satListBox);
        body.addView(c1);
        refillSatList();

        LinearLayout c2 = cardH("这次拉到的星历",
                "拉回来多少颗就列多少，全是这一批的原始条目。上表里已有的会标「上表已列」，直接勾上表那行即可。");
        satExtraHead = new TextView(this);
        satExtraHead.setTextSize(13);
        satExtraHead.setTextColor(Theme.sub2());
        satExtraHead.setPadding(dp(6), dp(2), dp(6), dp(6));
        c2.addView(satExtraHead);
        satExtraBox = new LinearLayout(this);
        satExtraBox.setOrientation(LinearLayout.VERTICAL);
        c2.addView(satExtraBox);
        body.addView(c2);
        satFoldOpen = true;                 // 已经是二级页，这层直接摊开
        satExtraBox.setVisibility(View.VISIBLE);
        satExtraHead.setOnClickListener(v -> {
            satFoldOpen = !satFoldOpen;
            satExtraBox.setVisibility(satFoldOpen ? View.VISIBLE : View.GONE);
            refillSatExtra();
        });
        refillSatExtra();

        satWriteBtn = bigButton("写入选中的 " + satCount() + " 颗", C_RED, v -> satWritePicked());
        body.addView(satWriteBtn);
    }

    /** 二级列表：本次拉到的每一颗都列出来，配得上的那几行标「已在上表」。 */
    void refillSatExtra() {
        if (satExtraBox == null || satExtraHead == null) {
            satCountsRefresh();
            return;
        }
        java.util.List<Satellite.Record> all;
        synchronized (satAll) { all = new java.util.ArrayList<>(satAll); }
        if (all.isEmpty()) {
            satExtraHead.setText("拉到的卫星 · 还没有（先点上面那颗拉星历）");
            satExtraHead.setTextColor(Theme.sub3());
            satExtraBox.removeAllViews();
            return;
        }
        satExtraHead.setText("拉到的卫星 · " + all.size() + " 颗"
                + (satPick2.isEmpty() ? "" : " · 另勾了 " + satPick2.size()) + "  " + (satFoldOpen ? "\u25BE" : "\u25B8"));
        satExtraHead.setTextColor(Theme.sub2());
        satExtraBox.removeAllViews();
        if (!satFoldOpen) return;
        for (final Satellite.Record r : all) {
            String nm = r.name == null ? "?" : r.name;
            boolean inTable = false;
            for (String[] f : SAT_FREQ) if (satNameHit(nm, f[0])) { inTable = true; break; }
            final boolean inTbl = inTable;
            boolean picked = satPick2.contains(nm);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(2);
            row.setLayoutParams(rlp);
            row.setBackground(round(picked ? Theme.rowOn() : 0x00000000, 8));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text(nm, Theme.txt(), 13));
            String sub = "NORAD " + r.catalogId + "　· " + tleAge(r.line1)
                    + (inTable ? "　· 上表已列" : "");
            col.addView(text(sub, Theme.sub3(), 11));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tick = new TextView(this);
            tick.setText(picked ? "\u2713" : "\u25CB");
            tick.setTextSize(15);
            tick.setGravity(Gravity.CENTER);
            tick.setTextColor(picked ? Theme.acc() : Theme.sub3());
            row.addView(tick, new LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> {
                if (inTbl) { toastLong("这颗在上表里，直接勾上表那行就行"); return; }
                if (!satPick2.remove(nm)) {
                    if (satCount() >= 10) { toastLong("一次最多 10 颗，先取消几颗"); return; }
                    satPick2.add(nm);
                }
                refillSatExtra();
                satCountsRefresh();
            });
            satExtraBox.addView(row);
        }
    }

    /** TLE 的历元到今天是几天：line1 第 19–20 位是年份、21–32 位是当年第几天。 */
    static String tleAge(String line1) {
        try {
            if (line1 == null || line1.length() < 32) return "刚拉到";
            int yy = Integer.parseInt(line1.substring(18, 20).trim());
            double doy = Double.parseDouble(line1.substring(20, 32).trim());
            int year = yy < 57 ? 2000 + yy : 1900 + yy;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.clear();
            c.set(year, java.util.Calendar.JANUARY, 1, 0, 0, 0);
            long t = c.getTimeInMillis() + (long) ((doy - 1) * 86400000L);
            long days = Math.max(0, (System.currentTimeMillis() - t) / 86400000L);
            return days <= 1 ? "1 天内" : days + " 天前";
        } catch (Throwable e) {
            return "刚拉到";
        }
    }

    /** 在线拉 TLE：三个源轮流试，拉到就按名字配到列表上，配不上的放着。 */
    boolean satFetching;

    void satFetchTle() {
        if (satFetching) { toastLong("正在拉，稍等"); return; }
        satFetching = true;
        bg(() -> {
            String txt = null;
            String[] urls = {
                    "https://celestrak.org/NORAD/elements/gp.php?GROUP=amateur&FORMAT=TLE",
                    "https://www.amsat.org/tle/current/nasabare.txt",
                    "https://celestrak.com/NORAD/elements/amateur.txt",
            };
            say("拉星历：依次试 " + urls.length + " 个源（最多 40 秒）");
            for (int i = 0; i < urls.length && txt == null; i++) {
                try {
                    String got = Remote.fetchText(urls[i], 8000, 15000);
                    if (got != null && got.trim().length() > 40) txt = got;
                    else say("  第 " + (i + 1) + " 个源空着");
                } catch (Exception e) {
                    say("  第 " + (i + 1) + " 个源没通：" + e.getMessage());
                }
            }
            if (txt == null) {
                satFetching = false;
                say("三个源都没拉到。可以换网再试，或把 celestrak 的 .txt 存下来用「从 .tle 文件写入」。");
                ui(() -> toastLong("星历没拉到，看日志"));
                return;
            }
            java.util.List<Satellite.Record> all = Satellite.parseTle(txt);
            satFetching = false;
            synchronized (satAll) {
                satAll.clear();
                satAll.addAll(all);
            }
            int hit = 0;
            synchronized (satTle) {
                satTle.clear();
                for (String[] f : SAT_FREQ) {
                    for (Satellite.Record r : all) {
                        if (satNameHit(r.name, f[0])) {
                            satTle.put(f[0], r);
                            hit++;
                            break;
                        }
                    }
                }
            }
            final int n = hit;
            say("星历到手：" + all.size() + " 颗里配上 " + n + " 颗，列表里点亮的就是能写的");
            ui(() -> {
                satTleNote = "星历已更新 · " + n + " 颗可写（再点重拉）";
                refillSatList();
                refillSatExtra();
                satCountsRefresh();
                toastLong(n == 0 ? "星历到手，但这 17 颗一个都没配上" : "星历到手，点亮 " + n + " 颗");
            });
        });
    }

    void satWritePicked() {
        java.util.List<Satellite.Record> recs = new java.util.ArrayList<>();
        java.util.List<Satellite.Profile> profs = new java.util.ArrayList<>();
        int skip = 0;
        synchronized (satTle) {
            for (String[] f : SAT_FREQ) {
                if (!satPick.contains(f[0])) continue;
                Satellite.Record r = satTle.get(f[0]);
                if (r == null) { skip++; continue; }
                if (recs.size() >= 10) break;          // 电台一次最多 10 颗
                Satellite.Profile p = new Satellite.Profile();
                p.catalogId = r.catalogId;
                p.rxHz = Codeplug.mhzToHz(f[1]);
                p.txHz = Codeplug.mhzToHz(f[2]);
                p.toneTenths = f[3].isEmpty() ? 0 : Integer.parseInt(f[3]);
                recs.add(r);
                profs.add(p);
            }
        }
        synchronized (satAll) {
            for (Satellite.Record r : satAll) {
                String nm = r.name == null ? "" : r.name;
                if (!satPick2.contains(nm)) continue;
                if (recs.size() >= 10) { skip++; continue; }
                Satellite.Profile p = new Satellite.Profile();
                p.catalogId = r.catalogId;
                String[] df = satDefault(nm);
                p.rxHz = Codeplug.mhzToHz(df[0]);
                p.txHz = Codeplug.mhzToHz(df[1]);
                p.toneTenths = df[2].isEmpty() ? 0 : Integer.parseInt(df[2]);
                recs.add(r);
                profs.add(p);
            }
        }
        if (recs.isEmpty()) {
            say("选中的这些还没有星历：先点「在线拉取星历」，或者用 .tle 文件写入。");
            toastLong("先拉一次星历");
            return;
        }
        if (skip > 0) say("有 " + skip + " 颗没星历，跳过：" + "去看列表里标「无星历」的那几行");
        if (famKind() == 2) say("WaveX 不备份旧卫星表：写坏了用「恢复固件自带的卫星表」找回。");
        say("开始写 " + recs.size() + " 颗（频率取常用值）：" + satListBrief(recs));
        satWriteAll(recs, profs);
    }

    String satListBrief(java.util.List<Satellite.Record> recs) {
        StringBuilder sb = new StringBuilder();
        for (Satellite.Record r : recs) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(r.name);
        }
        return sb.toString();
    }

    void satProbeProtocol() {
        bgLine("读写卫星", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            WaveX.Info wx = WaveX.probeQuick(p);
            if (wx != null) {
                say("WaveX " + wx.version + "：卫星扇区（WXTL，176 字节一条，最多 10 颗），电台现在用 " + wx.sats + " 颗。写用 'U'，恢复自带表用 'V'。");
                return;
            }
            if (OpenDmr.probe(p) != null) {
                try {
                    final String pr = OpenDmr.protocol(p, OpenDmr.customBase(ofBase));
                    say(pr);
                    runOnUiThread(() -> textSheet("固件卫星协议", pr));
                } catch (FlashError e) {
                    fail("查卫星块失败", e.getMessage());
                }
                return;
            }
            try {
                say("卫星协议：" + Satellite.info(p, null));
            } catch (FlashError e) {
                say("这条链路不通：" + e.getMessage());
                say("如果前面「识别」也报调试链路没应答，说明这台固件根本没有 A5 5A，卫星只能靠刷镜像。");
            }
        });
    }

    void satReadList() {
        bgLine("读写卫星", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            WaveX.Info wx2 = WaveX.probeQuick(p);
            if (wx2 != null) {
                say("WaveX 的卫星表没有读回命令，只能看计数：电台现在用 " + wx2.sats + " 颗。");
                return;
            }
            if (OpenDmr.probe(p) != null) {
                try {
                    final String got = OpenDmr.satellites(p, OpenDmr.customBase(ofBase));
                    say(got);
                    runOnUiThread(() -> textSheet("电台里的卫星", got));
                } catch (FlashError e) {
                    fail("读卫星块失败", e.getMessage());
                }
                return;
            }
            try {
                java.util.List<Integer> ids = Satellite.inventory(p);
                if (ids.isEmpty()) say("电台里现在没有卫星。");
                else {
                    StringBuilder sb = new StringBuilder("电台里有 " + ids.size() + " 颗：\n");
                    for (int id : ids) sb.append("  NORAD ").append(id).append('\n');
                    final String got = sb.toString().trim();
                    say(got);
                    runOnUiThread(() -> textSheet("电台里的卫星", got));
                }
            } catch (FlashError e) {
                say("读不了卫星表：" + e.getMessage());
            }
        });
    }

    void satResetWavex() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                WaveX.resetSats(p);
                WaveX.Info after = WaveX.hello(p);
                say("已恢复自带表，电台现在用 " + after.sats + " 颗。");
            } catch (FlashError e) {
                say("恢复失败：" + e.getMessage());
            }
        });
    }

    static String host(String u) {
        try {
            String h = u.substring(u.indexOf("//") + 2);
            int k = h.indexOf('/');
            return k > 0 ? h.substring(0, k) : h;
        } catch (Exception e) { return u; }
    }

    void loadTle(Uri u) {
        // RadioFoundry / DM32Mayhem 的卫星块也是 OpenDMR 那套自定义数据块链（基址 +0x20000），一样能写
        if (famKind() != 1 && famKind() != 2 && famKind() != 3) {
            say("这一族（" + famOf() + "）没有卫星写入通道，TLE 不解析。");
            return;
        }
        bgLine("读写卫星", () -> {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(u);
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                in.close();
                String txt = new String(o.toByteArray(), "UTF-8");
                tleRecs = Satellite.parseTle(txt);
                if (tleRecs.isEmpty()) { say("这个文件里没解析出 TLE（要标准三行：名称 / 1 行 / 2 行）"); return; }
                say("解析出 " + tleRecs.size() + " 颗，开始填频率");
                tleProfiles.clear();
                runOnUiThread(() -> askProfile(0));
            } catch (Exception e) {
                say("读 TLE 失败：" + e.getMessage());
            }
        });
    }

    /** 写星历：按族分派到 WaveX / OpenDMR / 通用 0x26。界面那条「写入选中的 N 颗」和逐颗问答最后都走这里。 */
    void satWriteAll(final java.util.List<Satellite.Record> recs, final java.util.List<Satellite.Profile> profs) {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                WaveX.Info wx = WaveX.probeQuick(p);
                if (wx != null) {
                    java.util.List<WaveX.Sat> list = new java.util.ArrayList<>();
                    for (int i = 0; i < recs.size(); i++) {
                        WaveX.Sat s2 = new WaveX.Sat();
                        String nm = recs.get(i).name;
                        s2.name = nm.length() > 15 ? nm.substring(0, 15) : nm;
                        s2.l1 = recs.get(i).line1;
                        s2.l2 = recs.get(i).line2;
                        s2.down = profs.get(i).rxHz;
                        s2.up = profs.get(i).txHz;
                        s2.tone = profs.get(i).toneTenths;
                        list.add(s2);
                    }
                    WaveX.writeSats(p, list, (done, tot) -> say("  第 " + done + "/" + tot + " 片"));
                    WaveX.Info after = WaveX.hello(p);
                    say("写完了，电台现在用 " + after.sats + " 颗卫星。");
                    return;
                }
                if (OpenDmr.probe(p) != null) {
                    java.util.List<OpenDmr.SatIn> ins = new java.util.ArrayList<>();
                    for (int i = 0; i < recs.size(); i++) {
                        OpenDmr.SatIn si = new OpenDmr.SatIn();
                        si.name = recs.get(i).name;
                        si.line1 = recs.get(i).line1;
                        si.line2 = recs.get(i).line2;
                        si.rxHz = profs.get(i).rxHz;
                        si.txHz = profs.get(i).txHz;
                        si.toneTenths = profs.get(i).toneTenths;
                        ins.add(si);
                    }
                    String res = OpenDmr.writeSatellites(p, OpenDmr.customBase(ofBase), ins, (old, at) ->
                            say("写前存了一份旧卫星块：" + save("OpenDMR卫星块旧内容_" + stamp() + ".bin", old)));
                    say(res);
                    try {
                        final String again = OpenDmr.satellites(p, OpenDmr.customBase(ofBase));
                        runOnUiThread(() -> textSheet("写完后电台里的卫星", again));
                    } catch (FlashError ignored) {
                    }
                    return;
                }
                Satellite.push(p, recs, profs, this::say);
                say("卫星写入完成，回读一致。");
            } catch (FlashError e) {
                fail("卫星没写进去", e.getMessage());
            } catch (Throwable t) {
                fail("卫星写入出错", String.valueOf(t));
            }
        });
    }

    static final String[][] SAT_FREQ = {
            {"ISS", "145.800", "145.990", ""},
            {"SO-50", "436.795", "145.850", "670"},
            {"AO-91", "145.960", "435.250", "670"},
            {"AO-92", "145.880", "435.350", "670"},
            {"PO-101", "145.900", "437.500", ""},
            {"AO-7", "145.950", "432.150", ""},
            {"FO-29", "435.800", "145.900", ""},
            {"RS-44", "145.965", "435.610", ""},
            {"AO-27", "436.795", "145.850", ""},
            {"AO-73", "145.975", "435.150", ""},
            {"EO-88", "145.965", "435.655", ""},
            {"CAS-4A", "145.855", "435.220", ""},
            {"CAS-4B", "145.925", "435.280", ""},
            {"XW-2A", "145.665", "435.030", ""},
            {"XW-2B", "145.725", "435.090", ""},
            {"XW-2C", "145.795", "435.150", ""},
            {"XW-2D", "145.835", "435.190", ""},
    };

    static String[] satDefault(String name) {
        String up = name == null ? "" : name.toUpperCase();
        for (String[] f : SAT_FREQ) if (up.contains(f[0])) return new String[]{f[1], f[2], f[3]};
        return new String[]{"145.800", "145.800", ""};
    }

    void askProfile(int idx) {
        Satellite.Record r = tleRecs.get(idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), 0);
        String[] df = satDefault(r.name);
        box.addView(text("NORAD " + r.catalogId + "　" + r.name, Theme.txt(), 13));
        box.addView(text("接收频率 MHz（下行，已经按这颗的常用频率填好，不对就改）", Theme.sub2(), 11));
        EditText rx = field("145.800", df[0]);
        box.addView(rx);
        box.addView(text("发射频率 MHz（上行；只收就填和接收一样）", Theme.sub2(), 11));
        EditText tx = field("145.990", df[1]);
        box.addView(tx);
        box.addView(text("发射亚音 ×10Hz（145.5 亚音 67.0 就填 670，留空不写）", Theme.sub2(), 11));
        EditText tone = field("留空", df[2]);
        box.addView(tone);

        boolean last = idx == tleRecs.size() - 1;
        AlertDialog dlg = themed()
                .setTitle("第 " + (idx + 1) + " / " + tleRecs.size() + " 颗")
                .setView(scroll(box))
                .setNegativeButton("放弃整包", null)
                .setPositiveButton(last ? "写入电台" : "下一颗", null)
                .create();
        dlg.setCancelable(false);
        dlg.setCanceledOnTouchOutside(false);
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int arx = Codeplug.mhzToHz(rx.getText().toString());
            int atx = Codeplug.mhzToHz(tx.getText().toString());
            if (arx < 0 || atx < 0) { say("频率要写 MHz，例如 145.800"); return; }
            Satellite.Profile pr = new Satellite.Profile();
            pr.catalogId = r.catalogId;
            pr.rxHz = arx;
            pr.txHz = atx;
            String ts = tone.getText().toString().trim();
            try {
                pr.toneTenths = ts.isEmpty() ? 0 : Integer.parseInt(ts);
            } catch (Exception e) {
                say("亚音只填数字（67.0 亚音就写 670），或者留空");
                return;
            }
            tleProfiles.add(pr);
            dlg.dismiss();
            if (!last) { askProfile(idx + 1); return; }
            satWriteAll(tleRecs, tleProfiles);
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    // ---------------------------------------------------------------- 自检

    void tabSelfTest() {
        LinearLayout c = cardH("离线自检（不需要电台）",
                "用一段模拟的 loader 把九个步骤完整跑一遍：CRC、头块、301 块整片写入、坏块重传、电台不回应、型号不符。它证明的是这套写入器本身没写错，不证明你的线没问题。");
        TextView out = text("", Theme.sub2(), 12);
        out.setPadding(0, dp(10), 0, 0);
        c.addView(out);
        c.addView(button("开始自检", v -> bgLine("读写电台", () -> {
            StringBuilder sb = new StringBuilder();
            boolean ok = SelfTest.run((line, good) -> {
                sb.append(good ? "✓ " : "✗ ").append(line).append('\n');
                final String s = sb.toString();
                out.post(() -> out.setText(s));
            }, new StringBuilder());
            final String s = sb.append(ok ? "\n全部通过：写入器逻辑没问题。" : "\n有失败，别刷机。").toString();
            out.post(() -> out.setText(s));
            say(ok ? "自检通过" : "自检失败");
        })));
        body.addView(c);

        LinearLayout c2 = cardH("日志", "每一行都带毫秒时间戳，并且已经写进文件。发给我的时候点「保存日志」，会连 USB 环境一起打包。");
        c2.addView(button("保存日志到「下载/DM32」", v -> bg(() -> {
            String env = envDump();
            String body2 = env + "\n" + logBuf;
            say(save("DM32日志_" + stamp() + ".txt", body2.getBytes()));
        })));
        c2.addView(button("复制全部日志到剪贴板", v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("DM32 日志", envDump() + "\n" + logBuf));
            say("日志已复制，去微信/飞书粘贴就行");
        }));
        c2.addView(button("清空屏幕上的日志", v -> { logBuf.setLength(0); logView.setText(""); logBuf.append(ts()).append("  （已清空）\n"); }));
        c2.addView(button("打印 USB 环境", v -> bg(() -> say(envDump()))));
        body.addView(c2);
    }

    /** 出问题时要看的现场：系统版本、USB 设备、驱动、串口参数、按键线状态。 */
    String envDump() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== 环境 ===\n").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append("  Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("App 版本：").append(appVersion()).append('\n');

        List<UsbSerialDriver> ds = null;
        int devCount = -1;
        try {
            ds = UsbSerialProber.getDefaultProber().findAllDrivers(usb);
            devCount = usb.getDeviceList().size();
        } catch (Throwable t) {
            sb.append("枚举 USB 出错：").append(t).append('\n');
        }

        sb.append("线缆状态：").append(cable);
        if (ds != null) {
            if (ds.isEmpty()) sb.append("（没看到串口线：查 OTG、转接头是不是只供电、CH340 驱动）");
            else if (!portOpen()) sb.append("（线在，串口还没开；点①②或任何一个需要通信的按钮才开）");
        }
        sb.append("  电台：").append(radioMode == null ? "未识别" : radioMode).append('\n');

        sb.append("=== USB 设备 ===\n");
        try {
            if (devCount == 0) sb.append("（一个都没有：OTG 没开 / 转接头只供电）\n");
            for (UsbDevice d : usb.getDeviceList().values()) {
                sb.append(String.format("%04X:%04X  %s  接口 %d  权限 %s%n",
                        d.getVendorId(), d.getProductId(), d.getProductName(), d.getInterfaceCount(),
                        usb.hasPermission(d) ? "已允许" : "未允许"));
            }
            if (ds != null) {
                sb.append("识别成串口的设备数：").append(ds.size()).append('\n');
                for (UsbSerialDriver d : ds) sb.append("  驱动 ").append(d.getClass().getSimpleName())
                        .append(" 口数 ").append(d.getPorts().size()).append('\n');
            }
        } catch (Throwable t) {
            sb.append("枚举 USB 出错：").append(t).append('\n');
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 关于 / 查更新

    String verName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "读不出来";
        }
    }

    long verCode() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    void openLink(String u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
        } catch (Throwable t) {
            say("打不开浏览器：" + t);
        }
    }

    /** 高级页最底下那张：版本一行 + 一个入口，细节全在「!」里。 */
    LinearLayout aboutCard() {
        LinearLayout c = cardH("关于",
                "这个 App 不收集任何数据：认电台、读码表、刷写都在手机和电台之间完成，设备信息一条都不上传。\n"
                + "会联网的只有三处：刷写页拉固件清单、下载固件、这里的「检查更新」。检查更新只问一次 GitHub 上最新版本号，只读不写。\n"
                + "源码、问题反馈都在 GitHub 的 dm32-toolbox 仓库，许可证 GPL-3.0。");
        c.addView(text("版本 " + verName() + " · GPL-3.0 · 作者 BD7MSL", Theme.sub(), 12));
        c.addView(bigButton("关于 · 查更新", C_GREY, v -> openAbout()));
        return c;
    }

    void aboutRow(LinearLayout box, String k, String v) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        r.setLayoutParams(lp);
        TextView a = text(k, Theme.sub(), 12);
        a.setWidth(dp(76));
        r.addView(a);
        TextView b = text(v, Theme.txt(), 13);
        r.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(r);
    }

    void aboutPara(LinearLayout box, String title, String body2) {
        TextView h = text(title, Theme.txt(), 14);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(14), 0, dp(4));
        box.addView(h);
        TextView t = text(body2, Theme.sub(), 12);
        t.setLineSpacing(dp(3), 1f);
        box.addView(t);
    }

    /** 大字号段落：致谢这种要看得清的地方用它，body 为空就只出标题。 */
    void aboutParaBig(LinearLayout box, String title, String body2, int color, int sp) {
        TextView h = text(title, Theme.txt(), 15);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(16), 0, dp(5));
        box.addView(h);
        if (body2 == null || body2.isEmpty()) return;
        TextView t = text(body2, color, sp);
        t.setLineSpacing(dp(4), 1f);
        box.addView(t);
    }

    /** 致谢里的一条：固件名用正文色，作者名放大一号、换蓝色加粗，一眼能挑出来。 */
    void aboutCredit(LinearLayout box, String fw, String who, boolean dot) {
        String head = (dot ? "· " : "") + fw + " —— ";
        SpannableString sp = new SpannableString(head + who);
        sp.setSpan(new android.text.style.ForegroundColorSpan(Theme.blue()), head.length(), sp.length(), 0);
        sp.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), head.length(), sp.length(), 0);
        sp.setSpan(new AbsoluteSizeSpan(sp15()), 0, sp.length(), 0);
        // 长作者名换行时，续行往右缩一点，别顶到左边跟条目混在一起。
        sp.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, dp(26)), 0, sp.length(), 0);
        TextView t = text("", Theme.txt(), 14);
        t.setText(sp);
        t.setLineSpacing(dp(4), 1f);
        t.setPadding(0, dp(3), 0, 0);
        box.addView(t);
    }

    /** 一整行高亮：工具名这种一行写得下的，直接整行蓝色加粗。 */
    void aboutCreditLine(LinearLayout box, String s) {
        TextView t = text("· " + s, Theme.blue(), 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(4), 1f);
        t.setPadding(0, dp(4), 0, 0);
        box.addView(t);
    }

    /** AbsoluteSizeSpan 要的是像素，跟着 sp 走一遍换算。 */
    int sp15() {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15,
                getResources().getDisplayMetrics());
    }

    /** 关于页：版本、包名、许可、仓库、致谢、免责，底下是查更新。 */
    void openAbout() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(Theme.card(), 20));
        int pad = dp(20);
        box.setPadding(pad, dp(18), pad, dp(14));

        TextView h = text("DM32 工具箱", Theme.txt(), 22);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(h);
        TextView sub = text("DP570 / DM-32UV 原生工具箱 · 插线就能用", Theme.sub(), 12);
        sub.setPadding(0, dp(4), 0, dp(6));
        box.addView(sub);

        aboutRow(box, "版本", verName() + "（versionCode " + verCode() + "）");
        aboutRow(box, "作者", "BD7MSL");
        aboutRow(box, "包名", getPackageName());
        aboutRow(box, "许可证", "GPL-3.0");
        aboutRow(box, "源码", "github.com/jjay436/dm32-toolbox");
        aboutRow(box, "支持设备", "DP570 / DM-32UV");
        aboutRow(box, "写频线", "CH340 · CP210x · FTDI · PL2303");

        aboutPara(box, "能做什么",
                "认电台、刷固件、读写信道、写卫星库、整机 / 程序区 / 整片备份与写回。不用 root、不用电脑，也不上传任何设备数据。");
        aboutParaBig(box, "致谢 · 固件作者",
                "官方固件来自宝锋（Baofeng）。下面这些作者把各家的协议和刷机流程摸清楚并公开，这个 App 才刷得了：",
                Theme.txt(), 14);
        aboutCredit(box, "OpenDMR", "Junqiang Shi · VA3BPF / BG8AM", true);
        aboutCredit(box, "RadioFoundry", "Spencer Fowler N4NQV · Alan Barrow KM4BA", true);
        aboutCredit(box, "DM32 中文优化版", "BI1BIF（基于 RadioFoundry）", true);
        aboutCredit(box, "HK6B / ASOREC · 哥伦比亚", "Steven Moreno（HK6B）", true);
        aboutCredit(box, "WaveX", "uv32-wavex 团队 · Manuel EA7JRS 等", true);
        aboutCredit(box, "NXDN-P25 版（Open25-DM32）", "lyra · XE1POC", true);
        TextView tail = text("没有他们的工作，就没有这个工具箱。", Theme.sub(), 13);
        tail.setPadding(0, dp(8), 0, 0);
        box.addView(tail);

        aboutParaBig(box, "致谢 · App", "", Theme.txt(), 14);
        aboutCredit(box, "App 作者", "BD7MSL", false);
        TextView appTail = text(
                "界面和刷写逻辑踩过的坑，一半来自上面这些项目的源码，一半来自真机一次次刷坏的教训。",
                Theme.sub(), 13);
        appTail.setLineSpacing(dp(4), 1f);
        appTail.setPadding(0, dp(6), 0, 0);
        box.addView(appTail);

        aboutParaBig(box, "致谢 · 工具",
                "协议对照、界面文案和大量重复的代码，是跟这几个 AI 助手一起磨出来的：",
                Theme.txt(), 14);
        aboutCreditLine(box, "豆包 Doubao · Claude · Gemini · ChatGPT");
        aboutPara(box, "免责",
                "刷机有风险：程序区和整片是每台电台独一份的东西，写之前务必先备份。作者不对任何设备损坏负责。");

        TextView up = text("更新：还没查", Theme.sub(), 12);
        up.setPadding(0, dp(16), 0, 0);
        up.setLineSpacing(dp(3), 1f);
        box.addView(up);

        final AlertDialog[] dh = new AlertDialog[1];
        Button chk = bigButton("检查更新", C_GREEN, v -> checkUpdate(up, (Button) v));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = dp(8);
        box.addView(chk, lp1);

        Button repo = bigButton("打开 GitHub 仓库", C_GREY, v -> openLink("https://github.com/jjay436/dm32-toolbox"));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        box.addView(repo, lp2);

        TextView close = text("关掉", Theme.sub(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(14), 0, dp(4));
        close.setOnClickListener(v -> {
            if (dh[0] != null) dh[0].dismiss();
        });
        box.addView(close);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dh[0] = themed().setView(sv).create();
        dh[0].setOnShowListener(x -> {
            if (dh[0].getWindow() != null) dh[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        dh[0].show();
    }

    /** 查 GitHub 上最新版本：先问 release，没有就退回 tags，只读 JSON 里的版本号。 */
    void checkUpdate(final TextView out, final Button btn) {
        btn.setEnabled(false);
        out.setText("更新：正在问 GitHub…");
        bg(() -> {
            String msg;
            try {
                String latest = "";
                // ① 最稳的一路：直接读仓库源码里的 AndroidManifest（不限流、不走 API）
                try {
                    latest = rawVer(Remote.fetchText(
                            "https://raw.githubusercontent.com/jjay436/dm32-toolbox/main/AndroidManifest.xml"));
                } catch (Throwable ignored) {
                }
                // ② 退了才问 API：release → tags（匿名额度用完会 403）
                if (latest.isEmpty()) {
                    try {
                        latest = firstVer(Remote.fetchText(
                                "https://api.github.com/repos/jjay436/dm32-toolbox/releases/latest"), "\"tag_name\"");
                    } catch (Throwable ignored) {
                    }
                }
                if (latest.isEmpty()) {
                    try {
                        latest = firstVer(Remote.fetchText(
                                "https://api.github.com/repos/jjay436/dm32-toolbox/tags"), "\"name\"");
                    } catch (Throwable ignored) {
                    }
                }
                // ③ 最后一路：标签页的 Atom feed
                if (latest.isEmpty()) {
                    try {
                        String feed = Remote.fetchText("https://github.com/jjay436/dm32-toolbox/tags.atom");
                        latest = firstVer(feed, "<title>");
                        if (latest.isEmpty()) latest = rawVer(feed);
                    } catch (Throwable ignored) {
                    }
                }
                if (latest.isEmpty()) {
                    msg = "没读到版本号（仓库里还没有 release 或 tag）。点「打开 GitHub 仓库」自己看。";
                } else if (cmpVer(latest, verName()) > 0) {
                    msg = "有新版本 " + latest + "（你这台是 " + verName() + "）。点「打开 GitHub 仓库」到 Releases 下载。";
                } else {
                    msg = "已经是最新的 " + verName() + "。";
                }
            } catch (Throwable t) {
                msg = "没问到：" + t.getMessage()
                        + "\n可能是网络不通，或者 GitHub 的匿名查询额度用完了。点「打开 GitHub 仓库」自己看。";
            }
            final String m = msg;
            runOnUiThread(() -> {
                out.setText("更新：" + m);
                btn.setEnabled(true);
            });
        });
    }

    /** 从 AndroidManifest 里挑 versionName。 */
    String rawVer(String xml) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("versionName\\s*=\\s*\"v?([0-9][0-9.]*)\"")
                .matcher(xml == null ? "" : xml);
        return m.find() ? m.group(1) : "";
    }

    String firstVer(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile(java.util.regex.Pattern.quote(key) + "\\s*:\\s*\"v?([0-9][0-9.]*)\"")
                .matcher(json == null ? "" : json);
        return m.find() ? m.group(1) : "";
    }

    /** 版本号比大小：逐段比数字，缺的当 0。 */
    int cmpVer(String a, String b) {
        String[] x = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] y = b.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q ? 1 : -1;
        }
        return 0;
    }

    /** 真去问系统要版本号：装的是哪一版、包名对不对，一眼能看出来。 */
    String appVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return getPackageName() + "  " + pi.versionName + "（versionCode " + code + "）";
        } catch (Throwable t) {
            return getPackageName() + "  版本读不出来（" + t.getClass().getSimpleName() + "）";
        }
    }
}
