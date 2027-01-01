package mu.smalltalk.entitis;

import java.time.LocalDateTime;
import java.util.ArrayList;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** A conversation: either a named group or a private chat between two users. */
@Document(collection = "groups")
public class Group {

    @Id
    private String id;
    private String name;                // null in old documents, where the id was the name
    private String ownerId;             // null in old documents
    private boolean direct;             // true for a private chat
    private LocalDateTime lastMessageAt;
    @Indexed
    private ArrayList<String> users = new ArrayList<>();   // emails (user ids)

    public Group() { }

    public Group(String id, String name, String ownerId, boolean direct) {
        this.id = id;
        this.name = name;
        this.ownerId = ownerId;
        this.direct = direct;
    }

    public void addUserId(String userId) {
        if (!users.contains(userId)) {
            users.add(userId);
        }
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name != null ? name : id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public LocalDateTime getLastMessageAt() {
        return lastMessageAt;
    }

    public boolean isDirect() {
        return direct;
    }

    public ArrayList<String> getUsers() {
        return users;
    }

    public void setUsers(ArrayList<String> users) {
        this.users = users != null ? users : new ArrayList<>();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Group group && id != null && id.equals(group.id);
    }

    @Override
    public int hashCode() {
        return id == null ? 0 : id.hashCode();
    }

    @Override
    public String toString() {
        return "Group [id=" + id + ", name=" + getName() + ", users=" + users.size() + "]";
    }
}
