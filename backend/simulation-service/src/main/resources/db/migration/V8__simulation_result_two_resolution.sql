-- S15P21A308-261 / BE-023 / FR-SIM-003·FR-SIM-009·FR-SIM-015·BR-007·BR-008.
-- Spec: docs/specs/2026-09-10-simulation-result-persistence.md
-- 두 해상도(일별·월별) 지표를 simulation_result 에 서로 다른 컬럼으로 추가한다.
-- 기존 행을 보존하고, safety_margin(일별 마진)은 유지한 채 올바른 이름의
-- minimum_reserve_margin 을 신설해 전환 기간 동안 같은 값을 쓴다.
-- 원래 계획은 V7 이었으나 S15P21A308-276(BE-028) 이 먼저 V7 을 썼다.

ALTER TABLE simulation.simulation_result
  ADD COLUMN minimum_reserve_margin BIGINT NULL,
  ADD COLUMN first_cash_gap_month DATE NULL,
  ADD COLUMN first_reserve_breach_month DATE NULL,
  ADD COLUMN minimum_month_end_balance BIGINT NULL,
  ADD COLUMN minimum_month_end_balance_month DATE NULL,
  ADD COLUMN maximum_month_end_shortfall BIGINT NULL,
  ADD COLUMN minimum_goal_margin BIGINT NULL,
  ADD COLUMN cash_gap_recovery_month DATE NULL,
  ADD COLUMN reserve_recovery_month DATE NULL,
  ADD COLUMN current_month_basis JSONB NULL;

-- 전환 기간: 기존 safety_margin(일별 마진) 값을 새 컬럼으로 백필한다.
-- 두 컬럼이 같은 값을 갖는 것은 불변식이며 테스트로 고정한다.
UPDATE simulation.simulation_result
   SET minimum_reserve_margin = safety_margin
 WHERE minimum_reserve_margin IS NULL;

-- 이 두 CHECK 는 Spec §DB 영향이 명시한 컬럼 추가를 넘어선다 — 전환 기간 불변식
-- (minimum_reserve_margin = safety_margin)과 파생값 항등식을 테스트뿐 아니라 DB 에도 고정한다.
-- safety_margin 을 DROP 하는 후속 Migration은 simulation_result_reserve_margin_ck 를
-- 먼저 DROP 해야 한다 — 그 Migration에 이 사실을 남긴다.
-- GREATEST(0, NULL) 는 Postgres 에서 NULL 을 무시하고 0 을 돌려주므로, minimum_month_end_balance
-- 가 NULL 인데 maximum_month_end_shortfall 이 0이 아니면 걸러지지 않는 허점이 있었다(리뷰 MEDIUM).
-- 두 컬럼의 NULL 여부를 함께 강제해 그 허점을 막는다. 첫 수정은 한쪽 방향(잔액 NULL + shortfall
-- 비NULL)만 막고 반대 방향(잔액 비NULL + shortfall NULL)은 둘째 분기가 `TRUE AND (NULL = 값) = NULL`
-- 이 되어 `FALSE OR NULL = NULL`(CHECK 는 NULL 을 위반으로 보지 않는다)로 새 나갔다 — 두 번째 분기에
-- `maximum_month_end_shortfall IS NOT NULL` 을 추가해 양방향을 모두 막는다(재검토 후 정정).
ALTER TABLE simulation.simulation_result
  ADD CONSTRAINT simulation_result_reserve_margin_ck
    CHECK (minimum_reserve_margin IS NULL OR minimum_reserve_margin = safety_margin),
  ADD CONSTRAINT simulation_result_month_end_shortfall_ck
    CHECK (
      (minimum_month_end_balance IS NULL AND maximum_month_end_shortfall IS NULL)
      OR (minimum_month_end_balance IS NOT NULL AND maximum_month_end_shortfall IS NOT NULL
          AND maximum_month_end_shortfall = GREATEST(0::bigint, -minimum_month_end_balance))
    );

-- simulation_timeline 은 테이블만 있고 쓰는 코드가 없었다 — 'MONTH' 같은 잘못된 값이 들어갈
-- 여지가 있었는지 CHECK 로 막는다. 백필 대상은 없다(행 수 0 확인 후 추가). 있으면 추정 정정
-- (UPDATE)하지 않고 실패시킨다 — 금융 시계열 값을 담당자 확인 없이 고쳐 쓰지 않는다.
DO $$
DECLARE
  bad_count integer;
  bad_values text;
BEGIN
  SELECT count(*), string_agg(DISTINCT granularity, ', ')
    INTO bad_count, bad_values
    FROM simulation.simulation_timeline
   WHERE granularity NOT IN ('DAILY', 'MONTHLY');
  IF bad_count > 0 THEN
    RAISE EXCEPTION 'simulation_timeline 에 DAILY/MONTHLY 가 아닌 granularity 값이 %건 있다 (값: %) '
      '— 백필 없이 CHECK 를 추가할 수 없다. 담당자 확인 후 다음 신규 Migration 으로 정정한다',
      bad_count, bad_values;
  END IF;
END $$;

ALTER TABLE simulation.simulation_timeline
  ADD CONSTRAINT simulation_timeline_granularity_ck CHECK (granularity IN ('DAILY', 'MONTHLY'));

-- V1 COMMENT 가 이미 (simulation_run_id, granularity, period_start) 조회를 전제하므로
-- 존재하지 않으면 추가한다.
CREATE INDEX IF NOT EXISTS simulation_timeline_run_granularity_period_idx
  ON simulation.simulation_timeline (simulation_run_id, granularity, period_start);

COMMENT ON COLUMN simulation.simulation_result.safety_margin IS
  'DEPRECATED — 일별 minimumReserveMargin. 신규 코드는 minimum_reserve_margin 을 쓴다. BR-007(월별 목표 마진)이 아니다';
COMMENT ON COLUMN simulation.simulation_result.minimum_reserve_margin IS
  'FR-SIM-006/007. 일별 축 30일 최저 종료 잔액 - 최소 유지 잔액. safety_margin 과 같은 값(전환 기간)';
COMMENT ON COLUMN simulation.simulation_result.first_cash_gap_month IS
  'FR-SIM-005/010, BR-005. monthlyRisk.firstCashGapMonth. 해당 월 1일, 미발생 NULL';
COMMENT ON COLUMN simulation.simulation_result.first_reserve_breach_month IS
  'FR-SIM-006/010, BR-006. monthlyRisk.firstReserveBreachMonth. 해당 월 1일, 미발생 NULL';
COMMENT ON COLUMN simulation.simulation_result.minimum_month_end_balance IS
  'FR-SIM-007. monthlyRisk.minimumMonthEndBalance — 12개월 최저 월말 잔액';
COMMENT ON COLUMN simulation.simulation_result.minimum_month_end_balance_month IS
  'monthlyRisk.minimumMonthEndBalanceMonth — 최저 월말 잔액이 나온 가장 이른 달';
COMMENT ON COLUMN simulation.simulation_result.maximum_month_end_shortfall IS
  'FR-SIM-008. monthlyRisk.maximumMonthEndShortfall = max(0, -minimum_month_end_balance)';
COMMENT ON COLUMN simulation.simulation_result.minimum_goal_margin IS
  'BR-007, FR-SIM-009. monthlyRisk.minimumGoalMargin = min(월말 잔액 - 해당 월 목표). 월별 목표가 없으면 NULL이며 0으로 채우지 않는다';
COMMENT ON COLUMN simulation.simulation_result.cash_gap_recovery_month IS
  'FR-SIM-010. monthlyRisk.cashGapRecoveryMonth. 미회복 NULL';
COMMENT ON COLUMN simulation.simulation_result.reserve_recovery_month IS
  'FR-SIM-010. monthlyRisk.reserveRecoveryMonth. 미회복 NULL';
COMMENT ON COLUMN simulation.simulation_result.reserve_breach_month_count IS
  'monthlyRisk.reserveBreachMonthCount — minimumReserveAmount 미만인 월 수(음수 달 포함)';
COMMENT ON COLUMN simulation.simulation_result.current_month_basis IS
  'currentMonthBasis 7키 그대로 저장(JSONB) — month, monthStartBalance, actualThrough, actualCashIn, actualCashOut, expectedCashIn, expectedCashOut. 조회·집계에 쓰지 않는 응답 원본. 금액은 원 단위 정수';
