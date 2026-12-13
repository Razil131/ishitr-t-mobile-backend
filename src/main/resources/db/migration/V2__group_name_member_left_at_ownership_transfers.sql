ALTER TABLE family_groups ADD COLUMN IF NOT EXISTS name VARCHAR(100);
ALTER TABLE group_members ADD COLUMN IF NOT EXISTS left_at TIMESTAMP WITH TIME ZONE;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'e_transfer_status') THEN
        CREATE TYPE E_TRANSFER_STATUS AS ENUM ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EXPIRED');
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS ownership_transfers (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL,
    from_user_id BIGINT NOT NULL,
    to_user_id BIGINT NOT NULL,
    status E_TRANSFER_STATUS NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_ownership_transfers_group FOREIGN KEY (group_id) REFERENCES family_groups(id) ON DELETE RESTRICT,
    CONSTRAINT fk_ownership_transfers_from_user FOREIGN KEY (from_user_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_ownership_transfers_to_user FOREIGN KEY (to_user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_ownership_transfers_group_id ON ownership_transfers(group_id);
CREATE INDEX IF NOT EXISTS idx_ownership_transfers_to_user ON ownership_transfers(to_user_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_pending_transfer_per_group
    ON ownership_transfers(group_id) WHERE status = 'PENDING';

INSERT INTO ownership_transfers (group_id, from_user_id, to_user_id, status, created_at, expires_at)
SELECT
    fg.id,
    (fg.pending_transfer->>'fromUserId')::BIGINT,
    (fg.pending_transfer->>'toUserId')::BIGINT,
    'PENDING',
    COALESCE((fg.pending_transfer->>'initiatedAt')::TIMESTAMPTZ, fg.created_at),
    COALESCE((fg.pending_transfer->>'initiatedAt')::TIMESTAMPTZ, fg.created_at) + INTERVAL '24 hours'
FROM family_groups fg
WHERE fg.pending_transfer IS NOT NULL
  AND fg.pending_transfer->>'fromUserId' IS NOT NULL
  AND fg.pending_transfer->>'toUserId' IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM ownership_transfers ot
      WHERE ot.group_id = fg.id AND ot.status = 'PENDING'
  );

ALTER TABLE family_groups DROP COLUMN IF EXISTS pending_transfer;

ALTER TYPE E_ACTION_TYPE ADD VALUE IF NOT EXISTS 'PACKAGE_CHANGED';