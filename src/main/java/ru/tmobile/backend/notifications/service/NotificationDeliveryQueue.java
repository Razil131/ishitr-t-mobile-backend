package ru.tmobile.backend.notifications.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.NotificationLogEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;
import ru.tmobile.backend.notifications.repository.NotificationLogRepository;

@Service
@RequiredArgsConstructor
public class NotificationDeliveryQueue {

    private static final int MAX_ERROR_LENGTH = 2000;

    private final NotificationDeliveryRepository notificationDeliveryRepository;
    private final NotificationLogRepository notificationLogRepository;

    @Transactional
    public List<Long> claimDue(int limit, OffsetDateTime now, Duration lease) {
        List<NotificationDeliveryEntity> deliveries = notificationDeliveryRepository.findDueForUpdate(
                now, limit);
        for (NotificationDeliveryEntity delivery : deliveries) {
            delivery.setStatus(NotificationDeliveryStatus.PROCESSING);
            delivery.setAttempts(delivery.getAttempts() + 1);
            delivery.setNextAttemptAt(now.plus(lease));
        }
        if (!deliveries.isEmpty()) {
            notificationDeliveryRepository.saveAll(deliveries);
        }
        return deliveries.stream().map(NotificationDeliveryEntity::getId).toList();
    }

    @Transactional
    public void markSent(Long deliveryId, OffsetDateTime sentAt) {
        NotificationDeliveryEntity delivery = notificationDeliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null || delivery.getStatus() == NotificationDeliveryStatus.SENT) {
            return;
        }

        if (delivery.getType() == NotificationType.THRESHOLD
                && delivery.getThresholdId() != null
                && delivery.getPeriodId() != null
                && !notificationLogRepository.existsByThresholdIdAndUserIdAndPeriodId(
                        delivery.getThresholdId(), delivery.getRecipientUserId(), delivery.getPeriodId())) {
            NotificationLogEntity log = new NotificationLogEntity();
            log.setUserId(delivery.getRecipientUserId());
            log.setThresholdId(delivery.getThresholdId());
            log.setPeriodId(delivery.getPeriodId());
            log.setSentAt(sentAt);
            notificationLogRepository.save(log);
        }

        delivery.setStatus(NotificationDeliveryStatus.SENT);
        delivery.setSentAt(sentAt);
        delivery.setLastError(null);
        notificationDeliveryRepository.save(delivery);
    }

    @Transactional
    public void markFailed(
            Long deliveryId,
            String error,
            OffsetDateTime now,
            Duration baseDelay,
            Duration maxDelay) {
        NotificationDeliveryEntity delivery = notificationDeliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null || delivery.getStatus() == NotificationDeliveryStatus.SENT) {
            return;
        }

        int exponent = Math.min(Math.max(delivery.getAttempts() - 1, 0), 30);
        long baseMillis = Math.max(baseDelay.toMillis(), 1L);
        long maxMillis = Math.max(maxDelay.toMillis(), baseMillis);
        long delayMillis;
        if (baseMillis > maxMillis / (1L << Math.min(exponent, 30))) {
            delayMillis = maxMillis;
        } else {
            delayMillis = Math.min(maxMillis, baseMillis * (1L << exponent));
        }

        delivery.setStatus(NotificationDeliveryStatus.PENDING);
        delivery.setNextAttemptAt(now.plusNanos(delayMillis * 1_000_000L));
        delivery.setLastError(truncate(error));
        notificationDeliveryRepository.save(delivery);
    }

    private String truncate(String error) {
        if (error == null || error.isBlank()) {
            return "Push delivery failed";
        }
        return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }
}
