package ru.tmobile.backend.notifications.service;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@Service
@RequiredArgsConstructor
public class NotificationQuotaResolver {

    private final GroupSubscriptionRepository groupSubscriptionRepository;
    private final ServicePackageRepository servicePackageRepository;

    public Double resolveActiveGroupLimit(
            Long groupId, ResourceType resourceType, OffsetDateTime now) {
        return groupSubscriptionRepository.findActiveByGroupId(groupId, now)
                .flatMap(subscription ->
                        servicePackageRepository.findById(subscription.getPackageId()))
                .map(pkg -> valueOf(pkg, resourceType))
                .filter(value -> value > 0d)
                .orElse(null);
    }

    private double valueOf(ServicePackageEntity pkg, ResourceType resourceType) {
        if (resourceType == ResourceType.TRAFFIC) {
            return pkg.getTotalTraffic() == null ? 0d : pkg.getTotalTraffic();
        }
        return pkg.getTotalMinutes() == null ? 0d : pkg.getTotalMinutes().doubleValue();
    }
}
