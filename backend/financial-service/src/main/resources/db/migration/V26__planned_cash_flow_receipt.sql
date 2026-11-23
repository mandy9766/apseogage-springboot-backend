-- TX-07 create replay. No FK to cash_flow_event: edits/deletion cannot erase the original response.
-- Stored in the same transaction as the event; scope includes actor and exact store.
CREATE TABLE financial.planned_cash_flow_receipt (
    business_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    idempotency_key UUID NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    response_snapshot JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (business_id, store_id, actor_user_id, idempotency_key)
);
