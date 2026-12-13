package ru.tmobile.backend.tariffs.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.groups.dto.PackageCatalogItem;
import ru.tmobile.backend.groups.dto.PackageListResponse;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@RestController
@RequestMapping("/api/v1/packages")
@RequiredArgsConstructor
public class PackageCatalogController {

    private final ServicePackageRepository packageRepository;

    @GetMapping
    public PackageListResponse getPackages() {
        List<PackageCatalogItem> packages = packageRepository.findAll().stream()
            .map(pkg -> new PackageCatalogItem(
                pkg.getId(), pkg.getName(), pkg.getTotalTraffic(), pkg.getTotalMinutes()))
            .toList();
        return new PackageListResponse(packages);
    }
}
