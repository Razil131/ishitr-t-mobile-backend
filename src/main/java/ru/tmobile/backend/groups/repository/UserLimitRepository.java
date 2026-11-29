package ru.tmobile.backend.groups.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.groups.entity.UserLimitEntity;

public interface UserLimitRepository extends JpaRepository<UserLimitEntity, UserLimitEntity.UserLimitId> {
    Optional<UserLimitEntity> findByUserIdAndGroupIdAndResourceType(Long userId, Long groupId, ResourceType resourceType);
    List<UserLimitEntity> findAllByGroupIdAndResourceType(Long groupId, ResourceType resourceType);
    List<UserLimitEntity> findAllByGroupId(Long groupId);
}