package ru.tmobile.backend.groups.analytics.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.analytics.entity.DailyUsageStatEntity;

public interface DailyUsageStatRepository extends JpaRepository<DailyUsageStatEntity, Long> {
    List<DailyUsageStatEntity> findByGroupIdAndPeriodIdAndDateBetween(
        Long groupId, Long periodId, LocalDate from, LocalDate to);

    Optional<DailyUsageStatEntity> findByUserIdAndGroupIdAndResourceTypeAndDate(
        Long userId, Long groupId, ResourceType resourceType, LocalDate date);
}