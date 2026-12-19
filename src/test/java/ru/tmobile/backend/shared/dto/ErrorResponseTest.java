package ru.tmobile.backend.shared.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Clock;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class ErrorResponseTest {

    @Test void simpleFactorySetsCodeAndMessageOnly() {
        ErrorResponse r = ErrorResponse.of("CODE", "message");
        assertEquals("CODE", r.error_code());
        assertEquals("message", r.message());
        assertNull(r.details());
        assertNotNull(r.trace_id());
        assertNotNull(r.timestamp());
    }

    @Test void clockFactoryUsesProvidedClock() {
        ErrorResponse r = ErrorResponse.of(Clock.systemUTC(), "CODE", "msg");
        assertEquals("CODE", r.error_code());
        assertEquals("msg", r.message());
        assertNotNull(r.timestamp());
        assertNotNull(r.trace_id());
    }

    @Test void fullFactoryPreservesDetailsAndTraceId() {
        Map<String, Object> details = Map.of("field", "value");
        ErrorResponse r = ErrorResponse.of("CODE", "msg", details, "trace-1");
        assertEquals(details, r.details());
        assertEquals("trace-1", r.trace_id());
    }

    @Test void clockFactoryPreservesProvidedTraceId() {
        ErrorResponse r = ErrorResponse.of(Clock.systemUTC(), "CODE", "msg", null, "trace-2");
        assertEquals("trace-2", r.trace_id());
    }

    @Test void jsonSerializesFlatShape() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        String json = mapper.writeValueAsString(ErrorResponse.of("CODE", "msg"));
        if (!json.contains("\"error_code\":\"CODE\"")) throw new AssertionError("error_code missing: " + json);
        if (!json.contains("\"message\":\"msg\"")) throw new AssertionError("message missing: " + json);
        if (!json.contains("\"trace_id\"")) throw new AssertionError("trace_id missing: " + json);
        if (!json.contains("\"timestamp\"")) throw new AssertionError("timestamp missing: " + json);
        if (json.contains("\"details\"")) throw new AssertionError("details should be omitted: " + json);
    }

    @Test void jsonIncludesDetailsWhenPresent() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        String json = mapper.writeValueAsString(
            ErrorResponse.of("CODE", "msg", Map.of("phone", "invalid"), null));
        if (!json.contains("\"details\"")) throw new AssertionError("details missing: " + json);
        if (!json.contains("\"phone\":\"invalid\"")) throw new AssertionError("phone missing: " + json);
    }
}
