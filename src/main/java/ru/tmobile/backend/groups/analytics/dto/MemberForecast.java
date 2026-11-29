package ru.tmobile.backend.groups.analytics.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MemberForecast(
    @JsonProperty("user_id")
    Long userId,

    @JsonProperty("phone_number")
    String phoneNumber,

    @JsonProperty("name")
    String name,

    @JsonProperty("avg_daily_consumption")
    Double avgDailyConsumption,

    @JsonProperty("predicted_exhaustion_date")
    LocalDate predictedExhaustionDate,

    @JsonProperty("is_reliable")
    boolean isReliable
) {}