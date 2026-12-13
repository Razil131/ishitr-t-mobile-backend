package ru.tmobile.backend.groups.dto;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SubscriptionInfo(
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("current_package")
    PackageInfo currentPackage,

    @JsonProperty("period_start")
    OffsetDateTime periodStart,

    @JsonProperty("period_end")
    OffsetDateTime periodEnd
) {}
