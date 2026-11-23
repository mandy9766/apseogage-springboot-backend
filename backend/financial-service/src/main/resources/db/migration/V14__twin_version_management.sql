-- S15P21A308-267 / BE-019. 기존 버전을 현재 원본으로 backfill하지 않는다.
ALTER TABLE financial.financial_twin_version
    ADD COLUMN input_components JSONB,
    ADD COLUMN account_balance_snapshot JSONB;

ALTER TABLE financial.financial_twin_cash_flow ADD COLUMN source_type VARCHAR(30);

CREATE TABLE financial.twin_version_request (
    financial_twin_id BIGINT NOT NULL REFERENCES financial.financial_twin(financial_twin_id) ON DELETE CASCADE,
    idempotency_key UUID NOT NULL,
    generation_reason VARCHAR(30) NOT NULL,
    twin_version_id BIGINT NOT NULL REFERENCES financial.financial_twin_version(twin_version_id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (financial_twin_id, idempotency_key)
);

COMMENT ON COLUMN financial.financial_twin_version.snapshot_hash IS 'BE-019: 버전 생성 당시 비식별 계산 입력 SHA-256. NULL은 미기록 구버전';
COMMENT ON COLUMN financial.financial_twin_version.input_components IS 'BE-019: 입력 구성별 SHA-256. 변경 사유 감사 근거';
COMMENT ON COLUMN financial.financial_twin_version.account_balance_snapshot IS 'BE-019: 생성 당시 검증된 계좌의 내부 ID·잔액 근거. 계좌번호 제외';
COMMENT ON COLUMN financial.financial_twin_cash_flow.source_type IS 'BE-019: 생성 당시 원본 출처 유형. 과거 조회에서 현재 원본을 참조하지 않음';
