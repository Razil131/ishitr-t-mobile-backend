package ru.tmobile.backend.groups.analytics.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

import ru.tmobile.backend.groups.dto.AuditLogEntry;

public record HistoryResponse(
    @JsonProperty("items")
    List<AuditLogEntry> items,

    @JsonProperty("pagination")
    PaginationInfo pagination
) {}