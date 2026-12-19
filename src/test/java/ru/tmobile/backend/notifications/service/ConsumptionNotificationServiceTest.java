package ru.tmobile.backend.notifications.service;

import static org.mockito.Mockito.inOrder;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;

@ExtendWith(MockitoExtension.class)
class ConsumptionNotificationServiceTest {

    @Mock AnomalyDetectionService anomalyDetectionService;
    @Mock NotificationThresholdService notificationThresholdService;

    @InjectMocks ConsumptionNotificationService service;

    @Test
    void runsAnomalyDetectionAndThresholdChecksAfterDeduction() {
        OffsetDateTime now = OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

        service.onConsumptionDeducted(1L, 5L, ResourceType.TRAFFIC, 20.0, 2L, now, "trace-1");

        InOrder order = inOrder(anomalyDetectionService, notificationThresholdService);
        order.verify(anomalyDetectionService).onConsumptionDeducted(
            1L, 5L, ResourceType.TRAFFIC, 20.0, 2L, now, "trace-1");
        order.verify(notificationThresholdService).evaluateAfterDeduction(
            1L, 5L, ResourceType.TRAFFIC, 2L, now, "trace-1");
    }
}
