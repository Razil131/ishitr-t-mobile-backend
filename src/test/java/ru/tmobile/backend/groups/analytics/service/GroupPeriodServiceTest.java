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
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.PeriodInfo;
import ru.tmobile.backend.groups.analytics.dto.PeriodListResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@ExtendWith(MockitoExtension.class)
class GroupPeriodServiceTest {
    @Mock GroupSubscriptionRepository subscriptionRepo;
    @Mock ServicePackageRepository packageRepo;
    @Mock GroupMemberRepository memberRepo;
    @Mock VirtualClockService clock;
    @Mock FamilyGroupRepository groupRepo;

    GroupPeriodService svc;

    @BeforeEach
    void setUp() {
        svc = new GroupPeriodService(subscriptionRepo, packageRepo, memberRepo, clock, groupRepo);
        lenient().when(clock.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
    }

    @AfterEach
    void cleanAuthContext() {
        AuthContext.clear();
    }

    private FamilyGroupEntity activeGroup(Long groupId) {
        FamilyGroupEntity g = new FamilyGroupEntity();
        g.setId(groupId);
        g.setOwnerId(1L);
        g.setStatus(GroupStatus.ACTIVE);
        g.setCreatedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return g;
    }

    private GroupMemberEntity member(Long groupId, Long userId) {
        GroupMemberEntity m = new GroupMemberEntity();
        m.setGroupId(groupId);
        m.setUserId(userId);
        m.setStatus(MemberStatus.ACTIVE);
        return m;
    }

    private ServicePackageEntity pkg(Long id, String name, Double traffic, Long minutes) {
        ServicePackageEntity p = new ServicePackageEntity();
        p.setId(id);
        p.setName(name);
        p.setTotalTraffic(traffic);
        p.setTotalMinutes(minutes);
        return p;
    }

    private GroupSubscriptionEntity subscription(
            Long groupId, Long packageId, OffsetDateTime start, OffsetDateTime end) {
        GroupSubscriptionEntity s = new GroupSubscriptionEntity();
        s.setGroupId(groupId);
        s.setPackageId(packageId);
        s.setPeriodStart(start);
        s.setPeriodEnd(end);
        return s;
    }

    @Test
    void getPeriodsReturnsSortedPeriodsWithCurrentMarkedActive() {
        OffsetDateTime now = OffsetDateTime.of(2026, 11, 15, 12, 0, 0, 0, ZoneOffset.UTC);
        when(groupRepo.findById(5L)).thenReturn(Optional.of(activeGroup(5L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(5L, 9L)));
        when(clock.instant()).thenReturn(now.toInstant());
        when(packageRepo.findAll()).thenReturn(List.of(pkg(100L, "Бюджетный", 30.72, 1500L)));
        when(subscriptionRepo.findByGroupIdOrderByPeriodStartDesc(5L)).thenReturn(List.of(
            subscription(5L, 100L,
                OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 10, 31, 23, 59, 59, 0, ZoneOffset.UTC)),
            subscription(5L, 100L,
                OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.UTC))
        ));

        PeriodListResponse result = svc.getPeriods(5L, 9L);

        assertEquals(5L, result.groupId());
        assertEquals(2, result.periods().size());
        PeriodInfo current = result.periods().get(0);
        assertEquals(11L, current.periodId());
        assertEquals("ACTIVE", current.status());
        assertTrue(current.isCurrent());
        assertEquals(100L, current.packageId());
        assertEquals("Бюджетный", current.packageName());
        assertEquals(30.72, current.totalTrafficGb());
        assertEquals(1500L, current.totalMinutes());
        PeriodInfo archived = result.periods().get(1);
        assertEquals(10L, archived.periodId());
        assertEquals("ARCHIVED", archived.status());
        assertFalse(archived.isCurrent());
    }

    @Test
    void getPeriodsAllowsAdminWithoutMembership() {
        AuthContext.set(new AuthContext.UserContext(9L, "ADMIN"));
        OffsetDateTime now = OffsetDateTime.of(2026, 11, 15, 12, 0, 0, 0, ZoneOffset.UTC);
        when(groupRepo.findById(5L)).thenReturn(Optional.of(activeGroup(5L)));
        when(clock.instant()).thenReturn(now.toInstant());
        when(packageRepo.findAll()).thenReturn(List.of());
        when(subscriptionRepo.findByGroupIdOrderByPeriodStartDesc(5L)).thenReturn(List.of());

        PeriodListResponse result = svc.getPeriods(5L, 9L);

        assertEquals(5L, result.groupId());
        assertTrue(result.periods().isEmpty());
        verify(memberRepo, never())
            .findByGroupIdAndUserIdAndStatus(eq(5L), eq(9L), eq(MemberStatus.ACTIVE));
    }

    @Test
    void getPeriodsThrows404WhenGroupNotFound() {
        when(groupRepo.findById(5L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(
            BusinessRuleViolationException.class, () -> svc.getPeriods(5L, 9L));

        assertEquals("GROUP_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }

    @Test
    void getPeriodsThrows409WhenGroupDisbanded() {
        FamilyGroupEntity group = activeGroup(5L);
        group.setStatus(GroupStatus.DISBANDED);
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group));

        BusinessRuleViolationException ex = assertThrows(
            BusinessRuleViolationException.class, () -> svc.getPeriods(5L, 9L));

        assertEquals("GROUP_DISBANDED", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
    }

    @Test
    void getPeriodsThrows403ForNonMember() {
        when(groupRepo.findById(5L)).thenReturn(Optional.of(activeGroup(5L)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        AuthorizationException ex = assertThrows(
            AuthorizationException.class, () -> svc.getPeriods(5L, 9L));

        assertEquals("FORBIDDEN", ex.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getHttpStatus());
        verify(clock, never()).instant();
    }
}