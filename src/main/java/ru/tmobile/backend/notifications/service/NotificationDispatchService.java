package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.notifications.dto.AnomalyNotification;
import ru.tmobile.backend.notifications.dto.PushNotification;
import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.NotificationThresholdEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;
import ru.tmobile.backend.shared.trace.TraceContext;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class NotificationDispatchService {

    private static final double EPSILON = 1e-9;

    private final NotificationDeliveryRepository notificationDeliveryRepository;
    private final NotificationPayloadCodec payloadCodec;
    private final UserRepository userRepository;

    public boolean sendThresholdNotification(
            NotificationThresholdEntity threshold,
            long recipientUserId,
            Long subjectUserId,
            long groupId,
            ResourceType resourceType,
            double usedValue,
            double limitValue,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        Long thresholdId = threshold.getId();
        if (thresholdId == null) {
            return false;
        }
        PushNotification notification = buildThresholdNotification(
                threshold, recipientUserId, subjectUserId, groupId, resourceType,
                usedValue, limitValue, periodId, traceId);
        String deduplicationKey = "THRESHOLD:" + thresholdId + ":" + recipientUserId + ":" + periodId;
        return enqueue(
                NotificationType.THRESHOLD,
                recipientUserId,
                groupId,
                deduplicationKey,
                notification.title(),
                notification.body(),
                notification.data(),
                thresholdId,
                periodId,
                sentAt);
    }

    public void sendAnomalyNotification(AnomalyNotification anomaly) {
        PushNotification notification = buildAnomalyNotification(anomaly);
        String deduplicationKey = "ANOMALY:" + anomaly.groupId() + ":"
                + anomaly.subjectUserId() + ":"
                + anomaly.windowEnd().toInstant().toEpochMilli() + ":"
                + traceIdOrUnknown(anomaly.traceId());
        enqueue(
                NotificationType.ANOMALY,
                anomaly.ownerUserId(),
                anomaly.groupId(),
                deduplicationKey,
                notification.title(),
                notification.body(),
                notification.data(),
                null,
                anomaly.periodId(),
                anomaly.windowEnd());
    }

    public boolean enqueue(
            NotificationType type,
            long recipientUserId,
            Long groupId,
            String deduplicationKey,
            String title,
            String body,
            Map<String, String> data,
            Long thresholdId,
            Long periodId,
            OffsetDateTime createdAt) {
        if (notificationDeliveryRepository.existsByDeduplicationKey(deduplicationKey)) {
            return false;
        }

        Map<String, String> normalizedData = new LinkedHashMap<>();
        if (data != null) {
            normalizedData.putAll(data);
        }
        normalizedData.put("notification_type", type.name());
        if (groupId != null) {
            normalizedData.put("group_id", Long.toString(groupId));
        }
        String traceId = normalizedData.get("trace_id");
        if (traceId == null || traceId.isBlank()) {
            normalizedData.put("trace_id", traceIdOrUnknown(TraceContext.currentTraceId()));
        }

        NotificationDeliveryEntity delivery = new NotificationDeliveryEntity();
        delivery.setDeduplicationKey(deduplicationKey);
        delivery.setRecipientUserId(recipientUserId);
        delivery.setGroupId(groupId);
        delivery.setType(type);
        delivery.setTitle(title);
        delivery.setBody(body);
        delivery.setData(payloadCodec.encode(normalizedData));
        delivery.setThresholdId(thresholdId);
        delivery.setPeriodId(periodId);
        delivery.setStatus(NotificationDeliveryStatus.PENDING);
        delivery.setAttempts(0);
        delivery.setNextAttemptAt(OffsetDateTime.now(ZoneOffset.UTC));
        delivery.setCreatedAt(createdAt);
        notificationDeliveryRepository.save(delivery);
        return true;
    }

    private PushNotification buildThresholdNotification(
            NotificationThresholdEntity threshold,
            long recipientUserId,
            Long subjectUserId,
            long groupId,
            ResourceType resourceType,
            double usedValue,
            double limitValue,
            long periodId,
            String traceId) {
        int thresholdPercent = threshold.getThresholdPercent();
        String used = formatAmount(usedValue, resourceType);
        String limit = formatAmount(limitValue, resourceType);

        String title;
        String body;
        if (threshold.getScopeType() == NotificationScope.GROUP) {
            title = thresholdPercent >= 100 ? "Общий пакет исчерпан" : "Порог общего пакета";
            body = thresholdPercent >= 100
                    ? "Общий пакет " + resourceLabel(resourceType) + " исчерпан: израсходовано "
                            + used + " из " + limit + "."
                    : "Израсходовано " + used + " из общего пакета " + limit
                            + " (" + thresholdPercent + "%).";
        } else if (Long.valueOf(recipientUserId).equals(subjectUserId)) {
            title = thresholdPercent >= 100 ? "Личный лимит исчерпан" : "Порог личного лимита";
            body = thresholdPercent >= 100
                    ? "Вы исчерпали личный лимит " + resourceLabel(resourceType) + ": "
                            + used + " из " + limit + "."
                    : "Вы израсходовали " + used + " из личного лимита " + limit
                            + " (" + thresholdPercent + "%).";
        } else {
            String subjectName = resolveDisplayName(subjectUserId);
            title = thresholdPercent >= 100 ? "Личный лимит участника исчерпан" : "Порог лимита участника";
            body = "Участник " + subjectName + " израсходовал " + used + " из личного лимита "
                    + limit + " (" + thresholdPercent + "%).";
        }

        Map<String, String> data = new LinkedHashMap<>();
        data.put("notification_type", "THRESHOLD");
        data.put("scope", threshold.getScopeType().name());
        data.put("group_id", Long.toString(groupId));
        data.put("threshold_id", threshold.getId().toString());
        data.put("threshold_percent", Integer.toString(thresholdPercent));
        if (subjectUserId != null) {
            data.put("subject_user_id", Long.toString(subjectUserId));
        }
        data.put("resource_type", resourceType.name());
        data.put("used_value", formatNumber(usedValue));
        data.put("limit_value", formatNumber(limitValue));
        data.put("period_id", Long.toString(periodId));
        data.put("trace_id", traceIdOrUnknown(traceId));

        return new PushNotification(recipientUserId, title, body, data);
    }

    private PushNotification buildAnomalyNotification(AnomalyNotification anomaly) {
        String amount = formatAmount(anomaly.windowAmount(), anomaly.resourceType());
        String subject = anomaly.ownerUserId() == anomaly.subjectUserId()
                ? "Вы израсходовали "
                : "Участник " + resolveDisplayName(anomaly.subjectUserId()) + " израсходовал ";

        List<String> reasons = new ArrayList<>();
        if (anomaly.personalThresholdBreached() && anomaly.personalLimit() != null) {
            reasons.add(String.format(Locale.ROOT, "%.1f%% личного лимита",
                    anomaly.windowAmount() / anomaly.personalLimit() * 100.0));
        }
        if (anomaly.groupThresholdBreached() && anomaly.groupTrafficLimit() != null) {
            reasons.add(String.format(Locale.ROOT, "%.1f%% общего пакета",
                    anomaly.windowAmount() / anomaly.groupTrafficLimit() * 100.0));
        }
        String reason = reasons.isEmpty() ? "" : " (" + String.join(", ", reasons) + ")";

        String body = subject + amount + " трафика за 6 часов" + reason + ".";
        String title = "Аномальный расход трафика";

        Map<String, String> data = new LinkedHashMap<>();
        data.put("notification_type", "ANOMALY");
        data.put("group_id", Long.toString(anomaly.groupId()));
        data.put("subject_user_id", Long.toString(anomaly.subjectUserId()));
        data.put("resource_type", anomaly.resourceType().name());
        data.put("period_id", Long.toString(anomaly.periodId()));
        data.put("trace_id", traceIdOrUnknown(anomaly.traceId()));
        data.put("window_amount", formatNumber(anomaly.windowAmount()));
        data.put("window_start", anomaly.windowStart().toString());
        data.put("window_end", anomaly.windowEnd().toString());
        data.put("window_hours", "6");
        data.put("personal_threshold_percent", "15");
        data.put("group_threshold_percent", "10");
        data.put("personal_threshold_breached", Boolean.toString(anomaly.personalThresholdBreached()));
        data.put("group_threshold_breached", Boolean.toString(anomaly.groupThresholdBreached()));
        if (anomaly.personalLimit() != null) {
            data.put("personal_limit", formatNumber(anomaly.personalLimit()));
        }
        if (anomaly.groupTrafficLimit() != null) {
            data.put("group_traffic_limit", formatNumber(anomaly.groupTrafficLimit()));
        }

        return new PushNotification(anomaly.ownerUserId(), title, body, data);
    }

    private String traceIdOrUnknown(String traceId) {
        return traceId == null || traceId.isBlank() ? "unknown" : traceId;
    }

    private String resolveDisplayName(Long userId) {
        if (userId == null) {
            return "Участник";
        }
        return userRepository.findById(userId)
                .map(UserEntity::getName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Участник #" + userId);
    }

    private String formatAmount(double value, ResourceType resourceType) {
        if (resourceType == ResourceType.TRAFFIC) {
            return String.format(Locale.ROOT, "%.2f ГБ", value);
        }
        return String.format(Locale.ROOT, "%.0f мин", value);
    }

    private String resourceLabel(ResourceType resourceType) {
        return resourceType == ResourceType.TRAFFIC ? "трафика" : "минут";
    }

    private String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < EPSILON) {
            return Long.toString(Math.round(value));
        }
        return Double.toString(value);
    }
}
