package mu.smalltalk.Services;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;

import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.entitis.User;

/** Registration, login and the user of the current session. */
@Service
public class UserService {

    public static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72;       // BCrypt ignores anything longer
    private static final int MAX_FAILED_LOGINS = 5;
    private static final Duration LOCK_TIME = Duration.ofMinutes(1);
    private static final String USER_KEY = "user";

    private record Failures(int count, Instant last) { }

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final Map<String, Failures> failedLogins = new ConcurrentHashMap<>();

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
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

    public User registerUser(String fullName, String email, String password) {
        String cleanName = fullName == null ? "" : fullName.trim();
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (cleanName.isEmpty() || cleanName.length() > 60) {
            throw new IllegalArgumentException("Please enter your full name");
        }
        if (!cleanEmail.matches("[^\\s@|]+@[^\\s@|]+\\.[^\\s@|]+")) {
            throw new IllegalArgumentException("Please enter a valid email address");
        }
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must have at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new IllegalArgumentException("Password is too long");
        }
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
