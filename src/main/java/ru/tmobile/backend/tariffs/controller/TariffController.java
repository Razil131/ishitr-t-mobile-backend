package ru.tmobile.backend.tariffs.controller;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.exception.BusinessRuleViolationException;
import ru.tmobile.backend.tariffs.dto.ServicePackageCreateRequest;
import ru.tmobile.backend.tariffs.dto.ServicePackageResponse;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@RestController
@RequestMapping("/api/v1/tariffs")
@RequiredArgsConstructor
public class TariffController {

    private final ServicePackageRepository packageRepository;

    @GetMapping
    public List<ServicePackageResponse> getTariffs() {
        return packageRepository.findAll().stream()
            .map(this::toResponse)
            .toList();
    }

    @GetMapping("/{packageId}")
    public ServicePackageResponse getTariff(@PathVariable Long packageId) {
        ServicePackageEntity pkg = packageRepository.findById(packageId)
            .orElseThrow(() -> new BusinessRuleViolationException(
                "PACKAGE_NOT_FOUND", "Tariff not found: " + packageId, HttpStatus.NOT_FOUND));
        return toResponse(pkg);
    }

    @PostMapping
    public ResponseEntity<ServicePackageResponse> createTariff(
            @Valid @RequestBody ServicePackageCreateRequest request) {
        ServicePackageEntity entity = new ServicePackageEntity();
        entity.setName(request.name());
        entity.setTotalTraffic(request.totalTrafficGb());
        entity.setTotalMinutes(request.totalMinutes());

        ServicePackageEntity saved = packageRepository.save(entity);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(saved));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTariff(@PathVariable Long id) {
        try {
            packageRepository.deleteById(id);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Невозможно удалить тариф: он используется в активных подписках групп"
            );
        }
    }

    private ServicePackageResponse toResponse(ServicePackageEntity pkg) {
        return new ServicePackageResponse(
            pkg.getId(),
            pkg.getName(),
            pkg.getTotalTraffic(),
            pkg.getTotalMinutes()
        );
    }
}
