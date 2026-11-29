package ru.tmobile.backend.auth.dto;

public record RefreshResponse(
    TokenPair tokens
){}
