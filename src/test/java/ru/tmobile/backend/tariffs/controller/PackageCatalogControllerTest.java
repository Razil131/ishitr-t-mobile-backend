package ru.tmobile.backend.tariffs.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.exception.GlobalExceptionHandler;
import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;
import ru.tmobile.backend.tariffs.repository.ServicePackageRepository;

class PackageCatalogControllerTest {
    MockMvc mockMvc;
    ServicePackageRepository repo;

    @BeforeEach void up() {
        repo = mock(ServicePackageRepository.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PackageCatalogController(repo))
            .setControllerAdvice(new GlobalExceptionHandler(new VirtualClockService()))
            .build();
    }

    private ServicePackageEntity pkg(long id, String name, double traffic, long minutes) {
        ServicePackageEntity entity = new ServicePackageEntity();
        entity.setId(id);
        entity.setName(name);
        entity.setTotalTraffic(traffic);
        entity.setTotalMinutes(minutes);
        return entity;
    }

    @Test void getPackagesReturnsCatalogWrappedInPackagesArray() throws Exception {
        when(repo.findAll()).thenReturn(List.of(
            pkg(100L, "Basic", 10.0, 500L),
            pkg(200L, "Max", 63.31, 1500L)));

        mockMvc.perform(get("/api/v1/packages"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.packages.length()").value(2))
            .andExpect(jsonPath("$.packages[0].package_id").value(100))
            .andExpect(jsonPath("$.packages[0].name").value("Basic"))
            .andExpect(jsonPath("$.packages[0].total_traffic_gb").value(10.0))
            .andExpect(jsonPath("$.packages[0].total_minutes").value(500))
            .andExpect(jsonPath("$.packages[1].package_id").value(200))
            .andExpect(jsonPath("$.packages[1].total_traffic_gb").value(63.31));
    }

    @Test void getPackagesReturnsEmptyArrayWhenNoTariffsConfigured() throws Exception {
        when(repo.findAll()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/packages"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.packages.length()").value(0));
    }
}
