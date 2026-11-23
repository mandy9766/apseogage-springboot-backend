-- BE-021~027 보완: SIM-02 dataBasis.limitations 영속화.
-- 값은 이미 Engine(MonthlyProjection.limitations)에 있었지만 저장 경로가 없었다.
-- current_month_basis·daily_risk_basis·monthly_risk_basis 와 같은 패턴(JSONB, 계약 객체 그대로 저장)을 따른다.
ALTER TABLE simulation.simulation_result
  ADD COLUMN data_basis_limitations JSONB NULL;

COMMENT ON COLUMN simulation.simulation_result.data_basis_limitations IS
  'SIM-02 dataBasis.limitations. MonthlyProjection.limitations 를 그대로 저장 — 다시 계산하지 않는다.';
