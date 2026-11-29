package ru.tmobile.backend.dto.familyGroup;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record BatchUpdateLimitsResponse (
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("results")
    List<MemberLimitResult> results
) {}
