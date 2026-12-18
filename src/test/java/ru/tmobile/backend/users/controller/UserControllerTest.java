package ru.tmobile.backend.users.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ru.tmobile.backend.auth.dto.UpdateUserRequest;
import ru.tmobile.backend.auth.dto.UserProfile;
import ru.tmobile.backend.auth.dto.UserProfileResponse;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.GlobalExceptionHandler;
import ru.tmobile.backend.groups.dto.GroupContext;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberRole;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.users.dto.UserCreateRequest;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;
import ru.tmobile.backend.users.service.UserService;

class UserControllerTest {
    MockMvc mockMvc;
    UserRepository userRepository;
    GroupMemberRepository groupMemberRepository;
    UserService userService;
    VirtualClockService clock;
    ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void up() {
        userRepository = mock(UserRepository.class);
        groupMemberRepository = mock(GroupMemberRepository.class);
        userService = mock(UserService.class);
        clock = mock(VirtualClockService.class);
        when(clock.getZone()).thenReturn(java.time.ZoneId.of("Europe/Moscow"));
        when(clock.instant()).thenReturn(OffsetDateTime.parse("2026-01-15T12:00:00Z").toInstant());
        mockMvc = MockMvcBuilders.standaloneSetup(
                new UserController(userRepository, groupMemberRepository, userService, clock))
            .setControllerAdvice(new GlobalExceptionHandler(clock))
            .build();
    }

    @AfterEach
    void tearDown() {
        AuthContext.clear();
    }

    private UserEntity user(long id, String phone, String name) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setPhoneNumber(phone);
        user.setName(name);
        user.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return user;
    }

    private GroupMemberEntity member(long gid, long uid, MemberRole role) {
        GroupMemberEntity member = new GroupMemberEntity();
        member.setId(1L);
        member.setGroupId(gid);
        member.setUserId(uid);
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return member;
    }

    @Test
    void activeUsersReturnsListFromRepository() throws Exception {
        when(groupMemberRepository.findUserIdsByStatus(MemberStatus.ACTIVE)).thenReturn(List.of(1L, 2L, 3L));

        mockMvc.perform(get("/api/v1/users/active"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0]").value(1))
            .andExpect(jsonPath("$[1]").value(2))
            .andExpect(jsonPath("$[2]").value(3));
    }

    @Test
    void activeUsersReturnsEmptyArrayWhenNoneActive() throws Exception {
        when(groupMemberRepository.findUserIdsByStatus(MemberStatus.ACTIVE)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/users/active"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void getUsersReturnsDocumentedUserShape() throws Exception {
        UserEntity first = user(1L, "+79990000001", "Иван Иванов");
        UserEntity second = user(2L, "+79990000002", "Пётр Петров");
        when(userRepository.findAll()).thenReturn(List.of(first, second));
        when(groupMemberRepository.findByUserId(1L)).thenReturn(List.of(member(10L, 1L, MemberRole.OWNER)));
        when(groupMemberRepository.findByUserId(2L)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/users"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].user_id").value(1))
            .andExpect(jsonPath("$[0].phone_number").value("+79990000001"))
            .andExpect(jsonPath("$[0].name").value("Иван Иванов"))
            .andExpect(jsonPath("$[0].group_id").value(10))
            .andExpect(jsonPath("$[0].role").value("OWNER"))
            .andExpect(jsonPath("$[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$[1].user_id").value(2))
            .andExpect(jsonPath("$[1].name").value("Пётр Петров"))
            .andExpect(jsonPath("$[1].group_id").doesNotExist())
            .andExpect(jsonPath("$[1].role").doesNotExist());
    }

    @Test
    void createUserReturns201WithUser() throws Exception {
        when(userRepository.existsByPhoneNumber("+79990000001")).thenReturn(false);
        when(userRepository.save(any())).thenAnswer(i -> {
            UserEntity user = i.getArgument(0);
            user.setId(5L);
            return user;
        });
        when(groupMemberRepository.findByUserId(5L)).thenReturn(List.of());

        mockMvc.perform(post("/api/v1/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new UserCreateRequest("+79990000001"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user_id").value(5))
            .andExpect(jsonPath("$.phone_number").value("+79990000001"));
    }

    @Test
    void createUserReturns409ForDuplicatePhone() throws Exception {
        when(userRepository.existsByPhoneNumber("+79990000001")).thenReturn(true);

        mockMvc.perform(post("/api/v1/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new UserCreateRequest("+79990000001"))))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error_code").value("USER_ALREADY_EXISTS"));
    }

    @Test
    void createUserReturns400ForEmptyPhone() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone_number\":\"\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void getUserReturnsUserById() throws Exception {
        when(userRepository.findById(5L)).thenReturn(Optional.of(user(5L, "+79990000005", "Иван")));
        when(groupMemberRepository.findByUserId(5L)).thenReturn(List.of(member(10L, 5L, MemberRole.MEMBER)));

        mockMvc.perform(get("/api/v1/users/5"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user_id").value(5))
            .andExpect(jsonPath("$.phone_number").value("+79990000005"))
            .andExpect(jsonPath("$.group_id").value(10))
            .andExpect(jsonPath("$.role").value("MEMBER"));
    }

    @Test
    void getUserReturns404WhenMissing() throws Exception {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/users/99"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error_code").value("USER_NOT_FOUND"));
    }

    @Test
    void getProfileReturnsCurrentUserProfile() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "OWNER"));
        UserProfile profile = new UserProfile(1L, "+79990000001", "Иван", OffsetDateTime.now(ZoneOffset.UTC));
        GroupContext groupContext = new GroupContext(10L, "OWNER", 2);
        when(userService.getProfile(1L)).thenReturn(new UserProfileResponse(profile, groupContext));

        mockMvc.perform(get("/api/v1/users/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.user_id").value(1))
            .andExpect(jsonPath("$.user.name").value("Иван"))
            .andExpect(jsonPath("$.group.group_id").value(10))
            .andExpect(jsonPath("$.group.role").value("OWNER"))
            .andExpect(jsonPath("$.group.member_count").value(2));
    }

    @Test
    void getProfileReturns401WhenNotAuthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }

    @Test
    void updateProfileUpdatesNameAndReturnsProfile() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "MEMBER"));
        UserProfile profile = new UserProfile(1L, "+79990000001", "Новое Имя", OffsetDateTime.now(ZoneOffset.UTC));
        when(userService.updateProfile(eq(1L), any(UpdateUserRequest.class)))
            .thenReturn(new UserProfileResponse(profile, null));

        mockMvc.perform(patch("/api/v1/users/me")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new UpdateUserRequest("Новое Имя"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.name").value("Новое Имя"));
    }

    @Test
    void updateProfileReturns401WhenNotAuthenticated() throws Exception {
        mockMvc.perform(patch("/api/v1/users/me")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"test\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }
}
