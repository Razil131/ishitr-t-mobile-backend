package ru.tmobile.backend.exception;

import java.util.Map;

import org.springframework.http.HttpStatus;

import lombok.Getter;

@Getter
public class BusinessRuleViolationException extends RuntimeException {
    private final String errorCode;
    private final HttpStatus httpStatus;
    private final Integer retryAfterSeconds;
    private final Map<String, Object> details;

    public BusinessRuleViolationException(String errorCode, String message, HttpStatus httpStatus) {
        this(errorCode, message, httpStatus, null, null);
    }

    public BusinessRuleViolationException(String errorCode, String message, HttpStatus httpStatus,
                                          Integer retryAfterSeconds) {
        this(errorCode, message, httpStatus, retryAfterSeconds, null);
    }

    public BusinessRuleViolationException(String errorCode, String message, HttpStatus httpStatus,
                                          Integer retryAfterSeconds, Map<String, Object> details) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.retryAfterSeconds = retryAfterSeconds;
        this.details = details;
    }
}
