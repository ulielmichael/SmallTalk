package mu.smalltalk.Services;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;

import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.entitis.ProfilePicture;
import mu.smalltalk.entitis.User;

/** Registration, login and the user of the current session. */
@Service
public class UserService {

    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_BIO_LENGTH = 200;
    public static final int MAX_PICTURE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PASSWORD_BYTES = 72;       // BCrypt ignores anything longer
    private static final int MAX_FAILED_LOGINS = 5;
    private static final Duration LOCK_TIME = Duration.ofMinutes(1);
    private static final String USER_KEY = "user";

    private record Failures(int count, Instant last) { }

    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final Map<String, String> publicIds = new ConcurrentHashMap<>();
    private final Map<String, Failures> failedLogins = new ConcurrentHashMap<>();

    public UserService(UserRepository userRepository, MongoTemplate mongoTemplate) {
        this.userRepository = userRepository;
        this.mongoTemplate = mongoTemplate;
    }

    public static User getAuthenticatedUser() {
        VaadinSession session = VaadinSession.getCurrent();
        return session == null ? null : (User) session.getAttribute(USER_KEY);
    }

    public static boolean isUserAuthenticated() {
        return getAuthenticatedUser() != null;
    }

    /** Remembers the user in the session, under a new session id to prevent session fixation. */
    public void login(User user) {
        VaadinService.reinitializeSession(VaadinRequest.getCurrent());
        VaadinSession.getCurrent().setAttribute(USER_KEY, user);
    }

    /** Updates the remembered user after a profile change. */
    public void refreshSession(User user) {
        VaadinSession.getCurrent().setAttribute(USER_KEY, user);
    }

    public User registerUser(String fullName, String email, String password) {
        String cleanName = fullName == null ? "" : fullName.trim();
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        checkName(cleanName);
        if (!cleanEmail.matches("[^\\s@|]+@[^\\s@|]+\\.[^\\s@|]+")) {
            throw new IllegalArgumentException("Please enter a valid email address");
        }
        checkNewPassword(password);
        try {
            return userRepository.insert(new User(cleanName, cleanEmail, passwordEncoder.encode(password)));
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("Email already registered");
        }
    }

    /** @throws IllegalArgumentException with a message that is safe to show to the user */
    public User authenticateUser(String email, String password) {
        String typedEmail = email == null ? "" : email.trim();
        String key = typedEmail.toLowerCase(Locale.ROOT);
        checkNotLocked(key);

        // Accounts of the first version may have been saved with capital letters.
        Optional<User> user = userRepository.findById(typedEmail).or(() -> userRepository.findById(key));
        if (user.isEmpty() || password == null || !passwordMatches(user.get(), password)) {
            failedLogins.merge(key, new Failures(1, Instant.now()),
                    (old, added) -> new Failures(old.count() + 1, added.last()));
            throw new IllegalArgumentException("Wrong email or password");
        }
        failedLogins.remove(key);
        return user.get();
    }

    /** Gives accounts of the first version a public id. */
    @EventListener(ApplicationReadyEvent.class)
    public void addMissingPublicIds() {
        Query missing = Query.query(Criteria.where("publicId").exists(false));
        missing.fields().include("_id");
        for (User user : mongoTemplate.find(missing, User.class)) {
            mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(user.getEmail()).and("publicId").exists(false)),
                    new Update().set("publicId", UUID.randomUUID().toString()), User.class);
        }
    }

    public String emailOf(String publicId) {
        return userRepository.findByPublicId(publicId).map(User::getEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
    }

    /** Public ids never change, so they are remembered after the first lookup. */
    public String publicIdOf(String userId) {
        return publicIds.computeIfAbsent(userId, id -> getUser(id).getPublicId());
    }

    /** Finds people by part of their name, or by their exact email. */
    public List<User> search(String userId, String words) {
        String clean = words == null ? "" : words.strip();
        Query query = Query.query(new Criteria().andOperator(Criteria.where("_id").ne(userId),
                new Criteria().orOperator(Criteria.where("fullName").regex(Pattern.quote(clean), "i"),
                        Criteria.where("_id").is(clean.toLowerCase(Locale.ROOT)))));
        query.with(Sort.by("fullName")).limit(30);
        return mongoTemplate.find(query, User.class);
    }

    public User getUser(String userId) {
        return userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("User not found"));
    }

    public User updateProfile(String userId, String fullName, String bio) {
        String cleanName = fullName == null ? "" : fullName.trim();
        String cleanBio = bio == null ? "" : bio.trim();
        checkName(cleanName);
        if (cleanBio.length() > MAX_BIO_LENGTH) {
            throw new IllegalArgumentException("Bio can have up to " + MAX_BIO_LENGTH + " characters");
        }
        update(userId, new Update().set("fullName", cleanName).set("bio", cleanBio));
        return getUser(userId);
    }

    public void changePassword(String userId, String currentPassword, String newPassword) {
        User user = getUser(userId);
        if (currentPassword == null || !passwordMatches(user, currentPassword)) {
            throw new IllegalArgumentException("The current password is wrong");
        }
        checkNewPassword(newPassword);
        update(userId, new Update().set("password", passwordEncoder.encode(newPassword)));
    }

    public void setBlocked(String userId, String otherUserId, boolean blocked) {
        update(userId, blocked ? new Update().addToSet("blockedUsers", otherUserId)
                : new Update().pull("blockedUsers", otherUserId));
    }

    public boolean hasBlocked(String userId, String otherUserId) {
        return userRepository.findById(userId).map(user -> user.getBlockedUsers().contains(otherUserId)).orElse(false);
    }

    public void savePicture(String userId, String mimeType, byte[] content) {
        if (!"IMAGE".equals(ChatService.mediaTypeOf(mimeType)) || content.length > MAX_PICTURE_BYTES) {
            throw new IllegalArgumentException("Please choose a PNG, JPEG, GIF or WebP picture of up to 2 MB");
        }
        mongoTemplate.save(new ProfilePicture(userId, content, mimeType));
    }

    public Optional<ProfilePicture> getPicture(String userId) {
        return Optional.ofNullable(mongoTemplate.findById(userId, ProfilePicture.class));
    }

    /** Which of these users have a picture, without loading the pictures. */
    public Map<String, String> getPictureTypes(Collection<String> userIds) {
        Query query = Query.query(Criteria.where("_id").in(userIds));
        query.fields().exclude("content");
        return mongoTemplate.find(query, ProfilePicture.class).stream()
                .collect(Collectors.toMap(ProfilePicture::userId, ProfilePicture::mimeType));
    }

    private void update(String userId, Update update) {
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(userId)), update, User.class);
    }

    private static void checkName(String name) {
        if (name.isEmpty() || name.length() > 60) {
            throw new IllegalArgumentException("Please enter your full name (up to 60 characters)");
        }
    }

    private static void checkNewPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must have at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new IllegalArgumentException("Password is too long");
        }
    }

    public List<User> getOtherUsers(String userId) {
        return userRepository.findAll().stream()
                .filter(user -> !user.getEmail().equals(userId))
                .sorted(Comparator.comparing(User::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<User> getUsers(Collection<String> userIds) {
        return userRepository.findAllById(userIds);
    }

    private void checkNotLocked(String key) {
        Instant cutoff = Instant.now().minus(LOCK_TIME);
        failedLogins.values().removeIf(failures -> failures.last().isBefore(cutoff));
        Failures failures = failedLogins.get(key);
        if (failures != null && failures.count() >= MAX_FAILED_LOGINS) {
            throw new IllegalArgumentException("Too many attempts. Please try again in a minute");
        }
    }

    private boolean passwordMatches(User user, String password) {
        String stored = user.getPassword();
        if (stored == null) {
            return false;
        }
        if (stored.matches("\\$2[aby]\\$.*")) {
            return passwordEncoder.matches(password, stored);
        }
        // Old account with a plain-text password: hash it on the first successful login.
        boolean matches = password.equals(stored);
        if (matches) {
            user.setPassword(passwordEncoder.encode(password));
            userRepository.save(user);
        }
        return matches;
    }
}
