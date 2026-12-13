package ru.tmobile.backend.groups.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SubscriptionResponse(
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("subscription")
    SubscriptionInfo subscription
) {}
