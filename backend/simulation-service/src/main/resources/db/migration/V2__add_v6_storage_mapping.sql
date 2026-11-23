-- S15P21A308-224: approved v6 storage mapping after the 413 V1 baseline.
-- Additive only: do not rewrite V1, infer legacy values, or create chatbot tables.
ALTER TABLE simulation.scenario_card
  ADD COLUMN run_duration_months INT NULL,
  ADD CONSTRAINT scenario_card_run_duration_ck CHECK (run_duration_months BETWEEN 1 AND 12);

ALTER TABLE simulation.scenario_card_effect
  ADD COLUMN period_anchor VARCHAR(20) NULL,
  ADD CONSTRAINT scenario_card_effect_period_anchor_ck CHECK (period_anchor IN ('FIRST_EXECUTION', 'EACH_EXECUTION'));

ALTER TABLE simulation.scenario_version
  ADD COLUMN operating_policy JSONB NULL;

-- CHECK must reject missing/JSON-null keys rather than silently accept SQL UNKNOWN.
-- CASE protects the numeric cast from non-number JSON values.
ALTER TABLE simulation.scenario_version
  ADD CONSTRAINT scenario_version_operating_policy_ck CHECK (
    operating_policy IS NULL OR COALESCE(
      jsonb_typeof(operating_policy) = 'object'
      AND operating_policy ?& ARRAY['profileType', 'reserveRatio', 'basis', 'targetMetric', 'policyVersion']
      AND operating_policy->>'basis' = 'BASELINE_REVENUE'
      AND operating_policy->>'targetMetric' = 'MONTH_END_CASH_BALANCE'
      AND operating_policy->>'policyVersion' = 'V6_20260908'
      AND CASE
        WHEN operating_policy->>'profileType' = 'KEEP_RESERVE'
          AND jsonb_typeof(operating_policy->'reserveRatio') = 'number'
          THEN (operating_policy->>'reserveRatio')::numeric BETWEEN 0.10 AND 0.70
        WHEN operating_policy->>'profileType' = 'MAX_REVENUE'
          THEN operating_policy->'reserveRatio' = 'null'::jsonb
        ELSE false
      END,
      false
    )
  );

-- No backfill: keep legacy policy/results readable in their original version.
-- profile_evaluation already exists and is reused for the API goalEvaluation.
COMMENT ON COLUMN simulation.scenario_card.run_duration_months IS 'FR-SCN-030·BR-047 runDurationMonths: 한 회차 길이 1~12개월. 미확정/기존 행은 NULL, 자동 1개월 기본값 없음';
COMMENT ON COLUMN simulation.scenario_card_effect.period_anchor IS 'BR-047 periodAnchor: FIRST_EXECUTION / EACH_EXECUTION. 나비효과는 FIRST_EXECUTION. 기존 NULL은 사용자 재확인 후 명시 저장';
COMMENT ON COLUMN simulation.scenario_card_effect.start_offset_month IS 'API startOffsetMonths. period_anchor가 지정한 실행 월 기준 상대 시작 월. FIRST_EXECUTION은 최초 회차, EACH_EXECUTION은 각 회차 기준. 기존 period_anchor NULL은 재확인';
COMMENT ON COLUMN simulation.scenario_version.operating_policy IS 'BR-040·BR-046 operatingPolicy 버전별 Snapshot: profileType, reserveRatio, basis, targetMetric, policyVersion. MAX_REVENUE의 reserveRatio는 JSON null. 기존 reserve_policy_*에서 자동 변환하지 않음';
COMMENT ON COLUMN simulation.simulation_result.assumption_snapshot IS '계산 당시 가정 Snapshot. v6 결과 operatingPolicy는 assumption_snapshot.operatingPolicy에 복사하여 goalEvaluation과 같은 트랜잭션으로 저장. 현재 매장 설정으로 과거 결과를 재해석하지 않음';
COMMENT ON COLUMN simulation.simulation_result.profile_evaluation IS 'BR-040·BR-046 / FR-SIM-022 API goalEvaluation 객체 저장. 정책은 assumption_snapshot.operatingPolicy로 구분. KEEP_RESERVE / MAX_REVENUE 목표 미달과 Cash Gap은 별개. 기존 JSON 보존; BASELINE 또는 평가 없음은 NULL';
COMMENT ON COLUMN simulation.simulation_timeline.granularity IS 'DAILY / MONTHLY - FR-SIM-003·FR-SIM-022 기준월 포함 12개월 월 단위. 첫 30일 일 단위 상세는 같은 전망 기간과 겹치며 12개월 뒤에 추가하지 않음. 조회 INDEX(simulation_run_id, granularity, period_start) - v1.5 §7.2';
