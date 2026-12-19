CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_thresholds_user
    ON notification_thresholds(user_id, resource_type, threshold_percent)
    WHERE scope_type = 'USER';

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_thresholds_group
    ON notification_thresholds(group_id, resource_type, threshold_percent)
    WHERE scope_type = 'GROUP';

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_logs_threshold_user_period
    ON notification_logs(threshold_id, user_id, period_id);

INSERT INTO notification_thresholds (user_id, group_id, resource_type, threshold_percent, scope_type)
SELECT gm.user_id, NULL, rt.resource_type, p.threshold_percent, 'USER'
FROM group_members gm
CROSS JOIN (VALUES
    ('TRAFFIC'::E_RESOURCE_TYPE),
    ('MINUTES'::E_RESOURCE_TYPE)
) AS rt(resource_type)
CROSS JOIN (VALUES (80), (100)) AS p(threshold_percent)
WHERE gm.status = 'ACTIVE'
  AND NOT EXISTS (
      SELECT 1
      FROM notification_thresholds nt
      WHERE nt.scope_type = 'USER'
        AND nt.user_id = gm.user_id
        AND nt.resource_type = rt.resource_type
        AND nt.threshold_percent = p.threshold_percent
  );

INSERT INTO notification_thresholds (user_id, group_id, resource_type, threshold_percent, scope_type)
SELECT NULL, fg.id, rt.resource_type, p.threshold_percent, 'GROUP'
FROM family_groups fg
CROSS JOIN (VALUES
    ('TRAFFIC'::E_RESOURCE_TYPE),
    ('MINUTES'::E_RESOURCE_TYPE)
) AS rt(resource_type)
CROSS JOIN (VALUES (80), (100)) AS p(threshold_percent)
WHERE fg.status = 'ACTIVE'
  AND NOT EXISTS (
      SELECT 1
      FROM notification_thresholds nt
      WHERE nt.scope_type = 'GROUP'
        AND nt.group_id = fg.id
        AND nt.resource_type = rt.resource_type
        AND nt.threshold_percent = p.threshold_percent
  );

CREATE TABLE IF NOT EXISTS notification_deliveries (
    id BIGSERIAL PRIMARY KEY,
    deduplication_key VARCHAR(255) NOT NULL,
    recipient_user_id BIGINT NOT NULL,
    group_id BIGINT,
    notification_type VARCHAR(48) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    data JSONB NOT NULL,
    threshold_id BIGINT,
    period_id BIGINT,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    CONSTRAINT uq_notification_deliveries_key UNIQUE (deduplication_key),
    CONSTRAINT fk_notification_deliveries_recipient
        FOREIGN KEY (recipient_user_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_notification_deliveries_group
        FOREIGN KEY (group_id) REFERENCES family_groups(id) ON DELETE RESTRICT,
    CONSTRAINT fk_notification_deliveries_threshold
        FOREIGN KEY (threshold_id) REFERENCES notification_thresholds(id) ON DELETE RESTRICT,
    CONSTRAINT chk_notification_deliveries_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'SENT')),
    CONSTRAINT chk_notification_deliveries_attempts CHECK (attempts >= 0)
);

CREATE INDEX IF NOT EXISTS idx_notification_deliveries_due
    ON notification_deliveries(status, next_attempt_at, id);
CREATE INDEX IF NOT EXISTS idx_notification_deliveries_recipient
    ON notification_deliveries(recipient_user_id);

INSERT INTO notification_deliveries (
    deduplication_key,
    recipient_user_id,
    group_id,
    notification_type,
    title,
    body,
    data,
    threshold_id,
    period_id,
    status,
    attempts,
    next_attempt_at,
    created_at,
    sent_at,
    last_error
)
SELECT
    'THRESHOLD:' || l.threshold_id || ':' || l.user_id || ':' || l.period_id,
    l.user_id,
    nt.group_id,
    'THRESHOLD',
    '',
    '',
    '{}'::jsonb,
    l.threshold_id,
    l.period_id,
    'SENT',
    1,
    l.sent_at,
    l.sent_at,
    l.sent_at,
    NULL
FROM notification_logs l
JOIN notification_thresholds nt ON nt.id = l.threshold_id
ON CONFLICT (deduplication_key) DO NOTHING;

ALTER TABLE consumption_events
    ADD COLUMN IF NOT EXISTS deducted_amount DOUBLE PRECISION;

CREATE INDEX IF NOT EXISTS idx_consumption_events_anomaly_window
    ON consumption_events(user_id, group_id, resource_type, processed_at);
