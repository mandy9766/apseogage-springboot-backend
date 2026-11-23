# ERD SQL 검증 보고서 — 2026-09-07

> **수정 전 감사 기록**: 아래 판정·줄번호·통계는 최초 검토 시점 기준이다. 사용자 수정 요청 후의 현재 상태는 [문서 수정 결과](DOCUMENT_REMEDIATION_2026-09-07.md)와 [ERD 수정 결과](ERD_REMEDIATION_2026-09-07.md)를 읽는다. evidence의 정적 문서 검사 JSON은 재실행 시 최신 상태로 갱신되며 erd-results는 두 원문 비교를 유지한다.

제공된 ERD는 카드 복수 효과, 비연속 실행 월, 저장·재평가 이력, 백테스트 등 v1.5의 주요 개념을 확장했지만, **현재 형태를 PostgreSQL의 실행 가능한 최종 DDL로 사용할 수는 없다.** 식별자·주석 문법 변환, 물리 제약과 서비스별 스키마 배치, 계좌·POS·AI 대화 계약 보완이 필요하다. 기존 SQL과 제공 원문은 수정하지 않았으며 이 문서는 감사 결과와 후속 인수 조건을 기록한다.

## 1. 검토 대상과 판정 기준

| 항목 | 기준 |
| --- | --- |
| 제공 원문 | [ERD-provided-2026-09-07.sql](input/ERD-provided-2026-09-07.sql), 1,341줄 |
| 제공 원문 SHA-256 | 46a4f2b421dc0a7cb35b2cb6b953ab94b060137594434a8446a8750e8bafd483 |
| 비교 대상 | [기존 ERD 보존본](input/ERD-repository-before-2026-09-07.sql) |
| 기존 파일 SHA-256 | 07b3911fafc93e049436ec692ad19224cef38171f6edb63258c581aca8d281a1 |
| 자동 검사 근거 | [erd-results.json](evidence/erd-results.json) |
| 요구사항 정본 | [Requirements](../requirements/README.md), [통합 요구사항 v1.5](../요구사항%20정의서.md) |
| 계약 기준 | [CURRENT_STATE](../CURRENT_STATE.md), [API 명세](../api-spec/README.md), [Event Contract](../event-contract.md) |
| 목표 저장소 | PostgreSQL 17 계열; 현재 환경 기준 17.11 |
| 변경 범위 | 검증 보고서 작성. SQL 변환·Migration 작성·DB 변경·Git 변경 없음 |

이 보고서의 원문 줄번호는 제공 파일을 기준으로 한다. API 줄번호는 이번 검토 시점의 해당 Markdown 파일 기준이다. API는 현재 REVIEW이며, 아래 지적은 READY 전환 전에 저장 모델과 맞춰야 하는 계약 차이다. 임의 JSON 구조를 확정하거나 새 정책을 승인한 것이 아니다.

P1은 해당 흐름의 구현·연동 또는 물리 DDL 적용 전에 해결해야 하는 문제, P2는 잘못된 데이터·결과를 방지하기 위해 해결할 문제, P3는 구현 오해를 줄이기 위한 문서 정리다. ERD 도구의 중간 export라면 문법·제약 부재는 최종 Migration에서 보완할 수 있다. 다만 export에 주석이 있다는 이유로 실제 DB가 이를 보장한다고 판단해서는 안 된다.

## 2. 실제 수행한 검사

- CREATE TABLE·컬럼·ALTER TABLE PRIMARY KEY를 추출하고 중복 이름, PK 대상 테이블·컬럼 존재 여부를 검사했다.
- SQL 주석에 적힌 UNIQUE와 실제 UNIQUE·CHECK·FK·INDEX·CREATE SCHEMA 선언을 구분해 집계했다.
- 기존 ERD와 테이블 이름을 비교하고 추가·삭제 테이블을 산출했다.
- 정본 Requirement ID 존재 여부와 주요 연결·시나리오·AI 계약을 대조했다.
- ACTIVE 범위와 안전마진은 메모리 반례 계산으로 차이를 확인했다.
- PostgreSQL 17의 공식 식별자·COMMENT·제약 문서를 확인했다.

| 검사 항목 | 기존 ERD | 제공 ERD |
| --- | ---: | ---: |
| 테이블 | 45 | 60 |
| 컬럼 | 605 | 919 |
| PRIMARY KEY 선언 | 45 | 60 |
| FOREIGN KEY / REFERENCES | 0 / 0 | 0 / 0 |
| UNIQUE 선언 | 0 | 0 |
| CHECK 선언 | 0 | 0 |
| 명시적 INDEX 선언 | 0 | 0 |
| CREATE SCHEMA 선언 | 0 | 0 |
| public_id 컬럼 | 0 | 29 |
| inline COMMENT | 224 | 549 |

제공본의 테이블·컬럼·PK 중복 및 미존재 PK 대상은 0건이며 참조한 Requirement ID 중 미존재 ID도 0건이다. UNIQUE를 언급한 컬럼 주석은 22곳이다. 이는 고유 제약 22개가 실제 생성된다는 뜻이 아니며, 한 주석에 둘 이상의 조건이 있는 경우도 있다. 명시적 INDEX 0건은 PRIMARY KEY가 적용되었을 때 PostgreSQL이 생성하는 내부 인덱스까지 0개라는 의미가 아니다.

테이블은 18개 추가·3개 삭제되어 순증 15개다. 추가 테이블은 AI_CONVERSATION, ACCOUNT_VERIFICATION, PASSWORD_RESET_TOKEN, AI_CFO_RUN, SIMULATION_SUGGESTION, SCENARIO_CARD_EFFECT, OPTIMIZATION_CANDIDATE, STORE_PROFILE, OPTIMIZATION_RUN, DIAGNOSTIC_SNAPSHOT, AI_ANSWER_SOURCE, SCENARIO_CARD_EXECUTION_MONTH, SCENARIO_CARD_ALLOWED_MONTH, SCENARIO_EVALUATION, EXTERNAL_CREDENTIAL, ANNUAL_FINANCIAL_INPUT, AUTH_IDENTITY, SCENARIO_CARD다. 삭제된 이름은 SOCIAL_ACCOUNT, SCENARIO_ACTION, LOCAL_CREDENTIAL이다. 삭제 이름의 데이터 이관 성공 여부는 이 SQL만으로 검증하지 않았다.

[기존 스키마 소유 문서](../schema-ownership.md) 21~31줄의 43개라는 집계도 현재 저장소 ERD 45개 및 제공본 60개와 다르다. 최종 소유 배분표를 작성할 때 해당 수치와 테이블 목록을 함께 갱신해야 한다.

## 3. 발견 사항

### ERD-01 · P1 · PostgreSQL에 그대로 실행할 수 없는 문법

**근거:** 원문 1줄부터 테이블·컬럼 식별자에 backtick을 사용하며 3줄 등 컬럼 정의 뒤에 inline COMMENT를 붙인다. 반면 JSONB와 TIMESTAMPTZ는 PostgreSQL 계열 타입이다. PostgreSQL의 인용 식별자는 큰따옴표를 사용하고, 객체 설명은 별도 COMMENT ON 문으로 작성한다. [공식 식별자 문서](https://www.postgresql.org/docs/17/sql-syntax-lexical.html), [공식 COMMENT 문서](https://www.postgresql.org/docs/17/sql-comment.html).

**영향:** 이 파일을 실행 가능한 Migration으로 간주하면 첫 CREATE TABLE부터 적용이 막힌다. export 산출물인 경우에는 물리 DDL 변환 단계가 아직 남았다는 뜻이다.

**요구사항·계약:** [NFR-020·028](../requirements/NFR.md), [스키마 소유 문서](../schema-ownership.md)의 서비스별 DDL 분리 원칙.

**수정 방향:** 이름의 대소문자 정책을 결정한 뒤 PostgreSQL 식별자 문법과 COMMENT ON으로 변환한다. 서비스별 스키마·Migration 배치를 결정하고 주석의 제약도 별도 검토한다. 단순히 backtick만 치환했다고 완료 처리하지 않는다.

**검증 인수 조건:** 격리된 PostgreSQL 17.11 환경에서 빈 DB부터 전체 Migration이 오류 없이 실행되고, 테이블·컬럼·설명·제약이 시스템 카탈로그에서 의도대로 조회되어야 한다. 이번 감사에서는 native psql/docker를 사용할 수 없어 DB 실행을 하지 않았다.

### ERD-02 · P1 · 중복 방지와 공개 ID 유일성이 주석에만 존재

**근거:** 원문 15줄 ALERT.dedup_key, 197줄 SYNC_JOB.idempotency_key, 343~344줄 SOURCE_RECORD의 원본 ID·fingerprint, 533줄 Scenario 버전, 676·688줄 카드 월, 718줄 파일 hash, 825줄 Simulation Job, 1027줄 AuthIdentity가 UNIQUE를 설명하지만 실제 UNIQUE 선언은 0건이다. public_id 컬럼 29개에도 실제 유일 제약이 없다.

**영향:** 물리 DDL에 반영되지 않으면 동시 재요청에서 동일 거래·파일·Job·카드 월이 중복 저장될 수 있고 동일 공개 ID가 여러 행을 가리킬 수 있다. 애플리케이션의 사전 조회만으로 동시성 보장이 성립했다고 볼 수 없다. UNIQUE·FK·CHECK의 실제 선언과 보장은 [PostgreSQL 제약 문서](https://www.postgresql.org/docs/17/ddl-constraints.html)를 기준으로 확인한다.

**요구사항·계약:** [NFR-003](../requirements/NFR.md), [FR-DATA-011](../requirements/FR-DATA.md), [FR-JOB-006](../requirements/FR-JOB.md), [FR-SCN-030](../requirements/FR-SCN.md), [FR-AUTH-008](../requirements/FR-AUTH.md), [BR-019](../requirements/BR.md).

**수정 방향:** 키의 사업장·사용자·소스 범위를 담당자와 합의하고 실제 UNIQUE 또는 조건부 UNIQUE INDEX로 표현한다. nullable 키와 fallback fingerprint의 사용 조건, 공개 ID의 유일 범위를 구체화한다. 550줄 ACTIVE 키는 ERD-07에 따라 범위를 먼저 바로잡는다.

**검증 인수 조건:** 같은 원본·멱등 키·공개 ID·실행 월을 병렬 삽입해 하나의 논리 항목만 남는지 검사한다. 합의한 제약이 PostgreSQL 카탈로그에 존재하고 중복 요청은 기존 결과 재사용 또는 정의된 충돌 응답으로 처리되어야 한다.

### ERD-03 · P2 · 서비스 내부 관계도 물리 FK가 없고 스키마 배치가 미완성

**근거:** 원문에는 60개 PK만 있고 FK·REFERENCES·CREATE SCHEMA가 없다. 예를 들어 276줄 SCENARIO_CARD_EFFECT.scenario_card_id, 675줄 SCENARIO_CARD_EXECUTION_MONTH.scenario_card_id, 530~531줄 SCENARIO_VERSION.scenario_id, 918줄 SIMULATION_RESULT.simulation_run_id는 부모 연결이 필요한 같은 도메인의 관계다.

**영향:** 최종 DDL에 별도 보완이 없으면 존재하지 않는 카드의 효과·실행 월이나 실행 없는 결과를 DB가 거부하지 않는다. 주석의 core/financial/simulation/notification 구분도 실제 테이블 소유·권한 배치를 생성하지 않는다.

**요구사항·계약:** [FR-RES-010](../requirements/FR-RES.md), [BR-034](../requirements/BR.md), [NFR-020](../requirements/NFR.md), [스키마 소유 문서](../schema-ownership.md). 기존 소유 문서는 과거 테이블 목록을 포함하므로 새 60개 전체에 대한 확정 배분표가 필요하다.

**수정 방향:** 소유 서비스 내부의 필수 부모 관계에 대해 FK 및 삭제·갱신 정책을 결정한다. 다른 서비스의 데이터는 기존 정책에 따라 논리 ID와 API·Event·Snapshot으로 연결한다. 이 지적은 서비스 경계를 넘는 물리 FK를 추가하라는 요청이 아니다. 순환·다형 참조 등 FK를 두지 않을 관계에는 검증 책임을 명시한다.

**검증 인수 조건:** 같은 스키마의 필수 부모가 없는 자식 삽입이 거부되고, 삭제 후 보존해야 하는 결과 Snapshot이 유지되어야 한다. 서비스 DB 계정의 쓰기 권한과 최종 소유 배분을 확인한다.

### ERD-04 · P1 · 계좌 소유 확인이 DataSource 생성을 선행 조건으로 삼음

**근거:** 원문 ACCOUNT_VERIFICATION 130~151줄의 data_source_id는 134줄에서 NOT NULL이다. 그러나 신규 연결은 DS-07 → DS-08 → DS-02 순서로 소유 확인을 먼저 만들고 마지막에 DataSource를 생성한다. 검증 사용자 연결과 소비 시점을 나타내는 필드도 없고 상태는 PENDING/VERIFIED/FAILED/EXPIRED뿐이다. 비교로 PASSWORD_RESET_TOKEN은 158줄에 used_at을 둔다.

**영향:** 신규 소유 확인을 저장하려면 계약보다 먼저 DataSource를 만들거나 존재하지 않는 ID를 넣어야 한다. 같은 검증 ID의 사용자·사업장·계좌 결합과 신규/재연결 성공 시 일회 소비를 현재 모델에서 명확히 표현하지 못한다. DS 명세 1062줄은 검증 성공만으로 DataSource를 생성·갱신하지 말라고 하고 1120줄은 동일 사용자·사업장·계좌 결합과 재사용 금지를 명시한다.

**요구사항·계약:** [FR-DATA-024](../requirements/FR-DATA.md), [CURRENT_STATE](../CURRENT_STATE.md)의 계좌 연결·ERD 미반영 계약, [DS 명세](../api-spec/endpoints/ds.md) 256·356·367~368줄, 652·664~665줄, DS-07 952줄 이후.

**수정 방향:** 연결 전 독립 검증 리소스를 저장하고 사용자·사업장·provider·계좌 식별 근거, 만료·시도 횟수·소비 여부를 보존한다. DataSource 연결은 성공 이후에 기록하고 DS-02/DS-04의 생성·갱신과 검증 ID 소비를 원자적으로 처리한다.

**검증 인수 조건:** DataSource가 없는 상태에서 소유 확인 시작·검증이 가능해야 한다. 다른 사용자·계좌의 검증 ID, 만료·이미 사용한 ID는 거절하고 동시 연결 또는 재연결 요청에서는 한 번만 소비되어야 한다.

### ERD-05 · P1 · POS 확인 세션이 폐기된 Webhook 연결 흐름을 유지

**근거:** 원문 POS_LINK_SESSION 164~180줄의 상태는 WAITING/MATCHED/COMPLETED 등이며, 168줄은 서비스 코드를 POS 단말에 입력한다고 설명하고 169~170줄은 설치 Webhook으로 매장을 매칭한다. 현재 POS-05~08이 요구하는 AWAITING_CONFIRMATION, 사용자가 확인한 snapshotVersion, NEW/RECONNECT, 검증 Adapter와 재연결 대상의 결합을 보존하는 계약이 없다. STORE_PROFILE도 373줄에서 data_source_id를 NOT NULL로 요구하므로 사용자 확정 전 후보 Snapshot을 저장하는 관계가 정리되지 않았다. STORE_PROFILE이 존재한다는 사실만으로 세션별로 사용자가 확인한 버전이 고정되지는 않는다.

**영향:** 명시적 사용자 확정 전 연결되거나, 화면에서 확인한 사업장 정보와 실제 생성 대상이 달라질 수 있다. 재연결·신규 연결·Mock/Real 전환의 판정과 과거 DataSource ID 보존도 흔들린다.

**요구사항·계약:** [FR-DATA-023·025](../requirements/FR-DATA.md), [CURRENT_STATE](../CURRENT_STATE.md), [POS 명세](../api-spec/endpoints/pos.md) 108·123~128·226·334·349·408·431~434줄. POS-01~04는 DEPRECATED다.

**수정 방향:** 사용자 서비스 코드 입력 → 후보 Snapshot 확인 → 사용자 확정의 현재 세션 모델로 바꾼다. 명시적 Snapshot 버전과 연결 모드, 검증 Adapter·provider 사업장, 재연결 대상 및 만료·취소 상태를 보존한다. 신규 생성과 기존 ID 재활성화는 확정 트랜잭션에서 수행한다.

**검증 인수 조건:** 사용자 확정 전 DataSource가 생성·재활성화되지 않아야 한다. 확인 후 Snapshot이 바뀌면 재확인을 요구하고 같은 세션 재요청은 멱등해야 한다. 다른 provider 사업장이나 Adapter로 기존 ID를 재활성화할 수 없어야 한다.

### ERD-06 · P1 · AI 대화가 단일 질문·답변 행으로 설계되어 대화·메시지 계약과 충돌

**근거:** 원문 AI_CONVERSATION 25~45줄은 question NOT NULL(33줄), answer 단일 필드(34줄), 한 번의 요청 상태를 가진다. AI-10은 첫 질문 전 빈 대화를 생성하고, AI-11은 하나의 대화에 여러 USER/ASSISTANT 메시지와 AI_ANSWER Job을 연결한다. AI-13은 그 대화의 메시지 수와 마지막 활동·만료 시각을 조회한다. 현재 테이블에는 대화별 불변 allowExternalSources, 메시지 식별·순서·placeholder 및 Job 연결, 마지막 활동·expiresAt의 영속 계약이 드러나지 않는다.

**영향:** 빈 대화를 저장하기 위해 가짜 질문을 넣거나 매 질문마다 새 대화를 만들어야 하며, 기존 질문을 덮어쓰면 복원·목록·비동기 답변 식별·90일 보존 정책을 만족하기 어렵다. 외부 근거 동의가 재접속 후 유지되지 않으면 대화 생성 시 선택한 근거 범위와 달라질 수 있다.

**요구사항·계약:** [FR-AI-021](../requirements/FR-AI.md), [BR-044](../requirements/BR.md), [FR-JOB-001·004](../requirements/FR-JOB.md), [AI 명세](../api-spec/endpoints/ai.md) 1640~1649·1670·1686·1760·1830·1876~1877·1923·2162~2165·2225줄.

**수정 방향:** 대화와 메시지를 구분하는 저장 모델을 확정하고 사용자 메시지·ASSISTANT placeholder·AI_ANSWER Job을 원자적으로 연결한다. 대화별 외부 근거 동의, 마지막 활동, 보존 설정에 따른 만료를 재시작 후에도 복원할 수 있어야 한다. 반드시 관계형 컬럼으로만 구현하라는 뜻은 아니며, JSON 또는 다른 영속 모델이면 구조·버전·조회·원자성 계약을 문서화해야 한다.

**검증 인수 조건:** 빈 대화를 생성한 뒤 두 번 질문해 네 메시지가 같은 conversationId로 복원되어야 한다. 같은 멱등 요청이 같은 메시지·Job ID를 반환하고 외부 근거 비동의 대화에서는 외부 Tool을 호출하지 않아야 한다. 만료된 대화는 복원하지 않고 새 대화를 안내한다.

### ERD-07 · P2 · ACTIVE 유일성의 범위가 사업장에서 매장으로 변경됨

**근거:** 원문 550줄은 매장당 ACTIVE 최대 1개와 UNIQUE(store_id)를 설명한다. [BR-017](../requirements/BR.md) 89줄과 [FR-RES-008](../requirements/FR-RES.md) 53줄은 사업장당 최대 1개다. STORE는 56줄의 business_id로 같은 사업장 아래 복수 매장을 표현한다.

**영향:** 같은 사업장의 서로 다른 두 매장에 ACTIVE를 하나씩 만들면 문서에 적힌 store 단위 유일성을 만족하지만 정본 규칙을 위반한다. 이 문제는 실제 UNIQUE 선언 부재와 별개다.

**수정 방향:** 현재 정본에 따라 business_id 범위로 ACTIVE 유일성을 보장한다. 매장별 ACTIVE를 의도한 제품 변경이라면 요구사항과 Dashboard 적용 결과·알림 범위를 먼저 합의하고 함께 수정해야 한다.

**검증 인수 조건:** business_id=1에 store_id=10과 20이 있을 때 각 매장에 ACTIVE를 동시 지정해도 같은 사업장에 두 ACTIVE가 남지 않아야 한다. 이 두 행을 사용한 메모리 반례에서 store 중복은 0, business 중복은 1임을 확인했다.

### ERD-08 · P2 · 안전마진의 차감 기준이 서로 다름

**근거:** 원문 906줄 BUSINESS.minimum_reserve_balance는 안전마진을 “최저 예상 잔액 - 이 값”이라고 설명한다. 반면 541줄 및 946줄은 운영 유형 floor와 사업장 설정 중 큰 effective_reserve_amount를 사용하고 이것이 안전마진 기준이라고 명시한다. [BR-046](../requirements/BR.md) 118줄과 [FR-SIM-009](../requirements/FR-SIM.md) 50줄을 함께 적용해야 한다.

**영향:** 사업장 설정 100만원, 운영 유형 floor 500만원, 최저 잔액 300만원이면 906줄을 따르면 안전마진 +200만원, 946줄을 따르면 -200만원이다. 같은 결과가 안전하거나 부족한 것으로 반대로 해석될 수 있다.

**수정 방향:** 실행 Snapshot에 고정한 유효 최소 유지 잔액으로 계산 기준을 통일하고 값의 출처를 보존한다. 정본 BR-007의 “사용자 최소 유지 잔액”도 사업장 원설정과 실행 유효값을 혼동하지 않도록 설명을 보완한다.

**검증 인수 조건:** 위 입력에서 안전마진은 유효 기준 500만원을 차감한 -200만원으로 일치해야 하며, 저장 당시 결과는 나중의 사업장 설정 변경으로 덮어쓰지 않는다. 두 계산식의 차이는 실제 메모리 계산으로 확인했다.

### ERD-09 · P3 · 예측 종료 기간 주석이 30일 뒤 추가 12개월로 읽힘

**근거:** 원문 SIMULATION_RUN.horizon_end_at 655줄은 “30일 + 이후 12개월”이라고 설명한다. [FR-SIM-003](../requirements/FR-SIM.md) 44줄은 기준월 포함 향후 12개월이며 처음 30일을 일별로 계산한다.

**영향:** 주석대로 종료일을 만들면 결과의 12개월 축과 카드 허용 월·비교 라벨이 어긋난다.

**수정 방향:** 30일 상세와 기준월 포함 12개월 집계의 중첩 관계를 명시하고 horizon 시작·종료의 포함/배제 규칙을 맞춘다.

**검증 인수 조건:** 2026-09 기준 결과는 2026-09~2027-08의 12개 월 위치를 사용하고 30일 상세를 이유로 13번째 월을 추가하지 않아야 한다.

## 4. 요구사항과 부합하는 구조 및 보류한 판단

카드 본체·복수 효과·실행 월·허용 월의 분리, ScenarioVersion, SAVED_SNAPSHOT/LATEST_REEVALUATION 구분, Engine 후보 결과 참조, 일/월 타임라인, 현금과 부채 분리, 백테스트의 학습·검증 기간과 MAE/WAPE 저장 개념은 존재한다. 구조의 존재가 구현 완료나 데이터 무결성 검증 성공을 뜻하지는 않는다.

AI_STRUCTURING_SESSION은 원문 693줄에서 DEPRECATED로 명시되므로 존재만으로 현재 기능 위반으로 판정하지 않았다. 이미 저장된 이력 보존과 신규 코드의 사용 금지는 구분한다.

input_snapshot, payment_terms, assumption_snapshot 등 JSONB 내부는 제공 자료에 상세 계약이 없어 부재를 단정하지 않았다. 스키마 내부 FK 정책, enum·범위 CHECK, 공개 ID 생성 방식과 이관 절차는 최종 물리 DDL에서 검토해야 한다. 실행 이력의 JSON 구조, 실제 접근권한, 암호화 설정, 트랜잭션 구현은 이번 정적 감사만으로 확인할 수 없다.

관련 정본에는 월별 집계 배열만으로 Cash Gap·최저 잔액까지 재계산하도록 하는 모순도 있다. FR-RES-018과 FR-TWIN-014의 월별 검증을 FR-SIM-004~007의 일별 위험 판정과 구분해야 한다. 첨부 ERD는 DAILY/MONTHLY 타임라인을 모두 갖고 있으므로 이 자체를 “일별 데이터 저장 불가능”으로 판정하지 않았다.

## 5. 테이블 60개 전체 목록

아래 줄번호는 [제공 원문](input/ERD-provided-2026-09-07.sql)의 CREATE TABLE 시작 줄이다. 주요 관계는 테이블·컬럼·주석에서 읽은 **설계 관계**이며 실제 FK는 전체 0건이다. “명시”는 원문 주석이 대상을 직접 적은 경우, “추론”은 컬럼명과 PK·업무 역할에서 연결한 경우다. 부모와 자식의 존재를 설명할 뿐 서비스 소유 확정 또는 DB 제약 적용을 의미하지 않는다.

| 번호 | 테이블 | 원문 시작 줄 | 컬럼 수 | 역할 | 주요 관계·근거 |
| ---: | --- | ---: | ---: | --- | --- |
| 1 | ALERT | 1 | 21 | 인앱 알림과 중복·읽음·임계값 | 명시: BUSINESS, STORE, SCENARIO, ANOMALY_DETECTION. target_type/id는 다형 참조 |
| 2 | AI_CONVERSATION | 25 | 19 | 현재는 질문·답변 요청 기록 | 명시: BUSINESS, STORE, APP_USER, FINANCIAL_TWIN_VERSION. 추론: SCENARIO_VERSION |
| 3 | STORE | 47 | 10 | 사업자 아래 매장과 대표 매장 | 추론: business_id → BUSINESS |
| 4 | ALERT_IMPACT | 60 | 10 | 알림의 판정·금액 변화 | 추론: alert_id → ALERT. 명시: SCENARIO, SIMULATION_RUN |
| 5 | FINANCIAL_TWIN | 73 | 5 | 사업장·매장 Twin 본체 | 명시: BUSINESS, STORE. store 유일성은 주석 |
| 6 | DATA_SOURCE | 81 | 24 | 외부 소스 연결·상태·수집 범위 | 명시: BUSINESS, STORE. 외부 merchant ID는 provider 식별자 |
| 7 | FINANCIAL_TWIN_VERSION | 108 | 19 | 확정 Twin 버전·품질·범위 | 추론: financial_twin_id → FINANCIAL_TWIN |
| 8 | ACCOUNT_VERIFICATION | 130 | 20 | 계좌 소유 확인·시도·만료 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE, FINANCIAL_ACCOUNT |
| 9 | PASSWORD_RESET_TOKEN | 153 | 8 | 일회용 비밀번호 재설정 토큰 | 추론: user_id → APP_USER |
| 10 | POS_LINK_SESSION | 164 | 15 | POS 연결 세션 | 명시: STORE, APP_USER. 추론: DATA_SOURCE. 현재 주석은 구형 Webhook 흐름 |
| 11 | SYNC_JOB | 182 | 28 | Initial·증분 수집 진행·재시도 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE |
| 12 | AI_CFO_RUN | 213 | 17 | 제한된 AI CFO 실행·결과 | 추론: SIMULATION_JOB, SCENARIO, SCENARIO_VERSION, FINANCIAL_TWIN_VERSION |
| 13 | FINANCIAL_TWIN_CASH_FLOW | 233 | 12 | Twin 버전에 고정한 현금흐름 | 추론: FINANCIAL_TWIN_VERSION, source_cash_flow_event_id → CASH_FLOW_EVENT |
| 14 | SIMULATION_SUGGESTION | 248 | 16 | Engine 후보 결과 기반 개선안 | 명시: 후보 SIMULATION_RESULT. 추론: 원결과 SIMULATION_RESULT, SCENARIO_CARD |
| 15 | RECURRING_PATTERN_EVENT | 267 | 4 | 반복 패턴과 근거 거래 연결 | 추론: RECURRING_PATTERN, CASH_FLOW_EVENT |
| 16 | SCENARIO_CARD_EFFECT | 274 | 20 | 카드별 복수 효과·입력·적용 규칙 | 추론: scenario_card_id → SCENARIO_CARD |
| 17 | OPTIMIZATION_CANDIDATE | 297 | 14 | 후보 조건·평가·제약·순위 | 추론: OPTIMIZATION_RUN, SIMULATION_RESULT |
| 18 | NOTIFICATION_PREFERENCE | 314 | 7 | 재평가·알림 동의 | 추론: user_id → APP_USER |
| 19 | SETTLEMENT_MATCH | 324 | 12 | 예정 정산과 실제 입금 대사 | 추론: SETTLEMENT_EXPECTATION, CASH_FLOW_EVENT, BUSINESS |
| 20 | SOURCE_RECORD | 339 | 16 | 원본 거래·행과 중복 방지 근거 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE, FINANCIAL_ACCOUNT, IMPORT_FILE |
| 21 | BUSINESS_MEMBER | 358 | 8 | 사업장 접근 구성원 | 추론: BUSINESS, APP_USER |
| 22 | STORE_PROFILE | 369 | 19 | POS 제공 사업장 정보·확인 Snapshot | 명시: BUSINESS, STORE, APP_USER. 추론: DATA_SOURCE |
| 23 | USER_IDENTITY | 391 | 12 | 본인인증·보호된 CI 연결 근거 | 추론: user_id → APP_USER. provider 인증 ID는 외부 식별자 |
| 24 | FINANCIAL_TWIN_ASSUMPTION | 406 | 12 | Twin 버전의 장기 가정 | 추론: FINANCIAL_TWIN_VERSION. 명시: 생성 APP_USER |
| 25 | OUTBOX_EVENT | 421 | 13 | 업무 이벤트 발행 대기·재시도 | aggregate_type/id는 다형 식별. 서비스별 소유·업무 트랜잭션 결합 결정 필요 |
| 26 | FINANCIAL_TWIN_PATTERN | 437 | 12 | Twin 버전에 고정한 반복 패턴 | 추론: FINANCIAL_TWIN_VERSION, source_recurring_pattern_id → RECURRING_PATTERN |
| 27 | OPTIMIZATION_RUN | 452 | 14 | 탐색 실행·버전·재탐색 | 명시: FINANCIAL_TWIN_VERSION. 추론: SIMULATION_JOB, SCENARIO_VERSION, SEARCH_POLICY |
| 28 | CLASSIFICATION_RULE | 469 | 11 | 사용자 확정 거래 분류 규칙 | 명시: BUSINESS, 생성 APP_USER |
| 29 | SEARCH_POLICY | 483 | 13 | 고정·허용 변수·선호·탐색 상한 | 추론: scenario_version_id → SCENARIO_VERSION |
| 30 | DIAGNOSTIC_SNAPSHOT | 499 | 27 | 실제 진단·가용 현금·30일 전망 | 명시: BUSINESS, STORE. 추론: FINANCIAL_TWIN_VERSION |
| 31 | SCENARIO_VERSION | 529 | 13 | 카드·정책을 묶는 계획 버전 | 명시: 기준 FINANCIAL_TWIN_VERSION, 생성 APP_USER. 추론: SCENARIO |
| 32 | SCENARIO | 545 | 13 | 계획 이름·생명주기·현재 버전 | 명시: BUSINESS, STORE, APP_USER, SCENARIO_VERSION, 복제 원본 SCENARIO |
| 33 | FINANCIAL_ACCOUNT | 561 | 17 | 현금·부채 계좌와 잔액 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE |
| 34 | AI_ANSWER_SOURCE | 581 | 11 | AI 답변의 출처·기간·신선도 | 추론: ai_conversation_id → AI_CONVERSATION |
| 35 | RECURRING_PATTERN | 595 | 15 | 반복 수입·비용 후보와 확정 | 명시: BUSINESS, STORE |
| 36 | LOAN_ACCOUNT | 613 | 19 | 대출 원금·이자·상환 조건 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE |
| 37 | SIMULATION_RUN | 635 | 22 | Engine 실행·입력 Snapshot | 명시: FINANCIAL_TWIN_VERSION, baseline SIMULATION_RUN. 추론: SIMULATION_JOB, SCENARIO_VERSION |
| 38 | AUDIT_LOG | 660 | 10 | 행위·변경 전후·요청 추적 | 추론: BUSINESS, APP_USER. target_type/id는 다형 참조 |
| 39 | SCENARIO_CARD_EXECUTION_MONTH | 673 | 9 | 비연속 실행 월·선택·승인 | 추론: scenario_card_id → SCENARIO_CARD |
| 40 | SCENARIO_CARD_ALLOWED_MONTH | 685 | 4 | 자동 배치 허용 월 목록 | 추론: scenario_card_id → SCENARIO_CARD |
| 41 | AI_STRUCTURING_SESSION | 692 | 18 | DEPRECATED 자연어 구조화 이력 | 명시: BUSINESS, APP_USER, STORE. 추론: SCENARIO_VERSION. 신규 사용 제외 |
| 42 | IMPORT_FILE | 713 | 20 | 업로드 파일·hash·처리 상태 | 명시: BUSINESS, STORE, 업로더 APP_USER. 추론: DATA_SOURCE, SYNC_JOB |
| 43 | SCENARIO_EVALUATION | 736 | 16 | 저장 당시·최신 재평가 이력 | 명시: FINANCIAL_TWIN_VERSION, 이전 SCENARIO_EVALUATION. 추론: SCENARIO, SCENARIO_VERSION, SIMULATION_RUN, SIMULATION_RESULT |
| 44 | EXTERNAL_CREDENTIAL | 755 | 15 | 암호화 연결정보·폐기·만료 | 명시: BUSINESS, APP_USER. 추론: DATA_SOURCE |
| 45 | BACKTEST_RUN | 773 | 23 | 학습·검증 기간·MAE/WAPE·버전 | 추론: simulation_run_id → SIMULATION_RUN |
| 46 | SIMULATION_TIMELINE | 799 | 13 | 일/월 실제·기본 예상·계획 배열 | 추론: simulation_run_id → SIMULATION_RUN |
| 47 | SIMULATION_JOB | 815 | 26 | 장기 계산 접수·상태·멱등성 | 명시: BUSINESS, STORE, 요청 APP_USER. 추론: SCENARIO_VERSION |
| 48 | SETTLEMENT_EXPECTATION | 844 | 17 | 정산 예정액·일자·상태 | 명시: BUSINESS, STORE. 추론: SOURCE_RECORD, CASH_FLOW_EVENT |
| 49 | POS_DAILY_SALES | 864 | 17 | POS 일별 매출·취소·주문 집계 | 명시: BUSINESS, STORE. 추론: DATA_SOURCE, SOURCE_RECORD. 현금입금과 별도 |
| 50 | BACKTEST_TIMELINE | 884 | 14 | 기간별 예측·실제·잔액 차이 | 추론: backtest_run_id → BACKTEST_RUN |
| 51 | BUSINESS | 901 | 12 | 사업장·소유자·최소 유지 설정 | 추론: owner_user_id → APP_USER |
| 52 | SIMULATION_RESULT | 916 | 31 | 위험·회복·기여도·요약 결과 | 추론: simulation_run_id → SIMULATION_RUN |
| 53 | PROCESSED_EVENT | 950 | 7 | Consumer 이벤트 멱등 처리 | event_id는 메시지 식별자. Consumer·서비스 소유 범위 합의 필요 |
| 54 | CASH_FLOW_EVENT | 960 | 28 | OBSERVED/EXPECTED/PLANNED/SCENARIO 현금흐름 | 명시: BUSINESS, STORE. 추론: SOURCE_RECORD |
| 55 | ANOMALY_DETECTION_POLICY | 991 | 16 | 이상 변화 임계값·쿨다운 | 명시: BUSINESS, STORE |
| 56 | ANNUAL_FINANCIAL_INPUT | 1010 | 11 | 연도별 매출·부가세 보조 입력 | 명시: BUSINESS, STORE, 생성 APP_USER. Medium 확장 |
| 57 | AUTH_IDENTITY | 1024 | 13 | LOCAL·TOSS·KAKAO 인증 수단 | 추론: app_user_id → APP_USER. provider_user_id는 제공자 식별자 |
| 58 | APP_USER | 1040 | 7 | 내부 사용자 계정 | 여러 인증 수단·사업장의 부모로 추론 |
| 59 | ANOMALY_DETECTION | 1050 | 22 | 규칙 기반 이상 변화·처리 이력 | 명시: BUSINESS, STORE, 연결 SCENARIO_CARD. 추론: ANOMALY_DETECTION_POLICY, FINANCIAL_TWIN_VERSION |
| 60 | SCENARIO_CARD | 1075 | 22 | 계획 카드·잠금·실행 방식 | 추론: scenario_version_id → SCENARIO_VERSION. preset_id는 라이브러리 코드 |

## 6. 후속 작업 순서와 검증 제한

1. ERD-04~06의 계좌·POS·AI 저장 계약을 API 소비자와 합의하고 ERD-07의 사업장 범위를 확정한다.
2. 서비스 소유 배분과 스키마·이관 계획을 정한 뒤 PostgreSQL 물리 DDL을 작성한다.
3. 유일성·FK·CHECK·조회 인덱스와 원자적 갱신을 반영하고 ERD-08~09의 계산 주석을 정리한다.
4. 빈 DB Migration, 동시 중복 요청, 계좌·POS 확인 경계, AI 대화 복원·만료, 저장 결과 보존 시나리오를 실제 실행한다.
5. API·ERD·Migration·검증 결과를 함께 검토한 뒤 해당 계약을 READY로 전환한다.

이번 결과는 정적 구조 분석, 문서 교차검토 및 작은 반례 계산에 한정된다. DB 파서·서버에 실제 SQL을 적용하지 않았으며 운영 DB, Migration 이력, 인덱스 성능, 데이터 이관, 개인정보 저장값, API 구현의 트랜잭션·권한 처리는 검증하지 않았다. 위 인수 조건은 앞으로 수행할 검사이며 통과했다고 표시하지 않는다.
