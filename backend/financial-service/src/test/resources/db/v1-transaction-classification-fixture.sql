-- V1 에서 이미 존재하던 거래와 분류 규칙. V8 승급이 이 값을 보존해야 한다.
--
-- 거래 4건을 둔 이유는 승급 뒤 각각 다르게 다뤄져야 하기 때문이다.
--   801 — 확정된 분류. user_confirmed = true → 재동기화가 덮으면 안 되는 행
--   802 — 같은 거래처·같은 방향. SAME_MERCHANT 대상이 둘 이상이어야 검증이 의미를 갖는다
--   803 — 다른 거래처. 적용 범위가 넘어가면 안 된다
--   804 — 이미 제외된 행. exclude_reason 이 없던 시절 데이터다
--
-- 규칙 2건은 store_id 가 없던 V1 시절 행이다. 승급이 지어내지 않는 것과, V1 주석의 값
-- (rule_type MERCHANT / DESCRIPTION / AMOUNT_RANGE · rule_status ARCHIVED)을 저장소가 읽는 것을 검사한다.

INSERT INTO financial.cash_flow_event
  (cash_flow_event_id, business_id, event_type, direction, amount, flow_status,
   occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
   created_at, updated_at, category, counterparty_name, counterparty_name_normalized,
   classification_source, user_confirmed, review_status, store_id, public_id)
VALUES
  (801, 77, 'PAYROLL', 'OUT', 2800000, 'OBSERVED', '2026-08-05T09:00:00+09:00', 'BANK', true, false, false,
   now(), now(), 'PAYROLL', '박상은', '박상은',
   'USER_INPUT', true, 'NONE', 42, 'cfe_confirmed'),
  (802, 77, 'PAYROLL', 'OUT', 2800000, 'OBSERVED', '2026-09-05T09:00:00+09:00', 'BANK', true, false, false,
   now(), now(), NULL, '박상은', '박상은',
   'MERCHANT_RULE', false, 'NONE', 42, 'cfe_same_merchant'),
  (803, 77, 'FIXED_OPEX', 'OUT', 1200000, 'OBSERVED', '2026-09-05T10:00:00+09:00', 'BANK', true, false, false,
   now(), now(), NULL, '가나부동산', '가나부동산',
   'MERCHANT_RULE', false, 'NONE', 42, 'cfe_other_merchant'),
  (804, 77, 'FIXED_OPEX', 'OUT', 90000, 'OBSERVED', '2026-09-06T10:00:00+09:00', 'BANK', true, true, false,
   now(), now(), NULL, '개인지출', '개인지출',
   'MERCHANT_RULE', false, 'NONE', 42, 'cfe_already_excluded');

-- V1 시절 규칙 — public_id 도 store_id 도 없고, rule_type 은 V1 주석의 값이다 (USER_INPUT 은 TX-02 가 나중에 더한 값).
--   501 — ACTIVE 시스템 규칙. 목록에 나오되 되돌릴 수 없어야 한다
--   599 — ARCHIVED. 계약에 없는 상태값도 500 없이 읽혀야 한다
INSERT INTO financial.classification_rule
  (classification_rule_id, business_id, created_by_user_id, rule_type,
   merchant_name_normalized, direction, category, apply_scope, rule_status,
   created_at, updated_at)
VALUES
  (501, 77, 9001, 'MERCHANT', '가나부동산', 'OUT', 'FIXED_OPEX', 'SAME_MERCHANT', 'ACTIVE',
   now(), now()),
  (599, 77, 9001, 'AMOUNT_RANGE', '개인지출', 'OUT', 'VARIABLE_OPEX', 'SAME_MERCHANT', 'ARCHIVED',
   now(), now());
