package ru.tmobile.backend.groups.analytics.repository;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.analytics.entity.HourlyUsageStatEntity;

public interface HourlyUsageStatRepository extends JpaRepository<HourlyUsageStatEntity, Long> {

    Optional<HourlyUsageStatEntity> findByUserIdAndGroupIdAndResourceTypeAndHourStart(
        Long userId, Long groupId, ResourceType resourceType, OffsetDateTime hourStart);
}
