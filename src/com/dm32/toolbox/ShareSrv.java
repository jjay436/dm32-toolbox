package com.dm32.toolbox;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;

/**
 * 把本机插着的电台共享给一台电脑，两种连法：
 *
 * <pre>
 *  ① toPc（2.34.6 起默认）：手机主动去连家里电脑。电脑那侧先起监听——
 *       com2tcp \\.\COM10 8766
 *     然后手机点「开始共享」，手机就连过去。这条方向走的是「出站」，
 *     任何 NAT、任何 VPN 形态都能穿（家里进不来手机的时候只能用这条）。
 *
 *  ② srv（2.34.5 的老路子）：手机在这等电脑连——
 *       com2tcp --client &lt;手机IP&gt; 8766 \\.\COM10
 *     只在手机和电脑同一个局域网、电脑能主动连到手机时才好使。
 * </pre>
 *
 * 两条路的搬运逻辑一模一样：电脑→串口、串口→电脑两个线程裸搬；
 * 令牌非空时先报一行「DM32 &lt;令牌&gt;」（toPc 是发出去，srv 是收下来核对）。
 */
public final class ShareSrv {
    public interface Log { void say(String s); }

    private final Log log;
    private final Port port;
    private final int portNo;
    private final String token;

    /** true = 手机主动去连电脑（电脑监听）；false = 手机等电脑连进来。 */
    private final boolean toPc;
    private final String host;

    private ServerSocket ss;
    private volatile Socket cli;
    private volatile boolean stop;
    private Thread accT, upT, downT, cliT;
    private volatile String lastErr = "";

    /** 电脑 → 电台、电台 → 电脑，各自累计多少字节。 */
    public volatile long rxBytes, txBytes;
    public volatile String peer = "";

    public ShareSrv(Log log, Port port, int portNo, String token) {
        this(log, port, false, "", portNo, token);
    }

    private ShareSrv(Log log, Port port, boolean toPc, String host, int portNo, String token) {
        this.log = log;
        this.port = port;
        this.toPc = toPc;
        this.host = host == null ? "" : host.trim();
        this.portNo = portNo;
        this.token = token == null ? "" : token.trim();
    }

    /** 手机主动去连电脑这条路。连上了就一直搬字节，断了会自动重连。 */
    public static ShareSrv toPc(Log log, Port port, String host, int portNo, String token) {
        return new ShareSrv(log, port, true, host, portNo, token);
    }

    public int portNo() { return portNo; }
    public boolean running() { return !stop; }
    public boolean busy() { return cli != null; }
    public boolean toPc() { return toPc; }
    public String where() { return toPc ? (host + ":" + portNo) : ("端口 " + portNo); }

    public void start() throws Exception {
        stop = false;
        if (toPc) {
            cliT = new Thread(this::clientLoop, "dm32-share-cli");
            cliT.setDaemon(true);
            cliT.start();
            return;
        }
        ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(portNo));
        accT = new Thread(this::acceptLoop, "dm32-share-acc");
        accT.setDaemon(true);
        accT.start();
    }

    static void pause(long ms) {
        try { Thread.sleep(ms); } catch (Throwable ignored) { }
    }

    /** 手机这端做客户端：连上去 → 搬字节 → 断了退 2 秒再来。 */
    private void clientLoop() {
        while (!stop) {
            Socket s = null;
            try {
                s = new Socket();
                s.connect(new InetSocketAddress(host, portNo), 5000);
                s.setTcpNoDelay(true);
                if (!token.isEmpty()) {
                    OutputStream o = s.getOutputStream();
                    o.write(("DM32 " + token + "\n").getBytes("UTF-8"));
                    o.flush();
                }
                cli = s;
                peer = host + ":" + portNo;
                lastErr = "";
                log.say("共享：连上电脑 " + peer + "，串口现在归它用");
                pump(s);
                while (!stop && cli == s) pause(200);
            } catch (Throwable t) {
                String m = t.getClass().getSimpleName();
                if (t.getMessage() != null) m = m + ": " + t.getMessage();
                if (!m.equals(lastErr)) {
                    lastErr = m;
                    log.say("共享：连电脑没成（" + m + "），2 秒后再试");
                }
                if (s != null) try { s.close(); } catch (Throwable ignored) { }
            }
            pause(2000);
        }
    }

    /** 等电脑连进来（老的用法）。 */
    private void acceptLoop() {
        while (!stop) {
            Socket s;
            try {
                s = ss.accept();
            } catch (Exception e) {
                break;                       // 关了监听口
            }
            try {
                s.setTcpNoDelay(true);
                if (!token.isEmpty()) {
                    s.setSoTimeout(4000);
                    if (!hello(s)) {
                        log.say("共享：有个连接没带对令牌，没让它进来");
                        try { s.close(); } catch (Throwable ignored) { }
                        continue;
                    }
                }
                if (cli != null) {
                    try { s.getOutputStream().write("BUSY\n".getBytes("UTF-8")); } catch (Throwable ignored) { }
                    try { s.close(); } catch (Throwable ignored) { }
                    log.say("共享：已经有电脑连着了，后来的这个没让进");
                    continue;
                }
                cli = s;
                peer = s.getInetAddress() == null ? "?" : s.getInetAddress().getHostAddress();
                log.say("共享：电脑 " + peer + " 连上了，串口现在归它用");
                s.setSoTimeout(0);
                pump(s);
            } catch (Exception e) {
                try { s.close(); } catch (Throwable ignored) { }
            }
        }
    }

    /** 令牌握手（srv 模式）：读一行，必须正好是「DM32 &lt;令牌&gt;」。 */
    private boolean hello(Socket s) throws Exception {
        InputStream in = s.getInputStream();
        StringBuilder sb = new StringBuilder();
        int n;
        while ((n = in.read()) >= 0) {
            char c = (char) n;
            if (c == '\n') break;
            if (c != '\r') sb.append(c);
            if (sb.length() > 200) return false;
        }
        return ("DM32 " + token).equals(sb.toString());
    }

    private void pump(Socket s) {
        upT = new Thread(() -> {
            byte[] buf = new byte[2048];
            try {
                InputStream in = s.getInputStream();
                while (!stop && cli == s) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    if (n == 0) continue;
                    byte[] b = new byte[n];
                    System.arraycopy(buf, 0, b, 0, n);
                    port.write(b);
                    rxBytes += n;
                }
            } catch (Throwable ignored) {
            } finally {
                drop("电脑那端断了", s);
            }
        }, "dm32-share-up");
        upT.setDaemon(true);
        upT.start();

        downT = new Thread(() -> {
            try {
                OutputStream out = s.getOutputStream();
                while (!stop && cli == s) {
                    // 8ms 就走：串口协议里等应答的窗口只有几十毫秒，这里不能攒
                    byte[] b = port.readExact(512, 8);
                    if (b.length > 0) {
                        out.write(b);
                        out.flush();
                        txBytes += b.length;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                drop("电台那端断了", s);
            }
        }, "dm32-share-down");
        downT.setDaemon(true);
        downT.start();
    }

    /** 只让当前这条连接触发一次收尾：两条搬运线程都会走到这儿。 */
    private synchronized void drop(String why, Socket s) {
        if (cli != s) return;
        cli = null;
        peer = "";
        try { s.close(); } catch (Throwable ignored) { }
        if (!stop) {
            log.say("共享断开：" + why + (toPc ? "（2 秒后重连）" : "（等着下一条连进来）"));
        }
    }

    public void stop() {
        stop = true;
        try { if (ss != null) ss.close(); } catch (Throwable ignored) { }
        Socket s = cli;
        cli = null;
        if (s != null) try { s.close(); } catch (Throwable ignored) { }
        peer = "";
    }

    /** 本机的 IPv4（排除回环）。srv 模式要把这条地址抄到电脑上去。 */
    public static String addrs() {
        StringBuilder sb = new StringBuilder();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress ia : Collections.list(ni.getInetAddresses())) {
                    if (!(ia instanceof Inet4Address)) continue;
                    if (sb.length() > 0) sb.append(" / ");
                    sb.append(ia.getHostAddress());
                }
            }
        } catch (Throwable ignored) { }
        return sb.length() == 0 ? "没网" : sb.toString();
    }

    /** 挑一条给 srv 模式抄命令用的地址：优先 VPN/虚拟网卡（tun/wg/ppp），再 192.168.x，再 10.x。 */
    public static String firstAddr() {
        try {
            String vpn = null, lan = null, ten = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String nm = ni.getName() == null ? "" : ni.getName().toLowerCase();
                boolean virt = nm.startsWith("tun") || nm.startsWith("tap") || nm.startsWith("wg")
                        || nm.startsWith("ppp") || nm.startsWith("rmnet") || nm.contains("vpn");
                for (InetAddress ia : Collections.list(ni.getInetAddresses())) {
                    if (!(ia instanceof Inet4Address)) continue;
                    String ip = ia.getHostAddress();
                    if (virt && vpn == null) vpn = ip;
                    if (ip.startsWith("192.168.") && lan == null) lan = ip;
                    if (ip.startsWith("10.") && ten == null) ten = ip;
                }
            }
            if (lan != null) return lan;
            if (vpn != null) return vpn;
            if (ten != null) return ten;
        } catch (Throwable ignored) { }
        String all = addrs();
        if ("没网".equals(all)) return "手机IP";
        return all.split(" / ")[0];
    }
}
