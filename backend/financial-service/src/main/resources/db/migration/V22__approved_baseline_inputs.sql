-- One complete approved set per immutable Twin version; no invented legacy metadata.
ALTER TABLE financial.financial_twin_baseline DROP CONSTRAINT financial_twin_baseline_schema_version_check;
ALTER TABLE financial.financial_twin_baseline ADD CONSTRAINT financial_twin_baseline_schema_version_check CHECK (schema_version IN (1,2));
CREATE TABLE financial.twin_approved_assumption (
    twin_version_id BIGINT PRIMARY KEY REFERENCES financial.financial_twin_version(twin_version_id) ON DELETE CASCADE,
    assumptions JSONB NOT NULL CHECK (jsonb_typeof(assumptions)='object'),
    assumption_version CHAR(64) NOT NULL,
    approved_by_user_id BIGINT NOT NULL CHECK (approved_by_user_id > 0),
    confirmed_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE financial.twin_assumption_request (
    financial_twin_id BIGINT NOT NULL REFERENCES financial.financial_twin(financial_twin_id) ON DELETE CASCADE,
    idempotency_key UUID NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    request_hash CHAR(64) NOT NULL,
    twin_version_id BIGINT NOT NULL REFERENCES financial.financial_twin_version(twin_version_id) ON DELETE CASCADE,
    response_snapshot JSONB NOT NULL CHECK (jsonb_typeof(response_snapshot)='object'),
    PRIMARY KEY(financial_twin_id,idempotency_key)
);
ALTER TABLE financial.financial_twin_cash_flow ADD COLUMN source_public_id VARCHAR(100);
ALTER TABLE financial.twin_build_job ADD COLUMN minimum_reserve_amount BIGINT CHECK (minimum_reserve_amount BETWEEN 0 AND 9007199254740991);
ALTER TABLE financial.twin_build_job ADD COLUMN calculation_user_id BIGINT CHECK (calculation_user_id > 0),
    ADD COLUMN calculation_request_id VARCHAR(100),
    ADD CONSTRAINT twin_build_calculation_context_check CHECK (
        (minimum_reserve_amount IS NULL AND calculation_user_id IS NULL AND calculation_request_id IS NULL) OR
        (minimum_reserve_amount IS NOT NULL AND calculation_user_id IS NOT NULL AND calculation_request_id IS NOT NULL));
COMMENT ON COLUMN financial.financial_twin_cash_flow.source_public_id IS 'Original opaque cfe_ public ID frozen at capture; legacy NULL stays unknown';
COMMENT ON COLUMN financial.twin_build_job.minimum_reserve_amount IS 'Trusted Auth value at first explicit acceptance; NULL means legacy contextless job';
