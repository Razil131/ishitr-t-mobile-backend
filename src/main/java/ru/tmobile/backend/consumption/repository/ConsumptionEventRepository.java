package ru.tmobile.backend.consumption.repository;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.tmobile.backend.consumption.entity.ConsumptionEventEntity;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;

public interface ConsumptionEventRepository extends JpaRepository<ConsumptionEventEntity, String> {
    List<ConsumptionEventEntity> findByUserId(Long userId);
    boolean existsByEventId(String eventId);

    @Query("""
            SELECT COALESCE(SUM(COALESCE(e.deductedAmount, 0.0)), 0.0)
            FROM ConsumptionEventEntity e
            WHERE e.userId = :userId
              AND e.groupId = :groupId
              AND e.resourceType = :resourceType
              AND e.processedAt >= :windowStart
              AND e.processedAt <= :windowEnd
            """)
    Double sumDeductedAmountInWindow(
            @Param("userId") Long userId,
            @Param("groupId") Long groupId,
            @Param("resourceType") ResourceType resourceType,
            @Param("windowStart") OffsetDateTime windowStart,
            @Param("windowEnd") OffsetDateTime windowEnd);
}
