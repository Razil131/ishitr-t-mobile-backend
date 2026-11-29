package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record UserSearchResponse (
    @JsonProperty("results")
    List<Contact> results
) {}
