package ru.tmobile.backend.groups.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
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
import ru.tmobile.backend.groups.dto.OwnershipTransferInfo;
import ru.tmobile.backend.groups.dto.PackageInfo;
import ru.tmobile.backend.groups.dto.UserLimitDetail;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity.TransferStatus;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.OwnershipTransferRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class GroupDetailsService {
    private final GroupMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final UserLimitRepository userLimitRepository;
    private final UserUsageRepository userUsageRepository;
    private final GroupSubscriptionRepository groupSubscriptionRepository;
    private final ServicePackageRepository servicePackageRepository;
    private final OwnershipTransferRepository ownershipTransferRepository;
    private final BillingPeriodService billingPeriodService;
    private final VirtualClockService virtualClockService;

    public GroupLimitsResponse toLimitResponse(FamilyGroupEntity group, Long callerId) {
        ZoneId zone = virtualClockService.getZone();
        OffsetDateTime now = virtualClockService.instant().atZone(zone).toOffsetDateTime();
        long period = BillingPeriodService.periodId(now, zone);
        billingPeriodService.ensureCurrentPeriod(group.getId(), now);

        boolean isOwner = group.getOwnerId().equals(callerId);
        boolean roleFiltering = "USER".equalsIgnoreCase(AuthContext.getRole());
        List<GroupMemberEntity> members = memberRepository.findByGroupIdAndStatus(group.getId(), MemberStatus.ACTIVE)
            .stream()
            .filter(m -> !roleFiltering || isOwner || m.getUserId().equals(callerId))
            .toList();

        if (members.isEmpty()) {
            throw new BusinessRuleViolationException("FORBIDDEN", "User is not a member of group", HttpStatus.FORBIDDEN);
        }

        Map<Long, UserEntity> users = userRepository
            .findByIdIn(members.stream().map(GroupMemberEntity::getUserId).toList())
            .stream().collect(Collectors.toMap(UserEntity::getId, u->u));

        Map<String, UserLimitEntity> limitsByKeyMap = userLimitRepository.findAllByGroupId(group.getId())
            .stream()
            .collect(Collectors.toMap(
                l -> key(l.getUserId(), l.getResourceType()),
                l -> l,
                (a,b) -> a));
        
        Map<String, Double> usedByKey = userUsageRepository.findAllByGroupIdAndPeriodId(group.getId(), period)
            .stream()
            .collect(Collectors.toMap(
                u -> key(u.getUserId(), u.getResourceType()),
            UserUsageEntity::getUsedValue,
            (a,b) -> a));
        
        PackageInfo pkg = buildPackageInfo(group.getId(), now);
        double totalTraffic = pkg != null ? pkg.totalTrafficGb() : 0d;
        double totalMinutes = pkg != null ? pkg.totalMinutes() : 0d;

        List<MemberLimits> result = members.stream()
            .map(m -> new MemberLimits(
                m.getUserId(),
                users.get(m.getUserId()) != null ? users.get(m.getUserId()).getPhoneNumber() : null,
                users.get(m.getUserId()) != null ? users.get(m.getUserId()).getName() : null,
                m.getRole().name(),
                List.of(
                    toLimitDetail(m.getUserId(), ResourceType.TRAFFIC, limitsByKeyMap, usedByKey, totalTraffic),
                    toLimitDetail(m.getUserId(), ResourceType.MINUTES, limitsByKeyMap, usedByKey, totalMinutes)
                ))).toList();
        
        return new GroupLimitsResponse(group.getId(), result);
    }

    public GroupDetailResponse toDetailResponse(FamilyGroupEntity group) {
        ZoneId zone = virtualClockService.getZone();
        OffsetDateTime now = virtualClockService.instant().atZone(zone).toOffsetDateTime();
        long periodId = BillingPeriodService.periodId(now, zone);
        billingPeriodService.ensureCurrentPeriod(group.getId(), now);

        List<GroupMemberEntity> allMembers = memberRepository.findByGroupId(group.getId());
        Map<Long, UserEntity> users = userRepository
            .findByIdIn(allMembers.stream().map(GroupMemberEntity::getUserId).toList())
            .stream()
            .collect(Collectors.toMap(UserEntity::getId, u -> u));

        Map<String, UserLimitEntity> limitsByKey = userLimitRepository.findAllByGroupId(group.getId()).stream()
            .collect(Collectors.toMap(
                l -> key(l.getUserId(), l.getResourceType()),
                l -> l,
                (a, b) -> a));
        Map<String, Double> usedByKey = userUsageRepository.findAllByGroupIdAndPeriodId(group.getId(), periodId).stream()
            .collect(Collectors.toMap(
                u -> key(u.getUserId(), u.getResourceType()),
                UserUsageEntity::getUsedValue,
                (a, b) -> a));

        PackageInfo pkg = buildPackageInfo(group.getId(), now);
        double totalTraffic = pkg != null ? pkg.totalTrafficGb() : 0d;
        double totalMinutes = pkg != null ? pkg.totalMinutes().doubleValue() : 0d;

        List<GroupMemberDetail> members = allMembers.stream()
            .map(m -> toMemberDetail(m, users.get(m.getUserId()), limitsByKey, usedByKey, totalTraffic, totalMinutes))
            .toList();

        long activeCount = allMembers.stream()
            .filter(m -> m.getStatus() == GroupMemberEntity.MemberStatus.ACTIVE)
            .count();
        OwnershipTransferInfo transferPending = ownershipTransferRepository
            .findByGroupIdAndStatus(group.getId(), TransferStatus.PENDING)
            .filter(t -> t.getExpiresAt().isAfter(now))
            .map(OwnershipTransferInfo::from)
            .orElse(null);

        return new GroupDetailResponse(
            group.getId(),
            group.getName(),
            group.getOwnerId(),
            group.getStatus(),
            group.getCreatedAt(),
            (int) activeCount,
            transferPending,
            members,
            pkg
        );
    }

    private GroupMemberDetail toMemberDetail(GroupMemberEntity member, UserEntity user,
            Map<String, UserLimitEntity> limitsByKey, Map<String, Double> usedByKey,
            double totalTraffic, double totalMinutes) {
        List<UserLimitDetail> limits = List.of(
            toLimitDetail(member.getUserId(), ResourceType.TRAFFIC, limitsByKey, usedByKey, totalTraffic),
            toLimitDetail(member.getUserId(), ResourceType.MINUTES, limitsByKey, usedByKey, totalMinutes));

        String status = switch (member.getStatus()) {
            case ACTIVE -> "ACTIVE";
            case EXCLUDED -> "EXCLUDED";
            case LEAVE -> "LEFT";
        };

        return new GroupMemberDetail(
            member.getUserId(),
            user != null ? user.getPhoneNumber() : null,
            user != null ? user.getName() : null,
            member.getRole().name(),
            status,
            member.getJoinedAt(),
            member.getLeftAt(),
            limits);
    }

    private UserLimitDetail toLimitDetail(Long userId, ResourceType type,
            Map<String, UserLimitEntity> limitsByKey, Map<String, Double> usedByKey, double totalValue) {
        String k = key(userId, type);
        UserLimitEntity limit = limitsByKey.get(k);
        double used = usedByKey.getOrDefault(k, 0d);

        if (limit == null) {
            return new UserLimitDetail(type.name(), totalValue, used, "NOT_SET");
        }

        String status = Boolean.TRUE.equals(limit.getIsBlocked()) ? "BLOCKED"
            : (Double.compare(limit.getLimitValue(), totalValue) == 0 ? "NOT_SET" : "ACTIVE");
        return new UserLimitDetail(type.name(), limit.getLimitValue(), used, status);
    }

    private PackageInfo buildPackageInfo(Long groupId, OffsetDateTime now) {
        return groupSubscriptionRepository.findActiveByGroupId(groupId, now)
            .flatMap(sub -> servicePackageRepository.findById(sub.getPackageId())
                .map(pkg -> new PackageInfo(
                    pkg.getId(),
                    pkg.getName(),
                    pkg.getTotalTraffic(),
                    pkg.getTotalMinutes(),
                    sub.getPeriodStart(),
                    sub.getPeriodEnd())))
            .orElse(null);
    }

    private static String key(Long userId, ResourceType type) {
        return userId + ":" + type.name();
    }
}
