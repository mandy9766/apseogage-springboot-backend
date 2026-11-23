-- S15P21A308-258: 과거 Twin을 현재 반복비로 재해석하지 않는다.
-- 기존 버전에는 당시 값의 근거가 없으므로 소급 backfill하지 않는다.
ALTER TABLE financial.financial_twin_version
    ADD COLUMN recurring_snapshot_complete BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE financial.financial_twin_pattern
    ADD COLUMN source_pattern_public_id VARCHAR(40),
    ADD COLUMN effective_from DATE,
    ADD COLUMN effective_to DATE;

COMMENT ON COLUMN financial.financial_twin_version.recurring_snapshot_complete
    IS 'BE-018 반복비 복사가 같은 트랜잭션에서 완료됨. 기존 false 버전은 FIN-I01 TWIN_NOT_READY';
COMMENT ON COLUMN financial.financial_twin_pattern.average_amount
    IS '버전 생성 당시 확정 금액 우선, 확정값 없으면 탐지 평균 금액';
COMMENT ON COLUMN financial.financial_twin_pattern.source_pattern_public_id
    IS '버전 생성 당시 원본 반복 패턴 공개 ID';
COMMENT ON COLUMN financial.financial_twin_pattern.effective_from
    IS '버전 생성 당시 원본 created_at의 Asia/Seoul 날짜';
COMMENT ON COLUMN financial.financial_twin_pattern.effective_to
    IS '버전 생성 당시 원본 ends_at. NULL은 종료일 미지정';
