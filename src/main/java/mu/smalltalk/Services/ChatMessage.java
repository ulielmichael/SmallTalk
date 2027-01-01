package mu.smalltalk.Services;

import java.time.LocalDateTime;
import java.util.List;

import mu.smalltalk.entitis.Reaction;

/**
 * A decrypted message, ready for display.
 *
 * @param mediaType  IMAGE, SOUND, FILE or null for a text message
 * @param cipherText Base64 of the stored bytes, or null when the message is not encrypted
 * @param quote      the message this one answers, or null
 */
public record ChatMessage(String id, String senderId, LocalDateTime time, String text, String mediaType,
                          String mimeType, String fileName, String cipherText, boolean deleted, boolean unreadable,
                          boolean edited, Quote quote, List<Reaction> reactions) {

    public record Quote(String senderId, String text) { }

    /** One line that describes the message, for quotes and search results. */
    public String summary() {
        if (deleted) {
            return "Deleted message";
        }
        if (unreadable) {
            return "Unreadable message";
        }
        String line = mediaType == null ? text : fileName == null ? "File" : fileName;
        return line.length() > 120 ? line.substring(0, 120) + "…" : line;
    }

    ChatMessage withQuote(Quote newQuote) {
        return new ChatMessage(id, senderId, time, text, mediaType, mimeType, fileName, cipherText, deleted,
                unreadable, edited, newQuote, reactions);
    }
}
