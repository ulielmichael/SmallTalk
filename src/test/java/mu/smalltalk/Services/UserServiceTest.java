package mu.smalltalk.Services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.entitis.User;

class UserServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final UserService service = new UserService(users, null);

    @Test
    void registersWithNormalizedEmailAndHashedPassword() {
        when(users.insert(any(User.class))).thenAnswer(call -> call.getArgument(0));
        User user = service.registerUser(" Dana ", "Dana@X.com ", "long-password");
        assertEquals("dana@x.com", user.getEmail());
        assertEquals("Dana", user.getFullName());
        assertTrue(user.getPassword().startsWith("$2a$"));
        assertThrows(IllegalArgumentException.class, () -> service.registerUser("Dana", "d@x.com", "short"));
    }

    @Test
    void oldPlainTextPasswordIsHashedAtLogin() {
        User old = new User("Old", "old@x.com", "1111");
        when(users.findById("old@x.com")).thenReturn(Optional.of(old));
        service.authenticateUser("old@x.com", "1111");
        assertTrue(old.getPassword().startsWith("$2a$"));
        verify(users).save(old);
    }

    @Test
    void locksAfterFiveWrongPasswords() {
        User user = new User("U", "u@x.com", "correct");
        when(users.findById("u@x.com")).thenReturn(Optional.of(user));
        for (int i = 0; i < 5; i++) {
            assertThrows(IllegalArgumentException.class, () -> service.authenticateUser("u@x.com", "wrong"));
        }
        Exception e = assertThrows(IllegalArgumentException.class, () -> service.authenticateUser("u@x.com", "correct"));
        assertTrue(e.getMessage().startsWith("Too many attempts"));
    }
}
