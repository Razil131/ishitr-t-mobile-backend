package ru.tmobile.backend.groups.analytics.service;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.PeriodInfo;
import ru.tmobile.backend.groups.analytics.dto.PeriodListResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@Service 
@RequiredArgsConstructor 
public class GroupPeriodService {
    private static final YearMonth BASE_PERIOD = YearMonth.of(2026,1);

    private final GroupSubscriptionRepository subscriptionRepository;
    private final ServicePackageRepository packageRepository;
    private final GroupMemberRepository memberRepository;
    private final VirtualClockService virtualClock;
    private final FamilyGroupRepository familyGroupRepository;

    public PeriodListResponse getPeriods(Long groupId, Long callerId) {
        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found", HttpStatus.NOT_FOUND)
            );

        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT
            );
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

        ZoneId zone = virtualClock.getZone();
        OffsetDateTime now = virtualClock.instant().atZone(zone).toOffsetDateTime();
        long currentPeriodId = periodId(now, zone);

        List<ServicePackageEntity> packages = packageRepository.findAll();
        Map<Long, ServicePackageEntity> packageById = packages.stream()
            .collect(Collectors.toMap(ServicePackageEntity::getId, Function.identity(), (a,b) -> a));

        List<PeriodInfo> periods = subscriptionRepository.findByGroupIdOrderByPeriodStartDesc(groupId)
            .stream()
            .map(sub -> {
                ServicePackageEntity pkg = packageById.get(sub.getPackageId());
                long periodId = periodId(sub.getPeriodStart(), zone);
                boolean isCurrent = periodId == currentPeriodId;
                return new PeriodInfo(
                    periodId,
                    sub.getPeriodStart(),
                    sub.getPeriodEnd(),
                    isCurrent ? "ACTIVE" : "ARCHIVED",
                    isCurrent,
                    sub.getPackageId(),
                    pkg == null ? null : pkg.getName(),
                    pkg == null ? null : pkg.getTotalTraffic(),
                    pkg == null ? null : pkg.getTotalMinutes()
                );
            })
            .sorted(Comparator.comparing(PeriodInfo::periodId).reversed())
            .toList();
        return new PeriodListResponse(groupId, periods);
    }

    private static long periodId(OffsetDateTime dateTime, ZoneId zone) {
        return ChronoUnit.MONTHS.between(BASE_PERIOD, YearMonth.from(dateTime.atZoneSameInstant(zone))) + 1;
    }
}
