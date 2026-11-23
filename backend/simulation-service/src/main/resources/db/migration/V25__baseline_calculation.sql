-- Card-free, version-scoped baseline queue. No FK or reads across service schemas.
CREATE TABLE simulation.baseline_calculation (
    business_id bigint NOT NULL CHECK (business_id > 0),
    store_id bigint NOT NULL CHECK (store_id > 0),
    twin_version bigint NOT NULL CHECK (twin_version > 0),
    user_id bigint NOT NULL CHECK (user_id > 0),
    request_id varchar(100) NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED')),
    retryable boolean NOT NULL DEFAULT false,
    attempt integer NOT NULL DEFAULT 0,
    owner_id uuid,
    lease_expires_at timestamptz,
    input_json jsonb,
    input_hash varchar(64),
    result_json jsonb,
    error_code varchar(40),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (business_id, store_id, twin_version),
    CHECK ((input_json IS NULL) = (input_hash IS NULL)),
    CHECK (status <> 'SUCCEEDED' OR (input_json IS NOT NULL AND result_json IS NOT NULL)),
    CHECK (status <> 'RUNNING' OR (owner_id IS NOT NULL AND lease_expires_at IS NOT NULL))
);
CREATE INDEX baseline_calculation_pending_idx ON simulation.baseline_calculation (status, lease_expires_at, created_at)
    WHERE status IN ('PENDING','RUNNING');
