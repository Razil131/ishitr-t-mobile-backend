package ru.tmobile.backend.groups.analytics.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.groups.analytics.entity.ArchivedPeriodUsageStatEntity;

public interface ArchivedPeriodUsageStatRepository extends JpaRepository<ArchivedPeriodUsageStatEntity, Long> {
    Optional<ArchivedPeriodUsageStatEntity> findByGroupIdAndPeriodId(Long groupId, Long periodId);
}