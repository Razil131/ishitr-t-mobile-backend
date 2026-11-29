package ru.tmobile.backend.consumption.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.tmobile.backend.consumption.entity.ConsumptionEventEntity;

public interface ConsumptionEventRepository extends JpaRepository<ConsumptionEventEntity, String> {
    List<ConsumptionEventEntity> findByUserId(Long userId);
    boolean existsByEventId(String eventId);
}