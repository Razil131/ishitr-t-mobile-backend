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
import ru.tmobile.backend.groups.analytics.dto.ForecastResponse;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class GroupForecastServiceTest {
    @Mock FamilyGroupRepository groupRepo;
    @Mock GroupMemberRepository memberRepo;
    @Mock UserRepository userRepo;
    @Mock GroupPackageBalanceRepository balanceRepo;
    @Mock DailyUsageStatRepository dailyRepo;
    @Mock UserLimitRepository limitRepo;
    @Mock VirtualClockService clock;

    GroupForecastService svc;

    private static final ZoneId MSK = ZoneId.of("Europe/Moscow");

    @BeforeEach
    void setUp() {
        svc = new GroupForecastService(memberRepo, groupRepo, userRepo, dailyRepo, balanceRepo, limitRepo, clock);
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

    private DailyUsageStatEntity daily(long userId, ResourceType type, LocalDate date, double amount) {
        DailyUsageStatEntity row = new DailyUsageStatEntity();
        row.setUserId(userId);
        row.setGroupId(5L);
        row.setPeriodId(11L);
        row.setResourceType(type);
        row.setDate(date);
        row.setAmount(amount);
        return row;
    }

    private GroupPackageBalanceEntity balance(long groupId, long periodId, long minutes, double traffic) {
        GroupPackageBalanceEntity b = new GroupPackageBalanceEntity();
        b.setGroupId(groupId);
        b.setPeriodId(periodId);
        b.setRemainingMinutes(minutes);
        b.setRemainingTraffic(traffic);
        return b;
    }

    private UserLimitEntity limit(long userId, long groupId, ResourceType type, double value, boolean blocked) {
        UserLimitEntity l = new UserLimitEntity();
        l.setUserId(userId);
        l.setGroupId(groupId);
        l.setResourceType(type);
        l.setLimitValue(value);
        l.setIsBlocked(blocked);
        return l;
    }

    @Test
    void getForecastDefaultsToTrafficAndCalculatesReliableDate() {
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
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.of(balance(5L, 11L, 500L, 18.5d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 1.0d),
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 11), 1.5d),
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 12), 0.5d),
                daily(2L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 0.5d),
                daily(2L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 11), 0.5d),
                daily(2L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 12), 0.5d)));
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC))
            .thenReturn(List.of(
                limit(1L, 5L, ResourceType.TRAFFIC, 10d, false),
                limit(2L, 5L, ResourceType.TRAFFIC, 5d, false)));

        ForecastResponse result = svc.getForecast(5L, 1L, null);

        assertEquals(5L, result.groupId());
        assertEquals("TRAFFIC", result.resourceType());
        assertEquals(18.5d, result.remaining());
        assertTrue(result.isReliable());
        // groupTotal = 4.5, days = 3, avg = 1.5 -> 18.5 / 1.5 ≈ 12.33 -> round = 12 -> 2026-11-27
        assertEquals(LocalDate.of(2026, 11, 27), result.predictedExhaustionDate());
        assertEquals(
            OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.ofHours(3)),
            result.periodEnd());

        assertEquals(2, result.members().size());
        // user1: total=3.0, days=3, avg=1.0, remaining=10-3=7 -> 7/1 = 7 days -> 2026-11-22
        assertEquals(1.0d, result.members().get(0).avgDailyConsumption());
        assertEquals(LocalDate.of(2026, 11, 22), result.members().get(0).predictedExhaustionDate());
        assertTrue(result.members().get(0).isReliable());
        // user2: total=1.5, days=3, avg=0.5, remaining=5-1.5=3.5 -> 3.5/0.5 = 7 days -> 2026-11-22
        assertEquals(0.5d, result.members().get(1).avgDailyConsumption());
        assertEquals(LocalDate.of(2026, 11, 22), result.members().get(1).predictedExhaustionDate());
        assertTrue(result.members().get(1).isReliable());
    }

    @Test
    void getForecastUnreliableWhenLessThanThreeDays() {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 1L, MemberRole.OWNER)));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(5L, 1L, MemberRole.OWNER)));
        when(userRepo.findByIdIn(List.of(1L))).thenReturn(List.of(user(1L)));
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.of(balance(5L, 11L, 0L, 20d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 2.0d)));
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC))
            .thenReturn(List.of(limit(1L, 5L, ResourceType.TRAFFIC, 10d, false)));

        ForecastResponse result = svc.getForecast(5L, 1L, null);

        assertFalse(result.isReliable());
        assertEquals(LocalDate.of(2026, 11, 30), result.predictedExhaustionDate());
        assertEquals(1, result.members().size());
        assertFalse(result.members().get(0).isReliable());
        assertEquals(LocalDate.of(2026, 11, 30), result.members().get(0).predictedExhaustionDate());
    }

    @Test
    void getForecastForMemberReturnsOnlySelf() {
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 2L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 2L, MemberRole.MEMBER)));
        List<GroupMemberEntity> active = List.of(
            member(5L, 1L, MemberRole.OWNER),
            member(5L, 2L, MemberRole.MEMBER));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(active);
        when(userRepo.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.of(balance(5L, 11L, 0L, 5d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of());
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC))
            .thenReturn(List.of(limit(2L, 5L, ResourceType.TRAFFIC, 5d, false)));

        ForecastResponse result = svc.getForecast(5L, 2L, "TRAFFIC");

        assertEquals(1, result.members().size());
        assertEquals(2L, result.members().get(0).userId());
        assertFalse(result.members().get(0).isReliable());
    }

    @Test
    void getForecastBlockedMemberReturnsPeriodEnd() {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 1L, MemberRole.OWNER)));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(5L, 1L, MemberRole.OWNER)));
        when(userRepo.findByIdIn(List.of(1L))).thenReturn(List.of(user(1L)));
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.of(balance(5L, 11L, 0L, 10d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 1d),
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 11), 1d),
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 12), 1d)));
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC))
            .thenReturn(List.of(limit(1L, 5L, ResourceType.TRAFFIC, 1d, true)));

        ForecastResponse result = svc.getForecast(5L, 1L, null);

        assertEquals(1, result.members().size());
        assertFalse(result.members().get(0).isReliable());
        assertEquals(LocalDate.of(2026, 11, 30), result.members().get(0).predictedExhaustionDate());
    }

    @Test
    void getForecastRejectsInvalidResourceType() {
        BusinessRuleViolationException ex = assertThrows(
            BusinessRuleViolationException.class,
            () -> svc.getForecast(5L, 1L, "GB"));
        assertEquals("VALIDATION_ERROR", ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void getForecastRejectsNonMember() {
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        assertThrows(
            AuthorizationException.class,
            () -> svc.getForecast(5L, 9L, null));
    }

    @Test
    void getForecastAllowsAdminWithoutMembershipCheck() {
        AuthContext.set(new AuthContext.UserContext(9L, "ADMIN"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(5L, 1L, MemberRole.OWNER)));
        when(userRepo.findByIdIn(List.of(1L))).thenReturn(List.of(user(1L)));
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.empty());
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of());
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.TRAFFIC))
            .thenReturn(List.of());

        ForecastResponse result = svc.getForecast(5L, 9L, null);

        assertEquals(1, result.members().size());
        assertFalse(result.isReliable());
        verify(memberRepo, never())
            .findByGroupIdAndUserIdAndStatus(eq(5L), eq(9L), eq(MemberStatus.ACTIVE));
    }

    @Test
    void getForecastMinutesUsesMinutesBucket() {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(clock.instant()).thenReturn(now().toInstant());
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group(5L, 1L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 1L, MemberRole.OWNER)));
        when(memberRepo.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(5L, 1L, MemberRole.OWNER)));
        when(userRepo.findByIdIn(List.of(1L))).thenReturn(List.of(user(1L)));
        when(balanceRepo.findByGroupIdAndPeriodId(5L, 11L)).thenReturn(Optional.of(balance(5L, 11L, 300L, 99d)));
        when(dailyRepo.findByGroupIdAndPeriodIdAndDateBetween(
            5L, 11L, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
            .thenReturn(List.of(
                daily(1L, ResourceType.MINUTES, LocalDate.of(2026, 11, 10), 10d),
                daily(1L, ResourceType.MINUTES, LocalDate.of(2026, 11, 11), 20d),
                daily(1L, ResourceType.MINUTES, LocalDate.of(2026, 11, 12), 30d),
                daily(1L, ResourceType.TRAFFIC, LocalDate.of(2026, 11, 10), 5d)));
        when(limitRepo.findAllByGroupIdAndResourceType(5L, ResourceType.MINUTES))
            .thenReturn(List.of(limit(1L, 5L, ResourceType.MINUTES, 200d, false)));

        ForecastResponse result = svc.getForecast(5L, 1L, "MINUTES");

        assertEquals("MINUTES", result.resourceType());
        assertEquals(300d, result.remaining());
        // group avg (minutes) = 60 / 3 = 20 -> 300 / 20 = 15 days -> 2026-11-30
        assertEquals(20d, result.avgDailyConsumption());
        assertEquals(LocalDate.of(2026, 11, 30), result.predictedExhaustionDate());
        assertTrue(result.isReliable());
        // member: total=60, avg=20, limit=200, remaining=140 -> 140/20=7 -> 2026-11-22
        assertEquals(20d, result.members().get(0).avgDailyConsumption());
        assertEquals(LocalDate.of(2026, 11, 22), result.members().get(0).predictedExhaustionDate());
    }
}