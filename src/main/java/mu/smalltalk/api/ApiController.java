package mu.smalltalk.api;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;

import mu.smalltalk.Services.ChatMessage;
import mu.smalltalk.Services.ChatService;
import mu.smalltalk.Services.GlobalMessageBroadcaster;
import mu.smalltalk.Services.GroupService;
import mu.smalltalk.Services.TokenService;
import mu.smalltalk.Services.UserService;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.LoginToken;
import mu.smalltalk.entitis.User;

/**
 * The JSON API of the web client. Users are identified by a random public id, because the
 * internal id is the email address, which other users must not see.
 */
@RestController
@RequestMapping("/api")
class ApiController {

    record Credentials(String fullName, String email, String password) { }
    record Me(String id, String name, String email, String bio, boolean hasPicture) { }
    record Person(String id, String name, String bio, boolean hasPicture, boolean online) { }
    record Device(String id, String name, Instant lastSeen, boolean current) { }
    record ChatView(String id, String name, boolean direct, List<Person> members, boolean canManage, boolean blocked,
                    int unread, Instant lastMessageAt) { }
    record ReactionView(String userId, String emoji) { }
    record QuoteView(String senderId, String senderName, String text) { }
    record MessageView(String id, String senderId, String senderName, Instant time, String text, String mediaType,
                       String fileName, String cipherText, boolean deleted, boolean unreadable, boolean edited,
                       boolean editable, QuoteView quote, List<ReactionView> reactions) { }
    record MessagesView(List<MessageView> messages, boolean hasOlder, Map<String, Instant> readTimes) { }
    record ProfileChange(String name, String bio) { }
    record PasswordChange(String current, String replacement) { }
    record NewGroup(String name, List<String> members) { }
    record Members(List<String> members) { }
    record DirectChat(String userId) { }
    record NewMessage(String text, String replyTo) { }
    record Text(String text) { }
    record Emoji(String emoji) { }
    record Created(String id) { }

    private static final int MAX_MESSAGES = 1_000;

    private final UserService users;
    private final GroupService groups;
    private final ChatService chats;
    private final TokenService tokens;
    private final GlobalMessageBroadcaster broadcaster;
    private final boolean secureCookie;

    ApiController(UserService users, GroupService groups, ChatService chats, TokenService tokens,
                  GlobalMessageBroadcaster broadcaster,
                  @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
        this.users = users;
        this.groups = groups;
        this.chats = chats;
        this.tokens = tokens;
        this.broadcaster = broadcaster;
        this.secureCookie = secureCookie;
    }

    // ---------------------------------------------------------------- login

    @PostMapping("/auth/register")
    ResponseEntity<Me> register(@RequestBody Credentials body,
                                @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String agent) {
        return loggedIn(users.registerUser(body.fullName(), body.email(), body.password()), agent);
    }

    @PostMapping("/auth/login")
    ResponseEntity<Me> login(@RequestBody Credentials body,
                             @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String agent) {
        return loggedIn(users.authenticateUser(body.email(), body.password()), agent);
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        tokens.check(ApiAuthInterceptor.secretOf(request)).ifPresent(token -> tokens.revoke(token.userId(), token.id()));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", 0)).build();
    }

    private ResponseEntity<Me> loggedIn(User user, String agent) {
        String secret = tokens.create(user.getEmail(), agent);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(secret, TokenService.LIFETIME.toSeconds())).body(meOf(user));
    }

    private String cookie(String value, long seconds) {
        return ResponseCookie.from(ApiAuthInterceptor.COOKIE, value).httpOnly(true).secure(secureCookie)
                .sameSite("Strict").path("/api").maxAge(seconds).build().toString();
    }

    // ---------------------------------------------------------------- profile

    @GetMapping("/me")
    Me me(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me) {
        return meOf(users.getUser(me.userId()));
    }

    @PutMapping("/me")
    Me updateProfile(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @RequestBody ProfileChange body) {
        return meOf(users.updateProfile(me.userId(), body.name(), body.bio()));
    }

    /** Changing the password disconnects every other device. */
    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @RequestBody PasswordChange body) {
        users.changePassword(me.userId(), body.current(), body.replacement());
        tokens.revokeOthers(me.userId(), me.id());
    }

    @PostMapping("/me/picture")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setPicture(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @RequestParam MultipartFile file)
            throws IOException {
        users.savePicture(me.userId(), file.getContentType(), file.getBytes());
    }

    @GetMapping("/me/devices")
    List<Device> devices(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me) {
        return tokens.list(me.userId()).stream()
                .map(token -> new Device(token.id(), token.device(), token.lastSeen(), token.id().equals(me.id())))
                .toList();
    }

    @DeleteMapping("/me/devices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String id) {
        tokens.revoke(me.userId(), id);
    }

    // ---------------------------------------------------------------- people

    @GetMapping("/users")
    List<Person> findUsers(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me,
                           @RequestParam(defaultValue = "") String query) {
        List<User> found = users.search(me.userId(), query);
        Set<String> pictures = picturesOf(found);
        return found.stream().map(user -> personOf(user, pictures)).toList();
    }

    @GetMapping("/users/{id}/picture")
    ResponseEntity<Resource> picture(@PathVariable String id) {
        return users.getPicture(users.emailOf(id))
                .map(picture -> ResponseEntity.ok().contentType(MediaType.parseMediaType(picture.mimeType()))
                        .cacheControl(CacheControl.noCache().cachePrivate())
                        .<Resource>body(new ByteArrayResource(picture.content())))
                .orElse(ResponseEntity.notFound().build());
    }

    // ---------------------------------------------------------------- chats

    @GetMapping("/chats")
    List<ChatView> chats(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me) {
        List<Group> mine = groups.getUserGroups(me.userId());
        Map<String, Integer> unread = chats.getUnreadCounts(mine, me.userId());
        Map<String, User> members = users.getUsers(mine.stream().flatMap(chat -> chat.getUsers().stream())
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(User::getEmail, Function.identity()));
        Set<String> pictures = picturesOf(members.values());
        List<String> blocked = users.getUser(me.userId()).getBlockedUsers();
        return mine.stream().map(chat -> new ChatView(chat.getId(), chat.getName(), chat.isDirect(),
                chat.getUsers().stream().filter(members::containsKey)
                        .map(id -> personOf(members.get(id), pictures)).toList(),
                groups.canManage(chat, me.userId()),
                chat.isDirect() && chat.getUsers().stream().anyMatch(blocked::contains),
                unread.getOrDefault(chat.getId(), 0), instant(chat.getLastMessageAt()))).toList();
    }

    @PostMapping("/chats")
    Created createGroup(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @RequestBody NewGroup body) {
        return new Created(groups.createGroup(body.name(), me.userId(), emailsOf(body.members())).getId());
    }

    @PostMapping("/chats/direct")
    Created openDirect(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @RequestBody DirectChat body) {
        return new Created(groups.openDirectChat(me.userId(), users.emailOf(body.userId())).getId());
    }

    @PostMapping("/chats/{chatId}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addMembers(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
                    @RequestBody Members body) {
        groups.addMembers(chatId, me.userId(), emailsOf(body.members()));
    }

    /** Removes a member, or leaves the group when the user removes themselves. */
    @DeleteMapping("/chats/{chatId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
                      @PathVariable String userId) {
        groups.removeMember(chatId, me.userId(), users.emailOf(userId));
    }

    @PutMapping("/chats/{chatId}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId) {
        users.setBlocked(me.userId(), groups.otherUser(chatId, me.userId()), true);
    }

    @DeleteMapping("/chats/{chatId}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblock(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId) {
        users.setBlocked(me.userId(), groups.otherUser(chatId, me.userId()), false);
    }

    // ---------------------------------------------------------------- messages

    @GetMapping("/chats/{chatId}/messages")
    MessagesView messages(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
                          @RequestParam(defaultValue = "40") int limit) {
        ChatService.MessagePage page = chats.getMessages(chatId, me.userId(), Math.max(1, Math.min(limit, MAX_MESSAGES)));
        Map<String, LocalDateTime> readTimes = chats.getReadTimes(chatId, me.userId());
        Map<String, User> known = peopleIn(page.messages(), readTimes.keySet());
        return new MessagesView(page.messages().stream().map(message -> viewOf(message, known)).toList(),
                page.hasOlder(), readTimes.entrySet().stream().filter(entry -> known.containsKey(entry.getKey()))
                        .collect(Collectors.toMap(entry -> known.get(entry.getKey()).getPublicId(),
                                entry -> instant(entry.getValue()))));
    }

    @GetMapping("/chats/{chatId}/search")
    List<MessageView> search(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
                             @RequestParam String query) {
        List<ChatMessage> found = chats.search(chatId, me.userId(), query);
        Map<String, User> known = peopleIn(found, Set.of());
        return found.stream().map(message -> viewOf(message, known)).toList();
    }

    @PostMapping("/chats/{chatId}/messages")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void send(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
              @RequestBody NewMessage body) {
        chats.sendText(chatId, me.userId(), body.text(), body.replyTo());
    }

    @PostMapping("/chats/{chatId}/files")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void sendFile(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId,
                  @RequestParam MultipartFile file) throws IOException {
        String name = file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()
                ? "file" : file.getOriginalFilename();
        String type = file.getContentType() == null ? null : file.getContentType().split(";")[0].trim();
        chats.sendFile(chatId, me.userId(), name, type, file.getBytes());
    }

    @PostMapping("/chats/{chatId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String chatId) {
        chats.markRead(chatId, me.userId());
    }

    @PutMapping("/messages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void edit(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String id, @RequestBody Text body) {
        chats.editText(id, me.userId(), body.text());
    }

    @DeleteMapping("/messages/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String id) {
        chats.deleteMessage(id, me.userId());
    }

    @PutMapping("/messages/{id}/reaction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void react(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String id, @RequestBody Emoji body) {
        chats.react(id, me.userId(), body.emoji());
    }

    /** The decrypted file. Anything but pictures and sound is always downloaded, never opened in the page. */
    @GetMapping("/messages/{id}/file")
    ResponseEntity<Resource> file(@RequestAttribute(ApiAuthInterceptor.TOKEN) LoginToken me, @PathVariable String id) {
        return chats.getMedia(id, me.userId()).map(file -> {
            boolean download = file.mimeType().equals(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            String name = chats.getMessage(id, me.userId()).map(ChatMessage::fileName).orElse("file");
            ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                    .filename(name, java.nio.charset.StandardCharsets.UTF_8).build();
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mimeType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .<Resource>body(new ByteArrayResource(file.content()));
        }).orElse(ResponseEntity.notFound().build());
    }

    // ---------------------------------------------------------------- conversion

    private Me meOf(User user) {
        return new Me(user.getPublicId(), user.getFullName(), user.getEmail(), user.getBio(),
                !picturesOf(List.of(user)).isEmpty());
    }

    private Person personOf(User user, Set<String> pictures) {
        return new Person(user.getPublicId(), user.getFullName(), user.getBio(),
                pictures.contains(user.getEmail()), broadcaster.isOnline(user.getEmail()));
    }

    private Set<String> picturesOf(Collection<User> people) {
        return users.getPictureTypes(people.stream().map(User::getEmail).toList()).keySet();
    }

    private List<String> emailsOf(List<String> publicIds) {
        return publicIds == null ? List.of() : publicIds.stream().map(users::emailOf).toList();
    }

    /** Everyone who appears in the messages, including people who already left the chat. */
    private Map<String, User> peopleIn(List<ChatMessage> messages, Set<String> more) {
        Set<String> ids = new HashSet<>(more);
        for (ChatMessage message : messages) {
            ids.add(message.senderId());
            if (message.quote() != null) {
                ids.add(message.quote().senderId());
            }
            message.reactions().forEach(reaction -> ids.add(reaction.userId()));
        }
        return users.getUsers(ids).stream().collect(Collectors.toMap(User::getEmail, Function.identity()));
    }

    private static MessageView viewOf(ChatMessage message, Map<String, User> known) {
        User sender = known.get(message.senderId());
        ChatMessage.Quote quote = message.quote();
        User quoted = quote == null ? null : known.get(quote.senderId());
        return new MessageView(message.id(), sender == null ? null : sender.getPublicId(),
                sender == null ? null : sender.getFullName(), instant(message.time()), message.text(),
                message.mediaType(), message.fileName(), message.cipherText(), message.deleted(), message.unreadable(),
                message.edited(), message.mediaType() == null && message.cipherText() != null,
                quote == null ? null : new QuoteView(quoted == null ? null : quoted.getPublicId(),
                        quoted == null ? null : quoted.getFullName(), quote.text()),
                message.reactions().stream().filter(reaction -> known.containsKey(reaction.userId()))
                        .map(reaction -> new ReactionView(known.get(reaction.userId()).getPublicId(), reaction.emoji()))
                        .toList());
    }

    /** Times are stored without a zone, in the zone of the server. */
    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant();
    }
}
