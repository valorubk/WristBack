package dev.round.wristback;

import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.concurrent.TimeUnit;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;

/** One disposable TLS client per consent. No command interface, remote hosts or automatic retries. */
final class PairSession implements AutoCloseable {
    static final String LOOPBACK = "127.0.0.1";
    private static final String STORE = "AndroidKeyStore";
    private static final String ALIAS = "wristback.adb.wrap.v1";
    private final Manager client;
    private final boolean restored;
    private boolean paired;

    PairSession() throws Exception {
        this(PairIdentity.create(), false);
    }

    private PairSession(PairIdentity identity, boolean restored) {
        client = new Manager(identity);
        this.restored = restored;
    }

    /** A UI hint only. The file can be unreadable or the watch may have revoked trust. */
    static boolean hasIdentity(Context context) {
        return PairIdentity.exists(context.getNoBackupFilesDir());
    }

    private static KeyStore keyStore() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }

    private static SecretKey wrappingKey(boolean create) throws Exception {
        KeyStore store = keyStore();
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key != null) return key;
        if (!create || store.containsAlias(ALIAS)) throw new KeyStoreException();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    static PairSession restore(Context context) throws Exception {
        return new PairSession(PairIdentity.load(context.getNoBackupFilesDir(), wrappingKey(false)), true);
    }

    static void forget(Context context) throws Exception {
        try {
            keyStore().deleteEntry(ALIAS);
        } finally {
            PairIdentity.delete(context.getNoBackupFilesDir());
        }
    }

    boolean pair(int port, String code) throws Exception {
        if (restored || paired || port < 1024 || port > 65535 || !code.matches("[0-9]{6}")) return false;
        paired = client.pair(LOOPBACK, port, code);
        return paired;
    }

    /** Save only a successful new pairing, independent of the subsequent connection or service state. */
    void remember(Context context) throws Exception {
        if (!paired) throw new IllegalStateException();
        client.identity.save(context.getNoBackupFilesDir(), wrappingKey(true));
    }

    boolean connect(int port) throws Exception {
        return (restored || paired) && port >= 1024 && port <= 65535
                && client.connect(LOOPBACK, port) && client.isConnected();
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
        private final PairIdentity identity;
        Manager(PairIdentity identity) {
            this.identity = identity;
            setApi(Build.VERSION.SDK_INT);
            setHostAddress(LOOPBACK);
            setTimeout(7, TimeUnit.SECONDS);
            setThrowOnUnauthorised(true);
        }
        @Override protected PrivateKey getPrivateKey() { return identity.privateKey; }
        @Override protected Certificate getCertificate() { return identity.certificate; }
        @Override protected String getDeviceName() { return PairIdentity.NAME; }
    }
}
