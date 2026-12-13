package ru.tmobile.backend.tariffs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ServicePackageResponse(
    @JsonProperty("package_id")
    Long packageId,

    @JsonProperty("name")
    String name,

    @JsonProperty("total_traffic_gb")
    Double totalTrafficGb,

    @JsonProperty("total_minutes")
    Long totalMinutes
) {}
