package ru.tmobile.backend.dto.familyGroup;

import java.time.OffsetDateTime;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AuditLogEntry(
    @JsonProperty("id")
    Long id,

    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("actor_user_id")
    Long actorUserId,
    
    @JsonProperty("action_type")
    String actionType,
    
    @JsonProperty("target_user_id")
    Long targetUserId,
    
    @JsonProperty("details")
    Map<String, Object> details,
    
    @JsonProperty("created_at")
    OffsetDateTime createdAt
) {}