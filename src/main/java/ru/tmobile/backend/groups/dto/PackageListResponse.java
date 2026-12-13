package ru.tmobile.backend.groups.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PackageListResponse(
    @JsonProperty("packages")
    List<PackageCatalogItem> packages
) {}
