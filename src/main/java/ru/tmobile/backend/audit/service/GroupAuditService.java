package ru.tmobile.backend.audit.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.audit.entity.AuditLogEntity;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.repository.AuditLogRepository;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class GroupAuditService {
    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditLogEntity log(Long groupId, Long actorId, Long targetId, ActionType action, OffsetDateTime now, Map<String, Object> details) {
        AuditLogEntity audit = new AuditLogEntity();
        audit.setGroupId(groupId);
        audit.setActorUserId(actorId);
        audit.setTargetUserId(targetId);
        audit.setActionType(action);
        audit.setCreatedAt(now);
        audit.setDetails(toJson(details));
        return audit;
    }

    public void save(AuditLogEntity audit) {
        auditLogRepository.save(audit);
    }

    public void saveAll(List<AuditLogEntity> audits) {
        auditLogRepository.saveAll(audits);
    }

    private String toJson(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return "{}";
        }
        return objectMapper.writeValueAsString(details);
    }
}
