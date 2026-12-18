package ru.tmobile.backend.groups.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.AuthorizationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.exception.GlobalExceptionHandler;
import ru.tmobile.backend.groups.analytics.dto.DailyUsageEntry;
import ru.tmobile.backend.groups.analytics.dto.ForecastResponse;
import ru.tmobile.backend.groups.analytics.dto.HistoryResponse;
import ru.tmobile.backend.groups.analytics.dto.MemberForecast;
import ru.tmobile.backend.groups.analytics.dto.MemberUsageStat;
import ru.tmobile.backend.groups.analytics.dto.PaginationInfo;
import ru.tmobile.backend.groups.analytics.dto.PeriodInfo;
import ru.tmobile.backend.groups.analytics.dto.PeriodListResponse;
import ru.tmobile.backend.groups.analytics.dto.StatisticsResponse;
import ru.tmobile.backend.groups.analytics.service.GroupForecastService;
import ru.tmobile.backend.groups.analytics.service.GroupHistoryService;
import ru.tmobile.backend.groups.analytics.service.GroupPeriodService;
import ru.tmobile.backend.groups.analytics.service.GroupStatisticsService;
import ru.tmobile.backend.groups.dto.AddMemberRequest;
import ru.tmobile.backend.groups.dto.AuditLogEntry;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsRequest;
import ru.tmobile.backend.groups.dto.BatchUpdateLimitsResponse;
import ru.tmobile.backend.groups.dto.FamilyGroupCreateRequest;
import ru.tmobile.backend.groups.dto.GroupDetailResponse;
import ru.tmobile.backend.groups.dto.GroupLimitsResponse;
import ru.tmobile.backend.groups.dto.LimitUpdateItem;
import ru.tmobile.backend.groups.dto.MemberLimitResult;
import ru.tmobile.backend.groups.dto.MemberLimits;
import ru.tmobile.backend.groups.dto.OwnershipTransferInfo;
import ru.tmobile.backend.groups.dto.OwnershipTransferResponse;
import ru.tmobile.backend.groups.dto.PackageInfo;
import ru.tmobile.backend.groups.dto.SetLimitRequest;
import ru.tmobile.backend.groups.dto.SubscriptionInfo;
import ru.tmobile.backend.groups.dto.SubscriptionResponse;
import ru.tmobile.backend.groups.dto.TransferOwnershipRequest;
import ru.tmobile.backend.groups.dto.UserLimitDetail;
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

class FamilyGroupControllerTest {
    MockMvc mockMvc;
    FamilyGroupService familyGroupService;
    GroupDetailsService groupDetailsService;
    FamilyGroupRepository groupRepository;
    GroupMemberRepository memberRepository;
    UserLimitService userLimitService;
    GroupPeriodService groupPeriodService;
    GroupStatisticsService groupStatisticsService;
    GroupForecastService groupForecastService;
    GroupHistoryService groupHistoryService;
    SubscriptionService subscriptionService;
    ObjectMapper json;

    @BeforeEach void up() {
        familyGroupService = mock(FamilyGroupService.class);
        groupDetailsService = mock(GroupDetailsService.class);
        groupRepository = mock(FamilyGroupRepository.class);
        memberRepository = mock(GroupMemberRepository.class);
        userLimitService = mock(UserLimitService.class);
        groupPeriodService = mock(GroupPeriodService.class);
        groupStatisticsService = mock(GroupStatisticsService.class);
        groupForecastService = mock(GroupForecastService.class);
        groupHistoryService = mock(GroupHistoryService.class);
        subscriptionService = mock(SubscriptionService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                new FamilyGroupController(
                    familyGroupService, groupDetailsService, groupRepository, memberRepository,
                    userLimitService, groupPeriodService, groupStatisticsService, groupForecastService,
                    groupHistoryService, subscriptionService))
            .setControllerAdvice(new GlobalExceptionHandler(new VirtualClockService()))
            .build();
        json = new ObjectMapper();
    }

    @AfterEach void cleanAuthContext() {
        AuthContext.clear();
    }

    private FamilyGroupEntity grp(long id, long ownerId) {
        FamilyGroupEntity g = new FamilyGroupEntity();
        g.setId(id); g.setOwnerId(ownerId); g.setStatus(GroupStatus.ACTIVE);
        g.setCreatedAt(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
        return g;
    }

    private GroupMemberEntity membership(long gid, long uid) {
        GroupMemberEntity m = new GroupMemberEntity();
        m.setGroupId(gid); m.setUserId(uid); m.setStatus(MemberStatus.ACTIVE);
        return m;
    }

    private GroupDetailResponse details(long groupId, long ownerId) {
        OffsetDateTime periodStart = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime periodEnd = OffsetDateTime.of(2026, 1, 31, 23, 59, 59, 0, ZoneOffset.UTC);
        return new GroupDetailResponse(
            groupId, null, ownerId, GroupStatus.ACTIVE,
            OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            1, null, List.of(),
            new PackageInfo(3L, "Семейный", 30.72, 1500L, periodStart, periodEnd));
    }

    @Test void listGroupsReturnsSummaryForAllGroups() throws Exception {
        FamilyGroupEntity g = grp(5L, 1L);
        g.setName("Семья Ивановых");
        when(groupRepository.findAll()).thenReturn(List.of(g));
        when(memberRepository.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(membership(5L, 1L), membership(5L, 2L)));

        mockMvc.perform(get("/api/v1/groups"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].group_id").value(5))
            .andExpect(jsonPath("$[0].name").value("Семья Ивановых"))
            .andExpect(jsonPath("$[0].owner_id").value(1))
            .andExpect(jsonPath("$[0].members_count").value(2))
            .andExpect(jsonPath("$[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$[0].owner_name").doesNotExist());
    }

    @Test void getGroupReturnsActiveGroupDetails() throws Exception {
        FamilyGroupEntity g = grp(5L, 1L);
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));
        when(groupRepository.findById(5L)).thenReturn(Optional.of(g));
        when(memberRepository.findByGroupIdAndUserIdAndStatus(5L, 1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(membership(5L, 1L)));
        when(groupDetailsService.toDetailResponse(g)).thenReturn(details(5L, 1L));

        mockMvc.perform(get("/api/v1/groups/5"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.owner_id").value(1))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.member_count").value(1))
            .andExpect(jsonPath("$.members").isArray())
            .andExpect(jsonPath("$.package.package_id").value(3))
            .andExpect(jsonPath("$.package.name").value("Семейный"))
            .andExpect(jsonPath("$.package.total_minutes").value(1500))
            .andExpect(jsonPath("$.transfer_pending").doesNotExist())
            .andExpect(jsonPath("$.name").doesNotExist());
        verify(groupDetailsService).toDetailResponse(g);
    }

    @Test void getGroupForbiddenForNonMember() throws Exception {
        FamilyGroupEntity g = grp(5L, 1L);
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupRepository.findById(5L)).thenReturn(Optional.of(g));
        when(memberRepository.findByGroupIdAndUserIdAndStatus(5L, 9L, MemberStatus.ACTIVE)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/groups/5"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getGroupAllowedForAdmin() throws Exception {
        FamilyGroupEntity g = grp(5L, 1L);
        AuthContext.set(new AuthContext.UserContext(9L, "ADMIN"));
        when(groupRepository.findById(5L)).thenReturn(Optional.of(g));
        when(memberRepository.findByGroupIdAndStatus(5L, MemberStatus.ACTIVE))
            .thenReturn(List.of(membership(5L, 1L), membership(5L, 2L)));

        mockMvc.perform(get("/api/v1/groups/5"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.members_count").value(2));
    }

    @Test void getGroupReturns404WhenGroupNotFound() throws Exception {
        when(groupRepository.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/groups/99"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }

    @Test void createGroupReturns201AndDelegatesToService() throws Exception {
        FamilyGroupEntity saved = grp(42L, 1L);
        when(familyGroupService.createGroup(eq(1L), any(), any(), eq(false))).thenReturn(saved);
        when(groupDetailsService.toDetailResponse(saved)).thenReturn(details(42L, 1L));

        mockMvc.perform(post("/api/v1/groups")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new FamilyGroupCreateRequest(1L, null, List.of(2L, 3L)))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.group_id").value(42))
            .andExpect(jsonPath("$.owner_id").value(1))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.member_count").value(1))
            .andExpect(jsonPath("$.members").isArray());
        verify(groupDetailsService).toDetailResponse(saved);
    }

    @Test void addMemberReturns201() throws Exception {
        FamilyGroupEntity group = grp(5L, 1L);
        when(familyGroupService.addMember(5L, 7L, null, null)).thenReturn(group);
        when(groupDetailsService.toDetailResponse(group)).thenReturn(details(5L, 1L));

        mockMvc.perform(post("/api/v1/groups/5/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddMemberRequest(7L, null))))
            .andExpect(status().isCreated());
        verify(familyGroupService).addMember(5L, 7L, null, null);
    }

    @Test void addMemberUsesCallerIdFromAuthContext() throws Exception {
        AuthContext.set(new AuthContext.UserContext(3L, "OWNER"));
        FamilyGroupEntity group = grp(5L, 3L);
        when(familyGroupService.addMember(5L, 7L, null, 3L)).thenReturn(group);
        when(groupDetailsService.toDetailResponse(group)).thenReturn(details(5L, 3L));

        mockMvc.perform(post("/api/v1/groups/5/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddMemberRequest(7L, null))))
            .andExpect(status().isCreated());

        verify(familyGroupService).addMember(5L, 7L, null, 3L);
    }

    @Test void addMemberReturns409WhenServiceThrowsConflict() throws Exception {
        doThrow(new BusinessRuleViolationException("BR_01_USER_ALREADY_IN_GROUP", "dup", HttpStatus.CONFLICT))
            .when(familyGroupService).addMember(eq(5L), eq(7L), any(), any());

        mockMvc.perform(post("/api/v1/groups/5/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddMemberRequest(7L, null))))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("BR_01_USER_ALREADY_IN_GROUP"));
    }

    @Test void leaveGroupReturns204AndUsesCallerIdFromAuthContext() throws Exception {
    AuthContext.set(new AuthContext.UserContext(7L, "MEMBER"));

        mockMvc.perform(post("/api/v1/groups/5/leave"))
            .andExpect(status().isNoContent());

        verify(familyGroupService).leaveGroup(5L, 7L);
    }

    @Test void leaveGroupReturns409WhenServiceThrowsConflict() throws Exception {
        doThrow(new BusinessRuleViolationException("OWNER_CANNOT_LEAVE", "owner", HttpStatus.CONFLICT))
            .when(familyGroupService).leaveGroup(eq(5L), any());

        mockMvc.perform(post("/api/v1/groups/5/leave"))
            .andExpect(status().isConflict());
    }

    @Test void initiateTransferReturns201WithPendingInfo() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        OwnershipTransferInfo info = new OwnershipTransferInfo(
            3L, 5L, 1L, 2L, "PENDING",
            OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 1, 2, 0, 0, 0, 0, ZoneOffset.UTC),
            null);
        OwnershipTransferResponse mockResponse = new OwnershipTransferResponse(5L, info);
        when(familyGroupService.initiateTransfer(eq(5L), eq(2L), eq(1L)))
            .thenReturn(mockResponse);

        mockMvc.perform(post("/api/v1/groups/5/transfer-ownership")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TransferOwnershipRequest(2L))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.transfer.transfer_id").value(3))
            .andExpect(jsonPath("$.transfer.from_user_id").value(1))
            .andExpect(jsonPath("$.transfer.to_user_id").value(2));
        verify(familyGroupService).initiateTransfer(5L, 2L, 1L);
    }

    @Test void acceptTransferReturns200WithTransfer() throws Exception {
        AuthContext.set(new AuthContext.UserContext(2L, "OWNER"));
        OwnershipTransferInfo info = new OwnershipTransferInfo(
            3L, 5L, 1L, 2L, "ACCEPTED",
            OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 1, 2, 0, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 1, 1, 1, 0, 0, 0, ZoneOffset.UTC));
        when(familyGroupService.acceptTransfer(eq(5L), eq(3L), eq(2L)))
            .thenReturn(new OwnershipTransferResponse(5L, info));

        mockMvc.perform(post("/api/v1/groups/5/transfer-ownership/3/accept"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.transfer.status").value("ACCEPTED"));
        verify(familyGroupService).acceptTransfer(5L, 3L, 2L);
    }

    @Test void disbandGroupReturns204() throws Exception {
        mockMvc.perform(post("/api/v1/groups/5/disband"))
            .andExpect(status().isNoContent());
        verify(familyGroupService).disbandGroup(5L, null, false);
    }

    @Test void getMyGroupReturnsActiveGroupDetails() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        GroupMemberEntity m = membership(10L, 1L);
        FamilyGroupEntity group = grp(10L, 1L);
        when(memberRepository.findByUserIdAndStatus(1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.of(m));
        when(groupRepository.findByIdAndStatus(10L, GroupStatus.ACTIVE)).thenReturn(Optional.of(group));
        when(groupDetailsService.toDetailResponse(group)).thenReturn(details(10L, 1L));

        mockMvc.perform(get("/api/v1/groups/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(10))
            .andExpect(jsonPath("$.owner_id").value(1))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.created_at").value("2026-01-01T00:00:00Z"))
            .andExpect(jsonPath("$.member_count").value(1))
            .andExpect(jsonPath("$.members").isArray())
            .andExpect(jsonPath("$.package.package_id").value(3))
            .andExpect(jsonPath("$.package.name").value("Семейный"))
            .andExpect(jsonPath("$.package.total_minutes").value(1500))
            .andExpect(jsonPath("$.transfer_pending").doesNotExist())
            .andExpect(jsonPath("$.role").doesNotExist());
        verify(groupDetailsService).toDetailResponse(group);
    }

    @Test void getMyGroupReturns404WhenNoActiveGroup() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "SUBSCRIBER"));
        when(memberRepository.findByUserIdAndStatus(1L, MemberStatus.ACTIVE))
            .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/groups/me"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }

    @Test void getMyGroupReturns404WhenGroupIsNotActive() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        GroupMemberEntity m = membership(10L, 1L);
        when(memberRepository.findByUserIdAndStatus(1L, MemberStatus.ACTIVE)).thenReturn(Optional.of(m));
        when(groupRepository.findByIdAndStatus(10L, GroupStatus.ACTIVE)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/groups/me"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }

    @Test void getMyGroupReturns401WithoutAuth() throws Exception {
        mockMvc.perform(get("/api/v1/groups/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void setMemberLimitReturnsResponseAndDelegatesToUserLimitService() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        UserLimitResponse response = new UserLimitResponse(
            2L, 5L, "TRAFFIC", 100.0, 10.0, "ACTIVE", 50.0, 1000.0);
        when(userLimitService.setMemberLimit(5L, 2L, "TRAFFIC", 100.0, 1L)).thenReturn(response);

        mockMvc.perform(put("/api/v1/groups/5/members/2/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new SetLimitRequest("TRAFFIC", 100.0))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user_id").value(2))
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.resource_type").value("TRAFFIC"))
            .andExpect(jsonPath("$.limit_value").value(100.0))
            .andExpect(jsonPath("$.used_value").value(10.0))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.min_allowed").value(50.0))
            .andExpect(jsonPath("$.max_allowed").value(1000.0));
        verify(userLimitService).setMemberLimit(5L, 2L, "TRAFFIC", 100.0, 1L);
    }

    @Test void setMemberLimitRejectsMissingResourceType() throws Exception {
        mockMvc.perform(put("/api/v1/groups/5/members/2/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit_value\":100.0}"))
            .andExpect(status().isBadRequest());
        verify(userLimitService, never()).setMemberLimit(any(), any(), any(), any(), any());
    }

    @Test void excludeMemberReturns204AndUsesCallerIdFromAuthContext() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));

        mockMvc.perform(post("/api/v1/groups/5/members/7/exclude"))
            .andExpect(status().isNoContent());

        verify(familyGroupService).excludeMember(5L, 7L, 1L);
    }

    @Test void excludeMemberReturns409WhenServiceThrowsConflict() throws Exception {
        doThrow(new BusinessRuleViolationException("CANNOT_EXCLUDE_SELF", "self", HttpStatus.CONFLICT))
            .when(familyGroupService).excludeMember(eq(5L), eq(1L), any());

        mockMvc.perform(post("/api/v1/groups/5/members/1/exclude"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("CANNOT_EXCLUDE_SELF"));
    }

    private GroupLimitsResponse limitsResponse(long groupId, long userId) {
        return new GroupLimitsResponse(groupId, List.of(
            new MemberLimits(userId, "+7001", "Иван", "OWNER", List.of(
                new UserLimitDetail("TRAFFIC", 50.0, 10.0, "NOT_SET"),
                new UserLimitDetail("MINUTES", 1000.0, 200.0, "ACTIVE")
            ))
        ));
    }

    @Test void getGroupLimitsReturns200AndDelegatesToService() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        FamilyGroupEntity g = grp(5L, 1L);
        when(groupRepository.findByIdAndStatus(5L, GroupStatus.ACTIVE)).thenReturn(Optional.of(g));
        when(groupDetailsService.toLimitResponse(g, 1L)).thenReturn(limitsResponse(5L, 1L));

        mockMvc.perform(get("/api/v1/groups/5/limits"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.members").isArray())
            .andExpect(jsonPath("$.members[0].user_id").value(1))
            .andExpect(jsonPath("$.members[0].phone_number").value("+7001"))
            .andExpect(jsonPath("$.members[0].name").value("Иван"))
            .andExpect(jsonPath("$.members[0].role").value("OWNER"))
            .andExpect(jsonPath("$.members[0].limits[0].resource_type").value("TRAFFIC"))
            .andExpect(jsonPath("$.members[0].limits[0].limit_value").value(50.0))
            .andExpect(jsonPath("$.members[0].limits[0].used_value").value(10.0))
            .andExpect(jsonPath("$.members[0].limits[0].status").value("NOT_SET"));
        verify(groupDetailsService).toLimitResponse(g, 1L);
    }

    @Test void getGroupLimitsReturns404WhenGroupNotActive() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        when(groupRepository.findByIdAndStatus(99L, GroupStatus.ACTIVE)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/groups/99/limits"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }

    @Test void getGroupLimitsReturns401WithoutAuth() throws Exception {
        FamilyGroupEntity g = grp(5L, 1L);
        when(groupRepository.findByIdAndStatus(5L, GroupStatus.ACTIVE)).thenReturn(Optional.of(g));

        mockMvc.perform(get("/api/v1/groups/5/limits"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void getGroupLimitsReturns403ForNonMember() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        FamilyGroupEntity g = grp(5L, 1L);
        when(groupRepository.findByIdAndStatus(5L, GroupStatus.ACTIVE)).thenReturn(Optional.of(g));
        when(groupDetailsService.toLimitResponse(g, 9L))
            .thenThrow(new BusinessRuleViolationException(
                "FORBIDDEN", "User is not a member of group", HttpStatus.FORBIDDEN));

        mockMvc.perform(get("/api/v1/groups/5/limits"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getSubscriptionReturns200WithCurrentPackage() throws Exception {
        AuthContext.set(new AuthContext.UserContext(2L, "USER"));
        OffsetDateTime periodStart = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime periodEnd = OffsetDateTime.of(2026, 1, 31, 23, 59, 59, 0, ZoneOffset.UTC);
        PackageInfo currentPackage = new PackageInfo(
            100L, "Family", 63.31, 455L, periodStart, periodEnd);
        when(subscriptionService.getSubscription(5L, 2L))
            .thenReturn(new SubscriptionResponse(5L,
                new SubscriptionInfo(5L, currentPackage, periodStart, periodEnd)));

        mockMvc.perform(get("/api/v1/groups/5/subscription"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.subscription.group_id").value(5))
            .andExpect(jsonPath("$.subscription.current_package.package_id").value(100))
            .andExpect(jsonPath("$.subscription.current_package.name").value("Family"))
            .andExpect(jsonPath("$.subscription.current_package.total_traffic_gb").value(63.31))
            .andExpect(jsonPath("$.subscription.current_package.total_minutes").value(455))
            .andExpect(jsonPath("$.subscription.period_start").exists())
            .andExpect(jsonPath("$.subscription.period_end").exists())
            .andExpect(jsonPath("$.subscription.current_package.period_start").exists())
            .andExpect(jsonPath("$.subscription.current_package.period_end").exists());
        verify(subscriptionService).getSubscription(5L, 2L);
    }

    @Test void getSubscriptionReturns403ForNonMember() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "USER"));
        when(subscriptionService.getSubscription(5L, 9L))
            .thenThrow(new AuthorizationException("FORBIDDEN", "User is not a member of the group"));

        mockMvc.perform(get("/api/v1/groups/5/subscription"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getSubscriptionReturns409WhenGroupDisbanded() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "USER"));
        when(subscriptionService.getSubscription(5L, 9L))
            .thenThrow(new BusinessRuleViolationException(
                "GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT));

        mockMvc.perform(get("/api/v1/groups/5/subscription"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("GROUP_DISBANDED"));
    }

    @Test void changeSubscriptionReturns200AndPassesPackageId() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));
        OffsetDateTime periodStart = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime periodEnd = OffsetDateTime.of(2026, 1, 31, 23, 59, 59, 0, ZoneOffset.UTC);
        when(subscriptionService.changePackage(5L, 200L, 1L))
            .thenReturn(new SubscriptionResponse(5L, new SubscriptionInfo(5L,
                new PackageInfo(200L, "Max", 50.0, 300L, periodStart, periodEnd),
                periodStart, periodEnd)));

        mockMvc.perform(put("/api/v1/groups/5/subscription")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"package_id\":200}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subscription.current_package.package_id").value(200))
            .andExpect(jsonPath("$.subscription.current_package.name").value("Max"));
        verify(subscriptionService).changePackage(5L, 200L, 1L);
    }

    @Test void changeSubscriptionReturns400WithoutPackageId() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));

        mockMvc.perform(put("/api/v1/groups/5/subscription")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.details.packageId").exists());
        verify(subscriptionService, never()).changePackage(any(), any(), any());
    }

    @Test void changeSubscriptionReturns403ForNonOwner() throws Exception {
        AuthContext.set(new AuthContext.UserContext(2L, "USER"));
        when(subscriptionService.changePackage(5L, 200L, 2L))
            .thenThrow(new AuthorizationException("NOT_GROUP_OWNER", "Only group owner can change the tariff"));

        mockMvc.perform(put("/api/v1/groups/5/subscription")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"package_id\":200}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("NOT_GROUP_OWNER"));
    }

    @Test void changeSubscriptionReturns409WhenTariffAlreadyActive() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));
        when(subscriptionService.changePackage(5L, 200L, 1L))
            .thenThrow(new BusinessRuleViolationException(
                "PACKAGE_ALREADY_ACTIVE", "Tariff 200 is already active", HttpStatus.CONFLICT));

        mockMvc.perform(put("/api/v1/groups/5/subscription")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"package_id\":200}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("PACKAGE_ALREADY_ACTIVE"));
    }
    @Test void batchUpdateLimitsReturns200WithResults() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        BatchUpdateLimitsResponse response = new BatchUpdateLimitsResponse(5L, List.of(
            new MemberLimitResult(2L, "TRAFFIC", "APPLIED", null,
                new UserLimitDetail("TRAFFIC", 100.0, 10.0, "ACTIVE")),
            new MemberLimitResult(3L, "MINUTES", "REJECTED", "MEMBER_NOT_ACTIVE", null)
        ));
        when(userLimitService.batchSetMemberLimits(eq(5L), any(), eq(1L))).thenReturn(response);

        BatchUpdateLimitsRequest request = new BatchUpdateLimitsRequest(List.of(
            new LimitUpdateItem(2L, List.of(new SetLimitRequest("TRAFFIC", 100.0))),
            new LimitUpdateItem(3L, List.of(new SetLimitRequest("MINUTES", 200.0)))
        ));

        mockMvc.perform(put("/api/v1/groups/5/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.results").isArray())
            .andExpect(jsonPath("$.results.length()").value(2))
            .andExpect(jsonPath("$.results[0].user_id").value(2))
            .andExpect(jsonPath("$.results[0].resource_type").value("TRAFFIC"))
            .andExpect(jsonPath("$.results[0].status").value("APPLIED"))
            .andExpect(jsonPath("$.results[0].limit.limit_value").value(100.0))
            .andExpect(jsonPath("$.results[1].user_id").value(3))
            .andExpect(jsonPath("$.results[1].status").value("REJECTED"))
            .andExpect(jsonPath("$.results[1].error_code").value("MEMBER_NOT_ACTIVE"));
        verify(userLimitService).batchSetMemberLimits(eq(5L), any(), eq(1L));
    }

    @Test void batchUpdateLimitsReturns401WithoutAuth() throws Exception {
        BatchUpdateLimitsRequest request = new BatchUpdateLimitsRequest(List.of(
            new LimitUpdateItem(2L, List.of(new SetLimitRequest("TRAFFIC", 100.0)))
        ));

        mockMvc.perform(put("/api/v1/groups/5/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void batchUpdateLimitsReturns403ForNonOwner() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        doThrow(new BusinessRuleViolationException("FORBIDDEN", "Only group owner can perform this action", HttpStatus.FORBIDDEN))
            .when(userLimitService).batchSetMemberLimits(eq(5L), any(), eq(9L));

        BatchUpdateLimitsRequest request = new BatchUpdateLimitsRequest(List.of(
            new LimitUpdateItem(2L, List.of(new SetLimitRequest("TRAFFIC", 100.0)))
        ));

        mockMvc.perform(put("/api/v1/groups/5/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void batchUpdateLimitsReturns409WhenGroupDisbanded() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        doThrow(new BusinessRuleViolationException("GROUP_DISBANDED", "Group is disbanded", HttpStatus.CONFLICT))
            .when(userLimitService).batchSetMemberLimits(eq(5L), any(), eq(1L));

        BatchUpdateLimitsRequest request = new BatchUpdateLimitsRequest(List.of(
            new LimitUpdateItem(2L, List.of(new SetLimitRequest("TRAFFIC", 100.0)))
        ));

        mockMvc.perform(put("/api/v1/groups/5/limits")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("GROUP_DISBANDED"));
    }
    
    @Test void getPeriodsReturns200WithPeriodList() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        PeriodListResponse response = new PeriodListResponse(5L, List.of(
            new PeriodInfo(
                11L,
                OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.UTC),
                "ACTIVE", true, 100L, "Бюджетный", 30.72, 1500L),
            new PeriodInfo(
                10L,
                OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 10, 31, 23, 59, 59, 0, ZoneOffset.UTC),
                "ARCHIVED", false, 100L, "Бюджетный", 30.72, 1500L)
        ));
        when(groupPeriodService.getPeriods(5L, 9L)).thenReturn(response);

        mockMvc.perform(get("/api/v1/groups/5/periods"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.periods.length()").value(2))
            .andExpect(jsonPath("$.periods[0].period_id").value(11))
            .andExpect(jsonPath("$.periods[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$.periods[0].is_current").value(true))
            .andExpect(jsonPath("$.periods[0].package_id").value(100))
            .andExpect(jsonPath("$.periods[0].package_name").value("Бюджетный"))
            .andExpect(jsonPath("$.periods[0].total_traffic_gb").value(30.72))
            .andExpect(jsonPath("$.periods[0].total_minutes").value(1500))
            .andExpect(jsonPath("$.periods[1].period_id").value(10))
            .andExpect(jsonPath("$.periods[1].status").value("ARCHIVED"))
            .andExpect(jsonPath("$.periods[1].is_current").value(false));
        verify(groupPeriodService).getPeriods(5L, 9L);
    }

    @Test void getPeriodsReturns401WithoutAuth() throws Exception {
        mockMvc.perform(get("/api/v1/groups/5/periods"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
        verify(groupPeriodService, never()).getPeriods(eq(5L), any());
    }

    @Test void getPeriodsReturns403ForNonMember() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupPeriodService.getPeriods(5L, 9L))
            .thenThrow(new AuthorizationException("FORBIDDEN", "User is not a member of the group"));

        mockMvc.perform(get("/api/v1/groups/5/periods"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getPeriodsReturns404WhenGroupNotFound() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupPeriodService.getPeriods(5L, 9L))
            .thenThrow(new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found", HttpStatus.NOT_FOUND));

        mockMvc.perform(get("/api/v1/groups/5/periods"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }

    @Test void getStatisticsReturns200WithQueryParams() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        StatisticsResponse response = new StatisticsResponse(
            5L, 11L,
            OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.UTC),
            false,
            List.of(new MemberUsageStat(
                9L, "+7009", "Иван", 2.5, 25L,
                List.of(new DailyUsageEntry(LocalDate.of(2026, 11, 15), 2.5, 25L)))));
        when(groupStatisticsService.getStatistics(5L, 9L, 11L, "TRAFFIC")).thenReturn(response);

        mockMvc.perform(get("/api/v1/groups/5/statistics")
                .param("period_id", "11")
                .param("resource_type", "TRAFFIC"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.period_id").value(11))
            .andExpect(jsonPath("$.period_start").exists())
            .andExpect(jsonPath("$.period_end").exists())
            .andExpect(jsonPath("$.is_archived").value(false))
            .andExpect(jsonPath("$.members[0].user_id").value(9))
            .andExpect(jsonPath("$.members[0].total_traffic_gb").value(2.5))
            .andExpect(jsonPath("$.members[0].total_minutes").value(25))
            .andExpect(jsonPath("$.members[0].daily[0].date").value("2026-11-15"));
        verify(groupStatisticsService).getStatistics(5L, 9L, 11L, "TRAFFIC");
    }

    @Test void getStatisticsReturns401WithoutAuth() throws Exception {
        mockMvc.perform(get("/api/v1/groups/5/statistics"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void getStatisticsReturns403ForNonMember() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupStatisticsService.getStatistics(5L, 9L, null, null))
            .thenThrow(new AuthorizationException("FORBIDDEN", "User is not a member of the group"));

        mockMvc.perform(get("/api/v1/groups/5/statistics"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getStatisticsReturns404ForUnknownPeriod() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupStatisticsService.getStatistics(5L, 9L, 99L, null))
            .thenThrow(new BusinessRuleViolationException(
                "PERIOD_NOT_FOUND", "Period not found", HttpStatus.NOT_FOUND));

        mockMvc.perform(get("/api/v1/groups/5/statistics").param("period_id", "99"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("PERIOD_NOT_FOUND"));
    }

    @Test void getForecastReturns200WithDefaultTraffic() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        ForecastResponse response = new ForecastResponse(
            5L, "TRAFFIC", 18.5, 2.3,
            LocalDate.of(2026, 11, 27),
            true,
            OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, ZoneOffset.UTC),
            List.of(new MemberForecast(9L, "+7009", "Иван", 0.75,
                LocalDate.of(2026, 11, 29), true)));
        when(groupForecastService.getForecast(5L, 9L, null)).thenReturn(response);

        mockMvc.perform(get("/api/v1/groups/5/forecast"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.group_id").value(5))
            .andExpect(jsonPath("$.resource_type").value("TRAFFIC"))
            .andExpect(jsonPath("$.remaining").value(18.5))
            .andExpect(jsonPath("$.avg_daily_consumption").value(2.3))
            .andExpect(jsonPath("$.predicted_exhaustion_date").value("2026-11-27"))
            .andExpect(jsonPath("$.is_reliable").value(true))
            .andExpect(jsonPath("$.period_end").exists())
            .andExpect(jsonPath("$.members[0].user_id").value(9))
            .andExpect(jsonPath("$.members[0].avg_daily_consumption").value(0.75));
        verify(groupForecastService).getForecast(5L, 9L, null);
    }

    @Test void getForecastReturns401WithoutAuth() throws Exception {
        mockMvc.perform(get("/api/v1/groups/5/forecast"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void getForecastReturns403ForNonMember() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupForecastService.getForecast(5L, 9L, null))
            .thenThrow(new AuthorizationException("FORBIDDEN", "User is not a member of the group"));

        mockMvc.perform(get("/api/v1/groups/5/forecast"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error_code").value("FORBIDDEN"));
    }

    @Test void getForecastReturns400ForInvalidResourceType() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupForecastService.getForecast(5L, 9L, "GB"))
            .thenThrow(new BusinessRuleViolationException(
                "VALIDATION_ERROR", "Invalid resource_type: GB", HttpStatus.BAD_REQUEST));

        mockMvc.perform(get("/api/v1/groups/5/forecast").param("resource_type", "GB"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_code").value("VALIDATION_ERROR"));
    }

    @Test void getForecastReturns404ForUnknownGroup() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupForecastService.getForecast(99L, 9L, null))
            .thenThrow(new BusinessRuleViolationException(
                "GROUP_NOT_FOUND", "Group not found: 99", HttpStatus.NOT_FOUND));

        mockMvc.perform(get("/api/v1/groups/99/forecast"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("GROUP_NOT_FOUND"));
    }
        
    @Test void getHistoryReturns200ForOwner() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        HistoryResponse response = new HistoryResponse(
            List.of(new AuditLogEntry(
                10L, 5L, 42L, "LIMIT_CHANGED", 9L,
                Map.of("resource_type", "TRAFFIC", "new_limit", 10.0),
                OffsetDateTime.of(2026, 11, 17, 14, 22, 0, 0, ZoneOffset.UTC))),
            new PaginationInfo(1, 20, 0));
        when(groupHistoryService.getHistory(5L, 9L, null, null)).thenReturn(response);

        mockMvc.perform(get("/api/v1/groups/5/history"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].action_type").value("LIMIT_CHANGED"))
            .andExpect(jsonPath("$.items[0].details.new_limit").value(10.0))
            .andExpect(jsonPath("$.pagination.total").value(1));
    }

    @Test void getHistoryReturns401WithoutAuth() throws Exception {
        AuthContext.clear();
        mockMvc.perform(get("/api/v1/groups/5/history"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test void getHistoryReturns400ForInvalidLimit() throws Exception {
        AuthContext.set(new AuthContext.UserContext(9L, "SUBSCRIBER"));
        when(groupHistoryService.getHistory(5L, 9L, 51, 0))
            .thenThrow(new BusinessRuleViolationException(
                "VALIDATION_ERROR", "Invalid pagination parameters", HttpStatus.BAD_REQUEST));

        mockMvc.perform(get("/api/v1/groups/5/history")
                .param("limit", "51").param("offset", "0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_code").value("VALIDATION_ERROR"));
    }
}
