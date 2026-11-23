# FE-005 예정 현금흐름 연결 Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development for task implementation and independent review. No commits, pushes, merges or Jira mutations are authorized.

**Goal:** 기존 거래 확인 화면에서 예정 수입·지출을 서버에 저장·재조회하고 기존 거래 제외·복원을 유지한다.

**Architecture:** Browser → Gateway → Financial. 기존 TX-06~09와 Financial PLANNED 저장을 사용하고 SCH-01~04는 대체 이력을 남긴다. 현재 PLANNED는 12개월 기본 예상 계산에 소비되지 않으므로 저장·계산 미연결을 안내한다. 자동 재평가를 켜지 않는다.

**Tech Stack:** React18/TypeScript/TanStack Query, Spring Boot/Jackson3/JDBC/PostgreSQL, Vitest/JUnit/Testcontainers.

**Spec:** docs/api-spec/endpoints/tx.md §TX-06~09, docs/requirements/FR-DATA.md FR-DATA-012/013, docs/FRONTEND_PROTOTYPE_CONTRACT.md FE-005.

## Global Constraints

- 2026-09-18 사용자 승인: TX-06~09 기준 연결, SCH 대체 이력 정리, 기존 TX-02 제외·복원 재사용.
- 후속 사용자 승인: Twin 등 이력이 참조하는 예정 항목 삭제는 409로 제한하고 분석 제외를 안내한다. 등록 요청 키 영속 저장용 마이그레이션과 재시도 중복 방지를 포함한다.
- #354 추적/로깅 작업 및 공통 보안 설정은 변경하지 않는다. 고정 docs/아키텍쳐_v2.html은 수정하지 않는다.
- 금액은 원 단위 0 이상 정수. 날짜는 YYYY-MM-DD. 기존 monthly recurrence 계약만 사용한다.
- 같은 사업장이라도 다른 매장 행 접근은 404. 목록에 포함되는 공용 행은 기존 범위 정책을 따른다.
- 저장 완료를 분석 반영 완료로 표현하지 않는다. 기존 Twin/결과는 변경하지 않는다.
- 새 주 메뉴나 대시보드 디자인을 만들지 않는다. 기존 거래 확인의 표·편집 모달·스타일을 재사용한다.
- 테스트 실패를 먼저 확인한다. 테스트 더블과 실제 HTTP/DB 검증을 구분한다.
- 기존 기록은 보존하고 REVIEW 계약을 팀 전체 승인으로 가장하지 않는다. 이번 사용자 구현 승인만 기록한다.

### Task 1: 공개 예정 API와 Financial 매장 경계

**Files:** gateway-api transaction/planned 패키지 신규 controller/client/DTO/contract/OpenAPI 및 테스트. financial-service transaction의 PlannedCashFlowController/Service/Repository와 PlannedCashFlowTest 범위 한정.

**Interfaces:** 공개 GET/POST `/api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows`, PATCH/DELETE `/{plannedId}`. 내부 `/internal/stores/{numericStoreId}/planned-cashflows`. GET은 현재 Financial의 목록 형식을 유지, POST201/PATCH200 DTO, DELETE204. DTO 필드는 PlannedCashFlowRequest/Response와 동일. 공개 식별자는 cfe_. 사용자 인증 범위를 서버에서 해석하며 사용자 제공 내부 헤더를 신뢰하지 않는다.

- [x] 기존 Financial PlannedCashFlowTest와 Gateway TransactionGatewayTest를 기준선 실행한다.
- [x] 매장 A/B 및 사업장 공용 예정 fixture로 A 경로가 B 행을 조회/수정/삭제하지 못하는 실패 테스트를 작성·실행한다. 예상 `404`, B 행 불변.
- [x] 동일 매장/공용 범위 SQL 조건을 조회·수정·삭제에 적용하고 기존 Financial 테스트를 실행한다. 재조회 사전검사만으로 쓰기 범위 제한을 대신하지 않는다.
- [x] 공개 경로 없는 상태에서 `MockMvc GET .../planned-cashflows` 200 기대가 실패하는 것을 확인한다. 실제 HTTP stub으로 검증된 scope 헤더,201/200/204, 날짜/금액/반복 요청, 오류·불완전 응답을 검증한다.
- [x] 기존 TransactionGatewayController/RestTransactionClient 패턴에 따라 독립 planned 경계를 구현한다. 허용 요청만 전달, 잘못된 JSON·decimal/overflow 금액·다른 주기·설명255자 초과는400. 외부 서버 비정상 응답은 서비스 오류이며 원문 비밀을 노출하지 않는다. OpenAPI에도 실제 계약을 등록한다.
- [x] 기존 회귀와 신규 focused 테스트 실행, RED/GREEN 및 실제 실행 수를 보고한다. 커밋하지 않는다.
- [x] 추가 승인분: `Idempotency-Key` UUID를 사용자·사업장·매장 범위의 영속 영수증에 저장한다. 동일 키·동일 요청은 최초 응답 재생, 다른 요청은409. 항목 생성과 영수증은 동일 트랜잭션, 동시 재시도도 한 행, 삭제 뒤 같은 키가 새 항목을 만들지 않는다. 해당 migration/ERD 문서를 동기화한다.
- [x] 추가 승인분: 과거 Twin 또는 감사 이력 FK가 있는 항목의 DELETE는 PLANNED_CASHFLOW_REFERENCED409·무변경. 그 외 정상 단건은204 삭제한다. 예상한 참조 제약만 처리하고 다른 DB 실패를 숨기지 않는다. 기존 TRANSACTION_LOCKED는 동시 변경 의미이므로 재사용하지 않는다.

### Task 2: 기존 거래 확인 화면에 예정 목록·편집 연결

**Files:** frontend/src/features/planned-cashflows/{api.ts,model.ts,PlannedCashFlows.tsx,__tests__/*}, frontend/src/features/transaction-review/TransactionReview.tsx 및 필요한 scoped CSS.

**Interfaces:** `PlannedCashFlows({scope: Scope})`는 기존 transaction-review Scope를 받고 공개 Gateway API만 사용한다. 거래 화면 안에서 예정 관리 보기로 진입하고 돌아온다. 기존 분류/제외 API는 변경하지 않는다.

- [x] `apiFetch` 경계 fixture로 목록 읽기 및 create/update/delete 요청·오류 전달 실패 테스트 작성·실행. 요청의 금액은 예: `120000`, 날짜 `2026-10-25`, recurrence는 MONTHLY/1/day25/LAST_CALENDAR_DAY.
- [x] 기존 list/modal 패턴을 재사용하여 예정 목록·등록·전체 교체 수정·명시 확인 후 삭제를 구현. 단건/매월 선택, 종료일, 금액·예정일·분류·설명을 제공하고 null recurrence는 한 번으로 표시한다.
- [x] 로딩/빈 결과/오류/재시도, 중복 클릭 차단, 실패 시 입력 유지, scope 전환 후 이전 응답 폐기, 성공 후 재조회 UI 동작을 검증한다. 초기 일부 사례의 행동 RED 증거는 제한적이며, 복귀 캐시 회귀는 RED→GREEN을 확인했다.
- [x] 등록 클릭 때 UUID 키를 생성하고 실패 후 같은 입력 재시도에는 재사용한다. 입력이 바뀌면 새 키다. 삭제409에는 과거 분석 보존과 기존 거래 제외 경로를 안내한다.
- [x] 예정 행에서도 기존 TX-02 클라이언트로 단건 제외/복원을 확인 후 실행하고 목록을 재조회한다. 거래 화면의 기본 날짜 범위로 미래 예정 행을 찾지 못하는 문제를 피한다. 현재 단건·반복 모두 12개월 계산 미연결임을 안내하고 임의 엔진 수정은 하지 않는다.
- [x] FE focused tests, typecheck, lint, build 실행. 최종 원본의 거래 모달/표 패턴과 브라우저 좁은 화면 접근성을 대조한다.

### Task 3: 계약 정리·통합 검증

**Files:** docs/api-spec/endpoints/{sch.md,tx.md,README.md}, docs/api-spec/README.md, docs/requirements/FR-DATA.md, docs/요구사항 정의서.md FE005, docs/PROTOTYPE_FINAL_ALIGNMENT.md, docs/CURRENT_STATE.md, docs/verification/2026-09-18-fe250-planned-cashflows.md.

- [x] SCH 네 API에 DEPRECATED와 TX 대응/즉시 신규 사용 중단을 기록. TX 실제 request/response/list 형태/상태를 문서화하되 완료 전 구현 완료를 주장하지 않는다.
- [x] 기준선·신규 검증과 실제 로컬 E2E를 실행한다. 공개 create→list→update→재조회→delete, 다른 범위404, 기존 제외/복원 회귀를 확인한다. 테스트 전용 데이터만 사용한다.
- [x] Twin snapshot/입력 reader에서 PLANNED/recurrence 전달을 확인해 저장과 계산 반영 범위를 정확히 구분한다. 분석 엔진 확장은 승인 범위를 넘으므로 발견 사실을 기록한다.
- [x] 독립 리뷰 지적을 해결하고 `git diff --check`, 관련 전체 회귀 실행. 실제 실행/미실행을 구분하여 검증 기록 작성. 커밋·푸시 없이 인계한다.
