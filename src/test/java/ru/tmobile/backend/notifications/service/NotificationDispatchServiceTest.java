package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.notifications.dto.AnomalyNotification;
import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.NotificationThresholdEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class NotificationDispatchServiceTest {

    private static final OffsetDateTime SENT_AT =
            OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

    @Mock NotificationDeliveryRepository notificationDeliveryRepository;
    @Mock UserRepository userRepository;

    NotificationPayloadCodec payloadCodec;
    NotificationDispatchService service;

    @BeforeEach
    void setUp() {
        payloadCodec = new NotificationPayloadCodec(new ObjectMapper());
        service = new NotificationDispatchService(
                notificationDeliveryRepository, payloadCodec, userRepository);
    }

    @Test
    void enqueuesPersonalThresholdNotification() {
        NotificationThresholdEntity threshold = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);

        boolean queued = service.sendThresholdNotification(
                threshold, 1L, 1L, 5L, ResourceType.TRAFFIC, 85.0, 100.0, 2L, SENT_AT, "trace-1");

        assertTrue(queued);
        NotificationDeliveryEntity delivery = capturedDelivery();
        assertEquals("THRESHOLD:10:1:2", delivery.getDeduplicationKey());
        assertEquals(1L, delivery.getRecipientUserId());
        assertEquals(5L, delivery.getGroupId());
        assertEquals(NotificationType.THRESHOLD, delivery.getType());
        assertEquals(NotificationDeliveryStatus.PENDING, delivery.getStatus());
        assertEquals(0, delivery.getAttempts());
        assertEquals(10L, delivery.getThresholdId());
        assertEquals(2L, delivery.getPeriodId());
        assertEquals(SENT_AT, delivery.getCreatedAt());
        assertEquals("Порог личного лимита", delivery.getTitle());
        assertTrue(delivery.getBody().contains("85.00 ГБ"));
        assertTrue(delivery.getBody().contains("100.00 ГБ"));

        Map<String, String> data = payloadCodec.decode(delivery.getData());
        assertEquals("THRESHOLD", data.get("notification_type"));
        assertEquals("USER", data.get("scope"));
        assertEquals("1", data.get("subject_user_id"));
        assertEquals("80", data.get("threshold_percent"));
        assertEquals("85", data.get("used_value"));
        assertEquals("100", data.get("limit_value"));
        assertEquals("trace-1", data.get("trace_id"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void skipsThresholdThatWasAlreadyQueued() {
        NotificationThresholdEntity threshold = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        when(notificationDeliveryRepository.existsByDeduplicationKey("THRESHOLD:10:1:2"))
                .thenReturn(true);

        boolean queued = service.sendThresholdNotification(
                threshold, 1L, 1L, 5L, ResourceType.TRAFFIC, 85.0, 100.0, 2L, SENT_AT, "trace-1");

        assertFalse(queued);
        verify(notificationDeliveryRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void enqueuesOwnerNotificationAboutMemberUsingMemberName() {
        NotificationThresholdEntity threshold = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setName("Анна");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        service.sendThresholdNotification(
                threshold, 99L, 1L, 5L, ResourceType.TRAFFIC, 85.0, 100.0, 2L, SENT_AT, "trace-1");

        NotificationDeliveryEntity delivery = capturedDelivery();
        assertEquals(99L, delivery.getRecipientUserId());
        assertEquals("Порог лимита участника", delivery.getTitle());
        assertTrue(delivery.getBody().contains("Анна"));
        assertEquals("1", payloadCodec.decode(delivery.getData()).get("subject_user_id"));
    }

    @Test
    void enqueuesGroupThresholdNotificationWithMinuteFormatting() {
        NotificationThresholdEntity threshold = threshold(
                20L, null, 5L, ResourceType.MINUTES, 80, NotificationScope.GROUP);

        service.sendThresholdNotification(
                threshold, 42L, null, 5L, ResourceType.MINUTES, 100.0, 120.0, 2L, SENT_AT, "trace-1");

        NotificationDeliveryEntity delivery = capturedDelivery();
        assertEquals(42L, delivery.getRecipientUserId());
        assertEquals("Порог общего пакета", delivery.getTitle());
        assertTrue(delivery.getBody().contains("100 мин"));
        assertTrue(delivery.getBody().contains("120 мин"));
        assertFalse(payloadCodec.decode(delivery.getData()).containsKey("subject_user_id"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void enqueuesAnomalyNotificationToOwner() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setName("Анна");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        AnomalyNotification anomaly = new AnomalyNotification(
                99L, 1L, 5L, ResourceType.TRAFFIC, 100.0, 1000.0,
                20.0, true, false, 2L, SENT_AT.minusHours(6), SENT_AT, "trace-1");

        service.sendAnomalyNotification(anomaly);

        NotificationDeliveryEntity delivery = capturedDelivery();
        assertEquals("ANOMALY:5:1:" + SENT_AT.toInstant().toEpochMilli() + ":trace-1",
                delivery.getDeduplicationKey());
        assertEquals(99L, delivery.getRecipientUserId());
        assertEquals(NotificationType.ANOMALY, delivery.getType());
        assertNull(delivery.getThresholdId());
        assertEquals(2L, delivery.getPeriodId());
        assertEquals("Аномальный расход трафика", delivery.getTitle());
        assertTrue(delivery.getBody().contains("Анна"));
        assertTrue(delivery.getBody().contains("20.00 ГБ"));
        assertTrue(delivery.getBody().contains("20.0% личного лимита"));

        Map<String, String> data = payloadCodec.decode(delivery.getData());
        assertEquals("ANOMALY", data.get("notification_type"));
        assertEquals("1", data.get("subject_user_id"));
        assertEquals("20", data.get("window_amount"));
        assertEquals("6", data.get("window_hours"));
        assertEquals("15", data.get("personal_threshold_percent"));
        assertEquals("10", data.get("group_threshold_percent"));
        assertEquals("true", data.get("personal_threshold_breached"));
        assertEquals("false", data.get("group_threshold_breached"));
        assertEquals("trace-1", data.get("trace_id"));
    }

    @Test
    void enqueuesSelfAddressedAnomalyMessageForOwnerConsumer() {
        AnomalyNotification anomaly = new AnomalyNotification(
                99L, 99L, 5L, ResourceType.TRAFFIC, 100.0, 1000.0,
                20.0, true, false, 2L, SENT_AT.minusHours(6), SENT_AT, "trace-1");

        service.sendAnomalyNotification(anomaly);

        NotificationDeliveryEntity delivery = capturedDelivery();
        assertTrue(delivery.getBody().startsWith("Вы израсходовали 20.00 ГБ"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void genericEnqueueAddsTypeGroupAndTraceWhenMissing() {
        boolean queued = service.enqueue(
                NotificationType.MEMBER_LEFT,
                7L,
                5L,
                "MEMBER_LEFT:5:7:1",
                "Заголовок",
                "Текст",
                Map.of("subject_user_id", "7"),
                null,
                null,
                SENT_AT);

        assertTrue(queued);
        NotificationDeliveryEntity delivery = capturedDelivery();
        assertEquals(NotificationType.MEMBER_LEFT, delivery.getType());
        Map<String, String> data = payloadCodec.decode(delivery.getData());
        assertEquals("MEMBER_LEFT", data.get("notification_type"));
        assertEquals("5", data.get("group_id"));
        assertEquals("7", data.get("subject_user_id"));
        assertTrue(data.containsKey("trace_id"));
    }

    private NotificationDeliveryEntity capturedDelivery() {
        ArgumentCaptor<NotificationDeliveryEntity> captor =
                ArgumentCaptor.forClass(NotificationDeliveryEntity.class);
        verify(notificationDeliveryRepository).save(captor.capture());
        return captor.getValue();
    }

    private NotificationThresholdEntity threshold(
            long id,
            Long userId,
            Long groupId,
            ResourceType resourceType,
            int percent,
            NotificationScope scope) {
        NotificationThresholdEntity threshold = new NotificationThresholdEntity();
        threshold.setId(id);
        threshold.setUserId(userId);
        threshold.setGroupId(groupId);
        threshold.setResourceType(resourceType);
        threshold.setThresholdPercent(percent);
        threshold.setScopeType(scope);
        return threshold;
    }
}
