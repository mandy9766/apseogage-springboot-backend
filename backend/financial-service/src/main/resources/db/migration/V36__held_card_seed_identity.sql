-- Keep REAL identity intact; Seed has no fake external membership or credential.
ALTER TABLE financial.held_card_selection
 ALTER COLUMN binding_public_id DROP NOT NULL,
 ALTER COLUMN binding_created_at DROP NOT NULL,
 ADD COLUMN provider VARCHAR(50) NOT NULL DEFAULT 'SSAFY_FINANCE',
 ADD COLUMN seed_version VARCHAR(30),
 ADD COLUMN manifest_hash VARCHAR(64),
 ADD CONSTRAINT held_card_selection_identity_check CHECK (
  (provider='SSAFY_FINANCE' AND binding_public_id IS NOT NULL AND binding_created_at IS NOT NULL
   AND seed_version IS NULL AND manifest_hash IS NULL)
  OR (provider='MOCK' AND binding_public_id IS NULL AND binding_created_at IS NULL
   AND seed_version IS NOT NULL AND manifest_hash IS NOT NULL AND manifest_hash ~ '^[0-9a-f]{64}$'));
ALTER TABLE financial.held_card_link
 ALTER COLUMN binding_public_id DROP NOT NULL,
 ALTER COLUMN binding_created_at DROP NOT NULL,
 DROP CONSTRAINT held_card_link_provenance_check,
 ADD COLUMN dataset_version VARCHAR(30),
 ADD COLUMN manifest_hash VARCHAR(64),
 ADD CONSTRAINT held_card_link_provenance_check CHECK (
  (provider='SSAFY_FINANCE' AND provenance='EDUCATIONAL_PROVIDER'
   AND binding_public_id IS NOT NULL AND binding_created_at IS NOT NULL
   AND dataset_version IS NULL AND manifest_hash IS NULL)
  OR (provider='MOCK' AND provenance='TEST_FIXTURE'
   AND binding_public_id IS NULL AND binding_created_at IS NULL
   AND dataset_version IS NOT NULL AND manifest_hash IS NOT NULL AND manifest_hash ~ '^[0-9a-f]{64}$'));
