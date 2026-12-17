package com.dm32.toolbox;

/** 一步失败就抛这个：消息里必须写清楚「哪一步、该人做什么」。 */
public class FlashError extends Exception {
    public FlashError(String m) { super(m); }
    public FlashError(String m, Throwable c) { super(m, c); }
}
