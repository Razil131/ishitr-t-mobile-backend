package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class DomainNotificationService {

    private final NotificationDispatchService notificationDispatchService;
    private final UserRepository userRepository;

    public void notifyLimitExceeded(
            Long groupId,
            Long userId,
            ResourceType resourceType,
            double usedValue,
            double limitValue,
            OffsetDateTime now) {
        String title = "Доступ ограничен";
        String body = "Лимит " + resourceLabel(resourceType) + " снижен до "
                + formatAmount(limitValue, resourceType) + ", уже израсходовано "
                + formatAmount(usedValue, resourceType)
                + ". Доступ к этому типу услуг заблокирован.";

        Map<String, String> data = new LinkedHashMap<>();
        data.put("resource_type", resourceType.name());
        data.put("used_value", Double.toString(usedValue));
        data.put("limit_value", Double.toString(limitValue));
        data.put("subject_user_id", Long.toString(userId));

        notificationDispatchService.enqueue(
                NotificationType.LIMIT_EXCEEDED,
                userId,
                groupId,
                "LIMIT_EXCEEDED:" + groupId + ":" + userId + ":" + resourceType + ":"
                        + now.toInstant().toEpochMilli() + ":" + limitValue,
                title,
                body,
                data,
                null,
                null,
                now);
    }

    public void notifyMemberLeft(
            Long groupId, Long ownerId, Long memberId, OffsetDateTime now) {
        String memberName = displayName(memberId);
        Map<String, String> data = subjectData(memberId);
        notificationDispatchService.enqueue(
                NotificationType.MEMBER_LEFT,
                ownerId,
                groupId,
                "MEMBER_LEFT:" + groupId + ":" + memberId + ":" + now.toInstant().toEpochMilli(),
                "Участник покинул группу",
                "Участник " + memberName + " покинул семейную группу.",
                data,
                null,
                null,
                now);
    }

    public void notifyMemberExcluded(
            Long groupId, Long ownerId, Long excludedUserId, OffsetDateTime now) {
        String memberName = displayName(excludedUserId);
        Map<String, String> data = subjectData(excludedUserId);
        data.put("actor_user_id", Long.toString(ownerId));

        notificationDispatchService.enqueue(
                NotificationType.MEMBER_EXCLUDED,
                ownerId,
                groupId,
                "MEMBER_EXCLUDED:" + groupId + ":" + excludedUserId + ":" + ownerId + ":"
                        + now.toInstant().toEpochMilli(),
                "Участник исключён",
                "Участник " + memberName + " исключён из семейной группы.",
                data,
                null,
                null,
                now);

        notificationDispatchService.enqueue(
                NotificationType.MEMBER_EXCLUDED,
                excludedUserId,
                groupId,
                "MEMBER_EXCLUDED:" + groupId + ":" + excludedUserId + ":" + excludedUserId + ":"
                        + now.toInstant().toEpochMilli(),
                "Вы исключены из группы",
                "Владелец исключил вас из семейной группы.",
                new LinkedHashMap<>(data),
                null,
                null,
                now);
    }

    public void notifyTransferRequested(OwnershipTransferEntity transfer, OffsetDateTime now) {
        Map<String, String> data = transferData(transfer);
        data.put("actions", "ACCEPT,DECLINE");
        data.put("expires_at", transfer.getExpiresAt().toString());
        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_REQUESTED,
                transfer.getToUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_REQUESTED:" + transfer.getId(),
                "Передача прав владельца",
                "Владелец " + displayName(transfer.getFromUserId())
                        + " предлагает вам стать владельцем группы. Примите или отклоните передачу.",
                data,
                null,
                null,
                now);
    }

    public void notifyTransferAccepted(OwnershipTransferEntity transfer, OffsetDateTime now) {
        Map<String, String> data = transferData(transfer);
        data.put("previous_owner_id", Long.toString(transfer.getFromUserId()));
        data.put("new_owner_id", Long.toString(transfer.getToUserId()));

        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_ACCEPTED,
                transfer.getFromUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_ACCEPTED:" + transfer.getId() + ":" + transfer.getFromUserId(),
                "Передача прав принята",
                "Участник " + displayName(transfer.getToUserId()) + " принял права владельца группы.",
                new LinkedHashMap<>(data),
                null,
                null,
                now);

        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_ACCEPTED,
                transfer.getToUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_ACCEPTED:" + transfer.getId() + ":" + transfer.getToUserId(),
                "Вы стали владельцем группы",
                "Вы приняли права владельца семейной группы.",
                new LinkedHashMap<>(data),
                null,
                null,
                now);
    }

    public void notifyTransferDeclined(OwnershipTransferEntity transfer, OffsetDateTime now) {
        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_DECLINED,
                transfer.getFromUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_DECLINED:" + transfer.getId(),
                "Передача прав отклонена",
                "Участник " + displayName(transfer.getToUserId()) + " отклонил передачу прав владельца.",
                transferData(transfer),
                null,
                null,
                now);
    }

    public void notifyTransferCancelled(OwnershipTransferEntity transfer, OffsetDateTime now) {
        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_CANCELLED,
                transfer.getToUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_CANCELLED:" + transfer.getId(),
                "Передача прав отменена",
                "Владелец отменил предложение о передаче прав.",
                transferData(transfer),
                null,
                null,
                now);
    }

    public void notifyTransferExpired(OwnershipTransferEntity transfer, OffsetDateTime now) {
        Map<String, String> data = transferData(transfer);
        data.put("expires_at", transfer.getExpiresAt().toString());
        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_EXPIRED,
                transfer.getFromUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_EXPIRED:" + transfer.getId(),
                "Срок передачи прав истёк",
                "Предложение передать права владельца участнику "
                        + displayName(transfer.getToUserId()) + " истекло.",
                data,
                null,
                null,
                now);
    }

    public void notifyTransferFailed(
            OwnershipTransferEntity transfer, String reason, OffsetDateTime now) {
        Map<String, String> data = transferData(transfer);
        data.put("reason", reason);
        String reasonText = "MEMBER_EXCLUDED".equals(reason)
                ? "участник был исключён из группы"
                : "участник покинул группу";
        notificationDispatchService.enqueue(
                NotificationType.OWNERSHIP_TRANSFER_FAILED,
                transfer.getFromUserId(),
                transfer.getGroupId(),
                "OWNERSHIP_TRANSFER_FAILED:" + transfer.getId(),
                "Передача прав не состоялась",
                "Передача прав не состоялась: " + reasonText + ".",
                data,
                null,
                null,
                now);
    }

    public void notifyGroupDisbanded(
            Long groupId, Long ownerId, List<Long> memberIds, OffsetDateTime now) {
        String ownerName = displayName(ownerId);
        for (Long memberId : memberIds) {
            boolean recipientIsOwner = memberId.equals(ownerId);
            String body = recipientIsOwner
                    ? "Семейная группа расформирована."
                    : "Владелец " + ownerName + " расформировал семейную группу.";
            Map<String, String> data = new LinkedHashMap<>();
            data.put("subject_user_id", Long.toString(memberId));
            data.put("owner_user_id", Long.toString(ownerId));
            data.put("members_count_at_disband", Integer.toString(memberIds.size()));
            notificationDispatchService.enqueue(
                    NotificationType.GROUP_DISBANDED,
                    memberId,
                    groupId,
                    "GROUP_DISBANDED:" + groupId + ":" + memberId,
                    "Группа расформирована",
                    body,
                    data,
                    null,
                    null,
                    now);
        }
    }

    private Map<String, String> subjectData(Long subjectUserId) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("subject_user_id", Long.toString(subjectUserId));
        return data;
    }

    private Map<String, String> transferData(OwnershipTransferEntity transfer) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("transfer_id", Long.toString(transfer.getId()));
        data.put("from_user_id", Long.toString(transfer.getFromUserId()));
        data.put("to_user_id", Long.toString(transfer.getToUserId()));
        return data;
    }

    private String displayName(Long userId) {
        return userRepository.findById(userId)
                .map(UserEntity::getName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Участник #" + userId);
    }

    private String resourceLabel(ResourceType resourceType) {
        return resourceType == ResourceType.TRAFFIC ? "трафика" : "минут";
    }

    private String formatAmount(double value, ResourceType resourceType) {
        if (resourceType == ResourceType.TRAFFIC) {
            return String.format(Locale.ROOT, "%.2f ГБ", value);
        }
        return String.format(Locale.ROOT, "%.0f мин", value);
    }
}
