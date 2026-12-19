package ru.tmobile.backend.consumption.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.ConsumptionEventEntity;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.ConsumptionEventRepository;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.service.ConsumptionNotificationService;

@ExtendWith(MockitoExtension.class)
class ConsumptionEventServiceTest {
    @Mock UserUsageRepository usageRepo;
    @Mock ConsumptionEventRepository eventRepo;
    @Mock UserLimitRepository limitRepo;
    @Mock GroupPackageBalanceRepository balanceRepo;
    @Mock GroupSubscriptionRepository subscriptionRepo;
    @Mock ru.tmobile.backend.groups.repository.GroupMemberRepository memberRepo;
    @Mock ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository dailyStatRepo;
    @Mock VirtualClockService clock;
    @Mock ConsumptionNotificationService notificationService;
    ConsumptionEventService svc;
    OffsetDateTime now;

    @BeforeEach void up() {
        svc = new ConsumptionEventService(usageRepo, eventRepo, limitRepo, balanceRepo, subscriptionRepo,
            memberRepo, dailyStatRepo, clock, notificationService);
        lenient().when(clock.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));
        now = OffsetDateTime.of(2026, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);
    }

    void setupCommonStubs() {
        when(eventRepo.existsByEventId(any())).thenReturn(false);
        when(clock.instant()).thenReturn(now.toInstant());
    }

    UserLimitEntity limit(long uid, long gid, ResourceType t, double v, boolean blocked) {
        UserLimitEntity e = new UserLimitEntity();
        e.setUserId(uid); e.setGroupId(gid); e.setResourceType(t); e.setLimitValue(v); e.setIsBlocked(blocked);
        return e;
    }
    GroupPackageBalanceEntity balance(long gid, long pid, double traffic, long minutes) {
        GroupPackageBalanceEntity b = new GroupPackageBalanceEntity();
        b.setGroupId(gid); b.setPeriodId(pid); b.setRemainingTraffic(traffic); b.setRemainingMinutes(minutes);
        return b;
    }
    GroupSubscriptionEntity sub(long gid) {
        GroupSubscriptionEntity s = new GroupSubscriptionEntity();
        s.setGroupId(gid);
        s.setPeriodStart(now.minusDays(1));
        s.setPeriodEnd(now.plusDays(30));
        return s;
    }

    GroupMemberEntity member(long uid, long gid) {
        GroupMemberEntity m = new GroupMemberEntity();
        m.setUserId(uid); m.setGroupId(gid);
        m.setRole(GroupMemberEntity.MemberRole.MEMBER);
        m.setStatus(GroupMemberEntity.MemberStatus.ACTIVE);
        return m;
    }

    @Test void resolvesGroupFromActiveMembershipWhenGroupIdMissing() {
        setupCommonStubs();
        when(memberRepo.findAllByUserIdAndStatus(1L, GroupMemberEntity.MemberStatus.ACTIVE))
            .thenReturn(List.of(member(1L, 5L)));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, null);

        ArgumentCaptor<ConsumptionEventEntity> ec = ArgumentCaptor.forClass(ConsumptionEventEntity.class);
        verify(eventRepo).save(ec.capture());
        assertEquals(5L, ec.getValue().getGroupId());
        verify(dailyStatRepo, never()).save(any());
    }

    @Test void accumulatesAmountIntoExistingDailyStat() {
        setupCommonStubs();
        when(memberRepo.findAllByUserIdAndStatus(1L, GroupMemberEntity.MemberStatus.ACTIVE))
            .thenReturn(List.of(member(1L, 5L)));
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L))
            .thenReturn(Optional.of(balance(5L, 1L, 500.0, 1000L)));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        DailyUsageStatEntity existing = new DailyUsageStatEntity();
        existing.setUserId(1L); existing.setGroupId(5L); existing.setPeriodId(1L);
        existing.setResourceType(ResourceType.TRAFFIC); existing.setDate(now.toLocalDate());
        existing.setAmount(7.5);
        when(dailyStatRepo.findByUserIdAndGroupIdAndResourceTypeAndDate(1L, 5L, ResourceType.TRAFFIC, now.toLocalDate()))
            .thenReturn(Optional.of(existing));

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 2.5, now, null);

        ArgumentCaptor<DailyUsageStatEntity> dc = ArgumentCaptor.forClass(DailyUsageStatEntity.class);
        verify(dailyStatRepo).save(dc.capture());
        assertEquals(10.0, dc.getValue().getAmount());
    }

    @Test void doesNotAccumulateDailyStatForBlockedUser() {
        setupCommonStubs();
        UserLimitEntity blocked = limit(1L, 5L, ResourceType.MINUTES, 100.0, true);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.MINUTES))
            .thenReturn(Optional.of(blocked));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));

        svc.saveConsumptionEvent("blocked", 1L, "MINUTES", 25.0, now, 5L);

        verify(eventRepo).save(any());
        verify(usageRepo, never()).save(any());
        verify(dailyStatRepo, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test void accumulatesOnlyDeductedAmountWhenGroupBalanceIsLowerThanEvent() {
        setupCommonStubs();
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L))
            .thenReturn(Optional.of(balance(5L, 1L, 5.0, 1000L)));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC)).thenReturn(List.of());
        when(dailyStatRepo.findByUserIdAndGroupIdAndResourceTypeAndDate(1L, 5L, ResourceType.TRAFFIC, now.toLocalDate()))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("partial", 1L, "TRAFFIC", 50.0, now, 5L);

        ArgumentCaptor<DailyUsageStatEntity> dc = ArgumentCaptor.forClass(DailyUsageStatEntity.class);
        verify(dailyStatRepo).save(dc.capture());
        assertEquals(5.0, dc.getValue().getAmount());
        ArgumentCaptor<ConsumptionEventEntity> eventCaptor =
                ArgumentCaptor.forClass(ConsumptionEventEntity.class);
        verify(eventRepo).save(eventCaptor.capture());
        assertEquals(50.0, eventCaptor.getValue().getAmount());
        assertEquals(5.0, eventCaptor.getValue().getDeductedAmount());
    }

    @Test void skipsDailyStatWhenUserHasNoActiveGroup() {
        setupCommonStubs();
        when(memberRepo.findAllByUserIdAndStatus(1L, GroupMemberEntity.MemberStatus.ACTIVE))
            .thenReturn(List.of());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, null);

        verify(eventRepo).save(any());
        verify(dailyStatRepo, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test void deductsFromGroupBalanceWhenPersonalLimitNotSet() {
        setupCommonStubs();
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        when(memberRepo.findAllByUserIdAndStatus(1L, GroupMemberEntity.MemberStatus.ACTIVE))
            .thenReturn(List.of(member(1L, 5L)));
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(dailyStatRepo.findByUserIdAndGroupIdAndResourceTypeAndDate(1L, 5L, ResourceType.TRAFFIC, now.toLocalDate()))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 40.0, now, null);

        assertEquals(460.0, bal.getRemainingTraffic());
        ArgumentCaptor<UserUsageEntity> uc = ArgumentCaptor.forClass(UserUsageEntity.class);
        verify(usageRepo).save(uc.capture());
        assertEquals(40.0, uc.getValue().getUsedValue());
        verify(limitRepo, never()).save(any());
        verify(limitRepo, never()).findAllByGroupIdAndResourceType(anyLong(), any());
    }

    @Test void ignoresDuplicateEventId() {
        when(eventRepo.existsByEventId("dup")).thenReturn(true);
        svc.saveConsumptionEvent("dup", 1L, "TRAFFIC", 10.0, now, 5L);
        verify(eventRepo, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test void ignoresNullAmount() {
        when(eventRepo.existsByEventId(any())).thenReturn(false);
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", null, now, 5L);
        verify(eventRepo, never()).save(any());
    }

    @Test void ignoresZeroAmount() {
        when(eventRepo.existsByEventId(any())).thenReturn(false);
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 0.0, now, 5L);
        verify(eventRepo, never()).save(any());
    }

    @Test void ignoresNegativeAmount() {
        when(eventRepo.existsByEventId(any())).thenReturn(false);
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", -5.0, now, 5L);
        verify(eventRepo, never()).save(any());
    }

    @Test void usesCurrentTimeWhenTimestampMissing() {
        setupCommonStubs();
        ArgumentCaptor<ConsumptionEventEntity> cap = ArgumentCaptor.forClass(ConsumptionEventEntity.class);
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, null, null);
        verify(eventRepo).save(cap.capture());
        assertNotNull(cap.getValue().getEventTimestamp());
    }

    @Test void throwsWhenResourceTypeInvalid() {
        setupCommonStubs();
        assertThrows(IllegalArgumentException.class,
            () -> svc.saveConsumptionEvent("e", 1L, "INVALID_TYPE", 10.0, now, null));
    }

    @Test void savesEventWithoutDeductionWhenGroupIdNull() {
        setupCommonStubs();
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, null);
        verify(eventRepo).save(any());
        verify(balanceRepo, never()).findByGroupIdAndPeriodIdForUpdate(anyLong(), anyLong());
        verifyNoInteractions(notificationService);
    }

    @Test void savesEventButSkipsDeductionWhenNoActiveSubscription() {
        setupCommonStubs();
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC))
            .thenReturn(Optional.of(limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false)));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.empty());
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, 5L);
        verify(eventRepo).save(any());
        verify(balanceRepo, never()).findByGroupIdAndPeriodIdForUpdate(anyLong(), anyLong());
        verifyNoInteractions(notificationService);
    }

    @Test void savesButSkipsDeductionWhenUserAlreadyBlocked() {
        setupCommonStubs();
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC))
            .thenReturn(Optional.of(limit(1L, 5L, ResourceType.TRAFFIC, 100.0, true)));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, 5L);
        verify(eventRepo).save(any());
        verify(balanceRepo, never()).findByGroupIdAndPeriodIdForUpdate(anyLong(), anyLong());
    }

    @Test void deductsTrafficFullyFromGroupBalance() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 50.0, now, 5L);

        assertEquals(450.0, bal.getRemainingTraffic());
        ArgumentCaptor<UserUsageEntity> uc = ArgumentCaptor.forClass(UserUsageEntity.class);
        verify(usageRepo).save(uc.capture());
        assertEquals(50.0, uc.getValue().getUsedValue());
        assertFalse(ul.getIsBlocked());
    }

    @Test void triggersNotificationChecksAfterSuccessfulDeduction() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(dailyStatRepo.findByUserIdAndGroupIdAndResourceTypeAndDate(1L, 5L, ResourceType.TRAFFIC, now.toLocalDate()))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("notify", 1L, "TRAFFIC", 50.0, now, 5L);

        verify(notificationService).onConsumptionDeducted(
            1L, 5L, ResourceType.TRAFFIC, 50.0, 1L,
            now.atZoneSameInstant(ZoneId.of("Europe/Moscow")).toOffsetDateTime(), "notify");
    }

    @Test void accountsFullEventEvenAbovePersonalLimitAndBlocks() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        UserUsageEntity usage = new UserUsageEntity();
        usage.setUserId(1L); usage.setGroupId(5L); usage.setResourceType(ResourceType.TRAFFIC);
        usage.setUsedValue(90.0); usage.setPeriodId(1L);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.of(usage));

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 50.0, now, 5L);

        assertEquals(140.0, usage.getUsedValue());
        assertEquals(450.0, bal.getRemainingTraffic());
        assertTrue(ul.getIsBlocked());
        // Персональный лимит не должен блокировать остальных участников: баланс группы не исчерпан.
        verify(limitRepo, never()).findAllByGroupIdAndResourceType(anyLong(), any());
    }

    @Test void blocksAllGroupMembersWhenGroupBalanceExhausted() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 1000.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 5.0, 1000L);
        UserLimitEntity other = limit(2L, 5L, ResourceType.TRAFFIC, 100.0, false);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC)).thenReturn(List.of(ul, other));

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 100.0, now, 5L);

        assertTrue(ul.getIsBlocked());
        assertTrue(other.getIsBlocked());
        assertEquals(0.0, bal.getRemainingTraffic());
    }

    @Test void deductsMinutesUpdatingLongBalanceField() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.MINUTES, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 1000.0, 500L);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.MINUTES)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.MINUTES))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "MINUTES", 30.0, now, 5L);

        assertEquals(470L, bal.getRemainingMinutes());
        ArgumentCaptor<UserUsageEntity> uc = ArgumentCaptor.forClass(UserUsageEntity.class);
        verify(usageRepo).save(uc.capture());
        assertEquals(ResourceType.MINUTES, uc.getValue().getResourceType());
        assertEquals(30.0, uc.getValue().getUsedValue());
    }

    @Test void skipsDeductionButSavesEventWhenBalanceMissing() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, 5L);

        verify(eventRepo).save(any());
        verify(usageRepo, never()).save(any());
    }

    @Test void deductsEventWhenPersonalLimitAlreadyExhaustedAndKeepsUserBlocked() {
        setupCommonStubs();
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        UserUsageEntity usage = new UserUsageEntity();
        usage.setUsedValue(100.0);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.of(usage));

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, now, 5L);

        assertTrue(ul.getIsBlocked());
        assertEquals(490.0, bal.getRemainingTraffic());
    }

    @Test void calculatesPeriodNumberFromCurrentVirtualTime() {
        setupCommonStubs();
        OffsetDateTime event = OffsetDateTime.of(2026, 3, 15, 12, 0, 0, 0, ZoneOffset.UTC);
        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 1L, 500.0, 1000L);
        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 1L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 1L, ResourceType.TRAFFIC))
            .thenReturn(Optional.empty());

        svc.saveConsumptionEvent("e", 1L, "TRAFFIC", 10.0, event, 5L);

        ArgumentCaptor<UserUsageEntity> uc = ArgumentCaptor.forClass(UserUsageEntity.class);
        verify(usageRepo).save(uc.capture());
        assertEquals(1L, uc.getValue().getPeriodId());

        ArgumentCaptor<ConsumptionEventEntity> ec = ArgumentCaptor.forClass(ConsumptionEventEntity.class);
        verify(eventRepo).save(ec.capture());
        assertEquals(event, ec.getValue().getEventTimestamp());
        assertEquals(now.toInstant(), ec.getValue().getProcessedAt().toInstant());
    }
    
    @Test void retroactiveEventDeductsInCurrentPeriodAndBlocksWhenLimitExceeded() {
        setupCommonStubs();
        OffsetDateTime april = OffsetDateTime.of(2026, 4, 10, 12, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime marchEvent = OffsetDateTime.of(2026, 3, 20, 15, 0, 0, 0, ZoneOffset.UTC);
        when(clock.instant()).thenReturn(april.toInstant());

        UserLimitEntity ul = limit(1L, 5L, ResourceType.TRAFFIC, 100.0, false);
        GroupPackageBalanceEntity bal = balance(5L, 4L, 500.0, 1000L);
        UserUsageEntity usage = new UserUsageEntity();
        usage.setUserId(1L); usage.setGroupId(5L); usage.setResourceType(ResourceType.TRAFFIC);
        usage.setUsedValue(90.0); usage.setPeriodId(4L);

        when(limitRepo.findByUserIdAndGroupIdAndResourceType(1L, 5L, ResourceType.TRAFFIC)).thenReturn(Optional.of(ul));
        when(subscriptionRepo.findActiveByGroupId(eq(5L), any())).thenReturn(Optional.of(sub(5L)));
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(5L, 4L)).thenReturn(Optional.of(bal));
        when(usageRepo.findByUserIdAndGroupIdAndPeriodIdAndResourceType(1L, 5L, 4L, ResourceType.TRAFFIC))
            .thenReturn(Optional.of(usage));

        svc.saveConsumptionEvent("late-event", 1L, "TRAFFIC", 50.0, marchEvent, 5L);

        assertEquals(140.0, usage.getUsedValue());
        assertEquals(450.0, bal.getRemainingTraffic());
        assertTrue(ul.getIsBlocked());

        ArgumentCaptor<ConsumptionEventEntity> ec = ArgumentCaptor.forClass(ConsumptionEventEntity.class);
        verify(eventRepo).save(ec.capture());
        assertEquals(marchEvent, ec.getValue().getEventTimestamp());
        assertEquals(april.toInstant(), ec.getValue().getProcessedAt().toInstant());
    }
}
