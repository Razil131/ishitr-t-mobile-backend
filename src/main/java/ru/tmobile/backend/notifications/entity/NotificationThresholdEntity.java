package ru.tmobile.backend.notifications.entity;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import ru.tmobile.backend.consumption.entity.enums.ResourceType;
import ru.tmobile.backend.notifications.entity.enums.NotificationScope;

@Entity
@Table(name = "notification_thresholds")
@Getter
@Setter
public class NotificationThresholdEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "group_id")
    private Long groupId;

    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "resource_type", nullable = false, columnDefinition = "E_RESOURCE_TYPE")
    private ResourceType resourceType;

    @Column(name = "threshold_percent", nullable = false)
    private Integer thresholdPercent;

    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "scope_type", nullable = false, columnDefinition = "E_SCOPE_TYPE")
    private NotificationScope scopeType;
}
