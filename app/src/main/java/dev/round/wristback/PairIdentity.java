package dev.round.wristback;

import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.security.auth.x500.X500Principal;

/** libadb needs the original RSA identity. Only authenticated ciphertext leaves memory. */
final class PairIdentity {
    static final String NAME = "WristBack";
    private static final String FILE = "wristback-adb.v1";
    private static final String PENDING = FILE + ".new";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12, TAG_BITS = 128;
    final PrivateKey privateKey;
    final Certificate certificate;

    private PairIdentity(PrivateKey privateKey, Certificate certificate) {
        this.privateKey = privateKey;
        this.certificate = certificate;
    }

    static PairIdentity create() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = generator.generateKeyPair();
        var id = new X500Principal("CN=" + NAME);
        long now = System.currentTimeMillis();
        var builder = new JcaX509v3CertificateBuilder(id, BigInteger.valueOf(now),
                new Date(now - 60_000), new Date(now + TimeUnit.DAYS.toMillis(3650)),
                id, key.getPublic());
        var signature = new JcaContentSignerBuilder("SHA256withRSA").build(key.getPrivate());
        Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signature));
        return new PairIdentity(key.getPrivate(), cert);
    }

    static boolean exists(File directory) {
        return directory != null && new File(directory, FILE).isFile();
    }

    static void delete(File directory) throws IOException {
        Files.deleteIfExists(directory.toPath().resolve(FILE));
        Files.deleteIfExists(directory.toPath().resolve(PENDING));
    }

    // v1 = provider-generated IV || AES-GCM(int key length || PKCS#8 || X.509 DER).
    void save(File directory, SecretKey key) throws Exception {
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) throw new IOException();
        byte[] cert = certificate.getEncoded();
        byte[] encoded = privateKey.getEncoded();
        byte[] plain = new byte[Integer.BYTES + encoded.length + cert.length];
        byte[] sealed;
        try {
            ByteBuffer.wrap(plain).putInt(encoded.length).put(encoded).put(cert);
            sealed = cipher.doFinal(plain);
        } finally {
            Arrays.fill(encoded, (byte) 0);
            Arrays.fill(plain, (byte) 0);
        }

        // A single :pairing worker writes. Readers in the main process see old or new, never partial.
        var temp = directory.toPath().resolve(PENDING);
        try {
            try (var output = new FileOutputStream(temp.toFile())) {
                output.write(iv);
                output.write(sealed);
                output.getFD().sync();
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            Files.move(temp, directory.toPath().resolve(FILE),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static PairIdentity load(File directory, SecretKey key) throws Exception {
        var path = directory.toPath().resolve(FILE);
        long size = Files.size(path);
        if (size <= IV_BYTES + TAG_BITS / 8 || size > 8192) throw new IOException();
        byte[] sealed = Files.readAllBytes(path);
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES));
        byte[] plain = cipher.doFinal(sealed, IV_BYTES, sealed.length - IV_BYTES);
        try {
            var data = ByteBuffer.wrap(plain);
            int length = data.getInt();
            if (length <= 0 || length >= data.remaining()) throw new IOException();
            byte[] encoded = new byte[length];
            data.get(encoded);
            try {
                var privateKey = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(encoded));
                var cert = CertificateFactory.getInstance("X.509").generateCertificate(
                        new ByteArrayInputStream(plain, data.position(), data.remaining()));
                return new PairIdentity(privateKey, cert);
            } finally {
                Arrays.fill(encoded, (byte) 0);
            }
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }
}
