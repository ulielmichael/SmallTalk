package mu.smalltalk.Pages;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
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
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.messages.MessageInput;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.component.upload.receivers.MemoryBuffer;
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
    private final Button addMembersButton = new Button(VaadinIcon.PLUS.create());
    private final Button encryptionButton = new Button("Show encryption", VaadinIcon.LOCK.create());

    private final Map<String, String> userNames = new HashMap<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private List<Group> chats = List.of();
    private Group currentChat;
    private User currentUser;
    private int messageLimit = PAGE_SIZE;
    private boolean showEncryption;
    private Registration broadcasterRegistration;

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
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        super.onDetach(detachEvent);
        if (broadcasterRegistration != null) {
            broadcasterRegistration.remove();
            broadcasterRegistration = null;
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
        addMembersButton.setTooltipText("Add members");
        addMembersButton.setAriaLabel("Add members");
        addMembersButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        addMembersButton.addClickListener(e -> openAddMembersDialog());
        encryptionButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        encryptionButton.addClickListener(e -> {
            showEncryption = !showEncryption;
            encryptionButton.setText(showEncryption ? "Hide encryption" : "Show encryption");
            loadMessages();
        });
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

        Div titles = new Div(chatTitle, chatMembers);
        titles.addClassName("st-chat-titles");
        Div header = new Div(back, titles, encryptionButton, addMembersButton);
        header.addClassName("st-chat-header");

        MessageInput input = new MessageInput();
        input.addSubmitListener(e -> attempt(
                () -> chatService.sendText(currentChat.getId(), currentUser.getEmail(), e.getValue())));
        Div inputBar = new Div(createUpload(), input);
        inputBar.addClassName("st-input");

        conversation.removeAll();
        conversation.add(header, messageList, inputBar);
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

    // ---------------------------------------------------------------- chats

    private void refreshChats() {
        chats = groupService.getUserGroups(currentUser.getEmail());
        Set<String> memberIds = chats.stream().flatMap(chat -> chat.getUsers().stream()).collect(Collectors.toSet());
        userService.getUsers(memberIds).forEach(user -> userNames.put(user.getEmail(), user.getFullName()));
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
            Icon icon = (chat.isDirect() ? VaadinIcon.USER : VaadinIcon.GROUP).create();
            Span name = new Span(titleOf(chat));
            name.addClassName("st-chat-name");
            name.getElement().setAttribute("dir", "auto");
            item.add(icon, name);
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
    }

    private void openChat(Group chat) {
        currentChat = chat;
        messageLimit = PAGE_SIZE;
        unread.remove(chat.getId());
        addClassName("st-chat-open");
        showConversation();
        updateHeader();
        renderChatList();
        loadMessages();
        scrollToBottom();
    }

    private void closeChat() {
        currentChat = null;
        removeClassName("st-chat-open");
        showWelcome();
        renderChatList();
    }

    private void updateHeader() {
        chatTitle.setText(titleOf(currentChat));
        addMembersButton.setVisible(groupService.canManage(currentChat, currentUser.getEmail()));
        if (currentChat.isDirect()) {
            chatMembers.setText(broadcaster.isOnline(otherUserOf(currentChat)) ? "Online" : "Offline");
        } else {
            chatMembers.setText(currentChat.getUsers().size() + " members: "
                    + currentChat.getUsers().stream().map(this::nameOf).collect(Collectors.joining(", ")));
        }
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
        boolean isOpen = currentChat != null && currentChat.getId().equals(event.chatId());
        switch (event.type()) {
            case NEW_MESSAGE -> {
                if (isOpen) {
                    chatService.getMessage(event.messageId(), currentUser.getEmail())
                            .ifPresent(message -> messageList.add(createBubble(message)));
                    scrollToBottom();
                } else {
                    unread.merge(event.chatId(), 1, Integer::sum);
                    renderChatList();
                }
            }
            case MESSAGE_DELETED -> {
                if (isOpen) {
                    loadMessages();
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
        messageList.removeAll();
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
        bubble.add(createContent(message));

        if (showEncryption && !message.deleted()) {
            Div cipherText = new Div(message.cipherText() == null
                    ? "Not encrypted in the database (old message)"
                    : "Stored as: " + message.cipherText());
            cipherText.addClassName("st-cipher");
            bubble.add(cipherText);
        }

        Div footer = new Div(new Span(message.time() == null ? "" : message.time().format(TIME_FORMAT)));
        footer.addClassName("st-message-footer");
        if (mine && !message.deleted()) {
            NativeButton delete = new NativeButton("Delete", e -> confirmDelete(message));
            delete.addClassName("st-delete");
            footer.add(delete);
        }
        bubble.add(footer);
        return bubble;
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

    private void confirmDelete(ChatMessage message) {
        ConfirmDialog dialog = new ConfirmDialog("Delete message?", "It will be erased for everyone in this chat.",
                "Delete", e -> attempt(() -> chatService.deleteMessage(message.id(), currentUser.getEmail())));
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
