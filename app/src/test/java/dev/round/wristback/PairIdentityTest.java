package dev.round.wristback;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Exercise the real identity file format with fresh JVM keys, never a watch's keystore. */
public class PairIdentityTest {
    @Rule public final TemporaryFolder sandbox = new TemporaryFolder();

    private static SecretKey newKey() throws Exception {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        return generator.generateKey();
    }

    private static boolean contains(byte[] data, byte[] part) {
        for (int i = 0; i <= data.length - part.length; i++) {
            if (Arrays.equals(data, i, i + part.length, part, 0, part.length)) return true;
        }
        return false;
    }

    @Test public void reopenRestoresTheSameUsableIdentityWithoutPlaintextPrivateKey() throws Exception {
        File dir = sandbox.getRoot();
        SecretKey key = newKey();
        assertFalse(PairIdentity.exists(dir));
        PairIdentity original = PairIdentity.create();
        assertFalse(PairIdentity.exists(dir));
        original.save(dir, key);
        assertTrue(PairIdentity.exists(dir));
        Path file = dir.toPath().resolve("wristback-adb.v1");
        byte[] first = Files.readAllBytes(file);
        assertFalse(contains(first, original.privateKey.getEncoded()));

        PairIdentity reopened = PairIdentity.load(dir, key);
        assertEquals(original.certificate.getPublicKey(), reopened.certificate.getPublicKey());
        // The 1.6 one-hour certificate cannot cover a later reboot.
        ((X509Certificate) reopened.certificate).checkValidity(
                new Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(1)));
        byte[] challenge = {1, 2, 3, 4};
        var probe = Signature.getInstance("SHA256withRSA");
        probe.initSign(reopened.privateKey);
        probe.update(challenge);
        byte[] signature = probe.sign();
        probe.initVerify(original.certificate.getPublicKey());
        probe.update(challenge);
        assertTrue(probe.verify(signature));

        reopened.save(dir, key);
        assertFalse(Arrays.equals(first, Files.readAllBytes(file)));
    }

    @Test public void failedReplacementKeepsThePreviousPairing() throws Exception {
        File dir = sandbox.getRoot();
        SecretKey key = newKey();
        PairIdentity old = PairIdentity.create();
        old.save(dir, key);
        PairIdentity next = PairIdentity.create();
        assertThrows(Exception.class, () -> next.save(dir, new SecretKeySpec(new byte[7], "AES")));
        assertEquals(old.certificate.getPublicKey(), PairIdentity.load(dir, key).certificate.getPublicKey());
        next.save(dir, key);
        assertEquals(next.certificate.getPublicKey(), PairIdentity.load(dir, key).certificate.getPublicKey());
    }

    @Test public void cancelledSaveLeavesOldIdentityAndDiscardsPendingFile() throws Exception {
        File dir = sandbox.getRoot();
        SecretKey key = newKey();
        PairIdentity old = PairIdentity.create(), next = PairIdentity.create();
        old.save(dir, key);
        try {
            Thread.currentThread().interrupt();
            assertThrows(IOException.class, () -> next.save(dir, key));
        } finally {
            Thread.interrupted();
        }
        assertFalse(Files.exists(dir.toPath().resolve("wristback-adb.v1.new")));
        assertEquals(old.certificate.getPublicKey(), PairIdentity.load(dir, key).certificate.getPublicKey());
    }

    @Test public void wrongKeyAndCorruptFileCannotSilentlyCreateANewIdentity() throws Exception {
        File dir = sandbox.getRoot();
        SecretKey key = newKey(), other = newKey();
        PairIdentity original = PairIdentity.create();
        original.save(dir, key);
        assertThrows(Exception.class, () -> PairIdentity.load(dir, other));
        assertEquals(original.certificate.getPublicKey(), PairIdentity.load(dir, key).certificate.getPublicKey());

        Path file = dir.toPath().resolve("wristback-adb.v1");
        byte[] damaged = Files.readAllBytes(file);
        damaged[damaged.length - 1] ^= 1;
        for (byte[] invalid : new byte[][]{damaged, Arrays.copyOf(damaged, 4), new byte[0]}) {
            Files.write(file, invalid);
            assertThrows(Exception.class, () -> PairIdentity.load(dir, key));
            assertArrayEquals(invalid, Files.readAllBytes(file));
        }
    }

    @Test public void forgettingIsIdempotentAndPreservesUnrelatedFiles() throws Exception {
        File dir = sandbox.getRoot();
        SecretKey key = newKey();
        Path other = Files.write(dir.toPath().resolve("other.txt"), "keep".getBytes(StandardCharsets.UTF_8));
        PairIdentity.create().save(dir, key);
        Path pending = Files.write(dir.toPath().resolve("wristback-adb.v1.new"), new byte[1]);
        PairIdentity.delete(dir);
        PairIdentity.delete(dir);
        assertFalse(Files.exists(pending));
        assertFalse(PairIdentity.exists(dir));
        assertThrows(Exception.class, () -> PairIdentity.load(dir, key));
        assertEquals("keep", new String(Files.readAllBytes(other), StandardCharsets.UTF_8));
    }
}
