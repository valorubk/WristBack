package dev.round.wristback;

import android.os.Build;

import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import javax.security.auth.x500.X500Principal;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;

/** One process per consent. No disk key, command interface, remote hosts or automatic retries. */
final class PairSession implements AutoCloseable {
    static final String LOOPBACK = "127.0.0.1";
    private final Manager client;

    PairSession() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = generator.generateKeyPair();
        var id = new X500Principal("CN=WristBack-Setup");
        long now = System.currentTimeMillis();
        var builder = new JcaX509v3CertificateBuilder(id, BigInteger.valueOf(now),
                new Date(now - 60_000), new Date(now + 3_600_000), id, key.getPublic());
        var signature = new JcaContentSignerBuilder("SHA256withRSA").build(key.getPrivate());
        Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signature));
        client = new Manager(key.getPrivate(), cert);
    }

    boolean pair(int port, String code) throws Exception {
        if (port < 1024 || port > 65535 || !code.matches("[0-9]{6}")) return false;
        return client.pair(LOOPBACK, port, code);
    }

    boolean connect(int port) throws Exception {
        return port >= 1024 && port <= 65535 && client.connect(LOOPBACK, port) && client.isConnected();
    }

    /** Call once after a separate, explicit user confirmation. */
    boolean enableWristBack() throws Exception {
        if (!client.isConnected()) return false;
        try (var stream = client.openStream("shell:" + ServiceActivation.SCRIPT);
             var input = stream.openInputStream()) {
            byte[] buffer = new byte[128];
            int length = 0;
            while (length < buffer.length) {
                int n = input.read(buffer, length, buffer.length - length);
                if (n <= 0) break;
                length += n;
                if (buffer[length-1] == '\n') break;
            }
            return length > 0 && "LISTED".equals(new String(buffer, 0, length,
                    java.nio.charset.StandardCharsets.US_ASCII).trim());
        }
    }

    @Override public void close() {
        try { client.close(); } catch (Exception ignored) {}
    }

    private static final class Manager extends AbsAdbConnectionManager {
        private final PrivateKey key;
        private final Certificate cert;
        Manager(PrivateKey key, Certificate cert) {
            this.key = key;
            this.cert = cert;
            setApi(Build.VERSION.SDK_INT);
            setHostAddress(LOOPBACK);
            setTimeout(7, TimeUnit.SECONDS);
            setThrowOnUnauthorised(true);
        }
        @Override protected PrivateKey getPrivateKey() { return key; }
        @Override protected Certificate getCertificate() { return cert; }
        @Override protected String getDeviceName() { return "WristBack-Setup"; }
    }
}
