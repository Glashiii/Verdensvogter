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
