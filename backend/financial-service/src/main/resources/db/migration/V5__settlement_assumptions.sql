-- S15P21A308-239 / BE-008: 사용자 승인 가정과 추정 원본을 분리한다.
CREATE TABLE financial.settlement_assumption (
    business_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    pos_source_id BIGINT NOT NULL REFERENCES financial.data_source(data_source_id),
    bank_source_id BIGINT NOT NULL REFERENCES financial.data_source(data_source_id),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    status VARCHAR(20),
    approved_rate NUMERIC(7,6),
    approved_lag_days INTEGER,
    evidence_hash VARCHAR(64),
    request_hash VARCHAR(64),
    decided_by BIGINT,
    decided_at TIMESTAMPTZ,
    PRIMARY KEY (business_id, store_id, pos_source_id, bank_source_id),
    CHECK ((version = 0 AND status IS NULL AND approved_rate IS NULL AND approved_lag_days IS NULL)
        OR (version > 0 AND status IS NOT NULL AND status IN ('CONFIRMED','MODIFIED','DEFERRED')
            AND evidence_hash IS NOT NULL AND request_hash IS NOT NULL AND decided_by IS NOT NULL AND decided_at IS NOT NULL)),
    CHECK ((status IN ('CONFIRMED','MODIFIED') AND approved_rate IS NOT NULL AND approved_lag_days IS NOT NULL
            AND approved_rate >= 0 AND approved_rate < 1 AND approved_lag_days BETWEEN 0 AND 60)
        OR (status IS NULL OR status = 'DEFERRED') AND approved_rate IS NULL AND approved_lag_days IS NULL)
);

CREATE TABLE financial.settlement_assumption_revision (
    business_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    pos_source_id BIGINT NOT NULL,
    bank_source_id BIGINT NOT NULL,
    version BIGINT NOT NULL CHECK (version > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('CONFIRMED','MODIFIED','DEFERRED')),
    approved_rate NUMERIC(7,6),
    approved_lag_days INTEGER,
    evidence_hash VARCHAR(64) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    decided_by BIGINT NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,
    estimate_snapshot JSONB NOT NULL,
    PRIMARY KEY (business_id, store_id, pos_source_id, bank_source_id, version),
    FOREIGN KEY (business_id, store_id, pos_source_id, bank_source_id)
        REFERENCES financial.settlement_assumption(business_id, store_id, pos_source_id, bank_source_id),
    CHECK ((status IN ('CONFIRMED','MODIFIED') AND approved_rate IS NOT NULL AND approved_lag_days IS NOT NULL
            AND approved_rate >= 0 AND approved_rate < 1 AND approved_lag_days BETWEEN 0 AND 60)
        OR status = 'DEFERRED' AND approved_rate IS NULL AND approved_lag_days IS NULL)
);

COMMENT ON TABLE financial.settlement_assumption IS 'BE-008: 소스 쌍별 사용자 승인 가정. 실제 입금 또는 Twin 반영을 뜻하지 않는다';
COMMENT ON TABLE financial.settlement_assumption_revision IS 'BE-008: 결정 당시 추정·근거와 사용자 입력을 보존하는 버전 이력';
