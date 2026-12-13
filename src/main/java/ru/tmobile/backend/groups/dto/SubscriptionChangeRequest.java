package ru.tmobile.backend.groups.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

public record SubscriptionChangeRequest(
    @NotNull(message = "package_id is required")
    @JsonProperty("package_id")
    Long packageId
) {}
