-- BE-020. Old snapshots retain their values and unknown historical provenance.
CREATE TABLE financial.financial_twin_baseline (
    twin_version_id BIGINT PRIMARY KEY REFERENCES financial.financial_twin_version(twin_version_id),
    schema_version INTEGER NOT NULL CHECK (schema_version = 1),
    input_snapshot JSONB NOT NULL CHECK (jsonb_typeof(input_snapshot) = 'object'),
    forecast_snapshot JSONB NOT NULL CHECK (jsonb_typeof(forecast_snapshot) = 'object'),
    created_at TIMESTAMPTZ NOT NULL
);
ALTER TABLE financial.financial_twin_cash_flow
    ADD COLUMN source_record_id BIGINT,
    ADD COLUMN is_one_time BOOLEAN,
    ADD COLUMN user_confirmed BOOLEAN,
    ADD COLUMN source_known_at TIMESTAMPTZ,
    ADD COLUMN reconciliation_status VARCHAR(20);

ALTER TABLE financial.diagnostic_snapshot
    ALTER COLUMN remaining_fixed_cost DROP NOT NULL,
    ALTER COLUMN tax_reserve DROP NOT NULL,
    ALTER COLUMN available_cash DROP NOT NULL,
    ADD COLUMN availability JSONB,
    ADD COLUMN diagnostic_basis JSONB;

DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM financial.diagnostic_snapshot GROUP BY twin_version_id, snapshot_type HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Duplicate diagnostic snapshot keys require explicit resolution before BE-020 migration';
    END IF;
END $$;
CREATE UNIQUE INDEX diagnostic_snapshot_version_type_uq
    ON financial.diagnostic_snapshot(twin_version_id, snapshot_type);
COMMENT ON TABLE financial.financial_twin_baseline IS 'BE-020 immutable input and output schema 1; no legacy backfill';
COMMENT ON COLUMN financial.diagnostic_snapshot.availability IS 'BE-020 explicit availability; NULL preserves unknown legacy semantics';
