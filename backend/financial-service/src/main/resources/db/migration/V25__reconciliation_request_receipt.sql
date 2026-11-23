-- SET-03 response-loss replay, committed atomically with the manual link.
-- No FK to settlement_match: unlink must not erase the original receipt.
CREATE TABLE financial.reconciliation_request_receipt (
    business_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    idempotency_key UUID NOT NULL,
    store_id BIGINT NOT NULL,
    expected_event_id VARCHAR(40) NOT NULL,
    deposit_event_id VARCHAR(40) NOT NULL,
    reason VARCHAR(200),
    reconciliation_id VARCHAR(40) NOT NULL,
    diff_amount BIGINT NOT NULL,
    lag_days BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (business_id, actor_user_id, idempotency_key)
);
