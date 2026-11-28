package edu.bu.met.wildmancs763.discussions.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class RateLimitingFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000;
    private static final int MAX_TRACKED_CLIENTS = 10000;
    private static final String OVERFLOW_CLIENT_KEY = "__overflow__";

    private final int requestLimit;
    private final long maxBodyBytes;
    private final ConcurrentHashMap<String, ClientWindow> windows = new ConcurrentHashMap<>();

    public RateLimitingFilter(
            @Value("${app.rate-limit.requests-per-minute}") int requestLimit,
            @Value("${app.request.max-body-bytes}") long maxBodyBytes) {
        if (requestLimit < 1 || maxBodyBytes < 1 || maxBodyBytes >= Integer.MAX_VALUE) {
            throw new IllegalStateException("Request limits must be positive.");
        }
        this.requestLimit = requestLimit;
        this.maxBodyBytes = maxBodyBytes;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        long now = Instant.now().toEpochMilli();
        String clientKey = request.getRemoteAddr();
        ClientWindow clientWindow = getClientWindow(clientKey, now);
        AtomicBoolean allowed = new AtomicBoolean();
        synchronized (clientWindow) {
            long cutoff = now - WINDOW_MILLIS;
            while (!clientWindow.requestTimes.isEmpty()
                    && clientWindow.requestTimes.peekFirst() <= cutoff) {
                clientWindow.requestTimes.removeFirst();
            }
            clientWindow.lastRequestAt = now;
            if (clientWindow.requestTimes.size() < requestLimit) {
                clientWindow.requestTimes.addLast(now);
                allowed.set(true);
            }
        }
        if (!allowed.get()) {
            writeError(response, 429, "Too many requests. Try again later.");
            return;
        }
        if (request.getContentLengthLong() > maxBodyBytes) {
            writeError(response, 413, "Request body is too large.");
            return;
        }
        byte[] body = request.getInputStream().readNBytes((int) maxBodyBytes + 1);
        if (body.length > maxBodyBytes) {
            writeError(response, 413, "Request body is too large.");
            return;
        }
        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private ClientWindow getClientWindow(String clientKey, long now) {
        synchronized (windows) {
            ClientWindow clientWindow = windows.get(clientKey);
            if (clientWindow != null) {
                return clientWindow;
            }
            long staleBefore = now - WINDOW_MILLIS;
            windows.entrySet().removeIf(entry ->
                    entry.getValue().lastRequestAt < staleBefore);
            if (windows.size() >= MAX_TRACKED_CLIENTS) {
                clientKey = OVERFLOW_CLIENT_KEY;
            }
            return windows.computeIfAbsent(clientKey, ignored -> new ClientWindow());
        }
    }

    private static void writeError(HttpServletResponse response, int status, String error) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"" + error + "\"}");
    }

    private static final class ClientWindow {
        private final ArrayDeque<Long> requestTimes = new ArrayDeque<>();
        private volatile long lastRequestAt;
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return input.read();
                }

                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    if (readListener == null) {
                        throw new IllegalArgumentException("ReadListener cannot be null.");
                    }
                    try {
                        if (isReady()) {
                            readListener.onDataAvailable();
                        }
                        if (isFinished()) {
                            readListener.onAllDataRead();
                        }
                    } catch (IOException exception) {
                        readListener.onError(exception);
                    }
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
