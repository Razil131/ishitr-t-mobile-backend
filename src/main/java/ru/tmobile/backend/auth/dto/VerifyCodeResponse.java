package ru.tmobile.backend.auth.dto;

import ru.tmobile.backend.groups.dto.GroupContext;

public record VerifyCodeResponse(
    TokenPair tokens,
    UserProfile user,
    Boolean is_new_user,
    GroupContext group
) {}
