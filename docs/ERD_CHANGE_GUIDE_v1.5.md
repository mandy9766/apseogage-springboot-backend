# ERD 변경 가이드 v1.5

갱신일: 2026-09-09. 상태: REVIEW. [docs/ERD.sql](ERD.sql)은 사용자 첨부본을 기준으로 PostgreSQL 문법과 현재 계약 차이를 보완한 검토용 DDL이다. 기존의 SCENARIO_ACTION 기반 변경 제안은 [이전 가이드 원문](reviews/input/ERD_CHANGE_GUIDE_v1.5-before-2026-09-07.txt)으로 보존했다.

챗봇은 **동기 응답·대화 미저장**이다(FR-AI-021·BR-044, 2026-09-09 사용자 재확인). 현재 ERD에서 제거된 `ai_conversation`·`ai_message`·`ai_answer_job`·`ai_answer_source`를 다시 추가하지 않는다. 네 테이블은 적용된 적이 없다는 [스키마 소유 문서](schema-ownership.md)의 기록을 유지하며, 이 안내 수정은 DB 삭제나 Migration 실행을 뜻하지 않는다. 과거 리뷰의 대화 저장 제안은 당시 검토 이력으로만 읽는다.

## 현재 반영 상태

2026-09-16 / BE-018 리뷰 보완: `ERD.sql`에 Financial V13의 반복비 스냅샷 완전성 플래그와
패턴 공개 ID·효력 구간을 반영했다. 기존 버전은 false로 보존하며 현재 반복비로 소급 복원하지
않는다. `average_amount` 복사값은 사용자 확정 금액을 우선한다. 기존 migration은 변경하지
않고 운영 DB 적용도 하지 않았다. [변경 Spec](specs/2026-09-16-twin-snapshot-review-fixes-be258.md).

| 영역 | 검토 DDL의 구조 | 적용 전 확인 |
| --- | --- | --- |
| 카드 | SCENARIO_CARD → EFFECT / EXECUTION_MONTH / ALLOWED_MONTH | API effectId·월 집합·반복·결제 조합을 [효과 계약](api-spec/card-effect.md)과 매핑 |
| 계획·결과 | SCENARIO_VERSION, SCENARIO_EVALUATION, SIMULATION_RESULT | 불변 버전과 저장 당시 결과·최신 평가 분리 |
| 계좌 인증 | 연결 전 NULL data_source_id, 사용자·계좌 HMAC·만료·used_at | DS-02/04에서 소유·만료 확인 후 조건부 일회 소비 |
| POS | 신규/재연결 모드·Adapter·대상 연결·확인 Snapshot 버전 | POS-08의 재검증·확정·연결을 같은 트랜잭션으로 처리 |
| AI 질의응답 | 대화·메시지·답변 Job·출처 저장 테이블 없음 | AI-14 범위 조회 → AI-11 동기 응답. 출처는 응답으로 전달하고 대화는 화면 세션에만 유지. 서버 목록·복원·삭제·Job 폴링 없음 |
| Job | 범위별 멱등키+요청 해시, 재평가 ScenarioVersion·Twin·Engine 키 | [Event Contract](event-contract.md)의 durable 접수 및 원자 Outbox |
| 물리 제약 | 같은 스키마 FK, Unique/부분 Unique Index, CHECK | 다른 서비스 ID는 논리 참조와 권한 검사 |

## 현재 정책과 저장 매핑 확인

2026-09-09 사용자가 양쪽 담당자의 동의를 전달하고 V2 반영을 승인했다. 아래 네 항목의 저장 매핑을 [구현 Spec](specs/2026-09-09-simulation-storage-mapping.md)으로 고정한다. 전체 API READY 승인이나 운영 DB 반영을 뜻하지 않는다.

| 정책·요구사항 | 문서의 확정 기준 | 현재 DDL에서 확인한 부분 / 남은 매핑 |
| --- | --- | --- |
| 실행 월·회차 길이 — FR-SCN-030, BR-047 | `executionMonths`는 비연속 회차 시작 월, `runDurationMonths`는 한 회차의 길이 | 월 집합은 기존 테이블 유지. `scenario_card.run_duration_months` INT NULL 추가, 1~12·기본값 없음 |
| 효과 기간 — BR-047 | 직접 효과와 `FIRST_EXECUTION` 나비효과를 구분하고 상대 시작·지속 기간으로 복원 | `scenario_card_effect.period_anchor` VARCHAR(20) NULL 추가. FIRST_EXECUTION / EACH_EXECUTION, 기존 start_offset_month·duration_months 재사용. 기존 NULL은 재확인 대상 |
| 결과 기간 — FR-SIM-022 | 기준월 포함 12개월. 30일 진단 뒤에 12개월을 덧붙이지 않음 | `simulation_run.horizon_start_at/end_at`은 존재. 2026-09-09 `simulation_timeline.granularity` 주석을 12개월 전망과 첫 30일 상세가 겹치는 것으로 교정 |
| 저장·재평가 — BR-048 | ACTIVE만 자동 재평가. SAVED는 저장 당시 결과를 보존하고 상세 진입·요청 시 최신 평가를 별도 생성 | `scenario.status`, `scenario_evaluation.evaluation_type/trigger_type`과 ACTIVE 유일성 제약으로 구분. 목록 조회는 재평가 요청 아님 |
| 운영 유형 — BR-040, BR-046 | `KEEP_RESERVE` / `MAX_REVENUE`; 목표 미달과 실제 현금 부족 분리 | `scenario_version.operating_policy` JSONB NULL 추가. 결과에는 `simulation_result.assumption_snapshot.operatingPolicy`로 정책 복사, `profile_evaluation`에 API goalEvaluation 객체 저장. 옛 유형·JSON은 그대로 보존 |

API와 인수 예시는 [v6 계약](api-spec/prototype-v6.md), [최종 반영 기준](PROTOTYPE_FINAL_ALIGNMENT.md)을 따른다. 저장 위치와 NULL·Snapshot·구형 입력 이행은 [v6 계약의 저장 매핑](api-spec/prototype-v6.md#8-물리-저장-매핑--2026-09-09-합의)을 사용한다. 후속 CRUD/Engine 구현에서는 실제 저장·조회 어댑터와 실행 전 검증을 별도로 완성한다.

## 적용 순서

1. [ERD 수정 결과](reviews/ERD_REMEDIATION_2026-09-07.md)와 [스키마 소유 배분](schema-ownership.md)을 검토한다.
2. 관련 API 소비자와 필드·Enum·원자성 계약을 합의해 READY로 전환한다.
3. 실제 PostgreSQL 17.11 빈 DB에서 DDL을 재검증하고 기존 DB와 차이를 분석해 별도 Migration 및 데이터 변환·롤백 계획을 작성한다. 현재 파일을 기존 DB에 직접 실행하지 않는다.
4. Backend Entity·접수·Consumer·조회·재시도 구현과 동시 요청/Redis 유실/Replay 검증을 완료한다.

2026-09-09 후속 승인으로 Simulation의 `V2__add_v6_storage_mapping.sql`을 추가하고 검토 ERD의 컬럼·제약·주석을 맞췄다. 413의 서비스별 V1과 고정 아키텍처는 보존했다. 실제 검증은 격리된 PostgreSQL Testcontainer에서 수행하며 공용/개발/운영 DB에는 적용하지 않는다. 커밋·푸시·배포는 별도 승인 대상이다.
