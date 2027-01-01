package mu.smalltalk.api;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
class ApiConfig implements WebMvcConfigurer, WebSocketConfigurer {

    private final ApiAuthInterceptor auth;
    private final LiveConnections liveConnections;

    ApiConfig(ApiAuthInterceptor auth, LiveConnections liveConnections) {
        this.auth = auth;
        this.liveConnections = liveConnections;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auth).addPathPatterns("/api/**").excludePathPatterns("/api/live");
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/app", "/app/");
        registry.addViewController("/app/").setViewName("forward:/app/index.html");
    }

    /** Only pages of this site may connect: without allowed origins, Spring accepts the same origin only. */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(liveConnections, "/api/live").addInterceptors(liveConnections);
    }
}
