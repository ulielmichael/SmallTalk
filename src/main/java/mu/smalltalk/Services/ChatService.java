package mu.smalltalk.Services;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import mu.smalltalk.Repositories.MessageRepository;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.GlobalMessageBroadcaster.EventType;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.Message;
import mu.smalltalk.entitis.Reaction;
import mu.smalltalk.entitis.ReadState;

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
    private static final int SEARCH_DEPTH = 2_000;

    public static final List<String> REACTIONS = List.of("👍", "❤️", "😂", "😮", "😢", "🙏");

    // Only types that a browser shows without running scripts. SVG is excluded on purpose.
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final Set<String> SOUND_TYPES = Set.of("audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav",
            "audio/ogg", "audio/webm", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/flac");

    private final MessageRepository messageRepository;
    private final GroupService groupService;
    private final EncryptionService encryptionService;
    private final GlobalMessageBroadcaster broadcaster;
    private final UserService userService;
    private final MongoTemplate mongoTemplate;

    public ChatService(MessageRepository messageRepository, GroupService groupService,
                       EncryptionService encryptionService, GlobalMessageBroadcaster broadcaster,
                       UserService userService, MongoTemplate mongoTemplate) {
        this.messageRepository = messageRepository;
        this.groupService = groupService;
        this.encryptionService = encryptionService;
        this.broadcaster = broadcaster;
        this.userService = userService;
        this.mongoTemplate = mongoTemplate;
    }

    /** @param replyToId the message being answered, or null */
    public void sendText(String chatId, String senderId, String text, String replyToId) {
        Group chat = requireCanSend(chatId, senderId);
        String clean = checkText(text);
        Message message = new Message(senderId, chatId);
        message.setTextContent(encrypt(message, "text", clean.getBytes(StandardCharsets.UTF_8)));
        if (replyToId != null && messageRepository.findDetails(replyToId)
                .filter(original -> chatId.equals(original.getChatId())).isPresent()) {
            message.setReplyToId(replyToId);
        }
        save(message, chat);
    }

    /** Replaces the text of the user's own message. */
    public void editText(String messageId, String userId, String text) {
        Message message = requireOwn(messageId, userId);
        if (message.isDeleted() || message.getMediaContentType() != null || message.getEncryptionVersion() == 0) {
            throw new IllegalArgumentException("This message cannot be edited");
        }
        String clean = checkText(text);
        if (toChatMessage(message).filter(old -> old.text().equals(clean)).isPresent()) {
            return;     // nothing changed, so do not mark it as edited
        }
        byte[] encrypted = encrypt(message, "text", clean.getBytes(StandardCharsets.UTF_8));
        change(message, notDeleted(messageId),
                new Update().set("textContent", encrypted).set("editedAt", LocalDateTime.now()));
    }

    /** Sets the user's reaction, or removes it when the same emoji is chosen again. */
    public void react(String messageId, String userId, String emoji) {
        Message message = requireMessage(messageId, userId);
        if (!REACTIONS.contains(emoji)) {
            throw new IllegalArgumentException("Unknown reaction");
        }
        boolean remove = message.getReactions().contains(new Reaction(userId, emoji));
        mongoTemplate.updateFirst(byId(messageId),
                new Update().pull("reactions", new org.bson.Document("userId", userId)), Message.class);
        Criteria target = notDeleted(messageId).and("reactions.userId").ne(userId);
        change(message, target, remove ? new Update() : new Update().push("reactions", new Reaction(userId, emoji)));
    }

    public void sendFile(String chatId, String senderId, String fileName, String mimeType, byte[] content) {
        Group chat = requireCanSend(chatId, senderId);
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
        List<ChatMessage> messages = new ArrayList<>(withQuotes(stored.stream().limit(limit).toList()));
        Collections.reverse(messages);
        return new MessagePage(messages, hasOlder);
    }

    /** Searches the newest messages. They are encrypted, so this happens here and not in the database. */
    public List<ChatMessage> search(String chatId, String userId, String words) {
        groupService.requireMember(chatId, userId);
        String wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return List.of();
        }
        return messageRepository.findLatest(chatId, PageRequest.of(0, SEARCH_DEPTH)).stream()
                .map(this::toChatMessage).flatMap(Optional::stream)
                .filter(message -> !message.deleted() && !message.unreadable())
                .filter(message -> (message.text() + "\n" + (message.fileName() == null ? "" : message.fileName()))
                        .toLowerCase(Locale.ROOT).contains(wanted))
                .limit(50).toList();
    }

    // ---------------------------------------------------------------- read state

    /** Marks everything in the chat as read by the user. */
    public void markRead(String chatId, String userId) {
        Group chat = groupService.requireMember(chatId, userId);
        List<Message> latest = messageRepository.findLatest(chatId, PageRequest.of(0, 1));
        if (latest.isEmpty() || latest.get(0).getTime() == null) {
            return;
        }
        var result = mongoTemplate.upsert(byId(ReadState.idOf(chatId, userId)),
                new Update().setOnInsert("chatId", chatId).setOnInsert("userId", userId)
                        .max("readAt", latest.get(0).getTime()), ReadState.class);
        if (result.getUpsertedId() != null || result.getModifiedCount() > 0) {
            publish(EventType.READ, chat, null, userId);
        }
    }

    /** When each member last read the chat. Members who never opened it are missing. */
    public Map<String, LocalDateTime> getReadTimes(String chatId, String userId) {
        groupService.requireMember(chatId, userId);
        return mongoTemplate.find(Query.query(Criteria.where("chatId").is(chatId)), ReadState.class).stream()
                .collect(Collectors.toMap(ReadState::getUserId, ReadState::getReadAt));
    }

    /** Unread messages per chat. Messages of the first version never count as unread. */
    public Map<String, Integer> getUnreadCounts(Collection<Group> chats, String userId) {
        List<String> readIds = chats.stream().map(chat -> ReadState.idOf(chat.getId(), userId)).toList();
        Map<String, LocalDateTime> readTimes = mongoTemplate
                .find(Query.query(Criteria.where("_id").in(readIds)), ReadState.class).stream()
                .collect(Collectors.toMap(ReadState::getChatId, ReadState::getReadAt));
        Map<String, Integer> counts = new HashMap<>();
        for (Group chat : chats) {
            LocalDateTime readAt = readTimes.get(chat.getId());
            if (chat.getLastMessageAt() == null || (readAt != null && !chat.getLastMessageAt().isAfter(readAt))) {
                continue;   // nothing new, so no need to count
            }
            Criteria unread = Criteria.where("chatId").is(chat.getId()).and("senderID").ne(userId)
                    .and("deleted").ne(true).and("encryptionVersion").gte(1);
            if (readAt != null) {
                unread = unread.and("time").gt(readAt);
            }
            int count = (int) mongoTemplate.count(Query.query(unread).limit(100), Message.class);
            if (count > 0) {
                counts.put(chat.getId(), count);
            }
        }
        return counts;
    }

    public void typing(String chatId, String userId) {
        publish(EventType.TYPING, requireCanSend(chatId, userId), null, userId);
    }

    // ---------------------------------------------------------------- single messages

    public Optional<ChatMessage> getMessage(String messageId, String userId) {
        return messageRepository.findDetails(messageId).flatMap(message -> {
            groupService.requireMember(message.getChatId(), userId);
            return withQuotes(List.of(message)).stream().findFirst();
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
        Message message = requireOwn(messageId, userId);
        change(message, Criteria.where("_id").is(messageId), new Update().set("deleted", true)
                .unset("textContent").unset("mediaContent").unset("fileName").unset("mediaContentType")
                .unset("mimeType").unset("replyToId").unset("reactions"));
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

    private static String checkText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("The message is empty");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("The message is too long (up to " + MAX_TEXT_LENGTH + " characters)");
        }
        return text.strip();
    }

    private Group requireCanSend(String chatId, String userId) {
        Group chat = groupService.requireMember(chatId, userId);
        if (chat.isDirect()) {
            for (String otherId : chat.getUsers()) {
                if (!otherId.equals(userId)
                        && (userService.hasBlocked(otherId, userId) || userService.hasBlocked(userId, otherId))) {
                    throw new IllegalArgumentException("You cannot send messages in this chat");
                }
            }
        }
        return chat;
    }

    private Message requireMessage(String messageId, String userId) {
        Message message = messageRepository.findDetails(messageId)
                .orElseThrow(() -> new IllegalArgumentException("Message not found"));
        groupService.requireMember(message.getChatId(), userId);
        return message;
    }

    private Message requireOwn(String messageId, String userId) {
        Message message = requireMessage(messageId, userId);
        if (!userId.equals(message.getSenderID())) {
            throw new SecurityException("You can change only your own messages");
        }
        return message;
    }

    private static Query byId(String id) {
        return Query.query(Criteria.where("_id").is(id));
    }

    private static Criteria notDeleted(String messageId) {
        return Criteria.where("_id").is(messageId).and("deleted").ne(true);
    }

    /** Changes only the given fields, so that simultaneous edits, reactions and deletes do not undo each other. */
    private void change(Message message, Criteria target, Update update) {
        if (!update.getUpdateObject().isEmpty()) {
            mongoTemplate.updateFirst(Query.query(target), update, Message.class);
        }
        publish(EventType.MESSAGE_CHANGED, groupService.getGroup(message.getChatId()), message.getId(), null);
    }

    private void publish(EventType type, Group chat, String messageId, String userId) {
        broadcaster.broadcast(new ChatEvent(type, chat.getId(), messageId, userId), chat.getUsers());
    }

    private void save(Message message, Group chat) {
        message.setEncryptionVersion(ENCRYPTION_VERSION);
        Message saved = messageRepository.save(message);
        mongoTemplate.updateFirst(byId(chat.getId()), new Update().max("lastMessageAt", saved.getTime()), Group.class);
        publish(EventType.NEW_MESSAGE, chat, saved.getId(), saved.getSenderID());
    }

    /** Converts messages and fills in what they quote, with one query for all the quotes. */
    private List<ChatMessage> withQuotes(List<Message> messages) {
        Set<String> quotedIds = messages.stream().map(Message::getReplyToId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, ChatMessage> quoted = new HashMap<>();
        if (!quotedIds.isEmpty()) {
            Query query = Query.query(Criteria.where("_id").in(quotedIds));
            query.fields().exclude("mediaContent");
            mongoTemplate.find(query, Message.class)
                    .forEach(message -> toChatMessage(message).ifPresent(view -> quoted.put(view.id(), view)));
        }
        List<ChatMessage> result = new ArrayList<>();
        for (Message message : messages) {
            ChatMessage original = message.getReplyToId() == null ? null : quoted.get(message.getReplyToId());
            toChatMessage(message).map(view -> original == null ? view
                    : view.withQuote(new ChatMessage.Quote(original.senderId(), original.summary())))
                    .ifPresent(result::add);
        }
        return result;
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
                mimeType, fileName, cipherText, message.isDeleted(), unreadable, message.getEditedAt() != null,
                null, message.isDeleted() ? List.of() : message.getReactions());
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
