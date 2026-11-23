# 앞서가게 문서 안내

> 최신 참고본: `앞서가게 프로토타입 (오프라인).html` (2026-09-08). [최종 추가 반영 기준](PROTOTYPE_FINAL_ALIGNMENT.md)을 함께 적용한다. v6 계산 정책은 유지하며 인라인 금액 편집·배치 메모·Preview 표시를 보완했다.

이 문서는 팀원과 새로운 작업 세션이 같은 기준에서 시작하도록 문서의 읽는 순서와 권한을 정리한다.

기본 예상·공헌이익·나비효과를 개발할 때는 [팀 공통 계산 정책](FINANCIAL_SIMULATION_POLICY.md)을 먼저 읽는다. 원두 교체 등 계산 예시, 사용자 입력, 예측 검증, 미결정 항목을 함께 정리했다. HTTP 보완 필드는 [계산 계약 보완안](api-spec/financial-calculation.md)에서 `REVIEW`로 관리한다.

최신 화면·제품 변경은 [LocalFlow-v6 반영 기준](PROTOTYPE_V6_ALIGNMENT.md)과 [v6 API 연결 규칙](api-spec/prototype-v6.md)을 함께 읽는다. 요구사항 버전 v1.5/기존 ID를 유지한 2026-09-08 개정이다. 원격 Develop 인프라 v53의 변경을 이전 작업 디렉터리 기준으로 되돌리지 않는다.

## 새 작업을 시작할 때

시연·운영 준비는 [QA-008 시연 운영 안내](operations/QA008_DEMO_RUNBOOK.md)와
[배포 리허설 기록 양식](operations/QA008_REHEARSAL_RECORD.md)을 사용한다. 문서 준비와 실제 배포 인수는 구분한다.

다음 순서로 필요한 범위까지만 읽는다.

1. [현재 개발 기준](CURRENT_STATE.md)에서 적용 버전, 확정 결정, 폐기 기능과 문서 상태를 확인한다.
2. [Requirements 안내](requirements/README.md)에서 담당 영역의 FR·NFR·BR 정본을 찾는다.
3. [요구사항 정의서 v1.5](요구사항%20정의서.md)에서 서비스 범위, 전체 흐름, 화면과 E2E 인수 시나리오를 확인한다.
4. HTTP 작업은 [API 명세](api-spec/README.md), 비동기 작업은 [Event Contract](event-contract.md)를 확인한다.
5. 서비스 경계와 배포 구조를 이해할 때 [아키텍처 v53](아키텍쳐_v2.html)를 배경 자료로 확인한다.
6. 중요한 구현은 [SDD 가이드](SDD%20가이드.md)에 따라 짧은 작업 Spec을 먼저 작성한다.

## 문서 권한 순서

문서가 충돌하면 아래 순서를 적용하고, 충돌을 임의로 조합하지 않는다.

1. 현재 승인된 작업 범위와 `docs/requirements/`의 FR·NFR·BR
2. `docs/요구사항 정의서.md`의 서비스 범위·사용자 흐름·E2E 인수 기준
3. `READY` 상태인 HTTP API 계약과 현재 Event Contract
4. 서비스 경계·운영 구조를 설명하는 아키텍처 문서
5. 기획서, 회의 기록, 프로토타입, 과거 디자인 비교 자료

코드와 테스트는 현재 구현 상태를 보여 주지만 요구사항을 자동으로 변경하지 않는다. 코드·API·이벤트·요구사항이 충돌하면 구현 전에 위치와 영향을 보고하고 담당자 합의를 받는다.

## v1.5 기준 문서 상태

| 영역 | 기준 문서 | 현재 상태 | 사용 원칙 |
| --- | --- | --- | --- |
| 기능·품질·업무 규칙 | [`requirements/`](requirements/README.md) | FR·NFR·BR 292건 | Requirement ID의 정본 |
| 통합 기획·인수 | [`요구사항 정의서.md`](요구사항%20정의서.md) | v1.5 | 범위·흐름·화면·E2E 확인 |
| HTTP API | [`api-spec/`](api-spec/README.md) | 124건 등록, 활성 110건 `REVIEW`, 14건 `DEPRECATED` | `READY`만 최종 구현·연동 계약으로 사용 |
| API·구현 담당 | [`API_WORK_ASSIGNMENT.md`](API_WORK_ASSIGNMENT.md) | 110개 활성 API와 구현 업무 분담 | 계약 책임과 실제 구현 책임을 구분해 확인 |
| 비동기 메시지 | [`event-contract.md`](event-contract.md) | Living Document | Producer·Consumer·버전·멱등성 함께 확인 |
| 데이터 모델 | [ERD.sql](ERD.sql), [스키마 소유](schema-ownership.md) | PostgreSQL REVIEW 검토본 | 서비스별 V1·Simulation V2 파일 반영, 공용/운영 DB 적용은 별도 |
| 구조 배경 | [`아키텍쳐_v2.html`](아키텍쳐_v2.html) | **v53. 현재 기준** | 정본과 충돌하는 이전 흐름은 채택하지 않음 |
| 구조 배경 (이전) | [`아키텍쳐.html`](아키텍쳐.html) | v41. 참고용 | v53 이 대체함 — 구현 기준으로 쓰지 않음 |
| 화면 탐색 | [`prototypes/`](prototypes/README.md) | 참고 자료 | 제품 동작이나 API 계약을 확정하지 않음 |

## 변경 시 함께 확인할 문서

| 변경 내용 | 함께 확인할 문서 |
| --- | --- |
| 외부 동작·인수 기준 | 관련 `FR-*.md`, `NFR.md`, `BR.md`, 통합 요구사항 |
| HTTP 요청·응답·오류 | `api-spec/common.md`, 대상 endpoint 문서, 소비자 코드 |
| 담당 API·업무 경계 | `API_WORK_ASSIGNMENT.md`, 통합 요구사항의 구현 업무 상세 |
| Kafka Topic·Payload | `event-contract.md`, Producer와 모든 Consumer |
| 계산식·상태 전이 | 관련 FR·BR, Engine 테스트와 결과 계약 |
| 카드·시나리오 화면 흐름 | `FR-SCN.md`, `FR-SIM.md`, 카드·시나리오·시뮬레이션 API |
| ACTIVE·SAVED 재평가 | `FR-RES.md`, `FR-ALERT.md`, `res.md`, Job·Event 계약 |
| AI 설명·질의응답 | `FR-AI.md`, `ai.md`, 안전한 Tool 입력과 출처 표시 기준 |

## 과거 자료 취급

`기획서.md`, `superpowers/specs/`, 프로토타입과 아키텍처 일부에는 작성 당시의 이름·화면·흐름이 남아 있을 수 있다. 특히 자연어 카드 생성, 확인 질문 Agent Loop, 역산 API는 v1.5 신규 구현 범위가 아니다. 과거 자료에서 발견한 동작을 요구사항이나 `READY` API에 없는 기능으로 확장하지 않는다.

## 2026-09-07 검증·수정 기록

- [현재 문서 수정 결과](reviews/DOCUMENT_REMEDIATION_2026-09-07.md)
- [현재 ERD 수정 결과와 적용 과제](reviews/ERD_REMEDIATION_2026-09-07.md)
- [수정 전 문서 감사](reviews/DOCUMENT_VALIDATION_2026-09-07.md), [수정 전 ERD 감사](reviews/ERD_REVIEW_2026-09-07.md)

## 2026-09-08 v6 개정

[v6 문서 반영 결과](reviews/PROTOTYPE_V6_SYNC_2026-09-08.md)에서 수정 범위·검증 결과·후속 계약 검토 항목을 확인한다.
