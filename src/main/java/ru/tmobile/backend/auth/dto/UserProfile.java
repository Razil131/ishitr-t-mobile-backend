package ru.tmobile.backend.auth.dto;

import java.time.OffsetDateTime;

public record UserProfile(
    Long user_id,
    String phone_number,
    String name,
    OffsetDateTime created_at
){}
