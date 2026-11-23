-- BE-038: historical input/result fixture with current Job identity columns.
INSERT INTO simulation.scenario
  (scenario_id, business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
VALUES (1, 77, 7, 'Legacy saved plan', 'SAVED', now(), now(), 42, 'scn_storage');

INSERT INTO simulation.scenario_version
  (scenario_version_id, scenario_id, base_twin_version_id, version_no, operation_mode,
   created_at, created_by_user_id, reserve_policy_type, reserve_floor_amount,
   effective_reserve_amount, reserve_source)
VALUES (1, 1, 14, 1, 'BALANCED', now(), 7, 'PROFILE', 300000, 300000, 'PROFILE');

INSERT INTO simulation.scenario_card
  (scenario_card_id, scenario_version_id, kind, action_type, title, status, source,
   locked, enabled, user_confirmed, created_at, updated_at, public_id, schedule_mode,
   creation_method, ai_summary_status)
VALUES (1, 1, 'DECISION', 'ADVERTISING', 'Campaign', 'INCOMPLETE', 'USER',
        false, true, false, now(), now(), 'card_storage', 'FIXED', 'TEMPLATE', 'NONE');

INSERT INTO simulation.scenario_card_effect
  (card_effect_id, scenario_card_id, name, direction, effect_type, input_mode, value_type,
   unit, amount, recurrence, start_offset_month, duration_months, display_order,
   created_at, effect_source, user_confirmed, public_id)
VALUES (1, 1, 'Campaign cost', 'OUT', 'RECURRING', 'DIRECT', 'AMOUNT',
        'AMOUNT', 100000, 'MONTHLY', 1, 3, 0, now(), 'USER', true, 'eff_storage');

INSERT INTO simulation.simulation_job
  (simulation_job_id, business_id, scenario_version_id, job_type, trigger_type, status,
   progress_percent, retry_count, max_retries, requested_at, created_at, updated_at,
   generated_candidate_count, evaluated_candidate_count, valid_candidate_count,
   store_id, public_id, operation_scope, scenario_public_id, scenario_version_no, twin_version_no)
VALUES (1, 77, 1, 'SIMULATION', 'USER', 'SUCCEEDED', 100, 0, 3, now(), now(), now(),
        1, 1, 1, 42, 'job_storage', 'SIMULATION', 'scn_storage', 1, 140);

INSERT INTO simulation.simulation_run
  (simulation_run_id, twin_version_id, simulation_job_id, scenario_version_id,
   run_type, result_type, engine_version, status, input_snapshot, created_at,
   is_representative, public_id)
VALUES (1, 14, 1, 1, 'SCENARIO', 'FINAL', 'test-v1', 'SUCCEEDED', '{}', now(), true, 'run_storage');

INSERT INTO simulation.simulation_result
  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall, safety_margin,
   ending_balance, assumption_snapshot, risk_verdict, created_at, public_id,
   profile_evaluation, base_month, effective_reserve_amount, reserve_source)
VALUES (1, 1, 1000000, 0, 700000, 2000000, '{"legacyAssumption":"preserve"}', 'SAFE', now(),
        'res_storage', '{"profileType":"BALANCED","legacyValue":7}', '2026-09-01', 300000, 'PROFILE');
