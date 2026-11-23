-- 경우의 수 V2: 유보 비율을 두 운영 유형 모두에서 받는다 (policyVersion=V8_20260924).
-- Spec: docs/specs/2026-09-24-search-v2-reduction-and-top10-ranking.md §DB 영향
-- 근거: FR-SCN-027, BR-046
--
-- V8 의 basis/targetMetric 은 V7 과 같고(BASELINE_NET_CASHFLOW / MONTH_NET_CASHFLOW), 다른 점은
-- MAX_REVENUE 도 reserveRatio 0.10~0.70 이 필수라는 것뿐이다. 최고 매출형으로 실행해도 지키기형
-- 순위·탐색공간 축소가 같은 목표선을 그리기 위해서다.
--
-- V6·V7 저장분은 V29 규칙 그대로 읽혀야 한다 — 이미 승인한 계획의 검증이 말없이 바뀌면 안 된다.
-- 그래서 옛 조합을 지우지 않고 V8 조합을 OR 로 추가하고, 비율 규칙만 버전으로 가른다.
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
          AND operating_policy->>'policyVersion' IN ('V7_20260921', 'V8_20260924')
        )
      )
      AND operating_policy->>'profileType' IN ('KEEP_RESERVE', 'MAX_REVENUE')
      AND CASE
        -- V8: 두 유형 모두 비율 필수
        WHEN operating_policy->>'policyVersion' = 'V8_20260924'
          THEN jsonb_typeof(operating_policy->'reserveRatio') = 'number'
            AND (operating_policy->>'reserveRatio')::numeric BETWEEN 0.10 AND 0.70
        -- V6·V7: V29 규칙 그대로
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
  'V6(BASELINE_REVENUE/MONTH_END_CASH_BALANCE/V6_20260908 — 월말 누적 잔액), '
  'V7(BASELINE_NET_CASHFLOW/MONTH_NET_CASHFLOW/V7_20260921 — 그 달 순현금 유보, MAX_REVENUE 비율 null) 또는 '
  'V8(BASELINE_NET_CASHFLOW/MONTH_NET_CASHFLOW/V8_20260924 — V7 식, 두 유형 모두 비율 필수) 중 하나. '
  '세 리터럴은 항상 같은 버전 것이어야 한다. Spec 2026-09-24-search-v2-reduction-and-top10-ranking.';
