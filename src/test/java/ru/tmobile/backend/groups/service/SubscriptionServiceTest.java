package ru.tmobile.backend.groups.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import ru.tmobile.backend.audit.entity.AuditLogEntity;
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
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {
    @Mock FamilyGroupRepository groupRepo;
    @Mock GroupMemberRepository memberRepo;
    @Mock GroupSubscriptionRepository subscriptionRepo;
    @Mock GroupPackageBalanceRepository balanceRepo;
    @Mock ServicePackageRepository packageRepo;
    @Mock UserUsageRepository usageRepo;
    @Mock UserLimitRepository limitRepo;
    @Mock GroupAuditService auditService;
    @Mock VirtualClockService clock;
    @Mock NotificationThresholdService notificationThresholdService;
    @Mock DomainNotificationService domainNotificationService;

    SubscriptionService svc;
    OffsetDateTime now;
    Instant nowInstant;

    @BeforeEach
    void setUp() {
        svc = new SubscriptionService(groupRepo, memberRepo, subscriptionRepo, balanceRepo, packageRepo,
            usageRepo, limitRepo, auditService, clock,
            notificationThresholdService, domainNotificationService);
        lenient().when(clock.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));
        now = OffsetDateTime.of(2026, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);
        nowInstant = now.toInstant();
        lenient().when(clock.instant()).thenReturn(nowInstant);
    }

    @AfterEach
    void cleanAuthContext() {
        AuthContext.clear();
    }

    private FamilyGroupEntity activeGroup(Long groupId, Long ownerId) {
        FamilyGroupEntity group = new FamilyGroupEntity();
        group.setId(groupId);
        group.setOwnerId(ownerId);
        group.setStatus(GroupStatus.ACTIVE);
        group.setCreatedAt(now.minusMonths(1));
        return group;
    }

    private GroupMemberEntity activeMember(Long groupId, Long userId) {
        GroupMemberEntity member = new GroupMemberEntity();
        member.setGroupId(groupId);
        member.setUserId(userId);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(now.minusMonths(1));
        return member;
    }

    private ServicePackageEntity pkg(Long id, String name, double traffic, long minutes) {
        ServicePackageEntity entity = new ServicePackageEntity();
        entity.setId(id);
        entity.setName(name);
        entity.setTotalTraffic(traffic);
        entity.setTotalMinutes(minutes);
        return entity;
    }

    private GroupSubscriptionEntity subscription(Long groupId, Long packageId) {
        GroupSubscriptionEntity subscription = new GroupSubscriptionEntity();
        subscription.setId(7L);
        subscription.setGroupId(groupId);
        subscription.setPackageId(packageId);
        subscription.setPeriodStart(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        subscription.setPeriodEnd(OffsetDateTime.of(2026, 1, 31, 23, 59, 59, 0, ZoneOffset.UTC));
        return subscription;
    }

    private UserUsageEntity usage(Long userId, Long groupId, ResourceType type, double used) {
        UserUsageEntity entity = new UserUsageEntity();
        entity.setUserId(userId);
        entity.setGroupId(groupId);
        entity.setResourceType(type);
        entity.setPeriodId(1L);
        entity.setUsedValue(used);
        return entity;
    }

    private UserLimitEntity limit(Long userId, Long groupId, ResourceType type, double value, boolean blocked) {
        UserLimitEntity entity = new UserLimitEntity();
        entity.setUserId(userId);
        entity.setGroupId(groupId);
        entity.setResourceType(type);
        entity.setLimitValue(value);
        entity.setIsBlocked(blocked);
        return entity;
    }

    @Test
    void getSubscriptionReturnsCurrentPackageAndPeriodBounds() {
        Long groupId = 1L;
        ServicePackageEntity current = pkg(100L, "Family", 63.31, 455L);
        GroupSubscriptionEntity subscription = subscription(groupId, 100L);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(activeMember(groupId, 2L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any())).thenReturn(Optional.of(subscription));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(current));

        SubscriptionResponse response = svc.getSubscription(groupId, 2L);

        assertEquals(groupId, response.groupId());
        assertEquals(groupId, response.subscription().groupId());
        assertEquals(100L, response.subscription().currentPackage().packageId());
        assertEquals("Family", response.subscription().currentPackage().name());
        assertEquals(63.31, response.subscription().currentPackage().totalTrafficGb());
        assertEquals(455L, response.subscription().currentPackage().totalMinutes());
        assertEquals(subscription.getPeriodStart(), response.subscription().periodStart());
        assertEquals(subscription.getPeriodEnd(), response.subscription().periodEnd());
        assertEquals(subscription.getPeriodStart(), response.subscription().currentPackage().periodStart());
        assertEquals(subscription.getPeriodEnd(), response.subscription().currentPackage().periodEnd());
    }

    @Test
    void getSubscriptionIsAvailableToAdminWithoutMembership() {
        AuthContext.set(new AuthContext.UserContext(9L, "ADMIN"));
        when(groupRepo.findById(1L)).thenReturn(Optional.of(activeGroup(1L, 1L)));
        when(subscriptionRepo.findActiveByGroupId(eq(1L), any()))
            .thenReturn(Optional.of(subscription(1L, 100L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 10d, 100L)));

        SubscriptionResponse response = svc.getSubscription(1L, 9L);

        assertEquals(100L, response.subscription().currentPackage().packageId());
        verify(memberRepo, never()).findByGroupIdAndUserIdAndStatus(anyLong(), anyLong(), any());
    }

    @Test
    void getSubscriptionRejectsNonMember() {
        when(groupRepo.findById(1L)).thenReturn(Optional.of(activeGroup(1L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        AuthorizationException ex = assertThrows(AuthorizationException.class,
            () -> svc.getSubscription(1L, 2L));

        assertEquals("FORBIDDEN", ex.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getHttpStatus());
        verify(subscriptionRepo, never()).findActiveByGroupId(any(), any());
    }

    @Test
    void getSubscriptionRequiresAuthenticatedCaller() {
        when(groupRepo.findById(1L)).thenReturn(Optional.of(activeGroup(1L, 1L)));

        AuthenticationException ex = assertThrows(AuthenticationException.class,
            () -> svc.getSubscription(1L, null));

        assertEquals("UNAUTHENTICATED", ex.getErrorCode());
    }

    @Test
    void getSubscriptionRejectsUnknownGroup() {
        when(groupRepo.findById(99L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.getSubscription(99L, 2L));

        assertEquals("GROUP_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }

    @Test
    void getSubscriptionRejectsDisbandedGroup() {
        FamilyGroupEntity group = activeGroup(1L, 1L);
        group.setStatus(GroupStatus.DISBANDED);
        when(groupRepo.findById(1L)).thenReturn(Optional.of(group));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.getSubscription(1L, 1L));

        assertEquals("GROUP_DISBANDED", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
    }

    @Test
    void getSubscriptionRejectsGroupWithoutActivePeriod() {
        when(groupRepo.findById(1L)).thenReturn(Optional.of(activeGroup(1L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(1L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(activeMember(1L, 1L)));
        when(subscriptionRepo.findActiveByGroupId(eq(1L), any())).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.getSubscription(1L, 1L));

        assertEquals("PACKAGE_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }

    @Test
    void changePackageAppliesImmediatelyAndRecalculatesBalanceAndLimits() {
        Long groupId = 1L;
        GroupSubscriptionEntity subscription = subscription(groupId, 100L);
        GroupPackageBalanceEntity balance = new GroupPackageBalanceEntity();
        balance.setGroupId(groupId);
        balance.setPeriodId(1L);
        balance.setRemainingTraffic(80d);
        balance.setRemainingMinutes(400L);

        UserLimitEntity ownerTraffic = limit(1L, groupId, ResourceType.TRAFFIC, 100d, false);
        UserLimitEntity ownerMinutes = limit(1L, groupId, ResourceType.MINUTES, 500d, false);
        UserLimitEntity memberTraffic = limit(2L, groupId, ResourceType.TRAFFIC, 40d, false);
        UserLimitEntity memberMinutes = limit(2L, groupId, ResourceType.MINUTES, 500d, false);

        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(200L)).thenReturn(Optional.of(pkg(200L, "Max", 50d, 300L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any())).thenReturn(Optional.of(subscription));
        when(usageRepo.findAllByGroupIdAndPeriodId(groupId, 1L)).thenReturn(List.of(
            usage(1L, groupId, ResourceType.TRAFFIC, 10d),
            usage(1L, groupId, ResourceType.MINUTES, 50d),
            usage(2L, groupId, ResourceType.TRAFFIC, 20d),
            usage(2L, groupId, ResourceType.MINUTES, 50d)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(groupId, 1L)).thenReturn(Optional.of(balance));
        when(balanceRepo.save(any(GroupPackageBalanceEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(memberRepo.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE)).thenReturn(List.of(
            activeMember(groupId, 1L), activeMember(groupId, 2L)));
        when(limitRepo.findAllByGroupId(groupId)).thenReturn(List.of(
            ownerTraffic, ownerMinutes, memberTraffic, memberMinutes));
        when(limitRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(auditService.log(any(), any(), any(), any(), any(), any())).thenReturn(new AuditLogEntity());

        SubscriptionResponse response = svc.changePackage(groupId, 200L, 1L);

        assertEquals(200L, response.subscription().currentPackage().packageId());
        assertEquals("Max", response.subscription().currentPackage().name());
        assertEquals(50d, response.subscription().currentPackage().totalTrafficGb());
        assertEquals(300L, response.subscription().currentPackage().totalMinutes());
        assertEquals(subscription.getPeriodStart(), response.subscription().periodStart());
        assertEquals(subscription.getPeriodEnd(), response.subscription().periodEnd());

        assertEquals(200L, subscription.getPackageId());
        verify(subscriptionRepo).save(subscription);

        assertEquals(20d, balance.getRemainingTraffic());
        assertEquals(200L, balance.getRemainingMinutes());
        verify(balanceRepo).save(balance);

        assertEquals(50d, ownerTraffic.getLimitValue());
        assertEquals(300d, ownerMinutes.getLimitValue());
        assertEquals(40d, memberTraffic.getLimitValue());
        assertEquals(300d, memberMinutes.getLimitValue());
        assertFalse(ownerTraffic.getIsBlocked());
        assertFalse(memberTraffic.getIsBlocked());
        ArgumentCaptor<List<UserLimitEntity>> limitsCaptor = ArgumentCaptor.forClass(List.class);
        verify(limitRepo).saveAll(limitsCaptor.capture());
        assertEquals(4, limitsCaptor.getValue().size());
    }

    @Test
    void changePackageZerosRemainingWhenConsumptionExceedsNewTariff() {
        Long groupId = 1L;
        GroupPackageBalanceEntity balance = new GroupPackageBalanceEntity();
        balance.setGroupId(groupId);
        balance.setPeriodId(1L);
        UserLimitEntity trafficLimit = limit(1L, groupId, ResourceType.TRAFFIC, 100d, false);
        UserLimitEntity minutesLimit = limit(1L, groupId, ResourceType.MINUTES, 100d, false);

        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(50L)).thenReturn(Optional.of(pkg(50L, "Light", 15d, 40L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any()))
            .thenReturn(Optional.of(subscription(groupId, 100L)));
        when(usageRepo.findAllByGroupIdAndPeriodId(groupId, 1L)).thenReturn(List.of(
            usage(1L, groupId, ResourceType.TRAFFIC, 20d),
            usage(1L, groupId, ResourceType.MINUTES, 60d)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(groupId, 1L)).thenReturn(Optional.of(balance));
        when(balanceRepo.save(any(GroupPackageBalanceEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(memberRepo.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE))
            .thenReturn(List.of(activeMember(groupId, 1L)));
        when(limitRepo.findAllByGroupId(groupId)).thenReturn(List.of(trafficLimit, minutesLimit));
        when(limitRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(auditService.log(any(), any(), any(), any(), any(), any())).thenReturn(new AuditLogEntity());

        svc.changePackage(groupId, 50L, 1L);

        assertEquals(0d, balance.getRemainingTraffic());
        assertEquals(0L, balance.getRemainingMinutes());
        assertEquals(15d, trafficLimit.getLimitValue());
        assertEquals(40d, minutesLimit.getLimitValue());
        assertTrue(trafficLimit.getIsBlocked());
        assertTrue(minutesLimit.getIsBlocked());
        verify(notificationThresholdService).evaluateAfterLimitChange(
            eq(1L), eq(groupId), eq(ResourceType.TRAFFIC), eq(1L), any(OffsetDateTime.class), any());
        verify(notificationThresholdService).evaluateAfterLimitChange(
            eq(1L), eq(groupId), eq(ResourceType.MINUTES), eq(1L), any(OffsetDateTime.class), any());
        verify(domainNotificationService).notifyLimitExceeded(
            eq(groupId), eq(1L), eq(ResourceType.TRAFFIC), eq(20d), eq(15d),
            any(OffsetDateTime.class));
        verify(domainNotificationService).notifyLimitExceeded(
            eq(groupId), eq(1L), eq(ResourceType.MINUTES), eq(60d), eq(40d),
            any(OffsetDateTime.class));
    }

    @Test
    void changePackageCreatesBalanceWhenCurrentPeriodHasNone() {
        Long groupId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(200L)).thenReturn(Optional.of(pkg(200L, "Max", 50d, 300L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any()))
            .thenReturn(Optional.of(subscription(groupId, 100L)));
        when(usageRepo.findAllByGroupIdAndPeriodId(groupId, 1L)).thenReturn(List.of());
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(groupId, 1L)).thenReturn(Optional.empty());
        when(balanceRepo.save(any(GroupPackageBalanceEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(memberRepo.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE))
            .thenReturn(List.of(activeMember(groupId, 1L)));
        when(limitRepo.findAllByGroupId(groupId)).thenReturn(List.of());
        when(auditService.log(any(), any(), any(), any(), any(), any())).thenReturn(new AuditLogEntity());

        svc.changePackage(groupId, 200L, 1L);

        ArgumentCaptor<GroupPackageBalanceEntity> captor =
            ArgumentCaptor.forClass(GroupPackageBalanceEntity.class);
        verify(balanceRepo).save(captor.capture());
        GroupPackageBalanceEntity saved = captor.getValue();
        assertEquals(groupId, saved.getGroupId());
        assertEquals(1L, saved.getPeriodId());
        assertEquals(50d, saved.getRemainingTraffic());
        assertEquals(300L, saved.getRemainingMinutes());
        verify(limitRepo, never()).saveAll(any());
    }

    @Test
    void changePackageIgnoresLimitsOfInactiveMembers() {
        Long groupId = 1L;
        UserLimitEntity active = limit(1L, groupId, ResourceType.TRAFFIC, 100d, false);
        UserLimitEntity excluded = limit(9L, groupId, ResourceType.TRAFFIC, 100d, true);

        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(200L)).thenReturn(Optional.of(pkg(200L, "Max", 50d, 300L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any()))
            .thenReturn(Optional.of(subscription(groupId, 100L)));
        when(usageRepo.findAllByGroupIdAndPeriodId(groupId, 1L)).thenReturn(List.of());
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(groupId, 1L))
            .thenReturn(Optional.of(new GroupPackageBalanceEntity()));
        when(balanceRepo.save(any(GroupPackageBalanceEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(memberRepo.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE))
            .thenReturn(List.of(activeMember(groupId, 1L)));
        when(limitRepo.findAllByGroupId(groupId)).thenReturn(List.of(active, excluded));
        when(limitRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(auditService.log(any(), any(), any(), any(), any(), any())).thenReturn(new AuditLogEntity());

        svc.changePackage(groupId, 200L, 1L);

        assertEquals(50d, active.getLimitValue());
        assertEquals(100d, excluded.getLimitValue());
        assertTrue(excluded.getIsBlocked());
        ArgumentCaptor<List<UserLimitEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(limitRepo).saveAll(captor.capture());
        assertEquals(List.of(active), captor.getValue());
    }

    @Test
    void changePackageWritesPackageChangedAuditWithOldAndNewTariff() {
        Long groupId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(200L)).thenReturn(Optional.of(pkg(200L, "Max", 50d, 300L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any()))
            .thenReturn(Optional.of(subscription(groupId, 100L)));
        when(usageRepo.findAllByGroupIdAndPeriodId(groupId, 1L)).thenReturn(List.of());
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(groupId, 1L))
            .thenReturn(Optional.of(new GroupPackageBalanceEntity()));
        when(balanceRepo.save(any(GroupPackageBalanceEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(memberRepo.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE))
            .thenReturn(List.of(activeMember(groupId, 1L)));
        when(limitRepo.findAllByGroupId(groupId)).thenReturn(List.of());
        when(auditService.log(any(), any(), any(), any(), any(), any())).thenReturn(new AuditLogEntity());

        svc.changePackage(groupId, 200L, 1L);

        ArgumentCaptor<ActionType> actionCaptor = ArgumentCaptor.forClass(ActionType.class);
        ArgumentCaptor<Map<String, Object>> detailsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).log(eq(groupId), eq(1L), isNull(), actionCaptor.capture(), any(), detailsCaptor.capture());
        assertEquals(ActionType.PACKAGE_CHANGED, actionCaptor.getValue());
        Map<String, Object> details = detailsCaptor.getValue();
        assertEquals(100L, details.get("old_package_id"));
        assertEquals("Family", details.get("old_package_name"));
        assertEquals(200L, details.get("new_package_id"));
        assertEquals("Max", details.get("new_package_name"));
        verify(auditService).save(any(AuditLogEntity.class));
    }

    @Test
    void changePackageRejectsTariffThatIsAlreadyActive() {
        Long groupId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(100L)).thenReturn(Optional.of(pkg(100L, "Family", 100d, 500L)));
        when(subscriptionRepo.findActiveByGroupId(eq(groupId), any()))
            .thenReturn(Optional.of(subscription(groupId, 100L)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.changePackage(groupId, 100L, 1L));

        assertEquals("PACKAGE_ALREADY_ACTIVE", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
        verify(subscriptionRepo, never()).save(any());
        verify(auditService, never()).save(any());
    }

    @Test
    void changePackageRejectsUnknownTariff() {
        Long groupId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));
        when(packageRepo.findById(999L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.changePackage(groupId, 999L, 1L));

        assertEquals("PACKAGE_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
        verify(subscriptionRepo, never()).save(any());
    }

    @Test
    void changePackageRejectsNonOwner() {
        Long groupId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(activeGroup(groupId, 1L)));

        AuthorizationException ex = assertThrows(AuthorizationException.class,
            () -> svc.changePackage(groupId, 200L, 2L));

        assertEquals("NOT_GROUP_OWNER", ex.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getHttpStatus());
        verify(packageRepo, never()).findById(anyLong());
        verify(subscriptionRepo, never()).save(any());
    }

    @Test
    void changePackageRejectsDisbandedGroup() {
        FamilyGroupEntity group = activeGroup(1L, 1L);
        group.setStatus(GroupStatus.DISBANDED);
        when(groupRepo.findById(1L)).thenReturn(Optional.of(group));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.changePackage(1L, 200L, 1L));

        assertEquals("GROUP_DISBANDED", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
    }
}
