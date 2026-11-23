-- S15P21A308-290 / BE-045: immutable anomaly evidence, replay key and policy history.
ALTER TABLE financial.anomaly_detection
 ADD COLUMN public_id VARCHAR(40),
 ADD COLUMN scope_key VARCHAR(160),
 ADD COLUMN payload_snapshot JSONB;
CREATE UNIQUE INDEX anomaly_public_id_uq ON financial.anomaly_detection(public_id) WHERE public_id IS NOT NULL;
CREATE UNIQUE INDEX anomaly_version_subject_uq ON financial.anomaly_detection(twin_version_id,alert_type,scope_key,detector_version)
 WHERE scope_key IS NOT NULL;
CREATE UNIQUE INDEX anomaly_managed_policy_uq ON financial.anomaly_detection_policy(business_id,store_id,alert_type,detector_version)
 WHERE detector_version='anomaly-1.0' AND store_id IS NOT NULL;
CREATE TABLE financial.anomaly_policy_history (
 history_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 policy_id BIGINT NOT NULL,
 before_value JSONB,
 after_value JSONB NOT NULL,
 changed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
 operator_id TEXT NOT NULL DEFAULT current_user
);
CREATE FUNCTION financial.audit_anomaly_policy() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  INSERT INTO financial.anomaly_policy_history(policy_id,after_value) VALUES(NEW.anomaly_detection_policy_id,to_jsonb(NEW));
 ELSIF to_jsonb(OLD) IS DISTINCT FROM to_jsonb(NEW) THEN
  INSERT INTO financial.anomaly_policy_history(policy_id,before_value,after_value)
   VALUES(NEW.anomaly_detection_policy_id,to_jsonb(OLD),to_jsonb(NEW));
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER anomaly_policy_audit AFTER INSERT OR UPDATE ON financial.anomaly_detection_policy
 FOR EACH ROW EXECUTE FUNCTION financial.audit_anomaly_policy();
