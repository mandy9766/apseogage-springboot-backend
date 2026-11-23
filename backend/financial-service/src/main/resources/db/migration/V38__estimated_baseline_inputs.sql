-- Schema 3 keeps automatic estimation evidence separate from user approval.
ALTER TABLE financial.financial_twin_baseline DROP CONSTRAINT financial_twin_baseline_schema_version_check;
ALTER TABLE financial.financial_twin_baseline ADD CONSTRAINT financial_twin_baseline_schema_version_check CHECK (schema_version IN (1,2,3));
