package ru.tmobile.backend.shared.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void clearMdc() {
        TraceContext.clear();
    }

    @Test
    void reusesIncomingTraceIdAndClearsContextAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceContext.HEADER, " trace-123 ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInsideChain = new AtomicReference<>();
        FilterChain chain = (req, res) -> traceIdInsideChain.set(TraceContext.currentTraceId());

        filter.doFilter(request, response, chain);

        assertEquals("trace-123", traceIdInsideChain.get());
        assertEquals("trace-123", response.getHeader(TraceContext.HEADER));
        assertNull(TraceContext.currentTraceId());
    }

    @Test
    void generatesTraceIdWhenHeaderIsMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInsideChain = new AtomicReference<>();
        FilterChain chain = (req, res) -> traceIdInsideChain.set(TraceContext.currentTraceId());

        filter.doFilter(request, response, chain);

        assertNotNull(traceIdInsideChain.get());
        assertEquals(traceIdInsideChain.get(), response.getHeader(TraceContext.HEADER));
        assertNull(TraceContext.currentTraceId());
    }

    @Test
    void replacesUnsafeTraceIdHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceContext.HEADER, "bad trace id");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> traceIdInsideChain = new AtomicReference<>();
        FilterChain chain = (req, res) -> traceIdInsideChain.set(TraceContext.currentTraceId());

        filter.doFilter(request, response, chain);

        assertNotNull(traceIdInsideChain.get());
        assertEquals(traceIdInsideChain.get(), response.getHeader(TraceContext.HEADER));
        assertNull(TraceContext.currentTraceId());
    }
}
