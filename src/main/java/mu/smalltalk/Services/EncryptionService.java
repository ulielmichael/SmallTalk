package mu.smalltalk.Services;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Encrypts message content before it reaches the database, with AES-256-GCM.
 * Every chat has its own key, derived from one master key, and every value has its own
 * random IV. GCM also detects any change to the stored bytes.
 *
 * The server holds the master key, so this protects a leaked database. It is not
 * end-to-end encryption: that requires keys that exist only in the users' browsers.
 */
@Service
public class EncryptionService {

    private static final Logger log = LoggerFactory.getLogger(EncryptionService.class);
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final byte[] masterKey;

    @Autowired
    public EncryptionService(@Value("${smalltalk.encryption.key:}") String configuredKey,
                             @Value("${smalltalk.encryption.key-file}") String keyFile) {
        this.masterKey = configuredKey.isBlank()
                ? loadOrCreateKey(Path.of(keyFile))
                : decodeKey(configuredKey, "SMALLTALK_ENCRYPTION_KEY");
    }

    /** @param context binds the ciphertext to its place (sender and field), so it cannot be moved elsewhere */
    public byte[] encrypt(byte[] plain, String chatId, String context) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, iv, chatId, context).doFinal(plain);
            return ByteBuffer.allocate(IV_BYTES + encrypted.length).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt the message", e);
        }
    }

    /** @throws GeneralSecurityException when the key is wrong or the stored bytes were changed */
    public byte[] decrypt(byte[] stored, String chatId, String context) throws GeneralSecurityException {
        if (stored.length < IV_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Encrypted content is too short");
        }
        byte[] iv = new byte[IV_BYTES];
        System.arraycopy(stored, 0, iv, 0, IV_BYTES);
        return cipher(Cipher.DECRYPT_MODE, iv, chatId, context)
                .doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
    }

    private Cipher cipher(int mode, byte[] iv, String chatId, String context) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(masterKey, "HmacSHA256"));
        byte[] chatKey = mac.doFinal(("smalltalk:chat:" + chatId).getBytes(StandardCharsets.UTF_8));

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(chatKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private byte[] loadOrCreateKey(Path file) {
        try {
            if (!Files.exists(file)) {
                createKeyFile(file);
            }
            return decodeKey(Files.readString(file), file.toString());
        } catch (IOException e) {
            throw new IllegalStateException("Could not read or create the encryption key file " + file, e);
        }
    }

    private void createKeyFile(Path file) throws IOException {
        byte[] key = new byte[KEY_BYTES];
        random.nextBytes(key);
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        try {
            if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
                Files.createFile(file, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));
            } else {
                Files.createFile(file);
            }
        } catch (FileAlreadyExistsException e) {
            return;     // another instance created it first
        }
        Files.writeString(file, Base64.getEncoder().encodeToString(key), StandardOpenOption.WRITE);
        log.warn("Created a new message encryption key in {}. Back it up: without it, stored messages cannot be read.", file);
    }

    private static byte[] decodeKey(String base64, String source) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The encryption key in " + source + " is not valid Base64");
        }
        if (key.length != KEY_BYTES) {
            throw new IllegalStateException("The encryption key in " + source + " must be exactly 32 bytes");
        }
        return key;
    }
}
