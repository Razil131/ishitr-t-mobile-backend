package ru.tmobile.backend.groups.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;

public interface GroupSubscriptionRepository extends JpaRepository<GroupSubscriptionEntity, Long> {

    @Query("SELECT gs FROM GroupSubscriptionEntity gs WHERE gs.groupId = :groupId AND gs.periodStart <= :now AND gs.periodEnd >= :now")
    Optional<GroupSubscriptionEntity> findActiveByGroupId(@Param("groupId") Long groupId, @Param("now") OffsetDateTime now);
    List<GroupSubscriptionEntity> findByGroupIdOrderByPeriodStartDesc(Long groupId);
    Optional<GroupSubscriptionEntity> findByGroupIdAndPeriodStart(Long groupId, OffsetDateTime periodStart);

    @Query("""
        SELECT gs FROM GroupSubscriptionEntity gs
        WHERE gs.groupId = :groupId
            AND gs.periodEnd = (
                SELECT MAX(sub.periodEnd) FROM GroupSubscriptionEntity sub
                WHERE sub.groupId = :groupId
            )    
    """)
    Optional<GroupSubscriptionEntity> findLatestByGroupId(@Param("groupId") Long groupId);

    @Query("""
    SELECT gs FROM GroupSubscriptionEntity gs
    WHERE gs.periodEnd <= :now
      AND gs.periodEnd = (
          SELECT MAX(sub.periodEnd) FROM GroupSubscriptionEntity sub
          WHERE sub.groupId = gs.groupId
      )
    """)
    List<GroupSubscriptionEntity> findLatestWithExpiredPeriod(@Param("now") OffsetDateTime now);
}