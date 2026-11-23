-- Metadata only: do not reconstruct or overwrite historical snapshot names.
COMMENT ON COLUMN financial.financial_twin_cash_flow.display_name IS
  'Counterparty name frozen at capture for authorized owner month detail; historical masked or absent values are preserved';
