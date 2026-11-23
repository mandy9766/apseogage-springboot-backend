# BE-020 최초 분석 Job·공개 Twin·부분 기본 예상 연결

작성일: 2026-09-16

상태: 사용자 승인 범위의 구현 설계. HTTP 전체 READY/전체 기능 완료 선언은 아니다.
사용자 승인: Financial 최초 분석 작업 저장·조회·재시도, 기존 화면 실제 API 연결,
계산 가능한 매출 예상과 자료 부족 구분, 준비 전 실행 제한, 자동 재평가 비활성 유지.

근거 Requirement: FR-TWIN-001~008, FR-TWIN-011~012, FR-TWIN-016~019, FR-JOB-002~006.
관련 API: TWIN-01~03·05, JOB-01·03. TWIN-04/06~07 신규 구현은 제외한다.
관련 Event: FINANCIAL_SYNC_REQUESTED, FINANCIAL_TWIN_UPDATED.
이전 Spec: [기본 예상 내부 구현](2026-09-16-baseline-forecast-be020.md).
요구사항과 차이: 없음. 자료 부족을 0으로 채우지 않는 FR-TWIN-008을 공개 응답까지 적용한다.
API 변경 여부: 있음. 아래 부분 응답과 TWIN_BUILD Job 변형을 추가한다.
Event Contract 변경 여부: 있음. 기존 Financial 작업 Topic에 TWIN_BUILD 변형을 추가한다.

## 목표와 제외 범위

실제 로그인 사업장·매장으로 수동 최초 분석을 요청하고, 영속 작업을 복원/재시도하며,
동결된 Twin·진단·12개월 매출 전망을 기존 화면에서 확인한다. 현재 실데이터의 비용·정산·지급
완전성이 없다는 사실을 숨기지 않는다. 분석 성공은 입력 스냅샷 생성 성공이며 계산 준비 완료가 아니다.

새 비용/지급일 입력 UI, 전체 원천 완전성 인증, TWIN-04 가정 편집, 미연결 Dashboard ACTIVE 결과,
Simulation 위험·Auth 잔액 목표 조립, 자동 Twin 갱신/자동 재평가 활성화, MR 병합·배포는 제외한다.
기존 실행 API의 입력 검증은 보존하고 신규 화면에서 simulationReady=false면 실행을 차단한다.

## 설계 결정

- 기존 SYNC_JOB은 소스별 형제 작업·외부 수집·lease와 강하게 결합돼 있다. 이를 nullable 소스까지
  확장하지 않고 financial.twin_build_job을 추가한다. Gateway에는 DB 계정을 추가하지 않는다.
- TWIN-01의 202/Job 계약을 유지한다. 기존 내부 동기 생성 API를 공개 라우트로 그대로 노출하지 않는다.
- 기존 Sync/Import Job을 깨지 않고 JOB-01/03에서 TWIN_BUILD를 추가 조회한다. 원본 Job 매장 권한을
  먼저 확인하며, 다른 매장/사업장의 Job 존재 여부와 내부 PK를 공개하지 않는다.
- 부분 결과는 INCOMPLETE·simulationReady=false, 숫자 미제공은 null, 사유는 limitations다.
  예상 매출을 현금 유입으로, 비용을 지급액으로, 자료 없음·오류를 0 또는 샘플로 바꾸지 않는다.

## 접수·실행·복구

1. Gateway가 로그인 사용자와 공개 businessId/storeId 권한을 확인해 숫자 내부 문맥을 만든다.
2. POST twins는 reason(INITIAL/USER_CONFIRMATION/NEW_DATA/CLASSIFICATION_CHANGED), 선택 baseDate와
   UUID Idempotency-Key를 받는다. 임의 과거 기준일은 현재 writer로 재현할 수 없으므로 요청 당시
   KST 오늘 외 날짜는 VALIDATION_ERROR다. 같은 키 재요청은 날짜가 바뀌어도 저장된 요청을 재조회한다.
3. Financial은 매장당 진행 작업 하나를 DB에서 보장한다. 같은 키·같은 본문은 같은 Job으로 200,
   같은 키·다른 본문은 409 IDEMPOTENCY_KEY_REUSED, 다른 키의 진행 요청은 409 TWIN_BUILD_ALREADY_RUNNING.
   미확인 반복 후보가 있으면 422 UNCONFIRMED_CANDIDATES_EXIST. 접수에 없는 사용자 승인 사실은 만들지 않는다.
4. Job+Outbox를 원자 저장한 뒤 202다. FINANCIAL_SYNC_REQUESTED payload는
   {jobId, jobType:"TWIN_BUILD", storeId}; envelope businessId와 최초 eventId를 저장 행과 대조한다.
   batch handler는 기존 IMPORT 처리와 분리하며 잘못된 유형/범위를 실행하지 않는다.
5. batch에서 claim/lease로 실행한다. 재전달·죽은 worker 복구는 같은 Job의 고정 generationKey로
   TwinVersionWriter.create를 재호출해 이미 생성된 버전을 재사용한다. 기존 writer의
   REQUIRES_NEW·멱등·Snapshot/Outbox 원자성을 보존한다. Job 완료 기록 전 crash도 버전을 늘리지 않는다.
6. 실패 사유는 안전한 코드·고정 문구만 공개한다. FAILED && retryable인 사용자 재시도는 새 Job과
   retryOfJobId를 만들며 원본 generationKey를 이어받는다. 아직 생성되지 않은 입력 스냅샷을
   접수 시점에 고정한 것처럼 표현하지 않는다. 실제 asOf는 writer가 성공적으로 캡처한 시각이다.
7. GET은 원본 데이터 조회·새 버전 생성·예상 재계산을 하지 않는다. 최신 버전 선택과 데이터 조회는
   같은 트랜잭션에서 정확한 business/store 범위로 한다. 과거 baseline 없는 버전은 미준비 오류다.

## 공개 응답 보완

TWIN-02/03에는 businessId/storeId(공개 ID), twinVersion, baseDate, createdAt, currentCash,
dataRange, confidence, recurringOutflows/Inflows, scheduledCashflows, settlementPattern,
assumptions, versions, sourceWatermark를 사용한다. 확인되지 않은 currentCash/정산패턴/가정/버전은
null 허용이며 availability·limitations로 구분한다. 자료를 실제 보유한 기간만 표시하고 빈 배열과
완전성은 구분한다. 진단은 동일 동결 projection의 diagnostic 객체를 함께 제공한다.

TWIN-05에는 기존 필드를 보존하되 다음 부분 응답을 추가한다.

```json
{
  "availability": "INCOMPLETE",
  "simulationReady": false,
  "engineVersion": null,
  "minimumReserveAmount": null,
  "summary": {"endingBalance": null},
  "dailyRisk": null,
  "monthlyRisk": null,
  "daily": null,
  "limitations": ["COST_PAYMENT_TERMS_UNKNOWN"]
}
```

- baselineId는 DB에 저장한 bsl_ 공개 ID다. 내부 PK를 접두사로 포장하지 않는다.
- businessId/storeId(공개 ID), twinVersion, asOf, baseDate, baseMonth, forecastBasis,
  currentMonthBasis, costComponents, baselineOperatingExpenseMonthly를 같은 동결 버전에서 반환한다.
- include=monthly이면 정확히 12개월 monthly를 반환한다. 모델 생성 불가인 달도 month는 유지하고
  금액은 null/INCOMPLETE다. 항목별 revenue/cost/cash와 confidence를 보존한다.
- monthly의 netCashFlow/endingBalance와 risk는 원래 계산 결과가 없으면 null이다.
  부분 매출 전망만으로 안전/수익성/현금 부족 판정을 만들지 않는다.
- include=daily 요청의 미계산 daily는 null이며 사유를 제공한다. 미요청 구간은 생략 가능하다.
- 완전한 Simulation/최소 유지 잔액 결과 연결 전까지 공개 결과는 INCOMPLETE다. 내부 데이터만
  AVAILABLE인 fixture를 넣었다고 public simulationReady=true로 올리지 않는다.

## UI

최종 오프라인 프로토타입의 분석/최초 보고서/진단/기본 예상 영역과 레이아웃을 유지한다.
공유 API client와 로그인 선택 사업장·매장을 사용한다. Job은 실제 서버 상태만 폴링하고
새로고침 시 식별자·멱등 키만 복원한다. 사업장 전환 시 이전 데이터와 늦은 응답을 폐기한다.
자료 부족은 해당 위치에 표시한다. 전체 샘플 숫자나 성공 타이머를 실제 응답 fallback으로 쓰지 않는다.
예상 매출은 현금흐름 그래프에 넣지 않고 원래 상세 수치 영역에서 매출임을 명시한다.
미연결 ACTIVE 결과를 기본 예상으로 덮어쓰지 않는다. 입력 보완이 없는 동안 새 계산 진입은 이유와 함께 비활성이다.

## DB·문서 영향

새 V18로 twin_build_job과 baseline public_id를 추가한다. Develop의 V1~V16은 수정하지 않는다.
2026-09-16 사용자 승인 Develop 통합으로 BE-006의 V15·V16을 보존하고, 미병합 BE-020 baseline/job
파일을 V17·V18로 이동했다. 종전 작업 브랜치 V15·V16을 적용한 DB는 별도 이력 대조와 데이터 보존
전환 절차가 필요하다. `repair`나 이력 삭제·DB 초기화를 자동 수행하지 않는다.
기존 baseline ID 보강은 식별자만 생성하며 과거 숫자·출처를 재생성하지 않는다.
API TWIN/JOB/internal Financial, Event, ERD, schema ownership, CURRENT_STATE와 검증 기록을 함께 갱신한다.
고정 아키텍처·과거 병합 Spec·자동 refresh 및 reevaluation 기본 false는 변경하지 않는다.

## 테스트 기준

- DB: 접수 중복/동시성/다른 본문/다른 범위/후보 미확인, Job-Outbox rollback, 중복 실행,
  worker 완료 전 crash 복구와 같은 Twin 버전, FAILED 재시도 멱등, V17 기존 데이터 보존.
- HTTP: 실제 내부 Controller와 DB, Gateway 권한/가짜 내부 헤더/공개 ID/오류 allowlist/Location/ETag,
  기존 IMPORT JOB-01/03 회귀와 TWIN_BUILD 조회/재시도.
- 응답: 버전/12개월/asOf 고정, GET 무변경, null과 0 구분, 부채 현금 상계 금지,
  자료 없음·부분 매출·INCOMPLETE 비용/현금, 늦은 응답/매장 전환.
- FE: 실제 client mapping, 로딩/404/오류/재시도/복원/자료 부족/실행 차단, 기존 프로토타입 영역 보존.
- 최종 Financial/Gateway/Simulation 회귀·bootJar, FE test/typecheck/build, 가능하면 로컬 실제 HTTP 확인.
  실행하지 못한 브라우저/실제 Kafka/배포 검증은 별도로 남긴다.
