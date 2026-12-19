package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
import ru.tmobile.backend.consumption.repository.ConsumptionEventRepository;
import ru.tmobile.backend.groups.analytics.entity.HourlyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.HourlyUsageStatRepository;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.dto.AnomalyNotification;

@ExtendWith(MockitoExtension.class)
class AnomalyDetectionServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final long GROUP_ID = 5L;
    private static final long PERIOD_ID = 2L;

    @Mock HourlyUsageStatRepository hourlyUsageStatRepository;
    @Mock ConsumptionEventRepository consumptionEventRepository;
    @Mock UserLimitRepository userLimitRepository;
    @Mock GroupMemberRepository groupMemberRepository;
    @Mock NotificationDispatchService notificationDispatchService;
    @Mock VirtualClockService virtualClockService;
    @Mock NotificationQuotaResolver quotaResolver;

    @InjectMocks AnomalyDetectionService service;

    private OffsetDateTime now;
    private OffsetDateTime currentHour;
    private OffsetDateTime windowStart;

    @BeforeEach
    void setUp() {
        now = OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);
        currentHour = now.atZoneSameInstant(ZONE).truncatedTo(ChronoUnit.HOURS).toOffsetDateTime();
        windowStart = now.minusHours(6);
        lenient().when(virtualClockService.getZone()).thenReturn(ZONE);
    }

    @Test
    void triggersPersonalAnomalyAt15PercentAndAggregatesExistingHour() {
        when(consumptionEventRepository.sumDeductedAmountInWindow(
            1L, GROUP_ID, ResourceType.TRAFFIC, windowStart, now)).thenReturn(10.0);
        HourlyUsageStatEntity existingHour = hourlyUsage(hourlyUsageStatRepository, 10.0);
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            1L, GROUP_ID, ResourceType.TRAFFIC, currentHour)).thenReturn(Optional.of(existingHour));
        stubOwner(99L);
        stubUserLimit(100.0);
        stubGroupLimit(1000.0);

        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.TRAFFIC, 5.0, PERIOD_ID, now, "trace-1");

        assertEquals(15.0, existingHour.getAmount());
        verify(hourlyUsageStatRepository).save(existingHour);

        ArgumentCaptor<AnomalyNotification> captor = ArgumentCaptor.forClass(AnomalyNotification.class);
        verify(notificationDispatchService).sendAnomalyNotification(captor.capture());
        AnomalyNotification anomaly = captor.getValue();
        assertEquals(99L, anomaly.ownerUserId());
        assertEquals(1L, anomaly.subjectUserId());
        assertEquals(GROUP_ID, anomaly.groupId());
        assertEquals(ResourceType.TRAFFIC, anomaly.resourceType());
        assertEquals(100.0, anomaly.personalLimit());
        assertEquals(1000.0, anomaly.groupTrafficLimit());
        assertEquals(15.0, anomaly.windowAmount());
        assertTrue(anomaly.personalThresholdBreached());
        assertFalse(anomaly.groupThresholdBreached());
        assertEquals(PERIOD_ID, anomaly.periodId());
        assertEquals(windowStart, anomaly.windowStart());
        assertEquals(now, anomaly.windowEnd());
        assertEquals("trace-1", anomaly.traceId());
    }

    @Test
    void doesNotTriggerBelowBothAnomalyThresholds() {
        when(consumptionEventRepository.sumDeductedAmountInWindow(
            1L, GROUP_ID, ResourceType.TRAFFIC, windowStart, now)).thenReturn(10.0);
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            1L, GROUP_ID, ResourceType.TRAFFIC, currentHour)).thenReturn(Optional.empty());
        stubOwner(99L);
        stubUserLimit(100.0);
        stubGroupLimit(1000.0);

        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.TRAFFIC, 4.99, PERIOD_ID, now, "trace-1");

        verifyNoInteractions(notificationDispatchService);
        verify(hourlyUsageStatRepository).save(any(HourlyUsageStatEntity.class));
    }

    @Test
    void triggersGroupAnomalyAt10PercentWithoutPersonalLimit() {
        when(consumptionEventRepository.sumDeductedAmountInWindow(
            1L, GROUP_ID, ResourceType.TRAFFIC, windowStart, now)).thenReturn(90.0);
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            1L, GROUP_ID, ResourceType.TRAFFIC, currentHour)).thenReturn(Optional.empty());
        stubOwner(99L);
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.empty());
        stubGroupLimit(1000.0);

        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.TRAFFIC, 10.0, PERIOD_ID, now, "trace-1");

        ArgumentCaptor<AnomalyNotification> captor = ArgumentCaptor.forClass(AnomalyNotification.class);
        verify(notificationDispatchService).sendAnomalyNotification(captor.capture());
        AnomalyNotification anomaly = captor.getValue();
        assertNull(anomaly.personalLimit());
        assertEquals(100.0, anomaly.windowAmount());
        assertFalse(anomaly.personalThresholdBreached());
        assertTrue(anomaly.groupThresholdBreached());
        assertEquals(99L, anomaly.ownerUserId());
    }

    @Test
    void doesNotRetriggerWhileWindowRemainsAboveThreshold() {
        when(consumptionEventRepository.sumDeductedAmountInWindow(
            1L, GROUP_ID, ResourceType.TRAFFIC, windowStart, now)).thenReturn(20.0);
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            1L, GROUP_ID, ResourceType.TRAFFIC, currentHour)).thenReturn(Optional.empty());
        stubOwner(99L);
        stubUserLimit(100.0);
        stubGroupLimit(1000.0);

        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.TRAFFIC, 5.0, PERIOD_ID, now, "trace-1");

        verifyNoInteractions(notificationDispatchService);
        verify(hourlyUsageStatRepository).save(any(HourlyUsageStatEntity.class));
    }

    @Test
    void notifiesOwnerWhenOwnerIsTheAnomalousConsumer() {
        when(consumptionEventRepository.sumDeductedAmountInWindow(
            99L, GROUP_ID, ResourceType.TRAFFIC, windowStart, now)).thenReturn(10.0);
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            99L, GROUP_ID, ResourceType.TRAFFIC, currentHour)).thenReturn(Optional.empty());
        stubOwner(99L);
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            99L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(userLimit(100.0)));
        stubGroupLimit(1000.0);

        service.onConsumptionDeducted(
            99L, GROUP_ID, ResourceType.TRAFFIC, 5.0, PERIOD_ID, now, "trace-1");

        ArgumentCaptor<AnomalyNotification> captor = ArgumentCaptor.forClass(AnomalyNotification.class);
        verify(notificationDispatchService).sendAnomalyNotification(captor.capture());
        assertEquals(99L, captor.getValue().ownerUserId());
        assertEquals(99L, captor.getValue().subjectUserId());
    }

    @Test
    void recordsMinutesHourlyWithoutRunningTrafficAnomalyDetection() {
        when(hourlyUsageStatRepository.findByUserIdAndGroupIdAndResourceTypeAndHourStart(
            1L, GROUP_ID, ResourceType.MINUTES, currentHour)).thenReturn(Optional.empty());

        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.MINUTES, 30.0, PERIOD_ID, now, "trace-1");

        ArgumentCaptor<HourlyUsageStatEntity> captor = ArgumentCaptor.forClass(HourlyUsageStatEntity.class);
        verify(hourlyUsageStatRepository).save(captor.capture());
        assertEquals(30.0, captor.getValue().getAmount());
        assertEquals(ResourceType.MINUTES, captor.getValue().getResourceType());
        assertEquals(PERIOD_ID, captor.getValue().getPeriodId());
        assertEquals(currentHour, captor.getValue().getHourStart());
        verifyNoInteractions(notificationDispatchService);
        verify(consumptionEventRepository, never())
            .sumDeductedAmountInWindow(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void ignoresNonPositiveDeductedAmount() {
        service.onConsumptionDeducted(
            1L, GROUP_ID, ResourceType.TRAFFIC, 0.0, PERIOD_ID, now, "trace-1");

        verifyNoInteractions(hourlyUsageStatRepository, notificationDispatchService);
    }

    private void stubOwner(long ownerId) {
        GroupMemberEntity owner = new GroupMemberEntity();
        owner.setUserId(ownerId);
        owner.setGroupId(GROUP_ID);
        owner.setRole(GroupMemberEntity.MemberRole.OWNER);
        owner.setStatus(GroupMemberEntity.MemberStatus.ACTIVE);
        when(groupMemberRepository.findByGroupIdAndRoleAndStatus(
            GROUP_ID, GroupMemberEntity.MemberRole.OWNER, GroupMemberEntity.MemberStatus.ACTIVE))
            .thenReturn(Optional.of(owner));
    }

    private void stubUserLimit(double limitValue) {
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(userLimit(limitValue)));
    }

    private void stubGroupLimit(double totalTraffic) {
        when(quotaResolver.resolveActiveGroupLimit(GROUP_ID, ResourceType.TRAFFIC, now))
            .thenReturn(totalTraffic);
    }

    private UserLimitEntity userLimit(double value) {
        UserLimitEntity limit = new UserLimitEntity();
        limit.setUserId(1L);
        limit.setGroupId(GROUP_ID);
        limit.setResourceType(ResourceType.TRAFFIC);
        limit.setLimitValue(value);
        limit.setIsBlocked(false);
        return limit;
    }

    private HourlyUsageStatEntity hourlyUsage(HourlyUsageStatRepository repository, double amount) {
        HourlyUsageStatEntity stat = new HourlyUsageStatEntity();
        stat.setUserId(1L);
        stat.setGroupId(GROUP_ID);
        stat.setPeriodId(PERIOD_ID);
        stat.setResourceType(ResourceType.TRAFFIC);
        stat.setHourStart(currentHour);
        stat.setAmount(amount);
        return stat;
    }
}
