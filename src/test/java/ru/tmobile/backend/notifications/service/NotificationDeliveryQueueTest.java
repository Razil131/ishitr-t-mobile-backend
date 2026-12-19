package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.NotificationLogEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;
import ru.tmobile.backend.notifications.repository.NotificationLogRepository;

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryQueueTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

    @Mock NotificationDeliveryRepository deliveryRepository;
    @Mock NotificationLogRepository notificationLogRepository;

    NotificationDeliveryQueue queue;

    @BeforeEach
    void setUp() {
        queue = new NotificationDeliveryQueue(deliveryRepository, notificationLogRepository);
    }

    @Test
    void claimDueMarksRowsProcessingAndIncrementsAttempts() {
        NotificationDeliveryEntity delivery = delivery(NotificationType.ANOMALY);
        when(deliveryRepository.findDueForUpdate(NOW, 20)).thenReturn(List.of(delivery));

        List<Long> ids = queue.claimDue(20, NOW, Duration.ofSeconds(30));

        assertEquals(List.of(1L), ids);
        assertEquals(NotificationDeliveryStatus.PROCESSING, delivery.getStatus());
        assertEquals(1, delivery.getAttempts());
        assertEquals(NOW.plusSeconds(30), delivery.getNextAttemptAt());
        verify(deliveryRepository).saveAll(List.of(delivery));
    }

    @Test
    void markSentWritesThresholdLogAndMarksDeliveryAsSent() {
        NotificationDeliveryEntity delivery = delivery(NotificationType.THRESHOLD);
        delivery.setThresholdId(10L);
        delivery.setPeriodId(2L);
        when(deliveryRepository.findById(1L)).thenReturn(Optional.of(delivery));
        when(notificationLogRepository.existsByThresholdIdAndUserIdAndPeriodId(10L, 7L, 2L))
                .thenReturn(false);

        queue.markSent(1L, NOW);

        assertEquals(NotificationDeliveryStatus.SENT, delivery.getStatus());
        assertEquals(NOW, delivery.getSentAt());
        assertNull(delivery.getLastError());
        ArgumentCaptor<NotificationLogEntity> captor = ArgumentCaptor.forClass(NotificationLogEntity.class);
        verify(notificationLogRepository).save(captor.capture());
        assertEquals(7L, captor.getValue().getUserId());
        assertEquals(10L, captor.getValue().getThresholdId());
        assertEquals(2L, captor.getValue().getPeriodId());
        assertEquals(NOW, captor.getValue().getSentAt());
        verify(deliveryRepository).save(delivery);
    }

    @Test
    void markSentDoesNotWriteThresholdLogForAnomaly() {
        NotificationDeliveryEntity delivery = delivery(NotificationType.ANOMALY);
        when(deliveryRepository.findById(1L)).thenReturn(Optional.of(delivery));

        queue.markSent(1L, NOW);

        assertEquals(NotificationDeliveryStatus.SENT, delivery.getStatus());
        verify(notificationLogRepository, never()).save(any());
    }

    @Test
    void markFailedReturnsDeliveryToPendingWithExponentialBackoff() {
        NotificationDeliveryEntity delivery = delivery(NotificationType.THRESHOLD);
        delivery.setAttempts(3);
        when(deliveryRepository.findById(1L)).thenReturn(Optional.of(delivery));

        queue.markFailed(1L, "FCM unavailable", NOW, Duration.ofSeconds(1), Duration.ofSeconds(10));

        assertEquals(NotificationDeliveryStatus.PENDING, delivery.getStatus());
        assertEquals(NOW.plusSeconds(4), delivery.getNextAttemptAt());
        assertEquals("FCM unavailable", delivery.getLastError());
        verify(deliveryRepository).save(delivery);
    }

    @Test
    void markFailedCapsBackoffAndDoesNotTouchDeliveredNotification() {
        NotificationDeliveryEntity pending = delivery(NotificationType.THRESHOLD);
        pending.setAttempts(100);
        when(deliveryRepository.findById(1L)).thenReturn(Optional.of(pending));

        queue.markFailed(1L, "x", NOW, Duration.ofSeconds(1), Duration.ofSeconds(10));
        assertEquals(NOW.plusSeconds(10), pending.getNextAttemptAt());

        NotificationDeliveryEntity sent = delivery(NotificationType.ANOMALY);
        sent.setStatus(NotificationDeliveryStatus.SENT);
        when(deliveryRepository.findById(2L)).thenReturn(Optional.of(sent));
        queue.markFailed(2L, "late error", NOW, Duration.ofSeconds(1), Duration.ofSeconds(10));
        assertEquals(NotificationDeliveryStatus.SENT, sent.getStatus());
        assertNull(sent.getLastError());
    }

    private NotificationDeliveryEntity delivery(NotificationType type) {
        NotificationDeliveryEntity delivery = new NotificationDeliveryEntity();
        delivery.setId(1L);
        delivery.setRecipientUserId(7L);
        delivery.setGroupId(5L);
        delivery.setType(type);
        delivery.setStatus(NotificationDeliveryStatus.PENDING);
        delivery.setAttempts(0);
        delivery.setNextAttemptAt(NOW);
        delivery.setCreatedAt(NOW);
        delivery.setTitle("Заголовок");
        delivery.setBody("Текст");
        delivery.setData("{\"trace_id\":\"trace-1\"}");
        return delivery;
    }
}
