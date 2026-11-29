package ru.tmobile.backend.groups.analytics.dto;

public record PaginationInfo(
    long total,
    long limit,
    long offset
) {}