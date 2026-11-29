package ru.tmobile.backend.tariffs.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

@RestController
@RequestMapping("/api/v1/tariffs")
@RequiredArgsConstructor
public class TariffController {

    private final ServicePackageRepository packageRepository;

    @GetMapping
    public List<Map<String, Object>> getTariffs() {
        return packageRepository.findAll().stream()
                .map(p -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("package_id", p.getId());
                    map.put("name", p.getName());
                    map.put("total_traffic", p.getTotalTraffic());
                    map.put("total_minutes", p.getTotalMinutes());
                    return map;
                })
                .collect(Collectors.toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createTariff(@RequestBody Map<String, Object> body) {
        ServicePackageEntity entity = new ServicePackageEntity();
        entity.setName((String) body.get("name"));
        entity.setTotalTraffic(((Number) body.get("total_traffic")).doubleValue());
        entity.setTotalMinutes(((Number) body.get("total_minutes")).longValue());

        ServicePackageEntity saved = packageRepository.save(entity);

        Map<String, Object> result = new HashMap<>();
        result.put("package_id", saved.getId());
        result.put("name", saved.getName());
        result.put("total_traffic", saved.getTotalTraffic());
        result.put("total_minutes", saved.getTotalMinutes());
        return result;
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
}
