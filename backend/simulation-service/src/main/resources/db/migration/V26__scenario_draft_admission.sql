-- V25 is reserved by the existing BE-020-1 baseline work; do not renumber applied migrations.
CREATE TABLE simulation.scenario_draft_receipt (
    user_id bigint NOT NULL,
    business_id bigint NOT NULL,
    store_id bigint NOT NULL,
    idempotency_key varchar(128) NOT NULL,
    request_hash char(64) NOT NULL,
    scenario_public_id varchar(40) NOT NULL,
    name varchar(160) NOT NULL,
    twin_version_no bigint NOT NULL CHECK (twin_version_no > 0),
    created_at timestamptz NOT NULL,
    PRIMARY KEY (user_id,business_id,store_id,idempotency_key)
);
COMMENT ON TABLE simulation.scenario_draft_receipt IS 'SCN-02 creation receipt; replay retains original public ID and confirmed Twin version';
