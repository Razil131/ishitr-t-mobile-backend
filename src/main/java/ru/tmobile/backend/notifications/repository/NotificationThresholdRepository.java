package ru.tmobile.backend.notifications.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.notifications.entity.NotificationThresholdEntity;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;

public interface NotificationThresholdRepository extends JpaRepository<NotificationThresholdEntity, Long> {

    List<NotificationThresholdEntity> findAllByUserIdAndResourceTypeAndScopeType(
        Long userId, ResourceType resourceType, NotificationScope scopeType);

    List<NotificationThresholdEntity> findAllByGroupIdAndResourceTypeAndScopeType(
        Long groupId, ResourceType resourceType, NotificationScope scopeType);
}
