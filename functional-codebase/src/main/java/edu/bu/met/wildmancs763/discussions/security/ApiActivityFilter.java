package edu.bu.met.wildmancs763.discussions.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class ApiActivityFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiActivityFilter.class);
    private static final long WINDOW_MILLIS = 60_000;

    private final int requestLimit;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong requestCount = new AtomicLong();

    public ApiActivityFilter(@Value("${app.security.rate-limit:50}") int requestLimit) {
        if (requestLimit < 1) {
            throw new IllegalStateException("API rate limit must be positive.");
        }
        this.requestLimit = requestLimit;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !(request.getRequestURI().startsWith("/api/")
                || request.getRequestURI().startsWith("/actuator/"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean authenticated = authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
        String identity = authenticated
                ? "user:" + authentication.getName()
                : "ip:" + request.getRemoteAddr();

        if (!consume(identity, System.currentTimeMillis())) {
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Request rate limit exceeded.\"}");
            return;
        }

        if (authenticated) {
            LOGGER.info("API activity at {} user={} method={} path={}",
                    Instant.now(), authentication.getName(), request.getMethod(), request.getRequestURI());
        }
        filterChain.doFilter(request, response);
    }

    private boolean consume(String identity, long nowMillis) {
        AtomicBoolean accepted = new AtomicBoolean();
        windows.compute(identity, (key, existing) -> {
            Window window = existing == null ? new Window() : existing;
            synchronized (window) {
                while (!window.requestTimes().isEmpty()
                        && window.requestTimes().peekFirst() <= nowMillis - WINDOW_MILLIS) {
                    window.requestTimes().removeFirst();
                }
                if (window.requestTimes().size() < requestLimit) {
                    window.requestTimes().addLast(nowMillis);
                    accepted.set(true);
                }
            }
            return window;
        });
        if (requestCount.incrementAndGet() % 10_000 == 0) {
            windows.forEach((key, window) -> windows.computeIfPresent(key, (existingKey, current) -> {
                synchronized (current) {
                    return current.requestTimes().isEmpty()
                            || current.requestTimes().peekLast() < nowMillis - WINDOW_MILLIS
                            ? null : current;
                }
            }));
        }
        return accepted.get();
    }

    private static final class Window {
        private final ArrayDeque<Long> requestTimes = new ArrayDeque<>();

        private ArrayDeque<Long> requestTimes() {
            return requestTimes;
        }
    }
}
