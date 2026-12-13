package ru.tmobile.backend.groups.dto;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OwnershipTransferInfo(
    @JsonProperty("transfer_id")
    Long transferId,

    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("from_user_id")
    Long fromUserId,

    @JsonProperty("to_user_id")
    Long toUserId,

    @JsonProperty("status")
    String status,

    @JsonProperty("created_at")
    OffsetDateTime createdAt,

    @JsonProperty("expires_at")
    OffsetDateTime expiresAt,

    @JsonProperty("responded_at")
    OffsetDateTime respondedAt
) {
    public static OwnershipTransferInfo from(OwnershipTransferEntity t) {
        return new OwnershipTransferInfo(t.getId(), t.getGroupId(), t.getFromUserId(), t.getToUserId(),
            t.getStatus().name(), t.getCreatedAt(), t.getExpiresAt(), t.getRespondedAt());
    }
}
