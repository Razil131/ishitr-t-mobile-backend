package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.ConsumptionEventRepository;
import ru.tmobile.backend.groups.analytics.entity.HourlyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.HourlyUsageStatRepository;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.dto.AnomalyNotification;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnomalyDetectionService {

    static final int WINDOW_HOURS = 6;
    static final double PERSONAL_LIMIT_SHARE = 0.15;
    static final double GROUP_LIMIT_SHARE = 0.10;
    private static final double EPSILON = 1e-9;

    private final HourlyUsageStatRepository hourlyUsageStatRepository;
    private final ConsumptionEventRepository consumptionEventRepository;
    private final UserLimitRepository userLimitRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final NotificationDispatchService notificationDispatchService;
    private final VirtualClockService virtualClockService;
    private final NotificationQuotaResolver quotaResolver;

    public void onConsumptionDeducted(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            double amount,
            long periodId,
            OffsetDateTime now,
            String traceId) {
        if (amount <= 0d) {
            return;
        }

        ZoneId zone = virtualClockService.getZone();
        OffsetDateTime currentHour = now.atZoneSameInstant(zone)
                .truncatedTo(ChronoUnit.HOURS)
                .toOffsetDateTime();
        OffsetDateTime windowStart = now.minusHours(WINDOW_HOURS);

        double oldWindowAmount = 0d;
        if (resourceType == ResourceType.TRAFFIC) {
            oldWindowAmount = sumWindow(userId, groupId, windowStart, now);
        }

        accumulateHourlyUsage(userId, groupId, resourceType, amount, periodId, currentHour);
        if (resourceType != ResourceType.TRAFFIC) {
            return;
        }

        GroupMemberEntity owner = groupMemberRepository
                .findByGroupIdAndRoleAndStatus(groupId, GroupMemberEntity.MemberRole.OWNER,
                        GroupMemberEntity.MemberStatus.ACTIVE)
                .orElse(null);
        if (owner == null) {
            log.warn("Cannot detect anomaly without active group owner: group={}", groupId);
            return;
        }

        Double personalLimit = userLimitRepository
                .findByUserIdAndGroupIdAndResourceType(userId, groupId, ResourceType.TRAFFIC)
                .map(UserLimitEntity::getLimitValue)
                .filter(limit -> limit > 0d)
                .orElse(null);
        Double groupTrafficLimit = quotaResolver.resolveActiveGroupLimit(
                groupId, ResourceType.TRAFFIC, now);
        if (personalLimit == null && groupTrafficLimit == null) {
            return;
        }

        double newWindowAmount = oldWindowAmount + amount;
        boolean oldPersonal = isReached(oldWindowAmount, personalLimit, PERSONAL_LIMIT_SHARE);
        boolean oldGroup = isReached(oldWindowAmount, groupTrafficLimit, GROUP_LIMIT_SHARE);
        boolean newPersonal = isReached(newWindowAmount, personalLimit, PERSONAL_LIMIT_SHARE);
        boolean newGroup = isReached(newWindowAmount, groupTrafficLimit, GROUP_LIMIT_SHARE);

        if (!oldPersonal && !oldGroup && (newPersonal || newGroup)) {
            notificationDispatchService.sendAnomalyNotification(new AnomalyNotification(
                    owner.getUserId(),
                    userId,
                    groupId,
                    resourceType,
                    personalLimit,
                    groupTrafficLimit,
                    newWindowAmount,
                    newPersonal,
                    newGroup,
                    periodId,
                    windowStart,
                    now,
                    traceId));
            log.info("Anomaly detected [trace_id={}]: group={}, user={}, period={}, windowAmount={}, personalLimit={}, groupLimit={}",
                    traceId, groupId, userId, periodId, newWindowAmount, personalLimit, groupTrafficLimit);
        }
    }

    private void accumulateHourlyUsage(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            double amount,
            long periodId,
            OffsetDateTime hourStart) {
        HourlyUsageStatEntity stat = hourlyUsageStatRepository
                .findByUserIdAndGroupIdAndResourceTypeAndHourStart(
                        userId, groupId, resourceType, hourStart)
                .orElse(null);
        if (stat == null) {
            stat = new HourlyUsageStatEntity();
            stat.setUserId(userId);
            stat.setGroupId(groupId);
            stat.setPeriodId(periodId);
            stat.setResourceType(resourceType);
            stat.setHourStart(hourStart);
            stat.setAmount(amount);
        } else {
            stat.setAmount(stat.getAmount() + amount);
        }
        hourlyUsageStatRepository.save(stat);
    }

    private double sumWindow(
            Long userId,
            Long groupId,
            OffsetDateTime windowStart,
            OffsetDateTime windowEnd) {
        Double sum = consumptionEventRepository.sumDeductedAmountInWindow(
            userId, groupId, ResourceType.TRAFFIC, windowStart, windowEnd);
        return sum == null ? 0d : sum;
    }

    private boolean isReached(double amount, Double limit, double share) {
        return limit != null && amount + EPSILON >= limit * share;
    }
}
