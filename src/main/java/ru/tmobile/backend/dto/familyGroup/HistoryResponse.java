package ru.tmobile.backend.dto.familyGroup;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record HistoryResponse(
    @JsonProperty("items") List<AuditLogEntry> items,
    @JsonProperty("pagination") PaginationInfo pagination
) {}