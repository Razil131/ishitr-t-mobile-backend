package ru.tmobile.backend.notifications.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.notifications.dto.PushNotification;
import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationDeliveryStatus;
import ru.tmobile.backend.notifications.entity.enums.NotificationType;
import ru.tmobile.backend.notifications.push.PushDeliveryException;
import ru.tmobile.backend.notifications.push.PushNotificationSender;
import ru.tmobile.backend.notifications.repository.NotificationDeliveryRepository;

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryWorkerTest {

    @Mock NotificationDeliveryQueue queue;
    @Mock NotificationDeliveryRepository repository;
    @Mock PushNotificationSender sender;
    @Mock NotificationPayloadCodec codec;

    NotificationDeliveryWorker worker;

    @BeforeEach
    void setUp() {
        worker = new NotificationDeliveryWorker(queue, repository, sender, codec);
    }

    @Test
    void deliversClaimedNotificationAndMarksItSent() {
        NotificationDeliveryEntity delivery = delivery(NotificationDeliveryStatus.PROCESSING);
        when(repository.findById(1L)).thenReturn(Optional.of(delivery));
        when(codec.decode(delivery.getData())).thenReturn(Map.of("trace_id", "trace-1"));

        worker.deliver(1L);

        ArgumentCaptor<PushNotification> captor = ArgumentCaptor.forClass(PushNotification.class);
        verify(sender).send(captor.capture());
        PushNotification notification = captor.getValue();
        assertEquals(7L, notification.recipientUserId());
        assertEquals("Заголовок", notification.title());
        assertEquals("Текст", notification.body());
        assertEquals("trace-1", notification.data().get("trace_id"));
        verify(queue).markSent(eq(1L), any(OffsetDateTime.class));
        verify(queue, never()).markFailed(any(), anyString(), any(), any(), any());
    }

    @Test
    void failedDeliveryIsReturnedToQueueForRetry() {
        NotificationDeliveryEntity delivery = delivery(NotificationDeliveryStatus.PROCESSING);
        delivery.setAttempts(1);
        when(repository.findById(1L)).thenReturn(Optional.of(delivery));
        when(codec.decode(delivery.getData())).thenReturn(Map.of("trace_id", "trace-1"));
        doThrow(new PushDeliveryException("FCM unavailable")).when(sender).send(any(PushNotification.class));

        worker.deliver(1L);

        verify(queue, never()).markSent(any(), any());
        verify(queue).markFailed(
                eq(1L),
                contains("FCM unavailable"),
                any(OffsetDateTime.class),
                eq(Duration.ofMillis(1000)),
                eq(Duration.ofMillis(300000)));
    }

    @Test
    void ignoresDeliveryThatIsNotClaimedForProcessing() {
        NotificationDeliveryEntity delivery = delivery(NotificationDeliveryStatus.SENT);
        when(repository.findById(1L)).thenReturn(Optional.of(delivery));

        worker.deliver(1L);

        verifyNoInteractions(sender, codec);
        verify(queue, never()).markSent(any(), any());
    }

    @Test
    void deliverDueClaimsBatchAndProcessesEachDelivery() {
        NotificationDeliveryEntity delivery = delivery(NotificationDeliveryStatus.PROCESSING);
        when(queue.claimDue(eq(20), any(OffsetDateTime.class), eq(Duration.ofSeconds(300))))
                .thenReturn(List.of(1L));
        when(repository.findById(1L)).thenReturn(Optional.of(delivery));
        when(codec.decode(delivery.getData())).thenReturn(Map.of("trace_id", "trace-1"));

        worker.deliverDue();

        verify(queue).claimDue(eq(20), any(OffsetDateTime.class), eq(Duration.ofSeconds(300)));
        verify(sender).send(any(PushNotification.class));
        verify(queue).markSent(eq(1L), any(OffsetDateTime.class));
    }

    private NotificationDeliveryEntity delivery(NotificationDeliveryStatus status) {
        NotificationDeliveryEntity delivery = new NotificationDeliveryEntity();
        delivery.setId(1L);
        delivery.setRecipientUserId(7L);
        delivery.setGroupId(5L);
        delivery.setType(NotificationType.ANOMALY);
        delivery.setStatus(status);
        delivery.setAttempts(1);
        delivery.setTitle("Заголовок");
        delivery.setBody("Текст");
        delivery.setData("{\"trace_id\":\"trace-1\"}");
        delivery.setCreatedAt(OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC));
        delivery.setNextAttemptAt(delivery.getCreatedAt());
        return delivery;
    }

    private static void assertEquals(Object expected, Object actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }
}
