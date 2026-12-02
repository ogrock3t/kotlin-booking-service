ALTER TABLE users RENAME CONSTRAINT users_email_key TO uq_users_email;
ALTER TABLE users RENAME CONSTRAINT users_api_key_hash_key TO uq_users_api_key_hash;

ALTER TABLE users
    ALTER COLUMN api_key_hash TYPE BYTEA USING decode(api_key_hash, 'hex'),
    ADD COLUMN key_scheme SMALLINT NOT NULL DEFAULT 1 CHECK (key_scheme IN (1, 2)),
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 1 CHECK (version > 0),
    ADD COLUMN creation_id UUID,
    ADD COLUMN creation_fingerprint BYTEA,
    ADD CONSTRAINT uq_users_creation_id UNIQUE (creation_id),
    ADD CONSTRAINT ck_users_api_key_hash_size CHECK (octet_length(api_key_hash) = 32),
    ADD CONSTRAINT ck_users_normalized_email CHECK (email = lower(btrim(email))),
    ADD CONSTRAINT ck_users_creation_fingerprint CHECK (
        (creation_id IS NULL AND creation_fingerprint IS NULL)
        OR (creation_id IS NOT NULL AND creation_fingerprint IS NOT NULL AND octet_length(creation_fingerprint) = 32)
    );

CREATE INDEX idx_users_admin ON users (id) WHERE role = 'ADMIN';
