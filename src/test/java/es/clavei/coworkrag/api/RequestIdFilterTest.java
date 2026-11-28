package es.clavei.coworkrag.api;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void reusesValidHeaderInLowercaseAndClearsMdc() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestIdFilter.HEADER, "A".repeat(32));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> during = new AtomicReference<>();
        FilterChain chain = (req, res) -> during.set(MDC.get(RequestIdFilter.MDC_KEY));

        this.filter.doFilter(request, response, chain);

        assertThat(during.get()).isEqualTo("a".repeat(32));
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("a".repeat(32));
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void generatesThirtyTwoHexWhenHeaderIsMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> during = new AtomicReference<>();
        FilterChain chain = (req, res) -> during.set(MDC.get(RequestIdFilter.MDC_KEY));

        this.filter.doFilter(request, response, chain);

        String generated = response.getHeader(RequestIdFilter.HEADER);
        assertThat(generated).matches("[0-9a-f]{32}");
        assertThat(during.get()).isEqualTo(generated);
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void ignoresInvalidHeader() {
        assertThat(RequestIdFilter.resolve(null)).matches("[0-9a-f]{32}");
        assertThat(RequestIdFilter.resolve("")).matches("[0-9a-f]{32}");
        assertThat(RequestIdFilter.resolve("not-a-request-id")).matches("[0-9a-f]{32}");
        assertThat(RequestIdFilter.resolve("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")).matches("[0-9a-f]{32}");
        assertThat(RequestIdFilter.resolve("B".repeat(32))).isEqualTo("b".repeat(32));
    }
}
