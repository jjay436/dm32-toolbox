/*
 * Decompiled with CFR 0.152.
 */
import com.dm32.toolbox.I18n;
import com.dm32.toolbox.FlashError;
import com.dm32.toolbox.Port;
import com.fazecast.jSerialComm.SerialPort;
import java.io.ByteArrayOutputStream;

class Link
implements Port {
    private final SerialPort p;
    private final byte[] pool = new byte[8192];
    private int poolLen = 0;

    Link(SerialPort serialPort) {
        this.p = serialPort;
    }

    @Override
    public void write(byte[] byArray) throws FlashError {
        int n = this.p.writeBytes(byArray, byArray.length);
        if (n < 0) {
            throw new FlashError(I18n.t("s0096","写串口失败 rc=") + n);
        }
    }

    @Override
    public byte[] readExact(int n, int n2) {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        long l = System.currentTimeMillis() + (long)n2;
        while (byteArrayOutputStream.size() < n) {
            if (this.poolLen > 0) {
                int n3 = Math.min(this.poolLen, n - byteArrayOutputStream.size());
                byteArrayOutputStream.write(this.pool, 0, n3);
                if (this.poolLen > n3) {
                    System.arraycopy(this.pool, n3, this.pool, 0, this.poolLen - n3);
                }
                this.poolLen -= n3;
                continue;
            }
            long l2 = l - System.currentTimeMillis();
            if (l2 <= 0L) break;
            int n4 = this.p.readBytes(this.pool, this.pool.length);
            if (n4 <= 0) continue;
            this.poolLen = n4;
        }
        return byteArrayOutputStream.toByteArray();
    }

    @Override
    public void resetInput() {
        this.poolLen = 0;
        try {
            this.p.flushIOBuffers();
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    @Override
    public boolean setBaud(int n) {
        try {
            return this.p.setBaudRate(n);
        }
        catch (Throwable throwable) {
            return false;
        }
    }
}

