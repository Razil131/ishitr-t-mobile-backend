package ru.tmobile.backend.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@ExtendWith(MockitoExtension.class)
class NotificationQuotaResolverTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 2, 10, 17, 30, 0, 0, ZoneOffset.UTC);

    @Mock GroupSubscriptionRepository subscriptionRepository;
    @Mock ServicePackageRepository packageRepository;

    NotificationQuotaResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new NotificationQuotaResolver(subscriptionRepository, packageRepository);
    }

    @Test
    void resolvesTrafficAndMinutesFromActivePackage() {
        GroupSubscriptionEntity subscription = new GroupSubscriptionEntity();
        subscription.setPackageId(50L);
        ServicePackageEntity pkg = new ServicePackageEntity();
        pkg.setTotalTraffic(50.0);
        pkg.setTotalMinutes(300L);
        when(subscriptionRepository.findActiveByGroupId(10L, NOW))
                .thenReturn(Optional.of(subscription));
        when(packageRepository.findById(50L)).thenReturn(Optional.of(pkg));

        assertEquals(50.0, resolver.resolveActiveGroupLimit(10L, ResourceType.TRAFFIC, NOW));
        assertEquals(300.0, resolver.resolveActiveGroupLimit(10L, ResourceType.MINUTES, NOW));
    }

    @Test
    void returnsNullWithoutActivePackage() {
        when(subscriptionRepository.findActiveByGroupId(10L, NOW)).thenReturn(Optional.empty());

        assertNull(resolver.resolveActiveGroupLimit(10L, ResourceType.TRAFFIC, NOW));
    }
}
