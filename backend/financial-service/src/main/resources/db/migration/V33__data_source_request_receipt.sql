-- Financial owns the durable DS-02/04 response; credentials are never stored.
-- Retained with the source. Redis TTL controls only its disposable cache.
CREATE TABLE financial.data_source_request_receipt (
    business_id BIGINT NOT NULL,
    operation VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(255) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    data_source_public_id VARCHAR(255) NOT NULL REFERENCES financial.data_source(public_id),
    response_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (business_id, operation, idempotency_key)
);
