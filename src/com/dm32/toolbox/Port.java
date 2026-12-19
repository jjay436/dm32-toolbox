package com.dm32.toolbox;

/** 一条能收发的字节通道。真机上是 USB 串口，自检时是模拟的 bootloader。 */
public interface Port {
    void write(byte[] b) throws FlashError;

    /** 最多等 timeoutMs，尽力读到 n 字节（读不满就返回短的）。 */
    byte[] readExact(int n, int timeoutMs);

    void resetInput();

    /**
     * 换本端的速率（OpenDMR 提速时用）：成功 true，这条线不支持就 false（调用方保持原速）。
     * 自检、回放用的模拟口沿用默认实现，一律 false。
     */
    default boolean setBaud(int baud) { return false; }
}
