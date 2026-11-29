package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ContactsResponse(
    @JsonProperty("contacts")
    List<Contact> contacts
){}
