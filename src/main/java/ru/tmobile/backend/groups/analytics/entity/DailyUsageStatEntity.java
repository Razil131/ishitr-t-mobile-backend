package ru.tmobile.backend.groups.analytics.entity;

import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;

@Entity
@Table(name = "daily_usage_stats")
@Getter @Setter
public class DailyUsageStatEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "resource_type", nullable = false, columnDefinition = "E_RESOURCE_TYPE")
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.NAMED_ENUM)
    private ResourceType resourceType;

    @Column(nullable = false)
    private LocalDate date;

    @Column(nullable = false)
    private Double amount;
}