package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record FamilyGroupCreateRequest(
    @JsonProperty("owner_id")
    Long ownerId,

    @JsonProperty("name")
    String name,

    @JsonProperty("member_ids")
    List<Long> memberIds
) {}
