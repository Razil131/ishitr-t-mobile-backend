package ru.tmobile.backend.dto.familyGroup;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record StatisticsResponse (
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("period_id")
    Long periodId,

    @JsonProperty("period_start")
    OffsetDateTime periodStart,

    @JsonProperty("period_end")
    OffsetDateTime periodEnd,

    @JsonProperty("is_archived")
    boolean isArchived,

    @JsonProperty("members")
    List<MemberUsageStat> members
) {}