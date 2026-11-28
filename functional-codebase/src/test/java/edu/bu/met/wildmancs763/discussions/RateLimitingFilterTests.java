package edu.bu.met.wildmancs763.discussions;

import edu.bu.met.wildmancs763.discussions.security.RateLimitingFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitingFilterTests {

    @Test
    void enforcesPerClientRequestLimit() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(1, 128);
        AtomicInteger passedThrough = new AtomicInteger();

        filter.doFilter(request("192.0.2.1"), new MockHttpServletResponse(),
                (request, response) -> passedThrough.incrementAndGet());

        MockHttpServletResponse limitedResponse = new MockHttpServletResponse();
        filter.doFilter(request("192.0.2.1"), limitedResponse,
                (request, response) -> passedThrough.incrementAndGet());

        assertEquals(1, passedThrough.get());
        assertEquals(429, limitedResponse.getStatus());
    }

    @Test
    void rejectsBodiesOverTheConfiguredLimit() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(10, 4);
        MockHttpServletRequest request = request("192.0.2.2");
        request.setContent(new byte[5]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicInteger passedThrough = new AtomicInteger();

        filter.doFilter(request, response, (wrappedRequest, wrappedResponse) -> passedThrough.incrementAndGet());

        assertEquals(413, response.getStatus());
        assertEquals(0, passedThrough.get());
    }

    private MockHttpServletRequest request(String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddress);
        return request;
    }
}
