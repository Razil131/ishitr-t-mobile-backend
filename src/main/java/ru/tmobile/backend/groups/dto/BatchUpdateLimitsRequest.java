package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;

public record BatchUpdateLimitsRequest (
    @Valid
    @JsonProperty("updates")
    List<LimitUpdateItem> updates
) {}
