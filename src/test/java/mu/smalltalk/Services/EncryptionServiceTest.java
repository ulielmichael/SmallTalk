package mu.smalltalk.Services;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EncryptionServiceTest {

    @TempDir
    Path folder;

    private final byte[] text = "שלום עולם".getBytes(StandardCharsets.UTF_8);

    private EncryptionService service() {
        return new EncryptionService("", folder.resolve("keys/master.key").toString());
    }

    @Test
    void decryptsAfterRestartWithTheSameKeyFile() throws Exception {
        byte[] stored = service().encrypt(text, "chat", "text:a");
        assertArrayEquals(text, service().decrypt(stored, "chat", "text:a"));
    }

    @Test
    void sameTextIsNeverStoredTheSameWayTwice() {
        EncryptionService service = service();
        assertNotEquals(java.util.Arrays.toString(service.encrypt(text, "chat", "text:a")),
                java.util.Arrays.toString(service.encrypt(text, "chat", "text:a")));
    }

    @Test
    void rejectsChangedBytesOtherChatOtherSenderAndOtherKey() {
        EncryptionService service = service();
        byte[] stored = service.encrypt(text, "chat", "text:a");
        assertThrows(GeneralSecurityException.class, () -> service.decrypt(stored, "other", "text:a"));
        assertThrows(GeneralSecurityException.class, () -> service.decrypt(stored, "chat", "text:b"));
        EncryptionService otherKey = new EncryptionService("", folder.resolve("other.key").toString());
        assertThrows(GeneralSecurityException.class, () -> otherKey.decrypt(stored, "chat", "text:a"));
        stored[stored.length - 1] ^= 1;
        assertThrows(GeneralSecurityException.class, () -> service.decrypt(stored, "chat", "text:a"));
    }

    @Test
    void refusesInvalidKeyInsteadOfReplacingIt() throws Exception {
        Path file = Files.writeString(folder.resolve("bad.key"), "c2hvcnQ=");
        assertThrows(IllegalStateException.class, () -> new EncryptionService("", file.toString()));
        assertEquals("c2hvcnQ=", Files.readString(file));
    }
}
