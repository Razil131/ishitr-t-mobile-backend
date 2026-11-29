package ru.tmobile.backend.users.controller;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.dto.UpdateUserRequest;
import ru.tmobile.backend.auth.dto.UserProfileResponse;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.groups.entity.FamilyGroupEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.FamilyGroupRepository;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;
import ru.tmobile.backend.users.service.UserService;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final FamilyGroupRepository familyGroupRepository;
    private final UserService userService;

    @GetMapping("/active")
    public List<Long> getActiveUsers() {
        return groupMemberRepository.findUserIdsByStatus(MemberStatus.ACTIVE);
    }

    @GetMapping
    public List<Map<String, Object>> getUsers() {
        List<UserEntity> users = userRepository.findAll();
        List<GroupMemberEntity> members = groupMemberRepository.findAll();
        List<FamilyGroupEntity> groups = familyGroupRepository.findAll();

        Map<Long, GroupMemberEntity> memberMap = members.stream()
                .collect(Collectors.toMap(GroupMemberEntity::getUserId, m -> m, (a, b) -> a));
        Map<Long, FamilyGroupEntity> groupMap = groups.stream()
                .collect(Collectors.toMap(FamilyGroupEntity::getId, g -> g, (a, b) -> a));

        return users.stream().map(u -> {
            GroupMemberEntity member = memberMap.get(u.getId());
            String groupName = "";
            if (member != null) {
                FamilyGroupEntity group = groupMap.get(member.getGroupId());
                if (group != null) {
                    Optional<UserEntity> owner = userRepository.findById(group.getOwnerId());
                    groupName = owner.map(o -> "Семья " + o.getName().split(" ")[0])
                            .orElse("Группа #" + group.getId());
                }
            }
            return Map.<String, Object>of(
                    "user_id", u.getId(),
                    "phone_number", u.getPhoneNumber(),
                    "name", u.getName() != null ? u.getName() : "",
                    "group_id", member != null ? member.getGroupId() : 0L,
                    "group_name", groupName,
                    "role", member != null ? member.getRole().name() : "MEMBER",
                    "status", member != null ? member.getStatus().name() : "INACTIVE"
            );
        }).collect(Collectors.toList());
    }

    @GetMapping("/me")
    public UserProfileResponse getProfile() {
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return userService.getProfile(userId);
    }

    @PatchMapping("/me")
    public UserProfileResponse updateProfile(@Valid @RequestBody UpdateUserRequest request) {
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }
        return userService.updateProfile(userId, request);
    }
    
}
