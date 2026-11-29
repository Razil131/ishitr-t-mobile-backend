package ru.tmobile.backend.dto.familyGroup;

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
