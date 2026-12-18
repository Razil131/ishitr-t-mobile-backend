package ru.tmobile.backend.users.controller;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.dto.UpdateUserRequest;
import ru.tmobile.backend.auth.dto.UserProfileResponse;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.groups.entity.GroupMemberEntity;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.users.dto.UserCreateRequest;
import ru.tmobile.backend.users.dto.UserResponse;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;
import ru.tmobile.backend.users.service.UserService;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserService userService;
    private final VirtualClockService virtualClock;

    @GetMapping("/active")
    public List<Long> getActiveUsers() {
        return groupMemberRepository.findUserIdsByStatus(MemberStatus.ACTIVE);
    }

    @GetMapping
    public List<UserResponse> getUsers() {
        return userRepository.findAll().stream()
                .map(this::toResponse)
                .toList();
    }

    @PostMapping
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody UserCreateRequest request) {
        String phone = request.phoneNumber();
        if (userRepository.existsByPhoneNumber(phone)) {
            throw new BusinessRuleViolationException(
                "USER_ALREADY_EXISTS",
                "User with this phone number already exists",
                HttpStatus.CONFLICT);
        }

        ZoneId zone = virtualClock.getZone();
        OffsetDateTime now = virtualClock.instant().atZone(zone).toOffsetDateTime();

        UserEntity user = new UserEntity();
        user.setPhoneNumber(phone);
        user.setCreatedAt(now);
        userRepository.save(user);

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(user));
    }

    @GetMapping("/{userId}")
    public UserResponse getUser(@PathVariable Long userId) {
        UserEntity user = userRepository.findById(userId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "USER_NOT_FOUND", "User not found: " + userId, HttpStatus.NOT_FOUND));
        return toResponse(user);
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

    private UserResponse toResponse(UserEntity user) {
        GroupMemberEntity membership = groupMemberRepository.findByUserId(user.getId()).stream()
            .max(Comparator.comparing(GroupMemberEntity::getId))
            .orElse(null);
        if (membership == null) {
            return new UserResponse(user.getId(), user.getPhoneNumber(), user.getName(), null, null, null);
        }
        return new UserResponse(
            user.getId(),
            user.getPhoneNumber(),
            user.getName(),
            membership.getGroupId(),
            membership.getRole().name(),
            membership.getStatus().name()
        );
    }
}
