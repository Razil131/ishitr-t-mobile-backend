package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;

@Service
@RequiredArgsConstructor
public class ConsumptionNotificationService {

    private final AnomalyDetectionService anomalyDetectionService;
    private final NotificationThresholdService notificationThresholdService;

    @Transactional
    public void onConsumptionDeducted(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            double deductedAmount,
            long periodId,
            OffsetDateTime now,
            String traceId) {
        anomalyDetectionService.onConsumptionDeducted(
                userId, groupId, resourceType, deductedAmount, periodId, now, traceId);
        notificationThresholdService.evaluateAfterDeduction(
                userId, groupId, resourceType, periodId, now, traceId);
    }
}
