package mu.smalltalk.Services;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import mu.smalltalk.Repositories.MessageRepository;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.GlobalMessageBroadcaster.EventType;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.Message;

/** Sends, reads and deletes messages. Every operation checks that the user belongs to the chat. */
@Service
public class ChatService {

    public static final int MAX_TEXT_LENGTH = 5_000;
    /** A MongoDB document is limited to 16 MB, including the encryption overhead. */
    public static final int MAX_FILE_BYTES = 12 * 1024 * 1024;

    public record MessagePage(List<ChatMessage> messages, boolean hasOlder) { }

    public record MediaFile(byte[] content, String mimeType) { }

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int ENCRYPTION_VERSION = 1;

    // Only types that a browser shows without running scripts. SVG is excluded on purpose.
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final Set<String> SOUND_TYPES = Set.of("audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav",
            "audio/ogg", "audio/webm", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/flac");

    private final MessageRepository messageRepository;
    private final GroupService groupService;
    private final EncryptionService encryptionService;
    private final GlobalMessageBroadcaster broadcaster;

    public ChatService(MessageRepository messageRepository, GroupService groupService,
                       EncryptionService encryptionService, GlobalMessageBroadcaster broadcaster) {
        this.messageRepository = messageRepository;
        this.groupService = groupService;
        this.encryptionService = encryptionService;
        this.broadcaster = broadcaster;
    }

    public void sendText(String chatId, String senderId, String text) {
        Group chat = groupService.requireMember(chatId, senderId);
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("The message is empty");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("The message is too long (up to " + MAX_TEXT_LENGTH + " characters)");
        }
        Message message = new Message(senderId, chatId);
        message.setTextContent(encrypt(message, "text", text.strip().getBytes(StandardCharsets.UTF_8)));
        save(message, chat);
    }

    public void sendFile(String chatId, String senderId, String fileName, String mimeType, byte[] content) {
        Group chat = groupService.requireMember(chatId, senderId);
        if (content.length == 0 || content.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("The file is empty or larger than "
                    + MAX_FILE_BYTES / 1024 / 1024 + " MB");
        }
        Message message = new Message(senderId, chatId);
        message.setMediaContentType(mediaTypeOf(mimeType));
        message.setMimeType(mimeType);
        message.setFileName(encrypt(message, "name", fileName.getBytes(StandardCharsets.UTF_8)));
        message.setMediaContent(encrypt(message, "media", content));
        save(message, chat);
    }

    /** The newest messages of a chat, oldest first. */
    public MessagePage getMessages(String chatId, String userId, int limit) {
        groupService.requireMember(chatId, userId);
        List<Message> stored = messageRepository.findLatest(chatId, PageRequest.of(0, limit + 1));
        boolean hasOlder = stored.size() > limit;
        List<ChatMessage> messages = new ArrayList<>();
        stored.stream().limit(limit).forEach(message -> toChatMessage(message).ifPresent(messages::add));
        Collections.reverse(messages);
        return new MessagePage(messages, hasOlder);
    }

    public Optional<ChatMessage> getMessage(String messageId, String userId) {
        return messageRepository.findById(messageId).flatMap(message -> {
            groupService.requireMember(message.getChatId(), userId);
            return toChatMessage(message);
        });
    }

    /** The decrypted file of a message, or empty when it was deleted or cannot be read. */
    public Optional<MediaFile> getMedia(String messageId, String userId) {
        Message message = messageRepository.findById(messageId).orElse(null);
        if (message == null || message.isDeleted()) {
            return Optional.empty();
        }
        groupService.requireMember(message.getChatId(), userId);
        if (message.getEncryptionVersion() == 0) {
            return LegacyMessageParser.parse(message)
                    .filter(content -> content.media() != null)
                    .map(content -> new MediaFile(content.media(), safeMimeType(content.mimeType())));
        }
        try {
            return Optional.of(new MediaFile(decrypt(message, "media", message.getMediaContent()),
                    safeMimeType(message.getMimeType())));
        } catch (GeneralSecurityException e) {
            log.error("Could not decrypt the file of message {}", messageId);
            return Optional.empty();
        }
    }

    /** Erases the content of the user's own message and leaves a "deleted" mark. */
    public void deleteMessage(String messageId, String userId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new IllegalArgumentException("Message not found"));
        Group chat = groupService.requireMember(message.getChatId(), userId);
        if (!userId.equals(message.getSenderID())) {
            throw new SecurityException("You can delete only your own messages");
        }
        message.setDeleted(true);
        message.setTextContent(null);
        message.setMediaContent(null);
        message.setFileName(null);
        message.setMediaContentType(null);
        message.setMimeType(null);
        messageRepository.save(message);
        broadcaster.broadcast(new ChatEvent(EventType.MESSAGE_DELETED, chat.getId(), messageId), chat.getUsers());
    }

    static String mediaTypeOf(String mimeType) {
        if (mimeType != null && IMAGE_TYPES.contains(mimeType)) {
            return "IMAGE";
        }
        return mimeType != null && SOUND_TYPES.contains(mimeType) ? "SOUND" : "FILE";
    }

    private static String safeMimeType(String mimeType) {
        return mediaTypeOf(mimeType).equals("FILE") ? "application/octet-stream" : mimeType;
    }

    private void save(Message message, Group chat) {
        message.setEncryptionVersion(ENCRYPTION_VERSION);
        Message saved = messageRepository.save(message);
        broadcaster.broadcast(new ChatEvent(EventType.NEW_MESSAGE, chat.getId(), saved.getId()), chat.getUsers());
    }

    private Optional<ChatMessage> toChatMessage(Message message) {
        if (message.isDeleted()) {
            return Optional.of(view(message, "", null, null, null, null, false));
        }
        if (message.getEncryptionVersion() == 0) {
            return LegacyMessageParser.parse(message)
                    .map(content -> view(message, content.text(), content.mediaType(), content.mimeType(), null, null, false));
        }
        try {
            boolean isFile = message.getMediaContentType() != null;
            byte[] stored = isFile ? message.getFileName() : message.getTextContent();
            String value = new String(decrypt(message, isFile ? "name" : "text", stored), StandardCharsets.UTF_8);
            return Optional.of(view(message, isFile ? "" : value, message.getMediaContentType(), message.getMimeType(),
                    isFile ? value : null, Base64.getEncoder().encodeToString(stored), false));
        } catch (GeneralSecurityException e) {
            log.error("Could not decrypt message {}. Was the encryption key changed?", message.getId());
            return Optional.of(view(message, "", null, null, null, null, true));
        }
    }

    private static ChatMessage view(Message message, String text, String mediaType, String mimeType,
                                    String fileName, String cipherText, boolean unreadable) {
        return new ChatMessage(message.getId(), message.getSenderID(), message.getTime(), text, mediaType,
                mimeType, fileName, cipherText, message.isDeleted(), unreadable);
    }

    private byte[] encrypt(Message message, String field, byte[] value) {
        return encryptionService.encrypt(value, message.getChatId(), field + ":" + message.getSenderID());
    }

    private byte[] decrypt(Message message, String field, byte[] value) throws GeneralSecurityException {
        if (value == null) {
            throw new GeneralSecurityException("Missing content");
        }
        return encryptionService.decrypt(value, message.getChatId(), field + ":" + message.getSenderID());
    }
}
