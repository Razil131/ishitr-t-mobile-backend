package ru.tmobile.backend.notifications.repository;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.tmobile.backend.notifications.entity.NotificationDeliveryEntity;

public interface NotificationDeliveryRepository
        extends JpaRepository<NotificationDeliveryEntity, Long> {

    boolean existsByDeduplicationKey(String deduplicationKey);

    @Query(value = """
            SELECT *
            FROM notification_deliveries
            WHERE status IN ('PENDING', 'PROCESSING')
              AND next_attempt_at <= :now
            ORDER BY next_attempt_at, id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<NotificationDeliveryEntity> findDueForUpdate(
            @Param("now") OffsetDateTime now,
            @Param("limit") int limit);
}
