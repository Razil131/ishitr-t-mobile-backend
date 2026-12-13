package ru.tmobile.backend.groups.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OwnershipTransferResponse(
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("transfer")
    OwnershipTransferInfo transfer
) {}
