package ru.tmobile.backend.groups.service;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.audit.entity.AuditLogEntity;
import ru.tmobile.backend.audit.entity.AuditLogEntity.ActionType;
import ru.tmobile.backend.audit.service.GroupAuditService;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.billing.service.BillingPeriodService;
import ru.tmobile.backend.groups.dto.OwnershipTransferInfo;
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

@Service
@RequiredArgsConstructor
public class FamilyGroupService {
    private static final int MAX_GROUP_SIZE = 4;
    private static final int MIN_GROUP_SIZE = 2;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int TRANSFER_TTL_HOURS = 24;

    private final GroupPackageBalanceRepository groupPackageBalanceRepository;
    private final GroupAuditService auditService;
    private final UserLimitService userLimitService;
    private final VirtualClockService virtualClock;
    private final UserRepository userRepository;
    private final FamilyGroupRepository familyGroupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupSubscriptionRepository groupSubscriptionRepository;
    private final ServicePackageRepository servicePackageRepository;
    private final OwnershipTransferRepository ownershipTransferRepository;
    private final DomainNotificationService domainNotificationService;

    @Transactional
    public FamilyGroupEntity createGroup(Long ownerId, String name, List<Long> memberIds, boolean adminRequest) {
        validateCreateGroupRequest(ownerId, memberIds, adminRequest, name);

        OffsetDateTime now = currentTime();
        FamilyGroupEntity newGroup = new FamilyGroupEntity();
        newGroup.setCreatedAt(now);
        newGroup.setOwnerId(ownerId);
        newGroup.setName(name);
        newGroup.setStatus(GroupStatus.ACTIVE);
        familyGroupRepository.save(newGroup);

        List<GroupMemberEntity> groupMembers = new ArrayList<>();
        groupMembers.add(createMember(newGroup.getId(), ownerId, MemberRole.OWNER, now));
        for (Long memberId : memberIds) {
            groupMembers.add(createMember(newGroup.getId(), memberId, MemberRole.MEMBER, now));
        }
        groupMemberRepository.saveAll(groupMembers);

        ServicePackageEntity pkg = defaultPackage();
        provisionPeriod(newGroup, pkg, now);
        userLimitService.createInitialLimits(newGroup.getId(), groupMembers,
            pkg.getTotalTraffic(), pkg.getTotalMinutes().doubleValue());

        List<AuditLogEntity> auditLogs = new ArrayList<>();
        auditLogs.add(auditService.log(newGroup.getId(), ownerId, null, ActionType.GROUP_CREATED, now,
            Map.of("name", name == null ? "" : name)));
        for (GroupMemberEntity member : groupMembers) {
            auditLogs.add(auditService.log(newGroup.getId(), ownerId, member.getUserId(), ActionType.MEMBER_ADDED, now,
                Map.of("role", member.getRole().name())));
        }
        auditService.saveAll(auditLogs);

        return newGroup;
    }

    private void validateCreateGroupRequest(Long ownerId, List<Long> memberIds, boolean adminRequest, String name) {
        if (memberIds == null || memberIds.size() < 1 || memberIds.size() > 3
                || memberIds.size() + 1 < MIN_GROUP_SIZE) {
            int count = memberIds == null ? 0 : memberIds.size();
            throw new BusinessRuleViolationException(
                "INVALID_MEMBER_COUNT",
                "Group must contain from 2 to 4 participants, got " + (count + 1),
                HttpStatus.BAD_REQUEST
            );
        }

        if (memberIds.stream().distinct().count() != memberIds.size()) {
            throw new BusinessRuleViolationException(
                "DUPLICATE_MEMBERS",
                "Duplicate member ids: " + memberIds,
                HttpStatus.BAD_REQUEST
            );
        }

        if (memberIds.contains(ownerId)) {
            throw new BusinessRuleViolationException(
                "INVALID_REQUEST_OWNER_IN_MEMBERS",
                "Owner userId " + ownerId + " cannot be listed in member_ids",
                HttpStatus.BAD_REQUEST
            );
        }

        if (name != null && (name.isBlank() || name.length() > MAX_NAME_LENGTH)) {
            throw new BusinessRuleViolationException(
                "INVALID_NAME",
                "Group name must contain from 1 to " + MAX_NAME_LENGTH + " characters",
                HttpStatus.BAD_REQUEST
            );
        }

        List<Long> allUserIds = new ArrayList<>(memberIds);
        allUserIds.add(ownerId);

        List<UserEntity> existingUsers = userRepository.findByIdIn(allUserIds);
        List<Long> existingUserIds = existingUsers.stream()
            .map(UserEntity::getId)
            .toList();
        List<Long> notFoundUserIds = allUserIds.stream()
            .filter(id -> !existingUserIds.contains(id))
            .toList();
        if (!notFoundUserIds.isEmpty()) {
            throw new BusinessRuleViolationException(
                "USER_NOT_FOUND",
                "Users not found: " + notFoundUserIds,
                HttpStatus.NOT_FOUND
            );
        }

        List<GroupMemberEntity> memberConflicts = groupMemberRepository
            .findByUserIdInAndStatus(memberIds, MemberStatus.ACTIVE);
        if (!memberConflicts.isEmpty()) {
            List<Long> blockedUserIds = memberConflicts.stream()
                .map(GroupMemberEntity::getUserId)
                .toList();
            throw new BusinessRuleViolationException(
                adminRequest ? "USER_ALREADY_IN_GROUP" : "USER_IN_ANOTHER_GROUP",
                "Users already in an active group: " + blockedUserIds,
                HttpStatus.CONFLICT
            );
        }

        boolean ownerInGroup = groupMemberRepository
            .findByUserIdAndStatus(ownerId, MemberStatus.ACTIVE)
            .isPresent();
        if (ownerInGroup) {
            if (adminRequest) {
                throw new BusinessRuleViolationException(
                    "FORBIDDEN",
                    "User already belongs to an active group: " + ownerId,
                    HttpStatus.FORBIDDEN
                );
            }
            throw new BusinessRuleViolationException(
                "GROUP_ALREADY_EXISTS",
                "User already has an active group: " + ownerId,
                HttpStatus.CONFLICT
            );
        }
    }

    private GroupMemberEntity createMember(Long groupId, Long userId, MemberRole role, OffsetDateTime now) {
        GroupMemberEntity groupMember = new GroupMemberEntity();
        groupMember.setGroupId(groupId);
        groupMember.setUserId(userId);
        groupMember.setRole(role);
        groupMember.setJoinedAt(now);
        groupMember.setStatus(MemberStatus.ACTIVE);
        return groupMember;
    }

    private ServicePackageEntity defaultPackage() {
        return servicePackageRepository.findAll().stream()
            .min(Comparator.comparing(ServicePackageEntity::getId))
            .orElseThrow(() -> new IllegalStateException("No service packages configured"));
    }

    private void provisionPeriod(FamilyGroupEntity group, ServicePackageEntity pkg, OffsetDateTime now) {
        ZoneId zone = virtualClock.getZone();
        YearMonth month = YearMonth.from(now.atZoneSameInstant(zone));

        GroupSubscriptionEntity subscription = new GroupSubscriptionEntity();
        subscription.setGroupId(group.getId());
        subscription.setPackageId(pkg.getId());
        subscription.setPeriodStart(month.atDay(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime());
        subscription.setPeriodEnd(month.atEndOfMonth().atTime(23, 59, 59).atOffset(ZoneOffset.UTC));
        groupSubscriptionRepository.save(subscription);

        long periodId = BillingPeriodService.periodId(now, zone);
        GroupPackageBalanceEntity balance = new GroupPackageBalanceEntity();
        balance.setGroupId(group.getId());
        balance.setPeriodId(periodId);
        balance.setRemainingTraffic(pkg.getTotalTraffic());
        balance.setRemainingMinutes(pkg.getTotalMinutes());
        groupPackageBalanceRepository.save(balance);
    }

    @Transactional
    public FamilyGroupEntity addMember(Long groupId, Long userId, String phoneNumber, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        validateOwnerAccess(group, callerId);

        Long resolvedUserId = resolveUserId(userId, phoneNumber);
        validateAddMemberRequest(group, resolvedUserId);

        OffsetDateTime now = currentTime();
        GroupMemberEntity groupMember = createMember(groupId, resolvedUserId, MemberRole.MEMBER, now);
        groupMemberRepository.save(groupMember);

        ServicePackageEntity pkg = activePackage(groupId, now);
        if (pkg != null) {
            userLimitService.createInitialLimits(groupId, List.of(groupMember),
                pkg.getTotalTraffic(), pkg.getTotalMinutes().doubleValue());
        }

        var audit = auditService.log(groupId, callerId, resolvedUserId, ActionType.MEMBER_ADDED, now,
            Map.of("role", "MEMBER"));
        auditService.save(audit);
        return group;
    }

    public FamilyGroupEntity addMember(Long groupId, Long userId, Long callerId) {
        return addMember(groupId, userId, null, callerId);
    }

    private Long resolveUserId(Long userId, String phoneNumber) {
        if (userId != null) {
            return userId;
        }
        if (phoneNumber == null || phoneNumber.isBlank()) {
            throw new BusinessRuleViolationException(
                "INVALID_REQUEST", "Either user_id or phone_number must be provided", HttpStatus.BAD_REQUEST);
        }
        return userRepository.findByPhoneNumberIgnoreCase(phoneNumber)
            .map(UserEntity::getId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "USER_NOT_FOUND", "User not found: " + phoneNumber, HttpStatus.NOT_FOUND));
    }

    private void validateOwnerAccess(FamilyGroupEntity group, Long callerId) {
        if (!group.getOwnerId().equals(callerId)) {
            throw new AuthorizationException("FORBIDDEN", "Only group owner can perform this action");
        }
    }

    private void validateAddMemberRequest(FamilyGroupEntity group, Long userId) {
        Long groupId = group.getId();

        if (userRepository.findById(userId).isEmpty()) {
            throw new BusinessRuleViolationException(
                "USER_NOT_FOUND",
                "User not found: " + userId,
                HttpStatus.NOT_FOUND
            );
        }

        if (groupMemberRepository.findByUserIdAndStatus(userId, MemberStatus.ACTIVE).isPresent()) {
            throw new BusinessRuleViolationException(
                "USER_ALREADY_IN_GROUP",
                "User already in active group: " + userId,
                HttpStatus.CONFLICT
            );
        }

        if (groupMemberRepository.countByGroupIdAndStatus(groupId, MemberStatus.ACTIVE) >= MAX_GROUP_SIZE) {
            throw new BusinessRuleViolationException(
                "GROUP_FULL",
                "Group is full: " + groupId,
                HttpStatus.CONFLICT
            );
        }
    }

    @Transactional
    public void excludeMember(Long groupId, Long targetUserId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        validateOwnerAccess(group, callerId);

        if (targetUserId.equals(group.getOwnerId())) {
            throw new BusinessRuleViolationException(
                "CANNOT_EXCLUDE_SELF", "Owner cannot exclude himself", HttpStatus.CONFLICT);
        }

        GroupMemberEntity target = groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, targetUserId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "MEMBER_NOT_ACTIVE", "Target member is not active", HttpStatus.CONFLICT));

        OffsetDateTime now = currentTime();
        target.setStatus(MemberStatus.EXCLUDED);
        target.setLeftAt(now);
        groupMemberRepository.save(target);
        userLimitService.invalidateMemberLimits(groupId, targetUserId);
        Optional<OwnershipTransferEntity> canceledTransfer =
                cancelPendingTransferIfTarget(groupId, targetUserId, now);

        var audit = auditService.log(groupId, callerId, targetUserId, ActionType.MEMBER_EXCLUDED, now,
            Map.of("previous_role", target.getRole().name()));
        auditService.save(audit);
        domainNotificationService.notifyMemberExcluded(groupId, callerId, targetUserId, now);
        canceledTransfer.ifPresent(transfer ->
                domainNotificationService.notifyTransferFailed(transfer, "MEMBER_EXCLUDED", now));
    }

    @Transactional
    public void leaveGroup(Long groupId, Long callerId) {
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }

        FamilyGroupEntity group = requireActiveGroup(groupId);

        if (callerId.equals(group.getOwnerId())) {
            throw new BusinessRuleViolationException(
                "OWNER_CANNOT_LEAVE", "Owner cannot leave group", HttpStatus.CONFLICT);
        }

        GroupMemberEntity member = groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, callerId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "MEMBER_NOT_ACTIVE", "Member is not active", HttpStatus.CONFLICT));

        OffsetDateTime now = currentTime();
        member.setStatus(MemberStatus.LEAVE);
        member.setLeftAt(now);
        groupMemberRepository.save(member);
        userLimitService.invalidateMemberLimits(groupId, callerId);
        Optional<OwnershipTransferEntity> canceledTransfer =
                cancelPendingTransferIfTarget(groupId, callerId, now);

        var audit = auditService.log(groupId, callerId, callerId, ActionType.MEMBER_LEFT, now,
            Map.of("reason", "voluntary"));
        auditService.save(audit);
        domainNotificationService.notifyMemberLeft(groupId, group.getOwnerId(), callerId, now);
        canceledTransfer.ifPresent(transfer ->
                domainNotificationService.notifyTransferFailed(transfer, "MEMBER_LEFT", now));
    }

    private Optional<OwnershipTransferEntity> cancelPendingTransferIfTarget(
            Long groupId, Long userId, OffsetDateTime now) {
        Optional<OwnershipTransferEntity> pending = ownershipTransferRepository
            .findByGroupIdAndStatus(groupId, TransferStatus.PENDING)
            .filter(transfer -> transfer.getToUserId().equals(userId));
        pending.ifPresent(transfer -> {
            transfer.setStatus(TransferStatus.CANCELLED);
            transfer.setRespondedAt(now);
            ownershipTransferRepository.save(transfer);
        });
        return pending;
    }

    @Transactional
    public OwnershipTransferResponse initiateTransfer(Long groupId, Long newOwnerId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        validateOwnerAccess(group, callerId);

        OffsetDateTime now = currentTime();
        expireOutdatedTransfers(groupId, now);

        if (ownershipTransferRepository.findByGroupIdAndStatus(groupId, TransferStatus.PENDING).isPresent()) {
            throw new BusinessRuleViolationException(
                "TRANSFER_ALREADY_PENDING", "Transfer already pending", HttpStatus.CONFLICT);
        }

        if (newOwnerId.equals(group.getOwnerId())) {
            throw new BusinessRuleViolationException(
                "TARGET_IS_OWNER", "Cannot transfer to current owner", HttpStatus.CONFLICT);
        }

        groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, newOwnerId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "MEMBER_NOT_ACTIVE", "Target member is not active", HttpStatus.CONFLICT));

        OwnershipTransferEntity transfer = new OwnershipTransferEntity();
        transfer.setGroupId(groupId);
        transfer.setFromUserId(group.getOwnerId());
        transfer.setToUserId(newOwnerId);
        transfer.setStatus(TransferStatus.PENDING);
        transfer.setCreatedAt(now);
        transfer.setExpiresAt(now.plusHours(TRANSFER_TTL_HOURS));
        ownershipTransferRepository.save(transfer);
        domainNotificationService.notifyTransferRequested(transfer, now);

        return new OwnershipTransferResponse(groupId, OwnershipTransferInfo.from(transfer));
    }

    @Transactional
    public OwnershipTransferResponse acceptTransfer(Long groupId, Long transferId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        OwnershipTransferEntity transfer = requireTransfer(groupId, transferId);
        OffsetDateTime now = currentTime();

        if (!transfer.getToUserId().equals(callerId)) {
            throw new AuthorizationException("FORBIDDEN", "Only target user can accept transfer");
        }
        requirePending(transfer, now);

        Long oldOwnerId = group.getOwnerId();
        Long newOwnerId = transfer.getToUserId();

        GroupMemberEntity oldOwner = groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, oldOwnerId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "USER_NOT_FOUND", "Old owner not found: " + oldOwnerId, HttpStatus.NOT_FOUND));
        GroupMemberEntity newOwner = groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, newOwnerId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "USER_NOT_FOUND", "New owner not found", HttpStatus.NOT_FOUND));

        oldOwner.setRole(MemberRole.MEMBER);
        newOwner.setRole(MemberRole.OWNER);
        group.setOwnerId(newOwnerId);
        groupMemberRepository.saveAll(List.of(oldOwner, newOwner));
        familyGroupRepository.save(group);

        transfer.setStatus(TransferStatus.ACCEPTED);
        transfer.setRespondedAt(now);
        ownershipTransferRepository.save(transfer);

        var audit = auditService.log(groupId, oldOwnerId, newOwnerId, ActionType.OWNERSHIP_TRANSFERRED, now,
            Map.of("previous_owner_id", oldOwnerId, "new_owner_id", newOwnerId));
        auditService.save(audit);
        domainNotificationService.notifyTransferAccepted(transfer, now);

        return new OwnershipTransferResponse(groupId, OwnershipTransferInfo.from(transfer));
    }

    @Transactional
    public void declineTransfer(Long groupId, Long transferId, Long callerId) {
        requireActiveGroup(groupId);
        OwnershipTransferEntity transfer = requireTransfer(groupId, transferId);
        OffsetDateTime now = currentTime();

        if (!transfer.getToUserId().equals(callerId)) {
            throw new AuthorizationException("FORBIDDEN", "Only target user can decline transfer");
        }
        requirePending(transfer, now);

        transfer.setStatus(TransferStatus.DECLINED);
        transfer.setRespondedAt(now);
        ownershipTransferRepository.save(transfer);
        domainNotificationService.notifyTransferDeclined(transfer, now);
    }

    @Transactional
    public void cancelTransfer(Long groupId, Long transferId, Long callerId) {
        requireActiveGroup(groupId);
        OwnershipTransferEntity transfer = requireTransfer(groupId, transferId);
        OffsetDateTime now = currentTime();

        if (!transfer.getFromUserId().equals(callerId)) {
            throw new AuthorizationException("FORBIDDEN", "Only initiator can cancel transfer");
        }
        requirePending(transfer, now);

        transfer.setStatus(TransferStatus.CANCELLED);
        transfer.setRespondedAt(now);
        ownershipTransferRepository.save(transfer);
        domainNotificationService.notifyTransferCancelled(transfer, now);
    }

    @Transactional
    public PendingOwnershipTransfersResponse getPendingTransfers(Long groupId, Long callerId) {
        FamilyGroupEntity group = requireActiveGroup(groupId);
        boolean isAdmin = "ADMIN".equalsIgnoreCase(AuthContext.getRole());
        boolean isMember = groupMemberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, callerId, MemberStatus.ACTIVE)
            .isPresent();
        if (!isAdmin && !isMember) {
            throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
        }

        OffsetDateTime now = currentTime();
        expireOutdatedTransfers(groupId, now);

        List<OwnershipTransferInfo> transfers = ownershipTransferRepository
            .findPendingForUser(groupId, TransferStatus.PENDING, callerId)
            .stream()
            .map(OwnershipTransferInfo::from)
            .toList();
        return new PendingOwnershipTransfersResponse(groupId, transfers);
    }

    private void requirePending(OwnershipTransferEntity transfer, OffsetDateTime now) {
        if (transfer.getStatus() != TransferStatus.PENDING) {
            throw new BusinessRuleViolationException(
                "TRANSFER_NOT_PENDING", "Transfer is not pending", HttpStatus.CONFLICT);
        }
        if (!transfer.getExpiresAt().isAfter(now)) {
            transfer.setStatus(TransferStatus.EXPIRED);
            transfer.setRespondedAt(now);
            ownershipTransferRepository.save(transfer);
            throw new BusinessRuleViolationException(
                "TRANSFER_EXPIRED", "Transfer has expired", HttpStatus.CONFLICT);
        }
    }

    private OwnershipTransferEntity requireTransfer(Long groupId, Long transferId) {
        return ownershipTransferRepository.findByIdAndGroupId(transferId, groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "TRANSFER_NOT_FOUND", "Transfer not found: " + transferId, HttpStatus.NOT_FOUND));
    }

    private void expireOutdatedTransfers(Long groupId, OffsetDateTime now) {
        ownershipTransferRepository.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)
            .filter(transfer -> !transfer.getExpiresAt().isAfter(now))
            .ifPresent(transfer -> {
                transfer.setStatus(TransferStatus.EXPIRED);
                transfer.setRespondedAt(now);
                ownershipTransferRepository.save(transfer);
                domainNotificationService.notifyTransferExpired(transfer, now);
            });
    }

    @Transactional
    public void disbandGroup(Long groupId, Long callerId, boolean adminRequest) {
        FamilyGroupEntity group = familyGroupRepository.findById(groupId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));

        if (group.getStatus() != GroupStatus.ACTIVE) {
            if (adminRequest) {
                throw new BusinessRuleViolationException(
                    "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND);
            }
            throw new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
        }

        validateOwnerAccess(group, callerId);
        OffsetDateTime now = currentTime();
        Long ownerId = group.getOwnerId();

        List<GroupMemberEntity> members = groupMemberRepository.findByGroupIdAndStatus(groupId, MemberStatus.ACTIVE);
        List<Long> memberIds = members.stream()
                .map(GroupMemberEntity::getUserId)
                .toList();
        for (GroupMemberEntity member : members) {
            member.setStatus(MemberStatus.EXCLUDED);
            member.setLeftAt(now);
            userLimitService.invalidateMemberLimits(groupId, member.getUserId());
        }
        groupMemberRepository.saveAll(members);

        ownershipTransferRepository.findByGroupIdAndStatus(groupId, TransferStatus.PENDING)
            .ifPresent(transfer -> {
                transfer.setStatus(TransferStatus.CANCELLED);
                transfer.setRespondedAt(now);
                ownershipTransferRepository.save(transfer);
            });

        Long periodNumber = BillingPeriodService.periodId(now, virtualClock.getZone());
        groupPackageBalanceRepository.findByGroupIdAndPeriodIdForUpdate(groupId, periodNumber)
            .ifPresent(balance -> {
                balance.setRemainingMinutes(0L);
                balance.setRemainingTraffic(0.0);
                groupPackageBalanceRepository.save(balance);
            });

        group.setStatus(GroupStatus.DISBANDED);
        familyGroupRepository.save(group);

        var audit = auditService.log(groupId, ownerId, ownerId, ActionType.GROUP_DISBANDED, now,
            Map.of("members_count_at_disband", members.size()));
        auditService.save(audit);
        domainNotificationService.notifyGroupDisbanded(groupId, ownerId, memberIds, now);
    }

    public void disbandGroup(Long groupId, Long callerId) {
        disbandGroup(groupId, callerId, false);
    }

    private FamilyGroupEntity requireActiveGroup(Long groupId) {
        return familyGroupRepository.findById(groupId)
            .map(group -> {
                if (group.getStatus() != GroupStatus.ACTIVE) {
                    throw new BusinessRuleViolationException(
                        "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT);
                }
                return group;
            })
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));
    }

    private ServicePackageEntity activePackage(Long groupId, OffsetDateTime now) {
        return groupSubscriptionRepository.findActiveByGroupId(groupId, now)
            .flatMap(subscription -> servicePackageRepository.findById(subscription.getPackageId()))
            .orElse(null);
    }

    private OffsetDateTime currentTime() {
        ZoneId zone = virtualClock.getZone();
        return virtualClock.instant().atZone(zone).toOffsetDateTime();
    }
}
