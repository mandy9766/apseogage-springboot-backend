-- BE-038: preserve old inputs/results; unknown historical metadata remains NULL.
ALTER TABLE simulation.scenario ADD COLUMN deleted_at TIMESTAMPTZ NULL;
ALTER TABLE simulation.scenario_version
    ADD COLUMN snapshot_name VARCHAR(100) NULL,
    ADD COLUMN horizon_months INT NULL,
    ADD CONSTRAINT scenario_version_horizon_check CHECK (horizon_months BETWEEN 1 AND 12);
CREATE INDEX scenario_visible_scope_idx ON simulation.scenario
    (business_id, store_id, updated_at DESC, scenario_id DESC) WHERE deleted_at IS NULL;
COMMENT ON COLUMN simulation.scenario.deleted_at IS 'BE-038 삭제 표시. 버전·카드·평가·계산 결과의 과거 참조는 보존한다';
COMMENT ON COLUMN simulation.scenario_version.snapshot_name IS 'BE-038 버전 생성 당시 이름. 기존 버전의 알 수 없는 이름은 NULL이며 현재 이름으로 역추정하지 않는다';
COMMENT ON COLUMN simulation.scenario_version.horizon_months IS 'BE-038 버전의 전망 기간. 신규 초안 12개월, 기존 미기록 기간은 NULL';
