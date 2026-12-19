package ru.tmobile.backend.shared.dto;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
    String error_code,
    String message,
    OffsetDateTime timestamp,
    String trace_id,
    Map<String, Object> details
) {
    public static ErrorResponse of(String errorCode, String message) {
        return of(Clock.systemUTC(), errorCode, message, null);
    }

    public static ErrorResponse of(String errorCode, String message, Map<String, Object> details, String traceId) {
        return new ErrorResponse(errorCode, message, OffsetDateTime.now(Clock.systemUTC()),
            traceId != null ? traceId : UUID.randomUUID().toString(), details);
    }

    public static ErrorResponse of(Clock clock, String errorCode, String message) {
        return of(clock, errorCode, message, null);
    }

    public static ErrorResponse of(Clock clock, String errorCode, String message, Map<String, Object> details) {
        return of(clock, errorCode, message, details, null);
    }

    public static ErrorResponse of(
        Clock clock,
        String errorCode,
        String message,
        Map<String, Object> details,
        String traceId
    ) {
        return new ErrorResponse(errorCode, message, OffsetDateTime.now(clock),
            traceId != null ? traceId : UUID.randomUUID().toString(), details);
    }
}
