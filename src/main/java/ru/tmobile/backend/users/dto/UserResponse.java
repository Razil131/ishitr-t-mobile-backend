package ru.tmobile.backend.users.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserResponse(
    @JsonProperty("user_id")
    Long userId,

    @JsonProperty("phone_number")
    String phoneNumber,

    @JsonProperty("name")
    String name,

    @JsonProperty("group_id")
    Long groupId,

    @JsonProperty("role")
    String role,

    @JsonProperty("status")
    String status
) {}
