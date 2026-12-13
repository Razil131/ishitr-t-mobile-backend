package ru.tmobile.backend.auth.service;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.entity.AuthCodeEntity;
import ru.tmobile.backend.auth.repository.AuthCodeRepository;

@Service
@RequiredArgsConstructor
public class AuthCodeAttemptService {

    private final AuthCodeRepository authCodeRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuthCodeEntity registerFailedAttempt(UUID sessionId, int maxAttempts, int lockoutSeconds) {
        AuthCodeEntity authCode = authCodeRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new IllegalStateException("Auth code vanished: " + sessionId));

        int attempts = authCode.getAttemptsCount() + 1;
        authCode.setAttemptsCount(attempts);
        if (attempts >= maxAttempts) {
            authCode.setBlockedUntil(OffsetDateTime.now().plusSeconds(lockoutSeconds));
        }
        return authCodeRepository.save(authCode);
    }
}
