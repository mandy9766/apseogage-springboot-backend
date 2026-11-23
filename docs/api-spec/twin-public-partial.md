# 최초 분석·부분 기본 예상 공개 연결 계약

2026-09-17 후속: [승인 가정·기본 예상 완성 계약](baseline-completion.md#공개-gateway-저장조회재시도-task-4)이
승인 세트 저장(TWIN-04), 같은 버전 결과 합성(TWIN-02/03/05), 명시 재시도(TWIN-08)를 추가한다.
아래 부분/과거 버전의 null 의미는 유지한다. 새 버전은 원천 `INCOMPLETE`를 유지해도 승인 입력과
필요 계산이 모두 검증되면 simulationReady=true일 수 있다. Auth 최소 잔액은 명시 저장 시 동결하며
과거 조회는 당시 값을 쓴다. 읽기 응답의 readiness/calculation/assumptions와 no-store 폴링 계약은
후속 계약을 따른다. 동일 ETag의 계산 상태 변경은304가 아닌 최신 본문200으로 응답한다.

2026-09-16 · BE-020 후속 사용자 승인 범위. 팀 전체 READY·공용 환경 배포 여부와 구분한다.
기존 TWIN-01~03·05, JOB-01·03의 아래 보완은 부분 입력에 대해 기존 완전 결과 예시보다 우선한다.
[구현 설계](../specs/2026-09-16-twin-public-partial-be020.md),
[기본 예상 내부 계약](internal/financial.md), [공통 규약](common.md)을 함께 적용한다.

## 1. 완료 상태를 구분한다

- `TWIN_BUILD=SUCCEEDED`: 같은 Job의 입력 캡처·Twin 버전·기본 예상 저장 완료다. 시뮬레이션 가능을 뜻하지 않는다.
- `availability=INCOMPLETE`: 매출 일부는 전망할 수 있지만 모든 비용·정산·지급 일정이나 위험 결과가 준비되지 않았다.
- `simulationReady=false`: 신규 계획 계산/미리보기/자동 배치를 시작하지 않는다. 원천 입력의 검증도 서버에서 유지한다.
- 미확인 금액은 `null`, 확인한 0원은 `0`이다. 오류나 빈 결과를 데모 성공으로 바꾸지 않는다.
- 기존 부분 버전은 부분 응답이다. 비용/현금 입력 준비 및 동일 버전 Simulation·동결 Auth 문맥이 갖춰지기 전에는
  완전 결과로 승격하지 않는다. 기간이 짧다는 이유만으로 유효한 매출 부분 전망을 숨기지는 않는다.
- 이 부분 계약은 동결 버전·선택 월의 개별 거래 상세를 제공하지 않는다. 실제 진단의 상세 이동과
  직접 상세 주소는 미연결 안내로 보호하고 예시 거래를 표시하지 않는다. 별도 상세 계약 없이
  현재 거래를 과거 Twin의 근거로 합성하지 않는다.

## 2. TWIN-01 생성·복원

`POST /api/v1/businesses/{businessId}/stores/{storeId}/twins`

인증·매장 소유 검증과 UUID `Idempotency-Key`가 필수다. 본문은 기존 `reason`과 선택 `baseDate`다.
`INITIAL → INITIAL_SYNC`, `USER_CONFIRMATION/CLASSIFICATION_CHANGED → USER_CORRECTION`,
`NEW_DATA → INCREMENTAL_SYNC`로 내부 생성 사유를 고정한다.
현재 writer는 임의 과거 시점 재현 기능이 없으므로 새 요청의 baseDate는 서버 KST 오늘만 지원한다.
이미 접수한 키의 재조회는 요청일이 바뀌어도 원래 요청/Job을 유지한다.
실제 자료 캡처 시각은 버전의 `asOf`이며 접수 시각이나 요청일 자정으로 꾸미지 않는다.

| 조건 | 응답 |
|---|---|
| 새 Job·Outbox 원자 commit | 202 `{jobId,type:"TWIN_BUILD",status:"QUEUED"}` |
| 같은 범위·키·본문 재요청 | 200, 같은 Job과 현재 상태 |
| 같은 키·다른 본문 | 409 `IDEMPOTENCY_KEY_REUSED` |
| 같은 매장 진행 중 다른 요청 | 409 `TWIN_BUILD_ALREADY_RUNNING` |
| 미확인 반복 후보 존재 | 접수 허용, 후보는 확정 현금흐름에서 제외 |
| 권한 없는 사업장·매장 | 404 |
| UUID/reason/baseDate 형식·지원 범위 오류 | 400 `VALIDATION_ERROR` |

Location은 `/api/v1/businesses/{businessId}/jobs/{jobId}`다. 생성 완료를 기다렸다가 가짜 202를 반환하지 않는다.
복원용 동반 조회는 `GET .../stores/{storeId}/twins/build-job`이다. 같은 매장 최신 Job을 반환하고 없으면
404 `JOB_NOT_FOUND`다. 조회만으로 작업을 생성하지 않는다. 진행 중 데이터가 있으면 해당 Job을 복원한다.

## 3. JOB-01·03 TWIN_BUILD 변형

기존 공용 URL을 사용한다. Gateway는 IMPORT 조회가 `JOB_NOT_FOUND`인 경우에만 Twin 저장소를 조회한다.
시간 초과·5xx를 Job 부재로 취급하지 않는다. Job의 실제 storeId와 로그인 매장 권한을 확인한 뒤 응답하며,
재시도 역시 원본 Job의 매장 권한을 먼저 확인한다. 내부 storeId는 응답하지 않는다.

- 상태는 `QUEUED/RUNNING/SUCCEEDED/FAILED`다. 전체 단위 건수를 모르는 진행률은 null이다.
- 실패는 안전한 `error.code/message`와 `retryable`만 전달한다. 원본 SQL·스택·금융 데이터는 전달하지 않는다.
- 완료 `resultRef`는 `{type:"TWIN", twinVersion:18}`이다. `TWIN`에서는 숫자가 공개 버전 번호이며
  일반 결과의 `id` 필드는 필요하지 않다. 다른 Job 유형의 기존 `resultRef.id` 계약은 바꾸지 않는다.
- 재시도는 `FAILED && retryable`인 원본만 허용한다. 새 UUID로 POST retry하면 새 Job과 `retryOfJobId`를
  반환하며 같은 재시도 키는 같은 새 Job을 재조회한다. 원본 생성 키를 이어받아 완료 기록 직전 장애에도
  이미 캡처한 Twin 버전을 중복 생성하지 않는다. 아직 캡처하지 않은 입력이 고정돼 있었다고 표시하지 않는다.
- IMPORT 이외 기존 미구현 Job 유형 전체를 이번 구현으로 지원한다고 표현하지 않는다.

## 4. TWIN-02·03 동결 조회

사업장/매장별 최신 버전 또는 요청한 공개 `twinVersion`을 읽는다. GET으로 현재 원본을 캡처하거나
구버전의 출처·가정을 보충하지 않는다. 공개 응답에 businessId/storeId를 붙이고 ETag는 실제 버전이다.

권한 없는 사업장/매장은 기존 공통 `404 RESOURCE_NOT_FOUND`다. 권한이 확인된 범위에서
최신 Twin이 없으면 TWIN-02는 `404 TWIN_NOT_FOUND`, 특정 버전이 없으면 TWIN-03은
`404 TWIN_VERSION_NOT_FOUND`, Twin 없이 기본 예상을 요청하면 TWIN-05는 `404 BASELINE_NOT_READY`다.
Twin 버전은 있지만 고정 기본 예상이 없는 과거 버전은 `409 TWIN_NOT_READY`이며 현재 자료로 복원하지 않는다.

기존 응답의 `currentCash`, `dataRange`의 미확인 경계, `settlementPattern`, `assumptions`,
`versions`의 미보유 항목, `sourceWatermark`는 미확인이면 null을 허용한다.
`availability`와 `limitations`, `confidence.insufficientAreas`로 사유를 제공한다.
빈 반복/예정 목록은 그 범위의 저장된 항목이 없다는 뜻이지 원천 완전성 증거가 아니다.
과거 Snapshot에 예정 현금흐름의 공개 식별자가 저장되지 않았다면 `scheduledCashflowId`는 null이며
`SCHEDULE_PUBLIC_IDENTIFIERS_UNAVAILABLE` 한계를 함께 제공한다. 내부 번호를 공개 ID처럼 포장하거나
현재 원본 테이블에서 식별자를 소급 보충하지 않는다. 이 항목의 공개 ID 기반 수정/상세 이동은 제공하지 않는다.

`diagnostic`은 같은 버전에 저장된 최초 분석/진단 근거다. 분석 시작·종료, 거래·반복·미분류 수,
관측 유입·유출·순현금, 계산 가능한 월평균, 현재 현금, 차감 항목·가용 현금과 항목별 완전성을 제공한다.
거래 건수는 분석 기간 전체 집계지만 `actualCashIn/actualCashOut/actualNetCashFlow`는 기준월 관측 누적이다.
`analyzedMonths`는 최근 분석 월, `completedComparisonMonths`는 완료된 비교 월의 관측 자료다.
당월 금액의 제공 여부는 동결된 해당 월 근거로 판단하며 과거 월에 거래가 있다는 이유로 당월 0을 확정하지 않는다.
계좌 관측 합계는 전체 매장 거래로 확장하지 않는다. `remainingFixedCost/taxReserve/availableCash`가
미확인이면 null이며, 현재 현금을 사용 가능 현금으로 대체하지 않는다.

## 5. TWIN-05 부분 기본 예상

기존 `GET .../baseline?twinVersion=18&include=monthly`를 사용한다. 생략 버전은 최신 저장 버전이며,
명시한 과거 버전의 결과를 현재 입력으로 다시 만들지 않는다. include는 `daily`, `monthly`의 집합이다.

| 필드 | 부분 결과 계약 |
|---|---|
| businessId / storeId | 인증 범위와 일치하는 공개 ID |
| baselineId | 영속한 `bsl_` 공개 ID. 내부 PK를 포장하지 않음 |
| twinVersion / asOf / baseDate / baseMonth | 같은 동결 입력 기준 |
| availability / simulationReady | `INCOMPLETE` / `false` |
| forecastBasis | 모델·관측 범위·가정 버전·품질·한계, 저장된 값만 |
| engineVersion / minimumReserveAmount | engineVersion은 동일 계산 결과 연결 전 null. reserve는 명시 입력에 고정한 값이 있으면 계산 전에도 제공 |
| summary.endingBalance | 원래 현금 계산이 없으면 null |
| dailyRisk / monthlyRisk | 원래 위험 계산이 없으면 null. '위험 없음'이 아님 |
| currentMonthBasis | 실제 관측 누적과 잔여 예상 구분. 미확인 예상은 null |
| monthly | monthly 요청 시 기준월부터 정확히 12칸 |
| monthly[].revenue / cost | 해당 월 모델·자료가 없으면 null |
| monthly[].cashIn / cashOut | 정산·지급 일정과 완전성이 없으면 null |
| monthly[].netCashFlow / endingBalance | 실제 현금 결과 연결 전 null |
| monthly[].dataStatus | revenue/cost/cash별 AVAILABLE 또는 INCOMPLETE |
| monthly[].confidence / assumptions | 값의 한계와 가정; 모델 없는 값도 확정으로 표시하지 않음 |
| daily | daily 요청 시 미계산이면 null. 월 합계를 하루에 몰아넣지 않음 |
| costComponents / baselineOperatingExpenseMonthly | 동결된 비용 근거·월별 분모. amount 미확인 null |
| limitations / notice | 자료 부족·계산 미제공 사유와 가정 기반 안내 |

12개월 축은 유지한다. 관측 매출이 없어 모델을 만들지 못한 경우에도 날짜만 있고 금액은 null이다.
비용 근거의 `componentId`는 같은 baseline 안에서만 의미가 있는 `component_1` 등의 참조이며,
월별 `componentIds/excludedComponentIds`도 그 범위에서 대응한다. 원본 가정의 내부 PK는 노출하지 않는다.
준비된 관측 매출이 있으면 revenue를 제공하되 그것이 실제 입금이거나 확정 매출이라는 표현은 금지한다.
기본 예상은 ACTIVE 계획 결과의 대체물이 아니다. 같은 사업장의 ACTIVE 결과를 조회하지 못한 화면은
기본 예상을 현재 적용 계획의 결과인 것처럼 표시하지 않는다.

## 6. 호환성·검증

완전 결과의 숫자 필수 가정만 소비하던 클라이언트는 availability/null 처리를 먼저 반영해야 한다.
서버·Gateway·프런트 계약을 같은 변경에서 적용한다. 기존 FIN-I01 소비자는 변경하지 않는다.
새 마이그레이션은 기존 값과 체크섬을 보존하고 식별자 및 별도 Job 저장소만 보강한다.
실제 검증 결과는 구현 완료 후 별도 검증 기록에 남긴다. 이 문서 자체는 테스트 통과 증거가 아니다.


2026-09-22 사용자 승인: TWIN_BUILD worker는 명시적 분석 요청에서 반복 후보 탐지와 일반 거래 분류를 수행한 뒤 분석 버전을 생성한다. 수집 Job은 AI 처리를 실행하지 않는다. 미확인 후보만으로 접수/재시도를 차단하지 않는다.
