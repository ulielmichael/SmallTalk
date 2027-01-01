package mu.smalltalk.Services;

import java.time.LocalDateTime;

/**
 * A decrypted message, ready for display.
 *
 * @param mediaType  IMAGE, SOUND, FILE or null for a text message
 * @param cipherText Base64 of the stored bytes, or null when the message is not encrypted
 */
public record ChatMessage(String id, String senderId, LocalDateTime time, String text, String mediaType,
                          String mimeType, String fileName, String cipherText, boolean deleted, boolean unreadable) {
}
