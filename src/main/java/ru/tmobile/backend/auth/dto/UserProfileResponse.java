package ru.tmobile.backend.auth.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import ru.tmobile.backend.groups.dto.GroupContext;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserProfileResponse (
    UserProfile user,
    GroupContext group
) {}
