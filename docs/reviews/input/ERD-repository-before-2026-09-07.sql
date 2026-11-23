CREATE TABLE `AI_STRUCTURING_SESSION` (
	`ai_structuring_session_id`	BIGINT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL	COMMENT 'FR-AI-015 / NFR-024 requestId',
	`raw_utterance`	VARCHAR(1000)	NOT NULL	COMMENT '사용자 자연어 원문. 예 '10월에 직원 한 명 뽑고 머신도 올해 사고 싶어'',
	`status`	VARCHAR(30)	NOT NULL	COMMENT 'STRUCTURING / NEEDS_CLARIFICATION / AWAITING_APPROVAL / APPROVED / CANCELLED / FAILED',
	`current_stage`	VARCHAR(30)	NULL	COMMENT 'FR-AI-015 STRUCTURE / VALIDATE / TOOL_CALL / VERIFY / EXPLAIN',
	`missing_fields`	JSONB	NULL	COMMENT 'FR-SCN-004 필수값 누락 목록. 임의 생성하지 않는다',
	`clarification`	JSONB	NULL	COMMENT 'FR-AI-002 확인 질문과 사용자 응답. 이미 확인된 값은 다시 묻지 않는다',
	`structured_output`	JSONB	NULL	COMMENT 'FR-AI-001 승인된 Schema 를 만족하는 Decision Card / Search Policy',
	`schema_retry_count`	INT	NOT NULL	COMMENT 'FR-AI-016 최대 2회',
	`approved_at`	TIMESTAMP	NULL	COMMENT 'FR-AI-003 승인 전 Tool 실행 금지',
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '어느 매장 기준으로 구조화했는지'
);

CREATE TABLE `SIMULATION_TIMELINE` (
	`simulation_timeline_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`granularity`	VARCHAR(20)	NOT NULL	COMMENT 'DAY / MONTH - FR-SIM-003 30일 일 단위, 이후 12개월 월 단위',
	`period_start`	TIMESTAMP	NOT NULL,
	`period_end`	TIMESTAMP	NOT NULL,
	`opening_balance`	BIGINT	NOT NULL,
	`cash_in`	BIGINT	NOT NULL,
	`cash_out`	BIGINT	NOT NULL,
	`closing_balance`	BIGINT	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `RECURRING_PATTERN_EVENT` (
	`recurring_pattern_event_id`	BIGINT	NOT NULL,
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`recurring_pattern_id`	BIGINT	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `FINANCIAL_ACCOUNT` (
	`financial_account_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`external_account_id`	VARCHAR(255)	NULL,
	`bank_code`	VARCHAR(50)	NULL,
	`bank_name`	VARCHAR(100)	NULL,
	`account_number_masked`	VARCHAR(100)	NULL	COMMENT 'NFR-006 계좌번호는 마스킹해 저장·표시',
	`account_type`	VARCHAR(30)	NULL	COMMENT 'CHECKING / SAVINGS / SETTLEMENT',
	`current_balance`	BIGINT	NOT NULL,
	`is_primary`	BOOLEAN	NOT NULL,
	`last_synced_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`account_alias`	VARCHAR(100)	NULL	COMMENT '프로토타입 '사업자금 입출금 및 정산 계좌' 사용자 별칭',
	`store_id`	BIGINT	NULL	COMMENT '매장 전용 계좌면 store_id, 사업자 공용 계좌면 NULL'
);

CREATE TABLE `SOCIAL_ACCOUNT` (
	`social_account_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`provider`	VARCHAR(20)	NOT NULL	COMMENT 'KAKAO / TOSS',
	`provider_user_id`	VARCHAR(255)	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`last_login_at`	TIMESTAMP	NULL,
	`linked_by`	VARCHAR(20)	NOT NULL	COMMENT 'SIGNUP / CI_MERGE - CI 일치로 기존 계정에 통합된 소셜계정인지 추적'
);

CREATE TABLE `LOAN_ACCOUNT` (
	`loan_account_id`	BIGINT	NOT NULL,
	`external_loan_id`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(data_source_id, external_loan_id)',
	`product_name`	VARCHAR(100)	NULL,
	`outstanding_balance`	BIGINT	NOT NULL	COMMENT 'FR-DATA-004 대출잔액',
	`interest_rate`	DECIMAL(10,6)	NULL,
	`rate_type`	VARCHAR(20)	NULL	COMMENT 'FIXED / VARIABLE',
	`repayment_amount`	BIGINT	NULL	COMMENT 'FR-DATA-004 월 원리금',
	`repayment_day`	INT	NULL,
	`next_repayment_at`	TIMESTAMP	NULL	COMMENT 'FR-DATA-004 상환일',
	`repayment_type`	VARCHAR(30)	NULL	COMMENT 'EQUAL_PRINCIPAL_INTEREST / EQUAL_PRINCIPAL / INTEREST_ONLY / UNKNOWN',
	`remaining_months`	INT	NULL,
	`prepayment_fee_rate`	DECIMAL(10,6)	NULL	COMMENT '기획서 §34 조기상환 - 정보 부족 시 재계산하지 않는다',
	`maturity_at`	TIMESTAMP	NULL,
	`last_synced_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '대출은 보통 사업자 단위이므로 NULL 허용'
);

CREATE TABLE `SETTLEMENT_MATCH` (
	`settlement_match_id`	BIGINT	NOT NULL,
	`settlement_expectation_id`	BIGINT	NOT NULL,
	`actual_cash_flow_event_id`	BIGINT	NOT NULL,
	`matched_amount`	BIGINT	NOT NULL,
	`confidence`	DECIMAL(5,4)	NULL,
	`match_method`	VARCHAR(20)	NOT NULL	COMMENT 'AUTO / MANUAL - FR-REC-008 사용자 수동 연결',
	`match_status`	VARCHAR(20)	NOT NULL	COMMENT 'MATCHED / PARTIAL / UNMATCHED / DELAYED / AMOUNT_MISMATCH - FR-REC-005 자동 일치 처리 금지',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL
);

CREATE TABLE `IMPORT_FILE` (
	`import_file_id`	BIGINT	NOT NULL,
	`file_type`	VARCHAR(50)	NOT NULL	COMMENT 'CARD_SETTLEMENT / DELIVERY_SETTLEMENT / POS_SALES',
	`original_file_name`	VARCHAR(255)	NOT NULL,
	`storage_location`	VARCHAR(500)	NOT NULL	COMMENT 'S3 Private Import Bucket key',
	`file_hash`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(business_id, data_source_id, file_hash) - FR-DATA-011 동일 파일 재업로드 차단',
	`total_row_count`	INT	NOT NULL,
	`valid_row_count`	INT	NOT NULL	COMMENT 'FR-DATA-010 정상 행 수',
	`invalid_row_count`	INT	NOT NULL	COMMENT 'FR-DATA-010 오류 행 수',
	`validation_errors`	JSONB	NULL	COMMENT 'FR-DATA-010 오류 행과 오류 이유',
	`status`	VARCHAR(30)	NOT NULL	COMMENT 'QUEUED / VALIDATING / VALIDATED / IMPORTING / SUCCEEDED / FAILED / REJECTED_DUPLICATE',
	`uploaded_at`	TIMESTAMP	NOT NULL,
	`completed_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`sync_job_id`	BIGINT	NULL,
	`uploaded_by_user_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '사업자 공용이면 NULL. 기획서 §77 매장 단위 귀속 - business_id 는 권한 경계, store_id 는 분석 단위'
);

CREATE TABLE `CLASSIFICATION_RULE` (
	`classification_rule_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`created_by_user_id`	BIGINT	NOT NULL,
	`rule_type`	VARCHAR(30)	NOT NULL	COMMENT 'MERCHANT / DESCRIPTION / AMOUNT_RANGE',
	`merchant_name_normalized`	VARCHAR(255)	NULL,
	`direction`	VARCHAR(10)	NULL,
	`category`	VARCHAR(50)	NOT NULL,
	`rule_status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / REVERTED / ARCHIVED - FR-NORM-010 되돌리기. 변경 이력은 AUDIT_LOG',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `PROCESSED_EVENT` (
	`event_id`	VARCHAR(100)	NOT NULL,
	`processor`	VARCHAR(100)	NOT NULL,
	`processor_version`	VARCHAR(20)	NOT NULL	COMMENT 'PK. 기획서 §47~50 Replay - 같은 event 라도 processor version 이 다르면 재처리 가능',
	`consumer_service`	VARCHAR(50)	NOT NULL,
	`event_type`	VARCHAR(100)	NOT NULL,
	`processed_at`	TIMESTAMP	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`processing_mode`	VARCHAR(20)	NOT NULL	COMMENT 'LIVE / REPLAY'
);

CREATE TABLE `BUSINESS_MEMBER` (
	`business_member_id`	BIGINT	NOT NULL,
	`role`	VARCHAR(20)	NOT NULL	COMMENT 'OWNER / MANAGER / MEMBER - 기획서 §61① businessId 의 Owner/Member 검증',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / REVOKED',
	`granted_at`	TIMESTAMP	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL
);

CREATE TABLE `SCENARIO` (
	`scenario_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`created_by_user_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'DRAFT / SAVED / ACTIVE / ARCHIVED - FR-RES-005. BR-017 사업장당 ACTIVE 최대 1개',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '기획서 §77 Store 1:N Scenario. 매장당 ACTIVE 1개(BR-017 재해석)'
);

CREATE TABLE `USER_IDENTITY` (
	`identity_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`identity_type`	VARCHAR(20)	NOT NULL	COMMENT 'CI / DI',
	`identity_hash`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(identity_type, identity_hash) 가 계정 통합 키. 원문은 저장하지 않는다 (NFR-008)',
	`verified_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`verification_provider`	VARCHAR(30)	NULL	COMMENT 'PORTONE',
	`verification_request_id`	VARCHAR(255)	NULL	COMMENT '본인인증 요청 추적 ID'
);

CREATE TABLE `AUDIT_LOG` (
	`audit_log_id`	BIGINT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL	COMMENT 'NFR-024 requestId 로그 연결',
	`action`	VARCHAR(100)	NOT NULL	COMMENT 'TRANSACTION_EXCLUDED / CLASSIFICATION_CORRECTED / RULE_CHANGED / PATTERN_CONFIRMED / SCENARIO_CHANGED / ACCOUNT_MERGED',
	`target_type`	VARCHAR(50)	NOT NULL	COMMENT '다형 참조이므로 물리 FK 없음',
	`target_id`	VARCHAR(100)	NOT NULL,
	`before_data`	JSONB	NULL,
	`after_data`	JSONB	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NULL
);

CREATE TABLE `SYNC_JOB` (
	`sync_job_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`job_type`	VARCHAR(30)	NOT NULL	COMMENT 'INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT - 기획서 §19 Spring Batch Job',
	`trigger_type`	VARCHAR(30)	NOT NULL	COMMENT 'USER / SYSTEM / SCHEDULE',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED - FR-JOB-002',
	`progress_percent`	INT	NOT NULL,
	`range_start_at`	TIMESTAMP	NULL	COMMENT '기획서 §17 Watermark + Overlap Window. 마지막 성공 시각보다 앞으로 당겨 조회한다',
	`range_end_at`	TIMESTAMP	NULL,
	`processed_count`	BIGINT	NOT NULL,
	`created_count`	BIGINT	NOT NULL,
	`duplicate_count`	BIGINT	NOT NULL	COMMENT 'NFR-003 Overlap 구간의 중복은 멱등 적재로 제거된다',
	`failed_count`	BIGINT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL,
	`idempotency_key`	VARCHAR(255)	NULL,
	`retry_count`	INT	NOT NULL,
	`max_retries`	INT	NOT NULL,
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`requested_at`	TIMESTAMP	NOT NULL,
	`started_at`	TIMESTAMP	NULL,
	`completed_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '사업자 공용이면 NULL. 기획서 §77 매장 단위 귀속 - business_id 는 권한 경계, store_id 는 분석 단위'
);

CREATE TABLE `FINANCIAL_TWIN` (
	`financial_twin_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '기획서 §77 Store 1:1 Financial Twin. UNIQUE(store_id)'
);

CREATE TABLE `BACKTEST_RUN` (
	`backtest_run_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`train_start_at`	TIMESTAMP	NOT NULL	COMMENT 'FR-BT-004 앞 9개월 학습 구간',
	`train_end_at`	TIMESTAMP	NOT NULL,
	`validation_start_at`	TIMESTAMP	NOT NULL	COMMENT 'FR-BT-004 뒤 3개월 검증 구간',
	`validation_end_at`	TIMESTAMP	NOT NULL,
	`sales_mae`	DECIMAL(20,4)	NULL,
	`sales_wape`	DECIMAL(10,6)	NULL,
	`expense_mae`	DECIMAL(20,4)	NULL,
	`expense_wape`	DECIMAL(10,6)	NULL,
	`net_cash_flow_mae`	DECIMAL(20,4)	NULL,
	`net_cash_flow_wape`	DECIMAL(10,6)	NULL,
	`balance_mae`	DECIMAL(20,4)	NULL,
	`data_version`	VARCHAR(100)	NOT NULL	COMMENT 'FR-BT-001 골든 데이터셋은 Repository Fixture 로 버전 관리하고 여기서 참조만 한다',
	`feature_version`	VARCHAR(100)	NULL,
	`model_version`	VARCHAR(100)	NULL,
	`assumption_version`	VARCHAR(100)	NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED',
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `SCENARIO_ACTION` (
	`scenario_action_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`action_type`	VARCHAR(50)	NOT NULL	COMMENT 'EMPLOYEE_HIRING / EQUIPMENT_PURCHASE / INTERIOR / ADVERTISING / OPERATING_HOURS / LOAN_DRAWDOWN / LOAN_PREPAYMENT / PRICE_CHANGE / COST_STRUCTURE_CHANGE / SALES_DROP / MATERIAL_COST_RISE / SETTLEMENT_DELAY / EMERGENCY_EXPENSE / TEMPORARY_CLOSURE - FR-SCN-011 / FR-SCN-012 프리셋',
	`effect_type`	VARCHAR(50)	NOT NULL	COMMENT 'ONE_TIME / RECURRING / SALES_RATE / COST_RATE / SHIFT_TIMING / SUSPEND_OPERATION - FR-SCN-010 모든 프리셋은 공통 효과로 변환된다',
	`amount`	BIGINT	NULL,
	`rate`	DECIMAL(10,6)	NULL,
	`start_at`	TIMESTAMP	NULL,
	`end_at`	TIMESTAMP	NULL,
	`recurrence`	VARCHAR(30)	NULL	COMMENT 'NONE / WEEKLY / MONTHLY',
	`payment_terms`	VARCHAR(50)	NULL,
	`action_config`	JSONB	NULL	COMMENT '카드별 특수 입력값. 예 EMPLOYEE_HIRING headCount / EQUIPMENT_PURCHASE installmentMonths',
	`source`	VARCHAR(30)	NOT NULL	COMMENT 'USER_INPUT / FINANCIAL_DATA / POLICY / AI_INTERPRETED - 기획서 §33. AI 가 출처 없는 금융 숫자를 만들지 못하게 한다',
	`user_confirmed`	BOOLEAN	NOT NULL,
	`locked`	BOOLEAN	NOT NULL	COMMENT 'BR-010 Hard Constraint. 잠근 조건은 탐색·재탐색에서 변경하지 않는다',
	`enabled`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `FINANCIAL_TWIN_VERSION` (
	`twin_version_id`	BIGINT	NOT NULL,
	`financial_twin_id`	BIGINT	NOT NULL,
	`version_no`	BIGINT	NOT NULL,
	`as_of_at`	TIMESTAMP	NOT NULL,
	`data_start_at`	TIMESTAMP	NULL,
	`data_end_at`	TIMESTAMP	NULL,
	`current_cash_balance`	BIGINT	NOT NULL,
	`confidence_level`	VARCHAR(20)	NULL	COMMENT 'HIGH / MEDIUM / LOW - FR-TWIN-008 3개월 미만 자료에서 확정 표현 금지',
	`data_coverage_days`	INT	NULL,
	`generation_reason`	VARCHAR(30)	NOT NULL	COMMENT 'INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / USER_CORRECTION / ASSUMPTION_CHANGE - 기획서 §17 Twin Version 은 Sync Cycle 단위로 만든다',
	`source_synced_at`	TIMESTAMP	NULL,
	`snapshot_hash`	VARCHAR(255)	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`unclassified_transaction_count`	INT	NOT NULL	COMMENT '기획서 §61③',
	`unmatched_settlement_count`	INT	NOT NULL	COMMENT '기획서 §61③',
	`material_change_triggers`	JSONB	NULL	COMMENT '기획서 §72 판정 근거. balanceImpactRate / monthlyOutflowImpactRate / strong·weak trigger 목록. 'AI가 판단하지 않고 설명 가능한 Rule로 판정'',
	`material_change_detector_version`	VARCHAR(20)	NULL	COMMENT '기획서 §72 Rule 은 초기값이며 조정된다 - 판정 재현용'
);

CREATE TABLE `BUSINESS` (
	`business_id`	BIGINT	NOT NULL,
	`owner_user_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL,
	`business_type`	VARCHAR(50)	NOT NULL	COMMENT 'CAFE / RESTAURANT / ETC - FR-AUTH-004 업종',
	`minimum_reserve_balance`	BIGINT	NOT NULL	COMMENT 'FR-AUTH-006 최소 유지 희망 잔액. BR-007 안전마진 = 최저 예상 잔액 - 이 값',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / ARCHIVED',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_registration_number`	VARCHAR(20)	NULL	COMMENT '사업자등록번호. 우리 서비스가 검증한 값만 넣는다. 테스트 가맹점 단계에서는 NULL. Provider 가 준 값은 DATA_SOURCE.external_business_number 에 따로 보관한다',
	`is_primary`	BOOLEAN	NOT NULL	COMMENT '대표 사업자. UNIQUE(owner_user_id) WHERE is_primary. 대표 '매장' 은 STORE.is_primary 로 별도 관리한다',
	`verification_status`	VARCHAR(20)	NOT NULL	COMMENT 'UNVERIFIED / VERIFIED - 토스 테스트 가맹점 단계에서는 실제 사업자번호가 없어도 가맹점을 만들 수 있으므로, 토스가 준 테스트 사업자번호를 검증된 값으로 취급하지 않는다'
);

CREATE TABLE `ALERT` (
	`alert_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NULL,
	`alert_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_DROP / MATERIAL_COST_RATIO_SPIKE / SETTLEMENT_AMOUNT_MISMATCH / SETTLEMENT_DELAY / RECURRING_COST_CHANGED / SCENARIO_SAFETY_MARGIN_DROPPED / SCENARIO_NEW_CASH_GAP / UNKNOWN_TRANSACTION - 기획서 §51 알림 후보 + §74',
	`severity`	VARCHAR(20)	NOT NULL	COMMENT 'INFO / WARNING / CRITICAL - 요구사항 §9.1',
	`title`	VARCHAR(200)	NOT NULL,
	`message`	VARCHAR(1000)	NOT NULL,
	`source_event_id`	VARCHAR(100)	NULL	COMMENT 'OUTBOX_EVENT.event_id 를 trace id 로만 사용. 물리 FK 없음',
	`is_read`	BOOLEAN	NOT NULL,
	`read_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`previous_value`	JSONB	NULL	COMMENT 'FR-ALERT-002 변화 전 값',
	`current_value`	JSONB	NULL	COMMENT 'FR-ALERT-002 변화 후 값',
	`dedup_key`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(business_id, dedup_key) - FR-ALERT-005 / BR-019 중복 알림 억제. 예 business:10:twin:18:SALES_DROP',
	`target_type`	VARCHAR(50)	NULL	COMMENT 'FR-ALERT-006 연결 대상 종류. 다형 참조이므로 물리 FK 없음',
	`target_id`	VARCHAR(100)	NULL	COMMENT 'FR-ALERT-006 연결 대상 ID',
	`anomaly_detection_id`	BIGINT	NULL,
	`ai_explanation`	VARCHAR(1000)	NULL	COMMENT '프로토타입 'AI 도우미의 설명'. 숫자 판정(ANOMALY_DETECTION)과 분리해 보관',
	`store_id`	BIGINT	NULL	COMMENT '기획서 §77 Store - Anomaly / Notification'
);

CREATE TABLE `SOURCE_RECORD` (
	`source_record_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`external_record_id`	VARCHAR(255)	NULL,
	`source_fingerprint`	VARCHAR(255)	NULL	COMMENT '기획서 §20 외부 API 가 안정적인 거래 ID 를 주지 않을 때의 보조 멱등키 Hash',
	`record_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_TRANSACTION / POS_SALE / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / USER_INPUT',
	`occurred_at`	TIMESTAMP	NULL,
	`received_at`	TIMESTAMP	NOT NULL,
	`payload_location`	VARCHAR(500)	NULL,
	`payload_hash`	VARCHAR(255)	NULL,
	`record_status`	VARCHAR(30)	NOT NULL	COMMENT 'RECEIVED / NORMALIZED / DUPLICATE / UPDATED / CANCELED / REVERSED / AMOUNT_MISMATCH / FAILED - 기획서 §18 Reconciliation 판정. 임의 삭제하지 않고 보정 이력을 보존한다',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`financial_account_id`	BIGINT	NULL,
	`import_file_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '원본이 특정 매장으로 확정되지 않을 수 있어 NULL 허용'
);

CREATE TABLE `BACKTEST_TIMELINE` (
	`backtest_timeline_id`	BIGINT	NOT NULL,
	`backtest_run_id`	BIGINT	NOT NULL,
	`period_start`	TIMESTAMP	NOT NULL,
	`period_end`	TIMESTAMP	NOT NULL,
	`predicted_sales`	BIGINT	NOT NULL,
	`actual_sales`	BIGINT	NOT NULL,
	`predicted_expense`	BIGINT	NOT NULL,
	`actual_expense`	BIGINT	NOT NULL,
	`predicted_net_cash_flow`	BIGINT	NOT NULL,
	`actual_net_cash_flow`	BIGINT	NOT NULL,
	`predicted_closing_balance`	BIGINT	NOT NULL,
	`actual_closing_balance`	BIGINT	NOT NULL,
	`balance_difference`	BIGINT	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `ALERT_IMPACT` (
	`alert_impact_id`	BIGINT	NOT NULL,
	`impact_type`	VARCHAR(30)	NOT NULL	COMMENT 'NEW_CASH_GAP / SAFETY_MARGIN_DROP / RESERVE_BREACH / VERDICT_CHANGED',
	`previous_verdict`	VARCHAR(20)	NULL	COMMENT 'SAFE / WARNING / RISK',
	`current_verdict`	VARCHAR(20)	NULL	COMMENT '기획서 §74 SAFE -> WARNING / RISK',
	`previous_value`	BIGINT	NULL	COMMENT '예 기존 안전마진 +500만원',
	`current_value`	BIGINT	NULL	COMMENT '예 새 안전마진 -300만원',
	`created_at`	TIMESTAMP	NOT NULL,
	`alert_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NULL,
	`simulation_run_id`	BIGINT	NULL
);

CREATE TABLE `APP_USER` (
	`user_id`	BIGINT	NOT NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / SUSPENDED / WITHDRAWN',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`display_name`	VARCHAR(100)	NULL	COMMENT '프로토타입 마이페이지 계정 정보',
	`email`	VARCHAR(255)	NULL	COMMENT '소셜 제공자 또는 로컬 가입 이메일. 화면·로그 노출 시 마스킹 (NFR-006)'
);

CREATE TABLE `SETTLEMENT_EXPECTATION` (
	`settlement_expectation_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`source_record_id`	BIGINT	NULL,
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`payment_channel`	VARCHAR(50)	NOT NULL	COMMENT 'CARD / DELIVERY / EASY_PAY',
	`sales_date`	DATE	NULL,
	`sales_period_start`	DATE	NULL,
	`sales_period_end`	DATE	NULL,
	`gross_amount`	BIGINT	NOT NULL,
	`deduction_amount`	BIGINT	NOT NULL,
	`expected_net_amount`	BIGINT	NOT NULL,
	`expected_settlement_at`	TIMESTAMP	NOT NULL,
	`settlement_status`	VARCHAR(30)	NOT NULL	COMMENT 'PENDING / MATCHED / PARTIAL / UNMATCHED / DELAYED / AMOUNT_MISMATCH - 기획서 §15',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '정산은 매장·채널 단위'
);

CREATE TABLE `LOCAL_CREDENTIAL` (
	`local_credential_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`login_id`	VARCHAR(100)	NOT NULL,
	`password_hash`	VARCHAR(255)	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`last_login_at`	TIMESTAMP	NULL
);

CREATE TABLE `FINANCIAL_TWIN_CASH_FLOW` (
	`twin_cash_flow_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL,
	`source_cash_flow_event_id`	BIGINT	NOT NULL,
	`event_type`	VARCHAR(50)	NOT NULL,
	`direction`	VARCHAR(10)	NOT NULL,
	`amount`	BIGINT	NOT NULL,
	`flow_status`	VARCHAR(20)	NOT NULL,
	`category`	VARCHAR(50)	NULL,
	`occurred_at`	TIMESTAMP	NULL,
	`expected_at`	TIMESTAMP	NULL,
	`affects_cash_balance`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `CASH_FLOW_EVENT` (
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`source_record_id`	BIGINT	NULL,
	`event_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_TRANSACTION / POS_SALE / SETTLEMENT / PAYROLL / RENT / UTILITY / MATERIAL / LOAN_REPAYMENT / TAX / EQUIPMENT / INTERNAL_TRANSFER / OWNER_INJECTION / OWNER_WITHDRAWAL / USER_PLANNED',
	`direction`	VARCHAR(10)	NOT NULL	COMMENT 'IN / OUT',
	`amount`	BIGINT	NOT NULL	COMMENT 'NFR/FR-NORM-003 원 단위 정수',
	`flow_status`	VARCHAR(20)	NOT NULL	COMMENT 'OBSERVED / EXPECTED / PLANNED / SCENARIO - FR-NORM-002. 화면·API·DB 가 같은 값을 쓴다',
	`occurred_at`	TIMESTAMP	NULL,
	`expected_at`	TIMESTAMP	NULL,
	`category`	VARCHAR(50)	NULL	COMMENT '기획서 §21 MVP 대분류: SALES / MATERIAL_COST / PAYROLL / FIXED_OPEX / VARIABLE_OPEX / FACILITY / FINANCE_COST / TAX_ETC / INTERNAL_TRANSFER / OWNER_INJECTION / OWNER_WITHDRAWAL / UNKNOWN',
	`description`	VARCHAR(255)	NULL,
	`source_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK / POS / SETTLEMENT_FILE / LOAN / USER / SCENARIO',
	`affects_cash_balance`	BOOLEAN	NOT NULL	COMMENT 'BR-001 POS 매출은 매출 발생 정보이며 계좌 현금 유입이 아니다. BR-003 실제 입금이 잔액 기준',
	`is_excluded`	BOOLEAN	NOT NULL	COMMENT 'FR-DATA-013 개인·분석 제외 거래. 감사 이력은 AUDIT_LOG 에 남는다',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`counterparty_name`	VARCHAR(255)	NULL	COMMENT '상대방 원본 표기',
	`counterparty_name_normalized`	VARCHAR(255)	NULL	COMMENT 'CLASSIFICATION_RULE.merchant_name_normalized 와 매칭되는 정규화 상대방',
	`classification_source`	VARCHAR(20)	NOT NULL	COMMENT 'USER / RULE / AI / UNCLASSIFIED - BR-004 사용자 확정 우선',
	`classification_confidence`	DECIMAL(5,4)	NULL	COMMENT 'AI 분류 신뢰도',
	`user_confirmed`	BOOLEAN	NOT NULL	COMMENT 'FR-NORM-008 사용자 확정 여부',
	`recurrence_rule`	JSONB	NULL	COMMENT 'FR-DATA-012 사용자 등록 예정 수입/지출의 반복 규칙',
	`event_metadata`	JSONB	NULL	COMMENT 'FR-DATA-006 POS 결제수단/취소/환불/주문수 등 원본 부가정보',
	`review_status`	VARCHAR(20)	NOT NULL	COMMENT 'NONE / NEEDS_REVIEW / REVIEWED - 기획서 §71 reviewStatus. FR-NORM-009 미분류 보존',
	`store_id`	BIGINT	NULL	COMMENT '매장 귀속 현금흐름은 store_id. 대출 원리금·세금처럼 사업자 공용 항목은 NULL'
);

CREATE TABLE `NOTIFICATION_PREFERENCE` (
	`notification_preference_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`auto_reevaluation_enabled`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-007 철회 후 새 알림을 생성하지 않는다',
	`in_app_notification_enabled`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `FINANCIAL_TWIN_ASSUMPTION` (
	`twin_assumption_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL,
	`assumption_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_GROWTH / MATERIAL_COST_RATE / SETTLEMENT_LAG / SEASONALITY / MIN_RESERVE / STRESS',
	`value_type`	VARCHAR(20)	NOT NULL	COMMENT 'AMOUNT / RATE / TEXT',
	`amount_value`	BIGINT	NULL,
	`rate_value`	DECIMAL(10,6)	NULL,
	`text_value`	VARCHAR(255)	NULL,
	`effective_from`	TIMESTAMP	NULL,
	`effective_to`	TIMESTAMP	NULL,
	`assumption_source`	VARCHAR(30)	NOT NULL	COMMENT 'SYSTEM_DEFAULT / USER_APPROVED / USER_INPUT - BR-009 불확실한 매출 효과는 사용자 입력·승인 가정',
	`created_at`	TIMESTAMP	NOT NULL,
	`created_by_user_id`	BIGINT	NULL
);

CREATE TABLE `SIMULATION_RUN` (
	`simulation_run_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL	COMMENT 'BR-020 장기 Job 은 시작 시점 Twin 버전으로 완료한다',
	`simulation_job_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NULL,
	`run_type`	VARCHAR(30)	NOT NULL	COMMENT 'BASELINE / SCENARIO / CANDIDATE / REEVALUATION / BACKTEST',
	`result_type`	VARCHAR(30)	NOT NULL	COMMENT 'PREVIEW / FINAL / REEVALUATED / BACKTEST - 요구사항 §9.1. BR-016 PREVIEW 는 저장·비교·알림 판정에 사용하지 않는다',
	`engine_version`	VARCHAR(50)	NOT NULL	COMMENT 'FR-SIM-015 계산식 변경 전후를 구분한다',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED',
	`input_snapshot`	JSONB	NOT NULL	COMMENT 'FR-SIM-001 / NFR-004 입력 Snapshot 을 저장해 재현한다',
	`started_at`	TIMESTAMP	NULL,
	`completed_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`forecast_rule_version`	VARCHAR(50)	NULL	COMMENT '기획서 §40 결과 재현성',
	`candidate_no`	INT	NULL	COMMENT 'Optimization Job 내 후보 번호',
	`is_representative`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-008 대표 Rescue Plan (최대 3개)',
	`tradeoff_type`	VARCHAR(30)	NULL	COMMENT 'SAFETY / BALANCED / GROWTH / CUSTOM - 프로토타입 안정형 / 균형형 / 성장형',
	`rank_no`	INT	NULL	COMMENT 'FR-OPT-007 Preference 기반 순위',
	`baseline_run_id`	BIGINT	NULL	COMMENT '논리 FK -> SIMULATION_RUN.simulation_run_id (self). FR-RES-002 비교 기준 Baseline Run 고정. ERD Cloud self-relation 은 컬럼명이 오염되므로 물리 관계선 없이 논리 참조로 둔다',
	`horizon_start_at`	TIMESTAMP	NULL	COMMENT '프로토타입 '시뮬레이션 기간'',
	`horizon_end_at`	TIMESTAMP	NULL	COMMENT 'FR-SIM-003 30일 + 이후 12개월',
	`constraint_violations`	JSONB	NULL	COMMENT 'FR-OPT-005 / FR-OPT-006 Hard Constraint 위반 사유. 프로토타입 '가능 / 불가''
);

CREATE TABLE `FINANCIAL_TWIN_PATTERN` (
	`twin_pattern_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL,
	`source_recurring_pattern_id`	BIGINT	NOT NULL,
	`category`	VARCHAR(50)	NULL,
	`direction`	VARCHAR(10)	NOT NULL,
	`frequency`	VARCHAR(20)	NOT NULL,
	`interval_value`	INT	NOT NULL,
	`average_amount`	BIGINT	NOT NULL,
	`expected_day`	INT	NULL,
	`merchant_name_normalized`	VARCHAR(255)	NULL,
	`pattern_status`	VARCHAR(20)	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `SIMULATION_JOB` (
	`simulation_job_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NULL,
	`requested_by_user_id`	BIGINT	NULL,
	`job_type`	VARCHAR(30)	NOT NULL	COMMENT 'BASELINE / SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST',
	`trigger_type`	VARCHAR(30)	NOT NULL	COMMENT 'USER / SYSTEM / SCHEDULE / EVENT',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED - FR-JOB-002',
	`progress_percent`	INT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL,
	`idempotency_key`	VARCHAR(255)	NULL	COMMENT 'FR-JOB-006 동일 키 요청은 중복 실행하지 않는다',
	`retry_count`	INT	NOT NULL,
	`max_retries`	INT	NOT NULL,
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`requested_at`	TIMESTAMP	NOT NULL,
	`started_at`	TIMESTAMP	NULL,
	`completed_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`current_stage`	VARCHAR(50)	NULL	COMMENT 'STRUCTURING / GENERATING_CANDIDATES / SIMULATING / VALIDATING / RANKING / COMPLETED - FR-JOB-004',
	`generated_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-002 생성 후보 수',
	`evaluated_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-002 평가 후보 수',
	`valid_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-005 제약 통과 후보 수',
	`infeasible_reason`	JSONB	NULL	COMMENT 'FR-OPT-010 충돌 조건과 최소 완화 조건. 프로토타입 후보 카드 '불가' 표시 근거',
	`store_id`	BIGINT	NOT NULL	COMMENT '기획서 §77 매장 단위 Simulation. SIMULATION_RUN 은 이 Job 을 경유해 매장이 결정된다'
);

CREATE TABLE `SEARCH_POLICY` (
	`search_policy_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`fixed_conditions`	JSONB	NULL,
	`searchable_variables`	JSONB	NULL,
	`preferences`	JSONB	NULL,
	`excluded_options`	JSONB	NULL,
	`financial_constraints`	JSONB	NULL,
	`max_candidates`	INT	NOT NULL	COMMENT 'FR-OPT-002 / 기획서 §39 MAX_SIMULATION_CANDIDATES = 100',
	`max_retries`	INT	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL
);

CREATE TABLE `DATA_SOURCE` (
	`data_source_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`source_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_ACCOUNT / POS / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / MANUAL',
	`connection_status`	VARCHAR(20)	NOT NULL	COMMENT 'CONNECTING / CONNECTED / PARTIAL / FAILED / DISCONNECTED - 요구사항 §9.1',
	`collection_start_at`	TIMESTAMP	NULL,
	`collection_end_at`	TIMESTAMP	NULL,
	`last_success_at`	TIMESTAMP	NULL,
	`last_error_code`	VARCHAR(100)	NULL,
	`last_error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`provider`	VARCHAR(50)	NULL	COMMENT 'TOSS_PLACE / SSAFY_FINANCE / CARD_SETTLEMENT_FILE / DELIVERY_SETTLEMENT_FILE / MOCK',
	`external_merchant_id`	VARCHAR(255)	NULL	COMMENT 'Toss Place merchantId. 앱이 설치된 매장에서만 해당 앱 키로 API 접근이 가능하고 설치 Webhook 이 이 값을 내려준다. 주문·결제·상품 데이터도 이 값 기준으로 내부 store_id 를 찾는다. UNIQUE(provider, external_merchant_id)',
	`credential_ref`	VARCHAR(255)	NULL	COMMENT '자격증명 저장소 참조 키만 보관. 토스 Access Key/Secret Key, SSAFY 금융망 API Key 원문은 저장하지 않는다 (NFR-008)',
	`token_expires_at`	TIMESTAMP	NULL	COMMENT '아키텍처 'External Access Token Cache · 만료형 Token 사용 시'',
	`is_mock`	BOOLEAN	NOT NULL	COMMENT 'FR-DATA-015 Mock Adapter 여부',
	`external_merchant_name`	VARCHAR(100)	NULL	COMMENT 'Provider 가 알려준 가맹점명. 토스 Merchant API 의 name / displayName',
	`external_business_number`	VARCHAR(20)	NULL	COMMENT 'Provider 가 알려준 사업자번호. BUSINESS.business_registration_number(우리가 검증한 값)와 의미가 다르다. 운영 전환 시 두 값을 비교해 매칭 검증한다',
	`connected_at`	TIMESTAMP	NULL	COMMENT '연결 완료 시각',
	`disconnected_at`	TIMESTAMP	NULL	COMMENT 'FR-DATA-016 연결 해제 시각',
	`store_id`	BIGINT	NULL	COMMENT 'POS 연결은 매장 단위. 사업용 계좌 연결은 사업자 공용이면 NULL'
);

CREATE TABLE `SIMULATION_RESULT` (
	`simulation_result_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`first_cash_gap_at`	TIMESTAMP	NULL	COMMENT 'BR-005 예상 종료 잔액이 0원 미만인 첫 시점',
	`first_reserve_breach_at`	TIMESTAMP	NULL	COMMENT 'BR-006 최소 유지 잔액 위반은 Cash Gap 과 별도 상태 (FR-RES-014)',
	`minimum_balance`	BIGINT	NOT NULL	COMMENT 'FR-SIM-007 전체 기간 최소 종료 잔액',
	`minimum_balance_at`	TIMESTAMP	NULL,
	`maximum_shortfall`	BIGINT	NOT NULL	COMMENT 'FR-SIM-008 최저 잔액이 음수면 절댓값, 아니면 0',
	`safety_margin`	BIGINT	NOT NULL	COMMENT 'BR-007 최저 예상 잔액 - 최소 유지 잔액',
	`cash_gap_recovery_at`	TIMESTAMP	NULL	COMMENT 'FR-SIM-010 0원 이상 회복 시점',
	`ending_balance`	BIGINT	NOT NULL,
	`cause_contributions`	JSONB	NULL	COMMENT 'FR-SIM-012 카드·요인별 결과 기여도 (WHY)',
	`assumption_snapshot`	JSONB	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`reserve_recovery_at`	TIMESTAMP	NULL	COMMENT 'FR-SIM-010 최소 유지 잔액 이상 회복 시점 (cash_gap_recovery_at 과 별개, FR-RES-014)',
	`comparison_metrics`	JSONB	NULL	COMMENT 'FR-SIM-011 추가 금융비용 / 신규 부채 / 일정 지연 / 계획 변경량',
	`source_synced_at`	TIMESTAMP	NULL	COMMENT '기획서 §61② 데이터 Freshness. 프로토타입 '사업계좌 · 14:03 기준'',
	`risk_verdict`	VARCHAR(20)	NOT NULL	COMMENT 'SAFE / WARNING / RISK - 기획서 §74 판정 변화가 알림 트리거. FR-RES-013'
);

CREATE TABLE `ANOMALY_DETECTION` (
	`anomaly_detection_id`	BIGINT	NOT NULL,
	`alert_type`	VARCHAR(50)	NOT NULL,
	`severity`	VARCHAR(20)	NOT NULL	COMMENT 'INFO / WARNING / CRITICAL',
	`detector_version`	VARCHAR(20)	NOT NULL	COMMENT '재현성. 프로토타입 '같은 조건이면 언제든 같은 결과가 나와요'',
	`baseline_value`	BIGINT	NULL	COMMENT '프로토타입 '기준 평균 145만원'',
	`current_value`	BIGINT	NULL	COMMENT '프로토타입 '이번 월요일 112만원'',
	`change_rate`	DECIMAL(10,6)	NULL	COMMENT '프로토타입 '변화율 -22.8%'',
	`threshold_applied`	DECIMAL(10,6)	NULL	COMMENT '판정에 사용한 임계값',
	`sample_count`	INT	NULL	COMMENT '프로토타입 '최소 표본 3회'',
	`baseline_window`	VARCHAR(30)	NULL	COMMENT '프로토타입 '기준 구간 최근 4주 동일 요일'',
	`evidence`	JSONB	NULL	COMMENT '근거 거래 목록 / 제외된 영업일 등',
	`detected_at`	TIMESTAMP	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`anomaly_detection_policy_id`	BIGINT	NULL,
	`twin_version_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '기획서 §77 Store - Anomaly / Notification'
);

CREATE TABLE `ANOMALY_DETECTION_POLICY` (
	`anomaly_detection_policy_id`	BIGINT	NOT NULL,
	`alert_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_DROP / MATERIAL_COST_RATIO_SPIKE / SETTLEMENT_AMOUNT_MISMATCH / SETTLEMENT_DELAY / RECURRING_COST_CHANGED / SCENARIO_SAFETY_MARGIN_DROPPED / SCENARIO_NEW_CASH_GAP',
	`detector_version`	VARCHAR(20)	NOT NULL	COMMENT '기획서 §24 detectorVersion',
	`baseline_window`	VARCHAR(30)	NULL	COMMENT '기획서 §24 baselineWindow. 예 RECENT_4W_SAME_WEEKDAY',
	`minimum_samples`	INT	NOT NULL	COMMENT '기획서 §24 minimumSamples',
	`warning_threshold`	DECIMAL(10,6)	NULL	COMMENT '기획서 §24 warningThreshold',
	`high_threshold`	DECIMAL(10,6)	NULL	COMMENT '기획서 §24 highThreshold',
	`threshold_unit`	VARCHAR(20)	NOT NULL	COMMENT 'PERCENT / PERCENT_POINT / DAY / AMOUNT - 지표마다 단위가 다르다',
	`exception_rule`	JSONB	NULL	COMMENT '기획서 §24 exceptionRule. 예 휴무일·공휴일·비정상 영업일 제외',
	`cooldown_hours`	INT	NOT NULL	COMMENT '기획서 §51 같은 이상 반복 시 Cooldown',
	`is_user_edited`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-008 사용자 편집 여부',
	`is_enabled`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT 'NULL 이면 사업자 기본 정책, store_id 가 있으면 매장별 오버라이드'
);

CREATE TABLE `SCENARIO_VERSION` (
	`scenario_version_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NOT NULL,
	`base_twin_version_id`	BIGINT	NOT NULL,
	`version_no`	BIGINT	NOT NULL,
	`operation_mode`	VARCHAR(30)	NULL	COMMENT 'SAFETY / BALANCED / GROWTH / CUSTOM - FR-SCN-018 운영 유형. 프로토타입 안정형 / 균형형 / 성장형',
	`created_at`	TIMESTAMP	NOT NULL,
	`created_by_user_id`	BIGINT	NOT NULL
);

CREATE TABLE `OUTBOX_EVENT` (
	`event_id`	VARCHAR(100)	NOT NULL,
	`producer_service`	VARCHAR(50)	NOT NULL,
	`aggregate_type`	VARCHAR(50)	NOT NULL	COMMENT 'BUSINESS / FINANCIAL_TWIN / SCENARIO / CASH_FLOW_EVENT - 물리 FK 없는 논리 참조',
	`aggregate_id`	VARCHAR(100)	NOT NULL,
	`event_type`	VARCHAR(100)	NOT NULL	COMMENT 'FINANCIAL_TWIN_UPDATED / ANOMALY_DETECTED / SCENARIO_RISK_CHANGED / TRANSACTION_CLASSIFICATION_CORRECTED / SIMULATION_JOB_REQUESTED - 기획서 §54 / 아키텍처 v41',
	`payload`	JSONB	NOT NULL	COMMENT '기획서 §61⑤ 계좌번호·Raw Transaction 을 싣지 않는다. 식별자 중심 최소 Payload',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'PENDING / PUBLISHED / FAILED',
	`occurred_at`	TIMESTAMP	NOT NULL,
	`published_at`	TIMESTAMP	NULL,
	`retry_count`	INT	NOT NULL,
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`partition_key`	VARCHAR(100)	NOT NULL	COMMENT '아키텍처 v41 businessId 기준 Kafka 순서 보장. aggregate_id 가 항상 business_id 는 아니므로 분리',
	`event_schema_version`	VARCHAR(20)	NOT NULL	COMMENT '이벤트 포맷 변경 대응'
);

CREATE TABLE `POS_DAILY_SALES` (
	`pos_daily_sales_id`	BIGINT	NOT NULL,
	`sales_date`	DATE	NOT NULL	COMMENT 'UNIQUE(business_id, sales_date, payment_method)',
	`day_of_week`	VARCHAR(10)	NOT NULL	COMMENT '기획서 §31 Baseline - 최근 4~8주 동일 요일 매출 조회용',
	`is_business_day`	BOOLEAN	NOT NULL	COMMENT '휴무일/비정상 영업일 제외 (기획서 §24)',
	`payment_method`	VARCHAR(30)	NOT NULL	COMMENT 'CARD / CASH / EASY_PAY / DELIVERY',
	`gross_sales_amount`	BIGINT	NOT NULL,
	`cancel_amount`	BIGINT	NOT NULL	COMMENT 'FR-DATA-006 취소',
	`refund_amount`	BIGINT	NOT NULL	COMMENT 'FR-DATA-006 환불',
	`net_sales_amount`	BIGINT	NOT NULL,
	`order_count`	INT	NOT NULL	COMMENT 'FR-DATA-006 주문 수',
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`source_record_id`	BIGINT	NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '매장별 매출. UNIQUE(store_id, sales_date, payment_method)'
);

CREATE TABLE `RECURRING_PATTERN` (
	`recurring_pattern_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`category`	VARCHAR(50)	NULL,
	`direction`	VARCHAR(10)	NOT NULL	COMMENT 'IN / OUT',
	`frequency`	VARCHAR(20)	NOT NULL	COMMENT 'DAILY / WEEKLY / MONTHLY / BUSINESS_DAY',
	`interval_value`	INT	NOT NULL,
	`average_amount`	BIGINT	NOT NULL,
	`expected_day`	INT	NULL,
	`merchant_name_normalized`	VARCHAR(255)	NULL,
	`pattern_status`	VARCHAR(20)	NOT NULL	COMMENT 'DETECTED / CONFIRMED / MODIFIED / EXCLUDED - 요구사항 §9.1. FR-NORM-006 사용자 확인·수정·제외',
	`confidence`	DECIMAL(5,4)	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '매장별 반복 패턴. 사업자 공용 고정비는 NULL'
);

CREATE TABLE `STORE` (
	`store_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL	COMMENT '기획서 §77 강남점 / 성수점 / 잠실점',
	`address`	VARCHAR(255)	NULL	COMMENT '프로토타입 '서울특별시 강남구 테헤란로 123'. BUSINESS 에서 이 컬럼으로 이동',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'PREPARING / ACTIVE / CLOSED',
	`is_primary`	BOOLEAN	NOT NULL	COMMENT '기획서 §77 '최초 회원가입 시 대표 매장 1개를 먼저 등록'. 매장 전환 UX 의 기본 선택 매장. UNIQUE(business_id) WHERE is_primary',
	`opened_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`business_id`	BIGINT	NOT NULL
);

CREATE TABLE `POS_LINK_SESSION` (
	`pos_link_session_id`	BIGINT	NOT NULL,
	`provider`	VARCHAR(30)	NOT NULL	COMMENT 'TOSS_PLACE',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'WAITING / MATCHED / COMPLETED / EXPIRED / CANCELLED',
	`link_code`	VARCHAR(50)	NULL	COMMENT '사장님이 POS 단말에 입력하는 서비스 코드',
	`matched_merchant_id`	VARCHAR(100)	NULL	COMMENT '설치 Webhook 으로 받은 Toss merchantId',
	`installation_event_id`	VARCHAR(100)	NULL	COMMENT 'app.installation.created.v1 의 eventId. 멱등 처리는 PROCESSED_EVENT 담당',
	`failure_reason`	VARCHAR(500)	NULL	COMMENT '매칭 실패·만료 사유. 예 다른 STORE 에 이미 연결된 merchantId',
	`expires_at`	TIMESTAMP	NULL,
	`completed_at`	TIMESTAMP	NULL,
	`created_at`	TIMESTAMP	NOT NULL,
	`updated_at`	TIMESTAMP	NOT NULL,
	`store_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NULL,
	`requested_by_user_id`	BIGINT	NULL
);

ALTER TABLE `AI_STRUCTURING_SESSION` ADD CONSTRAINT `PK_AI_STRUCTURING_SESSION` PRIMARY KEY (
	`ai_structuring_session_id`
);

ALTER TABLE `SIMULATION_TIMELINE` ADD CONSTRAINT `PK_SIMULATION_TIMELINE` PRIMARY KEY (
	`simulation_timeline_id`
);

ALTER TABLE `RECURRING_PATTERN_EVENT` ADD CONSTRAINT `PK_RECURRING_PATTERN_EVENT` PRIMARY KEY (
	`recurring_pattern_event_id`
);

ALTER TABLE `FINANCIAL_ACCOUNT` ADD CONSTRAINT `PK_FINANCIAL_ACCOUNT` PRIMARY KEY (
	`financial_account_id`
);

ALTER TABLE `SOCIAL_ACCOUNT` ADD CONSTRAINT `PK_SOCIAL_ACCOUNT` PRIMARY KEY (
	`social_account_id`
);

ALTER TABLE `LOAN_ACCOUNT` ADD CONSTRAINT `PK_LOAN_ACCOUNT` PRIMARY KEY (
	`loan_account_id`
);

ALTER TABLE `SETTLEMENT_MATCH` ADD CONSTRAINT `PK_SETTLEMENT_MATCH` PRIMARY KEY (
	`settlement_match_id`
);

ALTER TABLE `IMPORT_FILE` ADD CONSTRAINT `PK_IMPORT_FILE` PRIMARY KEY (
	`import_file_id`
);

ALTER TABLE `CLASSIFICATION_RULE` ADD CONSTRAINT `PK_CLASSIFICATION_RULE` PRIMARY KEY (
	`classification_rule_id`
);

ALTER TABLE `PROCESSED_EVENT` ADD CONSTRAINT `PK_PROCESSED_EVENT` PRIMARY KEY (
	`event_id`,
	`processor`,
	`processor_version`
);

ALTER TABLE `BUSINESS_MEMBER` ADD CONSTRAINT `PK_BUSINESS_MEMBER` PRIMARY KEY (
	`business_member_id`
);

ALTER TABLE `SCENARIO` ADD CONSTRAINT `PK_SCENARIO` PRIMARY KEY (
	`scenario_id`
);

ALTER TABLE `USER_IDENTITY` ADD CONSTRAINT `PK_USER_IDENTITY` PRIMARY KEY (
	`identity_id`
);

ALTER TABLE `AUDIT_LOG` ADD CONSTRAINT `PK_AUDIT_LOG` PRIMARY KEY (
	`audit_log_id`
);

ALTER TABLE `SYNC_JOB` ADD CONSTRAINT `PK_SYNC_JOB` PRIMARY KEY (
	`sync_job_id`
);

ALTER TABLE `FINANCIAL_TWIN` ADD CONSTRAINT `PK_FINANCIAL_TWIN` PRIMARY KEY (
	`financial_twin_id`
);

ALTER TABLE `BACKTEST_RUN` ADD CONSTRAINT `PK_BACKTEST_RUN` PRIMARY KEY (
	`backtest_run_id`
);

ALTER TABLE `SCENARIO_ACTION` ADD CONSTRAINT `PK_SCENARIO_ACTION` PRIMARY KEY (
	`scenario_action_id`
);

ALTER TABLE `FINANCIAL_TWIN_VERSION` ADD CONSTRAINT `PK_FINANCIAL_TWIN_VERSION` PRIMARY KEY (
	`twin_version_id`
);

ALTER TABLE `BUSINESS` ADD CONSTRAINT `PK_BUSINESS` PRIMARY KEY (
	`business_id`
);

ALTER TABLE `ALERT` ADD CONSTRAINT `PK_ALERT` PRIMARY KEY (
	`alert_id`
);

ALTER TABLE `SOURCE_RECORD` ADD CONSTRAINT `PK_SOURCE_RECORD` PRIMARY KEY (
	`source_record_id`
);

ALTER TABLE `BACKTEST_TIMELINE` ADD CONSTRAINT `PK_BACKTEST_TIMELINE` PRIMARY KEY (
	`backtest_timeline_id`
);

ALTER TABLE `ALERT_IMPACT` ADD CONSTRAINT `PK_ALERT_IMPACT` PRIMARY KEY (
	`alert_impact_id`
);

ALTER TABLE `APP_USER` ADD CONSTRAINT `PK_APP_USER` PRIMARY KEY (
	`user_id`
);

ALTER TABLE `SETTLEMENT_EXPECTATION` ADD CONSTRAINT `PK_SETTLEMENT_EXPECTATION` PRIMARY KEY (
	`settlement_expectation_id`
);

ALTER TABLE `LOCAL_CREDENTIAL` ADD CONSTRAINT `PK_LOCAL_CREDENTIAL` PRIMARY KEY (
	`local_credential_id`
);

ALTER TABLE `FINANCIAL_TWIN_CASH_FLOW` ADD CONSTRAINT `PK_FINANCIAL_TWIN_CASH_FLOW` PRIMARY KEY (
	`twin_cash_flow_id`
);

ALTER TABLE `CASH_FLOW_EVENT` ADD CONSTRAINT `PK_CASH_FLOW_EVENT` PRIMARY KEY (
	`cash_flow_event_id`
);

ALTER TABLE `NOTIFICATION_PREFERENCE` ADD CONSTRAINT `PK_NOTIFICATION_PREFERENCE` PRIMARY KEY (
	`notification_preference_id`
);

ALTER TABLE `FINANCIAL_TWIN_ASSUMPTION` ADD CONSTRAINT `PK_FINANCIAL_TWIN_ASSUMPTION` PRIMARY KEY (
	`twin_assumption_id`
);

ALTER TABLE `SIMULATION_RUN` ADD CONSTRAINT `PK_SIMULATION_RUN` PRIMARY KEY (
	`simulation_run_id`
);

ALTER TABLE `FINANCIAL_TWIN_PATTERN` ADD CONSTRAINT `PK_FINANCIAL_TWIN_PATTERN` PRIMARY KEY (
	`twin_pattern_id`
);

ALTER TABLE `SIMULATION_JOB` ADD CONSTRAINT `PK_SIMULATION_JOB` PRIMARY KEY (
	`simulation_job_id`
);

ALTER TABLE `SEARCH_POLICY` ADD CONSTRAINT `PK_SEARCH_POLICY` PRIMARY KEY (
	`search_policy_id`
);

ALTER TABLE `DATA_SOURCE` ADD CONSTRAINT `PK_DATA_SOURCE` PRIMARY KEY (
	`data_source_id`
);

ALTER TABLE `SIMULATION_RESULT` ADD CONSTRAINT `PK_SIMULATION_RESULT` PRIMARY KEY (
	`simulation_result_id`
);

ALTER TABLE `ANOMALY_DETECTION` ADD CONSTRAINT `PK_ANOMALY_DETECTION` PRIMARY KEY (
	`anomaly_detection_id`
);

ALTER TABLE `ANOMALY_DETECTION_POLICY` ADD CONSTRAINT `PK_ANOMALY_DETECTION_POLICY` PRIMARY KEY (
	`anomaly_detection_policy_id`
);

ALTER TABLE `SCENARIO_VERSION` ADD CONSTRAINT `PK_SCENARIO_VERSION` PRIMARY KEY (
	`scenario_version_id`
);

ALTER TABLE `OUTBOX_EVENT` ADD CONSTRAINT `PK_OUTBOX_EVENT` PRIMARY KEY (
	`event_id`
);

ALTER TABLE `POS_DAILY_SALES` ADD CONSTRAINT `PK_POS_DAILY_SALES` PRIMARY KEY (
	`pos_daily_sales_id`
);

ALTER TABLE `RECURRING_PATTERN` ADD CONSTRAINT `PK_RECURRING_PATTERN` PRIMARY KEY (
	`recurring_pattern_id`
);

ALTER TABLE `STORE` ADD CONSTRAINT `PK_STORE` PRIMARY KEY (
	`store_id`
);

ALTER TABLE `POS_LINK_SESSION` ADD CONSTRAINT `PK_POS_LINK_SESSION` PRIMARY KEY (
	`pos_link_session_id`
);

