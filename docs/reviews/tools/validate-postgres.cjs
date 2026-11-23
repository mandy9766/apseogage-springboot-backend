// Run with: node docs/reviews/tools/validate-postgres.cjs <path-to-@electric-sql/pglite>
// In-memory PostgreSQL only. Does not connect to the project's database.
const fs = require('fs'), path = require('path'), crypto = require('crypto');
const root = path.resolve(__dirname, '../../..');
const { PGlite } = require(process.argv[2] || '@electric-sql/pglite');
(async () => {
  const db = await PGlite.create();
  const checks = [];
  try {
    await db.exec(fs.readFileSync(path.join(root, 'docs/ERD.sql'), 'utf8'));
    checks.push({ name: 'DDL applies to empty PostgreSQL', passed: true });
    const version = (await db.query('SELECT version()')).rows[0].version;
    const tables = (await db.query("SELECT table_schema, table_name FROM information_schema.tables WHERE table_schema IN ('core','financial','simulation','notification') ORDER BY 1,2")).rows;
    const constraints = (await db.query("SELECT contype, count(*)::int AS count FROM pg_constraint c JOIN pg_namespace n ON n.oid=c.connamespace WHERE n.nspname IN ('core','financial','simulation','notification') GROUP BY 1 ORDER BY 1")).rows;
    let sequence = 0;
    const pass = (name, ok = true) => { if (!ok) throw new Error('Failed: ' + name); checks.push({ name, passed: true }); };
    const reject = async (name, code, action) => {
      try { await action(); } catch (e) { if (e.code !== code) throw e; pass(name); return; }
      throw new Error('Expected ' + code + ': ' + name);
    };
    // Synthetic fixtures populate only required columns. No production or user data.
    const insert = async (table, overrides = {}) => {
      const [schema, name] = table.split('.');
      const columns = (await db.query('SELECT column_name, data_type FROM information_schema.columns WHERE table_schema=$1 AND table_name=$2 AND is_nullable=\'NO\' AND column_default IS NULL AND is_identity=\'NO\' ORDER BY ordinal_position', [schema, name])).rows;
      const data = {};
      for (const c of columns) data[c.column_name] = c.data_type === 'boolean' ? false : /int|numeric/.test(c.data_type) ? 1 : c.data_type === 'jsonb' ? {} : c.data_type.includes('timestamp') ? '2026-09-07T00:00:00Z' : c.data_type === 'date' ? '2026-09-01' : 'fixture_' + (++sequence);
      Object.assign(data, overrides);
      return (await db.query(`INSERT INTO ${table} (${Object.keys(data).join(',')}) VALUES (${Object.keys(data).map((_,i) => '$'+(i+1)).join(',')}) RETURNING *`, Object.values(data))).rows[0];
    };
    pass('Expected 68 physical tables', tables.length === 68);
    const crossSchema = (await db.query("SELECT count(*)::int AS count FROM pg_constraint c JOIN pg_class a ON a.oid=c.conrelid JOIN pg_class b ON b.oid=c.confrelid WHERE c.contype='f' AND a.relnamespace<>b.relnamespace")).rows[0].count;
    pass('No physical FK across service schemas', crossSchema === 0);
    const user = await insert('core.app_user');
    const business = await insert('core.business', { owner_user_id: user.user_id });
    await reject('Duplicate public ID rejected', '23505', () => insert('core.app_user', { public_id: user.public_id }));
    const scenario = await insert('simulation.scenario', { business_id: business.business_id, status: 'ACTIVE' });
    await reject('Second ACTIVE in same business rejected across stores', '23505', () => insert('simulation.scenario', { business_id: business.business_id, store_id: 2, status: 'ACTIVE' }));
    await insert('simulation.scenario', { business_id: 2, status: 'ACTIVE' });
    pass('Different business can have its own ACTIVE');
    const sv1 = await insert('simulation.scenario_version', { scenario_id: scenario.scenario_id, version_no: 1 });
    const sv2 = await insert('simulation.scenario_version', { scenario_id: scenario.scenario_id, version_no: 2 });
    const another = await insert('simulation.scenario', { status: 'DRAFT' });
    await reject('Current version cannot belong to another scenario', '23503', () => db.query('UPDATE simulation.scenario SET current_version_id=$1 WHERE scenario_id=$2', [sv1.scenario_version_id, another.scenario_id]));
    await reject('Orphan card rejected', '23503', () => insert('simulation.scenario_card', { scenario_version_id: 999999 }));
    const card = await insert('simulation.scenario_card', { scenario_version_id: sv1.scenario_version_id });
    await insert('simulation.scenario_card_execution_month', { scenario_card_id: card.scenario_card_id });
    await reject('Duplicate execution month rejected', '23505', () => insert('simulation.scenario_card_execution_month', { scenario_card_id: card.scenario_card_id }));
    await reject('Execution month must be first day', '23514', () => insert('simulation.scenario_card_execution_month', { scenario_card_id: card.scenario_card_id, execution_month: '2026-10-02' }));
    const source = await insert('financial.data_source', { source_type: 'ACCOUNT', is_mock: true });
    await insert('financial.source_record', { data_source_id: source.data_source_id, external_record_id: 'provider-1' });
    await reject('Duplicate provider transaction rejected', '23505', () => insert('financial.source_record', { data_source_id: source.data_source_id, external_record_id: 'provider-1' }));
    await insert('financial.source_record', { data_source_id: source.data_source_id, source_fingerprint: 'fingerprint-1' });
    await reject('Duplicate fallback fingerprint rejected', '23505', () => insert('financial.source_record', { data_source_id: source.data_source_id, source_fingerprint: 'fingerprint-1' }));
    await reject('Source record requires a deduplication identity', '23514', () => insert('financial.source_record', { data_source_id: source.data_source_id }));
    const verification = await insert('financial.account_verification', { verification_status: 'VERIFIED', adapter_mode: 'MOCK', verified_at: '2026-09-07T00:01:00Z', expires_at: '2026-09-07T01:00:00Z' });
    pass('Verified account can exist before DataSource', verification.data_source_id === null);
    const consume = () => db.query("UPDATE financial.account_verification SET used_at='2026-09-07T00:02:00Z', data_source_id=$1 WHERE account_verification_id=$2 AND used_at IS NULL AND verification_status='VERIFIED' AND expires_at>'2026-09-07T00:02:00Z' RETURNING account_verification_id", [source.data_source_id, verification.account_verification_id]);
    pass('Conditional consumption succeeds once', (await consume()).rows.length === 1 && (await consume()).rows.length === 0);
    const session = await insert('financial.pos_link_session', { status: 'AWAITING_CONFIRMATION', adapter_mode: 'MOCK', connection_mode: 'NEW', snapshot_version: 1, expires_at: '2026-09-07T01:00:00Z' });
    const profile = await insert('financial.store_profile', { pos_link_session_id: session.pos_link_session_id, snapshot_version: 1, adapter_mode: 'MOCK' });
    pass('POS candidate snapshot can exist before DataSource', profile.data_source_id === null);
    await reject('Wrong POS snapshot version rejected', '23503', () => insert('financial.store_profile', { pos_link_session_id: session.pos_link_session_id, snapshot_version: 2, adapter_mode: 'MOCK' }));
    await reject('POS cannot complete without connection', '23514', () => db.query("UPDATE financial.pos_link_session SET status='COMPLETED' WHERE pos_link_session_id=$1", [session.pos_link_session_id]));
    const conversation = await insert('simulation.ai_conversation', { expires_at: '2026-12-06T00:00:00Z' });
    pass('Empty conversation accepted');
    const userMessage = await insert('simulation.ai_message', { ai_conversation_id: conversation.ai_conversation_id, sequence_no: 1, role: 'USER', content: 'fixture question' });
    const answer = await insert('simulation.ai_message', { ai_conversation_id: conversation.ai_conversation_id, sequence_no: 2, role: 'ASSISTANT', generation_status: 'QUEUED' });
    await insert('simulation.ai_message', { ai_conversation_id: conversation.ai_conversation_id, sequence_no: 3, role: 'USER', content: 'fixture follow-up' });
    pass('Conversation supports multiple messages and pending answer');
    await insert('simulation.ai_answer_source', { ai_message_id: answer.ai_message_id });
    const answerJob = { ai_conversation_id: conversation.ai_conversation_id, user_message_id: userMessage.ai_message_id, assistant_message_id: answer.ai_message_id, status: 'QUEUED' };
    await insert('simulation.ai_answer_job', answerJob);
    await reject('Duplicate answer placeholder job rejected', '23505', () => insert('simulation.ai_answer_job', answerJob));
    const foreignConversation = await insert('simulation.ai_conversation', { expires_at: '2026-12-06T00:00:00Z' });
    const foreignAnswer = await insert('simulation.ai_message', { ai_conversation_id: foreignConversation.ai_conversation_id, sequence_no: 1, role: 'ASSISTANT', generation_status: 'QUEUED' });
    await reject('Answer job cannot bind another conversation message', '23503', () => insert('simulation.ai_answer_job', { ...answerJob, assistant_message_id: foreignAnswer.ai_message_id }));
    const jobData = { business_id: 1, status: 'QUEUED', job_type: 'SIMULATION', idempotency_key: 'same-key', operation_scope: 'SIMULATION:scenario-1', request_hash: 'a'.repeat(64) };
    const job = await insert('simulation.simulation_job', jobData);
    await reject('Same business/scope/key rejects duplicate intake', '23505', () => insert('simulation.simulation_job', jobData));
    await insert('simulation.simulation_job', { ...jobData, business_id: 2 });
    await insert('simulation.simulation_job', { ...jobData, operation_scope: 'SIMULATION:scenario-2' });
    pass('Idempotency keys are isolated by business and operation scope');
    const reeval = { status: 'QUEUED', job_type: 'REEVALUATION', scenario_version_id: sv1.scenario_version_id, twin_version_id: 1, engine_version: 'fixture-v1' };
    await insert('simulation.simulation_job', reeval);
    await reject('Same reevaluation basis rejected', '23505', () => insert('simulation.simulation_job', reeval));
    await insert('simulation.simulation_job', { ...reeval, scenario_version_id: sv2.scenario_version_id });
    pass('Edited scenario version creates a distinct reevaluation');
    const run = await insert('simulation.simulation_run', { simulation_job_id: job.simulation_job_id });
    await reject('Incorrect safety margin rejected', '23514', () => insert('simulation.simulation_result', { simulation_run_id: run.simulation_run_id, minimum_balance: -500, effective_reserve_amount: 100, safety_margin: -500, maximum_shortfall: 500 }));
    await insert('simulation.simulation_result', { simulation_run_id: run.simulation_run_id, minimum_balance: -500, effective_reserve_amount: 100, safety_margin: -600, maximum_shortfall: 500 });
    pass('Consistent reserve and cash shortfall result accepted');
    const out = { version, ddlSha256: crypto.createHash('sha256').update(fs.readFileSync(path.join(root, 'docs/ERD.sql'))).digest('hex'), tables: tables.length, constraints, checks, passed: true, limitations: 'Single-session PGlite PostgreSQL 18.3; not native target PostgreSQL 17.11, not service integration, not concurrent request/replay tests. Conditional consumption is an application SQL pattern, not immutable-row enforcement.' };
    fs.writeFileSync(path.join(__dirname, '../evidence/postgres-results.json'), JSON.stringify(out, null, 2) + '\n');
    console.log(JSON.stringify(out, null, 2));
  } catch (e) {
    const failure = { passed: false, code: e.code, message: e.message, checks };
    fs.writeFileSync(path.join(__dirname, '../evidence/postgres-results.json'), JSON.stringify(failure, null, 2) + '\n');
    console.error(JSON.stringify(failure, null, 2));
    process.exitCode = 1;
  } finally { await db.close(); }
})();
