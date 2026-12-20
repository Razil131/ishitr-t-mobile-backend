package ru.tmobile.backend.groups.analytics.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.StatisticsResponse;
import ru.tmobile.backend.groups.analytics.entity.ArchivedPeriodUsageStatEntity;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.ArchivedPeriodUsageStatRepository;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class GroupStatisticsServiceTest {
    @Mock FamilyGroupRepository groupRepo;
    @Mock GroupMemberRepository memberRepo;
    @Mock UserRepository userRepo;
    @Mock GroupSubscriptionRepository subscriptionRepo;
    @Mock DailyUsageStatRepository dailyRepo;
    @Mock ArchivedPeriodUsageStatRepository archiveRepo;
    @Mock VirtualClockService clock;

    GroupStatisticsService svc;

    private static final ZoneId MSK = ZoneId.of("Europe/Moscow");

    @BeforeEach
    void setUp() {
        svc = new GroupStatisticsService(
            groupRepo, memberRepo, userRepo, subscriptionRepo, dailyRepo, archiveRepo, clock);
        lenient().when(clock.getZone()).thenReturn(MSK);
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
    }

    @AfterEach
    void cleanAuthContext() {
        AuthContext.clear();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.of(2026, 11, 15, 12, 0, 0, 0, ZoneOffset.UTC);
    }

    private FamilyGroupEntity group(long id, long ownerId) {
        FamilyGroupEntity g = new FamilyGroupEntity();
        g.setId(id);
        g.setOwnerId(ownerId);
        g.setStatus(GroupStatus.ACTIVE);
        g.setCreatedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return g;
    }

    private GroupMemberEntity member(long groupId, long userId, MemberRole role) {
        GroupMemberEntity m = new GroupMemberEntity();
        m.setGroupId(groupId);
        m.setUserId(userId);
        m.setRole(role);
        m.setStatus(MemberStatus.ACTIVE);
        return m;
    }

    private UserEntity user(long id) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setPhoneNumber("+700" + id);
        u.setName("User " + id);
        u.setCreatedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return u;
    }

    private DailyUsageStatEntity daily(long userId, long groupId, long periodId,
            ResourceType type, LocalDate date, double amount) {
        DailyUsageStatEntity row = new DailyUsageStatEntity();
        row.setUserId(userId);
        row.setGroupId(groupId);
        row.setPeriodId(periodId);
        row.setResourceType(type);
        row.setDate(date);
        row.setAmount(amount);
        return row;
    }

    private ArchivedPeriodUsageStatEntity archive(long groupId, long periodId, long minutes, double traffic) {
        ArchivedPeriodUsageStatEntity row = new ArchivedPeriodUsageStatEntity();
        row.setGroupId(groupId);
        row.setPeriodId(periodId);
        row.setTotalMinutes(minutes);
        row.setTotalTraffic(traffic);
        row.setArchivedAt(now());
        return row;
    }

    @Test
    void getStatisticsCurrentPeriodReturnsDailyTotalsForOwner() {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 1L, MemberRole.OWNER)));

        List<GroupMemberEntity> active = List.of(
            member(5L, 1L, MemberRole.OWNER),
            member(5L, 2L, MemberRole.MEMBER));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(active);
        when(userRepo.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(
                daily(1L, 5L, 11L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 1.5d),
                daily(2L, 5L, 11L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 0.5d),
                daily(1L, 5L, 11L, ResourceType.MINUTES, LocalDate.of(2026, 11, 11), 60d),
                daily(2L, 5L, 11L, ResourceType.MINUTES, LocalDate.of(2026, 11, 11), 30d)));

        StatisticsResponse result = svc.getStatistics(5L, 1L, null, null);

        assertEquals(11L, result.periodId());
        assertFalse(result.isArchived());
        assertEquals(
            OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.ofHours(3)),
            result.periodStart());
        assertEquals(
            OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.ofHours(3)),
            result.periodEnd());
        assertEquals(2, result.members().size());
        assertEquals(1L, result.members().get(0).userId());
        assertEquals(1.5d, result.members().get(0).totalTrafficGb());
        assertEquals(60L, result.members().get(0).totalMinutes());
        assertEquals(2, result.members().get(0).daily().size());
        assertEquals(0.5d, result.members().get(1).totalTrafficGb());
        assertEquals(30L, result.members().get(1).totalMinutes());
    }

    @Test
    void getStatisticsCurrentPeriodForMemberReturnsOnlySelf() {
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 2L, MemberRole.MEMBER)));

        List<GroupMemberEntity> active = List.of(
            member(5L, 1L, MemberRole.OWNER),
            member(5L, 2L, MemberRole.MEMBER));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(active);
        when(userRepo.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(
                daily(1L, 5L, 11L, ResourceType.MINUTES, LocalDate.of(2026, 11, 10), 10d),
                daily(2L, 5L, 11L, ResourceType.MINUTES, LocalDate.of(2026, 11, 10), 90d)));

        StatisticsResponse result = svc.getStatistics(5L, 2L, null, "MINUTES");

        assertEquals(1, result.members().size());
        assertEquals(2L, result.members().get(0).userId());
        assertEquals(0d, result.members().get(0).totalTrafficGb());
        assertEquals(90L, result.members().get(0).totalMinutes());
        assertEquals(1, result.members().get(0).daily().size());
        assertEquals(0d, result.members().get(0).daily().get(0).trafficGb());
        assertEquals(90L, result.members().get(0).daily().get(0).minutes());
    }

    @Test
    void getStatisticsArchivedPeriodReturnsDailyBreakdown() {
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 2L, MemberRole.MEMBER)));

        List<GroupMemberEntity> active = List.of(
            member(5L, 1L, MemberRole.OWNER),
            member(5L, 2L, MemberRole.MEMBER));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(active);
        when(userRepo.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(archiveRepo.findByGroupIdAndPeriodId(5L, 10L))
            .thenReturn(Optional.of(archive(5L, 10L, 100L, 10d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 10L, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)))
            .thenReturn(List.of(
                daily(1L, 5L, 10L, ResourceType.TRAFFIC, LocalDate.of(2026, 10, 10), 3d),
                daily(2L, 5L, 10L, ResourceType.TRAFFIC, LocalDate.of(2026, 10, 10), 1d),
                daily(1L, 5L, 10L, ResourceType.MINUTES, LocalDate.of(2026, 10, 10), 30d),
                daily(2L, 5L, 10L, ResourceType.MINUTES, LocalDate.of(2026, 10, 10), 10d)));

        StatisticsResponse result = svc.getStatistics(5L, 2L, 10L, null);

        assertTrue(result.isArchived());
        assertEquals(10L, result.periodId());
        assertEquals(1, result.members().size());
        assertEquals(2L, result.members().get(0).userId());
        assertEquals(1d, result.members().get(0).totalTrafficGb());
        assertEquals(10L, result.members().get(0).totalMinutes());
        assertEquals(1, result.members().get(0).daily().size());
        assertEquals(LocalDate.of(2026, 10, 10), result.members().get(0).daily().get(0).date());
        assertEquals(1d, result.members().get(0).daily().get(0).trafficGb());
        assertEquals(10L, result.members().get(0).daily().get(0).minutes());
    }

    @Test
    void getStatisticsArchivedPeriodFallsBackToArchiveTotalsWithoutDailyRows() {
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 2L, MemberRole.MEMBER)));

        List<GroupMemberEntity> active = List.of(
            member(5L, 1L, MemberRole.OWNER),
            member(5L, 2L, MemberRole.MEMBER));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(active);
        when(userRepo.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 10L, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)))
            .thenReturn(List.of());
        when(archiveRepo.findByGroupIdAndPeriodId(5L, 10L))
            .thenReturn(Optional.of(archive(5L, 10L, 100L, 10d)));

        StatisticsResponse result = svc.getStatistics(5L, 2L, 10L, null);

        assertTrue(result.isArchived());
        assertEquals(10L, result.periodId());
        assertEquals(1, result.members().size());
        assertEquals(2L, result.members().get(0).userId());
        assertEquals(5d, result.members().get(0).totalTrafficGb());
        assertEquals(50L, result.members().get(0).totalMinutes());
        assertTrue(result.members().get(0).daily().isEmpty());
    }

    @Test
    void getStatisticsRejectsNonMember() {
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        assertThrows(
            AuthorizationException.class,
            () -> svc.getStatistics(5L, 9L, null, null));
    }

    @Test
    void getStatisticsRejectsUnknownPeriod() {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 1L, MemberRole.OWNER)));

        BusinessRuleViolationException ex = assertThrows(
            BusinessRuleViolationException.class,
            () -> svc.getStatistics(5L, 1L, 9L, null));

        assertEquals("PERIOD_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }

    @Test
    void getStatisticsRejectsInvalidResourceType() {
        BusinessRuleViolationException ex = assertThrows(
            BusinessRuleViolationException.class,
            () -> svc.getStatistics(5L, 1L, 11L, "GB"));

        assertEquals("VALIDATION_ERROR", ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void getStatisticsAllowsAdminWithoutMembershipCheck() {
        AuthContext.set(new AuthContext.UserContext(9L, "ADMIN"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(5L, 1L, MemberRole.OWNER)));
        when(userRepo.findByIdIn(List.of(1L))).thenReturn(List.of(user(1L)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of());

        StatisticsResponse result = svc.getStatistics(5L, 9L, null, null);

        assertEquals(1, result.members().size());
        assertEquals(1L, result.members().get(0).userId());
        assertTrue(result.members().get(0).daily().isEmpty());
        verify(memberRepo, never())
            .findByGroupIdAndUserIdAndStatus(eq(5L), eq(9L), eq(MemberStatus.ACTIVE));
    }
}