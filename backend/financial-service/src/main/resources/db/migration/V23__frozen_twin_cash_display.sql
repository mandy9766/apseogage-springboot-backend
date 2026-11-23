ALTER TABLE financial.financial_twin_cash_flow
  ADD COLUMN display_name VARCHAR(255);

COMMENT ON COLUMN financial.financial_twin_cash_flow.display_name IS
  'Counterparty name masked at capture; legacy and absent source names remain NULL';

CREATE INDEX ix_twin_cash_month_detail
  ON financial.financial_twin_cash_flow
  (twin_version_id, occurred_at DESC, source_public_id ASC NULLS LAST, twin_cash_flow_id ASC)
  WHERE flow_status='OBSERVED' AND affects_cash_balance=true;
