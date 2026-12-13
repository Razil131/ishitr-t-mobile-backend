package ru.tmobile.backend.auth.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.auth.entity.UserSessionEntity;

public interface UserSessionRepository extends JpaRepository<UserSessionEntity, Long>{
    Optional<UserSessionEntity> findByAccessTokenAndRevokedAtIsNull(String accessToken);
    Optional<UserSessionEntity> findByAccessToken(String accessToken);
    Optional<UserSessionEntity> findByRefreshTokenAndRevokedAtIsNull(String refreshToken);
}
