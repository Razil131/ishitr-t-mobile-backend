package ru.tmobile.backend.notifications.dto;

import java.time.OffsetDateTime;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;

public record AnomalyNotification(
        long ownerUserId,
        long subjectUserId,
        long groupId,
        ResourceType resourceType,
        Double personalLimit,
        Double groupTrafficLimit,
        double windowAmount,
        boolean personalThresholdBreached,
        boolean groupThresholdBreached,
        long periodId,
        OffsetDateTime windowStart,
        OffsetDateTime windowEnd,
        String traceId) {
}
