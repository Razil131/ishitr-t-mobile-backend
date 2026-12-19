package ru.tmobile.backend.groups.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity.TransferStatus;

public interface OwnershipTransferRepository extends JpaRepository<OwnershipTransferEntity, Long> {

    Optional<OwnershipTransferEntity> findByIdAndGroupId(Long id, Long groupId);

    Optional<OwnershipTransferEntity> findByGroupIdAndStatus(Long groupId, TransferStatus status);

    @Query("SELECT t FROM OwnershipTransferEntity t WHERE t.groupId = :groupId AND t.status = :status "
        + "AND (t.fromUserId = :userId OR t.toUserId = :userId)")
    List<OwnershipTransferEntity> findPendingForUser(@Param("groupId") Long groupId,
        @Param("status") TransferStatus status, @Param("userId") Long userId);

    @Query("SELECT t FROM OwnershipTransferEntity t WHERE t.status = :status AND t.expiresAt <= :now")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<OwnershipTransferEntity> findByStatusAndExpiresAtBefore(@Param("status") TransferStatus status,
        @Param("now") OffsetDateTime now);
}
