package mu.smalltalk.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The API over real HTTP, with the whole application running. */
@EnabledIfEnvironmentVariable(named = "TEST_MONGODB_URI", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "vaadin.launch-browser=false", "smalltalk.encryption.key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=" })
class ApiIT {

    private static final String DATABASE = "smalltalk_test_" + UUID.randomUUID().toString().replace("-", "");
    private static MongoTemplate mongo;

    @Autowired
    private TestRestTemplate http;

    private String dana;
    private String noam;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> System.getenv("TEST_MONGODB_URI"));
        registry.add("spring.data.mongodb.database", () -> DATABASE);
    }

    @Autowired
    void setMongo(MongoTemplate template) {
        mongo = template;
    }

    @BeforeEach
    void setUp() {
        mongo.getCollectionNames().stream().filter(name -> !name.startsWith("system."))
                .forEach(name -> mongo.getCollection(name).deleteMany(new org.bson.Document()));
        dana = register("Dana", "dana@x.com");
        noam = register("Noam", "noam@x.com");
    }

    @AfterAll
    static void tearDown() {
        mongo.getDb().drop();
    }

    private String register(String name, String email) {
        return cookieOf(call(null, HttpMethod.POST, "/auth/register",
                Map.of("fullName", name, "email", email, "password", "long-password")));
    }

    private static String cookieOf(ResponseEntity<String> response) {
        assertEquals(200, response.getStatusCode().value(), response.getBody());
        String header = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertTrue(header.contains("HttpOnly") && header.contains("SameSite=Strict"));
        return header.split(";")[0];
    }

    private ResponseEntity<String> call(String cookie, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-SmallTalk-Client", "web");
        if (cookie != null) {
            headers.set(HttpHeaders.COOKIE, cookie);
        }
        return http.exchange("/api" + path, method, new HttpEntity<>(body, headers), String.class);
    }

    private int status(String cookie, HttpMethod method, String path, Object body) {
        return call(cookie, method, path, body).getStatusCode().value();
    }

    private String idIn(ResponseEntity<String> response) {
        return response.getBody().replaceAll("(?s).*?\"id\":\"([^\"]+)\".*", "$1");
    }

    private String openDirect() {
        String user = idIn(call(dana, HttpMethod.GET, "/users?query=noam", null));
        return idIn(call(dana, HttpMethod.POST, "/chats/direct", Map.of("userId", user)));
    }

    @Test
    void everythingNeedsALogin() {
        for (String path : List.of("/me", "/chats", "/users", "/me/devices", "/chats/x/messages", "/messages/x/file")) {
            assertEquals(401, status(null, HttpMethod.GET, path, null), path);
            assertEquals(401, status("smalltalk_token=guess", HttpMethod.GET, path, null), path);
        }
        assertEquals(401, http.getForEntity("/api/live", String.class).getStatusCode().value());
    }

    @Test
    void changesFromOtherSitesAreRefused() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.COOKIE, dana);
        assertEquals(403, http.exchange("/api/me", HttpMethod.PUT,
                new HttpEntity<>(Map.of("name", "x", "bio", ""), headers), String.class).getStatusCode().value());
    }

    @Test
    void sendsAndReadsWithoutRevealingEmails() {
        String chat = openDirect();
        assertEquals(204, status(dana, HttpMethod.POST, "/chats/" + chat + "/messages", Map.of("text", "שלום")));
        for (String path : List.of("/chats", "/chats/" + chat + "/messages", "/users")) {
            String body = call(noam, HttpMethod.GET, path, null).getBody();
            assertFalse(body.contains("@x.com"), body);
        }
        assertTrue(call(noam, HttpMethod.GET, "/chats/" + chat + "/messages", null).getBody().contains("שלום"));
        assertTrue(call(noam, HttpMethod.GET, "/chats", null).getBody().contains("\"unread\":1"));
        String stranger = register("Eve", "eve@x.com");
        assertEquals(403, status(stranger, HttpMethod.GET, "/chats/" + chat + "/messages", null));
        assertEquals(403, status(stranger, HttpMethod.POST, "/chats/" + chat + "/messages", Map.of("text", "x")));
    }

    @Test
    void searchTreatsSpecialCharactersAsText() {
        assertEquals("[]", call(dana, HttpMethod.GET, "/users?query=.*", null).getBody());
    }

    @Test
    void passwordChangeDisconnectsOtherDevices() {
        String phone = cookieOf(call(null, HttpMethod.POST, "/auth/login",
                Map.of("email", "dana@x.com", "password", "long-password")));
        String phoneId = idIn(call(phone, HttpMethod.GET, "/me/devices", null));
        call(noam, HttpMethod.DELETE, "/me/devices/" + phoneId, null);
        assertEquals(200, status(phone, HttpMethod.GET, "/me", null), "others cannot disconnect my devices");
        assertEquals(204, status(dana, HttpMethod.PUT, "/me/password",
                Map.of("current", "long-password", "replacement", "another-password")));
        assertEquals(401, status(phone, HttpMethod.GET, "/me", null));
        assertEquals(200, status(dana, HttpMethod.GET, "/me", null));
        assertEquals(204, status(dana, HttpMethod.POST, "/auth/logout", null));
        assertEquals(401, status(dana, HttpMethod.GET, "/me", null));
    }
}
