package ru.tmobile.backend.groups.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.analytics.entity.ArchivedPeriodUsageStatEntity;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.ArchivedPeriodUsageStatRepository;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@ExtendWith(MockitoExtension.class)
class BillingPeriodServiceTest {

    @Mock private GroupSubscriptionRepository subscriptionRepository;
    @Mock private ArchivedPeriodUsageStatRepository archiveRepository;
    @Mock private DailyUsageStatRepository dailyUsageStatRepository;
    @Mock private GroupPackageBalanceRepository balanceRepository;
    @Mock private ServicePackageRepository packageRepository;
    @Mock private FamilyGroupRepository familyGroupRepository;
    @Mock private VirtualClockService virtualClock;

    @InjectMocks private BillingPeriodService service;

    private FamilyGroupEntity group;
    private ServicePackageEntity pkg;
    private GroupSubscriptionEntity novSub;

    @BeforeEach
    void setUp() {
        lenient().when(virtualClock.instant())
            .thenReturn(OffsetDateTime.parse("2026-12-01T12:00:00Z").toInstant());
        lenient().when(virtualClock.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));

        group = new FamilyGroupEntity();
        group.setId(1L);
        group.setStatus(FamilyGroupEntity.GroupStatus.ACTIVE);

        pkg = new ServicePackageEntity();
        pkg.setId(10L);
        pkg.setTotalTraffic(50.0);
        pkg.setTotalMinutes(600L);

        novSub = new GroupSubscriptionEntity();
        novSub.setId(100L);
        novSub.setGroupId(1L);
        novSub.setPackageId(10L);
        novSub.setPeriodStart(OffsetDateTime.parse("2026-11-01T00:00:00Z"));
        novSub.setPeriodEnd(OffsetDateTime.parse("2026-11-30T23:59:59Z"));
    }

    private static final ZoneId MSK = ZoneId.of("Europe/Moscow");

    @Test
    void periodId_computesFromBasePeriod() {
        assertEquals(1, BillingPeriodService.periodId(
            OffsetDateTime.parse("2026-01-01T00:00:00Z"), MSK));
        assertEquals(11, BillingPeriodService.periodId(
            OffsetDateTime.parse("2026-11-15T00:00:00Z"), MSK));
        assertEquals(15, BillingPeriodService.periodId(
            OffsetDateTime.parse("2027-03-01T00:00:00Z"), MSK));
    }

    @Test
    void rollover_createsNextPeriodAndBalance() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(1L, 11L))
            .thenReturn(Optional.empty());
        when(dailyUsageStatRepository.findByGroupIdAndPeriodIdAndDateBetween(
            eq(1L), eq(11L), any(), any())).thenReturn(List.of());
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        ArgumentCaptor<GroupSubscriptionEntity> subCaptor =
            ArgumentCaptor.forClass(GroupSubscriptionEntity.class);
        verify(subscriptionRepository).save(subCaptor.capture());
        GroupSubscriptionEntity saved = subCaptor.getValue();
        assertEquals(1L, saved.getGroupId());
        assertEquals(10L, saved.getPackageId());
        assertEquals(2026, saved.getPeriodStart().getYear());
        assertEquals(12, saved.getPeriodStart().getMonthValue());
        assertEquals(1, saved.getPeriodStart().getDayOfMonth());
        assertEquals(31, saved.getPeriodEnd().getDayOfMonth());

        ArgumentCaptor<GroupPackageBalanceEntity> balCaptor =
            ArgumentCaptor.forClass(GroupPackageBalanceEntity.class);
        verify(balanceRepository).save(balCaptor.capture());
        GroupPackageBalanceEntity bal = balCaptor.getValue();
        assertEquals(12L, bal.getPeriodId());
        assertEquals(50.0, bal.getRemainingTraffic());
        assertEquals(600L, bal.getRemainingMinutes());
    }

    @Test
    void rollover_isIdempotent() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        GroupSubscriptionEntity decSub = new GroupSubscriptionEntity();
        decSub.setGroupId(1L);
        decSub.setPackageId(10L);
        decSub.setPeriodStart(OffsetDateTime.parse("2026-12-01T00:00:00Z"));
        decSub.setPeriodEnd(OffsetDateTime.parse("2026-12-31T23:59:59Z"));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.of(decSub));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        verify(subscriptionRepository, never()).save(any());
    }

    @Test
    void rollover_handlesTimeJump() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(anyLong(), anyLong()))
            .thenReturn(Optional.empty());
        when(dailyUsageStatRepository.findByGroupIdAndPeriodIdAndDateBetween(
            anyLong(), anyLong(), any(), any())).thenReturn(List.of());
        when(balanceRepository.findByGroupIdAndPeriodId(anyLong(), anyLong()))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        OffsetDateTime now = OffsetDateTime.parse("2027-03-05T00:00:00Z");
        service.rolloverGroup(novSub, now);

        verify(subscriptionRepository, times(4)).save(any(GroupSubscriptionEntity.class));
    }

    @Test
    void rollover_skipsDisbandedGroups() {
        group.setStatus(FamilyGroupEntity.GroupStatus.DISBANDED);
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        verify(subscriptionRepository, never()).save(any());
        verify(balanceRepository, never()).save(any());
    }

    @Test
    void ensureCurrentPeriod_keepsAlreadyActiveSubscription() {
        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        when(subscriptionRepository.findActiveByGroupId(1L, now))
            .thenReturn(Optional.of(novSub));

        service.ensureCurrentPeriod(1L, now);

        verify(subscriptionRepository, never()).findLatestByGroupId(anyLong());
        verify(subscriptionRepository, never()).save(any());
    }

    @Test
    void ensureCurrentPeriod_rollsOverExpiredSubscription() {
        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        when(subscriptionRepository.findActiveByGroupId(1L, now))
            .thenReturn(Optional.empty());
        when(subscriptionRepository.findLatestByGroupId(1L))
            .thenReturn(Optional.of(novSub));
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(1L, 11L))
            .thenReturn(Optional.empty());
        when(dailyUsageStatRepository.findByGroupIdAndPeriodIdAndDateBetween(
            eq(1L), eq(11L), any(), any())).thenReturn(List.of());
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        service.ensureCurrentPeriod(1L, now);

        verify(subscriptionRepository).save(any(GroupSubscriptionEntity.class));
        verify(balanceRepository).save(any(GroupPackageBalanceEntity.class));
    }

    @Test
    void ensureCurrentPeriod_createsInitialSubscriptionWhenMissing() {
        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        when(subscriptionRepository.findActiveByGroupId(1L, now))
            .thenReturn(Optional.empty());
        when(subscriptionRepository.findLatestByGroupId(1L))
            .thenReturn(Optional.empty());
        when(packageRepository.findAll()).thenReturn(List.of(pkg));
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());

        service.ensureCurrentPeriod(1L, now);

        ArgumentCaptor<GroupSubscriptionEntity> subCaptor =
            ArgumentCaptor.forClass(GroupSubscriptionEntity.class);
        verify(subscriptionRepository).save(subCaptor.capture());
        GroupSubscriptionEntity saved = subCaptor.getValue();
        assertEquals(1L, saved.getGroupId());
        assertEquals(10L, saved.getPackageId());
        assertEquals(2026, saved.getPeriodStart().getYear());
        assertEquals(12, saved.getPeriodStart().getMonthValue());
        assertEquals(1, saved.getPeriodStart().getDayOfMonth());
        assertEquals(31, saved.getPeriodEnd().getDayOfMonth());

        ArgumentCaptor<GroupPackageBalanceEntity> balCaptor =
            ArgumentCaptor.forClass(GroupPackageBalanceEntity.class);
        verify(balanceRepository).save(balCaptor.capture());
        assertEquals(12L, balCaptor.getValue().getPeriodId());
        assertEquals(50.0, balCaptor.getValue().getRemainingTraffic());
        assertEquals(600L, balCaptor.getValue().getRemainingMinutes());
    }

    @Test
    void archiveStats_aggregatesDailyUsage() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(1L, 11L))
            .thenReturn(Optional.empty());

        DailyUsageStatEntity min1 = new DailyUsageStatEntity();
        min1.setResourceType(ResourceType.MINUTES);
        min1.setAmount(10.0);
        DailyUsageStatEntity min2 = new DailyUsageStatEntity();
        min2.setResourceType(ResourceType.MINUTES);
        min2.setAmount(20.0);
        DailyUsageStatEntity min3 = new DailyUsageStatEntity();
        min3.setResourceType(ResourceType.MINUTES);
        min3.setAmount(30.0);
        DailyUsageStatEntity traf1 = new DailyUsageStatEntity();
        traf1.setResourceType(ResourceType.TRAFFIC);
        traf1.setAmount(1.5);
        DailyUsageStatEntity traf2 = new DailyUsageStatEntity();
        traf2.setResourceType(ResourceType.TRAFFIC);
        traf2.setAmount(2.5);

        when(dailyUsageStatRepository.findByGroupIdAndPeriodIdAndDateBetween(
            eq(1L), eq(11L), any(), any()))
            .thenReturn(List.of(min1, min2, min3, traf1, traf2));
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        ArgumentCaptor<ArchivedPeriodUsageStatEntity> captor =
            ArgumentCaptor.forClass(ArchivedPeriodUsageStatEntity.class);
        verify(archiveRepository).save(captor.capture());
        ArchivedPeriodUsageStatEntity archived = captor.getValue();
        assertEquals(1L, archived.getGroupId());
        assertEquals(11L, archived.getPeriodId());
        assertEquals(60L, archived.getTotalMinutes());
        assertEquals(4.0, archived.getTotalTraffic());
    }

    @Test
    void archiveStats_skipsIfAlreadyArchived() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(1L, 11L))
            .thenReturn(Optional.of(new ArchivedPeriodUsageStatEntity()));
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        verify(archiveRepository, never()).save(any());
    }

    @Test
    void balance_createdFromPackage() {
        when(familyGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(subscriptionRepository.findByGroupIdAndPeriodStart(eq(1L), any()))
            .thenReturn(Optional.empty());
        when(archiveRepository.findByGroupIdAndPeriodId(1L, 11L))
            .thenReturn(Optional.empty());
        when(dailyUsageStatRepository.findByGroupIdAndPeriodIdAndDateBetween(
            anyLong(), anyLong(), any(), any())).thenReturn(List.of());
        when(balanceRepository.findByGroupIdAndPeriodId(1L, 12L))
            .thenReturn(Optional.empty());
        when(packageRepository.findById(10L)).thenReturn(Optional.of(pkg));

        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T12:00:00Z");
        service.rolloverGroup(novSub, now);

        ArgumentCaptor<GroupPackageBalanceEntity> captor =
            ArgumentCaptor.forClass(GroupPackageBalanceEntity.class);
        verify(balanceRepository).save(captor.capture());
        GroupPackageBalanceEntity bal = captor.getValue();
        assertEquals(50.0, bal.getRemainingTraffic());
        assertEquals(600L, bal.getRemainingMinutes());
        assertEquals(12L, bal.getPeriodId());
    }

    @Test
    void periodId_usesBusinessZoneForMonthBoundary() {
        OffsetDateTime instant = OffsetDateTime.parse("2026-10-31T21:00:00Z");
        assertEquals(11, BillingPeriodService.periodId(instant, MSK));
        assertEquals(10, BillingPeriodService.periodId(instant, ZoneId.of("UTC")));

        OffsetDateTime msk = OffsetDateTime.parse("2026-11-01T03:00:00+03:00");
        assertEquals(
            BillingPeriodService.periodId(instant, MSK),
            BillingPeriodService.periodId(msk, MSK));
    }
}
