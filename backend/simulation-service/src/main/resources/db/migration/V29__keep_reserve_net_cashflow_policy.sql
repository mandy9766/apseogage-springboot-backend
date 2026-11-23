-- S15P21A308-474 / BE-047: 지키기형 목표를 월말 누적 잔액(V6)에서 월 순현금 유보(V7)로 전환.
-- Spec: docs/specs/2026-09-21-keep-reserve-net-cashflow-goal.md
--
-- V6(basis=BASELINE_REVENUE / targetMetric=MONTH_END_CASH_BALANCE / policyVersion=V6_20260908)
-- 저장분은 그대로 읽혀야 한다 — 사용자가 이미 승인한 계획의 점수가 말없이 바뀌면 안 된다.
-- 그래서 옛 제약을 지우지 않고 V7 조합을 OR 로 추가한다. 두 버전의 리터럴은 섞일 수 없다 —
-- basis/targetMetric/policyVersion 셋이 항상 같은 버전 것이어야 한다.
ALTER TABLE simulation.scenario_version
  DROP CONSTRAINT scenario_version_operating_policy_ck;

ALTER TABLE simulation.scenario_version
  ADD CONSTRAINT scenario_version_operating_policy_ck CHECK (
    operating_policy IS NULL OR COALESCE(
      jsonb_typeof(operating_policy) = 'object'
      AND operating_policy ?& ARRAY['profileType', 'reserveRatio', 'basis', 'targetMetric', 'policyVersion']
      AND (
        (
          operating_policy->>'basis' = 'BASELINE_REVENUE'
          AND operating_policy->>'targetMetric' = 'MONTH_END_CASH_BALANCE'
          AND operating_policy->>'policyVersion' = 'V6_20260908'
        ) OR (
          operating_policy->>'basis' = 'BASELINE_NET_CASHFLOW'
          AND operating_policy->>'targetMetric' = 'MONTH_NET_CASHFLOW'
          AND operating_policy->>'policyVersion' = 'V7_20260921'
        )
      )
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

COMMENT ON COLUMN simulation.scenario_version.operating_policy IS
  'V6(BASELINE_REVENUE/MONTH_END_CASH_BALANCE/V6_20260908 — 월말 누적 잔액) 또는 '
  'V7(BASELINE_NET_CASHFLOW/MONTH_NET_CASHFLOW/V7_20260921 — 그 달 순현금 유보) 중 하나. '
  '세 리터럴은 항상 같은 버전 것이어야 한다. BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal.';
