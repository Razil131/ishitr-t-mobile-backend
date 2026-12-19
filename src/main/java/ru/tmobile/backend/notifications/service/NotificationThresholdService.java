package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.entity.NotificationThresholdEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;
import ru.tmobile.backend.notifications.repository.NotificationThresholdRepository;

@Service
@RequiredArgsConstructor
public class NotificationThresholdService {

    private static final double EPSILON = 1e-9;
    private static final int[] DEFAULT_THRESHOLD_PERCENTS = {80, 100};
    private static final Comparator<NotificationThresholdEntity> BY_PERCENT =
            Comparator.comparing(NotificationThresholdEntity::getThresholdPercent,
                    Comparator.nullsLast(Integer::compareTo));

    private final NotificationThresholdRepository notificationThresholdRepository;
    private final NotificationDispatchService notificationDispatchService;
    private final UserLimitRepository userLimitRepository;
    private final UserUsageRepository userUsageRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final NotificationQuotaResolver quotaResolver;

    public void evaluateAfterDeduction(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        evaluate(userId, groupId, resourceType, periodId, sentAt, traceId);
    }

    public void evaluateAfterLimitChange(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        evaluate(userId, groupId, resourceType, periodId, sentAt, traceId);
    }

    private void evaluate(
            Long userId,
            Long groupId,
            ResourceType resourceType,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        List<GroupMemberEntity> members = groupMemberRepository
                .findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE);
        Long ownerId = members.stream()
                .filter(member -> member.getRole() == MemberRole.OWNER)
                .map(GroupMemberEntity::getUserId)
                .findFirst()
                .orElse(null);

        evaluateUserThresholds(userId, groupId, ownerId, resourceType, periodId, sentAt, traceId);
        evaluateGroupThresholds(groupId, members, resourceType, periodId, sentAt, traceId);
    }

    private void evaluateUserThresholds(
            Long userId,
            Long groupId,
            Long ownerId,
            ResourceType resourceType,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        List<NotificationThresholdEntity> thresholds = ensureUserThresholds(userId, resourceType);
        UserLimitEntity userLimit = userLimitRepository
                .findByUserIdAndGroupIdAndResourceType(userId, groupId, resourceType)
                .orElse(null);
        if (userLimit == null || userLimit.getLimitValue() == null || userLimit.getLimitValue() <= 0) {
            return;
        }
        UserUsageEntity usage = userUsageRepository
                .findByUserIdAndGroupIdAndPeriodIdAndResourceType(userId, groupId, periodId, resourceType)
                .orElse(null);
        if (usage == null || usage.getUsedValue() == null) {
            return;
        }

        double used = usage.getUsedValue();
        double limit = userLimit.getLimitValue();
        for (NotificationThresholdEntity threshold : thresholds.stream().sorted(BY_PERCENT).toList()) {
            if (!isReached(used, limit, threshold.getThresholdPercent())) {
                continue;
            }
            notificationDispatchService.sendThresholdNotification(
                    threshold, userId, userId, groupId, resourceType, used, limit, periodId, sentAt, traceId);
            if (ownerId != null && !ownerId.equals(userId)) {
                notificationDispatchService.sendThresholdNotification(
                        threshold, ownerId, userId, groupId, resourceType, used, limit, periodId, sentAt, traceId);
            }
        }
    }

    private void evaluateGroupThresholds(
            Long groupId,
            List<GroupMemberEntity> members,
            ResourceType resourceType,
            long periodId,
            OffsetDateTime sentAt,
            String traceId) {
        if (members.isEmpty()) {
            return;
        }
        List<NotificationThresholdEntity> thresholds = ensureGroupThresholds(groupId, resourceType);
        Double limit = quotaResolver.resolveActiveGroupLimit(groupId, resourceType, sentAt);
        if (limit == null || limit <= 0) {
            return;
        }
        List<UserUsageEntity> usages = userUsageRepository.findAllByGroupIdAndPeriodId(groupId, periodId);
        double used = usages.stream()
                .filter(usage -> usage.getResourceType() == resourceType)
                .mapToDouble(usage -> usage.getUsedValue() == null ? 0d : usage.getUsedValue())
                .sum();

        for (NotificationThresholdEntity threshold : thresholds.stream().sorted(BY_PERCENT).toList()) {
            if (!isReached(used, limit, threshold.getThresholdPercent())) {
                continue;
            }
            for (GroupMemberEntity member : members) {
                notificationDispatchService.sendThresholdNotification(
                        threshold, member.getUserId(), null, groupId, resourceType,
                        used, limit, periodId, sentAt, traceId);
            }
        }
    }

    private List<NotificationThresholdEntity> ensureUserThresholds(Long userId, ResourceType resourceType) {
        List<NotificationThresholdEntity> thresholds = new ArrayList<>(
                notificationThresholdRepository.findAllByUserIdAndResourceTypeAndScopeType(
                        userId, resourceType, NotificationScope.USER));
        addMissingDefaults(thresholds, NotificationScope.USER, userId, null, resourceType);
        return thresholds;
    }

    private List<NotificationThresholdEntity> ensureGroupThresholds(Long groupId, ResourceType resourceType) {
        List<NotificationThresholdEntity> thresholds = new ArrayList<>(
                notificationThresholdRepository.findAllByGroupIdAndResourceTypeAndScopeType(
                        groupId, resourceType, NotificationScope.GROUP));
        addMissingDefaults(thresholds, NotificationScope.GROUP, null, groupId, resourceType);
        return thresholds;
    }

    private void addMissingDefaults(
            List<NotificationThresholdEntity> thresholds,
            NotificationScope scope,
            Long userId,
            Long groupId,
            ResourceType resourceType) {
        Set<Integer> existingPercents = new HashSet<>();
        for (NotificationThresholdEntity threshold : thresholds) {
            if (threshold.getThresholdPercent() != null) {
                existingPercents.add(threshold.getThresholdPercent());
            }
        }
        for (int percent : DEFAULT_THRESHOLD_PERCENTS) {
            if (existingPercents.contains(percent)) {
                continue;
            }
            NotificationThresholdEntity threshold = new NotificationThresholdEntity();
            threshold.setUserId(userId);
            threshold.setGroupId(groupId);
            threshold.setResourceType(resourceType);
            threshold.setThresholdPercent(percent);
            threshold.setScopeType(scope);
            thresholds.add(notificationThresholdRepository.save(threshold));
        }
    }

    private boolean isReached(double used, double limit, Integer thresholdPercent) {
        if (thresholdPercent == null || thresholdPercent <= 0) {
            return false;
        }
        return used + EPSILON >= limit * thresholdPercent / 100.0;
    }

}
