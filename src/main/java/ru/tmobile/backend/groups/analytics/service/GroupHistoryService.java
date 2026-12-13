package ru.tmobile.backend.groups.analytics.service;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.audit.entity.AuditLogEntity;
import ru.tmobile.backend.audit.repository.AuditLogRepository;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.HistoryResponse;
import ru.tmobile.backend.groups.analytics.dto.PaginationInfo;
import ru.tmobile.backend.groups.dto.AuditLogEntry;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;

@Service
@RequiredArgsConstructor
public class GroupHistoryService {
    private static final int DEFAULT_LIMIT = 20;
    private static final int DEFAULT_OFFSET = 0;
    private static final int MAX_LIMIT = 50;
    private static final TypeReference<Map<String, Object>> DETAILS_TYPE = new TypeReference<>() {};

    private final AuditLogRepository auditRepository;
    private final FamilyGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final ObjectMapper objectMapper;

    public HistoryResponse getHistory(Long groupId, Long callerId, Integer limitRaw, Integer offsetRaw) {
        int limit = limitRaw == null ? DEFAULT_LIMIT : limitRaw;
        int offset = offsetRaw == null ? DEFAULT_OFFSET : offsetRaw;
        if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
            throw new BusinessRuleViolationException(
                "VALIDATION_ERROR", "Invalid pagination parameters", HttpStatus.BAD_REQUEST);
        }

        FamilyGroupEntity group = groupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));

        if (group.getStatus() != GroupStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND);
        }

        boolean isAdmin = "ADMIN".equals(AuthContext.getRole());
        boolean isOwner = group.getOwnerId().equals(callerId);
        boolean mobileFiltering = "USER".equalsIgnoreCase(AuthContext.getRole());
        if (!isAdmin && !isOwner) {
            boolean isMember = memberRepository
                .findByGroupIdAndUserIdAndStatus(groupId, callerId, MemberStatus.ACTIVE)
                .isPresent();
            if (!isMember) {
                throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
            }
        }

        PageRequest page = PageRequest.of(offset / limit, limit);
        List<AuditLogEntity> rows;
        long total;
        if (!mobileFiltering || isOwner) {
            rows = auditRepository.findByGroupIdOrderByCreatedAtDesc(groupId, page);
            total = auditRepository.countByGroupId(groupId);
        } else {
            rows = auditRepository.findByGroupIdAndTargetUserIdOrderByCreatedAtDesc(groupId, callerId, page);
            total = auditRepository.countByGroupIdAndTargetUserId(groupId, callerId);
        }

        List<AuditLogEntry> items = rows.stream().map(this::toEntry).toList();
        return new HistoryResponse(items, new PaginationInfo(total, limit, offset));
    }

    private AuditLogEntry toEntry(AuditLogEntity row) {
        Map<String, Object> details = parseDetails(row.getDetails());
        return new AuditLogEntry(
            row.getId(),
            row.getGroupId(),
            row.getActorUserId(),
            row.getActionType() == null ? null : row.getActionType().name(),
            row.getTargetUserId(),
            details,
            row.getCreatedAt() == null ? null : row.getCreatedAt().withOffsetSameInstant(ZoneOffset.UTC));
    }

    private Map<String, Object> parseDetails(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(raw, DETAILS_TYPE);
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
