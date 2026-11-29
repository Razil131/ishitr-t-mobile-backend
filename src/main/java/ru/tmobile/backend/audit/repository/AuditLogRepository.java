package ru.tmobile.backend.audit.repository;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.audit.entity.AuditLogEntity;

public interface AuditLogRepository extends JpaRepository<AuditLogEntity, Long> {
    List<AuditLogEntity> findByGroupIdOrderByCreatedAtDesc(Long groupId);
    List<AuditLogEntity> findByGroupIdOrderByCreatedAtDesc(Long groupId, Pageable pageable);
    List<AuditLogEntity> findByGroupIdAndTargetUserIdOrderByCreatedAtDesc(
        Long groupId, Long targetUserId, Pageable pageable);
    long countByGroupId(Long groupId);
    long countByGroupIdAndTargetUserId(Long groupId, Long targetUserId);
}