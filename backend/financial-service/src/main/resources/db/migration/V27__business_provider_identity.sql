-- OI-033: durable, non-secret provider identity; no Auth schema reads or userKey persistence.
CREATE TABLE financial.provider_business_identity (
 business_id BIGINT PRIMARY KEY CHECK (business_id > 0),
 business_public_id VARCHAR(40) NOT NULL UNIQUE,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 CONSTRAINT provider_business_public_id_ck CHECK (business_public_id ~ '^biz_[0-9A-HJKMNP-TV-Z]{26}$')
);
COMMENT ON TABLE financial.provider_business_identity IS 'Gateway-verified business identity for financial provider account recovery; contains no credentials or authorization replica';
-- Old verification challenges belong to the former shared provider account.
UPDATE financial.account_verification SET verification_status = 'EXPIRED', updated_at = CURRENT_TIMESTAMP
 WHERE provider = 'SSAFY_FINANCE' AND adapter_mode = 'REAL' AND used_at IS NULL
 AND verification_status IN ('PENDING','VERIFIED');
-- Keep all historical data. Only a fresh ownership check may reactivate these sources.
UPDATE financial.data_source SET connection_status = 'FAILED',
 last_error_code = 'EXTERNAL_AUTH_FAILED',
 last_error_message = '사업장별 금융 계정으로 계좌 소유 확인 후 다시 연결해 주세요.',
 credential_ref = NULL, updated_at = CURRENT_TIMESTAMP
 WHERE provider = 'SSAFY_FINANCE' AND is_mock = FALSE AND connection_status <> 'DISCONNECTED';
