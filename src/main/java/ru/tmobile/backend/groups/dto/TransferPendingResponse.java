package ru.tmobile.backend.groups.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TransferPendingResponse (
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("transfer")
    TransferPendingInfo transfer
) {}
