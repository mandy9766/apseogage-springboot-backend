# FIN-I21~27·29·31 — 최초 분석 작업·동결된 공개 Twin 자료·승인 가정

2026-09-16 BE-020 사용자 승인 구현 범위. Financial 제공 / Gateway 소비.
[공개 부분 결과](../twin-public-partial.md), [공통 내부 규약](../common.md#13-내부-호출-규약-internal-rest)을 따른다.
공개 ID를 내부 PK로 바꾸는 책임은 Gateway의 권한 문맥이며 브라우저는 이 경로를 직접 호출하지 않는다.

번호 확인: 조회한 원격 매장 온보딩 작업에서 FIN-I20을 사용하므로 이 작업은 FIN-I21부터 배정했다.
이전 FIN-I01~20의 의미와 경로를 재사용하지 않는다. 미푸시 작업 예약 여부까지 보장하는 것은 아니다.

| ID | Method / path | 필수 범위 | 응답 |
|---|---|---|---|
| FIN-I21 | POST `/internal/twin-builds` | user/business/store | 202 신규, 200 같은 키 재조회 |
| FIN-I22 | GET `/internal/twin-builds/jobs/{jobId}` | user/business | `{storeId,job}`; Gateway에서 원본 매장 권한 추가 검증 |
| FIN-I23 | POST `/internal/twin-builds/jobs/{jobId}/retry` | user/business/store | 202/200 `{storeId,job}` |
| FIN-I24 | GET `/internal/twin-builds/current-job` | user/business/store | 최신 같은 매장 `{storeId,job}`, 없으면 JOB_NOT_FOUND |
| FIN-I25 | GET `/internal/twin-views/current` | user/business/store | 동결된 TWIN-02 공개 자료, ETag |
| FIN-I26 | GET `/internal/twin-views/versions/{version}` | user/business/store | 동결된 TWIN-03 자료, ETag |
| FIN-I27 | GET `/internal/twin-views/baseline` | user/business/store | 부분 TWIN-05 자료 |
| FIN-I31 | PUT `/internal/twin-views/current/assumptions` | user/business/store | 200 승인 세트와 새 Twin 원자 저장 |
| FIN-I29 | GET `/internal/twin-views/versions/{version}/months/{month}` | user/business/store | 선택 버전의 동결 월별 관측 현금 근거 |

공통 헤더는 X-User-Id/X-Business-Id/X-Store-Id/X-Request-Id/X-Internal-Caller다.
Job 접수·재시도는 UUID Idempotency-Key가 필수다. 선택 baseDate와 reason은 공개 계약과 같다.
FIN-I27은 선택 양의 twinVersion, include=daily/monthly 집합을 받는다.

FIN-I22의 storeId는 내부 라우팅·권한 확인 전용이다. Gateway는 이를 공개하지 않으며 해당 매장에
권한이 없으면 JOB_NOT_FOUND로 반환한다. FIN-I23의 헤더 매장은 원본 Job의 매장과 같아야 한다.
권한 확인을 위해 먼저 GET한 뒤 POST하는 사이에도 Financial은 요청 범위를 다시 검증한다.

private Job에는 jobId/type/status/stage/progressPercent/retryable/errorCode/errorMessage/
resultRef/retryOfJobId 및 기록된 요청·실행 시각을 담는다. Gateway가 기존 JOB-01의 phase/progress/
error 구조로 변환하고 공개 type=TWIN_BUILD/resultRef.type=TWIN을 붙인다. resultRef.twinVersion은
그 매장의 공개 버전 번호다. SQL PK, 스택, 원본 오류, 임의 JsonNode 전체를 그대로 공개하지 않는다.

FIN-I25~27은 공개 표시 가능한 객체만 반환한다. Gateway가 인증된 공개 businessId/storeId를 추가한다.
자료가 없는 비용·입출금·위험값과 과거 provenance는 null이며 live 데이터로 채우지 않는다.
FORECAST나 DIAGNOSTIC의 출처 내부 식별자가 섞이지 않도록 공개 DTO를 사용한다.

매장/버전/Job 부재 및 권한 범위 불일치는 404, 고정 기본 예상이 아직 없는 Snapshot은 409 TWIN_NOT_READY,
잘못된 일반 요청 값은 VALIDATION_ERROR, 내부 문맥 누락은 기존 401 규약을 유지한다.
타임아웃/5xx/알 수 없는 응답은 Gateway의 SERVICE_UNAVAILABLE로 처리하며 다른 작업으로 재접수하지 않는다.
GET은 영속 데이터 변경을 하지 않는다. 배치 재시도/Outbox 전달은 [이벤트 계약](../../event-contract.md)을 따른다.

## 2026-09-17 승인 가정 저장 (사용자 승인 범위, 팀 REVIEW 유지)

FIN-I31 본문은 `{expectedVersion,idempotencyKey,minimumReserveAmount,userConfirmed,baselineAssumptions}`다.
Gateway가 공개 If-Match/Idempotency-Key를 검증해 앞 두 필드로 전달하고 Auth의 최소 유지 잔액만
minimumReserveAmount에 넣는다. 클라이언트의 임의 reserve와 사용자 ID를 전달하지 않는다.
승인 세트와 선택 consistency alias는 [승인 입력 계약](../baseline-completion.md)을 따른다.
문자열 숫자, 소수 정수 금액, 범위를 넘는 금액/비율, 알 수 없는 필드·enum은 400이다.
userConfirmed가 true가 아니거나 baselineAssumptions가 없으면 422 ASSUMPTION_NOT_CONFIRMED다.
없는 대체 원천/반복 패턴, 양의 관측 부채에 대한 debtPayments=NONE도 400이다.

같은 사용자·Twin 범위·키·정규화 입력은 버전 비교보다 먼저 최초 응답을 재생한다. 새 reserve/requestId는
재실행 충돌 해시에서 제외하며 저장된 최초 문맥을 바꾸지 않는다. 다른 사용자 또는 다른 입력은
409 IDEMPOTENCY_KEY_REUSED, 새 키의 오래된 expectedVersion은 409 VERSION_CONFLICT다.
가정·버전·입력/전망·응답 재실행 기록·Outbox는 기존 REQUIRES_NEW 재시도 트랜잭션에서 함께 저장된다.

응답은 `{twinVersion,assumptions,rerunRequired:true,affectedScenarioIds:null,calculation,readiness}`다.
영향 계획을 열거하지 않았으므로 null이며 빈 배열은 아니다. monthly 준비 완료이면 calculation.status=PENDING,
부분 입력이면 NOT_REQUESTED다. retryable=false이며 Engine은 동기 실행하지 않는다.
확인 UNKNOWN은 부분 입력으로 저장할 수 있다. 관측 INCOMPLETE는 준비 상태와 별개로 보존한다.
FIN-I25~27은 readiness와 승인 assumptions/assumptionVersion을 공개 가능한 형태로 제공한다.
승인자·계산 요청자·내부 DB 식별자는 이 공개용 응답에 포함하지 않는다.

FIN-I21은 선택 trusted minimumReserveAmount를 추가로 받는다. 최초 접수에서 요청자/requestId와
함께 고정하며 같은 키 재접수나 실패 Job 재시도가 덮어쓰지 않는다. Worker는 최신 승인 세트를
새 버전에 복사하되 원 승인자/시각과 이번 계산 요청자를 구별한다. reserve 없는 기존 Job은 문맥 없이 유지한다.
자동 refresh도 세트 내용만 승계하며 명시적 계산 이벤트는 생성하지 않는다.
승계 세트가 이동한 12개월 범위를 덮지 못하면 APPROVAL_PERIOD_EXPIRED 부분 입력이다. 날짜를 연장하지 않고,
현재 관측과 시스템 부분 전망만 제공하며 승인 세금 준비금/가용 현금과 실행 현금 원장을 만들지 않는다.
새 명시적 저장의 잘못된 효력 기간은 400으로 전체 롤백한다.

## FIN-I29 동결 월별 상세 (2026-09-17 구현, 팀 REVIEW 유지)

`version`은 양의 Twin 공개 버전 번호, `month`는 `YYYY-MM`이다. 쿼리 `direction=ALL|IN|OUT`
(기본 ALL), `page`는 1부터(기본 1), `size`는 1~100(기본 20)이다. 잘못된 값은 400이며
다른 사업장·매장의 버전은 존재 여부를 숨기는 404다. GET은 재계산·원본 조회·백필을 하지 않는다.

응답은 `{twinVersion,month,asOf,dataStatus,summary:{cashIn,cashOut,netCashFlow,transactionCount},
page,size,totalElements,totalPages,items:[{id,date,direction,amount,category,displayName}]}`이다.
`id`는 캡처 시 동결한 `cfe_` 공개 ID, 이전 버전에 없으면 명시 `null`이다. `displayName`도
원본 `cash_flow_event.counterparty_name`을 새 버전 캡처 시 그대로 동결한 값이다(2026-09-22 사용자 승인: 본인 거래 상세 이름 표시).
인증·사업장 권한 검증 경로에서만 제공한다. 이전에 마스킹하여 캡처한 값은 그대로 보존하며,
현재 원장으로 과거 이름을 추정·백필하지 않는다. 원천 이름이 없거나 과거 복사본에 없으면 명시 `null`이다. 은행 원문 description으로
대체하지 않는다. `date`는 해당 발생시각의 서울 달력 날짜다. 내부 복사본 PK와 원천 PK는
응답에 없다.

선택 월 전체 summary는 방향 필터/페이지와 독립이다. items와 totalElements만 필터된다.
조건은 동결 `OBSERVED`, 현금 반영, 내부이체 제외, `occurred_at <= asOf`,
`source_known_at <= asOf`, 서울 월 경계의 반개구간이다. 정렬은 발생시각 내림차순,
동결 공개 ID 오름차순(NULL 마지막), 마지막으로 비공개 복사본 PK 오름차순이다.
`dataStatus=INCOMPLETE`여도 관측 합계/건수는 0으로 표현할 수 있지만 월 자료의 완전성을
증명하지 않는다. 월 집계와 각 페이지 합계는 같은 동결 근거와 일치해야 한다.
