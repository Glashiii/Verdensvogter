CREATE TABLE IF NOT EXISTS backup_heads (
    owner_id BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL CHECK (revision >= 0)
);

CREATE TABLE IF NOT EXISTS backup_snapshots (
    owner_id BIGINT NOT NULL REFERENCES backup_heads(owner_id),
    revision BIGINT NOT NULL CHECK (revision > 0),
    saved_at BIGINT NOT NULL,
    archive BYTEA NOT NULL,
    PRIMARY KEY (owner_id, revision)
);

CREATE TABLE IF NOT EXISTS backup_worlds (
    owner_id BIGINT NOT NULL REFERENCES backup_heads(owner_id),
    id UUID NOT NULL,
    title VARCHAR(80) NOT NULL,
    PRIMARY KEY (owner_id, id)
);

ALTER TABLE backup_snapshots ADD COLUMN IF NOT EXISTS world_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';

CREATE INDEX IF NOT EXISTS backup_snapshots_world_revision
    ON backup_snapshots (owner_id, world_id, revision DESC);

INSERT INTO backup_worlds (owner_id, id, title)
SELECT DISTINCT owner_id, world_id, 'Мой мир'
FROM backup_snapshots
WHERE world_id = '00000000-0000-0000-0000-000000000000'
ON CONFLICT DO NOTHING;
