package ru.tmobile.backend.notifications.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.notifications.entity.NotificationLogEntity;

public interface NotificationLogRepository extends JpaRepository<NotificationLogEntity, Long> {

    boolean existsByThresholdIdAndUserIdAndPeriodId(Long thresholdId, Long userId, Long periodId);
}
