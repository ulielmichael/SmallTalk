package mu.smalltalk.entitis;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * A stored message. When {@code encryptionVersion} is 1, textContent, mediaContent and
 * fileName hold AES-256-GCM ciphertext. Version 0 marks messages written by the first
 * version of the application, which were stored as plain HTML.
 */
@Document(collection = "Messages")
@CompoundIndex(name = "chat_time", def = "{'chatId': 1, 'time': -1}")
public class Message {

    @Id
    private String id;
    private String senderID;
    private String receiverID;
    private byte[] textContent;
    private byte[] mediaContent;
    private byte[] fileName;
    private String mediaContentType;        // IMAGE/SOUND/FILE
    private String mimeType;
    private String chatId;
    private LocalDateTime time;
    private int encryptionVersion;
    private boolean deleted;
    private LocalDateTime editedAt;
    private String replyToId;
    private List<Reaction> reactions = new ArrayList<>();

    public Message() { }

    public Message(String senderID, String chatId) {
        this.senderID = senderID;
        this.receiverID = chatId;
        this.chatId = chatId;
        this.time = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getSenderID() { return senderID; }
    public void setSenderID(String senderID) { this.senderID = senderID; }

    public String getReceiverID() { return receiverID; }
    public void setReceiverID(String receiverID) { this.receiverID = receiverID; }

    public byte[] getTextContent() { return textContent; }
    public void setTextContent(byte[] textContent) { this.textContent = textContent; }

    public byte[] getMediaContent() { return mediaContent; }
    public void setMediaContent(byte[] mediaContent) { this.mediaContent = mediaContent; }

    public byte[] getFileName() { return fileName; }
    public void setFileName(byte[] fileName) { this.fileName = fileName; }

    public String getMediaContentType() { return mediaContentType; }
    public void setMediaContentType(String mediaContentType) { this.mediaContentType = mediaContentType; }

    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }

    public String getChatId() { return chatId; }
    public void setChatId(String chatId) { this.chatId = chatId; }

    public LocalDateTime getTime() { return time; }
    public void setTime(LocalDateTime time) { this.time = time; }

    public int getEncryptionVersion() { return encryptionVersion; }
    public void setEncryptionVersion(int encryptionVersion) { this.encryptionVersion = encryptionVersion; }

    public LocalDateTime getEditedAt() { return editedAt; }

    public String getReplyToId() { return replyToId; }
    public void setReplyToId(String replyToId) { this.replyToId = replyToId; }

    public List<Reaction> getReactions() { return reactions == null ? List.of() : reactions; }

    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
