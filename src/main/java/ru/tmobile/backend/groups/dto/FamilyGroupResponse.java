package ru.tmobile.backend.groups.dto;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonProperty;

import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
public record FamilyGroupResponse(
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("name")
    String name,

    @JsonProperty("owner_id") 
    Long ownerId,

    @JsonProperty("status") 
    GroupStatus status,

    @JsonProperty("created_at") 
    OffsetDateTime createdAt,

    @JsonProperty("members_count") 
    int membersCount
) {}
