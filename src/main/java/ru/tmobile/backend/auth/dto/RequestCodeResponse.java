package ru.tmobile.backend.auth.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RequestCodeResponse(
    UUID session_id,
    String code,
    Integer code_ttl_seconds,
    Integer cooldown_seconds,
    OffsetDateTime expires_at
) {}
