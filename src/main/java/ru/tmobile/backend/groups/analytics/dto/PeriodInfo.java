package ru.tmobile.backend.groups.analytics.dto;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PeriodInfo (
    @JsonProperty("period_id")
    Long periodId,

    @JsonProperty("period_start")
    OffsetDateTime periodStart,

    @JsonProperty("period_end")
    OffsetDateTime periodEnd,

    @JsonProperty("status")
    String status,

    @JsonProperty("is_current")
    boolean isCurrent,

    @JsonProperty("package_id")
    Long packageId,

    @JsonProperty("package_name")
    String packageName,

    @JsonProperty("total_traffic_gb")
    Double totalTrafficGb,

    @JsonProperty("total_minutes")
    Long totalMinutes
) {}
