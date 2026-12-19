package ru.tmobile.backend.groups.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.service.GroupAuditService;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.billing.service.BillingPeriodService;
import ru.tmobile.backend.groups.dto.PackageInfo;
import ru.tmobile.backend.groups.dto.SubscriptionInfo;
import ru.tmobile.backend.groups.dto.SubscriptionResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.service.DomainNotificationService;
import ru.tmobile.backend.notifications.service.NotificationThresholdService;
import ru.tmobile.backend.shared.trace.TraceContext;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@Service
@RequiredArgsConstructor
public class SubscriptionService {
    private static final double EPSILON = 1e-9;

    private final FamilyGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupSubscriptionRepository subscriptionRepository;
    private final GroupPackageBalanceRepository balanceRepository;
    private final ServicePackageRepository packageRepository;
    private final UserUsageRepository usageRepository;
    private final UserLimitRepository limitRepository;
    private final GroupAuditService auditService;
    private final VirtualClockService virtualClock;
    private final NotificationThresholdService notificationThresholdService;
    private final DomainNotificationService domainNotificationService;

    public SubscriptionResponse getSubscription(Long groupId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        requireReadAccess(group, callerId);

        OffsetDateTime now = currentTime();
        GroupSubscriptionEntity subscription = activeSubscription(groupId, now);
        ServicePackageEntity pkg = requirePackage(subscription.getPackageId());
        return toResponse(groupId, subscription, pkg);
    }

    @Transactional
    public SubscriptionResponse changePackage(Long groupId, Long packageId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        requireOwner(group, callerId);

        ServicePackageEntity newPackage = requirePackage(packageId);
        OffsetDateTime now = currentTime();
        GroupSubscriptionEntity subscription = activeSubscription(groupId, now);
        if (subscription.getPackageId().equals(packageId)) {
            throw new BusinessRuleViolationException(
                "PACKAGE_ALREADY_ACTIVE",
                "Tariff " + packageId + " is already active for group " + groupId,
                HttpStatus.CONFLICT
            );
        }

        Long previousPackageId = subscription.getPackageId();
        ServicePackageEntity previousPackage = packageRepository.findById(previousPackageId).orElse(null);

        subscription.setPackageId(packageId);
        subscriptionRepository.save(subscription);

        updateBalance(groupId, newPackage, now);
        List<CapLimitResult> changedLimits = capMemberLimits(groupId, newPackage, now);
        notifyLimitChanges(groupId, changedLimits, now);

        auditService.save(auditService.log(groupId, callerId, null, ActionType.PACKAGE_CHANGED, now,
            Map.of(
                "old_package_id", previousPackageId,
                "old_package_name", previousPackage != null && previousPackage.getName() != null
                    ? previousPackage.getName() : "",
                "new_package_id", newPackage.getId(),
                "new_package_name", newPackage.getName() != null ? newPackage.getName() : ""
            )));

        return toResponse(groupId, subscription, newPackage);
    }

    private void updateBalance(Long groupId, ServicePackageEntity newPackage, OffsetDateTime now) {
        long periodId = BillingPeriodService.periodId(now, virtualClock.getZone());
        List<UserUsageEntity> usages = usageRepository.findAllByGroupIdAndPeriodId(groupId, periodId);
        double usedTraffic = usedValue(usages, ResourceType.TRAFFIC);
        double usedMinutes = usedValue(usages, ResourceType.MINUTES);

        GroupPackageBalanceEntity balance = balanceRepository
            .findByGroupIdAndPeriodIdForUpdate(groupId, periodId)
            .orElseGet(() -> {
                GroupPackageBalanceEntity created = new GroupPackageBalanceEntity();
                created.setGroupId(groupId);
                created.setPeriodId(periodId);
                return created;
            });

        balance.setRemainingTraffic(Math.max(0d, newPackage.getTotalTraffic() - usedTraffic));
        balance.setRemainingMinutes(Math.max(0L, newPackage.getTotalMinutes() - Math.round(usedMinutes)));
        balanceRepository.save(balance);
    }

    private List<CapLimitResult> capMemberLimits(
            Long groupId, ServicePackageEntity newPackage, OffsetDateTime now) {
        Set<Long> activeUserIds = memberRepository.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE)
            .stream()
            .map(GroupMemberEntity::getUserId)
            .collect(Collectors.toSet());
        if (activeUserIds.isEmpty()) {
            return List.of();
        }

        long periodId = BillingPeriodService.periodId(now, virtualClock.getZone());
        Map<String, Double> usedByKey = usageRepository.findAllByGroupIdAndPeriodId(groupId, periodId)
            .stream()
            .collect(Collectors.toMap(
                usage -> key(usage.getUserId(), usage.getResourceType()),
                UserUsageEntity::getUsedValue,
                Double::sum));

        List<CapLimitResult> updated = new ArrayList<>();
        for (UserLimitEntity limit : limitRepository.findAllByGroupId(groupId)) {
            if (!activeUserIds.contains(limit.getUserId())) {
                continue;
            }
            double used = usedByKey.getOrDefault(key(limit.getUserId(), limit.getResourceType()), 0d);
            capLimit(limit, newPackage, used);
            updated.add(new CapLimitResult(limit, used));
        }
        if (!updated.isEmpty()) {
            limitRepository.saveAll(updated.stream().map(CapLimitResult::limit).toList());
        }
        return updated;
    }

    private void capLimit(UserLimitEntity limit, ServicePackageEntity newPackage, double used) {
        double newTotal = limit.getResourceType() == ResourceType.TRAFFIC
            ? newPackage.getTotalTraffic()
            : newPackage.getTotalMinutes().doubleValue();

        if (limit.getLimitValue() > newTotal) {
            limit.setLimitValue(newTotal);
        }
        limit.setIsBlocked(limit.getLimitValue() < used - EPSILON);
    }

    private void notifyLimitChanges(
            Long groupId, List<CapLimitResult> changedLimits, OffsetDateTime now) {
        if (changedLimits.isEmpty()) {
            return;
        }
        long periodId = BillingPeriodService.periodId(now, virtualClock.getZone());
        String traceId = TraceContext.currentTraceId();
        for (CapLimitResult result : changedLimits) {
            UserLimitEntity limit = result.limit();
            notificationThresholdService.evaluateAfterLimitChange(
                    limit.getUserId(),
                    groupId,
                    limit.getResourceType(),
                    periodId,
                    now,
                    traceId);
            if (Boolean.TRUE.equals(limit.getIsBlocked())) {
                domainNotificationService.notifyLimitExceeded(
                        groupId,
                        limit.getUserId(),
                        limit.getResourceType(),
                        result.usedValue(),
                        limit.getLimitValue(),
                        now);
            }
        }
    }

    private double usedValue(List<UserUsageEntity> usages, ResourceType type) {
        return usages.stream()
            .filter(usage -> usage.getResourceType() == type)
            .mapToDouble(UserUsageEntity::getUsedValue)
            .sum();
    }

    private FamilyGroupEntity requireActiveGroup(Long groupId) {
        FamilyGroupEntity group = groupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));
        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
        }
        return group;
    }

    private GroupSubscriptionEntity activeSubscription(Long groupId, OffsetDateTime now) {
        return subscriptionRepository.findActiveByGroupId(groupId, now)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "PACKAGE_NOT_FOUND", "Group has no active tariff: " + groupId, HttpStatus.NOT_FOUND));
    }

    private ServicePackageEntity requirePackage(Long packageId) {
        return packageRepository.findById(packageId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "PACKAGE_NOT_FOUND", "Tariff not found: " + packageId, HttpStatus.NOT_FOUND));
    }

    private void requireReadAccess(FamilyGroupEntity group, Long callerId) {
        if (isAdminContract()) {
            return;
        }
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        boolean isMember = memberRepository
            .findByGroupIdAndUserIdAndStatus(group.getId(), callerId, MemberStatus.ACTIVE)
            .isPresent();
        if (!isMember) {
            throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
        }
    }

    private void requireOwner(FamilyGroupEntity group, Long callerId) {
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        if (!group.getOwnerId().equals(callerId)) {
            throw new AuthorizationException("NOT_GROUP_OWNER", "Only group owner can change the tariff");
        }
    }

    private SubscriptionResponse toResponse(Long groupId, GroupSubscriptionEntity subscription,
                                            ServicePackageEntity pkg) {
        PackageInfo currentPackage = new PackageInfo(
            pkg.getId(),
            pkg.getName(),
            pkg.getTotalTraffic(),
            pkg.getTotalMinutes(),
            subscription.getPeriodStart(),
            subscription.getPeriodEnd());
        return new SubscriptionResponse(groupId, new SubscriptionInfo(
            groupId, currentPackage, subscription.getPeriodStart(), subscription.getPeriodEnd()));
    }

    private boolean isAdminContract() {
        String role = AuthContext.getRole();
        return role != null && !"USER".equalsIgnoreCase(role);
    }

    private OffsetDateTime currentTime() {
        ZoneId zone = virtualClock.getZone();
        return virtualClock.instant().atZone(zone).toOffsetDateTime();
    }

    private static String key(Long userId, ResourceType type) {
        return userId + ":" + type.name();
    }

    private record CapLimitResult(UserLimitEntity limit, double usedValue) {}
}
