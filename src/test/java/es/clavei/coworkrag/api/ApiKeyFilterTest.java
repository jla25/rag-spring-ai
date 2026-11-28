package es.clavei.coworkrag.api;

import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyFilterTest {

    @Test
    void blankKeyDoesNotFilter() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        assertThat(new ApiKeyFilter("").shouldNotFilter(request)).isTrue();
        assertThat(new ApiKeyFilter("   ").shouldNotFilter(request)).isTrue();
        assertThat(new ApiKeyFilter(null).shouldNotFilter(request)).isTrue();
        assertThat(new ApiKeyFilter("secret").shouldNotFilter(request)).isFalse();
    }

    @Test
    void matchingKeyPasses() throws Exception {
        AtomicBoolean called = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> called.set(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(ApiKeyFilter.HEADER, "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new ApiKeyFilter("secret").doFilter(request, response, chain);

        assertThat(called).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void missingHeaderIs401() throws Exception {
        assertUnauthorized(new MockHttpServletRequest(), "secret");
    }

    @Test
    void wrongKeyIs401AndDoesNotLeakTheSecret() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(ApiKeyFilter.HEADER, "other");
        MockHttpServletResponse response = assertUnauthorized(request, "secret");
        assertThat(response.getContentAsString()).doesNotContain("secret");
        assertThat(response.getContentAsString()).doesNotContain("other");
    }

    private static MockHttpServletResponse assertUnauthorized(MockHttpServletRequest request, String key)
            throws Exception {
        AtomicBoolean called = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> called.set(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        new ApiKeyFilter(key).doFilter(request, response, chain);
        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).contains("application/problem+json");
        assertThat(response.getContentAsString()).contains(ApiKeyFilter.UNAUTHORIZED_DETAIL);
        return response;
    }
}
