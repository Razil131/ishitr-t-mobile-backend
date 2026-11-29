package ru.tmobile.backend.tariffs.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.tariffs.entity.ServicePackageEntity;

public interface ServicePackageRepository extends JpaRepository<ServicePackageEntity, Long> {
}
