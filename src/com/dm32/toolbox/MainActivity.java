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
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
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
import android.text.TextUtils;
import android.text.SpannableString;
import android.text.style.AbsoluteSizeSpan;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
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

public class MainActivity extends Activity implements com.dm32.toolbox.page.Host {

    static final String ACTION_USB = "com.dm32.toolbox.USB_PERMISSION";

    UsbManager usb;
    UsbSerialPort sp;
    Port port;
    String cable = "未连接";

    LinearLayout body;
    TextView status, logView, hint;
    TextView title, backBtn;   // 页头大标题 / 「‹ 返回」（2.20.57 起底部页签去掉）
    TextView verChip;          // 首页页头那行小版本号（点它开「关于」，2.20.59）
    LinearLayout busyBar;             // 顶在标题下面那条「正在读…」提示，不跟着页面滚
    TextView busyText;
    TextView busyPct;
    ProgressBar busySpin;
    ProgressBar bar;
    ScrollView logScroll;
    /** 「固件清单」那行右边的字：在线版本号逐家回来时只改这行，不整页重画（重画会把正在点的行顶掉）。 */
    TextView rmanRowVal;
    boolean rmanResolving;   // 在线版本号还在逐家补（和 rmanLoading 分开：列表早就能用了，别再挡住刷新）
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
    /** 2.20.94：APRS 台站表（电脑包 aprs.csv 的那 16 列，一行一个台站）。null = 还没导入过。 */
    java.util.List<String[]> aprsRows;
    LinearLayout aprsRow;
    TextView aprsRowTitle;
    java.util.List<Cps.Zone> znList;      // 开放固件的区域表
    java.util.List<Cps.RxList> rlList;    // 开放固件的接收组列表
    /** 2.29.0：导入进来还没写进电台的那份包。写回时按它把联系人 / 接收组 / 区域一起建过去。 */
    ChannelPack.Pack impPack;
    java.util.List<Cps.Dtmf> dtList;      // 开放固件的 DTMF 联系人
    LinearLayout nfBox;                   // 「名字编码要改」那一行（四张表共用一个入口）
    int radioSeg;                         // 电台页那一段：0 = 码表，1 = 卫星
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
        // 2.33.0：横屏时屏幕左边那颗前摄会按挖孔裁出一条黑边，允许画到挖孔区就不留缝了
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams wl = getWindow().getAttributes();
            wl.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(wl);
        }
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
        dbgOn = getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("dbg", false);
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
        Evt.tidy(logDir(), 50, 50L * 1024 * 1024);   // 2.24.0：事件日志最多留 50 份 / 50 MB
        loadPrevLog();               // 上一次的日志尾巴接在前面：退出再进来还能看见上次跑到哪
        scanLocal();
        // 开关调试模式会重建界面：把当时停在哪一页记一下，重建后还回那一页，别把人甩回首页
        tab = getSharedPreferences("dm32", MODE_PRIVATE).getInt("openTab", 0);
        if (tab != 0) getSharedPreferences("dm32", MODE_PRIVATE).edit().remove("openTab").apply();
        buildUi();
        restoreCache();              // 上次读过的表直接接回来，不用重读（60 多秒谁都不想再来一遍）
        migrateDm32Once();           // 2.20.69：老版本留在 App 私有目录的镜像，搬一份到 下载/DM32/固件
        tidyDm32Once();              // 2.20.70：老版本堆在 下载/DM32 根上的旧文件，按类归进各格
        // 网页上的「用 DM32 工具箱刷」按钮会带 dm32toolbox://flash?url=… 进来：直接下、认族、问一次
        handleDeepLink(getIntent());
        // 开机（App 启动）就自己更新一次状态：线在就直接开串口问一遍固件，不用先点「静听/识别」
        getWindow().getDecorView().postDelayed(this::autoIdentify, 400);
        onlineRefresh();             // 开机就在后台把各家最新版本号取回来
        autoCheckUpdate();           // 顺带静默问一次自己有没有新版（24 小时最多一次，查到就弹）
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
    boolean identifyShown;  // 现在铺在正文里的是不是识别页（自动识别完要在这页上刷新）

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
        // 2.20.68：识别页现在是「高级 → 识别与排查」的二级页，tab 停在 5，
        // 原来只认 tab==0，自动识别完这句刷新永远走不到，页上那句一直停在「还没识别」。
        final boolean sub = subBack && identifyShown;
        if (tab != 0 && !sub) return;
        runOnUiThread(() -> {
            if (subBack && identifyShown) advSub(subHome, "识别与排查", this::tabIdentify);
            else if (tab == 0) showTab(0);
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
                    chKind = 2; nameCodecFollow();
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
    /** 备份页里的「写回码表」子页：true 时 tabBackup() 直接画写回页。 */
    boolean bkRestorePage;
    /** 写回页选中的那份备份 + 勾的块（顺序：信道 / 设置与其余 / 整块码表）。 */
    File restorePick;
    /** 2.20.82：选中项的来源说明（直接从整机包里取的码表要标明出处，别写成「来历不明」）。 */
    String restoreSrc;
    int restoreZipLen = 0;   // 从整机包取码表时，包体本身多大（卡片第一行显示它）
    long restoreZipWhen = 0; // 同一个包是哪天存的（别把取包的当下当成备份时间）
    boolean[] restoreBlocks = {true, false, false};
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
    TextView lockStep, lockHold;
    ProgressBar lockBar;
    Button lockAct;
    Runnable lockActRun;
    boolean lockCancel, lockBusy;
    /** 2.33.0：刷写态锁屏（进度镜像、独有的隐藏退路）。 */
    boolean lockFlash;
    long lockStallMs;
    int lockLastBarPct = -1;
    /** 发出去的字节原样弹回来：线/插头没进电台（回环）。 */
    boolean linkLoop;
    long lockDone, lockTotal;

    /** 左缘右滑手势：系统三键导航时没有返回手势，这里自己补一条。 */
    float edgeX, edgeY;
    boolean edgeTrack;

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // 2.20.59：跑着的时候不给划走——后台还在写，页面一走人就以为任务丢了
                edgeTrack = tab != 0 && !lockBusy && ev.getX() <= dp(24);
                edgeX = ev.getX();
                edgeY = ev.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                if (edgeTrack && !lockBusy && ev.getX() - edgeX > dp(64) && Math.abs(ev.getY() - edgeY) < dp(64)) {
                    edgeTrack = false;
                    goBack();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                edgeTrack = false;
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override public void onBackPressed() {
        if (!goBack()) super.onBackPressed();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // 2.33.0：真横屏。首页横屏走左右两栏，其余页限宽居中。
        // 只有一件事例外：刷写 / 备份正在跑的时候不重画——半路重建会把进度和串口状态带走。
        if (lockBusy || flashBusy) {
            say("刷写还在跑：这次转屏不重画，等它结束再转");
            return;
        }
        landOverride = c.orientation == Configuration.ORIENTATION_LANDSCAPE ? 2 : 1;
        if (curDlg != null && curDlg.isShowing()) curDlg.dismiss();
        // 回调这一瞬间 getResources() 里的方向有时还是旧的，直接 buildUi 会被判成竖屏（转角后还留着一栏）。
        // 往后挪两帧再重画：那时方向、窗口大小都定下来了。
        final int tabKeep = tab;
        getWindow().getDecorView().postDelayed(() -> {
            if (lockBusy || flashBusy) return;
            try {
                // 跟随系统时，系统换了日夜要跟着换；手动选过白天/夜晚的不动
                boolean wasDark = Theme.dark;
                applyTheme();
                buildUi();
                if (wasDark != Theme.dark) say("系统换了" + (Theme.dark ? "夜晚" : "白天") + "，外观跟着换");
                else showTab(tabKeep);
            } catch (Throwable e) {
                say("重建界面出错（已忽略，继续用旧界面）");
            }
        }, 160);
    }

    boolean land() {
        // 已经钉过结论（转屏回调 / 布局尺寸）就照它走，保证整页所有排版用的是同一个方向。
        if (landOverride != 0) return landOverride == 2;
        // 转屏那一两帧里 getResources() 的方向还是旧的，按真实窗口长宽判才准。
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Rect b = getWindowManager().getCurrentWindowMetrics().getBounds();
                if (b.width() > 0 && b.height() > 0) return b.width() > b.height();
            }
        } catch (Throwable ignored) { }
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getMetrics(dm);
            if (dm.widthPixels > 0 && dm.heightPixels > 0) return dm.widthPixels > dm.heightPixels;
        } catch (Throwable ignored) { }
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** 建界面时用的是横屏还是竖屏，留着和实际窗口比：转了屏但回调没来（有的机器会漏）也能自己重画。 */
    boolean builtLand;
    boolean rebuilding;
    /** 0=照系统配置判，1=强制竖屏版式，2=强制横屏版式。
     *  转屏时「系统配置」和「窗口实际长宽」会有几帧对不上，用这个把两边钉成同一个结论，不然会来回重画。 */
    int landOverride;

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

        long lastResetSay;

        @Override public void resetInput() {
            // 慢线模式一秒清 30 次，每帧都记一行能把日志淹掉：5 秒最多记一次
            long now = System.currentTimeMillis();
            if (!quietBulk && now - lastResetSay > 5000) {
                lastResetSay = now;
                say("清空输入缓冲");
            }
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
                // 2.20.68：刷写页第一行写的是「写频线已连上」，拔了不重画就一直是连着的
                if (tab == 1 && !subBack && !lockBusy) showTab(1);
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
    /** 调试模式：默认关。关着的时候底部那条「看日志」整条不挂到界面上，普通用户看不到。 */
    boolean dbgOn;
    FrameLayout logOverlay;           // 竖屏：日志浮层（盖住内容，不挤页面）
    FrameLayout wrapRoot, pageOverlay; // 二级页（长列表）盖在最上面，和日志浮层同级
    /** 2.20.96：整屏列表页怎么关（关页 + 调用方自己的收尾）。返回键和左缘右滑都先走它。 */
    Runnable pageBack;
    /** 2.20.97：整屏列表页「一条都没有」时，正中间显示的一句话（用完即清）。 */
    String pageEmptyHint;
    TextView logHead;
    String pickProject;               // 挑固件二级菜单：null=来源列表，非空=正在看这一家的版本

    View vline2() {
        View v = new View(this);
        v.setBackgroundColor(Theme.sep());
        return v;
    }

    /** 2.20.83：带 1dp 描边的圆角底，只给「读最新」这种次要动作的胶囊用。 */
    android.graphics.drawable.GradientDrawable roundStroke(int fill, int stroke, int r) {
        android.graphics.drawable.GradientDrawable g = round(fill, r);
        g.setStroke(dp(1), stroke);
        return g;
    }

    /** iOS 风格的圆角底：卡片、按钮、输入框都走这个。 */
    android.graphics.drawable.GradientDrawable round(int fill, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        int rr = (int) Math.round(dp(r) * Theme.radiusFactor());   // 每套皮肤自带圆角，按 16 为基准整体缩放
        g.setCornerRadius(Math.max(dp(2), rr));
        return g;
    }

    /**
     * 2.20.95：只在上边两角做圆角，下面两角是直角。
     * 二级列表页一路贴到屏幕底（底栏固定），底边再圆就会在屏幕最底下露出两条缝。
     */
    android.graphics.drawable.GradientDrawable roundTop(int fill, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        float rr = dp(r);
        g.setCornerRadii(new float[]{rr, rr, rr, rr, 0f, 0f, 0f, 0f});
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

    /**
     * 2.27.2：长文案弹窗。正文放进可滚动的 TextView，上限占屏高 62%——
     * 屏小的机器（720p、带刘海、开大字号）也不会把后半段按键说明吃掉。
     */
    AlertDialog showLong(String title, String body, String posLabel, Runnable onOk) {
        TextView tv = text(body, Theme.txt(), 14);
        tv.setLineSpacing(dp(3), 1.0f);
        tv.setPadding(dp(20), dp(6), dp(20), dp(6));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        AlertDialog.Builder b = themed().setTitle(title).setNegativeButton("取消", null);
        b.setPositiveButton(posLabel == null ? "知道了" : posLabel, (d, w) -> {
            if (onOk != null) onOk.run();
        });
        AlertDialog d = b.create();
        d.setView(sv);
        d.show();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        d.getWindow().setLayout((int) (dm.widthPixels * 0.92f), (int) (dm.heightPixels * 0.62f));
        return d;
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
            // 横屏时挖孔落在左边，窗口底色不铺到那儿会留一条白带
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Theme.bg()));
        }
    }

    /** 2.23.37：换皮肤（0 跟外观 / 1 深色磨砂 / 2 纯黑 OLED / 3 浅色精修 / 4 渐变玻璃 / 5 工业仪表）。 */
    void setSkin(int k) {
        Theme.saveSkin(this, k);
        applyTheme();
        buildUi();
        showTab(tab);
        say("皮肤换成：" + (k == 0 ? "跟外观 · " + Theme.label() : Theme.skinLabel()));
    }

    /** 根布局底色：渐变玻璃那套铺真渐变，其余就是纯色。 */
    void applyRootBg(LinearLayout root) {
        int[] g = Theme.gradient();
        if (g != null && g.length == 2) {
            root.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, g));
        } else {
            root.setBackgroundColor(Theme.bg());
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
        builtLand = l;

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
        applyRootBg(root);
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

        // 页头：左边「‹ 返回」（首页不显示）+ 标题，右边一颗齿轮（高级）。
        // 2.20.57 起底部页签栏整个去掉；状态胶囊挪到首页状态卡第一行，页头只留一个动作。
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(8), dp(14), dp(l ? 6 : 0));

        backBtn = new TextView(this);
        backBtn.setText("\u2039 返回");
        backBtn.setTextSize(17);
        backBtn.setTextColor(Theme.acc());
        backBtn.setPadding(dp(2), 0, dp(12), 0);
        backBtn.setGravity(Gravity.CENTER_VERTICAL);
        backBtn.setVisibility(View.GONE);
        backBtn.setOnClickListener(v -> goBack());
        // 整块 120×56dp 都能点，不用去够那四个字
        head.addView(backBtn, new LinearLayout.LayoutParams(dp(120), dp(56)));

        title = new TextView(this);
        title.setText("DM32 工具箱");
        title.setTextColor(Theme.txt());
        title.setTextSize(l ? 17 : 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        // 2.20.59：首页页头挂一行小版本号。不占底部版面，点它就是「关于」。
        verChip = new TextView(this);
        verChip.setText("v" + verName());
        verChip.setTextSize(10.5f);
        verChip.setTextColor(Theme.sub2());
        verChip.setGravity(Gravity.CENTER);
        verChip.setPadding(dp(8), 0, dp(8), 0);
        verChip.setVisibility(View.GONE);
        verChip.setOnClickListener(v -> openAbout());
        head.addView(verChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout gear = new FrameLayout(this);
        gear.setBackground(round(Theme.rowOn(), 99));
        Ic gi = new Ic(this, 4);
        gi.tint(Theme.sub2());
        gear.addView(gi, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        gear.setOnClickListener(v -> showTab(5));
        head.addView(gear, new LinearLayout.LayoutParams(dp(34), dp(34)));
        root.addView(head);

        // 状态胶囊只挂在首页状态卡里；这里先建好，没挂上的时候 setText 也不会崩
        status = new TextView(this);
        status.setTextSize(11);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(9), dp(4), dp(9), dp(4));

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
        busyPct = new TextView(this);
        busyPct.setTextSize(12);
        busyPct.setTypeface(Typeface.MONOSPACE);
        busyPct.setTextColor(Theme.acc());
        busyPct.setVisibility(View.GONE);
        busyBar.addView(busyPct);
        TextView busyTip = new TextView(this);
        busyTip.setText("看日志 \u203A");
        busyTip.setTextSize(11);
        busyTip.setTextColor(Theme.sub2());
        busyBar.addView(busyTip);
        busyBar.setVisibility(View.GONE);
        busyBar.setOnClickListener(v -> openLogPanel());
        root.addView(busyBar);

        // 2.20.57：底部页签栏整个去掉（首页方块 + 页头齿轮已经能到所有页），tabRow 保持 null
        tabRow = null;

        final PageScroll sv = new PageScroll(this);
        pageScroll = sv;
        // fillViewport：内容比一屏短时把正文拉到一屏高，首页四个方块才能按剩余高度拉伸（不留空白）；
        // 内容比一屏长的页面照旧滚动，不受影响。
        sv.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        // 全站纵向密度：容器 6/10、卡片 10/12、卡间距 8（见 UI开发规则 第 1、8 条）
        // 竖屏底下那条日志浮层（「看日志」+ 一句最近的话）是盖在正文上的：底部多留出它的高度，
        // 否则每页最后那个按钮会被压在浮层底下、还滚不上来（RadioFoundry 生成页的「开始生成」就是这样被切的）。
        // 横屏宽出一大截：正文按 900dp 封顶居中，免得卡片被拉成一条
        int sidePad = dp(12);
        if (l) {
            int winW = getResources().getDisplayMetrics().widthPixels;
            sidePad = Math.max(dp(12), (winW - dp(900)) / 2);
        }
        body.setPadding(sidePad, dp(6), sidePad, dp(l ? 6 : (dbgOn ? 58 : 6)));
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
            row.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            if (dbgOn) {
                row.addView(vline2(), new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
                row.addView(logBox, new LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.MATCH_PARENT));
            }
            root.addView(row);
        } else {
            root.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            if (dbgOn) {
                root.addView(hair(Theme.sep()), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                root.addView(logBox, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                root.addView(hair(Theme.sep()), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }

        FrameLayout wrap = new FrameLayout(this);
        wrapRoot = wrap;
        wrap.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (logOverlay != null) {
            // 横屏才有这块浮层；它是个成员，重画时还挂在上一份 wrap 上，先摘下来再挂
            if (logOverlay.getParent() instanceof ViewGroup)
                ((ViewGroup) logOverlay.getParent()).removeView(logOverlay);
            wrap.addView(logOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        lock = buildLock();
        if (lock.getParent() instanceof ViewGroup)
            ((ViewGroup) lock.getParent()).removeView(lock);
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
            // 2.33.0：跑着的时候不再摆「停止」按钮，退路统一走 lockHold（进度卡住才露头，长按 3 秒）
            lockAct.setVisibility(View.GONE);
            if (lockStep != null) lockStep.setVisibility(View.GONE);
            if (lockHold != null) lockHold.setVisibility(View.GONE);
            lockActRun = () -> { };
        }
        setContentView(wrap);
        // 兜底：转屏后回调有时不来（窗口被系统改了大小但没通知），拿实际布局尺寸和建界面的判断比一次。
        rebuilding = false;
        wrap.addOnLayoutChangeListener((v, l2, t2, r2, b2, ol, ot, or, ob) -> {
            if (rebuilding || lockBusy || flashBusy || isFinishing()) return;
            int w = r2 - l2, h = b2 - t2;
            if (w <= 0 || h <= 0) return;
            boolean now = w > h;
            if (now == builtLand) return;
            landOverride = now ? 2 : 1;
            rebuilding = true;
            v.postDelayed(() -> {
                if (isFinishing() || lockBusy || flashBusy) { rebuilding = false; return; }
                int tabKeep = tab;
                try {
                    applyTheme();
                    buildUi();
                    showTab(tabKeep);
                } catch (Throwable e) {
                    say("横竖屏自己重画失败（已忽略）");
                    rebuilding = false;
                }
            }, 120);
        });
        logView.setText(logBuf.length() == 0
                ? "（识别、读码表、刷写的每一步都会记在这里）"
                : logBuf.toString());
        showTab(tab);
    }

    /** 底部四个页签对应的内部页号：首页 / 刷写（1 刷入 + 4 备份）/ 电台（2 信道 + 3 卫星）/ 高级。 */
    static final int[] NAVPAGE = {0, 1, 2, 5};

    /**
     * 电台页：跟刷写页的「刷入 / 备份」一样，顶上一段 iOS 分段控件「码表 / 卫星」，
     * 选哪段就把哪段内容铺在同一页下面（不再两张并排卡跳来跳去）。
     */
    void tabChannels() {
        // 2.20.98：码表这一段不再挂「族大卡 + 状态话 + 码表说明」三块 ——
        // 固件压成两行（cpStrip），下面一条动线：读写并排 → 码表六行 → 码表包。
        if (radioSeg == 0) { cpStrip(); channelsCards(); return; }
        familyCard("卫星");
        segNote = text(satelliteLine(), Theme.sub2(), 12);
        segNote.setLineSpacing(dp(3), 1f);
        segNote.setPadding(dp(8), dp(0), dp(8), dp(12));
        body.addView(segNote);
        satelliteCards();
    }

    /** 码表那张卡的一句话状态。 */
    /**
     * 2.20.92：这一行只留「上次什么时候读的」。
     * 原来还抄了一遍「77 条信道 · 100 个联系人 / 接收组 · DTMF · 区域 · 台站信息」，
     * 数量五格上都有，第二行纯粹是目录 —— 同一页说两遍。
     */
    String codeplugLine() {
        String when = cacheAt > 0
                ? new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new java.util.Date(cacheAt))
                : "";
        String s = when.isEmpty() ? "还没读" : "上次读 " + when;
        int ln = longNames().size();
        if (ln > 0) s += " · 名字太长 " + ln + " 条";
        return s + " · 点上面「读电台」刷新";
    }

    /** 卫星那张卡的一句话状态。 */
    String satelliteLine() {
        String l;
        int wr = satWillWrite(), ck = satCount();
        if (wr == 0 && ck > 0) l = "勾了 " + ck + " 颗 · 但手上还没星历";
        else l = "已勾 " + wr + " 颗 · 一次写入";
        if (!satInRadio.isEmpty()) l += " · 电台里 " + satInRadio.size() + " 颗";
        return l + "\n拉星历 · 看这颗在不在天上";
    }

    /** 卫星上限那句话（卡二原来挂在这里，现在只给二级页用）。 */
    String satCapNote() {
        int fk = famKind();
        if (satCap > 0) return "上限 " + satCap + " 颗 · 卫星协议 v" + satVer;
        if (fk == 1 || fk == 3) return "这块能放 25 颗（卫星块 2520 字节 · 一条 100 字节）";
        return "上限还没读 · 先按 10 颗算";
    }

    /** 卫星页只有顶部 segNote 一行状态：进度、结果都往这一行上写。 */
    void satNote(String line) {
        if (segNote == null || radioSeg != 1 || line == null) return;
        segNote.setText(line);
    }

    void showTab(int i) { satPickPage = false; showTabFrom(i, 0); }   // 2.23.35：离开挑星页就别再记着它

    /** 换页并记住「从哪一页来的」：页头的「\u2039 Xxx」和返回键都按这个回去。 */
    void showTabFrom(int i, int from) {
        picking = false;
        rfScreen = false;
        zhScreen = false;
        subBack = false;
        subHome = 5;
        identifyShown = false;
        pickProject = null;
        tab = i;
        backTo = from;
        if (i != 4) bkRestorePage = false;
        updateHead(i);
        if (body == null) return;
        // 默认每页都能滚；要锁死的页自己在排完版之后置 lock
        if (pageScroll != null) {
            pageScroll.lock = false;
            pageScroll.setVerticalScrollBarEnabled(true);
        }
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
        else if (i == 2 || i == 6 || i == 3) {
            // 6 = 老「码表页」、3 = 老「卫星页」：现在都并回电台页，只切分段
            if (i == 6 || i == 2) radioSeg = 0;
            if (i == 3) radioSeg = 1;
            tabChannels();
            autoFamForPage(2);
        }
        else if (i == 4) { tabBackup(); autoFamForPage(4); }
        else tabAdvanced();
    }

    /** 页头：首页是大标题；其余页是「‹ 返回」+ 页名。右边齿轮一直在。 */
    void updateHead(int page) {
        if (title == null) return;
        String name = page == 0 ? "DM32 工具箱"
                : page == 1 ? "固件刷写"
                : page == 2 ? "信道与联系人"
                : page == 3 ? "卫星星历"
                : page == 4 ? "备份与还原"
                : page == 5 ? "高级" : "信道与联系人";
        title.setText(name);
        title.setTextSize(page == 0 ? (land() ? 17 : 26) : 17);
        if (backBtn != null) {
            backBtn.setVisibility(page == 0 ? View.GONE : View.VISIBLE);
            backBtn.setText("\u2039 " + backName());
        }
        if (verChip != null) verChip.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
    }

    /** 页头返回去哪儿：从首页点进来的就写「首页」，从刷写/高级点进来的写那一页。 */
    String backName() {
        int p = subBack ? subHome : backTo;
        return p == 0 ? "首页"
                : p == 1 ? "刷写"
                : p == 2 ? "电台"
                : p == 3 ? "卫星"
                : p == 4 ? "备份"
                : p == 5 ? "高级" : "返回";
    }

    /**
     * 唯一一套「往外走」：页头「\u2039 Xxx」、App 内的左缘右滑、系统返回键全走这里。
     * 有上一级就回上一级，只有首页的直系子页才回首页，在首页再按一次才退 App。
     * 返回 true 表示已经处理掉（不要再退 App）。
     */
    boolean goBack() {
        if (satPickPage) {              // 2.23.35：挑星页 → 回勾选清单
            satPickPage = false;
            satAlmanac();
            return true;
        }
        final int from = backTo;        // 2.20.68：回上一级时不能把「从哪页来的」丢掉
        // 2.20.69：任务早就结束了、提示条还亮着（读信道那类 busyShow 不走 bgLine 的收尾），
        // 这时返回键会像「点不动」——先收掉这条，再按层级退。
        if (!lockBusy && lineOwner == null && busyBar != null && busyBar.getVisibility() == View.VISIBLE) {
            busyBar.setVisibility(View.GONE);
        }
        if (lockBusy) {
            String what = lockTitle != null && lockTitle.getText().length() > 0
                    ? lockTitle.getText().toString() : "任务";
            if (lock != null && lock.getVisibility() != View.VISIBLE) lock.setVisibility(View.VISIBLE);
            say("「" + what + "」还在跑：返回键不会停它，要停点屏上的「停止」，也别拔线");
            return true;
        }
        if (lock != null && lock.getVisibility() == View.VISIBLE) {
            lock.setVisibility(View.GONE);
            return true;
        }
        // 2.20.96：信道表 / 联系人表 / APRS 台站是盖在页面之上的一整屏列表页。
        // 以前返回键和左缘右滑都不认这一层，一划就跳回首页（用户：「不能手势返回上一页」）。
        if (pageBack != null && pageOverlay != null) {
            Runnable pb = pageBack;
            pageBack = null;
            pb.run();
            return true;
        }
        // 备份页里的「写回码表」也压在上面一层，先回备份主页
        if (tab == 4 && bkRestorePage) {
            bkRestorePage = false;
            showTabFrom(4, from);
            return true;
        }
        if (zhScreen) {
            zhScreen = false;
            showTab(1);
            return true;
        }
        // 挑固件 / RadioFoundry 选模式这两屏是刷写页里的一层，不是独立页：先退回刷写页
        if (picking || rfScreen) {
            picking = false;
            rfScreen = false;
            showTab(1);
            return true;
        }
        if (subBack || backTo != 0) {
            int home = subBack ? subHome : backTo;
            subBack = false;
            showTab(home);
            return true;
        }
        if (tab != 0) {
            showTab(0);
            return true;
        }
        return false;
    }

    void refreshStatus() {
        if (toMain(this::refreshStatus)) return;
        // 没有任务在跑（闸是空的）却还挂着提示条：收掉，免得让人以为后台还在动
        if (busyBar != null && busyBar.getVisibility() == View.VISIBLE && !lockBusy && lineOwner == null) {
            busyBar.setVisibility(View.GONE);
        }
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

    /** 2.23.37：行尾状态胶囊（精修那一条：状态用颜色说，不靠读灰字）。 */
    TextView pillTag(String s, int fg, int bgFill) {
        TextView t = text(s, fg, 11);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(round(bgFill, 999));
        t.setPadding(dp(9), dp(3), dp(9), dp(3));
        return t;
    }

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
        b.setBackground(round(Theme.inner(), 12));
        b.setMinHeight(dp(46));
        b.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setOnClickListener(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(7);
        b.setLayoutParams(lp);
        return b;
    }

    /** 胶囊尺寸的唯一出处（2.20.90）：34dp 高、12.5sp、圆角 99、浅灰底、蓝字。
     *  信道页六格、写回页三颗、块里的「① 读…」一律走这套，别再各写一份 padding。 */
    /** 2.20.92：块里那些「只重读这一张」用一行文字链接，不再摆一颗跟主按钮抢戏的胶囊。 */
    TextView linkLine(String label, Runnable r) {
        TextView t = text(label, Theme.acc(), 13);
        t.setPadding(dp(2), dp(8), dp(2), dp(8));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    Button chip(String label, View.OnClickListener r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTextColor(Theme.acc());
        b.setBackground(round(Theme.inner(), 99));
        b.setMinHeight(dp(34));
        b.setMinimumHeight(dp(34));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setOnClickListener(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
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
        b.setBackground(round(color, 12));
        boolean lnd = land();
        b.setMinHeight(dp(lnd ? 46 : 50));   // 横屏一屏要装得下，矮一点点；竖屏仍是 50dp
        b.setPadding(dp(12), dp(lnd ? 10 : 13), dp(12), dp(lnd ? 10 : 13));
        b.setOnClickListener(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(lnd ? 6 : 8);
        lp.bottomMargin = dp(lnd ? 4 : 6);
        b.setLayoutParams(lp);
        return b;
    }

    static int C_GREEN = 0xFF34C759;
    static int C_BLUE = 0xFF007AFF;
    static int C_GREY = 0xFFE5E5EA;
    /** 危险操作专用：红底按钮 + 暗红卡片。 */
    static int C_RED = 0xFFFF3B30;
    /** 2.20.88：胶囊选中态的浅蓝底（白底卡片上不抢红按钮的戏）。 */
    static int C_BLUE_PALE = 0xFFE6F0FF;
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
        bang.setText("i");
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
            bang.setText(show ? "–" : "i");
        });
    }

    /** 带标题的列表卡：标题 20 semibold，下面可选一行灰说明，再接行。 */
    LinearLayout listCardT(String title, String help) {
        LinearLayout c = listCard();
        if (title != null) {
            TextView t = text(title, Theme.txt(), 20);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(dp(16), dp(14), dp(16), dp(help == null || help.isEmpty() ? 8 : 2));
            c.addView(t);
        }
        if (help != null && !help.isEmpty()) {
            TextView h = text(help, Theme.sub2(), 13);
            h.setPadding(dp(16), 0, dp(16), dp(10));
            c.addView(h);
        }
        return c;
    }

    /** 白卡 + 小标题（17 粗）：刷写页「刷完补两样 / 刷坏了怎么办」用这个。 */
    LinearLayout listCardS(String title) {
        LinearLayout c = listCard();
        c.setPadding(0, 0, 0, dp(6));
        ((LinearLayout.LayoutParams) c.getLayoutParams()).bottomMargin = dp(12);
        if (title != null && !title.isEmpty()) {
            TextView t = text(title, Theme.txt(), 17);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(dp(16), dp(12), dp(16), dp(2));
            c.addView(t);
        }
        return c;
    }

    /**
     * 灰块按钮行：白卡里的次级入口。
     * 蓝 = 会执行（一页只留一个主按钮），灰 = 只是进去 —— 一屏里层级不打架（2.20.61）。
     */
    LinearLayout greyRow(LinearLayout card, String title, String value, Runnable act) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setBackground(round(Theme.inner(), 11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        row.addView(text(title, Theme.txt(), 15), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null && !value.isEmpty()) {
            TextView v = text(value + (act == null ? "" : " \u203A"), Theme.sub2(), 13);
            v.setPadding(dp(8), 0, 0, 0);
            int cap = (int) (getResources().getDisplayMetrics().widthPixels * 0.55f);
            v.setMaxWidth(cap);
            v.setMaxLines(2);
            v.setEllipsize(TextUtils.TruncateAt.END);
            v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.addView(v);
        }
        if (act != null) {
            row.setOnClickListener(v2 -> act.run());
            row.setClickable(true);
        }
        card.addView(row);
        return row;
    }

    /** 要强调的那一行：浅蓝底 + 蓝字（现在只给「刷坏了 → 整片备份」用）。 */
    LinearLayout greyRowHi(LinearLayout card, String title, String value, Runnable act) {
        LinearLayout row = greyRow(card, title, value, act);
        row.setBackground(round(0xFFEAF4FF, 11));
        View first = row.getChildAt(0);
        if (first instanceof TextView) ((TextView) first).setTextColor(C_BLUE);
        return row;
    }

    /** 白卡列表容器：圆角 12、行内自带左右 16，行与行之间一条 0.5 缩进分隔线。 */
    LinearLayout listCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Theme.card(), 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(land() ? 10 : 16);
        c.setLayoutParams(lp);
        return c;
    }

    /** 0.5dp 分隔线（左边缩进 16，和 iOS 一样不与卡片边重合）。 */
    View hairline() {
        View v = new View(this);
        v.setBackgroundColor(Theme.sep());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 0.5f, getResources().getDisplayMetrics()))));
        lp.leftMargin = dp(16);
        v.setLayoutParams(lp);
        return v;
    }

    /** iOS 行：左标题 17、右值 13 灰、末尾灰色 ›。act=null 时不可点、不显示箭头。 */
    LinearLayout addRow(LinearLayout card, String title, String value, Runnable act) {
        return addRow(card, title, value, act, true);
    }

    /**
     * 2.23.22：一行里两个动作。「选文件」吸进「写进去」那一行 —— 左边点＝用手机里这份写，
     * 右边「换一份」＝去挑/去下。这样字库页六行收成四行，选文件不再是独立的一步。
     */
    LinearLayout addRowPick(LinearLayout card, String title, String sub, String pickText,
                            Runnable mainAct, Runnable pickAct) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(16), dp(10), dp(16), dp(10));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(title, Theme.txt(), 16));
        if (sub != null && !sub.isEmpty()) {
            TextView sb = text(sub, Theme.sub2(), 12);
            sb.setPadding(0, dp(3), 0, 0);
            sb.setMaxLines(2);
            sb.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sb);
        }
        col.setOnClickListener(v -> { if (mainAct != null) mainAct.run(); });
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pick = text(pickText, C_BLUE, 13);
        pick.setPadding(dp(10), dp(4), dp(2), dp(4));
        pick.setOnClickListener(v -> { if (pickAct != null) pickAct.run(); });
        row.addView(pick);

        if (card.getChildCount() > 0) card.addView(hairline());
        card.addView(row);
        return row;
    }

    /** arrow=false：行本身可点，但右边只留「ⓘ」，不再多一个箭头。 */
    LinearLayout addRow(LinearLayout card, String title, String value, Runnable act, boolean arrow) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final boolean lndRow = land();
        row.setMinimumHeight(dp(lndRow ? 40 : 48));
        row.setPadding(dp(16), dp(lndRow ? 8 : 11), dp(16), dp(lndRow ? 8 : 11));
        row.setBackgroundColor(0x00000000);

        TextView t = text(title, Theme.txt(), 16);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = text(value, Theme.sub2(), 13);
            v.setPadding(dp(8), 0, 0, 0);
            // 右值不能无限长：早先长文件名把左边标题挤成 0 宽（标题看不见、那张卡还空出一大块）。
            // 最多占 58% 宽、两行、超出省略，标题永远留得住。
            int cap = (int) (getResources().getDisplayMetrics().widthPixels * 0.58f);
            v.setMaxWidth(cap);
            v.setMaxLines(2);
            v.setEllipsize(TextUtils.TruncateAt.END);
            v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.addView(v, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (act != null) {
            if (arrow) {
                TextView ar = text("\u203A", Theme.sub3(), 15);
                ar.setPadding(dp(8), 0, 0, 0);
                row.addView(ar);
            }
            row.setOnClickListener(v -> act.run());
            row.setClickable(true);
        } else if (value == null) {
            // 无值、不可点的纯标题行（分组说明用）
        }
        if (card.getChildCount() > 0) card.addView(hairline());
        card.addView(row);
        return row;
    }

    /**
     * 2.20.92 备份页一行：左边名称 + 一句说明（点这一行就备份），右边「N 份 ›」看已有的那一类。
     * 原来「备份电台」和「我的备份」两张卡把同样的三行名字各写一遍，用户看不出点哪边。
     */
    LinearLayout addBkRow(LinearLayout card, String title, String sub, String count,
                          Runnable backup, Runnable list) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(title, Theme.txt(), 16));
        TextView s2 = text(sub, Theme.sub2(), 12);
        s2.setPadding(0, dp(2), 0, 0);
        col.addView(s2);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean none = count.startsWith("还没有") || count.startsWith("暂时没有");
        TextView cnt = pillTag(count + "  \u203A", none ? Theme.sub2() : Theme.acc(),
                none ? Theme.grey() : Theme.rowOn());
        cnt.setTextSize(12);
        cnt.setPadding(dp(10), dp(5), dp(8), dp(5));
        cnt.setOnClickListener(v -> list.run());
        row.addView(cnt);
        row.setOnClickListener(v -> backup.run());
        // 2.23.36：长按这一行＝进「看已有的」那一层（删除都在那层：长按某一份 / 顶上多选）。
        // 以前这一行没绑长按，长按松手会被系统当成一次点击，直接开始备份——用户以为「长按能删」，其实是误触。
        row.setOnLongClickListener(v -> {
            say("删除在这一层：长按某一份就能删，顶上还能多选。");
            list.run();
            return true;
        });
        if (card.getChildCount() > 0) card.addView(hairline());
        card.addView(row);
        return row;
    }

    /** 危险行：整行居中红字，iOS 里删除就用这种。 */
    void addRowRed(LinearLayout card, String title, Runnable act) {
        TextView t = text(title, C_RED_TEXT, 16);
        t.setGravity(Gravity.CENTER);
        t.setMinimumHeight(dp(50));
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        if (act != null) t.setOnClickListener(v -> act.run());
        card.addView(t);
    }

    /** 带「!」说明的卡片：标题旁一个圆点，说明点开才看。 */
    LinearLayout cardH(String title, String help) { return cardH(title, help, false); }

    LinearLayout cardH(String title, String help, boolean danger) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Theme.card(), 12));
        boolean lnd = land();
        c.setPadding(dp(16), dp(12), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(16);
        c.setLayoutParams(lp);
        if (title != null) stepHead(c, title, help, danger);
        return c;
    }

    LinearLayout quadRow(Button a, Button b) {
        return quadRow(a, b, 0);
    }

    /** sz>0 时按这个字号排，0 = 按横竖屏自动（刷写页四宫格用）。 */
    LinearLayout quadRow(Button a, Button b, int sz) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boolean lnd = land();
        rlp.topMargin = dp(lnd ? 5 : 8);
        row.setLayoutParams(rlp);
        a.setTextSize(sz > 0 ? sz : (lnd ? 14 : 16));
        b.setTextSize(sz > 0 ? sz : (lnd ? 14 : 16));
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
        // 2.24.0：「只看失败」放第一颗 —— 出问题时用户只想看那几条，不想在两万行里翻
        TextView f = logToolBtn("只看失败");
        f.setOnClickListener(v -> showFailures());
        TextView a = logToolBtn("导出");
        a.setOnClickListener(v -> exportLogs());
        TextView b = logToolBtn("分享");
        b.setOnClickListener(v -> shareLogText());
        TextView d = logToolBtn("复制");
        d.setOnClickListener(v -> {
            String all = logBuf.toString();
            if (all.trim().isEmpty()) { toastLong("还没有日志"); return; }
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("DM32 日志", all));
            toastLong("整段日志已复制，可以去粘给别人");
        });
        TextView c = logToolBtn("清空");
        c.setOnClickListener(v -> {
            logBuf.setLength(0);
            logView.setText("");
            say("（屏幕上的日志已清空，文件里那份还在）");
        });
        TextView e = logToolBtn("收起 \u25BE");
        e.setOnClickListener(v -> {
            if (logOverlay != null) logOverlay.setVisibility(View.GONE);
            if (logScroll != null) logScroll.setVisibility(View.GONE);
            if (row != null) row.setVisibility(View.GONE);
            if (logHead != null) logHead.setText("看日志  \u25B8");
        });
        row.addView(f, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(d, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    // ---- 2.24.0：结构化事件（logs/events-*.jsonl）+「只看失败」 -----------------------------

    /** 一行 JSON 里取某个键的字符串值（键名带引号，值允许空）。取不到给 ""。 */
    static String evtGet(String line, String key) {
        String k = "\"" + key + "\":";
        int i = line.indexOf(k);
        if (i < 0) return "";
        i += k.length();
        if (i >= line.length()) return "";
        if (line.charAt(i) == '"') {
            int j = line.indexOf('"', i + 1);
            return j < 0 ? "" : line.substring(i + 1, j);
        }
        int j = i;
        while (j < line.length() && ",}".indexOf(line.charAt(j)) < 0) j++;
        return line.substring(i, j).trim();
    }

    /** 一行 JSON 去掉 t/kind 之后剩下的 kv，压成「sector=517 rc=-1」这样一行。 */
    static String evtRest(String line) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (true) {
            int q = line.indexOf("\":", i);
            if (q < 0) break;
            int s = line.lastIndexOf('"', q - 1);
            if (s < 0) break;
            String key = line.substring(s + 1, q);
            if (!"t".equals(key) && !"kind".equals(key)) {
                String v = evtGet(line, key);
                if (v.isEmpty() || "null".equals(v)) continue;
                // 键名去掉域前缀（why / ms / err 本来就短，不动），拼成一行
                if (b.length() > 0) b.append("  ");
                b.append(key).append('=').append(v);
            }
            i = q + 2;
        }
        return b.toString();
    }

    /** 事件时间只留 HH:mm:ss.SSS，一行别太宽（ISO 用 T 分隔，老日志用空格，两种都认）。 */
    static String evtClock(String line) {
        String t = evtGet(line, "t");
        int i = t.lastIndexOf('T');
        int j = t.lastIndexOf(' ');
        int k = Math.max(i, j);
        return k >= 0 && k + 1 < t.length() ? t.substring(k + 1) : t;
    }

    /** kind + why 说成人话：「读信道 超时」，认不出来的域原样给。 */
    static String evtLabel(String raw) {
        String kind = evtGet(raw, "kind");
        String why = evtGet(raw, "why");
        int k = kind.lastIndexOf('.');
        String dom = k > 0 ? kind.substring(0, k) : kind;
        String res = k > 0 ? kind.substring(k + 1) : "";
        String r;
        switch (res) {
            case "fail": r = "失败"; break;
            case "error": r = "出错"; break;
            case "timeout": r = "超时"; break;
            case "reject": r = "被拒"; break;
            case "start": r = "开始"; break;
            case "done": r = "完成"; break;
            default: r = res;
        }
        if ("line".equals(dom) || "task".equals(dom)) dom = why.isEmpty() ? "后台任务" : why;
        return dom + " " + r;
    }

    /**
     * 「只看失败」：把 logs/events-*.jsonl 里失败类事件挑出来，新的在前，最多 200 条。
     * 点一条看原始 JSON —— 贴到 issue 里作者能直接复现。
     */
    void showFailures() {
        bg(() -> {
            java.util.List<String[]> rows = new java.util.ArrayList<>();
            java.util.List<Runnable> taps = new java.util.ArrayList<>();
            int total = 0;
            File[] fs = Evt.files(logDir());
            for (File f : fs) {
                java.util.List<String> hit = new java.util.ArrayList<>();
                try (java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
                    String one;
                    while ((one = r.readLine()) != null) {
                        String kind = evtGet(one, "kind");
                        if (!Evt.isFailure(kind)) continue;
                        total++;
                        hit.add(one);
                    }
                } catch (Throwable ignored) { }
                for (int i = hit.size() - 1; i >= 0 && rows.size() < 200; i--) {
                    final String raw = hit.get(i);
                    String rest = evtRest(raw);
                    rows.add(new String[]{evtClock(raw) + "  " + evtLabel(raw)
                            + (rest.isEmpty() ? "" : "  ·  " + rest)});
                    taps.add(() -> evtSheet(raw));
                }
                if (rows.size() >= 200) break;
            }
            final int n = total;
            final String sub = n == 0 ? "还没有失败事件 —— 这其实是好事"
                    : "共 " + n + " 条失败" + (n > rows.size() ? "，只列最近 " + rows.size() + " 条" : "");
            final java.util.List<String[]> rr = rows;
            final java.util.List<Runnable> tt = taps;
            ui(() -> {
                if (rr.isEmpty()) { toastLong(sub + "（读/写一次，事件就记在 logs/events-*.jsonl）"); return; }
                openListPage("失败事件", sub, rr, tt, null);
            });
        });
    }

    /** 点一条失败事件：原始 JSON + 一键复制（贴群里 / 贴 issue 都能直接复现）。 */
    void evtSheet(String raw) {
        themed()
                .setTitle("这条失败事件")
                .setMessage(raw)
                .setPositiveButton("复制", (dd, ww) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("DM32 事件", raw));
                    toastLong("已复制");
                })
                .setNegativeButton("知道了", null)
                .show();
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
            // 事件日志也在这个目录里，跟着一起导出；先按 50 份 / 50 MB 清一遍，别把 Download 塞满
            Evt.tidy(logDir(), 50, 50L * 1024 * 1024);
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
                        last = savePublicTo(DM_LOG, f.getName(), d);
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

    @Override public void say(String raw) {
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
        // 2.32.1：onCreate 前半段 logView 还是 null（loadKind 之类会先 say 一句），
        // 这里不拦就是开机 NPE 闪退。日志本身已经进了 logBuf 与队列，界面起来后第一次刷新会补上。
        if (logView == null) {
            synchronized (logLock) { logPending = false; }
            return;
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
                Evt.log(logDir(), "task.fail", "err", String.valueOf(t));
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

    /** 拿闸（不排队）：线在忙就只说一句，不开第二条线程。 */
    boolean lineTake(String why) {
        synchronized (lineGate) {
            if (lineOwner != null) {
                say("正在" + lineOwner + "，这条没排上 —— 等它做完再点一次。两条任务一起用这根线，帧一定串。");
                return false;
            }
            lineOwner = why;
            return true;
        }
    }

    void lineGive() { synchronized (lineGate) { lineOwner = null; } busyHide(); }

    /** 一条独占写频线的活：跑、记事件、交闸。事件记在 logs/events-*.jsonl（日志页「只看失败」用）。 */
    void runLineJob(String why, Runnable r) {
        final long t0 = System.currentTimeMillis();
        Evt.log(logDir(), "line.start", "why", why);
        try {
            r.run();
            Evt.log(logDir(), "line.done", "why", why, "ms", System.currentTimeMillis() - t0);
        } catch (Throwable t) {
            Evt.log(logDir(), "line.fail", "why", why,
                    "ms", System.currentTimeMillis() - t0, "err", String.valueOf(t));
            say("出错：" + t);
        } finally {
            lineGive();
            if (!HOME_JOB.equals(why)) scheduleHome();   // 读完 4 秒没人再点，就把电台放回信道页
        }
    }

    /**
     * 碰电台的活一律从这里起：拿不到闸就提示一句、不建线程。
     *
     * 2.24.0 试过「自动排队」，真机上撞了墙：所有按钮都是「点的时候就把 port 抓成局部变量」再交进来，
     * 前一条做完会把串口关掉，排队那条拿着已经关掉的 Port 开工，一律「写串口失败：Connection closed」。
     * 要真排队，得先把 Port 的获取挪进任务内部（属于 RadioState / 接线那一步），这里先保持「说一句」，
     * 但把话说明白：这条没排上。
     */
    @Override public void bgLine(String why, Runnable r) {
        homeToken++;                       // 又有人点了：把「4 秒后收尾」作废，让这条活自己收尾
        if (!lineTake(why)) {
            toastLong("线上正忙，这条没排上；等它做完再点一次");
            return;
        }
        busyShow(busyLabel(why));
        new Thread(() -> runLineJob(why, r), "line-" + why).start();
    }

    // ------------------------------------------------------------ Host（页面只用得到的这几件）
    // 拆页第一阶段：页面以后只认这一层，不认 MainActivity。现有同名同签的（say / bgLine /
    // busyShow / busyProg / busyHide）直接就是实现，这里只补缺的几个。

    /** 不占线的后台活，带一句 why 落日志（现有 bg(Runnable) 加个名字）。 */
    @Override public void bg(String why, Runnable r) {
        say("· " + why);
        bg(r);
    }

    @Override public Activity act() { return this; }

    @Override public void gotoPage(int i) { showTabFrom(i, tab); }

    @Override public void openListPage(String title, String sub, List<String[]> rows,
                                      List<Runnable> taps, Runnable onBack) {
        openListPage(title, sub, rows, taps, null, false, null, onBack);
    }

    /** 一句人话：这次后台在干什么（顶栏那条提示用的）。 */
    static String busyLabel(String why) {
        if (why == null || why.isEmpty()) return "正在和电台通信……";
        switch (why) {
            case "读写电台": return "正在和电台通信（读/写数据）……";
            case "自检": return "正在跑离线自检（不碰电台、不动线）……";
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
    @Override public void busyShow(String s) {
        if (busyBar == null) return;
        runOnUiThread(() -> {
            if (busyBar == null) return;
            if (s != null && busyText != null) busyText.setText(s);
            if (busySpin != null && !busySpin.isIndeterminate()) busySpin.setIndeterminate(true);
            if (busyPct != null) busyPct.setVisibility(View.GONE);
            if (busyBar.getVisibility() != View.VISIBLE) busyBar.setVisibility(View.VISIBLE);
        });
    }

    void busyStep(String s) {
        if (s == null) return;
        runOnUiThread(() -> {
            if (busyText != null && busyBar != null && busyBar.getVisibility() == View.VISIBLE) busyText.setText(s);
            // 说「第 N / M 条」这种没百分数的，圈回到转圈
            if (busySpin != null && !busySpin.isIndeterminate()) busySpin.setIndeterminate(true);
            if (busyPct != null) busyPct.setVisibility(View.GONE);
        });
    }

    /** 2.23.24：带百分比的进度 —— 转圈变进度圈，右侧多一个「37%」。 */
    @Override public void busyProg(String s, int done, int max) {
        if (max <= 0) { busyStep(s); return; }
        if (done < 0) done = 0;
        if (done > max) done = max;
        final int d = done, m = max;
        runOnUiThread(() -> {
            if (busyBar == null) return;
            if (busyBar.getVisibility() != View.VISIBLE) busyBar.setVisibility(View.VISIBLE);
            if (busyText != null && s != null) busyText.setText(s);
            if (busySpin != null) {
                if (busySpin.isIndeterminate()) {
                    busySpin.setIndeterminate(false);
                    busySpin.setMax(100);
                }
                busySpin.setProgress(Math.round(d * 100f / m));
                busySpin.setVisibility(View.VISIBLE);
            }
            if (busyPct != null) {
                busyPct.setVisibility(View.VISIBLE);
                busyPct.setText(Math.round(d * 100f / m) + "%");
            }
        });
    }

    @Override public void busyHide() {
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
        lockPage();                       // 首页一屏装完，锁死不滚
        final boolean wired = port != null;
        final boolean known = radioMode != null;
        final boolean loop = wired && !known && linkLoop;
        final boolean good = known && wired && !loop;

        // ---- 状态卡：三行，靠一个胶囊说结论，卡片本身不变色
        LinearLayout st = listCard();
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        r1.setMinimumHeight(dp(land() ? 40 : 48));
        r1.setPadding(dp(16), dp(land() ? 8 : 11), dp(16), dp(land() ? 8 : 11));
        r1.addView(text("电台状态", Theme.txt(), 16), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 结论只在这个位置说一次（页头那颗胶囊已经下移到这里）
        if (status != null) {
            if (status.getParent() instanceof ViewGroup) ((ViewGroup) status.getParent()).removeView(status);
            r1.addView(status);
        }
        refreshStatus();
        st.addView(r1);
        st.addView(hairline());

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        r2.setMinimumHeight(dp(land() ? 40 : 48));
        r2.setPadding(dp(16), dp(land() ? 8 : 11), dp(16), dp(land() ? 8 : 11));
        r2.addView(text("现在装的", Theme.txt(), 16), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView fw = text(fwShort(), Theme.sub2(), 13);
        fwNowView = fw;
        r2.addView(fw);
        st.addView(r2);
        st.addView(hairline());

        addRow(st, "写频线", !wired ? "没连上" : loop ? "回环" : "已连上", null);

        if (chipUid != null && chipUid.length() > 8) {
            addRow(st, "芯片 UID", chipUid, null);
        }
        if ("更新模式".equals(radioMode)) {
            addRow(st, "电台在更新模式", "去刷写页", () -> showTab(1));
        }
        // ---- 唯一主操作：读固件
        // 主按钮用这套皮肤的主强调色（跟 PC 一样实心一坨，不再是灰底）
        Button read = bigButton(known ? "重读一次固件" : "读固件 · 约 1~3 秒",
                Theme.acc(), v -> bgLine("识别电台", () -> {
            Port p = cable();
            TextView out = fwNowView;
            if (p == null) {
                if (out != null) out.post(() -> out.setText("写频线还没通"));
                return;
            }
            if (out != null) out.post(() -> out.setText("正在读……"));
            identify(out);
        }));
        // ---- 四个入口：2×2 方块，按剩余高度拉伸，把底部空白吃掉
        LinearLayout tiles = homeTiles();

        // ---- 最近：两条记录收尾，紧贴页签，页面不再往下空一截
        LinearLayout recent = listCard();
        addRow(recent, "上次备份", bkFlashAt > 0
                ? hhmm(bkFlashAt) + (bkGone() ? " · 文件不在了" : "") : "还没存过", null);
        addRow(recent, "上次刷入", lastFlash != null
                ? Firmware.pretty(lastFlash.length) + " · " + Firmware.sha256(lastFlash).substring(0, 8)
                : "这次启动还没刷过", null);

        if (land()) {
            // 横屏：左边一列「状态 → 读固件 → 最近」，右边整块 2×2 入口，一屏装完不用滚
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.addView(st);
            left.addView(read);
            left.addView(new View(this), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));   // 把「最近」压到底
            left.addView(recent);
            LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lpL.rightMargin = dp(10);
            row.addView(left, lpL);
            LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            row.addView(tiles, lpR);
            body.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            body.addView(st);
            body.addView(read);
            body.addView(tiles);
            body.addView(recent);
        }

        // 认到了族、但还没读到具体版本：后台补读一次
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

    /**
     * 首页 2×2 入口方块：图标 + 标题 + 一行说明，全部居中。
     * 高度按剩余空间分配（body 已经 fillViewport），所以一屏刚好填满、不用滚。
     * 图标是 Canvas 画的（Ic），不用图片资源，任何分辨率都不糊。
     */
    LinearLayout homeTiles() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bp.bottomMargin = dp(land() ? 8 : 12);
        box.setLayoutParams(bp);

        String[][] cell = {
                {"固件刷写", "挑一份刷进去"},
                {"备份与还原", bkFlashAt > 0 ? "上次 " + hhmm(bkFlashAt) : "还没存过"},
                {"信道与联系人", "读 / 改 / 写回"},
                {"卫星星历", "拉星历 · 写进去"},
        };
        Runnable[] go = {
                () -> showTab(1), () -> showTab(4), () -> showTab(6), () -> showTab(3),
        };
        for (int rowI = 0; rowI < 2; rowI++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (rowI == 0) lp.bottomMargin = dp(land() ? 8 : 12);
            line.setLayoutParams(lp);
            for (int colI = 0; colI < 2; colI++) {
                final int k = rowI * 2 + colI;
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(round(Theme.card(), 16));
                tile.setPadding(dp(14), dp(land() ? 8 : 14), dp(14), dp(land() ? 8 : 14));
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (colI == 0) tp.rightMargin = dp(6); else tp.leftMargin = dp(6);
                tile.setLayoutParams(tp);

                LinearLayout ib = iconBox(k);
                final int ibSz = dp(land() ? 38 : 46);
                tile.addView(ib, new LinearLayout.LayoutParams(ibSz, ibSz));

                TextView n = text(cell[k][0], Theme.txt(), land() ? 16 : 17);
                n.setTypeface(Typeface.DEFAULT_BOLD);
                n.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                np.topMargin = dp(land() ? 6 : 10);
                tile.addView(n, np);

                TextView sub = text(cell[k][1], Theme.sub2(), land() ? 11 : 12);
                sub.setGravity(Gravity.CENTER);
                sub.setSingleLine(true);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sp.topMargin = dp(4);
                tile.addView(sub, sp);

                tile.setOnClickListener(v -> go[k].run());
                line.addView(tile);
            }
            box.addView(line);
        }
        return box;
    }

    /** 图标底座：46dp 淡色圆角方块，里面是 26dp 的线条图标。 */
    LinearLayout iconBox(int kind) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        final int a = Theme.acc();
        int tint = Color.argb(26, Color.red(a), Color.green(a), Color.blue(a));
        b.setBackground(round(tint, 13));
        final int ic = dp(land() ? 22 : 26);
        b.addView(new Ic(this, kind), new LinearLayout.LayoutParams(ic, ic));
        return b;
    }

    /** 首页四个线性图标：1.8dp 描边、圆头端点，按 24×24 的网格缩放。 */
    static class Ic extends android.view.View {
        final int kind;
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

        Ic(Context c, int k) {
            super(c);
            kind = k;
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setColor(Theme.acc());
        }

        Ic tint(int c) {
            pen.setColor(c);
            return this;
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h) / 24f;
            cv.save();
            cv.translate((w - 24 * s) / 2f, (h - 24 * s) / 2f);
            cv.scale(s, s);
            pen.setStrokeWidth(1.8f / s * (s > 0 ? 1f : 1f));
            pen.setStrokeWidth(1.8f);
            Path p = new Path();
            if (kind == 0) {                    // 刷写：箭头落进芯片
                p.moveTo(12, 3.2f); p.lineTo(12, 10.6f);
                p.moveTo(8.6f, 7.4f); p.lineTo(12, 10.8f); p.lineTo(15.4f, 7.4f);
                cv.drawPath(p, pen);
                cv.drawRoundRect(new RectF(4.6f, 13.6f, 19.4f, 20.2f), 2.2f, 2.2f, pen);
            } else if (kind == 1) {             // 备份：循环箭头 + 勾
                RectF o = new RectF(4f, 4f, 20f, 20f);
                cv.drawArc(o, -70f, 300f, false, pen);
                p.moveTo(17.4f, 2.6f); p.lineTo(20f, 5.4f); p.lineTo(17.2f, 8.2f);
                cv.drawPath(p, pen);
                p.reset();
                p.moveTo(9.4f, 12.2f); p.lineTo(11.4f, 14.2f); p.lineTo(15f, 10.4f);
                cv.drawPath(p, pen);
            } else if (kind == 2) {             // 信道：圆点 + 横线
                float[] ys = {6.6f, 12f, 17.4f};
                float[] xe = {17.8f, 19.8f, 16.8f};
                for (int i = 0; i < 3; i++) {
                    cv.drawCircle(6.8f, ys[i], 1.5f, pen);
                    p.reset();
                    p.moveTo(10.6f, ys[i]); p.lineTo(xe[i], ys[i]);
                    cv.drawPath(p, pen);
                }
            } else if (kind == 3) {             // 卫星：本体 + 轨道
                cv.drawCircle(12f, 12f, 2.8f, pen);
                cv.save();
                cv.rotate(-28f, 12f, 12f);
                cv.drawOval(new RectF(3f, 7.6f, 21f, 16.4f), pen);
                cv.restore();
                cv.drawCircle(19.6f, 4.8f, 1.3f, pen);
            } else {                            // 齿轮（页头右上，进高级）
                cv.drawCircle(12f, 12f, 7.2f, pen);
                cv.drawCircle(12f, 12f, 3.0f, pen);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45);
                    float x1 = (float) (12 + Math.cos(a) * 7.2), y1 = (float) (12 + Math.sin(a) * 7.2);
                    float x2 = (float) (12 + Math.cos(a) * 9.5), y2 = (float) (12 + Math.sin(a) * 9.5);
                    p.reset();
                    p.moveTo(x1, y1);
                    p.lineTo(x2, y2);
                    cv.drawPath(p, pen);
                }
            }
            cv.restore();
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

    /** 高级页：只放两件事 —— 外观，和一张「排查与工具」的入口卡。 */
    /**
     * 高级页（2.20.67）：跟刷写页一样一屏到底、锁死不滚。
     * 原来四张卡各带一段长说明，一屏放不下；现在说明留在弹层/二级页里，这里只留「一行一个入口」。
     */
    void tabAdvanced() {
        LinearLayout ap = listCardS("外观");
        greyRow(ap, "换外观", Theme.label(), this::appearanceSheet);
        body.addView(ap);

        LinearLayout db = listCardS("调试");
        greyRow(db, "调试模式", dbgOn ? "已打开" : "关闭", () -> setDbg(!dbgOn));
        if (dbgOn) greyRow(db, "看日志", "过程都记在里面", this::openLogPanel);
        body.addView(db);

        LinearLayout tools = listCardS("排查与工具");
        greyRow(tools, "识别与排查", "三条链路", () -> advSub(5, "识别与排查", this::tabIdentify));
        greyRow(tools, "退出编程界面 / 重启电台", "CPS 屏卡住时",
                () -> advSub(5, "退出编程界面", () -> body.addView(cpsExitCard())));
        greyRow(tools, "CPS 探测", "肯不肯聊", () -> advSub(5, "CPS 探测", () -> body.addView(cpsProbeCard())));
        greyRow(tools, "离线自检", "不用电台", () -> advSub(5, "离线自检", this::tabSelfTest));
        greyRow(tools, "内置固件清单", "原厂那份", () -> advSub(5, "内置固件清单", this::manifestCard));
        // 2.20.92：从「备份与还原」挪过来 —— 这是整理文件，不备份也不写回，跟备份页没关系
        greyRow(tools, "整理旧文件到各格", "选一次 DM32 文件夹", this::askTidyOld);
        greyRow(tools, "更新模式听诊", "只听不发",
                () -> advSub(5, "更新模式听诊", () -> body.addView(listenDiagCard())));
        body.addView(tools);

        LinearLayout ab = listCardS(null);
        greyRow(ab, "关于 · 查更新", "v" + verName() + " · GPL-3.0", this::openAbout);
        body.addView(ab);

        TextView foot = text("作者 BD7MSL · 认电台、读码表、刷写都在手机和电台之间完成，不上传任何设备数据。",
                Theme.sub2(), 12);
        foot.setLineSpacing(dp(3), 1f);
        foot.setPadding(dp(8), dp(2), dp(8), dp(0));
        body.addView(foot);

        // 这一页也锁死不滚：八行按一屏排好了
        if (pageScroll != null) {
            pageScroll.lock = true;
            pageScroll.setVerticalScrollBarEnabled(false);
        }
    }

    /** 开关调试模式：运行时直接挂/摘底部日志条，不重启。 */
    void setDbg(boolean on) {
        dbgOn = on;
        getSharedPreferences("dm32", MODE_PRIVATE).edit()
                .putBoolean("dbg", on).putInt("openTab", 5).apply();
        toastLong(on ? "调试模式已打开：底部出现「看日志」" : "调试模式已关闭：底部不再显示日志");
        recreate();          // 日志条是在建界面时挂上去的，重建一次最干净
    }

    /** 二级页：顶上一条「← 返回高级」，下面铺原来的内容，返回就重画高级页。 */
    void advSub(Runnable build) {
        advSub(5, null, build);
    }

    /** 二级页：从哪一页进来就退回哪一页（刷写页进来的退刷写页）。 */
    void advSub(int home, Runnable build) {
        advSub(home, null, build);
    }

    /**
     * 二级页（压在当前页之上）：返回只走页头那一个「\u2039 Xxx」，页里不再单放一行返回。
     * name 给了就把页头标题换成这一页自己的名字。
     */
    void advSub(int home, String name, Runnable build) {
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        subBack = true;
        subHome = home;
        identifyShown = false;          // 2.20.68：二级页先当不是识别页，tabIdentify 自己再置 true
        // 2.20.68 修：刷写页/高级页是锁死不滚的，二级页要能滚，否则长内容（识别与排查、字库、地图）被截在屏外
        if (pageScroll != null) {
            pageScroll.lock = false;
            pageScroll.setVerticalScrollBarEnabled(true);
        }
        if (title != null && name != null) title.setText(name);
        if (backBtn != null) {
            backBtn.setVisibility(View.VISIBLE);
            backBtn.setText("\u2039 " + backName());
        }
        build.run();
    }

    /**
     * 听诊：一个字节都不发，只看电台在什么时候说话。
     * 用来回答「开机没回、关机才回」这种疑问 —— 把整段时间线上到底来了什么，按毫秒记下来。
     */
    LinearLayout listenDiagCard() {
        LinearLayout c = cardH("更新模式听诊 · 只听不发",
                "这一页 90 秒内一个字节都不发，纯听。用来确认电台到底在哪一刻说话：\n"
                + "· 按住 PTT+SK1 开机 → 有没有 02 24 00 03；\n"
                + "· 关机 → 又说了什么。\n"
                + "听到什么都按毫秒记进日志（高级 → 看日志 / 顶上看日志），一句判断都不加。");
        c.addView(button("开始听 90 秒（别动电台以外的键）  \u203A", v -> {
            say("听诊开始：90 秒只听不发，现在按提示操作电台");
            bgLine("听诊", () -> {
                Port p = null;
                try {
                    p = cable();
                    if (p == null) { say("线没通：写频线插到底再点一次"); return; }
                    long end = System.currentTimeMillis() + 90000L;
                    int total = 0;
                    while (System.currentTimeMillis() < end && !cancel) {
                        byte[] b = p.readExact(64, 50);
                        if (b.length > 0) {
                            total += b.length;
                            say("听到 " + b.length + " 字节：" + RomLoader.hex(b));
                        }
                    }
                    say("听诊结束：90 秒共收到 " + total + " 字节" + (total == 0 ? "（电台一直没说话）" : ""));
                } catch (Throwable t) {
                    say("听诊中断：" + t);
                } finally {
                    try { closePort(); } catch (Throwable ignored) { }
                }
            });
        }));
        return c;
    }

    /** 收尾：读/写结束以后电台还停在 CPS 屏，这里一键把它送回正常界面。 */
    LinearLayout cpsExitCard() {
        LinearLayout c = cardH("让电台退回正常界面",
                "读或写结束以后，电台屏幕有时还停在「CPS / Reading / Writing / PC 连接」这类画面上，"
                + "这时候它不能收发。这一颗按顺序做两件事：\n"
                + "· 'C' 5 关掉 CPS 屏——固件要静默 2 秒才真的关，所以这里会等够再放手；\n"
                + "· 'C' 6 0 让它存设置并重启（OpenDMR / RadioFoundry 及各家 fork 都认这条）。\n"
                + "还是没有反应：按一下电台任意键，或者关机再开。信道数据早就存好了，这一步只影响屏幕。");
        CheckBox auto = check("读写完自动让电台回正常界面（默认开）", autoRebootOn());
        auto.setPadding(0, dp(8), 0, 0);
        auto.setOnCheckedChangeListener((b, on) -> setAutoReboot(on));
        c.addView(auto);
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

    /** 外观：上半是皮肤（整套换），下半是白天/夜晚（只对「跟外观」那套生效）。 */
    void appearanceSheet() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("跟外观 · 白天 / 夜晚", "不锁定某套：系统亮着走「海洋」，系统暗着走「暗夜」。",
                Theme.skin == 0 ? C_BLUE : C_GREY, () -> setSkin(0)));
        // 1~10 = PC 版那 10 套预设，色值与圆角逐项一致
        items.add(new MenuItem("默认", "蓝灰底 + 宝蓝强调，PC 的第一套。", C_GREY, () -> setSkin(1)));
        items.add(new MenuItem("海洋", "浅蓝灰底 + 青蓝强调，PC 的默认那套。", C_GREY, () -> setSkin(2)));
        items.add(new MenuItem("森林", "淡绿底 + 深绿强调，白天看最舒服。", C_GREY, () -> setSkin(3)));
        items.add(new MenuItem("暗夜", "近黑蓝底 + 淡紫蓝强调，夜里首选。", C_GREY, () -> setSkin(4)));
        items.add(new MenuItem("日落", "暖米底 + 橙强调。", C_GREY, () -> setSkin(5)));
        items.add(new MenuItem("高对比", "纯白底 + 纯黑字，太阳底下看得清。", C_GREY, () -> setSkin(6)));
        items.add(new MenuItem("石墨", "深灰底 + 青色强调，像工业面板。", C_GREY, () -> setSkin(7)));
        items.add(new MenuItem("樱花", "粉调底 + 玫红强调。", C_GREY, () -> setSkin(8)));
        items.add(new MenuItem("终端", "黑底 + 荧光绿，圆角收到最小。", C_GREY, () -> setSkin(9)));
        items.add(new MenuItem("琥珀", "米黄底 + 棕橙强调。", C_GREY, () -> setSkin(10)));
        items.add(new MenuItem("白天", "只对「跟外观」生效：白底黑字，太阳底下看得清。", C_GREY, () -> setTheme(Theme.LIGHT)));
        items.add(new MenuItem("夜晚", "只对「跟外观」生效：黑底白字，晚上不刺眼。", C_GREY, () -> setTheme(Theme.DARK)));
        menuSheet("外观与皮肤",
                "现在：皮肤「" + Theme.skinLabel() + "」· 外观「" + Theme.label() + "」。\n"
                        + "皮肤和白天/夜晚是两回事：皮肤一选就整套盖掉外面的白天/夜晚，选「跟外观」才按下面那两种走。\n"
                        + "选过的会记住，下次打开还是这套。", items);
    }

    void tabIdentify() {
        identifyShown = true;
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
                + "④ 再按住 PTT+SK1 开机（绿 LED 亮、屏幕全黑就松手；有的机器普通开机也会打招呼，不按也行）\n"
                + "⑤ 屏幕黑 —— 这才对，ROM 已经接管，进度条会自己走\n\n"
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
                chKind = 3; nameCodecFollow(); ofKind = OpenFw.KIND_RF;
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
                chKind = 3; nameCodecFollow();
                say("调试链路在答，是 RadioFoundry 系" + (rf.isEmpty() ? "" : "：" + rf.replace('\n', ' ')));
                StringBuilder log = new StringBuilder();
                int base = RadioFoundry.detectBase(p, log);
                if (log.length() > 0) say(log.toString().trim());
                say("码表基址 0x" + Integer.toHexString(base) + "（DM-32UV 应该是 0x700000）");
                ofKind = OpenFw.KIND_RF;
                ofBase = base;
                java.util.List<OpenFw.Ch> list = OpenFw.list(p, ofKind, ofBase,
                        (d, tot) -> {
                            busyProg("正在读取信道  " + d + " / " + tot + " 条", d, tot);
                            if (d % 8 == 0 || d == tot) say("  信道 " + d + "/" + tot);
                        });
                fwNow = "RadioFoundry 系" + (rf == null || rf.trim().isEmpty() ? "" : " · " + oneLine(rf, 40));
                ofList = list;
                ofListKind = ofKind; ofListBase = ofBase;
                chDelList.clear();
                say("读出 " + list.size() + " 条信道" + nameRecodeTip(list));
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
            chKind = 3; nameCodecFollow(); ofKind = OpenFw.KIND_RF;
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
            chKind = 1; nameCodecFollow(); ofKind = OpenFw.KIND_OPENDMR;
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
     * 2.23.15：功能门禁别认「还没识别」。
     * 开机后 / 拔插线后 radioMode 是空的，这一刻点任何要族名的功能都会被当成「这一族不支持」，
     * 明明插着是对的固件却被拒——所以门禁这里先现场问一趟，问出来再判。只在后台线程调。
     */
    int famKindLive(Port p) {
        int fk = famKind();
        if (fk >= 0 || p == null) return fk;
        say("这台还没识别，先问一下电台是哪一族…");
        try {
            probeFamily(p);
        } catch (Throwable t) {
            say("现场识别没成：" + em(t));
        }
        return famKind();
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
                chKind = 2; nameCodecFollow(); ofBase = 0;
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
                chKind = 3; nameCodecFollow(); ofKind = OpenFw.KIND_RF;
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
                chKind = 0; nameCodecFollow(); ofBase = 0;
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
        } else if (port == null) {
            note = "写频线没连上";
            color = Theme.warn();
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
            if (fwNowView != null) fwNowView.setText(fwShort());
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

    /**
     * 刷写页（2.20.61 重排）：一屏一条主线，只留一个主按钮。
     * 连接状态一行 → 要刷的那一份 + 主按钮 + 状态 → 刷完补几样 → 刷坏了怎么办 → 上次刷入。
     * 蓝 = 会执行、灰 = 只是进去；「备份与还原」整卡搬回首页，这里只在「刷坏了」留一个能跳的入口。
     */
    void tabFlash() {
        Firmware.Entry cur = picked != null ? null : Firmware.byId(selFw);
        String target = picked != null ? pickedName : (cur == null ? null : cur.name);
        boolean um = radioMode != null && radioMode.contains("更新模式");
        final boolean wired = port != null;
        final boolean known = radioMode != null;
        Firmware.Ident idSel = picked != null ? Firmware.identify(picked) : Firmware.identOfCatalog(selFw);

        // ---------- 第一行：连接状态（没插线就一句话说清，不铺垫、不抽块）
        LinearLayout stCard = listCard();
        LinearLayout sr = new LinearLayout(this);
        sr.setOrientation(LinearLayout.HORIZONTAL);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.setMinimumHeight(dp(48));
        sr.setPadding(dp(16), dp(11), dp(16), dp(11));
        View dot = new View(this);
        dot.setBackground(oval(known && wired ? C_GREEN : 0xFFFF9500));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(9);
        sr.addView(dot, dlp);
        String line = !wired ? "写频线没连上，插上才能刷"
                : um ? "电台在更新模式，可以直接写"
                : known ? "写频线已连上，可以刷"
                : "线连上了，电台还没应";
        sr.addView(text(line, Theme.txt(), 14), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sr.addView(text(known ? radioMode : "电台 未识别", Theme.sub2(), 12));
        stCard.addView(sr);
        ((LinearLayout.LayoutParams) stCard.getLayoutParams()).bottomMargin = dp(12);
        body.addView(stCard);

        // ---------- 要刷的固件：灰底块（是谁 / 走哪条）+ 唯一主按钮 + 状态
        LinearLayout main = listCard();
        LinearLayout kb = new LinearLayout(this);
        kb.setOrientation(LinearLayout.VERTICAL);
        kb.setBackground(round(Theme.inner(), 10));
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        klp.leftMargin = dp(14);
        klp.rightMargin = dp(14);
        klp.topMargin = dp(12);
        kb.setLayoutParams(klp);
        kb.setPadding(dp(12), dp(11), dp(12), dp(11));
        TextView kb1 = text(target == null ? "还没选固件" : shortName(target, 26), Theme.txt(), 15);
        kb1.setTypeface(Typeface.DEFAULT_BOLD);
        kb.addView(kb1);
        String kb2;
        if (target == null) {
            kb2 = "三类来源：官方原厂 / 开源（HK6B、RadioFoundry、WaveX）/ 中文优化版";
        } else {
            String route;
            if (um) route = "已在更新模式 · 整片写入 · 约 1 分钟";
            else if (radioMode == null) route = "还没认电台 · 点了自动判断走哪条";
            else if (cur != null && cur.asset != null) route = "内置原厂 · 点了自动等你进更新模式";
            else if (picked != null && !hasLoader(picked)) route = "这份没带在线升级 · 点了自动等你进更新模式";
            else route = "走在线升级 · 不用关机";
            kb2 = (idSel == null ? "" : idSel.label + " · ") + route;
        }
        TextView kb2v = text(kb2, Theme.sub2(), 12);
        kb2v.setPadding(0, dp(4), 0, 0);
        kb.addView(kb2v);
        main.addView(kb);

        final boolean ready = target != null;
        Button go = bigButton(ready ? "开始刷入" : "选固件", ready ? C_RED : C_BLUE, v -> {
            if (!ready) {
                pickFirmwareSheet();
                return;
            }
            if (picked == null && Firmware.byId(selFw) == null) {
                say("还没选固件：点「选固件」挑一份");
                pickFirmwareSheet();
                return;
            }
            askBackupThen(this::confirmOneClick);
        });
        LinearLayout.LayoutParams glp = (LinearLayout.LayoutParams) go.getLayoutParams();
        glp.leftMargin = dp(14);
        glp.rightMargin = dp(14);
        glp.topMargin = dp(12);
        main.addView(go);

        // 2.27.2：选好了才发现想换一家——以前只能回首页再来一遍。
        // 做成跟「开始刷入」一模一样的大按钮（同宽同高同字号，只换配色区分主次），不再是一行小字。
        if (ready) {
            // 2.28.0：跟上面「开始刷入」同一款大按钮（同宽、同高、同字号、同圆角），只换配色分主次——
            // 以前是一行小字，选好固件后想换一家得回首页。
            Button sw = bigButton("换一份固件", C_BLUE, v -> pickFirmwareSheet());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = dp(14);
            slp.rightMargin = dp(14);
            slp.topMargin = dp(8);
            sw.setLayoutParams(slp);
            main.addView(sw);
        }

        // 底稿状态：没存的两项标红，点一下就进备份页（不用自己去找）
        boolean bp = progOk(), bf = flashOk();
        String progTxt = bp ? hhmm(bkProgAt) + " ✓"
                : bkProgAt > 0 ? "文件不在了"
                : area5No ? "这台不给读"
                : flashNoRead ? "还没存（走慢通道）" : "还没存";
        String flashTxt = bf ? hhmm(bkFlashAt) + " ✓"
                : bkFlashAt > 0 ? "文件不在了"
                : flashNoRead ? "还没存（走慢通道）" : "还没存";
        boolean okAll = hasBase();
        String bkLine = "底稿 程序区 " + progTxt + " · 整片 " + flashTxt;
        TextView bkv = text(okAll ? bkLine : bkLine + " · 去备份", okAll ? Theme.sub2() : Theme.red(), 12);
        bkv.setPadding(dp(16), dp(9), dp(16), dp(2));
        bkv.setOnClickListener(x -> showTabFrom(4, 1));
        main.addView(bkv);

        // 在线清单的状态行：不是入口，只说明「清单新鲜不新鲜」；点一下重取
        TextView rv = text(rmanLoading ? "正在取最新版本…"
                        : rmanNote.isEmpty() ? "在线清单还没取" : rmanNote,
                Theme.sub2(), 12);
        rv.setPadding(dp(16), dp(3), dp(16), dp(6));
        rv.setOnClickListener(v -> {
            rmanAt = 0;
            Remote.resetGithubBlock();   // 点了就是要最新的：给 GitHub 一次重来的机会
            onlineRefresh();
            body.postDelayed(this::refreshFlash, 2500);
        });
        rmanRowVal = rv;
        main.addView(rv);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        blp.leftMargin = dp(14);
        blp.rightMargin = dp(14);
        blp.topMargin = dp(10);
        bar.setLayoutParams(blp);
        main.addView(bar);
        hint = text("", Theme.ok(), 14);
        hint.setPadding(dp(16), dp(6), dp(16), dp(4));
        // 没话说时不许占位：空字符串也有一行高，主卡底下会空出 30dp（2.20.62 修）
        hint.setVisibility(View.GONE);
        hint.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                hint.setVisibility(s == null || s.length() == 0 ? View.GONE : View.VISIBLE);
            }
        });
        main.addView(hint);

        // 选了刷不了的在线、本机又有一份带 loader 的：给一条换路（灰块，不抢主按钮）
        final File mk = picked == null && !um && radioMode != null ? bestMarkedLocal() : null;
        if (mk != null) {
            greyRow(main, "改用 " + shortName(mk.getName(), 22), "本机", () -> bg(() -> {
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
            }));
        }
        // 没有在线通道就说在这一页，别等点了才弹「刷不了」
        if (radioMode != null && !radioMode.contains("OpenDMR") && !radioMode.contains("更新模式")) {
            TextView noOn = text("没有在线升级通道 · 只能进更新模式刷", Theme.warn(), 12);
            noOn.setPadding(dp(16), dp(6), dp(16), dp(8));
            main.addView(noOn);
        }
        main.setPadding(0, 0, 0, dp(6));
        ((LinearLayout.LayoutParams) main.getLayoutParams()).bottomMargin = dp(12);
        body.addView(main);

        // ---------- 刷完补几样：按「选中的固件」是哪一族给，不按电台回话猜
        // 这几家各缺各的：OpenDMR 缺字库、dm32-zh 缺中文点阵和开机图、HK6B 缺外挂字库和离线地图；
        // 射频树上的纯构建（RadioFoundry / NXDN / Mayhem）和 WaveX 刷完什么都不用补。
        String famKey = idSel != null ? idSel.key : "";
        if (famKey == null || famKey.isEmpty()) {
            if (isMayhem()) famKey = "mayhem";
            else if (famKind() == 1) famKey = "opendmr";
            else if (famKind() == 2) famKey = "wavex";
            else if (famKind() == 3) famKey = "radiofoundry";
            else if (famKind() == 0) famKey = "stock";
        }
        boolean isHk = "hk6b".equals(famKey);
        boolean isOd = "opendmr".equals(famKey);
        boolean isZh = "zh".equals(famKey);
        if (isHk || isOd || isZh) {
            LinearLayout after = listCardS(isHk ? "刷完补三样" : "刷完补两样");
            if (isHk) {
                greyRow(after, "外挂字库", "0xEC0000 · 显示中文", () -> advSub(1, "外挂字库", this::tabHkFont));
                greyRow(after, "离线地图 · APRS Map", "4 MB · V11 P130 起", () -> advSub(1, "离线地图", this::tabHkMap));
                greyRow(after, "开机画面", "换图 / 恢复默认", () -> advSub(1, "开机画面", this::tabArt));
            } else if (isOd) {
                greyRow(after, "字库与界面语言", "中文 / 多语言包", () -> advSub(1, "字库与界面语言", this::tabFont));
                greyRow(after, "开机画面", "换图 / 恢复默认", () -> advSub(1, "开机画面", this::tabArt));
            } else {
                greyRow(after, "中文字库 16/20/24px", "7,445 字 · 0xEC0000", () -> advSub(1, "中文字库", this::tabHkFont));
                greyRow(after, "开机图与壁纸", "换图 / 恢复默认", () -> advSub(1, "开机图与壁纸", this::tabArt));
            }
            body.addView(after);
        }

        // ---------- 刷坏了怎么办：越往下越严重（能连上就写回备份 → 不行再走 boot ROM）
        LinearLayout hazard = listCardS("刷坏了怎么办");
        boolean bkOk = flashOk();
        greyRowHi(hazard, "整片备份", bkOk ? "有 · " + hhmm(bkFlashAt) : "还没有 · 点这里先建", () -> showTabFrom(4, 1));
        greyRow(hazard, "中文固件入口", "中文菜单 / 中文显示", this::pickZhFirmware);
        greyRow(hazard, "救急通道（boot ROM）", "连不上时才用", this::rescueSheet);
        body.addView(hazard);

        // ---------- 上次刷入：不是入口，收成主卡底下一行小字（省一张卡，补三样的族也放得下）
        TextView lastLine = text(lastFlash != null
                ? "上次刷入 " + Firmware.pretty(lastFlash.length) + " · " + Firmware.sha256(lastFlash).substring(0, 8)
                + (bkFlashAt > 0 ? " · " + hhmm(bkFlashAt) + " 备份过" : "")
                : "上次刷入 · 这次启动还没刷过", Theme.sub2(), 12);
        lastLine.setPadding(dp(16), dp(6), dp(16), dp(10));
        main.addView(lastLine);

        // 这一页锁死不滚：内容按一屏排好了，底下没有要滑出来看的东西
        if (pageScroll != null) {
            pageScroll.lock = true;
            pageScroll.setVerticalScrollBarEnabled(false);
        }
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
        menuSheet("挑一份固件", "现在选的是：" + nowSel + "。\n四类入口 + 中文界面，点哪类就只列哪类；下载路下完核过大小和 SHA-256 就自动落选中，本机已有的再问你一次「就选这个？」。", items);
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
        Remote.resetGithubBlock();   // 进挑固件就是想看看有没有新版：别被上次的「连不上」挡住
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
            // 整机 zip 里是数据区那 9 MB，不含 MCU 程序区那 1 MB：别拿它冒充程序区底稿
            bkFlashAt = now;
            bkFlashName = name; bkFlashSize = size;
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

    /** 下载 / 存下来的东西统一放到 下载/DM32 下面，按用途分格：文件管理器里一眼找得到，不堆在根上。 */
    static final String DM_ROOT = "DM32";
    static final String DM_FW = "DM32/固件";
    static final String DM_BK = "DM32/备份";
    static final String DM_LOG = "DM32/日志";

    static final String DM_FONT = "DM32/字库";
    static final String DM_PACK = "DM32/信道包";

    /** 「下载/DM32」里这一格有没有同名那份：有就不再塞一个 名字(1).bin。 */
    boolean dm32Has(String sub, String name) {
        if (Build.VERSION.SDK_INT < 29) {
            File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub);
            return new File(d, name).isFile();
        }
        try {
            android.database.Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH},
                    MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND " + MediaStore.Downloads.DISPLAY_NAME + "=?",
                    new String[]{Environment.DIRECTORY_DOWNLOADS + "/" + sub + "%", name}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String rp = c.getString(1);
                        if (rp == null) continue;
                        if (rp.endsWith("/")) rp = rp.substring(0, rp.length() - 1);
                        if (rp.equals(Environment.DIRECTORY_DOWNLOADS + "/" + sub)) return true;
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** 往「下载/DM32/<格子>」存一份：只走公共目录，不落到用户自选的备份目录里。 */
    boolean publishDm32(String sub, String name, byte[] data, boolean quiet) {
        if (name == null || name.isEmpty() || data == null) return false;
        if (dm32Has(sub, name)) return true;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return false;
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(data);
                o.close();
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), sub);
                if (!dir.isDirectory() && !dir.mkdirs()) return false;
                File f = new File(dir, name);
                FileOutputStream o = new FileOutputStream(f);
                o.write(data);
                o.close();
            }
            if (!quiet) say("另存一份：下载/" + sub + "/" + name);
            return true;
        } catch (Throwable t) {
            if (!quiet) say("另存一份到 下载/" + sub + " 没成：" + em(t));
            return false;
        }
    }

    /** 老版本只把镜像放在 App 私有目录：升级后搬进「下载/DM32/固件」，一次就够。 */
    void migrateDm32Once() {
        if (getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("dm32pub_v1", false)) return;
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("dm32pub_v1", true).apply();
        bg(() -> {
            int n = 0;
            try {
                File[] fs = fwDir().listFiles();
                if (fs != null) for (File f : fs)
                    if (f.isFile() && f.getName().toLowerCase().endsWith(".bin"))
                        if (publishDm32(DM_FW, f.getName(), readAll(f), true)) n++;
                File fd = new File(getExternalFilesDir(null), "fonts");
                File[] ff = fd.listFiles();
                if (ff != null) for (File f : ff)
                    if (f.isFile() && f.length() > 1024) publishDm32(DM_FONT, f.getName(), readAll(f), true);
            } catch (Throwable t) {
                say("搬进 下载/DM32 时出岔子：" + em(t));
            }
            if (n > 0) say("已把 " + n + " 份镜像归到 下载/DM32/固件");
        });
    }

    /** 以前老版本把备份 / 日志 / 信道包全堆在「下载/DM32」根上：升级后按类挪进各格，只改位置、不动内容。 */
    void tidyDm32Once() {
        if (getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("dm32tidy_v3", false)) return;
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("dm32tidy_v3", true).apply();
        if (Build.VERSION.SDK_INT < 29) return;
        bg(() -> {
            java.util.List<Object[]> plan = new java.util.ArrayList<>();
            int dup = 0;
            try {
                android.database.Cursor c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
                        new String[]{MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                                MediaStore.Files.FileColumns.RELATIVE_PATH},
                        MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?",
                        new String[]{Environment.DIRECTORY_DOWNLOADS + "/" + DM_ROOT + "%"}, null);
                if (c != null) {
                    try {
                        while (c.moveToNext()) {
                            long id = c.getLong(0);
                            String nm = c.getString(1);
                            String rp = c.getString(2);
                            if (nm == null || rp == null) continue;
                            String r0 = rp.endsWith("/") ? rp.substring(0, rp.length() - 1) : rp;
                            if (!r0.equals(Environment.DIRECTORY_DOWNLOADS + "/" + DM_ROOT)) continue;
                            String ln = nm.toLowerCase();
                            if (!(ln.endsWith(".bin") || ln.endsWith(".log") || ln.endsWith(".zip")
                                    || ln.endsWith(".txt") || ln.endsWith(ChannelPack.EXT))) continue;
                            String sub = dmSubOf(nm);
                            if (sub.equals(DM_ROOT)) continue;
                            if (dm32Has(sub, nm)) { dup++; continue; }
                            plan.add(new Object[]{id, nm, sub});
                        }
                    } finally { c.close(); }
                }
                android.util.Log.i("DM32", "tidy: 根上有 " + plan.size() + " 个待归位，同名 " + dup + " 个");
                int n = 0;
                for (Object[] o : plan) {
                    long id = (Long) o[0];
                    String nm = (String) o[1];
                    String sub = (String) o[2];
                    if (copyDm32Row(id, nm, sub)) n++;   // 改路径系统不让，就读出来重存一份再删旧行
                }
                android.util.Log.i("DM32", "tidy: 归好 " + n + " 个");
                if (n > 0) say("已把 " + n + " 个旧文件按类归进 下载/DM32 各格" + (dup > 0 ? "（" + dup + " 个已有同名，留在原处）" : ""));
            } catch (Throwable t) {
                say("整理 下载/DM32 时出岔子：" + em(t));
            }
        });
    }

    /** 把一行挪进 sub：先改 RELATIVE_PATH；系统不让改，就读出来重存一份、再删旧行。 */
    boolean moveDm32Row(long id, String name, String sub) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub);
            int k = getContentResolver().update(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv,
                    MediaStore.Downloads._ID + "=?", new String[]{String.valueOf(id)});
            android.util.Log.i("DM32", "tidy move " + name + " -> " + sub + " rows=" + k);
            if (k > 0) return true;
        } catch (Throwable t) {
            android.util.Log.i("DM32", "tidy move " + name + " 失败: " + t);
        }
        return false;
    }

    boolean copyDm32Row(long id, String name, String sub) {
        Uri row = Uri.withAppendedPath(MediaStore.Files.getContentUri("external"), String.valueOf(id));
        try {
            java.io.InputStream in = getContentResolver().openInputStream(row);
            if (in == null) return false;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            if (!publishDm32(sub, name, bo.toByteArray(), true)) return false;
            int k = getContentResolver().delete(row, null, null);
            android.util.Log.i("DM32", "tidy copy " + name + " -> " + sub + " del=" + k);
            return true;
        } catch (Throwable t) {
            android.util.Log.i("DM32", "tidy copy " + name + " 失败: " + t);
            return false;
        }
    }

    /** 文件名 → 该进哪一格。日志进「日志」，下载来的镜像进「固件」，其余（码表 / 整片 / 设置区 / 打包）都进「备份」。 */
    static String dmSubOf(String name) {
        String n = name == null ? "" : name;
        if (n.endsWith(".log") || n.contains("日志")) return DM_LOG;
        if (n.toLowerCase().endsWith(ChannelPack.EXT)) return DM_PACK;
        if (n.startsWith("固件备份_")) return DM_FW;
        return DM_BK;
    }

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

        // 2.33.0：刷写时把刷写页那句「现在要你干什么」原样搬到锁屏上（按 PTT+SK1 开机就在这里说）
        lockStep = text("", Theme.txt(), 13);
        lockStep.setGravity(Gravity.CENTER);
        lockStep.setPadding(0, dp(10), 0, 0);
        lockStep.setVisibility(View.GONE);
        p.addView(lockStep);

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

        // 2.33.0：刷写态的退路藏在这儿——只有进度卡住 40 秒才露出来，还得按住 3 秒，
        // 免得有人手一滑就把正在写的电台停掉。平时它根本不显示。
        lockHold = text("", Theme.warn(), 12);
        lockHold.setGravity(Gravity.CENTER);
        lockHold.setPadding(dp(6), dp(12), dp(6), dp(2));
        lockHold.setVisibility(View.GONE);
        p.addView(lockHold);
        final Runnable fire = () -> {
            if (!lockBusy) return;
            lockCancel = true;
            cancel = true;
            lockHold.setText("已请求中止：别再点，等它自己收尾");
            say("长按 3 秒：请求强制中止");
        };
        lockHold.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                v.postDelayed(fire, 3000);
                v.setAlpha(0.55f);
                return true;
            }
            if (e.getAction() == android.view.MotionEvent.ACTION_UP
                    || e.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                v.removeCallbacks(fire);
                v.setAlpha(1f);
                return true;
            }
            return false;
        });
        return f;
    }

    /** 圆角矩形（不描边）。 */
    android.graphics.drawable.GradientDrawable oval2(int color, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    /** 跑任务时别让屏幕睡过去：一息屏系统就可能把 USB 收掉，备份 / 刷写到一半掉线。 */
    void keepOn(final boolean b) {
        // lockOpen/lockEnd 可能从后台线程调，窗口标志得回主线程改
        runOnUiThread(() -> {
            try {
                if (b) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (Throwable ignored) { }
        });
    }

    /** 开始备份：压暗整屏，红色标签 + 大号进度 + 一句「别动线」。任何线程可调。 */
    void lockOpen(String tag, String title, String warn) {
        needRadioRestart = false;
        radioRebooted = false;
        lockBusy = true;
        keepOn(true);                        // 跑着时屏幕别睡：整机备份 35 分钟，一息屏系统就可能收掉 USB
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
        // 刷写失败也走这里收尾：得把锁屏还原成「能退出去」的样子，
        // 不然 lockAct 还是 flashLockOn 里 GONE 的状态，人就卡在只有说明、没有按钮的锁屏上了。
        final boolean wasFlash = lockFlash;
        lockFlash = false;
        lockBusy = false;
        keepOn(false);
        lockCancel = false;
        if (lock == null) return;
        ui(() -> {
            lockTag.setText(tag);
            lockTag.setBackground(oval2(ok ? Theme.ok() : 0xFFD32F2F, 20));
            lockTag.setTextColor(0xFFFFFFFF);
            lockTitle.setText(title);
            lockBig.setText(ok ? "✓ 完成" : (wasFlash ? "✕ 没刷成" : "✕ 没读成"));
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
            lockAct.setVisibility(View.VISIBLE);
            if (lockStep != null) lockStep.setVisibility(View.GONE);
            if (lockHold != null) lockHold.setVisibility(View.GONE);
            if (lockBar != null) lockBar.setVisibility(View.VISIBLE);
            lockActRun = () -> {
                lock.setVisibility(View.GONE);
                if (after != null) after.run();
            };
            lock.setVisibility(View.VISIBLE);
        });
    }

    /**
     * 2.33.0：刷写一来就把整屏锁死——常亮、禁返回、禁手势、盖住整页。
     * 进度和「现在要你干什么」都从刷写页那两个控件镜像过来，锁屏上看到的就是页面上看到的。
     */
    void flashLockOn(final String title) {
        if (lockFlash) { ui(() -> { if (lockTitle != null) lockTitle.setText(title); }); return; }
        lockFlash = true;
        lockBusy = true;
        lockCancel = false;
        keepOn(true);
        lockLastBarPct = -1;
        lockStallMs = System.currentTimeMillis();
        ui(() -> {
            if (lock == null) return;
            if (lockTag != null) {
                lockTag.setText("正在刷入 · 别动线");
                lockTag.setBackground(oval2(0xFFD32F2F, 20));
                lockTag.setTextColor(0xFFFFFFFF);
            }
            if (lockTitle != null) lockTitle.setText(title);
            if (lockBig != null) { lockBig.setText("准备中"); lockBig.setTextColor(Theme.txt()); }
            if (lockBar != null) { lockBar.setVisibility(View.VISIBLE); lockBar.setProgress(0); }
            if (lockStep != null) { lockStep.setVisibility(View.VISIBLE); lockStep.setText("正在和电台握手……"); }
            if (lockPct != null) lockPct.setText("");
            if (lockSync != null) {
                lockSync.setText("● 屏幕已常亮 · 别拔线、别切 App");
                lockSync.setTextColor(Theme.ok());
            }
            if (lockWarn != null) {
                lockWarn.setText("刷写期间所有操作已锁定：返回、手势、按钮一律无效。\n断电或拔线才会真的把电台写坏。");
                lockWarn.setTextColor(Theme.warn());
            }
            if (lockHold != null) lockHold.setVisibility(View.GONE);
            if (lockAct != null) lockAct.setVisibility(View.GONE);
            lock.setVisibility(View.VISIBLE);
            flashMirror();
        });
    }

    /** 每半秒把刷写页的进度/提示镜像到锁屏；顺便盯着进度有没有卡住。 */
    void flashMirror() {
        if (lockStep == null) return;
        lockStep.postDelayed(() -> {
            if (!lockFlash || !lockBusy) return;
            int p = 0;
            try { if (bar != null) p = bar.getProgress(); } catch (Throwable ignored) { }
            if (lockBar != null) lockBar.setProgress(p * 10);
            if (lockBig != null) lockBig.setText(p > 0 ? p + "%" : "准备中");
            try {
                String step = hint == null || hint.getText() == null ? "" : hint.getText().toString();
                // 页面上那句「点这行可以停」到锁屏上不成立（点不动），照抄前先摘掉
                step = step.replace("· 点这行可以停", "").replace("点这行可以停", "").trim();
                if (step.endsWith("·")) step = step.substring(0, step.length() - 1).trim();
                if (!step.isEmpty() && lockStep != null && !step.contentEquals(lockStep.getText())) lockStep.setText(step);
            } catch (Throwable ignored) { }
            if (p != lockLastBarPct) {
                lockLastBarPct = p;
                lockStallMs = System.currentTimeMillis();
            } else if (lockHold != null && lockHold.getVisibility() != View.VISIBLE
                    && System.currentTimeMillis() - lockStallMs > 40000) {
                lockHold.setText("进度 40 秒没动了 · 长按这里 3 秒强制中止");
                lockHold.setVisibility(View.VISIBLE);
            }
            flashMirror();
        }, 500);
    }

    /** 刷写收尾：解常亮、解锁、收掉锁屏（结果就在刷写页那句提示里）。 */
    void flashLockOff() {
        lockFlash = false;
        lockBusy = false;
        lockCancel = false;
        keepOn(false);
        ui(() -> {
            if (lock != null) lock.setVisibility(View.GONE);
            if (lockHold != null) lockHold.setVisibility(View.GONE);
        });
    }

    void lockClose() {
        lockBusy = false;
        keepOn(false);
        lockCancel = false;
        if (lock != null) ui(() -> lock.setVisibility(View.GONE));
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

    // ------------------------------------------------------ 读完也让电台回正常页
    // 读一次（识别 / 读信道 / 读卫星 / 一键全读）之后，电台会停在「PC 连接」那一屏等人按键。
    // 这里按 CPS 的正序把它放回去：'C' 5 关屏 + 静默 2 秒，屏一关电台自己回信道页。
    // 不重启 —— 读一次就重启一次太吵，写完好坏另有一套（releaseRadio）。

    static final String HOME_JOB = "收尾·回正常界面";
    volatile int homeToken;

    /** 一条活干完后延迟 4 秒收尾：这期间没人再点，才把电台放回去（连着点几下只收一次）。 */
    void scheduleHome() {
        if (!autoRebootOn() || radioMode == null) return;
        final int tok = ++homeToken;
        getWindow().getDecorView().postDelayed(() -> {
            if (tok != homeToken) return;                       // 又有人点了，交给那条活去收尾
            if (lineOwner != null) { scheduleHome(); return; }   // 线上还有活，往后挪
            bgLine(HOME_JOB, this::homeRadio);
        }, 4000);
    }

    /** 关 CPS 屏、让电台自己回信道页；串口关掉就完事。 */
    void homeRadio() {
        String fam = radioMode == null ? "" : radioMode;
        if (fam.contains("WaveX")) {
            say("WaveX 是另一套 AB CD 帧，这版不发退出命令：按一下电台任意键就回信道页。");
            Evt.log(logDir(), "radio.home", "fam", fam, "ok", false, "why", "WaveX 无退出命令");
            return;
        }
        long t0 = System.currentTimeMillis();
        Port p = cable();
        if (p == null) {
            Evt.log(logDir(), "radio.home", "ok", false, "err", "串口打不开");
            return;
        }
        try {
            DebugLink dl = new DebugLink(p, 1200);
            dl.cpsClose();
            Thread.sleep(2300);          // 屏要静默 2 秒才真的关（cps_screen.c 的 CLOSE_DELAY_MS）
            closePort();
            Thread.sleep(400);
            Evt.log(logDir(), "radio.home", "fam", fam, "ms", System.currentTimeMillis() - t0, "ok", true);
            say("读完把电台放回去了：已发关屏，电台自己回到信道界面。");
        } catch (Throwable t) {
            Evt.log(logDir(), "radio.home", "ok", false, "err", String.valueOf(t));
            closePort();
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
    /** 「写完自动让电台回正常界面」的开关，默认开；高级页里能改。 */
    boolean autoRebootOn() {
        return getSharedPreferences("dm32", MODE_PRIVATE).getBoolean("autoReboot", true);
    }

    void setAutoReboot(boolean on) {
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("autoReboot", on).apply();
        say(on ? "以后写完会让电台自己回正常界面" : "以后写完不再让电台重启（想回到正常界面就按一下电台任意键）");
    }

    /**
     * 写完一笔之后的统一收尾：默认让电台退出编程界面并重启（很多人写完就以为电台该自己跳回去）。
     * 返回给完成卡片补的那一句话；设置里关掉就返回空串，什么都不做。
     */
    String wrapUpRadio() {
        if (!autoRebootOn()) return "";
        releaseRadio();
        String tip = radioIdleTip().trim();
        say(tip);
        return "\n\n" + tip;
    }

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

    /** 这台的两份底稿是不是都在手机里（文件删了就不算）。 */
    boolean hasBase() {
        boolean needProg = !area5No;
        return flashOk() && (progOk() || !needProg);
    }

    /**
     * 刷之前的底稿关。第一次刷这台：1 MB 程序区 + 9 MB 数据区两份都得存进手机，只问这一次；
     * 存好以后时间戳、文件名、大小都记在手机里，文件还在就直接刷，不再问备份的事。
     * 文件被删了（bkGone）会重新要求存。
     */
    void askBackupThen(Runnable next) {
        if (hasBase()) {
            say("底稿在手机里（程序区 " + hhmm(bkProgAt) + "　数据区 " + hhmm(bkFlashAt)
                    + "），不再询问，直接写");
            next.run();
            return;
        }
        if (flashNoRead) {
            // 这台固件两条路都读不出去（原厂 / 部分构建）：底稿在这里存不了，把话说死，别让人一路点确定
            AlertDialog d = themed()
                    .setTitle("这台固件的底稿存不了")
                    .setMessage("刚才试过：A5 5A 调试链路和 CPS 慢通道都被固件拒了，1 MB 程序区和 9 MB 数据区都读不出来。\n\n"
                            + "刷之前拿不到底稿，就意味着序列号、校准、出厂参数刷完就没了，官方不按序列号补发。\n\n"
                            + "想刷就先换一台能读出来的固件（或者用电脑上的 CPS 存一份），再来。")
                    .setNegativeButton("取消刷入", null)
                    .setNeutralButton("去备份页看看", (dd, w) -> showTab(4))
                    .create();
            d.setOnShowListener(x -> {
                if (d.getButton(AlertDialog.BUTTON_NEUTRAL) != null)
                    d.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(Theme.sub());
            });
            d.show();
            return;
        }
        gateNext = next;
        firstBaseAsk(true);
    }

    /** 刷机闸门放行时要执行的那一步（用户选「更新模式直接刷」才用得上）。 */
    Runnable gateNext = null;

    /**
     * 没底稿就直接刷：只有电台停在更新模式时才说得通——那一步 CPS / 调试链路都读不出 1 MB 和 9 MB，
     * 硬拦着就等于这台机器永远刷不了。所以给一条明说的路，但把代价写在脸上。
     */
    void askFlashNoBase() {
        themed()
                .setTitle("没底稿 · 直接刷？")
                .setMessage("电台现在停在更新模式。这个状态下 1 MB 程序区和 9 MB 数据区都读不出来，"
                        + "想要底稿只能先退出更新模式、正常开机再存一次。\n\n"
                        + "直接刷会发生什么：\n"
                        + "· 程序区 1 MB 整块换成新固件 —— 这个还能刷回来\n"
                        + "· 数据区（信道、校准、序列号）跟着换成镜像里的 —— 这台原来那份就没了，官方不按序列号补\n\n"
                        + "真刷坏了只能用「救急通道」配别的固件救回来。想清楚再点。")
                .setNegativeButton("算了，先退出更新模式", null)
                .setPositiveButton("我知道，刷", (d, w) -> {
                    say("用户确认：没底稿，按更新模式直接刷");
                    Runnable n = gateNext;
                    gateNext = null;
                    if (n != null) n.run();
                })
                .create()
                .show();
    }

    /** 第一次存底稿的确认框。fromGate=true 是刷机闸门弹的，取消就是「这次不刷」。 */
    void firstBaseAsk(final boolean fromGate) {
        StringBuilder miss = new StringBuilder();
        if (!area5No && !progOk()) miss.append("程序区 1 MB：还没存\n");
        if (!flashOk()) miss.append("数据区 9 MB：还没存\n");
        AlertDialog d = themed()
                .setTitle(fromGate ? "第一次刷这台 · 先存底稿" : "第一次刷机 · 存底稿")
                .setMessage("这台还没存过底稿，" + (fromGate ? "现在不能刷。" : "先存一份再刷更稳。") + "\n\n"
                        + miss
                        + "\n一次存两份，只读不写，约 13 分钟：\n"
                        + "① 程序区 1 MB —— 固件本体（真刷坏了能写回去）\n"
                        + "② 数据区 9 MB —— 信道、设置、校准、序列号（这台独一份，丢了官方不补）\n\n"
                        + "存好以后 App 会记住这台已经存过，以后点「一键刷入」直接写，不再问备份。"
                        + (bkGone() ? "\n\n（上次存的那份文件已经不在手机里了，那份不算数。）" : ""))
                .setNegativeButton("取消", null)
                .setPositiveButton("现在存 · 约 13 分钟", (dd, w) -> {
                    showTab(4);
                    firstBase();
                })
                .setNeutralButton(fromGate ? "在更新模式 · 直接刷" : "电台在更新模式 · 直接刷",
                        (dd, w) -> askFlashNoBase())
                .create();
        d.setOnShowListener(x -> {
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_RED);
            if (fromGate && d.getButton(AlertDialog.BUTTON_NEUTRAL) != null)
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(Theme.warn());
        });
        d.show();
    }

    /** 已经存过：只报一句状态，不再重复读。 */
    void firstBaseInfo() {
        lockEnd("底稿已经存好", "这台的两份底稿都在手机里",
                "· 程序区 1 MB：" + hhmm(bkProgAt) + (bkProgName.isEmpty() ? "" : "（" + bkProgName + "）") + "\n"
                        + "· 数据区 9 MB：" + hhmm(bkFlashAt) + (bkFlashName.isEmpty() ? "" : "（" + bkFlashName + "）") + "\n\n"
                        + "刷机时不会再问备份。文件要是删了，这里会自动变回「还没存」，那时候点一下重新存。",
                true, null);
    }

    /** 程序区读完后要接着跑的活儿（一键存两份用）。 */
    volatile Runnable afterBaseProg;

    /** 一键存两份：先 1 MB 程序区，读完自动接 9 MB 数据区。都不问文件名，用默认的。 */
    void firstBase() {
        if (lockBusy) { say("还有活儿在跑，等它完再点"); return; }
        afterBaseProg = this::backupWhole;
        say("先读程序区 1 MB，读完自动接着读数据区 9 MB");
        bg(() -> doBackupProgram(1024));
    }

    /** 2.25.0：用户刚回答过「这台能不能正常开机」。开不了机的一律按更新模式刷，不再试在线升级。 */
    volatile boolean flashDead = false;
    /** 这次刷写已经问过「能不能正常开机」了（问过就不再问第二遍） */
    volatile boolean bootAnswered = false;

    /**
     * 一键刷入（2.28.0）：先问一句「这台现在能正常开机吗」，问完直接动手——
     * 答「能」＝读一遍电台信息，认出 OpenDMR 就在线升级开刷；答「不能 / 不确定」＝直接进更新模式，
     * 步骤写在刷写页进度条下面那行，照着按键就行。不再叠第二层「刷入 xxx」的长文确认框。
     */
    void confirmOneClick() {
        final Firmware.Entry e = picked != null ? null : Firmware.byId(selFw);
        if (picked == null && e == null) {
            say("还没选刷机包：先在「① 固件选择」里挑一份");
            showTab(1);
            return;
        }
        final String name = picked != null ? pickedName : e.name;
        bgLine("读写电台", () -> {
            String err = null;
            try {
                byte[] data = picked != null ? picked : Firmware.loadAsset(this, Firmware.byId(selFw));
                byte[] raw = (byte[]) Firmware.unwrap(data, Loader.DM32)[0];
                SerialUpdate.hasMarker(raw);
                SerialUpdate.hasUpdater(raw);
                SerialUpdate.shape(raw);
            } catch (FlashError fe) {
                err = fe.getMessage();
            } catch (Exception ex) {
                err = String.valueOf(ex);
            }
            final String bad = err;
            runOnUiThread(() -> {
                if (bad != null) {
                    themed().setTitle("这份文件用不了")
                            .setMessage(bad)
                            .setPositiveButton("知道了", null)
                            .show();
                    return;
                }
                say("要刷的是「" + name + "」");
                askCanBoot(this::flashByAnswer);
            });
        });
    }

    /** 这次要刷的那一份叫什么（答完问题再取一次，省得各处各算一遍）。 */
    String flashTargetName() {
        if (picked != null) return pickedName;
        Firmware.Entry e = Firmware.byId(selFw);
        return e == null ? "这一份" : e.name;
    }

    /** 2.28.0：刚答完「能不能正常开机」，按答案直接分派——中间不再有确认框。 */
    void flashByAnswer() {
        bootAnswered = false;
        final String name = flashTargetName();
        if (flashDead) {
            say("这台开不了机：走更新模式（片内 boot ROM），不再试在线升级");
            beginUpdateModeFlash(name);
        } else {
            say("这台能正常开机：先读一遍电台信息，认出这家就直接刷");
            autoOnlineThenFlash(name);
        }
    }

    /**
     * 更新模式这条路：不弹长文，直接把步骤写在刷写页进度条下面那行（① 关到底 ② 按住 PTT+SK1 开机
     * ③ 绿 LED、黑屏就松手），然后马上开始听。电台已经在更新模式时不用等，直接整片写。
     */
    void beginUpdateModeFlash(String name) {
        if (flashBusy) { say("正在刷，等这一轮结束"); toastLong("还有活儿在跑，等一下"); return; }
        if (picked == null && Firmware.byId(selFw) == null) {
            say("还没选刷机包：先在「① 固件选择」里挑一份");
            showTab(1);
            return;
        }
        if (radioMode != null && radioMode.contains("更新模式")) {
            say("电台已经在更新模式：直接整片写「" + name + "」");
            toastLong("在更新模式，直接开刷");
            startFlash();
            return;
        }
        askPowerOff(name);
    }

    /** 更新模式第一步：让用户先把电台关掉（长按电源键），确认关好了再往下走。 */
    void askPowerOff(final String name) {
        themed()
                .setTitle("第 1 步：把电台关掉")
                .setMessage("长按电源键，直到屏幕全黑。\n\n"
                        + "· 旋钮关不掉就拔电池，再装回去；\n"
                        + "· 已经卡在刷机模式里的也要关一次电——招呼只在上电那一下。\n\n"
                        + "关好了点下面的按钮。")
                .setNegativeButton("先不刷", null)
                .setPositiveButton("关好了", (d, w) -> askEnterUpdateMode(name))
                .show();
    }

    /** 更新模式第二步：说清怎么进模式，点「开始听」才真的开始等电台。 */
    void askEnterUpdateMode(final String name) {
        themed()
                .setTitle("第 2 步：进刷机模式")
                .setMessage("现在：按住 PTT + SK1 不放，再按一下电源键开机；\n"
                        + "看到绿灯亮、屏幕不亮就松手。\n\n"
                        + "点「开始听」后我立刻开始等电台，最多等二十来秒；赶不上就再关一次电重来。")
                .setNegativeButton("先不刷", null)
                .setPositiveButton("开始听", (d, w) -> {
                    say("开始听电台（" + name + "）：现在按住 PTT+SK1 开机");
                    toastLong("正在听：按住 PTT+SK1 开机，绿灯亮就松手");
                    startWaitThenFlash();
                })
                .show();
    }

    /** 2.27.1：等写频线闸放开再起下一件事（同一个任务里连着调两个 bgLine 会被闸挡成「线上正忙」）。 */
    void whenLineFree(Runnable r) {
        final int[] tries = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (lineOwner == null) { r.run(); return; }
            if (++tries[0] > 40) { toastLong("线上一直忙，等它完了再点一次"); return; }
            hint.postDelayed(step[0], 150);
        };
        hint.postDelayed(step[0], 200);
    }

    /**
     * 说了「能正常开机」：先读一遍电台信息（型号 + 现在装的）。
     * 认出来是 OpenDMR 就直接在线升级开刷；认出来这家没有在线写入器，改走更新模式并在页面上给步骤。
     */
    void autoOnlineThenFlash(String name) {
        if (lockBusy) {
            say("还有活儿在跑，等它完了再点");
            toastLong("还有活儿在跑，等一下");
            return;
        }
        bgLine("读写电台", () -> {
            String why = null;
            try {
                identify(null);
            } catch (Throwable t) {
                why = em(t);
            }
            final String bad = why;
            runOnUiThread(() -> {
                if (bad != null) say("读电台信息没成：" + bad + "（按已知情况接着走）");
                if (radioMode != null && radioMode.contains("OpenDMR")) {
                    say("电台在跑 OpenDMR：走在线升级，电台开着就行、不用按键");
                    toastLong("认出来了：在线升级开刷");
                    whenLineFree(this::doOnlineFlash);
                    return;
                }
                say("这台没有在线写入器（" + (radioMode == null ? "还没认出族" : radioMode) + "）：改走更新模式");
                whenLineFree(() -> beginUpdateModeFlash(name));
            });
        });
    }

    /**
     * 刷之前先问一句：这台现在能不能正常开机。
     *
     * 2.30.0：改成三颗真按钮（原来用 setItems 长句列表，看着像一段说明，不像能点的选择）：
     * · 「能正常开机」→ 读一遍电台信息，是 OpenDMR 就走在线升级直接刷；
     * · 「开不了机」→ 先让用户关机，确认关好了再提示按住 PTT+SK1 开机进更新模式，然后刷；
     * · 「先不刷」→ 什么都不做。
     */
    void askCanBoot(final Runnable next) {
        themed()
                .setTitle("刷之前先确认：这台现在能正常开机吗")
                .setMessage("能正常开机 → 走在线升级（读一遍电台信息，认出 OpenDMR 就直接刷，不用按键）。\n"
                        + "开不了机 / 卡在刷机模式 → 走更新模式：先关机，再按住 PTT+SK1 开机，然后刷。")
                .setPositiveButton("能正常开机", (d, w) -> {
                    flashDead = false;
                    bootAnswered = true;
                    say("你选了「能正常开机」：先读电台信息，认出 OpenDMR 就直接在线升级");
                    next.run();
                })
                .setNegativeButton("开不了机", (d, w) -> {
                    flashDead = true;
                    bootAnswered = true;
                    say("你选了「开不了机」：走更新模式（片内 boot ROM）");
                    next.run();
                })
                .setNeutralButton("先不刷", null)
                .show();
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

    boolean manifestToastWanted;      // 用户自己点了「刷新清单」才弹结果，进页面自动拉的别弹

    void loadManifest(boolean force) {
        if (rmanLoading || rmanResolving) return;
        if (rman != null && !force) return;
        rmanLoading = true;
        rmanResolving = true;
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
                final Remote.Manifest m = Remote.parse(text);
                say("清单拉到 " + m.items.size() + " 条，更新于 " + (m.updated.isEmpty() ? "未标" : m.updated));
                if (manifestToastWanted) {
                    final String t = "清单 " + m.items.size() + " 条"
                            + (m.updated.isEmpty() ? "" : " · 更新 " + m.updated);
                    runOnUiThread(() -> toastLong(t));
                }
                // 先把内置这份立刻画出来：联网慢的时候页面不能一直是「正在联网取…」。
                rman = m;
                rmanLoading = false;              // 内置这份已经能用了，页面不该再写「正在取最新版本」
                rmanAt = System.currentTimeMillis();
                final int totalN = m.items.size();
                rmanNote = "内置 " + totalN + " 条 · 在线版本号后台补…";
                runOnUiThread(() -> { scanLocal(); refreshFlash(); });
                // 再逐家补在线版本号：只改「固件清单」那一行的字，不整页重画（否则正在点的行会被顶掉）。
                final int[] live = {0};
                final int[] done = {0};
                int got = Remote.resolve(m, (l, total, what) -> {
                    say("  " + what);
                    done[0]++;
                    final String note = "在线版本号 " + Math.min(done[0], totalN) + "/" + totalN + " 家…";
                    runOnUiThread(() -> {
                        rmanNote = note;
                        if (rmanRowVal != null) rmanRowVal.setText(note);
                    });
                });
                live[0] = got;
                say(live[0] > 0 ? "其中 " + live[0] + " 家在线拿到最新版本（不用开网页）" : "在线清单都没拉到，先用清单里内置的版本");
                rman = m;
                rmanAt = System.currentTimeMillis();
                rmanNote = live[0] > 0
                        ? live[0] + " 家已经在线取到最新版本（含说明和旧版）"
                        : "在线没连上，先用内置 " + totalN + " 条";
                if (manifestToastWanted) {
                    manifestToastWanted = false;
                    final String t = rmanNote;
                    runOnUiThread(() -> toastLong(t));
                }
                runOnUiThread(() -> { if (rmanRowVal != null) rmanRowVal.setText(rmanNote); });
            } catch (Exception e) {
                say("拉清单失败：" + e.getMessage());
            } finally {
                rmanLoading = false;
                rmanResolving = false;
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
        // 2.20.68：正在看刷写页的二级页（字库 / 地图 / 开机画面）或正在刷写时，
        // 后台把清单拉回来会 showTab(1) 把这一屏整个换掉，等于把人踢回主页。
        if (subBack || lockBusy) return;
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
    int backTo = 0;                   // 当前页是从哪一页点进来的（0 = 首页）
    /** 红线（开发规则 22.1）：功能主页面整页锁死，手指上滑画面不许动、不许出滚动条。 */
    /** 二级页从锁死的一级页进来时，把纵向滚动放开（否则内容超屏也滚不动）。 */
    void unlockScroll() {
        if (pageScroll != null) {
            pageScroll.lock = false;
            pageScroll.setVerticalScrollBarEnabled(true);
        }
    }

    void lockPage() {
        if (pageScroll == null) return;
        // 2.33.0：横屏高度只剩 340dp 出头，像刷写页这种内容本来就长的一级页硬锁就够不着了，
        // 只在横屏放开滚动（竖屏仍然锁死不动，规则不变）。
        if (land()) {
            pageScroll.lock = false;
            pageScroll.setVerticalScrollBarEnabled(false);
            return;
        }
        pageScroll.lock = true;
        pageScroll.setVerticalScrollBarEnabled(false);
    }

    PageScroll pageScroll;            // 正文那层，个别页要锁死不滚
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
                publishDm32(DM_FW, fname, img, false);
                say("下好了并核对通过：" + fname + " " + Firmware.pretty(img.length) + " · sha256 " + safeSha(in.sha));
                final byte[] data = img;
                final ZhBuild.Info info = in;
                runOnUiThread(() -> {
                    zhBusy = false;
                    if (zhBtn != null) zhBtn.setText("重新下载");
                    if (zhOut != null) zhOut.setText("下好了，校验通过：" + info.modeName() + " " + Firmware.pretty(data.length));
                    // 2.20.69：下完直接落选中，跟按钮上写的「下载并选它」一致
                    picked = data;
                    pickedName = fname;
                    selFw = null;
                    fwChosenByUser = true;
                    autoSwitchTried = true;
                    picking = false;
                    zhScreen = false;
                    scanLocal();
                    showTab(1);
                    say("已选中：" + fname + "（" + info.modeName() + "），回下面「一键刷入」才会写");
                    toastLong("已选中 " + fname);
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

    // ---------------------------------------------------------------- 开机画面（七家一张表）

    boolean artBusy;
    int[] artPixels;                 // 120×160，0x29 那套用
    int[] artBig;                    // 240×320，OpenDMR 那套用
    String artSrc = "";
    ImageView artView;
    TextView artOut;

    /** 这台的开机画面走哪条路：1 = 0x29 在线换图；2 = OpenDMR 码表里的自定义块；0 = 这一族没有通路 */
    volatile int artRoute = -1;
    volatile String artWhy = "";

    String artRouteText() {
        if (artRoute == 1) {
            return "这条路：0x29 在线换图 · 第 0 号槽 · 120×160、8 色（7216 字节）";
        }
        if (artRoute == 2) {
            return "这条路：OpenDMR 码表自定义数据区的 type 1 块 · 240×320、16 色（38432 字节）";
        }
        if (artRoute == 0) {
            return "这一族没有在线换图的通路（原厂 / WaveX）";
        }
        return "还没问电台：点「② 读电台现在那张」会自动认出这条路";
    }

    void tabArt() {
        LinearLayout c = cardH("开机画面 · 七家一张表",
                "七家固件把开机画面存在三个完全不同的地方，这一页按电台自己认出来的族走对应的那条：\n"
                + "· RadioFoundry 系（含 中文优化版 / HK6B / NXDN-P25 / DM32Mayhem）：调试命令 0x29 的第 0 号槽，"
                + "120×160、8 色 7216 字节；\n"
                + "· OpenDMR：码表自定义数据区里 type 1 那块，240×320、16 色 38432 字节（固件 boot_screen.c 就认这一段）；\n"
                + "· 原厂 / WaveX：两份镜像里都没有可改的画（开机是固件自己画的字），只能刷自带画面的镜像。\n\n"
                + "三个地方都是「只改这一块，别的一个字节不动」，写完当场回读逐字节比对，改动前先存一份旧内容到 下载/DM32。");
        TextView rt = text(artRouteText(), artRoute == 0 ? Theme.warn() : (artRoute < 0 ? Theme.sub() : Theme.ok()), 13);
        rt.setPadding(0, dp(6), 0, 0);
        c.addView(rt);
        if (artRoute < 0) {
            greyRow(c, "② 读电台现在那张", "认路 + 读回来", this::artReadNow);
        }
        body.addView(c);

        LinearLayout c1 = cardH("① 选一张图", "屏幕是 240×320。OpenDMR 那条按 240×320 存；0x29 那条按 120×160 存、固件放大一倍画。");
        artOut = text(artPixels == null && artBig == null
                        ? "还没选图。点下面从相册挑一张，会按比例缩、居中裁。"
                        : "已选：" + artSrc + (artFromRadio > 0 ? "（从电台读回来的那张）" : ""),
                artPixels == null && artBig == null ? Theme.sub() : Theme.txt(), 13);
        artOut.setPadding(0, dp(8), 0, 0);
        c1.addView(artOut);
        artView = new ImageView(this);
        artView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams ivp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        ivp.topMargin = dp(10);
        artView.setLayoutParams(ivp);
        artView.setBackground(round(Theme.inner(), 12));
        if (artBig != null) artView.setImageBitmap(previewBmp(artBig, Artwork.BW, Artwork.BH));
        else if (artPixels != null) artView.setImageBitmap(previewBmp(artPixels, Artwork.W, Artwork.H));
        c1.addView(artView);
        c1.addView(button("从相册选一张图", v -> pickArtImage()));
        body.addView(c1);

        LinearLayout c2 = cardH("② 读写电台", "「读」只是把电台现在那张拿回来看，不改任何东西。");
        c2.addView(button("读电台现在那张（只读）", v -> artReadNow()));
        c2.addView(button("换图到电台（开机画面）", v -> artWrite()));
        c2.addView(button("恢复固件自带的开机画面", v -> artClear()));
        body.addView(c2);
    }

    volatile int artFromRadio = 0;    // 预览里这张是从电台读回来的

    /** 问电台走哪条路，读回来那张，铺到预览上。 */
    void artReadNow() {
        if (artBusy) {
            say("正在读，等这一下完了再来");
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
                int route = 0;
                String why = "";
                int[] big = null, small = null;
                byte[] raw = null;
                try {                                    // 先问 0x29（RadioFoundry 系这一条最省事）
                    DebugLink dl = new DebugLink(p, 4000);
                    Artwork.Info in = Artwork.info(dl, Artwork.SLOT_BOOT);
                    route = 1;
                    say("0x29 认这条命令，开机画面槽现在：" + in.text());
                    if (in.format != 0) {
                        byte[] art = Artwork.read(dl, Artwork.SLOT_BOOT);
                        raw = art;
                        small = Artwork.decodeBoot(art);
                        say("读回来了 " + art.length + " 字节");
                    }
                } catch (Throwable e1) {
                    why = em(e1);
                    say("0x29 没认：" + why);
                    try {
                        int fk = famKind() >= 0 ? famKind() : (OpenDmr.probe(p) != null ? 1 : -1);
                        if (fk == 1) {
                            byte[] img = OpenDmr.bootImage(p, OpenDmr.customBase(ofBase));
                            route = 2;
                            raw = img;
                            big = Artwork.unpackBmp4(img);
                            say(img == null ? "码表里还没存过开机画面块（开机是固件自己画的字）"
                                    : "读回来了 38432 字节（240×320、16 色）");
                        }
                    } catch (Throwable e2) {
                        why = why + " / " + em(e2);
                    }
                }
                final int r = route;
                final String bad = why;
                final byte[] got = raw;
                final int[] bigPx = big, smallPx = small;
                artRoute = r;
                artWhy = bad;
                if (r == 0) {
                    say("这一族没有在线换图通路：" + bad);
                    runOnUiThread(() -> {
                        artBusy = false;
                        lockEnd("开机画面", "这一族改不了",
                                "这台是 " + famOf() + "，它的开机画面是固件自己画的字，没有可以替换的图。\n\n"
                                        + "原因：" + bad + "\n\n"
                                        + "想换画面只能刷一份自带画面的镜像（原厂 1.01.048 / WaveX 都是这样）。"
                                        + "OpenDMR、RadioFoundry 系、中文优化版、HK6B、NXDN-P25、DM32Mayhem 这一页都能直接改。", false, null);
                    });
                    return;
                }
                if (got != null && got.length > 0) {
                    final String path = save("开机画面_从电台读的_" + stamp() + ".bin", got);
                    say("原样存了一份：" + path);
                }
                runOnUiThread(() -> {
                    artBusy = false;
                    artFromRadio = got != null && got.length > 0 ? 1 : 0;
                    if (bigPx != null) { artBig = bigPx; artPixels = Artwork.fit(bigPx, Artwork.BW, Artwork.BH); }
                    else if (smallPx != null) { artPixels = smallPx; artBig = null; }
                    artSrc = got == null ? "" : "电台里那张（" + got.length + " 字节）";
                    tabArt();
                    if (got == null) {
                        textSheet("电台里还没存过开机画面",
                                "这条路认出来了（" + artRouteText() + "），但电台里那一格现在是空的："
                                        + "开机时固件自己画字。\n\n"
                                        + "直接选一张图点「换图到电台」就行，App 会在该在的地方替它建一块。");
                    }
                });
            } catch (Throwable t) {
                final String msg = em(t);
                artBusy = false;
                say("读开机画面失败：" + msg);
                runOnUiThread(() -> lockEnd("开机画面", "没读出来", "原因：\n" + msg, false, null));
            }
        });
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
                final int[] big = Artwork.fitBig(px, sw, sh);
                final int[] small = Artwork.fit(big, Artwork.BW, Artwork.BH);
                artBig = big;
                artPixels = small;
                artSrc = sw + "×" + sh;
                artFromRadio = 0;
                say("图就位：" + sw + "×" + sh + "（240×320 一份给 OpenDMR，120×160 一份给 0x29）");
                runOnUiThread(this::tabArt);
            } catch (Throwable t) {
                final String msg = em(t);
                say("这张图没读成：" + msg);
                runOnUiThread(() -> textSheet("图没读成", msg + "\n\n换一张常见格式的（JPG / PNG）再来。"));
            }
        });
    }

    android.graphics.Bitmap previewBmp(int[] px, int w, int h) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h,
                android.graphics.Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    /** 换图：按认出来的那条路编、写、回读核对。 */
    void artWrite() {
        if (artBusy) {
            say("还在写，等这一次完了再来");
            return;
        }
        if (artPixels == null && artBig == null) {
            say("先选一张图");
            textSheet("先选图", "点「① 选一张图 → 从相册选一张图」，图会铺在上面给你看，再点「换图到电台」。");
            return;
        }
        final int[] small = artPixels != null ? artPixels : Artwork.fit(artBig, Artwork.BW, Artwork.BH);
        final int[] big = artBig != null ? artBig : Artwork.fitBig(small, Artwork.W, Artwork.H);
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
                int route = artRoute;
                String why29 = "";
                if (route < 0 || route == 1) {
                    try {
                        Artwork.info(dl, Artwork.SLOT_BOOT);
                        route = 1;
                    } catch (Throwable e) {
                        why29 = em(e);
                        route = 2;
                    }
                }
                artRoute = route;
                if (route == 1) {
                    byte[] art = Artwork.packBoot(small);
                    say("图编好了：7216 字节（8 色 / 3 bp / 120×160），开始写…");
                    try {
                        Artwork.write(dl, Artwork.SLOT_BOOT, art);
                    } catch (FlashError e) {
                        say("按 8 色写没成（" + em(e) + "），退一步试 4 级灰度…");
                        Artwork.write(dl, Artwork.SLOT_BOOT, Artwork.packGrey(small));
                    }
                    say("写完了，整幅回读一致。");
                    runOnUiThread(() -> {
                        artBusy = false;
                        lockEnd("开机画面", "换好了",
                                "0x29 那条槽已经写进去，整幅回读比对一致。\n\n关机再开机就能看到新图。"
                                        + "想换回固件自带的那张，点「恢复固件自带的开机画面」。", true, null);
                    });
                    return;
                }
                if (route == 2) {
                    if (famKind() >= 0 && famKind() != 1) {
                        throw new FlashError("这台是 " + famOf() + "，它的码表里没有 OpenDMR 那套自定义数据区"
                                + (why29.isEmpty() ? "" : "（0x29 也没认：" + why29 + "）") + "，写不了");
                    }
                    byte[] img = Artwork.packBmp4(big);
                    say("图编好了：38432 字节（16 色 / 4 bp / 240×320），开始写码表里的开机画面块…");
                    String res = OpenDmr.writeBoot(p, OpenDmr.customBase(ofBase), img,
                            (old, at) -> say("写前存了一份旧内容：" + save("OpenDMR开机画面旧内容_" + stamp() + ".bin", old)));
                    say(res);
                    runOnUiThread(() -> {
                        artBusy = false;
                        lockEnd("开机画面", "换好了",
                                res + "\n\n关机再开机就能看到新图（OpenDMR 要在设置里开着「开机画面」这一项才显示）。", true, null);
                    });
                    return;
                }
                artBusy = false;
                runOnUiThread(() -> lockEnd("开机画面", "这一族改不了",
                        "这台是 " + famOf() + "：既没有 0x29 在线换图，也没有 OpenDMR 的自定义数据区。\n\n"
                                + "想换画面只能刷一份自带画面的镜像。", false, null));
            } catch (Throwable t) {
                final String msg = em(t);
                artBusy = false;
                say("换图失败：" + msg);
                runOnUiThread(() -> lockEnd("开机画面", "没换成",
                        "原因：\n" + msg + "\n\n"
                                + "· 「命令 0x29 状态 …」是这一版固件不认在线换图；\n"
                                + "· 「写入令牌是 0」是固件认这条命令但不给写；\n"
                                + "· 「块链」「扇区」那类话是码表那边在拒写，多半是码表正被电台自己占着；\n"
                                + "· 报「没吭声」多半是写频线松了或电台正在收发。\n\n"
                                + "电台原来那张图没动。", false, null));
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
                .setMessage("只清掉存图的那一格，不动固件、不动码表其它内容。清完电台开机就是固件自己那张。")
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
                            DebugLink dl = new DebugLink(p, 4000);
                            int route = artRoute;
                            if (route < 0 || route == 1) {
                                try { Artwork.info(dl, Artwork.SLOT_BOOT); route = 1; }
                                catch (Throwable e) { route = 2; }
                            }
                            artRoute = route;
                            String how;
                            if (route == 1) {
                                Artwork.clear(dl, Artwork.SLOT_BOOT);
                                how = "0 号槽已经清空";
                            } else if (route == 2) {
                                how = OpenDmr.clearBoot(p, OpenDmr.customBase(ofBase),
                                        (old, at) -> say("写前存了一份旧内容：" + save("OpenDMR开机画面旧内容_" + stamp() + ".bin", old)));
                            } else {
                                throw new FlashError("这台（" + famOf() + "）没有可清的那一格");
                            }
                            say("清掉了：" + how);
                            runOnUiThread(() -> {
                                artBusy = false;
                                artBig = null;
                                artPixels = null;
                                artFromRadio = 0;
                                artSrc = "";
                                tabArt();
                                lockEnd("开机画面", "已恢复默认", how + "，关机再开就是固件自带的画面。", true, null);
                            });
                        } catch (Throwable t) {
                            final String msg = em(t);
                            artBusy = false;
                            say("清不掉：" + msg);
                            runOnUiThread(() -> lockEnd("开机画面", "没清掉", msg, false, null));
                        }
                    });
                })
                .show();
    }
    // ---------------------------------------------------------------- OpenDMR 字库与界面语言

    boolean fontBusy;
    TextView fontOut;

    // -------------------------------------------------- HK6B / RadioFoundry 系的外挂字库（0xEC0000）

    boolean hkBusy;
    TextView hkOut;
    byte[] hkData;
    String hkSrc = "";

    // 写入进度卡：大字百分比 + 进度条 + 速率徽标 + 一行明细
    LinearLayout fontPanel, fontTrack;
    View fontFill, fontRest;
    TextView fontPct, fontSpeed, fontDet;
    int fontPctVal = -1;
    String fontWhatVal = "", fontSpdVal = "", fontDetVal = "";

    LinearLayout fontProgPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(round(Theme.inner(), 12));
        p.setPadding(dp(12), dp(9), dp(12), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(2);
        p.setLayoutParams(lp);
        p.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        fontPct = text("0%", Theme.txt(), 25);
        fontPct.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(fontPct);
        fontSpeed = text("", Theme.acc(), 13);
        fontSpeed.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = dp(12);
        head.addView(fontSpeed, slp);
        p.addView(head);

        fontTrack = new LinearLayout(this);
        fontTrack.setOrientation(LinearLayout.HORIZONTAL);
        fontTrack.setBackground(round(Theme.sep(), 5));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        tlp.topMargin = dp(6);
        tlp.bottomMargin = dp(7);
        p.addView(fontTrack, tlp);

        fontFill = new View(this);
        fontFill.setBackground(round(Theme.acc(), 5));
        fontRest = new View(this);
        fontTrack.addView(fontFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.001f));
        fontTrack.addView(fontRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100f));

        fontDet = text("", Theme.sub2(), 12);
        p.addView(fontDet);

        fontPanel = p;
        return p;
    }

    void fontProg(String what, int pct, String spd, String detail) {
        if (pct < 0) pct = 0;
        if (pct > 100) pct = 100;
        fontPctVal = pct;
        fontWhatVal = what == null ? "" : what;
        fontSpdVal = spd == null ? "" : spd;
        fontDetVal = detail == null ? "" : detail;
        final int p = pct;
        final String w = fontWhatVal, s = fontSpdVal, d = fontDetVal;
        runOnUiThread(() -> paintProg(w, p, s, d));
    }

    /** 只画，不动字段（从界面线程直接调）。 */
    void paintProg(String w, int p, String s, String d) {
        if (fontPanel == null) return;
        fontPanel.setVisibility(View.VISIBLE);
        fontPct.setText(p + "%");
        fontSpeed.setText(w + (s.isEmpty() ? "" : " · " + s));
        fontDet.setText(d);
        LinearLayout.LayoutParams a = (LinearLayout.LayoutParams) fontFill.getLayoutParams();
        a.weight = Math.max(0.001f, p);
        fontFill.setLayoutParams(a);
        LinearLayout.LayoutParams b = (LinearLayout.LayoutParams) fontRest.getLayoutParams();
        b.weight = Math.max(0.001f, 100 - p);
        fontRest.setLayoutParams(b);
        fontFill.setBackground(round(Theme.acc(), 5));
        fontTrack.setBackground(round(Theme.sep(), 5));
        fontPanel.setBackground(round(Theme.inner(), 12));
    }

    void fontProgOff() {
        fontPctVal = -1;
        runOnUiThread(() -> { if (fontPanel != null) fontPanel.setVisibility(View.GONE); });
    }

    /** 现在线跑多快，给进度卡当徽标用。 */
    String spdNow(DebugLink dl) {
        int b = dl.baud();
        return b >= 10000 ? (b / 1000) + "k" : "" + b;
    }

    void tabFont() {
        LinearLayout c = cardH("OpenDMR 字库与界面语言",
                "OpenDMR 从 0.10.1 起把「界面文字」和「字库」放到外部 Flash 的 0x280000 之后：\n"
                + "· 0x280000 起 8 个语言槽，一个 16 KB，槽里自带「DM32LANG」头；\n"
                + "· 0x2A0000 是字库目录（「DM32FDIR」那一扇区）；\n"
                + "· 0x2A1000 起是字库本体（中文 cjk.bin 3.95 MB，GB2312 全部 + 一级字粗体）。\n\n"
                + "这一页把 opendmr-languages 仓库里的 zh.json / cjk.bin 写进去：先写字库数据和它的目录，"
                + "最后写语言槽的头那一页，中途断电也不会留下半个能用的语言。\n"
                + "只对 OpenDMR 有效：中文优化版（RadioFoundry 树）自带字库，不读这一块；原厂没有这块空间。");
        c.addView(fontProgPanel());
        if (fontBusy && fontPctVal >= 0) paintProg(fontWhatVal, fontPctVal, fontSpdVal, fontDetVal);
        fontOut = text("", Theme.sub(), 12);
        fontOut.setPadding(0, dp(8), 0, 0);
        c.addView(fontOut);
        c.addView(button("① 读电台里的语言与字库（只读）", v -> fontRead()));
        // 2.23.22：②③ 把「选文件」吸进来（右边「换一份」），原 ④⑤ 两行撤掉
        addRowPick(c, "② 写入中文字库 cjk.bin", fontLocalNote("cjk.bin", true),
                "换一份", () -> fontAsk("font"), () -> pickFontFile(1004));
        addRowPick(c, "③ 写入中文界面 zh.json", fontLocalNote("zh.json", false),
                "换一份", () -> fontAsk("lang"), () -> pickFontFile(1005));
        addRowPick(c, "④ 只重建字库目录", "字库本体已经在电台里、只差目录时用", "写",
                () -> fontAsk("dir"), null);
        body.addView(c);

        LinearLayout c2 = cardH("写入期间要注意",
                "· 3.95 MB 走 375000 约 6 分钟（只跑得起 115200 时要二十多分钟）；上面那张进度卡会实时报百分比、速率、剩余时间和重写次数；别拔线、别锁屏太久（锁屏会被系统挂起线程）；\n"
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

    // ------------------------------------------------- HK6B / RadioFoundry 系：0xEC0000 外挂字库

    /**
     * HK6B 这类 RadioFoundry 树上的固件只带 8 位西文点阵：信道名里的中文它按 UTF-8 字节逐个往西文表里画，
     * 「东莞」就成了「ä¸œèŽž」。它认 0xEC0000 那块的外挂字库，装一份 16×16 的 GB2312 全字库就正常。
     * 这一页只做三件事：看一眼、写一份、回读对一遍。地址和格式都按文件头自带的指针核对，不合就不写。
     */
    // ================================================================ HK6B 离线地图

    boolean mapBusy;
    byte[] mapData;
    String mapSrc = "";
    TextView mapOut;

    void tabHkMap() {
        LinearLayout c = cardH("离线地图 · APRS Map（HK6B）",
                "HK6B 从 V11 P130 起自带「APRS Map」：电台数据区 0xB00000..0xF00000 有 4 MiB 放离线街道图，"
                + "一块最大 480 公里见方。地图包在官方地图页（haking-test.org/dm32uv/mapas）挑区域、转换、导出 .hk6bmap，"
                + "传到手机后由这一页写进电台。\n\n"
                + "· 地图写在数据 flash 上，只有 boot ROM（关机再开机）能写，和刷机一样要重启一次电台；\n"
                + "· 写前按官方格式核一遍：HK6BMAP1 魔数、头长 64、头里的总长和文件一致、body 的 CRC32 对得上；\n"
                + "· 写前先读电台里现在的地图头，把它原来的名字打出来；\n"
                + "· 只写和电台不一样的扇区（逐扇区比 CRC），写完整段复查，只动 0xB00000..0xF00000。");
        c.addView(fontProgPanel());
        if (mapBusy && fontPctVal >= 0) paintProg(fontWhatVal, fontPctVal, fontSpdVal, fontDetVal);
        mapOut = text(mapData == null ? "还没选地图包。"
                : "已选：" + mapSrc + "（" + Firmware.pretty(mapData.length) + "）", Theme.sub(), 12);
        mapOut.setPadding(0, dp(8), 0, 0);
        c.addView(mapOut);
        c.addView(button("① 选 .hk6bmap（系统选择器 / 手机里直接挑）", v -> mapPick()));
        c.addView(button("② 写进电台（先关电台，再开机）", v -> mapAsk()));
        body.addView(c);

        LinearLayout c2 = cardH("写坏了会怎样",
                "地图区只放地图，写坏了电台照样开机、照样收发 —— 「APRS Map」里显示没地图而已，重写一次就回来。\n\n"
                + "· 地图包必须来自官方地图页导出的 .hk6bmap：自己改过的文件 CRC 一定对不上，这一页会直接拒写；\n"
                + "· 固件低于 V11 P130 没有 APRS Map 这个 app，写进去也看不见，先刷到 P130 以上。");
        body.addView(c2);
    }

    /** 选包：先给两个入口（系统选择器 / 手机里翻），选完统一走 mapLoad。 */
    void mapPick() {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("系统选择器（文件管理器 / 下载）\u203A",
                "用系统的文件界面挑 .hk6bmap，微信/QQ 收的文件也能选到", C_BLUE, false, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try {
                startActivityForResult(Intent.createChooser(i, "选 .hk6bmap"), 1007);
            } catch (Throwable t) {
                toastLong("这台机器没有文件选择器：" + em(t));
            }
        }, null));
        items.add(new MenuItem("手机里直接挑  \u203A",
                "只在 Download/DM32、Download 和本 App 的目录里找 .hk6bmap", C_BLUE, false,
                this::mapPickFromPhone, null));
        menuSheet("选地图包", "地图包要在官方地图页 haking-test.org/dm32uv/mapas 导出，"
                + "名字以 .hk6bmap 结尾；传进手机后在这里挑。", items);
    }

    void mapPickFromPhone() {
        final java.util.List<java.io.File> all = new java.util.ArrayList<>();
        java.io.File dir = getExternalFilesDir(null);
        java.io.File[] dirs = {
                new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS), DM_ROOT),
                new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS), DM_FW),
                new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS), DM_BK),
                dir, dir == null ? null : new java.io.File(dir, "backup"),
                new java.io.File(android.os.Environment.getExternalStorageDirectory(), "Download")
        };
        final java.util.List<String> names = new java.util.ArrayList<>();
        for (java.io.File d : dirs) {
            if (d == null || !d.isDirectory()) continue;
            java.io.File[] fs = d.listFiles();
            if (fs == null) continue;
            for (java.io.File f : fs) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".hk6bmap")) {
                    all.add(f);
                    names.add(f.getName() + "（" + Firmware.pretty((int) f.length()) + "）");
                }
            }
        }
        if (all.isEmpty()) {
            toastLong("这几个目录里没有 .hk6bmap：用系统选择器挑，或者先把文件放进 Download/DM32");
            say("找过：Download/DM32、" + (dir == null ? "" : dir.getAbsolutePath()) + "/backup、Download");
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            final java.io.File f = all.get(i);
            items.add(new MenuItem(names.get(i), f.getAbsolutePath(), C_BLUE, false, () -> mapLoad(f), null));
        }
        menuSheet("手机里的地图包", "点一份就按官方格式先自检，通过才问要不要写。", items);
    }

    void mapLoad(final Uri u) {
        bg(() -> {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(u);
                if (in == null) throw new java.io.IOException("这个位置打不开（系统没给读权限）");
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                in.close();
                byte[] raw = o.toByteArray();
                say("地图包读进来了：" + Firmware.pretty(raw.length) + "　" + u);
                mapTake(raw, String.valueOf(u));
            } catch (Throwable t) {
                say("读文件失败：" + em(t));
                runOnUiThread(() -> toastLong("读文件失败：" + em(t)));
            }
        });
    }

    void mapLoad(java.io.File f) {
        try {
            byte[] b = readAll(f);
            if (b.length > HkMap.MAX + 65536) {
                say("这个文件 " + Firmware.pretty(b.length) + "，比地图区还大，不读了");
                toastLong("文件太大，不像地图包");
                return;
            }
            String from = f.getAbsolutePath();
            say("地图包读进来了：" + Firmware.pretty(b.length) + "　" + from);
            mapTake(b, from);
        } catch (Throwable t) {
            say("读文件失败：" + em(t));
            toastLong("读文件失败：" + em(t));
        }
    }

    /** 自检 + 落盘（存一份在手机，重装 App 还在）+ 问要不要现在写。 */
    void mapTake(byte[] b, String from) {
        String bad = HkMap.check(b);
        if (bad != null) {
            say("这份不能写：" + bad);
            runOnUiThread(() -> lockEnd("离线地图", "这份地图包不能写", bad, false, null));
            return;
        }
        HkMap.Info info = HkMap.parse(b);
        int padded = ((b.length + 4095) / 4096) * 4096;
        if (padded > HkMap.MAX) {
            String msg = "按 4 KB 补齐后 " + Firmware.pretty(padded) + "，超过地图区 4 MiB：这份装不进去";
            say(msg);
            final String m2 = msg;
            runOnUiThread(() -> lockEnd("离线地图", "装不下", m2, false, null));
            return;
        }
        mapData = b;
        mapSrc = from;
        fontKeep("hk6b-离线地图.hk6bmap", b);
        say("自检通过：" + info.text() + "，装得下（地图区 4 MiB）");
        runOnUiThread(() -> {
            if (mapOut != null) mapOut.setText("已选：" + from + "（" + Firmware.pretty(b.length) + "）");
            themed().setTitle("写这份地图？")
                    .setMessage("· 文件：" + Firmware.pretty(b.length) + "\n"
                            + "· 名字：" + (info.name.isEmpty() ? "（没写）" : info.name) + "\n"
                            + "· 写到电台：0xB00000 起，按 4 KB 对齐\n\n"
                            + "地图只有 boot ROM 能写，所以要重启一次电台：\n"
                            + "① 现在把电台关掉　② 写频线插到底　③ 按住 PTT+SK1 开机（绿 LED、黑屏就松手）\n\n"
                            + "点「知道了」以后 App 会等 90 秒。只写地图区，程序区和码表不动。")
                    .setNegativeButton("再想想", null)
                    .setPositiveButton("知道了", (d, w) -> mapAsk())
                    .show();
        });
    }

    void mapAsk() {
        if (mapData == null) {
            say("还没选地图包：先在上面「① 选 .hk6bmap」里挑一个");
            showTab(1);
            return;
        }
        if (mapBusy) { say("正在写地图，等这一轮结束"); return; }
        final HkMap.Info info = HkMap.parse(mapData);
        themed().setTitle("现在就写？电台要重启一次")
                .setMessage("装进去的是：" + (info == null ? "地图包" : info.text()) + "\n\n"
                        + "① 把电台关掉\n② 写频线插到底\n③ 开机，一个键都不按\n\n"
                        + "点「开始」以后 App 开始等电台进 boot ROM（最多 90 秒）。"
                        + "写完会自动复位电台，回来的就是普通开机。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开始", (d, w) -> doMapWrite())
                .show();
    }

    /** 真写：boot ROM → stub → 看旧地图头 → 只写变化的扇区 → 整段复查 → 复位。 */
    void doMapWrite() {
        final byte[] pack = mapData;
        if (pack == null) { say("还没选地图包"); return; }
        if (mapBusy) { say("正在写地图，等这一轮结束"); return; }
        mapBusy = true;
        cancel = false;
        ui(() -> {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(0);
            hint.setText("准备中……");
        });
        bgLine("写离线地图", () -> {
            try {
                byte[] stub = assetFile("c7000-stub.bin");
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
                        hint.post(() -> hint.setText("写地图扇区 " + done + " / " + total));
                        fontProg("地图扇区 " + done + " / " + total, pct, "", "");
                    }
                    public boolean cancelled() { return cancel; }
                };
                RomLoader rl = new RomLoader(p, cb);
                hint.post(() -> hint.setText("现在开机（不按键）"));
                say("按这个顺序：① 电台关掉　② 线插到底　③ 按住 PTT+SK1 开机；最多等 90 秒");
                rl.enter(stub, 90);
                hint.post(() -> hint.setText("ROM 已接管，正在认 flash"));
                rl.configure();

                try {
                    say("数据 flash（地图区在这片）：" + rl.checkDataId());
                } catch (FlashError e) {
                    say("数据 flash 认不出来：" + e.getMessage());
                }

                // 先看电台里现在是什么地图
                try {
                    byte[] old = rl.readData(HkMap.ADDR, 4096);
                    HkMap.Info oi = HkMap.parse(old);
                    if (oi == null) say("电台现在的地图区没有 HK6BMAP1 头（空着，或者放的是别的东西）");
                    else say("电台现在的地图：" + oi.text());
                } catch (FlashError e) {
                    say("读旧地图头没成功（不影响写）：" + e.getMessage());
                }

                int pad = ((pack.length + 4095) / 4096) * 4096;
                byte[] img = new byte[pad];
                java.util.Arrays.fill(img, (byte) 0xFF);
                System.arraycopy(pack, 0, img, 0, pack.length);
                say("地图 " + Firmware.pretty(pack.length) + "，按 4 KB 补齐到 " + Firmware.pretty(pad));
                int written = rl.writeData(img, HkMap.ADDR);
                say("写完：" + written + " 个扇区是新写的，整段回读一致");
                rl.resetChip();
                ui(() -> {
                    bar.setVisibility(View.GONE);
                    hint.setText("地图写完了（" + written + " 个扇区），电台已复位，开机进「APRS Map」看");
                });
                lockEnd("离线地图", "写完了",
                        "· 地图：" + Firmware.pretty(pack.length) + "，新写 " + written + " 个扇区\n"
                                + "· 只动了 0xB00000..0xF00000，程序区和码表一个字节没碰\n"
                                + "· 电台已软复位，回正常开机进 APRS Map 看", true, null);
            } catch (FlashError e) {
                final String m = e.getMessage();
                say("失败：" + m);
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("失败：" + Loader.brief(m)); });
                lockEnd("离线地图", "写失败", m, false, null);
            } catch (Throwable t) {
                final String m = em(t);
                say("失败：" + m);
                ui(() -> { bar.setVisibility(View.GONE); hint.setText("失败：" + m); });
                lockEnd("离线地图", "写失败", m, false, null);
            } finally {
                try { closePort(); } catch (Throwable ignored) { }
                mapBusy = false;
            }
        });
    }

    void tabHkFont() {
        LinearLayout c = cardH("外挂字库 · 让 HK6B 显示中文",
                "HK6B（RadioFoundry 树）自带的是 8 位西文点阵：信道名里的中文它按 UTF-8 字节一个个画，"
                + "「东莞」的 6 个字节就画成「ä¸œèŽž」。它认 0xEC0000 这块的外挂字库 —— "
                + "一份 16×16、GB2312 全部 6763 字的点阵（228 KB）装进去，中文名就正常了。\n"
                + "· 写入范围 0xEC0000 起 0x39000，写前先把旧内容读下来存进手机，写坏了能回滚；\n"
                + "· 写前按文件头里的三个指针核对地址，不对就拒写（防止把别的东西盖掉）；\n"
                + "· 写完整片回读比 CRC，哪个扇区不对会点出来。\n\n"
                + "只对 HK6B 这类固件有意义：中文优化版自带字库不用装，原厂 / OpenDMR / WaveX 不读这块。");
        c.addView(fontProgPanel());
        if (fontBusy && fontPctVal >= 0) paintProg(fontWhatVal, fontPctVal, fontSpdVal, fontDetVal);
        hkOut = text(hkData == null ? "还没选字库文件。"
                : "已选：" + hkSrc + "（" + Firmware.pretty(hkData.length) + "）", Theme.sub(), 12);
        hkOut.setPadding(0, dp(8), 0, 0);
        c.addView(hkOut);
        c.addView(button("① 看电台 0xEC0000 现在有什么（只读）", v -> hkProbe()));
        c.addView(button("② 选外挂字库 .bin 并写入（系统选择器 / 手机里直接挑）", v -> hkPick()));
        c.addView(button("③ 回读校验（拿手机里存的那份对一遍）", v -> hkVerify()));
        body.addView(c);

        LinearLayout c2 = cardH("装完还是不显示中文？",
                "那说明这一版固件没读 0xEC0000（不同 fork 的落点可能不一样）。\n\n"
                + "· 先点 ① 看这一块现在是不是「H6FN」：是，说明位置对，只是固件没启用；不是，说明这个 fork 换了地址；\n"
                + "· 把 ① 的输出发我，我按它的固件镜像去找读字库那段代码，再定地址；\n"
                + "· 写坏了不要紧：勾「读写完自动让电台回正常界面」照样能开机，回来用 ② 重写或者用存下的那份回滚。");
        body.addView(c2);
    }

    void hkSetOut(String s) {
        runOnUiThread(() -> {
            if (hkOut != null) hkOut.setText(s);
        });
    }

    /** ① 只读：看 0xEC0000 的头像不像外挂字库，顺手查「东莞」在不在码表里。 */
    void hkProbe() {
        if (hkBusy) {
            say("正在写，等这一次完了再看");
            return;
        }
        bgLine("读电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            try {
                DebugLink dl = new DebugLink(p, 6000);
                say("读 0xEC0000 的头 256 字节…");
                byte[] head = dl.cpsReadBig(10, HkFont.ADDR, 256, 2);
                if (head == null || head.length < HkFont.HEAD) {
                    throw new FlashError("0xEC0000 读不回来（" + (head == null ? 0 : head.length)
                            + " 字节）：这块可能不可读，或者固件把总线占着");
                }
                HkFont.Info info = HkFont.parse(head);
                if (info == null) {
                    String got = HkFont.ascii(head, 0, 8);
                    say("0xEC0000 开头 8 个字节是「" + got + "」，不是 H6FN —— 这一块现在没有外挂字库");
                    hkSetOut("0xEC0000 现在是空的（头：" + got + "）");
                    final String body = "读回来的是「" + got + "」，不是 H6FN。\n\n"
                            + "可能：\n· 这块从来没写过字库（正常，点 ② 装一份）；\n"
                            + "· 这个 fork 的字库不在 0xEC0000（那就别写，把这段发我，我去镜像里找）。\n\n"
                            + "十六进制前 32 字节：\n" + hex(head, 32);
                    runOnUiThread(() -> textSheet("0xEC0000 不是外挂字库", body));
                    return;
                }
                say("0xEC0000 上有外挂字库：" + info.text());
                // 码表在 info.p2，读够 6763×2 字节，看看「东」「莞」在不在
                int tblOff = info.p2 - HkFont.ADDR;
                boolean hasDong = false, hasWan = false;
                if (tblOff > 0 && tblOff + 2 * info.count <= HkFont.MAX) {
                    int need = 2 * info.count;
                    byte[] tbl = new byte[need];
                    for (int o = 0; o < need; o += 4096) {
                        int n = Math.min(4096, need - o);
                        byte[] s = dl.cpsReadBig(10, info.p2 + o, n, 2);
                        if (s == null || s.length < n) throw new FlashError("码表读到 +0x"
                                + Integer.toHexString(o).toUpperCase() + " 断了");
                        System.arraycopy(s, 0, tbl, o, n);
                    }
                    hasDong = hkHas(tbl, info.count, 0x4E1C);
                    hasWan = hkHas(tbl, info.count, 0x839E);
                }
                final HkFont.Info fi = info;
                final boolean d = hasDong, w = hasWan;
                say("码表里「东」" + (d ? "有" : "没有") + " ·「莞」" + (w ? "有" : "没有"));
                hkSetOut("0xEC0000 已有字库：" + info.text() + "（东莞：" + (d && w ? "能显示" : "缺字") + "）");
                final String body = "0xEC0000 上现在是一份外挂字库：\n"
                        + "· " + fi.text() + "\n"
                        + "· 第一个字：" + HkFont.firstChar(fi)
                        + "（0x" + Integer.toHexString(fi.first).toUpperCase() + "）\n"
                        + "· 三个指针：0x" + Integer.toHexString(fi.p1).toUpperCase()
                        + " / 0x" + Integer.toHexString(fi.p2).toUpperCase()
                        + " / 0x" + Integer.toHexString(fi.p3).toUpperCase() + "\n"
                        + "· 「东」" + (d ? "在" : "不在") + "码表 ·「莞」" + (w ? "在" : "不在") + "码表\n\n"
                        + (d && w ? "这份已经覆盖「东莞」，装上就能显示；想换字体再点 ②。"
                        : "这份缺字，信道名里那几个字还是画不出来，点 ② 换一份全的。");
                runOnUiThread(() -> textSheet("这一块已经有字库了", body));
            } catch (Throwable t) {
                final String msg = em(t);
                say("读 0xEC0000 没成：" + msg);
                runOnUiThread(() -> lockEnd("外挂字库", "读不出来", msg, false, null));
            }
        });
    }

    static boolean hkHas(byte[] tbl, int count, int cp) {
        int lo = 0, hi = count - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int v = (tbl[2 * mid] & 0xFF) | ((tbl[2 * mid + 1] & 0xFF) << 8);
            if (v == cp) return true;
            if (v < cp) lo = mid + 1; else hi = mid - 1;
        }
        return false;
    }

    static String hex(byte[] b, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n && i < b.length; i++) {
            if (i > 0 && i % 16 == 0) s.append('\n');
            s.append(String.format("%02X ", b[i] & 0xFF));
        }
        return s.toString().trim();
    }

    /** ② 选文件：两个入口都留着（系统选择器会把 .bin 藏起来的时候用「手机里直接挑」）。 */
    void hkPick() {
        if (hkBusy) {
            say("正在写，等这一次完了再选");
            return;
        }
        themed().setTitle("外挂字库 .bin 从哪儿拿？")
                .setMessage("要的是 HK6B 那份 16×16、约 228 KB 的字库（头 4 个字节是 H6FN）。\n\n"
                        + "· 系统文件选择器：所有文件都列出来，.bin 一般在「下载」里；\n"
                        + "· 手机里直接挑：只列 App 认得的 .bin（含下载区和 App 自己存过的那份），系统把 .bin 藏起来时用这个。")
                .setNegativeButton("算了", null)
                .setNeutralButton("系统选择器", (d, w) -> pickSystem(true, true))
                .setPositiveButton("手机里直接挑", (d, w) -> pickFromPhone(true, true))
                .show();
    }

    /** 选中的外挂字库：读进来 → 自检 → 存手机 → 确认框里把要写什么讲清楚 → 写。 */
    void hkLoad(final Uri u, final File f) {
        bg(() -> {
            try {
                byte[] raw;
                String from;
                if (u != null) {
                    java.io.InputStream in = getContentResolver().openInputStream(u);
                    if (in == null) throw new java.io.IOException("这个位置打不开（系统没给读权限）");
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    in.close();
                    raw = o.toByteArray();
                    from = String.valueOf(u);
                } else {
                    raw = readAll(f);
                    from = f.getAbsolutePath();
                }
                say("字库文件读进来了：" + Firmware.pretty(raw.length) + "　" + from);
                say("头 8 个字节：" + HkFont.ascii(raw, 0, 8) + "（要 H6FN 才是这份外挂字库）");
                String bad = HkFont.check(raw);
                if (bad != null) {
                    say("这份不能写：" + bad);
                    runOnUiThread(() -> lockEnd("外挂字库", "这份文件不能写", bad, false, null));
                    return;
                }
                HkFont.Info info = HkFont.parse(raw);
                hkData = raw;
                hkSrc = from;
                fontKeep("hk6b-外挂字库.bin", raw);
                say("自检通过：" + info.text());
                runOnUiThread(() -> {
                    tabHkFont();
                    themed().setTitle("写这份外挂字库？")
                            .setMessage("· 文件：" + Firmware.pretty(raw.length) + "\n"
                                    + "· " + info.text() + "\n"
                                    + "· 写到：0x" + Integer.toHexString(HkFont.ADDR).toUpperCase()
                                    + " … 0x" + Integer.toHexString(HkFont.ADDR + raw.length).toUpperCase() + "\n\n"
                                    + "写前会把这块旧内容读下来存进手机（「写回前_外挂字库_0xEC0000.bin」），"
                                    + "写坏了能用备份写回。全速 375k 大约 1 分钟。")
                            .setNegativeButton("再想想", null)
                            .setPositiveButton("写进去", (d, w) -> hkWrite())
                            .show();
                });
            } catch (Throwable t) {
                final String msg = em(t);
                say("读文件失败：" + msg);
                runOnUiThread(() -> lockEnd("外挂字库", "文件读不进来", msg, false, null));
            }
        });
    }

    /** ② 真写：提速 → 存旧内容 → 整片写 → 回读比 CRC → 收尾（让电台回正常界面）。 */
    void hkWrite() {
        final byte[] data = hkData;
        if (hkBusy) {
            say("还在写，等这一次完了再来");
            return;
        }
        if (data == null) {
            say("先选一份外挂字库");
            return;
        }
        hkBusy = true;
        bgLine("写外挂字库", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                hkBusy = false;
                noCable();
                return;
            }
            DebugLink dl = null;
            try {
                dl = new DebugLink(p, 6000);
                speedUpForWrite(dl, "外挂字库");
                // 写前存旧内容：这块是独立区，读下来最省事，写坏了直接写回
                byte[] old = null;
                try {
                    old = hkReadAll(dl, "读旧内容");
                } catch (Throwable t) {
                    say("旧内容读不下来（" + em(t) + "），这次不存快照，直接写");
                }
                if (old != null) {
                    save("写回前_外挂字库_0xEC0000.bin", old);
                    say("旧内容已存进手机：" + Firmware.pretty(old.length));
                }
                say("开始写 0x" + Integer.toHexString(HkFont.ADDR).toUpperCase()
                        + "，" + Firmware.pretty(data.length) + "…");
                writeRange(dl, HkFont.ADDR, data, "外挂字库");
                dl.speedDown();
                say("写完，整片回读比对…");
                byte[] back = hkReadAll(dl, "回读");
                hkSetOut("回读比对中…");
                int bad = 0, firstBad = -1;
                for (int off = 0; off < data.length; off += 4096) {
                    int n = Math.min(4096, data.length - off);
                    if (FontPack.crc32(back, off, n) != FontPack.crc32(data, off, n)) {
                        bad++;
                        if (firstBad < 0) firstBad = off;
                    }
                }
                HkFont.Info info = HkFont.parse(data);
                if (bad > 0) {
                    throw new FlashError("回读有 " + bad + " 个扇区对不上，第一个在 0x"
                            + Integer.toHexString(HkFont.ADDR + firstBad).toUpperCase()
                            + "。这块闪存可能有坏块，重写一次通常就好；不行就用存下的那份回滚。");
                }
                say("整片回读一致：" + Firmware.pretty(data.length) + "，" + info.text());
                hkSetOut("写好了：" + info.text() + "（回读一致）");
                final String tip = wrapUpRadio();
                final String txt = info.text();
                runOnUiThread(() -> lockEnd("外挂字库", "装好了",
                        "0x" + Integer.toHexString(HkFont.ADDR).toUpperCase() + " 现在是你这份字库：" + txt
                                + "，整片回读 CRC 一致。\n\n"
                                + "接着看信道名：中文应该正常显示了。\n"
                                + "如果还是「ä¸œèŽž」，说明这版固件没读这块 —— 回这一页点 ①，把输出发我，"
                                + "我去它的固件镜像里找读字库的那段。" + tip, true, null));
            } catch (Throwable t) {
                final String msg = em(t);
                say("写外挂字库失败：" + msg);
                hkSetOut("没写成：" + msg);
                runOnUiThread(() -> lockEnd("外挂字库", "没写成", msg
                        + "\n\n电台没坏：这块是外挂区，退回正常界面照旧能用；"
                        + "手机里存着写前那份（「写回前_外挂字库_0xEC0000.bin」），要回滚说一声。", false, null));
            } finally {
                hkBusy = false;
            }
        });
    }

    /** ③ 回读校验：优先用内存里那份，没有就用手机里存的，再没有就直接读电台报 CRC。 */
    void hkVerify() {
        if (hkBusy) {
            say("正在写，等这一次完了再校验");
            return;
        }
        final byte[] mine = hkData;
        bgLine("校验外挂字库", () -> {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            try {
                byte[] want = mine;
                if (want == null) {
                    File f = fontFile("hk6b-外挂字库.bin");
                    if (f.isFile()) want = readAll(f);
                }
                DebugLink dl = new DebugLink(p, 6000);
                byte[] back = hkReadAll(dl, "回读");
                HkFont.Info got = HkFont.parse(back);
                if (got == null) {
                    throw new FlashError("0xEC0000 上读回来的头不是 H6FN：这块现在没有外挂字库");
                }
                int crc = FontPack.crc32(back, 0, back.length);
                String line = "电台：" + got.text() + " · CRC32 0x" + Integer.toHexString(crc).toUpperCase();
                if (want == null) {
                    say(line);
                    hkSetOut(line);
                    final String body = line + "\n\n手机里没存字库文件，所以只报了电台这边的头和 CRC。"
                            + "\n想逐字节比，先点 ② 选一次文件。";
                    runOnUiThread(() -> textSheet("电台里的外挂字库", body));
                    return;
                }
                int bad = 0, firstBad = -1;
                for (int off = 0; off < want.length; off += 4096) {
                    int n = Math.min(4096, want.length - off);
                    if (FontPack.crc32(back, off, n) != FontPack.crc32(want, off, n)) {
                        bad++;
                        if (firstBad < 0) firstBad = off;
                    }
                }
                final int fb = firstBad;
                final int nb = bad;
                final int wl = want.length;
                final String txt = got.text();
                if (bad == 0) {
                    say("和手机里那份逐扇区一致：" + Firmware.pretty(want.length));
                    hkSetOut("一致：" + txt);
                    runOnUiThread(() -> lockEnd("外挂字库", "电台里这份是对的",
                            "0x" + Integer.toHexString(HkFont.ADDR).toUpperCase() + " 和手机里那份逐扇区一致（"
                                    + Firmware.pretty(wl) + "）。\n\n" + txt, true, null));
                } else {
                    say("有 " + nb + " 个扇区不一样");
                    runOnUiThread(() -> lockEnd("外挂字库", "对不上",
                            "有 " + nb + " 个扇区不一样，第一个在 0x"
                                    + Integer.toHexString(HkFont.ADDR + fb).toUpperCase()
                                    + "。\n\n点 ② 重写一次，或者用「写回前_外挂字库_0xEC0000.bin」回滚。", false, null));
                }
            } catch (Throwable t) {
                final String msg = em(t);
                say("校验没成：" + msg);
                runOnUiThread(() -> lockEnd("外挂字库", "校验不了", msg, false, null));
            }
        });
    }

    /** 把 0xEC0000 起 0x39000 整片读下来（写前快照 / 写完回读都用它）。 */
    byte[] hkReadAll(DebugLink dl, String why) throws FlashError {
        byte[] out = new byte[HkFont.MAX];
        int n = (HkFont.MAX + 4095) / 4096;
        for (int i = 0; i < n; i++) {
            int at = HkFont.ADDR + i * 4096;
            byte[] s = dl.cpsReadBig(10, at, 4096, 2);
            if (s == null || s.length < 4096) {
                throw new FlashError(why + "：0x" + Integer.toHexString(at).toUpperCase()
                        + " 只读到 " + (s == null ? 0 : s.length) + " 字节");
            }
            System.arraycopy(s, 0, out, i * 4096, 4096);
            fontProg("外挂字库", i * 100 / n, spdNow(dl), why + " · " + Firmware.pretty((i + 1) * 4096)
                    + " / " + Firmware.pretty(HkFont.MAX));
        }
        return out;
    }

    /** ②③ 行下面那行小字：手机里有没有这份、多大、什么时候下的。 */
    String fontLocalNote(String file, boolean font) {
        byte[] local = fontLocal(file);
        if (local == null) {
            return font ? "3.95 MB · 约 6 分钟 · 手机里还没有，点「换一份」挑或下"
                    : "16 KB · 几秒 · 手机里还没有，点「换一份」挑或下";
        }
        File lf = fontFile(file);
        String when = android.text.format.DateFormat.format("MM-dd HH:mm", lf.lastModified()).toString();
        return Firmware.pretty(local.length) + (font ? " · 约 6 分钟" : " · 几秒") + " · 手机里这份 " + when;
    }

    void pickFontFile(int req) {
        if (fontBusy) {
            say("正在写，等这一次完了再选");
            return;
        }
        final boolean font = req == 1004;
        themed().setTitle(font ? "字库 .bin 从哪儿拿？" : "语言 .json 从哪儿拿？")
                .setMessage(font
                        ? "两处都能选：\n\n"
                        + "· 系统文件选择器：所有文件都列出来，.bin 在「下载」或「其他」那一栏里；\n"
                        + "· 手机里直接挑：只列 App 认得出来的 .bin（含 Downloads 和 App 自己存的那份），系统把 .bin 藏起来的时候用这个。"
                        : "两处都能选：\n\n"
                        + "· 系统文件选择器：所有文件都列出来，.json 一般在「下载」里；\n"
                        + "· 手机里直接挑：只列 .json / .txt，绕过有些系统把 json 当未知文件的毛病。")
                .setNegativeButton("算了", null)
                .setNeutralButton("系统选择器", (d, w) -> pickSystem(font))
                .setPositiveButton("手机里直接挑", (d, w) -> pickFromPhone(font))
                .show();
    }

    /** 系统文件选择器：OPEN_DOCUMENT + 白名单，不按后缀卡（很多 ROM 的 GET_CONTENT 会把 .json 藏起来）。 */
    void pickSystem(boolean font) {
        pickSystem(font, false);
    }

    void pickSystem(final boolean font, final boolean hk) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/json", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(i, hk ? 1006 : (font ? 1004 : 1005));
        } catch (Throwable t) {
            say("这台没有能挑文件的地方（" + em(t) + "），改用「手机里直接挑」");
            pickFromPhone(font, hk);
        }
    }

    /** 手机里直接挑：App 自己的 fonts 目录 + MediaStore 的下载区，按后缀过滤，不依赖系统选择器。 */
    void pickFromPhone(final boolean font) {
        pickFromPhone(font, false);
    }

    void pickFromPhone(final boolean font, final boolean hk) {
        bg(() -> {
            final java.util.List<Object[]> hits = new java.util.ArrayList<>();   // {显示名, Uri(可空), File(可空), 字节数}
            // 1) App 自己的目录（下载过一次就一直在）
            File d = new File(getExternalFilesDir(null), "fonts");
            if (d.isDirectory()) {
                File[] fs = d.listFiles();
                if (fs != null) for (File f : fs) {
                    if (f.isFile() && wantName(f.getName(), font))
                        hits.add(new Object[]{f.getName() + "（App 里存的）", null, f, f.length()});
                }
            }
            // 2) 下载区：API 29+ 走 MediaStore，不用存储权限
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    String[] proj = {MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME,
                            MediaStore.Downloads.SIZE};
                    android.database.Cursor c = getContentResolver().query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, null, null,
                            MediaStore.Downloads.DATE_MODIFIED + " DESC");
                    if (c != null) {
                        while (c.moveToNext() && hits.size() < 80) {
                            long id = c.getLong(0);
                            String nm = c.getString(1);
                            long sz = c.isNull(2) ? 0 : c.getLong(2);
                            if (nm == null || !wantName(nm, font)) continue;
                            Uri u = android.content.ContentUris.withAppendedId(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                            hits.add(new Object[]{nm, u, null, sz});
                        }
                        c.close();
                    }
                } else {
                    File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    java.util.List<File> todo = new java.util.ArrayList<>();
                    if (dl != null) todo.add(dl);
                    todo.add(new File(dl, "DM32"));
                    for (File dir : todo) {
                        File[] fs = dir == null ? null : dir.listFiles();
                        if (fs == null) continue;
                        for (File f : fs) if (f.isFile() && wantName(f.getName(), font))
                            hits.add(new Object[]{f.getName(), null, f, f.length()});
                    }
                }
            } catch (Throwable t) {
                say("翻下载目录没成（" + em(t) + "），只列 App 里的");
            }
            if (hits.isEmpty()) {
                say("没找到 " + (font ? ".bin" : ".json/.txt") + "：把文件放到「下载」里再来，或者用系统选择器");
                runOnUiThread(() -> lockEnd(hk ? "外挂字库" : "字库", "手机里没找到能用的文件",
                        "翻了两处：\n· App 自己的 files/fonts\n· 「下载」（含 下载/DM32）\n\n"
                                + "都没有 " + (font ? ".bin" : ".json / .txt") + "。\n"
                                + (hk ? "把 HK6B 那份字库存到「下载」里再来一次，或者用系统选择器挑。"
                                : "要么点「④/⑤」用系统选择器挑，要么把文件先存到「下载」目录再来一次。"), false, null));
                return;
            }
            runOnUiThread(() -> {
                java.util.List<MenuItem> items = new java.util.ArrayList<>();
                for (final Object[] h : hits) {
                    String where = h[1] != null ? "下载区" : String.valueOf(h[2]);
                    items.add(new MenuItem(h[0] + "　" + Firmware.pretty((int) Math.min(Integer.MAX_VALUE, (Long) h[3])),
                            where, C_GREY, () -> {
                                if (hk) hkLoad((Uri) h[1], (File) h[2]);
                                else loadPicked(font, (Uri) h[1], (File) h[2]);
                            }));
                }
                menuSheet(hk ? "选一个外挂字库 .bin" : (font ? "选一个字库 .bin" : "选一个语言 .json"),
                        "只列了 App 认得的 " + (font ? ".bin" : ".json / .txt") + "，点一行就用它写。"
                                + "\n都是空的话，把文件放到「下载」里再回来。", items);
            });
        });
    }

    static boolean wantName(String name, boolean font) {
        String n = name == null ? "" : name.toLowerCase();
        if (font) return n.endsWith(".bin") || n.endsWith(".fnt");
        return n.endsWith(".json") || n.endsWith(".txt");
    }

    /** 选中的文件：读进来 → 先报诊断（字节数 + 头几个字节/前几十个字）→ 再交给写入流程。 */
    void loadPicked(final boolean font, final Uri u, final File f) {
        bg(() -> {
            try {
                byte[] raw;
                String from;
                if (u != null) {
                    java.io.InputStream in = getContentResolver().openInputStream(u);
                    if (in == null) throw new java.io.IOException("这个位置打不开（系统没给读权限）");
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    in.close();
                    raw = o.toByteArray();
                    from = String.valueOf(u);
                } else {
                    raw = readAll(f);
                    from = f.getAbsolutePath();
                }
                say((font ? "字库" : "语言") + "文件读进来了：" + Firmware.pretty(raw.length) + "　" + from);
                // 诊断行：让人一眼看出「选错了文件」还是「文件本身不对」
                if (font) {
                    String head = raw.length >= 8 ? new String(raw, 0, 8, "ISO-8859-1") : "";
                    say("头 8 个字节：" + head.replaceAll("[^\\x20-\\x7E]", ".") + "（要 DM32FNT1 才是字库）");
                } else {
                    String txt = new String(raw, "UTF-8");
                    if (txt.startsWith("\uFEFF")) txt = txt.substring(1);
                    String head = txt.length() > 60 ? txt.substring(0, 60) : txt;
                    say("前 60 个字：" + head.replace('\n', ' ').replace('\r', ' '));
                    if (!txt.contains("\"code\"")) say("⚠ 没找到 \"code\"：这多半不是语言文件（是不是选成 en.json 之外的东西了？）");
                    if (!txt.contains("\"strings\"")) say("⚠ 没找到 \"strings\" 段：这份不是界面文字包");
                    raw = txt.getBytes("UTF-8");
                }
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
            publishDm32(DM_FONT, name, data, true);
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
                        + "真机实测：全速 375000 约 6 分钟；中途掉了速会自己再提一次。每扇区都读 CRC 对账，丢包会自动重写那一段，中途别拔线。"
                        + "电台里原来的字库会被覆盖（只保留一套字库，这是固件自己的规矩）。\n\n"
                        + "手机完全连不上外网就点「④ 从手机里选字库 .bin」，用存好的文件写。"
                        : "从 opendmr-languages 仓库下 zh.json（连不上会自动走镜像），编成 16 KB 的语言槽，写进空槽（已经有 zh 就覆盖它）。\n\n"
                        + "十几秒就好。写之前会先看这一族是不是 OpenDMR。"))
                .setNegativeButton("算了", null)
                .setNeutralButton("手机里挑一份", (d, w) -> pickFontFile(dir ? 1004 : (font ? 1004 : 1005)))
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

    /**
     * 2.23.15：字库区在不在，看实物不看族名。返回 null = 0x2A1000 有 DM32FNT1 或 0x2A0000 有 DM32FDIR，
     * 这块语言区真在，可以写；否则返回一句「读到的是什么」，让人知道是选错族还是根本没这块。
     */
    String fontRegionWhy(Port p) {
        String head, dir;
        try {
            DebugLink dl = new DebugLink(p, 4000);
            dl.reloadLang();
            head = fontHeadAt(dl, FontPack.FONT_ADDR);
            dir = fontHeadAt(dl, FontPack.DIR_ADDR);
        } catch (Throwable t) {
            return "读 0x2A1000 没回应（" + em(t) + "）";
        }
        if (head.startsWith("DM32FNT1") || dir.startsWith("DM32FDIR")) return null;
        return "0x" + Integer.toHexString(FontPack.FONT_ADDR).toUpperCase() + " 头是「" + show8(head)
                + "」（要 DM32FNT1），0x" + Integer.toHexString(FontPack.DIR_ADDR).toUpperCase()
                + " 头是「" + show8(dir) + "」（要 DM32FDIR）";
    }

    /** 读某个地址开头的 8 个字节，读不到返回空串。 */
    String fontHeadAt(DebugLink dl, int addr) {
        try {
            byte[] b = dl.cpsReadBig(10, addr, 4096, 1);
            if (b == null || b.length < 8) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                int c = b[i] & 0xFF;
                sb.append(c >= 0x20 && c <= 0x7E ? (char) c : '.');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    static String show8(String s) {
        if (s == null || s.isEmpty()) return "读不到";
        return s.replaceAll("\\.+$", "") + (s.endsWith(".") ? "…" : "");
    }

    void fontWrite(final String kind, final byte[] data) {
        fontBusy = true;
        try {
            Port p = port != null ? port : cable();
            if (p == null) {
                noCable();
                return;
            }
            int fk = famKindLive(p);
            if (fk != 1) {
                // 2.23.15：族名只是「按签名猜」，实物才是准。先读 0x2A1000 / 0x2A0000 的头，
                // 真读到 DM32FNT1 / DM32FDIR 就说明语言区在，照写真话；读不到才拒，并把读到的原文说出来。
                final String bad = fontRegionWhy(p);
                if (bad != null) {
                    say("字库区不在这台上：" + bad + "（族名：" + famOf() + "）");
                    fontSetOut("这一族没有语言/字库区（" + famOf() + " · " + bad + "）");
                    final String fam = famOf();
                    runOnUiThread(() -> textSheet("这台没有语言 / 字库区",
                            "族名：" + fam + "\n实测：" + bad + "\n\n"
                                    + "0x280000 那块语言/字库区是 OpenDMR 0.10.1 以后才有的：\n"
                                    + "· 中文优化版（RadioFoundry 树）字库编在固件里，刷完就有，不用写；\n"
                                    + "· 原厂、WaveX 没有这块空间。\n\n"
                                    + "电台一点都没动。"));
                    return;
                }
                say("族名是「" + famOf() + "」，但 0x2A1000 上真读到了字库头，照写（实物为准）。");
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
                fontProg("字库目录", 30, spdNow(dl), "重写 0x2A0000 那一扇区…");
                int tries = writeSectorVerified(dl, FontPack.DIR_ADDR, sec);
                fontProg("字库目录", 70, spdNow(dl), "回读核对…");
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
                fontProg("字库目录", 100, spdNow(dl), "回读一致：" + after.get(0).name + " · " + after.get(0).mb());
                fontSetOut("目录已更新（" + after.get(0).name + " · " + after.get(0).mb() + "）");
                final String rName = real.name, rMb = real.mb();
                final String rTip = wrapUpRadio();
                runOnUiThread(() -> lockEnd("字库", "目录重建好了",
                        "0x2A0000 现在指向 0x" + Integer.toHexString(FontPack.FONT_ADDR) + " 的 " + rName
                                + "（" + rMb + "），长度和字库头对上了，回读一致。\n\n"
                                + (same ? "" : "手机里那份和电台里这份不是同一版本，这次只对齐了目录，字库本体没动。\n\n")
                                + "接着点「③ 写入中文界面 zh.json」，再到电台里选一次中文。" + rTip, true, null));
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
                final String fTip = wrapUpRadio();
                runOnUiThread(() -> lockEnd("字库", "字库写好了",
                        "cjk.bin 已经写进 0x" + Integer.toHexString(FontPack.FONT_ADDR) + "（" + f.mb() + "），"
                                + "字库目录改成只有它一条，回读一致。\n\n"
                                + "接下来写界面文字：点「③ 写入中文界面 zh.json」，之后到电台里选一次中文。" + fTip, true, null));
            } else {
                FontPack.Lang l = FontPack.parseLang(new String(data, "UTF-8"));
                byte[] slot = FontPack.buildSlot(l);
                say("语言 " + l.code + "（" + l.name + "）：" + l.strings.size() + " 条，编成 " + slot.length + " 字节的槽");
                int at = writeSlot(dl, slot);
                say("语言槽 #" + at + " 写完了，回读头合法。");
                fontSetOut("界面文字写完（" + l.code + " · " + l.strings.size() + " 条，槽 #" + at + "）");
                final String lTip = wrapUpRadio();
                runOnUiThread(() -> lockEnd("界面语言", "界面文字写好了",
                        "「" + l.name + "」（" + l.code + "）" + l.strings.size() + " 条写进语言槽 #" + at + "，头回读合法。\n\n"
                                + "到电台「设置 → 界面语言」里选一次它；没装对应字库的话，字会显示成「??」——那就再点「②」把字库写进去。" + lTip, true, null));
            }
            } finally {
                dl.speedDown();   // 收尾一定回 115200（电脑端工具也是这么收的）
            }
        } catch (Throwable t) {
            final String msg = em(t);
            say("写失败：" + msg);
            fontProgOff();
            fontSetOut("失败：" + msg);
            final String fTip2 = wrapUpRadio();
            runOnUiThread(() -> lockEnd("字库", "没写成", "原因：\n" + msg + "\n\n"
                    + "· 报「回 '-'」是电台拒写这一段（地址超出 0x280000–0x68C000，或者这版固件还没做语言区）；\n"
                    + "· 报「没吭声」多半是线松了、或者电台正在收发；\n"
                    + "· 已经写进去的部分不会让电台变砖：语言槽头没写之前不会被认，字库目录没改之前也不会被用。" + fTip2, false, null));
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
        int upTries = 0;                      // 掉回 115200 后重新提速：最多试 3 次，免得反复折腾
        final boolean canUp = dl.baud() != DebugLink.BAUD_BASE;   // 开头就没提上去的线，别再白试
        long t0 = System.currentTimeMillis();
        fontProg(what, 0, spdNow(dl), "0 / " + Firmware.pretty(data.length) + " · 准备开写");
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
            // 中途掉回 115200 的（某扇区重写、或线上抖了一下）隔 24 个扇区再提一次：
            // 提不成也不亏，继续慢跑；整趟最多试 3 次。
            if (canUp && dl.baud() == DebugLink.BAUD_BASE && upTries < 3 && n > 0 && n % 24 == 0
                    && off + 4096 < data.length) {
                upTries++;
                int b = speedUpQuiet(dl);
                say(b == DebugLink.BAUD_BASE
                        ? "  还是 115200（第 " + upTries + " 次提速没成），剩下的慢跑"
                        : "  重新提到 " + b + "，接着跑（第 " + upTries + " 次）");
            }
            if (n % 4 == 0 || off + 4096 >= data.length) {
                long ms = Math.max(1, System.currentTimeMillis() - t0);
                long left = (long) (data.length - done) * ms / Math.max(1, done) / 1000;
                fontProg(what, done * 100 / data.length, spdNow(dl),
                        Firmware.pretty(done) + " / " + Firmware.pretty(data.length)
                                + " · 还剩约 " + left / 60 + " 分 " + left % 60 + " 秒"
                                + (retries > 0 ? " · 重写 " + retries + " 次" : "")
                                + (skipped > 0 ? " · 跳过 " + skipped : ""));
            }
        }
        fontProg(what, 100, spdNow(dl), Firmware.pretty(done) + " / " + Firmware.pretty(data.length)
                + " · 全部写完，每扇区 CRC 都对上"
                + (retries > 0 ? "（重写 " + retries + " 次）" : ""));
        say(what + "：写完 " + Firmware.pretty(done) + "，每扇区 CRC 都对上了"
                + (skipped > 0 ? "（" + skipped + " 个扇区本来就是对的不重复写）" : "")
                + (retries > 0 ? "（中途重写 " + retries + " 次）" : ""));
    }

    /** 安静版提速：成败都只在返回的速率上体现，不给日志添噪声。 */
    int speedUpQuiet(DebugLink dl) {
        try {
            return dl.speedUp(() -> {
                try { dl.sectorCrc(FontPack.DIR_ADDR); return true; } catch (FlashError e) { return false; }
            });
        } catch (Throwable t) {
            return dl.baud();
        }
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
        fontProg("界面语言", 15, spdNow(dl), "写槽 #" + pick + " 的后三页…");
        for (int off = 4096; off < FontPack.SLOT_SIZE; off += 4096) {
            byte[] page = new byte[4096];
            System.arraycopy(slot, off, page, 0, 4096);
            writeSectorVerified(dl, base + off, page);
            fontProg("界面语言", 15 + (off - 4096) * 15 / (FontPack.SLOT_SIZE - 4096), spdNow(dl),
                    "槽 #" + pick + " · 写在 0x" + Integer.toHexString(base));
            Loader.sleep(40);
        }
        byte[] head = new byte[4096];
        System.arraycopy(slot, 0, head, 0, 4096);
        fontProg("界面语言", 80, spdNow(dl), "写槽 #" + pick + " 的头那一页…");
        writeSectorVerified(dl, base, head);
        dl.speedDown();   // 回 115200 再读回来对头
        dl.reloadLang();
        byte[] back = dl.cpsReadBig(10, base, 4096, 2);
        if (back == null || FontPack.slotCheck(back) < 0) throw new FlashError("语言槽写完回读头不合法");
        fontProg("界面语言", 100, spdNow(dl), "回读头合法，槽 #" + pick);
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
                publishDm32(DM_FW, fname, r.image, false);
                say("编好了：" + fname + " " + Firmware.pretty(r.image.length) + "，sha256 "
                        + r.sha256.substring(0, 16) + "…");
                final RfBuild.Result res = r;
                runOnUiThread(() -> {
                    rfBusy = false;
                    if (rfBtn != null) rfBtn.setText("重新生成");
                    if (rfOut != null) rfOut.setText("编好了：" + Firmware.pretty(res.image.length) + "，校验通过");
                    // 2.20.69：编完直接落选中，不再多弹一层
                    picked = res.image;
                    pickedName = fname;
                    selFw = null;
                    fwChosenByUser = true;
                    autoSwitchTried = true;
                    rfScreen = false;
                    picking = false;
                    scanLocal();
                    showTab(1);
                    say("已选中：" + fname + "（RadioFoundry " + res.version + "），回下面「一键刷入」才会写");
                    toastLong("已选中 " + fname);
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
            help = "已经下好的固件，点一行就选它；长按一行删掉那份镜像。\n"
                    + "每一份在「下载/DM32/固件」里都有一个同名副本，文件管理器能直接看到、拷走。想加新的回刷写页点「自定义 / 直链」。";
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
                // 不再用整条大红填充按钮：跟 iOS 风其它页一致，就一行红字
                addRowRed(c, "多选删除镜像（" + localFws.size() + " 份）", () -> {
                    final java.util.List<File> fs = new java.util.ArrayList<>(localFws);
                    multiDelete("多选删掉镜像", fs, false, () -> {
                        body.removeAllViews();
                        tabFwPicker("local");
                    });
                });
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
                // 用户主动要重拉：把「GitHub 连不上」的记性清掉，再给它一次机会
                Remote.resetGithubBlock();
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

    /** 进阶：换清单地址（放在「高级」页）。清单是刷写页「① 固件选择」里那些条目的来源。 */
    void manifestCard() {
        LinearLayout c = cardH("进阶：换清单地址",
                "平时不用管。刷写页「① 固件选择」里列的那些，都来自下面这份清单；手上有固件直链的话，去刷写页最下面那格粘就行。");
        c.addView(sectionTitle("清单地址"));
        c.addView(button("刷新清单", v -> {
            manifestToastWanted = true;
            toastLong("正在刷新清单…");
            rman = null;
            loadManifest(true);
        }));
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

    /** 正在下的那一份（按文件名去重）：同一下载被连点十几次会开十几条连接，全都在饿死，日志也刷成一片。 */
    static volatile String grabbingName = null;

    void grabRemote(Remote.Item it) {
        final String gk = it.fileName();
        final boolean hasLocalFile = new File(fwDir(), gk).isFile();
        if (!hasLocalFile) {
            synchronized (MainActivity.class) {
                if (gk.equals(grabbingName)) {
                    say("这一份已经在下了：" + gk + "，等它下完就行（别重复点）");
                    hint.post(() -> hint.setText("已经在下了，等这一份下完"));
                    return;
                }
                grabbingName = gk;
            }
        }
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
                        // 「重试」这类提示只上界面、不进日志：一次下载三条重试 ×N，日志会被刷得看不见别的
                        if (what.startsWith("下载") && got % (256 * 1024) < 16384) say("  " + s2);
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
                    publishDm32(DM_FW, f.getName(), image, false);   // 2.20.69：就按原名存在 下载/DM32/固件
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
                String why = e.getMessage() == null ? "" : e.getMessage();
                String human = why.contains("failed to connect") || why.contains("Connection timed out")
                        || why.contains("ETIMEDOUT") || why.contains("after 8000ms")
                        ? "连不上 GitHub（8 秒没应答）。换手机流量或换个网络再点一次；内置那份版本说明还能看"
                        : why.contains("SSL") || why.contains("handshake")
                        ? "和 GitHub 握手失败（网络被拦）。换网络再试"
                        : why.contains("只下到") ? "下到一半被断了，" + why + "；再点一次续着下"
                        : why;
                say("下载失败：" + human);
                hint.post(() -> hint.setText("下载失败：" + human));
            } finally {
                if (gk.equals(grabbingName)) grabbingName = null;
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
        final String gk = "url:" + u;
        synchronized (MainActivity.class) {
            if (gk.equals(grabbingName)) {
                say("这个直链已经在下了，等它下完");
                hint.post(() -> hint.setText("已经在下了，等这份下完"));
                return;
            }
            grabbingName = gk;
        }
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
                String why = e.getMessage() == null ? "" : e.getMessage();
                String human = why.contains("failed to connect") || why.contains("Connection timed out")
                        || why.contains("ETIMEDOUT")
                        ? "连不上这个地址（8 秒没应答）。换网络再点一次"
                        : why;
                say("下载失败：" + human);
                hint.post(() -> hint.setText("下载失败：" + human));
            } finally {
                if (gk.equals(grabbingName)) grabbingName = null;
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
            publishDm32(DM_FW, f.getName(), image, false);   // 2.20.69：就按原名存在 下载/DM32/固件
            final String fn = f.getName();
            final byte[] img = image;
            final String sum = Remote.sha256(image).substring(0, 16) + "…";
            runOnUiThread(() -> {
                // 2.20.69：下完就落选中。以前这里再弹一层「就选这个？」，人点完下载、回刷写页却发现
                // 还是「还没选固件」——中间那层一被系统收走，选中就白下了。
                picked = img;
                pickedName = fn;
                selFw = null;
                fwChosenByUser = true;
                autoSwitchTried = true;
                markedScanned = false;
                markedLocal = null;
                picking = false;
                rfScreen = false;
                zhScreen = false;
                scanLocal();
                showTab(1);
                say("已选中：" + fn + "，回下面「一键刷入」才会写");
                toastLong("已选中 " + fn);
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
                    boolean pub = ok && deletePublicCopy(f.getName());   // 2.20.69：下载/DM32/固件 里那份一起走
                    say((ok ? "删了本地镜像：" : "删不掉：") + f.getName() + (pub ? "（下载/DM32 那份也一起删了）" : ""));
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
            loadPicked(font, fu, null);
            return;
        }
        if (req == 1006) {
            if (res == RESULT_OK && data != null && data.getData() != null) hkLoad(data.getData(), null);
            else say("没选文件，字库保持原样");
            return;
        }
        if (req == REQ_CPZIP) {
            // 2.20.91：一个入口认两种包 —— .zip 走电脑那套 6 张 csv，其它按旧信道包读
            if (res == RESULT_OK && data != null && data.getData() != null) anyImport(data.getData());
            else say("没选文件，什么都没改");
            return;
        }
        if (req == REQ_APRS_ZIP) {   // 2.20.95：APRS 页只读 zip 里的 aprs.csv
            if (res == RESULT_OK && data != null && data.getData() != null) aprsImport(data.getData());
            else say("没选文件，台站保持原样");
            return;
        }
        if (req == 1007) {
            if (res == RESULT_OK && data != null && data.getData() != null) mapLoad(data.getData());
            else say("没选文件，地图保持原样");
            return;
        }
        if (req == REQ_TIDY_DIR) {
            if (res != RESULT_OK || data == null || data.getData() == null) {
                say("没选文件夹，旧文件保持原样");
                return;
            }
            Uri tu = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tu,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Throwable ignored) { }
            tidyOldUnderTree(tu);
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
        // 2.28.0：不管从哪个入口点进来，先问一句这台能不能正常开机；问完按答案直接动手
        if (!bootAnswered) { askCanBoot(this::flashByAnswer); return; }
        bootAnswered = false;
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
        flashLockOn("正在刷固件");        // 2.33.0：一开刷就把整屏锁死、屏幕常亮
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
     * ① 电台关到底（旋钮关不掉就拔电池）② App 已经在听 ③ 按住 PTT+SK1 开机（绿 LED、黑屏）。
     * 片内 boot ROM 会自己打招呼（02 24 00 03），接上就直接写；
     * 接不上再退回厂商更新模式（PTT+SK1，0x52）那条老路。
     */
    /** 线掉了（拔插、电台断电重上电都会把 CH340 一起复位）：关掉旧句柄，重新找线打开。 */
    Port reCable(String why) {
        say(why);
        try { closePort(); } catch (Throwable ignored) { }
        for (int i = 0; i < 8; i++) {
            try { Thread.sleep(350); } catch (InterruptedException ignored) { }
            Port np = cable();
            if (np != null) { say("线又接上了：" + cable); return np; }
        }
        say("重开没找到线：把写频线拔一下、插到底");
        return null;
    }

    /** 这个错是不是「线没了」——写不动 / 句柄失效。这种错重开线就能接着等，不该算一次失败。 */
    boolean portDead(FlashError e) {
        String m = e == null ? "" : String.valueOf(e.getMessage());
        return m.contains("写串口") || m.contains("rc=-1");
    }

    // ---------------------------------------------------------------- 等待界面的状态（2.20.29）
    /** 等待时界面上要写清楚：第几轮、这一步在干什么、还剩几秒、线上收到多少字节、现在要做什么。 */
    volatile String waitStep = "", waitAct = "";
    volatile long waitEnd = 0;
    volatile int waitRx = 0, waitRound = 0, waitRounds = 0;
    boolean tickerOn = false;

    void waitUiRefresh() {
        if (!flashBusy) return;
        long left = Math.max(0, (waitEnd - System.currentTimeMillis() + 999) / 1000);
        String txt = "第 " + waitRound + "/" + waitRounds + " 轮 · " + waitStep + "　还剩 " + left + " 秒\n"
                + "线上收到 " + waitRx + " 字节"
                + (waitRx == 0 ? "（电台一声没吭）" : "（通了：电台在回话）") + "\n"
                + "现在做：" + waitAct + "\n"
                + "点这行可以停";
        hint.post(() -> {
            hint.setText(txt);
            // 有些收尾路径会把监听置 null（写完/出错），这里每次刷新都挂回去，省得「点这行可以停」点不动
            hint.setOnClickListener(v -> { cancel = true; say("已点停止等待"); });
        });
    }

    void startTicker() {
        if (tickerOn) return;
        tickerOn = true;
        Runnable r = new Runnable() {
            public void run() {
                if (!flashBusy) { tickerOn = false; return; }
                waitUiRefresh();
                hint.postDelayed(this, 1000);
            }
        };
        hint.postDelayed(r, 1000);
    }

    /** 换写频线的 DTR/RTS 电平：有的线（或电台）只有某种电平下 ROM 才收得到主机发的话。 */
    void setPins(boolean dtr, boolean rts) {
        try { if (sp != null) { sp.setDTR(dtr); sp.setRTS(rts); } } catch (Throwable ignored) { }
        say("信号线换成：DTR " + (dtr ? "高" : "低") + "、RTS " + (rts ? "高" : "低"));
    }

    /** 进入一轮等待：step=这一步在干什么，act=用户现在该做什么，seconds=最多等多久 */
    void beginWait(int round, int rounds, String step, String act, int seconds) {
        waitRound = round;
        waitRounds = rounds;
        waitStep = step;
        waitAct = act;
        waitEnd = System.currentTimeMillis() + seconds * 1000L;
        waitRx = 0;
        waitUiRefresh();
        startTicker();
    }

    /** 片内 ROM 这条路的后半段：装 stub → 认 flash → 写 → 复位。成功 true，失败原因写进 why0[0]。 */
    boolean romFlash(Port p, byte[] stub, RomLoader.Listener L, String[] why0) {
        try {
            RomLoader rl = new RomLoader(p, L);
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
            return true;
        } catch (FlashError fe) {
            why0[0] = fe.getMessage();
            say("片内 ROM 这条路没走通：" + Loader.brief(why0[0]));
            return false;
        } catch (Exception ex) {
            why0[0] = String.valueOf(ex.getMessage());
            say("片内 ROM 这条路出错：" + why0[0]);
            return false;
        }
    }

    void startWaitThenFlash() {
        if (flashBusy) { say("正在刷，等这一轮结束"); return; }
        flashBusy = true;
        cancel = false;
        tickerOn = false;
        bar.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        hint.setText("① 先把电台关到底（旋钮关不掉就拔电池；已经停在更新模式里也要关掉——招呼只在上电那一下）\n"
                + "② App 开始听后，按住 PTT+SK1 再开机\n"
                + "点这行可以停");
        hint.setOnClickListener(v -> { cancel = true; say("已点停止等待"); });
        flashLockOn("正在刷固件");        // 2.33.0：锁屏上照抄「按住 PTT+SK1 开机」这几句
        bgLine("刷固件", () -> {
            Port p = null;
            try {
                p = cable();
                if (p == null) {
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("线没通：写频线插到底，再点一次"); });
                    return;
                }
                long[] lastRxUi = {0};
                final RomLoader.Listener L = new RomLoader.Listener() {
                    public void log(String s) { say(s); }
                    public void progress(int done, int total) {
                        final int pct = total <= 0 ? 0 : done * 100 / total;
                        bar.post(() -> bar.setProgress(pct));
                        hint.post(() -> hint.setText("写扇区 " + done + " / " + total));
                    }
                    public boolean cancelled() { return cancel; }
                    public void rx(int bytes) {
                        waitRx = bytes;      // 界面上的「线上收到 N 字节」由计时器统一刷新
                    }
                };

                byte[] stub = assetFile("c7000-stub.bin");
                String[] why = {"没走到这一步"};
                String whyBest = null;      // 五轮里信息量最大的一条（「收得到、发不进」优先留下来）
                final int ROUNDS = 5;

                // ① 慢线四轮：每轮换一种 DTR/RTS 电平，让用户重新上电一次。
                // ROM 只等 48 毫秒，同一轮里错了就没法补救（它直接启动固件），所以只能一轮一轮换条件试。
                boolean[][] combos = {{false, false}, {true, false}, {false, true}, {true, true}};
                if (stub != null && stub.length > 0) {
                    for (int r = 0; r < combos.length && !cancel; r++) {
                        final boolean d = combos[r][0], t = combos[r][1];
                        String combo = "DTR " + (d ? "高" : "低") + " · RTS " + (t ? "高" : "低");
                        if (r > 0) {
                            beginWait(r + 1, ROUNDS, "慢线监听（" + combo + "）", "关到底、等 2 秒，再按住 PTT+SK1 开机", 30);
                            Loader.sleep(2000);
                            p = reCable("换一轮之前把线重开一次");
                            if (p == null) break;
                        } else {
                            beginWait(1, ROUNDS, "慢线监听（" + combo + "）", "现在按住 PTT+SK1 开机（绿 LED 亮、屏幕全黑松手）", 22);
                        }
                        setPins(d, t);
                        say("第 " + (r + 1) + " 轮：" + combo + "，先只听不发；听到 02 24 00 03 再对齐回一帧，150 ms 补一次");
                        try {
                            RomLoader rl = new RomLoader(p, L);
                            rl.listen(r == 0 ? 22 : 26, true);
                            say("boot ROM 打招呼了（第 " + (r + 1) + " 轮 · " + combo + "）");
                            if (romFlash(p, stub, L, why)) return;
                        } catch (FlashError fe) {
                            why[0] = fe.getMessage();
                            if (whyBest == null && why[0].contains("收得到")) whyBest = why[0];
                            say("第 " + (r + 1) + " 轮没成：" + Loader.brief(why[0]));
                        }
                    }
                }
                if (cancel || stub == null) {
                    try { closePort(); } catch (Throwable ignored) { }
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("已停止等待"); });
                    return;
                }

                // ② 兜底：有些机器的更新模式认的是厂商 0x52，不是片内 ROM
                beginWait(5, ROUNDS, "厂商 loader（0x52）", "断干净电 → 按住 PTT+SK1 → 开机（绿 LED、屏幕黑）", 20);
                say("最后一轮：试厂商 loader 的 0x52（DM-32UV 一般不认这条，只等 20 秒）");
                p = reCable("等 loader 之前再重开一次线");
                boolean ok = false;
                if (p != null) {
                    try {
                        new Loader(p, Loader.DM32, quiet(), sigs()).handshake();
                        ok = true;
                        say("0x52 握手成功（这台认厂商 loader）");
                    } catch (FlashError e) {
                        if (portDead(e)) {
                            p = reCable("问 loader 时线掉了");
                        }
                        if (p != null) {
                            try {
                                new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(20);
                                ok = true;
                                say("0x52 握手成功");
                            } catch (FlashError e2) {
                                why[0] = e2.getMessage();
                                say("0x52 也没等到：" + Loader.brief(why[0]));
                            }
                        }
                    }
                }
                if (!ok) {
                    final String m = cancel ? "已停止等待"
                            : (whyBest != null
                            ? "没接上，但原因很明确：\n片内 ROM 每次都打了招呼（线上收得到），"
                            + "我们的应答它一条都没收下——收得到、发不进。\n"
                            + "先换一根写频线（FTDI / CP210x / PL2303 比 CH340 稳），或换个 USB 口；"
                            + "\n顺序也对一遍：点刷入之前电台要关着，看到「正在听」再开机。"
                            : "没接上。\n最要紧的一条：点刷入之前电台必须是关着的，"
                            + "点完之后、看到「正在听」再把电台开起来。\n" + Loader.brief(why[0]));
                    try { closePort(); } catch (Throwable ignored) { }
                    ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText(m); refreshStatus(); });
                    return;
                }
                radioMode = "更新模式";
                radioDetail = "更新模式（loader 已握手）";
                ui(() -> { hint.setOnClickListener(null); hint.setText("电台已在更新模式，开始写入……"); refreshStatus(); });
                flashWork();
            } catch (Throwable t) {
                final String m = String.valueOf(t.getMessage());
                say("等待中出错：" + m);
                ui(() -> { hint.setOnClickListener(null); bar.setVisibility(View.GONE); hint.setText("出错：" + m); });
            } finally {
                flashBusy = false; flashLockOff();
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
                    try {
                        new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(150);
                    } catch (FlashError e3) {
                        if (!portDead(e3)) throw e3;
                        p = reCable("等 loader 时线掉了：" + Loader.brief(e3.getMessage()));
                        if (p == null) throw e3;
                        new Loader(p, Loader.DM32, quiet(), sigs()).handshakeWaiting(120);
                    }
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
            flashBusy = false; flashLockOff();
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
        flashLockOn(write ? "正在刷入固件" : "正在读片内 ROM");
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
                flashBusy = false; flashLockOff();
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
        flashLockOn("在线升级 · 刷入固件");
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
                chKind = 0; nameCodecFollow();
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
                flashBusy = false; flashLockOff();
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
                chKind = 0; nameCodecFollow();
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

    /**
     * 2.23.36：备份删掉以后，把备份页重画一遍——红框那几行右边「N 份」立刻变成实际剩余，
     * 不用退出去再进来。只在这一页（且不在「从备份写回」那层）才重画，别把人从别的页拽回来。
     */
    void reBackupPage() {
        if (tab != 4 || bkRestorePage) return;
        runOnUiThread(() -> {
            if (tab != 4 || bkRestorePage) return;
            showTabFrom(4, backTo);
        });
    }

    void tabBackup() {
        if (bkRestorePage) { tabRestore(); return; }
        final int n = myBackupFiles().size();
        final java.util.List<File> whs = myWholeBackups();
        long whBytes = 0;
        for (File f : whs) whBytes += f.length();
        final java.util.List<File> snaps = autoSnaps();
        final long snapBytes = totalBytes(snaps);
        final java.util.List<File> progs = myProgBackups();
        final long progBytes = totalBytes(progs);
        final int wholeKb = cpsWinBytes > 0 ? cpsWinBytes : 9 * 1024 * 1024;

        // 第一次刷机：一个蓝色按钮把两份底稿一次存完
        if (!hasBase()) {
            Button first = bigButton("第一次刷机 · 存底稿（1 MB + 9 MB · 约 13 分钟）", C_BLUE,
                    v -> firstBaseAsk(false));
            body.addView(first);
        } else {
            // 2.20.92：这是「状态」不是动作。原来画成一整颗大灰按钮占掉最显眼的位置，点了只弹一段说明，
            // 现在收成一行小字。
            TextView done = text(area5No ? "底稿已存好（整片 16 MB）" : "底稿已存好（1 MB + 9 MB）",
                    Theme.sub2(), 13);
            done.setPadding(dp(6), dp(0), dp(6), dp(10));
            body.addView(done);
        }

        // 2.20.92：原来「备份电台」和「我的备份」两张卡把同样三行名字各写一遍，用户「名字一样，不知道点哪个」。
        // 合成一张：点行 = 备份这一类；右边「N 份 ›」= 看已有的（那一类里能看、能写回）。
        LinearLayout one = listCardT("点一行就备份",
                "存在「" + bkWhere() + "」，都只读、不改电台；右边「N 份」看已有的。");
        addBkRow(one, "整机备份 · 数据区", "9 MB · 约 " + wholeMin(wholeKb) + " 分钟 · 点这一行备份",
                whs.isEmpty() ? "还没有" : whs.size() + " 份",
                () -> preBackup("整机", this::backupWhole), this::pickWholeBackups);
        if (area5No) {
            addBkRow(one, "程序区 · 固件本体", "更新模式读 · 1 MB · 点这一行备份",
                    progs.isEmpty() ? "还没有" : progs.size() + " 份",
                    this::askBackupProgramRom, this::pickProgBackups);
        } else {
            addBkRow(one, "程序区 · 固件本体", "1 MB · 约 1 分钟 · 点这一行备份",
                    progs.isEmpty() ? "还没有" : progs.size() + " 份",
                    () -> preBackup("程序区", () -> doBackupProgram(1024)), this::pickProgBackups);
        }
        addBkRow(one, "信道 · 码表", (famKind() == 2 ? "WaveX 48 扇区 · 10 秒" : "32 KB · 10 秒") + " · 点这一行备份",
                n == 0 ? "还没有" : n + " 份",
                () -> preBackup("信道", this::doBackupChannel), this::pickMyBackup);
        addRow(one, "自动快照 · 写前", snaps.isEmpty() ? "暂时没有"
                : snaps.size() + " 份 · " + Firmware.pretty((int) snapBytes), this::pickAutoSnaps);
        addRowRed(one, "从备份写回（整机 / 程序区 / 码表）", () -> {
            bkRestorePage = true;
            showTabFrom(4, backTo);
        });
        body.addView(one);

        TextView tip = text("存东西在「下载/DM32」，按用途分格：固件 / 备份 / 日志 / 字库 / 信道包。"
                + "写回会直接改电台：码表只动信道和设置，程序区等于刷一次同族固件。", Theme.sub2(), 12);
        tip.setPadding(dp(10), dp(0), dp(10), dp(10));
        tip.setLineSpacing(dp(2), 1f);
        body.addView(tip);

        // 这一页也锁死不滚：三张卡按一屏排好了，底下没有要滑出来看的东西
        if (pageScroll != null) {
            pageScroll.lock = true;
            pageScroll.setVerticalScrollBarEnabled(false);
        }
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

    /**
     * 二级菜单：标题带「!」，每一项是「功能名（按钮）＋ 右边的『!』」，说明点开才看。
     * 一级页只放入口，选择、参数、列表都放这里。
     */
    void menuSheet(String title, String help, final java.util.List<MenuItem> items) {
        final android.app.Dialog[] holder = new android.app.Dialog[1];

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(12), dp(10), dp(12), dp(12));

        LinearLayout list = listCardT(title, help);
        for (final MenuItem it : items) {
            final Runnable go = () -> {
                if (holder[0] != null) holder[0].dismiss();
                it.act.run();
            };
            LinearLayout row = addRow(list, it.label, null, go, false);
            TextView tl = (TextView) row.getChildAt(0);
            if (it.danger || it.color == C_RED || it.color == C_RED_BG) {
                tl.setTextColor(C_RED_TEXT);
            }
            if (it.longAct != null) {
                row.setOnLongClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    it.longAct.run();
                    return true;
                });
            }
            if (it.help != null && !it.help.isEmpty()) {
                final TextView body = text(it.help, Theme.sub2(), 13);
                body.setPadding(dp(16), 0, dp(16), dp(12));
                body.setVisibility(View.GONE);
                TextView info = text("\u24D8", Theme.sub3(), 15);
                info.setPadding(dp(6), 0, 0, 0);
                row.addView(info);
                info.setOnClickListener(v -> body.setVisibility(
                        body.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
                list.addView(body, list.indexOfChild(row) + 1);
            }
        }
        outer.addView(list);

        LinearLayout cancelCard = listCard();
        TextView cancel = text("算了", Theme.acc(), 17);
        cancel.setTypeface(Typeface.DEFAULT_BOLD);
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinimumHeight(dp(52));
        cancel.setPadding(dp(16), dp(14), dp(16), dp(14));
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        cancelCard.addView(cancel);
        outer.addView(cancelCard);

        android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        ScrollView sv = new ScrollView(this);
        sv.addView(outer);
        d.setContentView(sv);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF000000));
            w.getDecorView().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp2 = w.getAttributes();
            lp2.dimAmount = 0.35f;
            w.setAttributes(lp2);
            // 2.20.79：以前给 WRAP_CONTENT，弹层一长就被量成很短的一条——
            // 上半截照样画在屏上，可那块不在窗口里，点上去等于点空气。
            // 现在先把内容量一遍，窗口高度按量出来的给，超过八成屏高才收进滚动里。
            int wpx = getResources().getDisplayMetrics().widthPixels;
            int hpx = getResources().getDisplayMetrics().heightPixels;
            outer.measure(View.MeasureSpec.makeMeasureSpec(wpx - dp(24), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int want = outer.getMeasuredHeight() + dp(4);
            int maxH = (int) (hpx * 0.80f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(want, maxH));
        }
        holder[0] = d;
        d.show();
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

    // ---------------------------------------------------------------- 只读详情（点一行就看到全部字段）

    /**
     * 只读详情弹窗：一行一个字段（左名右值），把从电台上读回来的东西一次摊清。
     * 底部「改这一条」才进编辑表单 —— 看和改分成两步，点开就能看清，不会误改。
     */
    void detailSheet(String title, String sub, java.util.List<String[]> kv, final Runnable edit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(8));
        box.setBackground(round(Theme.bg(), 20));
        stepHead(box, title, sub);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Theme.inner(), 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        card.setLayoutParams(clp);
        for (int i = 0; i < kv.size(); i++) {
            String[] p = kv.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(9), dp(14), dp(9));
            if (i % 2 == 1) row.setBackgroundColor(Theme.zebra());
            TextView k = text(p[0], Theme.sub2(), 13);
            row.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
            TextView v = text(p[1], Theme.txt(), 14);
            v.setTextIsSelectable(true);
            v.setGravity(Gravity.END);
            row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
            card.addView(row);
        }
        box.addView(card);

        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(10), 0, dp(2));
        if (edit != null) {
            TextView ed = text("改这一条", Theme.blue(), 16);
            ed.setGravity(Gravity.CENTER);
            ed.setPadding(0, dp(12), 0, dp(8));
            ed.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                edit.run();
            });
            btns.addView(ed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        TextView close = text("关闭", Theme.acc(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(12), 0, dp(8));
        close.setOnClickListener(v -> { if (holder[0] != null) holder[0].dismiss(); });
        btns.addView(close, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(btns);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        holder[0] = themed().setView(sv).create();
        holder[0].setOnShowListener(x -> {
            if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        holder[0].show();
    }

    /** 这条信道落在哪几个区域里（区域表没读就说没读）。 */
    String zonesOfChannel(int chNo) {
        if (znList == null) return "区域还没读";
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Cps.Zone z : znList) {
            for (int n : z.channels) {
                if (n != chNo) continue;
                names.add(z.name == null || z.name.trim().isEmpty() ? "区域 " + (z.index + 1) : z.name);
                break;
            }
        }
        return names.isEmpty() ? "不在任何区域里" : briefList(names);
    }

    /** 名字一多弹窗里一行放不下：留前两个，后面收成「等 N 个」。 */
    static String briefList(java.util.List<String> names) {
        if (names.size() <= 2) {
            StringBuilder sb = new StringBuilder();
            for (String n : names) {
                if (sb.length() > 0) sb.append("、");
                sb.append(n);
            }
            return sb.toString();
        }
        return names.get(0) + "、" + names.get(1) + " 等 " + names.size() + " 个";
    }

    /** 这个联系人被哪几个接收组收着（按 DMR ID 对）。 */
    String rxListsOfContact(int id) {
        if (rlList == null) return "接收组还没读";
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Cps.RxList l : rlList) {
            for (int cid : l.contacts) {
                if (cid != id) continue;
                names.add(l.name == null || l.name.trim().isEmpty() ? "组 " + (l.index + 1) : l.name);
                break;
            }
        }
        return names.isEmpty() ? "不在任何接收组里" : briefList(names);
    }

    /** 功率码翻译：认得的那几档给中文，认不得的照抄档位，不硬猜。 */
    static String powerCodeText(int p) {
        for (int i = 0; i < POW_VALUES.length && i < POW_NAMES.length; i++) {
            if (POW_VALUES[i] == p) return POW_NAMES[i] + "（0x" + Integer.toHexString(p) + "）";
        }
        return "档 " + p + "（0x" + Integer.toHexString(p) + "，不在常用档 0/1/3/6/9/10 里）";
    }

    /** 点一行信道：先把读回来的全部字段摊出来（只读），要改再点「改这一条」。 */
    void ofChannelDetail(final OpenFw.Ch c) {
        final boolean dig = OpenFw.digital(c.kind, c.mode);
        java.util.List<String[]> kv = new java.util.ArrayList<>();
        kv.add(new String[]{"编号", "#" + c.number + (c.added ? "（界面新加）" : "")});
        kv.add(new String[]{"名称", nmText(c.name)});
        kv.add(new String[]{"接收", mhz(c.rxHz) + " MHz"});
        kv.add(new String[]{"发射", mhz(c.txHz) + " MHz"});
        kv.add(new String[]{"接收亚音", c.rxTone.isEmpty() ? "无" : c.rxTone});
        kv.add(new String[]{"发射亚音", c.txTone.isEmpty() ? "无" : c.txTone});
        kv.add(new String[]{"模式", c.modeName()});
        kv.add(new String[]{"带宽", c.wide ? "25 kHz" : "12.5 kHz"});
        kv.add(new String[]{"只收", c.rxOnly ? "是（不发射）" : "否"});
        if (dig) {
            kv.add(new String[]{"色码 / 时隙", "CC" + c.colour + " / TS" + c.slot});
            kv.add(new String[]{"联系人号", c.contact <= 0 ? "无（用整机 ID）" : String.valueOf(c.contact)});
            kv.add(new String[]{"接收组号", c.rxList <= 0 ? "无" : String.valueOf(c.rxList)});
            if (c.dmrId > 0) kv.add(new String[]{"这条的 DMR ID", String.valueOf(c.dmrId)});
        } else {
            kv.add(new String[]{"功率", powerCodeText(c.power)});
        }
        if (c.tot > 0) kv.add(new String[]{"发射限时", c.tot + " 秒"});
        kv.add(new String[]{"所属区域", zonesOfChannel(c.number)});
        kv.add(new String[]{"名字编码", Text.nameKindText() + (c.recode ? "（读时已从 GB 转过）" : "")});
        kv.add(new String[]{"记录地址", "0x" + Integer.toHexString(c.addr)});
        kv.add(new String[]{"状态", (c.dirty ? "改过，还没写电台" : "和电台一致")
                + (c.bad ? " · 读歪了" : "") + (c.recode ? " · 名字写回时要一起写" : "")});
        detailSheet("第 " + c.number + " 条信道", "从电台上读回来的原文，只读。要改点下面的「改这一条」。",
                kv, () -> editOfChannel(c));
    }

    /** 点一个联系人：名字、DMR ID、类型、时隙、编码、在哪些接收组里。 */
    void contactDetail(final Cps.Contact c) {
        java.util.List<String[]> kv = new java.util.ArrayList<>();
        kv.add(new String[]{"编号", "#" + (c.index + 1)});
        kv.add(new String[]{"名称", nmText(c.name)});
        kv.add(new String[]{"DMR ID", c.id <= 0 ? "无" : String.valueOf(c.id)});
        kv.add(new String[]{"类型", c.typeName()});
        kv.add(new String[]{"时隙", c.tsText()});
        kv.add(new String[]{"名字编码", Text.nameKindText() + (c.recode ? "（读时已从 GB 转过，写回要一起写）" : "")});
        kv.add(new String[]{"在哪些接收组", rxListsOfContact(c.id)});
        kv.add(new String[]{"记录地址", "0x" + Integer.toHexString(c.addr)});
        detailSheet("第 " + (c.index + 1) + " 个联系人", "从电台上读回来的原文，只读。要改点下面的「改这一条」。",
                kv, () -> editContact(c));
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

    /** 我的备份：二级菜单列出来，点开看信息卡，长按＝删掉那一份。 */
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
                "这里只先列最近 20 份，免得一长条滑不到底。更早的一份都没删，点开就在下一层。\n长按单条＝删掉那一份，改名在信息卡里。",
                C_GREY,
                () -> menuBackups(all.subList(20, all.size()), "更早的备份（" + rest + " 份）",
                        "排在最近 20 份之后的老备份。一样能点开看信息卡，长按＝删掉那一份。"),
                null));
        menuSheet("我的备份（" + all.size() + " 份）", MYBK_HELP, items);
    }

    final String MYBK_HELP = "都是 App 自己存过的码表备份。写回前_ / 设置区_ / 扇区_ 这类自动保底快照不列在这儿"
            + "（它们只在写回、改设置、改卫星时自动生成，在「自动快照」那一行里清）。";

    /** 长按一条码表备份＝直接删（只多一层确认）；改名在信息卡里。只动手机上的文件，电台一点不碰。 */
    // ---------------------------------------------------------------- 多选删除 / 自动快照清理

    /** 自动快照的文件名：写回 / 改设置 / 改卫星前 App 自己留的保底，一律不进正常备份列表。 */
    static boolean isSnapName(String n) {
        return n.startsWith("写回前_") || n.startsWith("设置区_")
                || n.contains("扇区_") || n.contains("卫星块旧内容_");
    }

    /** 自动保底快照：写回、改设置、改写卫星前 App 自己留的那几类，故意不进「我的备份」列表。 */
    java.util.List<File> autoSnaps() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] all = privDir().listFiles((dir, n) -> n.toLowerCase().endsWith(".bin") && isSnapName(n));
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
        if (ok > 0) reBackupPage();   // 2.23.36：红框里的「N 份」当场跟着变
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
                    reBackupPage();
                    pickMyBackup();
                })
                .show();
    }

    /** 程序区镜像的合法大小：1 MB（整 1 MB flash）和 4 MB（整片）。 */
    static boolean isProgSize(long len) {
        return len == 1024L * 1024 || len == 4096L * 1024;
    }

    /** 这份 .bin 是程序区镜像（不是 32 KB 码表、也不是自动快照）。 */
    boolean isProgBackup(File f) {
        return f != null && isProgSize(f.length()) && !isSnapName(f.getName().toLowerCase());
    }

    /** App 备份目录里的程序区备份（1 MB / 4 MB 的 .bin），新的在前。 */
    java.util.List<File> myProgBackups() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] all = privDir().listFiles((dir, n) -> n.toLowerCase().endsWith(".bin")
                && !isSnapName(n) && isProgSize(new File(dir, n).length()));
        if (all != null) {
            java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(java.util.Arrays.asList(all));
        }
        return out;
    }

    /** 「程序区 · 固件本体」那一行：列出来、点开看信息、长按删。 */
    void pickProgBackups() {
        final java.util.List<File> all = myProgBackups();
        if (all.isEmpty()) {
            lockEnd("还没有程序区备份", "一份都没有",
                    "回上一页点「程序区 · 固件本体」存一份（1 MB，约 1 分钟）。\n\n"
                            + "这台固件如果不给读 MCU 程序区，那一行会改成走更新模式读。", false, null);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : all) {
            String base = f.getName().replaceAll("(?i)\\.bin$", "");
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()));
            String label = base.startsWith("DM32程序区备份") ? when : base;
            items.add(new MenuItem(label + " · " + Firmware.pretty((int) f.length())
                    + (f.length() == 1024L * 1024 ? " · 1 MB" : " · 整片"),
                    "点开看这份程序区是哪台、什么时候存的。\n长按这一条：删除。\n"
                            + "要用它把固件写回电台，走「从备份写回码表」那一页。",
                    C_GREY,
                    () -> showProgCard(f),
                    () -> delProg(f)));
        }
        menuSheet("程序区 · 固件本体（" + all.size() + " 份）",
                "就是「备份电台 → 程序区 · 固件本体」存下来的那份 .bin；一台一份，通常只有几份。"
                        + "它和信道码表不是一回事：这是固件本体。", items);
    }

    /** 一份程序区备份的信息卡：只看不动。 */
    void showProgCard(File f) {
        String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(f.lastModified()));
        StringBuilder sb = new StringBuilder();
        sb.append("文件：").append(f.getName()).append("\n");
        sb.append("大小：").append(Firmware.pretty((int) f.length())).append("（")
                .append(f.length()).append(" 字节）\n");
        sb.append("存的时间：").append(when).append("\n");
        sb.append("这份存的是：flash 0 起的整块程序区，其中 0x0–0xC000 是引导，0xC000–0x100000 是固件本体。\n");
        if (f.length() == 1024L * 1024) {
            sb.append("能不能写回：能。写回时只写 0xC000 往后那 976 KB（等于刷一次同族固件）。\n");
        } else {
            sb.append("能不能写回：这一份是整片（4 MB），不当 1 MB 程序区写；要写回请用 1 MB 那份。\n");
        }
        sb.append("\n写回入口：备份页最下面「从备份写回码表」→ 选「程序区 · 固件本体」。");
        textSheet("程序区 · 固件本体", sb.toString());
    }

    /** 2.23.36：长按列表里那一份 = 直接删（只多一层确认），不再先弹一张「这一条怎么办」。 */
    void delProg(final File f) {
        themed()
                .setTitle("删除这份程序区备份？")
                .setMessage("文件：" + f.getName() + "（" + Firmware.pretty((int) f.length()) + "）"
                        + "\n\n删了就找不回来；电台里的固件一点不受影响。")
                .setNegativeButton("算了", null)
                .setPositiveButton("删除", (d, w) -> {
                    boolean ok = f.delete();
                    say((ok ? "删了程序区备份：" : "删不掉：") + f.getName());
                    if (!ok) {
                        lockEnd("删不掉", "文件删不动", "可能被系统占着，过一会儿或重启 App 再试。", false, null);
                        return;
                    }
                    reBackupPage();
                    pickProgBackups();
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
                            + "\n点开看包里有什么、在哪个目录；长按这一行＝删掉它（一份 5～6 MB，旧的删掉腾地方）。",
                    C_GREY,
                    () -> bg(() -> showWholeCard(f)),
                    () -> delWhole(f)));
        }
        items.add(0, multiEntry("多选删除整机包", all, true, this::pickWholeBackups));
        menuSheet("整机备份（" + all.size() + " 份）",
                "「整机备份 / 部分备份」压出来的 .zip，每份 5～6 MB。最早那份留作基线，中间的可按需删。\n"
                        + "想删哪份：长按那一行（只多一次确认）；一把清就走顶上「多选删除」。\n"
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
                    reBackupPage();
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

    /** 把一批备份文件变成菜单条目（点开看信息卡、长按删）。 */
    java.util.List<MenuItem> backupItems(java.util.List<File> list) {
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : list) {
            String base = f.getName().replaceAll("(?i)\\.bin$", "");
            String label = base.startsWith("DM32码表备份_")
                    ? new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()))
                    : base;
            items.add(new MenuItem(label + " · " + Firmware.pretty((int) f.length()),
                    "点开看信息卡：哪台存的、什么固件、几条信道、SHA-256（卡里能改名）。\n长按这一条：删除。",
                    C_GREY,
                    () -> bg(() -> showCpCard(f)),
                    () -> delBackup(f)));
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
        File[] all = privDir().listFiles((dir, n) -> n.toLowerCase().endsWith(".bin")
                && !isSnapName(n) && new File(dir, n).length() == 0x8000);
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
                    .setNeutralButton("改名", (x, y) -> renameBackup(f))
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
        pickCpRestore(false);
    }

    void pickCpRestore(final boolean withSnaps) {
        pickCpRestore(withSnaps, true);
    }

    /** needCable=false：只是挑一份备份（如「从备份写回」页），插线留到真写那一刻再要求。 */
    void pickCpRestore(final boolean withSnaps, boolean needCable) {
        if (lockBusy) { say("还有活儿在跑，等它完再点"); return; }
        if (needCable && cable() == null) { lockNoRadio("写回码表", this::pickCpRestore); return; }
        final File[] all = privDir().listFiles((dir, n) ->
                n.toLowerCase().endsWith(".bin") && new File(dir, n).length() == 0x8000);
        if (all == null || all.length == 0) {
            lockEnd("还没有备份", "没有能写回的码表",
                    "App 的备份目录里一份 32 KB 的码表备份都没有。\n\n"
                            + "先去点「备份信道」存一份，再来这里写回。\n\n电台一点都没动。", false, null);
            return;
        }
        java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));

        java.util.List<File> normals = new java.util.ArrayList<>();
        java.util.List<File> snaps = new java.util.ArrayList<>();
        for (File f : all) (isSnapName(f.getName()) ? snaps : normals).add(f);

        if (normals.isEmpty() && !withSnaps) {
            // 一份正常备份都没有，只剩自动快照：先说清楚，再让人自己决定要不要用
            lockEnd("只有自动快照", "没有正常的码表备份",
                    "目录里 32 KB 的只有写回/改设置前 App 自己留的 " + snaps.size() + " 份快照，"
                            + "它们是「当时的现状」，不是你要恢复的目标。\n\n"
                            + "要用其中一份的话点下面，否则先去「备份信道」存一份正经的。",
                    false, "看这些快照", () -> pickCpRestore(true, needCable));
            return;
        }

        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        java.util.List<File> list = withSnaps ? new java.util.ArrayList<File>() {{ addAll(normals); addAll(snaps); }}
                : normals;
        for (final File f : list) {
            boolean snap = isSnapName(f.getName());
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()));
            items.add(new MenuItem(shortBkName(f.getName()) + " · " + Firmware.pretty((int) f.length())
                    + (snap ? " · 快照" : ""),
                    cpMetaLine(f) + (when.isEmpty() ? "" : "\n存于 " + when),
                    snap ? C_RED : C_GREY,
                    () -> selectRestore(f)));
        }
        if (withSnaps) {
            items.add(new MenuItem("只看正常备份（" + normals.size() + " 份）",
                    "回到不显示自动快照的列表。", C_GREY, () -> pickCpRestore(false, needCable)));
        } else if (!snaps.isEmpty()) {
            items.add(new MenuItem("显示自动快照（" + snaps.size() + " 份）",
                    "这些是写回 / 改设置 / 改卫星前 App 自己留的「当时的现状」。\n"
                            + "拿它们写回等于把电台退回到那一刻，一般不用，留着是为了出事能救。",
                    C_GREY, () -> pickCpRestore(true, needCable)));
        }
        menuSheet(restorePick == null ? "写回哪一份？" : "换成哪一份？",
                "只列正常的码表备份；每行右边「ⓘ」是这份的来历（哪族固件、几条信道、芯片 UID）。\n"
                        + "点一行 → 选写哪几块 → 确认，才会真写。",
                items);
    }

    /** 备份文件名的短写法：DM32码表备份_20261218_144849 → 12-18 14:48。 */
    String shortBkName(String fileName) {
        String n = fileName.replaceAll("(?i)\\.bin$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(20\\d{2})(\\d{2})(\\d{2})_(\\d{2})(\\d{2})").matcher(n);
        if (m.find()) return m.group(2) + "-" + m.group(3) + " " + m.group(4) + ":" + m.group(5);
        return n.length() > 18 ? n.substring(0, 18) + "\u2026" : n;
    }

    /** 一份码表备份的来历：从信息卡里捞「固件 / 信道数 / UID」，没有信息卡就是老备份。 */
    String cpMetaLine(File f) {
        try {
            File c = new File(privDir(), f.getName().replace(".bin", "") + "_信息卡.txt");
            if (!c.exists()) return "老备份：没有信息卡，看不出是哪台、哪族存的。";
            String t = new String(readAll(c), java.nio.charset.Charset.forName("UTF-8"));
            String fw = "", ch = "", uid = "";
            for (String line : t.split("\n")) {
                if (line.startsWith("固件：")) fw = line.substring(3).trim();
                else if (line.startsWith("信道：")) ch = line.substring(3).trim();
                else if (line.startsWith("芯片 UID：")) uid = line.substring(5).trim();
            }
            StringBuilder sb = new StringBuilder();
            if (!fw.isEmpty()) sb.append("存的时候跑的是：").append(fw).append("\n");
            if (!ch.isEmpty()) sb.append(ch).append("\n");
            if (!uid.isEmpty()) sb.append("芯片 UID：").append(uid).append("\n");
            sb.append("文件：").append(f.getName());
            return sb.toString();
        } catch (Throwable t) {
            return "信息卡读不了：" + t.getMessage();
        }
    }

    // ---------------------------------------------------------------- 写回码表（子页）

    /** 写回码表：先选一份、再选写哪几块，最后按一个红按钮才真写。 */
    void tabRestore() {

        if (title != null) title.setText("从备份写回");
        if (backBtn != null) {
            backBtn.setVisibility(View.VISIBLE);
            backBtn.setText("\u2039 备份");
        }
        TextView hs = text("拿一份手机上的备份写回电台。能做哪几类备份，这里就能选哪几类；"
                + "只有最后点确认才真写，中途每一行都能改。", Theme.sub2(), 13);
        hs.setPadding(dp(4), dp(0), dp(4), dp(14));
        body.addView(hs);

        // 2.20.89：原来「要写回的备份 → 整机包 12-20 11:00 · 取出的码表」一句里塞了三件事
        //（哪一类 / 哪一份 / 从哪个包取的），名字一长就折行，分不清选的是整机包还是包里取出的码表。
        // 拆成三段：① 三颗胶囊只回答「写回什么」；② 一张小卡只说「哪一份」；③ 最后一行才说「写哪几块」。
        LinearLayout c = listCard();
        final int kind = isProgBackup(restorePick) ? 1
                : (restorePick != null && restoreSrc != null && restoreSrc.startsWith("整机包")) ? 0
                : restorePick != null ? 2 : -1;
        final String[] kn = {"整机包", "程序区", "码表"};
        LinearLayout kRow = new LinearLayout(this);
        kRow.setOrientation(LinearLayout.HORIZONTAL);
        kRow.setPadding(dp(16), dp(4), dp(16), dp(8));
        for (int k = 0; k < kn.length; k++) {
            final int which = k;
            boolean on = k == kind;
            Button b = new Button(this);
            b.setText(kn[k]);
            b.setAllCaps(false);
            b.setTextSize(12.5f);
            b.setTextColor(on ? C_BLUE : Theme.txt());
            b.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            b.setBackground(round(on ? C_BLUE_PALE : Theme.inner(), 99));
            b.setMinHeight(dp(34)); b.setMinimumHeight(dp(34)); b.setMinWidth(0); b.setMinimumWidth(0);
            b.setPadding(dp(8), 0, dp(8), 0);
            b.setSingleLine(true);
            b.setOnClickListener(v -> {
                if (which == 0) pickWholeRestore();
                else if (which == 1) pickProgRestore();
                else pickCpRestore(false, false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (k > 0) lp.leftMargin = dp(6);
            kRow.addView(b, lp);
        }
        c.addView(kRow);

        // ② 选中的那一份：时间 · 大小 / 它属于哪一类 / 从哪儿来的；点整块可以换个类别完整列表
        LinearLayout pk = new LinearLayout(this);
        pk.setOrientation(LinearLayout.VERTICAL);
        pk.setPadding(dp(14), dp(10), dp(14), dp(10));
        pk.setBackground(round(Theme.inner(), 14));
        LinearLayout.LayoutParams pkp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pkp.leftMargin = dp(16); pkp.rightMargin = dp(16); pkp.bottomMargin = dp(8);
        pk.setLayoutParams(pkp);
        if (restorePick == null) {
            pk.addView(text("还没选备份", Theme.txt(), 15));
            TextView h2 = text("点上面「整机包 / 程序区 / 码表」里的一类，挑一份。", Theme.sub(), 13);
            h2.setPadding(0, dp(3), 0, 0);
            pk.addView(h2);
        } else {
            boolean fromZip = restoreSrc != null && restoreSrc.startsWith("整机包");
            long whenMs = (fromZip && restoreZipWhen > 0) ? restoreZipWhen : restorePick.lastModified();
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(whenMs));
            int shownLen = (fromZip && restoreZipLen > 0) ? restoreZipLen : (int) restorePick.length();
            pk.addView(text(when + " · " + Firmware.pretty(shownLen), Theme.txt(), 15));
            String cls = isProgBackup(restorePick) ? "程序区 · 固件本体（1 MB）"
                    : (restoreSrc != null && restoreSrc.startsWith("整机包")) ? "整机备份 · 数据区（.zip）"
                    : "信道 · 码表（32 KB）";
            TextView c2 = text(cls, Theme.sub(), 13);
            c2.setPadding(0, dp(3), 0, 0);
            pk.addView(c2);
            String src;
            if (isProgBackup(restorePick)) src = "整块 976 KB 写回（0xC000–0x100000）";
            else if (fromZip) src = "包里取出的码表 " + Firmware.pretty((int) restorePick.length());
            else {
                int fk2 = cpFamKind(restorePick);
                src = fk2 < 0 ? "来历不明：这份备份没留固件族信息" : famLabel(fk2);
            }
            TextView c3 = text(src + " · 换一份 ›", C_BLUE, 13);
            c3.setPadding(0, dp(6), 0, 0);
            pk.addView(c3);
            pk.setOnClickListener(v -> pickRestoreBackup());
        }
        c.addView(pk);

        // 还没选备份时这一行不摆范围，免得跟「先选一份备份」的灰按钮对不上口径
        addRow(c, "写哪几块", restorePick == null ? "先选一份备份" : restoreRangeText(),
                restorePick == null ? () -> say("先在上面挑一份备份") : this::pickRestoreRange);
        body.addView(c);

        String warn = crossFamilyWarn();
        if (warn == null && isProgBackup(restorePick)) {
            warn = "这一份是程序区（固件本体），不是信道码表：写下去这台就跑备份里那个版本，"
                    + "写完信道表也可能跟着变（不同版本码表布局不一样）。引导区 0x0–0xC000 不动，写坏了再刷一次固件就能回来。";
        }
        if (warn != null) {
            TextView w = text(warn, C_RED_TEXT, 13);
            w.setPadding(dp(20), dp(2), dp(20), dp(12));
            w.setLineSpacing(dp(2), 1f);
            body.addView(w);
        }

        Button go = bigButton(restorePick == null ? "先选一份备份"
                        : isProgBackup(restorePick) ? "写回程序区 " + Firmware.pretty((int) restorePick.length())
                        : "写回 " + restoreRangeText(),
                restorePick == null ? Theme.grey() : C_RED, v -> runRestore());
        if (restorePick == null) go.setTextColor(Theme.sub2());
        body.addView(go);

        boolean prog = isProgBackup(restorePick);
        TextView tip = text(prog
                        ? "写程序区就是刷一次固件：只写 0xC000–0x100000 那 976 KB，引导和码表都不动。\n"
                        + "电台要先关到底，按住 PTT+SK1 开机进更新模式；写的时候别拔线，写坏了再刷一次别的固件就能回来。"
                        : "写之前 App 会先把电台现在的 32 KB 读一遍、另存一份「写回前_码表_时间」。\n"
                        + "只发变了的字节；0x0–0x1000 元数据区、设置尾巴 0x604B–0x6060、活 VFO 0x7590–0x7600 永不写。",
                Theme.sub2(), 13);
        tip.setPadding(dp(20), dp(4), dp(20), dp(16));
        tip.setLineSpacing(dp(2), 1f);
        body.addView(tip);

        // 2.20.81：写回页也锁死不滚，两行 + 按钮 + 说明就是一屏
        if (pageScroll != null) {
            pageScroll.lock = true;
            pageScroll.setVerticalScrollBarEnabled(false);
        }
    }

    /** 「要写回的备份」那一行的右值：时间 · 族 · 几条信道。 */
    String restorePickValue() {
        if (restorePick == null) return "未选择";
        String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(restorePick.lastModified()));
        if (isProgBackup(restorePick)) return when + " · 程序区 " + Firmware.pretty((int) restorePick.length());
        if (restoreSrc != null) return restoreSrc;
        int k = cpFamKind(restorePick);
        String fam = k < 0 ? "来历不明" : famLabel(k);
        return when + " · " + fam;
    }

    /** 「写哪几块」那一行的右值。 */
    String restoreRangeText() {
        if (isProgBackup(restorePick)) return "程序区 0xC000–0x100000 整块";
        if (crossFamilyWarn() != null) return "只能写信道 1–128";
        boolean[] p = restoreBlocks;
        if (p[2]) return "整块码表";
        if (p[0] && p[1]) return "信道 + 设置";
        if (p[1]) return "设置与其余";
        if (p[0]) return "信道 1–128";
        return "未选择";
    }

    void pickRestoreBackup() {
        final int nc = myBackupFiles().size();
        final int np = myProgBackups().size();
        final int nw = myWholeBackups().size();
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        // 2.20.82：三类和「备份电台」那三行一一对上，顺序也一样：整机 → 程序区 → 码表
        items.add(new MenuItem("整机备份 · 数据区（.zip）",
                (nw == 0 ? "现在一份都没有。" : "共 " + nw + " 份。")
                        + "整机包里有两样：flash.bin（整片数据区，不写回，那个只能刷固件）"
                        + "和 codeplug.bin（码表 32 KB）。这里取包里那份码表写回，等于写一次信道与设置。",
                C_GREY, this::pickWholeRestore, null));
        items.add(new MenuItem("程序区 · 固件本体（1 MB）",
                (np == 0 ? "现在一份都没有。" : "共 " + np + " 份。")
                        + "这是固件本体，不是信道码表：写下去等于刷一次同一族固件。"
                        + "\n电台要进更新模式（关到底、按住 PTT+SK1 开机），写的时候别拔线。",
                C_GREY, this::pickProgRestore, null));
        items.add(new MenuItem("信道 · 码表（32 KB）",
                (nc == 0 ? "现在一份都没有。" : "共 " + nc + " 份。")
                        + "只动信道和设置，最常见；跨族时只允许写信道 1–128。"
                        + "\n写之前会自动留一份「写回前_码表_时间」。",
                C_GREY, () -> pickCpRestore(false), null));
        menuSheet("写回哪一类？",
                "跟「备份电台」「我的备份」那三类同名，别拿错：整机包是 .zip（里面取码表），"
                        + "程序区是 1 MB 的固件本体，码表是 32 KB 的信道表。",
                items);
    }

    /** 从整机包里取出 codeplug.bin 当码表写回；flash.bin 一律不碰。 */
    void pickWholeRestore() {
        final java.util.List<File> all = myWholeBackups();
        if (all.isEmpty()) {
            lockEnd("没有整机备份", "一份都没有",
                    "先在「备份与还原 → 整机备份 · 数据区」存一份，回来这里就能从包里取码表写回。\n\n电台一点都没动。",
                    false, null);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : all) {
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()));
            items.add(new MenuItem(when + " · " + Firmware.pretty((int) f.length()),
                    f.getName() + "\n点它就把包里那份 codeplug.bin（码表 32 KB）取出来当备份选上；"
                            + "包里的 flash.bin 不动，也写不回去（那是整片，只能刷固件）。",
                    C_GREY, () -> bgLine("解整机包", () -> {
                        try {
                            final File cp = cpFromWholeZip(f);
                            final String src = "整机包 " + when + " · 取出的码表";
                            restoreZipLen = (int) f.length();
                            restoreZipWhen = f.lastModified();
                            runOnUiThread(() -> selectRestore(cp, src));
                        } catch (Throwable t) {
                            final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                            runOnUiThread(() -> lockEnd("这个包取不出码表", "没选上",
                                    "包：" + f.getName() + "\n原因：" + why + "\n\n"
                                            + "只有带 codeplug.bin 的整机包能这么用；只存了整片的包要写回就刷固件。电台一点都没动。",
                                    false, null));
                        }
                    }), null));
        }
        menuSheet("整机备份 · 数据区（" + all.size() + " 份）",
                "点一份就把包里那份码表取出来；回到上一页按红按钮才真写。", items);
    }

    /** 从整机包里把 codeplug.bin 抽到 App 私有 tmp 目录（不进「我的备份」列表）。 */
    File cpFromWholeZip(File zip) throws Exception {
        java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zip);
        try {
            java.util.zip.ZipEntry e = null;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry q = en.nextElement();
                if (q.getName().equalsIgnoreCase("codeplug.bin")) { e = q; break; }
            }
            if (e == null) throw new Exception("包里没有 codeplug.bin");
            java.io.InputStream in = zf.getInputStream(e);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            } finally { in.close(); }
            byte[] data = bo.toByteArray();
            if (data.length != 0x8000) throw new Exception("包里那份码表是 " + data.length + " 字节，不是 32768");
            File dir = new File(privDir(), "tmp");
            if (!dir.exists()) dir.mkdirs();
            String zn = "整机包取码表_"
                    + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".bin";
            File out = new File(dir, zn);
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            try { fo.write(data); } finally { fo.close(); }
            return out;
        } finally {
            try { zf.close(); } catch (Throwable ignored) { }
        }
    }

    /** 从程序区备份里挑一份当固件写回。 */
    void pickProgRestore() {
        final java.util.List<File> all = myProgBackups();
        if (all.isEmpty()) {
            lockEnd("没有程序区备份", "一份都没有",
                    "先在「备份与还原 → 程序区 · 固件本体」存一份 1 MB，回来这里就能选它写回。\n\n电台一点都没动。",
                    false, null);
            return;
        }
        java.util.List<MenuItem> items = new java.util.ArrayList<>();
        for (final File f : all) {
            String base = f.getName().replaceAll("(?i)\\.bin$", "");
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(f.lastModified()));
            String label = base.startsWith("DM32程序区备份") ? when : base;
            boolean ok = f.length() == 1024L * 1024;
            items.add(new MenuItem(label + " · " + Firmware.pretty((int) f.length())
                    + (ok ? "" : " · 整片，不能当程序区写"),
                    ok ? "1 MB 的那份：写回时只取 0xC000 往后那 976 KB，等于刷一次同族固件。"
                            : "这是整片 4 MB 的备份，不是 1 MB 程序区。写回请选 1 MB 那份；这一份只能留着看。",
                    ok ? C_GREY : Theme.sub2(),
                    ok ? () -> selectRestore(f)
                            : () -> lockEnd("这份不能写回", "它是整片 4 MB，不是 1 MB 程序区",
                            "整片备份是另一码事：写回它得整片擦写，现在没做这条路。\n\n"
                                    + "要写固件本体就选 1 MB 那份；没有的话回备份页存一份。电台一点都没动。", false, null),
                    null));
        }
        menuSheet("程序区 · 固件本体（" + all.size() + " 份）",
                "点一份就选上，回到上一页按红按钮才真写。", items);
    }

    /** 列表里点了一份：记下来、回写回页，不直接进写。 */
    void selectRestore(File f) {
        selectRestore(f, null);
    }

    /** src 不为空时右值就直接显示它（如「整机包 12-20 11:00 取码表」）。 */
    void selectRestore(File f, String src) {
        restorePick = f;
        restoreSrc = src;
        if (src == null) { restoreZipLen = 0; restoreZipWhen = 0; }   // 只有从整机包取码表那条路会另外记包体大小
        bkRestorePage = true;
        showTabFrom(4, backTo);
    }

    /** 选写哪几块；跨族时这条路直接封掉，只留信道。 */
    void pickRestoreRange() {
        if (restorePick == null) { pickRestoreBackup(); return; }
        if (isProgBackup(restorePick)) {
            textSheet("程序区只有整块",
                    "程序区是固件本体，不能像码表那样分块写：要么整块 976 KB 写，要么不写。\n\n"
                            + "· 只写 0xC000–0x100000（固件本体）\n"
                            + "· 0x0–0xC000 是引导程序，一个字节都不动\n"
                            + "· 数据区的信道、设置、卫星都不动，但换版本后码表布局可能对不上，信道名可能乱\n\n"
                            + "真要写就回去按红按钮，电台要进更新模式。");
            return;
        }
        if (crossFamilyWarn() != null) {
            lockEnd("跨族只能写信道", "这一份不是同一个族的备份",
                    crossFamilyWarn() + "\n\n要整块写就必须先刷回同族固件，或者换一份同族的备份。",
                    false, null);
            return;
        }
        final String[] items = {
                "信道 1–128（0x3790–0x6000）· 只动信道表，最常用",
                "设置与其余（0x3000–0x3790 + 0x6000–0x8000）· 频率/联系人/选项",
                "整块码表（0x1000–0x8000）· 含设置与选项；0x0–0x1000 是元数据指针区，永不写",
        };
        final boolean[] pick = restoreBlocks.clone();
        multiPick("写回哪几块？", "只勾要动的部分；没勾的那段电台里原样不动。", items, pick, "算了", "好了",
                sel -> {
                    restoreBlocks = sel;
                    bkRestorePage = true;
                    showTab(4);
                });
    }

    /** 备份里记的固件族：0 原厂 / 1 OpenDMR / 2 WaveX / 3 RadioFoundry 系 / -1 认不出。 */
    int cpFamKind(File f) {
        String s = cpFwText(f);
        if (s == null || s.trim().isEmpty()) return -1;
        String t = s.toLowerCase();
        if (t.contains("wavex")) return 2;
        if (t.contains("opendmr")) return 1;
        if (t.contains("mayhem") || t.contains("radiofoundry") || t.contains("radfoundry")) return 3;
        if (t.contains("cps") || t.contains("原厂") || t.contains("中文优化") || t.contains("官方")) return 0;
        return -1;
    }

    String famLabel(int k) {
        return k == 0 ? "原厂 / 中文优化" : k == 1 ? "OpenDMR 系" : k == 2 ? "WaveX" : "RadioFoundry 系";
    }

    /** 备份信息卡里「固件：」那行原文。 */
    String cpFwText(File f) {
        try {
            File c = new File(privDir(), f.getName().replace(".bin", "") + "_信息卡.txt");
            if (!c.exists()) return null;
            String t = new String(readAll(c), java.nio.charset.Charset.forName("UTF-8"));
            for (String line : t.split("\n")) {
                if (line.startsWith("固件：")) return line.substring(3).trim();
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** 跨族警告：备份的族和现在装的对不上时返回一段话，否则 null。 */
    String crossFamilyWarn() {
        if (restorePick == null || isProgBackup(restorePick)) return null;
        int mine = famKind(), theirs = cpFamKind(restorePick);
        if (mine < 0 || theirs < 0 || mine == theirs) return null;
        return "这份备份来自「" + famLabel(theirs) + "」，现在这台装的是「" + famLabel(mine) + "」。"
                + "两族码表布局不一样，整块写会把信道名写成乱码、严重的开不了机，所以这里只允许写信道 1–128。";
    }

    /** 点红按钮：读出来、校验、再进最后一道确认。 */
    void runRestore() {
        if (lockBusy) { say("还有活儿在跑，等它完再点"); return; }
        if (restorePick == null) { pickRestoreBackup(); return; }
        if (isProgBackup(restorePick)) { runProgRestore(); return; }
        final File f = restorePick;
        byte[] data;
        try {
            data = readAll(f);
        } catch (Exception e) {
            lockEnd("这份读不了", "文件打不开", "文件：" + f.getName() + "\n\n" + e.getMessage()
                    + "\n\n电台一点都没动。", false, null);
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
        int[][] rg = crossFamilyWarn() != null ? new int[][]{{0x3790, 0x6000}} : restoreRanges(restoreBlocks);
        if (rg.length == 0) {
            lockEnd("一块都没勾", "这次不写", "回上一页把「写哪几块」勾上再点。\n\n电台一点都没动。", false, null);
            return;
        }
        confirmRestore(data, f.getName(), n1, rg);
    }

    /** 程序区备份当固件写回：只取 0xC000 往后那 976 KB，走已经验证过的刷固件那条路。 */
    void runProgRestore() {
        final File f = restorePick;
        if (f == null) { pickRestoreBackup(); return; }
        if (f.length() != 1024L * 1024) {
            lockEnd("这份不能写回", "它是整片，不是 1 MB 程序区",
                    "文件：" + f.getName() + "\n大小：" + Firmware.pretty((int) f.length()) + "\n\n"
                            + "整片写回要整片擦写，现在没做这条路。要写固件本体请选 1 MB 那份。\n\n电台一点都没动。",
                    false, null);
            return;
        }
        final byte[] all;
        try {
            all = readAll(f);
        } catch (Exception e) {
            lockEnd("这份读不了", "文件打不开", "文件：" + f.getName() + "\n\n" + e.getMessage()
                    + "\n\n电台一点都没动。", false, null);
            return;
        }
        if (all.length != 1024 * 1024) {
            lockEnd("这份不能用", "大小不对",
                    "文件：" + f.getName() + "\n大小：" + all.length + " 字节（应该是 1048576）\n\n电台一点都没动。",
                    false, null);
            return;
        }
        // 备份是 flash 0 起的整 1 MB：0x0–0xC000 引导 + 0xC000–0x100000 固件本体。
        // 刷机通道只写应用区，所以把前面 48 KB 切掉，正好是 976 KB 的固件本体。
        final byte[] img = new byte[0xF4000];
        System.arraycopy(all, 0xC000, img, 0, 0xF4000);
        final String sha = Firmware.sha256(img);
        AlertDialog d = themed()
                .setTitle("把程序区写回电台？")
                .setMessage("文件：" + f.getName() + "\n"
                        + "写哪块：0xC000–0x100000（976 KB · 固件本体）；0x0–0xC000 的引导一个字节都不动\n"
                        + "镜像 sha256：" + sha.substring(0, 16) + "…\n\n"
                        + "这一步等于刷一次同一族固件：\n"
                        + "· 电台先关到底，按住 PTT+SK1 开机进更新模式（App 会一步一步等你，不用自己找入口）\n"
                        + "· 写的时候别拔线、别断电；中途断了应用区已经擦掉，只能再刷一次\n"
                        + "· 写完电台不会自己重启，旋钮关到底再开，就进这份固件\n\n"
                        + "信道、设置、卫星都不动；但换版本后码表布局可能对不上，信道名可能变成「?」。\n"
                        + "不确定就点左边。")
                .setNegativeButton("先不写", null)
                .setPositiveButton("开始写", (dd, w) -> {
                    say("从程序区备份写回：只写 0xC000–0x100000，sha256 " + sha.substring(0, 16) + "……");
                    picked = img;
                    selFw = "";
                    bkRestorePage = false;
                    showTab(1);
                    doFlash();
                })
                .create();
        d.setOnShowListener(x -> {
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(C_RED);
        });
        d.show();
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
                            + (same ? (rebootState == 1
                            ? "电台已经重启（屏幕黑一下再亮），新码表现在就是活的。"
                            : rebootState == 4 ? "电台正在重启，等屏幕亮回信道界面。"
                            : rebootState == 2 ? "重启命令回了 '-' 但没真停：先按一下电台任意键退出「PC 连接」画面。"
                            : rebootState == 5 ? "收尾时串口出错，重启命令没发出去：按一下任意键退出「PC 连接」画面。"
                            : "这版固件没有重启命令，按一下任意键退出「PC 连接」画面。")
                            : "先别关机，去「信道」页读一次看看对不对。")
                            + (same ? radioIdleTip() : ""),
                    same, same ? "回信道页" : "去信道页看看",
                    same ? () -> showTab(2) : this::doReadChannels);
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
                    false, noWrite ? "知道了" : "再试一次", noWrite ? null : this::runRestore);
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
            afterBaseProg = null;      // 1 MB 没成：两份流程到此为止，回备份页重按一次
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
                        : "\n固件本体（程序区）：想留一份就在「备份电台」卡里点右边那个「程序区 · 1 MB」。")
                        + radioIdleTip(), true, null);
        Codeplug.Table t = Codeplug.parse(all);
        if (t != null) say("这份备份里能找到频道块（0x" + Integer.toHexString(t.pageAddr) + "），" + t.channels.size() + " 条，能当还原底稿。");
        else say("这份备份按原始字节存着（这版固件不是原厂码表布局，这不影响还原）。");
        return true;
    }

    /** 固件关着「读 MCU 程序区」（CPS 区 5）时的另一条路：让电台进 boot ROM，用 stub 直读程序 flash。 */
    void askBackupProgramRom() {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return; }
        themed().setTitle("用更新模式读程序区？")
                .setMessage("固件不给 CPS 读区 5，所以走芯片自带的那条：\n\n"
                        + "① 把电台关掉\n② 写频线插到底\n③ 只按电源键开机（PTT、SK1 都别按）\n\n"
                        + "点「开始」以后 App 先听 3 分钟。开机那一瞬间它只打招呼几十毫秒，没赶上就再关一次电、重新开机，"
                        + "App 会一直听着，不用重新点。\n\n"
                        + "接上就读 1 MB 程序区，读完自动复位电台，回普通开机。"
                        + "只读不写，电台里的东西一个字节都不动。")
                .setNegativeButton("先不读", null)
                .setPositiveButton("开始", (d, w) -> doBackupProgramRom())
                .show();
    }

    /** 真读：boot ROM → stub → 程序 flash 0 起 1 MB → 存文件 + 记账。 */
    void doBackupProgramRom() {
        if (lockBusy) { say("还有一份备份在跑，等它完再点"); return; }
        lockOpen("更新模式读程序区", "正在读程序区 1 MB",
                "电台关掉 → 只按电源键开机（别按 PTT / SK1）。读完 App 会复位电台。");
        lockAt(0, 1024 * 1024);
        say("更新模式读程序区：先等电台进 boot ROM（最多 3 分钟，可以反复开关电台）");
        bgLine("更新模式读程序区", () -> {
            try {
                byte[] stub = assetFile("c7000-stub.bin");
                Port p = cable();
                if (p == null) throw new FlashError("线没通：写频线插到底再试");
                RomLoader.Listener cb = new RomLoader.Listener() {
                    public void log(String s) { say(s); }
                    public void progress(int done, int total) { lockAt(done, total); }
                    public boolean cancelled() { return lockCancel; }
                };
                RomLoader rl = new RomLoader(p, cb);
                say("按这个顺序：① 电台关掉　② 线插到底　③ 只按电源键开机（PTT / SK1 别按）");
                rl.enter(stub, 180);
                rl.configure();
                say("ROM 已接管，开始读程序 flash 0 起的 1 MB");
                byte[] mem;
                try {
                    mem = rl.readProgram(0, 1024 * 1024);
                } catch (FlashError re) {
                    String m = re.getMessage() == null ? "" : re.getMessage();
                    if (m.contains("状态 11")) {
                        say("这版 stub 不认 0x09 这条读命令，先把它的命令表摸一遍……");
                        String table = rl.probeOps();
                        throw new FlashError("stub 不认 0x09（读）。它认的操作码：" + table
                                + "\n完整结果在上面日志里。\n\n（这不影响电台，电台一点没动。"
                                + "把这段日志发我，我按它真正的读命令改。）");
                    }
                    throw re;
                }
                int nz = 0;
                for (byte b : mem) if ((b & 0xFF) != 0xFF) nz++;
                if (nz < 4096) throw new FlashError("读回来几乎是空的（非 FF 只有 " + nz + " 字节），地址对不上，不当底稿");
                String name = bkFileName("程序区备份", "bin");
                String where = save(name, mem);
                String sha = Firmware.sha256(mem);
                say("存到：" + where);
                say("sha256 " + sha);
                markBackup("prog", name, mem.length);
                area5No = false;
                getSharedPreferences("dm32", MODE_PRIVATE).edit().putBoolean("area5No", false).apply();
                try { rl.resetChip(); } catch (Throwable ignored) { }
                releaseRadio();
                lockEnd("程序区备份", "1 MB 已经存到手机",
                        "文件：" + name + "\n大小：" + Firmware.pretty(mem.length)
                                + "\nSHA-256：" + sha.substring(0, 16) + "…\n存到：" + where
                                + "\n\n这份是 boot ROM 里直读的程序 flash（0x0 起 1 MB），"
                                + "写回时走「整片 / 固件」那条，别拿它当码表。"
                                + "\n\n电台已复位，回普通开机。", true, null);
            } catch (FlashError e) {
                final String m = e.getMessage();
                say("读失败：" + m);
                try { releaseRadio(); } catch (Throwable ignored) { }
                lockEnd("程序区备份", "这次没读成", m + "\n\n电台没被改动。再试就重新走一遍：关掉 → 按住 PTT+SK1 开机。",
                        false, "再试一次", this::doBackupProgramRom);
            } catch (Throwable t) {
                say("出错：" + t);
                try { releaseRadio(); } catch (Throwable ignored) { }
                lockEnd("程序区备份", "这次没读成", String.valueOf(t), false, "再试一次", this::doBackupProgramRom);
            }
        });
    }

    void doBackupProgram(int kb) {
        if (lockBusy) { afterBaseProg = null; say("还有一份备份在跑，等它完再点"); return; }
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
            final Runnable nx = afterBaseProg;
            afterBaseProg = null;
            if (nx != null) {
                // 一键存两份：1 MB 好了不弹完成卡，直接接 9 MB（锁层不关，进度接着走）
                lockBusy = false;
                lockCancel = false;
                say("程序区 1 MB 存好了（" + name + "），接着读数据区 9 MB");
                bg(nx);
                return;
            }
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
        return bkTreeUri.isEmpty() ? "下载/DM32/备份" : (bkTreeName.isEmpty() ? "自选目录" : bkTreeName);
    }

    /** 备份文件名：改过名就按「自定义名_时间」，没改就按「DM32码表备份_时间」。 */
    String bkFileName(String kind, String ext) {
        String p = bkPrefix == null ? "" : bkPrefix.trim();
        if (!p.isEmpty()) return p + "_" + stamp() + "." + ext;
        return "DM32" + kind + "_" + stamp() + "." + ext;
    }

    static final int REQ_BK_DIR = 4242;
    static final int REQ_TIDY_DIR = 4243;   // 2.20.70：整理 下载/DM32 根上的旧文件，让用户指一次文件夹

    void pickBackupDir() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_BK_DIR);
        } catch (Throwable t) {
            lockEnd("换不了目录", "这台没有文件选择器", "系统里找不到「选择文件夹」这个界面。\n\n"
                    + "备份照旧存到「下载/DM32/备份」，不耽误用。", false, null);
        }
    }

    /** 那个目录叫什么：从授权里问一句，问不到就用路径尾巴。 */
    /** 老文件归位：先让用户指一次「下载/DM32」，再按类挪进各格（SAF，不需要「所有文件访问」权限）。 */
    void askTidyOld() {
        android.util.Log.i("DM32", "tidy ask: 打开文件夹选择器");
        say("选「下载/DM32」这个文件夹，App 才好把里面的旧文件归进各格");
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            i.putExtra("android.provider.extra.INITIAL_URI", Uri.parse(
                    "content://com.android.externalstorage.documents/document/primary%3ADownload%2FDM32"));
        } catch (Throwable ignored) { }
        try {
            startActivityForResult(i, REQ_TIDY_DIR);
        } catch (Throwable t) {
            android.util.Log.i("DM32", "tidy ask 失败: " + t);
            say("打不开系统文件选择器：" + em(t));
        }
    }

    /** 把选中的这个文件夹里散着的文件按 dmSubOf 归进子格：复制一份到子格 → 删掉根上那份。 */
    void tidyOldUnderTree(Uri tree) {
        final String root;
        try {
            root = android.provider.DocumentsContract.getTreeDocumentId(tree);
        } catch (Throwable t) {
            say("这个文件夹读不了：" + em(t));
            return;
        }
        say("开始整理，文件多的话要一会儿…");
        bg(() -> {
            int moved = 0, kept = 0;
            java.util.HashMap<String, Uri> dirs = new java.util.HashMap<>();
            try {
                Uri rootDoc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, root);
                Uri kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, root);
                android.database.Cursor c = getContentResolver().query(kids, new String[]{
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
                java.util.List<String[]> todo = new java.util.ArrayList<>();
                if (c != null) {
                    try {
                        while (c.moveToNext()) {
                            String mime = c.getString(2);
                            if (mime != null && mime.startsWith("vnd.android.document/directory")) {
                                // 2.20.71：已经存在的子格直接拿来用（以前每跑一次就多出一个「备份 (1)」）
                                String dn = c.getString(1);
                                if (dn != null) dirs.put(dn.trim(), android.provider.DocumentsContract
                                        .buildDocumentUriUsingTree(tree, c.getString(0)));
                                continue;
                            }
                            String nm = c.getString(1);
                            if (nm == null) continue;
                            String ln = nm.toLowerCase();
                            if (!(ln.endsWith(".bin") || ln.endsWith(".log") || ln.endsWith(".zip")
                                    || ln.endsWith(".txt") || ln.endsWith(ChannelPack.EXT))) continue;
                            todo.add(new String[]{c.getString(0), nm});
                        }
                    } finally { c.close(); }
                }
                java.util.HashMap<String, java.util.HashSet<String>> have = new java.util.HashMap<>();
                for (String[] it : todo) {
                    String did = it[0], nm = it[1];
                    String sub = dmSubOf(nm);
                    if (sub.equals(DM_ROOT) || sub.isEmpty()) { kept++; continue; }
                    String leaf = sub.substring(sub.lastIndexOf('/') + 1);
                    try {
                        Uri dir = dirs.get(leaf);
                        if (dir == null) {
                            dir = android.provider.DocumentsContract.createDocument(
                                    getContentResolver(), rootDoc, "vnd.android.document/directory", leaf);
                            dirs.put(leaf, dir);
                        }
                        if (dir == null) { kept++; continue; }
                        java.util.HashSet<String> hv = have.get(leaf);
                        if (hv == null) { hv = childNames(dir); have.put(leaf, hv); }
                        // 2.20.71：同名的已经在那格了就不再拷一份
                        if (hv.contains(nm)) { kept++; continue; }
                        Uri src = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, did);
                        Uri dst = android.provider.DocumentsContract.createDocument(
                                getContentResolver(), dir, "application/octet-stream", nm);
                        if (dst == null) { kept++; continue; }
                        java.io.InputStream in = getContentResolver().openInputStream(src);
                        OutputStream out = getContentResolver().openOutputStream(dst);
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        out.close();
                        android.provider.DocumentsContract.deleteDocument(getContentResolver(), src);
                        hv.add(nm);
                        moved++;
                    } catch (Throwable t) {
                        kept++;
                        android.util.Log.i("DM32", "tidy saf " + nm + " 跳过: " + t);
                    }
                }
                final int m0 = moved, k0 = kept;
                runOnUiThread(() -> say("归好 " + m0 + " 个" + (k0 > 0 ? "，" + k0 + " 个没动（重名或读不了）" : "")));
            } catch (Throwable t) {
                android.util.Log.i("DM32", "tidy saf 失败: " + t);
                runOnUiThread(() -> say("整理没成：" + em(t)));
            }
        });
    }

    /** 这一层里已经有哪些文件名（归位时用来避免重复拷）。 */
    java.util.HashSet<String> childNames(Uri dirDoc) {
        java.util.HashSet<String> s = new java.util.HashSet<>();
        try {
            Uri kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(dirDoc,
                    android.provider.DocumentsContract.getDocumentId(dirDoc));
            android.database.Cursor c = getContentResolver().query(kids,
                    new String[]{android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) s.add(String.valueOf(c.getString(0)));
                } finally { c.close(); }
            }
        } catch (Throwable ignored) { }
        return s;
    }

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
            if (doc == null) { say("自选目录建不了文件，改存 下载/DM32/备份"); return null; }
            OutputStream o = getContentResolver().openOutputStream(doc);
            o.write(data);
            o.close();
            return bkWhere() + "/" + name;
        } catch (Throwable t) {
            say("自选目录写不进去（" + t.getMessage() + "），改存 下载/DM32/备份");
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
    String saveFile(String name, File src) { return saveFileTo(dmSubOf(name), name, src); }

    String saveFileTo(String sub, String name, File src) {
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
                say("自选目录写不进去（" + t.getMessage() + "），改存 下载/DM32/备份");
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return "写入失败（MediaStore 拒绝）";
                copyTo(src, getContentResolver().openOutputStream(u));
                return "下载/" + sub + "/" + name;
            }
            File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), sub);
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

    String savePublic(String name, byte[] data) { return savePublicTo(dmSubOf(name), name, data); }

    /** sub = 「DM32/固件」这种带格子的相对路径；自选目录（SAF）还是平铺，用户自己管。 */
    String savePublicTo(String sub, String name, byte[] data) {
        if (bkTreeUri != null && !bkTreeUri.isEmpty()) {
            String r = saveToTree(name, data);
            if (r != null) return r;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return "写入失败（MediaStore 拒绝）";
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(data);
                o.close();
                return "下载/" + sub + "/" + name;
            }
            File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), sub);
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
    /** 有名字的才算一条真信道：空槽、读歪的记录不参与重排、不参与去重。 */
    static boolean namedCh(OpenFw.Ch c) {
        return c != null && c.name != null && c.name.trim().length() > 0;
    }

    /** 表里出现重号（2.22.4 之前拖出来的）就按号码去重，留第一条；读完电台本来也会整表重来。 */
    void healOfList() {
        if (ofList == null || ofList.isEmpty()) return;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.List<OpenFw.Ch> out = new java.util.ArrayList<>();
        for (OpenFw.Ch c : ofList) {
            if (c == null) continue;
            if (c.number > 0 && !seen.add(c.number)) continue;
            out.add(c);
        }
        java.util.Set<String> keys = new java.util.HashSet<>();
        java.util.List<OpenFw.Ch> out2 = new java.util.ArrayList<>();
        for (OpenFw.Ch c : out) {
            if (c == null) continue;
            if (namedCh(c)) {
                String k = c.name.trim() + "|" + c.rxHz + "|" + c.txHz;
                if (!keys.add(k)) continue;
            }
            out2.add(c);
        }
        if (out2.size() != ofList.size()) {
            int drop = ofList.size() - out2.size();
            ofList = out2;
            say("这份表里有 " + drop + " 条重复（拖动排序早期版本留下的），已按号码和名字去重；插线点 ① 重读一遍就完全对上电台。");
        }
    }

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
            healOfList();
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
                .putInt("chKind", chKind).putInt("ofBase", ofBase).putInt("ofKind", ofKind)
                .putInt("nameKindPick", nameKindPick).apply();
    }

    void loadKind() {
        android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
        chKind = sp.getInt("chKind", 0);
        nameKindPick = sp.getInt("nameKindPick", 2);
        nameCodecFollow();
        ofBase = sp.getInt("ofBase", 0);
        ofKind = sp.getInt("ofKind", OpenFw.KIND_OPENDMR);
    }
    int ofBase = 0;                    // 码表基址（RadioFoundry/DM-32UV = 0x700000，OpenDMR = 0）
    /** 2.31.0：名字编码。2 = 自动（按电台里现有的中文名判），0 = 强制 GB，1 = 强制 UTF-8。 */
    int nameKindPick = 2;
    int ofListKind = -1;               // 2.20.72：这份 ofList 是按哪一族读进来的（-1 = 早于这版，不知道）
    int ofListBase = -1;               // 2.20.72：读进来时的基址
    boolean writeFullWanted = false;
    boolean writeForceAll = false;   // 2.20.77：确认弹层里点了「强制全写」   // 2.20.72：「整表重写」：不看 dirty，整表按当前族重编码重写
    byte[] wxImg;                     // WaveX 信道区整片映像
    java.util.List<WaveX.Rec> wxList;
    LinearLayout chBox;

    /** 2.20.98：固件那一条压成两行（原来一张带 ⓘ 的大卡 + 一段说明 + 一条状态话，占掉近四分之一屏）。 */
    void cpStrip() {
        final int k = famKind();
        LinearLayout c = listCard();
        c.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(oval(k >= 0 ? C_GREEN : (famProbing ? Theme.sub3() : 0xFFFF9500)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(8);
        r.addView(dot, dlp);
        TextView nm = text(k >= 0 ? famOf() : (famProbing ? "正在识别固件……" : "还没认出固件"), Theme.txt(), 16);
        nm.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView again = text("重识别 \u203A", Theme.acc(), 13);
        again.setPadding(dp(10), dp(4), dp(2), dp(4));
        again.setOnClickListener(v -> {
            // 认过的也要清：换过固件以后 radioMode 是过期的，不清就永远不会重新探
            radioMode = null;
            radioDetail = null;
            fwNow = null;
            famAuto = "";
            famProbing = false;
            famTried = false;
            refreshStatus();
            showTab(tab);
        });
        r.addView(again);
        c.addView(r);
        String when = cacheAt > 0
                ? "读于 " + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new java.util.Date(cacheAt))
                : "还没读";
        String tail = k >= 0 ? "照它的地址和块结构走"
                : famProbing ? "几秒就好" : "插上写频线点「读电台」";
        TextView s2 = text(when + " · " + tail, Theme.sub2(), 12);
        s2.setPadding(dp(16), dp(3), 0, 0);
        c.addView(s2);
        body.addView(c);
    }

    /**
     * 2.20.98：这一页只剩一条动线 —— 读/写并排 → 码表一行一张表 → 码表包压底。
     * 原来同一件事有三个入口（通栏「读电台」/「打开信道列表」/ 五颗胶囊里的「信道表」），
     * 点哪个都到同一批表、落点却不一样；写还排在读前面。现在：一页一个「读」，一处「写」，
     * 六张表一行一张表、点哪行进哪页，写只在读过以后才可点。
     */
    void channelsCards() {
        lockPage();                       // 这一页一屏正好装完，锁死不滚
        final int fk = famKind();
        // 表都进各自的整屏列表页了，内联的那几个盒子置空：老的 show* 走到就自己去刷主页
        chBox = null; ctBox = null; rlBox = null; dtBox = null; znBox = null; stBox = null; nfBox = null;

        // ① 读 / 写 并排：读是这一页唯一的主按钮，写没读过时是灰的、按不动
        LinearLayout rwCard = listCard();
        rwCard.setPadding(dp(12), dp(12), dp(12), dp(10));
        LinearLayout rw = new LinearLayout(this);
        rw.setOrientation(LinearLayout.HORIZONTAL);
        rw.setGravity(Gravity.CENTER_VERTICAL);
        Button rdAll = bigButton("读电台", C_BLUE, v -> readAllPick());
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpR.topMargin = 0;
        lpR.bottomMargin = 0;
        rw.addView(rdAll, lpR);
        // 2.26.0：读 / 写 并排，两款按钮同一个款式（实心强调色、白字、同一圆角同一高度），
        // 只用「能不能点」区分：没读过时整颗变灰按不动。
        chWriteBtn = bigButton("写入电台", C_BLUE, v -> confirmWriteChannels());
        LinearLayout.LayoutParams lpW = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpW.leftMargin = dp(8);
        lpW.topMargin = 0;
        lpW.bottomMargin = 0;
        rw.addView(chWriteBtn, lpW);
        rwCard.addView(rw);
        TextView cap = text(fk == 0 || fk == 2
                ? "读＝把信道表读回来；写＝改动先存 App，点这一下才进电台"
                : "读＝五张表一次读完；写＝改动先存 App，点这一下才进电台", Theme.sub2(), 11);
        cap.setPadding(dp(2), dp(8), dp(2), 0);
        rwCard.addView(cap);
        body.addView(rwCard);

        // ② 码表：一行一张表，右边只有数量和 ›，点哪行进哪页（表里再改、再删）
        LinearLayout lc = listCard();
        TextView lh = text("码表", Theme.txt(), 20);
        lh.setTypeface(Typeface.DEFAULT_BOLD);
        lh.setPadding(dp(16), dp(14), dp(16), dp(4));
        lc.addView(lh);
        cpCard = lc;                      // 2.22.1：这张卡要支持长按（选择 / 删除）和按住 ≡ 拖动排序
        cpRowViews.clear();
        cpRowKeys.clear();
        cpBar = null;
        cpBarKey = null;

        // 空槽是补出来的行，不算信道：跟列表页头「共 N 条」同一个口径
        final int nCh = fk == 0 ? (cpTable == null ? 0 : cpTable.channels.size())
                : fk == 2 ? (wxList == null ? 0 : wxList.size())
                : (ofList == null ? 0 : ofList.size() - chEmpties(ofList));
        cpRow("ch", lc, "信道表", nCh > 0 ? nCh + " 条" : "还没读", () -> {
            if (nCh > 0) openChPageByFam(); else cpNeedRead();
        });

        if (fk != 0 && fk != 2) {
            final int nCt = ctList == null ? 0 : ctList.size();
            cpRow("ct", lc, "联系人", nCt > 0 ? nCt + " 个" : "还没读", () -> {
                if (ctList != null) openContactsPage(); else cpNeedRead();
            });
            final int nRl = rlList == null ? 0 : rlList.size();
            cpRow("rl", lc, "接收组", nRl > 0 ? nRl + " 组" : "还没读", () -> {
                if (rlList != null) openRxPage(); else cpNeedRead();
            });
            final int nDt = dtList == null ? 0 : dtList.size();
            cpRow("dt", lc, "DTMF", nDt > 0 ? nDt + " 个" : "还没读", () -> {
                if (dtList != null) openDtmfPage(); else cpNeedRead();
            });
            final int nZn = znList == null ? 0 : znList.size();
            cpRow("zn", lc, "区域", nZn > 0 ? nZn + " 个" : "还没读", () -> {
                if (znList != null) openZonePage(); else cpNeedRead();
            });
            final int nAp = aprsRows == null ? 0 : aprsRows.size();
            cpRow("ap", lc, "APRS 台站", nAp > 0 ? nAp + " 条" : "还没导入", this::openAprsPage);
        }

        if (fk == 0) {
            cpRow("st", lc, "台站信息", stGen == null ? "还没读" : ("DMR ID " + stGen.dmrId),
                    this::stockGenRow);
        }

        if (fk != 0) {
            // 呼号 / DMR ID 不再单占一张卡：成了列表最后一行，点一下就能读、能改
            String uv;
            if (userCall == null || userCall.trim().isEmpty()) {
                uv = userDmrId == 0 ? "还没读" : ("ID " + userDmrId);
            } else {
                uv = userCall + (userDmrId == 0 ? "" : (" · " + userDmrId));
            }
            cpRow("user", lc, "电台信息（呼号 / DMR ID）", uv, this::openUserPage);
        }
        cpApplyOrder();                    // 上次拖过的顺序接着用
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lcLp.bottomMargin = dp(12);
        lc.setLayoutParams(lcLp);
        body.addView(lc);

        // ③ 码表包压到最后（跟列表同一张卡，卡一直铺到屏底，底下不留一条灰带）
        cpPack = null;
        if (fk != 0 && fk != 2) {
            LinearLayout pack = new LinearLayout(this);
            pack.setOrientation(LinearLayout.VERTICAL);
            cpPack = pack;
            lc.addView(pack);
            pack.addView(hairline());
            TextView pt = text("码表包", Theme.txt(), 13);
            pt.setTypeface(Typeface.DEFAULT_BOLD);
            pt.setPadding(dp(16), dp(12), dp(16), dp(2));
            pack.addView(pt);
            TextView ps = text("一个 zip 里六张 csv，电脑写频工具能直接导入；换固件前先打包，刷完再导入", Theme.sub2(), 11);
            ps.setPadding(dp(16), 0, dp(16), dp(10));
            pack.addView(ps);
            LinearLayout pr = new LinearLayout(this);
            pr.setOrientation(LinearLayout.HORIZONTAL);
            pr.setPadding(dp(16), 0, dp(16), dp(8));
            final int haveCh = ofList == null ? 0 : ofList.size();
            Button pkSave = chip(haveCh > 0 ? "打包存一份 · " + haveCh + " 条" : "打包存一份 · 还没读", v -> cpExport());
            Button pkLoad = chip("导入一份", v -> cpImportPick());
            LinearLayout.LayoutParams pl1 = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            pl1.topMargin = 0;
            pr.addView(pkSave, pl1);
            LinearLayout.LayoutParams pl2 = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            pl2.leftMargin = dp(6);
            pl2.topMargin = 0;
            pr.addView(pkLoad, pl2);
            pack.addView(pr);
        }

        // 内容比一屏短时，让这一卡吃满剩下的高度：底下看到的是白卡，不是一条灰带
        View tail = new View(this);
        lc.addView(tail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        syncChWriteBtn();
    }

    // ------------------------------------------------ 2.22.1 码表卡：长按 → 选择 / 删除，按住 ≡ 拖动排序

    LinearLayout cpCard;                        // 码表那张卡
    final java.util.List<View> cpRowViews = new java.util.ArrayList<>();
    final java.util.List<String> cpRowKeys = new java.util.ArrayList<>();
    LinearLayout cpBar;                         // 长按某行弹出来的「按住右边 ≡ 上下拖 · 完成」条
    LinearLayout cpPack;                        // 卡底「码表包」那一块（排序模式时先收起来）
    String cpBarKey;
    View cpDragRow;
    float cpDragDown;
    boolean cpDragArmed;

    /** 小圆角按钮：卡里这种临时操作条用的，比底栏的键小一号。 */
    TextView microBtn(String txt, int fg, int bg) {
        TextView b = text(txt, fg, 13);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(bg, 10));
        b.setPadding(dp(13), dp(7), dp(13), dp(7));
        b.setClickable(true);
        return b;
    }

    String cpTitleOf(String key) {
        if ("ch".equals(key)) return "信道表";
        if ("ct".equals(key)) return "联系人";
        if ("rl".equals(key)) return "接收组";
        if ("dt".equals(key)) return "DTMF";
        if ("zn".equals(key)) return "区域";
        if ("ap".equals(key)) return "APRS 台站";
        if ("st".equals(key)) return "台站信息";
        if ("user".equals(key)) return "电台信息";
        return "这张表";
    }

    /** 码表卡里的一行：跟 addRow 一样，另挂长按（只进排序模式）和右侧 ≡ 拖动柄（长按后才露出来）。 */
    LinearLayout cpRow(String key, LinearLayout card, String title, String value, Runnable act) {
        LinearLayout row = addRow(card, title, value, act, true);
        row.setTag(key);
        cpRowViews.add(row);
        cpRowKeys.add(key);
        TextView h = microBtn("\u2261", Theme.sub3(), Theme.inner());
        h.setTag("handle");
        h.setVisibility(View.GONE);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.leftMargin = dp(6);
        row.addView(h, hp);
        cpDragAttach(h);
        // 2.23.0：长按只进「排序模式」——这张卡上不再有删除，删表里的一条要进到表里去删
        row.setOnLongClickListener(v -> {
            cpSortMode(row);
            return true;
        });
        return row;
    }

    /** 长按任意一行：进排序模式 —— 七行右边的 ≡ 全露出来，卡底一行提示 + 完成。 */
    void cpSortMode(View anchor) {
        if (cpCard == null) return;
        if (cpBar == null) {
            cpBar = new LinearLayout(this);
            cpBar.setOrientation(LinearLayout.HORIZONTAL);
            cpBar.setGravity(Gravity.CENTER_VERTICAL);
            cpBar.setPadding(dp(14), dp(8), dp(10), dp(8));
            cpBar.setBackgroundColor(Theme.inner());
            TextView hint = text("按住右边 ≡ 上下拖", Theme.sub2(), 11);
            cpBar.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView done = microBtn("完成", Theme.txt(), 0xFFFFFFFF);
            done.setOnClickListener(v -> cpBarGone());
            cpBar.addView(done);
        }
        ViewGroup gp = (ViewGroup) cpBar.getParent();
        if (gp != null) gp.removeView(cpBar);
        // 压在被长按那一行下面：这一页锁死不滚，放卡底会掉到屏幕外
        int at = anchor == null ? -1 : cpCard.indexOfChild(anchor);
        cpCard.addView(cpBar, at < 0 ? cpCard.getChildCount() : at + 1);
        if (cpPack != null) cpPack.setVisibility(View.GONE);
        for (View r : cpRowViews) {
            View h = r.findViewWithTag("handle");
            if (h != null) h.setVisibility(View.VISIBLE);
        }
    }

    void cpBarGone() {
        if (cpBar != null) {
            ViewGroup gp = (ViewGroup) cpBar.getParent();
            if (gp != null) gp.removeView(cpBar);
        }
        if (cpPack != null) cpPack.setVisibility(View.VISIBLE);
        for (View r : cpRowViews) {
            View h = r.findViewWithTag("handle");
            if (h != null) h.setVisibility(View.GONE);
        }
    }

    /** 清掉 App 里的这份缓存：回到「还没读」，数字跟着变，电台不动。 */
    void clearLocalTable(String key) {
        if ("ct".equals(key)) ctList = null;
        else if ("rl".equals(key)) rlList = null;
        else if ("dt".equals(key)) dtList = null;
        else if ("zn".equals(key)) znList = null;
        else if ("ap".equals(key)) aprsRows = new java.util.ArrayList<>();
        else if ("st".equals(key)) stGen = null;
        else if ("user".equals(key)) { userCall = ""; userDmrId = 0; }
        saveCacheSoon();
    }

    /** 按住 ≡ 拖：越过邻行一半就换位，松手把顺序存起来（只改 App 里的排列，不动电台）。 */
    void cpDragAttach(final TextView handle) {
        handle.setOnTouchListener((v, e) -> {
            if (cpCard == null) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    View rv = (View) v;
                    while (rv.getParent() != null && rv.getParent() != cpCard) rv = (View) rv.getParent();
                    if (rv.getParent() != cpCard) return false;
                    cpDragRow = rv;
                    cpDragDown = e.getRawY();
                    cpDragArmed = false;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (cpDragRow == null) return false;
                    if (!cpDragArmed) {
                        if (Math.abs(e.getRawY() - cpDragDown) < dp(6)) return true;
                        cpDragArmed = true;
                        cpDragRow.setBackground(round(Theme.inner(), 10));
                    }
                    float y = e.getRawY();
                    View up = cpSibling(cpDragRow, -1);
                    View dn = cpSibling(cpDragRow, 1);
                    if (up != null) {
                        int[] l = new int[2];
                        up.getLocationOnScreen(l);
                        if (y < l[1] + up.getHeight() / 2f) { cpSwap(cpDragRow, up); return true; }
                    }
                    if (dn != null) {
                        int[] l = new int[2];
                        dn.getLocationOnScreen(l);
                        if (y > l[1] + dn.getHeight() / 2f) { cpSwap(cpDragRow, dn); return true; }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean moved = cpDragArmed;
                    if (cpDragRow != null) cpDragRow.setBackground(null);
                    cpDragRow = null;
                    cpDragArmed = false;
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    if (moved) cpSaveOrder();
                    return true;
                }
            }
            return false;
        });
    }

    View cpSibling(View row, int dir) {
        if (cpCard == null) return null;
        int ci = cpCard.indexOfChild(row);
        for (int k = ci + dir; k >= 0 && k < cpCard.getChildCount(); k += dir) {
            View c = cpCard.getChildAt(k);
            Object t = c.getTag();
            if (t instanceof String && !"handle".equals(t)) return c;
        }
        return null;
    }

    void cpSwap(View a, View b) {
        int ia = cpCard.indexOfChild(a), ib = cpCard.indexOfChild(b);
        if (ia < 0 || ib < 0 || ia == ib) return;
        int lo = Math.min(ia, ib), hi = Math.max(ia, ib);
        View loV = cpCard.getChildAt(lo), hiV = cpCard.getChildAt(hi);
        cpCard.removeViewAt(hi);
        cpCard.removeViewAt(lo);
        cpCard.addView(hiV, lo);
        cpCard.addView(loV, hi);
    }

    void cpSaveOrder() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cpCard.getChildCount(); i++) {
            Object t = cpCard.getChildAt(i).getTag();
            if (t instanceof String && !"handle".equals(t)) {
                if (b.length() > 0) b.append(',');
                b.append((String) t);
            }
        }
        getSharedPreferences("dm32", MODE_PRIVATE).edit().putString("cpRowOrder", b.toString()).apply();
        toastLong("顺序存好了");
    }

    /** 按上次拖好的顺序排这七行；没拖过就保持默认。 */
    void cpApplyOrder() {
        if (cpCard == null || cpRowViews.isEmpty()) return;
        String raw = getSharedPreferences("dm32", MODE_PRIVATE).getString("cpRowOrder", "");
        java.util.List<String> want = new java.util.ArrayList<>();
        if (raw != null && !raw.isEmpty())
            for (String k : raw.split(",")) if (!k.isEmpty()) want.add(k);
        if (want.isEmpty()) return;
        java.util.Map<String, View> rows = new java.util.LinkedHashMap<>();
        java.util.Map<String, View> lines = new java.util.LinkedHashMap<>();
        for (View r : cpRowViews) {
            String k = (String) r.getTag();
            int ix = cpCard.indexOfChild(r);
            if (ix > 0) {
                View ln = cpCard.getChildAt(ix - 1);
                if (ln != null && !(ln.getTag() instanceof String)) {
                    lines.put(k, ln);
                    cpCard.removeView(ln);
                }
            }
            rows.put(k, r);
            cpCard.removeView(r);
        }
        java.util.List<String> order = new java.util.ArrayList<>();
        for (String k : want) if (rows.containsKey(k)) order.add(k);
        for (String k : cpRowKeys) if (!order.contains(k)) order.add(k);
        int at = cpCard.getChildCount() > 0 ? 1 : 0;
        for (String k : order) {
            View ln = lines.get(k);
            if (ln != null) cpCard.addView(ln, at++);
            cpCard.addView(rows.get(k), at++);
        }
    }

    /** 空槽条数：名字空、频率 0 的就是没写过的槽。所有「N 条」都按真信道算，空槽单独说。 */
    int chEmpties(java.util.List<OpenFw.Ch> list) {
        int e = 0;
        if (list != null) for (OpenFw.Ch c : list) {
            if (c != null && (c.name == null || c.name.trim().isEmpty()) && c.rxHz == 0) e++;
        }
        return e;
    }

    /** 这一张表还没读：一句话说清去哪读，不去开一个空页。 */
    void cpNeedRead() {
        say("这一张还没读：先点上面「读电台」。");
        toastLong("先点上面「读电台」读一遍");
    }

    /** 主页重画（读完、写完、改完回来，数字要跟着变）。 */
    void refreshCpPage() {
        if (tab != 2 || body == null || radioSeg != 0) return;
        if (imBuild) return;
        imBuild = true;
        try {
            body.removeAllViews();
            cpStrip();
            channelsCards();
        } finally {
            imBuild = false;
        }
    }

    /** 内联盒子撤掉以后，表里的改动由这里收口：整屏页开着就重开那一页，否则重画主页。 */
    void cpBoxGone() {
        if (tab != 2) return;
        String t = pageTitleNow;
        if (pageOverlay != null && t != null) {
            if (t.startsWith("接收组")) openRxPage();
            else if (t.startsWith("DTMF")) openDtmfPage();
            else if (t.startsWith("区域")) openZonePage();
            else if (t.startsWith("联系人")) openContactsPage();
            else if (t.startsWith("台站信息")) stockGenRow();
            else refreshCpPage();
            return;
        }
        refreshCpPage();
    }

    // ---- 2.20.98：六张表各自的整屏页（主页那一行点进来，页头挂「重读」） ----

    /** 页头「重读」：只重读信道表这一张，别的表一个字不动。 */
    void rereadChNow() {
        bgLine("重读信道表", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                busyShow("正在重读信道表……");
                doReadChannels();
                saveCacheSoon();
                say("信道表重读完成：" + (ofList != null ? ofList.size() + " 条" : ""));
                runOnUiThread(() -> {
                    renderChannels();
                    refreshStatus();
                    if (pageOverlay != null) openChPageByFam(); else refreshCpPage();
                });
            } catch (Throwable t) {
                say("重读信道表没成：" + t.getMessage());
            }
        });
    }

    /** 页头「重读」：只重读联系人这一张。 */
    void rereadCtNow() {
        bgLine("重读联系人", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                busyShow("正在重读联系人……");
                ctList = Cps.contacts(p, ofBase, (d, t) -> busyProg("正在读取联系人  " + d + " / " + t + " 字节", d, t));
                saveCacheSoon();
                say("联系人重读完成：" + ctList.size() + " 个");
                readSatAprsAside(p);
                runOnUiThread(() -> {
                    showContacts();
                    refreshStatus();
                    if (pageOverlay != null) openContactsPage(); else refreshCpPage();
                });
            } catch (Throwable t) {
                say("重读联系人没成：" + t.getMessage());
            }
        });
    }

    void openChPageByFam() {
        int fk = famKind();
        if (fk == 0) openStockChPage();
        else if (fk == 2) openWaveXPage();
        else openChListPage();
    }

    /** 原厂信道表：一行一条，点一行改（原来铺在主页里，现在整屏）。 */
    void openStockChPage() {
        if (cpTable == null || cpTable.channels.isEmpty()) { cpNeedRead(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        for (final Codeplug.Channel ch : cpTable.channels) {
            String tone = ch.rxTone.isEmpty() && ch.txTone.isEmpty() ? "无"
                    : ch.rxTone + "/" + (ch.txTone.isEmpty() ? "无" : ch.txTone);
            rows.add(new String[]{(ch.index + 1) + ". " + nmText(ch.name) + "\u3000"
                    + mhz(ch.rxHz) + " / " + mhz(ch.txHz) + "\u3000" + tone
                    + "\u3000" + (ch.dmr ? "DMR" : "模拟 FM")});
            taps.add(() -> editChannel(ch));
        }
        openListPage("信道表", "原厂码表 · 页 0x" + Integer.toHexString(cpTable.pageAddr)
                + " · 点一行改", rows, taps, null, false, null, null);
    }

    /** WaveX 信道表：它自己的 48 扇区，一行一条。 */
    void openWaveXPage() {
        if (wxList == null || wxList.isEmpty()) { cpNeedRead(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        for (final WaveX.Rec c : wxList) {
            String tone = c.rxTone.isEmpty() && c.txTone.isEmpty() ? "无"
                    : c.rxTone + "/" + (c.txTone.isEmpty() ? "无" : c.txTone);
            rows.add(new String[]{(c.index + 1) + ". " + nmText(c.name) + "\u3000"
                    + mhz(c.rx) + " / " + mhz(c.tx) + "\u3000" + tone + "\u3000" + c.modeName()});
            taps.add(() -> editWaveX(c));
        }
        openListPage("信道表", "WaveX · 点一行改", rows, taps, null, false, null, null);
    }

    void openRxPage() {
        if (rlList == null) { cpNeedRead(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (final Cps.RxList l : rlList) {
            StringBuilder sb = new StringBuilder("组 " + (l.index + 1) + "\u3000"
                    + (l.name == null || l.name.trim().isEmpty() ? "（未命名）" : l.name)
                    + "\u3000" + l.contacts.length + " 个");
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
            rows.add(new String[]{sb.toString()});
            taps.add(() -> editRxList(l));
            dels.add(() -> confirmDeleteRxList(l));
        }
        pageDels = null;      // 2.23.10：删除走列表页自己的那套（底栏「选择」/长按「删除这条」）
        pageAddLabel = "＋ 新增接收组";
        pageSort = rlSort();
        openListPage("接收组", "点一组改名字和成员 · 底栏新建 · 长按删", rows, taps, dels, false,
                this::newRxList, null, null, "重读", this::rereadRxNow);
    }

    /** 删掉一整个接收组：计数清 0、记录清 0xFF，直接写电台（写之前把那一格所在扇区备一份）。 */
    void confirmDeleteRxList(final Cps.RxList l) {
        final String nm = (l.name == null || l.name.trim().isEmpty())
                ? ("第 " + (l.index + 1) + " 组") : l.name;
        themed().setTitle("删掉接收组「" + nm + "」？")
                .setMessage("删了就是把这一格的计数清 0、记录整条清成 0xFF，**直接写进电台**。\n\n"
                        + "写之前先把那一格所在的 4 KB 扇区存到 下载/DM32，出事能原样写回。")
                .setNegativeButton("不删", null)
                .setPositiveButton("删掉", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
                    final int base = ofBase;
                    if (!saveSector(p, base + Cps.LISTS + l.index * Cps.LIST_SIZE)) return;
                    try {
                        busyShow("正在删接收组……");
                        byte[] rec = new byte[Cps.LIST_SIZE];
                        java.util.Arrays.fill(rec, (byte) 0xFF);
                        Cps.writeRecord(p, base + Cps.LISTS + l.index * Cps.LIST_SIZE, rec);
                        Cps.writeRecord(p, base + Cps.LIST_COUNTS + l.index, new byte[]{0});
                        if (rlList != null) rlList.remove(l);
                        say("接收组「" + nm + "」已清空，回读核对过");
                        saveCacheSoon();
                        runOnUiThread(() -> {
                            if (pageOverlay != null) openRxPage(); else refreshCpPage();
                        });
                        wrapUpRadio();
                    } catch (Throwable t) {
                        say("删接收组没成：" + t.getMessage());
                    }
                }))
                .show();
    }

    /** 删掉一条 DTMF：这一条 32 字节整条清 0xFF（回读时被跳过），直接写电台。 */
    void confirmDeleteDtmf(final Cps.Dtmf dm) {
        final String nm = (dm.name == null || dm.name.trim().isEmpty())
                ? ("第 " + (dm.index + 1) + " 个") : dm.name;
        themed().setTitle("删掉 DTMF「" + nm + "」？")
                .setMessage("删了就是把这一格整条清成 0xFF，**直接写进电台**。\n\n"
                        + "写之前先把那一格所在的扇区存到 下载/DM32。")
                .setNegativeButton("不删", null)
                .setPositiveButton("删掉", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    if (!saveSector(p, dm.addr)) return;
                    try {
                        busyShow("正在删 DTMF……");
                        byte[] rec = new byte[Cps.DTMF_SIZE];
                        java.util.Arrays.fill(rec, (byte) 0xFF);
                        Cps.writeRecord(p, dm.addr, rec);
                        if (dtList != null) dtList.remove(dm);
                        say("DTMF「" + nm + "」已清空，回读核对过");
                        saveCacheSoon();
                        runOnUiThread(() -> {
                            if (pageOverlay != null) openDtmfPage(); else refreshCpPage();
                        });
                        wrapUpRadio();
                    } catch (Throwable t) {
                        say("删 DTMF 没成：" + t.getMessage());
                    }
                }))
                .show();
    }

    /** 删掉一个区域：位图上这一位清 0（记录本身不动），直接写电台。 */
    void confirmDeleteZone(final Cps.Zone z) {
        final String nm = (z.name == null || z.name.trim().isEmpty())
                ? ("第 " + (z.index + 1) + " 个") : z.name;
        themed().setTitle("删掉区域「" + nm + "」？")
                .setMessage("删了就是把位图上这一位置 0（记录本身留着不动，不占地方也不显示），"
                        + "**直接写进电台**。\n\n写之前先把位图所在扇区存到 下载/DM32。")
                .setNegativeButton("不删", null)
                .setPositiveButton("删掉", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
                    final int addr = ofBase + Cps.ZONE_BITMAP + z.index / 8;
                    if (!saveSector(p, addr)) return;
                    try {
                        busyShow("正在删区域……");
                        byte[] one = new DebugLink(p, 3000).cpsReadBig(1, addr, 1, 2);
                        if (one == null || one.length < 1) throw new FlashError("读不到区域位图");
                        int b = (one[0] & 0xFF) & (0xFF ^ (1 << (z.index % 8)));
                        Cps.writeRecord(p, addr, new byte[]{(byte) b});
                        if (znList != null) znList.remove(z);
                        say("区域「" + nm + "」已清掉，回读核对过");
                        saveCacheSoon();
                        runOnUiThread(() -> {
                            if (pageOverlay != null) openZonePage(); else refreshCpPage();
                        });
                        wrapUpRadio();
                    } catch (Throwable t) {
                        say("删区域没成：" + t.getMessage());
                    }
                }))
                .show();
    }

    void rereadRxNow() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                busyShow("正在读取接收组列表……");
                rlList = Cps.rxLists(p, ofBase, (d, t) -> busyStep("正在读取接收组 第 " + d + "/" + t + " 条"));
                say("读出 " + rlList.size() + " 个接收组");
                saveCacheSoon();
                runOnUiThread(this::cpBoxGone);
            } catch (FlashError e) {
                say("读接收组失败：" + e.getMessage());
            }
        });
    }

    void openDtmfPage() {
        if (dtList == null) { cpNeedRead(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (final Cps.Dtmf d : dtList) {
            rows.add(new String[]{d.line()});
            taps.add(() -> editDtmf(d));
            dels.add(() -> confirmDeleteDtmf(d));
        }
        pageDels = null;
        pageAddLabel = "＋ 新增 DTMF";
        pageSort = dtSort();
        openListPage("DTMF 联系人", "点一个改名字 / 数码 · 底栏新建 · 长按删", rows, taps, dels, false,
                this::newDtmf, null, null, "重读", this::rereadDtmfNow);
    }

    void rereadDtmfNow() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                busyShow("正在读取 DTMF 联系人……");
                dtList = Cps.dtmfContacts(p, ofBase);
                say("读出 " + dtList.size() + " 个 DTMF 联系人");
                saveCacheSoon();
                runOnUiThread(this::cpBoxGone);
            } catch (FlashError e) {
                say("读 DTMF 失败：" + e.getMessage());
            }
        });
    }

    void openZonePage() {
        if (znList == null) { cpNeedRead(); return; }
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (final Cps.Zone z : znList) {
            StringBuilder sb = new StringBuilder("区 " + (z.index + 1) + "\u3000" + z.name
                    + "\u3000" + z.channels.length + " 条");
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
            rows.add(new String[]{sb.toString()});
            taps.add(() -> editZone(z));
            dels.add(() -> confirmDeleteZone(z));
        }
        pageDels = null;
        pageAddLabel = "＋ 新增区域";
        pageSort = znSort();
        openListPage("区域", "点一个改名字 / 成员 · 底栏新建 · 长按删", rows, taps, dels, false,
                this::newZone, null, null, "重读", this::rereadZoneNow);
    }

    void rereadZoneNow() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                busyShow("正在读取区域表……");
                znList = Cps.zones(p, ofBase);
                say("读出 " + znList.size() + " 个区域");
                saveCacheSoon();
                runOnUiThread(this::cpBoxGone);
            } catch (FlashError e) {
                say("读区域失败：" + e.getMessage());
            }
        });
    }

    /** 呼号 / DMR ID：不再单占一张卡，点主页最后一行进来；页头「读电台」读一次。 */
    void openUserPage() {
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        String call = userCall == null ? "" : userCall.trim();
        final boolean uRead = !call.isEmpty() || userDmrId != 0;
        rows.add(new String[]{"呼号　" + (call.isEmpty() ? "（还没读）" : call)});
        taps.add(uRead ? this::editUserNow : this::userNeedRead);
        rows.add(new String[]{"DMR ID　" + (userDmrId == 0 ? "（还没读）" : String.valueOf(userDmrId))});
        taps.add(uRead ? this::editUserNow : this::userNeedRead);
        openListPage("电台信息", "点页头「读电台」读一次，读过才能改",
                rows, taps, null, false, null, null, null, "读电台", this::userReadNow);
    }

    /** 还没读过就点进来：不弹表单，先让人读一遍，免得空值写回把电台里的呼号抹掉。 */
    void userNeedRead() {
        say("这一页还没读过：先点页头「读电台」。");
        toastLong("先点页头「读电台」读一遍，再改");
    }

    void userReadNow() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                busyShow("正在读取呼号 / DMR ID……");
                final int base = ofBase;
                userCall = OpenFw.readCall(p, base);
                userDmrId = OpenFw.readId(p, base);
                say("呼号「" + (userCall.isEmpty() ? "（空）" : userCall) + "」，DMR ID "
                        + (userDmrId == 0 ? "（空）" : String.valueOf(userDmrId))
                        + "（基址 0x" + Integer.toHexString(base) + " 的 0x00E0 / 0x00E8）");
                saveCacheSoon();
                runOnUiThread(this::cpBoxGone);
            } catch (Throwable t) {
                say("读电台信息没成：" + t.getMessage());
            }
        });
    }

    /** 改呼号：先把现在的读回来，再开那个表单（表单里的「写进电台」只动 0x00E0–0x00EF 这 16 个字节）。 */
    void editUserNow() {
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                final String call = OpenFw.readCall(p, ofBase);
                final long id = OpenFw.readId(p, ofBase);
                userCall = call;
                userDmrId = id;
                runOnUiThread(() -> editUser(call, id, null));
            } catch (Throwable t) {
                say("要先读一遍：" + t.getMessage());
            }
        });
    }

    /** 原厂「台站信息」：没读就读一次（逐页探块），读过就直接进改的那张表单。 */
    void stockGenRow() {
        if (stGen != null) { editStockGen(); return; }
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind == 1 || chKind == 2 || chKind == 3) {
                say("这台是开放固件，没有原厂 settings/ids 块，这块跳过。");
                return;
            }
            try {
                say("逐页探块号（settings 0x04 / ids 0x67）……");
                busyShow("正在读取台站信息（逐页探块，约 200 次单字节读）……");
                stGen = Cps.stockGeneral(p, (d, t) -> {
                    busyStep("正在读取台站信息 第 " + d + "/" + t + " 页");
                    if (d % 20 == 0 || d == t) say("  第 " + d + "/" + t + " 页");
                });
                final String txt = "开机第一行：" + (stGen.hasSettings ? "「" + stGen.boot1 + "」" : "（没找到 settings 页）")
                        + "\n开机第二行：" + (stGen.hasSettings ? "「" + stGen.boot2 + "」" : "—")
                        + "\nDMR ID：" + (stGen.hasIds ? (stGen.dmrId > 0 ? String.valueOf(stGen.dmrId) : "（无有效记录）")
                        + "　呼号：" + stGen.callsign : "（没找到 ids 页）");
                say("读到：" + txt.replace('\n', ' '));
                saveCacheSoon();
                runOnUiThread(() -> { textSheet("台站信息", txt); cpBoxGone(); });
            } catch (FlashError e) {
                say("读台站信息失败：" + e.getMessage());
            }
        });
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
                            runOnUiThread(() -> {
                                userCall = nc;
                                if (nid != 0) userDmrId = nid;
                                if (out != null) out.setText("呼号：" + (nc.isEmpty() ? "（空）" : nc)
                                        + "\nDMR ID：" + (nid == 0 ? "（没动）" : String.valueOf(nid)));
                                cpBoxGone();
                            });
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
                : new String[]{"信道表", "联系人", "接收组", "DTMF 联系人", "区域", "呼号 / DMR ID",
                        "卫星 + APRS"};
        final boolean[] sel = new boolean[names.length];
        for (int i = 0; i < sel.length; i++) sel[i] = true;
        multiPick("一键全读",
                fk == 0 || fk == 2
                        ? "这版固件只有信道表可读，其它几张表它没有。"
                        : "默认全勾。信道 60–80 秒，联系人十几秒；「卫星 + APRS」会顺手把电台里那几颗卫星的"
                        + " APRS 收发频率一起读出来（读的时候报第几颗）。读完自动存一份，退出再进来不用重读。",
                names, sel, "先不读", "开始读", this::readAllRun);
    }

    void readAllRun(final boolean[] sel) {
        bgLine("一键全读", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            final java.util.List<String> ok = new java.util.ArrayList<>();
            final java.util.List<String> bad = new java.util.ArrayList<>();
            final java.util.List<Satellite.InRadio>[] satBox = new java.util.List[1];
            busyShow("一键全读：先读信道表……");
            try {
                doReadChannels(ASIDE_SKIP); // 它自己认族；卫星下面单独读，别读两遍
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
                        ctList = Cps.contacts(p, ofBase, (d, t) -> busyProg("正在读取联系人  " + d + " / " + t + " 字节", d, t));
                        ok.add("联系人 " + ctList.size() + " 个");
                    } catch (Throwable t) { bad.add("联系人（" + t.getMessage() + "）"); }
                }
                if (sel[2]) {
                    try {
                        busyStep("正在读接收组……");
                        rlList = Cps.rxLists(p, ofBase, (d, t) -> busyProg("接收组  " + d + " / " + t + " 条", d, t));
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
                // 2.23.23：卫星表顺手读 —— 每颗带 APRS 收/发（记录里 +60 / +64），读的时候报「第几颗」
                if (sel.length > 6 && sel[6]) {
                    try {
                        busyStep("正在读卫星 + APRS……");
                        satBox[0] = OpenDmr.satelliteList(p, OpenDmr.customBase(ofBase), (d, mx) ->
                                busyProg("卫星 + APRS  " + d + " / " + mx + " 颗", d, mx));
                        int withAprs = 0;
                        for (Satellite.InRadio r : satBox[0]) if (r.aprsRxHz > 0) withAprs++;
                        ok.add("卫星 " + satBox[0].size() + " 颗"
                                + (withAprs > 0 ? "（" + withAprs + " 颗带 APRS 频率）" : "（都没填 APRS）"));
                    } catch (Throwable t) { bad.add("卫星 + APRS（" + t.getMessage() + "）"); }
                }
            }
            releaseRadio();
            nameCodecFollow();      // 2.31.0：信道的名字、联系人的名字都读到了，这时候判编码最准
            saveCacheSoon();
            runOnUiThread(() -> {
                if (satBox[0] != null) satApplyInRadio(satBox[0]);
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
                    m.append("\n要换固件：先点「打包存一份」，刷完另一家再点「导入」。");
                textSheet("一键全读完成", m.toString());
                say("一键全读完成：" + ok + (bad.isEmpty() ? "" : "；没读成：" + bad));
                refreshCpPage();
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
        ChannelPack.Pack p = ChannelPack.from(ofList, ctList, znList, rlList, dtList,
                chKind, ofKind, fwNow, userCall, userDmrId);
        // 2.20.94：App 里改过的 APRS 台站跟着一起打包（没改过就还是原样带回去）
        if (aprsRows != null && !aprsRows.isEmpty()) p.aprsRows = aprsRows;
        return p;
    }

    /** 读一个 Uri 的全部字节（超过 cap 就报错，免得误选了电影）。 */
    byte[] readBytes(Uri u, int cap) throws Exception {
        java.io.InputStream in = getContentResolver().openInputStream(u);
        if (in == null) throw new java.io.IOException("打不开这个文件");
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > cap) throw new java.io.IOException("文件太大（超过 " + (cap / 1024 / 1024) + " MB），不像码表包");
            }
            return bo.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    /** 有些来源（下载管理器、网盘、文件管理器）查不到 DISPLAY_NAME，就从 Uri 末段兜一个名字。 */
    String nameOf(Uri u) {
        String nm = "";
        try {
            android.database.Cursor cq = getContentResolver().query(u, null, null, null, null);
            if (cq != null) {
                try {
                    if (cq.moveToFirst()) {
                        int ci = cq.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (ci >= 0) nm = cq.getString(ci);
                    }
                } finally { cq.close(); }
            }
        } catch (Throwable ignored) { }
        if (nm == null) nm = "";
        if (!nm.isEmpty()) return nm;
        String p = u == null ? "" : u.getLastPathSegment();
        return p == null || p.isEmpty() ? "导入的包" : p;
    }

    /**
     * 2.20.92：按**内容**认包，不再看文件名。真机上从 DocumentsUI 选出来的 Uri 常常查不到
     * DISPLAY_NAME，结果 .zip 被当成旧 .dm32p 文本包去读，只报一句就没了 —— 用户看到的就是
     * 「选完文件什么都没发生」。前两个字节是 PK 就当电脑写频包（6 张 csv）解，否则按旧包读。
     */
    void anyImport(final Uri u) {
        bgLine("读这个包", () -> {
            byte[] b;
            try {
                b = readBytes(u, 8 * 1024 * 1024);
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                say("打不开这个文件：" + why);
                runOnUiThread(() -> lockEnd("这个文件打不开", "什么都没改",
                        "原因：" + why + "\n\n从「文件管理 / 下载」里选那个电脑导出的 zip；" +
                                "如果选的是 APK、压缩过的固件那种几十 MB 的大文件，这里会直接挡下来。\n电台一点都没动。",
                        false, null));
                return;
            }
            final String fn = nameOf(u);
            boolean zip = b.length > 4 && b[0] == 'P' && b[1] == 'K';
            if (!zip) {
                try {
                    // 2.31.0：旧包 / 手改过的包也按内容判编码（有人拿记事本存成 ANSI 就会变 GBK）
                    ChannelPack.Pack p = ChannelPack.parse(CodeplugCsv.decodeText(b));
                    packConvert(p, fn, null);
                } catch (Throwable t) {
                    final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                    say("这个包读不了：" + why);
                    runOnUiThread(() -> lockEnd("这个文件认不出来", "什么都没改",
                            "原因：" + why + "\n\n这里只认两种：\n· 电脑写频工具导出的 zip（里面有 channels.csv 那几份）\n"
                                    + "· 旧版 App 存的 .dm32p 信道包\n\n电台一点都没动。",
                            false, null));
                }
                return;
            }
            // 电脑写频包只对开放固件有意义：号位、块结构都按 OpenDMR / RadioFoundry 走
            if (chKind != 1 && chKind != 3) {
                runOnUiThread(() -> textSheet("这台还不是开放固件",
                        "电脑写频包（6 张 csv）写的是开放固件码表。\n\n"
                                + "① 先在刷写页把电台刷成 OpenDMR 或 RadioFoundry\n"
                                + "② 回这一页点「读电台」读一次\n"
                                + "③ 再点「导入」，选电脑导出的那个 zip"));
                return;
            }
            if (ofList == null || ofList.isEmpty()) {
                runOnUiThread(() -> textSheet("先读一次信道表",
                        "导入不会覆盖现有的信道，它要找空号位往后放。\n\n先点「读电台」，读到了再来导入。"));
                return;
            }
            try {
                java.util.Map<String, String> files = CodeplugCsv.readZip(new java.io.ByteArrayInputStream(b));
                java.util.List<String> pre = new java.util.ArrayList<>();
                ChannelPack.Pack p = CodeplugCsv.parse(files, pre);
                if (p.aprsRows != null) { aprsRows = p.aprsRows; refreshAprs(); }
                pre.add("这个包有 " + p.ch.size() + " 条信道" + (p.ct.isEmpty() ? "" : "、" + p.ct.size() + " 个联系人")
                        + (p.zn.isEmpty() ? "" : "、" + p.zn.size() + " 个区域") + "。");
                say("电脑写频包：" + p.ch.size() + " 条信道，开始按这台固件的写法翻……");
                packConvert(p, "电脑写频包", pre);
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                say("这个包读不了：" + why);
                runOnUiThread(() -> lockEnd("这个包读不了", "什么都没改",
                        "原因：" + why + "\n\n要的是网页写频工具导出的那个 zip（里面 channels.csv / contacts.csv / "
                                + "zones.csv / rx-group-lists.csv / dtmf-contacts.csv / aprs.csv）。\n电台一点都没动。",
                        false, null));
            }
        });
    }

    /** 包已解好：补齐目标族的联系人 / 接收组，翻成目标族的写法，然后弹预览。 */
    void packConvert(final ChannelPack.Pack p, final String fn, final java.util.List<String> pre) {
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
        if (pre != null) notes.addAll(pre);
        impPack = p;
        final java.util.List<ChannelPack.Out> outs = ChannelPack.convert(p, ofKind, ct, rl, notes);
        runOnUiThread(() -> previewPack(fn, p, outs, notes));
    }

    // ---------------------------------------------------------- 2.29.0 导入：联系人 / 接收组 / 区域一起搬

    /** 区域按名字找（找不到 = null）。 */
    Cps.Zone zoneOfName(String nm) {
        if (znList == null || nm == null) return null;
        String k = ChannelPack.key(nm);
        for (Cps.Zone z : znList) if (ChannelPack.key(z.name).equals(k)) return z;
        return null;
    }

    static Integer numOrNull(String s) {
        try { return Integer.valueOf(s.trim()); } catch (Throwable t) { return null; }
    }

    /** 这份包里还有多少联系人 / 接收组 / 区域是这台没有的（预览和确认弹层用）。 */
    int[] impPlan() {
        if (impPack == null) return new int[]{0, 0, 0};
        java.util.Map<String, Integer> haveCt = ChannelPack.indexByName(ctList);
        java.util.Map<String, Integer> haveRl = ChannelPack.indexByName(rlList);
        int ct = 0, rl = 0, zn = 0;
        for (ChannelPack.Ct c : impPack.ct) if (!haveCt.containsKey(ChannelPack.key(c.name))) ct++;
        for (ChannelPack.Rl r : impPack.rl) if (!haveRl.containsKey(ChannelPack.key(r.name))) rl++;
        for (ChannelPack.Zn z : impPack.zn) if (zoneOfName(z.name) == null) zn++;
        return new int[]{ct, rl, zn};
    }

    /**
     * 写信道之前先跑：把包里目标族还没有的联系人、接收组建出来（同名的直接用台上现有的），
     * 再把新信道上记的联系人 / 接收组名字换成目标族的编号。
     *
     * 原来这里只认编号：包里记的是另一族的名字，台上没有就只能留空 —— 用户看到的就是
     * 「信道搬过来了，联系人和分组没了」。
     */
    int[] importTables(Port p) throws FlashError {
        int newCt = 0, newRl = 0;
        if (impPack == null) return new int[]{0, 0};
        if (ctList == null || ctList.isEmpty()) {
            busyStep("读这台的联系人表……");
            try { ctList = Cps.contacts(p, ofBase, (d, t) -> { }); } catch (FlashError e) { say("读联系人失败：" + e.getMessage()); }
        }
        if (ctList == null) ctList = new java.util.ArrayList<>();

        // 名字 → 1 基编号（和信道上 TX Contact 的编号同一个口径）
        java.util.Map<String, Integer> ctKey = new java.util.HashMap<>();
        for (Cps.Contact c : ctList) if (c.name != null && !c.name.trim().isEmpty()) ctKey.put(ChannelPack.key(c.name), c.index + 1);

        if (!impPack.ct.isEmpty()) {
            busyStep("补齐联系人……");
            for (ChannelPack.Ct x : impPack.ct) {
                String k = ChannelPack.key(x.name);
                if (ctKey.containsKey(k)) continue;
                int id = x.type == 2 ? 0xFFFFFF : x.id;
                if (id <= 0) { say("联系人「" + x.name + "」包里没号码，跳过（信道上的联系人留空）"); continue; }
                int slot = Cps.contactFreeSlot(p, ofBase);
                if (slot < 0) { say("联系人表 1024 格满了，「" + x.name + "」没建"); continue; }
                int addr = ofBase + Cps.CONTACTS_OFF + slot * Cps.CONTACT_SIZE;
                if (!saveSector(p, addr)) { say("存不下旧扇区，联系人「" + x.name + "」没建"); continue; }
                int need = Text.encodeName(x.name).length;
                if (need > 16) say("联系人「" + x.name + "」名字 " + need + " 字节，这台只有 16 字节，写进去会整字裁短");
                byte[] rec = Cps.contactRecord(x.name, id, Math.max(0, Math.min(2, x.type)), x.ts2 ? 2 : 0);
                Cps.writeContactRecord(p, addr, rec);
                Cps.Contact c = Cps.decodeContact(slot, addr, rec);
                if (c == null) continue;
                ctList.add(c);
                ctKey.put(k, slot + 1);
                newCt++;
                say("新建联系人：第 " + (slot + 1) + " 号 " + x.name + "　" + id + "（回读通过）");
            }
            java.util.Collections.sort(ctList, (a, b) -> Integer.compare(a.index, b.index));
            showContacts();
        }

        java.util.Map<String, Integer> rlKey = new java.util.HashMap<>();
        if (rlList != null) for (Cps.RxList l : rlList)
            if (l.name != null && !l.name.trim().isEmpty()) rlKey.put(ChannelPack.key(l.name), l.index + 1);
        if (!impPack.rl.isEmpty()) {
            busyStep("补齐接收组……");
            if (rlList == null) {
                try { rlList = Cps.rxLists(p, ofBase, (d, t) -> { }); } catch (FlashError e) { say("读接收组失败：" + e.getMessage()); }
                if (rlList == null) rlList = new java.util.ArrayList<>();
                for (Cps.RxList l : rlList)
                    if (l.name != null && !l.name.trim().isEmpty()) rlKey.put(ChannelPack.key(l.name), l.index + 1);
            }
            for (ChannelPack.Rl x : impPack.rl) {
                String k = ChannelPack.key(x.name);
                if (rlKey.containsKey(k)) continue;
                int slot = Cps.rxListFreeSlot(p, ofBase);
                if (slot < 0) { say("接收组 76 格满了，「" + x.name + "」没建"); continue; }
                Cps.RxList l = new Cps.RxList();
                l.index = slot;
                l.addr = ofBase + Cps.LISTS + slot * Cps.LIST_SIZE;
                java.util.Arrays.fill(l.raw, (byte) 0xFF);
                java.util.ArrayList<Integer> mem = new java.util.ArrayList<>();
                for (String nm : x.cts) {
                    Integer no = nm.startsWith("#") ? numOrNull(nm.substring(1)) : ctKey.get(ChannelPack.key(nm));
                    if (no != null && no > 0 && !mem.contains(no) && mem.size() < Cps.LIST_MEMBERS) mem.add(no);
                }
                int[] ms = new int[mem.size()];
                for (int i = 0; i < ms.length; i++) ms[i] = mem.get(i);
                if (Text.encodeName(x.name).length > 16) say("接收组「" + x.name + "」名字超过 16 字节，写进去会整字裁短");
                String err = Cps.applyRxList(l, x.name, ms);
                if (err != null) { say("接收组「" + x.name + "」建不了：" + err); continue; }
                if (!saveSector(p, l.addr)) { say("存不下旧扇区，接收组「" + x.name + "」没建"); continue; }
                Cps.writeRxList(p, ofBase, l);
                rlList.add(l);
                rlKey.put(k, slot + 1);
                newRl++;
                say("新建接收组：第 " + (slot + 1) + " 组 " + x.name + "　" + ms.length + " 个成员（回读通过）");
            }
            java.util.Collections.sort(rlList, (a, b) -> Integer.compare(a.index, b.index));
            showRxLists();
        }

        // 信道上的联系人 / 接收组：按名字换成本台编号（同名就用现有的，包里新建的就用新号）
        if (ofList != null) {
            for (OpenFw.Ch c : ofList) {
                boolean touch = false;
                if (c.wantContact != null && !c.wantContact.isEmpty()) {
                    Integer no = c.wantContact.startsWith("#")
                            ? numOrNull(c.wantContact.substring(1)) : ctKey.get(ChannelPack.key(c.wantContact));
                    int v = no == null || no <= 0 ? 0 : no;
                    if (v != c.contact) { c.contact = v; touch = true; }
                    if (v == 0) say("第 " + c.number + " 条的联系人「" + c.wantContact + "」没对上，留空");
                    c.wantContact = "";
                }
                if (c.wantRxList != null && !c.wantRxList.isEmpty()) {
                    Integer no = c.wantRxList.startsWith("#")
                            ? numOrNull(c.wantRxList.substring(1)) : rlKey.get(ChannelPack.key(c.wantRxList));
                    int v = no == null || no <= 0 ? 0 : no;
                    if (v != c.rxList) { c.rxList = v; touch = true; }
                    if (v == 0) say("第 " + c.number + " 条的接收组「" + c.wantRxList + "」没对上，留空");
                    c.wantRxList = "";
                }
                if (touch) c.dirty = true;
            }
        }
        return new int[]{newCt, newRl};
    }

    /** 信道写完再跑：把包里的区域建进这台固件（成员按信道名字换成新号位）。 */
    int importZones(Port p) throws FlashError {
        if (impPack == null || impPack.zn == null || impPack.zn.isEmpty()) return 0;
        if (znList == null || znList.isEmpty()) {
            try { znList = Cps.zones(p, ofBase); } catch (FlashError e) {
                say("读区域表失败，区域先不建：" + e.getMessage());
                return 0;
            }
            if (znList == null) znList = new java.util.ArrayList<>();
        }
        java.util.Map<String, Integer> chNo = new java.util.HashMap<>();
        if (ofList != null) for (OpenFw.Ch c : ofList) {
            String k = ChannelPack.key(c.name);
            if (!k.isEmpty() && !chNo.containsKey(k)) chNo.put(k, c.number);
        }
        int made = 0;
        for (ChannelPack.Zn x : impPack.zn) {
            if (zoneOfName(x.name) != null) continue;
            int slot = Cps.zoneFreeSlot(p, ofBase);
            if (slot < 0) { say("区域 68 格满了，「" + x.name + "」没建"); break; }
            Cps.Zone z = new Cps.Zone();
            z.index = slot;
            z.addr = ofBase + Cps.ZONE_DATA + slot * Cps.ZONE_RECORD;
            z.raw = new byte[Cps.ZONE_RECORD];
            java.util.Arrays.fill(z.raw, (byte) 0xFF);
            z.isNew = true;
            java.util.ArrayList<Integer> mem = new java.util.ArrayList<>();
            for (String nm : x.chans) {
                Integer no = nm.startsWith("#") ? numOrNull(nm.substring(1)) : chNo.get(ChannelPack.key(nm));
                if (no != null && no > 0 && !mem.contains(no) && mem.size() < 80) mem.add(no);
            }
            int[] ms = new int[mem.size()];
            for (int i = 0; i < ms.length; i++) ms[i] = mem.get(i);
            String err = Cps.applyZone(z, x.name, ms);
            if (err != null) { say("区域「" + x.name + "」建不了：" + err); continue; }
            if (!saveSector(p, z.addr)) { say("存不下旧扇区，区域「" + x.name + "」没建"); continue; }
            Cps.addZone(p, ofBase, z);
            z.isNew = false;
            znList.add(z);
            made++;
            say("新建区域：第 " + (slot + 1) + " 区 " + x.name + "　" + ms.length + " 条信道（回读通过）");
        }
        java.util.Collections.sort(znList, (a, b) -> Integer.compare(a.index, b.index));
        showZones();
        return made;
    }

    // ---------------------------------------------------------------- 电脑写频包（zip / 6 张 csv）

    static final int REQ_CPZIP = 1008;

    void cpImportPick() {
        if (chKind != 1 && chKind != 3) {
            say("导入写的是开放固件码表（OpenDMR / RadioFoundry）。先把电台刷成这两家、读一次信道，再来导入。");
            runOnUiThread(() -> textSheet("这台还不是开放固件",
                    "电脑写频包（6 张 csv）写的是开放固件码表。\n\n"
                            + "① 先在刷写页把电台刷成 OpenDMR 或 RadioFoundry\n"
                            + "② 回这一页「⇩ 一键全读」读一次\n"
                            + "③ 再点「导入」，选电脑导出的那个 zip"));
            return;
        }
        if (ofList == null || ofList.isEmpty()) {
            say("先点「读电台」读一次，导入要知道哪些号位是空的。");
            runOnUiThread(() -> textSheet("先读一次信道表",
                    "导入不会覆盖现有的信道，它要找空号位往后放。\n\n先点「读电台」，读到了再来导入。"));
            return;
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        try {
            startActivityForResult(Intent.createChooser(i, "选码表包 .zip"), REQ_CPZIP);
        } catch (Throwable t) {
            say("这台没有能挑文件的地方（" + em(t) + "）");
        }
    }

    /**
     * 2.20.91：一个「导入」认两种包。
     * · .zip → 电脑写频工具那套 6 张 csv（channels / contacts / zones / …）；
     * · 其它 → 旧的 .dm32p 信道包，还照旧能吃，老用户的包不白存。
     */
    void cpExport() {
        // 2.23.15：不再按族名拦（原厂 / 中文优化版读到信道一样能打包）；没数据时也必须有可见反馈，
        // 原来只在日志里说一句，点了按钮像没反应。
        if (ofList == null || ofList.isEmpty()) {
            say("这一页还没读到信道，先「一键全读」或者进信道表读一次。");
            runOnUiThread(() -> textSheet("还导不了：手上 0 条信道",
                    "打包是把 App 里已经读到的六张表写成 zip，现在一条信道都没有。\n\n"
                            + "· 回上一层点「读电台」（或进「信道表」读一次）；\n"
                            + "· 读完这里会变成「打包存一份 · 78 条信道」，点一下就把 6 张 csv 打进一个 zip。\n\n"
                            + "存的位置：「下载/DM32/备份/」，文件名 DM32码表_日期_时间.zip。"));
            return;
        }
        bgLine("打电脑写频包", () -> {
            try {
                ChannelPack.Pack p = buildPack();
                java.util.Map<String, String> f = CodeplugCsv.write(p);
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(bo);
                try {
                    for (java.util.Map.Entry<String, String> e : f.entrySet()) {
                        // 2.31.0：带 UTF-8 BOM 再进 zip。不带 BOM 的 UTF-8 csv 在中文 Excel 里一打开就是
                        // 乱码，用户改完存一遍就变成 GBK，再导回来联系人就成「锟斤拷」了。
                        putZip(zo, e.getKey(), ("\uFEFF" + e.getValue()).getBytes("UTF-8"));
                    }
                } finally {
                    zo.close();
                }
                String nm = "DM32码表_" + stamp() + ".zip";
                final String where = save(nm, bo.toByteArray());
                say("存到：" + where);
                final int nch = p.ch.size(), nct = p.ct.size(), nzn = p.zn.size();
                // 2.23.15：打包只是写手机里的文件、根本没碰串口，别用「读码表」那张锁卡（它把 ok 传 false，
                // 顶上会冒出大红「✕ 没读成」，明明成了也像失败）。就一张普通结果卡。
                runOnUiThread(() -> textSheet("打包完成 · " + nch + " 条信道",
                        nch + " 条信道 · " + nct + " 联系人 · " + nzn + " 个区域\n"
                                + "文件：" + nm + "\n存到：" + where + "\n\n"
                                + "这个 zip 和电脑网页写频工具是同一个格式（6 张 csv：channels / contacts / zones / "
                                + "rx-group-lists / dtmf-contacts / aprs），电脑那边直接导入；"
                                + "手机上点这一页的「导入」选它，原样能回来。\n"
                                + "这台不认的列（APRS / Tone Burst / DMO / Talker Alias / SFR …）是原样带过去的。"));
                say("打包好了：" + where);
            } catch (Throwable t) {
                final String msg = em(t);
                say("导出失败：" + msg);
                runOnUiThread(() -> textSheet("导出没成", "原因：" + msg + "\n\n"
                        + "· 「文件太大 / 写不进去」是手机存储的「下载」目录不可写，换个存储位置再来；\n"
                        + "· 别的错把这段发我，我照原文对着看。\n\n"
                        + "App 里读到的码表还在，不用重新读电台，修好直接再点一次。"));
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
        // 2.29.0：联系人和分组（接收组 / 区域）不再只转换信道，写回时按名字一起建进目标族
        if (!p.ct.isEmpty() || !p.rl.isEmpty() || !p.zn.isEmpty()) {
            int[] pl = impPlan();
            m.append("\n写回时会一起搬：联系人 ").append(p.ct.size())
                    .append(" 个（新建 ").append(pl[0]).append("）、接收组 ").append(p.rl.size())
                    .append(" 个（新建 ").append(pl[1]).append("）、区域 ").append(p.zn.size())
                    .append(" 个（新建 ").append(pl[2]).append("）；同名的直接用台上现有的。\n");
        }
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
            c.wantContact = o.contactName;
            c.wantRxList = o.rxListName;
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
                        + "\n核对一遍没问题，点「② 写入电台」统一写进去 —— 它会给新号位置位图，写完逐条回读。"
                        + (impPack != null && (!impPack.ct.isEmpty() || !impPack.rl.isEmpty() || !impPack.zn.isEmpty())
                        ? "\n包里带的联系人 / 接收组 / 区域也在那一步一起建进这台固件。" : "")));
    }

    /** 2.23.24：读信道 / 联系人时顺手把卫星表一并读进来（每条里就带 APRS 收/发），全程报百分比。
     *  用户要的是「点一次读电台，APRS 也一起回来」，不用再单独进卫星页读一遍。 */
    void readSatAprsAside(Port p) {
        if (p == null || satAside == ASIDE_SKIP) return;
        final boolean talk = satAside == ASIDE_TALK;
        try {
            java.util.List<Satellite.InRadio> list = OpenDmr.satelliteList(p, OpenDmr.customBase(ofBase),
                    (d, mx) -> busyProg("顺带读卫星 + APRS  " + d + " / " + mx + " 颗", d, mx));
            if (list == null) return;
            int withAprs = 0;
            for (Satellite.InRadio r : list) if (r.aprsRxHz > 0 || r.aprsTxHz > 0) withAprs++;
            final java.util.List<Satellite.InRadio> got = list;
            runOnUiThread(() -> satApplyInRadio(got));
            final String line = "顺带读了卫星表：" + list.size() + " 颗"
                    + (withAprs > 0 ? "，其中 " + withAprs + " 颗带 APRS 收发频率" : "（都没填 APRS 频率）");
            say(line);
            if (talk) runOnUiThread(() -> toastLong(line));
        } catch (Throwable t) {
            String m = t.getMessage() == null ? String.valueOf(t) : t.getMessage();
            // 全都试一下：读不到只记一条日志，不弹 toast（读信道本身是成功的）
            say("顺带读卫星没成（不影响信道）：" + m);
        }
    }

    void doReadChannels() { doReadChannels(ASIDE_TALK); }

    void doReadChannels(int aside) {
        int keep = satAside;
        satAside = aside;
        try { doReadChannelsOnce(); } finally { satAside = keep; }
    }

    void doReadChannelsOnce() {
        Port p = port != null ? port : cable();
        if (p == null) { say("先插线、允许 USB，再读。"); return; }
        if (radioMode != null && !radioMode.startsWith("运行固件")) {
            say("提示：现在电台被认成「" + radioMode + "」，读信道一般要在正常开机态。");
        }
        try {
            WaveX.Info wx = WaveX.probeQuick(p);
            if (wx != null) {
                chKind = 2; nameCodecFollow();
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
                        busyProg("正在读取 WaveX 信道区 扇区 " + d + " / " + tot, d, tot);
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
                readSatAprsAside(p);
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
                ofListKind = ofKind; ofListBase = ofBase;
                cacheAt = 0;
                nameCodecFollow();      // 2.31.0：读完先用「电台里现有名字」校准名字编码，再算要不要改
                readSatAprsAside(p);
                if (!chDelList.isEmpty()) {
                    final int was = chDelList.size();
                    chDelList.clear();
                    runOnUiThread(() -> toastLong("重读信道表：之前标记待删的 " + was + " 条作废（电台没动过，原样回来了）"));
                }
                say("读出 " + list.size() + " 条信道" + nameRecodeTip(list));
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
            chKind = 0; nameCodecFollow();
            say("开始读信道区，共 " + ((Codeplug.PAGES_END - Codeplug.PAGES_START) / 1024) + " KB");
            final int[] tick = {0};
            byte[] flash = Codeplug.readAll(p, (done, total) -> {
                busyProg("正在读取码表区  " + (done / 1024) + " / " + (total / 1024) + " KB", done, total);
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
            readSatAprsAside(p);
        } catch (FlashError e) {
            say(e.getMessage());
        } catch (Throwable t) {
            say("读信道出错：" + t);
        }
    }

    // ------------------------------------------------ 信道写回（按当前固件族）

    /** 点了「② 写入电台」先问一句：写哪块、写之前会存什么、写完谁来重启。 */
    /** 2.20.72：这份表读进来时的族/基址和现在电台的对不上吗？（跨固件刷过就会有） */
    boolean chTableCross() {
        return ofListKind >= 0 && (ofListKind != chKind || ofListBase != ofBase);
    }

    void confirmWriteChannels() {
        if (famKind() < 0) {
            say("还没认出这台是什么固件：先读一次，认出来才知道按哪一族、往哪个地址写。");
            readAllPick();
            return;
        }
        if (chKind == 2 && wxImg == null) { say("先读一次信道：WaveX 要整片映像才能写。"); return; }
        if ((chKind == 1 || chKind == 3) && (ofList == null || (ofList.isEmpty() && chDelList.isEmpty()))) {
            say("先在 ① 读一次信道表：没有底稿不写。");
            return;
        }
        if (chKind == 0 && cpTable == null) { say("先在 ① 读一次信道表：没有底稿不写。"); return; }
        // 2.20.72：弹层里的文案要按「现在真正识别到的族」写，别拿上一台固件留下来的 chKind 说话。
        int fkNow = famKind();
        if (fkNow >= 0 && fkNow != chKind) { chKind = fkNow; nameCodecFollow(); }
        // 2.20.72：HK6B 刷回 OpenDMR 这类「换了族」的情况，整表一条都没改过，
        // 但名字的编码（UTF-8 ↔ GB）和记录落点都变了。只写 dirty 会「一条都不写」，电台屏幕照样乱码。
        boolean cross = (chKind == 1 || chKind == 3) && chTableCross();
        String what = chKind == 2 ? "WaveX 自己的信道区（48 扇区，只写变了的扇区）"
                : chKind == 0 ? "原厂码表那一页（4 KB 整页）"
                : (chKind == 3 ? "RadioFoundry 码表" : "OpenGD77 码表") + "（" + ofList.size() + " 条，逐条比对）";
        // 写之前先把「这次到底会动什么」摊开：改了几条、几条原样、有没有空的
        String diff = "";
        int preTouched = -1;   // 2.20.73：弹层里算出来的「这次会改几条」，决定主按钮叫什么
        if (chKind == 1 || chKind == 3) {
            // 名字原来是 GB 编码的那些，读的时候已改成 UTF-8，这里一并算作要写。
            int fixed = 0;
            for (OpenFw.Ch c : ofList) if (!c.dirty && c.recode) { c.dirty = true; fixed++; }
            int touched = 0;
            for (OpenFw.Ch c : ofList) if (c.dirty) touched++;
            preTouched = touched;
            if (cross) {
                diff = "\n· 这份表是按「" + ofFamName(ofListKind) + "」读进来的（基址 0x"
                        + Integer.toHexString(ofListBase) + "），现在电台是「" + ofFamName(ofKind)
                        + "」（基址 0x" + Integer.toHexString(ofBase) + "）";
                diff += "\n· 换过族以后名字编码不一样，这次把 " + ofList.size()
                        + " 条整表按现在的编码重写一遍（不这么写，电台屏幕上还是乱码）";
            } else {
                diff = "\n· 这次会改 " + touched + " 条，另外 " + (ofList.size() - touched) + " 条原样不动";
                if (fixed > 0) diff += "（其中 " + fixed + " 条只是名字存的编码和这台固件要的不一样，已经改过来了，电台屏幕才画得出中文）";
                if (touched == 0) diff += "（现在一条都没改过：下面那颗「整表重写」会把 "
                        + ofList.size() + " 条整表按这台固件的编码重写一遍）";
            }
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
        // 2.20.73：一条都没改动时，主按钮「写」按下去只会得到「没改成，一条都没写」这种死路，
        // 干脆把主按钮直接换成「整表重写」——想让它整表写一遍就点它，不留点不动的按钮。
        boolean onlyFull = (chKind == 1 || chKind == 3) && !cross && preTouched == 0;
        boolean fullBtn = cross || onlyFull;
        // 2.20.77：按钮行照 2.20.76 的样子（卡片底部一排蓝色文字、右对齐、不分行），
        // 只是多一颗「强制全写」= 不看差异，每条都擦一次写一次再回读。平时用不着，别当默认。
        final boolean canForce = chKind == 1 || chKind == 3;
        String msg = "会写：" + what + "。" + diff + "\n\n"
                + "· 写之前先把电台现在的信道读出来存一份到「" + bkWhere() + "」，写坏了拿它回；\n"
                + "· " + (fullBtn ? "整表逐条重写" : "只有真变了的扇区才写") + "，每条写完回读逐字节比对；\n"
                + "· " + tail;
        // 2.29.0：这份表是导入来的，包里带联系人和分组，一并建，不再只搬信道
        if (canForce && impPack != null && (!impPack.ct.isEmpty() || !impPack.rl.isEmpty() || !impPack.zn.isEmpty())) {
            int[] pl = impPlan();
            msg += "\n· 顺带把包里的联系人 / 接收组 / 区域建进这台固件：联系人 " + impPack.ct.size()
                    + " 个（新建 " + pl[0] + "）、接收组 " + impPack.rl.size() + " 个（新建 " + pl[1]
                    + "）、区域 " + impPack.zn.size() + " 个（新建 " + pl[2] + "）；同名的不重复建，信道上的联系人 / 接收组按名字对上新编号";
        }
        int pend = pendingNameFixes();
        if (pend > 0) {
            msg += "\n· 另有 " + pend + " 条联系人 / 接收组 / 区域 / DTMF 的名字存的还是旧编码，这次一起按 "
                    + Text.nameKindText() + " 重编译写回（不写的话电台屏幕上还是乱码）";
        }
        if (canForce) {
            msg += "\n· 强制全写：不看差异，" + ofList.size()
                    + " 条每条都擦一次、写一次再回读（约 4 分钟，只在怀疑电台里那几条坏了时用）";
        }
        android.app.AlertDialog.Builder b = themed().setTitle("把信道写进电台？").setMessage(msg);
        if (canForce && fullBtn) {
            b.setNeutralButton("先不写", null);
            b.setNegativeButton("强制全写", (d, w) -> {
                writeFullWanted = true;
                writeForceAll = true;
                doWriteChannels();
            });
            b.setPositiveButton("整表重写", (d, w) -> {
                writeFullWanted = true;
                writeForceAll = false;
                doWriteChannels();
            });
        } else if (canForce) {
            b.setNeutralButton("先不写", null);
            b.setNegativeButton("整表重写", (d, w) -> {
                writeFullWanted = true;
                writeForceAll = false;
                doWriteChannels();
            });
            b.setPositiveButton("写", (d, w) -> {
                writeFullWanted = false;
                writeForceAll = false;
                doWriteChannels();
            });
        } else {
            b.setNegativeButton("先不写", null);
            b.setPositiveButton(fullBtn ? "整表重写" : "写", (d, w) -> {
                writeFullWanted = fullBtn;
                writeForceAll = false;
                doWriteChannels();
            });
        }
        b.show();
    }

    void doWriteChannels() {
        if (lockBusy) { say("有一条任务在跑，等它完再写。"); return; }
        // 用识别结果校准 chKind：本地记的可能是上一台固件的族，按旧族写就是按错地址写。
        int fk = famKind();
        if (fk >= 0) { chKind = fk; nameCodecFollow(); }
        if (chKind == 2) { writeWaveXChannels(); return; }
        if (chKind == 0) { writeStockChannels(); return; }
        writeOpenFwChannels();
    }

    /** OpenDMR / RadioFoundry：逐条只写变了的扇区，写完回读比对。 */
    String ofFamName(int kind) {
        return kind == OpenFw.KIND_RF ? "RadioFoundry/HK6B" : kind == OpenFw.KIND_OPENDMR ? "OpenDMR 系" : "这一族";
    }

    /**
     * 2.32.0：名字编码只看「这一台是哪一家固件」，按那一家仓库里的实现定死一种，
     * 整台电台的信道、联系人、接收组、区域、DTMF 名字统一按它读、按它写 —— 不再拿电台里现有的名字投票。
     * 理由：一张已经被写坏的码表，乱码字节会把票投到错的那一边，越判越离谱。
     */
    void nameCodecFollow() {
        int before = Text.nameKind();
        if (nameKindPick == 0) Text.setNameKind(Text.NAME_GB);
        else if (nameKindPick == 1) Text.setNameKind(Text.NAME_UTF8);
        else Text.setNameKind(nameCodecOfFirmware());
        resyncNameFlags();
        String tag = "名字编码：" + Text.nameKindText() + " · " + nameCodecNote();
        if (famKind() >= 0 && (before != Text.nameKind() || !tag.equals(lastCodecTag))) {
            lastCodecTag = tag;
            say(tag);
        }
    }

    String lastCodecTag = "";

    /** 这一家固件的名字字段是什么编码：按各家仓库 / 源码定（依据见 nameCodecNote）。 */
    int nameCodecOfFirmware() {
        // chKind：0 原厂 / 1 OpenDMR / 2 WaveX / 3 RadioFoundry 树（HK6B、NXDN-P25、DM32Mayhem、中文优化版都在这一棵）
        return chKind == 3 ? Text.NAME_UTF8 : Text.NAME_GB;
    }

    /** 这套编码是从哪来的：日志和弹窗都用这一句，别让人猜。 */
    String nameCodecNote() {
        switch (chKind) {
            case 3:
                return "RadioFoundry 树的 core/ui/gfx.c 把名字按 UTF-8 解成码点再查字（cjk_font_glyph(cp)），所以 UTF-8";
            case 2:
                return "WaveX 的 src/zh.h：中文就是 GB2312，两个字节一个字，和原厂 CPS 写的一样";
            case 1:
                return "OpenDMR 的 src/app/contacts.c：名字是 16 字节 GB2312（font_cjk 里 GB2312 → Unicode）";
            default:
                return "原厂 CPS 的名字按 GB2312 存";
        }
    }

    /** 一行短标签，给联系人页那一行用。 */
    String nameCodecShort() {
        switch (chKind) {
            case 3: return "RF 树 UTF-8";
            case 2: return "WaveX GB";
            case 1: return "OpenDMR GB";
            default: return "原厂 GB";
        }
    }

    /** 只当提示，不当判定：这台码表里现有的中文名更像哪一种编码。 */
    String nameCodecHint() {
        if (nameKindPick != 2) return "";
        int sn = sniffRadioNameKind();
        if (sn == 0) return "";
        boolean u8 = sn > 0;
        if (u8 == (Text.nameKind() == Text.NAME_UTF8)) return "";
        return "！码表里现有名字更像 " + (u8 ? "UTF-8" : "GB") + "，屏幕乱码就手切";
    }

    /**
     * 2.31.0：拿电台里现有的名字字节投票判编码。
     * 返回 +1 = 像 UTF-8，-1 = 像 GB，0 = 判不出来（没有中文名 / 还没读）。
     */
    int sniffRadioNameKind() {
        int u8 = 0, gb = 0;
        if (ofList != null) for (OpenFw.Ch c : ofList) {
            if (c == null || c.raw == null || c.raw.length < 16) continue;
            int v = Text.sniffName(c.raw, 0, 16);
            if (v > 0) u8++; else if (v < 0) gb++;
        }
        if (ctList != null) for (Cps.Contact c : ctList) {
            if (c == null || c.raw == null || c.raw.length < 16) continue;
            int v = Text.sniffName(c.raw, 0, 16);
            if (v > 0) u8++; else if (v < 0) gb++;
        }
        if (rlList != null) for (Cps.RxList l : rlList) {
            if (l == null || l.raw == null || l.raw.length < 16) continue;
            int v = Text.sniffName(l.raw, 0, 16);
            if (v > 0) u8++; else if (v < 0) gb++;
        }
        if (znList != null) for (Cps.Zone z : znList) {
            if (z == null || z.raw == null || z.raw.length < 16) continue;
            int v = Text.sniffName(z.raw, 0, 16);
            if (v > 0) u8++; else if (v < 0) gb++;
        }
        if (dtList != null) for (Cps.Dtmf d : dtList) {
            if (d == null || d.raw == null || d.raw.length < 16) continue;
            int v = Text.sniffName(d.raw, 0, 16);
            if (v > 0) u8++; else if (v < 0) gb++;
        }
        if (u8 == 0 && gb == 0) return 0;
        return u8 >= gb ? 1 : -1;
    }

    /** 判完编码以后，把「这条名字要不要写」的标记跟着重算一遍（只读，不动记录字节）。 */
    void resyncNameFlags() {
        if (ofList != null) for (OpenFw.Ch c : ofList) {
            if (c == null || c.raw == null || c.raw.length < 16) continue;
            boolean m = !Text.nameMatches(c.raw, 0, 16, c.name);
            if (m) c.recode = true; else c.recode = false;
        }
        if (ctList != null) for (Cps.Contact c : ctList) {
            if (c == null || c.raw == null || c.raw.length < 16) continue;
            boolean m = !Text.nameMatches(c.raw, 0, 16, c.name);
            if (m) c.recode = true; else c.recode = false;
        }
        if (rlList != null) for (Cps.RxList l : rlList) {
            if (l == null || l.raw == null || l.raw.length < 16) continue;
            boolean m = !Text.nameMatches(l.raw, 0, 16, l.name);
            if (m) l.recode = true; else l.recode = false;
        }
        if (znList != null) for (Cps.Zone z : znList) {
            if (z == null || z.raw == null || z.raw.length < 16) continue;
            boolean m = !Text.nameMatches(z.raw, 0, 16, z.name);
            if (m) z.recode = true; else z.recode = false;
        }
        if (dtList != null) for (Cps.Dtmf d : dtList) {
            if (d == null || d.raw == null || d.raw.length < 16) continue;
            boolean m = !Text.nameMatches(d.raw, 0, 16, d.name);
            if (m) d.recode = true; else d.recode = false;
        }
    }

    /** 读出来以后，把「名字原来是别的编码」的条数说一句人话。 */
    String nameRecodeTip(java.util.List<OpenFw.Ch> list) {
        int n = 0;
        for (OpenFw.Ch c : list) if (c.recode) n++;
        if (n == 0) return "";
        return "（其中 " + n + " 条名字原来按 GB 存，这台固件按 " + Text.nameKindText()
                + " 画字，已自动转好；点 ② 写入电台后电台屏幕才显示中文）";
    }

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
                // 2.32.2：写信道之前，先把联系人 / 接收组 / 区域 / DTMF 里名字编码和这台固件不一致的，
                // 按「名字字符串 + 这台固件的编码」重编译写回去。以前只写信道，台上那几条 UTF-8 名字
                // 永远没人动，用户就会觉得「读了也写了，屏幕还是乱码」。
                int nf = fixNamesOnRadio(p);
                if (nf > 0) say("顺手把 " + nf + " 条名字按 " + Text.nameKindText() + " 重编译写回了电台");
                final int n = ofList.size();
                // 2.20.72：整表重写 = 不看 dirty，把每一条都按当前族重新编码、写到当前基址。
                // 换过族（HK6B → OpenDMR）时整表都没改过，只写 dirty 会出现「真写进去 0 条」。
                final boolean force = writeForceAll;
                writeForceAll = false;
                final boolean full = writeFullWanted || force || chTableCross();
                writeFullWanted = false;
                // 名字存的编码和这台固件要的不一样：读的时候就改过来了，这里一并算作要写。
                int fixed = 0;
                for (int i = 0; i < n; i++) {
                    OpenFw.Ch c = ofList.get(i);
                    if (!c.dirty && c.recode) { c.dirty = true; fixed++; }
                }
                final int fixedN = fixed;
                int touched = 0;
                for (int i = 0; i < n; i++) if (ofList.get(i).dirty) touched++;
                final java.util.List<OpenFw.Ch> del = new java.util.ArrayList<>(chDelList);
                if (!full && touched == 0 && del.isEmpty()) {
                    lockClose();
                    runOnUiThread(() -> textSheet("没改成，一条都没写",
                            "这 " + n + " 条和电台里读出来的一模一样，也没有标记要删的，"
                                    + "所以一个字节都没碰。\n\n要改就先点列表里那一行改，改完再来点 ②。"));
                    return;
                }
                if (force) {
                    say("强制全写：" + n + " 条按「" + ofFamName(ofKind) + "」的编码，每条都擦一次、写一次再回读（不看差异）。");
                } else if (full) {
                    say("整表重写：" + n + " 条按「" + ofFamName(ofKind) + "」的编码重写一遍"
                            + (fixedN > 0 ? "（其中 " + fixedN + " 条名字编码不对，这次一并改过来）" : "")
                            + "，基址 0x" + Integer.toHexString(ofBase) + "。");
                } else {
                    say("这次改过 " + touched + " 条" + (del.isEmpty() ? "" : "、要删 " + del.size() + " 条")
                            + (fixedN > 0 ? "（其中 " + fixedN + " 条只是名字编码不对，改过来电台才画得出中文）" : "")
                            + "，只写动到的那几个扇区。");
                }
                // 2.29.0：这份表是导入来的 —— 包里带的联系人 / 接收组先建出来，
                // 新信道上的「联系人 / 接收组」按名字换成刚建好的编号，然后再编码。
                final int[] madeT = {0, 0};
                if (impPack != null && (!impPack.ct.isEmpty() || !impPack.rl.isEmpty())) {
                    busyStep("把包里的联系人 / 接收组建进这台固件……");
                    int[] m = importTables(p);
                    madeT[0] = m[0];
                    madeT[1] = m[1];
                } else if (impPack != null && ofList != null) {
                    // 包里没带表，但信道上有名字（旧包）：能对上的按名字指过去
                    importTables(p);
                }
                // 先把动过的每一条都编码一遍：有一条填错就一条都不写，别写一半停在半截状态。
                for (int i = 0; i < n; i++) {
                    OpenFw.Ch c = ofList.get(i);
                    if (!full && !c.dirty) continue;
                    if (full) {
                        // 换过族：模式表可能不一样，记录落点也要重算
                        c.kind = ofKind;
                        c.addr = ofBase + OpenFw.channelAddr(c.number);
                    }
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
                int wrote = 0, skipped = 0, synced = 0;   // synced = 整表重写时「本来就一致、一个字节没动」的条数
                // 2.32.4：只改内容的那些条先攒起来，写完一轮再按扇区一次办（一个扇区只读一次、只擦写一次）
                final java.util.List<OpenFw.Ch> batchCh = new java.util.ArrayList<>();
                for (int i = 0; i < n; i++) {
                    if (lockCancel) { say("停了：已经写了 " + wrote + " 条"); break; }
                    OpenFw.Ch c = ofList.get(i);
                    if (!full && !c.dirty) { skipped++; lockAt(i + 1, n); continue; }
                    if (full) {
                        // 整表重写：记录 + 位图一起按新族落；字节本来就一样的那条只补位图，不算改写
                        // 2.20.77：强制全写时 force 传下去，一样也擦写一遍
                        int[] r = OpenFw.add(p, c, force);
                        if (r[0] > 0) wrote++; else synced++;
                        c.added = false;
                    } else if (c.added) {
                        OpenFw.add(p, c);       // 新加的：写记录 + 置位图
                        c.added = false;
                        wrote++;
                    } else {
                        batchCh.add(c);         // 攒着，出了循环按扇区批量写
                    }
                    c.dirty = false;
                    lockAt(i + 1, n);
                }
                if (!batchCh.isEmpty() && !lockCancel) {
                    final int bn = batchCh.size();
                    say("  按扇区批量写 " + bn + " 条（一次 4 KB 读 + 一次擦写，替掉逐条搬）");
                    int ch2 = OpenFw.putRecords(p, batchCh, force, (d, t) -> lockAt(d, t));
                    wrote += ch2;
                    skipped += bn - ch2;
                    say("  批量写完：" + ch2 + " 条真改了，" + (bn - ch2) + " 条本来就一样");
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
                if (full && wrote > 0) {
                    // 整表重写成功后：这份表现在就是按当前族读来的了，免得下次又被判成「跨族」
                    ofListKind = ofKind; ofListBase = ofBase;
                }
                // 2.29.0：区域记录里存的是信道号，信道写完才建，免得指到空号位
                int madeZInit = 0;
                if (impPack != null && impPack.zn != null && !impPack.zn.isEmpty()) {
                    busyStep("把包里的区域建进这台固件……");
                    try { madeZInit = importZones(p); } catch (FlashError e) { say("区域没建完：" + e.getMessage()); }
                }
                final int madeZ = madeZInit;
                releaseRadio();
                final int w = wrote, s = skipped, dl = delOk, dn = del.size(), sy = synced;
                final String sp = snap;
                lockClose();
                runOnUiThread(() -> { renderChannels();
                    saveCacheSoon();
                    textSheet(force ? "强制全写完成" : full ? "整表重写完成" : "信道已写回电台",
                        (force ? "按「" + ofFamName(ofKind) + "」把 " + (w + sy) + " 条每条都擦写了一遍：改写 " + w + " 条"
                                + (sy > 0 ? "，另外 " + sy + " 条字节本来就一样、也照写了一遍" : "") + "。\n"
                              : full ? "整表按「" + ofFamName(ofKind) + "」过了一遍 " + (w + sy) + " 条：改写了 " + w + " 条"
                                + (sy > 0 ? "，另外 " + sy + " 条本来就和电台里一模一样（一个字节没动，只核对）" : "") + "。\n"
                              : "真写进去 " + w + " 条；另外 " + s + " 条没动过（读出来什么样就什么样，一个字节没碰）。\n")
                                + (dn > 0 ? "删掉 " + dl + " / " + dn + " 条（位图清位 + 整条 0xFF，都回读核对）"
                                + (dl < dn ? "；没删掉的那几条还留在待删里，可以再点一次 ②" : "") + "。\n" : "")
                                + (madeT[0] + madeT[1] + madeZ > 0
                                ? "顺带建进这台固件：" + (madeT[0] > 0 ? "联系人 " + madeT[0] + " 个　" : "")
                                + (madeT[1] > 0 ? "接收组 " + madeT[1] + " 个　" : "")
                                + (madeZ > 0 ? "区域 " + madeZ + " 个" : "") + "\n" : "")
                                + "每条都回读比对过，一致才算过。\n"
                                + "写前快照：" + sp + "\n"
                                + "收尾：" + rebootLine(true).replace("● ", "") + "\n\n"
                                + "现在回 ① 再读一遍，就能看到电台里实际生效的表。");
                    if (madeT[0] > 0 || madeT[1] > 0 || madeZ > 0) {
                        showContacts();
                        showRxLists();
                        showZones();
                    }
                    impPack = null; });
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

    /** 点标签先把已经读到的内容铺一遍（缓存里有就直接出表；没有就留一句「还没读」）。 */
    void fillPartCache(int idx) {
        try {
            if (idx == 0) {
                if (ofList != null || wxList != null || cpTable != null) renderChannels();
                else if (chBox != null) {
                    chBox.removeAllViews();
                    chBox.addView(text("这一项还没读进来。点上面「读电台」，或者插线重识别一次。", Theme.sub(), 13));
                }
            } else if (idx == 1 && ctList != null) showContacts();
            else if (idx == 2 && rlList != null) showRxLists();
            else if (idx == 3 && dtList != null) showDtmf();
            else if (idx == 4 && znList != null) showZones();
        } catch (Throwable ignored) { }
    }

    /** 码表卡里换一项：只留这一块可见，按钮高亮当前这项。 */
    void mbPick(int i) {
        if (mBlockList == null || mBtnList == null || i < 0 || i >= mBlockList.size()) return;
        fillPartCache(i);
        refreshMbLabels();
        for (int k = 0; k < mBlockList.size(); k++) {
            boolean on = k == i;
            mBlockList.get(k).setVisibility(on ? View.VISIBLE : View.GONE);
            Button b = mBtnList.get(k);
            // 2.20.88：选中不再整块蓝填充（那样和旁边灰块不像同一种胶囊），改浅蓝底+蓝字加粗
            b.setTextColor(on ? C_BLUE : Theme.txt());
            b.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            b.setBackground(round(on ? C_BLUE_PALE : Theme.inner(), 99));
        }
    }

    /** 按钮上带数量：读出来多少条，一眼能在按钮上看到，不用点进去数。 */
    void refreshMbLabels() {
        if (mBtnList == null || mBtnList.isEmpty()) return;
        // 2.20.84：第六格是「读最新」这个动作，不是数据项；以前只看 size 猜名字，
        // 多出一格就掉进 else（长度 1）→ 这里越界崩过一次，别再按 5 猜。
        // 2.20.91：读电台挪成通栏后，网格只有 2 / 5 两种，六格那支删掉（别再留一个不会再走到的分支）。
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
        // 2.20.92：还没认出族时点只会报错，画成灰的「先读一次」，别装成能按的主按钮
        // 2.20.98：这一页的主按钮是「读电台」（蓝实心）；写是第二颗——
        // 没读过就是灰的、按不动也不能按，读过才变成浅蓝底蓝字，位置不再颠倒。
        if (famKind() < 0) {
            chWriteBtn.setText("写入电台");
            chWriteBtn.setBackground(round(Theme.grey(), 12));
            chWriteBtn.setTextColor(Theme.sub2());
            chWriteBtn.setEnabled(false);
            return;
        }
        chWriteBtn.setEnabled(true);
        chWriteBtn.setBackground(round(C_BLUE, 12));
        chWriteBtn.setTextColor(Theme.onColor(C_BLUE));
        int n = 0;
        if ((chKind == 1 || chKind == 3) && ofList != null) {
            for (OpenFw.Ch c : ofList) if (c.dirty) n++;
        }
        int d = (chKind == 1 || chKind == 3) ? chDelList.size() : 0;
        String ex = (n > 0 && d > 0) ? "（改 " + n + " 条 · 删 " + d + " 条）"
                : n > 0 ? "（待写 " + n + " 条改动）"
                : d > 0 ? "（待删 " + d + " 条）" : "";
        chWriteBtn.setText(ex.isEmpty()
                ? "写入电台 · 按 " + famOf() + " 写"
                : "写入电台" + ex);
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
        /** 这一页锁死不滚（刷写页：内容按一屏排好，底下没有要滑出来看的东西）。 */
        boolean lock;

        PageScroll(android.content.Context c) { super(c); }

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            if (lock) return false;
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                onInner = hitsInner(this, e.getX(), e.getY());
            }
            if (onInner) return false;
            return super.onInterceptTouchEvent(e);
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (lock) return false;
            return super.onTouchEvent(e);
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
    boolean imBuild;          // 主页重画中，防重入
    String pageTitleNow;      // 当前整屏列表页的标题：表里改完要重开同一页
    /** 列表页每行末尾的「✕」：与当前 rows 对齐，null 表示这行不能删（空槽 / 读歪的）。 */
    java.util.List<Runnable> rowDelTaps;
    /** 待删的信道：列表里点 ✕ 只在这里记一笔，点 ② 写入电台 才真动电台。 */
    final java.util.List<OpenFw.Ch> chDelList = new java.util.ArrayList<>();
    int pageScrollRestore = -1;   // 二级页关掉时记下滚动位置，再开同一页时回到原处
    Button chWriteBtn;         // 信道页那颗「写入电台」，待写条数变了要改字
    Button chOpenBtn;          // 信道表块里那颗「打开信道列表」：点胶囊直接点它（去掉二次点击）

    /** 模式只留短标签：FM / DMR / P25 / NXDN，数字模式靠颜色区分。 */
    static String shortMode(String mode) {
        if (mode == null) return "";
        String m = mode.trim();
        if (m.startsWith("数字 ")) m = m.substring(3);
        if (m.equals("模拟 FM")) m = "FM";
        return m;
    }

    /**
     * 2.20.94：一行两排（B 版）。
     * 上排：序号 + 名称 + 模式小胶囊；下排：收 / 发 + 呼号 · 音调 · 带宽/CC-TS。
     * 原来那套「5 列表格 + 表头」在竖屏只有 12sp：呼号（BD7MSL-9）根本没地方放，
     * 音调那一格还整格丢着没画；两排之后 6 项内容全在，名字也不会被挤成两点。
     */
    View chRow(String[] f, int i, Runnable tap) {
        final boolean l = land();
        boolean slot = f[1] != null && f[1].startsWith("（空槽");
        String mode = f.length > 5 ? shortMode(f[5]) : "";
        boolean digital = !(mode.equals("FM") || mode.isEmpty());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(l ? 5 : 7), dp(8), dp(l ? 5 : 7));
        box.setBackgroundColor(Theme.card());

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView no = new TextView(this);
        no.setText(f[0] == null ? "" : f[0]);   // 2.23.11：空槽行也显示号（最后一条的下一号），不再空着
        no.setTextSize(11);
        no.setTextColor(Theme.sub3());
        no.setTypeface(Typeface.MONOSPACE);
        no.setMinWidth(dp(26));
        top.addView(no);

        TextView nm = new TextView(this);
        nm.setText(f[1] == null ? "" : f[1]);
        nm.setTextSize(l ? 14 : 15);
        nm.setTextColor(slot ? Theme.sub2() : Theme.txt());
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(4);
        top.addView(nm, nlp);

        if (!mode.isEmpty()) top.addView(modePill(mode, digital));

        final boolean canSel = rowDelTaps != null && i < rowDelTaps.size() && rowDelTaps.get(i) != null;
        if (canSel && !slot) {      // 2.23.10：点序号 = 一次挪到位（不用一格一格点箭头）
            no.setPadding(0, dp(5), 0, dp(5));
            no.setOnClickListener(v -> moveChTo(i));
        }
        if (canSel) {
            // 2.23.13：行尾 ▲▼ 去掉 —— 排序只留「按住整行举起再滑」
            TextView dot = text(selSet.contains(i) ? "\u25CF" : "\u25CB",
                    selSet.contains(i) ? C_BLUE : Theme.sub3(), 14);
            dot.setGravity(Gravity.CENTER);
            dot.setPadding(0, 0, dp(6), 0);
            dot.setVisibility(selMode ? android.view.View.VISIBLE : android.view.View.GONE);
            top.addView(dot, 0);
            selDot.put(i, dot);
            selBox.put(i, box);
        }
        box.addView(top);

        // 下排：收 / 发，后面接呼号 · 音调 · 带宽/CC-TS。空槽、读歪的行只有一句说明，不画频率。
        StringBuilder tail = new StringBuilder();
        if (f.length > 7 && f[7] != null && !f[7].isEmpty()) tail.append(f[7]);
        if (f.length > 4 && f[4] != null && !f[4].isEmpty()
                && !f[4].equals("无") && !f[4].equals("\u2014")) {
            if (tail.length() > 0) tail.append("  \u00b7  ");
            tail.append(f[4]);
        }
        if (f.length > 6 && f[6] != null && !f[6].isEmpty() && !f[6].equals("\u2014")) {
            if (tail.length() > 0) tail.append("  \u00b7  ");
            tail.append(f[6]);
        }
        boolean hasFreq = f.length > 3 && f[2] != null && !f[2].equals("\u2014");
        TextView fqV = null, exV = null;
        if (hasFreq || tail.length() > 0) {
            LinearLayout bot = new LinearLayout(this);
            bot.setOrientation(LinearLayout.HORIZONTAL);
            bot.setGravity(Gravity.CENTER_VERTICAL);
            bot.setPadding(dp(30), dp(2), 0, 0);
            if (hasFreq) {
                TextView fq = new TextView(this);
                fq.setText(f[2] + " / " + f[3]);
                fq.setTextSize(12);
                fq.setTextColor(Theme.sub2());
                fq.setTypeface(Typeface.MONOSPACE);
                fq.setSingleLine(true);
                bot.addView(fq);
                fqV = fq;
            }
            if (tail.length() > 0) {
                TextView ex = new TextView(this);
                ex.setText((hasFreq ? "    " : "") + tail);
                ex.setTextSize(12);
                ex.setTextColor(digital ? Theme.acc() : Theme.sub());
                ex.setSingleLine(true);
                ex.setEllipsize(android.text.TextUtils.TruncateAt.END);
                bot.addView(ex, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                exV = ex;
            }
            box.addView(bot);
        }

        if (canSel) {
            // 2.23.5：整行长按自己做（不走系统 LongClick），行里的字也算同一行 ——
            // 手不动松手 = 出条；手一上下移动 = 当场拖排序；系统也不会再弹「文本识别」。
            holdRow(box, box, i, tap, canSel);
        } else {
            box.setOnClickListener(v -> rowClick(i, tap, canSel));
        }
        return box;
    }

    /**
     * 2.23.11：行尾箭头 —— 短按挪一位；按住 0.42 秒起飞，连着一格一格挪，越挪越快（A 按住连挪）。
     * 连挪期间只改 ofList 里的次序、不重画（重画会把按着的那根手指打断），
     * 松手那一下才重编号 + 重画一次，中间靠浮动小条报「已挪 N 位」。
     */
    TextView mvArrow(final String glyph, final int i, final int dir) {
        final TextView b = new TextView(this);
        b.setText(glyph);
        b.setTextSize(13);
        b.setTextColor(Theme.acc());
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(Theme.inner(), 6));
        b.setPadding(0, 0, 0, 0);
        final ArrowRun[] run = new ArrowRun[1];
        final Runnable kick = new Runnable() {
            public void run() {
                ArrowRun r = new ArrowRun(b, i, dir);
                run[0] = r;
                r.run();
            }
        };
        b.setOnTouchListener(new android.view.View.OnTouchListener() {
            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                int a = e.getAction();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    v.setPressed(true);
                    v.postDelayed(kick, 420);
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_UP) {
                    v.setPressed(false);
                    v.removeCallbacks(kick);
                    ArrowRun r = run[0];
                    if (r != null) {
                        run[0] = null;
                        r.dead = true;
                        v.removeCallbacks(r);
                        hideTickPill();
                        if (r.moved > 0) finishOrder();
                    } else {
                        moveChOne(i, dir);
                    }
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    v.removeCallbacks(kick);
                    ArrowRun r = run[0];
                    if (r != null) {
                        run[0] = null;
                        r.dead = true;
                        v.removeCallbacks(r);
                        hideTickPill();
                        if (r.moved > 0) finishOrder();
                    }
                    return true;
                }
                return false;
            }
        });
        return b;
    }

    /** 连挪的节拍器：挪 → 报数 → 再排下一次，间隔 240/130/70 毫秒逐级加速。 */
    final class ArrowRun implements Runnable {
        final android.view.View host;
        final int row, dir;
        int moved;
        boolean dead;

        ArrowRun(android.view.View host, int row, int dir) {
            this.host = host;
            this.row = row;
            this.dir = dir;
        }

        public void run() {
            if (dead) return;
            if (!moveChOneQuiet(row, dir)) { dead = true; return; }
            moved++;
            showTickPill(dir, moved);
            host.postDelayed(this, moved < 3 ? 240 : (moved < 8 ? 130 : 70));
        }
    }

    /** 连挪结束：按新顺序重编号、标待写、重画一次（顺带把 toast 打出来）。 */
    void finishOrder() {
        hideTickPill();
        if (ofList != null && !ofList.isEmpty()) applyChannelOrder(new java.util.ArrayList<>(ofList));
    }

    TextView tickPill;

    void showTickPill(int dir, int n) {
        if (pageOverlay == null) return;
        if (tickPill == null) {
            tickPill = new TextView(this);
            tickPill.setTextSize(13);
            tickPill.setTypeface(Typeface.DEFAULT_BOLD);
            tickPill.setTextColor(0xFFFFFFFF);
            tickPill.setGravity(Gravity.CENTER);
            tickPill.setBackground(round(0xE61C1C1E, 14));
            tickPill.setPadding(dp(16), dp(9), dp(16), dp(9));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = dp(84);
            pageOverlay.addView(tickPill, lp);
        }
        tickPill.setText((dir < 0 ? "\u25B2 连挪中" : "\u25BC 连挪中") + " · 已挪 " + n + " 位 · 松手就停");
        tickPill.setVisibility(android.view.View.VISIBLE);
    }

    void hideTickPill() {
        if (tickPill != null) tickPill.setVisibility(android.view.View.GONE);
    }

    /**
     * 2.23.6：箭头调顺序 —— 只挪一位，挪完立刻按新顺序重编号并标待写，
     * 还是老规矩：点 ② 写入电台才真进电台。拖动手势整条下线。
     */
    void moveChOne(int row, int dir) {
        if (moveChOneQuiet(row, dir)) {
            applyChannelOrder(new java.util.ArrayList<>(ofList));
            return;
        }
        if (ofList == null || chRowChs == null || row < 0 || row >= chRowChs.size()) return;
        OpenFw.Ch c = chRowChs.get(row);
        if (c == null) { say("空槽行不参与排序。"); return; }
        int at = ofList.indexOf(c);
        if (at < 0) { say("这份表和列表对不上，点右上「重读」再来。"); return; }
        say(dir < 0 ? "已经在最上面了。" : "已经在最下面了。");
    }

    /** 只换 ofList 里的次序，不动界面、不发 toast —— 连挪时一次一次地调它。 */
    boolean moveChOneQuiet(int row, int dir) {
        if (ofList == null || chRowChs == null || row < 0 || row >= chRowChs.size()) return false;
        OpenFw.Ch c = chRowChs.get(row);
        if (c == null) return false;
        int at = ofList.indexOf(c);
        if (at < 0) return false;
        int to = at + dir;
        while (to >= 0 && to < ofList.size() && !(namedCh(ofList.get(to)) && ofList.get(to).number > 0)) to += dir;
        if (to < 0 || to >= ofList.size()) return false;
        ofList.set(at, ofList.get(to));
        ofList.set(to, c);
        return true;
    }

    /** 2.23.11：接收组 / DTMF / 区域 的行尾箭头 —— 点一下两格内容对调（直接写电台，不做连挪）。 */
    TextView mvArrowClick(String glyph, final int i, final int dir) {
        TextView b = new TextView(this);
        b.setText(glyph);
        b.setTextSize(13);
        b.setTextColor(Theme.acc());
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(Theme.inner(), 6));
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(v -> { if (rowMoverNow != null) rowMoverNow.move(i, dir); });
        return b;
    }

    /** 一行一条的那几页：行尾箭头的动作由进页时挂上来（没挂就没有箭头）。 */
    interface RowMover {
        void move(int i, int dir);
    }

    RowMover rowMover, rowMoverNow;
    /** 底栏主按钮的字（一次一页，openListPage 取走就清空）。 */
    String footAddText;

    /** 对调两格内容前的统一入口：真道上写；这页要是能排序就走各自的 mover。 */
    void sortStep(int i, int dir) {
        if (rowMoverNow != null) rowMoverNow.move(i, dir);
        else moveChOne(i, dir);
    }

    /**
     * 2.23.10：一次挪到位 —— 点行尾序号（或长按条「挪到…」）填「第几位」，一步跳过去。
     * 空槽行保持原位不参与编号，所以「第几位」只数有名字、有号的行。
     */
    void moveChTo(final int row) {
        if (ofList == null || chRowChs == null || row < 0 || row >= chRowChs.size()) return;
        final OpenFw.Ch c = chRowChs.get(row);
        if (c == null || !namedCh(c) || c.number <= 0) { say("空槽行不参与排序。"); return; }
        final java.util.List<Integer> named = new java.util.ArrayList<>();
        for (int k = 0; k < ofList.size(); k++) {
            OpenFw.Ch x = ofList.get(k);
            if (namedCh(x) && x.number > 0) named.add(k);
        }
        final int cur = named.indexOf(ofList.indexOf(c)) + 1;
        if (cur <= 0) { say("这份表和列表对不上，点右上「重读」再来。"); return; }
        final int total = named.size();
        if (total <= 1) { say("只有一条，没得挪。"); return; }
        final EditText et = new EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(cur));
        et.setSelectAllOnFocus(true);
        et.setHint("1\u2013" + total);
        et.setTextColor(Theme.txt());
        themed().setTitle("挪到第几位？")
                .setMessage("「" + c.name.trim() + "」现在第 " + cur + " 位，共 " + total + " 位。\n"
                        + "填 1 就是放到最上面，填 " + total + " 就是放到最下面。")
                .setView(et)
                .setNegativeButton("取消", null)
                .setPositiveButton("挪过去", (d, w) -> {
                    int p;
                    try { p = Integer.parseInt(et.getText().toString().trim()); }
                    catch (NumberFormatException e) { say("要填数字。"); return; }
                    if (p < 1 || p > total) { say("只能填 1\u2013" + total + "。"); return; }
                    if (p == cur) return;
                    moveChToPos(p, named, c);
                })
                .show();
    }

    /** 把 c 插到第 p 位（只数有名字的行），空槽行原位不动。 */
    void moveChToPos(int p, java.util.List<Integer> named, OpenFw.Ch c) {
        java.util.List<OpenFw.Ch> order = new java.util.ArrayList<>();
        for (int k : named) order.add(ofList.get(k));
        order.remove(c);
        order.add(p - 1, c);
        java.util.List<OpenFw.Ch> out = new java.util.ArrayList<>();
        int n = 0;
        for (OpenFw.Ch x : ofList) {
            out.add((namedCh(x) && x.number > 0) ? order.get(n++) : x);
        }
        applyChannelOrder(out);
    }

    /** 模式小胶囊：数字模式浅蓝底蓝字、模拟灰底灰字，和六格那套同一副形。 */
    TextView modePill(String mode, boolean digital) {
        TextView t = new TextView(this);
        t.setText(mode);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(digital ? C_BLUE : Theme.sub2());
        t.setBackground(round(digital ? C_BLUE_PALE : Theme.inner(), 99));
        t.setPadding(dp(9), dp(2), dp(9), dp(2));
        t.setSingleLine(true);
        return t;
    }

    /** 一屏先画 80 条，剩下的点「显示更多」，1024 条也不会一次堆出来卡住。 */
    void chChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 int[] from, TextView more) {
        dragBox = list;                 // 2.22.1：这一批行归哪个容器，拖动排序要用
        int end = Math.min(rows.size(), from[0] + 80);
        for (int i = from[0]; i < end; i++) {
            if (list.getChildCount() > 0) list.addView(hairline());
            View rv = chRow(rows.get(i), i, taps.get(i));
            rv.setTag(i);               // 行号：拖完按这个还原成「哪条排第几」
            if (chRowChs != null && i < chRowChs.size()) dragRowCh.put(rv, chRowChs.get(i));
            list.addView(rv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        from[0] = end;
        if (end >= rows.size()) {
            ViewGroup gp = (ViewGroup) more.getParent();
            if (gp != null) gp.removeView(more);
        } else {
            more.setText("\u663e\u793a\u66f4\u591a\uff08\u8fd8\u6709 " + (rows.size() - end) + " \u6761\uff09");
        }
    }

    // ------------------------------------------------ 2.22.1 列表拖动排序

    /** 当前这一批行挂在哪个容器里；拖完要按容器里的实际顺序还原。 */
    LinearLayout dragBox;
    final java.util.Map<View, OpenFw.Ch> dragRowCh = new java.util.HashMap<>();
    View dragRow;
    float dragDownRaw;
    boolean dragArmed;
    /** 2.23.1 兜底：行已经换了位、但还没等到松手（手势被列表抢走 / 页面被别的路径重画），下次重画时补落盘。 */
    boolean pendingSort;
    /** 新建完要不要滚到列表末尾（用户：加好马上跳到末尾，别插在中间）。 */
    boolean jumpChEnd;

    /** 给行尾的「≡」挂按住拖动：手指往下/往上越过邻行一半就交换，松手按新顺序落盘。 */
    void dragAttach(final TextView handle) {
        handle.setOnTouchListener((v, e) -> {
            if (dragBox == null || ofList == null) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    View rv = (View) v;
                    while (rv.getParent() != null && rv.getParent() != dragBox) rv = (View) rv.getParent();
                    if (rv.getParent() != dragBox) return false;
                    dragRow = rv;
                    dragDownRaw = e.getRawY();
                    dragArmed = false;
                    v.getParent().requestDisallowInterceptTouchEvent(true);   // 别让列表滚动把这一划抢走
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (dragRow == null) return false;
                    if (!dragArmed) {
                        if (Math.abs(e.getRawY() - dragDownRaw) < dp(6)) return true;
                        dragArmed = true;
                        dragRow.setAlpha(0.9f);
                        dragRow.setBackground(round(Theme.inner(), 12));
                    }
                    dragMoveTo(e.getRawY());
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean moved = dragArmed;
                    if (dragRow != null) {
                        dragRow.setAlpha(1f);
                        dragRow.setBackground(null);
                    }
                    dragRow = null;
                    dragArmed = false;
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    if (moved) dragCommitOrderOf(dragSnap());
                    return true;
                }
            }
            return false;
        });
    }

    /** 松手瞬间把「屏幕上从上到下是哪些信道」抄一份，落盘只认这份，别再回头读视图。 */
    java.util.List<OpenFw.Ch> dragSnap() {
        java.util.List<OpenFw.Ch> snap = new java.util.ArrayList<>();
        if (dragBox == null) return snap;
        for (int ci = 0; ci < dragBox.getChildCount(); ci++) {
            OpenFw.Ch c = dragRowCh.get(dragBox.getChildAt(ci));
            if (c != null) snap.add(c);
        }
        return snap;
    }

    /** 拖动中：往上/下越过邻行一半就换位（≡ 柄和长按行体两条路都用它）。 */
    void dragMoveTo(float y) {
        if (dragRow == null || dragBox == null) return;
        View up = rowSibling(dragRow, -1);
        View dn = rowSibling(dragRow, 1);
        if (up != null) {
            int[] l = new int[2];
            up.getLocationOnScreen(l);
            if (y < l[1] + up.getHeight() / 2f) {
                swapRows(dragRow, up);
                return;
            }
        }
        if (dn != null) {
            int[] l = new int[2];
            dn.getLocationOnScreen(l);
            if (y > l[1] + dn.getHeight() / 2f) swapRows(dragRow, dn);
        }
    }

    // ---- 2.23.1：长按一行「举起来」——松手才出条，手一动就直接拖排序 --------------------
    View lpRow;          // 举起来的那一行
    float lpDownRaw;     // 按下去的原始 y
    boolean lpArmed;     // 已长按、还没判方向
    boolean lpDrag;      // 真的在拖了

    /** 长按命中：这一行要是能排（信道表那种有对应记录的行）就先举起来，顺带拦住列表滚动。 */
    void liftArm(View row) {
        if (selMode || row == null) return;
        if (dragBox == null || !dragRowCh.containsKey(row)) return;
        lpRow = row;
        lpArmed = true;
        lpDrag = false;
        if (row.getParent() != null) row.getParent().requestDisallowInterceptTouchEvent(true);
    }

    /** 行里某个文字控件 → 往上找那一行（行才有数字 tag）。 */
    View liftRowOf(View v) {
        View r = v;
        while (r != null && !(r.getTag() instanceof Integer)) {
            android.view.ViewParent p = r.getParent();
            r = p instanceof View ? (View) p : null;
        }
        return r;
    }

    /** 行里的文字也接管单击 / 长按：长按别交给系统「文本识别」，照样能举起来拖。 */
    void rowHold(final TextView tv, final View row, final int i, final Runnable tap, final boolean canSel) {
        if (tv == null) return;
        tv.setLongClickable(true);
        tv.setOnLongClickListener(v -> true);   // 2.23.13：行条取消，长按统一由整行接管
        tv.setOnClickListener(v -> rowClick(i, tap, canSel));
        tv.setOnTouchListener((v, e) -> liftTouch(v, e));
    }

    // ---- 2.23.5：自己数长按 ------------------------------------------------------------
    Runnable hpTask;
    View hpTarget;
    boolean hpFired;      // 长按已经触发（条出来了）
    boolean hpDead;       // 手先动了，这次当滚动，不再出条

    void dropHold(View v) {
        hpDead = true;
        if (v != null && hpTask != null) v.removeCallbacks(hpTask);
    }

    /**
     * 整行接管触摸：按下自己计时 380ms 算长按，超时前手一动就让给列表滚动。
     * 绝不 setLongClickable / setOnLongClickListener —— MIUI 的「文本识别」胶囊就是被系统长按判出来的。
     */
    void holdRow(final View target, final View row, final int i, final Runnable tap, final boolean canSel) {
        if (target == null) return;
        target.setClickable(true);
        target.setLongClickable(false);
        target.setOnClickListener(null);
        // 2.23.13：整行退出无障碍文本树 —— 顺手压掉 MIUI「文本识别」长按弹层
        target.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        target.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    android.util.Log.i("dm32lp", "down raw=" + e.getRawY() + " cls=" + v.getClass().getSimpleName());
                    hpDead = false;
                    hpFired = false;
                    lpRow = null;
                    lpArmed = false;
                    lpDrag = false;
                    lpDownRaw = e.getRawY();
                    hpTarget = v;
                    final View rv = row;
                    final int idx = i;
                    dgbArmRaw = e.getRawY();
                    hpTask = new Runnable() {
                        public void run() {
                            android.util.Log.i("dm32lp", "fire hpDead=" + hpDead);
                            if (hpDead) return;
                            hpFired = true;
                            holdToDrag(rv);       // 2.23.13：按住不动 0.38 秒 → 直接举起这条开始拖
                        }
                    };
                    v.postDelayed(hpTask, 380);
                    return true;                       // 自己吃掉 DOWN，系统就不会再判长按
                }
                case MotionEvent.ACTION_MOVE: {
                    if (hpFired) return dgbOn ? dgbTouch(e) : liftTouch(v, e);
                    if (!hpDead && Math.abs(e.getRawY() - lpDownRaw) > dp(8)) { android.util.Log.i("dm32lp", "move beyond slop -> dropHold"); dropHold(v); }
                    return hpFired;
                }
                case MotionEvent.ACTION_UP: {
                    if (hpTask != null) v.removeCallbacks(hpTask);
                    boolean fired = hpFired;
                    hpFired = false;
                    hpTarget = null;
                    if (fired) {
                        if (dgbOn) dgbTouch(e); else liftTouch(v, e);
                    } else if (!hpDead) {
                        rowClick(i, tap, canSel);
                    }
                    hpDead = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (hpTask != null) v.removeCallbacks(hpTask);
                    android.util.Log.i("dm32lp", "cancel fired=" + hpFired);
                    boolean fired = hpFired;
                    hpFired = false;
                    hpTarget = null;
                    hpDead = false;
                    if (fired) { if (dgbOn) dgbTouch(e); else liftTouch(v, e); }
                    return true;
                }
            }
            return false;
        });
    }

    /** 行（或行里的字）的触摸：平时一律放行（点一行、长按都照旧），举起来之后只要手一上下动就转成拖动。 */
    boolean liftTouch(View v, MotionEvent e) {
        View row = liftRowOf(v);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lpRow = null;
                lpArmed = false;
                lpDrag = false;
                lpDownRaw = e.getRawY();
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (!lpArmed || row == null || lpRow != row) return false;
                if (!lpDrag) {
                    if (Math.abs(e.getRawY() - lpDownRaw) < dp(6)) return true;
                    lpDrag = true;
                    rowBarGone();                 // 条会把下面的行顶下去，先收掉再拖
                    dragRow = row;
                    dragArmed = true;
                    row.setAlpha(0.9f);
                    row.setBackground(round(Theme.inner(), 12));
                }
                dragMoveTo(e.getRawY());
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean moved = lpDrag;
                if (moved && row != null) {
                    row.setAlpha(1f);
                    row.setBackground(null);
                    dragRow = null;
                    dragArmed = false;
                }
                lpArmed = false;
                lpDrag = false;
                lpRow = null;
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                if (moved) {
                    dragCommitOrderOf(dragSnap());
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    /** 上/下相邻的那一行：中间隔着一条分隔线，跳过去找（行才有数字 tag）。 */
    View rowSibling(View row, int dir) {
        if (dragBox == null) return null;
        int ci = dragBox.indexOfChild(row);
        for (int k = ci + dir; k >= 0 && k < dragBox.getChildCount(); k += dir) {
            View c = dragBox.getChildAt(k);
            if (c.getTag() instanceof Integer) return c;
        }
        return null;
    }

    /** 两行对调位置（分隔线不动，视觉上就是这两行换了）。 */
    void swapRows(View a, View b) {
        int ia = dragBox.indexOfChild(a), ib = dragBox.indexOfChild(b);
        if (ia < 0 || ib < 0 || ia == ib) return;
        int lo = Math.min(ia, ib), hi = Math.max(ia, ib);
        View loV = dragBox.getChildAt(lo), hiV = dragBox.getChildAt(hi);
        dragBox.removeViewAt(hi);
        dragBox.removeViewAt(lo);
        dragBox.addView(hiV, lo);
        dragBox.addView(loV, hi);
        pendingSort = true;      // 换过位就算脏，松手 / 下次重画一定要落盘
    }

    /**
     * 松手后：按屏幕上从上到下的顺序改「哪条排第几」，号段照旧（空槽还是空槽），
     * 每条重算地址并标待写 —— 点 ② 写入电台就把新顺序真写进电台。
     */
    void dragCommitOrder() {
        dragCommitOrderOf(null);
    }

    static boolean hasCh(java.util.List<OpenFw.Ch> l, OpenFw.Ch c) {
        for (OpenFw.Ch x : l) if (x == c) return true;
        return false;
    }

    // ------------------------------------------------ 2.23.12 滑动排序：举起一条，其余全锁

    View dgbRow;                       // 被举起的那一条
    View dgbMask;                      // 全屏透明遮罩：只让它收手势，其他行一律点不到
    View dgbHud;
    TextView dgbHudText;
    boolean dgbOn;
    int ctDragBase;                    // 四表分页时这一批行的起始序号
    float dgbDownRaw;
    int dgbFrom, dgbCur;
    boolean dgbMoved;
    final java.util.ArrayList<View> dgbRows = new java.util.ArrayList<>();

    void dgbCollect() {
        dgbRows.clear();
        if (dragBox == null) return;
        for (int i = 0; i < dragBox.getChildCount(); i++) {
            View c = dragBox.getChildAt(i);
            if (c.getTag() instanceof Integer) dgbRows.add(c);
        }
    }

    FrameLayout dgbOverlay() {
        View v = listHost;
        // ScrollView 也是 FrameLayout 的子类，别把遮罩塞进滚动的那个容器
        while (v != null && (!(v instanceof FrameLayout) || v instanceof android.widget.ScrollView)) {
            android.view.ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return (FrameLayout) v;
    }

    /** 2.23.13：按住整行 0.38 秒 → 直接举起这一条，手指不抬就能接着滑。 */
    float dgbArmRaw;

    void holdToDrag(View row) {
        android.util.Log.i("dm32lp", "holdToDrag rowNull=" + (row == null) + " boxNull=" + (dragBox == null) + " on=" + dgbOn);
        if (dgbOn) return;
        if (row == null || dragBox == null) return;
        dragStart(row);
        if (dgbOn) dgbDownRaw = dgbArmRaw;      // 之后落下来的 MOVE 从按下那一点算偏移
        android.util.Log.i("dm32lp", "holdToDrag done on=" + dgbOn + " armRaw=" + dgbArmRaw + " from=" + dgbFrom);
    }

    /** 只记账的触摸监听：记按下的纵向位置；举起之后把 MOVE / UP 全转给拖动。 */
    void dgbArmRow(final View row) {
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // 2.23.14：自己数 0.42 秒，不信系统长按 —— 子控件抢长按、ScrollView 拦截都不影响举起来
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] hp = new Runnable[1];
        row.setOnTouchListener((v, e) -> {
            if (dgbOn && dgbRow == row) return dgbTouch(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dgbArmRaw = e.getRawY();
                    hp[0] = () -> {
                        if (!dgbOn && row.isShown()) holdToDrag(row);
                    };
                    h.postDelayed(hp[0], 420);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (hp[0] != null && Math.abs(e.getRawY() - dgbArmRaw) > dp(10))
                        h.removeCallbacks(hp[0]);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (hp[0] != null) h.removeCallbacks(hp[0]);
                    break;
            }
            return false;
        });
    }

    /** 行条里点「≡ 拖」：这一条举起来跟手，别的行变灰、点都点不到。 */
    void dragStart(final View row) {
        android.util.Log.i("dm32lp", "dragStart row=" + (row != null) + " box=" + (dragBox != null) + " ok=" + dgbRowsOk());
        if (row == null || dragBox == null || !dgbRowsOk()) return;
        rowBarGone();
        dgbCollect();
        dgbFrom = dgbRows.indexOf(row);
        if (dgbFrom < 0) return;
        FrameLayout ov = dgbOverlay();
        android.util.Log.i("dm32lp", "dragStart overlay=" + (ov != null) + " from=" + dgbFrom + " n=" + dgbRows.size());
        if (ov == null) return;
        dgbRow = row;
        dgbCur = dgbFrom;
        dgbOn = true;
        dgbMoved = false;
        dgbDownRaw = -1;
        if (dragBox != null) dragBox.requestDisallowInterceptTouchEvent(true);
        for (View v : dgbRows) {
            if (v == row) continue;
            v.setAlpha(0.3f);
            v.setEnabled(false);
        }
        row.setElevation(dp(6));
        row.setTranslationZ(dp(6));
        row.setBackground(round(Theme.card(), 12));
        // 遮罩先加、hud 后加：后加的在上，hud 上那个「取消」才点得到
        dgbMask = new View(this);
        dgbMask.setClickable(true);
        dgbMask.setOnTouchListener((v, e) -> dgbTouch(e));
        ov.addView(dgbMask, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout hud = new LinearLayout(this);
        hud.setOrientation(LinearLayout.HORIZONTAL);
        hud.setGravity(Gravity.CENTER_VERTICAL);
        hud.setBackground(round(0xF21C1C1E, 12));
        hud.setPadding(dp(14), dp(9), dp(8), dp(9));
        dgbHudText = text("", 0xFFFFFFFF, 12);
        dgbHudText.setTypeface(Typeface.DEFAULT_BOLD);
        dgbHudText.setSingleLine(true);
        dgbHudText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hud.addView(dgbHudText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView cx = text("取消", 0xFFFFFFFF, 12);
        cx.setPadding(dp(12), dp(3), dp(6), dp(3));
        cx.setOnClickListener(v -> dragCancel());
        hud.addView(cx);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.setMargins(dp(12), 0, dp(12), dp(92));   // 2.23.13：黑条挪到底栏上方，不再压标题
        hl.gravity = Gravity.BOTTOM;
        ov.addView(hud, hl);
        dgbHud = hud;
        dgbHudUpdate();
        say("这条举起来了：上下滑，别的行锁住；松手才落位。");
    }

    boolean dgbRowsOk() {
        if (listIsChan) return ofList != null && !ofList.isEmpty();
        return curSort != null && curSort.size() > 1;
    }

    void dgbHudUpdate() {
        if (dgbHudText == null) return;
        int n = (!listIsChan && curSort != null) ? curSort.size() : dgbRows.size();
        dgbHudText.setText(dgbCur == dgbFrom
                ? ("\u2261 按住这条上下滑 · 共 " + n + " 条 · 松手才保存")
                : ("\u2261 第 " + (dgbFrom + 1) + " 位 \u2192 第 " + (dgbCur + 1) + " 位 · 松手保存"));
    }

    boolean dgbTouch(MotionEvent e) {
        if (!dgbOn || dgbRow == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int[] l = new int[2];
                dgbRow.getLocationOnScreen(l);
                float y = e.getRawY();
                dgbMoved = false;
                if (y < l[1] || y > l[1] + dgbRow.getHeight()) {
                    dgbDownRaw = -1;
                    dragCancel();             // 按在别处 = 不拖了
                    return true;
                }
                dgbDownRaw = y;
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dgbDownRaw < 0) return true;
                float off = e.getRawY() - dgbDownRaw;
                if (!dgbMoved && Math.abs(off) < dp(8)) return true;
                dgbMoved = true;
                dgbRow.setTranslationY(off);
                dgbRecalc();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dgbDownRaw < 0) return true;
                boolean moved = dgbMoved;
                dgbDownRaw = -1;
                if (!moved) { dragCancel(); return true; }   // 只点了一下，不动顺序
                dragDrop();
                return true;
            }
        }
        return false;
    }

    /** 手指拖到哪：越过邻行中线就换一格，其余行整体让开一格（只改绘制偏移，不动顺序）。 */
    void dgbRecalc() {
        if (dgbRow == null) return;
        float h = dgbRow.getHeight();
        if (h <= 0) return;
        int n = dgbRows.size();
        float c = dgbRow.getTop() + h / 2f + dgbRow.getTranslationY();
        while (dgbCur < n - 1) {
            View nx = dgbRows.get(dgbCur + 1);
            if (c > nx.getTop() + nx.getHeight() / 2f) dgbCur++; else break;
        }
        while (dgbCur > 0) {
            View pv = dgbRows.get(dgbCur - 1);
            if (c < pv.getTop() + pv.getHeight() / 2f) dgbCur--; else break;
        }
        for (int j = 0; j < n; j++) {
            View r = dgbRows.get(j);
            if (r == dgbRow) continue;
            float t = 0;
            if (dgbCur > dgbFrom && j > dgbFrom && j <= dgbCur) t = -h;
            else if (dgbCur < dgbFrom && j >= dgbCur && j < dgbFrom) t = h;
            r.setTranslationY(t);
        }
        dgbHudUpdate();
    }

    /** 按「拖完之后谁排第几」抄一份信道（空槽行不在 dragRowCh 里，自然被跳过）。 */
    java.util.List<OpenFw.Ch> dgbVirtualChs() {
        java.util.ArrayList<View> ord = new java.util.ArrayList<>(dgbRows);
        if (dgbRow != null && ord.remove(dgbRow))
            ord.add(Math.max(0, Math.min(dgbCur, ord.size())), dgbRow);
        java.util.List<OpenFw.Ch> seq = new java.util.ArrayList<>();
        for (View v : ord) {
            OpenFw.Ch c = dragRowCh.get(v);
            if (c != null) seq.add(c);
        }
        return seq;
    }

    void dragDrop() {
        final int from = dgbFrom, to = dgbCur;
        final boolean chan = listIsChan;
        final RowSort st = curSort;
        if (dgbRow != null) dgbRow.setTranslationY(0);
        if (to == from) { dragCancel(); return; }
        java.util.List<OpenFw.Ch> seq = chan ? dgbVirtualChs() : null;
        dgbTeardown();
        if (chan) {
            if (seq != null && seq.size() > 1) dragCommitOrderOf(seq);
        } else if (st != null) {
            st.jump(ctDragBase + from, ctDragBase + to + 1);
            st.done();
        }
    }

    void dgbTeardown() {
        if (dragBox != null) dragBox.requestDisallowInterceptTouchEvent(false);
        if (dgbMask != null) {
            ViewGroup gp = (ViewGroup) dgbMask.getParent();
            if (gp != null) gp.removeView(dgbMask);
            dgbMask = null;
        }
        if (dgbHud != null) {
            ViewGroup gp = (ViewGroup) dgbHud.getParent();
            if (gp != null) gp.removeView(dgbHud);
            dgbHud = null;
        }
        for (View v : dgbRows) {
            v.setAlpha(1f);
            v.setEnabled(true);
            v.setTranslationY(0);
        }
        if (dgbRow != null) {
            dgbRow.setElevation(0);
            dgbRow.setTranslationZ(0);
            dgbRow.setBackground(null);
            dgbRow = null;
        }
        dgbHudText = null;
        dgbOn = false;
        dgbMoved = false;
        dgbDownRaw = -1;
    }

    void dragCancel() {
        dgbTeardown();
        say("没改顺序。");
    }

    /**
     * 松手后：按屏幕上从上到下的顺序改「哪条排第几」，号段照旧（空槽还是空槽），
     * 每条重算地址并标待写 —— 点 ② 写入电台就把新顺序真写进电台。
     * 2.23.4：只在 ofList 已有的对象之间换位，绝不重复入表；页面重画挪到下一拍，
     * 免得在触摸回调里拆页、旧行没清干净留下重影 / 重号。
     */
    void dragCommitOrderOf(java.util.List<OpenFw.Ch> snap) {
        boolean wasPending = pendingSort;
        pendingSort = false;
        if (ofList == null || ofList.isEmpty()) return;
        java.util.List<OpenFw.Ch> seq = new java.util.ArrayList<>();
        if (snap != null) {
            seq.addAll(snap);
        } else if (dragBox != null) {
            for (int ci = 0; ci < dragBox.getChildCount(); ci++) {
                OpenFw.Ch c = dragRowCh.get(dragBox.getChildAt(ci));
                if (c != null) seq.add(c);
            }
        }
        java.util.List<OpenFw.Ch> fin = new java.util.ArrayList<>();
        for (OpenFw.Ch c : seq) if (hasCh(ofList, c) && !hasCh(fin, c)) fin.add(c);
        for (OpenFw.Ch c : ofList) if (!hasCh(fin, c)) fin.add(c);   // 空槽 / 读歪的行按原位接在后面
        boolean diff = fin.size() != ofList.size();
        if (!diff)
            for (int k = 0; k < fin.size(); k++) if (fin.get(k) != ofList.get(k)) { diff = true; break; }
        if (!diff && !wasPending) return;
        applyChannelOrder(fin);
    }

    /**
     * 2.23.6：把 fin 当成新的信道顺序 —— 重发号段、重算地址、标待写、重画。
     * 拖动（旧）和行尾箭头（新）共用这一处，顺序只在这里落盘。
     */
    void applyChannelOrder(java.util.List<OpenFw.Ch> fin) {
        if (ofList == null || fin == null || fin.isEmpty()) return;
        java.util.List<Integer> slots = new java.util.ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (OpenFw.Ch c : ofList)
            if (c.number > 0 && namedCh(c) && seen.add(c.number)) slots.add(c.number);
        java.util.Collections.sort(slots);
        int si = 0;
        for (OpenFw.Ch c : fin) {
            if (!namedCh(c) || si >= slots.size()) continue;
            int no = slots.get(si++);
            c.number = no;
            c.addr = ofBase + OpenFw.channelAddr(no);
            c.dirty = true;
        }
        ofList.clear();
        ofList.addAll(fin);
        if (!slots.isEmpty())
            say("顺序改了：第 " + slots.get(0) + "–" + slots.get(slots.size() - 1)
                    + " 号按新顺序重排了；点 ② 写入电台，电台里也照这个顺序。");
        toastLong("顺序已改 · 写入电台才生效");
        saveCacheSoon();
        getWindow().getDecorView().postDelayed(new Runnable() {
            public void run() { openChListPage(); }
        }, 60);
    }

    /** 名字空着的记录还是要显示出来（电台里确实有没起名的信道）。 */
    static String nmText(String name) { return name == null || name.trim().isEmpty() ? "（未命名）" : name; }

    void chTable(java.util.List<String[]> allRows, java.util.List<Runnable> allTaps) {
        chTable(allRows, allTaps, null);
    }

    /** dels 和 rows 对齐：null = 这行不能删。传了非 null 才在列表页显示「＋ 新增」和行尾「✕」。 */
    void chTable(java.util.List<String[]> allRows, java.util.List<Runnable> allTaps,
                 java.util.List<Runnable> allDels) {
        dragRowCh.clear();
        chBox.removeAllViews();
        refreshMbLabels();          // 信道读完，按钮上要立刻显示「· 79 条」
        if (allRows.isEmpty()) {
            chBox.addView(text("没有可显示的信道。", Theme.warn(), 12));
            return;
        }
        final java.util.List<String[]> rows = allRows;
        final java.util.List<Runnable> taps = allTaps;
        final java.util.List<Runnable> dels = allDels;
        final java.util.List<String[]> showRows = rows;
        final java.util.List<Runnable> showTaps = taps;
        // 空槽是补出来的行，不算信道：列表头上的数字跟上面「· N 条」用同一个口径（真信道 + 空槽分开写）
        int empties = 0;
        for (String[] f : rows) if (f[1] != null && f[1].startsWith("（空槽")) empties++;
        String line = "全部 " + (rows.size() - empties) + " 条"
                + (empties > 0 ? " · 空槽 " + empties + " 行" : "");
        if (cacheAt > 0) line = "这份是 " + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US)
                .format(new java.util.Date(cacheAt)) + " 读的（App 里存着）\n" + line;
        Button open = new Button(this);
        open.setText("打开信道列表（" + (rows.size() - empties) + " 条"
                + (empties > 0 ? " · 空槽 " + empties + " 行" : "") + "）  \u203A");
        open.setAllCaps(false);
        open.setTextSize(14);
        open.setTextColor(Theme.acc());
        open.setBackground(round(Theme.inner(), 12));
        open.setPadding(0, dp(13), 0, dp(13));
        final java.util.List<Runnable> showDels = dels;
        final String subLine = line + " · 点一行看详情";
        open.setOnClickListener(v -> openListPage("信道表", subLine, showRows, showTaps, showDels, true));
        chOpenBtn = open;
        chBox.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 2.20.92：底下那行「列表在单独一页里滚：整页只有一个滚动区…」是给维护者看的实现说明，
        // 用户不需要，删；列表页自己会滚。
    }

    /** 关掉二级页。 */
    void closePage() {
        rowDelTaps = null;
        pageBack = null;
        pageTitleNow = null;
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
        openListPage(title, sub, allRows, allTaps, allDels, chan, addAction, onBack,
                null, null, null, null, null);
    }

    /** 2.20.96：标题栏可以挂两个动作（APRS 页就是「读电台」+「读电脑包」）。 */
    void openListPage(final String title, final String sub,
                      final java.util.List<String[]> allRows, final java.util.List<Runnable> allTaps,
                      final java.util.List<Runnable> allDels, final boolean chan,
                      final Runnable addAction, final Runnable onBack,
                      final Runnable bulkDel, final String headLabel, final Runnable headAction) {
        openListPage(title, sub, allRows, allTaps, allDels, chan, addAction, onBack,
                bulkDel, headLabel, headAction, null, null);
    }

    /**
     * 2.20.95：这一版给整屏列表页加了两件东西 ——
     * ① 底部固定栏：「＋ 新增…」不再跟着列表滚到最后一行，另外多一个「选择」进多选；
     * ② 多选：标题栏不变，底栏换成「全选 / 删除选中 N / 取消」，行首露小圆圈，「✕」先收起。
     * bulkDel 是整批处理（信道只记待删、联系人要真写电台，都得由调用方决定怎么干）。
     */
    void openListPage(final String title, final String sub,
                      final java.util.List<String[]> allRows, final java.util.List<Runnable> allTaps,
                      final java.util.List<Runnable> allDels, final boolean chan,
                      final Runnable addAction, final Runnable onBack,
                      final Runnable bulkDel, final String headLabel, final Runnable headAction,
                      final String head2Label, final Runnable head2Action) {
        if (wrapRoot == null) return;
        closePage();
        pageTitleNow = title;
        final String addLabel = pageAddLabel != null ? pageAddLabel
                : (chan ? "＋ 新增信道" : "＋ 新增");
        pageAddLabel = null;
        curSort = pageSort;
        pageSort = null;
        final FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(0xE60A0C10);
        ov.setClickable(true);
        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(roundTop(Theme.card(), 16));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.setMargins(dp(5), dp(52), dp(5), 0);   // 2.20.95：下面不留边，一路贴到屏幕底（底栏固定）
        ov.addView(panel, plp);

        // 2.20.97：两个动作时标题栏拆两行——标题 / 副标题吃满宽度，动作单独一行右对齐
        // （原来三个字两个动作挤在一行，读电台和读电脑包贴在一起、副标题被压成三行）
        final boolean twoAct = (head2Label != null && head2Action != null);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(6), dp(8), dp(10), dp(4));
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.TOP);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("\u2039 返回", Theme.acc(), 15);
        back.setPadding(dp(8), dp(2), dp(12), dp(8));
        pageBack = () -> {
            closePage();
            if (onBack != null) onBack.run();
        };
        back.setOnClickListener(v -> pageBack.run());
        row1.addView(back);
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t1 = text(title, Theme.txt(), 16);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        tt.addView(t1);
        if (sub != null && !sub.isEmpty()) tt.addView(text(sub, Theme.sub2(), 11));
        row1.addView(tt);
        // 信道表里的空槽是补出来的行，用「行」；联系人就是一条一条，用「条」
        int shown = allRows.size();
        for (String[] r0 : allRows)
            if (r0 != null && r0.length > 1 && r0[1] != null && r0[1].startsWith("\uff08\u7a7a\u69fd")) shown--;
        row1.addView(text("\u5171 " + shown + " \u6761", Theme.sub2(), 11));
        // 2.20.95：标题栏只留「读包」这种跟整页有关的小动作，「＋ 新增」挪到下面固定底栏
        if (headLabel != null && headAction != null && !twoAct) {
            TextView hb = text(headLabel, Theme.acc(), 14);
            hb.setTypeface(Typeface.DEFAULT_BOLD);
            hb.setPadding(dp(8), dp(6), dp(8), dp(6));
            hb.setOnClickListener(v -> headAction.run());
            row1.addView(hb);
        }
        head.addView(row1);   // 2.21.4：两个动作的页（APRS）也把动作挪到底栏，页头只留标题与条数
        if (pageHeadExtra != null && pageHeadExtraRun != null) {   // 2.32.3：第三个动作（读电脑包）
            TextView hx = text(pageHeadExtra, Theme.acc(), 14);
            hx.setTypeface(Typeface.DEFAULT_BOLD);
            hx.setPadding(dp(10), dp(6), dp(4), dp(6));
            hx.setOnClickListener(v -> pageHeadExtraRun.run());
            row1.addView(hx);
        }
        pageHeadExtra = null;
        pageHeadExtraRun = null;
        final java.util.List<Runnable> delSrc = allDels;
        selMode = false;
        selSet.clear();
        panel.addView(head);

        final java.util.ArrayList<String[]> rows = new java.util.ArrayList<>(allRows);
        final java.util.ArrayList<Runnable> taps = new java.util.ArrayList<>(allTaps);
        final java.util.ArrayList<Runnable> dels = delSrc == null ? null : new java.util.ArrayList<>(delSrc);
        // 2.23.0：长按一条 → 那一行底下弹「选择 / 删除这条 / 完成」，删的只是这一条
        rowBarGone();
        listDels.clear();
        if (pageDels != null) { listDels.addAll(pageDels); pageDels = null; }
        else if (dels != null) listDels.addAll(dels);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackground(round(Theme.card(), 12));   // 2.21.3：列表装进一张白卡（圆角、左右留边）
        final TextView more = text("", Theme.acc(), 12);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(8), dp(12), dp(8), dp(16));
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listLp.setMargins(dp(10), dp(6), dp(10), 0);
        col.addView(list, listLp);
        col.addView(more);
        ScrollView sv = new ScrollView(this);      // 整页只有这一个滚动区
        sv.setFillViewport(false);
        sv.setBackgroundColor(Theme.bg());
        sv.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] from = {0};
        final String hint = pageEmptyHint;     // 2.20.97：空表时正中间那句话（用完即弃，不带到下一页）
        pageEmptyHint = null;
        final Runnable paint = () -> {
            list.removeAllViews();
            from[0] = 0;
            selDot.clear();
            selBox.clear();
            selX.clear();
            if (more.getParent() == null) col.addView(more, 1);   // 0 = 表格，1 = 显示更多，2 = 新增
            listHost = list;
            if (chan) {
                int w = wrapRoot.getWidth();
                if (w <= 0) w = getResources().getDisplayMetrics().widthPixels;
                chPx = w - dp(26);
                rowDelTaps = dels;
                chChunk(list, rows, taps, from, more);
            } else {
                ctChunk(list, rows, taps, dels, from, more);
            }
            if (rows.isEmpty() && hint != null) {
                TextView eh = text(hint, Theme.sub2(), 12);
                eh.setGravity(Gravity.CENTER);
                eh.setLineSpacing(dp(4), 1f);
                eh.setPadding(dp(30), dp(64), dp(30), 0);
                list.addView(eh);
            }
            sv.scrollTo(0, 0);
        };
        more.setOnClickListener(v -> {
            if (chan) chChunk(list, rows, taps, from, more);
            else ctChunk(list, rows, taps, dels, from, more);
        });

        panel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 2.20.95：底部固定栏。表格内容滚，这一条不动 ----
        View hair = new View(this);
        hair.setBackgroundColor(Theme.sep());
        panel.addView(hair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        final LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(dp(8), dp(8), dp(8), dp(12));
        foot.setBackgroundColor(Theme.card());
        panel.addView(foot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        listIsChan = chan;      // 2.23.10：信道表那套走 ofList
        listSortable = chan || curSort != null;   // 2.23.11：这几个表也能排（按住连挪 + 挪到…）
        final boolean canSel = delSrc != null;
        final int selTotal = canSel ? countDel(delSrc) : 0;
        final Runnable[] footRender = new Runnable[1];
        footRender[0] = () -> {
            foot.removeAllViews();
            if (!selMode) {
                if (canSel && selTotal > 0) {
                    TextView sel = footBtn("选择", Theme.acc(), Theme.inner());
                    sel.setOnClickListener(v -> {
                        selMode = true;
                        selSet.clear();
                        syncSel();
                        footRender[0].run();
                    });
                    foot.addView(sel, footLp(0f));
                }
                if (twoAct) {
                    TextView b2 = footBtn(head2Label, Theme.acc(), Theme.inner());
                    b2.setOnClickListener(v -> head2Action.run());
                    foot.addView(b2, footLp(1f));
                    TextView b1 = footBtn(headLabel, 0xFFFFFFFF, C_BLUE);
                    b1.setTypeface(Typeface.DEFAULT_BOLD);
                    b1.setOnClickListener(v -> headAction.run());
                    foot.addView(b1, footLp(1f));
                }
                if (delSrc != null || chan || addAction != null) {
                    final Runnable add = addAction != null ? addAction : () -> newOfChannel(-1);
                    TextView a = footBtn(addLabel, 0xFFFFFFFF, C_BLUE);
                    a.setTypeface(Typeface.DEFAULT_BOLD);
                    a.setOnClickListener(v -> add.run());
                    foot.addView(a, footLp(twoAct ? 0f : 1f));
                }
            } else {
                final boolean full = selTotal > 0 && selSet.size() >= selTotal;
                TextView all = footBtn(full ? "清空" : "全选", Theme.acc(), Theme.inner());
                all.setOnClickListener(v -> {
                    boolean f2 = selTotal > 0 && selSet.size() >= selTotal;
                    selSet.clear();
                    if (!f2) for (int i = 0; i < delSrc.size(); i++) if (delSrc.get(i) != null) selSet.add(i);
                    syncSel();
                    footRender[0].run();
                });
                foot.addView(all, footLp(0f));
                TextView del = footBtn("删除选中 " + selSet.size(), 0xFFFFFFFF,
                        selSet.isEmpty() ? Theme.grey() : C_RED);
                del.setOnClickListener(v -> {
                    if (selSet.isEmpty()) return;
                    selPicked.clear();
                    selPicked.addAll(selSet);
                    selMode = false;
                    selSet.clear();
                    syncSel();
                    footRender[0].run();
                    if (bulkDel != null) {
                        bulkDel.run();
                    } else if (delSrc != null) {
                        for (int i : selPicked)
                            if (i < delSrc.size() && delSrc.get(i) != null) delSrc.get(i).run();
                    }
                });
                foot.addView(del, footLp(1f));
                TextView cancel = footBtn("取消", Theme.sub(), Theme.inner());
                cancel.setOnClickListener(v -> {
                    selMode = false;
                    selSet.clear();
                    syncSel();
                    footRender[0].run();
                });
                foot.addView(cancel, footLp(0f));
            }
        };
        listFootRefresh = footRender[0];
        footRender[0].run();
        // 2.20.98：接收组 / DTMF / 区域这些表没有「新增」也没有多选，底栏就是一条空白带 —— 直接收掉
        if (foot.getChildCount() == 0) {
            hair.setVisibility(View.GONE);
            foot.setVisibility(View.GONE);
        }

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

    // ---- 2.20.95：列表页底部固定栏 + 多选 -------------------------------------------------

    /** 多选状态：selMode 一开，行首露圆点、点行就是勾/取消，行尾「✕」先收起。 */
    boolean selMode;
    final java.util.LinkedHashSet<Integer> selSet = new java.util.LinkedHashSet<>();
    final java.util.HashMap<Integer, TextView> selDot = new java.util.HashMap<>();
    final java.util.HashMap<Integer, android.view.View> selBox = new java.util.HashMap<>();
    final java.util.HashMap<Integer, android.view.View> selX = new java.util.HashMap<>();
    /** 批量删之前把选中的**行号**抄一份，页面重开后 selSet 清零也不影响调用方取。 */
    final java.util.List<Integer> selPicked = new java.util.ArrayList<>();
    Runnable listFootRefresh;

    // ---- 2.23.0：列表里长按一条 → 行下插一条「选择 / 删除这条 / 完成」 ----------------------
    /** 行挂在哪个容器里（chChunk / ctChunk 画的那个 list）。 */
    LinearLayout listHost;
    /** 2.23.10：当前这页是不是信道表（只有它排序有意义）。 */
    boolean listIsChan;
    boolean listSortable;
    /** 跟行号一一对应的删除动作（空槽 / 读歪的行是 null，就没有删除）。 */
    final java.util.List<Runnable> listDels = new java.util.ArrayList<>();
    /** 只给「长按一条」用、不进底栏多选的那几页（接收组 / DTMF / 区域）在这里塞一次。 */
    java.util.List<Runnable> pageDels;
    /** 2.23.11：底栏那个「＋ 新增」按钮按页点名（接触组 / DTMF / 区域 各叫各的）。用过即清。 */
    String pageAddLabel;
    LinearLayout rowBar;
    /** 2.32.3：页头右上角那个小文字动作（动作位只够两个，第三个挂这儿）。 */
    String pageHeadExtra;
    Runnable pageHeadExtraRun;

    void rowBarGone() {
        if (rowBar != null) {
            ViewGroup gp = (ViewGroup) rowBar.getParent();
            if (gp != null) gp.removeView(rowBar);
            rowBar = null;
        }
    }

    /** 底栏按钮：一样的 40dp 高、14sp、圆角 12；主按钮白字蓝底，次按钮蓝字浅灰底。 */
    TextView footBtn(String label, int fg, int bg) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(fg);
        t.setBackground(round(bg, 12));
        t.setPadding(dp(14), dp(11), dp(14), dp(11));
        t.setSingleLine(true);
        return t;
    }

    LinearLayout.LayoutParams footLp(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                weight > 0 ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    static int countDel(java.util.List<Runnable> dels) {
        if (dels == null) return 0;
        int n = 0;
        for (Runnable r : dels) if (r != null) n++;
        return n;
    }

    /** 勾选态重新刷到已画出来的行上（没画到的行在画的时候自己读 selMode / selSet）。 */
    void syncSel() {
        for (java.util.Map.Entry<Integer, TextView> e : selDot.entrySet()) {
            int i = e.getKey();
            boolean on = selSet.contains(i);
            TextView d = e.getValue();
            d.setVisibility(selMode ? android.view.View.VISIBLE : android.view.View.GONE);
            d.setText(on ? "\u25CF" : "\u25CB");
            d.setTextColor(on ? C_BLUE : Theme.sub3());
        }
        for (java.util.Map.Entry<Integer, android.view.View> e : selX.entrySet())
            e.getValue().setVisibility(selMode ? android.view.View.GONE : android.view.View.VISIBLE);
        for (java.util.Map.Entry<Integer, android.view.View> e : selBox.entrySet())
            e.getValue().setBackgroundColor(selSet.contains(e.getKey()) ? C_BLUE_PALE : Theme.card());
    }

    /** 点一行：多选时勾/取消，平常还是进详情。 */
    void rowClick(int i, Runnable tap, boolean canSel) {
        if (selMode && canSel) {
            if (selSet.contains(i)) selSet.remove(i);
            else selSet.add(i);
            syncSel();
            if (listFootRefresh != null) listFootRefresh.run();
            return;
        }
        tap.run();
    }

    /** 联系人那种「一行一整句」的列表也按 80 条一批画，几百个联系人也不会卡。 */
    void ctChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 int[] from, TextView more) {        ctChunk(list, rows, taps, null, from, more);
    }

    /** 一行一整句的列表；dels 非空时行尾多一个红色 ✕（联系人删条目用）。 */
    void ctChunk(LinearLayout list, java.util.List<String[]> rows, java.util.List<Runnable> taps,
                 java.util.List<Runnable> dels, int[] from, TextView more) {
        dragBox = list;                 // 2.23.13：这几张表的行也归这个容器，长按拖动要认它
        ctDragBase = from[0];
        int end = Math.min(rows.size(), from[0] + 80);
        for (int i = from[0]; i < end; i++) {
            boolean zebra = i % 2 == 0;
            final Runnable tap = taps.get(i);
            Runnable del = (dels != null && i < dels.size()) ? dels.get(i) : null;
            if (list.getChildCount() > 0) list.addView(hairline());
            if (del == null) {
                LinearLayout only = new LinearLayout(this);
                only.setOrientation(LinearLayout.HORIZONTAL);
                only.setGravity(Gravity.CENTER_VERTICAL);
                only.setPadding(dp(14), dp(14), dp(8), dp(14));
                only.setBackgroundColor(Theme.card());
                TextView rt = text(rows.get(i)[0], Theme.txt(), 13);
                only.addView(rt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView ch = text("\u203a", Theme.sub3(), 15);
                ch.setGravity(Gravity.CENTER);
                // 2.23.13：行尾 ▲▼ 全去掉，排序只靠「按住一行举起再滑」
                only.addView(ch, new LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT));
                only.setTag(i);             // 2.23.13：行号，长按拖动按它认「哪条排第几」
                only.setOnClickListener(v -> tap.run());
                // 2.23.0：这几张表也有「删除这条」（长按出条），长按别交给系统文本识别
                final int oi = i;
                final View onlyV = only;
                // 2.23.14：子 TextView 不再抢长按（以前为了压文本识别抢过来，结果整行收不到长按）
                dgbArmRow(onlyV);
                only.setOnLongClickListener(v -> {
                    holdToDrag(onlyV);
                    return true;
                });
                list.addView(only, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                final Runnable delTap = del;
                final int idx = i;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(8), dp(14));
                row.setBackgroundColor(selSet.contains(i) ? C_BLUE_PALE : Theme.card());
                TextView dot = text(selSet.contains(i) ? "\u25CF" : "\u25CB",
                        selSet.contains(i) ? C_BLUE : Theme.sub3(), 14);
                dot.setGravity(Gravity.CENTER);
                dot.setPadding(0, 0, dp(6), 0);
                dot.setVisibility(selMode ? android.view.View.VISIBLE : android.view.View.GONE);
                row.addView(dot);
                selDot.put(i, dot);
                selBox.put(i, row);
                TextView t = text(rows.get(i)[0], Theme.txt(), 13);
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView x = text("\u203a", Theme.sub3(), 15);
                x.setGravity(Gravity.CENTER);
                x.setLayoutParams(new LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT));
                x.setVisibility(selMode ? android.view.View.GONE : android.view.View.VISIBLE);
                // 2.23.13：行尾 ▲▼ 全去掉，排序只靠「按住一行举起再滑」
                row.addView(x);
                selX.put(i, x);
                row.setTag(i);              // 2.23.13：行号，长按拖动按它认「哪条排第几」
                row.setOnClickListener(v -> rowClick(idx, tap, true));
                dgbArmRow(row);
                row.setOnLongClickListener(v -> {
                    holdToDrag(row);
                    return true;
                });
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
                + " · 点一行看详情", (pend > 0 || !chDelList.isEmpty()) ? Theme.acc() : Theme.sub2(), 11));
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

    /** 2.20.95：选中要删的行 → 对应的信道（空槽 / 读歪的行是 null，不会进多选）。 */
    java.util.List<OpenFw.Ch> chRowChs;
    /** 同上，联系人那页。 */
    java.util.List<Cps.Contact> ctRowCts;

    /** 按现在这份 ofList 现算信道表的行；主卡和列表页共用，删掉一条后两边都能就地重算。 */
    void chBuildRows(java.util.List<String[]> rows, java.util.List<Runnable> taps,
                     java.util.List<Runnable> dels) {
        chRowChs = new java.util.ArrayList<>();   // 2.20.95：跟 rows 一一对应，批量删要按行号取回那条 Ch
        // 2.22.1：空槽行先攒着，整表排完统一补到最后（用户要求：空槽行保留，但不许占序号 1 把排好的版面顶乱）
        java.util.List<String[]> gapRows = new java.util.ArrayList<>();
        java.util.List<Runnable> gapTaps = new java.util.ArrayList<>();
        int last = 0;
        int mxNo = 0;
        for (OpenFw.Ch c0 : ofList) if (c0.number > mxNo) mxNo = c0.number;
        // 2.23.11：空槽不再按物理空位号画 —— 那样末尾会冒出一个「1」，看着像第 1 条。
        // 只留一行「新建入口」，序号 = 现在最后一条的下一号，排序一变它跟着变。
        gapRows.add(new String[]{String.valueOf(Math.min(1024, mxNo + 1)),
                "（空槽 · 点这行新建）", "—", "—", "", "", "接在最后一条后面", ""});
        gapTaps.add(() -> newOfChannel(-1));
        for (final OpenFw.Ch c : ofList) {
            last = c.number;
            if (c.bad) {
                dels.add(null);
                chRowChs.add(null);
                rows.add(new String[]{String.valueOf(c.number), "（读歪了）", "—", "—", "", "", "点这行看怎么办", ""});
                taps.add(() -> say("第 " + c.number + " 号：位图说这一条在用，可读回来解不出频率（串口偶尔会掉一个包）。"
                        + "数据多半还在，点上面「① 读取信道表」再读一遍就行。"));
                continue;
            }
            String tone = c.rxTone.isEmpty() && c.txTone.isEmpty() ? "无"
                    : (c.rxTone.isEmpty() ? "\u2014" : c.rxTone) + "/"
                    + (c.txTone.isEmpty() ? "\u2014" : c.txTone);
            String extra = (OpenFw.digital(c.kind, c.mode) ? "CC" + c.colour + "/TS" + c.slot + " " : "")
                    + (c.wide ? "25k" : "12.5k") + (c.rxOnly ? " 只收" : "");
            // 2.20.94：呼号 / DMR ID 回到行里（原来只在详情里能看到，列表一排全是频率认不出是谁）
            String call = "";
            Cps.Contact cc = ctOf(c.contact);
            if (OpenFw.digital(c.kind, c.mode) && c.contact > 0) {
                call = cc == null || cc.name == null || cc.name.trim().isEmpty()
                        ? "#" + c.contact : cc.name.trim();
                if (cc != null && cc.id > 0) call = call + " · ID " + cc.id;
            }
            rows.add(new String[]{String.valueOf(c.number), nmText(c.name), mhz(c.rxHz), mhz(c.txHz),
                    tone, c.modeName(), c.dirty ? "待写" : extra, call});
            taps.add(() -> ofChannelDetail(c));
            dels.add(() -> confirmDeleteChannel(c));
            chRowChs.add(c);
        }
        // 2.22.1：空槽行固定排最后，序号还是它自己的空位号，但点着照样能新建
        for (int gi = 0; gi < gapRows.size(); gi++) {
            rows.add(gapRows.get(gi));
            taps.add(gapTaps.get(gi));
            dels.add(null);
            chRowChs.add(null);
        }
    }

    // ---------------------------------------------------------------- APRS 台站（2.20.94）

    /**
     * 字段照电脑写频工具那张 aprs.csv 的 16 列来（Number / Name / SSID / Path 1 / Path 2 /
     * Symbol Table / Symbol / Comment / TX Frequency / 300 Baud / Fixed Position / Latitude /
     * Longitude / QSY / Silent / Ambiguity），这样电脑上编好的台站导进来能一一对上，
     * 这里改完导出去的 zip 电脑那边也认。
     */
    String aprsTitle() {
        int n = aprsRows == null ? 0 : aprsRows.size();
        return "APRS 台站 · " + (n > 0 ? n + " 个" : "还没导入") + "  \u203A";
    }

    void refreshAprs() {
        runOnUiThread(this::cpBoxGone);
    }

    /** 「APRS 上报号」那格的提示：0 = 不用；有台站就把号列出来，省得回头去数第几个。 */
    String aprsHint() {
        if (aprsRows == null || aprsRows.isEmpty()) return "0 = 不用";
        StringBuilder b = new StringBuilder("0 = 不用　");
        for (int i = 0; i < aprsRows.size() && i < 4; i++) {
            String nm = cn(aprsRows.get(i), 1);
            b.append(i == 0 ? "" : " ").append(i + 1).append("=").append(nm.isEmpty() ? "?" : nm);
        }
        if (aprsRows.size() > 4) b.append(" …");
        return b.toString();
    }

    static String cn(String[] r, int i) {
        return r != null && i < r.length && r[i] != null ? r[i].trim() : "";
    }

    /** 布尔列：原表写 Yes/No 的就还写 Yes/No，写 1/0 的就还写 1/0，别自己换一套。 */
    static boolean ynOn(String v) {
        String t = v == null ? "" : v.trim();
        return t.equals("1") || t.equalsIgnoreCase("yes") || t.equalsIgnoreCase("y")
                || t.equalsIgnoreCase("true") || t.equals("是");
    }

    static String ynKeep(String old, boolean on) {
        String t = old == null ? "" : old.trim();
        if (t.equalsIgnoreCase("yes") || t.equalsIgnoreCase("no"))
            return on ? "Yes" : "No";
        return on ? "1" : "0";
    }

    void openAprsPage() {
        if (aprsRows == null) aprsRows = new java.util.ArrayList<>();
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        for (int i = 0; i < aprsRows.size(); i++) {
            final int idx = i;
            String[] r = aprsRows.get(i);
            String nm = cn(r, 1);
            if (nm.isEmpty()) nm = "（未命名）";
            String ssid = cn(r, 2);
            StringBuilder b = new StringBuilder((i + 1) + ". " + nm
                    + (ssid.isEmpty() || ssid.equals("0") ? "" : "-" + ssid));
            String fq = cn(r, 8);
            if (!fq.isEmpty()) b.append("\u3000").append(fq).append(" MHz");
            String p1 = cn(r, 3), p2 = cn(r, 4);
            if (!p1.isEmpty() || !p2.isEmpty())
                b.append("\u3000").append(p1).append(p1.isEmpty() || p2.isEmpty() ? "" : ",").append(p2);
            String cm = cn(r, 7);
            if (!cm.isEmpty()) b.append("\u3000").append(cm);
            rows.add(new String[]{b.toString()});
            taps.add(() -> editAprs(idx));
            dels.add(() -> {
                aprsRows.remove(idx);
                refreshAprs();
                openAprsPage();
            });
        }
        String sub = aprsRows.isEmpty()
                ? "8 个槽 · 码表 EEPROM 0x1588 起"
                : "点一个改，✕ 删掉 · 导出时写回 aprs.csv";
        // 2.20.97：空表把用法写在列表正中间，标题栏只留标题 / 条数 / 两个动作
        pageEmptyHint = aprsRows.isEmpty()
                ? "还没有台站\n\n插上写频线点「读电台」，或用「读电脑包」导入 aprs.csv"
                : null;
        // 2.20.95：多选批量删（台站只在 App 里，删了就是删了，导出时不再写这一条）
        final Runnable bulk = () -> {
            java.util.List<String[]> drop = new java.util.ArrayList<>();
            for (int i : selPicked) if (i >= 0 && i < aprsRows.size()) drop.add(aprsRows.get(i));
            aprsRows.removeAll(drop);
            for (int i = 0; i < aprsRows.size(); i++) {
                String[] r = aprsRows.get(i);
                if (r.length > 0) r[0] = String.valueOf(i + 1);
            }
            say("删掉 " + drop.size() + " 个台站");
            refreshAprs();
            openAprsPage();
        };
        // 2.32.3：底栏改成「读电台 / 写回电台」并排（读写同款），「读电脑包」挂页头右上角
        pageHeadExtra = "读电脑包";
        pageHeadExtraRun = this::aprsPick;
        openListPage("APRS 台站", sub, rows, taps, dels, false,
                () -> editAprs(-1), null, bulk, "写回电台", this::aprsWriteRadio, "读电台", this::aprsReadRadio);
    }

    /**
     * 2.20.96：「读电台」—— APRS 台站不在信道那一片里，它是码表 EEPROM 区 0x1588 起的 8 条配置，
     * 每条 64 字节（OpenDMR services/codeplug.c 的 ADDR_APRS_CONFIGS 与 codeplug_aprs_config_t）。
     * 读法跟「写回码表」一样：readCp 先认区 2 镜像，没有再按区 1 + 探出来的基址，512 字节一口气读完。
     */
    void aprsReadRadio() {
        Port p = port != null ? port : cable();
        if (p == null) {
            say("APRS 台站要从电台里读，得先插写频线、允许 USB。");
            runOnUiThread(() -> lockEnd("写频线没连上", "台站一个都没变",
                    "台站存在码表的 EEPROM 区（0x1588 起，8 条 × 64 字节），"
                            + "这条地址得连上电台才读得到。\n\n"
                            + "插上写频线、电台正常开机，再来点一次「读电台」。", false, null));
            return;
        }
        bgLine("读 APRS 台站", () -> {
            try {
                DebugLink dl = new DebugLink(p, 4000);
                cpArea = 0;   // 让它自己认：区 2 镜像优先，没有再按区 1 + 基址
                byte[] b = readCp(dl, OpenFw.APRS_OFF, OpenFw.APRS_MAX * OpenFw.APRS_SIZE);
                final java.util.List<String[]> got = OpenFw.parseAprs(b);
                say("APRS 那 512 字节读完，认出 " + got.size() + " 条配置");
                if (got.isEmpty()) {
                    runOnUiThread(() -> lockEnd("这台电台里没有 APRS 台站", "台站一个都没变",
                            "8 个槽都是空的（名字首字节是 FF，或版本号不是 0x4152 / 0x4153）。\n\n"
                                    + "意思是这台还没在电脑写频工具里存过台站：先用它写一次，"
                                    + "回来这里就能读；也可以直接点「读电脑包」导入 aprs.csv。", false, null));
                    return;
                }
                aprsRows = got;
                refreshAprs();
                runOnUiThread(() -> {
                    textSheet("读电台读回 " + got.size() + " 个台站",
                            "读的是码表 EEPROM 区 0x1588 起的那 8 条 APRS 配置（每条 64 字节），"
                                    + "信道 / 联系人 / 区域 / 接收组一个都没碰。\n\n"
                                    + "台站现在只在 App 里：信道的「APRS 上报号」能选到它们，"
                                    + "导出码表包时一起写回 aprs.csv。");
                    openAprsPage();
                });
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                say("读 APRS 台站出错：" + why);
                runOnUiThread(() -> lockEnd("APRS 台站没读下来", "台站一个都没变",
                        "原因：" + why + "\n\n这条地址跟信道表同一条通道："
                                + "先在信道页点一次「读电台」把线认上，再回来点「读电台」。", false, null));
            }
        });
    }

    /**
     * 2.32.3：把 App 里这 8 个槽写回电台 —— 码表 EEPROM 区 0x1588 起一块 512 字节。
     * 整表重算：前面有几条就写几条，后面的槽一律擦成 FF（删台站是真删）。
     * 写之前先把现状读一遍当保底，写完回读整块再解一遍，条数和名字都对上才算成。
     */
    void aprsWriteRadio() {
        Port p = port != null ? port : cable();
        if (p == null) {
            say("写 APRS 台站要连电台：插写频线、允许 USB，再来一次。");
            runOnUiThread(() -> lockEnd("写频线没连上", "台站一个都没变",
                    "台站存在码表的 EEPROM 区（0x1588 起，8 条 × 64 字节），这条地址得连上电台才写得进去。\n\n"
                            + "插上写频线、电台正常开机，再来点一次「写回电台」。", false, null));
            return;
        }
        final java.util.List<String[]> rows = aprsRows == null
                ? new java.util.ArrayList<>() : new java.util.ArrayList<>(aprsRows);
        if (rows.size() > OpenFw.APRS_MAX) {
            runOnUiThread(() -> toastLong("台站最多 8 条，先删到 8 条以内再写"));
            return;
        }
        bgLine("写回 APRS 台站", () -> {
            try {
                DebugLink dl = new DebugLink(p, 4000);
                cpArea = 0;   // 和读一样：区 2 镜像优先，没有再按区 1 + 探出来的基址
                int len = OpenFw.APRS_MAX * OpenFw.APRS_SIZE;
                say("先把电台里现在的 APRS 块读一遍（" + len + " 字节）……");
                byte[] old = readCp(dl, OpenFw.APRS_OFF, len);
                if (old == null || old.length < len) throw new FlashError("现状那 512 字节没读全，不敢动");
                String snap = save("写回前_APRS_" + stamp() + ".bin", old);
                say("保底存到：" + snap);
                int base = cpArea == 1 ? 0 : cpBaseOf(dl);
                byte[] block = OpenFw.encodeAprsAll(old, rows);
                say("按 App 里这 " + rows.size() + " 条重编这一块，写到 0x"
                        + Integer.toHexString(base + OpenFw.APRS_OFF) + "……");
                Cps.writeRecord(p, base + OpenFw.APRS_OFF, block);
                cpArea = 0;
                byte[] back = readCp(dl, OpenFw.APRS_OFF, len);
                java.util.List<String[]> chk = OpenFw.parseAprs(back);
                String why = "写完回读解出 " + chk.size() + " 条";
                for (int i = 0; i < Math.min(chk.size(), rows.size()); i++) {
                    String want = OpenFw.cnv(rows.get(i), 1), got = OpenFw.cnv(chk.get(i), 1);
                    if (!want.equals(got)) { why = "第 " + (i + 1) + " 条名字对不上：" + want + " / " + got; break; }
                }
                if (chk.size() != rows.size() && rows.size() > 0 && chk.isEmpty()) {
                    throw new FlashError(why);
                }
                final String done = why;
                say("APRS 写回完成：" + done);
                runOnUiThread(() -> {
                    toastLong("写回完成，回读 " + chk.size() + " 条");
                    textSheet("写回电台完成", "写的是码表 EEPROM 区 0x1588 起那 8 条 APRS 配置（每条 64 字节）：\n\n"
                            + "· App 里 " + rows.size() + " 条，回读解出 " + chk.size() + " 条\n"
                            + "· " + done + "\n"
                            + "· 写前那份现状存在「我的备份」里（写回前_APRS_…）\n\n"
                            + "信道 / 联系人 / 区域 / 接收组一个都没碰。");
                    openAprsPage();
                });
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                say("写回 APRS 出错：" + why);
                runOnUiThread(() -> lockEnd("APRS 没写进去", "台站一个都没变",
                        "原因：" + why + "\n\n这条地址跟信道表同一条通道：先在信道页点一次「读电台」把线认上，"
                                + "再回来点「写回电台」。", false, null));
            }
        });
    }

    static final int REQ_APRS_ZIP = 1009;

    /** APRS 的读取入口：只从电脑写频包里挑 aprs.csv，不动信道 / 联系人 / 区域。 */
    void aprsPick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(Intent.createChooser(i, "选电脑写频包 .zip"), REQ_APRS_ZIP);
    }

    void aprsImport(final Uri u) {
        bgLine("读 aprs.csv", () -> {
            byte[] b;
            try {
                b = readBytes(u, 8 * 1024 * 1024);
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                runOnUiThread(() -> lockEnd("这个文件打不开", "台站一个都没变",
                        "原因：" + why + "\n\n从「文件管理 / 下载」里选电脑导出的那个 zip。", false, null));
                return;
            }
            if (!(b.length > 4 && b[0] == 'P' && b[1] == 'K')) {
                runOnUiThread(() -> lockEnd("这个不是 zip 包", "台站一个都没变",
                        "这里要的是电脑写频工具导出的那个 zip（里面有 aprs.csv）。\n"
                                + "旧版 App 存的 .dm32p 是信道包，不带台站。", false, null));
                return;
            }
            try {
                java.util.Map<String, String> files = CodeplugCsv.readZip(new java.io.ByteArrayInputStream(b));
                String csv = files.get("aprs.csv");
                if (csv == null || csv.trim().isEmpty()) {
                    runOnUiThread(() -> lockEnd("这个包里没有 aprs.csv", "台站一个都没变",
                            "电脑那边导出时要勾上 APRS 台站（aprs.csv）。\n"
                                    + "包里现在这几份：" + files.keySet(), false, null));
                    return;
                }
                java.util.List<String[]> got = CodeplugCsv.parseAprs(csv);
                if (got.isEmpty()) {
                    runOnUiThread(() -> lockEnd("aprs.csv 里只有表头", "台站一个都没变",
                            "电脑那边这张表是空的：先在网页写频工具里编好台站，再导出一次。", false, null));
                    return;
                }
                aprsRows = got;
                refreshAprs();
                say("APRS 台站读到 " + got.size() + " 个");
                runOnUiThread(() -> {
                    textSheet("接上了 " + got.size() + " 个台站",
                            "只读了 aprs.csv，信道 / 联系人 / 区域 / 接收组一个都没碰。\n\n"
                                    + "这些台站现在只在 App 里：信道的「APRS 上报号」能选到它们，"
                                    + "导出码表包时一起写回 aprs.csv。");
                    openAprsPage();
                });
            } catch (Throwable t) {
                final String why = t.getMessage() == null ? t.toString() : t.getMessage();
                runOnUiThread(() -> lockEnd("aprs.csv 读不了", "台站一个都没变",
                        "原因：" + why + "\n\n拿电脑上刚导出的那个 zip 再试一次。", false, null));
            }
        });
    }

    void editAprs(final int idx) {
        if (aprsRows == null) aprsRows = new java.util.ArrayList<>();
        final boolean neu = idx < 0 || idx >= aprsRows.size();
        final String[] r = neu ? new String[CodeplugCsv.APRS_HEAD.length] : aprsRows.get(idx);
        Form f = new Form(this);
        Form.Group g1 = f.group("台站");
        final EditText nm = g1.text("名称", cn(r, 1), "呼号，例如 BD7MSL");
        final EditText ssid = g1.num("SSID", cn(r, 2), "0 = 不带");
        Form.Group g2 = f.group("路径 / 符号");
        final EditText p1 = g2.text("Path 1", cn(r, 3), "WIDE1-1");
        final EditText p2 = g2.text("Path 2", cn(r, 4), "WIDE2-1");
        final EditText stb = g2.text("Symbol Table", cn(r, 5), "/");
        final EditText sym = g2.text("Symbol", cn(r, 6), ">");
        Form.Group g3 = f.group("发射 / 位置");
        final EditText fq = g3.text("发射频率 (MHz)", cn(r, 8), "144.640");
        final CheckBox b300 = g3.check("300 Baud", ynOn(cn(r, 9)));
        final CheckBox fixed = g3.check("固定位置（不随 GPS 变）", ynOn(cn(r, 10)));
        final EditText lat = g3.text("纬度", cn(r, 11), "22.1234");
        final EditText lon = g3.text("经度", cn(r, 12), "113.1234");
        Form.Group g4 = f.group("其它");
        final EditText cm = g4.text("Comment", cn(r, 7), "备注");
        final CheckBox qsy = g4.check("QSY", ynOn(cn(r, 13)));
        final CheckBox silent = g4.check("Silent", ynOn(cn(r, 14)));
        final EditText amb = g4.num("Ambiguity", cn(r, 15), "0 = 不模糊");

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.addView(f.view(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AlertDialog dlg = themed()
                .setTitle(neu ? "新增 APRS 台站" : "APRS 台站 · " + cn(r, 1))
                .setView(scroll(shell))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = nm.getText().toString().trim();
            if (name.isEmpty()) { say("名称（呼号）要填"); return; }
            String[] w = new String[CodeplugCsv.APRS_HEAD.length];
            for (int i = 0; i < w.length; i++)
                w[i] = i < r.length && r[i] != null ? r[i] : "";
            w[0] = String.valueOf(neu ? aprsRows.size() + 1 : idx + 1);
            w[1] = name;
            w[2] = ssid.getText().toString().trim();
            w[3] = p1.getText().toString().trim();
            w[4] = p2.getText().toString().trim();
            w[5] = stb.getText().toString().trim();
            w[6] = sym.getText().toString().trim();
            w[7] = cm.getText().toString().trim();
            w[8] = fq.getText().toString().trim();
            w[9] = ynKeep(cn(r, 9), b300.isChecked());
            w[10] = ynKeep(cn(r, 10), fixed.isChecked());
            w[11] = lat.getText().toString().trim();
            w[12] = lon.getText().toString().trim();
            w[13] = ynKeep(cn(r, 13), qsy.isChecked());
            w[14] = ynKeep(cn(r, 14), silent.isChecked());
            w[15] = amb.getText().toString().trim();
            if (neu) aprsRows.add(w); else aprsRows.set(idx, w);
            dlg.dismiss();
            refreshAprs();
            openAprsPage();      // 回到列表，能立刻看见刚改的那条
        }));
        dlg.show();
    }

    /** 标记删掉一条之后重开列表页：行按现在这份表重算，滚动位置沿用关页时记下的那个。 */
    void openChListPage() {
        if (ofList == null || ofList.isEmpty()) { renderChannels(); return; }
        if (pendingSort) { dragCommitOrder(); return; }   // 2.23.1：拖完没等到松手也要落盘
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        java.util.List<Runnable> taps = new java.util.ArrayList<>();
        java.util.List<Runnable> dels = new java.util.ArrayList<>();
        chBuildRows(rows, taps, dels);
        int empties = 0;
        for (String[] f : rows) if (f[1] != null && f[1].startsWith("（空槽")) empties++;
        // 2.22.1：副标题只留一行（原来「…点一行看详情 · 待删 1 条」会折成两行把页面顶下去）
        String sub = chDelList.isEmpty() ? "按住一行往上/下拖·松手才落位"
                : "待删 " + chDelList.size() + " 条\u00b7写入才真删";
        if (cacheAt > 0 && chDelList.isEmpty()) {
            sub = new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US)
                    .format(new java.util.Date(cacheAt)) + " 读的 \u00b7 " + sub;
        }
        // 2.20.95：多选批量删 —— 一次把它们都记成待删，最后还是点「写入电台」才真动电台
        final Runnable bulk = () -> {
            java.util.List<OpenFw.Ch> pick = new java.util.ArrayList<>();
            if (chRowChs != null) for (int i : selPicked)
                if (i >= 0 && i < chRowChs.size() && chRowChs.get(i) != null) pick.add(chRowChs.get(i));
            if (!pick.isEmpty()) stageDeleteChannels(pick);
        };
        openListPage("信道表", sub, rows, taps, dels, true, null, null, bulk, "重读", this::rereadChNow);
        if (jumpChEnd && pageOverlay != null) {
            jumpChEnd = false;
            final ScrollView sv = findSV(pageOverlay);
            if (sv != null) sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        }
    }

    /** 批量标记待删：跟单条一样，只动 App 里的表，电台等 ② 写入电台。 */
    void stageDeleteChannels(java.util.List<OpenFw.Ch> cs) {
        if (cs.isEmpty()) return;
        for (OpenFw.Ch c : cs) {
            if (ofList != null) ofList.remove(c);
            chDelList.add(c);
        }
        say("记下待删 " + cs.size() + " 条，点 ② 写入电台 才真删。");
        toastLong("已记下待删 " + cs.size() + " 条（点 ② 写入电台 才真删）");
        renderChannels();
        saveCacheSoon();
        if (pageOverlay != null) openChListPage();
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
                    doReadChannels(ASIDE_QUIET);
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
        ctRowCts = new java.util.ArrayList<>();   // 2.20.95：批量删按行号取回这个人
        for (final Cps.Contact c : ctList) {
            rows.add(new String[]{(c.index + 1) + ". " + c.name + "\u3000" + c.id + "\u3000"
                    + c.typeName() + " " + c.tsText()});
            taps.add(() -> contactDetail(c));
            dels.add(() -> confirmDeleteContact(c));
            ctRowCts.add(c);
        }
        // 2.20.95：多选批量删（联系人删了就是真写电台，所以先一次问清，再一条条删）
        final Runnable bulk = () -> {
            java.util.List<Cps.Contact> pick = new java.util.ArrayList<>();
            if (ctRowCts != null) for (int i : selPicked)
                if (i >= 0 && i < ctRowCts.size() && ctRowCts.get(i) != null) pick.add(ctRowCts.get(i));
            if (!pick.isEmpty()) deleteContactsBatch(pick);
        };
        pageAddLabel = "＋ 新增联系人";
        pageSort = ctSort();
        openListPage("联系人表", "点一个人看详情", rows, taps, dels, false,
                this::newContact, null, bulk, "重读", this::rereadCtNow);
    }

    /** 批量删联系人：先挡掉「还在接收组里」的，再问一次，然后一条条备份 + 清空 + 回读。 */
    void deleteContactsBatch(final java.util.List<Cps.Contact> cs) {
        if (rlList == null) {
            say("还没读过接收组，先读一遍再批量删。");
            textSheet("先读一次接收组", "删联系人之前要先确认没有哪个接收组还在用这些人。\n\n"
                    + "回信道页点「读电台 · 五张表一次读完」，再回来选。");
            return;
        }
        java.util.List<Cps.Contact> ok = new java.util.ArrayList<>();
        java.util.List<String> blocked = new java.util.ArrayList<>();
        for (Cps.Contact c : cs) {
            String why = null;
            for (Cps.RxList l : rlList)
                for (int no : l.contacts)
                    if (no == c.index + 1) {
                        String ln = (l.name == null || l.name.trim().isEmpty()) ? ("第 " + (l.index + 1) + " 组") : l.name;
                        why = "第 " + (c.index + 1) + " 号还在接收组「" + ln + "」里";
                    }
            if (why == null) ok.add(c); else blocked.add(why);
        }
        if (ok.isEmpty()) {
            say("一个都没删：" + blocked);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < blocked.size() && i < 4; i++)
                sb.append(i == 0 ? "" : "\n").append(blocked.get(i));
            if (blocked.size() > 4) sb.append("\n…");
            textSheet("这 " + cs.size() + " 个都还在接收组里", sb.toString());
            return;
        }
        final java.util.List<Cps.Contact> todo = ok;
        String extra = blocked.isEmpty() ? "" : "\n\n还有 " + blocked.size() + " 个在接收组里，这次先跳过。";
        themed().setTitle("删掉这 " + todo.size() + " 个？")
                .setMessage("选中的 " + cs.size() + " 个里，有 " + todo.size() + " 个能删。"
                        + "\n\n删了就是把这几格清成空槽（整条 0xFF、号码清 0，跟电台自己删一样），"
                        + "而且**直接写电台**，不是先标记。每删一个之前都把那一格所在的 4 KB 扇区存到 下载/DM32。" + extra)
                .setNegativeButton("不删", null)
                .setPositiveButton("删掉", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    int done = 0;
                    for (Cps.Contact c : todo) {
                        try {
                            if (!saveSector(p, c.addr)) break;
                            Cps.deleteContactRecord(p, c);
                            if (ctList != null) ctList.remove(c);
                            done++;
                            busyStep("正在删联系人 " + done + "/" + todo.size() + "……");
                        } catch (FlashError e) {
                            say("删到第 " + (c.index + 1) + " 号失败：" + e.getMessage());
                            break;
                        } catch (Throwable t) {
                            say("删到第 " + (c.index + 1) + " 号出错：" + t);
                            break;
                        }
                    }
                    say("删掉 " + done + " 个联系人（回读确认整条 0xFF）");
                    saveCacheSoon();
                    showContacts();
                    runOnUiThread(() -> { if (pageOverlay != null) openContactsPage(); });
                    wrapUpRadio();
                }))
                .show();
    }

    void showContacts() {
        runOnUiThread(() -> {
            refreshMbLabels();
            if (ctBox == null) { cpBoxGone(); return; }
            ctBox.removeAllViews();
            if (ctList == null) return;
            ctBox.addView(text("共 " + ctList.size() + " 个（点一个看详情，✕ 删掉）", Theme.sub2(), 11));
            final java.util.List<String[]> rows = new java.util.ArrayList<>();
            final java.util.List<Runnable> taps = new java.util.ArrayList<>();
            final java.util.List<Runnable> dels = new java.util.ArrayList<>();
            for (final Cps.Contact c : ctList) {
                rows.add(new String[]{(c.index + 1) + ". " + c.name + "　" + c.id + "　"
                        + c.typeName() + " " + c.tsText()});
                taps.add(() -> contactDetail(c));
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
            refreshNameFixRow();
        });
    }

    /** 名字编码：自动 / 手选 GB / 手选 UTF-8。手选只影响这一轮读写，存在本地。 */
    void pickNameKind() {
        new AlertDialog.Builder(this)
                .setTitle("名字按哪种编码读写")
                .setMessage("按这一家的仓库定，整台电台统一一种（信道、联系人、接收组、区域、DTMF 一样）：\n"
                        + "· OpenDMR：名字 16 字节 GB2312\n"
                        + "· WaveX：GB2312，和原厂 CPS 写的一样\n"
                        + "· RadioFoundry / HK6B / NXDN-P25 / DM32Mayhem / 中文优化版：UTF-8\n"
                        + "· 原厂：GB2312\n\n"
                        + "现在：" + Text.nameKindText() + "（" + nameCodecShort() + "）"
                        + (nameKindPick == 2 ? "　自动" : "　你手选的") + "\n"
                        + nameCodecNote() + "\n\n"
                        + "手切只给一种情况留口子：刷的是别人改过的中文版，名字表里另有写法。"
                        + "切成另一种再点「重写名字」，16 字节一个字不多写，改错还能切回来。")
                .setPositiveButton("自动", (d, w) -> setNameKindPick(2))
                .setNegativeButton("GB2312", (d, w) -> setNameKindPick(0))
                .setNeutralButton("UTF-8", (d, w) -> setNameKindPick(1))
                .show();
    }

    void setNameKindPick(int k) {
        nameKindPick = k;
        nameCodecFollow();
        saveKind();
        say("名字编码：" + Text.nameKindText() + (k == 2 ? "（自动判）" : "（手选）"));
        refreshNameFixRow();
        showContacts();
        toastLong("名字编码现在按 " + Text.nameKindText() + " 读写"
                + (pendingNameFixes() > 0 ? "；有 " + pendingNameFixes() + " 条可以点下面那行重写" : ""));
    }

    /** 四张表里名字编码和这台固件不一致的条数（联系人 / 区域 / 接收组 / DTMF 一起算）。 */
    int pendingNameFixes() {
        int n = 0;
        if (ctList != null) for (Cps.Contact c : ctList) if (c.recode) n++;
        if (znList != null) for (Cps.Zone z : znList) if (z.recode) n++;
        if (rlList != null) for (Cps.RxList l : rlList) if (l.recode) n++;
        if (dtList != null) for (Cps.Dtmf d : dtList) if (d.recode) n++;
        return n;
    }

    /** 「名字编码」那一行：没有要改的就不占地方；有就一行入口，点开才写。 */
    void refreshNameFixRow() {
        runOnUiThread(() -> {
            if (nfBox == null) return;
            nfBox.removeAllViews();
            // 2.31.0：编码这件事给一个能自己改的口子 —— 自动判错了（中文改版存另一套编码），
            // 手动切一下再「重写名字」，一屏乱码一条命令就修回来。
            final String how = nameKindPick == 2 ? nameCodecShort() : (nameKindPick == 1 ? "手选 UTF-8" : "手选 GB");
            final String hint = nameCodecHint();
            addRowRed(nfBox, "名字编码 · " + Text.nameKindText() + "（" + how + "）"
                            + (hint.isEmpty() ? "" : "　" + hint) + "　点这里换",
                    this::pickNameKind);
            final int n = pendingNameFixes();
            if (n > 0) {
                addRowRed(nfBox, "名字编码 · " + n + " 条要改成 " + Text.nameKindText() + "（写电台）",
                        this::rewriteNamesOnRadio);
            }
            final int m = longNames().size();
            if (m > 0) {
                addRowRed(nfBox, "名字太长 · " + m + " 条装不下（这族名字只有 16 字节，"
                        + (Text.nameKind() == Text.NAME_UTF8 ? "UTF-8 最多 5 个汉字" : "GB 最多 8 个汉字") + "）",
                        this::showLongNames);
            }
        });
    }

    /**
     * 名字放进 16 字节装不下的那几条（信道 / 联系人 / 区域 / 接收组 / DTMF 一起算）。
     * 写进电台时会被裁掉尾巴，所以先摆出来让人自己决定改不改。
     */
    java.util.List<String> longNames() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (ofList != null) for (OpenFw.Ch c : ofList) nameTooLong(out, "信道", c.name);
        if (ctList != null) for (Cps.Contact c : ctList) nameTooLong(out, "联系人", c.name);
        if (znList != null) for (Cps.Zone z : znList) nameTooLong(out, "区域", z.name);
        if (rlList != null) for (Cps.RxList l : rlList) nameTooLong(out, "接收组", l.name);
        if (dtList != null) for (Cps.Dtmf d : dtList) nameTooLong(out, "DTMF", d.name);
        return out;
    }

    void nameTooLong(java.util.List<String> out, String what, String name) {
        if (name == null || name.isEmpty()) return;
        int n = Text.encodeName(name).length;
        if (n > 16) out.add(what + " · " + name + "（" + n + " 字节）");
    }

    /** 点「名字太长」那一行：把装不下的逐条列出来，说清会怎么被裁。 */
    void showLongNames() {
        java.util.List<String> bad = longNames();
        if (bad.isEmpty()) { say("名字都装得下，没有要改的。"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append("这族固件名字只有 16 字节：UTF-8 一个汉字 3 字节 → 最多 5 个汉字；")
          .append("GB 一个汉字 2 字节 → 最多 8 个汉字。\n")
          .append("下面这些写进电台时尾巴会被整字裁掉（不会切半个字，也不会写坏别的字段）：\n\n");
        int shown = 0;
        for (String s : bad) {
            if (shown >= 12) { sb.append("…… 还有 ").append(bad.size() - shown).append(" 条\n"); break; }
            sb.append("· ").append(s).append('\n');
            shown++;
        }
        sb.append("\n改法：在对应的列表里点那一行改名字，缩到装得下再写。");
        new AlertDialog.Builder(this)
                .setTitle("名字太长 · " + bad.size() + " 条")
                .setMessage(sb.toString())
                .setPositiveButton("知道了", null)
                .show();
    }

    /**
     * 2.32.2：把四张表里名字编码不一致的那几条，按「名字字符串 + 这台固件的编码」重编译后写回电台。
     * 没有弹窗、不打断写入流程，给「写入电台」当场带上用；返回改好的条数。
     * 每条写之前把它所在的 4 KB 扇区存一份，写完全扇区回读比对（Cps.writeRecord 内部就比对）。
     */
    int fixNamesOnRadio(Port p) {
        final java.util.List<Integer> addrs = new java.util.ArrayList<>();
        final java.util.List<byte[]> raws = new java.util.ArrayList<>();
        final java.util.List<String> names = new java.util.ArrayList<>();
        if (ctList != null) for (Cps.Contact c : ctList) if (c.recode) { addrs.add(c.addr); raws.add(c.raw); names.add(c.name); }
        if (znList != null) for (Cps.Zone z : znList) if (z.recode) { addrs.add(z.addr); raws.add(z.raw); names.add(z.name); }
        if (rlList != null) for (Cps.RxList l : rlList) if (l.recode) { addrs.add(l.addr); raws.add(l.raw); names.add(l.name); }
        if (dtList != null) for (Cps.Dtmf d : dtList) if (d.recode) { addrs.add(d.addr); raws.add(d.raw); names.add(d.name); }
        if (addrs.isEmpty()) return 0;
        int ok = 0, lastSector = -1;
        try {
            // 先把要写的记录编译好、涉及的扇区各备一份，再按扇区一次写完（2.32.4）
            for (int i = 0; i < addrs.size(); i++) {
                int addr = addrs.get(i);
                int sector = addr & ~0xFFF;
                if (sector != lastSector) {
                    if (!saveSector(p, addr)) return ok;
                    lastSector = sector;
                }
                byte[] rec = raws.get(i).clone();
                byte[] nm = Text.encodeNameFit(names.get(i), 16);
                for (int k = 0; k < 16; k++) rec[k] = k < nm.length ? nm[k] : (byte) 0xFF;
                raws.set(i, rec);
            }
            ok = Cps.writeRecords(p, addrs, raws);
        } catch (FlashError e) {
            say("名字重编译写到 " + ok + "/" + addrs.size() + " 条时出错：" + e.getMessage());
            return ok;
        }
        if (ctList != null) for (Cps.Contact c : ctList) c.recode = false;
        if (znList != null) for (Cps.Zone z : znList) z.recode = false;
        if (rlList != null) for (Cps.RxList l : rlList) l.recode = false;
        if (dtList != null) for (Cps.Dtmf d : dtList) d.recode = false;
        return ok;
    }

    /**
     * 把码表里名字编码不对的那几条统一改成这台固件要的编码（GB → UTF-8）。
     * 只动名字那 16 字节；每条写之前先存所在扇区，逐条回读比对。
     */
    void rewriteNamesOnRadio() {
        final java.util.List<Integer> addrs = new java.util.ArrayList<>();
        final java.util.List<byte[]> raws = new java.util.ArrayList<>();
        final java.util.List<String> names = new java.util.ArrayList<>();
        if (ctList != null) for (Cps.Contact c : ctList) if (c.recode) { addrs.add(c.addr); raws.add(c.raw); names.add(c.name); }
        if (znList != null) for (Cps.Zone z : znList) if (z.recode) { addrs.add(z.addr); raws.add(z.raw); names.add(z.name); }
        if (rlList != null) for (Cps.RxList l : rlList) if (l.recode) { addrs.add(l.addr); raws.add(l.raw); names.add(l.name); }
        if (dtList != null) for (Cps.Dtmf d : dtList) if (d.recode) { addrs.add(d.addr); raws.add(d.raw); names.add(d.name); }
        if (addrs.isEmpty()) { say("码表里的名字编码都对，没有要改的。"); return; }
        new AlertDialog.Builder(this)
                .setTitle("把 " + addrs.size() + " 条名字改成 " + Text.nameKindText() + "？")
                .setMessage("电台屏幕上这些名字现在是乱码（两种编码对不上）。\n"
                        + "这次统一按 " + Text.nameKindText() + " 重写这 " + addrs.size() + " 条。\n"
                        + "· 只改名字那 16 字节，号码 / 成员 / 频率一个字节不动；\n"
                        + "· 每条写之前先把所在的 4 KB 扇区存到「下载/DM32」，写坏了拿它回；\n"
                        + "· 写完逐条回读比对，对不上就停。")
                .setNegativeButton("先不改", null)
                .setPositiveButton("写回电台", (d, w) -> bgLine("读写电台", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    int ok = 0, lastSector = -1;
                    try {
                        for (int i = 0; i < addrs.size(); i++) {
                            int addr = addrs.get(i);
                            int sector = addr & ~0xFFF;
                            if (sector != lastSector) {
                                if (!saveSector(p, addr)) return;
                                lastSector = sector;
                            }
                            byte[] rec = raws.get(i).clone();
                            // 2.31.0：原来这里写死 encodeUtf8Fit —— 不管目标是哪一族都按 UTF-8 写，
                            // 于是往 OpenDMR（GB 那套）写名字时恰好把好好的中文写成乱码，
                            // 弹窗还说「改成 GB」。现在跟着这一轮的编码走（自动判 / 手动选）。
                            byte[] nm = Text.encodeNameFit(names.get(i), 16);
                            for (int k = 0; k < 16; k++) rec[k] = k < nm.length ? nm[k] : (byte) 0xFF;
                            raws.set(i, rec);
                        }
                        // 2.32.4：同一个扇区里几十条名字只读一次、只擦写一次
                        ok = Cps.writeRecords(p, addrs, raws);
                        if (ctList != null) for (Cps.Contact c : ctList) c.recode = false;
                        if (znList != null) for (Cps.Zone z : znList) z.recode = false;
                        if (rlList != null) for (Cps.RxList l : rlList) l.recode = false;
                        if (dtList != null) for (Cps.Dtmf dd : dtList) dd.recode = false;
                        say("名字编码改好了 " + ok + " 条（每条都回读比对过）。回电台翻一下联系人，屏幕应该是中文了。");
                        saveCacheSoon();
                        refreshNameFixRow();
                        showContacts();
                        wrapUpRadio();
                    } catch (FlashError e) {
                        say("改名字编码失败：" + e.getMessage() + "（改到 " + ok + "/" + addrs.size() + " 条，前面的已经生效）");
                        refreshNameFixRow();
                    }
                }))
                .show();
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
        refreshNameFixRow();
        runOnUiThread(() -> {
            refreshMbLabels();
            if (rlBox == null) { cpBoxGone(); return; }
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

    /** 联系人号 → 联系人记录（1 基，和信道的 TX Contact 同一个编号）。 */
    Cps.Contact ctOf(int no) {
        if (ctList == null || no <= 0) return null;
        for (Cps.Contact c : ctList) if (c.index + 1 == no) return c;
        return null;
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

    /** 接收组成员：一行一个，↑↓ 调先后，✕ 删掉。 */
    /** 挑信道之前必须有信道表：没读就先问一句，读完接着刚才那步（不让人对着没反应发呆）。 */
    /** 2.23.6：已经在问「要不要先读信道表」了。没有这道闸，newContact 会在 ofBase<=0 时自己套自己，
     *  ensureChTable → after → newContact → ensureChTable … 一路把栈撑爆（真机 StackOverflowError）。
     *  另外必须 ofBase > 0 才算「认出来了」：光有缓存的行没有基站地址，照样挑不了。 */
    boolean ensureChAsking;

    void ensureChTable(final Runnable after) {
        if (ofBase > 0 && ofList != null && !ofList.isEmpty()) { if (after != null) after.run(); return; }
        if (ensureChAsking) return;
        ensureChAsking = true;
        final boolean known = ofBase > 0;
        AlertDialog d = themed().setTitle(known ? "先把信道表读上来" : "还没认出固件")
                .setMessage(known
                        ? "还没读信道表，这里只能看到信道序号，挑不了名字。\n现在读一遍？大约 1 分钟，读完接着刚才那步。"
                        : "目前只有上次存的表，没认出这台电台的基址，写不进去。\n\n插上写频线，点「现在就读」把电台认一遍，读完接着刚才那步。")
                .setNegativeButton("先不读", null)
                .setPositiveButton("现在就读", (d2, w) -> bgLine("读信道", () -> {
                    Port p = port != null ? port : cable();
                    if (p == null) { noCable(); return; }
                    busyShow("正在读取信道表（" + famOf() + "）……");
                    doReadChannels();
                    releaseRadio();
                    runOnUiThread(() -> { if (after != null && ofBase > 0) after.run(); });
                }))
                .create();
        d.setOnDismissListener(x -> ensureChAsking = false);
        d.show();
        sizeDialog(d);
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

    /** 2.23.10：新建接收组 —— 先跟电台要一格空的，填完「写回电台」才真写。 */
    void newRxList() {
        if (ofBase <= 0) { say("先点「① 读取信道表」认出基站，再新建接收组。"); ensureChTable(this::newRxList); return; }
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                final int slot = Cps.rxListFreeSlot(p, ofBase);
                if (slot < 0) throw new FlashError("接收组 76 格全满，先删一个再新建。");
                final Cps.RxList l = new Cps.RxList();
                l.index = slot;
                l.addr = ofBase + Cps.LISTS + slot * Cps.LIST_SIZE;
                java.util.Arrays.fill(l.raw, (byte) 0xFF);
                l.name = "";
                l.contacts = new int[0];
                l.count = 1;
                say("用第 " + (slot + 1) + " 格，填完点「写回电台」。");
                runOnUiThread(() -> editRxList(l, "", new java.util.ArrayList<Integer>()));
            } catch (FlashError e) {
                say("找空接收组失败：" + e.getMessage());
            }
        });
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
                    if (rlList == null) rlList = new java.util.ArrayList<>();
                    if (!rlList.contains(l)) {
                        rlList.add(l);
                        java.util.Collections.sort(rlList, (a, b) -> Integer.compare(a.index, b.index));
                    }
                    runOnUiThread(() -> { if (pageOverlay != null) openRxPage(); });
                    saveCacheSoon();
                    showRxLists();
                    wrapUpRadio();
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
        refreshNameFixRow();
        refreshMbLabels();
        runOnUiThread(() -> {
            if (dtBox == null) { cpBoxGone(); return; }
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

    /** 2.23.10：新建 DTMF —— 找第一条空格，填名字和数码。 */
    void newDtmf() {
        if (ofBase <= 0) { say("先点「① 读取信道表」认出基站，再新建 DTMF。"); ensureChTable(this::newDtmf); return; }
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                final int slot = Cps.dtmfFreeSlot(p, ofBase);
                if (slot < 0) throw new FlashError("DTMF 63 格全满，先删一个再新建。");
                final Cps.Dtmf d = new Cps.Dtmf();
                d.index = slot;
                d.addr = ofBase + Cps.DTMF_BASE + slot * Cps.DTMF_SIZE;
                java.util.Arrays.fill(d.raw, (byte) 0xFF);
                say("用第 " + (slot + 1) + " 格，填完点「写回电台」。");
                runOnUiThread(() -> editDtmf(d));
            } catch (FlashError e) {
                say("找空 DTMF 失败：" + e.getMessage());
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
                    if (dtList == null) dtList = new java.util.ArrayList<>();
                    if (!dtList.contains(d)) {
                        dtList.add(d);
                        java.util.Collections.sort(dtList, (a, b) -> Integer.compare(a.index, b.index));
                    }
                    runOnUiThread(() -> { if (pageOverlay != null) openDtmfPage(); });
                    saveCacheSoon();
                    showDtmf();
                    wrapUpRadio();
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

    /** 2.23.10：新建区域 —— 找位图第一个 0 位，写的时候连位图一起置 1。 */
    void newZone() {
        if (ofBase <= 0) { say("先点「① 读取信道表」认出基站，再新建区域。"); ensureChTable(this::newZone); return; }
        bgLine("读写电台", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            if (chKind != 1 && chKind != 3) { say("先读一次信道表，确认固件族。"); return; }
            try {
                final int slot = Cps.zoneFreeSlot(p, ofBase);
                if (slot < 0) throw new FlashError("区域 68 格全满，先删一个再新建。");
                final Cps.Zone z = new Cps.Zone();
                z.index = slot;
                z.addr = ofBase + Cps.ZONE_DATA + slot * Cps.ZONE_RECORD;
                z.raw = new byte[Cps.ZONE_RECORD];
                java.util.Arrays.fill(z.raw, (byte) 0xFF);
                z.channels = new int[0];
                z.name = "";
                z.isNew = true;
                say("用第 " + (slot + 1) + " 格，填完点「写回电台」。");
                runOnUiThread(() -> editZone(z, "", new java.util.ArrayList<Integer>()));
            } catch (FlashError e) {
                say("找空区域失败：" + e.getMessage());
            }
        });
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
                    if (z.isNew) Cps.addZone(p, ofBase, z); else Cps.writeZone(p, z);
                    z.isNew = false;
                    say("写入并回读通过：区 " + (z.index + 1) + " " + z.name + " " + z.channels.length + " 条");
                    if (znList == null) znList = new java.util.ArrayList<>();
                    if (!znList.contains(z)) {
                        znList.add(z);
                        java.util.Collections.sort(znList, (a, b) -> Integer.compare(a.index, b.index));
                    }
                    runOnUiThread(() -> { if (pageOverlay != null) openZonePage(); });
                    saveCacheSoon();
                    showZones();
                    wrapUpRadio();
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
            if (stBox == null) { cpBoxGone(); return; }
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
                    wrapUpRadio();
                } catch (FlashError e) {
                    say("写台站信息失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    /** 新建联系人：找第一个空槽（名字首字节 0xFF）写 24 字节，写前存扇区备份、写完回读比对。 */

    // =====================================================================================
    // 2.23.11：列表排序（联系人 / 接收组 / DTMF / 区域）
    // A 按住箭头连挪：按住 0.42 秒起飞，越挪越快，松手才写电台。
    // B 点「挪到…」填第几位，一步到位（内部还是靠一次次相邻交换走过去的）。
    // 只交换两条记录的“内容”，槽位号 / 物理地址都不动，所以电台那边只改这两格。
    // =====================================================================================

    interface RowSort {
        int size();
        boolean step(int row, int dir);
        void jump(int row, int to);
        void done();
    }

    RowSort pageSort;    // 页面在 openListPage 之前设，进页面时取走
    RowSort curSort;     // 当前这个列表页正在用的那套；其它页面不设就是 null
    final java.util.LinkedHashSet<Integer> sortTouched = new java.util.LinkedHashSet<>();

    /** 行尾竖排 ▲▼：短按一格，按住连挪。 */
    View tickBox(final int row) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(1), 0, dp(3), 0);
        box.addView(tickBtn("\u25B2", row, -1), new LinearLayout.LayoutParams(dp(32), dp(21)));
        box.addView(tickBtn("\u25BC", row, 1), new LinearLayout.LayoutParams(dp(32), dp(21)));
        return box;
    }

    TextView tickBtn(final String glyph, final int row0, final int dir) {
        final TextView b = new TextView(this);
        b.setText(glyph);
        b.setTextSize(11);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(Theme.acc());
        b.setBackground(round(Theme.inner(), 6));
        final int[] at = new int[]{row0};
        final int[] moved = new int[]{0};
        final Runnable[] tick = new Runnable[1];
        tick[0] = new Runnable() {
            public void run() {
                if (!b.isPressed() || curSort == null) return;
                if (!curSort.step(at[0], dir)) return;
                at[0] += dir;
                moved[0]++;
                showTickPill(dir, moved[0]);
                b.postDelayed(tick[0], moved[0] < 4 ? 200 : (moved[0] < 10 ? 120 : 70));
            }
        };
        b.setOnTouchListener(new android.view.View.OnTouchListener() {
            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                int a = e.getAction();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    v.setPressed(true);
                    v.postDelayed(new Runnable() {
                        public void run() {
                            if (v.isPressed()) tick[0].run();
                        }
                    }, 420);
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_UP
                        || a == android.view.MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    hideTickPill();
                    if (moved[0] > 0) {
                        if (curSort != null) curSort.done();
                    } else if (a == android.view.MotionEvent.ACTION_UP && curSort != null) {
                        if (curSort.step(at[0], dir)) {
                            at[0] += dir;
                            curSort.done();
                        }
                    }
                    return true;
                }
                return false;
            }
        });
        return b;
    }

    /** 行条里「▲ 上移 / ▼ 下移」用：挪一格，马上就写。 */
    void rowStepOnce(int row, int dir) {
        if (curSort == null) return;
        if (curSort.step(row, dir)) curSort.done();
    }

    /** 行条里「挪到…」用：填第几位，一路相邻交换过去。 */
    void rowJumpDlg(final int row) {
        final RowSort st = curSort;
        if (st == null) return;
        final int total = st.size();
        if (total <= 1) { say("只有一条，没得挪。"); return; }
        final int cur = row + 1;
        final EditText et = new EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(cur));
        et.setSelectAllOnFocus(true);
        et.setHint("1\u2013" + total);
        et.setTextColor(Theme.txt());
        themed().setTitle("挪到第几位？")
                .setMessage("现在第 " + cur + " 位，共 " + total + " 位。\n填 1 放到最前，填 " + total + " 放到最后。")
                .setView(et)
                .setNegativeButton("取消", null)
                .setPositiveButton("挪过去", (d, w) -> {
                    int q;
                    try { q = Integer.parseInt(et.getText().toString().trim()); }
                    catch (NumberFormatException e) { say("要填数字。"); return; }
                    if (q < 1 || q > total) { say("只能填 1\u2013" + total + "。"); return; }
                    if (q == cur) return;
                    rowJumpByStep(st, row, q);
                    st.done();
                })
                .show();
    }

    void rowJumpByStep(RowSort st, int row, int to) {
        int from = row, t = to - 1;
        while (from != t) {
            int d = from < t ? 1 : -1;
            if (!st.step(from, d)) break;
            from += d;
        }
    }

    // ---------------- 联系人 ----------------
    RowSort ctSort() {
        return new RowSort() {
            public int size() { return ctList == null ? 0 : ctList.size(); }
            public boolean step(int row, int dir) { return ctSwap(row, dir); }
            public void jump(int row, int to) { rowJumpByStep(this, row, to); }
            public void done() { ctWriteOrder(); }
        };
    }

    boolean ctSwap(int row, int dir) {
        if (ctList == null) return false;
        int j = row + dir;
        if (row < 0 || row >= ctList.size() || j < 0 || j >= ctList.size()) return false;
        Cps.Contact a = ctList.get(row), b = ctList.get(j);
        String n = a.name; a.name = b.name; b.name = n;
        int v = a.id; a.id = b.id; b.id = v;
        v = a.type; a.type = b.type; b.type = v;
        v = a.ts; a.ts = b.ts; b.ts = v;
        byte[] r = a.raw; a.raw = b.raw; b.raw = r;
        boolean rc = a.recode; a.recode = b.recode; b.recode = rc;
        sortTouched.add(a.index);
        sortTouched.add(b.index);
        return true;
    }

    void ctWriteOrder() {
        final java.util.List<Integer> idxs = new java.util.ArrayList<>(sortTouched);
        sortTouched.clear();
        if (idxs.isEmpty()) return;
        if (ofBase <= 0) {
            say("顺序只在 App 里改了：没认出固件，写不进电台。");
            openContactsPage();
            return;
        }
        bgLine("写联系人顺序", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); runOnUiThread(this::openContactsPage); return; }
            busyShow("正在把联系人顺序写进电台……");
            try {
                int n = 0;
                for (int ix : idxs) {
                    Cps.Contact c = null;
                    if (ctList != null) for (Cps.Contact x : ctList) if (x.index == ix) { c = x; break; }
                    if (c == null || c.raw == null) continue;
                    Cps.writeContactRecord(p, c.addr, c.raw);
                    n++;
                }
                say("联系人顺序已写进电台（" + n + " 条）");
            } catch (FlashError e) {
                say("写联系人顺序没成：" + e.getMessage());
            }
            releaseRadio();
            runOnUiThread(this::openContactsPage);
        });
    }

    // ---------------- 接收组 ----------------
    RowSort rlSort() {
        return new RowSort() {
            public int size() { return rlList == null ? 0 : rlList.size(); }
            public boolean step(int row, int dir) { return rlSwap(row, dir); }
            public void jump(int row, int to) { rowJumpByStep(this, row, to); }
            public void done() { rlWriteOrder(); }
        };
    }

    boolean rlSwap(int row, int dir) {
        if (rlList == null) return false;
        int j = row + dir;
        if (row < 0 || row >= rlList.size() || j < 0 || j >= rlList.size()) return false;
        Cps.RxList a = rlList.get(row), b = rlList.get(j);
        String n = a.name; a.name = b.name; b.name = n;
        int[] cs = a.contacts; a.contacts = b.contacts; b.contacts = cs;
        int cn = a.count; a.count = b.count; b.count = cn;
        byte[] r = a.raw; a.raw = b.raw; b.raw = r;
        boolean rc = a.recode; a.recode = b.recode; b.recode = rc;
        sortTouched.add(a.index);
        sortTouched.add(b.index);
        return true;
    }

    void rlWriteOrder() {
        final java.util.List<Integer> idxs = new java.util.ArrayList<>(sortTouched);
        sortTouched.clear();
        if (idxs.isEmpty()) return;
        if (ofBase <= 0) {
            say("顺序只在 App 里改了：没认出固件，写不进电台。");
            openRxPage();
            return;
        }
        bgLine("写接收组顺序", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); runOnUiThread(this::openRxPage); return; }
            busyShow("正在把接收组顺序写进电台……");
            try {
                int n = 0;
                for (int ix : idxs) {
                    Cps.RxList l = null;
                    if (rlList != null) for (Cps.RxList x : rlList) if (x.index == ix) { l = x; break; }
                    if (l == null) continue;
                    Cps.writeRxList(p, ofBase, l);
                    n++;
                }
                say("接收组顺序已写进电台（" + n + " 组）");
            } catch (FlashError e) {
                say("写接收组顺序没成：" + e.getMessage());
            }
            releaseRadio();
            runOnUiThread(this::openRxPage);
        });
    }

    // ---------------- DTMF ----------------
    RowSort dtSort() {
        return new RowSort() {
            public int size() { return dtList == null ? 0 : dtList.size(); }
            public boolean step(int row, int dir) { return dtSwap(row, dir); }
            public void jump(int row, int to) { rowJumpByStep(this, row, to); }
            public void done() { dtWriteOrder(); }
        };
    }

    boolean dtSwap(int row, int dir) {
        if (dtList == null) return false;
        int j = row + dir;
        if (row < 0 || row >= dtList.size() || j < 0 || j >= dtList.size()) return false;
        Cps.Dtmf a = dtList.get(row), b = dtList.get(j);
        String n = a.name; a.name = b.name; b.name = n;
        String cd = a.code; a.code = b.code; b.code = cd;
        byte[] r = a.raw; a.raw = b.raw; b.raw = r;
        boolean rc = a.recode; a.recode = b.recode; b.recode = rc;
        sortTouched.add(a.index);
        sortTouched.add(b.index);
        return true;
    }

    void dtWriteOrder() {
        final java.util.List<Integer> idxs = new java.util.ArrayList<>(sortTouched);
        sortTouched.clear();
        if (idxs.isEmpty()) return;
        if (ofBase <= 0) {
            say("顺序只在 App 里改了：没认出固件，写不进电台。");
            openDtmfPage();
            return;
        }
        bgLine("写 DTMF 顺序", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); runOnUiThread(this::openDtmfPage); return; }
            busyShow("正在把 DTMF 顺序写进电台……");
            try {
                int n = 0;
                for (int ix : idxs) {
                    Cps.Dtmf d = null;
                    if (dtList != null) for (Cps.Dtmf x : dtList) if (x.index == ix) { d = x; break; }
                    if (d == null) continue;
                    Cps.writeDtmf(p, d);
                    n++;
                }
                say("DTMF 顺序已写进电台（" + n + " 条）");
            } catch (FlashError e) {
                say("写 DTMF 顺序没成：" + e.getMessage());
            }
            releaseRadio();
            runOnUiThread(this::openDtmfPage);
        });
    }

    // ---------------- 区域 ----------------
    RowSort znSort() {
        return new RowSort() {
            public int size() { return znList == null ? 0 : znList.size(); }
            public boolean step(int row, int dir) { return znSwap(row, dir); }
            public void jump(int row, int to) { rowJumpByStep(this, row, to); }
            public void done() { znWriteOrder(); }
        };
    }

    boolean znSwap(int row, int dir) {
        if (znList == null) return false;
        int j = row + dir;
        if (row < 0 || row >= znList.size() || j < 0 || j >= znList.size()) return false;
        Cps.Zone a = znList.get(row), b = znList.get(j);
        String n = a.name; a.name = b.name; b.name = n;
        int[] cs = a.channels; a.channels = b.channels; b.channels = cs;
        byte[] r = a.raw; a.raw = b.raw; b.raw = r;
        boolean rc = a.recode; a.recode = b.recode; b.recode = rc;
        sortTouched.add(a.index);
        sortTouched.add(b.index);
        return true;
    }

    void znWriteOrder() {
        final java.util.List<Integer> idxs = new java.util.ArrayList<>(sortTouched);
        sortTouched.clear();
        if (idxs.isEmpty()) return;
        if (ofBase <= 0) {
            say("顺序只在 App 里改了：没认出固件，写不进电台。");
            openZonePage();
            return;
        }
        bgLine("写区域顺序", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); runOnUiThread(this::openZonePage); return; }
            busyShow("正在把区域顺序写进电台……");
            try {
                int n = 0;
                for (int ix : idxs) {
                    Cps.Zone z = null;
                    if (znList != null) for (Cps.Zone x : znList) if (x.index == ix) { z = x; break; }
                    if (z == null || z.raw == null) continue;
                    Cps.writeZone(p, z);
                    n++;
                }
                say("区域顺序已写进电台（" + n + " 个）");
            } catch (FlashError e) {
                say("写区域顺序没成：" + e.getMessage());
            }
            releaseRadio();
            runOnUiThread(this::openZonePage);
        });
    }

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
                    wrapUpRadio();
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
                        wrapUpRadio();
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
                    wrapUpRadio();
                } catch (FlashError e) {
                    say("写联系人失败：" + e.getMessage());
                }
            });
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    void showZones() {
        refreshNameFixRow();
        runOnUiThread(() -> {
            refreshMbLabels();
            if (znBox == null) { cpBoxGone(); return; }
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
            // 2.22.1：新增一律接在最后一条后面（不再去补第一个空位），进来就在列表末尾，不会把排好的版面顶乱
            int mx = 0;
            for (OpenFw.Ch c : ofList) if (c.number > mx) mx = c.number;
            slot = mx + 1;
            while (slot <= 1024) {
                boolean used = false;
                for (OpenFw.Ch c : ofList) if (c.number == slot) { used = true; break; }
                if (!used) break;
                slot++;
            }
            if (slot > 1024) { say("1–1024 号都占满了，没有空槽。"); return; }
            jumpChEnd = true;   // 存好回来直接滚到末尾，看得见刚加的那条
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
        EditText ap = gL.num("APRS 上报号", String.valueOf(c.aprs), aprsHint());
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
            // 2.22.8：新加的一条在末尾 —— 存完直接把列表重开一次并滚到最底，一眼看得见刚加的那条，
            // 也不会把别人排好的版面挤到中间去
            if (at < 0 && pageOverlay != null) {
                jumpChEnd = true;
                openChListPage();
            }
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
                    doReadChannels(ASIDE_QUIET);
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

    /**
     * 2.23.32：电台里写的名字 ↔ CelesTrak 现在的名字。
     * 同一颗星改过名 / 换过编号（AO-91 现在叫 RADFXSAT（FOX-1B），PO-101 现在叫 DIWATA-2），
     * 只按名字死对会对不上，这里给一层别名，能认回来的就认回来。
     */
    static final String[][] SAT_ALIAS = {
            {"AO-91", "FOX-1B"}, {"AO-91", "RADFXSAT"},
            {"AO-92", "FOX-1D"},
            {"PO-101", "DIWATA-2"},
            {"AO-85", "FOX-1A"},
            {"AO-95", "FOX-1CLIFF"},
            {"ISS", "ZARYA"},
            {"SO-50", "SAUDISAT 1C"},
            {"FO-29", "JAS-2"},
            {"RS-44", "RADIOSCAF-B"},
    };

    static boolean satAliasHit(String name, String key) {
        if (satNameHit(name, key)) return true;
        if (name == null || key == null) return false;
        String nm = name.toUpperCase().trim();
        String k = key.toUpperCase().trim();
        // OpenDMR 的名字字段只有 8 个字节，长名会被截断（FOX-1CLIFF → FOX-1CLI、
        // GREENCUBE → GREENCUB）：键够长、又是名字开头，就认。
        if (k.length() >= 6 && nm.startsWith(k)) return true;
        for (String[] a : SAT_ALIAS) {
            if (satNameHit(key, a[0]) && satNameHit(name, a[1])) return true;
            if (satNameHit(name, a[0]) && satNameHit(key, a[1])) return true;
        }
        return false;
    }

    /** 这个名字在星历库里对得上几颗（不同 NORAD 才算不同；GEOSCAN 这种重名会 >1）。 */
    int satTleHits(String key) {
        if (key == null || key.isEmpty()) return 0;
        java.util.List<Satellite.Record> all;
        synchronized (satAll) { all = new java.util.ArrayList<>(satAll); }
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (Satellite.Record r : all) if (satAliasHit(r.name, key)) ids.add(r.catalogId);
        return ids.size();
    }

    /** 名字 → 已经拉到手的 TLE（在线拉取 / 选文件都填到这里）。 */
    final java.util.Map<String, Satellite.Record> satTle = new java.util.HashMap<>();
    int satCap;                    // 这台固件最多存几颗（问出来才准，0 = 还没问）
    int satVer;                    // 卫星协议版本
    boolean satCapProbing;
    TextView satCapText;
    /**
     * 电台里现在装着的那几颗（连频率读回来）。页面拿它做两件事：
     * 一是在常用表里把这几颗标成「电台里」并自动勾上 —— 只更新星历不改卫星时不用重挑；
     * 二是说清楚「现在电台是 3 颗」，免得以为电台空了。
     */
    final java.util.List<Satellite.InRadio> satInRadio = new java.util.ArrayList<>();
    int satInRadioAt;              // 这份清单是什么时候读的（0 = 还没读）
    boolean satInRadioBusy;
    LinearLayout satInRadioBox;    // 2.23.15：电台里现在那几颗的逐行明细（名字 / 收 / 发 / 亚音 / 星历）
    boolean satAllPage;            // 2.23.28：现在停在「看全部」二级页（明细放开到底）
    static final int ASIDE_TALK = 0;    // 主动读：日志 + 一条 toast
    static final int ASIDE_QUIET = 1;   // 写回后的自动重读：只写日志
    static final int ASIDE_SKIP = 2;    // 一键全读：后面自己会读卫星，别读两遍
    int satAside = ASIDE_TALK;
    LinearLayout rowSatAlm, rowSatFetch, rowSatInRadio;   // 三行的右值要能就地改字：读完 / 拉完不必整页重画
    TextView segNote;              // 「码表 / 卫星」分段卡里那句状态，切段和勾选变了都要跟着改

    /** 一次能勾几颗：问到固件上限就用它，没问到时按 10 颗保守算。 */
    int satMax() {
        // OpenDMR 系（含 RadioFoundry / 中文优化版 / Mayhem）的卫星表在块链里：一条 100 字节、
        // 整块 2520 字节 = 最多 25 颗。它们没有 0x26 那条「报上限」的命令，别按 10 颗算。
        if (famKind() == 1 || famKind() == 3) return 25;
        return satCap > 0 ? satCap : 10;
    }

    LinearLayout satListBox;
    TextView satListHead;          // 2.23.32：勾选清单的抬头（电台几颗 / 能写几颗）
    // 2.23.35：电台里名字对不上的那几条，允许手动指定是哪一颗（第 i 条 → NORAD 号）
    final java.util.HashMap<Integer, Integer> satManual = new java.util.HashMap<>();
    final java.util.ArrayList<Satellite.Record> satRowTle = new java.util.ArrayList<>();  // 与 satInRadio 对齐
    int satPickTemp = 0;           // 挑星页里暂选的那颗
    LinearLayout satPickBox;
    boolean satPickPage;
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
        // 2.23.20：这一页当初锁死不滚，结果「读电台现在用哪几颗」读到 7 颗以后，逐颗明细把
        // 最下面那颗「写入」按钮顶出屏幕外，用户看到的就是「卫星写入不了」。改成可以滚，
        // 并在页面顶上留一个始终看得见的写入按钮（见 satelliteCards 里 satWriteBtn 的位置）。
        final int fk = famKind();
        // RadioFoundry 的卫星块也在开放固件的 custom data（码表基址 + 0x20000），一样能写
        boolean can = fk == 1 || fk == 2 || fk == 3;
        if (satPick.isEmpty()) {
            satPick.add("ISS");
            satPick.add("SO-50");
            satPick.add("AO-91");
        }
        // ---- 2.23.22 方案 A 排版：一页只留一个主按钮，其余收进两张卡 ----
        // 2.23.29：上面 segNote（satelliteLine）已经把「勾了几颗 / 电台里几颗 / 有没有星历」说全了，
        // 这里再画一行 satStatusLine 是同一件事说两遍，而且白占一屏高度，删掉。

        // 2.26.0：读 / 写并排、左右同宽同款（同一强调色、同一圆角同一高度），跟信道页那一对一致；
        // 只有「能不能点」区分：没认出族时两颗都灰。
        LinearLayout satRW = new LinearLayout(this);
        satRW.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        Button satReadBtn = bigButton("读取电台", can ? C_BLUE : C_GREY, v -> {
            if (!can) {
                say("这一族（" + famOf() + "）没有卫星通道，读不出来。");
                toastLong("这一族没有卫星通道");
                return;
            }
            satSyncInRadio(true);
        });
        satRW.addView(satReadBtn, sLp);
        // 并排按钮上只放「动作」，不放前置条件：条件已经写在上面那行灰字里了，
        // 长句塞进半宽按钮会折成两行，两颗按钮高度就不一样了。
        satWriteBtn = bigButton(satPairWriteLabel(),
                can ? C_BLUE : C_GREY,
                v -> {
                    if (!can) {
                        say("这一族（" + famOf() + "）没有卫星通道：写了发不出去，只能刷自带星历的镜像。");
                        toastLong("这一族没有卫星通道");
                        return;
                    }
                    satWritePicked();
                });
        LinearLayout.LayoutParams sLp2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp2.leftMargin = dp(8);
        satRW.addView(satWriteBtn, sLp2);
        body.addView(satRW);

        // 卡一：电台里这几颗，逐行名字 / 收发 / 亚音 / 星历新鲜度
        LinearLayout cA = listCardT("电台里这几颗", can ? null
                : "这一族（" + famOf() + "）没有卫星通道：写了发不出去，只能刷自带星历的镜像。");
        satInRadioBox = new LinearLayout(this);
        satInRadioBox.setOrientation(LinearLayout.VERTICAL);
        satInRadioBox.setPadding(dp(10), 0, dp(10), dp(6));
        cA.addView(satInRadioBox);
        satAllPage = false;            // 一级页一屏到底：只列 3 颗，多的走「看全部」
        rowSatInRadio = addRow(cA, "重读电台", satInRadio.isEmpty() ? "只读 · 读完自动勾上" : "已读 " + satInRadio.size() + " 颗",
                () -> satSyncInRadio(true));
        body.addView(cA);
        // 2.23.31：上一轮已经读过电台（缓存里有 6 颗）时，进这一页不会再有异步回填，
        // 只靠 satApplyInRadio 触发 refill 的话这张卡就是空的（「已读 6 颗」却一行没有）。
        refillSatInRadio();

        // 卡二：星历与工具（拉一次 / 勾选清单 / 导入 .tle / 查协议 / 恢复自带表）
        String capLine = satCap > 0
                ? "上限 " + satCap + " 颗 · 卫星协议 v" + satVer
                : (fk == 1 || fk == 3
                    ? "这块能放 25 颗（卫星块 2520 字节 · 一条 100 字节）"
                    : "上限还没读 · 先按 10 颗算");
        // 2.23.30：这一页锁死不滚，说明行会挤掉最后一行，所以卡头不再挂说明，
        // 上限那句挪到能滚的「勾选清单」二级页顶部（satAlmanac 里读 satCapNote()）
        LinearLayout cB = listCardT("星历与工具", null);
        rowSatFetch = addRow(cB, "在线拉取星历", satTleNote.isEmpty() ? "CelesTrak · 几秒" : satTleNote, () -> satFetchTle());
        rowSatAlm = addRow(cB, "勾选清单", satEntryTextValue(), () -> satAlmanac());
        final int satUnk = satInRadioUnknown().size();
        if (can && satUnk > 0) {
            addRow(cB, "给这 " + satUnk + " 颗补星历", "按 NORAD 号查 CelesTrak", () -> satFetchUnknown());
        }
        addRow(cB, "从 .tle 文件写入", "逐颗问频率", () -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            startActivityForResult(Intent.createChooser(i, "选 TLE 文件"), 1002);
        });
        // 只读的协议探测、固件自带表恢复：并进卡二，不再单开一张卡占高度
        addRow(cB, "查固件卫星协议", "只读", () -> satProbeProtocol());
        if (fk == 2) addRow(cB, "恢复固件自带的卫星表", null, () -> satResetWavex());
        body.addView(cB);

        // 上限细字改成卡二说明（capLine），这里只留一个不上屏的 TextView 承接异步补读
        satCapText = text(capLine, Theme.sub2(), 13);

        if (can && satCap == 0) satProbeCap(false);

        // 进来先看一眼电台现在装着哪几颗（只读、连不上就安静跳过）：勾选才有依据
        if (can && satInRadio.isEmpty() && satInRadioAt == 0 && port != null && !satInRadioBusy) {
            satSyncInRadio(false);
        }

        if (fk == 0 || fk < 0) {
            LinearLayout w = cardH(fk < 0 ? "卫星写入 · 先识别" : "卫星写入 · 这一族没有通道",
                    fk < 0 ? "还没认出固件族，不知道卫星块在哪，所以不写。\n"
                            + "上面「当前固件」认出以后，这一页会自己换成对应那一族的样子。"
                            : "这一族（" + famOf() + "）没有 A5 5A 调试链路 / 0x26 卫星命令，"
                            + "在线写卫星发不出去。\n"
                            + "要卫星就刷一份自带卫星库的镜像（OpenDMR 的镜像里就带），刷完回这一页还能改频率重写。", true);
            body.addView(w);
        }
        // 2.23.27：按开发规则，一级页禁止上下滑动。方案 A 已把写入按钮提到第一屏，
        // 锁滚不会再出现「按钮被顶出屏幕」那类事；明细只列 3 颗，多的进二级页看。
        lockPage();
    }


    /** 星历行右边的短值：先报电台里有几颗、能写几颗；还没读电台才退回「已拉 N 颗」。 */
    String satEntryTextValue() {
        if (!satInRadio.isEmpty()) {
            int ready = satTleReadyCount();
            return "电台 " + satInRadio.size() + " 颗 · "
                    + (ready > 0 ? "能写 " + ready + " 颗" : "还没拉星历");
        }
        if (!satTle.isEmpty()) return "已拉 " + satTle.size() + " 颗";
        return "勾选 " + satPick.size() + " 颗";
    }

    /**
     * 2.23.32：重画勾选清单。
     * 电台里有几颗就列那几颗（以电台为准），名字 / 收发 / 亚音都用它自己那份；
     * 还没读电台时才退回内置常用表那 17 颗。右边：✓ 勾上、○ 没勾。
     */
    void refillSatList() {
        if (satListBox == null) return;
        satListBox.removeAllViews();
        if (!satInRadio.isEmpty()) {
            satResolveRows();
            for (int i = 0; i < satInRadio.size(); i++) {
                final Satellite.InRadio r = satInRadio.get(i);
                final String key = satKeyOf(r);
                final int rowIdx = i;
                Satellite.Record tle = satRowTleAt(i, r);
                boolean picked = !key.isEmpty() && satPick.contains(key);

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
                String nmTxt = (i + 1) + "　" + (key.isEmpty() ? "未命名" : key)
                        + (tle == null ? "" : "　NORAD " + tle.catalogId);
                TextView nm = text(nmTxt, Theme.txt(), 14);
                nm.setTypeface(picked ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                col.addView(nm);
                StringBuilder sub = new StringBuilder();
                if (r.rxHz > 0 || r.txHz > 0) {
                    sub.append(String.format(java.util.Locale.US, "收 %.5f / 发 %.5f",
                            r.rxHz / 1e6, r.txHz / 1e6));
                } else {
                    sub.append("频率没读到");
                }
                if (r.toneTenths > 0) {
                    sub.append(String.format(java.util.Locale.US, " · 亚音 %.1f", r.toneTenths / 10.0));
                }
                if (tle == null) {
                    int hits = satTleHits(key);
                    if (hits > 1) sub.append(" · 名字重了（").append(hits).append(" 颗），分不清");
                    else if (satTleFetched()) sub.append(" · 查不到这颗");
                    else sub.append(" · 无星历");
                } else {
                    if (satManual.containsKey(i)) sub.append(" · 已指定");
                    sub.append(" · 星历 ").append(tleAge(tle.line1));
                }
                col.addView(text(sub.toString(), tle == null ? Theme.sub3() : Theme.sub2(), 11));
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                // 2.23.37 精修：把「有没有星历」做成行尾一颗胶囊，绿=能写、蓝=旧了、灰=分不清
                String ptxt;
                int pfg, pbg;
                if (tle != null) {
                    boolean fresh = "1 天内".equals(tleAge(tle.line1));
                    ptxt = fresh ? "星历 OK" : "星历 " + tleAge(tle.line1);
                    pfg = fresh ? Theme.ok() : Theme.warn();
                    pbg = fresh ? Theme.okBg() : Theme.warnBg();
                } else {
                    int h = satTleHits(key);
                    if (h > 1) { ptxt = "分不清"; }
                    else if (satTleFetched()) { ptxt = "查不到"; }
                    else { ptxt = "无星历"; }
                    pfg = Theme.sub2();
                    pbg = Theme.grey();
                }
                TextView pill = pillTag(ptxt, pfg, pbg);
                LinearLayout.LayoutParams pllp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pllp.rightMargin = dp(4);
                row.addView(pill, pllp);

                TextView tick = new TextView(this);
                tick.setText(picked ? "\u2713" : "\u25CB");
                tick.setTextSize(17);
                tick.setGravity(Gravity.CENTER);
                tick.setTextColor(picked ? Theme.acc() : Theme.sub3());
                tick.setPadding(dp(10), 0, dp(4), 0);
                row.addView(tick, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));

                if (tle == null && satTleFetched()) {   // 名字对不上的：给它一个「指」
                    TextView pick = new TextView(this);
                    pick.setText("指");
                    pick.setTextSize(12);
                    pick.setGravity(Gravity.CENTER);
                    pick.setTextColor(Theme.acc());
                    pick.setBackground(round(Theme.rowOn(), 9));
                    pick.setPadding(dp(10), dp(4), dp(10), dp(4));
                    pick.setOnClickListener(v -> satPickFor(rowIdx));
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.rightMargin = dp(4);
                    row.addView(pick, plp);
                }

                row.setOnClickListener(v -> {
                    if (key.isEmpty()) return;
                    if (!satPick.remove(key)) satPick.add(key);
                    refillSatList();
                    satCountsRefresh();
                });
                satListBox.addView(row);
            }
            if (satListHead != null) {
                int ready = 0;
                for (Satellite.Record t : satRowTle) if (t != null) ready++;
                satListHead.setText("电台里 " + satInRadio.size() + " 颗 · 能写 " + ready + " 颗"
                        + (ready < satInRadio.size() ? "　其余点右边那个「指」认一颗" : ""));
                satListHead.setTextColor(ready < satInRadio.size() ? Theme.sub2() : Theme.ok());
            }
            return;
        }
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
            final Satellite.InRadio inr = satInRadioOf(f);
            TextView nm = text(f[0] + (r == null ? "" : "　NORAD " + r.catalogId)
                    + (inr == null ? "" : "　· 电台里"), Theme.txt(), 14);
            nm.setTypeface(picked ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            if (inr != null) nm.setTextColor(Theme.ok());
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
        if (satListHead != null) {
            satListHead.setText("还没读电台 · 先按常用 " + SAT_FREQ.length + " 颗列"
                    + (satTle.isEmpty() ? "" : " · 星历 " + satTle.size() + " 颗"));
            satListHead.setTextColor(Theme.sub3());
        }
    }

    /** 这次到底拉过星历没有（拉过才敢说「查不到这颗」，没拉过只能说「无星历」）。 */
    boolean satTleFetched() {
        boolean empty;
        synchronized (satAll) { empty = satAll.isEmpty(); }
        return !empty;
    }

    /** 写入按钮上的话：一颗星历都没有时，点它该干的是去拉星历，不是写。 */
    /** 并排按钮上只放「动作」，不放前置条件：条件已经写在页面那行灰字里，长句会把半宽按钮撑成两行。 */
    String satPairWriteLabel() {
        int fk = famKind();
        if (!(fk == 1 || fk == 2 || fk == 3)) return "这一族不能写";
        int n = Math.max(satWillWrite(), satPick.size());
        return n > 0 ? "写入 " + n + " 颗到电台" : "写入电台";
    }

    String satWriteLabel() {
        int n = satWillWrite();
        if (n > 0) return "写入选中的 " + n + " 颗";
        int ck = satCount();
        if (ck == 0) return "写入选中的 0 颗";
        return "先拉星历 · 勾了 " + ck + " 颗";
    }

    int satCount() {
        // 2.23.32：读了电台就按电台那几条数（重名 / 重复的条目各算一条），
        // 不然 21 条会显示成 16 条，跟下面的清单对不上。
        if (!satInRadio.isEmpty()) {
            int n = satPick2.size();
            for (Satellite.InRadio r : satInRadio) {
                String k = satKeyOf(r);
                if (!k.isEmpty() && satPick.contains(k)) n++;
            }
            return n;
        }
        return satPick.size() + satPick2.size();
    }

    /**
     * 2.23.18：真正会被写下去几颗——名单里有、而且手上有星历的才算。
     * 2.23.32：改成「以电台为准」数：电台里原有那几颗按名字 / 别名对星历，
     * 常用表里拿来新加的才算第二路，二级页另勾的算第三路。
     */
    int satWillWrite() {
        int n = 0, cap = satMax();
        satResolveRows();
        for (int i = 0; i < satInRadio.size(); i++) {
            Satellite.InRadio r = satInRadio.get(i);
            String k = satKeyOf(r);
            if (k.isEmpty() || !satPick.contains(k)) continue;
            if (satRowTleAt(i, r) == null) continue;
            if (n >= cap) break;
            n++;
        }
        synchronized (satTle) {
            for (String[] f : SAT_FREQ) {
                if (!satPick.contains(f[0])) continue;
                if (satKeyInRadio(f[0])) continue;
                if (satTle.get(f[0]) == null) continue;
                if (n >= cap) break;
                n++;
            }
        }
        synchronized (satAll) {
            for (Satellite.Record r : satAll) {
                String nm = r.name == null ? "" : r.name;
                if (!satPick2.contains(nm)) continue;
                if (n >= cap) break;
                n++;
            }
        }
        return n;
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

    /**
     * 2.23.15：电台里现在装的那几颗，逐行列出来——名字、NORAD、收/发、亚音、APRS 频率、星历新旧。
     * 原来只有一句话，读完也不知道到底写进去的是什么；名字电台上存了就直接用它的。
     */
    /** 这颗的星历多新：1 天内绿、3 天内橙、更旧或没有灰。 */
    int satFreshColor(Satellite.Record tle) {
        if (tle == null) return Theme.sub3();
        String age = tleAge(tle.line1);
        if (age.contains("小时") || age.contains("1 天")) return Theme.ok();
        if (age.contains("2 天") || age.contains("3 天")) return Theme.warn();
        return Theme.sub3();
    }

    void refillSatInRadio() {
        if (satInRadioBox == null) return;
        satInRadioBox.removeAllViews();
        if (satInRadio.isEmpty()) return;
        // 2.24.5：「看全部」这一层是它自己的一屏，全量铺开（以前卡在 12 颗，剩下一半只能看「…还有 N 颗」）
        int show = satAllPage ? satInRadio.size() : Math.min(satInRadio.size(), 3);
        for (int i = 0; i < show; i++) {
            final int idx = i;
            final Satellite.InRadio r = satInRadio.get(i);
            String label = satInRadioLabel(r);
            String key = satKeyOf(r);
            Satellite.Record tle = satTleForKey(key);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(8), dp(7));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(2);
            row.setLayoutParams(rlp);
            row.setBackground(round(Theme.inner(), 8));
            row.setOnClickListener(v -> satEditRow(idx));      // 2.28.0：点一行就进去改这一颗

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView nm = text((i + 1) + "　" + label, Theme.txt(), 13);
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(nm);
            // 2.28.0：原先 NORAD + 收 + 发 + 亚音 + APRS 全塞在一行 11sp 里，右边还被点、被行宽挤，
            // 看着就是「显示不全」。这里按内容拆行：一级页只留最要紧的收 / 发 / 亚音，
            // 二级页（看全部）才把 NORAD 和 APRS 也铺开。
            String voice = (r.rxHz > 0 || r.txHz > 0)
                    ? "收 " + mhz(r.rxHz) + "　发 " + mhz(r.txHz)
                    : "频率没读到";
            if (r.toneTenths > 0) {
                voice += "　亚音 " + String.format(java.util.Locale.US, "%.1f", r.toneTenths / 10.0);
            }
            col.addView(text(voice, Theme.sub3(), 11));
            if (satAllPage) {
                if (r.catalogId > 0) col.addView(text("NORAD " + r.catalogId, Theme.sub3(), 11));
                if (r.aprsRxHz > 0) {
                    col.addView(text(r.aprsTxHz > 0
                            ? "APRS　收 " + mhz(r.aprsRxHz) + "　发 " + mhz(r.aprsTxHz)
                            : "APRS　" + mhz(r.aprsRxHz), Theme.sub3(), 11));
                }
            }
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.HORIZONTAL);
            right.setGravity(Gravity.CENTER_VERTICAL);
            // 星历新鲜度收成一个点：绿＝1 天内、橙＝更旧、灰＝手上没这颗的星历
            TextView dot = new TextView(this);
            dot.setBackground(round(satFreshColor(tle), 5));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(9), dp(9));
            dlp.leftMargin = dp(8);
            dot.setLayoutParams(dlp);
            right.addView(dot);
            right.addView(text("\u203A", Theme.sub3(), 15));
            row.addView(right);
            satInRadioBox.addView(row);
        }
        if (satInRadio.size() > show) {
            if (!satAllPage) {
                LinearLayout rowM = new LinearLayout(this);
                rowM.setOrientation(LinearLayout.HORIZONTAL);
                rowM.setGravity(Gravity.CENTER_VERTICAL);
                rowM.setPadding(dp(8), dp(9), dp(8), dp(9));
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = dp(2);
                rowM.setLayoutParams(mlp);
                rowM.setBackground(round(Theme.inner(), 8));
                rowM.addView(text("看全部 " + satInRadio.size() + " 颗", Theme.acc(), 13),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                rowM.addView(text("\u203A", Theme.sub3(), 15));
                rowM.setOnClickListener(v -> satInRadioAll());
                satInRadioBox.addView(rowM);
            } else {
                TextView more = text("…还有 " + (satInRadio.size() - show) + " 颗", Theme.sub3(), 11);
                more.setPadding(dp(8), dp(4), dp(8), dp(2));
                satInRadioBox.addView(more);
            }
        }
    }

    void satCountsRefresh() {
        if (satEntry != null) satEntry.setText(satEntryText());
        if (satWriteBtn != null) satWriteBtn.setText(satAllPage ? satWriteLabel() : satPairWriteLabel());
        satNote(satelliteLine());
        refillSatInRadio();
        if (segNote != null && radioSeg == 1) segNote.setText(satelliteLine());
        // 2.20.69：读完电台 / 拉到星历以后，这三行的右值也跟着变，不然页面上一半新一半旧
        setRowValue(rowSatAlm, satEntryTextValue());
        setRowValue(rowSatFetch, satTleNote.isEmpty() ? "CelesTrak" : satTleNote);
        setRowValue(rowSatInRadio, satInRadio.isEmpty() ? "只读 · 读完自动勾上" : "已读 " + satInRadio.size() + " 颗");
    }

    /** 只改一行右边的那个小字（第 2 个子 View），不动行本身。 */
    void setRowValue(LinearLayout row, String v) {
        if (row == null || v == null || row.getChildCount() < 2) return;
        View c = row.getChildAt(1);
        if (c instanceof TextView) ((TextView) c).setText(v);
    }

    static int mhzHz(String s) {
        try { return (int) Math.round(Double.parseDouble(s) * 1e6); } catch (Exception e) { return 0; }
    }

    /** 常用表里这一颗的 NORAD 号（没写就是 0）。 */
    static int satIdOf(String[] f) {
        try { return f.length > 4 ? Integer.parseInt(f[4]) : 0; } catch (Exception e) { return 0; }
    }

    /** 电台里这颗叫它什么：先按收发频率对常用表，再按 NORAD 号对，最后对已经拉到的星历。 */
    String satInRadioName(Satellite.InRadio r) {
        // 2.23.15：OpenDMR 系的记录里存了名字，先按名字对常用表，比反猜频率准得多
        if (r.name != null && !r.name.trim().isEmpty()) {
            String rn = r.name.trim().toUpperCase(java.util.Locale.US);
            for (String[] f : SAT_FREQ) {
                String fn = f[0].toUpperCase(java.util.Locale.US);
                if (rn.equals(fn) || rn.startsWith(fn + " ") || rn.contains(" " + fn)) return f[0];
            }
        }
        for (String[] f : SAT_FREQ) {
            if (r.rxHz > 0 && mhzHz(f[1]) == r.rxHz && mhzHz(f[2]) == r.txHz) return f[0];
        }
        for (String[] f : SAT_FREQ) {
            if (r.catalogId > 0 && satIdOf(f) == r.catalogId) return f[0];
        }
        synchronized (satTle) {
            for (java.util.Map.Entry<String, Satellite.Record> e : satTle.entrySet()) {
                if (e.getValue() != null && e.getValue().catalogId == r.catalogId) return e.getKey();
            }
        }
        return "";
    }

    /** 界面上这一行怎么叫它：优先用电台里存的名字，其次常用表，最后 NORAD 号。 */
    String satInRadioLabel(Satellite.InRadio r) {
        String nm = satInRadioName(r);
        if (!nm.isEmpty()) return nm;
        if (r.name != null && !r.name.trim().isEmpty()) return oneLine(r.name.trim(), 22);
        return r.catalogId > 0 ? "NORAD " + r.catalogId : "未命名";
    }

    /** 常用表里这一行现在装没装在电台里（装了返回那一条，没装返回 null）。 */
    Satellite.InRadio satInRadioOf(String[] f) {
        int rx = mhzHz(f[1]), tx = mhzHz(f[2]), id = satIdOf(f);
        for (Satellite.InRadio r : satInRadio) {
            if (r.rxHz > 0 && r.rxHz == rx && r.txHz == tx) return r;
        }
        if (id > 0) for (Satellite.InRadio r : satInRadio) if (r.catalogId == id) return r;
        return null;
    }

    /**
     * 2.23.32：电台里这一条在清单里的键。
     * 名字优先（OpenDMR 的记录里就存着名字），其次常用表名，最后退到 NORAD；
     * 这样不在常用表里的那些卫星也能勾、也能数，不会再被当成「不在名单里」吞掉。
     */
    String satKeyOf(Satellite.InRadio r) {
        String nm = satInRadioName(r);
        if (!nm.isEmpty()) return nm;
        if (r.name != null && !r.name.trim().isEmpty()) return r.name.trim();
        if (r.catalogId > 0) return "NORAD " + r.catalogId;
        return "";
    }

    /** 电台里有没有这一键（判断这颗是「电台里原有」还是「要新加」）。 */
    boolean satKeyInRadio(String key) {
        if (key == null || key.isEmpty()) return false;
        for (Satellite.InRadio r : satInRadio) {
            String k = satKeyOf(r);
            if (!k.isEmpty() && k.equalsIgnoreCase(key)) return true;
        }
        return false;
    }

    /** 手上星历里，这个名字（或它的别名）能配上哪一颗；配不上、或重名分不清，都返回 null。 */
    Satellite.Record satTleForKey(String key) {
        if (key == null || key.isEmpty()) return null;
        Satellite.Record t;
        synchronized (satTle) { t = satTle.get(key); }
        if (t != null) return t;
        java.util.List<Satellite.Record> all;
        synchronized (satAll) { all = new java.util.ArrayList<>(satAll); }
        if (all.isEmpty()) return null;
        Satellite.Record hit = null;
        for (Satellite.Record r : all) {
            if (!satAliasHit(r.name, key)) continue;
            if (hit == null) { hit = r; continue; }
            if (hit.catalogId != r.catalogId) return null;   // 重名（GEOSCAN / INNOSAT）：认不出是哪一颗，宁可不认
        }
        return hit;
    }

    /** 电台里这几颗，现在有几颗手上有星历（＝这次真能写下去的颗数上限）。 */
    /** 手上这批星历里按 NORAD 找一颗。 */
    Satellite.Record satTleByCatalog(int cid) {
        if (cid <= 0) return null;
        synchronized (satAll) {
            for (Satellite.Record r : satAll) if (r.catalogId == cid) return r;
        }
        synchronized (satTle) {
            for (Satellite.Record r : satTle.values()) if (r != null && r.catalogId == cid) return r;
        }
        return null;
    }

    /** 2.23.35：电台里每一条这一轮到底认的是哪一颗 —— 手动指定的优先，其次按名字翻 NORAD。 */
    void satResolveRows() {
        satRowTle.clear();
        for (int i = 0; i < satInRadio.size(); i++) {
            Satellite.InRadio r = satInRadio.get(i);
            Satellite.Record t = null;
            Integer cid = satManual.get(i);
            if (cid != null) t = satTleByCatalog(cid);
            if (t == null) t = satTleForKey(satKeyOf(r));
            satRowTle.add(t);
        }
    }

    Satellite.Record satRowTleAt(int i, Satellite.InRadio r) {
        if (i >= 0 && i < satRowTle.size()) return satRowTle.get(i);
        return satTleForKey(satKeyOf(r));
    }

    int satTleReadyCount() {
        satResolveRows();
        int n = 0;
        for (Satellite.Record t : satRowTle) if (t != null) n++;
        return n;
    }

    /** 一句话说清电台里现在是哪几颗。 */
    /**
     * 2.23.22：一级页顶上那一行只留「几颗 + 星历多新」。原来这里把 7 个星名串成一长句，
     * 跟下面逐行明细完全重复，还把写入按钮往下推。
     */
    String satInRadioLine() {
        if (satInRadio.isEmpty()) {
            return satInRadioAt == 0 ? "还没读电台里现在用哪几颗（点下面那行读一次）"
                    : "电台里现在没有卫星（写进去以后这里会列出来）";
        }
        StringBuilder sb = new StringBuilder("电台里现在 " + satInRadio.size() + " 颗：");
        for (int i = 0; i < satInRadio.size(); i++) {
            Satellite.InRadio r = satInRadio.get(i);
            sb.append(i == 0 ? "" : "、").append(satInRadioLabel(r));
        }
        java.util.List<String> unknown = new java.util.ArrayList<>();
        for (Satellite.InRadio r : satInRadio) if (satInRadioName(r).isEmpty()) unknown.add("NORAD " + r.catalogId);
        sb.append("\n这几颗已经替你勾上：只更新星历的话不用重挑，拉到新星历直接写入就行");
        if (!unknown.isEmpty()) {
            sb.append("\n另有 ").append(unknown.size()).append(" 颗常用表里没有（").append(unknown.get(0));
            if (unknown.size() > 1) sb.append(" 等");
            sb.append("）：写入是整表替换，这 ").append(unknown.size()).append(" 颗会被去掉");
        }
        return sb.toString();
    }

    /** 电台里有、连名字都没有的那几颗（只有 NORAD 号和频率）。 */
    java.util.List<Satellite.InRadio> satInRadioUnknown() {
        java.util.List<Satellite.InRadio> out = new java.util.ArrayList<>();
        for (Satellite.InRadio r : satInRadio) {
            String k = satKeyOf(r);
            if (!k.isEmpty() && satTleForKey(k) != null) continue;   // 已经有星历了
            if (r.catalogId <= 0) continue;                          // 没 NORAD 号，按号查也查不了
            out.add(r);
        }
        return out;
    }

    /**
     * 认不出的卫星按 NORAD 号去 CelesTrak 查：查到就有了 TLE，能跟着一起写回去，
     * 不会再被整表替换清掉。查不到就照实说，不编。
     */
    void satFetchUnknown() {
        final java.util.List<Satellite.InRadio> unk = satInRadioUnknown();
        if (unk.isEmpty()) { toastLong("没有要补的"); return; }
        if (satFetching) { toastLong("正在拉，稍等"); return; }
        satFetching = true;
        bg(() -> {
            int got = 0;
            for (Satellite.InRadio r : unk) {
                String[] urls = {
                        "https://celestrak.org/NORAD/elements/gp.php?CATNR=" + r.catalogId + "&FORMAT=TLE",
                        "https://celestrak.com/NORAD/elements/gp.php?CATNR=" + r.catalogId + "&FORMAT=TLE",
                };
                boolean okOne = false;
                for (String u : urls) {
                    if (okOne) break;
                    try {
                        String txt = Remote.fetchText(u, 8000, 15000);
                        if (txt == null || txt.trim().length() < 40) continue;
                        java.util.List<Satellite.Record> one = Satellite.parseTle(txt);
                        if (one.isEmpty()) continue;
                        Satellite.Record rec = one.get(0);
                        boolean dup = false;
                        synchronized (satAll) {
                            for (Satellite.Record x : satAll) if (x.catalogId == rec.catalogId) { dup = true; break; }
                            if (!dup) satAll.add(rec);
                        }
                        String nm = rec.name == null ? "" : rec.name;
                        if (!nm.isEmpty() && !dup) {
                            int already = satCount();
                            if (already < satMax()) satPick2.add(nm);
                        }
                        got++;
                        okOne = true;
                        say("  NORAD " + r.catalogId + " 查到：" + nm + "（" + tleAge(rec.line1) + "）");
                    } catch (Exception e) {
                        say("  NORAD " + r.catalogId + " 没通：" + e.getMessage());
                    }
                }
                if (!okOne) say("  NORAD " + r.catalogId + " 两个源都没查到");
            }
            satFetching = false;
            final int n = got;
            say(n == 0 ? "这几颗按 NORAD 号也没查到星历：换网再试，或拿到 .tle 用「从 .tle 文件写入」"
                    : "补到 " + n + " 颗的星历，已经替你勾上，写入时会一起留住");
            ui(() -> {
                refillSatExtra();
                satCountsRefresh();
                if (n == 0) toastLong("没查到，看日志");
                else toastLong("补到 " + n + " 颗星历");
            });
        });
    }

    /** 读电台现在装的那几颗（连频率、名字、APRS 频率）：只读，不动电台；读完把常用的自动勾上。 */
    void satSyncInRadio(final boolean asked) {
        if (satInRadioBusy) { if (asked) say("正在读，等这一轮完"); return; }
        final Port p = port != null ? port : cable();
        if (p == null) { if (asked) noCable(); return; }
        satInRadioBusy = true;
        bgLine("读写卫星", () -> {
            try {
                // 2.23.15：卫星表在两套地方。OpenDMR 系（含 RadioFoundry / 中文优化版 / Mayhem）在
                // 数据 flash 的块链里，0x26 那条命令它们根本没有（真机日志：命令 0x26 没有回应）；
                // 老 0.10 那套才用 0x26 报 14 字节一条的档位。所以先看是谁，再决定走哪条。
                famKindLive(p);
                if (asked) runOnUiThread(() -> satNote("正在读电台里的卫星… 先看头部"));
                java.util.List<Satellite.InRadio> got = null;
                String blockWhy = null;
                if (famKind() != 2) {
                    // 2.24.2：把电台放回信道页之后，串口是冷线 —— 第一条 52 命令偶尔被吃掉（回 '-'），
                    // 于是 probe 判成不是 OpenDMR 系。这里给两次机会：中间停 0.9 秒再叫一次。
                    for (int attempt = 1; attempt <= 2 && got == null; attempt++) {
                        try {
                            if (attempt > 1) {
                                say("块链读卫星第 1 次没应答，停 0.9 秒再读一次（冷线第一条命令常被吃掉）");
                                Loader.sleep(900);
                                p.resetInput();
                            }
                            if (OpenDmr.probe(p) != null) {
                                got = OpenDmr.satelliteList(p, OpenDmr.customBase(ofBase), (done, max) ->
                                        runOnUiThread(() -> satNote("正在读电台里的卫星… 第 " + done + " / " + max + " 颗")));
                            } else if (attempt == 2) {
                                blockWhy = "两次都没认出 OpenDMR 系（区域 9 没答上来）";
                            }
                        } catch (Throwable t) {
                            blockWhy = em(t);
                            say("按块链读卫星没成：" + blockWhy);
                        }
                    }
                }
                // 2.23.18：已经是 OpenDMR 系就只走块链。它没有 0x26，回落到 0x26 只会再失败一次、
                // 再弹一个「没读出卫星」，把刚刚写成功的事盖成「失败」。
                boolean od = famKind() == 1 || famKind() == 3;
                if (got == null && od) {
                    final String why2 = blockWhy == null ? "块链没读到卫星块" : blockWhy;
                    say("按块链读卫星没成：" + why2);
                    if (asked) runOnUiThread(() -> textSheet("没读出卫星",
                            "这台是 OpenDMR 系，卫星表在块链里，这次没读到：\n" + why2
                                    + "\n\n电台里的数据没动。插好线、回上一层再点一次这一行。"));
                    return;
                }
                if (got == null) {
                    try {
                        got = Satellite.inventoryProfiles(p);
                    } catch (FlashError e) {
                        say("读电台里的卫星失败：" + e.getMessage() + (blockWhy == null ? "" : "（块链那条：" + blockWhy + "）"));
                        final String msg = e.getMessage();
                        final String why = blockWhy;
                        if (asked) runOnUiThread(() -> textSheet("没读出卫星",
                                "两条路都没成：\n· 块链：" + (why == null ? "这台不是 OpenDMR 系，没走" : why)
                                        + "\n· 0x26 档位命令：" + msg + "\n\n"
                                        + "0x26 只对 OpenDMR 0.10 之前那几版有效；现在这台如果已经是新版，"
                                        + "点首页「重识别」认一下族再来。电台没动。"));
                        return;
                    }
                }
                satApplyInRadio(got);
                if (got.isEmpty()) say("读到了，但电台里的卫星表是空的。");
                else say(satInRadioLine().replace("\n", "　"));
            } catch (Throwable t) {
                say("读卫星出错：" + em(t));
                if (asked) runOnUiThread(() -> toastLong("读卫星出错：" + em(t)));
            } finally {
                satInRadioBusy = false;
            }
        });
    }

    /** 收下刚读回来的清单，顺手把常用表里认得出的勾上（已经在勾里的不重复加）。 */
    void satApplyInRadio(final java.util.List<Satellite.InRadio> got) {
        // 2.23.28：整段都在主线程做——以前后台线程先改 satInRadio / satPick，
        // 再 post 一次刷界面，跟主线程改同一批集合，理论上会打架。
        runOnUiThread(() -> {
            boolean keepManual = satInRadio.size() == got.size();
            satInRadio.clear();
            satInRadio.addAll(got);
            if (!keepManual) satManual.clear();   // 行数变了，按行号记的指定就不作数了
            satResolveRows();
            satInRadioAt = (int) (System.currentTimeMillis() / 1000L);
            java.util.List<String> nowIn = new java.util.ArrayList<>();
            for (Satellite.InRadio r : got) {
                String nm = satKeyOf(r);
                if (nm.isEmpty()) continue;
                nowIn.add(nm);
                satPick.add(nm);
            }
            satCountsRefresh();
            refillSatList();
            if (!nowIn.isEmpty()) say("电台里这几颗已勾上：" + nowIn);
        });
    }

    /** 二级页：电台里的卫星全量明细（一级页只列 3 颗，这里放开到底）。 */
    void satInRadioAll() {
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        subBack = true;                 // 卫星页的下层：返回 / 左缘右滑先回卫星页
        subHome = 3;
        unlockScroll();                 // 一级页是锁死的，这一层要能滚
        updateHead(tab);
        TextView back = text("\u2039 卫星 · 回上一层", Theme.acc(), 14);
        back.setPadding(dp(6), dp(2), 0, dp(8));
        back.setOnClickListener(v -> showTab(3));
        body.addView(back);

        LinearLayout c = cardH("电台里 " + satInRadio.size() + " 颗",
                "名字、NORAD、收 / 发、亚音、APRS 收发频率；右边那个点＝手上星历的新鲜度"
                + "（绿 1 天内 / 橙更旧 / 灰没这颗）。点任意一行可以改这一颗的收 / 发 / 亚音。");
        satInRadioBox = new LinearLayout(this);
        satInRadioBox.setOrientation(LinearLayout.VERTICAL);
        satInRadioBox.setPadding(dp(10), 0, dp(10), dp(6));
        c.addView(satInRadioBox);
        body.addView(c);
        satAllPage = true;
        refillSatInRadio();
    }

    /**
     * 2.28.0：点「电台里这几颗」任意一行 → 进来改这一颗的语音收 / 发、亚音、APRS 收 / 发。
     * 只改这一条 100 字节记录里的档位字段（TLE 一个字节都不动），所以不用重发星历、也不动别的星。
     */
    void satEditRow(final int idx) {
        if (idx < 0 || idx >= satInRadio.size()) return;
        final Satellite.InRadio r = satInRadio.get(idx);
        String nm = satInRadioLabel(r);
        Form f = new Form(this);
        Form.Group g = f.group("这一颗的档位");
        EditText[] ft = g.pair("语音 收 MHz", "语音 发 MHz",
                r.rxHz > 0 ? mhz(r.rxHz) : "", r.txHz > 0 ? mhz(r.txHz) : "");
        EditText tone = g.text("亚音", r.toneTenths > 0
                        ? String.format(java.util.Locale.US, "%.1f", r.toneTenths / 10.0) : "",
                "67.0 / 88.5 → 留空＝无");
        EditText[] ap = g.pair("APRS 收 MHz", "APRS 发 MHz",
                r.aprsRxHz > 0 ? mhz(r.aprsRxHz) : "", r.aprsTxHz > 0 ? mhz(r.aprsTxHz) : "");
        g.note("只改这一颗：星历（TLE）原样不动，别的星也不动。"
                + "电台里这一条记录的亚音只有一个字段（收 / 发共用），填多少就是多少。"
                + "写之前会把整块旧内容存到 下载/DM32，写坏能贴回来。");
        AlertDialog dlg = themed()
                .setTitle("改第 " + (idx + 1) + " 颗 · " + nm)
                .setView(scroll(f.view()))
                .setNegativeButton("取消", null)
                .setPositiveButton("写回电台", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String rs = ft[0].getText().toString().trim(), ts = ft[1].getText().toString().trim();
            int rx = mhzHz(rs), tx = mhzHz(ts);
            if (!rs.isEmpty() && rx <= 0) { say("接收频率看不懂：" + rs + "（要像 145.960 这样）"); return; }
            if (!ts.isEmpty() && tx <= 0) { say("发射频率看不懂：" + ts + "（要像 435.250 这样）"); return; }
            if (rx <= 0 && tx <= 0) { say("收 / 发频率至少填一个"); return; }
            String tstr = tone.getText().toString().trim();
            int th = 0;
            if (!tstr.isEmpty()) {
                try {
                    th = (int) Math.round(Double.parseDouble(tstr) * 10);
                } catch (Exception e) {
                    say("亚音要填数字，比如 67.0；不要就留空"); return;
                }
                if (th < 0 || th > 2600) { say("亚音超出常见范围（0–260 Hz）"); return; }
            }
            String ars = ap[0].getText().toString().trim(), ats = ap[1].getText().toString().trim();
            int arx = mhzHz(ars), atx = mhzHz(ats);
            if (!ars.isEmpty() && arx <= 0) { say("APRS 接收频率看不懂：" + ars); return; }
            if (!ats.isEmpty() && atx <= 0) { say("APRS 发射频率看不懂：" + ats); return; }
            dlg.dismiss();
            satWriteOne(idx, rx, tx, th, arx, atx);
        }));
        dlg.show();
        sizeDialog(dlg);
    }

    /** 只写这一颗的档位：块里就地改，写完回读这一条记录逐字节核对。 */
    void satWriteOne(final int idx, final int rx, final int tx, final int tone,
                     final int aprx, final int aptx) {
        if (lockBusy) { say("还有活儿在跑，等它完了再点"); toastLong("还有活儿在跑，等一下"); return; }
        final int cd = OpenDmr.customBase(ofBase);
        bgLine("读写卫星", () -> {
            Port p = port != null ? port : cable();
            if (p == null) { noCable(); return; }
            try {
                famKindLive(p);
                if (OpenDmr.probe(p) == null) {
                    fail("这一颗没写进去", "这台不是 OpenDMR 系（卫星表不在块链里），逐颗改只认 OpenDMR 这套布局；"
                            + "要整表换就用上面那颗「写入」。电台没动。");
                    return;
                }
                // 2.28.1：块读 12 KB，线路上偶尔回半截（真机见过 0x21200 那一片回一堆噪声），
                // 这种错重试就能过；「块不存在 / 这颗是空的 / 格式对不上」重试没意义，直接抛。
                String res = null;
                FlashError last = null;
                for (int attempt = 1; attempt <= 3 && res == null; attempt++) {
                    try {
                        if (attempt > 1) {
                            say("第 " + (attempt - 1) + " 次没写成，停 0.6 秒清一下缓冲再试");
                            Loader.sleep(600);
                            p.resetInput();
                        }
                        res = OpenDmr.patchSatProfile(p, cd, idx, rx, tx, tone, aprx, aptx,
                                (oldB, at) -> say("写前存了一份旧卫星块："
                                        + save("OpenDMR卫星块旧内容_" + stamp() + ".bin", oldB)));
                    } catch (FlashError e) {
                        last = e;
                        String m = e.getMessage() == null ? "" : e.getMessage();
                        if (m.contains("还没有卫星块") || m.contains("是空的") || m.contains("格式对不上")
                                || m.contains("超出") || m.contains("亚音") || m.contains("频率不能")) throw e;
                    }
                }
                if (res == null) throw last == null ? new FlashError("这一颗没写进去") : last;
                say(res);
                runOnUiThread(() -> {
                    if (idx < satInRadio.size()) {
                        Satellite.InRadio x = satInRadio.get(idx);
                        x.rxHz = rx;
                        x.txHz = tx;
                        x.toneTenths = tone;
                        x.aprsRxHz = aprx;
                        x.aprsTxHz = aptx;
                    }
                    satCountsRefresh();
                    toastLong("第 " + (idx + 1) + " 颗改好了，回读一致");
                });
                wrapUpRadio();
            } catch (FlashError e) {
                fail("这一颗没写进去", e.getMessage());
            } catch (Throwable t) {
                fail("这一颗没写进去", String.valueOf(t));
            }
        });
    }


    /** 二级页：卫星星历（常用表 + 本次拉到的全量），「‹ 卫星 · 回上一层」回来。 */
    void satAlmanac() {
        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        // 2.23.25：这一屏是卫星页的二级页。以前返回键 / 左缘右滑不认这层（subBack 没置），
        // 一划就按「tab != 0」跳回首页。登记成 subHome = 3，返回先回卫星页。
        subBack = true;
        subHome = 3;
        unlockScroll();                 // 一级页是锁死的，这一层要能滚
        updateHead(tab);                // 页头跟着改成「‹ 卫星」
        TextView back = text("\u2039 卫星 · 回上一层", Theme.acc(), 14);
        back.setPadding(dp(6), dp(2), 0, dp(8));
        back.setOnClickListener(v -> showTab(tab == 3 ? 3 : 2));
        body.addView(back);

        LinearLayout c1 = cardH("勾选清单",
                "以电台为准：电台里有几颗就列几颗，名字和收发都用它自己那份；还没读电台才列常用 "
                + SAT_FREQ.length + " 颗。\n"
                + "点一行勾 / 取消：右边 ✓ 选中、○ 没选。标「无星历」的要先回上一层拉一次；「查不到」是这颗在 CelesTrak 里已经没有对应条目了。\n"
                + satCapNote() + "。");
        satListHead = new TextView(this);
        satListHead.setTextSize(13);
        satListHead.setTextColor(Theme.sub2());
        satListHead.setPadding(dp(6), dp(2), dp(6), dp(6));
        c1.addView(satListHead);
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

        satWriteBtn = bigButton(satWriteLabel(), C_BLUE, v -> satWritePicked());
        body.addView(satWriteBtn);
    }

    /**
     * 2.23.35：给电台里某一条挑一颗星。
     * 固件只存 8 字节名字、不存 NORAD，改了名 / 同名的星座（GEOSCAN×6、INNOSAT×2）按名字认不出来，
     * 就在这里从这次拉到的全量里点一颗，认好以后写入就用它的星历。
     */
    void satPickFor(final int idx) {
        if (idx < 0 || idx >= satInRadio.size()) { toastLong("清单刚变过，回上一层再看"); return; }
        java.util.List<Satellite.Record> all;
        synchronized (satAll) { all = new java.util.ArrayList<>(satAll); }
        if (all.isEmpty()) { toastLong("先回上一层「在线拉取星历」"); return; }

        final Satellite.InRadio in = satInRadio.get(idx);
        String key = satKeyOf(in);
        Satellite.Record cur = satRowTleAt(idx, in);
        satPickTemp = satManual.containsKey(idx) ? satManual.get(idx)
                : (cur == null ? 0 : cur.catalogId);

        body.removeAllViews();
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
        subBack = true;
        subHome = 3;
        satPickPage = true;
        unlockScroll();
        updateHead(tab);
        TextView back = text("\u2039 勾选清单 · 回上一层", Theme.acc(), 14);
        back.setPadding(dp(6), dp(2), 0, dp(8));
        back.setOnClickListener(v -> { satPickPage = false; satAlmanac(); });
        body.addView(back);

        LinearLayout c1 = cardH("给第 " + (idx + 1) + " 条挑一颗", "");
        TextView who = text((key.isEmpty() ? "未命名" : key)
                + (in.rxHz > 0 ? String.format(java.util.Locale.US, "　收 %.5f / 发 %.5f",
                in.rxHz / 1e6, in.txHz / 1e6) : "　频率没读到"), Theme.txt(), 13);
        who.setPadding(dp(6), 0, dp(6), dp(2));
        c1.addView(who);
        TextView tip = text("这一行在星历里认不准，从下面挑一颗对上；点一行是选中，再点底下「认这颗」。",
                Theme.sub2(), 12);
        tip.setPadding(dp(6), 0, dp(6), dp(8));
        c1.addView(tip);
        satPickBox = new LinearLayout(this);
        satPickBox.setOrientation(LinearLayout.VERTICAL);
        c1.addView(satPickBox);
        body.addView(c1);
        refillSatPickRows();

        TextView clear = text(satManual.containsKey(idx) ? "取消指定（回到「分不清」）" : "先不指定，回上一层", C_RED, 14);
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(dp(10), dp(16), dp(10), dp(16));
        clear.setOnClickListener(v -> {
            satManual.remove(idx);
            satResolveRows();
            satPickPage = false;
            satAlmanac();
            toastLong(satManual.containsKey(idx) ? "已取消" : "没动这一条");
        });
        body.addView(clear);

        body.addView(bigButton("认这颗", C_BLUE, v -> {
            if (satPickTemp <= 0) { toastLong("先在下面点一颗"); return; }
            satManual.put(idx, satPickTemp);
            satResolveRows();
            final int cid = satPickTemp;
            satPickPage = false;
            satAlmanac();
            toastLong("第 " + (idx + 1) + " 条 → NORAD " + cid);
        }));
    }

    /** 挑星页的列表：这次拉到的每一颗，选中的那个右边实心点。 */
    void refillSatPickRows() {
        if (satPickBox == null) return;
        satPickBox.removeAllViews();
        java.util.List<Satellite.Record> all;
        synchronized (satAll) { all = new java.util.ArrayList<>(satAll); }
        for (final Satellite.Record r : all) {
            boolean sel = r.catalogId == satPickTemp;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setBackground(round(sel ? Theme.rowOn() : Theme.inner(), 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(5);
            row.setLayoutParams(rlp);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            String nm = r.name == null ? "?" : r.name;
            col.addView(text(nm, Theme.txt(), 14));
            col.addView(text("NORAD " + r.catalogId + "　· " + tleAge(r.line1), Theme.sub3(), 11));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView dot = new TextView(this);
            dot.setText(sel ? "\u25CF" : "\u25CB");
            dot.setTextSize(16);
            dot.setGravity(Gravity.CENTER);
            dot.setTextColor(sel ? Theme.acc() : Theme.sub3());
            dot.setPadding(dp(8), 0, dp(4), 0);
            row.addView(dot, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOnClickListener(v -> {
                satPickTemp = r.catalogId;
                refillSatPickRows();
            });
            satPickBox.addView(row);
        }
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
                    if (satCount() >= satMax()) { toastLong("这台最多 " + satMax() + " 颗，先取消几颗"); return; }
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
            int rReady = 0, rAll = satInRadio.size();
            for (Satellite.InRadio ir : new java.util.ArrayList<>(satInRadio)) {
                String k = satKeyOf(ir);
                if (!k.isEmpty() && satTleForKey(k) != null) rReady++;
            }
            final int n = hit, rd = rReady, ra = rAll;
            say("星历到手：" + all.size() + " 颗"
                    + (ra == 0 ? "；常用表里配上 " + n + " 颗" : "；电台里 " + ra + " 颗认得出 " + rd + " 颗"));
            ui(() -> {
                satTleNote = ra == 0
                        ? "星历已更新 · " + n + " 颗可写（再点重拉）"
                        : "星历已更新 · 电台 " + ra + " 颗里能写 " + rd + " 颗";
                satResolveRows();
                refillSatList();
                refillSatExtra();
                satCountsRefresh();
                toastLong((ra == 0 ? n : rd) == 0 ? "星历到手，但一颗都没配上" : "星历到手，能写 " + (ra == 0 ? n : rd) + " 颗");
            });
        });
    }

    void satWritePicked() {
        if (satWillWrite() == 0 && satCount() > 0) {   // 勾着但没星历：别弹「选中的还没星历」，直接去拉
            say("勾的这几颗手上还没星历，先去拉一次。");
            satFetchTle();
            return;
        }
        java.util.List<Satellite.Record> recs = new java.util.ArrayList<>();
        java.util.List<Satellite.Profile> profs = new java.util.ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();   // 同一颗星别写两遍
        int skip = 0;
        // 1) 电台里原有那几颗：原位保留它自己的收 / 发 / 亚音，只把星历换成新的
        satResolveRows();
        for (int row = 0; row < satInRadio.size(); row++) {
            Satellite.InRadio in = satInRadio.get(row);
            String k = satKeyOf(in);
            if (k.isEmpty() || !satPick.contains(k)) continue;
            Satellite.Record t = satRowTleAt(row, in);
            if (t == null) { skip++; continue; }
            if (recs.size() >= satMax()) { skip++; continue; }
            seen.add(t.catalogId);          // 电台里同名的几条（SO-50 两条这种）各自保留，不去重
            Satellite.Profile p = new Satellite.Profile();
            p.catalogId = t.catalogId;
            p.rxHz = in.rxHz;
            p.txHz = in.txHz;
            p.toneTenths = in.toneTenths;
            recs.add(t);
            profs.add(p);
        }
        // 2) 常用表里拿来新加的（电台里还没有的那几颗）
        synchronized (satTle) {
            for (String[] f : SAT_FREQ) {
                if (!satPick.contains(f[0])) continue;
                if (satKeyInRadio(f[0])) continue;
                Satellite.Record r = satTle.get(f[0]);
                if (r == null) { skip++; continue; }
                if (recs.size() >= satMax()) { skip++; continue; }    // 上限按固件自己报的容量
                if (!seen.add(r.catalogId)) continue;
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
                if (recs.size() >= satMax()) { skip++; continue; }
                if (!seen.add(r.catalogId)) continue;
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
        // 整表替换：电台里现在这几位不在新名单里的话，写下去就没了，先问一句
        java.util.List<Satellite.InRadio> lost = satLostList(recs);
        if (!lost.isEmpty()) { askSatLostThen(lost, recs, profs); return; }
        doSatWrite(recs, profs);
    }

    /**
     * 2.23.33：这次要写的名单里，电台现在这几位还剩几条？
     * 一条一条配：名字先翻成 NORAD，再在名单里找同号的那条（同名两条各配各的）。
     * 配不上的才算「会少掉」——不再拿收频率当身份，145.80000 这种公共频率一撞一大片。
     */
    java.util.List<Satellite.InRadio> satLostList(java.util.List<Satellite.Record> recs) {
        boolean[] used = new boolean[recs.size()];
        java.util.List<Satellite.InRadio> lost = new java.util.ArrayList<>();
        satResolveRows();
        for (int row = 0; row < satInRadio.size(); row++) {
            Satellite.InRadio r = satInRadio.get(row);
            String key = satKeyOf(r);
            Satellite.Record t = satRowTleAt(row, r);
            int hit = -1;
            if (t != null) {
                for (int i = 0; i < recs.size(); i++) {
                    if (!used[i] && recs.get(i).catalogId == t.catalogId) { hit = i; break; }
                }
            }
            if (hit < 0 && r.catalogId > 0) {
                for (int i = 0; i < recs.size(); i++) {
                    if (!used[i] && recs.get(i).catalogId == r.catalogId) { hit = i; break; }
                }
            }
            if (hit < 0 && !key.isEmpty()) {   // 星历里没有这一号时，按名字认一次（只认完全同名）
                String k = key.toUpperCase(java.util.Locale.US);
                for (int i = 0; i < recs.size(); i++) {
                    if (used[i]) continue;
                    String xn = recs.get(i).name == null ? "" : recs.get(i).name.trim().toUpperCase(java.util.Locale.US);
                    if (xn.equals(k)) { hit = i; break; }
                }
            }
            if (hit >= 0) used[hit] = true; else lost.add(r);
        }
        return lost;
    }

    /** 这次写的名单里没有电台现有的那几颗：把话说清、让人自己选，别静默清掉。 */
    void askSatLostThen(final java.util.List<Satellite.InRadio> lost,
                        final java.util.List<Satellite.Record> recs,
                        final java.util.List<Satellite.Profile> profs) {
        StringBuilder sb = new StringBuilder("电台里现在这几颗，这次的名单里没有：\n");
        int unk = 0;
        for (Satellite.InRadio r : lost) {
            String nm = satInRadioName(r);
            if (nm.isEmpty() && r.name != null && !r.name.trim().isEmpty()) nm = r.name.trim();   // 电台里存的那个 8 字节名
            sb.append("· ").append(nm.isEmpty() ? "NORAD " + r.catalogId : nm);
            if (nm.isEmpty()) { unk++; sb.append("（常用表里没有）"); }
            if (r.rxHz > 0) {
                sb.append("　").append(String.format(java.util.Locale.US, "收 %.5f / 发 %.5f",
                        r.rxHz / 1e6, r.txHz / 1e6));
            }
            sb.append("\n");
        }
        sb.append("\n写卫星是整表替换：写下去这几颗就从电台里没了。");
        if (unk > 0) {
            sb.append("\n要留住它们，先回上一层点「给这 ").append(unk)
                    .append(" 颗补星历」（按 NORAD 号查），查到会自动勾上。");
        }
        final java.util.List<MenuItem> items = new java.util.ArrayList<>();
        items.add(new MenuItem("照写（会去掉这 " + lost.size() + " 颗）",
                "名单就按你现在勾的来，电台里多出来的那几颗一起清掉。", C_RED,
                () -> doSatWrite(recs, profs)));
        items.add(new MenuItem("先不写", "退回去，先把这几颗补上再写。", C_GREY, () -> { }));
        menuSheet("会少掉 " + lost.size() + " 颗", sb.toString(), items);
    }

    /** 真写：这里开始才动电台。 */
    void doSatWrite(final java.util.List<Satellite.Record> recs, final java.util.List<Satellite.Profile> profs) {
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

    /** 问固件：卫星协议版本 + 最多存几颗。每个固件不一样，问到就把上限换掉。 */
    /** 上限那一行的话，两处共用：OpenDMR 块链按块长算，0x26 系按固件自报。 */
    void satCapNote(String text) {
        if (satCapText == null) return;
        satCapText.setText(text);
        satCapText.setTextColor(Theme.ok());
        if (satWriteBtn != null) satWriteBtn.setText(satAllPage ? satWriteLabel() : satPairWriteLabel());
        satCountsRefresh();
    }

    void satProbeCap(final boolean loud) {
        if (satCapProbing) return;
        if (famKind() == 2) {                     // WaveX：WXTL 176 字节一条，固定 10
            satCap = 10;
            satVer = 0;
            return;
        }
        if (famKind() == 1 || famKind() == 3) {    // OpenDMR 系：没有 0x26，别去问，问了只会打「问不到」
            satCap = 25;
            satVer = 0;
            runOnUiThread(() -> satCapNote("这块能放 25 颗（OpenDMR 卫星块 2520 字节 · 一条 100 字节）"));
            return;
        }
        satCapProbing = true;
        bg(() -> {
            try {
                Port p = port != null ? port : cable();
                if (p == null) {
                    if (loud) noCable();
                    return;
                }
                int[] vc = Satellite.caps(p);
                satVer = vc[0];
                satCap = vc[1];
                say("固件说：卫星协议 v" + satVer + "，最多存 " + satCap + " 颗");
                runOnUiThread(() -> {
                    if (satCapText != null) {
                        satCapText.setText("这台固件最多存 " + satCap + " 颗（卫星协议 v"
                                + satVer + "），勾选上限按它走。");
                        satCapText.setTextColor(Theme.ok());
                    }
                    if (satWriteBtn != null) satWriteBtn.setText(satAllPage ? satWriteLabel() : satPairWriteLabel());
                    satCountsRefresh();
                });
            } catch (Throwable t) {
                say("问不到卫星上限（" + em(t) + "）：这一页先按 10 颗算，插好线再进来一次就会问。");
                if (loud) toastLong("问不到卫星上限，先按 10 颗算");
            } finally {
                satCapProbing = false;
            }
        });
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
                    String pr = OpenDmr.protocol(p, OpenDmr.customBase(ofBase));
                    // 2.20.69：这段块结构是 OpenDMR 那套，RadioFoundry / 中文优化版通用；
                    // 标题按当前这台写，并且把「块能放 25 颗」和「固件自报上限」对齐，别让人以为是两套数。
                    final String fam = famOf();
                    if (pr.startsWith("OpenDMR 系：")) pr = fam + " 系：" + pr.substring("OpenDMR 系：".length());
                    StringBuilder sb = new StringBuilder();
                    sb.append("当前这台：").append(fam).append(" 系");
                    if (satVer > 0) sb.append(" · 卫星协议 v").append(satVer);
                    if (satCap > 0) sb.append(" · 固件自报上限 ").append(satCap).append(" 颗");
                    sb.append('\n').append(pr);
                    if (satCap > 0 && satCap != 25) {
                        sb.append("\n注：块结构本身能放 25 颗，这台固件只认 ").append(satCap)
                                .append(" 颗；写入按小的那个来。");
                    } else if (satCap <= 0) {
                        sb.append("\n注：这台还没报上限，写入先按 10 颗算。");
                    }
                    final String body = sb.toString();
                    say(body);
                    runOnUiThread(() -> textSheet("固件卫星协议", body));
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
                // 2.23.33：按页面已经认出的族走。原先每次都现场 probeQuick / OpenDmr.probe，
                // 串口里留着上一轮的字节时两条探测都会失手，于是一台 OpenDMR 掉到 RadioFoundry 的
                // A5 5A 那套协议上去写卫星——那是最不该发生的事。
                int fk = famKindLive(p);
                if (fk < 0) {   // 真没认出来才现场探
                    if (WaveX.probeQuick(p) != null) fk = 2;
                    else if (OpenDmr.probe(p) != null) fk = 1;
                }
                if (fk == 2) {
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
                    satRememberWritten(recs, profs);
                    return;
                }
                if (fk == 1) {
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
                    satRememberWritten(recs, profs);
                    try {
                        final String again = OpenDmr.satellites(p, OpenDmr.customBase(ofBase));
                        runOnUiThread(() -> textSheet("写完后电台里的卫星", again));
                    } catch (FlashError ignored) {
                    }
                    wrapUpRadio();
                    return;
                }
                if (fk != 3) {   // 原厂 CPS 在线 / 还没认出族：卫星表不是这套 A5 5A 协议，别乱写
                    fail("卫星没写进去", fk < 0 ? "这台还没认出是哪一族，写卫星先停下，回上层点「重识别」"
                            : "这台是原厂固件，卫星表不走这套协议，先别写");
                    return;
                }
                Satellite.push(p, recs, profs, this::say);
                say("卫星写入完成，回读一致。");
                satRememberWritten(recs, profs);
                wrapUpRadio();
            } catch (FlashError e) {
                fail("卫星没写进去", e.getMessage());
            } catch (Throwable t) {
                fail("卫星写入出错", String.valueOf(t));
            }
        });
    }

    /** 刚写进去的就是电台现在装的那几颗：清单就地记下，页面不用等下一次读。 */
    void satRememberWritten(java.util.List<Satellite.Record> recs, java.util.List<Satellite.Profile> profs) {
        java.util.List<Satellite.InRadio> now = new java.util.ArrayList<>();
        for (int i = 0; i < recs.size() && i < profs.size(); i++) {
            Satellite.InRadio r = new Satellite.InRadio();
            r.catalogId = recs.get(i).catalogId;
            r.rxHz = profs.get(i).rxHz;
            r.txHz = profs.get(i).txHz;
            r.toneTenths = profs.get(i).toneTenths;
            now.add(r);
        }
        satApplyInRadio(now);
    }

    static final String[][] SAT_FREQ = {
            {"ISS", "145.800", "145.990", "", "25544"},
            {"SO-50", "436.795", "145.850", "670", "27607"},
            {"AO-91", "145.960", "435.250", "670", "43017"},
            {"AO-92", "145.880", "435.350", "670", "43137"},
            {"PO-101", "145.900", "437.500", "", "43678"},
            {"AO-7", "145.950", "432.150", "", "7530"},
            {"FO-29", "435.800", "145.900", "", "24278"},
            {"RS-44", "145.965", "435.610", "", "44909"},
            {"AO-27", "436.795", "145.850", "", "22825"},
            {"AO-73", "145.975", "435.150", "", "39444"},
            {"EO-88", "145.965", "435.655", "", "42017"},
            {"CAS-4A", "145.855", "435.220", "", "42761"},
            {"CAS-4B", "145.925", "435.280", "", "42759"},
            {"XW-2A", "145.665", "435.030", "", "40903"},
            {"XW-2B", "145.725", "435.090", "", "40911"},
            {"XW-2C", "145.795", "435.150", "", "40906"},
            {"XW-2D", "145.835", "435.190", "", "40907"},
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
        c.addView(button("开始自检", v -> bgLine("自检", () -> {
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
        c2.addView(button("保存日志到「下载/DM32/日志」", v -> bg(() -> {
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

        aboutTip(box);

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

    /**
     * 关于页里的「赞赏」一块：一张码 + 一句话。点图放大，放大页可以直接存相册，
     * 存完去微信「从相册选取」长按识别就行（在 App 里长按是不认的，认的是微信自己的图片识别）。
     */
    void aboutTip(final LinearLayout box) {
        TextView h = text("赞赏 · 请我喝杯茶", Theme.txt(), 15);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(18), 0, 0);
        box.addView(h);

        TextView p = text("一个人写的工具箱，免费、开源、不联网、不上传、不插广告。"
                + "哪天它替你救回一台刷坏的电台，或者省下半个晚上的折腾，就可以请我喝杯茶。", Theme.sub(), 13);
        p.setLineSpacing(dp(4), 1f);
        p.setPadding(0, dp(6), 0, dp(6));
        box.addView(p);

        TextView p2 = text("不请也照样全功能——码表、卫星、刷机、字库，一个字节都不会锁。", Theme.sub(), 12);
        p2.setLineSpacing(dp(4), 1f);
        p2.setPadding(0, 0, 0, dp(10));
        box.addView(p2);

        final Bitmap bm;
        try {
            bm = BitmapFactory.decodeStream(getAssets().open("tip_jay.png"));
        } catch (Throwable t) {
            return;                    // 图没打进包就整块不显示，不留空壳
        }
        if (bm == null) return;

        int side = dp(168);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bm);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setAdjustViewBounds(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(side, side);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(iv, lp);
        iv.setOnClickListener(v -> showTipBig(bm));

        TextView tap = text("点图放大 · 放大页可以直接存进相册", Theme.sub(), 12);
        tap.setGravity(Gravity.CENTER);
        tap.setPadding(0, dp(8), 0, 0);
        box.addView(tap);
    }

    /** 赞赏码放大页：图 + 存相册 + 关掉。 */
    void showTipBig(final Bitmap bm) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(Theme.card(), 20));
        int pad = dp(18);
        box.setPadding(pad, dp(16), pad, dp(12));

        TextView h = text("谢谢你把它用起来", Theme.txt(), 16);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setGravity(Gravity.CENTER);
        box.addView(h);

        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bm);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setAdjustViewBounds(true);
        TextView sub = text("图里那台车是我常骑的那台，码也是这一路写出来的。", Theme.sub(), 12);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, 0);
        box.addView(sub);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.addView(iv, lp);

        TextView tip = text("微信 / 支付宝「扫一扫」对着屏幕就行；想留在手机上，点下面存进相册，再在微信里长按这张图识别。", Theme.sub(), 12);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(8), 0, dp(4));
        box.addView(tip);

        final AlertDialog[] dh = new AlertDialog[1];
        Button sv2 = bigButton("存到相册", C_GREEN, v -> saveTip(bm));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        box.addView(sv2, lp2);

        TextView close = text("关掉", Theme.sub(), 16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(12), 0, dp(2));
        close.setOnClickListener(v -> {
            if (dh[0] != null) dh[0].dismiss();
        });
        box.addView(close);

        dh[0] = themed().setView(box).create();
        dh[0].setOnShowListener(x -> {
            if (dh[0].getWindow() != null) dh[0].getWindow().setBackgroundDrawable(round(Theme.bg(), 20));
        });
        dh[0].show();
    }

    /** 把赞赏码存进相册；相册写不进就退回「下载/DM32」。 */
    void saveTip(Bitmap bm) {
        String msg;
        try {
            String u = MediaStore.Images.Media.insertImage(getContentResolver(), bm,
                    "DM32_赞赏码_" + stamp(), "DM32 工具箱 · 赞赏码");
            msg = (u == null || u.isEmpty())
                    ? "相册没写进去，换「下载/DM32」再试一次"
                    : "已存到相册，去微信「相册」里长按这张图";
        } catch (Throwable t) {
            try {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
                msg = "相册写不进（" + t.getMessage() + "），已存到：" + save("赞赏码.png", bo.toByteArray());
            } catch (Throwable t2) {
                msg = "没存成：" + t2.getMessage();
            }
        }
        toastLong(msg);
    }

    /**
     * 查最新版本：几路镜像挨着问，谁先答用谁。
     * 国内直连 raw.githubusercontent 十有八九被掐，所以先走不带缓存的反代，再走 jsDelivr、raw，最后才碰 API。
     * 全都不通时，把每一路的失败原因摆出来，并回放上次查到的版本，别只丢一句“读不到”。
     */
    void checkUpdate(final TextView out0, final Button btn0) {
        checkUpdate(out0, btn0, false);
    }

    /**
     * 查最新版本：几路挨着问，问到不旧于本机的值就收手；旧缓存值不会盖住更高的版本。
     * 顺序按实时性排：反代（60 秒缓存）→ 另一个反代 → 直连 raw → tag atom → API（匿名常 403）→ jsDelivr 兜底。
     * jsDelivr 的 @main 带 12 小时 CDN 缓存，刚发的版本可能还读到旧的，所以放最后、只当兜底。
     * silent=true（启动自动查）：不往页面上写、没问到也不打扰，只在查到新版时弹窗。
     */
    void checkUpdate(final TextView out0, final Button btn0, final boolean silent) {
        final TextView out = out0 != null ? out0 : updTv();
        final Button btn = btn0 != null ? btn0 : updBtn();
        btn.setEnabled(false);
        if (!silent) out.setText("更新：正在问版本…");
        bg(() -> {
            String[][] m = {
                    {"https://gh-proxy.com/https://raw.githubusercontent.com/jjay436/dm32-toolbox/main/AndroidManifest.xml", "gh-proxy", "manifest"},
                    {"https://ghproxy.net/https://raw.githubusercontent.com/jjay436/dm32-toolbox/main/AndroidManifest.xml", "ghproxy.net", "manifest"},
                    {"https://raw.githubusercontent.com/jjay436/dm32-toolbox/main/AndroidManifest.xml", "raw", "manifest"},
                    {"https://github.com/jjay436/dm32-toolbox/tags.atom", "atom", "atom"},
                    {"https://api.github.com/repos/jjay436/dm32-toolbox/releases/latest", "API", "tag"},
                    // 兜底：缓存最长，可能给旧版本号
                    {"https://cdn.jsdelivr.net/gh/jjay436/dm32-toolbox@main/AndroidManifest.xml", "jsDelivr", "manifest"},
            };
            String latest = "";
            String via = "";
            StringBuilder why = new StringBuilder();
            for (String[] one : m) {
                try {
                    String body = Remote.fetchText(one[0], 6000, 8000);
                    String v = rawVer(body);
                    if (v.isEmpty() && "tag".equals(one[2])) v = firstVer(body, "\"tag_name\"");
                    if (v.isEmpty() && "atom".equals(one[2])) v = atomVer(body);
                    if (!v.isEmpty()) {
                        // 取问到的最大值：缓存链路给的旧版本号不能把新的盖掉
                        if (latest.isEmpty() || cmpVer(v, latest) > 0) {
                            latest = v;
                            via = one[1];
                        }
                        if (cmpVer(latest, verName()) >= 0) break;   // 已经不旧于本机，后面几路不用再问
                    } else {
                        why.append(one[1]).append("：没挑出版本号；");
                    }
                } catch (Throwable t) {
                    String e2 = String.valueOf(t.getMessage());
                    if (e2.length() > 26) e2 = e2.substring(0, 26) + "…";
                    why.append(one[1]).append("：").append(e2).append("；");
                }
            }
            String msg;
            if (!latest.isEmpty()) {
                int c = cmpVer(latest, verName());
                if (c > 0) {
                    msg = "有新版本 " + latest + "（这台是 " + verName() + "）· 来源 " + via
                            + "\n点上面那颗按钮，就在 App 里下载装好。";
                } else if (c == 0) {
                    msg = "已经是最新的 " + verName() + "（远端 " + latest + "）· 来源 " + via;
                } else {
                    msg = "问到的是 " + latest + "，比这台（" + verName() + "）还旧 · 来源 " + via
                            + "\n多半是镜像缓存还没刷（jsDelivr 缓 12 小时）。换移动数据、或过一会儿再点一次。";
                }
                getSharedPreferences("dm32", MODE_PRIVATE).edit()
                        .putString("upd.ver", latest).putString("upd.via", via)
                        .putLong("upd.at", System.currentTimeMillis()).apply();
            } else {
                android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
                String was = sp.getString("upd.ver", "");
                String wasVia = sp.getString("upd.via", "");
                long at = sp.getLong("upd.at", 0);
                String when = at == 0 ? "" : new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                        .format(new java.util.Date(at));
                StringBuilder b = new StringBuilder("一路都没问到版本号（六条路都试过了）。\n");
                b.append(why);
                if (!was.isEmpty()) {
                    b.append("\n上次查到：" ).append(was).append(wasVia.isEmpty() ? "" : "（" + wasVia + "）")
                            .append(when.isEmpty() ? "" : " · " + when);
                }
                b.append("\n换成移动数据或另一个 Wi-Fi、或者开代理再点一次；也可以直接点下面「打开 GitHub 仓库」看。");
                msg = b.toString();
            }
            final String m2 = msg;
            final String fv = latest;
            final String fvia = via;
            final boolean newer = !fv.isEmpty() && cmpVer(fv, verName()) > 0;
            runOnUiThread(() -> {
                if (!silent || newer) out.setText("更新：" + m2);
                btn.setEnabled(true);
                if (newer) {
                    updNewer = fv;
                    updNewerVia = fvia;
                    btn.setText("下载并安装 " + fv);
                    btn.setOnClickListener(v -> downloadUpdate(out, (Button) v));
                    android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
                    // 同一版点过「以后再说」就别每次开页都弹；出了更新的版本还会再弹
                    if (!fv.equals(sp.getString("upd.skip", ""))) offerUpdate(fv, fvia, out, btn);
                }
            });
        });
    }

    /** 启动自动查版本时用的「影子」控件：页面不在眼前，也得让下游代码有东西可写。 */
    TextView updSinkTv;
    Button updSinkBtn;

    TextView updTv() {
        if (updSinkTv == null) updSinkTv = new TextView(this);
        return updSinkTv;
    }

    Button updBtn() {
        if (updSinkBtn == null) {
            updSinkBtn = new Button(this);
            updSinkBtn.setEnabled(false);
        }
        return updSinkBtn;
    }

    /** 启动后静默问一次版本：24 小时内只问一次，查到新版就弹，没问到不打扰。 */
    void autoCheckUpdate() {
        android.content.SharedPreferences sp = getSharedPreferences("dm32", MODE_PRIVATE);
        long at = sp.getLong("upd.at", 0);
        if (at > 0 && System.currentTimeMillis() - at < 24L * 3600 * 1000) return;
        getWindow().getDecorView().postDelayed(() -> {
            try {
                checkUpdate(null, null, true);
            } catch (Throwable ignore) {
            }
        }, 2600);
    }

    // ---- 自更新：查到新版 → 弹一下 → 在 App 里下安装包 → 交给系统装着 ----
    // 以前查到新版只会在文字里写「去仓库下」，等于把最后一步又推回给人。这里把下载和安装都接了。

    /** 查到的新版本号 / 来源；空表示没查到或已是最新。 */
    String updNewer = "", updNewerVia = "";
    /** 已经下好的安装包（同一版不用下第二遍）。 */
    java.io.File updApk;
    boolean updDling;

    /** 有新版本时弹一次：立即更新 / 以后再说。 */
    void offerUpdate(final String ver, final String via, final TextView out, final Button btn) {
        themed().setTitle("有新版本 " + ver)
                .setMessage("这台是 " + verName() + "，远端已经是 " + ver + "（来源 " + via + "）。\n\n"
                        + "点「立即更新」就在 App 里把安装包下下来（约 1.3 MB），下完直接交给系统安装，"
                        + "装完还是同一个包名和签名，码表和备份都不动。\n\n"
                        + "不想现在装就点「以后再说」，这个版本不会再问，下次出新的还会提醒。")
                .setNegativeButton("以后再说", (d, w) -> getSharedPreferences("dm32", MODE_PRIVATE)
                        .edit().putString("upd.skip", ver).apply())
                .setPositiveButton("立即更新", (d, w) -> downloadUpdate(out, btn))
                .show();
    }

    /** 把安装包下到 cache，然后交给系统装。三路镜像挨着试，谁通用谁。 */
    void downloadUpdate(final TextView out, final Button btn) {
        if (updDling) {
            toastLong("正在下，等一下");
            return;
        }
        if (updApk != null && updApk.exists() && updApk.length() > 200 * 1024) {
            installUpdate();
            return;
        }
        if (updNewer.isEmpty()) {
            checkUpdate(out, btn);
            return;
        }
        final String ver = updNewer;
        final String[] urls = {
                "https://gh-proxy.com/https://github.com/jjay436/dm32-toolbox/releases/download/v" + ver + "/dm32-native.apk",
                "https://github.com/jjay436/dm32-toolbox/releases/download/v" + ver + "/dm32-native.apk",
                "https://ghproxy.net/https://github.com/jjay436/dm32-toolbox/releases/download/v" + ver + "/dm32-native.apk",
        };
        updDling = true;
        btn.setEnabled(false);
        if (out == updSinkTv) toastLong("正在下载 " + ver + "（约 1.3 MB），下完直接叫系统安装");
        out.setText("更新：正在下 " + ver + "…");
        bg(() -> {
            byte[] data = null;
            StringBuilder why = new StringBuilder();
            for (int i = 0; i < urls.length && data == null; i++) {
                final int idx = i;
                try {
                    byte[] d = Remote.fetch(urls[i], (got, total, what) -> runOnUiThread(() ->
                            out.setText("更新：下载 " + ver + "  " + (got / 1024)
                                    + (total > 0 ? " / " + (total / 1024) : "") + " KB"
                                    + (idx > 0 ? "（第 " + (idx + 1) + " 路）" : ""))));
                    // 只认像样的 APK：zip 头 + 别是个错误页
                    if (d.length > 200 * 1024 && d[0] == 'P' && d[1] == 'K') data = d;
                    else why.append("第 ").append(i + 1).append(" 路下来的不是安装包；");
                } catch (Throwable t) {
                    String m = String.valueOf(t.getMessage());
                    if (m.length() > 30) m = m.substring(0, 30) + "…";
                    why.append("第 ").append(i + 1).append(" 路：").append(m).append("；");
                }
            }
            if (data == null) {
                final String w = why.toString();
                runOnUiThread(() -> {
                    updDling = false;
                    btn.setEnabled(true);
                    out.setText("更新：下载失败。\n" + w + "\n换网络再点一次，或点「打开 GitHub 仓库」手动下。");
                });
                return;
            }
            java.io.File f = new java.io.File(getCacheDir(), "dm32-" + ver + ".apk");
            try {
                java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                fo.write(data);
                fo.close();
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    updDling = false;
                    btn.setEnabled(true);
                    out.setText("更新：安装包存不进手机（" + t.getMessage() + "）。");
                });
                return;
            }
            updApk = f;
            updDling = false;
            final int kb = data.length / 1024;
            runOnUiThread(() -> {
                btn.setEnabled(true);
                out.setText("更新：" + ver + " 已经下好（" + kb + " KB），正在叫系统安装…");
                installUpdate();
            });
        });
    }

    /** 交给系统安装器。Android 8 以后要用户先允许「安装未知应用」，没允许就先领过去。 */
    void installUpdate() {
        if (updApk == null || !updApk.exists()) {
            toastLong("安装包不在，先点「下载并安装」");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            showLong("还差一步", "系统默认不让 App 自己装安装包。\n\n"
                            + "接下来那一页把「允许来自此来源的应用」打开，返回后安装会自己接上，不用重新下载。",
                    "去开启", () -> {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            toastLong("这台系统没有那个开关页，装的时候系统会自己问一次");
                        }
                    });
            return;
        }
        // 先记一笔：万一用户到了安装界面又取消，回来时 onResume 别再自动弹一遍安装器
        updInstalling = true;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(ApkShare.uriFor(updApk.getName()), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            updInstalling = false;
            toastLong("调不起系统安装器（" + t.getClass().getSimpleName() + "），可以到 GitHub 手动下");
        }
    }

    /** 从「安装未知应用」开关页回来时，安装包还热着就直接装，省得人再点一遍。 */
    @Override protected void onResume() {
        super.onResume();
        if (updApk != null && updApk.exists() && Build.VERSION.SDK_INT >= 26
                && getPackageManager().canRequestPackageInstalls() && !updInstalling) {
            updInstalling = true;
            installUpdate();
        }
    }

    boolean updInstalling;

    /** 从 AndroidManifest 里挑 versionName。 */
    String rawVer(String xml) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("versionName\\s*=\\s*\"v?([0-9][0-9.]*)\"")
                .matcher(xml == null ? "" : xml);
        return m.find() ? m.group(1) : "";
    }

    /**
     * 从 tags.atom 里挑版本号。GitHub 的 tags.atom 用的是 Release 标题，
     * 这里标题带后缀（「v2.33.0 · 手机版」「v0.28.4-pc · PC 版」），所以只认开头是版本号的那种，
     * 并把 PC 版的 tag 排掉，免得拿 0.28.x 跟手机 2.x 比。
     */
    String atomVer(String xml) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<title>\\s*v?([0-9][0-9.]*)[^<]*</title>")
                .matcher(xml == null ? "" : xml);
        String best = "";
        while (m.find()) {
            String whole = String.valueOf(m.group());
            if (whole.contains("-pc") || whole.contains("-PC")) continue;
            String v = m.group(1);
            if (best.isEmpty() || cmpVer(v, best) > 0) best = v;
        }
        return best;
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
