package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PendingOwnershipTransfersResponse(
    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("transfers")
    List<OwnershipTransferInfo> transfers
) {}
