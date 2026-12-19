package ru.tmobile.backend.groups.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.service.GroupAuditService;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.billing.service.BillingPeriodService;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsRequest;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsResponse;
import ru.tmobile.backend.groups.dto.LimitUpdateItem;
import ru.tmobile.backend.groups.dto.MemberLimitResult;
import ru.tmobile.backend.groups.dto.SetLimitRequest;
import ru.tmobile.backend.groups.dto.UserLimitDetail;
import ru.tmobile.backend.groups.dto.UserLimitResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.service.DomainNotificationService;
import ru.tmobile.backend.notifications.service.NotificationThresholdService;
import ru.tmobile.backend.shared.trace.TraceContext;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@Service
@RequiredArgsConstructor
public class UserLimitService {
    private final UserLimitRepository userLimitRepository;
    private final UserUsageRepository userUsageRepository;
    private final GroupSubscriptionRepository groupSubscriptionRepository;
    private final ServicePackageRepository servicePackageRepository;
    private final FamilyGroupRepository familyGroupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final VirtualClockService virtualClock;
    private final GroupAuditService auditService;
    private final NotificationThresholdService notificationThresholdService;
    private final DomainNotificationService domainNotificationService;

    @Transactional
    public void createInitialLimits(Long groupId, List<GroupMemberEntity> members,
                                    double totalTraffic, double totalMinutes) {
        List<UserLimitEntity> limits = new ArrayList<>();
        for (GroupMemberEntity member : members) {
            limits.add(initialLimit(member.getUserId(), groupId, ResourceType.TRAFFIC, totalTraffic));
            limits.add(initialLimit(member.getUserId(), groupId, ResourceType.MINUTES, totalMinutes));
        }
        if (!limits.isEmpty()) {
            userLimitRepository.saveAll(limits);
        }
    }

    private UserLimitEntity initialLimit(Long userId, Long groupId, ResourceType type, double totalValue) {
        UserLimitEntity limit = new UserLimitEntity();
        limit.setUserId(userId);
        limit.setGroupId(groupId);
        limit.setResourceType(type);
        limit.setLimitValue(totalValue);
        limit.setIsBlocked(false);
        return limit;
    }

    @Transactional
    public UserLimitResponse setMemberLimit(Long groupId, Long userId,
                            String resourceType, Double limitValue, Long callerId) {
        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException("GROUP_NOT_FOUND", "Group not found", HttpStatus.NOT_FOUND));
        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException("GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
        }
        validateOwnerAccess(group, callerId);

        ResourceType type;
        try {
            type = ResourceType.valueOf(resourceType);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleViolationException("INVALID_RESOURCE_TYPE", "Allowed: TRAFFIC, MINUTES", HttpStatus.BAD_REQUEST);
        }

        groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException("MEMBER_NOT_ACTIVE", "Target member is not active", HttpStatus.CONFLICT));

        ZoneId zone = virtualClock.getZone();
        OffsetDateTime now = virtualClock.instant().atZone(zone).toOffsetDateTime();
        double totalValue = groupSubscriptionRepository.findActiveByGroupId(groupId, now)
            .flatMap(sub -> servicePackageRepository.findById(sub.getPackageId()))
            .map(pkg -> type == ResourceType.TRAFFIC ? pkg.getTotalTraffic() : pkg.getTotalMinutes().doubleValue())
            .orElse(0d);

        double minAllowed = totalValue * 0.05;
        double maxAllowed = totalValue;
        if (limitValue == null || limitValue < minAllowed - 1e-9 || limitValue > maxAllowed + 1e-9) {
            throw new BusinessRuleViolationException("INVALID_LIMIT_VALUE", "limit_value must be in [5%, 100%] of package total", HttpStatus.BAD_REQUEST);
        }

        long periodId = BillingPeriodService.periodId(now, zone);
        double used = userUsageRepository
            .findByUserIdAndGroupIdAndPeriodIdAndResourceType(userId, groupId, periodId, type)
            .map(UserUsageEntity::getUsedValue)
            .orElse(0d);

        UserLimitEntity limit = userLimitRepository
            .findByUserIdAndGroupIdAndResourceType(userId, groupId, type)
            .orElseGet(() -> {
                UserLimitEntity n = new UserLimitEntity();
                n.setUserId(userId);
                n.setGroupId(groupId);
                n.setResourceType(type);
                return n;
            });

        limit.setLimitValue(limitValue);
        boolean blocked = limitValue < used - 1e-9;
        limit.setIsBlocked(blocked);
        userLimitRepository.save(limit);

        Map<String, Object> details = Map.of(
            "target_user_id", userId,
            "resource_type", type.name(),
            "limit_value", limitValue
        );
        auditService.save(auditService.log(groupId, callerId, userId, ActionType.LIMIT_CHANGED, now, details));

        notificationThresholdService.evaluateAfterLimitChange(
                userId, groupId, type, periodId, now, TraceContext.currentTraceId());
        if (blocked) {
            domainNotificationService.notifyLimitExceeded(
                    groupId, userId, type, used, limitValue, now);
        }

        String status = blocked ? "BLOCKED"
            : (Double.compare(limitValue, maxAllowed) == 0 ? "NOT_SET" : "ACTIVE");

        return new UserLimitResponse(userId, groupId, type.name(), limitValue, used, status, minAllowed, maxAllowed);
    }

    @Transactional
    public void invalidateMemberLimits(Long groupId, Long userId) {
        List<UserLimitEntity> limits = new ArrayList<>();
        for (ResourceType type : ResourceType.values()) {
            userLimitRepository.findByUserIdAndGroupIdAndResourceType(userId, groupId, type)
                .ifPresent(limits::add);
        }
        for (UserLimitEntity limit : limits) {
            limit.setLimitValue(0.0);
            limit.setIsBlocked(true);
        }
        if (!limits.isEmpty()) {
            userLimitRepository.saveAll(limits);
        }
    }

    @Transactional
    public BatchUpdateLimitsResponse batchSetMemberLimits(Long groupId, 
            BatchUpdateLimitsRequest request, Long callerId) {
        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found", HttpStatus.NOT_FOUND
            ));
        
        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
        }

        validateOwnerAccess(group, callerId);

        if (request.updates() == null || request.updates().isEmpty()) {
            throw new BusinessRuleViolationException(
                "EMPTY_UPDATES", "updates must not be empty", HttpStatus.BAD_REQUEST);
        }

        ZoneId zone = virtualClock.getZone();
        OffsetDateTime now = virtualClock.instant().atZone(zone).toOffsetDateTime();
        long periodId = BillingPeriodService.periodId(now, zone);

        PackageTotals totals = groupSubscriptionRepository.findActiveByGroupId(groupId, now)
            .flatMap(sub -> servicePackageRepository.findById(sub.getPackageId()))
            .map(pkg -> new PackageTotals(pkg.getTotalTraffic(), pkg.getTotalMinutes().doubleValue()))
            .orElse(new PackageTotals(0d, 0d));
        
        List<MemberLimitResult> results = new ArrayList<>();

        for (LimitUpdateItem item : request.updates()) {
            Long userId = item.userId();
            boolean memberActive = groupMemberRepository
                .findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE).isPresent();
            
            for (SetLimitRequest change : item.limits()) {
                if (!memberActive) {
                    results.add(new MemberLimitResult(userId, change.resourceType(), "REJECTED", "MEMBER_NOT_ACTIVE", null));
                    continue;
                }

                ResourceType type;

                try {
                    type = ResourceType.valueOf(change.resourceType());
                } catch (IllegalArgumentException | NullPointerException e) {
                    results.add(new MemberLimitResult(userId, change.resourceType(), "REJECTED", "INVALID_RESOURCE_TYPE", null));
                    continue;
                }

                double totalValue = type == ResourceType.TRAFFIC ? totals.traffic() : totals.minutes();
                double min = totalValue * 0.05;
                double max = totalValue;
                Double lv = change.limitValue();
                if (lv == null || lv < min - 1e-9 || lv > max + 1e-9) {
                    results.add(new MemberLimitResult(userId, type.name(), "REJECTED", "INVALID_LIMIT_VALUE", null));
                    continue;
                }

                double used = userUsageRepository
                    .findByUserIdAndGroupIdAndPeriodIdAndResourceType(userId, groupId, periodId, type)
                    .map(UserUsageEntity::getUsedValue)
                    .orElse(0d);
                UserLimitEntity limit = userLimitRepository
                    .findByUserIdAndGroupIdAndResourceType(userId, groupId, type)
                    .orElseGet(() -> {
                        UserLimitEntity n = new UserLimitEntity();
                        n.setUserId(userId);
                        n.setGroupId(groupId);
                        n.setResourceType(type);
                        return n;
                    });
                limit.setLimitValue(lv);
                boolean blocked = lv < used - 1e-9;
                limit.setIsBlocked(blocked);
                userLimitRepository.save(limit);

                Map<String, Object> details = Map.of(
                    "target_user_id", userId,
                    "resource_type", type.name(),
                    "limit_value", lv
                );
                auditService.save(auditService.log(
                    groupId, callerId, userId, ActionType.LIMIT_CHANGED, now, details));

                notificationThresholdService.evaluateAfterLimitChange(
                        userId, groupId, type, periodId, now, TraceContext.currentTraceId());
                if (blocked) {
                    domainNotificationService.notifyLimitExceeded(
                            groupId, userId, type, used, lv, now);
                }

                String status = blocked ? "BLOCKED" : (Double.compare(lv, max) == 0 ? "NOT_SET" : "ACTIVE");

                UserLimitDetail detail = new UserLimitDetail(type.name(), lv, used, status);
                results.add(new MemberLimitResult(userId, type.name(), "APPLIED", null, detail));
            }
        }
        return new BatchUpdateLimitsResponse(groupId, results);
    }

    private record PackageTotals(double traffic, double minutes) {}

    private void validateOwnerAccess(FamilyGroupEntity group, Long callerId) {
        if (!group.getOwnerId().equals(callerId)) {
            throw new BusinessRuleViolationException("FORBIDDEN", "Only group owner can perform this action", HttpStatus.FORBIDDEN);
        }
    }
}
