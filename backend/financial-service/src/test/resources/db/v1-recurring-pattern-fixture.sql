-- V1 에서 이미 존재하던 반복 패턴. 신규 V2 컬럼은 의도적으로 쓰지 않는다.
--
-- 행을 여럿 둔 이유는 backfill 이 행마다 달라야 하기 때문이다.
--   1 번 — category 가 있다 → 분류된 행. needs_review 는 false 여야 한다
--   2 번 — category 가 NULL → 미분류 행. needs_review 는 true 여야 한다
--   3 번 — category 가 문자열 'UNCLASSIFIED' → 2 번과 같게 다뤄야 한다
--   4 번 — 사용자가 확정한 행 → 되돌리지 않고 확정값을 이관한다
--   5·6 번 — 사용자가 제외한 행 → 분류가 무엇이든 확인 목록에 돌아오지 않는다
-- 일괄 false 로 채우면 2 번이 확인 목록에서 빠지고, 상태를 보지 않고 true 로
-- 채우면 5·6 번이 되살아난다 (FR-NORM-009, FR-NORM-013).

INSERT INTO financial.cash_flow_event
  (cash_flow_event_id, business_id, event_type, direction, amount, flow_status,
   occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
   created_at, updated_at, classification_source, user_confirmed, review_status,
   store_id, public_id)
VALUES
  (901, 77, 'RENT', 'OUT', 2500000, 'OBSERVED', now(), 'BANK', true, false, false,
   now(), now(), 'MERCHANT_RULE', false, 'NONE', 42, 'cfe_legacy_1'),
  (902, 77, 'RENT', 'OUT', 2500000, 'OBSERVED', now(), 'BANK', true, false, false,
   now(), now(), 'MERCHANT_RULE', false, 'NONE', 42, 'cfe_legacy_2');

INSERT INTO financial.recurring_pattern
  (recurring_pattern_id, business_id, category, direction, frequency, interval_value,
   average_amount, expected_day, merchant_name_normalized, pattern_status, confidence,
   created_at, updated_at, store_id, public_id)
VALUES
  (1, 77, 'RENT', 'OUT', 'MONTHLY', 1, 2500000, 5, '가나부동산', 'DETECTED', 0.9400,
   now(), now(), 42, 'rp_legacy_classified'),
  (2, 77, NULL, 'OUT', 'MONTHLY', 1, 310000, 12, '알수없음', 'DETECTED', 0.8100,
   now(), now(), 42, 'rp_legacy_unclassified'),
  -- V1 의 category 는 VARCHAR 라 미분류가 문자열로 적혀 있을 수도 있다.
  -- NULL 만 미분류로 보면 이 행이 확인 목록에서 빠진다.
  (3, 77, 'UNCLASSIFIED', 'OUT', 'MONTHLY', 1, 90000, 20, '문자열미분류', 'DETECTED', 0.7000,
   now(), now(), 42, 'rp_legacy_unclassified_text'),
  -- 사용자가 이미 확인한 행. 승급이 그 결정을 확인 대상으로 되돌리면 안 된다.
  (4, 77, 'UTILITY', 'OUT', 'MONTHLY', 1, 120000, 15, '가나전력', 'CONFIRMED', 0.8800,
   now(), now(), 42, 'rp_legacy_confirmed'),
  -- 사용자가 이미 제외한 행 둘. 승급이 이것을 다시 확인 대상으로 되살리면 안 된다.
  -- 미분류가 문자열인 경우와 NULL 인 경우를 모두 둔다 — 전자는 V3 의 교정이,
  -- 후자는 V2 의 backfill 이 needs_review 를 켜는 경로다.
  (5, 77, 'UNCLASSIFIED', 'OUT', 'MONTHLY', 1, 70000, 8, '제외문자열', 'EXCLUDED', 0.6500,
   now(), now(), 42, 'rp_legacy_excluded_text'),
  (6, 77, NULL, 'OUT', 'MONTHLY', 1, 60000, 9, '제외널', 'EXCLUDED', 0.6200,
   now(), now(), 42, 'rp_legacy_excluded_null');

-- 1 번에만 근거 거래 2 건을 잇는다. occurrence_count backfill 이 상수가 아니라
-- 실제 COUNT(*) 여야 한다는 것을 이 비대칭이 검사한다.
INSERT INTO financial.recurring_pattern_event
  (recurring_pattern_event_id, cash_flow_event_id, recurring_pattern_id, created_at)
VALUES
  (1, 901, 1, now()),
  (2, 902, 1, now());
