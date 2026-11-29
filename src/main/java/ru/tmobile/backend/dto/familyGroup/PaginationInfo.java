package ru.tmobile.backend.dto.familyGroup;

public record PaginationInfo(
    long total,
    long limit,
    long offset
) {}