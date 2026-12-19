package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.entity.NotificationThresholdEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;
import ru.tmobile.backend.notifications.repository.NotificationThresholdRepository;

@ExtendWith(MockitoExtension.class)
class NotificationThresholdServiceTest {

    private static final long GROUP_ID = 5L;
    private static final long PERIOD_ID = 2L;
    private static final OffsetDateTime SENT_AT =
            OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

    @Mock NotificationThresholdRepository notificationThresholdRepository;
    @Mock NotificationDispatchService notificationDispatchService;
    @Mock UserLimitRepository userLimitRepository;
    @Mock UserUsageRepository userUsageRepository;
    @Mock GroupMemberRepository groupMemberRepository;
    @Mock NotificationQuotaResolver quotaResolver;

    @InjectMocks NotificationThresholdService service;

    @Test
    void notifiesUserAndOwnerWhenPersonalThresholdIsReached() {
        NotificationThresholdEntity threshold80 = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        NotificationThresholdEntity threshold100 = threshold(
                11L, 1L, null, ResourceType.TRAFFIC, 100, NotificationScope.USER);
        stubMembers(member(99L, GroupMemberEntity.MemberRole.OWNER), member(1L, GroupMemberEntity.MemberRole.MEMBER));
        stubUserThresholds(threshold80, threshold100);
        stubGroupThresholds();
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(userLimit(100.0)));
        when(userUsageRepository.findByUserIdAndGroupIdAndPeriodIdAndResourceType(
            1L, GROUP_ID, PERIOD_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(usage(1L, 80.0)));
        service.evaluateAfterDeduction(1L, GROUP_ID, ResourceType.TRAFFIC, PERIOD_ID, SENT_AT, "trace-1");

        verify(notificationDispatchService).sendThresholdNotification(
            eq(threshold80), eq(1L), eq(1L), eq(GROUP_ID), eq(ResourceType.TRAFFIC),
            eq(80.0), eq(100.0), eq(PERIOD_ID), eq(SENT_AT), eq("trace-1"));
        verify(notificationDispatchService).sendThresholdNotification(
            eq(threshold80), eq(99L), eq(1L), eq(GROUP_ID), eq(ResourceType.TRAFFIC),
            eq(80.0), eq(100.0), eq(PERIOD_ID), eq(SENT_AT), eq("trace-1"));
        verifyNoMoreInteractions(notificationDispatchService);
    }

    @Test
    void notifiesAboutBoth80And100WhenUsageJumpsPastFullLimit() {
        NotificationThresholdEntity threshold80 = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        NotificationThresholdEntity threshold100 = threshold(
                11L, 1L, null, ResourceType.TRAFFIC, 100, NotificationScope.USER);
        stubMembers(member(99L, GroupMemberEntity.MemberRole.OWNER), member(1L, GroupMemberEntity.MemberRole.MEMBER));
        stubUserThresholds(threshold100, threshold80);
        stubGroupThresholds();
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(userLimit(100.0)));
        when(userUsageRepository.findByUserIdAndGroupIdAndPeriodIdAndResourceType(
            1L, GROUP_ID, PERIOD_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(usage(1L, 120.0)));
        service.evaluateAfterDeduction(1L, GROUP_ID, ResourceType.TRAFFIC, PERIOD_ID, SENT_AT, "trace-1");

        verify(notificationDispatchService, times(4)).sendThresholdNotification(
            any(NotificationThresholdEntity.class), anyLong(), eq(1L), eq(GROUP_ID),
            eq(ResourceType.TRAFFIC), eq(120.0), eq(100.0), eq(PERIOD_ID), eq(SENT_AT),
            eq("trace-1"));
        ArgumentCaptor<NotificationThresholdEntity> thresholdCaptor =
            ArgumentCaptor.forClass(NotificationThresholdEntity.class);
        verify(notificationDispatchService, times(4)).sendThresholdNotification(
            thresholdCaptor.capture(), anyLong(), any(), anyLong(),
            any(ResourceType.class), any(Double.class), any(Double.class), anyLong(), any(), any());
        assertTrue(thresholdCaptor.getAllValues().stream().anyMatch(t -> t == threshold80));
        assertTrue(thresholdCaptor.getAllValues().stream().anyMatch(t -> t == threshold100));
    }

    @Test
    void doesNotNotifyBelowPersonalThreshold() {
        NotificationThresholdEntity threshold80 = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        NotificationThresholdEntity threshold100 = threshold(
                11L, 1L, null, ResourceType.TRAFFIC, 100, NotificationScope.USER);
        stubMembers(member(99L, GroupMemberEntity.MemberRole.OWNER), member(1L, GroupMemberEntity.MemberRole.MEMBER));
        stubUserThresholds(threshold80, threshold100);
        stubGroupThresholds();
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(userLimit(100.0)));
        when(userUsageRepository.findByUserIdAndGroupIdAndPeriodIdAndResourceType(
            1L, GROUP_ID, PERIOD_ID, ResourceType.TRAFFIC)).thenReturn(Optional.of(usage(1L, 79.99)));
        service.evaluateAfterDeduction(1L, GROUP_ID, ResourceType.TRAFFIC, PERIOD_ID, SENT_AT, "trace-1");

        verifyNoInteractions(notificationDispatchService);
    }

    @Test
    void notifiesEveryActiveMemberWhenGroupThresholdIsReached() {
        NotificationThresholdEntity group80 = threshold(
                20L, null, GROUP_ID, ResourceType.TRAFFIC, 80, NotificationScope.GROUP);
        NotificationThresholdEntity group100 = threshold(
                21L, null, GROUP_ID, ResourceType.TRAFFIC, 100, NotificationScope.GROUP);
        stubMembers(
                member(99L, GroupMemberEntity.MemberRole.OWNER),
                member(1L, GroupMemberEntity.MemberRole.MEMBER),
                member(2L, GroupMemberEntity.MemberRole.MEMBER));
        NotificationThresholdEntity user80 = threshold(
                10L, 1L, null, ResourceType.TRAFFIC, 80, NotificationScope.USER);
        NotificationThresholdEntity user100 = threshold(
                11L, 1L, null, ResourceType.TRAFFIC, 100, NotificationScope.USER);
        stubUserThresholds(user80, user100);
        when(notificationThresholdRepository.findAllByGroupIdAndResourceTypeAndScopeType(
            GROUP_ID, ResourceType.TRAFFIC, NotificationScope.GROUP)).thenReturn(List.of(group80, group100));
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.empty());
        when(quotaResolver.resolveActiveGroupLimit(GROUP_ID, ResourceType.TRAFFIC, SENT_AT))
            .thenReturn(100.0);
        when(userUsageRepository.findAllByGroupIdAndPeriodId(GROUP_ID, PERIOD_ID))
            .thenReturn(List.of(
                usage(99L, 30.0),
                usage(1L, 30.0),
                usage(2L, 20.0)));

        service.evaluateAfterDeduction(1L, GROUP_ID, ResourceType.TRAFFIC, PERIOD_ID, SENT_AT, "trace-1");

        for (long recipient : List.of(99L, 1L, 2L)) {
            verify(notificationDispatchService).sendThresholdNotification(
                eq(group80), eq(recipient), isNull(), eq(GROUP_ID), eq(ResourceType.TRAFFIC),
                eq(80.0), eq(100.0), eq(PERIOD_ID), eq(SENT_AT), eq("trace-1"));
        }
        verifyNoMoreInteractions(notificationDispatchService);
    }

    @Test
    void createsDefaultUserAndGroupThresholdsWhenMissing() {
        stubMembers(member(99L, GroupMemberEntity.MemberRole.OWNER), member(1L, GroupMemberEntity.MemberRole.MEMBER));
        when(notificationThresholdRepository.findAllByUserIdAndResourceTypeAndScopeType(
            1L, ResourceType.TRAFFIC, NotificationScope.USER)).thenReturn(List.of());
        when(notificationThresholdRepository.findAllByGroupIdAndResourceTypeAndScopeType(
            GROUP_ID, ResourceType.TRAFFIC, NotificationScope.GROUP)).thenReturn(List.of());
        when(notificationThresholdRepository.save(any(NotificationThresholdEntity.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        when(userLimitRepository.findByUserIdAndGroupIdAndResourceType(
            1L, GROUP_ID, ResourceType.TRAFFIC)).thenReturn(Optional.empty());
        service.evaluateAfterDeduction(1L, GROUP_ID, ResourceType.TRAFFIC, PERIOD_ID, SENT_AT, "trace-1");

        ArgumentCaptor<NotificationThresholdEntity> captor =
            ArgumentCaptor.forClass(NotificationThresholdEntity.class);
        verify(notificationThresholdRepository, times(4)).save(captor.capture());
        List<NotificationThresholdEntity> saved = captor.getAllValues();
        assertEquals(2, saved.stream()
            .filter(threshold -> threshold.getScopeType() == NotificationScope.USER)
            .peek(threshold -> assertEquals(1L, threshold.getUserId()))
            .peek(threshold -> assertNull(threshold.getGroupId()))
            .count());
        assertEquals(2, saved.stream()
            .filter(threshold -> threshold.getScopeType() == NotificationScope.GROUP)
            .peek(threshold -> assertEquals(GROUP_ID, threshold.getGroupId()))
            .peek(threshold -> assertNull(threshold.getUserId()))
            .count());
        assertEquals(
            List.of(80, 100),
            saved.stream().filter(threshold -> threshold.getScopeType() == NotificationScope.USER)
                .map(NotificationThresholdEntity::getThresholdPercent).sorted().toList());
        assertEquals(
            List.of(80, 100),
            saved.stream().filter(threshold -> threshold.getScopeType() == NotificationScope.GROUP)
                .map(NotificationThresholdEntity::getThresholdPercent).sorted().toList());
        verifyNoInteractions(notificationDispatchService);
        verify(notificationThresholdRepository, never())
            .findAllByUserIdAndResourceTypeAndScopeType(anyLong(), any(), eq(NotificationScope.GROUP));
    }

    private void stubMembers(GroupMemberEntity... members) {
        when(groupMemberRepository.findByGroupIdAndStatus(
            GROUP_ID, GroupMemberEntity.MemberStatus.ACTIVE)).thenReturn(List.of(members));
    }

    private void stubUserThresholds(NotificationThresholdEntity... thresholds) {
        when(notificationThresholdRepository.findAllByUserIdAndResourceTypeAndScopeType(
            1L, ResourceType.TRAFFIC, NotificationScope.USER)).thenReturn(List.of(thresholds));
    }

    private void stubGroupThresholds(NotificationThresholdEntity... thresholds) {
        when(notificationThresholdRepository.findAllByGroupIdAndResourceTypeAndScopeType(
            GROUP_ID, ResourceType.TRAFFIC, NotificationScope.GROUP)).thenReturn(List.of(thresholds));
    }

    private NotificationThresholdEntity threshold(
            long id,
            Long userId,
            Long groupId,
            ResourceType resourceType,
            int percent,
            NotificationScope scope) {
        NotificationThresholdEntity threshold = new NotificationThresholdEntity();
        threshold.setId(id);
        threshold.setUserId(userId);
        threshold.setGroupId(groupId);
        threshold.setResourceType(resourceType);
        threshold.setThresholdPercent(percent);
        threshold.setScopeType(scope);
        return threshold;
    }

    private GroupMemberEntity member(long userId, GroupMemberEntity.MemberRole role) {
        GroupMemberEntity member = new GroupMemberEntity();
        member.setUserId(userId);
        member.setGroupId(GROUP_ID);
        member.setRole(role);
        member.setStatus(GroupMemberEntity.MemberStatus.ACTIVE);
        return member;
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

    private UserUsageEntity usage(long userId, double usedValue) {
        UserUsageEntity usage = new UserUsageEntity();
        usage.setUserId(userId);
        usage.setGroupId(GROUP_ID);
        usage.setPeriodId(PERIOD_ID);
        usage.setResourceType(ResourceType.TRAFFIC);
        usage.setUsedValue(usedValue);
        return usage;
    }
}
