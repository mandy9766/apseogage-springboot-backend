-- Only identities are added to old baselines; their frozen input/output stays unchanged.
ALTER TABLE financial.financial_twin_baseline ADD COLUMN public_id VARCHAR(40);
UPDATE financial.financial_twin_baseline
SET public_id = 'bsl_0' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 25));
ALTER TABLE financial.financial_twin_baseline ALTER COLUMN public_id SET NOT NULL;
CREATE UNIQUE INDEX financial_twin_baseline_public_id_uq ON financial.financial_twin_baseline(public_id);

CREATE TABLE financial.twin_build_job (
    job_id VARCHAR(40) PRIMARY KEY,
    business_id BIGINT NOT NULL CHECK (business_id > 0),
    store_id BIGINT NOT NULL CHECK (store_id > 0),
    requested_by_user_id BIGINT NOT NULL CHECK (requested_by_user_id > 0),
    request_id VARCHAR(100),
    idempotency_key UUID NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    public_reason VARCHAR(30) NOT NULL CHECK (public_reason IN ('INITIAL','USER_CONFIRMATION','NEW_DATA','CLASSIFICATION_CHANGED')),
    generation_reason VARCHAR(30) NOT NULL CHECK (generation_reason IN ('INITIAL_SYNC','INCREMENTAL_SYNC','USER_CORRECTION')),
    generation_key UUID NOT NULL,
    requested_base_date DATE NOT NULL,
    event_id UUID NOT NULL UNIQUE,
    retry_of_job_id VARCHAR(40) REFERENCES financial.twin_build_job(job_id),
    status VARCHAR(20) NOT NULL CHECK (status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED')),
    attempt INTEGER NOT NULL DEFAULT 0 CHECK (attempt >= 0),
    owner_token UUID,
    lease_expires_at TIMESTAMPTZ,
    retryable BOOLEAN NOT NULL DEFAULT false,
    error_code VARCHAR(50),
    result_version BIGINT,
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (business_id,store_id,idempotency_key),
    CHECK ((status = 'RUNNING') = (owner_token IS NOT NULL AND lease_expires_at IS NOT NULL)),
    CHECK ((status = 'SUCCEEDED') = (result_version IS NOT NULL)),
    CHECK (result_version IS NULL OR result_version > 0)
);
CREATE UNIQUE INDEX twin_build_job_active_scope_uq ON financial.twin_build_job(business_id,store_id)
WHERE status IN ('QUEUED','RUNNING');
CREATE INDEX twin_build_job_recovery_idx ON financial.twin_build_job(status,lease_expires_at,created_at);
CREATE INDEX twin_build_job_latest_idx ON financial.twin_build_job(business_id,store_id,created_at DESC);
