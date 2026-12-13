package ru.tmobile.backend.tariffs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ServicePackageCreateRequest(
    @NotBlank(message = "name is required")
    @JsonProperty("name")
    String name,

    @NotNull(message = "total_traffic_gb is required")
    @DecimalMin(value = "0", message = "total_traffic_gb must be non-negative")
    @JsonProperty("total_traffic_gb")
    Double totalTrafficGb,

    @NotNull(message = "total_minutes is required")
    @DecimalMin(value = "0", message = "total_minutes must be non-negative")
    @JsonProperty("total_minutes")
    Long totalMinutes
) {}
