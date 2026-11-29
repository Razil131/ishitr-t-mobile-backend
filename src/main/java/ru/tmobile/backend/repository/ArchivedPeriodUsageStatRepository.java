package ru.tmobile.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.entity.ArchivedPeriodUsageStatEntity;

public interface ArchivedPeriodUsageStatRepository extends JpaRepository<ArchivedPeriodUsageStatEntity, Long> {
    Optional<ArchivedPeriodUsageStatEntity> findByGroupIdAndPeriodId(Long groupId, Long periodId);
}