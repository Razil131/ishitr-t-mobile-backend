package ru.tmobile.backend.auth.dto;

import ru.tmobile.backend.groups.dto.GroupContext;

public record UserProfileResponse (
    UserProfile user,
    GroupContext group
) {}
