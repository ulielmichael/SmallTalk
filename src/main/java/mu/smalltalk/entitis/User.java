package mu.smalltalk.entitis;

import java.util.ArrayList;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.index.Indexed;

@Document(collection = "users")
public class User {
    
    @Id  
    private String email;  // Email משמש כ-ID ראשי
    
    private String fullName;
    
    private String password;

    /** Identifies the user to other users, who must not see the email. */
    @Indexed(unique = true, sparse = true)
    private String publicId;

    private String bio;

    private ArrayList<String> blockedUsers = new ArrayList<>();   // emails

    // קונסטרקטור ריק
    public User() {  }

    // קונסטרקטור עם פרמטרים - שימו לב לסדר!
    // הסדר צריך להיות: fullName, email, password (כמו שאתה קורא ב-UserService)
    public User(String fullName, String email, String password) {
        this.fullName = fullName;  // ראשון
        this.email = email;        // שני
        this.password = password;  // שלישי
        this.publicId = UUID.randomUUID().toString();
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getFullName() {
        return fullName != null ? fullName : email;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
    
    public String getPublicId() {
        return publicId;
    }

    public String getBio() {
        return bio == null ? "" : bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }

    public ArrayList<String> getBlockedUsers() {
        return blockedUsers == null ? new ArrayList<>() : blockedUsers;
    }

    // הוספת getId() שמחזיר את ה-email (כי זה ה-ID)
    public String getId() {
        return email;
    }
    
    public void setId(String id) {
        this.email = id;
    }

    @Override
    public String toString() {
        return "User [email=" + email + ", fullName=" + fullName + "]";
    }
}