package ru.tmobile.backend.groups.analytics.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MemberUsageStat (
    @JsonProperty("user_id")
    Long userId,

    @JsonProperty("phone_number")
    String phoneNumber,

    @JsonProperty("name")
    String name,

    @JsonProperty("total_traffic_gb")
    Double totalTrafficGb,

    @JsonProperty("total_minutes")
    Long totalMinutes,

    @JsonProperty("daily")
    List<DailyUsageEntry> daily
) {}
