# S15P21A308-333 / BE-002-3 구현 계획

**Goal:** 기존 온보딩에서 실제 매장 생성·조회까지 완료해 후속 데이터 연결에 필요한 storeId를 제공한다.
**Architecture:** Auth의 core 저장과 Financial의 financial 조회를 Gateway가 조합한다. 서비스 소유 경계 및 고정 아키텍처는 유지한다.
**Tech Stack:** Java 21, Spring Boot, PostgreSQL/Flyway, React/TypeScript, TanStack Query.
**Spec:** [승인된 범위](2026-09-16-store-onboarding-be002-3.md).

## 공통 제약

- 커밋·푸시·병합·새 worktree 생성 없음. 기존 작업 폴더의 333 브랜치에서 파일 범위를 나눠 작업한다.
- 신규 동작은 실패 테스트를 먼저 확인한다. 실제 DB/HTTP 검증과 stub 검증을 구분한다.
- Auth/Financial 담당 작업은 독립 실행 가능하다. Gateway/프론트는 아래 HTTP 계약을 소비한다.
- 공개 STORE 응답은 기존 계약 필드만 반환하고 내부 숫자 ID를 숨긴다.
- UI 레이아웃·스타일·메뉴를 보존한다. 신규 사용자뿐 아니라 매장 없는 기존 사업장도 복구할 수 있어야 한다.

## Task 1: Auth 매장 저장·목록

Files: `backend/auth-service/**`만 수정. Store 도메인·Repository·application·presentation, V5 migration과 테스트를 추가한다.

Interfaces:

```text
POST /internal/businesses/{businessId}/stores
GET  /internal/businesses/{businessId}/stores?status=ACTIVE,PREPARING
headers: X-User-Id, X-Internal-Caller=gateway, X-Request-Id
POST: UUID Idempotency-Key, body = STORE-01 request
POST 201/200: {internalBusinessId, internalStoreId, storeId, businessId,
 name,address,status,isPrimary,industry,minimumReserveAmount,inheritedFields,openedAt,createdAt}
GET 200: {internalBusinessId,stores:[POST의 매장 필드],primaryStoreId,storeLimit:1}
```

- [x] 실제 DB 테스트로 생성 후 조회·재요청·다른 본문 409·매장 제한·타인 404·미래 영업일을 확인한다.
- [x] 사업장 잠금으로 동시 생성 시 1매장만 보존하고 멱등 기록을 같은 트랜잭션에 저장한다.
- [x] V5로 store 업종·최소 잔액·상속 여부를 추가하고 기존 행은 사업장 값으로 backfill한다.
- [x] BIZ-03은 상속된 매장 필드만 같이 저장한다. 관련 활성 멤버 권한 캐시를 커밋 후 무효화한다.
- [x] 기존 Business/Permission/Flyway 테스트와 신규 Store 테스트를 실행한다.

## Task 2: Financial 실제 온보딩 상태

Files: `backend/financial-service/**`만 수정. `store/application`, `store/presentation` 및 테스트를 추가한다. 신규 migration 없음.

Interfaces:

```text
GET /internal/stores/{storeId}/onboarding-summary
storeId = Auth가 검증한 내부 숫자 ID
headers: X-User-Id, X-Business-Id, X-Store-Id=storeId, X-Internal-Caller=gateway-api, X-Request-Id
200: {dataSourceCount:integer,posLinked:boolean,twinVersion:integer|null}
```

- [x] 실제 PostgreSQL fixture로 다른 사업장/매장 데이터가 섞이지 않는 테스트를 먼저 실행한다.
- [x] 사업장 공용 또는 해당 매장 소스 중 CONNECTED/PARTIAL만 연결 수에 포함하고 POS도 같은 조건으로 판정한다.
- [x] 해당 매장의 Financial Twin 최신 버전만 사용한다. 공용 Twin을 임의로 매장 Twin으로 대체하지 않는다.
- [x] 문맥 누락·잘못된 숫자·경로/헤더 불일치를 기존 내부 인증 규칙으로 거절한다.
- [x] 자료가 없는 실제 정상 조회만 0/false/null이다. DB 오류는 성공으로 바꾸지 않는다.

## Task 3: Gateway 공개 조합

Files: `backend/gateway-api/**`, `docs/api-spec/**`.

- [x] 새 `StoreGatewayController`의 인증·타 사업장 404·Auth 409 전달·Financial 실패 테스트를 먼저 실행한다.
- [x] 인증된 사용자와 사업장으로 Auth를 호출하고, 반환된 검증된 내부 식별자로 Financial을 호출한다.
- [x] STORE-01·02의 공개 DTO를 구성한다. 내부 식별자는 공개 DTO에 선언하지 않는다.
- [x] Auth 등록이 성공했어도 Financial이 실패하면 오류를 반환한다. 같은 멱등 키 재시도로 복구한다.
- [x] `onboardingComplete = dataSourceCount > 0 && twinVersion != null`과 status 필터를 유지한다.
- [x] OpenAPI를 추출하고 frontend 타입을 생성한다.

## Task 4: 기존 온보딩 실제 연결

Files: `frontend/src/features/business/**`, `frontend/src/pages/ui/onboarding.tsx`, 관련 테스트·generated API types.

- [x] BIZ 성공/STORE 실패 후 재시도에서 BIZ가 중복 생성되지 않는 테스트를 먼저 실행한다.
- [x] 신규 등록은 BIZ-01 → STORE-01. 기존 사업장 선택은 STORE-02 확인 후 필요 시 같은 폼으로 STORE-01을 수행한다.
- [x] 입력한 가게 이름을 매장 이름으로 쓰고 업종·최소 잔액은 사업장 상속으로 유지한다.
- [x] 실제 storeId가 확인된 경우에만 다음 단계로 이동한다. business/store query 캐시를 갱신한다.
- [x] 로딩·오류·재시도를 기존 폼 안에 표시하며 샘플 ID로 대체하지 않는다.

## Task 5: 통합 확인·문서

- [x] 세 서비스 관련 회귀, frontend test/typecheck/lint/build, `git diff --check`를 실행한다.
- [x] 가능하면 실제 Auth+Financial+Gateway HTTP로 등록·조회·재시도를 확인한다.
- [x] API/ERD/schema ownership/현재 상태/검증 문서를 실제 결과로 갱신한다. 고정 아키텍처와 과거 Spec은 보존한다.
- [x] 최종 diff에서 문서와 구현, 내부 ID 비노출, 실패 응답, 기존 UI 및 병렬 작업 보존을 확인한다.

## 인터페이스 사전 점검

| 작업 | 연결·공유 범위 | 판정 |
| --- | --- | --- |
| 1 ↔ 2 | 공유 파일 없음, Gateway를 통한 HTTP 합성 | 독립 구현 가능 |
| 1 ↔ 3 | 위 Auth 내부 DTO 및 상태 코드 | 내부 ID를 Auth만 결정, Gateway 공개 변환 필요 |
| 2 ↔ 3 | 위 Financial summary DTO 및 내부 문맥 | path와 X-Store-Id 동일, Auth 검증 ID만 전달 |
| 3 ↔ 4 | 기존 STORE-01·02 공개 계약 | OpenAPI 생성 후 타입 연결 |
| 1 | 입력 상속·원자성·동시성 | 사용자 승인 Spec과 일치 |
| 2 | 실제 연결 수·Twin | 오류를 빈 자료로 취급하지 않음 |
| 3 | 생성 후 요약 실패 | 멱등 재시도로 부분 완료 복구 |
| 4 | 화면 보존·부분 실패 | 기존 사업장 ID 재사용 |
