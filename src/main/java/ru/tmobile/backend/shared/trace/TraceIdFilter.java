package ru.tmobile.backend.shared.trace;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class TraceIdFilter extends OncePerRequestFilter {

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String traceId = normalize(request.getHeader(TraceContext.HEADER));
        if (traceId == null) {
            traceId = UUID.randomUUID().toString();
        }

        String previousTraceId = TraceContext.currentTraceId();
        TraceContext.setTraceId(traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (previousTraceId == null) {
                TraceContext.clear();
            } else {
                TraceContext.setTraceId(previousTraceId);
            }
        }
    }

    private String normalize(String traceId) {
        if (traceId == null) {
            return null;
        }
        String trimmed = traceId.trim();
        return SAFE_TRACE_ID.matcher(trimmed).matches() ? trimmed : null;
    }
}
