package ru.tmobile.backend.consumption.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.consumption.entity.ConsumptionEventEntity;
import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.consumption.repository.ConsumptionEventRepository;
import ru.tmobile.backend.consumption.repository.UserUsageRepository;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;
import ru.tmobile.backend.groups.analytics.repository.DailyUsageStatRepository;
import ru.tmobile.backend.groups.billing.service.BillingPeriodService;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.entity.UserLimitEntity;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.UserLimitRepository;
import ru.tmobile.backend.notifications.service.ConsumptionNotificationService;

@Slf4j
@Service
@RequiredArgsConstructor
public class ConsumptionEventService {

    private final UserUsageRepository userUsageRepository;
    private final ConsumptionEventRepository consumptionEventRepository;
    private final UserLimitRepository userLimitRepository;
    private final GroupPackageBalanceRepository groupPackageBalanceRepository;
    private final GroupSubscriptionRepository groupSubscriptionRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final DailyUsageStatRepository dailyUsageStatRepository;
    private final VirtualClockService virtualClockService;
    private final ConsumptionNotificationService consumptionNotificationService;

    @Transactional
    public void saveConsumptionEvent(
            String eventId,
            Long userId,
            String resourceType,
            Double amount,
            OffsetDateTime eventTimestamp,
            Long groupId
    ) {
        if (consumptionEventRepository.existsByEventId(eventId)) {
            log.warn("Duplicate event ignored: eventId={}", eventId);
            return;
        }

        if (amount == null || amount <= 0){
            log.warn("Invalid amount={} for eventId={}, skipping",amount, eventId);
            return;
        }

        ZoneId zone = virtualClockService.getZone();
        OffsetDateTime now = virtualClockService.instant()
            .atZone(zone)
            .toOffsetDateTime();

        if (eventTimestamp == null) {
            log.warn("Event timestamp is null, using current time: eventId={}", eventId);
            eventTimestamp = now;
        }

        Long periodNumber = BillingPeriodService.periodId(now, zone);

        ResourceType limitResType = ResourceType.valueOf(resourceType);

        Long resolvedGroupId = resolveGroupId(userId, groupId);

        UserLimitEntity userLimit = resolvedGroupId == null ? null : userLimitRepository
            .findByUserIdAndGroupIdAndResourceType(userId, resolvedGroupId, limitResType)
            .orElse(null);

        boolean canDeduct = isValidConsumption(resolvedGroupId, eventId, userId, limitResType, now, periodNumber, userLimit);
        double deductedAmount = 0d;
        if (canDeduct) {
            deductedAmount = deductResource(userId, resolvedGroupId, eventId, amount, periodNumber, limitResType, userLimit);
        }

        if (resolvedGroupId != null && deductedAmount > 0d) {
            accumulateDailyUsage(userId, resolvedGroupId, limitResType, deductedAmount, periodNumber, now);
            consumptionNotificationService.onConsumptionDeducted(
                    userId, resolvedGroupId, limitResType, deductedAmount, periodNumber, now, eventId);
        }

        ConsumptionEventEntity consumptionEvent = new ConsumptionEventEntity();
        consumptionEvent.setEventId(eventId);
        consumptionEvent.setUserId(userId);
        consumptionEvent.setResourceType(limitResType);
        consumptionEvent.setAmount(amount);
        consumptionEvent.setDeductedAmount(deductedAmount);
        consumptionEvent.setEventTimestamp(eventTimestamp);
        consumptionEvent.setProcessedAt(now);
        consumptionEvent.setGroupId(resolvedGroupId);
        consumptionEventRepository.save(consumptionEvent);
        log.info("Saved consumption event: id={}, user={}, type={}", eventId, userId, resourceType);
    }

    private Long resolveGroupId(Long userId, Long groupId) {
        if (groupId != null) {
            return groupId;
        }
        return groupMemberRepository.findAllByUserIdAndStatus(userId, MemberStatus.ACTIVE).stream()
            .map(GroupMemberEntity::getGroupId)
            .findFirst()
            .orElse(null);
    }

    private void accumulateDailyUsage(Long userId, Long groupId, ResourceType resourceType,
            Double amount, Long periodId, OffsetDateTime now) {
        LocalDate date = now.toLocalDate();
        DailyUsageStatEntity stat = dailyUsageStatRepository
            .findByUserIdAndGroupIdAndResourceTypeAndDate(userId, groupId, resourceType, date)
            .orElse(null);

        if (stat == null) {
            stat = new DailyUsageStatEntity();
            stat.setUserId(userId);
            stat.setGroupId(groupId);
            stat.setPeriodId(periodId);
            stat.setResourceType(resourceType);
            stat.setDate(date);
            stat.setAmount(amount);
        } else {
            stat.setAmount(stat.getAmount() + amount);
        }

        dailyUsageStatRepository.save(stat);
    }

    private double deductResource(Long userId, Long groupId, String eventId, Double amount, Long periodNumber, ResourceType limitResType, UserLimitEntity userLimit){
        GroupPackageBalanceEntity balance = groupPackageBalanceRepository
            .findByGroupIdAndPeriodIdForUpdate(groupId, periodNumber).orElse(null);

        if (balance == null) {
            log.warn("No group balance for group={}, period={}: eventId={}", groupId, periodNumber, eventId);
            return 0d;
        }

        double requestedAmount = limitResType == ResourceType.MINUTES
            ? Math.round(amount)
            : amount;
        if (requestedAmount <= 0d) {
            log.debug("Event amount {} {} rounds to zero, nothing deducted: eventId={}",
                amount, limitResType, eventId);
            return 0d;
        }

        UserUsageEntity userUsage = userUsageRepository
            .findByUserIdAndGroupIdAndPeriodIdAndResourceType(userId,groupId,periodNumber,limitResType)
            .orElse(null);

        double currentRemaining;
        if (limitResType == ResourceType.TRAFFIC) {
            currentRemaining = balance.getRemainingTraffic();
        } else {
            currentRemaining = balance.getRemainingMinutes().doubleValue();
        }

        boolean hasPersonalLimit = userLimit != null;
        double deductible = Math.min(currentRemaining, requestedAmount);

        if (deductible <= 0) {
            if (hasPersonalLimit) {
                userLimit.setIsBlocked(true);
                userLimitRepository.save(userLimit);
                log.info("User {} blocked for {} (no remaining balance to deduct): eventId={}",
                    userId, limitResType, eventId);
            } else {
                log.warn("Group balance is zero for group={}, period={}, type={}: eventId={}",
                    groupId, periodNumber, limitResType, eventId);
                blockAllGroupMembers(groupId, limitResType, eventId);
            }
            return 0d;
        }

        if (limitResType == ResourceType.TRAFFIC) {
            balance.setRemainingTraffic(balance.getRemainingTraffic() - deductible);
        } else {
            balance.setRemainingMinutes(balance.getRemainingMinutes() - (long) deductible);
        }

        groupPackageBalanceRepository.save(balance);

        if (userUsage != null){
            userUsage.setUsedValue(userUsage.getUsedValue() + deductible);
        }else{
            userUsage = createUserUsage(userId, groupId, limitResType, deductible, periodNumber);
        }

        userUsageRepository.save(userUsage);

        if (hasPersonalLimit && userUsage.getUsedValue() >= userLimit.getLimitValue() - 1e-9) {
            userLimit.setIsBlocked(true);
            userLimitRepository.save(userLimit);
            log.info("User {} blocked for {} (personal limit reached): eventId={}",
                userId, limitResType, eventId);
        }

        if (deductible < requestedAmount) {
            log.warn("Group balance exhausted for group={}, period={}, type={}: deducted {} of {}, eventId={}",
                groupId, periodNumber, limitResType, deductible, requestedAmount, eventId);
            blockAllGroupMembers(groupId, limitResType, eventId);
        }
        return deductible;
    }

    private void blockAllGroupMembers(Long groupId, ResourceType resourceType, String eventId){
        List<UserLimitEntity> allGroupLimits = userLimitRepository
            .findAllByGroupIdAndResourceType(groupId, resourceType);
        for (UserLimitEntity limit : allGroupLimits) {
            if (!Boolean.TRUE.equals(limit.getIsBlocked())) {
                limit.setIsBlocked(true);
                userLimitRepository.save(limit);
                log.info("Blocked user {} for {} due to group balance exhaustion: eventId={}",
                    limit.getUserId(), resourceType, eventId);
            }
        }
    }

    private UserUsageEntity createUserUsage(Long userId, Long groupId, ResourceType resourceType, Double usedValue, Long periodId){
        var userUsage = new UserUsageEntity();
        userUsage.setUserId(userId);
        userUsage.setGroupId(groupId);
        userUsage.setResourceType(resourceType);
        userUsage.setUsedValue(usedValue);
        userUsage.setPeriodId(periodId);
        return userUsage;
    }

    private boolean isValidConsumption(Long groupId, String eventId, Long userId, ResourceType limitResType, OffsetDateTime now, Long periodNumber, UserLimitEntity userLimit){
        if (groupId == null){
            log.info("Event saved without group context: eventId={}, userId={}", eventId, userId);
            return false;
        }
        
        GroupSubscriptionEntity subscription = groupSubscriptionRepository
            .findActiveByGroupId(groupId, now).orElse(null);

        if (subscription == null){
            log.warn("No active subscription for group={}, event not deducted: eventId={}", groupId, eventId);
            return false;
        }

        if (userLimit != null && Boolean.TRUE.equals(userLimit.getIsBlocked())){
            log.info("User {} already blocked for {}, event not deducted: eventId={}", 
                userId, limitResType, eventId);
            return false;
        }

        return true;
    }
}
