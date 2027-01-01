package mu.smalltalk.entitis;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** How far a user has read in a chat: everything up to readAt. */
@Document(collection = "chat_reads")
public class ReadState {

    @Id
    private String id;
    @Indexed
    private String chatId;
    private String userId;
    private LocalDateTime readAt;

    public static String idOf(String chatId, String userId) {
        return chatId + "\n" + userId;
    }

    public String getChatId() { return chatId; }
    public String getUserId() { return userId; }
    public LocalDateTime getReadAt() { return readAt; }
}
