package ru.tmobile.backend.groups.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.GlobalExceptionHandler;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

class ContactsControllerTest {
    MockMvc mockMvc;
    GroupMemberRepository memberRepository;
    UserRepository userRepository;

    @BeforeEach
    void up() {
        memberRepository = mock(GroupMemberRepository.class);
        userRepository = mock(UserRepository.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new ContactsController(memberRepository, userRepository))
            .setControllerAdvice(new GlobalExceptionHandler(new VirtualClockService()))
            .build();
    }

    @AfterEach
    void cleanAuthContext() {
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

    @Test
    void returnsUsersWithoutActiveGroupAndExcludesCaller() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));
        when(userRepository.findAll()).thenReturn(List.of(
            user(1L, "+79990000001", "Я"),
            user(2L, "+79990000002", "Пётр"),
            user(3L, "+79990000003", "Иван")));
        when(memberRepository.findUserIdsByStatus(MemberStatus.ACTIVE)).thenReturn(List.of(1L, 3L));

        mockMvc.perform(get("/api/v1/contacts"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.contacts.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].user_id").value(2))
            .andExpect(jsonPath("$.contacts[0].phone_number").value("+79990000002"))
            .andExpect(jsonPath("$.contacts[0].name").value("Пётр"));
    }

    @Test
    void returnsEmptyListWhenAllUsersAreInGroups() throws Exception {
        AuthContext.set(new AuthContext.UserContext(1L, "USER"));
        when(userRepository.findAll()).thenReturn(List.of(user(2L, "+79990000002", "Пётр")));
        when(memberRepository.findUserIdsByStatus(MemberStatus.ACTIVE)).thenReturn(List.of(2L));

        mockMvc.perform(get("/api/v1/contacts"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.contacts.length()").value(0));
    }

    @Test
    void returns401WithoutAuth() throws Exception {
        mockMvc.perform(get("/api/v1/contacts"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error_code").value("UNAUTHENTICATED"));
    }
}
