# BE-020 승인 가정과 기본 예상 연결 계약

## 2026-09-23 자동 추정 입력 schema 3 — 사용자 승인 구현, REVIEW 유지

Financial V38은 기존 schema 1/2를 보존하면서 저장 check에 3을 추가한다 (9월 24일 Develop 통합 시 재배정). 입력 JSON은
`{observation,estimatedBaseline}`이며 approvedBaseline과 estimatedBaseline을 함께 제공할 수 없다.
FIN-I01은 승인 입력과 별도의 estimatedBaseline을 제공한다. 자동 입력은 아래 계약이다.

```typescript
estimatedBaseline: {
  inputVersion: 3;
  assumptions: {
    schemaVersion: 1; effectiveFrom: string; effectiveTo: string;
    revenue: {sourceScope: 'POS_ONLY'; monthlyGrowthRate?: number;
      seasonality: Record<number,number>; closedDates: string[]; currentDay?: {date:string;remainingRevenue:number}};
    costs: Cost[]; receipts: ReceiptTerm[]; otherPayments: Payment[]; taxReserveAmount?: number;
  };
  assumptionVersion: string; // 64자 소문자 SHA-256 식별자
  modelVersion: string; asOf: string; origin: 'SYSTEM_ESTIMATED';
  userId: number; requestId: string; minimumReserveAmount: number; // 실제 분석 요청 문맥, 내부 전용
  readiness: {monthly:boolean;daily:boolean;limitations:string[]};
  futureCash: Array<{sourceKey:string;dueDate:string;direction:'IN'|'OUT';amount:number;category:string}>;
  evidence: Array<{itemId:string;origin:'SYSTEM_ESTIMATED'|'SOURCE_DOCUMENTED'|'USER_CONFIRMED';
    method:string;sourceRefs:Array<{sourceRef:string;observedAt:string}>;limitations:string[]}>;
}
```

Cost/ReceiptTerm/Payment의 기존 수치·지급 구조는 재사용한다. confirmations, userConfirmed,
approvedByUserId, confirmedAt을 자동 envelope에 만들지 않는다. sourceRef는 공개/불투명 참조이며
observedAt은 자료를 알게 된 시각으로 asOf 이후일 수 없다. 미래 지급 예정일과 근거 관측 시각은 별개다.
명시적 분석의 실제 요청 문맥이 있고 승인 세트가 없을 때 Financial이 자동 추정한다. 문맥 없는
기존 캡처는 schema 1을 유지하며, 유효한 실제 승인·만료 처리도 기존 schema 2 경로를 유지한다.
근거가 부족한 분석은 schema 3에 부족 사유를 동결하고 계산 요청을 발행하지 않는다.

TWIN-02/03/05는 기존 assumptions를 승인 세트 또는 null로 유지하고 estimatedAssumptions와
estimationProvenance=`{inputVersion:3,origin,evidence,scheduleMode}`를 별도 제공한다. `scheduleMode`는
동결 `source-schedules` 근거가 지원 가능한 원본 규칙을 입증할 때만 `SOURCE_DOCUMENTED`, 아니면
`UNKNOWN`이다. 과거 필드 생략도 같은 근거가 없으면 UNKNOWN이며 문서화된 조건으로 가정하지 않는다. 내부 사용자/요청 ID와
futureCash를 이 공개 provenance에 넣지 않는다. SIM-I06/07의 inputVersion은 검증한 envelope에서
결정하고 같은 estimationProvenance를 보존한다. Gateway와 계획 시작/재평가는 Financial의 버전,
asOf, 모델, 해시, 고정 reserve 및 추정 provenance가 결과와 일치할 때만 준비 완료로 처리한다.
schema 2의 과거 생략 메타데이터는 호환하며 2/3을 서로 대체하지 않는다.

Financial과 Simulation의 schema 3 provenance 생산자는 `scheduleMode`까지 같은 구조로 제공한다.
계획 생성·저장 재평가는 evidence 전체와 이 모드를 함께 비교하며 필드를 제외해 일치를 만들지 않는다.
현금 범위 검증은 시작 현금 합산의 모든 VERIFIED 계좌(공용 계좌·다른 제공자 포함)와 원본 근거의
계좌·제공자·버전을 대조한다. 추가·미수집·미지원 계좌나 보유 카드 소스는 자동 준비를 차단하며
현재 현금 합산액을 줄여 일치시키지 않는다.

schema 2/3은 같은 사업장·매장·버전 범위, MTD 잔액 식, 12개월 순서, 잔여 현금 합계,
중복 지급/원천공제 비용 제외 검증을 사용한다. 재시도는 출처를 포함한 최초 전체 본문 canonical
해시를 보존한다. 계절 모델 검증 행의 선택 필드 horizonMonths는 1/3/12이며 과거 생략은 1이다.

### 자동 비용·현금 및 수정 경계 — 2026-09-23, REVIEW

- 최근 완결 3개월 구매/매출 비율로 재료·포장을 추정한다. 구매와 소비의 차이, 미래 구매일 추정을
  명시한다. 일관된 월별 임대료·급여·구독 등은 최근 금액을 사용하고, 공과금은 같은 달 관측이
  2회 이상이면 해당 수준을 사용한다. 지원하지 않는 분류·기간·지급 관계는 부족 상태로 남긴다.
- 카드 구매는 비용, 청구는 채무, 은행 상환은 현금이다. 기존 미지급 청구의 실제 예정일을 우선하고
  미청구 구매와 미래 추가 구매만 마감 규칙으로 묶는다. 지난 지급을 미래에 다시 넣지 않는다.
  원금·사업주 인출·포함 계좌 간 검증된 내부이체는 운영비가 아니다.
- POS 채널의 월~일 정산과 문서에 선언된 영업일 규칙을 사용한다. 이번 지원 달력은
  `SYNTHETIC_WEEKEND_ONLY`이며 실제 은행 공휴일 약관이 아니다. 첫 부분 주간은 원본 기간을
  유지한다. 원천 공제는 입금에서 한 번 차감하며 별도 출금하지 않는다.
- 세금·대출의 미래 문서가 계산 종료일까지 범위를 입증해야 한다. 문서 없음은 0원이 아니다.
  원본/사용자 계획의 중복 관계를 해결할 수 없으면 현금 준비를 차단한다.
- 원본 `futureOtherPayments`는 해시 검증된 `raw/planned-expenses.json`의 참조·날짜·금액·원분류·상태와
  정확히 일치해야 한다. 현재 지원은 `보험료 → OPERATING_COST`, `PLANNED`, `ONE_TIME_ON_DUE_DATE`뿐이다.
  해당 보험료를 지급기일의 일회성 비용과 출금으로 반영하며 보장 기간별 발생주의 배분을 단순화했음을
  명시한다. 배열 누락은 UNKNOWN이고 명시 빈 배열만 다른 원문 예정 지출 없음과 대조할 수 있다.
  실제 지급 후 수집된 `보험료`도 명시적 oneTime 근거가 있을 때 지급 월 운영비로 한 번 반영한다.
  과거 지급은 미래 현금에 다시 넣지 않으며 다음 해 보험료는 해당 전망 범위의 별도 원문 고지가 있어야 한다.
  중복 참조·과거 미지급·선언 범위 밖 날짜·누락된 원문 예정 지출은 차단한다. 미래 갱신도 별도 문서가
  있어야 하며 무한 반복하지 않는다. TX-07의 미확정 사용자 예정 지출을 허용하는 예외가 아니다.
- 과거 실제 수집 완전성은 `forecastBasis.dataQuality`에 그대로 남긴다. 계산 가능한 추정 비용과
  현금의 월별 상태, 전체 실행 준비 여부는 별도로 판단한다. schema 3의 MTD는 동결된 검증 계좌
  통합 진단 합계에서 읽으며 새 조회 시 원본 분류를 다시 해석하지 않는다.
- 자동 입력의 `ReceiptTerm.delayDays`·`Cost.paymentDay/paymentMonthOffset`는 호환 수치 요약이다.
  `futureCash`만 실행 일정이며 이 수치들을 원본 주간/카드 조건으로 표시하거나 TWIN-04에 자동
  저장하지 않는다. 자동 입력의 수정은 원본 근거를 읽기 전용으로 먼저 보여주고, 명시적 수동 대체
  선택 후 호환되지 않는 입금/지급 조건과 확인 상태를 초기화해 실제 사용자 확인을 받는다.

자동 매출 선택은 별도 `CURRENT_VINTAGE_RETROSPECTIVE` 정책을 사용한다. 분석 시점까지 알려진
현재 자료 중 각 검증 시작일 이전의 관측 날짜로 후보를 다시 학습한다. `knownAt`을 과거로 바꾸지
않으며 기본 POINT_IN_TIME 정책은 그대로 유지한다. 모델 버전·선택 사유·한계에 정책을 기록하고,
“현재 수집된 과거 자료를 날짜별로 나누어 비교했으며, 당시 확보 가능했던 자료로 수행한 검증은
아닙니다”라고 설명한다. 12개월 정확도를 입증한 것으로 표시하지 않는다.

## 출처와 보유 카드 근거 — 2026-09-18

사용자 승인 구현 범위이며 HTTP REVIEW는 유지한다. 새 동결 관측 input과 forecastBasis에 다음을 저장한다.

```typescript
dataProvenance: {
  kinds: Array<'USER_FILE'|'TEST_FIXTURE'|'EDUCATIONAL_PROVIDER'|'UNKNOWN'>;
  testDataBased: boolean;
  datasets: Array<{datasetVersion:string;manifestHash:string}>;
}
heldCardEvidence: Array<{
  evidenceKey:string; sourceId:string; kind:'TRANSACTION'|'BILL'; amount:number;
  date:string; status:string; billed:boolean; paymentStatus:string;
}>
```

evidenceKey는 V29가 발급한 무작위 revision 참조이고 sourceId는 공개 dataSourceId다.
내부 PK·제공자 거래 ID·카드번호는 이 투영에 없다. 해당 사업장/매장의 기준시점 이전 최신 revision을
새 Twin에 복사한다. 비취소 미지급 근거는 HELD_CARD_RECONCILIATION_UNCONFIRMED 경고를 남기며
그 자체로 준비도를 바꾸거나 현금행/지급일을 생성하지 않는다. POS 출처는 사용한 관측의
source_record.import_file_id를 따라 범위·제외·기준시점 조건을 적용한다. 합성 또는 교육용 근거를
포함하면 testDataBased=true다. 기존 JSON에서 필드가 없으면 UNKNOWN/빈 근거다.
schema2의 observation+approvedBaseline 및 기존 schema1 읽기를 유지한다. Simulation은 전체
동결 body 해시에 출처를 포함하고 저장 결과 dataProvenance도 그 body에서만 복사한다.

기존 otherPayments 원소에 선택 필드 heldCardEvidenceKey,
replacesCostOccurrence:{costId,accrualMonth:'YYYY-MM'},
heldCardPaymentTreatment:REPLACES_COST_OCCURRENCE|ADDITIONAL_OBLIGATION을 추가한다(생략=null).
카드 연결은 OTHER/PENDING, 같은 범위의 동결 근거, 동일 금액, 사용자가 정한 지급일이 필요하다.
replacesSourceKey와 동시 사용은 거절한다. 근거 하나와 비용 월 하나를 중복 연결할 수 없고,
같은 카드 소스의 BILL/TRANSACTION 혼합도 거절한다. 서로 다른 카드의 근거 형태는 독립적이다.
거래는 승인·미청구·미결제여야 한다. 청구/취소/기지급 거래로 별도 미청구 의무를 만들지 않는다.

REPLACES_COST_OCCURRENCE는 해당 월에 활성인 SEPARATE_PAYMENT 비용 전액과 금액이 같아야 한다.
그 한 현금행만 제외하고 발생 비용/다른 월은 유지한다. 명시한 지급일은 대상 비용의 UNKNOWN/지난
기본 지급일만 해결하며 다른 확인 조건은 유지한다. 기지급·원천공제·누락·다른 금액 대상은 신규
승인에서 400, 승계 승인에서는 UNRESOLVED_HELD_CARD_PAYMENT로 남고 카드 현금행을 더하지 않는다.
ADDITIONAL_OBLIGATION은 승인 운영비 지급액 밖의 별도 의무라는 명시 확인이다. 기본 선택하지 않는다.
은행 대사 완료를 추론하지 않으며 기존 현금 범위/대사/운영비 확인은 계속 필요하다.

상태: 2026-09-17 사용자 승인 설계의 구현 계약. 팀 공통 API의 REVIEW를 READY로 승격하지 않는다.
근거: [승인 Spec](../specs/2026-09-17-baseline-completion-be020.md),
[구현 계획](../specs/2026-09-17-baseline-completion-be020-plan.md), FR-TWIN-003~009·012·019·020·022.

## 경계와 경로

2026-09-17 Develop `956babeb` 통합에서 승인 저장의 미발행 내부 ID를 FIN-I28에서
FIN-I31로 이동했다. 기존 FIN-I28 감사 추적·FIN-I30 거래 목록을 보존하며 실제 HTTP 경로는
변경하지 않는다. 이어진 Develop `203ee35b` 통합에서 원격 정산 매칭 V21을 보존하고
이 기능의 미발행 Financial migration을 V22(승인 입력)/V23(동결 표시)으로 이동했다.
기존 V19/V20/V21과 앞선 검증 이력은 보존한다.

Financial은 동결 관측 자료·승인 가정·매출/비용 전망·잔여 현금 일정 입력을 소유한다.
잔액과 위험은 기존 Simulation Engine이 계산한다. Gateway는 인증된 같은 범위·Twin 버전의
입력/결과만 합성한다. 자동 Twin 갱신과 ACTIVE 재평가는 계속 기본 비활성이다.

| ID | 요청 | 의미 |
| --- | --- | --- |
| TWIN-04 | `PUT /businesses/{businessId}/stores/{storeId}/twins/current/assumptions` | 승인 세트 저장, 새 Twin 생성 |
| FIN-I31 | `PUT /internal/twin-views/current/assumptions` | 신뢰한 사용자/사업장/매장 헤더와 서버 문맥으로 원자 저장 |
| FIN-I29 | `GET /internal/twin-views/versions/{version}/months/{month}?direction=ALL\|IN\|OUT&page=1&size=20` | 동결 월별 관측 현금 근거 |
| TWIN-07 | `GET /businesses/{businessId}/stores/{storeId}/twins/{version}/months/{month}` | 해당 버전의 읽기 전용 월별 상세 |
| SIM-I06 | `GET /internal/baseline-results?storeId=&twinVersion=` | 기본 예상 계산 상태와 저장 결과 |
| SIM-I07 | `POST /internal/baseline-results/retry` | `{storeId,twinVersion}`의 동결 입력만 재시도 |
| TWIN-08 | `POST /businesses/{businessId}/stores/{storeId}/baseline/retry` | `{twinVersion}`의 명시적 재시도 |

TWIN-04 헤더는 양의 Twin 버전 `If-Match`, UUID `Idempotency-Key`가 필수다.

```text
request = {
  revenueTrend?, materialCostRate?, seasonality?, userConfirmed: true,
  baselineAssumptions: ApprovedBaselineAssumptions
}
response 200 = {
  twinVersion, assumptions, rerunRequired: true, affectedScenarioIds: null,
  calculation: {
    status: NOT_REQUESTED|PENDING|RUNNING|SUCCEEDED|FAILED,
    retryable: boolean
  },
  readiness: {monthly: boolean, daily: boolean, limitations: string[]}
}
```

200은 저장 성공이며 계산 완료가 아니다. 동기 Engine 실행을 하지 않는다.
409는 버전/멱등 충돌, 400은 입력 검증 오류, 422는 사용자 확인 또는 baselineAssumptions 누락이다.
Financial이 영향 계획을 열거하지 않았으므로 affectedScenarioIds는 null이다. 빈 목록으로 '영향 없음'을 주장하지 않는다.
rerunRequired=true와 기존 STALE 판정을 유지한다.
같은 멱등 키/같은 정규화 요청은 최초 응답, 같은 키/다른 요청은 충돌이다.
FIN-I31에는 Gateway가 검증한 `expectedVersion`, `idempotencyKey`, `minimumReserveAmount`를 추가한다.
최소 유지 잔액은 최초 Auth 설정을 동결하며 클라이언트 값이나 재시도 당시 설정으로 덮어쓰지 않는다.

## 공개 Gateway 저장·조회·재시도 (Task 4)

TWIN-01의 공개 body는 `{reason,baseDate?}`만 받는다. Gateway는 Auth의 접근권한과 내부 매핑을
검증하고 현재 `minimumReserveAmount`를 private 접수 body에 추가한다. 같은 키의 재접수와
Job 재시도는 Financial의 최초 캡처를 유지한다. TWIN-04도 `If-Match: 18`처럼 따옴표 없는
양의 버전 번호와 UUID 키를 사용한다. 응답 ETag `"19"`의 숫자가 다음 수정의 If-Match 값이다.
공개 body의 actorId/userId/businessId/storeId/minimumReserveAmount와 알 수 없는 필드는 거절한다.
소수 원, 문자열 숫자, JS 안전 정수 범위 밖 금액은 반올림하지 않고 거절한다. 비율·계절성은
정확한 십진수로 운반하며 세트 간 모순·원천 관계·효력 기간의 최종 검증은 Financial이 수행한다.

TWIN-02/03/05에 `readiness:{monthly,daily,limitations}`와
`calculation:{status,retryable}`를 추가한다. `assumptions`는 승인 세트 또는 null이다.
Financial의 월별 준비 상태와 명시 요청에서 고정한 reserve, Simulation의 성공 결과가 필요하며,
범위·선택 버전·asOf·assumptionVersion·modelVersion·고정 reserve가 일치해야 `simulationReady=true`다.
TWIN-02/03은 선택한 Twin 버전의 baseline을 명시 조회하여 TWIN-05와 같은 조건을 사용한다.
관측 `availability=INCOMPLETE`, forecastBasis.dataQuality와 관측 한계는 그대로 유지한다.
계산 준비가 관측 완전성이나 수익·안전 보장을 뜻하지 않는다.

schema2 계산은 동결 `monthlyBaseline` 12개 행의 confidence를 모두 검증하고 가장 낮은
등급(LOW < MEDIUM < HIGH)을 일별·월별 엔진에 함께 전달한다. 전부 HIGH이면 HIGH,
HIGH/MEDIUM 혼합이면 MEDIUM, LOW가 하나라도 있으면 LOW다. 관측 기간 기반
`confidenceLevel` 헤더는 유효성을 검증하되 그대로 보존하며 예측 등급을 대체하지 않는다.
기본 예상과 일반 schema2 카드 소비에 같은 규칙을 적용하고 legacy schema1은 유지한다.
현재 엔진은 실행당 한 등급만 받으므로 더 높은 등급인 월도 전체의 보수적 등급으로 표시되는
제약이 있다. 월별 등급을 개별 전달하려면 별도 엔진 계약 확장이 필요하다.

SIM-I06 no-row의 NOT_REQUESTED는 Simulation 행 부재다. Financial이 월별 준비된 명시 요청을
동결했다면 공개 상태는 PENDING이다. 부분/사용자 문맥 없는 입력은 NOT_REQUESTED다.
PENDING/RUNNING/FAILED에서도 알고 있는 매출·비용·현금 입력과 가정은 유지하고,
미계산 잔액과 위험은 null이다. FAILED의 재시도 가능 여부는 저장 상태의 retryable을 따른다.
하류 형식 오류·다른 범위/버전·금액/시계열 불일치는 안전한 503 SERVICE_UNAVAILABLE이며
부분 데이터를 완전한 결과로 가장하지 않는다. GET으로 저장·Outbox 생성·계산·재시도를 하지 않는다.

성공 시 monthly는 Financial의 매출/비용/근거에 Simulation의 같은 월 cashIn/cashOut을 대조하고
netCashFlow와 endingBalance를 더한다. summary.endingBalance는 12번째 월말 잔액이다.
currentMonthBasis.monthStartBalance는 Simulation의 같은 첫 월 시작 잔액이고 실제/잔여 구분은 유지한다.
daily는 30개 `{date,startingBalance,cashIn,cashOut,endingBalance,confidence}` 또는 명시 null이다.
monthlyRisk/dailyRisk는 [SIM-I06](internal/simulation.md)의 금액·기간 위험 구조만 공개하며
private scope/source/actor ID를 전달하지 않는다. 위험이 없던 날짜/월과 minimumGoalMargin은
명시 null이다. daily가 없다고 일중 안전을 주장하지 않는다. include의 daily/monthly는 해당
최상위 배열의 포함 여부를 제어하며 readiness의 축은 항상 별도로 제공한다.

과거 조회는 Financial↔Simulation의 동결 reserve끼리 비교한다. 현재 Auth 설정 변경으로
과거 결과를 무효화하거나 수치를 덮어쓰지 않는다. 현재 설정 표시는 과거 결과 근거와 분리한다.
새 저장/명시 분석만 현재 Auth 설정을 캡처한다.

TWIN-08은 `POST .../baseline/retry`, body `{twinVersion:18}`이고 성공200은
`{status:"PENDING"|"RUNNING"|"SUCCEEDED"|"FAILED"|"NOT_REQUESTED",retryable:boolean}`이다.
private 응답의 사업장/매장/버전과 상태 조합을 검증한 뒤 두 상태 필드만 반환한다.
이 응답은 재접수/현재 상태이며 새 계산 완료를 보장하지 않는다. 이후 같은 요청 범위·버전의
TWIN-05를 조회한다. 없는/불완전한 입력 재시도는409 TWIN_NOT_READY이고, FAILED만 재큐잉한다.
이미 PENDING/RUNNING/SUCCEEDED인 요청은 Simulation의 현재 상태 반환 규칙을 따른다.

TWIN-02/03/05는 숫자 ETag를 편집용 버전 토큰으로 유지하되 `Cache-Control: no-store`를 반환한다.
같은 버전에서도 상태가 변하므로 If-None-Match가 같아도 최신 본문200을 반환하고304로 대체하지 않는다.
클라이언트는 같은 scope/version으로 2초 간격 최대30회만 폴링한다. SUCCEEDED/FAILED/NOT_REQUESTED,
사업장·버전 변경, 화면 이탈에서 중단한다. 최대 횟수까지 PENDING/RUNNING이면 지연 안내와
명시적 새로고침을 제공하며 실패로 꾸미거나 자동 retry POST를 보내지 않는다. 캐시를 재사용하지 않고,
요청 후 선택 범위·버전이 바뀌면 늦은 응답을 폐기한다. 프런트 동작 검증은 Task6에서 수행한다.

## 승인 입력 세트

전체 교체이며 PATCH/이전 승인 행의 합산이 아니다. JSON 필드명은 아래와 같다.

```text
ApprovedBaselineAssumptions = {
  schemaVersion: 1,
  effectiveFrom: LocalDate, effectiveTo: LocalDate,
  revenue: {
    sourceScope: POS_ONLY,
    acceptedPartialHistory: boolean,
    monthlyGrowthRate: decimal|null,
    seasonality: {monthNumber: decimal},
    confirmedClosedDates: LocalDate[],
    currentDay?: {date: LocalDate, remainingRevenue: integer}|null
  },
  costs: [{
    id: string, category: string, driver: FIXED|REVENUE,
    amount: integer|null, rate: decimal|null,
    effectiveFrom: LocalDate, effectiveTo: LocalDate,
    replacesRecurringPatternId: string|null,
    paymentDay: integer, paymentMonthOffset: integer,
    currentMonthPayment: UNKNOWN|PAID|PENDING,
    cashTreatment: SEPARATE_PAYMENT|WITHHELD_FROM_REVENUE
  }],
  receipts: [{id: string, share: decimal, delayDays: integer, feeRate: decimal}],
  otherPayments: [{
    id: string, category: LOAN|TAX|OTHER, amount: integer, dueDate: LocalDate,
    state: UNKNOWN|PAID|PENDING, replacesSourceKey: string|null
  }],
  confirmations: {
    operatingCosts: UNKNOWN|CONFIRMED|NONE,
    receipts: UNKNOWN|CONFIRMED|NONE,
    debtPayments: UNKNOWN|CONFIRMED|NONE,
    taxPayments: UNKNOWN|CONFIRMED|NONE,
    otherPayments: UNKNOWN|CONFIRMED|NONE,
    cashScope: UNKNOWN|CONFIRMED,
    reconciliation: UNKNOWN|CONFIRMED
  },
  taxReserveAmount: integer|null
}
```

날짜는 ISO 달력일이며 모든 기준일·월 경계는 `Asia/Seoul`의 동결 `asOf`로 결정한다.
가정의 전체 효력 구간은 달력 월 전체이고 기준월부터 11개월 뒤 월말까지 포함해야 한다.
개별 비용의 중간 효력일은 저장 가능한 미지원 입력으로 표시하고 실행을 막는다. 월할하지 않는다.

금액은 0 이상 `9,007,199,254,740,991` 이하 원 단위 정수다. 소수 원/정수 범위 초과는 거절한다.
생성된 월/일별 금액도 범위를 검사한다. 원가율·수수료율·비중은 0..1의 정확한 십진수다.
파생 진단 `availableCash=currentCashBalance-remainingFixedCost-taxReserve`는
`-9,007,199,254,740,991`부터 `9,007,199,254,740,991`까지 허용한다. 범위를 벗어나면
승인 저장 트랜잭션 전체를 400 VALIDATION_ERROR로 거절한다. null을 0으로 바꾸거나 clamp하지 않는다.
성장률은 -1 초과 1 이하다. 계절성은 비율이 아닌 비음수 **배수**여서 1 초과를 허용한다.
금액 0과 null을 구분한다. FIXED는 amount만, REVENUE는 rate만 가진다.
paymentDay는 1..31이고 해당 지급 월말로 clamp한다. paymentMonthOffset은 0..12,
delayDays는 0..366 달력일이다. 영업일/공휴일 정산으로 표시하지 않는다.

각 컬렉션은 최대 366개, 계절성 키는 1..12다. ID는 `[A-Za-z0-9_.:-]{1,64}`이고
각 목록 내 유일한 클라이언트 안정 참조다. 내부 DB ID를 받지 않는다. 대체 대상은 서버가 노출한
안정 공개 참조이며 문자열의 접두사·숫자·날짜를 추측해 해석하지 않는다.
UNKNOWN과 항목의 공존은 미확인 세트다. NONE은 해당 목록이 비어야 하며 CONFIRMED는 항목이 있어야 한다.
빈 비용/부채/세금/기타 목록을 0으로 취급하려면 NONE을 명시한다. receipts NONE인데 향후 양의 매출이
있으면 유입 조건이 없으므로 미준비다. 알 수 없는 enum, 중복 ID, 잘못된 날짜/비율은 거절한다.

신규 쓰기는 baselineAssumptions가 필수다. 기존 REVIEW-only(미구현) legacy body 단독 요청은
지급일 등을 생성하지 않고 422로 거절한다. top-level trend/material/seasonality는 선택적 일치 검증 alias다.
GROWTH는 양의 성장률, DECLINE은 음수, FLAT은 0과 일치해야 한다. legacy seasonality[].revenueRate는
`multiplier=1+rate`로 변환하며 materialCostRate는 적용되는 MATERIAL_COST 원가율과 일치해야 한다.
alias 미전달은 null growth의 시스템 모델 선택을 0 성장으로 덮지 않는다. 중복 내용이 다르면 거절한다.
서버만 `{approvedByUserId, confirmedAt, assumptionVersion, minimumReserveAmount}`를 내부에 기록한다.
클라이언트 `source=USER_APPROVED`는 승인 근거가 아니다. 도메인 출력의 `approved-schema-1` 표시는
스키마 표식일 뿐이며 저장 계층은 실제 정규화 승인 해시/버전으로 반드시 교체한다.

## 당일·매출·손익

`acceptedPartialHistory`는 불완전한 과거를 LOW 예측에 사용하는 동의다. 관측 `complete`나
`ForecastBasis.dataQuality`를 AVAILABLE로 승격하지 않는다. 오늘 POS가 없거나 불완전하면
당일 잔여 전망을 확인해야 한다. `revenue.currentDay`는 당일 관측 매출에 **추가로 남은 매출**이며
명시한 0도 유효하다. date가 asOf 현지 날짜와 일치할 때만 적용하고 이전 날짜의 승인은 재사용하지 않는다.
관측 실제값은 유지한다. 미확인 시 `CURRENT_DAY_REMAINDER_UNCONFIRMED`, monthly/daily 모두 false다.
기존 schema1 예측의 부분 조회 동작은 유지한다. 오늘 휴무와 양의 당일 잔여는 모순이므로 거절한다.

RevenueForecaster의 동일 후보 선택 결과를 일별로 노출하고 월 합계와 공유한다. 사용자 월 성장률은
RECENT_LEVEL에 `(1 + growth)^offset`을 적용한다. 기준월 offset=0, 다음 달=1이다.
시스템 추세와 중첩하지 않는다. 기존 후보의 과거 검증은 보존하지만 승인 override 검증으로 주장하지 않는다.
계절 배수는 미래 매출에만 적용하며 12개월 계절 검증을 주장하지 않는다.

관측 없는 날을 휴무 0으로 메우지 않는다. 명시한 confirmedClosedDates만 USER_APPROVED 휴무 근거다.
그 날짜에 기준시점에 알려진 POS 행이 있으면 충돌한다. 승인 날짜로 기존 관측의 complete를 변경하지 않는다.
선택 범위는 POS_ONLY이며 POS와 배달 매출을 합산하지 않는다. 학습 자료 없음은 12개월 0원 배열이 아니다.

```text
variableCost(month) = sum(HALF_UP(forecastGross(month) * eachRevenueCost.rate))
contributionMargin = forecastGross - variableCost
operatingCost = variableCost + fixedOperatingCost
operatingResult = forecastGross - operatingCost
```

운영 범주는 MATERIAL_COST, RENT, PAYROLL, UTILITY, SUBSCRIPTION, COMMISSION, MARKETING,
OPERATING_COST다. 미지원 비용 범주/기간은 미준비이며 임의 재분류하지 않는다.
이자·원금 분해, 세액 추산, 감가상각은 생성하지 않는다. taxReserveAmount는 명시 준비금이며 지급 일정이 아니다.

## 잔여 현금 원장과 중복 방지

도메인 출력은 `ApprovedBaselineProjection(projection, futureCash, readiness)`다.
`FutureCash(sourceKey, dueDate, direction, amount, category)`의 dueDate는 LocalDate이며 모든 행은
동결 현재 잔액에 아직 반영되지 않은 잔여분이다. 당일 PENDING을 임의 미래 시각으로 조작하지 않는다.

날짜별 잔여 매출의 gross를 승인 share에 따라 floor 배분한 뒤 소수 나머지가 큰 순서로 1원씩 배분한다.
동률은 receipt ID 오름차순이다. 입력 순서와 무관하고 일별 gross 합계를 보존한다.
receipt의 예정일은 매출일+delayDays이며 순입금은 아래와 같다.

```text
receiptNet = allocatedDailyGross - HALF_UP(allocatedDailyGross * feeRate)
```

WITHHELD_FROM_REVENUE는 REVENUE/COMMISSION만 가능하다. 비율 합계는 명시 receipt의
가중 feeRate 합계와 일치해야 하며 전망 각 월에서 효력 범위도 일치해야 한다. 별도 OUT은 만들지 않는다.
수수료 손익은 월 발생 기준으로 반올림하고 현금 수수료는 일/채널별 순정산에서 반올림하므로 차이가 날 수 있다.

SEPARATE_PAYMENT는 비용 ID+발생 월당 한 번 생성한다. 지급월은 발생월+offset이다.
기준월 PAID는 현재 잔액에 이미 반영되어 잔여 지급이 없다. PENDING은 dueDate >= asOf 현지 날짜여야 한다.
UNKNOWN/미해소 연체는 미준비다. 과거 발생 매출을 다시 receipt로 만들지 않고 기존 UNMATCHED 예정 원천만 사용한다.
기존 예정은 sourceKey별 동일 행을 1회 포함하고 값이 다른 중복은 거절한다. MATCHED는 제외한다.
같은 키의 관측 실제와 미대사 예정, UNKNOWN 대사, 기준시점 이전 미해소 예정은 실행을 막는다.

Payment의 replacesSourceKey는 같은 원천 하나를 해소한다. 대체 후 원행을 다시 더하지 않는다.
공개 입력에서는 선택한 동일 Twin의 `scheduledCashflows[].scheduledCashflowId`를 그대로
`replacesSourceKey`로 전달한다. 현재 두 값의 원천은 모두 새 Snapshot에 동결한
`financial_twin_cash_flow.source_public_id`(`cfe_` 공개 ID)다. 프런트가 내부 PK나 날짜·금액으로
키를 합성하거나 과거 `sch_` 예시를 변환하지 않는다. ID가 null인 과거 행은 새 대체 대상으로
선택할 수 없으며 이미 저장된 승인 세트의 참조는 그대로 보존한다. UI는 OUT·미대사 후보를
제안할 수 있지만 조회 목록에 있다는 사실만으로 유효한 대체가 확정되지는 않는다. 저장 시
새 캡처의 계산 대상 원천에 대한 존재·현금 반영·대사·관측 실제·중복 검증이 최종 기준이고,
검증 실패 시 입력을 보존하여 사용자가 수정하도록 안내한다.
없는 원천/이미 지급된 원천/유입 원천/중복 대체는 거절한다. CONFIRMED_RECURRING 비용은
replacesRecurringPatternId가 명시되어야 하며 남은 효력 범위에 빈틈이 있으면 미준비다.
정체를 해소하지 않은 기존 ScheduledCash OUT과 생성 비용 지급이 공존하면
`CASH_OUTFLOW_RELATION_UNCONFIRMED`로 차단한다. 날짜/금액이 같다는 이유로 자동 매칭하지 않는다.
NONE 비용과 독립 OTHER 지급은 허용한다. 부채 NONE과 관측 양의 부채 모순은 통합 경계에서 거절한다.

현금 원장 행은 12개월 이후도 보존하고 `PAYMENTS_OUTSIDE_HORIZON`으로 알린다.
12개월 월별 합계에는 해당 기간의 행만 들어간다. 기준월 cashIn/out은 실제 MTD+잔여이며
remainingCashIn/out은 잔여만이다. 현재 잔액에 전체 MTD를 다시 더하지 않는다.
monthly/daily 준비 상태는 같은 원장의 완성도를 검사한다. 현재 지원하는 전부 일자 확정 입력은 양쪽 준비가 같고,
향후 월별 전용 입력을 지원하더라도 일별 근거가 없으면 daily를 true로 만들 수 없다.
자료 부족 시 현금 합계/잔액을 0으로 채우지 않는다. Financial projection의 endingCash는 null이며 Simulation 결과만 사용한다.

## 이벤트·조회·후속 소비자

`FINANCIAL_TWIN_UPDATED`는 schemaVersion=1과 기존 필드를 보존한다. 선택 필드
`baselineCalculation={userId,requestId,inputVersion:2}`는 승인 입력과 같은 트랜잭션에서만 발행한다.
필드 없는 기존 이벤트는 기본 예상 계산을 시작하지 않는다. ACTIVE와 별도 consumer group을 사용한다.
reserve/model/assumption 값은 이벤트의 임의 필드가 아니라 해당 불변 Financial 버전에서 다시 읽는다.
범위·버전·문맥 불일치 입력은 거절한다. 조회 GET으로 계산/승인 저장/계획 활성화를 수행하지 않는다.

월별 상세는 같은 동결 버전의 OBSERVED·현금반영·내부이체 제외 행만 대상으로 한다.
선택 월 전체 합계와 필터/페이지 건수를 구분한다. 현재 원본으로 과거 표시명·거래를 보충하지 않는다.
FIN-I29/TWIN-07은 source_known_at과 서울 월 경계까지 동결 진단에 맞추고,
`source_public_id`와 `counterparty_name`의 마스킹 복사본만 노출한다. 구버전 ID/표시명
부재는 명시 null이며 새로운 식별자를 만들거나 은행 description으로 대체하지 않는다.

Task1~6은 도메인·Financial 저장·Simulation 계산·Gateway 운반·동결 상세·기존 화면 연결을 구현한다.
이 문서 자체는 브라우저 또는 전체 HTTP/Kafka E2E 통과 증거가 아니다. Task7의 독립 boot artifact와
격리 인프라 검증, 브라우저 실제 확인은 [검증 기록](../reviews/2026-09-17-baseline-completion-verification.md)에서
실행한 경로와 미제공 부분을 구분한다. CARD-08은 공개 인증된 미리보기 계산이며 결과를 저장하지 않는다.
현재 기준의 공개 SCN 생성/SIM-01 미제공을 이 작업에서 새 API로 보충하지 않는다.
과거 migration/JSON을 변경하지 않는다.
