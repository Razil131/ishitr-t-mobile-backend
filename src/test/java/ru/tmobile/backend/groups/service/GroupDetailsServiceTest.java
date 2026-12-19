package ru.tmobile.backend.groups.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.billing.service.BillingPeriodService;
import ru.tmobile.backend.groups.dto.GroupDetailResponse;
import ru.tmobile.backend.groups.dto.GroupLimitsResponse;
import ru.tmobile.backend.groups.dto.GroupMemberDetail;
import ru.tmobile.backend.groups.dto.MemberLimits;
import ru.tmobile.backend.groups.dto.UserLimitDetail;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.OwnershipTransferRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

class GroupDetailsServiceTest {
    GroupMemberRepository memberRepository;
    UserRepository userRepository;
    UserLimitRepository userLimitRepository;
    UserUsageRepository userUsageRepository;
    GroupSubscriptionRepository groupSubscriptionRepository;
    ServicePackageRepository servicePackageRepository;
    OwnershipTransferRepository ownershipTransferRepository;
    BillingPeriodService billingPeriodService;
    VirtualClockService virtualClockService;
    GroupDetailsService service;

    @BeforeEach void up() {
        memberRepository = mock(GroupMemberRepository.class);
        userRepository = mock(UserRepository.class);
        userLimitRepository = mock(UserLimitRepository.class);
        userUsageRepository = mock(UserUsageRepository.class);
        groupSubscriptionRepository = mock(GroupSubscriptionRepository.class);
        servicePackageRepository = mock(ServicePackageRepository.class);
        ownershipTransferRepository = mock(OwnershipTransferRepository.class);
        billingPeriodService = mock(BillingPeriodService.class);
        virtualClockService = mock(VirtualClockService.class);
        when(virtualClockService.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));
        service = new GroupDetailsService(
            memberRepository, userRepository, userLimitRepository, userUsageRepository,
            groupSubscriptionRepository, servicePackageRepository, ownershipTransferRepository,
            billingPeriodService, virtualClockService);
    }

    @AfterEach void tearDown() {
        AuthContext.clear();
    }

    private FamilyGroupEntity group() {
        FamilyGroupEntity g = new FamilyGroupEntity();
        g.setId(10L);
        g.setOwnerId(1L);
        g.setStatus(FamilyGroupEntity.GroupStatus.ACTIVE);
        g.setCreatedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return g;
    }

    private GroupMemberEntity member(long userId, MemberRole role, MemberStatus status) {
        GroupMemberEntity m = new GroupMemberEntity();
        m.setGroupId(10L);
        m.setUserId(userId);
        m.setRole(role);
        m.setStatus(status);
        m.setJoinedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return m;
    }

    private UserEntity user(long id, String phone, String name) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setPhoneNumber(phone);
        u.setName(name);
        return u;
    }

    private UserLimitEntity limit(long userId, ResourceType type, double value, boolean blocked) {
        UserLimitEntity l = new UserLimitEntity();
        l.setUserId(userId);
        l.setGroupId(10L);
        l.setResourceType(type);
        l.setLimitValue(value);
        l.setIsBlocked(blocked);
        return l;
    }

    private UserUsageEntity usage(long userId, ResourceType type, double used) {
        UserUsageEntity u = new UserUsageEntity();
        u.setUserId(userId);
        u.setGroupId(10L);
        u.setResourceType(type);
        u.setPeriodId(1L);
        u.setUsedValue(used);
        return u;
    }

    private void stubPackage(double traffic, long minutes) {
        OffsetDateTime start = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        GroupSubscriptionEntity sub = new GroupSubscriptionEntity();
        sub.setGroupId(10L);
        sub.setPackageId(100L);
        sub.setPeriodStart(start);
        sub.setPeriodEnd(end);

        ServicePackageEntity pkg = new ServicePackageEntity();
        pkg.setId(100L);
        pkg.setName("Family");
        pkg.setTotalTraffic(traffic);
        pkg.setTotalMinutes(minutes);

        when(groupSubscriptionRepository.findActiveByGroupId(eq(10L), any())).thenReturn(Optional.of(sub));
        when(servicePackageRepository.findById(100L)).thenReturn(Optional.of(pkg));
    }

    private UserLimitDetail findLimit(GroupMemberDetail member, ResourceType type) {
        return member.limits().stream()
            .filter(l -> l.resourceType().equals(type.name()))
            .findFirst()
            .orElseThrow();
    }

    @Test void buildsGroupDetailWithMembersLimitsAndPackage() {
        when(virtualClockService.instant()).thenReturn(
            OffsetDateTime.of(2026, 1, 15, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(
                member(1L, MemberRole.OWNER, MemberStatus.ACTIVE),
                member(2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        when(userRepository.findByIdIn(List.of(1L, 2L)))
            .thenReturn(List.of(user(1L, "+7001", "Иван"), user(2L, "+7002", "Пётр")));
        stubPackage(50d, 1000L);
        when(userLimitRepository.findAllByGroupId(10L)).thenReturn(List.of(
            limit(1L, ResourceType.TRAFFIC, 20d, false),
            limit(1L, ResourceType.MINUTES, 1000L, true),
            limit(2L, ResourceType.TRAFFIC, 50d, false)));
        when(userUsageRepository.findAllByGroupIdAndPeriodId(10L, 1L)).thenReturn(List.of(
            usage(1L, ResourceType.TRAFFIC, 12.5),
            usage(2L, ResourceType.MINUTES, 300d)));

        GroupDetailResponse result = service.toDetailResponse(group());

        assertThat(result.groupId()).isEqualTo(10L);
        assertThat(result.OwnerId()).isEqualTo(1L);
        assertThat(result.status()).isEqualTo(FamilyGroupEntity.GroupStatus.ACTIVE);
        assertThat(result.memberCount()).isEqualTo(2);
        assertThat(result.name()).isNull();
        assertThat(result.transferPending()).isNull();
        assertThat(result.packageInfo()).isNotNull();
        assertThat(result.packageInfo().packageId()).isEqualTo(100L);
        assertThat(result.packageInfo().totalTrafficGb()).isEqualTo(50d);
        assertThat(result.packageInfo().totalMinutes()).isEqualTo(1000L);

        assertThat(result.members()).hasSize(2);
        GroupMemberDetail owner = result.members().get(0);
        assertThat(owner.userId()).isEqualTo(1L);
        assertThat(owner.phoneNumber()).isEqualTo("+7001");
        assertThat(owner.name()).isEqualTo("Иван");
        assertThat(owner.role()).isEqualTo("OWNER");
        assertThat(owner.status()).isEqualTo("ACTIVE");
        assertThat(owner.leftAt()).isNull();

        UserLimitDetail ownerTraffic = findLimit(owner, ResourceType.TRAFFIC);
        assertThat(ownerTraffic.status()).isEqualTo("ACTIVE");
        assertThat(ownerTraffic.limitValue()).isEqualTo(20d);
        assertThat(ownerTraffic.usedValue()).isEqualTo(12.5);

        UserLimitDetail ownerMinutes = findLimit(owner, ResourceType.MINUTES);
        assertThat(ownerMinutes.status()).isEqualTo("BLOCKED");
        assertThat(ownerMinutes.limitValue()).isEqualTo(1000d);

        GroupMemberDetail second = result.members().get(1);
        UserLimitDetail noLimit = findLimit(second, ResourceType.MINUTES);
        assertThat(noLimit.status()).isEqualTo("NOT_SET");
        assertThat(noLimit.limitValue()).isEqualTo(1000d);
        assertThat(noLimit.usedValue()).isEqualTo(300d);

        UserLimitDetail fullLimit = findLimit(second, ResourceType.TRAFFIC);
        assertThat(fullLimit.status()).isEqualTo("NOT_SET");
        assertThat(fullLimit.limitValue()).isEqualTo(50d);
    }

    @Test void detailResponseContainsOnlyActiveMembers() {
        when(virtualClockService.instant()).thenReturn(Instant.parse("2026-04-10T00:00:00Z"));
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(
                member(1L, MemberRole.OWNER, MemberStatus.ACTIVE),
                member(2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        when(userRepository.findByIdIn(List.of(1L, 2L)))
            .thenReturn(List.of(user(1L, "+7001", "Иван"), user(2L, "+7002", "Пётр")));
        when(userLimitRepository.findAllByGroupId(10L)).thenReturn(List.of());
        when(userUsageRepository.findAllByGroupIdAndPeriodId(10L, 4L)).thenReturn(List.of());
        stubPackage(50d, 1000L);

        GroupDetailResponse result = service.toDetailResponse(group());

        verify(billingPeriodService).ensureCurrentPeriod(eq(10L), any());
        assertThat(result.packageInfo()).isNotNull();
        assertThat(result.packageInfo().packageId()).isEqualTo(100L);
        assertThat(result.members()).hasSize(2);
        assertThat(result.members()).allMatch(m -> m.status().equals("ACTIVE"));
        assertThat(result.memberCount()).isEqualTo(2);
        verify(memberRepository).findByGroupIdAndStatus(10L, MemberStatus.ACTIVE);
        verify(memberRepository, never()).findByGroupId(10L);
    }

    @Test void toLimitResponseOwnerSeesAllActiveMembers() {
        when(virtualClockService.instant()).thenReturn(
            OffsetDateTime.of(2026, 4, 10, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(
                member(1L, MemberRole.OWNER, MemberStatus.ACTIVE),
                member(2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        when(userRepository.findByIdIn(List.of(1L, 2L)))
            .thenReturn(List.of(user(1L, "+7001", "Иван"), user(2L, "+7002", "Пётр")));
        stubPackage(50d, 1000L);
        when(userLimitRepository.findAllByGroupId(10L)).thenReturn(List.of(
            limit(1L, ResourceType.TRAFFIC, 20d, false),
            limit(2L, ResourceType.MINUTES, 500d, true)));
        when(userUsageRepository.findAllByGroupIdAndPeriodId(10L, 4L)).thenReturn(List.of(
            usage(1L, ResourceType.TRAFFIC, 5d),
            usage(2L, ResourceType.MINUTES, 300d)));

        GroupLimitsResponse result = service.toLimitResponse(group(), 1L);

        assertThat(result.groupId()).isEqualTo(10L);
        assertThat(result.members()).hasSize(2);

        MemberLimits owner = result.members().get(0);
        assertThat(owner.userId()).isEqualTo(1L);
        assertThat(owner.phoneNumber()).isEqualTo("+7001");
        assertThat(owner.name()).isEqualTo("Иван");
        assertThat(owner.role()).isEqualTo("OWNER");

        UserLimitDetail ownerTraffic = owner.limits().stream()
            .filter(l -> l.resourceType().equals("TRAFFIC")).findFirst().orElseThrow();
        assertThat(ownerTraffic.status()).isEqualTo("ACTIVE");
        assertThat(ownerTraffic.limitValue()).isEqualTo(20d);
        assertThat(ownerTraffic.usedValue()).isEqualTo(5d);

        UserLimitDetail ownerMinutes = owner.limits().stream()
            .filter(l -> l.resourceType().equals("MINUTES")).findFirst().orElseThrow();
        assertThat(ownerMinutes.status()).isEqualTo("NOT_SET");
        assertThat(ownerMinutes.limitValue()).isEqualTo(1000d); // 100% тарифа
    }

    @Test void toLimitResponseMemberSeesOnlySelf() {
        AuthContext.set(new AuthContext.UserContext(2L, "USER"));
        when(virtualClockService.instant()).thenReturn(
            OffsetDateTime.of(2026, 1, 15, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(
                member(1L, MemberRole.OWNER, MemberStatus.ACTIVE),
                member(2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        when(userRepository.findByIdIn(List.of(2L)))
            .thenReturn(List.of(user(2L, "+7002", "Пётр")));
        stubPackage(50d, 1000L);
        when(userLimitRepository.findAllByGroupId(10L)).thenReturn(List.of());
        when(userUsageRepository.findAllByGroupIdAndPeriodId(10L, 1L)).thenReturn(List.of());

        GroupLimitsResponse result = service.toLimitResponse(group(), 2L);

        assertThat(result.members()).hasSize(1);
        assertThat(result.members().get(0).userId()).isEqualTo(2L);
        assertThat(result.members().get(0).role()).isEqualTo("MEMBER");
        // Оба лимита NOT_SET = 100% тарифа
        result.members().get(0).limits().forEach(l -> {
            assertThat(l.status()).isEqualTo("NOT_SET");
        });
        UserLimitDetail traffic = result.members().get(0).limits().stream()
            .filter(l -> l.resourceType().equals("TRAFFIC")).findFirst().orElseThrow();
        assertThat(traffic.limitValue()).isEqualTo(50d);
    }

    @Test void toLimitResponseThrowsForbiddenForNonMember() {
        AuthContext.set(new AuthContext.UserContext(99L, "USER"));
        when(virtualClockService.instant()).thenReturn(
            OffsetDateTime.of(2026, 1, 15, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(1L, MemberRole.OWNER, MemberStatus.ACTIVE)));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.toLimitResponse(group(), 99L))
            .isInstanceOf(BusinessRuleViolationException.class)
            .satisfies(ex -> {
                BusinessRuleViolationException br = (BusinessRuleViolationException) ex;
                assertThat(br.getErrorCode()).isEqualTo("FORBIDDEN");
                assertThat(br.getHttpStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
    }

    @Test void toLimitResponseMarksBlockedWhenLimitIsBlocked() {
        when(virtualClockService.instant()).thenReturn(
            OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());
        when(memberRepository.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE))
            .thenReturn(List.of(member(1L, MemberRole.OWNER, MemberStatus.ACTIVE)));
        when(userRepository.findByIdIn(List.of(1L)))
            .thenReturn(List.of(user(1L, "+7001", "Иван")));
        stubPackage(50d, 1000L);
        when(userLimitRepository.findAllByGroupId(10L)).thenReturn(List.of(
            limit(1L, ResourceType.TRAFFIC, 10d, true))); // isBlocked = true
        when(userUsageRepository.findAllByGroupIdAndPeriodId(10L, 2L)).thenReturn(List.of(
            usage(1L, ResourceType.TRAFFIC, 10d)));

        GroupLimitsResponse result = service.toLimitResponse(group(), 1L);

        UserLimitDetail blocked = result.members().get(0).limits().stream()
            .filter(l -> l.resourceType().equals("TRAFFIC")).findFirst().orElseThrow();
        assertThat(blocked.status()).isEqualTo("BLOCKED");
        assertThat(blocked.limitValue()).isEqualTo(10d);
        assertThat(blocked.usedValue()).isEqualTo(10d);
    }
}
