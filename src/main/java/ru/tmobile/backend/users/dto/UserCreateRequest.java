package ru.tmobile.backend.users.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UserCreateRequest(
    @NotBlank(message = "phone_number is required")
    @Pattern(regexp = "^\\+7\\d{10}$", message = "phone_number must be in format +7XXXXXXXXXX")
    @JsonProperty("phone_number")
    String phoneNumber
) {}
