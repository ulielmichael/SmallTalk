package mu.smalltalk.api;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaadin.flow.shared.Registration;

import mu.smalltalk.Services.ChatService;
import mu.smalltalk.Services.GlobalMessageBroadcaster;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.TokenService;
import mu.smalltalk.Services.TokenService.TokenRevoked;
import mu.smalltalk.Services.UserService;
import mu.smalltalk.entitis.LoginToken;

/**
 * The WebSocket of the web client. It tells the client that something changed, and the client
 * then reads it from the API. This way permissions are checked in one place only.
 */
@Component
class LiveConnections extends TextWebSocketHandler implements HandshakeInterceptor {

    private static final CloseStatus LOGGED_OUT = new CloseStatus(4401, "Logged out");

    private record Connection(String tokenId, WebSocketSession session, Registration registration) { }

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final TokenService tokenService;
    private final GlobalMessageBroadcaster broadcaster;
    private final ChatService chatService;
    private final UserService userService;
    private final ObjectMapper json;

    LiveConnections(TokenService tokenService, GlobalMessageBroadcaster broadcaster, ChatService chatService,
                    UserService userService, ObjectMapper json) {
        this.tokenService = tokenService;
        this.broadcaster = broadcaster;
        this.chatService = chatService;
        this.userService = userService;
        this.json = json;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        String secret = ApiAuthInterceptor.secretOf(((ServletServerHttpRequest) request).getServletRequest());
        LoginToken token = tokenService.check(secret).orElse(null);
        if (token == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put("token", token);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                               Exception exception) { }

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) {
        raw.setTextMessageSizeLimit(1024);
        LoginToken token = tokenOf(raw);
        // Events come from many threads, and a slow client must not hold them up.
        WebSocketSession session = new ConcurrentWebSocketSessionDecorator(raw, 5_000, 64 * 1024);
        Registration registration = broadcaster.register(token.userId(), event -> send(session, event));
        connections.put(raw.getId(), new Connection(token.id(), session, registration));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            JsonNode node = json.readTree(message.getPayload());
            if ("typing".equals(node.path("type").asText())) {
                chatService.typing(node.path("chatId").asText(), tokenOf(session).userId());
            }
            // Anything else, such as "ping", only keeps the connection open.
        } catch (JsonProcessingException | IllegalArgumentException | SecurityException e) {
            // A typing hint that is not allowed is simply not delivered.
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Connection connection = connections.remove(session.getId());
        if (connection != null) {
            connection.registration().remove();
        }
    }

    @EventListener
    void onRevoked(TokenRevoked event) {
        connections.values().stream().filter(connection -> connection.tokenId().equals(event.tokenId()))
                .forEach(connection -> {
                    try {
                        connection.session().close(LOGGED_OUT);
                    } catch (IOException e) {
                        // Already closed.
                    }
                });
    }

    private void send(WebSocketSession session, ChatEvent event) {
        try {
            Map<String, String> payload = new java.util.HashMap<>();
            payload.put("type", event.type().name());
            payload.put("chatId", event.chatId());
            payload.put("messageId", event.messageId());
            payload.put("userId", event.userId() == null ? null : userService.publicIdOf(event.userId()));
            session.sendMessage(new TextMessage(json.writeValueAsString(payload)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LoginToken tokenOf(WebSocketSession session) {
        return (LoginToken) session.getAttributes().get("token");
    }
}
