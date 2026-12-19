package ru.tmobile.backend.notifications.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ru.tmobile.backend.notifications.dto.PushNotification;
import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.push.PushNotificationSender;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDeliveryWorker {

    private final NotificationDeliveryQueue notificationDeliveryQueue;
    private final NotificationDeliveryRepository notificationDeliveryRepository;
    private final PushNotificationSender pushNotificationSender;
    private final NotificationPayloadCodec payloadCodec;

    @Value("${notifications.delivery.batch-size:20}")
    private int batchSize = 20;

    @Value("${notifications.delivery.lease-seconds:300}")
    private long leaseSeconds = 300;

    @Value("${notifications.delivery.retry-base-delay-ms:1000}")
    private long retryBaseDelayMs = 1000;

    @Value("${notifications.delivery.retry-max-delay-ms:300000}")
    private long retryMaxDelayMs = 300000;

    @Scheduled(fixedDelayString = "${notifications.delivery.poll-interval-ms:1000}")
    public void deliverDue() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<Long> deliveryIds = notificationDeliveryQueue.claimDue(
                batchSize, now, Duration.ofSeconds(leaseSeconds));
        for (Long deliveryId : deliveryIds) {
            deliver(deliveryId);
        }
    }

    public void deliver(Long deliveryId) {
        NotificationDeliveryEntity delivery = notificationDeliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null || delivery.getStatus() != NotificationDeliveryStatus.PROCESSING) {
            return;
        }

        try {
            PushNotification notification = new PushNotification(
                    delivery.getRecipientUserId(),
                    delivery.getTitle(),
                    delivery.getBody(),
                    payloadCodec.decode(delivery.getData()));
            pushNotificationSender.send(notification);
            notificationDeliveryQueue.markSent(deliveryId, OffsetDateTime.now(ZoneOffset.UTC));
            log.info("Push notification delivered [trace_id={}]: type={}, group={}, recipient={}",
                    notification.data().get("trace_id"), delivery.getType(),
                    delivery.getGroupId(), delivery.getRecipientUserId());
        } catch (RuntimeException e) {
            log.error("Push notification delivery failed [delivery_id={}, attempts={}]: {}",
                    deliveryId, delivery.getAttempts(), e.getMessage(), e);
            notificationDeliveryQueue.markFailed(
                    deliveryId,
                    e.getMessage(),
                    OffsetDateTime.now(ZoneOffset.UTC),
                    Duration.ofMillis(retryBaseDelayMs),
                    Duration.ofMillis(retryMaxDelayMs));
        }
    }
}
