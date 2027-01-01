package mu.smalltalk.Services;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import mu.smalltalk.entitis.LoginToken;

/** Logged-in devices of the API: create, check, list and disconnect. */
@Service
public class TokenService {

    public static final Duration LIFETIME = Duration.ofDays(30);

    /** Published after a device was disconnected, to close its live connection. */
    public record TokenRevoked(String tokenId) { }

    private final MongoTemplate mongoTemplate;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public TokenService(MongoTemplate mongoTemplate, ApplicationEventPublisher events) {
        this.mongoTemplate = mongoTemplate;
        this.events = events;
    }

    /** Returns the secret for the cookie. It is not stored anywhere else. */
    public String create(String userId, String userAgent) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        mongoTemplate.insert(new LoginToken(hash(secret), userId, describe(userAgent), now, now, now.plus(LIFETIME)));
        return secret;
    }

    public Optional<LoginToken> check(String secret) {
        if (secret == null || secret.isEmpty()) {
            return Optional.empty();
        }
        LoginToken token = mongoTemplate.findById(hash(secret), LoginToken.class);
        Instant now = Instant.now();
        if (token == null || token.expiresAt().isBefore(now)) {
            return Optional.empty();
        }
        if (token.lastSeen().isBefore(now.minus(Duration.ofMinutes(5)))) {
            mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(token.id())),
                    new Update().set("lastSeen", now), LoginToken.class);
        }
        return Optional.of(token);
    }

    public List<LoginToken> list(String userId) {
        return mongoTemplate.find(Query.query(Criteria.where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "lastSeen")), LoginToken.class);
    }

    public void revoke(String userId, String tokenId) {
        mongoTemplate.remove(Query.query(Criteria.where("_id").is(tokenId).and("userId").is(userId)), LoginToken.class);
        events.publishEvent(new TokenRevoked(tokenId));
    }

    public void revokeOthers(String userId, String currentTokenId) {
        list(userId).stream().map(LoginToken::id).filter(id -> !id.equals(currentTokenId))
                .forEach(id -> revoke(userId, id));
    }

    private static String describe(String userAgent) {
        String agent = userAgent == null ? "" : userAgent;
        String browser = agent.contains("Edg/") ? "Edge" : agent.contains("Firefox/") ? "Firefox"
                : agent.contains("Chrome/") ? "Chrome" : agent.contains("Safari/") ? "Safari" : "Browser";
        String system = agent.contains("Android") ? "Android" : agent.contains("iPhone") || agent.contains("iPad") ? "iOS"
                : agent.contains("Windows") ? "Windows" : agent.contains("Mac OS") ? "macOS"
                : agent.contains("Linux") ? "Linux" : "";
        return system.isEmpty() ? browser : browser + " · " + system;
    }

    private static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
