package mu.smalltalk.Pages;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.avatar.Avatar;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.contextmenu.SubMenu;
import com.vaadin.flow.component.menubar.MenuBar;
import com.vaadin.flow.component.menubar.MenuBarVariant;
import com.vaadin.flow.component.messages.MessageInput;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.component.upload.receivers.MemoryBuffer;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.shared.Registration;

import mu.smalltalk.Services.ChatMessage;
import mu.smalltalk.Services.ChatService;
import mu.smalltalk.Services.GlobalMessageBroadcaster;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.GlobalMessageBroadcaster.EventType;
import mu.smalltalk.Services.GroupService;
import mu.smalltalk.Services.UserService;
import mu.smalltalk.entitis.Group;
import mu.smalltalk.entitis.ProfilePicture;
import mu.smalltalk.entitis.Reaction;
import mu.smalltalk.entitis.User;

/**
 * The chat screen: the user's chats on one side and the open conversation on the other.
 * User content is always added as text, never as HTML.
 */
@Route("chat")
public class Chatpage extends VerticalLayout implements BeforeEnterObserver {

    private static final int PAGE_SIZE = 30;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final ChatService chatService;
    private final GroupService groupService;
    private final UserService userService;
    private final GlobalMessageBroadcaster broadcaster;

    private final Div chatList = new Div();
    private final Div conversation = new Div();
    private final Div messageList = new Div();
    private final H3 chatTitle = new H3();
    private final Span chatMembers = new Span();
    private final Span typingHint = new Span();
    private final Div replyBar = new Div();
    private final MenuBar chatMenu = new MenuBar();

    private final Map<String, String> userNames = new HashMap<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private final Map<String, String> pictureTypes = new HashMap<>();
    private final Map<String, Bubble> bubbles = new HashMap<>();
    private Map<String, LocalDateTime> readTimes = Map.of();
    private List<Group> chats = List.of();
    private Group currentChat;
    private User currentUser;
    private int messageLimit = PAGE_SIZE;
    private boolean showEncryption;
    private boolean pageVisible = true;
    private String replyToId;
    private List<Object> menuState = List.of();
    private Registration broadcasterRegistration;

    /** What is on screen for one message. The ticks are kept to update them when others read. */
    private record Bubble(Component component, ChatMessage message, Span ticks) { }

    public Chatpage(ChatService chatService, GroupService groupService, UserService userService,
                    GlobalMessageBroadcaster broadcaster) {
        this.chatService = chatService;
        this.groupService = groupService;
        this.userService = userService;
        this.broadcaster = broadcaster;
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        currentUser = UserService.getAuthenticatedUser();
        if (currentUser == null) {
            event.forwardTo(LoginPage.class);
        } else if (getComponentCount() == 0) {
            buildPage();
            refreshChats();
        }
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        UI ui = attachEvent.getUI();
        // ui.access also pushes the change to the browser when it is done.
        broadcasterRegistration = broadcaster.register(currentUser.getEmail(),
                event -> ui.access(() -> handleEvent(event)));
        // Messages that arrive while the browser tab is hidden are not marked as read.
        getElement().executeJs("""
                if (window.stVisibility) document.removeEventListener('visibilitychange', window.stVisibility);
                window.stVisibility = () => { if (this.isConnected) this.$server.visibilityChanged(!document.hidden); };
                document.addEventListener('visibilitychange', window.stVisibility);
                window.stVisibility();""");
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        super.onDetach(detachEvent);
        if (broadcasterRegistration != null) {
            broadcasterRegistration.remove();
            broadcasterRegistration = null;
        }
    }

    @ClientCallable
    private void visibilityChanged(boolean visible) {
        pageVisible = visible;
        if (visible && currentChat != null) {
            markRead();
            renderChatList();
        }
    }

    // ---------------------------------------------------------------- layout

    private void buildPage() {
        setSizeFull();
        setPadding(false);
        setSpacing(false);
        addClassName("st-chat-page");

        Button privateChat = new Button("New chat", VaadinIcon.USER.create(), e -> openPrivateChatDialog());
        Button newGroup = new Button("New group", VaadinIcon.GROUP.create(), e -> openGroupDialog());
        privateChat.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);
        newGroup.addThemeVariants(ButtonVariant.LUMO_SMALL);
        Div actions = new Div(privateChat, newGroup);
        actions.addClassName("st-sidebar-actions");
        chatList.addClassName("st-chat-list");
        Div sidebar = new Div(actions, chatList);
        sidebar.addClassName("st-sidebar");

        conversation.addClassName("st-conversation");
        showWelcome();

        Div body = new Div(sidebar, conversation);
        body.addClassName("st-chat-body");
        add(new NavBar("chat"), body);
        setFlexGrow(1, body);

        messageList.addClassName("st-messages");
        messageList.getElement().setAttribute("role", "log");
        replyBar.addClassName("st-reply-bar");
        typingHint.addClassName("st-typing");
        chatMenu.addThemeVariants(MenuBarVariant.LUMO_TERTIARY, MenuBarVariant.LUMO_ICON);
    }

    private void showWelcome() {
        Div welcome = new Div(new Span("Choose a chat, or start a new one"));
        welcome.addClassName("st-empty");
        conversation.removeAll();
        conversation.add(welcome);
    }

    private void showConversation() {
        Button back = new Button(VaadinIcon.ARROW_LEFT.create(), e -> closeChat());
        back.setAriaLabel("Back to chats");
        back.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        back.addClassName("st-back");

        Div titles = new Div(chatTitle, chatMembers, typingHint);
        titles.addClassName("st-chat-titles");
        Div header = new Div(back, titles, chatMenu);
        header.addClassName("st-chat-header");

        MessageInput input = new MessageInput();
        input.addSubmitListener(e -> {
            if (attempt(() -> chatService.sendText(currentChat.getId(), currentUser.getEmail(), e.getValue(), replyToId))) {
                setReply(null);
            }
        });
        input.getElement().addEventListener("input", e -> {
            try {
                chatService.typing(currentChat.getId(), currentUser.getEmail());
            } catch (IllegalArgumentException | SecurityException ex) {
                // Sending will show the reason; typing alone should not.
            }
        }).throttle(2000);
        Div inputBar = new Div(createUpload(), input);
        inputBar.addClassName("st-input");

        conversation.removeAll();
        conversation.add(header, messageList, replyBar, inputBar);
        setReply(null);
    }

    private Upload createUpload() {
        MemoryBuffer buffer = new MemoryBuffer();
        Upload upload = new Upload(buffer);
        Button button = new Button(VaadinIcon.PAPERCLIP.create());
        button.setAriaLabel("Attach a file");
        button.setTooltipText("Attach a file (up to " + ChatService.MAX_FILE_BYTES / 1024 / 1024 + " MB)");
        button.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        upload.setUploadButton(button);
        upload.setDropAllowed(false);
        upload.setMaxFileSize(ChatService.MAX_FILE_BYTES);
        upload.addFileRejectedListener(e -> showError(e.getErrorMessage()));
        upload.addFailedListener(e -> showError("The upload failed"));
        // The chat may change while the file is on its way, so remember where it was sent from.
        String chatId = currentChat.getId();
        upload.addSucceededListener(e -> {
            attempt(() -> {
                try {
                    chatService.sendFile(chatId, currentUser.getEmail(), e.getFileName(), e.getMIMEType(),
                            buffer.getInputStream().readAllBytes());
                } catch (IOException ex) {
                    throw new IllegalArgumentException("The file could not be read");
                }
            });
            upload.clearFileList();
        });
        return upload;
    }

    private void setReply(ChatMessage message) {
        replyToId = message == null ? null : message.id();
        replyBar.removeAll();
        replyBar.setVisible(message != null);
        if (message != null) {
            Span text = new Span("Reply to " + nameOf(message.senderId()) + ": " + message.summary());
            text.getElement().setAttribute("dir", "auto");
            Button cancel = new Button(VaadinIcon.CLOSE_SMALL.create(), e -> setReply(null));
            cancel.setAriaLabel("Cancel reply");
            cancel.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            replyBar.add(text, cancel);
        }
    }

    // ---------------------------------------------------------------- chats

    private void refreshChats() {
        chats = groupService.getUserGroups(currentUser.getEmail());
        Set<String> memberIds = chats.stream().flatMap(chat -> chat.getUsers().stream()).collect(Collectors.toSet());
        userService.getUsers(memberIds).forEach(user -> userNames.put(user.getEmail(), user.getFullName()));
        pictureTypes.clear();
        pictureTypes.putAll(userService.getPictureTypes(memberIds));
        unread.clear();
        unread.putAll(chatService.getUnreadCounts(chats, currentUser.getEmail()));
        if (currentChat != null) {
            currentChat = chats.stream().filter(currentChat::equals).findFirst().orElse(null);
            if (currentChat == null) {
                closeChat();
                return;
            }
            updateHeader();
        }
        renderChatList();
    }

    private void renderChatList() {
        chatList.removeAll();
        if (chats.isEmpty()) {
            Div empty = new Div("You have no chats yet");
            empty.addClassName("st-empty");
            chatList.add(empty);
        }
        for (Group chat : chats) {
            NativeButton item = new NativeButton();
            item.addClassName("st-chat-item");
            item.addClickListener(e -> openChat(chat));
            if (chat.equals(currentChat)) {
                item.getElement().setAttribute("aria-current", "true");
            }
            Span name = new Span(titleOf(chat));
            name.addClassName("st-chat-name");
            name.getElement().setAttribute("dir", "auto");
            item.add(createAvatar(chat), name);
            if (chat.isDirect() && broadcaster.isOnline(otherUserOf(chat))) {
                Span online = new Span();
                online.addClassName("st-online");
                online.setTitle("Online");
                item.add(online);
            }
            int count = unread.getOrDefault(chat.getId(), 0);
            if (count > 0) {
                Span badge = new Span(String.valueOf(count));
                badge.addClassName("st-unread");
                item.add(badge);
            }
            chatList.add(item);
        }
        int total = unread.values().stream().mapToInt(Integer::intValue).sum();
        UI.getCurrent().getPage().setTitle(total > 0 ? "(" + total + ") SmallTalk" : "SmallTalk");
    }

    private Component createAvatar(Group chat) {
        Avatar avatar = new Avatar(titleOf(chat));
        avatar.getElement().setAttribute("aria-hidden", "true");   // the name is written next to it
        if (chat.isDirect() && pictureTypes.containsKey(otherUserOf(chat))) {
            avatar.setImageResource(pictureOf(userService, otherUserOf(chat), pictureTypes.get(otherUserOf(chat))));
        }
        return avatar;
    }

    static StreamResource pictureOf(UserService userService, String userId, String mimeType) {
        StreamResource resource = new StreamResource("picture", () -> new ByteArrayInputStream(
                userService.getPicture(userId).map(ProfilePicture::content).orElse(new byte[0])));
        resource.setContentType(mimeType);
        resource.setHeader("X-Content-Type-Options", "nosniff");
        return resource;
    }

    private void openChat(Group chat) {
        currentChat = chat;
        messageLimit = PAGE_SIZE;
        addClassName("st-chat-open");
        showConversation();
        updateHeader();
        loadMessages();
        markRead();
        renderChatList();
        scrollToBottom();
    }

    private void markRead() {
        if (pageVisible) {
            unread.remove(currentChat.getId());
            chatService.markRead(currentChat.getId(), currentUser.getEmail());
        }
    }

    private void closeChat() {
        currentChat = null;
        removeClassName("st-chat-open");
        showWelcome();
        renderChatList();
    }

    private void updateHeader() {
        chatTitle.setText(titleOf(currentChat));
        updateMenu();
        if (currentChat.isDirect()) {
            chatMembers.setText(broadcaster.isOnline(otherUserOf(currentChat)) ? "Online" : "Offline");
        } else {
            chatMembers.setText(currentChat.getUsers().size() + " members: "
                    + currentChat.getUsers().stream().map(this::nameOf).collect(Collectors.joining(", ")));
        }
    }

    private void updateMenu() {
        // Rebuilding closes an open menu, so do it only when the options really changed.
        boolean manage = groupService.canManage(currentChat, currentUser.getEmail());
        boolean blocked = currentChat.isDirect()
                && userService.hasBlocked(currentUser.getEmail(), otherUserOf(currentChat));
        List<Object> state = List.of(currentChat.getId(), manage, blocked, showEncryption);
        if (state.equals(menuState)) {
            return;
        }
        menuState = state;
        chatMenu.removeAll();
        MenuItem more = chatMenu.addItem(VaadinIcon.ELLIPSIS_DOTS_V.create());
        more.setAriaLabel("Chat options");
        SubMenu menu = more.getSubMenu();
        menu.addItem("Search", e -> openSearchDialog());
        menu.addItem(showEncryption ? "Hide encryption" : "Show encryption", e -> {
            showEncryption = !showEncryption;
            updateMenu();
            loadMessages();
        });
        String userId = currentUser.getEmail();
        if (currentChat.isDirect()) {
            String otherId = otherUserOf(currentChat);
            menu.addItem(blocked ? "Unblock user" : "Block user", e -> {
                userService.setBlocked(userId, otherId, !blocked);
                updateMenu();
            });
            return;
        }
        if (manage) {
            menu.addItem("Add members", e -> openAddMembersDialog());
            menu.addItem("Remove a member", e -> openRemoveMemberDialog());
        }
        menu.addItem("Leave group", e -> confirm("Leave group?", "You will no longer see this chat.", "Leave",
                () -> groupService.removeMember(currentChat.getId(), userId, userId)));
    }

    private String titleOf(Group chat) {
        return chat.isDirect() ? nameOf(otherUserOf(chat)) : chat.getName();
    }

    private String otherUserOf(Group chat) {
        return chat.getUsers().stream().filter(id -> !id.equals(currentUser.getEmail())).findFirst().orElse("");
    }

    private String nameOf(String userId) {
        return userNames.getOrDefault(userId, "Unknown user");
    }

    // ---------------------------------------------------------------- messages

    private void handleEvent(ChatEvent event) {
        try {
            applyEvent(event);
        } catch (SecurityException e) {
            refreshChats();     // removed from the chat a moment ago
        }
    }

    private void applyEvent(ChatEvent event) {
        boolean isOpen = currentChat != null && currentChat.getId().equals(event.chatId());
        boolean mine = currentUser.getEmail().equals(event.userId());
        switch (event.type()) {
            case NEW_MESSAGE -> {
                if (isOpen) {
                    chatService.getMessage(event.messageId(), currentUser.getEmail())
                            .filter(message -> !bubbles.containsKey(message.id()))
                            .ifPresent(message -> messageList.add(createBubble(message)));
                    typingHint.getElement().executeJs("this.textContent = ''");
                    scrollToBottom();
                    markRead();
                }
                refreshChats();
            }
            case MESSAGE_CHANGED -> {
                if (isOpen && bubbles.containsKey(event.messageId())) {
                    Component old = bubbles.get(event.messageId()).component();
                    chatService.getMessage(event.messageId(), currentUser.getEmail())
                            .ifPresent(message -> messageList.replace(old, createBubble(message)));
                }
            }
            case READ -> {
                if (isOpen) {
                    readTimes = chatService.getReadTimes(event.chatId(), currentUser.getEmail());
                    bubbles.values().forEach(this::updateTicks);
                } else if (mine) {
                    refreshChats();     // read in another tab or device
                }
            }
            case TYPING -> {
                if (isOpen && !mine) {
                    // The browser clears the hint by itself when no more typing events arrive.
                    typingHint.getElement().executeJs("""
                            this.textContent = $0; clearTimeout(this.stTimer);
                            this.stTimer = setTimeout(() => this.textContent = '', 4000);""",
                            nameOf(event.userId()) + " is typing…");
                }
            }
            case CHATS_CHANGED -> refreshChats();
            case PRESENCE -> {
                renderChatList();
                if (currentChat != null) {
                    updateHeader();
                }
            }
        }
    }

    private void loadMessages() {
        ChatService.MessagePage page = chatService.getMessages(currentChat.getId(), currentUser.getEmail(), messageLimit);
        readTimes = chatService.getReadTimes(currentChat.getId(), currentUser.getEmail());
        messageList.removeAll();
        bubbles.clear();
        if (page.hasOlder()) {
            Button older = new Button("Load older messages", e -> {
                messageLimit += PAGE_SIZE;
                loadMessages();
            });
            older.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            messageList.add(older);
        }
        page.messages().forEach(message -> messageList.add(createBubble(message)));
    }

    private Component createBubble(ChatMessage message) {
        boolean mine = currentUser.getEmail().equals(message.senderId());
        Div bubble = new Div();
        bubble.addClassNames("st-message", mine ? "st-mine" : "st-theirs");

        if (!mine && !currentChat.isDirect()) {
            Span sender = new Span(nameOf(message.senderId()));
            sender.addClassName("st-sender");
            bubble.add(sender);
        }
        if (message.quote() != null) {
            Div quote = new Div(new Span(nameOf(message.quote().senderId())), new Div(message.quote().text()));
            quote.addClassName("st-quote");
            quote.getElement().setAttribute("dir", "auto");
            bubble.add(quote);
        }
        bubble.add(createContent(message));

        if (showEncryption && !message.deleted()) {
            Div cipherText = new Div(message.cipherText() == null
                    ? "Not encrypted in the database (old message)"
                    : "Stored as: " + message.cipherText());
            cipherText.addClassName("st-cipher");
            bubble.add(cipherText);
        }
        if (!message.reactions().isEmpty()) {
            bubble.add(createReactions(message));
        }

        Span ticks = new Span();
        ticks.addClassName("st-ticks");
        Div footer = new Div(new Span((message.edited() ? "Edited · " : "")
                + (message.time() == null ? "" : message.time().format(TIME_FORMAT))), ticks);
        footer.addClassName("st-message-footer");
        bubble.add(footer);
        if (!message.deleted() && !message.unreadable()) {
            bubble.add(createActions(message, mine));
        }
        Bubble shown = new Bubble(bubble, message, ticks);
        bubbles.put(message.id(), shown);
        updateTicks(shown);
        return bubble;
    }

    private void updateTicks(Bubble bubble) {
        ChatMessage message = bubble.message();
        if (!currentUser.getEmail().equals(message.senderId()) || message.deleted() || message.time() == null) {
            return;
        }
        long others = currentChat.getUsers().stream().filter(id -> !id.equals(message.senderId())).count();
        long readers = currentChat.getUsers().stream().filter(id -> !id.equals(message.senderId()))
                .filter(id -> readTimes.containsKey(id) && !readTimes.get(id).isBefore(message.time())).count();
        boolean all = others > 0 && readers == others;
        bubble.ticks().setText(all ? "✓✓ Read" : readers > 0 ? "✓✓ Read by " + readers : "✓ Sent");
        bubble.ticks().getElement().getClassList().set("st-read", all);
    }

    private Component createReactions(ChatMessage message) {
        Div row = new Div();
        row.addClassName("st-reactions");
        Map<String, List<Reaction>> byEmoji = message.reactions().stream()
                .collect(Collectors.groupingBy(Reaction::emoji, LinkedHashMap::new, Collectors.toList()));
        byEmoji.forEach((emoji, reactions) -> {
            NativeButton chip = new NativeButton(emoji + " " + reactions.size(), e -> react(message, emoji));
            chip.setTitle(reactions.stream().map(reaction -> nameOf(reaction.userId())).collect(Collectors.joining(", ")));
            row.add(chip);
        });
        return row;
    }

    private Component createActions(ChatMessage message, boolean mine) {
        Div emojis = new Div();
        emojis.addClassName("st-reactions");
        emojis.setVisible(false);
        ChatService.REACTIONS.forEach(emoji -> {
            NativeButton button = new NativeButton(emoji, e -> react(message, emoji));
            button.getElement().setAttribute("aria-label", "React with " + emoji);
            emojis.add(button);
        });

        Div actions = new Div(new NativeButton("Reply", e -> setReply(message)),
                new NativeButton("React", e -> emojis.setVisible(!emojis.isVisible())));
        actions.addClassName("st-actions");
        if (mine && message.mediaType() == null && message.cipherText() != null) {
            actions.add(new NativeButton("Edit", e -> openEditDialog(message)));
        }
        if (mine) {
            NativeButton delete = new NativeButton("Delete", e -> confirm("Delete message?",
                    "It will be erased for everyone in this chat.", "Delete",
                    () -> chatService.deleteMessage(message.id(), currentUser.getEmail())));
            delete.addClassName("st-delete");
            actions.add(delete);
        }
        return new Div(actions, emojis);
    }

    private void react(ChatMessage message, String emoji) {
        attempt(() -> chatService.react(message.id(), currentUser.getEmail(), emoji));
    }

    private Component createContent(ChatMessage message) {
        if (message.deleted() || message.unreadable()) {
            Div note = new Div(message.deleted() ? "This message was deleted" : "This message could not be decrypted");
            note.addClassName("st-note");
            return note;
        }
        if (message.mediaType() == null) {
            Div text = new Div(message.text());
            text.addClassName("st-text");
            text.getElement().setAttribute("dir", "auto");
            return text;
        }
        String label = message.fileName() == null ? "file" : message.fileName();
        StreamResource resource = createResource(message);
        return switch (message.mediaType()) {
            case "IMAGE" -> new Image(resource, label);
            case "SOUND" -> {
                Element audio = new Element("audio");
                audio.setAttribute("controls", true);
                audio.setAttribute("src", resource);
                Div player = new Div();
                player.getElement().appendChild(audio);
                yield player;
            }
            default -> {
                Anchor link = new Anchor(resource, "");
                link.add(VaadinIcon.DOWNLOAD.create(), new Span(label));
                link.getElement().setAttribute("download", label);
                link.addClassName("st-file");
                yield link;
            }
        };
    }

    /** The file is read and decrypted only when the browser asks for it. */
    private StreamResource createResource(ChatMessage message) {
        String userId = currentUser.getEmail();
        StreamResource resource = new StreamResource("file", () -> new ByteArrayInputStream(
                chatService.getMedia(message.id(), userId).map(ChatService.MediaFile::content).orElse(new byte[0])));
        boolean inline = "IMAGE".equals(message.mediaType()) || "SOUND".equals(message.mediaType());
        resource.setContentType(inline ? message.mimeType() : "application/octet-stream");
        resource.setHeader("X-Content-Type-Options", "nosniff");
        return resource;
    }

    private void confirm(String title, String text, String confirmText, Runnable action) {
        ConfirmDialog dialog = new ConfirmDialog(title, text, confirmText, e -> attempt(action));
        dialog.setCancelable(true);
        dialog.setConfirmButtonTheme("error primary");
        dialog.open();
    }

    private void scrollToBottom() {
        messageList.getElement().executeJs("setTimeout(() => this.scrollTop = this.scrollHeight, 50)");
    }

    // ---------------------------------------------------------------- dialogs

    private void openPrivateChatDialog() {
        ComboBox<User> users = new ComboBox<>("User");
        users.setItems(userService.getOtherUsers(currentUser.getEmail()));
        users.setItemLabelGenerator(Chatpage::labelOf);
        users.setWidthFull();
        openDialog("New private chat", "Open", () -> {
            if (users.getValue() == null) {
                throw new IllegalArgumentException("Please choose a user");
            }
            showChat(groupService.openDirectChat(currentUser.getEmail(), users.getValue().getEmail()));
        }, users);
    }

    private void openGroupDialog() {
        TextField name = new TextField("Group name");
        name.setMaxLength(GroupService.MAX_NAME_LENGTH);
        name.setWidthFull();
        MultiSelectComboBox<User> members = memberSelector(userService.getOtherUsers(currentUser.getEmail()));
        openDialog("New group", "Create", () -> showChat(groupService.createGroup(
                name.getValue(), currentUser.getEmail(), idsOf(members.getValue()))), name, members);
    }

    private void openAddMembersDialog() {
        Group chat = currentChat;
        MultiSelectComboBox<User> members = memberSelector(userService.getOtherUsers(currentUser.getEmail()).stream()
                .filter(user -> !chat.getUsers().contains(user.getEmail())).toList());
        openDialog("Add members to " + chat.getName(), "Add", () -> {
            if (members.getValue().isEmpty()) {
                throw new IllegalArgumentException("Please choose at least one user");
            }
            groupService.addMembers(chat.getId(), currentUser.getEmail(), idsOf(members.getValue()));
        }, members);
    }

    private void openRemoveMemberDialog() {
        Group chat = currentChat;
        ComboBox<User> member = new ComboBox<>("Member");
        member.setItems(userService.getUsers(chat.getUsers()).stream()
                .filter(user -> !user.getEmail().equals(currentUser.getEmail())).toList());
        member.setItemLabelGenerator(Chatpage::labelOf);
        member.setWidthFull();
        openDialog("Remove a member", "Remove", () -> {
            if (member.getValue() == null) {
                throw new IllegalArgumentException("Please choose a member");
            }
            groupService.removeMember(chat.getId(), currentUser.getEmail(), member.getValue().getEmail());
        }, member);
    }

    private void openEditDialog(ChatMessage message) {
        TextArea text = new TextArea("Message");
        text.setValue(message.text());
        text.setMaxLength(ChatService.MAX_TEXT_LENGTH);
        text.setWidthFull();
        openDialog("Edit message", "Save",
                () -> chatService.editText(message.id(), currentUser.getEmail(), text.getValue()), text);
    }

    private void openSearchDialog() {
        Group chat = currentChat;
        TextField words = new TextField();
        words.setPlaceholder("Search in this chat");
        words.setAriaLabel("Search in this chat");
        words.setClearButtonVisible(true);
        words.setWidthFull();
        words.setValueChangeMode(ValueChangeMode.LAZY);
        Div results = new Div();
        results.addClassName("st-results");
        words.addValueChangeListener(e -> attempt(() -> {
            results.removeAll();
            List<ChatMessage> found = chatService.search(chat.getId(), currentUser.getEmail(), e.getValue());
            if (found.isEmpty() && !e.getValue().isBlank()) {
                results.add(new Div("No messages found"));
            }
            found.forEach(message -> {
                Div text = new Div(message.summary());
                text.getElement().setAttribute("dir", "auto");
                results.add(new Div(new Span(nameOf(message.senderId()) + " · "
                        + (message.time() == null ? "" : message.time().format(TIME_FORMAT))), text));
            });
        }));
        Dialog dialog = new Dialog(words, results);
        dialog.setHeaderTitle("Search");
        dialog.setWidth("440px");
        dialog.getFooter().add(new Button("Close", e -> dialog.close()));
        dialog.open();
        words.focus();
    }

    private static MultiSelectComboBox<User> memberSelector(List<User> users) {
        MultiSelectComboBox<User> selector = new MultiSelectComboBox<>("Members");
        selector.setItems(users);
        selector.setItemLabelGenerator(Chatpage::labelOf);
        selector.setWidthFull();
        return selector;
    }

    /** The name, with a hint of the email to tell apart users who have the same name. */
    private static String labelOf(User user) {
        String email = user.getEmail();
        int at = email.indexOf('@');
        return user.getFullName() + " (" + email.charAt(0) + "***" + (at > 0 ? email.substring(at) : "") + ")";
    }

    private static List<String> idsOf(Set<User> users) {
        return users.stream().map(User::getEmail).toList();
    }

    private void showChat(Group chat) {
        refreshChats();
        openChat(chat);
    }

    private void openDialog(String title, String confirmText, Runnable action, Component... fields) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle(title);
        dialog.setWidth("400px");
        VerticalLayout content = new VerticalLayout(fields);
        content.setPadding(false);
        dialog.add(content);
        Button confirm = new Button(confirmText, e -> {
            if (attempt(action)) {
                dialog.close();
            }
        });
        confirm.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(new HorizontalLayout(new Button("Cancel", e -> dialog.close()), confirm));
        dialog.open();
    }

    /** Runs a user action and shows its error, when the error is meant for the user. */
    private boolean attempt(Runnable action) {
        try {
            action.run();
            return true;
        } catch (IllegalArgumentException | SecurityException e) {
            showError(e.getMessage());
            return false;
        }
    }

    private static void showError(String text) {
        Notification.show(text, 4000, Notification.Position.TOP_CENTER)
                .addThemeVariants(NotificationVariant.LUMO_ERROR);
    }
}
