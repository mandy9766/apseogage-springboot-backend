-- S15P21A308-277 / BE-029. Logical IDs remain stable when snapshots are copied.
-- Preserve every existing row, internal primary/foreign key, and V1-V7 checksum.
ALTER TABLE simulation.scenario_card
  DROP CONSTRAINT scenario_card_public_id_uq,
  ADD CONSTRAINT scenario_card_version_public_id_uq UNIQUE (scenario_version_id, public_id);

ALTER TABLE simulation.scenario_card_effect
  DROP CONSTRAINT scenario_card_effect_public_id_uq,
  ADD CONSTRAINT scenario_card_effect_card_public_id_uq UNIQUE (scenario_card_id, public_id);
