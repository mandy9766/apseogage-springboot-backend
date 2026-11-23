-- V23 — QA-009 백테스트 실행 배선 (S15P21A308-253, Spec 2026-09-15-seed-backtest-execution)
--
-- 백테스트에는 시나리오가 없고 SEED 백테스트는 Financial Twin 을 거치지 않는다. 그런데
-- simulation_job.scenario_public_id·scenario_version_no 와 simulation_run.twin_version_id 가
-- NOT NULL 이다. 센티널('scn_LEGACY'/0)을 쓰지 않는다 — 존재하지 않는 "시나리오 버전 0번"이
-- DB 에 진짜 있는 것처럼 남아 나중에 조인·집계에서 걸린다. simulation_job_reevaluation_basis_ck
-- (V1:503)가 같은 모양의 선례다.
--
-- twin_version_id는 물리 FK 가 아니라 논리 FK 다(V1:865 COMMENT — cross-schema 라 제약이 없다).
-- nullable 로 내려도 참조 무결성 문제가 없다.
--
-- simulation_job.twin_version_no 는 바꾸지 않는다 — BACKTEST 도 접수 시 twinVersion 을 받는다
-- (참고용으로만 저장하고 SEED 실행 자체는 이 값을 쓰지 않는다).

ALTER TABLE simulation.simulation_job
    ALTER COLUMN scenario_public_id  DROP NOT NULL,
    ALTER COLUMN scenario_version_no DROP NOT NULL;

ALTER TABLE simulation.simulation_job
    ADD CONSTRAINT simulation_job_scenario_basis_ck
    CHECK (job_type = 'BACKTEST'
           OR (scenario_public_id IS NOT NULL AND scenario_version_no IS NOT NULL));

ALTER TABLE simulation.simulation_run
    ALTER COLUMN twin_version_id DROP NOT NULL;

ALTER TABLE simulation.simulation_run
    ADD CONSTRAINT simulation_run_twin_basis_ck
    CHECK (run_type = 'BACKTEST' OR twin_version_id IS NOT NULL);

-- ── backtest_run — BT-02 응답을 채우려면 부족한 컬럼 ──────────────────────────
-- 기존 컬럼으로 커버되는 것: dataset_type · data_version(seedVersion) · train/validation_start/end_at ·
-- net_cash_flow_mae/wape · balance_mae · sales_*/expense_* · status · public_id.
--
-- feature_version · model_version · assumption_version 은 이번 구현이 쓰지 않는다. 세 값이 전부
-- 예측 규칙 버전(recent-3m-businessday-v1) 하나로 수렴해 컬럼 3개에 같은 문자열을 적는 꼴이
-- 되기 때문이다. FR-BT-007(같은 버전 묶음으로 재현)의 근거는 versions JSONB 가 통째로 맡는다 —
-- 나중에 세 축이 실제로 갈리면 그때 컬럼으로 승격한다.
-- V15~V17 이 optimization_run 에 JSONB 를 덧붙인 것과 같은 패턴이다.

ALTER TABLE simulation.backtest_run
    ADD COLUMN evaluation_base_month DATE NULL,
    ADD COLUMN sample_count INT NULL,
    ADD COLUMN evaluation_method JSONB NULL,
    ADD COLUMN metrics_by_horizon JSONB NULL,
    ADD COLUMN benchmarks JSONB NULL,
    ADD COLUMN versions JSONB NULL,
    ADD COLUMN limitations JSONB NULL,
    ADD COLUMN wape_unavailable_reasons JSONB NULL;

ALTER TABLE simulation.backtest_run
    ADD CONSTRAINT backtest_run_evaluation_method_object_ck
        CHECK (evaluation_method IS NULL OR jsonb_typeof(evaluation_method) = 'object'),
    ADD CONSTRAINT backtest_run_metrics_by_horizon_object_ck
        CHECK (metrics_by_horizon IS NULL OR jsonb_typeof(metrics_by_horizon) = 'object'),
    ADD CONSTRAINT backtest_run_benchmarks_array_ck
        CHECK (benchmarks IS NULL OR jsonb_typeof(benchmarks) = 'array'),
    ADD CONSTRAINT backtest_run_versions_object_ck
        CHECK (versions IS NULL OR jsonb_typeof(versions) = 'object'),
    ADD CONSTRAINT backtest_run_limitations_array_ck
        CHECK (limitations IS NULL OR jsonb_typeof(limitations) = 'array'),
    ADD CONSTRAINT backtest_run_wape_unavailable_reasons_object_ck
        CHECK (wape_unavailable_reasons IS NULL OR jsonb_typeof(wape_unavailable_reasons) = 'object');

COMMENT ON COLUMN simulation.backtest_run.evaluation_base_month IS
    'FR-BT-004 검증 첫 월(해당 월 1일). SEED 실행은 2026-06-01 로 고정된다';
COMMENT ON COLUMN simulation.backtest_run.sample_count IS 'FR-BT-007 검증에 쓴 표본(월) 수';
COMMENT ON COLUMN simulation.backtest_run.evaluation_method IS
    'FR-BT-004 {type:"HOLDOUT", trainMonths, testMonths, futureLeakageCutoff}';
COMMENT ON COLUMN simulation.backtest_run.metrics_by_horizon IS
    'FR-BT-005 예측 거리(1~3개월)별 지표. 매출·비용은 null + 구조화된 사유(예측 부재 OQ-031·OQ-036, 실적 집계 방식 미정 OQ-053)';
COMMENT ON COLUMN simulation.backtest_run.benchmarks IS
    'FR-BT-004 기준 방법 2종(PRIMARY/SECONDARY)의 method 와 지표';
COMMENT ON COLUMN simulation.backtest_run.versions IS
    'FR-BT-007 inputSchemaVersion · forecastRuleVersion · benchmarkVersion';
COMMENT ON COLUMN simulation.backtest_run.limitations IS
    'FR-BT-008 · BR-023 구조화된 한계 배열. metric_limitation(VARCHAR) 은 지표 4개분을 담을 수 없어 이 컬럼으로 확장한다';
COMMENT ON COLUMN simulation.backtest_run.wape_unavailable_reasons IS
    'FR-BT-005 지표별 {code, message}. 분모 0 이면 WAPE 는 null 이고 여기 사유가 실린다 — 0 으로 대체하지 않는다';

-- ── backtest_timeline — 매출·비용 예측 생산자가 없다(OQ-031·OQ-036) ──────────
-- predicted_sales·predicted_expense 를 0 으로 채우면 "안 움직인다"는 근거 없는 확정값이
-- 된다(FR-TWIN-008). actual 값도 함께 nullable 로 낮춘다 — 이 배치는 순현금흐름·잔액만
-- 채점하고(§제외범위) actual_sales/actual_expense 를 "무엇으로 셀지"(POS 총매출? 순매출? 은행
-- 유출 총액?) 자체가 결정되지 않았다. 지어내지 않고 null 로 둔다.

ALTER TABLE simulation.backtest_timeline
    ALTER COLUMN predicted_sales  DROP NOT NULL,
    ALTER COLUMN actual_sales     DROP NOT NULL,
    ALTER COLUMN predicted_expense DROP NOT NULL,
    ALTER COLUMN actual_expense   DROP NOT NULL;

COMMENT ON COLUMN simulation.backtest_timeline.predicted_sales IS
    'FR-BT-006. 매출 예측 생산자가 없어(OQ-031) 항상 NULL 이다 — 0 으로 대체하지 않는다';
COMMENT ON COLUMN simulation.backtest_timeline.actual_sales IS
    '매출/비용 분류 축 자체가 없고 실적 집계 방식이 정해지지 않아(OQ-053) 항상 NULL 이다 — OQ-031(예측 부재)과 별개 사유다';
COMMENT ON COLUMN simulation.backtest_timeline.predicted_expense IS
    'FR-BT-006. 비용 예측 생산자가 없어(OQ-036) 항상 NULL 이다 — 0 으로 대체하지 않는다';
COMMENT ON COLUMN simulation.backtest_timeline.actual_expense IS
    '매출/비용 분류 축 자체가 없고 실적 집계 방식이 정해지지 않아(OQ-053) 항상 NULL 이다 — OQ-036(예측 부재)과 별개 사유다';

-- ── COMMENT 정정 3건 (SDD §11 — 이미 적용된 V1/V3/V18은 고치지 않고 COMMENT 로만 정정한다) ──

COMMENT ON COLUMN simulation.backtest_run.dataset_type IS
    'BUSINESS_HISTORY / SEED — 과거 실적(BUSINESS_HISTORY)은 BE-020 미구현이라 1차 구현 범위에서 400 으로 거부한다 (FR-BT-004)';
COMMENT ON COLUMN simulation.backtest_run.status IS 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED';
COMMENT ON COLUMN simulation.simulation_run.run_type IS
    'Job 의 jobType 을 그대로 복사한다: SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST (SimulationJobWorker). 결과 종류(PREVIEW/FINAL/REEVALUATED/BACKTEST)는 이 컬럼이 아니라 result_type 이며 SIM-02 는 그것을 resultKind 로 내려준다 (BE-044, OQ-046)';
COMMENT ON COLUMN simulation.simulation_job.operation_scope IS
    'SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST - 서버가 jobType 에서 결정한다. 멱등 키의 일부 (FR-JOB-006)';
