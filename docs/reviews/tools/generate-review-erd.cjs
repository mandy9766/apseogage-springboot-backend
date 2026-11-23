// REVIEW DDL, reproducibly derived from the immutable user-provided ERD export.
// Generates a fresh schema definition, never a migration or an ALTER of a live DB.
const fs = require('fs'), path = require('path'), crypto = require('crypto');
const root = path.resolve(__dirname, '../../..');
const input = fs.readFileSync(path.join(__dirname, '../input/ERD-provided-2026-09-07.sql'), 'utf8');
const tables = new Map();
for (const m of input.matchAll(/CREATE TABLE `([^`]+)`\s*\(([\s\S]*?)\r?\n\);/g)) {
  const columns = [];
  for (const line of m[2].split(/\r?\n/)) {
    if (!line.trim()) continue;
    const c = line.match(/^\s*`([^`]+)`\s+(.+?)(?:\s+COMMENT\s+'(.*)')?,?\s*$/);
    if (!c) throw new Error('Unparsed column: ' + line);
    columns.push({ name: c[1], definition: c[2].replace(/\s+/g, ' ').replace(/,$/, ''), comment: c[3] || '' });
  }
  tables.set(m[1], { name: m[1], columns, pk: [] });
}
for (const m of input.matchAll(/ALTER TABLE `([^`]+)` ADD CONSTRAINT `([^`]+)` PRIMARY KEY\s*\(([\s\S]*?)\);/g)) tables.get(m[1]).pk = [...m[3].matchAll(/`([^`]+)`/g)].map(c => c[1]);
if (tables.size !== 60 || [...tables.values()].some(t => !t.pk.length)) throw new Error('Unexpected source ERD');
const col = (t, n) => { const c = tables.get(t).columns.find(c => c.name === n); if (!c) throw new Error(t + '.' + n); return c; };
const add = (t, n, definition, comment = '') => { if (tables.get(t).columns.some(c => c.name === n)) throw new Error('Duplicate ' + n); tables.get(t).columns.push({ name: n, definition, comment }); };
const set = (t, n, definition, comment) => Object.assign(col(t, n), { definition, ...(comment === undefined ? {} : { comment }) });
const remove = (t, ...names) => { tables.get(t).columns = tables.get(t).columns.filter(c => !names.includes(c.name)); };
const create = (name, pk, columns) => tables.set(name, { name, pk: [pk], columns: Object.entries(columns).map(([name, definition]) => ({ name, definition, comment: '' })) });

set('BUSINESS', 'minimum_reserve_balance', 'BIGINT NOT NULL', '사용자 최소 유지 희망 잔액. 실제 판정 기준은 max(운영 유형 권장 잔액, 사용자 희망 잔액)의 결과 Snapshot이다.');
set('DATA_SOURCE', 'external_merchant_id', 'VARCHAR(255) NULL', 'POS-05 서비스 코드 검증으로 조회한 provider 사업장 ID. POS-08 사용자 확정 시 저장. POS 식별 유일 범위는 store_id/provider/is_mock/external_merchant_id이다.');
set('SOURCE_RECORD', 'source_fingerprint', 'VARCHAR(255) NULL', '안정적인 provider 거래 ID가 없는 경우의 결정적 보조 키. external_record_id가 NULL인 행에서 data_source_id + source_fingerprint 부분 Unique를 적용한다.');
set('POS_DAILY_SALES', 'store_id', 'BIGINT NOT NULL', 'core.STORE 논리 참조. data_source_id/store_id/sales_date/payment_method 조합 유일. 여러 소스의 합산·중복 제외는 정규화 규칙으로 검증한다.');
set('SCENARIO', 'status', 'VARCHAR(20) NOT NULL', 'DRAFT / SAVED / ACTIVE / ARCHIVED. 사업장(business_id)마다 ACTIVE는 최대 하나.');
set('SIMULATION_RUN', 'horizon_end_at', 'TIMESTAMPTZ NULL', '기준월부터 12개월의 종료 경계(exclusive). 첫 30일 상세 전망은 같은 기간에 겹치며 13개월로 더하지 않는다.');
set('SIMULATION_RESULT', 'effective_reserve_amount', 'BIGINT NOT NULL', 'Engine 판정 당시 적용한 최소 유지 잔액 Snapshot.');
add('SCENARIO_CARD_EFFECT', 'public_id', 'VARCHAR(40) NOT NULL', 'API effectId. 저장된 효과 수정과 OPT 변경 대상을 식별한다.');
set('SCENARIO_CARD_EFFECT', 'payment_terms', 'JSONB NULL', 'REVIEW card-effect.md의 mode/installmentMonths/upfrontRate. 비율 효과는 NULL. 객체 내부 조합은 서비스 검증 대상.');
set('SCENARIO_CARD_EFFECT', 'recurrence', 'VARCHAR(30) NOT NULL', 'NONE / WEEKLY / MONTHLY. API card-effect.md 기준.');
set('SCENARIO_CARD_EFFECT', 'start_offset_month', 'INT NOT NULL DEFAULT 0', 'API startOffsetMonths. 각 실행 월 기준 상대 시작 월.');

set('ACCOUNT_VERIFICATION', 'data_source_id', 'BIGINT NULL', 'DS-07/08에서는 NULL. DS-02/04 성공 트랜잭션에서 연결 ID와 used_at을 함께 기록한다.');
set('ACCOUNT_VERIFICATION', 'expires_at', 'TIMESTAMPTZ NOT NULL');
add('ACCOUNT_VERIFICATION', 'requested_by_user_id', 'BIGINT NOT NULL', 'core.app_user 논리 참조. 권한 확인한 신청 사용자.');
add('ACCOUNT_VERIFICATION', 'account_identity_hash', 'VARCHAR(255) NOT NULL', '정규화한 provider/은행/계좌 식별값의 서버 HMAC. 원문 계좌번호가 아니다.');
add('ACCOUNT_VERIFICATION', 'provider', 'VARCHAR(50) NOT NULL');
add('ACCOUNT_VERIFICATION', 'adapter_mode', 'VARCHAR(10) NOT NULL');
add('ACCOUNT_VERIFICATION', 'used_at', 'TIMESTAMPTZ NULL', '만료 전 VERIFIED ID를 조건부 UPDATE로 한 번 소비. 사용자/사업장/계좌 결합 검사는 서비스 트랜잭션이 수행한다.');

remove('POS_LINK_SESSION', 'link_code', 'installation_event_id');
set('POS_LINK_SESSION', 'status', 'VARCHAR(30) NOT NULL', 'AWAITING_CONFIRMATION / COMPLETED / EXPIRED / CANCELLED. 폐기 POS-01~04 상태는 신규 저장하지 않는다.');
set('POS_LINK_SESSION', 'requested_by_user_id', 'BIGINT NOT NULL');
set('POS_LINK_SESSION', 'expires_at', 'TIMESTAMPTZ NOT NULL');
set('POS_LINK_SESSION', 'matched_merchant_id', 'VARCHAR(255) NOT NULL', '서비스 코드로 조회한 provider 사업장 식별자. 원문 서비스 코드는 저장하지 않는다.');
add('POS_LINK_SESSION', 'business_id', 'BIGINT NOT NULL');
add('POS_LINK_SESSION', 'connection_mode', 'VARCHAR(10) NOT NULL');
add('POS_LINK_SESSION', 'adapter_mode', 'VARCHAR(10) NOT NULL');
add('POS_LINK_SESSION', 'snapshot_version', 'BIGINT NOT NULL');
add('POS_LINK_SESSION', 'target_data_source_id', 'BIGINT NULL', 'RECONNECT 대상. 동일 사업장/provider/adapterMode/provider 사업장인지는 서비스가 행 잠금 후 검증.');
set('STORE_PROFILE', 'data_source_id', 'BIGINT NULL', '확인 전 Snapshot 저장을 허용. POS-08 성공과 함께 연결 ID를 기록.');
add('STORE_PROFILE', 'pos_link_session_id', 'BIGINT NOT NULL');
add('STORE_PROFILE', 'snapshot_version', 'BIGINT NOT NULL');
add('STORE_PROFILE', 'adapter_mode', 'VARCHAR(10) NOT NULL');

create('AI_CONVERSATION', 'ai_conversation_id', {
  ai_conversation_id: 'BIGINT NOT NULL', public_id: 'VARCHAR(40) NOT NULL', business_id: 'BIGINT NOT NULL', store_id: 'BIGINT NOT NULL', user_id: 'BIGINT NOT NULL',
  scenario_id: 'BIGINT NULL', scenario_version_id: 'BIGINT NULL', twin_version_id: 'BIGINT NULL', title: 'VARCHAR(200) NULL',
  allow_external_sources: 'BOOLEAN NOT NULL DEFAULT false', external_sources_consented_at: 'TIMESTAMPTZ NULL', basis_snapshot: 'JSONB NOT NULL', created_at: 'TIMESTAMPTZ NOT NULL', updated_at: 'TIMESTAMPTZ NOT NULL', expires_at: 'TIMESTAMPTZ NOT NULL'
});
create('AI_MESSAGE', 'ai_message_id', {
  ai_message_id: 'BIGINT NOT NULL', public_id: 'VARCHAR(40) NOT NULL', ai_conversation_id: 'BIGINT NOT NULL', sequence_no: 'BIGINT NOT NULL', role: 'VARCHAR(20) NOT NULL',
  content: 'TEXT NULL', generation_status: 'VARCHAR(20) NULL', request_id: 'VARCHAR(100) NULL', basis_snapshot: 'JSONB NULL', metrics: 'JSONB NULL',
  next_actions: 'JSONB NULL', warnings: 'JSONB NULL', interpretation_limits: 'JSONB NULL', follow_up_questions: 'JSONB NULL', created_at: 'TIMESTAMPTZ NOT NULL', updated_at: 'TIMESTAMPTZ NOT NULL', completed_at: 'TIMESTAMPTZ NULL'
});
create('AI_ANSWER_JOB', 'ai_answer_job_id', {
  ai_answer_job_id: 'BIGINT NOT NULL', public_id: 'VARCHAR(40) NOT NULL', business_id: 'BIGINT NOT NULL', store_id: 'BIGINT NOT NULL', requested_by_user_id: 'BIGINT NOT NULL',
  ai_conversation_id: 'BIGINT NOT NULL', user_message_id: 'BIGINT NOT NULL', assistant_message_id: 'BIGINT NOT NULL', status: 'VARCHAR(20) NOT NULL',
  current_stage: 'VARCHAR(50) NULL', progress_percent: 'INT NOT NULL', retry_count: 'INT NOT NULL', max_retries: 'INT NOT NULL',
  request_id: 'VARCHAR(100) NULL', idempotency_key: 'VARCHAR(255) NULL', error_code: 'VARCHAR(100) NULL', error_message: 'VARCHAR(500) NULL', basis_snapshot: 'JSONB NOT NULL',
  requested_at: 'TIMESTAMPTZ NOT NULL', started_at: 'TIMESTAMPTZ NULL', completed_at: 'TIMESTAMPTZ NULL', created_at: 'TIMESTAMPTZ NOT NULL', updated_at: 'TIMESTAMPTZ NOT NULL'
});
remove('AI_ANSWER_SOURCE', 'ai_conversation_id');
add('AI_ANSWER_SOURCE', 'ai_message_id', 'BIGINT NOT NULL', '각 ASSISTANT 답변별 출처. 대화 전체에 묶지 않는다.');
add('AI_ANSWER_SOURCE', 'source_id', 'VARCHAR(100) NOT NULL', '메시지 내 sourceId. metrics.sourceIds와 매핑한다.');
add('AI_ANSWER_SOURCE', 'label', 'VARCHAR(255) NOT NULL');
add('AI_ANSWER_SOURCE', 'retrieved_at', 'TIMESTAMPTZ NULL');
add('AI_ANSWER_SOURCE', 'interpretation_limit', 'TEXT NULL');
add('AI_ANSWER_SOURCE', 'source_metadata', 'JSONB NULL', 'AI-12 source 계약의 reference, dataset, region.code/name, freshness, navigation을 그대로 보존. 서비스 DTO 검증 필요.');
remove('SIMULATION_JOB', 'public_job_id');
add('SIMULATION_JOB', 'public_id', 'VARCHAR(40) NOT NULL', 'Public API의 불투명 jobId. 기존 UUID 데이터 이전은 별도 Migration 설계가 필요하다.');
add('SIMULATION_JOB', 'twin_version_id', 'BIGINT NULL');
add('SIMULATION_JOB', 'engine_version', 'VARCHAR(50) NULL');
for (const t of ['SIMULATION_JOB', 'SYNC_JOB', 'AI_ANSWER_JOB']) {
  add(t, 'operation_scope', 'VARCHAR(100) NOT NULL', '서버가 정규화한 operation + 대상 자원 범위. Client 임의 범위를 신뢰하지 않는다.');
  add(t, 'request_hash', 'VARCHAR(64) NULL', '정규화한 요청 SHA-256. 같은 범위/키의 다른 요청은 409.');
  set(t, 'idempotency_key', 'VARCHAR(255) NULL', 'business_id + operation_scope + idempotency_key 유일. Redis는 캐시이며 durable 접수 결과를 대체하지 않는다.');
}
const owned = {
  core: 'APP_USER AUTH_IDENTITY USER_IDENTITY PASSWORD_RESET_TOKEN BUSINESS BUSINESS_MEMBER STORE AUDIT_LOG',
  notification: 'ALERT ALERT_IMPACT NOTIFICATION_PREFERENCE',
  simulation: 'SCENARIO SCENARIO_VERSION SCENARIO_CARD SCENARIO_CARD_EFFECT SCENARIO_CARD_EXECUTION_MONTH SCENARIO_CARD_ALLOWED_MONTH SEARCH_POLICY SIMULATION_JOB SIMULATION_RUN SIMULATION_RESULT SIMULATION_TIMELINE SCENARIO_EVALUATION OPTIMIZATION_RUN OPTIMIZATION_CANDIDATE SIMULATION_SUGGESTION BACKTEST_RUN BACKTEST_TIMELINE AI_CFO_RUN AI_CONVERSATION AI_MESSAGE AI_ANSWER_JOB AI_ANSWER_SOURCE AI_STRUCTURING_SESSION'
};
for (const t of tables.values()) t.schema = Object.keys(owned).find(s => owned[s].split(' ').includes(t.name)) || 'financial';
const generic = ['OUTBOX_EVENT', 'PROCESSED_EVENT'];
const physical = [...tables.values()].filter(t => !generic.includes(t.name));
for (const schema of ['core', 'financial', 'simulation', 'notification']) for (const n of generic) physical.push({ ...tables.get(n), schema });
const q = t => t.schema + '.' + t.name.toLowerCase();
const ref = n => q(tables.get(n));
const statements = [], checks = [], uniques = [], fks = [];
const constraint = (t, suffix, body) => statements.push(`ALTER TABLE ${ref(t)} ADD CONSTRAINT ${t.toLowerCase()}_${suffix} ${body};`);
const check = (t, suffix, expr) => { constraint(t, suffix, `CHECK (${expr})`); checks.push(t + '.' + suffix); };
const unique = (t, suffix, cols, where) => {
  if (where) statements.push(`CREATE UNIQUE INDEX ${t.toLowerCase()}_${suffix} ON ${ref(t)} (${cols}) WHERE ${where};`);
  else constraint(t, suffix, `UNIQUE (${cols})`);
  uniques.push(t + '.' + suffix);
};
const fk = (t, suffix, cols, target, targetCols) => {
  if (tables.get(t).schema !== tables.get(target).schema) throw new Error('Cross-service FK');
  constraint(t, suffix, `FOREIGN KEY (${cols}) REFERENCES ${ref(target)} (${targetCols})`);
  fks.push({ table: ref(t), columns: cols, target: ref(target), targetColumns: targetCols });
};
for (const t of physical) if (t.columns.some(c => c.name === 'public_id')) unique(t.name, 'public_id_uq', 'public_id');
for (const [t, suffix, cols, where] of [
  ['BUSINESS', 'one_primary_uq', 'owner_user_id', 'is_primary'], ['STORE', 'one_primary_uq', 'business_id', 'is_primary'],
  ['BUSINESS_MEMBER', 'membership_uq', 'business_id, user_id'], ['AUTH_IDENTITY', 'provider_identity_uq', 'provider, provider_user_id'],
  ['AUTH_IDENTITY', 'user_provider_uq', 'app_user_id, provider'], ['USER_IDENTITY', 'identity_uq', 'identity_type, identity_hash'],
  ['PASSWORD_RESET_TOKEN', 'token_hash_uq', 'token_hash'], ['FINANCIAL_TWIN', 'store_uq', 'store_id'], ['FINANCIAL_TWIN_VERSION', 'version_uq', 'financial_twin_id, version_no'],
  ['SCENARIO', 'one_active_uq', 'business_id', "status = 'ACTIVE'"], ['SCENARIO_VERSION', 'version_uq', 'scenario_id, version_no'],
  ['SCENARIO_VERSION', 'parent_pair_uq', 'scenario_version_id, scenario_id'], ['SCENARIO_EVALUATION', 'current_uq', 'scenario_id', 'is_current'],
  ['SCENARIO_CARD_EXECUTION_MONTH', 'month_uq', 'scenario_card_id, execution_month'], ['SCENARIO_CARD_ALLOWED_MONTH', 'month_uq', 'scenario_card_id, allowed_month'],
  ['SOURCE_RECORD', 'external_record_uq', 'data_source_id, external_record_id', 'external_record_id IS NOT NULL'],
  ['SOURCE_RECORD', 'fingerprint_uq', 'data_source_id, source_fingerprint', 'external_record_id IS NULL AND source_fingerprint IS NOT NULL'],
  ['DATA_SOURCE', 'pos_identity_uq', 'store_id, provider, is_mock, external_merchant_id', "source_type = 'POS' AND external_merchant_id IS NOT NULL"],
  ['FINANCIAL_ACCOUNT', 'external_account_uq', 'data_source_id, external_account_id'], ['FINANCIAL_ACCOUNT', 'primary_uq', 'business_id', 'is_primary'],
  ['LOAN_ACCOUNT', 'external_loan_uq', 'data_source_id, external_loan_id'], ['IMPORT_FILE', 'file_uq', 'business_id, file_hash'],
  ['STORE_PROFILE', 'snapshot_uq', 'pos_link_session_id, snapshot_version'], ['POS_LINK_SESSION', 'snapshot_pair_uq', 'pos_link_session_id, snapshot_version'],
  ['RECURRING_PATTERN_EVENT', 'pair_uq', 'cash_flow_event_id, recurring_pattern_id'], ['POS_DAILY_SALES', 'daily_uq', 'data_source_id, store_id, sales_date, payment_method'],
  ['OPTIMIZATION_CANDIDATE', 'candidate_uq', 'optimization_run_id, candidate_no'], ['SIMULATION_RESULT', 'run_uq', 'simulation_run_id'],
  ['ALERT', 'dedup_uq', 'business_id, dedup_key'], ['NOTIFICATION_PREFERENCE', 'user_uq', 'user_id'],
  ['AI_MESSAGE', 'sequence_uq', 'ai_conversation_id, sequence_no'], ['AI_MESSAGE', 'parent_pair_uq', 'ai_message_id, ai_conversation_id'],
  ['AI_ANSWER_JOB', 'assistant_message_uq', 'assistant_message_id'], ['AI_ANSWER_SOURCE', 'message_source_uq', 'ai_message_id, source_id']
]) unique(t, suffix, cols, where);
constraint('ANNUAL_FINANCIAL_INPUT', 'year_uq', 'UNIQUE NULLS NOT DISTINCT (business_id, store_id, fiscal_year)');
for (const t of ['SIMULATION_JOB', 'SYNC_JOB', 'AI_ANSWER_JOB']) {
  unique(t, 'intake_uq', 'business_id, operation_scope, idempotency_key', 'idempotency_key IS NOT NULL');
  check(t, 'request_hash_ck', 'idempotency_key IS NULL OR request_hash IS NOT NULL');
  check(t, 'progress_ck', 'progress_percent BETWEEN 0 AND 100');
  check(t, 'retry_ck', 'retry_count >= 0 AND max_retries >= 0');
  check(t, 'status_ck', "status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED')");
}
unique('SIMULATION_JOB', 'reevaluation_basis_uq', 'business_id, scenario_version_id, twin_version_id, engine_version', "job_type = 'REEVALUATION'");
check('SIMULATION_JOB', 'reevaluation_basis_ck', "job_type <> 'REEVALUATION' OR (scenario_version_id IS NOT NULL AND twin_version_id IS NOT NULL AND engine_version IS NOT NULL)");
check('BUSINESS', 'reserve_ck', 'minimum_reserve_balance >= 0');
check('SCENARIO', 'status_ck', "status IN ('DRAFT','SAVED','ACTIVE','ARCHIVED')");
check('SOURCE_RECORD', 'dedup_identity_ck', 'external_record_id IS NOT NULL OR source_fingerprint IS NOT NULL');
check('ACCOUNT_VERIFICATION', 'attempts_ck', 'attempt_count >= 0 AND max_attempts > 0 AND attempt_count <= max_attempts');
check('ACCOUNT_VERIFICATION', 'consumption_ck', "used_at IS NULL OR (verification_status = 'VERIFIED' AND verified_at IS NOT NULL AND data_source_id IS NOT NULL AND used_at < expires_at)");
check('ACCOUNT_VERIFICATION', 'expiry_ck', 'expires_at > requested_at');
for (const t of ['ACCOUNT_VERIFICATION', 'POS_LINK_SESSION', 'STORE_PROFILE']) check(t, 'adapter_ck', "adapter_mode IN ('MOCK','REAL')");
check('POS_LINK_SESSION', 'status_ck', "status IN ('AWAITING_CONFIRMATION','COMPLETED','EXPIRED','CANCELLED')");
check('POS_LINK_SESSION', 'mode_ck', "(connection_mode = 'NEW' AND target_data_source_id IS NULL) OR (connection_mode = 'RECONNECT' AND target_data_source_id IS NOT NULL)");
check('POS_LINK_SESSION', 'confirmation_ck', "status <> 'COMPLETED' OR (data_source_id IS NOT NULL AND completed_at IS NOT NULL AND completed_at < expires_at)");
check('POS_LINK_SESSION', 'snapshot_ck', 'snapshot_version > 0');
check('STORE_PROFILE', 'confirmation_ck', 'user_confirmed_at IS NULL OR (data_source_id IS NOT NULL AND confirmed_by_user_id IS NOT NULL)');
check('SCENARIO_CARD_EXECUTION_MONTH', 'month_start_ck', 'EXTRACT(DAY FROM execution_month) = 1');
check('SCENARIO_CARD_ALLOWED_MONTH', 'month_start_ck', 'EXTRACT(DAY FROM allowed_month) = 1');
check('SCENARIO_CARD_EFFECT', 'recurrence_ck', "recurrence IN ('NONE','WEEKLY','MONTHLY')");
check('SCENARIO_CARD_EFFECT', 'duration_ck', 'start_offset_month >= 0 AND (duration_months IS NULL OR duration_months > 0)');
check('SCENARIO_CARD_EFFECT', 'range_ck', 'minimum_value IS NULL OR maximum_value IS NULL OR minimum_value <= maximum_value');
check('SCENARIO_CARD_EFFECT', 'payment_object_ck', "payment_terms IS NULL OR jsonb_typeof(payment_terms) = 'object'");
check('AI_CONVERSATION', 'expiry_ck', 'expires_at > updated_at AND updated_at >= created_at');
check('AI_CONVERSATION', 'consent_ck', '(allow_external_sources AND external_sources_consented_at IS NOT NULL) OR (NOT allow_external_sources AND external_sources_consented_at IS NULL)');
check('AI_MESSAGE', 'role_ck', "role IN ('USER','ASSISTANT')");
check('AI_MESSAGE', 'sequence_ck', 'sequence_no > 0');
check('AI_MESSAGE', 'generation_ck', "(role = 'USER' AND content IS NOT NULL AND generation_status IS NULL) OR (role = 'ASSISTANT' AND generation_status IS NOT NULL AND generation_status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED') AND (generation_status <> 'SUCCEEDED' OR content IS NOT NULL))");
check('AI_ANSWER_JOB', 'message_pair_ck', 'user_message_id <> assistant_message_id');
check('SIMULATION_RESULT', 'reserve_ck', 'effective_reserve_amount >= 0');
check('SIMULATION_RESULT', 'safety_margin_ck', 'safety_margin = minimum_balance - effective_reserve_amount');
check('SIMULATION_RESULT', 'shortfall_ck', 'maximum_shortfall = GREATEST(0::bigint, -minimum_balance)');
check('SIMULATION_TIMELINE', 'balance_ck', 'net_cash_flow = cash_in - cash_out AND closing_balance = opening_balance + net_cash_flow');
check('SIMULATION_TIMELINE', 'axis_ck', 'axis_month_offset IS NULL OR axis_month_offset BETWEEN 0 AND 11');
check('SIMULATION_TIMELINE', 'period_ck', 'period_end > period_start');
for (const t of ['CASH_FLOW_EVENT', 'FINANCIAL_TWIN_CASH_FLOW']) {
  check(t, 'direction_ck', "direction IN ('IN','OUT')");
  check(t, 'amount_ck', 'amount >= 0');
}

// Same-owner references only. Cross-service IDs remain logical references.
const pkTargets = new Map([...tables.values()].filter(t => t.pk.length === 1).map(t => [t.pk[0], t.name]));
const aliases = { owner_user_id: 'APP_USER', app_user_id: 'APP_USER', created_by_user_id: 'APP_USER', source_cash_flow_event_id: 'CASH_FLOW_EVENT', actual_cash_flow_event_id: 'CASH_FLOW_EVENT', source_recurring_pattern_id: 'RECURRING_PATTERN', base_twin_version_id: 'FINANCIAL_TWIN_VERSION', previous_evaluation_id: 'SCENARIO_EVALUATION', baseline_run_id: 'SIMULATION_RUN', candidate_simulation_result_id: 'SIMULATION_RESULT', source_scenario_id: 'SCENARIO', target_data_source_id: 'DATA_SOURCE' };
for (const t of physical.filter(t => !generic.includes(t.name))) for (const c of t.columns) {
  if (t.pk.includes(c.name) || (t.name === 'SCENARIO' && c.name === 'current_version_id') || (t.name === 'STORE_PROFILE' && c.name === 'pos_link_session_id')) continue;
  const target = tables.get(aliases[c.name] || pkTargets.get(c.name));
  if (target && target.schema === t.schema) fk(t.name, c.name + '_fk', c.name, target.name, target.pk[0]);
}
fk('SCENARIO', 'current_version_fk', 'current_version_id, scenario_id', 'SCENARIO_VERSION', 'scenario_version_id, scenario_id');
fk('STORE_PROFILE', 'session_snapshot_fk', 'pos_link_session_id, snapshot_version', 'POS_LINK_SESSION', 'pos_link_session_id, snapshot_version');
fk('AI_ANSWER_JOB', 'user_message_fk', 'user_message_id, ai_conversation_id', 'AI_MESSAGE', 'ai_message_id, ai_conversation_id');
fk('AI_ANSWER_JOB', 'assistant_message_fk', 'assistant_message_id, ai_conversation_id', 'AI_MESSAGE', 'ai_message_id, ai_conversation_id');
// Index referencing columns for scoped lookups and FK maintenance.
for (const [i, f] of fks.entries()) statements.push(`CREATE INDEX fk_lookup_${i + 1} ON ${f.table} (${f.columns});`);
for (const t of physical.filter(t => generic.includes(t.name))) if (t.name === 'OUTBOX_EVENT') statements.push(`CREATE INDEX outbox_pending_idx ON ${q(t)} (status, occurred_at);`);
statements.push('CREATE INDEX conversation_history_idx ON simulation.ai_conversation (business_id, store_id, user_id, updated_at DESC);');

const lines = [
  '-- PostgreSQL REVIEW DDL — 2026-09-07. Fresh empty database only; NOT a migration.',
  '-- Source: reviews/input/ERD-provided-2026-09-07.sql (immutable user export).',
  '-- Changes and service transaction requirements: reviews/ERD_REMEDIATION_2026-09-07.md.',
  '-- API contracts remain REVIEW. Backend entities/migrations are not changed by this file.',
  'BEGIN;', ...['core', 'financial', 'simulation', 'notification'].map(s => `CREATE SCHEMA ${s};`), ''
];
for (const t of physical) {
  const columns = t.columns.map(c => {
    let definition = c.definition;
    if (t.pk.length === 1 && t.pk[0] === c.name && /^BIGINT NOT NULL$/.test(definition)) definition = 'BIGINT GENERATED BY DEFAULT AS IDENTITY';
    return `  ${c.name} ${definition}`;
  });
  lines.push(`CREATE TABLE ${q(t)} (\n${columns.join(',\n')},\n  CONSTRAINT ${t.name.toLowerCase()}_pk PRIMARY KEY (${t.pk.join(', ')})\n);`, '');
}
lines.push(...statements, '');
for (const t of physical) {
  lines.push(`COMMENT ON TABLE ${q(t)} IS '${t.name === 'AI_STRUCTURING_SESSION' ? 'DEPRECATED: AI-01~05 이력 보존용. 신규 구현 경로에서 사용하지 않는다.' : 'REVIEW; 소유 서비스 스키마: ' + t.schema}';`);
  for (const c of t.columns) if (c.comment) lines.push(`COMMENT ON COLUMN ${q(t)}.${c.name} IS '${c.comment.replaceAll("'", "''")}';`);
}
lines.push('COMMIT;', '');
const sql = lines.join('\n');
fs.writeFileSync(path.join(root, 'docs/ERD.sql'), sql);
const manifest = { logicalTables: tables.size, physicalTables: physical.length, columns: physical.reduce((n,t) => n+t.columns.length,0), schemas: ['core','financial','simulation','notification'], tables: physical.map(t => ({ name: q(t), columns: t.columns.length })), foreignKeys: fks.length, checkConstraints: checks.length, declaredUniqueRules: uniques.length + 1, sourceSha256: crypto.createHash('sha256').update(fs.readFileSync(path.join(__dirname, '../input/ERD-provided-2026-09-07.sql'))).digest('hex'), ddlSha256: crypto.createHash('sha256').update(sql).digest('hex') };
fs.writeFileSync(path.join(__dirname, '../evidence/erd-remediation-manifest.json'), JSON.stringify(manifest, null, 2) + '\n');
console.log(JSON.stringify({ logicalTables: manifest.logicalTables, physicalTables: manifest.physicalTables, foreignKeys: manifest.foreignKeys, checks: manifest.checkConstraints }, null, 2));
