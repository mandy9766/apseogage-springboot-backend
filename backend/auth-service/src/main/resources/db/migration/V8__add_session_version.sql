ALTER TABLE core.app_user
    ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0
    CHECK (session_version >= 0);

COMMENT ON COLUMN core.app_user.session_version IS
    'Monotonic session revocation version; Auth JWT sv must match the current value';
