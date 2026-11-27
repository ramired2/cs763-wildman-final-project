package edu.bu.met.wildmancs763.discussions.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiActivityFilterTests {

    @Test
    void rejectsTheFiftyFirstRequestWithinAMinute() throws Exception {
        ApiActivityFilter filter = new ApiActivityFilter(50);
        MockHttpServletResponse finalResponse = new MockHttpServletResponse();
        for (int requestNumber = 1; requestNumber <= 51; requestNumber++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/discussions/posts");
            MockHttpServletResponse response = requestNumber == 51
                    ? finalResponse
                    : new MockHttpServletResponse();
            FilterChain chain = (servletRequest, servletResponse) -> {
            };
            filter.doFilter(request, response, chain);
        }
        assertEquals(429, finalResponse.getStatus());
    }
}
