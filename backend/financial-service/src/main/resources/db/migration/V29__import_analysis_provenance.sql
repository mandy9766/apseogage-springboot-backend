-- Existing uploads have no verified origin. Never backfill them as real/user data.
ALTER TABLE financial.import_file
 ADD COLUMN provenance_kind VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN',
 ADD COLUMN dataset_version VARCHAR(100),
 ADD COLUMN manifest_hash VARCHAR(64),
 ADD CONSTRAINT import_provenance_valid CHECK (
   (provenance_kind='TEST_FIXTURE' AND dataset_version IS NOT NULL AND manifest_hash IS NOT NULL AND length(trim(dataset_version)) BETWEEN 1 AND 100
      AND manifest_hash ~ '^[0-9a-f]{64}$') OR
   (provenance_kind IN ('UNKNOWN','USER_FILE') AND dataset_version IS NULL AND manifest_hash IS NULL)
 );

-- Random, revision-bound public references reveal no internal identity or provider identifier.
ALTER TABLE financial.held_card_evidence_revision
 ADD COLUMN evidence_public_id VARCHAR(40) NOT NULL DEFAULT ('hce_' || replace(gen_random_uuid()::text,'-','')),
 ADD CONSTRAINT held_card_evidence_public_id_uq UNIQUE(evidence_public_id);
