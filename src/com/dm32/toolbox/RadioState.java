package com.dm32.toolbox;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 电台的「事实」只此一份：谁改了，谁通知。
 *
 * 解决的问题：现有 MainActivity 字段区里 radioMode / fwNow / chipUid / lastFlash / wired
 * 被首页、信道页、刷写页同时读写，靠 runOnUiThread 各自刷新 —— refreshStatus()（原 1344 行）
 * 就是这种耦合的产物。收进这里之后，那个方法可以删掉。
 *
 * 用法约定：
 *   - **读**：直接读 public 字段（都是 volatile）。
 *   - **写**：一律走 update()，不要直接赋值，否则监听者收不到通知。
 *   - 订阅方在 build() 里 watch(this)，在页面销毁/换页时 unwatch。
 *
 * 2.24.0：先把「箱子」建好并接上 uplink，页面还没搬家，读写仍走 MainActivity 的老字段；
 * 真正替换要等 RadioState 与老字段一一对上（下一步）。
 */
public final class RadioState {

    public interface Watcher {
        /** 在 RadioState.update() 的调用线程上执行，UI 更新请自己 post 回主线程。 */
        void onRadioChanged();
    }

    private static final RadioState I = new RadioState();

    public static RadioState get() { return I; }

    private RadioState() { }

    // ---- 事实（全部 volatile，读不加锁）
    public volatile String mode;        // "更新模式" / "运行固件" / null
    public volatile String detail;      // 固件族 + 版本这类补充说明
    public volatile String fwNow;       // 电台里现在装的是什么（型号+版本）
    public volatile String chipUid;
    public volatile byte[] lastFlash;
    public volatile boolean wired;      // 写频线是否连通
    public volatile boolean loopback;   // 回环（线通但电台不应答）

    private final List<Watcher> ws = new CopyOnWriteArrayList<>();

    public void watch(Watcher w) {
        if (w != null && !ws.contains(w)) ws.add(w);
    }

    public void unwatch(Watcher w) {
        ws.remove(w);
    }

    /** 改完统一从这里走。mutator 里只做赋值，别做耗时的事。 */
    public void update(Runnable mutator) {
        if (mutator != null) mutator.run();
        for (Watcher w : ws) {
            try {
                w.onRadioChanged();
            } catch (Throwable t) {
                // 一个订阅者出错不能让别人收不到通知
            }
        }
    }

    /** 一次性全部更新（识别完成时用）。 */
    public void setAll(String mode, String detail, String fwNow, String chipUid, byte[] lastFlash) {
        update(() -> {
            this.mode = mode;
            this.detail = detail;
            this.fwNow = fwNow;
            this.chipUid = chipUid;
            this.lastFlash = lastFlash;
        });
    }

    /** 拔线 / 断开时清掉易失事实，保留 lastFlash（用户还想看上次刷了什么）。 */
    public void disconnected() {
        update(() -> {
            wired = false;
            mode = null;
            detail = null;
            fwNow = null;
            chipUid = null;
        });
    }
}
