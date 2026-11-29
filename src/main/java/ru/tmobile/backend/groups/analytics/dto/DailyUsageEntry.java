package ru.tmobile.backend.groups.analytics.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonProperty;

public record DailyUsageEntry (
    @JsonProperty("date")
    LocalDate date,
    
    @JsonProperty("traffic_gb")
    Double trafficGb,

    @JsonProperty("minutes")
    Long minutes
) {}
