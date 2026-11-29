package ru.tmobile.backend.groups.analytics.entity;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "archived_period_usage_stats")
@Getter @Setter
public class ArchivedPeriodUsageStatEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "total_minutes", nullable = false)
    private Long totalMinutes;

    @Column(name = "total_traffic", nullable = false)
    private Double totalTraffic;

    @Column(name = "archived_at", nullable = false)
    private OffsetDateTime archivedAt;
}