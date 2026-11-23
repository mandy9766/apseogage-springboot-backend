-- S15P21A308-276 / BE-028 / FR-SCN-020 / BR-034.
-- Storage mapping for review. Preserve old rows and V1-V6 checksums; never infer legacy meaning.
ALTER TABLE simulation.scenario_card_effect
  ADD COLUMN effect_role VARCHAR(20) NULL,
  ADD COLUMN enabled BOOLEAN NULL,
  ADD COLUMN value_direction VARCHAR(10) NULL,
  ADD COLUMN value_operation VARCHAR(20) NULL,
  ADD COLUMN rate_basis VARCHAR(40) NULL,
  ADD COLUMN scope_type VARCHAR(20) NULL,
  ADD COLUMN scope_reference_key TEXT NULL,
  ADD COLUMN change_cause VARCHAR(20) NULL,
  ADD COLUMN cost_link JSONB NULL;

-- Missing input is not an explicit zero. Existing stored offsets are not changed.
ALTER TABLE simulation.scenario_card_effect
  ALTER COLUMN start_offset_month DROP NOT NULL,
  ALTER COLUMN start_offset_month DROP DEFAULT;

ALTER TABLE simulation.scenario_card_effect
  ADD CONSTRAINT scenario_card_effect_role_ck CHECK (effect_role IN ('DIRECT', 'BUTTERFLY')),
  ADD CONSTRAINT scenario_card_effect_value_direction_ck CHECK (value_direction IN ('INCREASE', 'DECREASE')),
  ADD CONSTRAINT scenario_card_effect_value_operation_ck CHECK (value_operation IN ('DELTA', 'REPLACE')),
  ADD CONSTRAINT scenario_card_effect_rate_basis_ck CHECK (rate_basis IN ('BASELINE_REVENUE', 'BASELINE_OPERATING_EXPENSE', 'BASELINE_COST_ITEM')),
  ADD CONSTRAINT scenario_card_effect_scope_type_ck CHECK (scope_type IN ('STORE', 'MENU', 'CHANNEL', 'COST_ITEM')),
  ADD CONSTRAINT scenario_card_effect_change_cause_ck CHECK (change_cause IN ('SALES_VOLUME', 'SELLING_PRICE', 'COST_CHANGE', 'USER_ESTIMATE')),
  ADD CONSTRAINT scenario_card_effect_cost_link_object_ck CHECK (cost_link IS NULL OR jsonb_typeof(cost_link) = 'object');

COMMENT ON COLUMN simulation.scenario_card_effect.effect_role IS 'BE-028·FR-SCN-020 effectRole: DIRECT/BUTTERFLY. NULL은 구형/미확정, 자동 역할 추론 금지';
COMMENT ON COLUMN simulation.scenario_card_effect.enabled IS 'BE-028 효과별 적용 상태. false는 값 보존·계산 제외, NULL은 구형/미확정이며 true 기본값 없음';
COMMENT ON COLUMN simulation.scenario_card_effect.value_direction IS 'BE-028 API direction의 INCREASE/DECREASE. 기존 direction(IN/OUT 현금 흐름)과 별도이며 금액 부호로 추론하지 않음';
COMMENT ON COLUMN simulation.scenario_card_effect.value_operation IS 'BE-028 valueOperation: DELTA/REPLACE. NULL은 구형/미확정, 새 총값과 변화량을 임의 변환하지 않음';
COMMENT ON COLUMN simulation.scenario_card_effect.rate_basis IS 'BE-028·BR-034 rateBasis: BASELINE_REVENUE/BASELINE_OPERATING_EXPENSE/BASELINE_COST_ITEM. 비율 분모. 지출 나비효과에 매출 분모를 사용하는 것은 BE-031 서비스 검증에서 차단';
COMMENT ON COLUMN simulation.scenario_card_effect.scope_type IS 'BE-028 scope.type: STORE/MENU/CHANNEL/COST_ITEM. 대상 접근 권한·지원 여부는 서비스 검증';
COMMENT ON COLUMN simulation.scenario_card_effect.scope_reference_key IS 'BE-028 scope.referenceKey 원문. STORE는 NULL, 다른 대상 ID의 권한 확인은 서비스 책임';
COMMENT ON COLUMN simulation.scenario_card_effect.change_cause IS 'BE-028 changeCause: SALES_VOLUME/SELLING_PRICE/COST_CHANGE/USER_ESTIMATE. 원가 연동 원인, NULL을 자동 추론하지 않음';
COMMENT ON COLUMN simulation.scenario_card_effect.cost_link IS 'BE-028 costLink 원가 연동 객체. JSON 원문 보존, driver/referenceBasis/referenceMonth 조합 검증은 BE-031·계산 계약 대상';
COMMENT ON COLUMN simulation.scenario_card_effect.start_offset_month IS 'API startOffsetMonths. period_anchor 기준 상대 시작 월, NULL은 미입력·0은 명시적 시작 월. 기존 값 보존, 신규 DEFAULT 없음';
COMMENT ON COLUMN simulation.scenario_card_effect.duration_months IS '효과 지속 개월수. 새 카드의 NULL은 미입력으로 재확인. 구형 NULL의 계산 종료까지 의미를 새 카드에 자동 적용하지 않음';
