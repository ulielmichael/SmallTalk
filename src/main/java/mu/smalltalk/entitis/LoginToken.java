package mu.smalltalk.entitis;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * A device that is logged in through the API. The id is a SHA-256 hash of the secret in the cookie,
 * so the database alone is not enough to log in. MongoDB removes the document after expiresAt.
 */
@Document(collection = "login_tokens")
public record LoginToken(@Id String id, @Indexed String userId, String device, Instant createdAt, Instant lastSeen,
                         @Indexed(expireAfter = "0s") Instant expiresAt) {
}
