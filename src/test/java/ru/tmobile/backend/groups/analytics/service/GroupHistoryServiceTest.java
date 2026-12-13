package ru.tmobile.backend.groups.analytics.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.databind.ObjectMapper;

import ru.tmobile.backend.audit.entity.AuditLogEntity;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.repository.AuditLogRepository;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.HistoryResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;

@ExtendWith(MockitoExtension.class)
class GroupHistoryServiceTest {
    @Mock AuditLogRepository auditRepo;
    @Mock FamilyGroupRepository groupRepo;
    @Mock GroupMemberRepository memberRepo;

    GroupHistoryService service;

    @BeforeEach
    void setUp() {
        service = new GroupHistoryService(auditRepo, groupRepo, memberRepo, new ObjectMapper());
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
    }

    @AfterEach
    void cleanAuth() {
        AuthContext.clear();
    }

    private void activeGroup(Long ownerId) {
        FamilyGroupEntity group = new FamilyGroupEntity();
        group.setId(5L);
        group.setOwnerId(ownerId);
        group.setStatus(GroupStatus.ACTIVE);
        when(groupRepo.findById(5L)).thenReturn(Optional.of(group));
    }

    private AuditLogEntity audit(Long targetId) {
        AuditLogEntity row = new AuditLogEntity();
        row.setId(10L);
        row.setGroupId(5L);
        row.setActorUserId(42L);
        row.setTargetUserId(targetId);
        row.setActionType(ActionType.LIMIT_CHANGED);
        row.setDetails("{\"resource_type\":\"TRAFFIC\",\"new_limit\":10.0}");
        row.setCreatedAt(OffsetDateTime.of(2026, 11, 17, 14, 22, 0, 0, ZoneOffset.UTC));
        return row;
    }

    @Test void ownerSeesFullHistoryAndTotal() {
        activeGroup(9L);
        when(auditRepo.findByGroupIdOrderByCreatedAtDesc(eq(5L), any(PageRequest.class)))
            .thenReturn(List.of(audit(42L)));
        when(auditRepo.countByGroupId(5L)).thenReturn(47L);

        HistoryResponse result = service.getHistory(5L, 9L, null, null);

        assertEquals(47L, result.pagination().total());
        assertEquals(20L, result.pagination().limit());
        assertEquals(0L, result.pagination().offset());
        assertEquals("LIMIT_CHANGED", result.items().get(0).actionType());
        assertEquals(10.0, result.items().get(0).details().get("new_limit"));
        verify(auditRepo, never())
            .findByGroupIdAndTargetUserIdOrderByCreatedAtDesc(eq(5L), eq(9L), any());
    }

    @Test void memberSeesOnlyOwnEvents() {
        AuthContext.set(new AuthContext.UserContext(9L, "USER"));
        activeGroup(42L);
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(new ru.tmobile.backend.groups.entity.GroupMemberEntity()));
        when(auditRepo.findByGroupIdAndTargetUserIdOrderByCreatedAtDesc(
                eq(5L), eq(9L), any(PageRequest.class)))
            .thenReturn(List.of(audit(9L)));
        when(auditRepo.countByGroupIdAndTargetUserId(5L, 9L)).thenReturn(1L);

        HistoryResponse result = service.getHistory(5L, 9L, 10, 20);

        assertEquals(1L, result.pagination().total());
        assertEquals(10L, result.pagination().limit());
        assertEquals(20L, result.pagination().offset());
        assertEquals(9L, result.items().get(0).targetUserId());
        verify(auditRepo, never()).findByGroupIdOrderByCreatedAtDesc(eq(5L), any());
    }

    @Test void nonMemberIsForbidden() {
        activeGroup(42L);
        when(memberRepo.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        AuthorizationException ex = assertThrows(AuthorizationException.class,
            () -> service.getHistory(5L, 9L, null, null));

        assertEquals(HttpStatus.FORBIDDEN, ex.getHttpStatus());
    }

    @Test void invalidPaginationIsRejectedBeforeRepositoryCalls() {
        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> service.getHistory(5L, 9L, 51, 0));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
        verify(groupRepo, never()).findById(5L);
    }

    @Test void unknownGroupReturns404() {
        when(groupRepo.findById(5L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> service.getHistory(5L, 9L, null, null));

        assertEquals("GROUP_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }
}
