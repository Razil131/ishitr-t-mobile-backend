package ru.tmobile.backend.groups.analytics.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.DailyUsageEntry;
import ru.tmobile.backend.groups.analytics.dto.MemberUsageStat;
import ru.tmobile.backend.groups.analytics.dto.StatisticsResponse;
import ru.tmobile.backend.groups.analytics.entity.ArchivedPeriodUsageStatEntity;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.ArchivedPeriodUsageStatRepository;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@Service 
@RequiredArgsConstructor 
public class GroupStatisticsService {
    private static final YearMonth BASE_PERIOD = YearMonth.of(2026, 1);
    private static final ZoneOffset UTC = ZoneOffset.UTC;

    private final FamilyGroupRepository familyGroupRepository;
    private final GroupMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final GroupSubscriptionRepository subscriptionRepository;
    private final DailyUsageStatRepository dailyUsageRepository;
    private final ArchivedPeriodUsageStatRepository archivedRepository;
    private final VirtualClockService virtualClock;

    public StatisticsResponse getStatistics(Long groupId, Long callerId, Long periodId, String resourceTypeRaw) {
        ResourceType resourceType = parseResourceType(resourceTypeRaw);
        if (periodId != null && periodId < 1) {
            throw new BusinessRuleViolationException(
                "VALIDATION ERROR", "period_id must be at least 1", HttpStatus.BAD_REQUEST
            );
        }

        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));

        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
        }

        boolean isAdmin = "ADMIN".equals(AuthContext.getRole());
        if (!isAdmin) {
            boolean isMember = memberRepository
                .findByGroupIdAndUserIdAndStatus(groupId, callerId, MemberStatus.ACTIVE)
                .isPresent();
            if (!isMember) {
                throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
            }
        }

        OffsetDateTime now = virtualClock.instant().atZone(ZoneId.systemDefault()).toOffsetDateTime();
        long currentPeriodId = periodId(now);
        long targetPeriodId = periodId == null ? currentPeriodId : periodId;

        if (targetPeriodId > currentPeriodId || !periodExists(groupId, targetPeriodId, currentPeriodId)) {
            throw new BusinessRuleViolationException("PERIOD_NOT_FOUND", "Period not found: " + targetPeriodId, HttpStatus.NOT_FOUND);
        }

        boolean isArchived = targetPeriodId < currentPeriodId;
        YearMonth month = BASE_PERIOD.plusMonths(targetPeriodId - 1);
        OffsetDateTime periodStart = OffsetDateTime.of(month.atDay(1), LocalTime.MIDNIGHT, UTC);
        OffsetDateTime periodEnd = OffsetDateTime.of(month.atEndOfMonth(), LocalTime.of(23,59,59), UTC);

        List<GroupMemberEntity> allActive = memberRepository.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE);
        boolean showAll = isAdmin || group.getOwnerId().equals(callerId);
        List<GroupMemberEntity> visibleMembers = allActive.stream()
            .filter(m -> showAll || m.getUserId().equals(callerId))
            .toList();
        if (visibleMembers.isEmpty()) {
            throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
        }

        Map<Long, UserEntity> users = userRepository
            .findByIdIn(allActive.stream().map(GroupMemberEntity::getUserId).toList())
            .stream()
            .collect(Collectors.toMap(UserEntity::getId, u -> u , (a,b) -> a));
        
        List<DailyUsageStatEntity> rows = dailyUsageRepository.findByGroupIdAndPeriodIdAndDateBetween(
            groupId, targetPeriodId, periodStart.toLocalDate(), periodEnd.toLocalDate());
        
        List<MemberUsageStat> members = isArchived 
            ? buildArchivedMembers(groupId, targetPeriodId, allActive, visibleMembers, users, rows, resourceType)
            : buildCurrentMembers(visibleMembers, users, rows, resourceType);
        
        return new StatisticsResponse(groupId, targetPeriodId, periodStart, periodEnd, isArchived, members);
    }

    private static ResourceType parseResourceType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ResourceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessRuleViolationException(
                "VALIDATION_ERROR", "Invalid resource_type: " + raw, HttpStatus.BAD_REQUEST);
        }
    }

    private static long periodId(OffsetDateTime dateTime) {
        return ChronoUnit.MONTHS.between(BASE_PERIOD, YearMonth.from(dateTime)) + 1;
    }

    private boolean periodExists(Long groupId, long targetPeriodId, long currentPeriodId) {
        if (targetPeriodId == currentPeriodId) {
            return true;
        }
        boolean subscribed = subscriptionRepository.findByGroupIdOrderByPeriodStartDesc(groupId).stream()
            .anyMatch(s -> periodId(s.getPeriodStart()) == targetPeriodId);
        return subscribed || archivedRepository.findByGroupIdAndPeriodId(groupId, targetPeriodId).isPresent();
    }

    private List<MemberUsageStat> buildCurrentMembers(
            List<GroupMemberEntity> visibleMembers,
            Map<Long, UserEntity> users,
            List<DailyUsageStatEntity> rows,
            ResourceType resourceType) {
        Map<Long, Map<LocalDate, double[]>> byUserDay = new HashMap<>();
        for (DailyUsageStatEntity row : rows) {
            if (resourceType != null && row.getResourceType() != resourceType) {
                continue;
            }
            double[] day = byUserDay
                .computeIfAbsent(row.getUserId(), k -> new HashMap<>())
                .computeIfAbsent(row.getDate(), k -> new double[2]);
            if (row.getResourceType() == ResourceType.TRAFFIC) {
                day[0] += amount(row);
            } else {
                day[1] += amount(row);
            }
        }

        List<MemberUsageStat> result = new ArrayList<>();
        for (GroupMemberEntity member : visibleMembers) {
            Map<LocalDate, double[]> days = byUserDay.getOrDefault(member.getUserId(), Map.of());
            double totalTraffic = 0d;
            double totalMinutes = 0d;
            List<DailyUsageEntry> daily = new ArrayList<>();
            for (Map.Entry<LocalDate, double[]> entry : new TreeMap<>(days).entrySet()) {
                double traffic = resourceType == ResourceType.MINUTES ? 0d : entry.getValue()[0];
                double minutes = resourceType == ResourceType.TRAFFIC ? 0d : entry.getValue()[1];
                totalTraffic += traffic;
                totalMinutes += minutes;
                daily.add(new DailyUsageEntry(entry.getKey(), traffic, Math.round(minutes)));
            }
            result.add(toMemberStat(member, users, totalTraffic, Math.round(totalMinutes), daily));
        }
        return result;
    }

    private List<MemberUsageStat> buildArchivedMembers(
            Long groupId,
            long targetPeriodId,
            List<GroupMemberEntity> allActive,
            List<GroupMemberEntity> visibleMembers,
            Map<Long, UserEntity> users,
            List<DailyUsageStatEntity> rows,
            ResourceType resourceType) {
        ArchivedPeriodUsageStatEntity archive = archivedRepository
            .findByGroupIdAndPeriodId(groupId, targetPeriodId)
            .orElse(null);

        double groupTraffic = archive == null || resourceType == ResourceType.MINUTES
            ? 0d
            : amount(archive.getTotalTraffic());
        double groupMinutes = archive == null || resourceType == ResourceType.TRAFFIC
            ? 0d
            : (archive.getTotalMinutes() == null ? 0d : archive.getTotalMinutes().doubleValue());

        Map<Long, double[]> weights = new HashMap<>();
        for (DailyUsageStatEntity row : rows) {
            if (resourceType != null && row.getResourceType() != resourceType) {
                continue;
            }
            double[] weight = weights.computeIfAbsent(row.getUserId(), k -> new double[2]);
            if (row.getResourceType() == ResourceType.TRAFFIC) {
                weight[0] += amount(row);
            } else {
                weight[1] += amount(row);
            }
        }

        double trafficWeight = weights.values().stream().mapToDouble(w -> w[0]).sum();
        double minutesWeight = weights.values().stream().mapToDouble(w -> w[1]).sum();
        int activeCount = Math.max(allActive.size(), 1);

        List<MemberUsageStat> result = new ArrayList<>();
        for (GroupMemberEntity member : visibleMembers) {
            double[] weight = weights.getOrDefault(member.getUserId(), new double[2]);
            double traffic = distribute(groupTraffic, weight[0], trafficWeight, activeCount);
            double minutes = distribute(groupMinutes, weight[1], minutesWeight, activeCount);
            result.add(toMemberStat(member, users, traffic, Math.round(minutes), List.of()));
        }
        return result;
    }

    private static double amount(Double value) {
        return value == null ? 0d : value;
    }
    
    private static double amount(DailyUsageStatEntity row) {
        return amount(row.getAmount());
    }

    private static double distribute(double total, double weight, double totalWeight, int memberCount) {
        if (total == 0d) {
            return 0d;
        }
        if (totalWeight > 0d) {
            return total * weight / totalWeight;
        }
        return total / memberCount;
    }

    private static MemberUsageStat toMemberStat(
            GroupMemberEntity member,
            Map<Long, UserEntity> users,
            double traffic,
            long minutes,
            List<DailyUsageEntry> daily) {
        UserEntity user = users.get(member.getUserId());
        return new MemberUsageStat(
            member.getUserId(),
            user == null ? null : user.getPhoneNumber(),
            user == null ? null : user.getName(),
            traffic,
            minutes,
            daily);
    }
}
