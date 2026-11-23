# ERD 수정 결과와 적용 과제

수정일: 2026-09-07. 상태: **PostgreSQL REVIEW DDL**. [현재 ERD.sql](../ERD.sql)은 사용자 첨부본을 바탕으로 문법·구조·핵심 제약을 보완한 빈 DB용 정의서다. 기존 DB에 적용할 Migration이나 승인된 최종 스키마가 아니다.

## 원문과 변경 범위

| 자료 | 역할 |
| --- | --- |
| [첨부 원문](input/ERD-provided-2026-09-07.sql) | 사용자 제공 60테이블·919컬럼. 바이트 그대로 보존 |
| [기존 저장소 ERD](input/ERD-repository-before-2026-09-07.sql) | 수정 전 45테이블·605컬럼 보존본 |
| [최초 ERD 감사](ERD_REVIEW_2026-09-07.md) | 원문 기준 9개 지적·60테이블 목록 |
| [현재 ERD](../ERD.sql) | PostgreSQL 스키마·실제 제약을 추가한 수정본 |
| [스키마 소유](../schema-ownership.md) | 4개 스키마의 현재 전체 테이블·컬럼 수 |
| [생성 manifest](evidence/erd-remediation-manifest.json) | 원문/생성본 SHA-256, 테이블·컬럼·제약 집계 |

62개 논리 모델은 첨부 60개에 AI_MESSAGE·AI_ANSWER_JOB을 추가한 수치다. OUTBOX_EVENT·PROCESSED_EVENT 두 템플릿을 core·financial·simulation·notification 각각에 두어 업무 변경과 같은 트랜잭션으로 처리하므로 물리 테이블은 68개다. 이 중 AI_STRUCTURING_SESSION은 폐기 기능의 이력 보존용으로만 남겼다.

## 지적별 수정

| 지적 | 수정 내용 |
| --- | --- |
| ERD-01 | MySQL 백틱과 inline COMMENT를 PostgreSQL 소문자 식별자·COMMENT ON으로 변환. 4개 CREATE SCHEMA와 단일 생성 트랜잭션 사용 |
| ERD-02 | 공개 ID, 외부 인증 계정, 사업장 회원, 거래 원본, 파일, 카드 실행 월, Job 멱등 범위 등 실제 Unique/부분 Unique Index 추가 |
| ERD-03 | 같은 소유 스키마 FK·조회 인덱스 추가. 타 서비스 ID는 논리 참조로 보존 |
| ERD-04 | ACCOUNT_VERIFICATION.data_source_id를 nullable로 변경. 요청 사용자·계좌 HMAC·Provider·Adapter·만료·used_at 추가 |
| ERD-05 | POS 세션의 원문 코드·설치 Webhook 필드를 제거하고 NEW/RECONNECT·Adapter·확인 Snapshot·재연결 대상 저장. STORE_PROFILE은 연결 전 저장 가능 |
| ERD-06 | 대화 Context와 메시지·답변 Job 분리. 출처를 개별 답변에 결합. 동의·보존 만료·답변 상태·근거 복원 필드 추가 |
| ERD-07 | ACTIVE 유일 범위를 store_id에서 business_id로 수정 |
| ERD-08 | 사용자 희망 잔액과 실행 시 유효 잔액 Snapshot 구분. safety_margin과 maximum_shortfall 식 검증 |
| ERD-09 | 30일 상세와 12개월 축이 겹치는 기간임을 명시하고 월 offset을 0~11로 제한 |

## API 저장 매핑

| API 계약 | 저장 기준 |
| --- | --- |
| CARD effectId | scenario_card_effect.public_id. 내부 BIGINT와 구분 |
| executionMonths / allowedMonths | 월 첫날 DATE의 자식 행. 각 카드·월 유일 |
| 반복·결제·상대 기간 | recurrence, payment_terms, start_offset_month, duration_months. JSON 내부 조합은 [효과 계약](../api-spec/card-effect.md)의 DTO 검증 필요 |
| CARD-06 후보 | 저장하지 않는 PREVIEW. CARD-07 승인에서 버전·잠금·허용 월을 재검증하고 원자 반영 |
| DS-07·08 verificationId | account_verification.public_id. 연결 전 data_source_id/used_at은 NULL |
| POS-05·06 Snapshot | pos_link_session의 snapshot_version과 store_profile의 복합 FK. Snapshot 변경 시 새 확인 버전으로 사용자 재확인 |
| AI-10 conversation | 빈 메시지 목록 허용. basis_snapshot은 고정한 Twin/계획 근거, title은 최초 질문 후 설정 가능 |
| AI 외부 자료 동의 | allow_external_sources + external_sources_consented_at. 생성 후 변경은 새 대화로 처리 |
| AI-12 status / 보존 | expires_at이 지나면 410. 유효한 대화는 API에서 ACTIVE로 표현. updated_at과 expires_at은 활동 시 같은 트랜잭션으로 갱신 |
| AI-12 replyToMessageId / generation | ai_answer_job의 user_message_id·assistant_message_id와 상태를 조회. 두 메시지는 같은 대화의 FK로 묶음 |
| AI-12 sources / metrics.sourceIds | ai_answer_source의 source_id는 메시지 내 유일. provider·기간·갱신·조회 시각과 source_metadata의 지역/자료/reference/navigation 보존 |
| Job 공개 ID | public_id VARCHAR(40). 기존 simulation_job.public_job_id UUID의 데이터 변환은 별도 Migration 과제 |
| RES-04 재평가 재사용 | business_id + 불변 scenario_version_id + twin_version_id + engine_version 의미 키. HTTP 멱등 키·요청 해시와 별도로 적용 |

JSON 필드는 무검증 저장소가 아니다. API 계약의 필수 필드·Enum·근거 ID 참조를 검증한 Snapshot만 저장한다. 현재 DDL의 범용 CHECK만으로 JSON 계약이 모두 검증되지는 않는다.

## 서비스에서 반드시 구현할 트랜잭션

### 계좌 인증 소비

서비스는 사용자·사업장·Provider·Adapter·계좌 HMAC을 비교하고, 만료 전 VERIFIED 행에 `used_at IS NULL` 조건으로 UPDATE한다. 성공한 한 행만 DS-02/04 연결 생성·재활성화와 같은 트랜잭션에서 소비한다. 실패 시 전체 롤백한다. CHECK는 소비된 행의 값 관계를 보장할 뿐 used_at을 임의로 되돌리는 모든 SQL을 금지하는 장치는 아니다.

### POS 확인

세션을 잠그고 요청 사용자·사업장·Store·모드·Provider·Adapter·외부 사업장·Snapshot·만료를 확인한다. RECONNECT는 기존 실패/해제 DataSource만 재활성화한다. 사용자 확인·연결 ID·Snapshot 확정·COMPLETED를 함께 저장한다. Snapshot FK만으로 Provider/권한 비교를 대신하지 않는다. Mock↔Real 전환은 별도 DataSource다.

### AI 답변

대화 접근·만료·외부 자료 허용을 검증하고 질문·ASSISTANT placeholder·Job·Outbox를 함께 저장한다. 같은 요청은 기존 Job을 반환한다. 진행 중인 같은 대화의 다른 질문은 AI_ANSWER_ALREADY_RUNNING 계약을 적용한다. 메시지 역할과 출처의 ASSISTANT 소속, 대화와 Job의 business/store/user 일치도 서비스 트랜잭션에서 검증한다. FK는 같은 대화 연결을 보장하지만 모든 권한·역할 조합까지 보장하지 않는다.

### Job 접수·재평가

operation_scope는 서버가 연산과 대상 자원으로 정규화한다. 같은 business/scope/key의 요청 해시가 다르면 409, 같으면 기존 Job을 재사용한다. 소유 서비스는 Job과 Outbox를 같은 트랜잭션으로 저장한 뒤 Public API가 202를 반환한다. Redis 유실에도 DB 접수가 기준이다. 소비자는 새 Job ID를 조용히 버리지 않고 이미 접수된 Job을 처리한다. 재평가 Unique 충돌은 동일 입력의 기존 Job 재사용이며 FAILED/CANCELLED는 Job 계약의 재시도 가능 여부를 따른다.

이 설계는 [Event Contract](../event-contract.md) 5절과 함께 REVIEW 대상이다. 기존 Backend의 Redis 선점·낙관 QUEUED·Consumer 코드는 이번 작업에서 바꾸지 않았다.

## 실행 검증과 한계

[postgres-results.json](evidence/postgres-results.json)에 격리 실행 결과를 기록했다. PGlite 0.5.8의 PostgreSQL 18.3에서 68개 테이블 생성, PK 68개·FK 83개·CHECK 49개·Unique 제약 60개를 확인했다. 부분 Unique Index는 Unique 제약 카탈로그 집계에 포함하지 않으며 생성 manifest/DDL에서 별도 확인한다.

검증 28건은 공개 ID/ACTIVE/원본 거래/실행 월 중복 거부, 잘못된 FK, 연결 전 인증·POS Snapshot, 인증 조건부 소비, 빈 AI 대화·복수 메시지·중복 답변 Job, 사업장/연산별 멱등 범위, 수정 버전별 재평가, 안전마진을 포함한다.

이번 실행은 단일 세션의 임시 메모리 DB다. 목표 PostgreSQL 17.11 네이티브 실행, 기존 데이터 Migration, 서비스 통합, 병렬 요청 경쟁, Redis 유실·Kafka Replay 검증은 수행하지 않았다. 원본 ERD 실행은 SQLSTATE 42601로 실패했고 수정 DDL은 실행됐다. 따라서 문법·검증 사례 통과와 운영 적용 완료를 구분한다. PostgreSQL 17의 [제약 문서](https://www.postgresql.org/docs/17/ddl-constraints.html)와 [CREATE TABLE](https://www.postgresql.org/docs/17/sql-createtable.html)을 사용한 설계이며, 목표 버전 검증은 별도로 필요하다.

## 재현과 적용 순서

저장소 루트에서 생성기를 실행하면 보존 원문에 명시적인 수정 규칙을 적용해 ERD.sql과 manifest를 재생성한다. 직접 DDL을 고치면 재생성 때 덮어써지므로 생성기도 함께 수정한다.

```powershell
node docs/reviews/tools/generate-review-erd.cjs
node docs/reviews/tools/validate-postgres.cjs <설치한-@electric-sql/pglite-패키지-경로>
```

검증 도구는 지정한 로컬 PGlite 패키지를 사용하며 실제 서비스 DB 연결 문자열을 받지 않는다. 이 검토에서는 프로젝트 worktree 외부의 감사 도구 폴더에 PGlite 0.5.8을 설치했고 프로젝트의 package manifest/lockfile은 변경하지 않았다. 별도 환경의 패키지 설치 방법은 [PGlite 문서](https://pglite.dev/docs/)를 참조한다.

적용 전에는 관련 API 계약 승인, 실제 PostgreSQL 17.11 검증, 기존 데이터의 ID·인증/POS 상태·대화 이전 설계, 중복 데이터 정리, Entity·서비스 구현과 롤백 가능한 Migration 검토가 필요하다. 이번에는 문서와 검토 DDL만 수정했고 실제 DB·Backend·운영 Migration·Git 커밋/푸시는 변경하지 않았다.
