package mu.smalltalk.Services;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import mu.smalltalk.entitis.Message;

/**
 * Reads messages of the first version of the application. It stored a ready HTML line:
 * {@code [time] name <b>[tag]</b>:<br>body}. Only the body is used, and always as plain text.
 */
final class LegacyMessageParser {

    private static final Pattern LINE = Pattern.compile(
            "\\[[^\\]]*\\] .*?(?: <b>\\[([^\\]]*)\\]</b>)?:<br>(.*)", Pattern.DOTALL);
    private static final Pattern MEDIA = Pattern.compile("src='data:([^;']+);base64,([A-Za-z0-9+/=]+)'");

    record Content(String text, String mediaType, String mimeType, byte[] media) { }

    private LegacyMessageParser() { }

    /** Empty for technical lines ("Encrypted", "File Encrypted") and for duplicate media records. */
    static Optional<Content> parse(Message message) {
        if (message.getTextContent() == null) {
            return Optional.empty();
        }
        String raw = new String(message.getTextContent(), StandardCharsets.UTF_8);
        Matcher line = LINE.matcher(raw);
        if (!line.matches()) {
            return Optional.of(new Content(raw, null, null, null));
        }
        String tag = line.group(1);
        String body = line.group(2);
        if (tag == null) {
            return Optional.of(new Content(body, null, null, null));
        }
        if (tag.equals("תמונה") || tag.equals("אודיו")) {
            Matcher media = MEDIA.matcher(body);
            if (media.find()) {
                String mimeType = media.group(1);
                return Optional.of(new Content("", ChatService.mediaTypeOf(mimeType), mimeType,
                        Base64.getDecoder().decode(media.group(2))));
            }
        }
        return Optional.empty();
    }
}
