package mu.smalltalk.entitis;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Kept apart from User, so that listing users does not load every picture. */
@Document(collection = "profile_pictures")
public record ProfilePicture(@Id String userId, byte[] content, String mimeType) {
}
