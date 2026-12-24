package com.dm32.toolbox;

/** 一步失败就抛这个：消息里必须写清楚「哪一步、该人做什么」。
 *  消息会随界面语言变，所以分支判断一律看 tag，不看消息文本。 */
public class FlashError extends Exception {
    /** 稳定的分类标签：model / param / silent / noheader / timeout / open，空串表示未分类。 */
    public String tag = "";
    public FlashError(String m) { super(m); }
    public FlashError(String m, Throwable c) { super(m, c); }
    public FlashError withTag(String t) { this.tag = t == null ? "" : t; return this; }
}
