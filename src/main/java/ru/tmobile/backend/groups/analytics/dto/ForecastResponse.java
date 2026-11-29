package ru.tmobile.backend.groups.analytics.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ForecastResponse (
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("resource_type")
    String resourceType,

    @JsonProperty("remaining")
    Double remaining,

    @JsonProperty("avg_daily_consumption")
    Double avgDailyConsumption,

    @JsonProperty("predicted_exhaustion_date")
    LocalDate predictedExhaustionDate,

    @JsonProperty("is_reliable")
    boolean isReliable,

    @JsonProperty("period_end")
    OffsetDateTime periodEnd,

    @JsonProperty("members")
    List<MemberForecast> members
) {}
