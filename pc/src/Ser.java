/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import com.fazecast.jSerialComm.SerialPort;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.invoke.CallSite;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

class Ser {
    static SerialPort port;
    static boolean open;
    static int baud;
    static final List<String> lines;
    static JTextArea area;
    static Runnable onState;
    static String err;
    static volatile boolean sniff;
    static volatile String preferred;
    static JComboBox<String> portBox;

    Ser() {
    }

    static String hex(byte[] byArray, int n) {
        StringBuilder stringBuilder = new StringBuilder();
        for (int i = 0; i < n; ++i) {
            stringBuilder.append(String.format("%02x ", byArray[i]));
        }
        return stringBuilder.toString().trim();
    }

    static void log(String string) {
        String string2 = new SimpleDateFormat("HH:mm:ss").format(new Date());
        String string3 = "[" + string2 + "] " + string;
        lines.add(string3);
        while (lines.size() > 400) {
            lines.remove(0);
        }
        Ser.writeLog(string3);
        SwingUtilities.invokeLater(() -> {
            if (area != null) {
                area.setText(String.join((CharSequence)"\n", lines));
                area.setCaretPosition(area.getDocument().getLength());
            }
            onState.run();
        });
    }

    static void writeLog(String string) {
        try {
            Path path = Path.of(System.getProperty("user.home"), "Desktop", "DM32-PC");
            Files.createDirectories(path, new FileAttribute[0]);
            Files.writeString(path.resolve("link.log"), (CharSequence)(string + System.lineSeparator()), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    static String[] ports() {
        try {
            SerialPort[] serialPortArray = SerialPort.getCommPorts();
            ArrayList<CallSite> arrayList = new ArrayList<CallSite>();
            ArrayList<CallSite> arrayList2 = new ArrayList<CallSite>();
            for (SerialPort serialPort : serialPortArray) {
                String string = serialPort.getSystemPortName() + "  ·  " + serialPort.getDescriptivePortName();
                String string2 = String.valueOf(serialPort.getDescriptivePortName()).toLowerCase();
                if (string2.contains("bluetooth") || string2.contains("蓝牙")) {
                    arrayList2.add((CallSite)((Object)string));
                    continue;
                }
                arrayList.add((CallSite)((Object)string));
            }
            arrayList.addAll(arrayList2);
            return arrayList.toArray(new String[0]);
        }
        catch (Throwable throwable) {
            err = throwable.toString();
            return new String[0];
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * Enabled aggressive block sorting
     * Enabled unnecessary exception pruning
     * Enabled aggressive exception aggregation
     */
    static String findRadio() {
        Object object;
        SerialPort[] serialPortArray;
        try {
            serialPortArray = SerialPort.getCommPorts();
        }
        catch (Throwable throwable) {
            return null;
        }
        ArrayList<SerialPort> arrayList = new ArrayList<SerialPort>();
        for (SerialPort serialPort : serialPortArray) {
            object = String.valueOf(serialPort.getDescriptivePortName()).toLowerCase();
            if (((String)object).contains("bluetooth") || ((String)object).contains("蓝牙")) continue;
            arrayList.add(serialPort);
        }
        if (arrayList.isEmpty()) {
            Ser.log(I18n.t("s0097","自动找线：这台电脑没有非蓝牙串口"));
            return null;
        }
        Iterator iterator = arrayList.iterator();
        while (iterator.hasNext()) {
            SerialPort serialPort = (SerialPort)iterator.next();
            String string = serialPort.getSystemPortName();
            try {
                serialPort.setComPortParameters(115200, 8, 1, 0);
                serialPort.setComPortTimeouts(1, 120, 0);
                if (!serialPort.openPort()) {
                    Ser.log(I18n.t("s0098","自动找线：") + string + I18n.t("s0538"," 打不开（错误码 ") + serialPort.getLastErrorCode() + I18n.t("s0099","），跳过"));
                    continue;
                }
                try {
                    byte[] byArray = new byte[]{82, 9, 0, 0, 0, 0, 0, 64};
                    serialPort.getOutputStream().write(byArray);
                    serialPort.getOutputStream().flush();
                    byte[] buf = new byte[256];
                    long l = System.currentTimeMillis();
                    while (System.currentTimeMillis() - l < 900L) {
                        int n = serialPort.getInputStream().read(buf);
                        if (n > 0 && (buf[0] & 0xFF) == 82) {
                            Ser.log(I18n.t("s0098","自动找线：") + string + I18n.t("s0539"," 答话了"));
                            String string2 = string;
                            return string2;
                        }
                        if (n >= 0) continue;
                        Thread.sleep(20L);
                    }
                    Ser.log(I18n.t("s0098","自动找线：") + string + I18n.t("s0540"," 没回应"));
                }
                finally {
                    serialPort.closePort();
                }
            }
            catch (Throwable throwable) {
                Ser.log(I18n.t("s0098","自动找线：") + string + I18n.t("s0541"," 异常 ") + throwable);
            }
        }
        return null;
    }

    static void selectPort(String string) {
        if (portBox == null || string == null) {
            return;
        }
        for (int i = 0; i < portBox.getItemCount(); ++i) {
            if (!String.valueOf(portBox.getItemAt(i)).startsWith(string + " ")) continue;
            portBox.setSelectedIndex(i);
            return;
        }
    }

    static boolean ensureOpen() {
        try {
            if (open && port != null && port.isOpen()) {
                return true;
            }
            String string = preferred;
            if (string == null || !Ser.portExists(string)) {
                string = Ser.findRadio();
            }
            if (string == null) {
                Ser.log(I18n.t("s0100","没找到写频线：先把线插好、电台开着、原厂 CPS 关掉，再点一次"));
                return false;
            }
            preferred = string;
            Ser.selectPort(string);
            Ser.log(I18n.t("s0101","自动开串口：") + string);
            Ser.open(string);
            if (!open) {
                return false;
            }
            try {
                Thread.sleep(150L);
            }
            catch (InterruptedException interruptedException) {
                // empty catch block
            }
            return true;
        }
        catch (Throwable throwable) {
            Ser.log(I18n.t("s0102","自动开串口失败：") + throwable);
            return false;
        }
    }

    static boolean portExists(String string) {
        try {
            for (String string2 : Ser.ports()) {
                if (!string2.startsWith(string + " ")) continue;
                return true;
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        return false;
    }

    static void open(String string) {
        try {
            port = SerialPort.getCommPort(string);
            port.setComPortParameters(baud, 8, 1, 0);
            port.setComPortTimeouts(1, 200, 0);
            if (!port.openPort()) {
                int n = port.getLastErrorCode();
                Ser.log(I18n.t("s0103","打开失败：") + string + I18n.t("s0542"," · 系统错误码 ") + n + I18n.t("s0104","（2 = 找不到这个设备/驱动没起来；5 = 没权限；32 = 被别的程序占着）"));
                if (n == 2) {
                    Ser.log(I18n.t("s0105","设备管理器里这个口看着正常、但系统打不开：多半是 CH340 驱动没加载成功，或者线只通了 USB 没通电。换一个 USB 口插、换一根线，再不行就重装 CH340 驱动。"));
                }
                if (n == 32) {
                    Ser.log(I18n.t("s0106","这个口被别的程序占着：先把原厂 CPS、串口助手、或者另一个 DM32 窗口关掉再试。"));
                }
                if (n == 121) {
                    Ser.log(I18n.t("s0107","121 = 等设备应答超时：这个口是蓝牙之类的虚拟串口，不是写频线。换下面那个 Prolific / CH340 的口。"));
                }
                Ser.log(I18n.t("s0108","这台电脑现在能看见的口：") + String.join((CharSequence)" / ", Ser.ports()));
                return;
            }
            open = true;
            Ser.log(I18n.t("s0543","串口已打开 · ") + string + " · " + baud + " 8N1");
            try {
                Ser.log(I18n.t("s0109","信号线：打开后（一根都没动，用驱动默认）DTR=") + port.getDTR() + "/RTS=" + port.getRTS() + I18n.t("s0544"," · 速率读回 ") + port.getBaudRate());
            }
            catch (Throwable throwable) {
                Ser.log(I18n.t("s0110","读信号线异常：") + throwable);
            }
            Thread thread = new Thread(() -> {
                block4: {
                    byte[] byArray = new byte[512];
                    try {
                        InputStream inputStream = port.getInputStream();
                        while (open) {
                            if (!sniff) {
                                Thread.sleep(60L);
                                continue;
                            }
                            int n = inputStream.read(byArray);
                            if (n <= 0) continue;
                            Ser.log(I18n.t("s0545","收 ← ") + Ser.hex(byArray, n));
                        }
                    }
                    catch (Exception exception) {
                        if (!open) break block4;
                        Ser.log(I18n.t("s0111","读中断：") + exception.getMessage());
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
            onState.run();
        }
        catch (Throwable throwable) {
            Ser.log(I18n.t("s0112","打开异常：") + throwable);
        }
    }

    static void close() {
        open = false;
        try {
            if (port != null) {
                port.closePort();
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        port = null;
        Ser.log(I18n.t("s0113","串口已关闭"));
        onState.run();
    }

    static void send(String string) {
        if (!open || port == null) {
            Ser.log(I18n.t("s0114","先打开串口"));
            return;
        }
        String[] stringArray = string.trim().split("[^0-9a-fA-F]+");
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        for (String string2 : stringArray) {
            if (string2.isEmpty()) continue;
            byteArrayOutputStream.write(Integer.parseInt(string2, 16));
        }
        byte[] byArray = byteArrayOutputStream.toByteArray();
        if (byArray.length == 0) {
            return;
        }
        try {
            port.writeBytes(byArray, byArray.length);
            Ser.log(I18n.t("s0546","发 → ") + Ser.hex(byArray, byArray.length));
        }
        catch (Exception exception) {
            Ser.log(I18n.t("s0115","发送失败：") + exception.getMessage());
        }
    }

    static {
        open = false;
        baud = 115200;
        lines = new ArrayList<String>();
        onState = () -> {};
        err = "";
        sniff = true;
        preferred = null;
        portBox = null;
    }
}

