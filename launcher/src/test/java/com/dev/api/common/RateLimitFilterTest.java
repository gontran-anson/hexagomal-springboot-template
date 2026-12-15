package com.dev.api.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter(2, Clock.fixed(Instant.parse("2026-01-31T10:00:30Z"), ZoneOffset.UTC));

    private MockHttpServletResponse call(String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void beyond_the_limit_a_caller_waits_for_the_next_minute() throws Exception {
        assertThat(call("10.0.0.1").getStatus()).isEqualTo(200);
        assertThat(call("10.0.0.1").getHeader("RateLimit-Remaining")).isEqualTo("0");

        MockHttpServletResponse refused = call("10.0.0.1");
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("30");
        assertThat(refused.getContentAsString()).contains("\"status\":429");

        assertThat(call("10.0.0.2").getStatus()).isEqualTo(200);   // un autre appelant a son propre compte
    }

    @Test
    void zero_means_no_limit() throws Exception {
        RateLimitFilter off = new RateLimitFilter(0, Clock.systemUTC());
        MockHttpServletResponse response = new MockHttpServletResponse();
        off.doFilter(new MockHttpServletRequest("GET", "/books"), response, new MockFilterChain());
        assertThat(response.getHeader("RateLimit-Limit")).isNull();
    }
}
