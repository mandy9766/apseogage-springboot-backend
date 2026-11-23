-- BE-021~027 보완: SIM-02 dailyRisk.riskBasis · monthlyRisk.riskBasis 영속화.
-- 값은 이미 Engine(DailyRisk.riskBasis, MonthlyRisk.riskBasis)에 있었지만 저장 경로가 없었다.
-- current_month_basis·assumption_snapshot과 같은 패턴(JSONB, 계약 객체 그대로 저장)을 따른다.
ALTER TABLE simulation.simulation_result
  ADD COLUMN daily_risk_basis JSONB NULL,
  ADD COLUMN monthly_risk_basis JSONB NULL;

COMMENT ON COLUMN simulation.simulation_result.daily_risk_basis IS
  'SIM-02·SIM-03·TWIN-05 dailyRisk.riskBasis 그대로 저장: {from, to, resolution:"DAILY", limitations}. '
  '값을 다시 계산하지 않는다 — Engine(DailyRisk.riskBasis)이 정본.';
COMMENT ON COLUMN simulation.simulation_result.monthly_risk_basis IS
  'SIM-02·TWIN-05 monthlyRisk.riskBasis 그대로 저장: {from, to, resolution:"MONTHLY", limitations}. '
  '값을 다시 계산하지 않는다 — Engine(MonthlyRisk.riskBasis)이 정본.';
