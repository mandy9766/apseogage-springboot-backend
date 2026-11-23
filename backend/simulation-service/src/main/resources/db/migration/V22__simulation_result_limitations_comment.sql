-- V22 — daily_risk_basis · data_basis_limitations 의 COMMENT 를 실제 저장 방식에 맞춘다 (BE-025-1 REVIEW MEDIUM-1)
--
-- 무엇이 틀렸나: V13·V14 의 COMMENT 는 "값을 다시 계산하지 않는다 — Engine 이 정본" /
-- "MonthlyProjection.limitations 를 그대로 저장" 이라고 적었다. BE-025-1(카드 효과 전개)부터는
-- SimulationJobWorker 가 Engine 이 준 값에 카드 관련 한국어 문구를 덧붙여 저장한다
-- (withCardLimitations, buildRiskBasisJson(riskBasis, appliedCardCount)) — Engine 출력만으로는
-- 이 컬럼을 재생성할 수 없다. 이 사실을 모르고 "정본은 Engine" 이라는 옛 COMMENT 를 믿으면
-- 백필·재계산 배치가 카드 문구를 지운 값으로 덮어쓸 수 있다.
--
-- 데이터·타입·제약을 바꾸지 않는다. COMMENT 두 줄뿐이다.

COMMENT ON COLUMN simulation.simulation_result.daily_risk_basis IS
  'SIM-02·SIM-03·TWIN-05 dailyRisk.riskBasis 그대로 저장: {from, to, resolution:"DAILY", limitations}. '
  'limitations 는 Engine(DailyRisk.riskBasis) 값 + Worker 가 덧붙인 카드 반영 여부 문구다 (BE-025-1) — '
  'Engine 출력만으로 이 컬럼을 재생성할 수 없다.';
COMMENT ON COLUMN simulation.simulation_result.data_basis_limitations IS
  'SIM-02 dataBasis.limitations. Engine(MonthlyProjection.limitations) 값 + Worker 가 덧붙인 카드 '
  '제외·미해결 사유 문구다 (BE-025-1, withCardLimitations) — Engine 출력만으로 이 컬럼을 재생성할 수 없다.';
