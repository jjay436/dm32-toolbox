package com.dm32.toolbox;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * 2.34.5：把一条 TCP 连接套成 Port —— 远端是家里电脑上的 COM 口。
 *
 * 协议就是**裸字节**：连上即透传，所以电脑那边用现成的 com2tcp（raw 模式）也能直接对上；
 * 手机这边填了令牌时，连上先发一行「DM32 &lt;令牌&gt;\n」，只有自家带令牌的服务端才认。
 *
 * 读法照抄 AndroidPort 那条经验：一次性按大缓冲收，收进自己的池子里再慢慢取，
 * 绝不能按「还差几个字节」去读 —— socket 不像 USB 驱动会丢包，但短读一样会把一帧拆得七零八落。
 */
public final class NetPort implements Port {
    private final Socket sock;
    private final InputStream in;
    private final OutputStream out;
    public final String host;
    public final int portNo;

    private final byte[] pool = new byte[4096];
    private int poolLen;
    private volatile boolean dead;

    /** 给界面看：收了多少、发了多少。 */
    public volatile long rxBytes, txBytes;

    private NetPort(Socket s, String host, int portNo) throws Exception {
        this.sock = s;
        this.host = host;
        this.portNo = portNo;
        sock.setTcpNoDelay(true);          // 串口协议等应答的窗口很短，攒包等于自找超时
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    /** 连一次；令牌可以为空。connectMs 是建连超时（VPN 抖动时别用太小的值）。 */
    public static NetPort open(String host, int portNo, String token, int connectMs) throws Exception {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, portNo), connectMs);
            NetPort p = new NetPort(s, host, portNo);
            if (token != null && !token.isEmpty()) {
                p.out.write(("DM32 " + token + "\n").getBytes("UTF-8"));
                p.out.flush();
            }
            return p;
        } catch (Exception e) {
            try { s.close(); } catch (Throwable ignored) { }
            throw e;
        }
    }

    public boolean alive() { return !dead && sock.isConnected() && !sock.isClosed(); }

    public String where() { return host + ":" + portNo; }

    @Override public void write(byte[] b) throws FlashError {
        if (b == null || b.length == 0) return;
        try {
            out.write(b);
            out.flush();
            txBytes += b.length;
        } catch (Exception e) {
            dead = true;
            throw new FlashError("远程写失败（" + where() + "）：" + e.getMessage(), e);
        }
    }

    @Override public byte[] readExact(int n, int timeoutMs) {
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + timeoutMs;
        while (acc.size() < n) {
            if (poolLen > 0) {
                int take = Math.min(poolLen, n - acc.size());
                acc.write(pool, 0, take);
                if (poolLen > take) System.arraycopy(pool, take, pool, 0, poolLen - take);
                poolLen -= take;
                continue;
            }
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            int got;
            try {
                sock.setSoTimeout((int) Math.max(1, Math.min(left, 120)));
                got = in.read(pool, 0, pool.length);
            } catch (SocketTimeoutException te) {
                continue;                  // 到点没数据：回去看还能等多久
            } catch (Exception e) {
                dead = true;
                break;
            }
            if (got < 0) { dead = true; break; }
            if (got > 0) { poolLen = got; rxBytes += got; }
        }
        return acc.toByteArray();
    }

    @Override public void resetInput() {
        poolLen = 0;
        try {
            byte[] junk = new byte[1024];
            while (in.available() > 0) {
                int got = in.read(junk, 0, Math.min(in.available(), junk.length));
                if (got <= 0) break;
            }
        } catch (Throwable ignored) { }
    }

    public void close() {
        dead = true;
        poolLen = 0;
        try { sock.close(); } catch (Throwable ignored) { }
    }
}
