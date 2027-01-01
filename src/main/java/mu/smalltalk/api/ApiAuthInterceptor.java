package mu.smalltalk.api;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.WebUtils;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import mu.smalltalk.Services.TokenService;
import mu.smalltalk.entitis.LoginToken;

/** Lets only logged-in devices use the API, and refuses changes that come from other sites. */
@Component
public class ApiAuthInterceptor implements HandlerInterceptor {

    static final String COOKIE = "smalltalk_token";
    static final String TOKEN = "smalltalk.token";

    private final TokenService tokenService;

    public ApiAuthInterceptor(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader("Cache-Control", "no-store");
        // A page of another site cannot add this header without permission, which the server never gives.
        boolean reading = HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod());
        if (!reading && !"web".equals(request.getHeader("X-SmallTalk-Client"))) {
            throw new SecurityException("Missing client header");
        }
        if (request.getRequestURI().startsWith("/api/auth/")) {
            return true;
        }
        request.setAttribute(TOKEN, find(request));
        return true;
    }

    private LoginToken find(HttpServletRequest request) {
        return tokenService.check(secretOf(request)).orElseThrow(NotLoggedIn::new);
    }

    static String secretOf(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE);
        return cookie == null ? null : cookie.getValue();
    }

    static class NotLoggedIn extends RuntimeException { }
}
