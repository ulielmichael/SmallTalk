package mu.smalltalk.Services;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;

import mu.smalltalk.Repositories.GroupRepository;
import mu.smalltalk.Repositories.MessageRepository;
import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.GlobalMessageBroadcaster.EventType;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.Message;
import mu.smalltalk.entitis.User;

/**
 * Runs against a real MongoDB, in a new database that is dropped after each test.
 * Example: TEST_MONGODB_URI=mongodb://localhost:27017 mvn test
 */
@EnabledIfEnvironmentVariable(named = "TEST_MONGODB_URI", matches = ".+")
class ChatServiceIT {

    private static final String A = "a@x.com";
    private static final String B = "b@x.com";
    private static final String X = "stranger@x.com";

    @TempDir
    Path folder;

    private MongoClient client;
    private MongoTemplate mongo;
    private GlobalMessageBroadcaster broadcaster;
    private UserService users;
    private GroupService groups;
    private ChatService chat;
    private String group;

    @BeforeEach
    void setUp() {
        client = MongoClients.create(System.getenv("TEST_MONGODB_URI"));
        mongo = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client,
                "smalltalk_test_" + UUID.randomUUID().toString().replace("-", "")));
        MongoRepositoryFactory repositories = new MongoRepositoryFactory(mongo);
        UserRepository userRepository = repositories.getRepository(UserRepository.class);
        broadcaster = new GlobalMessageBroadcaster();
        users = new UserService(userRepository, mongo);
        groups = new GroupService(repositories.getRepository(GroupRepository.class), userRepository, mongo, broadcaster);
        chat = new ChatService(repositories.getRepository(MessageRepository.class), groups,
                new EncryptionService("", folder.resolve("key").toString()), broadcaster, users, mongo);
        for (String email : List.of(A, B, X)) {
            userRepository.insert(new User(email.substring(0, 1), email, "secret-password"));
        }
        group = groups.createGroup("Friends", A, List.of(B)).getId();
    }

    @AfterEach
    void tearDown() {
        mongo.getDb().drop();
        client.close();
    }

    private List<ChatMessage> messages() {
        return chat.getMessages(group, B, 30).messages();
    }

    private String send(String text) {
        chat.sendText(group, A, text, null);
        return messages().get(messages().size() - 1).id();
    }

    @Test
    void storesOnlyCipherTextAndReadsItBack() {
        send("very secret");
        Document stored = mongo.getCollection("Messages").find().first();
        byte[] bytes = stored.get("textContent", org.bson.types.Binary.class).getData();
        assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("secret"));
        assertEquals("very secret", messages().get(0).text());
    }

    @Test
    void strangersAreRefusedEverywhere() {
        String id = send("hi");
        for (Runnable action : List.<Runnable>of(
                () -> chat.getMessages(group, X, 30), () -> chat.getMessage(id, X), () -> chat.getMedia(id, X),
                () -> chat.sendText(group, X, "hi", null), () -> chat.sendFile(group, X, "f", "text/plain", new byte[1]),
                () -> chat.react(id, X, "👍"), () -> chat.editText(id, X, "no"), () -> chat.deleteMessage(id, X),
                () -> chat.search(group, X, "hi"), () -> chat.markRead(group, X), () -> chat.typing(group, X),
                () -> chat.getReadTimes(group, X), () -> groups.addMembers(group, X, List.of(X)),
                () -> groups.removeMember(group, X, B))) {
            assertThrows(SecurityException.class, action::run);
        }
    }

    @Test
    void membersCannotChangeOthersMessagesOrManageTheGroup() {
        String id = send("mine");
        assertThrows(SecurityException.class, () -> chat.editText(id, B, "changed"));
        assertThrows(SecurityException.class, () -> chat.deleteMessage(id, B));
        assertThrows(SecurityException.class, () -> groups.addMembers(group, B, List.of(X)));
        assertThrows(SecurityException.class, () -> groups.removeMember(group, B, A));
    }

    @Test
    void editsDeletesAndQuotes() {
        String id = send("first");
        chat.sendText(group, B, "answer", id);
        assertEquals("first", messages().get(1).quote().text());
        chat.editText(id, A, "second");
        assertTrue(messages().get(0).edited());
        assertEquals("second", messages().get(1).quote().text());
        chat.react(id, B, "👍");
        chat.deleteMessage(id, A);
        assertTrue(messages().get(0).deleted());
        assertEquals("Deleted message", messages().get(1).quote().text());
        Document stored = mongo.getCollection("Messages").find(new Document("deleted", true)).first();
        assertFalse(stored.containsKey("textContent") || stored.containsKey("reactions"));
        assertThrows(IllegalArgumentException.class, () -> chat.editText(id, A, "back"));
    }

    @Test
    void quoteFromAnotherChatIsIgnored() {
        String id = send("private to the group");
        Group other = groups.openDirectChat(B, X);
        chat.sendText(other.getId(), B, "look", id);
        assertNull(chat.getMessages(other.getId(), X, 30).messages().get(0).quote());
    }

    @Test
    void eachUserHasOneReaction() {
        String id = send("hi");
        chat.react(id, A, "👍");
        chat.react(id, B, "👍");
        chat.react(id, B, "😂");
        assertEquals(2, messages().get(0).reactions().size());
        chat.react(id, B, "😂");
        assertEquals(1, messages().get(0).reactions().size());
    }

    @Test
    void countsUnreadUntilRead() {
        send("one");
        send("two");
        Collection<Group> chats = groups.getUserGroups(B);
        assertEquals(2, chat.getUnreadCounts(chats, B).get(group));
        assertTrue(chat.getUnreadCounts(groups.getUserGroups(A), A).isEmpty());
        chat.markRead(group, B);
        assertTrue(chat.getUnreadCounts(groups.getUserGroups(B), B).isEmpty());
        assertFalse(chat.getReadTimes(group, A).get(B).isBefore(messages().get(1).time()));
        send("three");
        assertEquals(1, chat.getUnreadCounts(groups.getUserGroups(B), B).get(group));
    }

    @Test
    void searchesTextAndFileNames() {
        send("שלום עולם");
        send("Hello World");
        chat.sendFile(group, A, "world.pdf", "application/pdf", new byte[] { 1 });
        assertEquals(1, chat.search(group, B, "עולם").size());
        assertEquals(2, chat.search(group, B, "WORLD").size());
        assertTrue(chat.search(group, B, " ").isEmpty());
    }

    @Test
    void blockingStopsBothSidesOfAPrivateChatOnly() {
        String direct = groups.openDirectChat(A, B).getId();
        assertEquals(direct, groups.openDirectChat(B, A).getId());
        users.setBlocked(B, A, true);
        assertThrows(IllegalArgumentException.class, () -> chat.sendText(direct, A, "hi", null));
        assertThrows(IllegalArgumentException.class, () -> chat.sendText(direct, B, "hi", null));
        send("the group still works");
        users.setBlocked(B, A, false);
        chat.sendText(direct, A, "hi", null);
    }

    @Test
    void leavingPassesOwnershipOn() {
        groups.removeMember(group, A, A);
        assertTrue(groups.getUserGroups(A).isEmpty());
        assertTrue(groups.canManage(groups.getUserGroups(B).get(0), B));
        assertThrows(SecurityException.class, () -> chat.getMessages(group, A, 30));
    }

    @Test
    void eachMemberGetsOneEventAndStrangersGetNone() {
        List<ChatEvent> member = new ArrayList<>();
        List<ChatEvent> stranger = new ArrayList<>();
        broadcaster.register(B, member::add);
        broadcaster.register(X, stranger::add);
        stranger.clear();
        send("hi");
        assertEquals(1, member.stream().filter(event -> event.type() == EventType.NEW_MESSAGE).count());
        assertTrue(stranger.isEmpty());
    }

    @Test
    void unsafeFileTypesAreOnlyOfferedAsDownloads() {
        chat.sendFile(group, A, "x.svg", "image/svg+xml", new byte[] { 1, 2, 3 });
        ChatMessage message = messages().get(0);
        assertEquals("FILE", message.mediaType());
        ChatService.MediaFile file = chat.getMedia(message.id(), B).orElseThrow();
        assertEquals("application/octet-stream", file.mimeType());
        assertArrayEquals(new byte[] { 1, 2, 3 }, file.content());
    }

    @Test
    void readsMessagesOfTheFirstVersion() {
        for (String html : List.of("[2025-06-09 19:40:00] Alice:<br>hi <img src=x onerror=alert(1)>",
                "[2025-06-09 19:40:00] Alice <b>[Encrypted]</b>:<br>AAAA",
                "[2025-06-09 19:40:00] Alice <b>[תמונה]</b>:<br><img src='data:image/png;base64,AQID' alt='Image'>")) {
            Message message = new Message(A, group);
            message.setTextContent(html.getBytes(StandardCharsets.UTF_8));
            mongo.insert(message);
        }
        List<ChatMessage> result = messages();
        assertEquals(2, result.size());
        assertEquals("hi <img src=x onerror=alert(1)>", result.get(0).text());
        assertEquals("IMAGE", result.get(1).mediaType());
        assertArrayEquals(new byte[] { 1, 2, 3 }, chat.getMedia(result.get(1).id(), B).orElseThrow().content());
    }

    @Test
    void profilePictureAndPassword() {
        users.savePicture(A, "image/png", new byte[] { 1 });
        assertEquals("image/png", users.getPictureTypes(List.of(A, B)).get(A));
        assertThrows(IllegalArgumentException.class, () -> users.savePicture(A, "image/svg+xml", new byte[] { 1 }));
        assertThrows(IllegalArgumentException.class, () -> users.changePassword(A, "wrong", "new-password"));
        users.changePassword(A, "secret-password", "new-password");
        assertEquals(A, users.authenticateUser(A, "new-password").getEmail());
    }
}
