package com.dm32.toolbox.page;

import android.app.Activity;
import java.util.List;

/**
 * 页面能用到的全部「外部能力」，只有这几件事。页面拿不到串口对象，也拿不到 MainActivity。
 *
 * 接线方式：MainActivity implements Host，以下方法基本可以原样转发：
 *   say()         -> 现有 say(String)
 *   bg()          -> 现有 bg(Runnable)，多带一个 why 用于日志
 *   bgLine()      -> 现有 bgLine(why, Runnable)（lineGate 在里面，排队也是它管）
 *   busyShow/Hide -> 现有 busyShow/busyHide，busyProg 带 done/max
 *   act()         -> return this;
 *   gotoPage()    -> showTabFrom(i, tab)
 *   openListPage()-> 现有 openListPage(title, sub, rows, taps, ..., chan)
 *
 * 注意：openListPage 的签名按现有实现写实（带 sub / taps），不照抄方案里那个三参数版本 ——
 * 现在的整屏列表页每一行都要挂点击，少了 taps 搬页面时只能退化成「点了没反应」。
 */
public interface Host {

    /** 写一行日志（现有 say 的全部能力：加锁、节流、落盘）。 */
    void say(String line);

    /** 后台跑，不占串口。why 用于日志和忙碌条（"自检" / "解析清单"）。 */
    void bg(String why, Runnable r);

    /** 后台跑且独占写频线（现有 lineGate 语义；线在忙就排队，不再直接拒）。 */
    void bgLine(String why, Runnable r);

    /** 顶栏那条「正在…」。 */
    void busyShow(String s);

    /** 带进度：done/max，max<=0 表示不确定。 */
    void busyProg(String s, int done, int max);

    void busyHide();

    /** 需要 Context、runOnUiThread、getResources 时用。 */
    Activity act();

    /** 换页（保持当前页作为返回目标）。 */
    void gotoPage(int i);

    /** 全屏列表页（现有 openListPage 的信道/联系人之外那套：rows + 每行点击 + 返回）。 */
    void openListPage(String title, String sub, List<String[]> rows,
                      List<Runnable> taps, Runnable onBack);
}
