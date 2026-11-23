-- S15P21A308-250 / FR-DATA-012: NULL means not captured, including historical versions.
ALTER TABLE financial.financial_twin_cash_flow ADD COLUMN planned_schedule JSONB;
COMMENT ON COLUMN financial.financial_twin_cash_flow.planned_schedule IS
    'Frozen USER PLANNED schedule: recurrence null for single, object for monthly. NULL is legacy uncaptured; never backfill from current ledger.';
