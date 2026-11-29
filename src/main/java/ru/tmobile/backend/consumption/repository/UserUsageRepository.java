package ru.tmobile.backend.consumption.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.UserUsageEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;

public interface UserUsageRepository extends JpaRepository<UserUsageEntity, UserUsageEntity.UserUsageId> {
    Optional<UserUsageEntity> findByUserIdAndGroupIdAndPeriodIdAndResourceType(Long userId, Long groupId, Long periodId, ResourceType resourceType);
    List<UserUsageEntity> findAllByGroupIdAndPeriodId(Long groupId, Long periodId);
}