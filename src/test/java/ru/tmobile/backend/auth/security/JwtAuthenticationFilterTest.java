package ru.tmobile.backend.auth.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ru.tmobile.backend.auth.entity.UserSessionEntity;
import ru.tmobile.backend.auth.repository.UserSessionRepository;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock private JwtTokenProvider tokenProvider;
    @Mock private HttpServletRequest request;
    @Mock private HttpServletResponse response;
    @Mock private FilterChain filterChain;
    @Mock private UserSessionRepository userSessionRepository;

    private JwtAuthenticationFilter filter;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        filter = new JwtAuthenticationFilter(tokenProvider, objectMapper, userSessionRepository);
    }

    @Test
    void shouldNotFilter_publicHealthEndpoint() {
        when(request.getRequestURI()).thenReturn("/api/v1/health");
        assertTrue(filter.shouldNotFilter(request));
    }

    @Test
    void shouldNotFilter_publicAuthEndpoints() {
        when(request.getRequestURI()).thenReturn("/api/v1/auth/request-code");
        assertTrue(filter.shouldNotFilter(request));
        when(request.getRequestURI()).thenReturn("/api/v1/auth/verify-code");
        assertTrue(filter.shouldNotFilter(request));
        when(request.getRequestURI()).thenReturn("/api/v1/auth/refresh");
        assertTrue(filter.shouldNotFilter(request));
        when(request.getRequestURI()).thenReturn("/api/v1/auth/logout");
        assertTrue(filter.shouldNotFilter(request));
    }

    @Test
    void shouldFilter_protectedEndpoints() {
        when(request.getRequestURI()).thenReturn("/api/v1/groups");
        assertFalse(filter.shouldNotFilter(request));
        when(request.getRequestURI()).thenReturn("/api/v1/users/active");
        assertFalse(filter.shouldNotFilter(request));
        when(request.getRequestURI()).thenReturn("/api/v1/tariffs");
        assertFalse(filter.shouldNotFilter(request));
    }

    @Test
    void doFilterInternal_returns401WhenHeaderMissing() throws Exception {
        when(request.getHeader("Authorization")).thenReturn(null);
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        verify(response).setContentType("application/json");
        verify(response).setCharacterEncoding("UTF-8");
        assertTrue(body.toString().contains("UNAUTHORIZED"));
        verifyNoInteractions(filterChain, tokenProvider);
    }

    @Test
    void doFilterInternal_returns401WhenHeaderIsNotBearer() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Basic abcdef");
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        assertTrue(body.toString().contains("UNAUTHORIZED"));
        verifyNoInteractions(filterChain, tokenProvider);
    }

    @Test
    void doFilterInternal_returns401WhenTokenInvalid() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer bad.token.value");
        when(tokenProvider.validateAccessToken("bad.token.value")).thenReturn(false);
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        assertTrue(body.toString().contains("UNAUTHORIZED"));
        verifyNoInteractions(filterChain);
        assertNull(AuthContext.get());
    }

    @Test
    void doFilterInternal_setsAuthContextAndPassesChainForValidToken() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer validToken");
        when(tokenProvider.validateAccessToken("validToken")).thenReturn(true);
        when(tokenProvider.extractUserId("validToken")).thenReturn(42L);
        when(tokenProvider.extractRole("validToken")).thenReturn("OWNER");
        when(userSessionRepository.findByAccessToken("validToken")).thenReturn(Optional.empty());

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertNull(AuthContext.get(), "AuthContext must be cleared after chain completes");
    }

    @Test
    void doFilterInternal_returns401WhenSessionRevoked() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer validToken");
        when(tokenProvider.validateAccessToken("validToken")).thenReturn(true);
        UserSessionEntity revokedSession = new UserSessionEntity();
        revokedSession.setRevokedAt(java.time.OffsetDateTime.now());
        when(userSessionRepository.findByAccessToken("validToken")).thenReturn(Optional.of(revokedSession));
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        assertTrue(body.toString().contains("revoked"));
        verifyNoInteractions(filterChain);
        assertNull(AuthContext.get());
    }

    @Test
    void doFilterInternal_clearsAuthContextEvenIfChainThrows() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer validToken");
        when(tokenProvider.validateAccessToken("validToken")).thenReturn(true);
        when(tokenProvider.extractUserId("validToken")).thenReturn(42L);
        when(tokenProvider.extractRole("validToken")).thenReturn("OWNER");
        when(userSessionRepository.findByAccessToken("validToken")).thenReturn(Optional.empty());
        doThrow(new ServletException("boom")).when(filterChain).doFilter(request, response);

        assertThrows(ServletException.class,
            () -> filter.doFilterInternal(request, response, filterChain));
        assertNull(AuthContext.get(), "AuthContext must be cleared even on exception");
    }
}
