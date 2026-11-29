package ru.tmobile.backend.groups.analytics.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PeriodListResponse (
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("periods")
    List<PeriodInfo> periods
) {}
