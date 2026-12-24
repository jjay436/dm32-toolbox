package com.dm32.toolbox.page;

import android.widget.LinearLayout;

/**
 * 一个页面 = 一张卡片树 + 一个标题。
 * 页面只负责「画」和「响应点击」，不直接持有串口，不直接碰其它页面。
 *
 * 搬迁自 MainActivity 的 tabXxx()：
 *   HomePage      <- tabHome + homeTiles + Ic
 *   FlashPage     <- tabFlash
 *   FwPickerPage  <- tabFwPicker
 *   RfBuildPage   <- tabRfBuild
 *   ZhBuildPage   <- tabZhBuild
 *   ArtPage       <- tabArt
 *   FontPage      <- tabFont + tabHkFont + fontWrite
 *   HkMapPage     <- tabHkMap
 *   ChannelsPage  <- tabChannels + channelsCards + chRow
 *   BackupPage    <- tabBackup + backupWhole
 *   RestorePage   <- tabRestore
 *   AdvancedPage  <- tabAdvanced + advSub
 */
public interface Page {
    /** 页名，页头用。 */
    String title();

    /**
     * 把内容铺到 body 里。每次进页都会调用一次。
     * 必须能重复调用：不要在 build() 里累积状态，也不要假设 body 是空的。
     */
    void build(LinearLayout body);
}
