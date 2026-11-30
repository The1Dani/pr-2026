package org.example;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts private messages with AES-256-GCM.
 * <ul>
 *   <li>Key: SHA-256 of the shared passphrase (UTF-8), i.e. 32 bytes.</li>
 *   <li>IV: 12 random bytes, new for every message.</li>
 *   <li>Tag: 128 bits.</li>
 *   <li>Associated data: {@code senderSessionId + "\n" + recipientSessionId} (UTF-8). It is not
 *       encrypted but is authenticated, so a ciphertext can't be replayed under another sender or
 *       recipient.</li>
 *   <li>Wire format: {@code Base64(iv || ciphertext || tag)}, put in the packet's {@code text} field.</li>
 * </ul>
 * Instances are thread-safe: a new {@link Cipher} is created for every call.
 */
public final class MessageCipher {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public MessageCipher(String passphrase) {
        this.key = new SecretKeySpec(sha256(passphrase), "AES");
    }

    private static byte[] sha256(String passphrase) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(passphrase.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** Encrypts {@code plaintext} for the message from {@code fromSessionId} to {@code toSessionId}. */
    public String encrypt(String plaintext, String fromSessionId, String toSessionId) {
        byte[] iv = new byte[IV_LENGTH];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(associatedData(fromSessionId, toSessionId));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)); // ciphertext || tag
            return Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    /**
     * Decrypts and authenticates a message produced by {@link #encrypt}.
     *
     * @throws DecryptionException if the text isn't valid Base64, is too short, or fails authentication
     *                             (wrong passphrase, tampered data, or mismatched session ids)
     */
    public String decrypt(String encoded, String fromSessionId, String toSessionId) throws DecryptionException {
        byte[] data;
        try {
            data = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new DecryptionException("not valid Base64");
        }
        if (data.length < IV_LENGTH + TAG_LENGTH_BITS / 8) {
            throw new DecryptionException("too short");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, data, 0, IV_LENGTH));
            cipher.updateAAD(associatedData(fromSessionId, toSessionId));
            byte[] plain = cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new DecryptionException("authentication failed (wrong passphrase?)");
        } catch (GeneralSecurityException e) {
            throw new DecryptionException(e.getMessage());
        }
    }

    private static byte[] associatedData(String fromSessionId, String toSessionId) {
        return (fromSessionId + "\n" + toSessionId).getBytes(StandardCharsets.UTF_8);
    }

    /** A private message that could not be decrypted. */
    public static final class DecryptionException extends Exception {
        public DecryptionException(String message) {
            super(message);
        }
    }
}
