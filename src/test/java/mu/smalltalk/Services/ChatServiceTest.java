package mu.smalltalk.Services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import mu.smalltalk.Repositories.GroupRepository;
import mu.smalltalk.Repositories.MessageRepository;
import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.Message;

class ChatServiceTest {

    @TempDir
    Path folder;

    private final MessageRepository messages = mock(MessageRepository.class);
    private final GroupRepository groups = mock(GroupRepository.class);
    private final GlobalMessageBroadcaster broadcaster = new GlobalMessageBroadcaster();
    private final List<Message> saved = new ArrayList<>();
    private ChatService chat;

    @BeforeEach
    void setUp() {
        Group group = new Group("g1", "Friends", "a@x.com", false);
        group.addUserId("a@x.com");
        group.addUserId("b@x.com");
        when(groups.findById("g1")).thenReturn(Optional.of(group));
        when(messages.save(any())).thenAnswer(call -> {
            Message message = call.getArgument(0);
            message.setId("m1");
            saved.add(message);
            return message;
        });
        when(messages.findLatest(any(), any())).thenAnswer(call -> List.copyOf(saved));
        when(messages.findById("m1")).thenAnswer(call -> saved.stream().findFirst());
        GroupService groupService = new GroupService(groups, mock(UserRepository.class), null, broadcaster);
        chat = new ChatService(messages, groupService,
                new EncryptionService("", folder.resolve("k").toString()), broadcaster);
    }

    @Test
    void storesOnlyCipherTextAndReadsItBack() {
        chat.sendText("g1", "a@x.com", "very secret");
        assertFalse(new String(saved.get(0).getTextContent(), StandardCharsets.ISO_8859_1).contains("secret"));
        assertEquals("very secret", chat.getMessages("g1", "b@x.com", 30).messages().get(0).text());
    }

    @Test
    void strangersCannotReadWriteOrDelete() {
        chat.sendText("g1", "a@x.com", "hi");
        assertThrows(SecurityException.class, () -> chat.getMessages("g1", "x@x.com", 30));
        assertThrows(SecurityException.class, () -> chat.getMessage("m1", "x@x.com"));
        assertThrows(SecurityException.class, () -> chat.getMedia("m1", "x@x.com"));
        assertThrows(SecurityException.class, () -> chat.sendText("g1", "x@x.com", "hi"));
        assertThrows(SecurityException.class, () -> chat.deleteMessage("m1", "b@x.com"));
    }

    @Test
    void eachMemberGetsOneEventAndStrangersGetNone() {
        List<ChatEvent> member = new ArrayList<>();
        List<ChatEvent> stranger = new ArrayList<>();
        broadcaster.register("b@x.com", member::add);
        broadcaster.register("x@x.com", stranger::add);
        member.clear();
        stranger.clear();
        chat.sendText("g1", "a@x.com", "hi");
        assertEquals(1, member.size());
        assertEquals(0, stranger.size());
    }

    @Test
    void unsafeFileTypesAreOnlyOfferedAsDownloads() {
        chat.sendFile("g1", "a@x.com", "x.svg", "image/svg+xml", new byte[] { 1, 2, 3 });
        assertEquals("FILE", chat.getMessages("g1", "b@x.com", 30).messages().get(0).mediaType());
        ChatService.MediaFile file = chat.getMedia("m1", "b@x.com").orElseThrow();
        assertEquals("application/octet-stream", file.mimeType());
        assertArrayEquals(new byte[] { 1, 2, 3 }, file.content());
    }

    @Test
    void deletingErasesTheContent() {
        chat.sendText("g1", "a@x.com", "oops");
        chat.deleteMessage("m1", "a@x.com");
        assertNull(saved.get(0).getTextContent());
        assertTrue(chat.getMessages("g1", "b@x.com", 30).messages().get(0).deleted());
    }

    @Test
    void readsMessagesOfTheFirstVersion() {
        saved.add(legacy("[2025-06-09 19:40:00] Alice:<br>hi <img src=x onerror=alert(1)>"));
        saved.add(legacy("[2025-06-09 19:40:00] Alice <b>[Encrypted]</b>:<br>AAAA"));
        saved.add(legacy("[2025-06-09 19:40:00] Alice <b>[תמונה]</b>:<br><img src='data:image/png;base64,AQID' alt='Image'>"));
        List<ChatMessage> result = chat.getMessages("g1", "a@x.com", 30).messages();
        assertEquals(2, result.size());
        assertEquals("IMAGE", result.get(0).mediaType());
        assertEquals("hi <img src=x onerror=alert(1)>", result.get(1).text());
    }

    private static Message legacy(String html) {
        Message message = new Message("a@x.com", "g1");
        message.setTextContent(html.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
