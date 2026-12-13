package ru.tmobile.backend.groups.billing.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.analytics.entity.ArchivedPeriodUsageStatEntity;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.ArchivedPeriodUsageStatRepository;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@Service
@RequiredArgsConstructor 
public class BillingPeriodService {
    private static final YearMonth BASE_PERIOD = YearMonth.of(2026, 1);

    private final GroupSubscriptionRepository subscriptionRepository;
    private final ArchivedPeriodUsageStatRepository archiveRepository;
    private final DailyUsageStatRepository dailyUsageStatRepository;
    private final GroupPackageBalanceRepository balanceRepository;
    private final ServicePackageRepository packageRepository;
    private final FamilyGroupRepository familyGroupRepository;
    private final VirtualClockService virtualClock;

    public void onTimeChange() {
        OffsetDateTime now = currentTime();
        List<GroupSubscriptionEntity> expired = subscriptionRepository
            .findLatestWithExpiredPeriod(now);
        for (GroupSubscriptionEntity sub : expired) {
            rolloverGroup(sub, now);
        }
    }

    /**
     * Makes sure the group has a subscription for the virtual-time period that contains
     * {@code now}. Reads of group details use this lazily so a backend started after a
     * period boundary (or with old seed data) still returns the contract-required package.
     */
    @Transactional
    public void ensureCurrentPeriod(Long groupId, OffsetDateTime now) {
        if (subscriptionRepository.findActiveByGroupId(groupId, now).isPresent()) {
            return;
        }
        var latest = subscriptionRepository.findLatestByGroupId(groupId);
        if (latest.isPresent()) {
            if (!latest.get().getPeriodEnd().isAfter(now)) {
                rolloverGroup(latest.get(), now);
            }
            return;
        }

        ServicePackageEntity defaultPackage = packageRepository.findAll().stream()
            .min(Comparator.comparing(ServicePackageEntity::getId))
            .orElseThrow(() -> new IllegalStateException("No service packages configured"));
        createInitialSubscription(groupId, defaultPackage, now);
    }

    private void createInitialSubscription(Long groupId, ServicePackageEntity pkg, OffsetDateTime now) {
        YearMonth month = YearMonth.from(now.atZoneSameInstant(virtualClock.getZone()));
        GroupSubscriptionEntity subscription = new GroupSubscriptionEntity();
        subscription.setGroupId(groupId);
        subscription.setPackageId(pkg.getId());
        subscription.setPeriodStart(month.atDay(1).atStartOfDay(java.time.ZoneOffset.UTC).toOffsetDateTime());
        subscription.setPeriodEnd(month.atEndOfMonth().atTime(23, 59, 59)
            .atZone(java.time.ZoneOffset.UTC).toOffsetDateTime());
        subscriptionRepository.save(subscription);

        createBalanceForNewPeriod(groupId, periodId(now, virtualClock.getZone()), pkg.getId());
    }

    @Transactional 
    public void rolloverGroup(GroupSubscriptionEntity currentSub, OffsetDateTime now) {
        Long groupId = currentSub.getGroupId();

        FamilyGroupEntity group = familyGroupRepository
            .findById(groupId)
            .orElseThrow(() -> new IllegalStateException("Group not found: " + groupId));

        if (group.getStatus() != GroupStatus.ACTIVE) {
            return;
        }

        OffsetDateTime cursorEnd = currentSub.getPeriodEnd();
        GroupSubscriptionEntity cursorSub = currentSub;
        ZoneId zone = virtualClock.getZone();

        while (!cursorEnd.isAfter(now)) {
            OffsetDateTime nextStart = nextPeriodStart(cursorSub.getPeriodStart(), zone);
            OffsetDateTime nextEnd = nextPeriodEnd(cursorSub.getPeriodStart(), zone);

            var existing = subscriptionRepository
                .findByGroupIdAndPeriodStart(groupId, nextStart);
            if (existing.isPresent()) {
                cursorSub = existing.get();
                cursorEnd = cursorSub.getPeriodEnd();
                continue;
            }

            long currentPeriodId = periodId(cursorSub.getPeriodStart(), zone);
            long nextPeriodId = periodId(nextStart, zone);

            archiveStats(groupId, currentPeriodId);
            createBalanceForNewPeriod(groupId, nextPeriodId, cursorSub.getPackageId());
            
            GroupSubscriptionEntity next = new GroupSubscriptionEntity();
            next.setGroupId(groupId);
            next.setPackageId(cursorSub.getPackageId());
            next.setPeriodStart(nextStart);
            next.setPeriodEnd(nextEnd);
            subscriptionRepository.save(next);

            cursorSub = next;
            cursorEnd = nextEnd;
        }
    }

    public static long periodId(OffsetDateTime date, ZoneId zone) {
        YearMonth ym = YearMonth.from(date.atZoneSameInstant(zone));
        return ChronoUnit.MONTHS.between(BASE_PERIOD, ym) + 1;
    }

    private OffsetDateTime currentTime() {
        return virtualClock.instant()
            .atZone(virtualClock.getZone())
            .toOffsetDateTime();
    }

    private OffsetDateTime nextPeriodStart(OffsetDateTime periodStart, ZoneId zone) {
        YearMonth current = YearMonth.from(periodStart.atZoneSameInstant(zone));
        return current.plusMonths(1).atDay(1)
            .atStartOfDay(java.time.ZoneOffset.UTC)
            .toOffsetDateTime();
    }

    private OffsetDateTime nextPeriodEnd(OffsetDateTime periodStart, ZoneId zone) {
        YearMonth current = YearMonth.from(periodStart.atZoneSameInstant(zone));
        return current.plusMonths(1).atEndOfMonth()
            .atTime(23, 59, 59)
            .atZone(java.time.ZoneOffset.UTC)
            .toOffsetDateTime();
    }

    private void archiveStats(Long groupId, long periodId) {
        if (archiveRepository.findByGroupIdAndPeriodId(groupId, periodId).isPresent()) {
            return;
        }
        YearMonth ym = BASE_PERIOD.plusMonths(periodId - 1);
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();

        List<DailyUsageStatEntity> stats = dailyUsageStatRepository
            .findByGroupIdAndPeriodIdAndDateBetween(groupId, periodId, from, to);

        double totalTraffic = stats.stream()
            .filter(s -> s.getResourceType() == ResourceType.TRAFFIC)
            .mapToDouble(DailyUsageStatEntity::getAmount)
            .sum();
        long totalMinutes = (long) stats.stream()
            .filter(s -> s.getResourceType() == ResourceType.MINUTES)
            .mapToDouble(DailyUsageStatEntity::getAmount)
            .sum();

        ArchivedPeriodUsageStatEntity archived = new ArchivedPeriodUsageStatEntity();
        archived.setGroupId(groupId);
        archived.setPeriodId(periodId);
        archived.setTotalTraffic(totalTraffic);
        archived.setTotalMinutes(totalMinutes);
        archived.setArchivedAt(currentTime());
        archiveRepository.save(archived);
    }

    private void createBalanceForNewPeriod(Long groupId, long periodId, Long packageId) {
        if (balanceRepository.findByGroupIdAndPeriodId(groupId, periodId).isPresent()) {
            return;
        }
        ServicePackageEntity pkg = packageRepository.findById(packageId)
            .orElseThrow(() -> new IllegalStateException("Package not found: " + packageId));

        GroupPackageBalanceEntity balance = new GroupPackageBalanceEntity();
        balance.setGroupId(groupId);
        balance.setPeriodId(periodId);
        balance.setRemainingTraffic(pkg.getTotalTraffic());
        balance.setRemainingMinutes(pkg.getTotalMinutes());
        balanceRepository.save(balance);
    }
}
