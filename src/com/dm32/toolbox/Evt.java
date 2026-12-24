package com.dm32.toolbox;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 结构化事件日志：和现有的纯文本 say() 并行，一行一个 JSON。
 *
 * 为什么需要它：say() 是给人看的，刷失败时没法回答「哪个扇区、什么 rc、第几次重试」。
 * 事件日志能被筛选、能被 diff、能被贴进 issue 让作者复现。
 *
 * 用法：
 *   Evt.log(evtDir, "flash.fail", "sector", 517, "rc", -1, "retry", 3, "baud", curBaud);
 *   Evt.log(evtDir, "flash.done", "bytes", 1048576, "ms", 71000);
 *
 * 约定：kind 用 "域.结果"，域 + 结果是给筛选器用的，kv 顺序不限。
 * 失败类事件一律用 ".fail" / ".error" / ".timeout" / ".reject" 结尾，日志页的「只看失败」按这个筛。
 *
 * 线程安全：synchronized，写入量很小（一次刷机几十条），不排队。
 */
public final class Evt {

    private static final SimpleDateFormat TS =
            new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US);
    private static final Object LOCK = new Object();

    /** 事件文件的统一前缀，tidy() 和「只看失败」都靠它认文件。 */
    public static final String PREFIX = "events-";

    private Evt() { }

    /** evtDir 传 logDir()；内部写 events-yyyyMMdd.jsonl，按天滚动。 */
    public static void log(File evtDir, String kind, Object... kv) {
        if (evtDir == null || kind == null) return;
        StringBuilder sb = new StringBuilder(160);
        sb.append("{\"t\":\"").append(TS.format(new Date())).append('"');
        sb.append(",\"kind\":\"").append(esc(kind)).append('"');
        for (int i = 0; i + 1 < kv.length; i += 2) {
            sb.append(",\"").append(esc(String.valueOf(kv[i]))).append("\":");
            sb.append(val(kv[i + 1]));
        }
        sb.append("}\n");

        String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        File f = new File(evtDir, PREFIX + day + ".jsonl");
        synchronized (LOCK) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true),
                    StandardCharsets.UTF_8)) {
                w.write(sb.toString());
            } catch (Throwable ignored) {
                // 事件日志绝不能让主流程失败
            }
        }
    }

    /** 是否是「失败类」事件，日志页筛选用。 */
    public static boolean isFailure(String kind) {
        if (kind == null) return false;
        return kind.endsWith(".fail") || kind.endsWith(".error")
                || kind.endsWith(".timeout") || kind.endsWith(".reject");
    }

    /** 事件文件列表，新的在前。 */
    public static File[] files(File evtDir) {
        File[] fs = evtDir == null ? null : evtDir.listFiles((d, n) -> n.startsWith(PREFIX));
        if (fs == null) return new File[0];
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return fs;
    }

    /**
     * 清理：保留最近 keepFiles 个文件，且总量不超过 maxBytes。
     * 在启动和 exportLogs() 时各调一次即可。
     */
    public static void tidy(File evtDir, int keepFiles, long maxBytes) {
        File[] fs = files(evtDir);
        long total = 0;
        for (int i = 0; i < fs.length; i++) {
            total += fs[i].length();
            if (i >= keepFiles || total > maxBytes) fs[i].delete();
        }
    }

    // ---- 内部
    private static String val(Object v) {
        if (v == null) return "null";
        if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
        return "\"" + esc(String.valueOf(v)) + "\"";
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.toString();
    }
}
