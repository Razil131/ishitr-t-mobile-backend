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
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.ForecastResponse;
import ru.tmobile.backend.groups.analytics.dto.MemberForecast;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@Service 
@RequiredArgsConstructor 
public class GroupForecastService {
    private static final YearMonth BASE_PERIOD = YearMonth.of(2026, 1);
    private static final ZoneOffset UTC = ZoneOffset.UTC;
    private static final int RELIABILITY_THRESHOLD_DAYS = 3;

    private final GroupMemberRepository memberRepository;
    private final FamilyGroupRepository familyGroupRepository;
    private final UserRepository userRepository;
    private final DailyUsageStatRepository dailyUsageRepository;
    private final GroupPackageBalanceRepository balanceRepository;
    private final UserLimitRepository userLimitRepository;
    private final VirtualClockService virtualClock;

    public ForecastResponse getForecast(Long groupId, Long callerId, String resourceTypeRaw) {
        final ResourceType resourceType = parseResourceType(resourceTypeRaw);

        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND
            ));
        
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
        YearMonth month = BASE_PERIOD.plusMonths(currentPeriodId - 1);
        LocalDate periodStart = month.atDay(1);
        LocalDate periodEnd = month.atEndOfMonth();
        OffsetDateTime periodEndDateTime = OffsetDateTime.of(periodEnd, LocalTime.of(23, 59, 59), UTC);

        List<GroupMemberEntity> allActive = memberRepository.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE);
        boolean showAll = isAdmin || group.getOwnerId().equals(callerId);
        List<GroupMemberEntity> visibleMembers = allActive.stream()
            .filter(m -> showAll || m.getUserId().equals(callerId))
            .toList();

        Map<Long, UserEntity> users = userRepository
            .findByIdIn(allActive.stream().map(GroupMemberEntity::getUserId).toList())
            .stream()
            .collect(Collectors.toMap(UserEntity::getId, u -> u, (a, b) -> a));
        
        List<DailyUsageStatEntity> rows = dailyUsageRepository
            .findByGroupIdAndPeriodIdAndDateBetween(groupId, currentPeriodId, periodStart, periodEnd);

        List<DailyUsageStatEntity> typedRows = rows.stream()
            .filter(r -> r.getResourceType() == resourceType)
            .toList();

        Map<Long, Map<LocalDate, Double>> byUserDay = new HashMap<>();
        double groupTotal = 0d;
        for (DailyUsageStatEntity row : typedRows) {
            byUserDay.computeIfAbsent(row.getUserId(), k -> new HashMap<>())
                .merge(row.getDate(), amount(row.getAmount()), Double::sum);
            groupTotal +=amount(row.getAmount());
        }

        Set<LocalDate> groupDays = typedRows.stream().map(DailyUsageStatEntity::getDate).collect(Collectors.toSet());
        int groupDaysCount = groupDays.size();
        double groupAvg = groupDaysCount > 0 ? groupTotal / groupDaysCount : 0d;

        GroupPackageBalanceEntity balance = balanceRepository
            .findByGroupIdAndPeriodId(groupId, currentPeriodId).orElse(null);
        double remaining = balance == null ? 0d :
            (resourceType == ResourceType.TRAFFIC ? amount(balance.getRemainingTraffic()) : amount(balance.getRemainingMinutes()));

        boolean groupReliable = groupDaysCount >= RELIABILITY_THRESHOLD_DAYS;
        LocalDate today = now.toLocalDate();
        LocalDate groupPredicted = groupReliable && groupAvg > 0d
            ? today.plusDays(Math.max(1L, Math.round(remaining / groupAvg)))
            : periodEnd;
        
        Map<Long, UserLimitEntity> limits = userLimitRepository
            .findAllByGroupIdAndResourceType(groupId, resourceType).stream()
            .collect(Collectors.toMap(UserLimitEntity::getUserId, l -> l, (a, b) -> a));
        
        List<MemberForecast> members = new ArrayList<>();
        
        for (GroupMemberEntity member : visibleMembers) {
            Map<LocalDate, Double> days = byUserDay.getOrDefault(member.getUserId(), Map.of());
            double userTotal = days.values().stream().mapToDouble(Double::doubleValue).sum();
            int userDaysCount = days.size();
            double userAvg = userDaysCount > 0 ? userTotal / userDaysCount : 0d;
            boolean userReliable = userDaysCount >= RELIABILITY_THRESHOLD_DAYS;

            UserLimitEntity limit = limits.get(member.getUserId());
            double limitValue = limit == null ? 0d : amount(limit.getLimitValue());
            boolean blocked = limit != null && Boolean.TRUE.equals(limit.getIsBlocked());
            double personalRemaining = Math.max(0d, limitValue - userTotal);

            LocalDate userPredicted;
            if (blocked || personalRemaining <= 0d || !userReliable || userAvg <= 0d) {
                userPredicted = periodEnd;
                userReliable = false;
            } else {
                userPredicted = today.plusDays(Math.max(1L, Math.round(personalRemaining / userAvg)));
            }

            UserEntity user = users.get(member.getUserId());
            members.add(new MemberForecast(
                member.getUserId(),
                user == null ? null : user.getPhoneNumber(),
                user == null ? null : user.getName(),
                userAvg,
                userPredicted,
                userReliable));
        }

        return new ForecastResponse(
            groupId,
            resourceType.name(),
            remaining,
            groupAvg,
            groupPredicted,
            groupReliable,
            periodEndDateTime,
            members);
    }


    private static ResourceType parseResourceType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ResourceType.TRAFFIC;
        }
        try {
            return ResourceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessRuleViolationException(
                "VALIDATION_ERROR", "Invalid resource_type: " + raw, HttpStatus.BAD_REQUEST);
        }
    }

    private static double amount(Number value) {
        return value == null ? 0d : value.doubleValue();
    }

    private static long periodId(OffsetDateTime dateTime) {
        return ChronoUnit.MONTHS.between(BASE_PERIOD, YearMonth.from(dateTime)) + 1;
    }



}
