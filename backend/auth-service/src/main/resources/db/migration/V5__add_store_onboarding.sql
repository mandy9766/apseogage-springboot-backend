-- STORE-01/02: current values are persisted, with field-level inheritance.
ALTER TABLE core.store ADD COLUMN industry VARCHAR(50);
ALTER TABLE core.store ADD COLUMN minimum_reserve_amount BIGINT;
ALTER TABLE core.store ADD COLUMN inherits_industry BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE core.store ADD COLUMN inherits_minimum_reserve BOOLEAN NOT NULL DEFAULT TRUE;

UPDATE core.store s
SET industry = b.business_type, minimum_reserve_amount = b.minimum_reserve_balance
FROM core.business b WHERE b.business_id = s.business_id;

ALTER TABLE core.store ALTER COLUMN industry SET NOT NULL;
ALTER TABLE core.store ALTER COLUMN minimum_reserve_amount SET NOT NULL;
ALTER TABLE core.store ADD CONSTRAINT store_reserve_ck CHECK (minimum_reserve_amount >= 0);

-- Business-row locking enforces the MVP creation limit without deleting legacy stores.
-- The key is isolated by both authenticated user and authorized business.
CREATE TABLE core.store_idempotency (
  user_id BIGINT NOT NULL,
  business_id BIGINT NOT NULL,
  idempotency_key UUID NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  store_id BIGINT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  CONSTRAINT store_idempotency_pk PRIMARY KEY (user_id, business_id, idempotency_key),
  CONSTRAINT store_idempotency_user_fk FOREIGN KEY (user_id) REFERENCES core.app_user(user_id),
  CONSTRAINT store_idempotency_business_fk FOREIGN KEY (business_id) REFERENCES core.business(business_id) ON DELETE CASCADE,
  CONSTRAINT store_idempotency_store_fk FOREIGN KEY (store_id) REFERENCES core.store(store_id) ON DELETE CASCADE
);
CREATE INDEX fk_lookup_store_idempotency_business ON core.store_idempotency(business_id);
CREATE INDEX fk_lookup_store_idempotency_store ON core.store_idempotency(store_id);
