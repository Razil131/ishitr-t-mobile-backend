package ru.tmobile.backend.groups.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import ru.tmobile.backend.audit.entity.AuditLogEntity;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.service.GroupAuditService;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.dto.OwnershipTransferResponse;
import ru.tmobile.backend.groups.dto.PendingOwnershipTransfersResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.entity.GroupPackageBalanceEntity;
import ru.tmobile.backend.groups.entity.GroupSubscriptionEntity;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity;
import ru.tmobile.backend.groups.entity.OwnershipTransferEntity.TransferStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.repository.GroupPackageBalanceRepository;
import ru.tmobile.backend.groups.repository.GroupSubscriptionRepository;
import ru.tmobile.backend.groups.repository.OwnershipTransferRepository;
import ru.tmobile.backend.notifications.service.DomainNotificationService;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class FamilyGroupServiceTest {
    @Mock GroupPackageBalanceRepository balanceRepo;
    @Mock GroupAuditService auditService;
    @Mock UserLimitService userLimitService;
    @Mock VirtualClockService clock;
    @Mock UserRepository userRepo;
    @Mock FamilyGroupRepository groupRepo;
    @Mock GroupMemberRepository memberRepo;
    @Mock GroupSubscriptionRepository subscriptionRepo;
    @Mock ServicePackageRepository packageRepo;
    @Mock OwnershipTransferRepository transferRepo;
    @Mock DomainNotificationService domainNotificationService;

    FamilyGroupService svc;
    OffsetDateTime now;

    @BeforeEach
    void setUp() {
        svc = new FamilyGroupService(balanceRepo, auditService, userLimitService, clock, userRepo,
            groupRepo, memberRepo, subscriptionRepo, packageRepo, transferRepo, domainNotificationService);
        lenient().when(clock.getZone()).thenReturn(ZoneId.of("Europe/Moscow"));
        now = OffsetDateTime.of(2026, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);
    }

    private void setupClock() {
        lenient().when(clock.instant()).thenReturn(now.toInstant());
    }

    private void mockAuditLog() {
        lenient().when(auditService.log(anyLong(), anyLong(), any(), any(), any(), any()))
            .thenAnswer(i -> {
                AuditLogEntity audit = new AuditLogEntity();
                audit.setGroupId(i.getArgument(0));
                audit.setActorUserId(i.getArgument(1));
                audit.setTargetUserId(i.getArgument(2));
                audit.setActionType(i.getArgument(3));
                audit.setCreatedAt(i.getArgument(4));
                return audit;
            });
    }

    private ServicePackageEntity pkg(long id) {
        ServicePackageEntity pkg = new ServicePackageEntity();
        pkg.setId(id);
        pkg.setName("Семейный");
        pkg.setTotalTraffic(30.0);
        pkg.setTotalMinutes(600L);
        return pkg;
    }

    private void setupCreateStubs() {
        setupClock();
        when(groupRepo.save(any())).thenAnswer(i -> {
            FamilyGroupEntity group = i.getArgument(0);
            if (group.getId() == null) {
                group.setId(100L);
            }
            return group;
        });
        when(memberRepo.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));
        when(packageRepo.findAll()).thenReturn(List.of(pkg(1L)));
        mockAuditLog();
    }

    private FamilyGroupEntity group(long id, long ownerId, GroupStatus status) {
        FamilyGroupEntity group = new FamilyGroupEntity();
        group.setId(id);
        group.setOwnerId(ownerId);
        group.setStatus(status);
        group.setCreatedAt(now);
        return group;
    }

    private GroupMemberEntity member(long gid, long uid, MemberRole role, MemberStatus status) {
        GroupMemberEntity member = new GroupMemberEntity();
        member.setId(uid);
        member.setGroupId(gid);
        member.setUserId(uid);
        member.setRole(role);
        member.setStatus(status);
        member.setJoinedAt(now);
        return member;
    }

    private UserEntity user(long id) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setPhoneNumber("+799900000" + id);
        user.setName("U" + id);
        user.setCreatedAt(now);
        return user;
    }

    private GroupPackageBalanceEntity balance(long gid, long period) {
        GroupPackageBalanceEntity balance = new GroupPackageBalanceEntity();
        balance.setGroupId(gid);
        balance.setPeriodId(period);
        balance.setRemainingMinutes(100L);
        balance.setRemainingTraffic(500.0);
        return balance;
    }

    private OwnershipTransferEntity pendingTransfer(long groupId, long from, long to) {
        OwnershipTransferEntity transfer = new OwnershipTransferEntity();
        transfer.setId(3L);
        transfer.setGroupId(groupId);
        transfer.setFromUserId(from);
        transfer.setToUserId(to);
        transfer.setStatus(TransferStatus.PENDING);
        transfer.setCreatedAt(now);
        transfer.setExpiresAt(now.plusHours(24));
        return transfer;
    }

    @Test
    void createGroupSucceedsForValidRequest() {
        setupCreateStubs();
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L), user(2L), user(3L)));
        when(memberRepo.findByUserIdInAndStatus(anyList(), eq(MemberStatus.ACTIVE))).thenReturn(List.of());
        when(memberRepo.findByUserIdAndStatus(eq(1L), eq(MemberStatus.ACTIVE))).thenReturn(Optional.empty());

        FamilyGroupEntity result = svc.createGroup(1L, "Семья", List.of(2L, 3L), false);

        assertEquals(100L, result.getId());
        assertEquals(1L, result.getOwnerId());
        assertEquals("Семья", result.getName());
        assertEquals(GroupStatus.ACTIVE, result.getStatus());

        ArgumentCaptor<List<GroupMemberEntity>> members = ArgumentCaptor.forClass(List.class);
        verify(memberRepo).saveAll(members.capture());
        assertEquals(3, members.getValue().size());
        assertEquals(1, members.getValue().stream().filter(m -> m.getRole() == MemberRole.OWNER).count());

        ArgumentCaptor<GroupSubscriptionEntity> subscription = ArgumentCaptor.forClass(GroupSubscriptionEntity.class);
        verify(subscriptionRepo).save(subscription.capture());
        assertEquals(100L, subscription.getValue().getGroupId());
        assertEquals(1L, subscription.getValue().getPackageId());
        assertEquals(1, subscription.getValue().getPeriodStart().getDayOfMonth());

        verify(balanceRepo).save(any(GroupPackageBalanceEntity.class));
        verify(userLimitService).createInitialLimits(eq(100L), anyList(), eq(30.0), eq(600.0));
    }

    @Test
    void createGroupRejectsTooFewMembers() {
        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(), false));
        assertEquals("INVALID_MEMBER_COUNT", ex.getErrorCode());
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void createGroupRejectsTooManyMembers() {
        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L, 3L, 4L, 5L), false));
        assertEquals("INVALID_MEMBER_COUNT", ex.getErrorCode());
    }

    @Test
    void createGroupRejectsOwnerInMemberList() {
        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(1L, 2L), false));
        assertEquals("INVALID_REQUEST_OWNER_IN_MEMBERS", ex.getErrorCode());
    }

    @Test
    void createGroupRejectsDuplicateMemberIds() {
        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L, 2L), false));
        assertEquals("DUPLICATE_MEMBERS", ex.getErrorCode());
    }

    @Test
    void createGroupRejectsMemberFromAnotherGroupWithMobileError() {
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L), user(2L), user(3L)));
        when(memberRepo.findByUserIdInAndStatus(anyList(), eq(MemberStatus.ACTIVE)))
            .thenReturn(List.of(member(50L, 2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L, 3L), false));
        assertEquals("USER_IN_ANOTHER_GROUP", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
    }

    @Test
    void createGroupRejectsMemberFromAnotherGroupWithCoreError() {
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L), user(2L), user(3L)));
        when(memberRepo.findByUserIdInAndStatus(anyList(), eq(MemberStatus.ACTIVE)))
            .thenReturn(List.of(member(50L, 2L, MemberRole.MEMBER, MemberStatus.ACTIVE)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L, 3L), true));
        assertEquals("USER_ALREADY_IN_GROUP", ex.getErrorCode());
    }

    @Test
    void createGroupRejectsOwnerAlreadyInGroup() {
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L), user(2L)));
        when(memberRepo.findByUserIdInAndStatus(anyList(), eq(MemberStatus.ACTIVE))).thenReturn(List.of());
        when(memberRepo.findByUserIdAndStatus(eq(1L), eq(MemberStatus.ACTIVE)))
            .thenReturn(Optional.of(member(50L, 1L, MemberRole.OWNER, MemberStatus.ACTIVE)));

        BusinessRuleViolationException mobile = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L), false));
        assertEquals("GROUP_ALREADY_EXISTS", mobile.getErrorCode());

        BusinessRuleViolationException core = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L), true));
        assertEquals("FORBIDDEN", core.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, core.getHttpStatus());
    }

    @Test
    void createGroupRejectsWhenUsersNotFound() {
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.createGroup(1L, null, List.of(2L, 3L), false));
        assertEquals("USER_NOT_FOUND", ex.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus());
    }

    @Test
    void createGroupWritesCreationAndMembershipAudit() {
        setupCreateStubs();
        when(userRepo.findByIdIn(anyList())).thenReturn(List.of(user(1L), user(2L)));
        when(memberRepo.findByUserIdInAndStatus(anyList(), eq(MemberStatus.ACTIVE))).thenReturn(List.of());
        when(memberRepo.findByUserIdAndStatus(eq(1L), eq(MemberStatus.ACTIVE))).thenReturn(Optional.empty());

        svc.createGroup(1L, null, List.of(2L), false);

        ArgumentCaptor<List<AuditLogEntity>> audits = ArgumentCaptor.forClass(List.class);
        verify(auditService).saveAll(audits.capture());
        assertEquals(3, audits.getValue().size());
        assertTrue(audits.getValue().stream().anyMatch(a -> a.getActionType() == ActionType.GROUP_CREATED));
        assertEquals(2, audits.getValue().stream().filter(a -> a.getActionType() == ActionType.MEMBER_ADDED).count());
    }

    private void setupAddMemberStubs(FamilyGroupEntity group) {
        setupClock();
        when(groupRepo.findById(group.getId())).thenReturn(Optional.of(group));
        when(userRepo.findById(5L)).thenReturn(Optional.of(user(5L)));
        when(memberRepo.findByUserIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(Optional.empty());
        when(memberRepo.countByGroupIdAndStatus(group.getId(), MemberStatus.ACTIVE)).thenReturn(2L);
        when(memberRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(subscriptionRepo.findActiveByGroupId(eq(group.getId()), any()))
            .thenReturn(Optional.of(subscription(group.getId())));
        when(packageRepo.findById(1L)).thenReturn(Optional.of(pkg(1L)));
        mockAuditLog();
    }

    private GroupSubscriptionEntity subscription(long groupId) {
        GroupSubscriptionEntity subscription = new GroupSubscriptionEntity();
        subscription.setGroupId(groupId);
        subscription.setPackageId(1L);
        subscription.setPeriodStart(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
        subscription.setPeriodEnd(OffsetDateTime.parse("2026-01-31T23:59:59Z"));
        return subscription;
    }

    @Test
    void addMemberAddsActiveMemberInitialLimitsAndAuditLog() {
        FamilyGroupEntity group = group(10L, 1L, GroupStatus.ACTIVE);
        setupAddMemberStubs(group);

        FamilyGroupEntity result = svc.addMember(10L, 5L, 1L);

        assertEquals(10L, result.getId());
        ArgumentCaptor<GroupMemberEntity> member = ArgumentCaptor.forClass(GroupMemberEntity.class);
        verify(memberRepo).save(member.capture());
        assertEquals(MemberRole.MEMBER, member.getValue().getRole());
        assertEquals(MemberStatus.ACTIVE, member.getValue().getStatus());
        verify(userLimitService).createInitialLimits(eq(10L), anyList(), eq(30.0), eq(600.0));
        verify(auditService).save(any(AuditLogEntity.class));
    }

    @Test
    void addMemberRejectsWhenGroupNotFound() {
        when(groupRepo.findById(99L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.addMember(99L, 5L, 1L));
        assertEquals("GROUP_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void addMemberRejectsWhenGroupDisbanded() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.DISBANDED)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.addMember(10L, 5L, 1L));
        assertEquals("GROUP_DISBANDED", ex.getErrorCode());
    }

    @Test
    void addMemberRejectsWhenCallerNotOwner() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.ACTIVE)));

        AuthorizationException ex = assertThrows(AuthorizationException.class,
            () -> svc.addMember(10L, 5L, 99L));
        assertEquals("FORBIDDEN", ex.getErrorCode());
    }

    @Test
    void addMemberRejectsWhenUserNotFound() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.ACTIVE)));
        when(userRepo.findById(5L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.addMember(10L, 5L, 1L));
        assertEquals("USER_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void addMemberRejectsWhenUserAlreadyInAnyGroup() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.ACTIVE)));
        when(userRepo.findById(5L)).thenReturn(Optional.of(user(5L)));
        when(memberRepo.findByUserIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(50L, 5L, MemberRole.MEMBER, MemberStatus.ACTIVE)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.addMember(10L, 5L, 1L));
        assertEquals("USER_ALREADY_IN_GROUP", ex.getErrorCode());
    }

    @Test
    void addMemberRejectsWhenGroupIsFull() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.ACTIVE)));
        when(userRepo.findById(5L)).thenReturn(Optional.of(user(5L)));
        when(memberRepo.findByUserIdAndStatus(5L, MemberStatus.ACTIVE)).thenReturn(Optional.empty());
        when(memberRepo.countByGroupIdAndStatus(10L, MemberStatus.ACTIVE)).thenReturn(4L);

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.addMember(10L, 5L, 1L));
        assertEquals("GROUP_FULL", ex.getErrorCode());
    }

    @Test
    void leaveGroupMarksMemberAsLeftWithTimestampAndDelegatesLimitInvalidation() {
        Long groupId = 10L, memberId = 5L;
        FamilyGroupEntity group = group(groupId, 1L, GroupStatus.ACTIVE);
        GroupMemberEntity member = member(groupId, memberId, MemberRole.MEMBER, MemberStatus.ACTIVE);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, memberId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member));
        setupClock();
        when(auditService.log(eq(groupId), eq(memberId), eq(memberId), eq(ActionType.MEMBER_LEFT), any(), any()))
            .thenReturn(new AuditLogEntity());

        svc.leaveGroup(groupId, memberId);

        assertEquals(MemberStatus.LEAVE, member.getStatus());
        assertNotNull(member.getLeftAt());
        verify(userLimitService).invalidateMemberLimits(groupId, memberId);
        verify(auditService).save(any(AuditLogEntity.class));
        verify(domainNotificationService).notifyMemberLeft(
            eq(groupId), eq(1L), eq(memberId), any(OffsetDateTime.class));
    }

    @Test
    void leaveGroupRejectsOwner() {
        Long groupId = 10L, ownerId = 1L;
        when(groupRepo.findById(groupId))
            .thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.leaveGroup(groupId, ownerId));

        assertEquals("OWNER_CANNOT_LEAVE", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
        verifyNoInteractions(memberRepo, userLimitService, auditService);
    }

    @Test
    void initiateTransferCreatesPendingTransferWithTtl() {
        Long groupId = 10L, ownerId = 1L, newOwnerId = 2L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, newOwnerId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(groupId, newOwnerId, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)).thenReturn(Optional.empty());
        setupClock();
        when(transferRepo.save(any())).thenAnswer(i -> {
            OwnershipTransferEntity transfer = i.getArgument(0);
            transfer.setId(7L);
            return transfer;
        });

        OwnershipTransferResponse response = svc.initiateTransfer(groupId, newOwnerId, ownerId);

        assertNotNull(response.transfer());
        assertEquals(7L, response.transfer().transferId());
        assertEquals(ownerId, response.transfer().fromUserId());
        assertEquals(newOwnerId, response.transfer().toUserId());
        assertEquals("PENDING", response.transfer().status());
        assertTrue(response.transfer().expiresAt().isAfter(response.transfer().createdAt()));
        verify(domainNotificationService).notifyTransferRequested(
            any(OwnershipTransferEntity.class), any(OffsetDateTime.class));
    }

    @Test
    void initiateTransferRejectsWhenPendingExists() {
        Long groupId = 10L, ownerId = 1L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        setupClock();
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING))
            .thenReturn(Optional.of(pendingTransfer(groupId, ownerId, 2L)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.initiateTransfer(groupId, 3L, ownerId));

        assertEquals("TRANSFER_ALREADY_PENDING", ex.getErrorCode());
    }

    @Test
    void initiateTransferRejectsTargetOwner() {
        Long groupId = 10L, ownerId = 1L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)).thenReturn(Optional.empty());
        setupClock();

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.initiateTransfer(groupId, ownerId, ownerId));
        assertEquals("TARGET_IS_OWNER", ex.getErrorCode());
    }

    @Test
    void acceptTransferSwapsRolesAndCompletesTransfer() {
        Long groupId = 10L, oldOwnerId = 1L, newOwnerId = 2L;
        FamilyGroupEntity group = group(groupId, oldOwnerId, GroupStatus.ACTIVE);
        OwnershipTransferEntity transfer = pendingTransfer(groupId, oldOwnerId, newOwnerId);
        GroupMemberEntity oldOwner = member(groupId, oldOwnerId, MemberRole.OWNER, MemberStatus.ACTIVE);
        GroupMemberEntity newOwner = member(groupId, newOwnerId, MemberRole.MEMBER, MemberStatus.ACTIVE);

        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(transferRepo.findByIdAndGroupId(3L, groupId)).thenReturn(Optional.of(transfer));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, oldOwnerId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(oldOwner));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, newOwnerId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(newOwner));
        setupClock();
        when(auditService.log(eq(groupId), eq(oldOwnerId), eq(newOwnerId),
            eq(ActionType.OWNERSHIP_TRANSFERRED), any(), any())).thenReturn(new AuditLogEntity());

        OwnershipTransferResponse result = svc.acceptTransfer(groupId, 3L, newOwnerId);

        assertEquals(MemberRole.MEMBER, oldOwner.getRole());
        assertEquals(MemberRole.OWNER, newOwner.getRole());
        assertEquals(newOwnerId, group.getOwnerId());
        assertEquals(TransferStatus.ACCEPTED, transfer.getStatus());
        assertNotNull(transfer.getRespondedAt());
        assertEquals("ACCEPTED", result.transfer().status());
        verify(auditService).save(any(AuditLogEntity.class));
        verify(domainNotificationService).notifyTransferAccepted(
            eq(transfer), any(OffsetDateTime.class));
    }

    @Test
    void acceptTransferRejectsWhenNotPending() {
        Long groupId = 10L, ownerId = 1L;
        OwnershipTransferEntity transfer = pendingTransfer(groupId, ownerId, 2L);
        transfer.setStatus(TransferStatus.CANCELLED);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));
        when(transferRepo.findByIdAndGroupId(3L, groupId)).thenReturn(Optional.of(transfer));
        setupClock();

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.acceptTransfer(groupId, 3L, 2L));
        assertEquals("TRANSFER_NOT_PENDING", ex.getErrorCode());
    }

    @Test
    void declineTransferMarksDeclinedWithoutRoleChange() {
        Long groupId = 10L, ownerId = 1L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        OwnershipTransferEntity transfer = pendingTransfer(groupId, ownerId, 2L);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(transferRepo.findByIdAndGroupId(3L, groupId)).thenReturn(Optional.of(transfer));
        setupClock();

        svc.declineTransfer(groupId, 3L, 2L);

        assertEquals(TransferStatus.DECLINED, transfer.getStatus());
        assertNotNull(transfer.getRespondedAt());
        assertEquals(ownerId, group.getOwnerId());
        verify(domainNotificationService).notifyTransferDeclined(
            eq(transfer), any(OffsetDateTime.class));
    }

    @Test
    void cancelTransferMarksCancelledOnlyForInitiator() {
        Long groupId = 10L, ownerId = 1L;
        OwnershipTransferEntity transfer = pendingTransfer(groupId, ownerId, 2L);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));
        when(transferRepo.findByIdAndGroupId(3L, groupId)).thenReturn(Optional.of(transfer));
        setupClock();

        svc.cancelTransfer(groupId, 3L, ownerId);
        assertEquals(TransferStatus.CANCELLED, transfer.getStatus());
        verify(domainNotificationService).notifyTransferCancelled(
            eq(transfer), any(OffsetDateTime.class));

        OwnershipTransferEntity second = pendingTransfer(groupId, ownerId, 2L);
        when(transferRepo.findByIdAndGroupId(3L, groupId)).thenReturn(Optional.of(second));
        assertThrows(AuthorizationException.class, () -> svc.cancelTransfer(groupId, 3L, 2L));
    }

    @Test
    void pendingTransfersAreReturnedForMember() {
        Long groupId = 10L, ownerId = 1L, targetId = 2L;
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, targetId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(member(groupId, targetId, MemberRole.MEMBER, MemberStatus.ACTIVE)));
        setupClock();
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)).thenReturn(Optional.empty());
        when(transferRepo.findPendingForUser(groupId, TransferStatus.PENDING, targetId))
            .thenReturn(List.of(pendingTransfer(groupId, ownerId, targetId)));

        PendingOwnershipTransfersResponse response = svc.getPendingTransfers(groupId, targetId);

        assertEquals(groupId, response.groupId());
        assertEquals(1, response.transfers().size());
        assertEquals(3L, response.transfers().get(0).transferId());
    }

    @Test
    void disbandGroupSetsDisbandedStatusExcludesMembersAndZerosBalance() {
        setupClock();
        FamilyGroupEntity group = group(10L, 1L, GroupStatus.ACTIVE);
        GroupMemberEntity owner = member(10L, 1L, MemberRole.OWNER, MemberStatus.ACTIVE);
        GroupMemberEntity member = member(10L, 2L, MemberRole.MEMBER, MemberStatus.ACTIVE);
        GroupPackageBalanceEntity balance = balance(10L, 1L);
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndStatus(10L, MemberStatus.ACTIVE)).thenReturn(List.of(owner, member));
        when(memberRepo.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));
        when(groupRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(transferRepo.findByGroupIdAndStatus(10L, TransferStatus.PENDING)).thenReturn(Optional.empty());
        when(balanceRepo.findByGroupIdAndPeriodIdForUpdate(10L, 1L)).thenReturn(Optional.of(balance));
        mockAuditLog();

        svc.disbandGroup(10L, 1L, false);

        assertEquals(GroupStatus.DISBANDED, group.getStatus());
        assertEquals(MemberStatus.EXCLUDED, owner.getStatus());
        assertEquals(MemberStatus.EXCLUDED, member.getStatus());
        assertNotNull(owner.getLeftAt());
        assertEquals(0L, balance.getRemainingMinutes());
        assertEquals(0.0, balance.getRemainingTraffic());
        verify(userLimitService).invalidateMemberLimits(10L, 1L);
        verify(userLimitService).invalidateMemberLimits(10L, 2L);
        verify(domainNotificationService).notifyGroupDisbanded(
            eq(10L), eq(1L), eq(List.of(1L, 2L)), any(OffsetDateTime.class));

        ArgumentCaptor<AuditLogEntity> audit = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(auditService).save(audit.capture());
        assertEquals(ActionType.GROUP_DISBANDED, audit.getValue().getActionType());
    }

    @Test
    void disbandGroupReturns404ForUnknownGroup() {
        when(groupRepo.findById(99L)).thenReturn(Optional.empty());

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.disbandGroup(99L, 1L, false));
        assertEquals("GROUP_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void disbandGroupReturnsConflictForMobileRepeatAndNotFoundForCore() {
        when(groupRepo.findById(10L)).thenReturn(Optional.of(group(10L, 1L, GroupStatus.DISBANDED)));

        BusinessRuleViolationException mobile = assertThrows(BusinessRuleViolationException.class,
            () -> svc.disbandGroup(10L, 1L, false));
        assertEquals("GROUP_DISBANDED", mobile.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, mobile.getHttpStatus());

        BusinessRuleViolationException core = assertThrows(BusinessRuleViolationException.class,
            () -> svc.disbandGroup(10L, 1L, true));
        assertEquals("GROUP_NOT_FOUND", core.getErrorCode());
        assertEquals(HttpStatus.NOT_FOUND, core.getHttpStatus());
    }

    @Test
    void excludeMemberSoftDeletesWithTimestampAndWritesAudit() {
        Long groupId = 10L, ownerId = 1L, targetId = 2L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        GroupMemberEntity target = member(groupId, targetId, MemberRole.MEMBER, MemberStatus.ACTIVE);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, targetId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(target));
        setupClock();
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)).thenReturn(Optional.empty());
        when(auditService.log(eq(groupId), eq(ownerId), eq(targetId), eq(ActionType.MEMBER_EXCLUDED), any(), any()))
            .thenReturn(new AuditLogEntity());

        svc.excludeMember(groupId, targetId, ownerId);

        assertEquals(MemberStatus.EXCLUDED, target.getStatus());
        assertNotNull(target.getLeftAt());
        verify(userLimitService).invalidateMemberLimits(groupId, targetId);
        verify(auditService).save(any(AuditLogEntity.class));
        verify(domainNotificationService).notifyMemberExcluded(
            eq(groupId), eq(ownerId), eq(targetId), any(OffsetDateTime.class));
    }

    @Test
    void excludeMemberRejectsSelfExclusion() {
        Long groupId = 10L, ownerId = 1L;
        when(groupRepo.findById(groupId))
            .thenReturn(Optional.of(group(groupId, ownerId, GroupStatus.ACTIVE)));

        BusinessRuleViolationException ex = assertThrows(BusinessRuleViolationException.class,
            () -> svc.excludeMember(groupId, ownerId, ownerId));

        assertEquals("CANNOT_EXCLUDE_SELF", ex.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
        verifyNoInteractions(memberRepo, userLimitService, auditService);
    }

    @Test
    void leaveGroupCancelsPendingTransferWhenLeaverIsTarget() {
        Long groupId = 10L, ownerId = 1L, targetId = 5L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        GroupMemberEntity leaver = member(groupId, targetId, MemberRole.MEMBER, MemberStatus.ACTIVE);
        OwnershipTransferEntity transfer = pendingTransfer(groupId, ownerId, targetId);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, targetId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(leaver));
        when(memberRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        setupClock();
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING))
            .thenReturn(Optional.of(transfer));
        when(auditService.log(anyLong(), anyLong(), anyLong(), eq(ActionType.MEMBER_LEFT), any(), any()))
            .thenReturn(new AuditLogEntity());

        svc.leaveGroup(groupId, targetId);

        assertEquals(TransferStatus.CANCELLED, transfer.getStatus());
        verify(domainNotificationService).notifyTransferFailed(
            eq(transfer), eq("MEMBER_LEFT"), any(OffsetDateTime.class));
    }

    @Test
    void excludeMemberCancelsPendingTransferWhenTargetIsPendingNewOwner() {
        Long groupId = 10L, ownerId = 1L, targetId = 5L;
        FamilyGroupEntity group = group(groupId, ownerId, GroupStatus.ACTIVE);
        GroupMemberEntity target = member(groupId, targetId, MemberRole.MEMBER, MemberStatus.ACTIVE);
        OwnershipTransferEntity transfer = pendingTransfer(groupId, ownerId, targetId);
        when(groupRepo.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepo.findByGroupIdAndUserIdAndStatus(groupId, targetId, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(target));
        when(memberRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        setupClock();
        when(transferRepo.findByGroupIdAndStatus(groupId, TransferStatus.PENDING))
            .thenReturn(Optional.of(transfer));
        when(auditService.log(anyLong(), anyLong(), anyLong(), eq(ActionType.MEMBER_EXCLUDED), any(), any()))
            .thenReturn(new AuditLogEntity());

        svc.excludeMember(groupId, targetId, ownerId);

        assertEquals(TransferStatus.CANCELLED, transfer.getStatus());
        verify(domainNotificationService).notifyTransferFailed(
            eq(transfer), eq("MEMBER_EXCLUDED"), any(OffsetDateTime.class));
    }
}
