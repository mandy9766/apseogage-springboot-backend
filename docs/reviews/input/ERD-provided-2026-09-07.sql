CREATE TABLE `ALERT` (
	`alert_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`scenario_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SCENARIO',
	`alert_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_DROP / MATERIAL_COST_RATIO_SPIKE / SETTLEMENT_AMOUNT_MISMATCH / SETTLEMENT_DELAY / RECURRING_COST_CHANGED / SCENARIO_SAFETY_MARGIN_DROPPED / SCENARIO_NEW_CASH_GAP / UNKNOWN_TRANSACTION - FR-ALERT-003',
	`severity`	VARCHAR(20)	NOT NULL	COMMENT 'INFO / WARNING / CRITICAL - FR-ALERT-004 / FR-ALERT-011 필터링 기준',
	`title`	VARCHAR(200)	NOT NULL,
	`message`	VARCHAR(1000)	NOT NULL,
	`source_event_id`	VARCHAR(100)	NULL	COMMENT 'OUTBOX_EVENT.event_id 를 trace id 로만 사용. 물리 FK 없음',
	`is_read`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-004 읽음 상태',
	`read_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`previous_value`	JSONB	NULL	COMMENT 'FR-ALERT-002 변화 전 값',
	`current_value`	JSONB	NULL	COMMENT 'FR-ALERT-002 변화 후 값',
	`dedup_key`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(business_id, dedup_key) - FR-ALERT-005 / BR-019 중복 알림 억제',
	`target_type`	VARCHAR(50)	NULL	COMMENT 'FR-ALERT-006 연결 대상 종류. 다형 참조이므로 물리 FK 없음',
	`target_id`	VARCHAR(100)	NULL	COMMENT 'FR-ALERT-006 연결 대상 ID',
	`anomaly_detection_id`	BIGINT	NULL	COMMENT '논리 FK -> financial.ANOMALY_DETECTION',
	`ai_explanation`	VARCHAR(1000)	NULL	COMMENT '프로토타입 AI 도우미의 설명. 숫자 판정(ANOMALY_DETECTION)과 분리해 보관',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (alt_ULID). 내부 PK 는 노출하지 않는다',
	`threshold_applied`	DECIMAL(10, 6)	NULL	COMMENT 'FR-ALERT-002 알림 생성에 적용한 임계값. FR-ALERT-010 운영 설정 기본값 또는 사용자 편집값'
);

CREATE TABLE `AI_CONVERSATION` (
	`ai_conversation_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS. BR-033 현재 선택 사업장의 데이터만 사용한다',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE',
	`user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`scenario_id`	BIGINT	NULL	COMMENT 'FR-AI-016 저장 계획에 관한 질문이면 연결한다',
	`scenario_version_id`	BIGINT	NULL,
	`twin_version_id`	BIGINT	NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. FR-AI-014 답변에 사용한 Twin 버전',
	`question`	VARCHAR(1000)	NOT NULL	COMMENT 'FR-AI-016 사용자 질문',
	`answer`	VARCHAR(1000)	NULL	COMMENT 'FR-AI-016 답변. BR-044 조회·설명 전용이며 카드 자연어 생성 기능이 아니다',
	`used_tools`	JSONB	NULL	COMMENT 'FR-AI-016 사용한 조회 Tool. FR-AI-019 마스킹·집계·최소 필드만 반환한다',
	`interpretation_limits`	VARCHAR(1000)	NULL	COMMENT 'FR-AI-018 해석 한계',
	`follow_up_questions`	JSONB	NULL	COMMENT 'FR-AI-018 후속 질문',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED',
	`request_id`	VARCHAR(100)	NULL	COMMENT 'NFR-024 / FR-AI-015 요청 ID',
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (aiq_ULID). v1.5_260907 신규'
);

CREATE TABLE `STORE` (
	`store_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL	COMMENT '기획서 §77 강남점 / 성수점 / 잠실점',
	`address`	VARCHAR(255)	NULL	COMMENT '프로토타입 서울특별시 강남구 테헤란로 123. BUSINESS 에서 이 컬럼으로 이동',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'PREPARING / ACTIVE / CLOSED',
	`is_primary`	BOOLEAN	NOT NULL	COMMENT '기획서 §77 최초 회원가입 시 대표 매장 1개를 먼저 등록. 매장 전환 UX 의 기본 선택 매장. UNIQUE(business_id) WHERE is_primary',
	`opened_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (str_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `ALERT_IMPACT` (
	`alert_impact_id`	BIGINT	NOT NULL,
	`impact_type`	VARCHAR(30)	NOT NULL	COMMENT 'NEW_CASH_GAP / SAFETY_MARGIN_DROP / RESERVE_BREACH / VERDICT_CHANGED',
	`previous_verdict`	VARCHAR(20)	NULL	COMMENT 'SAFE / WARNING / RISK',
	`current_verdict`	VARCHAR(20)	NULL	COMMENT '기획서 §74 SAFE -> WARNING / RISK. FR-RES-013 판정 변화',
	`previous_value`	BIGINT	NULL	COMMENT '예 기존 안전마진 +500만원',
	`current_value`	BIGINT	NULL	COMMENT '예 새 안전마진 -300만원',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`alert_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SCENARIO',
	`simulation_run_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SIMULATION_RUN'
);

CREATE TABLE `FINANCIAL_TWIN` (
	`financial_twin_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. 기획서 §77 Store 1:1 Financial Twin. UNIQUE(store_id) - v1.5 §7.1'
);

CREATE TABLE `DATA_SOURCE` (
	`data_source_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`source_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_ACCOUNT / POS / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / MANUAL',
	`connection_status`	VARCHAR(20)	NOT NULL	COMMENT 'CONNECTING / CONNECTED / PARTIAL / FAILED / DISCONNECTED - 요구사항 §9.1',
	`collection_start_at`	TIMESTAMPTZ	NULL,
	`collection_end_at`	TIMESTAMPTZ	NULL,
	`last_success_at`	TIMESTAMPTZ	NULL,
	`last_error_code`	VARCHAR(100)	NULL,
	`last_error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`provider`	VARCHAR(50)	NULL	COMMENT 'TOSS_PLACE / SSAFY_FINANCE / CARD_SETTLEMENT_FILE / DELIVERY_SETTLEMENT_FILE / MOCK',
	`external_merchant_id`	VARCHAR(255)	NULL	COMMENT 'Toss Place merchantId. 설치 Webhook 이 이 값을 내려주고, 주문·결제·상품 데이터도 이 값 기준으로 내부 store_id 를 찾는다. UNIQUE(provider, external_merchant_id)',
	`credential_ref`	VARCHAR(255)	NULL	COMMENT '자격증명 저장소 참조 키만 보관. 원문은 저장하지 않는다 (NFR-008). 상세 이력은 EXTERNAL_CREDENTIAL 에서 관리한다',
	`token_expires_at`	TIMESTAMPTZ	NULL	COMMENT '아키텍처 External Access Token Cache. 만료형 Token 사용 시 (NFR-031)',
	`is_mock`	BOOLEAN	NOT NULL	COMMENT 'FR-DATA-015 Mock Adapter 여부',
	`external_merchant_name`	VARCHAR(100)	NULL	COMMENT 'Provider 가 알려준 가맹점명. 토스 Merchant API 의 name / displayName',
	`external_business_number`	VARCHAR(20)	NULL	COMMENT 'Provider 가 알려준 사업자번호. BUSINESS.business_registration_number(우리가 검증한 값)와 의미가 다르다',
	`connected_at`	TIMESTAMPTZ	NULL	COMMENT '연결 완료 시각',
	`disconnected_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-DATA-016 연결 해제 시각',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. POS 연결은 매장 단위. 사업용 계좌 연결은 사업자 공용이면 NULL',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (ds_ULID). 내부 PK 는 노출하지 않는다',
	`seed_version`	VARCHAR(50)	NULL	COMMENT 'FR-DATA-022 Seed 데이터 버전. 같은 Seed 버전과 엔진 버전이면 동일한 시연 결과를 재현한다. 요구사항 §9 DataSource',
	`provides_item_level_sales`	BOOLEAN	NOT NULL	COMMENT 'FR-DATA-007 상품명·수량·상품별 매출 제공 여부. 연결 화면에 표시한다'
);

CREATE TABLE `FINANCIAL_TWIN_VERSION` (
	`twin_version_id`	BIGINT	NOT NULL,
	`financial_twin_id`	BIGINT	NOT NULL,
	`version_no`	BIGINT	NOT NULL	COMMENT 'FR-TWIN-003 / FR-TWIN-004 신규 데이터·사용자 수정 시 새 버전',
	`as_of_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-TWIN-003 Twin 생성 기준 시점',
	`data_start_at`	TIMESTAMPTZ	NULL,
	`data_end_at`	TIMESTAMPTZ	NULL,
	`current_cash_balance`	BIGINT	NOT NULL	COMMENT 'FR-DATA-019 복수 현금성 계좌 합산 잔액. BR-031 부채와 상계하지 않는다',
	`debt_balance`	BIGINT	NULL	COMMENT 'FR-DATA-020 / BR-031 부채 계정 합계. 현금과 상계하지 않고 별도로 보관한다',
	`confidence_level`	VARCHAR(20)	NULL	COMMENT 'HIGH / MEDIUM / LOW - FR-TWIN-008 3개월 미만 자료에서 확정 표현 금지',
	`data_coverage_days`	INT	NULL	COMMENT 'FR-TWIN-008 부족 범위 표시',
	`generation_reason`	VARCHAR(30)	NOT NULL	COMMENT 'INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / USER_CORRECTION / ASSUMPTION_CHANGE',
	`source_synced_at`	TIMESTAMPTZ	NULL,
	`snapshot_hash`	VARCHAR(255)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`unclassified_transaction_count`	INT	NOT NULL	COMMENT '기획서 §61③',
	`unmatched_settlement_count`	INT	NOT NULL	COMMENT '기획서 §61③',
	`material_change_triggers`	JSONB	NULL	COMMENT '기획서 §72 판정 근거. AI가 판단하지 않고 설명 가능한 Rule로 판정',
	`material_change_detector_version`	VARCHAR(20)	NULL	COMMENT '기획서 §72 판정 재현용',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (snp_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `ACCOUNT_VERIFICATION` (
	`account_verification_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 사업자 공용 계좌면 NULL',
	`data_source_id`	BIGINT	NOT NULL,
	`financial_account_id`	BIGINT	NULL	COMMENT '인증 성공 후 활성화된 계좌. 인증 진행 중에는 NULL (FR-DATA-024)',
	`bank_code`	VARCHAR(50)	NULL,
	`account_number_masked`	VARCHAR(100)	NOT NULL	COMMENT 'NFR-006 계좌번호는 마스킹해 저장·표시한다',
	`verification_method`	VARCHAR(30)	NOT NULL	COMMENT 'ONE_WON / OPEN_BANKING / PROVIDER_CONSENT - FR-DATA-024 제공자가 지원하는 소유 확인 절차',
	`verification_status`	VARCHAR(20)	NOT NULL	COMMENT 'PENDING / VERIFIED / FAILED / EXPIRED - 인증 성공 전에는 계좌를 활성화하지 않는다',
	`verification_code_hash`	VARCHAR(255)	NULL	COMMENT '1원 입금 표기 코드의 단방향 Hash. 원문은 저장하지 않는다 (NFR-008)',
	`provider_reference`	VARCHAR(255)	NULL	COMMENT '요구사항 §9 AccountVerification 제공자 참조값',
	`attempt_count`	INT	NOT NULL	COMMENT 'FR-DATA-024 시도 횟수. 오류·예외 처리 - 1원 인증 실패 시 시도 횟수 제한',
	`max_attempts`	INT	NOT NULL,
	`requested_at`	TIMESTAMPTZ	NOT NULL,
	`expires_at`	TIMESTAMPTZ	NULL	COMMENT '인증 만료 시각. 만료 시 재인증을 안내한다',
	`verified_at`	TIMESTAMPTZ	NULL	COMMENT '소유 확인 완료 시각',
	`failure_reason`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (av_ULID). v1.5_260907 신규'
);

CREATE TABLE `PASSWORD_RESET_TOKEN` (
	`password_reset_token_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`token_hash`	VARCHAR(255)	NOT NULL	COMMENT 'NFR-008 토큰 원문은 저장·로그하지 않고 단방향 Hash 만 보관한다. UNIQUE(token_hash)',
	`expires_at`	TIMESTAMPTZ	NOT NULL	COMMENT '만료 시각. FR-AUTH-012 발급 후 30분에 만료된다',
	`used_at`	TIMESTAMPTZ	NULL	COMMENT '사용 완료 시각. 1회용',
	`revoked_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-AUTH-012 재발급 시 이전 토큰은 사용할 수 없다. 비밀번호 변경·로그아웃 등으로 폐기된 시각',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (prt_ULID). v1.5 §8 신규'
);

CREATE TABLE `POS_LINK_SESSION` (
	`pos_link_session_id`	BIGINT	NOT NULL,
	`provider`	VARCHAR(30)	NOT NULL	COMMENT 'TOSS_PLACE',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'WAITING / MATCHED / COMPLETED / EXPIRED / CANCELLED',
	`link_code`	VARCHAR(50)	NULL	COMMENT 'FR-DATA-023 사장님이 POS 단말에 입력하는 서비스 코드',
	`matched_merchant_id`	VARCHAR(100)	NULL	COMMENT '설치 Webhook 으로 받은 Toss merchantId',
	`installation_event_id`	VARCHAR(100)	NULL	COMMENT 'app.installation.created.v1 의 eventId. 멱등 처리는 PROCESSED_EVENT 담당',
	`failure_reason`	VARCHAR(500)	NULL	COMMENT '매칭 실패·만료 사유. 예 다른 STORE 에 이미 연결된 merchantId',
	`expires_at`	TIMESTAMPTZ	NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE',
	`data_source_id`	BIGINT	NULL,
	`requested_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (pls_ULID). v1.5 §6 최소 적용 대상으로 추가'
);

CREATE TABLE `SYNC_JOB` (
	`sync_job_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`data_source_id`	BIGINT	NOT NULL,
	`job_type`	VARCHAR(30)	NOT NULL	COMMENT 'INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT - 기획서 §19 Spring Batch Job',
	`trigger_type`	VARCHAR(30)	NOT NULL	COMMENT 'USER / SYSTEM / SCHEDULE',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED - FR-JOB-002',
	`progress_percent`	INT	NOT NULL,
	`range_start_at`	TIMESTAMPTZ	NULL	COMMENT '기획서 §17 Watermark + Overlap Window. 마지막 성공 시각보다 앞으로 당겨 조회한다',
	`range_end_at`	TIMESTAMPTZ	NULL,
	`processed_count`	BIGINT	NOT NULL,
	`created_count`	BIGINT	NOT NULL,
	`duplicate_count`	BIGINT	NOT NULL	COMMENT 'NFR-003 Overlap 구간의 중복은 멱등 적재로 제거된다',
	`failed_count`	BIGINT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL,
	`idempotency_key`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(idempotency_key) - FR-JOB-006',
	`retry_count`	INT	NOT NULL,
	`max_retries`	INT	NOT NULL,
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`requested_at`	TIMESTAMPTZ	NOT NULL,
	`started_at`	TIMESTAMPTZ	NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 사업자 공용이면 NULL. business_id 는 권한 경계, store_id 는 분석 단위',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (job_ULID). 내부 PK 는 노출하지 않는다',
	`current_stage`	VARCHAR(50)	NULL	COMMENT 'POS_FETCH / ACCOUNT_FETCH / SETTLEMENT_RECONCILE / CLASSIFY / PATTERN_DETECT / COMPLETED - FR-JOB-009 Initial Sync 단계 구분',
	`stage_progress`	JSONB	NULL	COMMENT 'FR-JOB-009 단계별 처리 건수·완료·실패. 일부 실패 시 성공 데이터와 실패 범위를 구분한다'
);

CREATE TABLE `AI_CFO_RUN` (
	`ai_cfo_run_id`	BIGINT	NOT NULL,
	`simulation_job_id`	BIGINT	NULL,
	`scenario_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. FR-AI-014 설명에 사용한 Twin 버전',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED',
	`feasible`	BOOLEAN	NOT NULL	COMMENT 'FR-AI-009 / BR-014 유효 대안이 없으면 임의 Plan 을 만들지 않는다',
	`selected_variables`	JSONB	NULL	COMMENT '탐색에 사용한 변수',
	`excluded_variables`	JSONB	NULL	COMMENT '사용자가 제외한 변수',
	`conflicts`	JSONB	NULL	COMMENT '제약 충돌 내역',
	`explanation`	VARCHAR(1000)	NULL	COMMENT 'FR-AI-006 / FR-AI-008 설명 문장. BR-013 금액·날짜는 Engine 결과로 추적 가능해야 한다',
	`assumption_snapshot`	JSONB	NULL	COMMENT 'FR-AI-014 설명에 사용한 가정과 데이터 기준 시점',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (aicfo_ULID). v1.5 §4.3 신규',
	`request_id`	VARCHAR(100)	NULL	COMMENT 'NFR-024 / FR-AI-015 요청 ID 로 단계별 상태·지연·오류를 추적한다',
	`current_stage`	VARCHAR(30)	NULL	COMMENT 'IMPACT_SUMMARY / TOOL_VERIFY / EXPLAIN / COMPLETED - FR-AI-015 영향 요약·Tool 결과 검증·결과 설명 단계를 각각 추적한다'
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
	`occurred_at`	TIMESTAMPTZ	NULL,
	`expected_at`	TIMESTAMPTZ	NULL,
	`affects_cash_balance`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `SIMULATION_SUGGESTION` (
	`simulation_suggestion_id`	BIGINT	NOT NULL,
	`simulation_result_id`	BIGINT	NOT NULL,
	`scenario_card_id`	BIGINT	NULL	COMMENT '개선 대상 카드. 카드와 무관한 제안이면 NULL',
	`suggestion_type`	VARCHAR(30)	NOT NULL	COMMENT 'MOVE_CARD / CHANGE_PAYMENT / REMOVE_CARD',
	`current_config`	JSONB	NULL	COMMENT '현재 배치·설정',
	`suggested_config`	JSONB	NULL	COMMENT '제안 배치·설정. 사용자가 버튼을 누르면 이 값으로 편집기에 적용한다',
	`projected_minimum_balance`	BIGINT	NULL	COMMENT '제안 적용 시 예상 최저 잔액. Engine 계산값만 저장한다 (FR-SIM-014)',
	`improvement_amount`	BIGINT	NULL	COMMENT '현재 대비 최저 잔액 개선폭',
	`reason`	VARCHAR(500)	NULL	COMMENT 'FR-AI-006 설명. 금액·날짜는 Engine 결과에서만 가져온다 (BR-013)',
	`rank_no`	INT	NULL	COMMENT '개선 효과 순위',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (sug_ULID). v1.5 §3.3 신규',
	`target_field`	VARCHAR(50)	NULL	COMMENT '요구사항 §9 SimulationSuggestion 변경 대상 필드. 예 execution_month / payment_terms',
	`candidate_simulation_result_id`	BIGINT	NULL	COMMENT '논리 FK -> SIMULATION_RESULT. FR-SIM-023 제안은 실제 Engine 으로 재계산한 후보 결과에서 생성한다. 요구사항 §9 후보 결과 ID',
	`safety_margin_change`	BIGINT	NULL	COMMENT '요구사항 §9 SimulationSuggestion 안전마진 변화',
	`constraint_satisfied`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-005 / FR-OPT-006 제약 충족 여부. 위반 후보는 제안으로 노출하지 않는다'
);

CREATE TABLE `RECURRING_PATTERN_EVENT` (
	`recurring_pattern_event_id`	BIGINT	NOT NULL,
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`recurring_pattern_id`	BIGINT	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `SCENARIO_CARD_EFFECT` (
	`card_effect_id`	BIGINT	NOT NULL,
	`scenario_card_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL	COMMENT '효과명. 예 광고비 지출 / 기대 매출 증가',
	`direction`	VARCHAR(10)	NOT NULL	COMMENT 'IN / OUT',
	`effect_type`	VARCHAR(50)	NOT NULL	COMMENT 'ONE_TIME / RECURRING / SALES_RATE / COST_RATE / SHIFT_TIMING / SUSPEND_OPERATION - FR-SCN-010',
	`input_mode`	VARCHAR(20)	NOT NULL	COMMENT 'DIRECT / RANGE - FR-SCN-008 효과별 입력 방식. 요구사항 §9 CardEffect inputMode',
	`value_type`	VARCHAR(20)	NOT NULL	COMMENT 'AMOUNT / RATE / RANGE - FR-SCN-020 DIRECT 입력은 AMOUNT·RATE, 범위 입력은 RANGE. BR-009 잘 모르겠어요·자동 가정은 제공하지 않는다',
	`unit`	VARCHAR(20)	NOT NULL	COMMENT 'AMOUNT / RATE - 요구사항 §9 CardEffect unit. 값의 단위를 입력 방식과 분리해 보관한다',
	`amount`	BIGINT	NULL	COMMENT 'value_type=AMOUNT 일 때 사용. FR-NORM-003 원 단위 정수',
	`rate`	DECIMAL(10, 6)	NULL	COMMENT 'value_type=RATE 일 때 사용. 0.05 = 5퍼센트',
	`minimum_value`	DECIMAL(20, 6)	NULL	COMMENT 'value_type=RANGE 하한. effect_type 이 SALES_RATE·COST_RATE 면 비율, 그 외에는 원 단위 금액',
	`maximum_value`	DECIMAL(20, 6)	NULL	COMMENT 'value_type=RANGE 상한. minimum_value <= maximum_value 를 검증하고 범위 역전은 폼 검증에서 차단한다 (QA-004)',
	`recurrence`	VARCHAR(30)	NULL	COMMENT 'NONE / WEEKLY / MONTHLY - effect_type=RECURRING 일 때 사용',
	`payment_terms`	JSONB	NULL	COMMENT 'FR-SCN-008 결제 방식. 예 일시불 / 할부 개월수 / 선지급 비율',
	`start_offset_month`	INT	NULL	COMMENT 'BR-047 카드 실행월 기준 효과 시작 오프셋(개월). 0 이면 실행 당월. 각 실행 월을 기준으로 상대 적용한다',
	`duration_months`	INT	NULL	COMMENT '효과 지속 개월수. NULL 이면 시뮬레이션 기간 끝까지',
	`display_order`	INT	NOT NULL	COMMENT '편집기·요약 화면 노출 순서',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`effect_source`	VARCHAR(20)	NOT NULL	COMMENT 'PRESET / USER - 요구사항 §9 CardEffect effectSource. BR-042 프리셋·사용자 입력·근거 데이터의 출처를 구분한다',
	`user_confirmed`	BOOLEAN	NOT NULL	COMMENT 'FR-SCN-014 / BR-042 효과 단위 확정 여부. 미확정 효과는 Simulation 입력값으로 사용하지 않는다'
);

CREATE TABLE `OPTIMIZATION_CANDIDATE` (
	`optimization_candidate_id`	BIGINT	NOT NULL,
	`optimization_run_id`	BIGINT	NOT NULL,
	`candidate_no`	INT	NOT NULL	COMMENT 'Run 내 후보 번호',
	`modified_conditions`	JSONB	NULL	COMMENT 'FR-OPT-001 Searchable Variable 로 바꾼 값',
	`simulation_result_id`	BIGINT	NULL	COMMENT 'FR-OPT-004 모든 후보는 Simulation Engine 으로 계산한다. AI 는 금융 숫자를 따로 저장하지 않고 이 결과를 참조한다',
	`constraint_violations`	JSONB	NULL	COMMENT 'FR-OPT-005 / FR-OPT-006 Hard Constraint 위반 사유. 비어 있지 않으면 후보에서 제거된다',
	`score`	DECIMAL(20, 6)	NULL	COMMENT 'FR-OPT-007 Preference 기반 점수',
	`perspective`	VARCHAR(30)	NULL	COMMENT 'STABILITY / SCHEDULE / GROWTH - FR-AI-007 안정성·일정 유지·성장 유지 Rescue Plan 관점. 운영 유형(STABLE/BALANCED/GROWTH)과는 다른 축이다',
	`is_duplicate`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-008 유사 후보 제거 대상. TRUE 면 추천 후보에서 제외한다',
	`selection_reason`	VARCHAR(500)	NULL	COMMENT 'FR-OPT-008 추천 시기·조건과 선택 근거. 사용자가 적용 여부를 결정한다',
	`rank_no`	INT	NULL	COMMENT 'FR-OPT-007 순위',
	`selected`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-008 추천 실행안 1개만 TRUE',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (cand_ULID). v1.5 §4.2 신규'
);

CREATE TABLE `NOTIFICATION_PREFERENCE` (
	`notification_preference_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`auto_reevaluation_enabled`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-007 철회 후 새 알림을 생성하지 않는다. BR-048 ACTIVE 계획만 자동 재평가',
	`in_app_notification_enabled`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-007 인앱 알림 동의',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`push_notification_enabled`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-009 모바일 Push 동의. 동의한 사용자에게만 발송한다 (Medium)'
);

CREATE TABLE `SETTLEMENT_MATCH` (
	`settlement_match_id`	BIGINT	NOT NULL,
	`settlement_expectation_id`	BIGINT	NOT NULL,
	`actual_cash_flow_event_id`	BIGINT	NOT NULL,
	`matched_amount`	BIGINT	NOT NULL,
	`settlement_lag_days`	INT	NULL	COMMENT 'FR-REC-004 정산 시차. FR-REC-007 POS 발생 시점과 계좌 입금 시점의 2~3일 차이를 허용하되 원본 시점은 보존한다',
	`amount_difference`	BIGINT	NULL	COMMENT 'FR-REC-004 정산 차이',
	`confidence`	DECIMAL(5, 4)	NULL,
	`match_method`	VARCHAR(20)	NOT NULL	COMMENT 'AUTO / MANUAL - FR-REC-008 사용자 수동 연결·해제',
	`match_status`	VARCHAR(20)	NOT NULL	COMMENT 'MATCHED / PARTIAL / UNMATCHED / DELAYED / AMOUNT_MISMATCH - FR-REC-005 미대사 표시',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS'
);

CREATE TABLE `SOURCE_RECORD` (
	`source_record_id`	BIGINT	NOT NULL,
	`data_source_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`external_record_id`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(data_source_id, external_record_id)',
	`source_fingerprint`	VARCHAR(255)	NULL	COMMENT '기획서 §20 외부 API 가 안정적인 거래 ID 를 주지 않을 때의 보조 멱등키 Hash. 파일 Import 행 중복 차단용이므로 UNIQUE(data_source_id, source_fingerprint) 를 권장한다 (FR-DATA-011)',
	`record_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_TRANSACTION / POS_SALE / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / USER_INPUT',
	`occurred_at`	TIMESTAMPTZ	NULL,
	`received_at`	TIMESTAMPTZ	NOT NULL,
	`payload_location`	VARCHAR(500)	NULL,
	`payload_hash`	VARCHAR(255)	NULL,
	`record_status`	VARCHAR(30)	NOT NULL	COMMENT 'RECEIVED / NORMALIZED / DUPLICATE / UPDATED / CANCELED / REVERSED / AMOUNT_MISMATCH / FAILED - 기획서 §18 Reconciliation 판정. 임의 삭제하지 않고 보정 이력을 보존한다',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`financial_account_id`	BIGINT	NULL,
	`import_file_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 원본이 특정 매장으로 확정되지 않을 수 있어 NULL 허용'
);

CREATE TABLE `BUSINESS_MEMBER` (
	`business_member_id`	BIGINT	NOT NULL,
	`role`	VARCHAR(20)	NOT NULL	COMMENT 'OWNER / MANAGER / MEMBER - 기획서 §61① businessId 의 Owner/Member 검증',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / REVOKED',
	`granted_at`	TIMESTAMPTZ	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT 'UNIQUE(business_id, user_id) - v1.5 §7.1',
	`user_id`	BIGINT	NOT NULL
);

CREATE TABLE `STORE_PROFILE` (
	`store_profile_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. POS 연결은 매장 단위',
	`data_source_id`	BIGINT	NOT NULL,
	`pos_provider`	VARCHAR(50)	NOT NULL	COMMENT 'TOSS_PLACE - 요구사항 §9 StoreProfile POS 제공자',
	`external_merchant_id`	VARCHAR(255)	NOT NULL	COMMENT 'Toss merchantId. DATA_SOURCE.external_merchant_id 와 같은 값',
	`merchant_name`	VARCHAR(100)	NULL	COMMENT 'FR-DATA-023 사용자가 확인하는 사업장명',
	`business_number_masked`	VARCHAR(20)	NULL	COMMENT 'FR-DATA-023 사업자번호 마스킹값. NFR-006 원문을 저장·표시하지 않는다',
	`representative_name`	VARCHAR(100)	NULL	COMMENT 'FR-DATA-023 대표자',
	`contact_number`	VARCHAR(50)	NULL	COMMENT 'FR-DATA-023 연락처',
	`address`	VARCHAR(255)	NULL	COMMENT 'FR-DATA-023 주소',
	`business_hours`	JSONB	NULL	COMMENT 'FR-DATA-023 영업시간',
	`profile_snapshot`	JSONB	NULL	COMMENT '요구사항 §9 StoreProfile 사업장 정보 Snapshot. 제공자가 준 원본 항목을 그대로 보존한다',
	`fetched_at`	TIMESTAMPTZ	NOT NULL	COMMENT '제공자에서 조회한 시각',
	`user_confirmed_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-DATA-023 사용자가 확인하고 연결을 확정한 시각. 요구사항 §9 사용자 확인 시각',
	`confirmed_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (sp_ULID). v1.5_260907 신규'
);

CREATE TABLE `USER_IDENTITY` (
	`identity_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NOT NULL,
	`identity_type`	VARCHAR(20)	NOT NULL	COMMENT 'CI / DI',
	`identity_hash`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(identity_type, identity_hash) 가 계정 통합 키 (v1.5 §7.1 실제 제약조건으로 구현). 원문은 저장하지 않는다 (NFR-008 / NFR-032)',
	`verified_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`verification_provider`	VARCHAR(30)	NULL	COMMENT 'PORTONE',
	`verification_request_id`	VARCHAR(255)	NULL	COMMENT '본인인증 요청 추적 ID',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (iv_ULID). 내부 PK 는 노출하지 않는다',
	`verification_status`	VARCHAR(20)	NULL	COMMENT 'VERIFIED / FAILED / EXPIRED / CANCELLED - FR-AUTH-007 Client 응답이 아니라 서버 조회 결과가 VERIFIED 인 경우에만 연결 절차를 진행한다',
	`identity_verification_id`	VARCHAR(255)	NULL	COMMENT 'PortOne V2 identityVerificationId. 요구사항 §9 IdentityVerification',
	`expires_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-AUTH-010 본인인증 만료 시각. 만료된 인증으로 계정을 연결하지 않는다'
);

CREATE TABLE `FINANCIAL_TWIN_ASSUMPTION` (
	`twin_assumption_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL,
	`assumption_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_GROWTH / MATERIAL_COST_RATE / SETTLEMENT_LAG / SEASONALITY / MIN_RESERVE / STRESS / TREND / LONG_TERM_REVENUE - FR-TWIN-012 / BR-030 추세·계절성 가정을 결과에서 확인할 수 있어야 한다',
	`value_type`	VARCHAR(20)	NOT NULL	COMMENT 'AMOUNT / RATE / TEXT',
	`amount_value`	BIGINT	NULL,
	`rate_value`	DECIMAL(10, 6)	NULL,
	`text_value`	VARCHAR(255)	NULL,
	`effective_from`	TIMESTAMPTZ	NULL,
	`effective_to`	TIMESTAMPTZ	NULL,
	`assumption_source`	VARCHAR(30)	NOT NULL	COMMENT 'SYSTEM_DEFAULT / USER_APPROVED / USER_INPUT - BR-009 불확실한 매출 효과는 사용자 입력·승인 가정',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`created_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER'
);

CREATE TABLE `OUTBOX_EVENT` (
	`event_id`	UUID	NOT NULL,
	`aggregate_type`	VARCHAR(50)	NOT NULL,
	`aggregate_id`	VARCHAR(100)	NOT NULL,
	`event_type`	VARCHAR(50)	NOT NULL,
	`schema_version`	INT	NOT NULL	DEFAULT 1,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`payload`	JSONB	NOT NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'PENDING / PUBLISHED / FAILED. INDEX(status, occurred_at) WHERE status = PENDING. NFR-017 Producer 책임 분리',
	`occurred_at`	TIMESTAMPTZ	NOT NULL,
	`published_at`	TIMESTAMPTZ	NULL,
	`retry_count`	INT	NOT NULL	DEFAULT 0,
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL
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
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `OPTIMIZATION_RUN` (
	`optimization_run_id`	BIGINT	NOT NULL,
	`simulation_job_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. BR-020 시작 시점 Twin 버전으로 완료한다',
	`search_policy_id`	BIGINT	NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED - FR-JOB-002',
	`engine_version`	VARCHAR(50)	NOT NULL	COMMENT 'FR-SIM-015 / NFR-001 재현성',
	`feasible`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-010 유효 후보가 없으면 FALSE (불가능 상태)',
	`sampling_applied`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-003 탐색공간이 상한을 넘어 안전한 샘플링을 적용했는지. 무제한 탐색이 발생하지 않는다',
	`retry_no`	INT	NOT NULL	COMMENT 'FR-OPT-009 제한 재탐색 실행 횟수',
	`retried_variables`	JSONB	NULL	COMMENT 'FR-OPT-009 재탐색에서 변경한 허용 변수',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (opt_ULID). v1.5 §4.1 신규'
);

CREATE TABLE `CLASSIFICATION_RULE` (
	`classification_rule_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`created_by_user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`rule_type`	VARCHAR(30)	NOT NULL	COMMENT 'MERCHANT / DESCRIPTION / AMOUNT_RANGE',
	`merchant_name_normalized`	VARCHAR(255)	NULL,
	`direction`	VARCHAR(10)	NULL,
	`category`	VARCHAR(50)	NOT NULL,
	`apply_scope`	VARCHAR(20)	NOT NULL	COMMENT 'SINGLE / MERCHANT_ALL - FR-NORM-010 이번 거래만인지 같은 거래처 일치 거래 전체인지',
	`rule_status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / REVERTED / ARCHIVED - FR-NORM-010 되돌리기. 변경 이력은 AUDIT_LOG',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `SEARCH_POLICY` (
	`search_policy_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`fixed_conditions`	JSONB	NULL	COMMENT 'FR-SCN-003 고정 조건',
	`searchable_variables`	JSONB	NULL	COMMENT 'FR-OPT-001 허용된 Searchable Variable',
	`preferences`	JSONB	NULL	COMMENT 'FR-OPT-007 / BR-011 후보 순위에만 영향',
	`excluded_options`	JSONB	NULL	COMMENT 'FR-SCN-003 제외 옵션',
	`financial_constraints`	JSONB	NULL	COMMENT 'FR-OPT-006 부채·날짜·최소 잔액 제약. FR-OPT-011 / BR-012 신규 대출 허용 여부를 포함한다',
	`max_candidates`	INT	NOT NULL	COMMENT 'FR-OPT-002 / 기획서 §39 MAX_SIMULATION_CANDIDATES = 100',
	`max_retries`	INT	NOT NULL	COMMENT 'FR-OPT-009 제한 재탐색 횟수',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`reserve_policy_type`	VARCHAR(20)	NULL	COMMENT 'STABLE / BALANCED / GROWTH / CUSTOM - 요구사항 §9 SearchPolicy reservePolicyType',
	`reserve_floor`	BIGINT	NULL	COMMENT '요구사항 §9 SearchPolicy reserveFloor. 탐색이 지켜야 하는 최소 유지 잔액',
	`reserve_basis`	VARCHAR(500)	NULL	COMMENT '요구사항 §9 SearchPolicy reserveBasis. 산정 근거'
);

CREATE TABLE `DIAGNOSTIC_SNAPSHOT` (
	`diagnostic_snapshot_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. 진단은 매장 단위',
	`twin_version_id`	BIGINT	NOT NULL,
	`snapshot_type`	VARCHAR(30)	NOT NULL	COMMENT 'INITIAL_REPORT / DIAGNOSIS - FR-TWIN-017 Initial Sync 직후 최초 분석 보고서와 이후 내 가게 진단을 구분한다',
	`analysis_start_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-TWIN-017 최근 12개월 분석 기간 시작',
	`analysis_end_at`	TIMESTAMPTZ	NOT NULL,
	`transaction_count`	INT	NULL	COMMENT 'FR-TWIN-017 거래 수',
	`recurring_pattern_count`	INT	NULL	COMMENT 'FR-TWIN-017 반복 패턴 수',
	`unclassified_count`	INT	NULL	COMMENT 'FR-TWIN-017 미분류 건수',
	`actual_cash_in`	BIGINT	NOT NULL	COMMENT 'FR-TWIN-018 이번 달 실제 유입. 전망값과 섞지 않는다',
	`actual_cash_out`	BIGINT	NOT NULL	COMMENT 'FR-TWIN-018 이번 달 실제 유출',
	`actual_net_cash_flow`	BIGINT	NOT NULL	COMMENT 'FR-TWIN-018 이번 달 실제 순현금흐름',
	`monthly_average_cash_in`	BIGINT	NULL	COMMENT 'FR-TWIN-017 월평균 유입',
	`monthly_average_cash_out`	BIGINT	NULL	COMMENT 'FR-TWIN-017 월평균 유출',
	`cost_structure`	JSONB	NULL	COMMENT 'FR-TWIN-017 / FR-TWIN-022 비용 구성',
	`current_cash_balance`	BIGINT	NOT NULL	COMMENT 'FR-TWIN-018 오늘의 현금성 계좌 잔액. BR-031 부채와 상계하지 않는다',
	`remaining_fixed_cost`	BIGINT	NOT NULL	COMMENT 'BR-039 기준 기간 내 남은 고정비',
	`tax_reserve`	BIGINT	NOT NULL	COMMENT 'BR-039 세금 준비금',
	`available_cash`	BIGINT	NOT NULL	COMMENT 'BR-039 지금 사용 가능한 현금 = 현금성 계좌 잔액 - 남은 고정비 - 세금 준비금. 현재 잔액·순현금흐름과 같은 용어로 쓰지 않는다',
	`available_cash_basis`	JSONB	NULL	COMMENT 'FR-TWIN-019 구성 내역·기준 기간·각 값의 출처',
	`forecast_30d`	JSONB	NULL	COMMENT 'FR-TWIN-020 향후 30일 예상 잔액과 주요 예정 유입·유출을 날짜 순서로 보관한다',
	`reserve_first_breach_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-TWIN-020 최소 유지 잔액 최초 위반일',
	`confidence_level`	VARCHAR(20)	NULL	COMMENT 'HIGH / MEDIUM / LOW - FR-TWIN-008 3개월 미만 자료에서 확정 표현 금지',
	`as_of_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-TWIN-018 실제값과 잔액이 같은 기준 시각을 사용한다',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (diag_ULID). v1.5_260907 신규'
);

CREATE TABLE `SCENARIO_VERSION` (
	`scenario_version_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NOT NULL,
	`base_twin_version_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. FR-SIM-018 결과에 Twin 버전을 포함한다',
	`version_no`	BIGINT	NOT NULL	COMMENT 'UNIQUE(scenario_id, version_no) - v1.5 §7.1',
	`operation_mode`	VARCHAR(30)	NULL	COMMENT 'STABLE / BALANCED / GROWTH / CUSTOM - 요구사항 §9.1 운영 유형(안정형 / 균형형 / 성장형). BR-040 최소 유지 잔액 정책일 뿐 예측을 바꾸지 않는다',
	`wizard_step`	VARCHAR(30)	NULL	COMMENT 'CARD_SELECT / MONTH_SELECT / PROFILE_SELECT / CARD_PLACE / RESULT - FR-SCN-026 5단계 진행 상태. 이전 단계로 돌아가도 입력값이 유지된다',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`created_by_user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`reserve_policy_type`	VARCHAR(20)	NULL	COMMENT 'STABLE / BALANCED / GROWTH / CUSTOM - FR-SCN-027 운영 유형별 최소 유지 잔액 정책. BR-040 예측을 보수적·기준·낙관적으로 바꾸지 않는다',
	`reserve_floor_amount`	BIGINT	NULL	COMMENT 'FR-SCN-027 선택한 운영 유형이 산정한 최소 유지 잔액',
	`reserve_basis`	VARCHAR(500)	NULL	COMMENT 'FR-SCN-027 산정 근거. 선택 전 사용자에게 표시한다',
	`effective_reserve_amount`	BIGINT	NULL	COMMENT 'BR-046 reserve_floor_amount 와 BUSINESS.minimum_reserve_balance 중 더 높은 값. 이 실행의 유효 기준',
	`reserve_source`	VARCHAR(20)	NULL	COMMENT 'PROFILE / BUSINESS_SETTING - BR-046 유효 기준이 어느 값에서 왔는지 함께 표시한다'
);

CREATE TABLE `SCENARIO` (
	`scenario_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`created_by_user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`name`	VARCHAR(100)	NOT NULL	COMMENT 'FR-RES-006 사용자가 이름을 지정해 저장',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'DRAFT / SAVED / ACTIVE / ARCHIVED - FR-RES-005. BR-017 매장당 ACTIVE 최대 1개: UNIQUE(store_id) WHERE status = ACTIVE. 조회 INDEX(store_id, status) - v1.5 §2.2 / §7.2',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. 기획서 §77 Store 1:N Scenario',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (scn_ULID). 내부 PK 는 노출하지 않는다',
	`current_version_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SCENARIO_VERSION (순환 참조라 물리 FK 를 걸지 않는다). v1.5 §2.2 현재 편집 중인 버전',
	`source_scenario_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SCENARIO(self). FR-RES-007 복제 원본. 복제본 수정이 원본을 변경하지 않는다',
	`activated_at`	TIMESTAMPTZ	NULL	COMMENT 'v1.5 §2.2 ACTIVE 로 전환한 시각. FR-RES-008',
	`archived_at`	TIMESTAMPTZ	NULL	COMMENT 'v1.5 §2.2 ARCHIVED 로 전환한 시각. FR-RES-016'
);

CREATE TABLE `FINANCIAL_ACCOUNT` (
	`financial_account_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`data_source_id`	BIGINT	NOT NULL,
	`external_account_id`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(data_source_id, external_account_id)',
	`bank_code`	VARCHAR(50)	NULL,
	`bank_name`	VARCHAR(100)	NULL,
	`account_number_masked`	VARCHAR(100)	NULL	COMMENT 'NFR-006 계좌번호는 마스킹해 저장·표시',
	`account_type`	VARCHAR(30)	NULL	COMMENT 'CHECKING / SAVINGS / SETTLEMENT',
	`current_balance`	BIGINT	NOT NULL	COMMENT 'FR-DATA-019 계좌별 원본 잔액. 합산은 FINANCIAL_TWIN_VERSION.current_cash_balance',
	`is_primary`	BOOLEAN	NOT NULL,
	`last_synced_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`account_alias`	VARCHAR(100)	NULL	COMMENT '프로토타입 사업자금 입출금 및 정산 계좌 사용자 별칭',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 매장 전용 계좌면 store_id, 사업자 공용 계좌면 NULL',
	`verification_status`	VARCHAR(20)	NOT NULL	COMMENT 'UNVERIFIED / PENDING / VERIFIED / FAILED - FR-DATA-024 소유 확인 전에는 계좌를 활성화하지 않는다',
	`activated_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-DATA-024 소유 확인 완료 후 활성화된 시각'
);

CREATE TABLE `AI_ANSWER_SOURCE` (
	`ai_answer_source_id`	BIGINT	NOT NULL,
	`ai_conversation_id`	BIGINT	NOT NULL,
	`source_type`	VARCHAR(20)	NOT NULL	COMMENT 'STORE / PLAN / EXTERNAL - FR-AI-018 사용자가 근거 출처를 구분할 수 있어야 한다',
	`provider_name`	VARCHAR(100)	NULL	COMMENT 'BR-045 제공 기관. 예 소상공인365',
	`region`	VARCHAR(100)	NULL	COMMENT 'FR-AI-017 기준 지역',
	`period_start`	DATE	NULL	COMMENT 'FR-AI-017 기준 기간 시작',
	`period_end`	DATE	NULL,
	`source_updated_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-AI-017 외부 자료 갱신 시점',
	`reference_value`	JSONB	NULL	COMMENT 'FR-AI-018 근거 참조값·근거 수치. BR-045 연결되지 않은 지표를 추정해 채우지 않는다',
	`display_order`	INT	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `RECURRING_PATTERN` (
	`recurring_pattern_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`category`	VARCHAR(50)	NULL,
	`direction`	VARCHAR(10)	NOT NULL	COMMENT 'IN / OUT',
	`frequency`	VARCHAR(20)	NOT NULL	COMMENT 'DAILY / WEEKLY / MONTHLY / BUSINESS_DAY',
	`interval_value`	INT	NOT NULL,
	`average_amount`	BIGINT	NOT NULL,
	`expected_day`	INT	NULL,
	`merchant_name_normalized`	VARCHAR(255)	NULL	COMMENT 'FR-NORM-007 급여성 반복 수취인 수를 후보로 제시할 때 사용',
	`pattern_status`	VARCHAR(20)	NOT NULL	COMMENT 'DETECTED / CONFIRMED / MODIFIED / EXCLUDED - FR-NORM-006 사용자 확인·수정·제외',
	`confidence`	DECIMAL(5, 4)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 매장별 반복 패턴. 사업자 공용 고정비는 NULL',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (rp_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `LOAN_ACCOUNT` (
	`loan_account_id`	BIGINT	NOT NULL,
	`external_loan_id`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(data_source_id, external_loan_id)',
	`product_name`	VARCHAR(100)	NULL,
	`outstanding_balance`	BIGINT	NOT NULL	COMMENT 'FR-DATA-004 대출잔액. BR-031 현금과 상계하지 않는다',
	`interest_rate`	DECIMAL(10, 6)	NULL,
	`rate_type`	VARCHAR(20)	NULL	COMMENT 'FIXED / VARIABLE',
	`repayment_amount`	BIGINT	NULL	COMMENT 'FR-DATA-004 월 원리금',
	`repayment_day`	INT	NULL,
	`next_repayment_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-DATA-004 상환일',
	`repayment_type`	VARCHAR(30)	NULL	COMMENT 'EQUAL_PRINCIPAL_INTEREST / EQUAL_PRINCIPAL / INTEREST_ONLY / UNKNOWN',
	`remaining_months`	INT	NULL,
	`prepayment_fee_rate`	DECIMAL(10, 6)	NULL	COMMENT '기획서 §34 조기상환 - 정보 부족 시 재계산하지 않는다',
	`maturity_at`	TIMESTAMPTZ	NULL,
	`last_synced_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`data_source_id`	BIGINT	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 대출은 보통 사업자 단위이므로 NULL 허용'
);

CREATE TABLE `SIMULATION_RUN` (
	`simulation_run_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. BR-020 장기 Job 은 시작 시점 Twin 버전으로 완료한다',
	`simulation_job_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NULL,
	`run_type`	VARCHAR(30)	NOT NULL	COMMENT 'BASELINE / SCENARIO / CANDIDATE / REEVALUATION / BACKTEST. FR-TWIN-005 BASELINE 이 기본 예상(BR-027 사용자 화면 표기)',
	`result_type`	VARCHAR(30)	NOT NULL	COMMENT 'PREVIEW / FINAL / REEVALUATED / BACKTEST - FR-SIM-016. BR-016 PREVIEW 는 저장·비교·알림 판정에 사용하지 않는다',
	`engine_version`	VARCHAR(50)	NOT NULL	COMMENT 'FR-SIM-015 / NFR-001 계산식 변경 전후를 구분한다',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED',
	`input_snapshot`	JSONB	NOT NULL	COMMENT 'FR-SIM-001 / NFR-004 입력 Snapshot 을 저장해 재현한다',
	`started_at`	TIMESTAMPTZ	NULL,
	`completed_at`	TIMESTAMPTZ	NULL	COMMENT '완료 시각. 조회 INDEX(scenario_version_id, completed_at) - v1.5 §7.2',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`forecast_rule_version`	VARCHAR(50)	NULL	COMMENT '기획서 §40 결과 재현성',
	`candidate_no`	INT	NULL	COMMENT 'Optimization Job 내 후보 번호',
	`is_representative`	BOOLEAN	NOT NULL	COMMENT 'FR-OPT-008 대표 실행안. v1.4 에서 추천 실행안은 1개로 축소됐다',
	`tradeoff_type`	VARCHAR(30)	NULL	COMMENT 'STABLE / BALANCED / GROWTH / CUSTOM - 요구사항 §9.1 운영 유형 값 집합과 일치시킨다',
	`rank_no`	INT	NULL	COMMENT 'FR-OPT-007 Preference 기반 순위',
	`baseline_run_id`	BIGINT	NULL	COMMENT '논리 FK -> SIMULATION_RUN.simulation_run_id (self). FR-RES-002 비교 기준 Baseline Run 고정. ERD Cloud self-relation 은 컬럼명이 오염되므로 물리 관계선 없이 논리 참조로 둔다',
	`horizon_start_at`	TIMESTAMPTZ	NULL	COMMENT '프로토타입 시뮬레이션 기간. FR-RES-019 기간 라벨의 기준월',
	`horizon_end_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-SIM-003 30일 + 이후 12개월',
	`constraint_violations`	JSONB	NULL	COMMENT 'FR-OPT-005 / FR-OPT-006 Hard Constraint 위반 사유. 프로토타입 가능 / 불가',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (bsl_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `AUDIT_LOG` (
	`audit_log_id`	BIGINT	NOT NULL,
	`request_id`	VARCHAR(100)	NULL	COMMENT 'NFR-024 requestId 로그 연결',
	`action`	VARCHAR(100)	NOT NULL	COMMENT 'TRANSACTION_EXCLUDED / CLASSIFICATION_CORRECTED / RULE_CHANGED / PATTERN_CONFIRMED / SCENARIO_CHANGED / ACCOUNT_MERGED / THRESHOLD_CHANGED',
	`target_type`	VARCHAR(50)	NOT NULL	COMMENT '다형 참조이므로 물리 FK 없음',
	`target_id`	VARCHAR(100)	NOT NULL,
	`before_data`	JSONB	NULL,
	`after_data`	JSONB	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL,
	`user_id`	BIGINT	NULL
);

CREATE TABLE `SCENARIO_CARD_EXECUTION_MONTH` (
	`card_execution_month_id`	BIGINT	NOT NULL,
	`scenario_card_id`	BIGINT	NOT NULL,
	`execution_month`	DATE	NOT NULL	COMMENT '해당 월 1일로 정규화해 저장한다. 예 2026-09-01. UNIQUE(scenario_card_id, execution_month) - v1.5 §1.3. FR-SCN-019 / BR-047 9월·11월처럼 연속되지 않은 월을 저장할 수 있다',
	`selection_source`	VARCHAR(20)	NOT NULL	COMMENT 'USER_SELECTED / AUTO_PLACED - FR-SCN-018 추천 배치인지 FR-SCN-019 사용자가 직접 옮긴 것인지',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`is_confirmed`	BOOLEAN	NOT NULL	COMMENT 'FR-SCN-030 AUTO_PLACED 결과는 사용자가 승인한 뒤 ScenarioVersion 에 고정된다. 요구사항 §9 CardExecutionMonth 확정 상태',
	`confirmed_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-SCN-030 사용자 승인 시각',
	`placement_reason`	VARCHAR(500)	NULL	COMMENT 'FR-SCN-018 추천 근거. 과거 추세·계절성·현금흐름 위험을 반영한 추천 월임을 표시한다',
	`display_order`	INT	NOT NULL	COMMENT '요구사항 §9 CardExecutionMonth 정렬 순서. FR-SCN-005 요약·타임라인 노출 순서'
);

CREATE TABLE `SCENARIO_CARD_ALLOWED_MONTH` (
	`card_allowed_month_id`	BIGINT	NOT NULL,
	`scenario_card_id`	BIGINT	NOT NULL,
	`allowed_month`	DATE	NOT NULL	COMMENT '해당 월 1일로 정규화해 저장한다. UNIQUE(scenario_card_id, allowed_month). FR-SCN-023 허용 월 목록 방식',
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `AI_STRUCTURING_SESSION` (
	`ai_structuring_session_id`	BIGINT	NOT NULL	COMMENT 'DEPRECATED - v1.5 §5.1 / 요구사항 v1.5 §0.2 자연어 카드 구조화는 신규 구현 대상에서 제외됐다. BR-044 AI 에게 물어보기는 카드 자연어 생성 기능이 아니다. 신규 코드에서 사용하지 않는다',
	`request_id`	VARCHAR(100)	NULL	COMMENT 'NFR-024 requestId',
	`raw_utterance`	VARCHAR(1000)	NOT NULL	COMMENT '사용자 자연어 원문. v1.4 부터 FR-SCN-020 자연어 없이 카드를 구성한다',
	`status`	VARCHAR(30)	NOT NULL	COMMENT 'STRUCTURING / NEEDS_CLARIFICATION / AWAITING_APPROVAL / APPROVED / CANCELLED / FAILED',
	`current_stage`	VARCHAR(30)	NULL	COMMENT 'STRUCTURE / VALIDATE / TOOL_CALL / VERIFY / EXPLAIN',
	`missing_fields`	JSONB	NULL	COMMENT 'FR-SCN-004 필수값 누락 목록. 임의 생성하지 않는다',
	`clarification`	JSONB	NULL	COMMENT '확인 질문과 사용자 응답',
	`structured_output`	JSONB	NULL	COMMENT '승인된 Schema 를 만족하는 Decision Card / Search Policy',
	`schema_retry_count`	INT	NOT NULL,
	`approved_at`	TIMESTAMPTZ	NULL	COMMENT '승인 전 Tool 실행 금지',
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`user_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.APP_USER',
	`scenario_version_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE'
);

CREATE TABLE `IMPORT_FILE` (
	`import_file_id`	BIGINT	NOT NULL,
	`file_type`	VARCHAR(50)	NOT NULL	COMMENT 'CARD_SETTLEMENT / DELIVERY_SETTLEMENT / POS_SALES',
	`original_file_name`	VARCHAR(255)	NOT NULL,
	`storage_location`	VARCHAR(500)	NOT NULL	COMMENT 'NFR-027 S3 Private Import Bucket key',
	`file_hash`	VARCHAR(255)	NOT NULL	COMMENT 'UNIQUE(business_id, file_hash) - FR-DATA-011 동일 파일 재업로드 차단',
	`total_row_count`	INT	NOT NULL,
	`valid_row_count`	INT	NOT NULL	COMMENT 'FR-DATA-010 정상 행 수',
	`invalid_row_count`	INT	NOT NULL	COMMENT 'FR-DATA-010 오류 행 수',
	`validation_errors`	JSONB	NULL	COMMENT 'FR-DATA-010 오류 행과 오류 이유',
	`status`	VARCHAR(30)	NOT NULL	COMMENT 'QUEUED / VALIDATING / VALIDATED / IMPORTING / SUCCEEDED / FAILED / REJECTED_DUPLICATE',
	`uploaded_at`	TIMESTAMPTZ	NOT NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`data_source_id`	BIGINT	NOT NULL,
	`sync_job_id`	BIGINT	NULL,
	`uploaded_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 사업자 공용이면 NULL',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (imp_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `SCENARIO_EVALUATION` (
	`scenario_evaluation_id`	BIGINT	NOT NULL,
	`scenario_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`simulation_result_id`	BIGINT	NOT NULL,
	`twin_version_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. FR-RES-012 재평가에 사용한 Twin 버전',
	`evaluation_type`	VARCHAR(30)	NOT NULL	COMMENT 'SAVED_SNAPSHOT / LATEST_REEVALUATION - 요구사항 §9 ScenarioEvaluation 평가 종류. FR-RES-010 저장 당시 Snapshot 과 FR-ALERT-001 자동 재평가 결과를 구분',
	`trigger_type`	VARCHAR(30)	NOT NULL	COMMENT 'USER / DATA_SYNC / SCHEDULE / EVENT - BR-048 ACTIVE 는 DATA_SYNC 자동, SAVED 는 USER 요청만',
	`is_current`	BOOLEAN	NOT NULL	COMMENT '시나리오당 TRUE 는 하나. 결과 화면의 지금 다시 계산한 값. INDEX(scenario_id, is_current) - v1.5 §7.2',
	`evaluated_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-RES-015 / FR-RES-020 마지막 재계산 시각',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (eval_ULID). v1.5 §2.1 신규',
	`is_stale`	BOOLEAN	NOT NULL	COMMENT 'FR-RES-020 저장 결과의 Twin 버전이 최신 Twin 과 다르면 오래된 결과임을 표시한다. 요구사항 §9 ScenarioEvaluation stale 여부',
	`latest_twin_version_id`	BIGINT	NULL	COMMENT '논리 FK -> financial.FINANCIAL_TWIN_VERSION. stale 판정에 사용한 최신 Twin 버전',
	`previous_evaluation_id`	BIGINT	NULL	COMMENT '논리 FK -> SCENARIO_EVALUATION(self). FR-RES-012 저장 당시 결과와 비교 기준',
	`delta_summary`	JSONB	NULL	COMMENT 'FR-RES-012 / FR-RES-020 이전 결과 대비 변화량. 최저 잔액·Cash Gap·안전마진·판정 변화'
);

CREATE TABLE `EXTERNAL_CREDENTIAL` (
	`external_credential_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER. 사용자 동의로 발급된 자격증명이면 채운다',
	`data_source_id`	BIGINT	NULL	COMMENT '연결원이 확정되기 전 자격증명은 NULL',
	`provider`	VARCHAR(50)	NOT NULL	COMMENT 'TOSS_PLACE / SSAFY_FINANCE / PORTONE / MOCK',
	`credential_type`	VARCHAR(30)	NOT NULL	COMMENT 'OAUTH_REFRESH_TOKEN / API_KEY / CONNECTION_INFO - 요구사항 §9 ExternalCredential',
	`credential_ref`	VARCHAR(255)	NOT NULL	COMMENT '자격증명 저장소 참조 키만 보관한다. Refresh Token·API Key 원문은 DB 에 저장하지 않는다 (NFR-008)',
	`scope`	VARCHAR(500)	NULL	COMMENT '요구사항 §9 ExternalCredential Scope. 허용된 조회 범위',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / EXPIRED / REVOKED',
	`issued_at`	TIMESTAMPTZ	NULL,
	`expires_at`	TIMESTAMPTZ	NULL	COMMENT 'NFR-031 만료형 Token. 만료 시 Redis Cache 를 삭제하고 재인가한다',
	`last_refreshed_at`	TIMESTAMPTZ	NULL,
	`revoked_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-DATA-016 연결 해제·폐기 시각',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `BACKTEST_RUN` (
	`backtest_run_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`train_start_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-BT-004 앞 9개월 학습 구간',
	`train_end_at`	TIMESTAMPTZ	NOT NULL,
	`validation_start_at`	TIMESTAMPTZ	NOT NULL	COMMENT 'FR-BT-004 뒤 3개월 검증 구간',
	`validation_end_at`	TIMESTAMPTZ	NOT NULL,
	`dataset_type`	VARCHAR(20)	NOT NULL	COMMENT 'GOLDEN / SEED / USER - FR-BT-004 사용자 이력이 부족해도 골든·Seed 백테스트를 시연할 수 있다',
	`sales_mae`	DECIMAL(20, 4)	NULL	COMMENT 'FR-BT-005 매출 MAE',
	`sales_wape`	DECIMAL(10, 6)	NULL	COMMENT 'FR-BT-005 매출 WAPE. 분모가 0이면 NULL 로 두고 계산 불가 사유를 표시한다',
	`expense_mae`	DECIMAL(20, 4)	NULL,
	`expense_wape`	DECIMAL(10, 6)	NULL,
	`net_cash_flow_mae`	DECIMAL(20, 4)	NULL,
	`net_cash_flow_wape`	DECIMAL(10, 6)	NULL,
	`balance_mae`	DECIMAL(20, 4)	NULL	COMMENT 'FR-BT-006 잔액 차이',
	`metric_limitation`	VARCHAR(500)	NULL	COMMENT 'FR-BT-005 계산 불가 사유. FR-BT-008 / BR-023 데이터 범위·지표·한계를 함께 공개한다',
	`data_version`	VARCHAR(100)	NOT NULL	COMMENT 'FR-BT-007 골든·Seed 데이터셋 버전. Fixture 로 관리하고 여기서 참조만 한다',
	`feature_version`	VARCHAR(100)	NULL	COMMENT 'FR-BT-007',
	`model_version`	VARCHAR(100)	NULL	COMMENT 'FR-BT-007',
	`assumption_version`	VARCHAR(100)	NULL	COMMENT 'FR-BT-007',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED',
	`error_message`	VARCHAR(500)	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (bt_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `SIMULATION_TIMELINE` (
	`simulation_timeline_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`granularity`	VARCHAR(20)	NOT NULL	COMMENT 'DAILY / MONTHLY - FR-SIM-003 30일 일 단위 + 12개월 월 단위. 조회 INDEX(simulation_run_id, granularity, period_start) - v1.5 §7.2',
	`period_start`	TIMESTAMPTZ	NOT NULL,
	`period_end`	TIMESTAMPTZ	NOT NULL,
	`axis_month_offset`	INT	NULL	COMMENT 'FR-SIM-022 / FR-TWIN-013 기준월 12개월 축의 위치(0~11). 전년도 실제와 현재 계획을 같은 축에 겹쳐 표시할 때 사용하며 24개월 연속 시간축으로 연결하지 않는다',
	`opening_balance`	BIGINT	NOT NULL	COMMENT 'FR-SIM-004 시작 잔액',
	`cash_in`	BIGINT	NOT NULL	COMMENT 'FR-SIM-004 수입',
	`cash_out`	BIGINT	NOT NULL	COMMENT 'FR-SIM-004 지출',
	`closing_balance`	BIGINT	NOT NULL	COMMENT 'FR-SIM-004 종료 잔액',
	`net_cash_flow`	BIGINT	NOT NULL	COMMENT 'v1.5 §3.2 cash_in - cash_out. 결과 Snapshot 재현을 위해 저장한다. FR-RES-017 월별 순현금흐름 중심 비교',
	`data_type`	VARCHAR(20)	NOT NULL	COMMENT 'ACTUAL / BASELINE / SCENARIO - v1.5 §3.2. FR-TWIN-011 실제·기본 예상·계획 구분. FR-SIM-022 전년도 실제는 ACTUAL',
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `SIMULATION_JOB` (
	`simulation_job_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`scenario_version_id`	BIGINT	NULL,
	`requested_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER',
	`job_type`	VARCHAR(30)	NOT NULL	COMMENT 'BASELINE / SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST',
	`trigger_type`	VARCHAR(30)	NOT NULL	COMMENT 'USER / SYSTEM / SCHEDULE / EVENT',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED - FR-JOB-002 / FR-JOB-008 취소',
	`progress_percent`	INT	NOT NULL	COMMENT 'FR-JOB-004 진행 단계 표시',
	`request_id`	VARCHAR(100)	NULL,
	`idempotency_key`	VARCHAR(255)	NULL	COMMENT 'UNIQUE(idempotency_key) - FR-JOB-006 동일 키 요청은 중복 실행하지 않는다. FR-RES-021 SAVED 재평가 중복 요청도 멱등 처리',
	`retry_count`	INT	NOT NULL	COMMENT 'FR-JOB-005 안전한 경우 재시도',
	`max_retries`	INT	NOT NULL,
	`error_code`	VARCHAR(100)	NULL,
	`error_message`	VARCHAR(500)	NULL,
	`requested_at`	TIMESTAMPTZ	NOT NULL	COMMENT '접수 시각. FR-JOB-003 즉시 Job 식별자 반환. 조회 INDEX(store_id, status, requested_at) - v1.5 §7.2',
	`started_at`	TIMESTAMPTZ	NULL,
	`completed_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`current_stage`	VARCHAR(50)	NULL	COMMENT 'GENERATING_CANDIDATES / SIMULATING / VALIDATING / RANKING / COMPLETED - FR-JOB-004',
	`generated_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-002 생성 후보 수',
	`evaluated_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-002 평가 후보 수',
	`valid_candidate_count`	INT	NOT NULL	COMMENT 'FR-OPT-005 제약 통과 후보 수',
	`infeasible_reason`	JSONB	NULL	COMMENT 'FR-OPT-010 충돌 조건과 최소 완화 조건. 프로토타입 후보 카드 불가 표시 근거',
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. SIMULATION_RUN 은 이 Job 을 경유해 매장이 결정된다',
	`public_job_id`	UUID	NOT NULL	COMMENT 'Edge 가 발급하는 외부 공개용 Job ID (FR-JOB-003). 내부 PK 는 simulation_job_id'
);

CREATE TABLE `SETTLEMENT_EXPECTATION` (
	`settlement_expectation_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`source_record_id`	BIGINT	NULL,
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`payment_channel`	VARCHAR(50)	NOT NULL	COMMENT 'CARD / DELIVERY / EASY_PAY',
	`sales_date`	DATE	NULL,
	`sales_period_start`	DATE	NULL,
	`sales_period_end`	DATE	NULL,
	`gross_amount`	BIGINT	NOT NULL	COMMENT 'FR-REC-002 매출액',
	`deduction_amount`	BIGINT	NOT NULL	COMMENT 'FR-REC-002 수수료·공제',
	`expected_net_amount`	BIGINT	NOT NULL	COMMENT 'FR-REC-002 정산 예정액',
	`expected_settlement_at`	TIMESTAMPTZ	NOT NULL,
	`settlement_status`	VARCHAR(30)	NOT NULL	COMMENT 'PENDING / MATCHED / PARTIAL / UNMATCHED / DELAYED / AMOUNT_MISMATCH - 기획서 §15',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 정산은 매장·채널 단위',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (sch_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `POS_DAILY_SALES` (
	`pos_daily_sales_id`	BIGINT	NOT NULL,
	`sales_date`	DATE	NOT NULL,
	`day_of_week`	VARCHAR(10)	NOT NULL	COMMENT '기획서 §31 Baseline - 최근 4~8주 동일 요일 매출 조회용',
	`is_business_day`	BOOLEAN	NOT NULL	COMMENT '휴무일/비정상 영업일 제외 (기획서 §24)',
	`payment_method`	VARCHAR(30)	NOT NULL	COMMENT 'CARD / CASH / EASY_PAY / DELIVERY',
	`gross_sales_amount`	BIGINT	NOT NULL,
	`cancel_amount`	BIGINT	NOT NULL	COMMENT 'FR-DATA-006 취소',
	`refund_amount`	BIGINT	NOT NULL	COMMENT 'FR-DATA-006 환불',
	`net_sales_amount`	BIGINT	NOT NULL,
	`order_count`	INT	NOT NULL	COMMENT 'FR-DATA-006 주문 수',
	`item_sales`	JSONB	NULL	COMMENT 'FR-DATA-007 POS 가 제공하면 상품명·수량·상품별 매출을 보존한다 (Medium). 미제공이면 NULL',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`data_source_id`	BIGINT	NOT NULL,
	`source_record_id`	BIGINT	NULL,
	`store_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.STORE. UNIQUE(store_id, sales_date, payment_method) - v1.5 §7.1'
);

CREATE TABLE `BACKTEST_TIMELINE` (
	`backtest_timeline_id`	BIGINT	NOT NULL,
	`backtest_run_id`	BIGINT	NOT NULL,
	`period_start`	TIMESTAMPTZ	NOT NULL,
	`period_end`	TIMESTAMPTZ	NOT NULL,
	`predicted_sales`	BIGINT	NOT NULL,
	`actual_sales`	BIGINT	NOT NULL,
	`predicted_expense`	BIGINT	NOT NULL,
	`actual_expense`	BIGINT	NOT NULL,
	`predicted_net_cash_flow`	BIGINT	NOT NULL,
	`actual_net_cash_flow`	BIGINT	NOT NULL,
	`predicted_closing_balance`	BIGINT	NOT NULL,
	`actual_closing_balance`	BIGINT	NOT NULL,
	`balance_difference`	BIGINT	NOT NULL	COMMENT 'FR-BT-006 예측과 실제의 잔액 차이',
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `BUSINESS` (
	`business_id`	BIGINT	NOT NULL,
	`owner_user_id`	BIGINT	NOT NULL,
	`name`	VARCHAR(100)	NOT NULL,
	`business_type`	VARCHAR(50)	NOT NULL	COMMENT 'CAFE / RESTAURANT / ETC - FR-AUTH-004 업종',
	`minimum_reserve_balance`	BIGINT	NOT NULL	COMMENT 'FR-AUTH-006 최소 유지 희망 잔액. BR-007 안전마진 = 최저 예상 잔액 - 이 값. BR-046 운영 유형 산정값보다 높으면 이 값이 유효 기준',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / ARCHIVED',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_registration_number`	VARCHAR(20)	NULL	COMMENT '사업자등록번호. 우리 서비스가 검증한 값만 넣는다. 테스트 가맹점 단계에서는 NULL. Provider 가 준 값은 DATA_SOURCE.external_business_number 에 따로 보관한다',
	`is_primary`	BOOLEAN	NOT NULL	COMMENT '대표 사업자. UNIQUE(owner_user_id) WHERE is_primary. 대표 매장은 STORE.is_primary 로 별도 관리한다',
	`verification_status`	VARCHAR(20)	NOT NULL	COMMENT 'UNVERIFIED / VERIFIED - 토스 테스트 가맹점 단계에서는 실제 사업자번호가 없어도 가맹점을 만들 수 있으므로, 토스가 준 테스트 사업자번호를 검증된 값으로 취급하지 않는다',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (biz_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `SIMULATION_RESULT` (
	`simulation_result_id`	BIGINT	NOT NULL,
	`simulation_run_id`	BIGINT	NOT NULL,
	`first_cash_gap_at`	TIMESTAMPTZ	NULL	COMMENT 'BR-005 예상 종료 잔액이 0원 미만인 첫 시점 (FR-SIM-005)',
	`first_reserve_breach_at`	TIMESTAMPTZ	NULL	COMMENT 'BR-006 최소 유지 잔액 위반은 Cash Gap 과 별도 상태 (FR-SIM-006 / FR-RES-014)',
	`minimum_balance`	BIGINT	NOT NULL	COMMENT 'FR-SIM-007 전체 기간 최소 종료 잔액',
	`minimum_balance_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-SIM-007 최저 잔액 시점',
	`maximum_shortfall`	BIGINT	NOT NULL	COMMENT 'FR-SIM-008 최저 잔액이 음수면 절댓값, 아니면 0',
	`safety_margin`	BIGINT	NOT NULL	COMMENT 'BR-007 최저 예상 잔액 - 최소 유지 잔액 (FR-SIM-009)',
	`cash_gap_recovery_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-SIM-010 0원 이상 회복 시점',
	`reserve_recovery_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-SIM-010 최소 유지 잔액 이상 회복 시점 (cash_gap_recovery_at 과 별개)',
	`ending_balance`	BIGINT	NOT NULL,
	`cause_contributions`	JSONB	NULL	COMMENT 'FR-SIM-012 카드·요인별 결과 기여도 (WHY). FR-SIM-022 카드별 기여도',
	`assumption_snapshot`	JSONB	NULL	COMMENT 'FR-SIM-018 사용한 가정',
	`comparison_metrics`	JSONB	NULL	COMMENT 'FR-SIM-011 추가 금융비용 / 신규 부채 / 일정 지연 / 계획 변경량',
	`source_synced_at`	TIMESTAMPTZ	NULL	COMMENT '기획서 §61② 데이터 Freshness. 프로토타입 사업계좌 14:03 기준',
	`risk_verdict`	VARCHAR(20)	NOT NULL	COMMENT 'SAFE / WARNING / RISK - 기획서 §74 판정 변화가 알림 트리거. FR-RES-013',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (res_ULID). 내부 PK 는 노출하지 않는다',
	`profile_evaluation`	JSONB	NULL	COMMENT 'v1.5 §3.1 / FR-SIM-022 운영 유형(안정형/균형형/성장형) 적합성 조건별 충족 여부',
	`limitation_snapshot`	JSONB	NULL	COMMENT 'v1.5 §3.1 계산에 포함하지 않은 정보. BR-023 한계를 함께 공개한다',
	`comparison_summary`	JSONB	NULL	COMMENT 'v1.5 §3.1 저장 당시·기본 예상과의 차이 요약. FR-RES-002 / FR-RES-017',
	`base_month`	DATE	NOT NULL	COMMENT 'FR-RES-019 / BR-028 기준월(해당 월 1일). 편집기·결과·Dashboard 가 같은 기준월을 사용한다. 요구사항 §9 SimulationResult 기준월',
	`three_month_net_cash_flow`	BIGINT	NULL	COMMENT 'BR-036 기준월 다음 달부터 3개월 순현금흐름 합계. FR-TWIN-010 Dashboard 향후 3개월 누적 순현금',
	`annual_net_cash_flow`	BIGINT	NULL	COMMENT 'FR-RES-018 연간 누적 순현금흐름',
	`average_monthly_net_cash_flow`	BIGINT	NULL	COMMENT 'FR-RES-018 월평균 순현금흐름',
	`negative_net_cash_flow_month_count`	INT	NULL	COMMENT 'FR-RES-018 순현금흐름 음수 월 수',
	`reserve_breach_month_count`	INT	NULL	COMMENT 'FR-SIM-021 / FR-RES-018 최소 유지 잔액 위반 월 수',
	`locked_card_count`	INT	NULL	COMMENT 'FR-SIM-021 Preview 지표. 잠금 카드 수',
	`debt_balance`	BIGINT	NULL	COMMENT '요구사항 §9 SimulationResult debtBalance. BR-031 현금과 상계하지 않고 별도 잔액으로 표시한다',
	`effective_reserve_amount`	BIGINT	NULL	COMMENT 'BR-046 이 실행에 적용한 유효 최소 유지 잔액. BR-007 안전마진 계산 기준',
	`reserve_source`	VARCHAR(20)	NULL	COMMENT 'PROFILE / BUSINESS_SETTING - BR-046 유효 기준의 출처'
);

CREATE TABLE `PROCESSED_EVENT` (
	`event_id`	UUID	NOT NULL,
	`processor`	VARCHAR(50)	NOT NULL,
	`processor_version`	VARCHAR(20)	NOT NULL,
	`event_type`	VARCHAR(50)	NOT NULL,
	`processing_mode`	VARCHAR(20)	NOT NULL	DEFAULT 'LIVE'	COMMENT 'LIVE / REPLAY',
	`processed_at`	TIMESTAMPTZ	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `CASH_FLOW_EVENT` (
	`cash_flow_event_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`source_record_id`	BIGINT	NULL,
	`event_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK_TRANSACTION / POS_SALE / SETTLEMENT / PAYROLL / RENT / UTILITY / MATERIAL / LOAN_REPAYMENT / TAX / EQUIPMENT / INTERNAL_TRANSFER / OWNER_INJECTION / OWNER_WITHDRAWAL / USER_PLANNED',
	`direction`	VARCHAR(10)	NOT NULL	COMMENT 'IN / OUT',
	`amount`	BIGINT	NOT NULL	COMMENT 'FR-NORM-003 원 단위 정수. FLOAT/DOUBLE 금지',
	`flow_status`	VARCHAR(20)	NOT NULL	COMMENT 'OBSERVED / EXPECTED / PLANNED / SCENARIO - FR-NORM-002. 화면·API·DB 가 같은 값을 쓴다',
	`occurred_at`	TIMESTAMPTZ	NULL	COMMENT '실제 발생 시각 (flow_status=OBSERVED). 조회 INDEX(store_id, occurred_at) - v1.5 §7.2',
	`expected_at`	TIMESTAMPTZ	NULL,
	`category`	VARCHAR(50)	NULL	COMMENT '기획서 §21 MVP 대분류: SALES / MATERIAL_COST / PAYROLL / FIXED_OPEX / VARIABLE_OPEX / FACILITY / FINANCE_COST / TAX_ETC / INTERNAL_TRANSFER / OWNER_INJECTION / OWNER_WITHDRAWAL / UNKNOWN',
	`description`	VARCHAR(255)	NULL,
	`source_type`	VARCHAR(50)	NOT NULL	COMMENT 'BANK / POS / SETTLEMENT_FILE / LOAN / USER / SCENARIO',
	`affects_cash_balance`	BOOLEAN	NOT NULL	COMMENT 'BR-001 POS 매출은 매출 발생 정보이며 계좌 현금 유입이 아니다. BR-003 실제 입금이 잔액 기준',
	`is_excluded`	BOOLEAN	NOT NULL	COMMENT 'FR-DATA-013 개인·분석 제외 거래. 감사 이력은 AUDIT_LOG 에 남는다',
	`is_one_time`	BOOLEAN	NOT NULL	COMMENT 'FR-NORM-012 / BR-029 일회성으로 확정된 지출은 다음 기간 반복 기준선에 자동 포함하지 않는다. 과거 거래 자체는 보존한다',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`counterparty_name`	VARCHAR(255)	NULL	COMMENT '상대방 원본 표기',
	`counterparty_name_normalized`	VARCHAR(255)	NULL	COMMENT 'CLASSIFICATION_RULE.merchant_name_normalized 와 매칭되는 정규화 상대방',
	`classification_source`	VARCHAR(20)	NOT NULL	COMMENT 'USER / RULE / AI / UNCLASSIFIED - BR-004 사용자 확정 우선',
	`classification_confidence`	DECIMAL(5, 4)	NULL	COMMENT 'FR-NORM-011 AI 분류 신뢰도',
	`classification_evidence`	JSONB	NULL	COMMENT 'FR-NORM-011 / FR-NORM-013 분류 근거. 사용자가 거래별 근거를 보고 확인한다',
	`user_confirmed`	BOOLEAN	NOT NULL	COMMENT 'FR-NORM-008 사용자 확정 여부',
	`recurrence_rule`	JSONB	NULL	COMMENT 'FR-DATA-012 사용자 등록 예정 수입/지출의 반복 규칙',
	`event_metadata`	JSONB	NULL	COMMENT 'FR-DATA-006 POS 결제수단/취소/환불/주문수 등 원본 부가정보',
	`review_status`	VARCHAR(20)	NOT NULL	COMMENT 'NONE / NEEDS_REVIEW / REVIEWED - 기획서 §71 reviewStatus. FR-NORM-009 미분류 보존',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 매장 귀속 현금흐름은 store_id. 대출 원리금·세금처럼 사업자 공용 항목은 NULL',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (cfe_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `ANOMALY_DETECTION_POLICY` (
	`anomaly_detection_policy_id`	BIGINT	NOT NULL,
	`alert_type`	VARCHAR(50)	NOT NULL	COMMENT 'SALES_DROP / MATERIAL_COST_RATIO_SPIKE / SETTLEMENT_AMOUNT_MISMATCH / SETTLEMENT_DELAY / RECURRING_COST_CHANGED / SCENARIO_SAFETY_MARGIN_DROPPED / SCENARIO_NEW_CASH_GAP',
	`detector_version`	VARCHAR(20)	NOT NULL	COMMENT '기획서 §24 detectorVersion',
	`baseline_window`	VARCHAR(30)	NULL	COMMENT '기획서 §24 baselineWindow. 예 RECENT_4W_SAME_WEEKDAY',
	`minimum_samples`	INT	NOT NULL	COMMENT '기획서 §24 minimumSamples',
	`warning_threshold`	DECIMAL(10, 6)	NULL	COMMENT 'FR-ALERT-010 기본 임계값을 운영 설정으로 관리. 초기값 매출 -15%, 재료비 비중 +3%p, 정산 지연 +1일, 고정비 +5%, 활성 계획 잔여 현금 -30%',
	`high_threshold`	DECIMAL(10, 6)	NULL,
	`threshold_unit`	VARCHAR(20)	NOT NULL	COMMENT 'PERCENT / PERCENT_POINT / DAY / AMOUNT - 지표마다 단위가 다르다',
	`exception_rule`	JSONB	NULL	COMMENT '기획서 §24 exceptionRule. 예 휴무일·공휴일·비정상 영업일 제외',
	`cooldown_hours`	INT	NOT NULL	COMMENT 'FR-ALERT-005 기본 24시간 Cooldown. FR-ALERT-008 사용자별 편집 가능',
	`is_user_edited`	BOOLEAN	NOT NULL	COMMENT 'FR-ALERT-008 사용자 편집 여부. 변경 이력은 AUDIT_LOG(action=THRESHOLD_CHANGED)',
	`is_enabled`	BOOLEAN	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. NULL 이면 사업자 기본 정책, store_id 가 있으면 매장별 오버라이드'
);

CREATE TABLE `ANNUAL_FINANCIAL_INPUT` (
	`annual_financial_input_id`	BIGINT	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE. 사업자 전체 자료면 NULL',
	`fiscal_year`	INT	NOT NULL	COMMENT 'FR-DATA-018 3~5년 연도별 보조 입력. UNIQUE(business_id, store_id, fiscal_year)',
	`annual_revenue`	BIGINT	NULL	COMMENT 'FR-DATA-018 연도별 매출',
	`vat_declared_amount`	BIGINT	NULL	COMMENT 'FR-DATA-018 부가가치세 신고 금액',
	`input_source`	VARCHAR(30)	NOT NULL	COMMENT 'USER_INPUT / VAT_DOCUMENT - 장기 자료 미입력으로 Highest 흐름이 차단되지 않는다',
	`note`	VARCHAR(500)	NULL,
	`created_by_user_id`	BIGINT	NULL	COMMENT '논리 FK -> core.APP_USER',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL
);

CREATE TABLE `AUTH_IDENTITY` (
	`auth_identity_id`	BIGINT	NOT NULL,
	`app_user_id`	BIGINT	NOT NULL,
	`provider`	VARCHAR(20)	NOT NULL	COMMENT 'LOCAL / TOSS / KAKAO - FR-AUTH-001. UNIQUE(provider, provider_user_id) + UNIQUE(app_user_id, provider) 사용자당 제공자별 1개 (v1.5 §7.1)',
	`provider_user_id`	VARCHAR(255)	NOT NULL	COMMENT 'LOCAL 이면 이메일, 소셜이면 제공자 사용자 ID',
	`password_hash`	VARCHAR(255)	NULL	COMMENT 'FR-AUTH-002 단방향 Hash. 원문 저장 금지. CHECK: LOCAL 이면 NOT NULL, 소셜이면 NULL',
	`link_status`	VARCHAR(20)	NOT NULL	COMMENT 'PENDING / LINKED / UNLINKED - FR-AUTH-009 CI 일치와 사용자 동의를 모두 충족해야 LINKED',
	`verified_at`	TIMESTAMPTZ	NULL,
	`linked_at`	TIMESTAMPTZ	NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (aid_ULID). 내부 PK 는 노출하지 않는다',
	`last_login_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-AUTH-011 마이페이지 연결 로그인 수단 조회에 표시한다',
	`linked_by`	VARCHAR(20)	NULL	COMMENT 'SIGNUP / CI_MERGE - BR-025 CI 일치와 사용자 동의로 연결된 수단의 병합 증적. BR-026 단순 일치 병합 금지'
);

CREATE TABLE `APP_USER` (
	`user_id`	BIGINT	NOT NULL,
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'ACTIVE / SUSPENDED / WITHDRAWN',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`display_name`	VARCHAR(100)	NULL	COMMENT '프로토타입 마이페이지 계정 정보',
	`email`	VARCHAR(255)	NULL	COMMENT '소셜 제공자 또는 로컬 가입 이메일. 화면·로그 노출 시 마스킹 (NFR-006)',
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (usr_ULID). 내부 PK 는 노출하지 않는다'
);

CREATE TABLE `ANOMALY_DETECTION` (
	`anomaly_detection_id`	BIGINT	NOT NULL,
	`alert_type`	VARCHAR(50)	NOT NULL,
	`severity`	VARCHAR(20)	NOT NULL	COMMENT 'INFO / WARNING / CRITICAL',
	`detector_version`	VARCHAR(20)	NOT NULL	COMMENT '재현성. 프로토타입 같은 조건이면 언제든 같은 결과가 나와요',
	`baseline_value`	BIGINT	NULL	COMMENT '프로토타입 기준 평균 145만원',
	`current_value`	BIGINT	NULL	COMMENT '프로토타입 이번 월요일 112만원',
	`change_rate`	DECIMAL(10, 6)	NULL	COMMENT '프로토타입 변화율 -22.8 퍼센트',
	`threshold_applied`	DECIMAL(10, 6)	NULL	COMMENT '판정에 사용한 임계값',
	`sample_count`	INT	NULL	COMMENT '프로토타입 최소 표본 3회',
	`baseline_window`	VARCHAR(30)	NULL	COMMENT '프로토타입 기준 구간 최근 4주 동일 요일',
	`cash_impact_amount`	BIGINT	NULL	COMMENT 'FR-TWIN-021 이상 변화의 현금 영향. BR-043 Rule·분석 결과로 계산하고 AI 설명과 구분한다',
	`is_persistent`	BOOLEAN	NULL	COMMENT 'FR-TWIN-021 지속성 여부. 일시적 변동과 구분한다',
	`handling_status`	VARCHAR(30)	NOT NULL	COMMENT 'DETECTED / ACKNOWLEDGED / NORMAL / APPLIED_TO_SCENARIO - 요구사항 §9.1 이상 변화 처리. FR-TWIN-021 정상 처리 이력은 보존된다',
	`handled_at`	TIMESTAMPTZ	NULL	COMMENT 'FR-TWIN-021 사용자가 정상으로 처리하거나 계획에 반영한 시각',
	`linked_scenario_card_id`	BIGINT	NULL	COMMENT '논리 FK -> simulation.SCENARIO_CARD. FR-TWIN-021 계획 반영 시 생성된 카드 초안. 사용자 확인 전 Simulation 에 적용되지 않는다',
	`evidence`	JSONB	NULL	COMMENT 'FR-TWIN-021 근거 거래 목록 / 평소 범위 / 제외된 영업일 등',
	`detected_at`	TIMESTAMPTZ	NOT NULL,
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`business_id`	BIGINT	NOT NULL	COMMENT '논리 FK -> core.BUSINESS',
	`anomaly_detection_policy_id`	BIGINT	NULL,
	`twin_version_id`	BIGINT	NULL,
	`store_id`	BIGINT	NULL	COMMENT '논리 FK -> core.STORE'
);

CREATE TABLE `SCENARIO_CARD` (
	`scenario_card_id`	BIGINT	NOT NULL,
	`scenario_version_id`	BIGINT	NOT NULL,
	`preset_id`	VARCHAR(50)	NULL	COMMENT '카드 라이브러리 프리셋 코드. FR-SCN-011 / FR-SCN-012 프리셋. 사용자 정의 카드는 NULL',
	`category`	VARCHAR(30)	NULL	COMMENT 'ALL / STAFF / FACILITY / SALES_MARKETING / FINANCE_FIXED / SUPPLY_OPERATION / EXTERNAL_CHANGE / DIRECT - FR-SCN-021 카드 선택 목록 카테고리',
	`kind`	VARCHAR(20)	NOT NULL	COMMENT 'DECISION / SHOCK - 내가 실행하는 의사결정인지 외부에서 오는 충격인지',
	`action_type`	VARCHAR(50)	NOT NULL	COMMENT 'EMPLOYEE_HIRING / EQUIPMENT_PURCHASE / INTERIOR / ADVERTISING / OPERATING_HOURS / LOAN_DRAWDOWN / LOAN_PREPAYMENT / PRICE_CHANGE / COST_STRUCTURE_CHANGE / SALES_DROP / MATERIAL_COST_RISE / SETTLEMENT_DELAY / EMERGENCY_EXPENSE / TEMPORARY_CLOSURE / CUSTOM - FR-SCN-013 사용자 정의는 CUSTOM',
	`title`	VARCHAR(100)	NOT NULL	COMMENT '카드명. FR-SCN-005 저장·실행 전 요약에 노출',
	`status`	VARCHAR(20)	NOT NULL	COMMENT 'INCOMPLETE / READY / INACTIVE - FR-SCN-004 필수값 누락은 INCOMPLETE, FR-SCN-009 비활성화는 INACTIVE',
	`source`	VARCHAR(30)	NOT NULL	COMMENT 'USER_INPUT / FINANCIAL_DATA - FR-SIM-014 AI 는 금융 숫자를 만들지 않는다',
	`locked`	BOOLEAN	NOT NULL	COMMENT 'BR-010 Hard Constraint. 잠근 카드는 탐색·재탐색에서 시점이 바뀌지 않는다 (FR-SCN-017)',
	`enabled`	BOOLEAN	NOT NULL	COMMENT 'FR-SCN-009 삭제 대신 비활성화',
	`user_confirmed`	BOOLEAN	NOT NULL	COMMENT 'FR-SCN-014 불확실한 효과는 사용자가 직접 값 또는 승인 가정을 선택해야 확정된다',
	`created_at`	TIMESTAMPTZ	NOT NULL,
	`updated_at`	TIMESTAMPTZ	NOT NULL,
	`public_id`	VARCHAR(40)	NOT NULL	COMMENT 'API 공개 식별자 (card_ULID). v1.5 §1.1 신규',
	`schedule_mode`	VARCHAR(20)	NOT NULL	COMMENT 'USER_SELECTED / AUTO_PLACED - FR-SCN-030 카드별 실행 방식. BR-047 실행 시점 관리 기준. AUTO_PLACED 는 월이 확정되기 전에도 카드를 저장할 수 있다',
	`creation_method`	VARCHAR(20)	NOT NULL	COMMENT 'PRESET / DIRECT - FR-SCN-007 카드 라이브러리 선택인지 사용자 정의 입력인지. 요구사항 §9 DecisionCard 생성 방식',
	`ai_impact_summary`	VARCHAR(1000)	NULL	COMMENT 'FR-SCN-022 저장 전 AI 종합 영향 요약. BR-035 사용자 입력 효과만 설명하며 새 금액·날짜를 생성하지 않는다',
	`ai_summary_status`	VARCHAR(20)	NOT NULL	COMMENT 'NONE / GENERATED / FAILED - FR-AI-013 요약 실패해도 카드 저장과 Engine 실행을 계속할 수 있다',
	`allowed_month_start`	DATE	NULL	COMMENT 'FR-SCN-023 자동 배치 허용 실행 월 범위 시작(해당 월 1일). BR-041 자동 배치는 이 범위를 벗어나지 않는다',
	`allowed_month_end`	DATE	NULL	COMMENT 'FR-SCN-023 자동 배치 허용 실행 월 범위 끝. 목록 방식으로 지정하면 SCENARIO_CARD_ALLOWED_MONTH 를 사용한다',
	`guidance_snapshot`	JSONB	NULL	COMMENT 'FR-SCN-029 / BR-042 예상 연쇄 효과·방향·출처·불확실성·함께 쓰기 좋은 카드·충돌 카드 안내값. 사용자 확정 전 Simulation 입력값으로 사용하지 않는다'
);

ALTER TABLE `ALERT` ADD CONSTRAINT `PK_ALERT` PRIMARY KEY (
	`alert_id`
);

ALTER TABLE `AI_CONVERSATION` ADD CONSTRAINT `PK_AI_CONVERSATION` PRIMARY KEY (
	`ai_conversation_id`
);

ALTER TABLE `STORE` ADD CONSTRAINT `PK_STORE` PRIMARY KEY (
	`store_id`
);

ALTER TABLE `ALERT_IMPACT` ADD CONSTRAINT `PK_ALERT_IMPACT` PRIMARY KEY (
	`alert_impact_id`
);

ALTER TABLE `FINANCIAL_TWIN` ADD CONSTRAINT `PK_FINANCIAL_TWIN` PRIMARY KEY (
	`financial_twin_id`
);

ALTER TABLE `DATA_SOURCE` ADD CONSTRAINT `PK_DATA_SOURCE` PRIMARY KEY (
	`data_source_id`
);

ALTER TABLE `FINANCIAL_TWIN_VERSION` ADD CONSTRAINT `PK_FINANCIAL_TWIN_VERSION` PRIMARY KEY (
	`twin_version_id`
);

ALTER TABLE `ACCOUNT_VERIFICATION` ADD CONSTRAINT `PK_ACCOUNT_VERIFICATION` PRIMARY KEY (
	`account_verification_id`
);

ALTER TABLE `PASSWORD_RESET_TOKEN` ADD CONSTRAINT `PK_PASSWORD_RESET_TOKEN` PRIMARY KEY (
	`password_reset_token_id`
);

ALTER TABLE `POS_LINK_SESSION` ADD CONSTRAINT `PK_POS_LINK_SESSION` PRIMARY KEY (
	`pos_link_session_id`
);

ALTER TABLE `SYNC_JOB` ADD CONSTRAINT `PK_SYNC_JOB` PRIMARY KEY (
	`sync_job_id`
);

ALTER TABLE `AI_CFO_RUN` ADD CONSTRAINT `PK_AI_CFO_RUN` PRIMARY KEY (
	`ai_cfo_run_id`
);

ALTER TABLE `FINANCIAL_TWIN_CASH_FLOW` ADD CONSTRAINT `PK_FINANCIAL_TWIN_CASH_FLOW` PRIMARY KEY (
	`twin_cash_flow_id`
);

ALTER TABLE `SIMULATION_SUGGESTION` ADD CONSTRAINT `PK_SIMULATION_SUGGESTION` PRIMARY KEY (
	`simulation_suggestion_id`
);

ALTER TABLE `RECURRING_PATTERN_EVENT` ADD CONSTRAINT `PK_RECURRING_PATTERN_EVENT` PRIMARY KEY (
	`recurring_pattern_event_id`
);

ALTER TABLE `SCENARIO_CARD_EFFECT` ADD CONSTRAINT `PK_SCENARIO_CARD_EFFECT` PRIMARY KEY (
	`card_effect_id`
);

ALTER TABLE `OPTIMIZATION_CANDIDATE` ADD CONSTRAINT `PK_OPTIMIZATION_CANDIDATE` PRIMARY KEY (
	`optimization_candidate_id`
);

ALTER TABLE `NOTIFICATION_PREFERENCE` ADD CONSTRAINT `PK_NOTIFICATION_PREFERENCE` PRIMARY KEY (
	`notification_preference_id`
);

ALTER TABLE `SETTLEMENT_MATCH` ADD CONSTRAINT `PK_SETTLEMENT_MATCH` PRIMARY KEY (
	`settlement_match_id`
);

ALTER TABLE `SOURCE_RECORD` ADD CONSTRAINT `PK_SOURCE_RECORD` PRIMARY KEY (
	`source_record_id`
);

ALTER TABLE `BUSINESS_MEMBER` ADD CONSTRAINT `PK_BUSINESS_MEMBER` PRIMARY KEY (
	`business_member_id`
);

ALTER TABLE `STORE_PROFILE` ADD CONSTRAINT `PK_STORE_PROFILE` PRIMARY KEY (
	`store_profile_id`
);

ALTER TABLE `USER_IDENTITY` ADD CONSTRAINT `PK_USER_IDENTITY` PRIMARY KEY (
	`identity_id`
);

ALTER TABLE `FINANCIAL_TWIN_ASSUMPTION` ADD CONSTRAINT `PK_FINANCIAL_TWIN_ASSUMPTION` PRIMARY KEY (
	`twin_assumption_id`
);

ALTER TABLE `OUTBOX_EVENT` ADD CONSTRAINT `PK_OUTBOX_EVENT` PRIMARY KEY (
	`event_id`
);

ALTER TABLE `FINANCIAL_TWIN_PATTERN` ADD CONSTRAINT `PK_FINANCIAL_TWIN_PATTERN` PRIMARY KEY (
	`twin_pattern_id`
);

ALTER TABLE `OPTIMIZATION_RUN` ADD CONSTRAINT `PK_OPTIMIZATION_RUN` PRIMARY KEY (
	`optimization_run_id`
);

ALTER TABLE `CLASSIFICATION_RULE` ADD CONSTRAINT `PK_CLASSIFICATION_RULE` PRIMARY KEY (
	`classification_rule_id`
);

ALTER TABLE `SEARCH_POLICY` ADD CONSTRAINT `PK_SEARCH_POLICY` PRIMARY KEY (
	`search_policy_id`
);

ALTER TABLE `DIAGNOSTIC_SNAPSHOT` ADD CONSTRAINT `PK_DIAGNOSTIC_SNAPSHOT` PRIMARY KEY (
	`diagnostic_snapshot_id`
);

ALTER TABLE `SCENARIO_VERSION` ADD CONSTRAINT `PK_SCENARIO_VERSION` PRIMARY KEY (
	`scenario_version_id`
);

ALTER TABLE `SCENARIO` ADD CONSTRAINT `PK_SCENARIO` PRIMARY KEY (
	`scenario_id`
);

ALTER TABLE `FINANCIAL_ACCOUNT` ADD CONSTRAINT `PK_FINANCIAL_ACCOUNT` PRIMARY KEY (
	`financial_account_id`
);

ALTER TABLE `AI_ANSWER_SOURCE` ADD CONSTRAINT `PK_AI_ANSWER_SOURCE` PRIMARY KEY (
	`ai_answer_source_id`
);

ALTER TABLE `RECURRING_PATTERN` ADD CONSTRAINT `PK_RECURRING_PATTERN` PRIMARY KEY (
	`recurring_pattern_id`
);

ALTER TABLE `LOAN_ACCOUNT` ADD CONSTRAINT `PK_LOAN_ACCOUNT` PRIMARY KEY (
	`loan_account_id`
);

ALTER TABLE `SIMULATION_RUN` ADD CONSTRAINT `PK_SIMULATION_RUN` PRIMARY KEY (
	`simulation_run_id`
);

ALTER TABLE `AUDIT_LOG` ADD CONSTRAINT `PK_AUDIT_LOG` PRIMARY KEY (
	`audit_log_id`
);

ALTER TABLE `SCENARIO_CARD_EXECUTION_MONTH` ADD CONSTRAINT `PK_SCENARIO_CARD_EXECUTION_MONTH` PRIMARY KEY (
	`card_execution_month_id`
);

ALTER TABLE `SCENARIO_CARD_ALLOWED_MONTH` ADD CONSTRAINT `PK_SCENARIO_CARD_ALLOWED_MONTH` PRIMARY KEY (
	`card_allowed_month_id`
);

ALTER TABLE `AI_STRUCTURING_SESSION` ADD CONSTRAINT `PK_AI_STRUCTURING_SESSION` PRIMARY KEY (
	`ai_structuring_session_id`
);

ALTER TABLE `IMPORT_FILE` ADD CONSTRAINT `PK_IMPORT_FILE` PRIMARY KEY (
	`import_file_id`
);

ALTER TABLE `SCENARIO_EVALUATION` ADD CONSTRAINT `PK_SCENARIO_EVALUATION` PRIMARY KEY (
	`scenario_evaluation_id`
);

ALTER TABLE `EXTERNAL_CREDENTIAL` ADD CONSTRAINT `PK_EXTERNAL_CREDENTIAL` PRIMARY KEY (
	`external_credential_id`
);

ALTER TABLE `BACKTEST_RUN` ADD CONSTRAINT `PK_BACKTEST_RUN` PRIMARY KEY (
	`backtest_run_id`
);

ALTER TABLE `SIMULATION_TIMELINE` ADD CONSTRAINT `PK_SIMULATION_TIMELINE` PRIMARY KEY (
	`simulation_timeline_id`
);

ALTER TABLE `SIMULATION_JOB` ADD CONSTRAINT `PK_SIMULATION_JOB` PRIMARY KEY (
	`simulation_job_id`
);

ALTER TABLE `SETTLEMENT_EXPECTATION` ADD CONSTRAINT `PK_SETTLEMENT_EXPECTATION` PRIMARY KEY (
	`settlement_expectation_id`
);

ALTER TABLE `POS_DAILY_SALES` ADD CONSTRAINT `PK_POS_DAILY_SALES` PRIMARY KEY (
	`pos_daily_sales_id`
);

ALTER TABLE `BACKTEST_TIMELINE` ADD CONSTRAINT `PK_BACKTEST_TIMELINE` PRIMARY KEY (
	`backtest_timeline_id`
);

ALTER TABLE `BUSINESS` ADD CONSTRAINT `PK_BUSINESS` PRIMARY KEY (
	`business_id`
);

ALTER TABLE `SIMULATION_RESULT` ADD CONSTRAINT `PK_SIMULATION_RESULT` PRIMARY KEY (
	`simulation_result_id`
);

ALTER TABLE `PROCESSED_EVENT` ADD CONSTRAINT `PK_PROCESSED_EVENT` PRIMARY KEY (
	`event_id`,
	`processor`,
	`processor_version`
);

ALTER TABLE `CASH_FLOW_EVENT` ADD CONSTRAINT `PK_CASH_FLOW_EVENT` PRIMARY KEY (
	`cash_flow_event_id`
);

ALTER TABLE `ANOMALY_DETECTION_POLICY` ADD CONSTRAINT `PK_ANOMALY_DETECTION_POLICY` PRIMARY KEY (
	`anomaly_detection_policy_id`
);

ALTER TABLE `ANNUAL_FINANCIAL_INPUT` ADD CONSTRAINT `PK_ANNUAL_FINANCIAL_INPUT` PRIMARY KEY (
	`annual_financial_input_id`
);

ALTER TABLE `AUTH_IDENTITY` ADD CONSTRAINT `PK_AUTH_IDENTITY` PRIMARY KEY (
	`auth_identity_id`
);

ALTER TABLE `APP_USER` ADD CONSTRAINT `PK_APP_USER` PRIMARY KEY (
	`user_id`
);

ALTER TABLE `ANOMALY_DETECTION` ADD CONSTRAINT `PK_ANOMALY_DETECTION` PRIMARY KEY (
	`anomaly_detection_id`
);

ALTER TABLE `SCENARIO_CARD` ADD CONSTRAINT `PK_SCENARIO_CARD` PRIMARY KEY (
	`scenario_card_id`
);
