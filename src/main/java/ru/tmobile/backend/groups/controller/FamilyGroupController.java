package ru.tmobile.backend.groups.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.analytics.dto.ForecastResponse;
import ru.tmobile.backend.groups.analytics.dto.HistoryResponse;
import ru.tmobile.backend.groups.analytics.dto.PeriodListResponse;
import ru.tmobile.backend.groups.analytics.dto.StatisticsResponse;
import ru.tmobile.backend.groups.analytics.service.GroupForecastService;
import ru.tmobile.backend.groups.analytics.service.GroupHistoryService;
import ru.tmobile.backend.groups.analytics.service.GroupPeriodService;
import ru.tmobile.backend.groups.analytics.service.GroupStatisticsService;
import ru.tmobile.backend.groups.dto.AddMemberRequest;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsRequest;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsResponse;
import ru.tmobile.backend.groups.dto.FamilyGroupCreateRequest;
import ru.tmobile.backend.groups.dto.FamilyGroupResponse;
import ru.tmobile.backend.groups.dto.GroupDetailResponse;
import ru.tmobile.backend.groups.dto.GroupLimitsResponse;
import ru.tmobile.backend.groups.dto.OwnershipTransferResponse;
import ru.tmobile.backend.groups.dto.PendingOwnershipTransfersResponse;
import ru.tmobile.backend.groups.dto.SetLimitRequest;
import ru.tmobile.backend.groups.dto.SubscriptionChangeRequest;
import ru.tmobile.backend.groups.dto.SubscriptionResponse;
import ru.tmobile.backend.groups.dto.TransferOwnershipRequest;
import ru.tmobile.backend.groups.dto.UserLimitResponse;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity.GroupStatus;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.groups.service.FamilyGroupService;
import ru.tmobile.backend.groups.service.GroupDetailsService;
import ru.tmobile.backend.groups.service.SubscriptionService;
import ru.tmobile.backend.groups.service.UserLimitService;

@RestController
@RequestMapping("/api/v1/groups")
@RequiredArgsConstructor
public class FamilyGroupController {

    private final FamilyGroupService familyGroupService;
    private final GroupDetailsService groupDetailsService;
    private final FamilyGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final UserLimitService userLimitService;
    private final GroupPeriodService groupPeriodService;
    private final GroupStatisticsService groupStatisticsService;
    private final GroupForecastService groupForecastService;
    private final GroupHistoryService groupHistoryService;
    private final SubscriptionService subscriptionService;

    @GetMapping
    public List<FamilyGroupResponse> getGroups() {
        return groupRepository.findAll().stream()
            .filter(group -> group.getStatus() == GroupStatus.ACTIVE)
            .map(this::toResponse)
            .toList();
    }

    @GetMapping("/{groupId}")
    public ResponseEntity<?> getGroup(@PathVariable Long groupId) {
        FamilyGroupEntity group = groupRepository.findById(groupId)
            .filter(g -> g.getStatus() == GroupStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: " + groupId, HttpStatus.NOT_FOUND));

        Long callerId = AuthContext.getUserId();
        boolean isAdmin = "ADMIN".equalsIgnoreCase(AuthContext.getRole());
        boolean isMember = callerId != null && memberRepository
            .findByGroupIdAndUserIdAndStatus(groupId, callerId, MemberStatus.ACTIVE).isPresent();

        if (!isAdmin && !isMember) {
            throw new AuthorizationException("FORBIDDEN", "User is not a member of the group");
        }

        if (isAdminContract()) {
            return ResponseEntity.ok(toResponse(group));
        }
        return ResponseEntity.ok(groupDetailsService.toDetailResponse(group));
    }

    @PostMapping
    public ResponseEntity<?> createGroup(@Valid @RequestBody FamilyGroupCreateRequest request) {
        Long callerId = AuthContext.getUserId();
        boolean adminRequest = isAdminContract();
        Long ownerId = adminRequest && request.ownerId() != null ? request.ownerId() : callerId;
        if (ownerId == null) {
            ownerId = request.ownerId();
        }
        if (ownerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        String role = AuthContext.getRole();
        if (adminRequest && request.ownerId() != null && callerId != null
                && !"ADMIN".equalsIgnoreCase(role) && !request.ownerId().equals(callerId)) {
            throw new AuthorizationException("FORBIDDEN", "Only the owner or an administrator can create a group");
        }

        FamilyGroupEntity group = familyGroupService.createGroup(ownerId, request.name(), request.memberIds(), adminRequest);
        if (adminRequest) {
            return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(group));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(groupDetailsService.toDetailResponse(group));
    }

    @PostMapping("/{groupId}/members")
    public ResponseEntity<GroupDetailResponse> addMember(@PathVariable Long groupId,
                                                          @Valid @RequestBody AddMemberRequest request) {
        Long callerId = AuthContext.getUserId();
        FamilyGroupEntity group = familyGroupService.addMember(
            groupId, request.userId(), request.phoneNumber(), callerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(groupDetailsService.toDetailResponse(group));
    }

    @PostMapping("/{groupId}/members/{userId}/exclude")
    public ResponseEntity<Void> excludeMember(@PathVariable Long groupId, @PathVariable Long userId) {
        Long callerId = AuthContext.getUserId();
        familyGroupService.excludeMember(groupId, userId, callerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{groupId}/leave")
    public ResponseEntity<Void> leaveGroup(@PathVariable Long groupId) {
        Long callerId = AuthContext.getUserId();
        familyGroupService.leaveGroup(groupId, callerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{groupId}/transfer-ownership")
    public ResponseEntity<OwnershipTransferResponse> initiateTransfer(
            @PathVariable Long groupId,
            @Valid @RequestBody TransferOwnershipRequest request) {
        Long callerId = AuthContext.getUserId();
        OwnershipTransferResponse response =
            familyGroupService.initiateTransfer(groupId, request.newOwnerId(), callerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{groupId}/transfer-ownership/{transferId}/accept")
    public ResponseEntity<OwnershipTransferResponse> acceptTransfer(
            @PathVariable Long groupId, @PathVariable Long transferId) {
        Long callerId = AuthContext.getUserId();
        return ResponseEntity.ok(familyGroupService.acceptTransfer(groupId, transferId, callerId));
    }

    @PostMapping("/{groupId}/transfer-ownership/{transferId}/decline")
    public ResponseEntity<Void> declineTransfer(
            @PathVariable Long groupId, @PathVariable Long transferId) {
        Long callerId = AuthContext.getUserId();
        familyGroupService.declineTransfer(groupId, transferId, callerId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{groupId}/transfer-ownership/{transferId}")
    public ResponseEntity<Void> cancelTransfer(
            @PathVariable Long groupId, @PathVariable Long transferId) {
        Long callerId = AuthContext.getUserId();
        familyGroupService.cancelTransfer(groupId, transferId, callerId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{groupId}/transfer-ownership/pending")
    public PendingOwnershipTransfersResponse getPendingTransfers(@PathVariable Long groupId) {
        Long callerId = AuthContext.getUserId();
        return familyGroupService.getPendingTransfers(groupId, callerId);
    }

    @PostMapping("/{groupId}/disband")
    public ResponseEntity<Void> disbandGroup(@PathVariable Long groupId) {
        Long callerId = AuthContext.getUserId();
        familyGroupService.disbandGroup(groupId, callerId, isAdminContract());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public GroupDetailResponse getMyGroup() {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        GroupMemberEntity membership = memberRepository
            .findByUserIdAndStatus(callerId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "User has no active group", HttpStatus.NOT_FOUND));

        FamilyGroupEntity group = groupRepository.findByIdAndStatus(membership.getGroupId(), GroupStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "User has no active group", HttpStatus.NOT_FOUND));

        return groupDetailsService.toDetailResponse(group);
    }

    @PutMapping("/{groupId}/members/{userId}/limits")
    public UserLimitResponse setMemberLimit(
            @PathVariable Long groupId,
            @PathVariable Long userId,
            @Valid @RequestBody SetLimitRequest request) {
        Long callerId = AuthContext.getUserId();
        return userLimitService.setMemberLimit(
            groupId, userId, request.resourceType(), request.limitValue(), callerId);
    }

    @GetMapping("/{groupId}/limits")
    public GroupLimitsResponse getGroupLimit(@PathVariable Long groupId) {
        FamilyGroupEntity group = groupRepository.findByIdAndStatus(groupId, GroupStatus.ACTIVE)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found " + groupId, HttpStatus.NOT_FOUND));
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return groupDetailsService.toLimitResponse(group, callerId);
    }

    @GetMapping("/{groupId}/subscription")
    public SubscriptionResponse getSubscription(@PathVariable Long groupId) {
        Long callerId = AuthContext.getUserId();
        return subscriptionService.getSubscription(groupId, callerId);
    }

    @PutMapping("/{groupId}/subscription")
    public SubscriptionResponse changeSubscription(
            @PathVariable Long groupId,
            @Valid @RequestBody SubscriptionChangeRequest request) {
        Long callerId = AuthContext.getUserId();
        return subscriptionService.changePackage(groupId, request.packageId(), callerId);
    }

    @PutMapping("/{groupId}/limits")
    public BatchUpdateLimitsResponse batchUpdateLimits(
            @PathVariable Long groupId,
            @Valid @RequestBody BatchUpdateLimitsRequest request) {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return userLimitService.batchSetMemberLimits(groupId, request, callerId);
    }

    @GetMapping("/{groupId}/periods")
    public PeriodListResponse getPeriods(@PathVariable Long groupId) {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return groupPeriodService.getPeriods(groupId, callerId);
    }

    @GetMapping("/{groupId}/statistics")
    public StatisticsResponse getStatistics(
            @PathVariable Long groupId,
            @RequestParam(name = "period_id", required = false) Long periodId,
            @RequestParam(name = "resource_type", required = false) String resourceType) {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return groupStatisticsService.getStatistics(groupId, callerId, periodId, resourceType);
    }

    @GetMapping("/{groupId}/forecast")
    public ForecastResponse getForecast(
            @PathVariable Long groupId,
            @RequestParam(name = "resource_type", required = false) String resourceType) {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return groupForecastService.getForecast(groupId, callerId, resourceType);
    }

    @GetMapping("/{groupId}/history")
    public HistoryResponse getHistory(
            @PathVariable Long groupId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", required = false) Integer offset) {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return groupHistoryService.getHistory(groupId, callerId, limit, offset);
    }

    private boolean isAdminContract() {
        String role = AuthContext.getRole();
        return role != null && !"USER".equalsIgnoreCase(role);
    }

    private FamilyGroupResponse toResponse(FamilyGroupEntity group) {
        int membersCount = memberRepository.findByGroupIdAndStatus(group.getId(), MemberStatus.ACTIVE).size();
        return new FamilyGroupResponse(
            group.getId(),
            group.getName(),
            group.getOwnerId(),
            group.getStatus(),
            group.getCreatedAt(),
            membersCount
        );
    }
}
