package mu.smalltalk.Services;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.vaadin.flow.shared.Registration;

/** Delivers chat events to the open chat pages of the members of a chat, and only to them. */
@Component
public class GlobalMessageBroadcaster {

    public enum EventType { NEW_MESSAGE, MESSAGE_CHANGED, READ, TYPING, CHATS_CHANGED, PRESENCE }

    /** @param userId who caused the event, or null when it does not matter */
    public record ChatEvent(EventType type, String chatId, String messageId, String userId) { }

    private record Listener(String userId, Consumer<ChatEvent> consumer) { }

    private static final Logger log = LoggerFactory.getLogger(GlobalMessageBroadcaster.class);

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    public Registration register(String userId, Consumer<ChatEvent> consumer) {
        Listener listener = new Listener(userId, consumer);
        boolean cameOnline = !isOnline(userId);
        listeners.add(listener);
        if (cameOnline) {
            presenceChanged();
        }
        return () -> {
            if (listeners.remove(listener) && !isOnline(userId)) {
                presenceChanged();
            }
        };
    }

    public void broadcast(ChatEvent event, Collection<String> userIds) {
        for (Listener listener : listeners) {
            if (userIds.contains(listener.userId())) {
                deliver(listener, event);
            }
        }
    }

    public boolean isOnline(String userId) {
        return listeners.stream().anyMatch(listener -> listener.userId().equals(userId));
    }

    private void presenceChanged() {
        ChatEvent event = new ChatEvent(EventType.PRESENCE, null, null, null);
        listeners.forEach(listener -> deliver(listener, event));
    }

    private void deliver(Listener listener, ChatEvent event) {
        try {
            listener.consumer().accept(event);
        } catch (RuntimeException e) {
            // One closed page must not stop delivery to the others.
            log.debug("Could not deliver {} to a page", event.type(), e);
        }
    }
}
