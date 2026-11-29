package ru.tmobile.backend.dto.familyGroup;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MemberLimitResult (
    @JsonProperty("user_id")
    Long userId,

    @JsonProperty("resource_type")
    String resourceType,

    @JsonProperty("status")
    String status,

    @JsonProperty("error_code")
    String errorCode,

    @JsonProperty("limit")
    UserLimitDetail limit
) {}
