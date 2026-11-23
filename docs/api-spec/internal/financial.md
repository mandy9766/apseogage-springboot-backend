# Internal — Financial Service

2026-09-23 사용자 승인 후속: FIN-I01은 schema 1/2를 유지하며 별도 estimatedBaseline schema 3을
지원한다. FIN-I21~29 조회의 estimatedAssumptions/estimationProvenance와 출처·문맥 검증은
[자동 추정 입력 계약](../baseline-completion.md#2026-09-23-자동-추정-입력-schema-3--사용자-승인-구현-review-유지)을 따른다.
자동 추정과 사용자 승인 저장 FIN-I31을 구분하며 REVIEW 상태는 유지한다.
명시적 분석의 schema 3은 원본 정산·카드·세금·대출과 관측 기반 비용을 동결하며, 날짜별
`futureCash`가 실행 일정이다. 수치 요약의 지연일/지급일로 이 일정을 재생성하지 않는다.
공개 `estimationProvenance.scheduleMode`는 지원되는 동결 원본 규칙의 근거가 있을 때만
SOURCE_DOCUMENTED, 그 외 UNKNOWN이다. 실제 승인·문맥 없는 캡처·GET의 읽기 전용 동작은 유지한다.
예정 보험료는 같은 범위·관측시점의 해시 검증 원본 planned-expenses와 futureOtherPayments를
참조·금액·날짜·원분류·상태별로 대조한 경우만 일회성 비용/출금으로 동결한다. 문서 누락은 UNKNOWN이며
사용자 예정 지출 관계 검증을 우회하지 않는다. 보험 보장 기간 대신 지급기일에 인식하는 단순화를 표시한다.

> 제공: Financial Service (김민서) · 소비: Simulation Service (최태선·고대영)
>
> 호출 규약은 [`common.md` §13](../common.md#13-내부-호출-규약-internal-rest)을 따른다.

`financial` 스키마는 Financial Service가 소유한다. 다른 서비스는 **여기 있는 계약으로만** 그 데이터를 받는다 (CLAUDE.md §6).

| ID | 용도 | 소비자 | 상태 |
|---|---|---|---|
| [`FIN-I01`](#fin-i01-확정-twin-snapshot-조회) | 확정 Twin Snapshot | Simulation (Job 시작 시) | `REVIEW` |
| [`FIN-I02`](#fin-i02-챗봇용-금융-safe-context) | 챗봇용 금융 Safe Context | Simulation (`AI-11`) | **구현됨** |
| [`FIN-I03`](#fin-i03-내-가게-진단-요약) | 내 가게 진단 요약 | Gateway (`AI-15`) | **구현됨** |
| [`FIN-I04`](#fin-i04-twin-기준-버전-조회) | Twin 기준 버전 조회 (번호·시각만) | Simulation (`AI-14`) | **구현됨** |
| [`FIN-I05`](#fin-i05-반복-후보-목록) | 반복 후보 목록 | Gateway (`REC-01`) | **구현됨** |
| [`FIN-I06`](#fin-i06-반복-후보-확인수정제외) | 반복 후보 확인·수정·제외 | Gateway (`REC-02`) | **구현됨** |
| [`FIN-I07`](#fin-i07-반복-후보-일괄-확정) | 반복 후보 일괄 확정 | Gateway (`REC-03`) | **구현됨** |
| [FIN-I08~10](settlement-assumptions.md) | 카드 입금 가정 추정·사용자 결정·AI 설명 (S15P21A308-239 / BE-008) | Gateway / Financial Twin | 내부 구현·AI-I02 연결 · 계약 REVIEW / 공개·Twin 연결 미완료 |
| [FIN-I11~15](delivery-import.md) | 쿠팡이츠 명세 검증·Import 접수/결과·Job 조회/재시도 (S15P21A308-240 / BE-009) | Gateway | 사용자 승인 구현 범위 · 팀 READY/배포 별도 |
| [`FIN-I16`](#fin-i16-거래-분류-변경분석-제외) | 거래 분류 변경·분석 제외 | Gateway (`TX-02`) | `REVIEW` |
| [`FIN-I17`](#fin-i17-분류-규칙-목록) | 분류 규칙 목록 | Gateway (`TX-03`) | `REVIEW` |
| [`FIN-I18`](#fin-i18-분류-규칙-되돌리기) | 분류 규칙 되돌리기 | Gateway (`TX-04`) | `REVIEW` |
| [`FIN-I19`](#fin-i19-분류-적용-대상-조회) | 분류 적용 대상 조회 | Gateway (`TX-05`) | `REVIEW` |
| [FIN-I20](store-onboarding.md#fin-i20--financial-매장-온보딩-상태) | 실제 매장 데이터 연결·Twin 상태 | Gateway (`STORE-01·02`) | S15P21A308-333 / BE-002-3 사용자 승인 구현 범위 · 팀 READY 별도 |
| [FIN-I21~27](twin-public.md) | 최초 분석 Job·동결 Twin·부분 기본 예상 | Gateway (`TWIN-01~03·05`, `JOB-01·03`) | BE-020 후속 사용자 승인 범위; 팀 READY/배포 별도 |
| [FIN-I31](twin-public.md#2026-09-17-승인-가정-저장-사용자-승인-범위-팀-review-유지) | 승인 입력 세트·새 Twin 원자 저장 | Gateway (`TWIN-04`) | 2026-09-17 사용자 승인 범위; 팀 REVIEW 유지 |
| [FIN-I29](twin-public.md#fin-i29-동결-월별-상세-2026-09-17-구현-팀-review-유지) | 선택 버전 동결 월별 관측 현금 근거 | Gateway (`TWIN-07`) | 2026-09-17 사용자 승인 범위; 팀 REVIEW 유지 |
| [`FIN-I28`](#fin-i28-이벤트-감사-추적-조회) | 이벤트 감사 추적 조회 | Gateway (`TX-10`) | `REVIEW` |
| [`FIN-I30`](#fin-i30-거래-목록-조회) | 현재 거래 목록·필터 집계 | Gateway (`TX-01`) | 2026-09-17 S15P21A308-450 사용자 승인 구현 범위 |
| [`FIN-I32`](#fin-i32-정산-현황-조회) | 매출액·정산액·차이·시차 | Gateway (`SET-01`) | 2026-09-17 S15P21A308-270 / BE-017 · `REVIEW` |
| [`FIN-I33`](#fin-i33-대사-결과-조회) | 대사 상태와 연결 후보 | Gateway (`SET-02`) | 같음 |
| [`FIN-I34`](#fin-i34-대사-수동-연결) | 수동 연결 | Gateway (`SET-03`) | 같음 |
| [`FIN-I35`](#fin-i35-대사-연결-해제) | 연결 해제 | Gateway (`SET-04`) | 같음 |
| [`FIN-I36`](#fin-i36-ai-반복-후보-분류-실행) | AI 반복 후보 분류 실행 | Gateway / 내부 작업 (`AI-007`) | **구현됨** |

## [FIN-I30] 거래 목록 조회

S15P21A308-450 / FR-NORM-001·002·009·011. `GET /internal/stores/{storeId}/transactions`.
검증된 `X-User-Id`, `X-Business-Id`, `X-Store-Id`, `X-Internal-Caller`, `X-Request-Id`를 받는다.
경로 매장과 헤더 매장이 다르면 404이며, Financial이 사업장·매장 동시 범위로 조회한다.
쿼리·200 응답은 [승인 TX-01](../endpoints/tx.md#tx-01-거래-목록-조회)과 동일하다.
내부 PK 대신 `eventId` 공개 식별자를 반환하며, sourceId만 제공자 원본 식별자/null이다.

- from/to는 KST 날짜 양 끝 포함, 미지정 to=오늘/from=to의 3개월 전, 최대 24개월.
- 2026-09-19 247 승인: `eventId` 정확 조회에서 from/to를 생략하면 기본 기간을 적용하지 않는다.
  사업장·매장 격리와 다른 필터는 유지한다. 거래 응답의 `oneTime`은 저장된 일회성 여부다.
- `category`는 콤마 구분 category12. page=0, size=20(최대100).
- 현재 매장에 귀속된 거래만 조회한다. 공용 storeId=null 행은 포함하지 않는다.
- occurredAt 또는 expectedAt의 유효 시각 내림차순, 내부 정렬 키로 동률을 고정한다. 정렬 키는 응답하지 않는다.
- summary는 같은 필터 전체이며 페이지 합계가 아니다. POS와 계좌 사건을 현금 잔액이나 중복 제거 매출로 해석하지 않는다.
- `UNCLASSIFIED`는 UNKNOWN/null category 또는 UNCLASSIFIED 출처다. `CONFIRMED`는 user_confirmed다.
- last included twinVersion은 해당 매장 Twin 포함 이력의 최대 버전/null이다. 변경 반영 완료와 다르다.
- 날짜·원본·반복 패턴·신뢰도·Twin 이력이 없으면 키를 보존한 null을 반환한다.
- 400 VALIDATION_ERROR/INVALID_DATE_RANGE, 404 RESOURCE_NOT_FOUND. 공개 Gateway는 하류 응답 계약 오류/타임아웃을 503으로 처리한다.

FIN-I16~19는 449 승인 TX-02~05를 재사용한다. 이 작업은 분류 저장·규칙·되돌리기를 재구현하지 않는다.
Gateway는 FIN-I19의 숫자 matchCondition.storeId가 인증 범위와 같은지 확인한 뒤 공개 storeId로 바꾼다.
응답 nullable 필드는 생략하지 않는다. 새 마이그레이션·이벤트 변경은 없다.
FIN-I28은 현재 감사 추적에 사용 중이므로 신규 목록에 재사용하지 않는다.

FIN-I20은 매장 온보딩 상태 조회이며 FIN-I21~27은 최초 분석·부분 기본 예상 계약이다. **FIN-I29 는 한때 비어 있었다** — 450 이 FIN-I28 다음으로 FIN-I30 을 쓰면서 건너뛴 자리였고, BE-017 착수 시점에는 그 번호를 메우지 않기로 했다. 그 뒤 S15P21A308-259 가 FIN-I29(동결 월별 상세)와 FIN-I31(승인 가정 저장)을 채워 지금은 28~31 이 이어진다. BE-017 은 FIN-I32 부터 쓴다. 내부 동기 버전 생성·FIN-I01과
비동기 공개 TWIN_BUILD 접수는 서로 다른 계약이다. 후속 공개 연결은 [부분 결과 계약](../twin-public-partial.md)을 따른다.

---

## BE-019 버전 생성·보존 구현 — 2026-09-16

S15P21A308-267 / BE-019의 [Spec](../../specs/2026-09-16-twin-version-management-be019.md)을 따른다.
FIN-I01·공개 TWIN 계약의 REVIEW 상태를 READY로 변경하지 않는다.

- 기존 내부 `POST /internal/twins/{businessId}/versions?reason=...`는 선택적 UUID
  `Idempotency-Key`를 받는다. 같은 Twin 범위·키·사유는 당시 201 응답을 재사용하고,
  사유가 다르면 `409 IDEMPOTENCY_KEY_REUSED`, UUID 형식 오류는 400이다.
  헤더가 없는 기존 호출은 별도 생성 요청으로 처리한다. public TWIN-01의 202 Job 접수와 다르다.
- 버전 생성 사유는 기존 DB의 `INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION /
  USER_CORRECTION / ASSUMPTION_CHANGE`를 유지한다. 사업장/매장 범위는 인증된 내부 문맥을 사용한다.
- 같은 범위의 동시 생성은 잠금·트랜잭션 재시도 후 서로 다른 순번을 받으며, 같은 키는 한 버전으로 수렴한다.
- FIN-I01의 `expectedFlows[].sourceType`도 생성 당시 복사본을 사용한다. V14 이전 예상 흐름에
  출처 복사본이 없으면 현재 원본으로 backfill하지 않고 `409 TWIN_NOT_READY`다.
- 버전에 비식별 계좌별 잔액 근거, 입력 해시·구성별 해시와 판정 버전을 영속한다.
  기존 HTTP 응답에 임의 필드를 추가하지 않는다.
- 실제 분류 변경 API→입력 재검사→새 버전과 과거 버전 조회는 테스트 서버 HTTP로 검증한다.
  Gateway 공개 Twin 경로와 자동 실행 시스템 인증은 별도 선행 작업이다.
- 자동 Twin 갱신은 api/batch 모두 기본 비활성이다. 시스템 인증 계약·실제 자동 실행 검증 후
  batch에서만 활성화한다. 명시적 생성 경로의 Outbox 저장은 유지한다.

## [FIN-I01] 확정 Twin Snapshot 조회

### 2026-09-17 schema 2 승인 입력 추가

기존 필드와 저장된 schema 1 응답은 유지한다. 새 승인 세트가 고정된 버전만 선택
`approvedBaseline`을 반환한다. 저장 input_snapshot은 `{observation,approvedBaseline}`이며
관측 원천·품질·실제 누적은 observation에 별도로 고정한다. 공개 Gateway 응답은 아래 내부 문맥을 노출하지 않는다.

```text
approvedBaseline = {
  inputVersion: 2, assumptions: ApprovedBaselineAssumptions,
  assumptionVersion: SHA256 canonical set hash,
  approvedByUserId, confirmedAt,
  userId?, requestId?, minimumReserveAmount?,
  readiness: {monthly,daily,limitations},
  futureCash: [{sourceKey,dueDate,direction,amount,category}]
}
```

승인자/시각은 원 세트의 확인 문맥이고 userId/requestId/reserve는 이번 명시적 계산 문맥이다.
자동 캡처에는 후자가 없다. 새 값으로 과거 JSON을 보충하지 않는다.
서비스의 NON_NULL 직렬화에 따라 자동 캡처의 userId/requestId/minimumReserveAmount 키는 생략된다.
명시적 부분/준비 입력에는 세 값이 모두 고정된다. forecastBasis.assumptionVersion은
동일한 세트 해시이며 속성/세트 행 순서·십진수 scale·복사 버전 PK·시각이 해시를 바꾸지 않는다.
준비 상태와 dataQuality INCOMPLETE를 구분한다. 소비자는 monthly/daily 및 필요한 신뢰 문맥을 검증해야 한다.
futureCash는 동일 버전의 잔여 현금 입력이며 기존 recurringFlows/expectedFlows를 다시 전개해 더하지 않는다.

2026-09-19 S15P21A308-250 / FE-005·FR-DATA-012: 새 Twin은 사용자 PLANNED 단건·월간 규칙도
동결하여 futureCash에 포함한다. 단건 sourceKey는 cfe_, 월간은 `cfe_:YYYY-MM-DD`이며 서로 다른
예정의 동일 금액/날짜는 별도 흐름이다. 새 공개 응답 필드는 없다. KST 날짜 단위 당일 예정도
잔여 현금이며 과거 단건·미확인 중복 지급은 기존 readiness 차단을 유지한다. 예정은 매출/비용
실적을 생성하지 않는다. schema 1/2 과거 Snapshot과 planned_schedule NULL은 소급 보정하지 않는다.
schema 2의 현금 sourceKey/expectedFlows.flowId는 새 버전에 복사한 source cash_flow_event.public_id(cfe_)다.
event_<PK>/flow_<PK>는 승인 replacement reference가 아니며, 구버전에는 없는 identity를 live 조회로 채우지 않는다.
source-known 시각이 asOf보다 늦은 행은 관측/전망 근거에 사용하지 않는다.

remainingFixedCost는 당월 지급일이 확정된 미지급 FIXED 운영비만 합산하고, taxReserve는 별도 승인
taxReserveAmount다. 세금 지급액이나 Auth minimumReserveAmount로 바꾸지 않는다. 세 구성값이 알려져 있을 때만
availableCash=currentCash-remainingFixedCost-taxReserve다. 기존 실제 월 집계와 관측 완전성을 유지한다.
세트 내용 변경은 ASSUMPTION_CHANGE를 한 번 만들며 같은 입력의 refresh는 새 버전을 계속 만들지 않는다.
준비 전 저장/기간 만료 승계/실행 소비·재시도 조건은 [승인 입력 계약](../baseline-completion.md)과
[내부 공개 자료](twin-public.md)를 함께 따른다.

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Financial Service |
| 소비 | Simulation Service — Simulation/Optimization Job 시작 시 1회 |
| 타임아웃 | 3초 (호출자가 정한다) |
| 근거 | `CLAUDE.md §6`, `BR-001`~`BR-003`, `BR-020`, `FR-TWIN-008`, `TWIN-03` |

**`1 SimulationRun = 1 Financial Twin Snapshot`.** 한 Run에서 후보마다 다시 가져오지 않는다 (CLAUDE.md §6). Job이 시작할 때 한 번 받아 고정한다 — 계산 중 Twin이 바뀌어도 그 Run의 기준은 변하지 않는다 (`BR-020`).

### 1. Request

```
GET /internal/twins/{businessId}/versions/{twinVersion}
```

| 항목 | 내용 |
|---|---|
| `businessId` | 내부 숫자 사업장 ID(long). `X-Business-Id`와 일치해야 함 |
| `twinVersion` | **버전 번호** (`version_no`). 내부 PK가 아니다 — 아래 참조 |

Job은 접수 시 고정한 숫자 `twinVersion`만 전달한다. `latest`는 허용하지 않는다. 실행 시점에 최신 버전을 다시 해석하면 접수 Snapshot과 다른 Twin으로 계산될 수 있기 때문이다.

이 FIN-I01은 common §13의 인증된 내부 호출이다. 실제 Controller/Response와 기존 소비자는
숫자 businessId/storeId를 사용한다. 공개 TWIN API의 `biz_`/`store_` 문자열 ID 계약을 바꾸지 않는다.

헤더: `X-User-Id`·`X-Business-Id`·`X-Request-Id`·`X-Internal-Caller` (§13.2)

사용자 실행 Job은 인증된 요청자를 접수 시 `requested_by_user_id`에 고정하고 worker의
FIN-I01 호출까지 `X-User-Id`로 전달한다. 재시도도 원래 요청자를 유지한다. 사용자 맥락이
없는 구 Job에 임의 사용자 ID를 넣지 않는다.

#### 시스템 자동 재평가 읽기 — S15P21A308-289 / BE-041 (2026-09-19 승인)

자동 Consumer가 영속 접수한 `REEVALUATION / TWIN_UPDATED` Job은 사용자 대신 Simulation의
시스템 자격증명으로 같은 고정 Snapshot을 조회한다. 사용자 FIN-I01 헤더 요구사항은 유지한다.

- `GET /internal/system/twins/{businessId}/stores/{storeId}/versions/{twinVersion}`
- `Authorization: Bearer <AUTOMATIC_REEVALUATION_SERVICE_TOKEN>` (별도 무작위 32자 이상 비밀값),
  `X-Internal-Caller: simulation-service`, `X-Request-Id: [A-Za-z0-9_-]{1,64}` 필수.
- 설정 누락/짧은 토큰/인증 불일치는 401, 양수 범위 밖 입력은 400, 범위 내 Snapshot 없음은 404.
- 경로의 사업장·매장·버전으로 정확히 조회한다. 사용자 ID·공용 매장·latest·생성/수정 권한은 제공하지 않는다.
- 응답은 FIN-I01과 동일하다. 불완전한 가정은 그대로 유지한다. 공개 Gateway 경로는 없다.
- 운영 활성화와 토큰 주입은 별도 배포 절차다. 기존 문서 전체의 REVIEW를 READY로 변경하지 않는다.

### 2. Response — 200 OK

> [!IMPORTANT]
> **`twinVersionId`와 `versionNo`를 함께 반환한다** — `OQ-014` `RESOLVED`의 핵심이다.
>
> `simulation.simulation_run`은 `twin_version_id`(내부 PK)를 저장하는데, 계약(`TWIN-03`·`AI-11`·`AI-15`)의 `twinVersion`은 **번호**를 뜻한다. Simulation은 `financial` 스키마를 읽을 수 없어 번호↔id 변환 수단이 없다.
>
> **두 값을 함께 넘겨 Simulation이 둘 다 저장하게 한다.** `V1__init_simulation.sql`의 "스키마를 넘는 참조는 값 복사로 둔다"는 기존 관례와 같다. 조회 시점에 변환 호출을 추가하지 않으므로 `AI-11`의 40초 예산에 부담이 없다.

| 필드 | 설명 | 타입 |
|---|---|---|
| twinVersionId | Financial 내부 PK. **Simulation이 그대로 저장한다** | number |
| versionNo | 버전 번호. **계약의 `twinVersion`이 이 값이다** | number |
| businessId / storeId | 인증된 내부 호출 범위의 숫자 ID. 공용 Twin의 storeId는 생략 | number |
| asOf | 시작 잔액에 반영된 마지막 데이터 기준 시각. 첫 일별 버킷은 이 시각 이후 흐름부터 합산한다 | datetime |
| sourceSyncedAt | 원자료 마지막 동기화 시각 | datetime |
| confidenceLevel | Twin 신뢰 수준 | enum |
| dataCoverageDays | 데이터 보유 일수 | number |
| currentCashBalance | 기준 시점 현금 잔액 (원 단위 정수) | number |
| debtBalance | 기준 시점 부채 잔액 (원 단위 정수). **현금과 상계하지 않는다** (BR-031). 근거가 없으면 키가 없다 — 아래 `null` 필드 절 | number\|키 부재 |
| limitations | 부족 항목·근사 가정·검증 한계. 없으면 빈 배열 | array&lt;string&gt; |
| recurringFlows | 반복 현금흐름 (`CONFIRMED`·`MODIFIED`만) | array&lt;object&gt; |
| recurringFlows[].flowId | Twin 버전 안에서 안정적인 흐름 ID | string |
| recurringFlows[].direction | `IN` / `OUT` | enum |
| recurringFlows[].category | 분류 | string |
| recurringFlows[].amount | 금액 (원 단위 정수) | number |
| recurringFlows[].dayOfMonth | 발생일 | number |
| recurringFlows[].effectiveFrom / effectiveTo | 반복 규칙 효력 구간. `effectiveTo`는 없을 수 있다 | date / date|null |
| recurringFlows[].invalidDayPolicy | 29~31일이 없는 달의 처리. MVP는 `LAST_CALENDAR_DAY` | enum |
| expectedFlows | 확정 예정 흐름 (`EXPECTED`) | array&lt;object&gt; |
| expectedFlows[].flowId | Twin 버전 안에서 안정적인 흐름 ID | string |
| expectedFlows[].direction | `IN` / `OUT` | enum |
| expectedFlows[].category | 분류 | string |
| expectedFlows[].amount | 금액 (원 단위 정수) | number |
| expectedFlows[].expectedAt | 예정 발생 시각 | datetime |
| expectedFlows[].sourceType | 계산 가능한 비식별 출처 유형 | enum |
| expectedFlows[].reconciliationStatus | `UNMATCHED`만 계산 대상, `MATCHED` 제외. `UNKNOWN`·누락·미지원 상태는 미준비이며 미지급으로 간주하지 않음 | enum |
| unclassifiedTransactionCount | 미분류 거래 수 | number |
| unmatchedSettlementCount | Twin 생성 시점의 미확정 정산 수. `MATCHED` 제외, `PENDING`·`UNMATCHED`·`DELAYED`·`AMOUNT_MISMATCH` 포함. 과거 버전은 보존 | number |

**반복비 버전 고정과 준비 상태 (2026-09-16 / BE-018 리뷰 보완)**

- `recurringFlows`는 요청 버전의 `financial_twin_pattern` 복사본만 읽는다. 현재
  `recurring_pattern`을 다시 조회해 과거 버전을 바꾸지 않는다.
- 버전 생성 당시 `confirmed_amount` / `confirmed_category`가 있으면 우선하고,
  없을 때만 `average_amount` / `suggested_category`를 쓴다. 공개 ID, `created_at`의
  KST 날짜(`effectiveFrom`), `ends_at`(`effectiveTo`, 해당일까지 유효)도 함께 고정한다.
- V13 이전 버전은 당시 복사값을 복구할 근거가 없으므로 현재 패턴으로 backfill하지 않는다.
  `recurring_snapshot_complete=false`이면 `409 TWIN_NOT_READY`이며 새 버전 생성이 필요하다.
- 현재 월간 입력은 `MONTHLY`, 간격 1, 지급일 1~31만 표현한다. 주간·영업일·다개월 간격을
  월간으로 바꾸거나 조용히 제외하지 않고 `409 TWIN_NOT_READY`로 응답한다.
  전체 주기 지원은 Financial·Simulation 계약 보완이 남아 있다.
- 잔액·복사 거래·반복비·자료 범위는 같은 범위다. 사업장 Twin(`storeId` 없음)은 사업장 전체,
  매장 Twin은 해당 매장+공용 자료를 사용한다. 다른 매장은 제외한다. 단, 버전 조회는 요청
  `storeId`와 정확히 같은 Twin만 찾으며 공용/다른 매장 버전으로 대체하지 않는다.
  공용 계좌 다매장 배분 정책은 미정이므로 여러 매장 Twin 잔액을 단순 합산하면 안 된다.

저장 구조 및 검증 범위는 [리뷰 보완 Spec](../../specs/2026-09-16-twin-snapshot-review-fixes-be258.md)을 따른다.

**월별 축 입력 (2026-09-15, S15P21A308-258 / BE-018 로 소유 확정 — `OQ-031` CLOSED)**

월별 전망 숫자는 **Financial이 만들어 넘긴다**. 매출·원가 자료를 소유한 쪽이 만들고 Simulation은 그 Snapshot 위에서 카드 효과와 위험만 판정한다 — `1 SimulationRun = 1 Twin Snapshot`(CLAUDE.md §6) 원칙과 맞는다.

세 필드의 현재 상태가 다르다.

| 필드 | 설명 | 타입 | 상태 |
|---|---|---|---|
| monthToDate | 기준월 시작 잔액과 `asOf` 이전의 당월 실제 유입·유출 누적. 기준월 칸을 중복 없이 결합하는 근거 | object | **구현됨 (BE-018)** |
| monthToDate.monthStartBalance / actualCashIn / actualCashOut | 원 단위 정수 | number | **구현됨** |
| monthlyBaseline | 기준월 포함 12개 캘린더 월의 예상 매출·비용·현금 유입·유출과 적용 가정·신뢰 수준. 카드 효과를 적용하지 않은 값 | array&lt;object&gt; | **BE-020 고정 저장·조회 구현. 현재 원천은 부분 결과** |
| debtSchedule | 부채 계정별 잔액·상환 조건. FR-TWIN-002의 부채가 12개월 유출로 반영되는 근거 | array&lt;object&gt; | **구현됨 (BE-006).** 원금·이자 분리는 제외 — 아래 |

`monthToDate`는 확정 실적만으로 만들 수 있어 BE-018이 구현했다. 산출은 이렇다.

- `actualCashIn` / `actualCashOut` — Twin 버전 안의 흐름 중 `flow_status='OBSERVED'` 이고 `affects_cash_balance=true` 이며 `category<>'INTERNAL_TRANSFER'` 인 것을 기준월 1일 00:00(KST)부터 `asOf`까지 방향별로 합산. POS 매출은 `affects_cash_balance=false`라 여기서 빠진다 (BR-001)
- `monthStartBalance` — `currentCashBalance - actualCashIn + actualCashOut`. 과거 잔액 스냅샷을 보관하지 않아 현재 잔액에서 당월 실적을 되돌린다. 당월 실적이 모두 잡혀 있으면 정확하고 누락이 있으면 그만큼 어긋난다

BE-020은 버전 생성 트랜잭션에서 입력과 출력 JSON을 한 번 저장한다. GET은 저장된 결과만 읽고 구버전에는 현재 자료를 소급하지 않는다. 관측 영업일 매출 근거가 있으면 기준월 포함 연속 12개를 제공하고, 근거가 없거나 레거시 버전이면 `monthlyBaseline`은 생략한다. 실제 0원 관측은 근거가 없는 상태와 다르다.

**BE-020 추가 전송 계약 (2026-09-16, 팀 REVIEW 유지)**

| 필드 | 실제 전송 형식·의미 |
| --- | --- |
| forecastBasis | `asOf`, `baseMonth`, `modelVersion`, `assumptionVersion`, `trainingPeriod{from,through}`, `model`, `validation`, `selectionReason`, `sourceScope`, `dataQuality`, `limitations` |
| forecastBasis.dataQuality | `revenueCoverage`, `costCoverage`, `cashCoverage`: AVAILABLE/INCOMPLETE; `currentMonthComplete`: 실제 원천의 당월 수집 완전성 |
| forecastBasis.validation | 후보별 `model`, `folds[{month,actualRevenue,predictedRevenue,trainingFrom,trainingThrough}]`, `mae`, `wape`. WAPE는 비율이며 분모가 0이면 생략 |
| monthlyBaseline[] | `month`(YYYY-MM), `revenue`, `cost`, `cashIn`, `cashOut`, `remainingCashIn`, `remainingCashOut`, `dataStatus{revenue,cost,cash}`, `confidence`, `assumptions`(적용 비용 구성 ID) |
| costComponents[] | `componentId`, `driver`(REVENUE/FIXED), `category`, `amount` 또는 `rate`, `effectiveFrom`, `effectiveTo`, `source`(USER_APPROVED/CONFIRMED_RECURRING) |
| baselineOperatingExpenseMonthly[] | `month`, `amount`, `dataStatus`, `componentIds`, `excludedComponentIds`. 매출 예상이 있으면 동일 12개월 순서 |

금액은 원 정수이고 비율은 소수다. 당월 `cashIn=monthToDate.actualCashIn+remainingCashIn`, `cashOut=monthToDate.actualCashOut+remainingCashOut`이며 이후 월은 전체=잔여다. 각 준비 상태는 독립적이고 부족 사유 문장을 파싱하지 않는다. cash=INCOMPLETE이면 숫자가 있어도 월별 현금 실행을 거절한다. revenue/cost/운영비 분모의 INCOMPLETE는 각 목표·비용 지표를 미산출로 두며, 현금 입력이 완전한 실행까지 그 이유만으로 거절하지 않는다.

현재 POS 스키마에는 모든 채널·일중 수집 완전성 근거가 없어 전망 매출은 INCOMPLETE/LOW다. 원천/매장/일자/결제수단을 고정하고 동일 매장/일자/결제수단 중복은 한 번만 사용하며 값이 충돌하면 모호한 그룹을 제외한다. POS와 배달의 중첩이 확인되지 않아 관측 POS만 사용한다. 계좌 입금을 매출로 더하지 않는다. 제외된 POS와 일회성이 포함된 날짜는 미래 학습에서 제외하고 일회성의 실제 관측값은 고정 입력에 보존한다. `knownAt`은 수신뿐 아니라 포함한 값·사용자 분류의 최신 변경 시각을 반영한다.

동일 값 POS 파일 재수신은 importer가 기존 행을 갱신하지 않아 인지 시각과 버전 hash가 그대로다.
실제 값의 수정은 최신 인지 시각을 보존하여 과거 검증 fold에 미래 정보를 섞지 않는다.

월간 확정 반복비와 효력 기간이 있는 USER_APPROVED MATERIAL_COST_RATE/RATE만 지원하며 원승인 ID·버전·사용자·시각·값은 내부 입력 JSON에 보존한다. `assumptionVersion`은 가정·정산 조건 내용의 SHA-256(없으면 none)으로 같은 ID의 변경값도 구별한다. 겹치는 가정은 임의 선택하지 않는다. USER_INPUT·계절성 텍스트·미지원 가정은 적용하지 않는다. 한 원가율은 전체 비용 확인이 아니다. 부채 잔액·상환 조건은 별도 `debtSchedule`에 고정되지만 세금·상환금의 월별 지급 완전성·비용 지급 시점·당일 지급 여부·미래 채널별 정산을 증명하지 못하므로 비용/현금/운영비 분모 총액은 null(키 생략)/INCOMPLETE다. 승인 정산율은 차감률이며 순정산을 다시 수수료 차감하지 않는다.

V14의 고정 `source_type`과 V17의 고정 `reconciliation_status`만 예정 흐름 조회에 사용한다. 출처가 없는 레거시는 기존 409 TWIN_NOT_READY를 유지한다. 상태가 없으면 UNKNOWN이다. PENDING/UNMATCHED 예정에 다른 대사 증거가 없을 때만 UNMATCHED, MATCHED는 제외, 부분 대사는 UNKNOWN이다. 일별 소비자도 UNKNOWN을 확정 미지급으로 계산하면 안 된다.

예시(첫 월만 발췌, 실제 배열은 12개):

```json
{"monthlyBaseline":[{"month":"2026-09","revenue":3000,"dataStatus":{"revenue":"INCOMPLETE","cost":"INCOMPLETE","cash":"INCOMPLETE"},"confidence":"LOW","assumptions":[]}],"baselineOperatingExpenseMonthly":[{"month":"2026-09","dataStatus":"INCOMPLETE","componentIds":[],"excludedComponentIds":[]}]}
```

동일 트랜잭션의 INITIAL_SYNC는 실제 storeId가 있는 경우 INITIAL_REPORT를 저장한다. 명시적 애플리케이션 DIAGNOSIS도 같은 고정 결과를 사용하며 버전/유형당 한 행이다. 분석은 당월+11개월, 완료 비교는 직전 12개월로 분리한다. 관측 현금 거래 건수·미분류·실제 입출금과 현재 잔액을 구분하고, 완료·완전 월만 평균 분모로 삼는다. 현재 자료의 적격 월 수는 0, 평균·남은 고정비·세금 준비금·사용 가능 현금은 미산출이다. 공개 보고서는 후속 [FIN-I21~27](twin-public.md)과 [부분 결과 계약](../twin-public-partial.md)을 따르며, 이 FIN-I01 내부 계약 자체가 공개 위험 계산을 제공하는 것은 아니다. BE-019의 자동 갱신·재평가 기본 비활성은 유지한다.

### `debtSchedule` (2026-09-16, S15P21A308-238 / BE-006)

계약이 `array<object>` 타입만 정하고 필드를 정의하지 않아 BE-006이 정했다. **적재된 값을 그대로 낸다** — 제공자가 주지 않은 값은 키를 내지 않는다.

| 필드 | 설명 | 타입 |
|---|---|---|
| debtSchedule | 부채 계정별 상환 조건. 근거가 없으면 **키 자체가 없다** | array&lt;object&gt;\|키 부재 |
| debtSchedule[].debtId | 부채 식별자. `loan_account.external_loan_id`이며 `AccountTokens`가 만든 **결정적 토큰**이다. 계좌번호 원문도 내부 PK도 아니다 | string |
| debtSchedule[].productName | 상품명 | string\|생략 |
| debtSchedule[].outstandingBalance | 잔액. 원 단위 정수. **마이너스통장은 한도가 아니라 사용액이다** (field-mapping §5.2) | number |
| debtSchedule[].interestRate | 연이율. 소수 6자리 | number\|생략 |
| debtSchedule[].repaymentAmount | 월 상환액(원리금 합). 원 단위 정수 | number\|생략 |
| debtSchedule[].repaymentDay | 상환일 1~31 | number\|생략 |
| debtSchedule[].nextRepaymentAt | 다음 상환 예정 시각 | datetime\|생략 |
| debtSchedule[].repaymentType | 상환 방식. **enum이 아니라 제공자 문자열 그대로다** | string\|생략 |
| debtSchedule[].maturityAt | 만기 | datetime\|생략 |

`debtBalance`는 `debtSchedule[].outstandingBalance`의 합이다. 둘은 **같은 조회 결과 하나**(`DebtBalanceReader.Debt`)에서 같은 트랜잭션에 쓰이므로 어긋날 수 없다. 현금에서 FR-DATA-019가 요구한 것과 같은 구조다.

`rateType`·`remainingMonths`·`prepaymentFeeRate`는 **내지 않는다.** `NormalizedLoanAccount`에 필드 자체가 없어 제공자가 주지 않는다.

현재 대출 수집은 성공한 전체 목록에 포함된 행만 새 Twin의 부채 합계·debtSchedule에 고정한다.
정상 0건은 0원이며 누락 대출의 원본 행과 과거 동결 Snapshot은 보존한다. 수집 실패나 오래된 응답은
마지막 성공 목록을 변경하지 않는다. 공개·내부 응답 필드는 추가하지 않는다.

**원금·이자 분리를 내지 않는다.** 상환 방식별 상각 규칙이 계약에 없고 `repaymentType`이 enum이 아닌 자유 문자열(대출은 `null`, 마이너스통장은 제공자 원문, Seed는 `"원리금균등"`)이라 방식별로 나눌 근거가 없다. 반올림 규칙도 정해진 것이 없다 — Seed 골든의 `calculation-notes.md`에 있는 식은 INF-003의 모델이지 제품 규칙이 아니다. **12개월 전개의 소유자는 `monthlyBaseline`을 만드는 BE-020**이다 (`OQ-031`로 Financial 소유 확정). 다만 현재 구현은 상환 방식·지급 일정 완전성이 없는 값을 임의 전개하지 않는다. 부채 조건 제공과 12개월 현금 예상 완성은 다르다.

**버전에 고정된다.** `financial_twin_version.debt_snapshot`(V16)을 읽고 현재 `loan_account`를 다시 읽지 않는다 (FR-TWIN-004). V14의 `account_balance_snapshot`이 현금의 구성 내역을 얼리는 것과 대칭이다.

**V16 이전 버전은 키가 없다.** 그 버전들은 구성 내역을 복구할 근거가 없다. **`409 TWIN_NOT_READY`로 막지 않는다** — V13 이전 반복비는 `recurringFlows`가 빈 배열로 나가 "반복비가 없는 사업장"과 구분되지 않는 것이 문제였지만, 여기는 키 자체를 내지 않아 그 혼동이 없고 나머지 필드는 전부 정상이다. 사유는 `limitations`가 말한다.

**`null` 필드는 직렬화되지 않는다 (2026-09-15, BE-018 확인)**

Financial 은 `default-property-inclusion: non_null` 이다 (`application.yml`). 값이 `null` 인
필드는 응답에 **키 자체가 없다.** 아래 항목 및 미확인 예상 금액이 해당한다.

| 필드 | 언제 빠지나 | 뜻 |
|---|---|---|
| `storeId` | 사업자 공용 Twin (`store_id IS NULL`, OI-040) | 매장 귀속이 아니다. 오류가 아니다 |
| `forecastBasis` 등 추가 필드 | V17 이전 기본 예상 미저장 버전 | 현재 자료로 backfill하지 않음 |
| `monthlyBaseline` | 관측 매출 학습 근거 없음 | 가짜 12개 0원 예상으로 대체하지 않음 |
| `cost`/현금 금액/분모 `amount` | 해당 dataStatus=INCOMPLETE | 누락은 0원이 아님 |
| `debtBalance` | **연결된 부채 소스가 없을 때** (BE-006) | "모른다" 다. 소스가 있고 부채가 0건이면 `0` 이고 뜻이 다르다 |
| `debtSchedule` | 근거가 없거나 V16 이전 버전 | 위 `debtSchedule` 절 참고. 빈 배열과 뜻이 다르다 |

레거시 경로(응답에 `monthlyBaseline` 이 없는 경우)의 `RestTwinSnapshotClient` 는 `storeId` 를
호출 인자로만 사용하고 응답 본문에서 읽지 않는다. 새 월별 기준선 경로에서는 요청의 숫자
`businessId`·`storeId` 와 응답의 같은 필드를 정확히 일치시켜야 하며, 누락·불완전 값을 `0` 이나
기타 기본값으로 대체하지 않는다. 월별 가용성·품질의 기계 판정은 구조화된 `dataStatus`·
`dataQuality` 를 사용하고, `limitations` 는 사람이 읽는 설명으로 함께 본다.

**`limitations` 문구 규칙 (2026-09-15, BE-018 — 임의 기본값)**

계약은 `array<string>` 타입만 정하고 문구 규칙이 없다. BE-018이 아래를 정했다.

- 사람이 읽는 문장이다. 기계 판정에 쓰지 않는다 — 그럴 값이면 코드를 따로 둔다
- **비었거나 0인 자리마다 사유를 한 줄씩 넣는다.** BE-020 전망은 구조화된 dataStatus/dataQuality를 함께 제공한다. 기존 설명 문구만으로 기계 판정하지 않는다.
- 현재 실리는 사유 — 예정 흐름 없음 · 미대사 수 0의 의미 · 월별 전망 미제공/부분 제공 · 반복 흐름 없음(OI-053) · 신뢰 수준 LOW(FR-TWIN-008) · 부채 관련 넷(아래)

**부채 관련 문구 (2026-09-16, BE-006)** — 넷 중 하나 이상이 실린다. 앞의 셋은 배타적이다.

| 조건 | 요지 |
|---|---|
| `debtBalance` 키 부재 | 연결된 부채 소스가 없어 확인된 자료가 없다. **0원이라는 뜻이 아니다.** 현금에서 상계하지 말 것 |
| 합계는 있고 `debtSchedule` 키 부재 | 이 Twin 버전에는 부채 구성 내역이 기록되지 않았다 (V16 이전 버전). 합계는 `debtBalance`를 보라 |
| `debtSchedule`이 빈 배열 | 연결된 부채 소스에 부채가 없다. **확인한 결과 0건**이며 자료가 없다는 뜻이 아니다 |
| 언제나 | 부채 상환의 원금·이자 분리를 제공하지 않는다. 상환 방식별 상각 규칙이 계약에 없어 추정하지 않았다 |

```json
{
  "twinVersionId": 4417,
  "versionNo": 18,
  "businessId": 101,
  "storeId": 201,
  "asOf": "2026-09-01T09:00:00+09:00",
  "sourceSyncedAt": "2026-09-01T08:55:00+09:00",
  "confidenceLevel": "HIGH",
  "dataCoverageDays": 45,
  "limitations": [],
  "currentCashBalance": 8700000,
  "recurringFlows": [
    { "flowId": "flow_rent", "direction": "OUT", "category": "RENT", "amount": 2200000, "dayOfMonth": 25, "effectiveFrom": "2026-01-01", "effectiveTo": null, "invalidDayPolicy": "LAST_CALENDAR_DAY" },
    { "flowId": "flow_labor", "direction": "OUT", "category": "LABOR_COST", "amount": 5400000, "dayOfMonth": 10, "effectiveFrom": "2026-01-01", "effectiveTo": null, "invalidDayPolicy": "LAST_CALENDAR_DAY" }
  ],
  "expectedFlows": [
    { "flowId": "flow_settlement_20260903", "direction": "IN", "category": "SETTLEMENT", "amount": 3120000, "expectedAt": "2026-09-03T09:00:00+09:00", "sourceType": "CARD_SETTLEMENT", "reconciliationStatus": "UNMATCHED" }
  ],
  "debtBalance": 28400000,
  "debtSchedule": [
    { "debtId": "loan_7f3a...", "productName": "소상공인 운전자금 대출", "outstandingBalance": 28400000, "interestRate": 4.85, "repaymentAmount": 1150000, "repaymentDay": 20, "nextRepaymentAt": "2026-10-20T00:00:00+09:00", "repaymentType": "원리금균등", "maturityAt": "2029-08-31T00:00:00+09:00" }
  ],
  "unclassifiedTransactionCount": 3,
  "unmatchedSettlementCount": 0
}
```

**원문 거래를 담지 않는다.** 계좌번호·거래 상대방 실명·카드번호를 넣지 않는다 (`NFR-006`, `FR-AI-019`). Simulation은 계산에 필요한 비식별 흐름만 받는다. Financial은 실제 입금과 대사된 예정 정산을 `MATCHED`로 내려야 하고 Simulation은 이를 현금 유입으로 다시 합산하지 않는다. 동일 Twin 버전 안의 `flowId`는 중복될 수 없다.

일별 축과 월별 축은 이 **한 번의 Snapshot**을 함께 쓴다. 두 축을 각각 계산하며 월별 축을 `baseDate + 29일` 뒤에 이어 붙이지 않는다 (BR-008).

Simulation은 접수 Snapshot의 `baseDate`를 계산 기준일로 사용하고 `asOf`에서 날짜를 새로 파생하지 않는다. `asOf` 이후부터 `baseDate + 29일` 종료까지의 흐름만 첫 30일 원장에 반영한다. `asOf`가 `baseDate` 이후이거나 필수 흐름 기준이 누락되어 중복 없는 계산이 불가능하면 빈 값이나 0원으로 보정하지 않고 `409 TWIN_NOT_READY`로 처리한다.

### 3. 오류

| HTTP | code | 조건 |
|---|---|---|
| `401` | `UNAUTHORIZED` | 필수 헤더 누락 (fail-closed) |
| `404` | `RESOURCE_NOT_FOUND` | 사업장이 없거나 그 버전이 없음 |
| `409` | `TWIN_NOT_READY` | 확정 Twin 미준비, 구버전 반복비 스냅샷 미완성, 또는 현재 월간 계약으로 표현 불가능한 반복비 |

### 4. 검증 항목

- [ ] `twinVersionId`와 `versionNo`가 **둘 다** 반환된다
- [ ] 숫자 `twinVersion`으로 정확한 확정 버전을 조회하며 `latest`를 허용하지 않는다
- [ ] `X-Business-Id`와 경로의 `businessId`가 다르면 `404`다 (`403`이 아니다)
- [ ] 필수 헤더가 없으면 `401`이다
- [ ] 응답에 계좌번호·거래 상대방 실명이 없다
- [ ] 금액이 원 단위 정수고 시각에 `+09:00` offset이 있다
- [ ] 내부 숫자 `businessId`·`storeId`, 안정적인 `flowId`, 반복 규칙 효력 구간과 예정 흐름 대사 상태가 반환된다
- [ ] 대사된 `EXPECTED`와 실제 `OBSERVED`가 중복 계산되지 않고 `asOf` 이전 흐름이 시작 잔액에 재반영되지 않는다
- [ ] 신뢰 수준과 구조화된 `limitations`가 함께 반환된다
- [ ] 확정 Twin이 없으면 `409`다 (빈 Snapshot을 만들지 않는다)

---

## [FIN-I02] 챗봇용 금융 Safe Context

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** |
| 제공 | Financial Service |
| 소비 | Simulation Service — `AI-11` 챗봇의 `STORE_FINANCIAL_READ` Tool |
| 타임아웃 | 3초 |
| 근거 | `FR-AI-016`, `FR-AI-019`, `NFR-034`, `NFR-007` |

**`S15P21A308-340`의 `StoreFinancialReadTool`이 부를 계약이다.** 그 Tool이 인터페이스 + `CAPABILITY_NOT_INTEGRATED`로 멈춰 있던 이유가 이 계약의 부재였다 (`OQ-012`).

`FIN-I01`과 나눠 두는 이유: Twin Snapshot은 **계산 입력**이고 이건 **설명 근거**다. 필요한 필드가 다르고, 이쪽은 사용자가 물어본 기간만 잘라 준다.

### 1. Request

```
GET /internal/stores/{storeId}/financial-context?from={ISO_DATE}&to={ISO_DATE}
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID |
| `from` / `to` | O | 조회 기간. `to` 포함. **최대 12개월** |

**기간 상한을 계약에 둔다.** LLM이 Tool 파라미터를 고르므로, 상한이 없으면 전체 이력을 요청할 수 있다.

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller`

> [!IMPORTANT]
> **범위는 헤더가 정한다.** 요청에 `businessId`를 파라미터로 받지 않는다 — LLM이 그 값을 고를 수 있으면 사업장 격리가 무너진다 (`FR-AI-016`, `NFR-007`). 경로의 `storeId`는 `X-Store-Id`와 일치해야 하고, 다르면 `404`다.

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
|---|---|---|
| period | 실제 집계 기간 | object |
| basis.twinVersionId / versionNo | 근거 Twin | number |
| basis.asOf / sourceSyncedAt | 기준 시각 | datetime |
| monthly | 월별 집계 | array&lt;object&gt; |
| monthly[].month | `YYYY-MM` | string |
| monthly[].cashIn / cashOut / netCashFlow | 확정 실적 (`OBSERVED`만) | number |
| monthly[].sales / materialCost / laborCost / rent | 주요 항목. 산출 기준은 아래 표. **그 분류의 거래가 기간 안에 한 건도 없으면 `null`** | number \| null |
| monthly[].materialCostRatio | 재료비 비중. 매출이 없거나 0이면 `null` | number \| null |
| monthly[].posSales | POS 매출 합계 (2026-09-26 추가, Spec `2026-09-26-ai-chat-demo-upgrade` C4). `sales`(계좌 입금 기준)와 **다른 축**이며 더하지 않는다 (BR-001). POS 자료가 없는 달은 `null`. 계좌 흐름이 없는 달은 POS 만으로 만들지 않는다 | number \| null |

> **`0`과 `null`은 다르다** (`S15P21A308-447`). `0`은 "분류된 거래가 있고 합이 0"이고, `null`은 "그 분류의 거래를 한 건도 보지 못했다"이다.
>
> 구분하는 이유: 자동 수집 경로는 분류를 하지 않는다 — `BankTransactionNormalizer`·`PosSaleNormalizer`·`SettlementExpectationNormalizer`가 모두 `TransactionCategory.UNKNOWN`을 넣고, 실제 분류는 사용자가 직접 할 때만 붙는다. 그 상태에서 `0`을 보내면 소비자가 그것을 **확정 수치**로 싣고, AI가 "매출은 0원입니다"라고 말해도 교차검증을 통과한다. 근거 없는 값이 아니라 **근거 있는 틀린 값**이라 기존 안전장치가 잡지 못한다.
>
> `cashIn`·`cashOut`·`netCashFlow`는 `direction` 기준이라 분류와 무관하며 항상 값이 있다. 소비자는 항목이 `null`이면 그 사유를 사용자에게 표시한다 (`FR-SIM-022`).
| currentCashBalance | 현재 현금 잔액 | number |
| coverage.unclassifiedTransactionCount | 미분류 거래 수 | number |
| coverage.unmatchedSettlementCount | 요청 Twin 버전에 고정된 미확정 정산 수 (`MATCHED` 제외) | number |

```json
{
  "period": { "from": "2026-06-01", "to": "2026-08-31" },
  "basis": {
    "twinVersionId": 4417,
    "versionNo": 18,
    "asOf": "2026-09-01T09:00:00+09:00",
    "sourceSyncedAt": "2026-09-01T08:55:00+09:00"
  },
  "monthly": [
    {
      "month": "2026-08",
      "cashIn": 40000000, "cashOut": 38760000, "netCashFlow": 1240000,
      "sales": 32400000, "materialCost": 8262000, "laborCost": 5400000, "rent": 2200000,
      "materialCostRatio": 25.5
    }
  ],
  "currentCashBalance": 8700000,
  "coverage": { "unclassifiedTransactionCount": 3, "unmatchedSettlementCount": 0 }
}
```

**주요 항목의 산출 기준.** `category`와 `event_type`은 서로 다른 축이다 — 섞어 쓰면 항상 0인 필드가 생긴다.

| 응답 필드 | 원천 | 비고 |
|---|---|---|
| `sales` | `category = 'SALES'` | |
| `materialCost` | `category = 'MATERIAL_COST'` | |
| `laborCost` | `category = 'PAYROLL'` | 분류 체계에 `LABOR_COST`는 없다 |
| `rent` | `event_type = 'RENT'` | 분류 체계에 `RENT`는 없다. **`FIXED_OPEX`의 부분집합이다** |
| `posSales` | `event_type = 'POS_SALE'` · `affects_cash_balance = FALSE` · `OBSERVED` | 같은 Twin 버전의 POS 일매출 합. 현금 유입(`cashIn`)에 들어가지 않는다 |

> [!WARNING]
> `rent`는 `fixedOpex`에 이미 포함된 금액이므로 **주요 항목을 더해서 총비용을 만들면 임대료가 두 번 세어진다.** 소비자는 합계가 필요하면 `cashOut`을 쓴다. 확정 수치를 그대로만 인용하는 규칙(`FR-AI-010`)이 이 오류를 막는다.

**`OBSERVED`만 집계한다.** 예정·계획을 섞으면 사용자가 실적으로 읽는다 (`FR-NORM-002`). 계좌 간 이동(`INTERNAL_TRANSFER`)은 매출도 비용도 아니므로 제외한다 (기획서 §21).

**월 경계는 KST 반열린 구간이다.** UTC로 자르면 1일 09:00 이전 거래가 앞 달로 밀린다.

`coverage`는 0이어도 반환한다. **감추면 답변이 거짓이 된다** — 미분류 거래 40건이 있는데 "8월 순현금흐름 +124만원"만 말하면 사용자는 완전한 수치로 믿는다.

### 3. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 기간 형식 오류, 12개월 초과, `from > to` |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락 |
| `404` | `RESOURCE_NOT_FOUND` | 매장이 없거나 `X-Store-Id`와 불일치 |
| `409` | `TWIN_NOT_READY` | 확정 Twin 없음 |

### 4. 소비자 처리 (Simulation)

`409`·타임아웃은 오류로 전달하지 않는다. 해당 조회 기능만 `UNAVAILABLE` + 사유로 바꾸고 **나머지 답변은 계속 만든다** (`FR-AI-017`, `FR-AI-018`, §13.5).

| 응답 | Tool 결과 |
|---|---|
| `200` | 정상. payload를 교차검증 기준으로 쓴다 |
| `409 TWIN_NOT_READY` | `UNAVAILABLE` + `NO_DATA_AVAILABLE` |
| 타임아웃·`5xx` | `UNAVAILABLE` + `EXTERNAL_PROVIDER_UNAVAILABLE` |

### 5. 검증 항목

- [ ] `X-Store-Id`와 경로 `storeId`가 다르면 `404`다
- [ ] 요청에 `businessId`를 파라미터로 받지 않는다
- [ ] 13개월을 요청하면 `400`이다
- [ ] `OBSERVED`만 집계된다 (예정·계획이 섞이지 않는다)
- [ ] `INTERNAL_TRANSFER`가 매출·비용에서 제외된다
- [ ] 월 경계가 KST다 (1일 00:00 KST 거래가 그 달에 든다)
- [ ] `laborCost`가 `PAYROLL` 분류에서 나온다 (`LABOR_COST`는 존재하지 않는 값이다)
- [ ] `rent`가 `event_type = 'RENT'`에서 나온다
- [ ] 매출 0인 달의 `materialCostRatio`가 `null`이다
- [ ] 분류된 거래가 없는 달의 `sales`·`materialCost`·`laborCost`·`rent`가 `0`이 아니라 `null`이다
- [ ] 분류된 거래가 있고 합이 0인 달은 `0`이 그대로 나간다 (진짜 0을 숨기지 않는다)
- [ ] `coverage`가 0이어도 반환된다
- [ ] 응답·로그에 계좌번호와 거래 상대방 실명이 없다

---

## [FIN-I03] 내 가게 진단 요약

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** (`S15P21A308-414`) |
| 제공 | Financial Service |
| 소비 | Gateway — 공개 계약 `AI-15` 를 여기로 라우팅한다 |
| 타임아웃 | 25초 (`AI-15` 응답 예산) |
| 근거 | `AI-15`, `FR-AI-022`, `FR-AI-010`, `FR-AI-013`, `FR-AI-014` |

> [!IMPORTANT]
> **저장소 최초의 도메인 서비스 엔드포인트다.** 여기서 정한 구조가 나머지 4개 서비스의 기준이 된다 — 새 내부 엔드포인트를 만들기 전에 [`common.md` §13](../common.md#13-내부-호출-규약-internal-rest) 과 Spec `2026-09-09-diagnostics-summary-controller.md` 를 읽는다.

### 1. Request

```
GET /internal/stores/{storeId}/diagnostics/summary?month={YYYY-MM}&period={MONTH|YEAR}
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID. **`X-Store-Id` 와 일치해야 한다** |
| `month` | | `YYYY-MM`. 없으면 현재 월 (KST). `period=YEAR` 이면 쓰지 않는다 |
| `period` | | `MONTH`(기본) / `YEAR` — 최근 1년(Twin 분석 기간) 요약 (2026-09-26, `OQ-065`). 다른 값은 `400` |

응답은 (사업장, 매장, Twin 버전, `period`, `month`) 단위로 `financial.diagnostics_summary_cache`(V42)에 캐시한다.
`UNAVAILABLE` 은 담지 않는다. 상세는 공개 계약 `AI-15` §6.

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` (§13.2)

> [!IMPORTANT]
> **`businessId` 를 경로에 받지 않는다.** 공개 경로(`AI-15`)에는 있지만 여기서는 **헤더가 정본**이다 (`OQ-013`). 경로에도 두면 출처가 둘이 되고 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다.
>
> `storeId` 는 REST 자원 식별자 역할만 하고 권한 판정에는 쓰지 않는다. 헤더와 다르면 **`404`** 다.

### 2. 공개 계약과의 대응

| 계층 | 경로 |
|---|---|
| Gateway (공개, `AI-15`) | `GET /api/v1/businesses/{businessId}/stores/{storeId}/diagnostics/summary` |
| Financial (내부, `FIN-I03`) | `GET /internal/stores/{storeId}/diagnostics/summary` |

**Gateway 라우팅은 아직 없다.** 일반 라우팅 계층이 만들어지면 연결된다.

### 3. Response — 200 OK

`AI-15` 의 응답 본문과 **같다.** Gateway 는 변환하지 않고 그대로 전달한다.

`month` · `summaryStatus` · `headline` · `body` · `metrics[]` · `basis` · `coverage` · `limitations` · `notice` · `verification`

`AI-15` §2 를 정본으로 본다. 다만 `verification` 에서 **`mismatchedCodes` 는 응답에 담지 않는다** — 개수만 알린다. 코드를 노출하면 AI 가 무엇을 틀렸는지가 사용자 화면에 드러난다.

### 4. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | `month` 형식 오류 또는 미래 월 |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 `X-Store-Id` 불일치, 또는 `X-Store-Id` 없음 |
| `409` | `TWIN_NOT_READY` | 확정 Twin 이 없다 |

> [!IMPORTANT]
> **AI 장애는 `200` + `summaryStatus=UNAVAILABLE` 이다** (`OQ-016`). `503` 이 아니다.
> `metrics` 와 `basis` 는 어떤 상태에서도 담긴다 (`FR-AI-013`).

형식 오류가 `400` 이 아니라 `401` 인 이유: 이 헤더는 클라이언트 입력이 아니라 **Gateway 가 붙이는 인증 결과**다. 형식이 틀렸다면 호출자가 규약을 지키지 않은 것이고 그건 인증 실패다.

### 5. 기준 버전을 서버가 고정한다

`AI-11`(챗봇)은 클라이언트가 Twin 버전을 고정하지만 **`AI-15` 는 서버가 최신 확정본으로 정한다.** "이번 달 상황"을 묻는 화면이라 최신본이 곧 답이다.

Tool 을 호출하기 전에 `version_no` 를 한 번 읽어 고정하므로, 조회 도중 새 버전이 확정돼도 응답의 숫자와 `basis.twinVersion` 이 어긋나지 않는다 (`FR-AI-014`).

### 6. 검증 항목

- [x] 필수 헤더가 없으면 `401` 이다 (fail-closed)
- [x] 숫자가 아닌·0·음수 헤더도 `401` 이다
- [x] `X-Internal-Caller` 가 없으면 `401` 이다 — 감사 로그가 쓸모없어진다
- [x] 경로와 `X-Store-Id` 가 다르면 `404` 다 (`403` 아님)
- [x] 확정 Twin 이 없으면 `409` 다. 0원 요약을 만들지 않는다
- [x] `month` 형식 오류는 `400` 이다 (`500` 아님)
- [x] AI 미연동·장애 시 `200` + `UNAVAILABLE` + `metrics`·`basis`
- [x] 기준 버전을 서버가 고정해 넘긴다
- [x] 금액이 원 단위 정수고 시각에 `+09:00` offset 이 있다
- [x] `coverage` 가 0이어도 반환된다
- [x] 어긋난 지표 코드를 응답에 노출하지 않는다
- [x] `springdoc` 이 이 경로를 공개 명세에 담지 않는다 (`contract` 잡 무차이 확인)

---

## [FIN-I04] Twin 기준 버전 조회

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** (`S15P21A308-391`) · 계약 `READY` 승인은 제공자 확인 대기 (김민서) |
| 제공 | Financial Service |
| 소비 | Simulation Service — `AI-14` 질의 가능 범위 조회 |
| 타임아웃 | 3초 (`FIN-I02` 와 동일) |
| 근거 | `AI-14`, `FR-AI-014`, [`OQ-026`](../../open-questions.md), `OQ-014` |

**`AI-14` 의 전제 조건이다.** Simulation 은 `financial` 스키마를 읽을 수 없으므로(CLAUDE.md §6) 최신 확정 Twin 의 버전 번호를 스스로 알 수 없다. `AI-11` 이 `expectedBasis.twinVersion` 을 필수로 받고(`OQ-020`) 그 값의 출처가 `AI-14` 인 이상, 이 계약 없이는 챗봇 진입 경로가 성립하지 않는다.

기존 계약으로 대신하지 않는 이유:

| 계약 | 왜 안 되는가 |
|---|---|
| `FIN-I01` | `latest` 를 허용하지만(§1) 돌려주는 것이 반복 흐름·예정 흐름·잔액까지 담은 **계산 입력 전체**다. 그리고 **제공자가 없다** (`financial/twin` 이 빈 패키지, `TWIN-01~06`) |
| `FIN-I02` | 버전을 돌려주지만 **월별 집계를 함께 계산한다.** 그리고 `from`·`to` 가 필수인데, 버전만 알고 싶은 호출이 기간을 지어내면 그 값이 감사 로그에 남아 설명되지 않는다 |
| `FIN-I03` | 25초 예산의 AI 호출까지 포함한다. 논외 |

> [!IMPORTANT]
> **숫자를 담지 않는다.** 잔액·매출을 하나라도 넣으면 `FIN-I01`(계산 입력)·`FIN-I02`(설명 근거)와 책임이 겹친다. 이 계약이 답하는 질문은 하나다 — **"지금 기준으로 삼을 Twin 버전이 무엇이고 언제 것인가."**

### 1. Request

```
GET /internal/stores/{storeId}/twin-basis?versionId={twinVersionId}
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID. **`X-Store-Id` 와 일치해야 한다** |
| `versionId` | | `financial_twin_version.twin_version_id` (내부 PK). 주면 그 버전의 번호를 함께 돌려준다 |

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` ([§13.2](../common.md#13-내부-호출-규약-internal-rest))

**`versionId` 가 PK 인 이유 — `OQ-014` 의 잔여물.** `simulation.scenario_version.base_twin_version_id` 는 버전 *번호* 가 아니라 PK 를 들고 있다. Simulation 은 그 PK 가 몇 번 버전인지 알 수 없어 "이 계획이 최신 Twin 기반인가"를 판정하지 못한다. 여기서 변환해 준다.

> [!IMPORTANT]
> **`stale` 판정은 이 계약이 하지 않는다.** Financial 은 시나리오를 모른다. 두 숫자를 돌려주고 비교는 Simulation(`AI-14`)이 한다.

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
|---|---|---|
| `latest.twinVersion` | 최신 확정 Twin 의 `version_no` | number |
| `latest.asOf` | 그 버전의 기준 시각 | datetime |
| `latest.sourceSyncedAt` | 원천 동기화 시각. 없으면 `null` | datetime |
| `requested` | `versionId` 를 준 경우만. 아니면 `null` | object |
| `requested.twinVersion` | 그 PK 의 `version_no` | number |
| `requested.asOf` | 그 버전의 기준 시각 | datetime |

```json
{
  "latest": {
    "twinVersion": 14,
    "asOf": "2026-09-02T10:00:00+09:00",
    "sourceSyncedAt": "2026-09-02T09:55:00+09:00"
  },
  "requested": {
    "twinVersion": 12,
    "asOf": "2026-08-19T10:00:00+09:00"
  }
}
```

**"확정"의 현재 정의는 `MAX(version_no)` 다.** `financial_twin_version` 에 확정 상태 컬럼이 없다. 기존 `TwinVersionResolver`(`FIN-I03`)와 같은 기준을 쓴다 — 두 계약이 서로 다른 버전을 가리키면 `AI-14` 와 `AI-15` 가 같은 화면에서 다른 시점을 말하게 된다.

### 3. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | `versionId` 가 양수가 아니다 |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 경로 `storeId` 와 `X-Store-Id` 불일치, 또는 `versionId` 가 이 매장 Twin 의 것이 아니다 |
| `409` | `TWIN_NOT_READY` | 확정 Twin 이 없다 |

> `versionId` 가 남의 매장 것이면 `404` 다. `403` 으로 "존재하지만 당신 것이 아니다"를 알려주지 않는다 ([공통규약 §13.4](../common.md#13-내부-호출-규약-internal-rest)).

**`409` 를 빈 `200` 으로 바꾸지 않는다.** 소비자(`AI-14`)가 빈 `basis` 를 받으면 그것을 `AI-11` 에 넘기게 되고, 근거 없는 버전으로 답변이 만들어진다.

### 4. 소비자 처리 (Simulation `AI-14`)

저장 계획의 `versionId`를 포함한 조회가 `404`이면 소비자는 동일한 사업장·매장·인증 문맥에서 `versionId` 없는 최신 기준 조회를 한 번 수행할 수 있다. 성공 시 과거 계획 기준은 확인되지 않은 `requested: null`로 취급하며 계획의 stale 판정은 유지한다. 최신 조회까지 `404`/`409`이면 계속 차단한다. 다른 매장이나 사업장 공용 Twin으로 대체하지 않는다.

| 응답 | `AI-14` 동작 |
|---|---|
| `200` | `basis` 를 만든다. `stale = requested != null && requested.twinVersion < latest.twinVersion` |
| `409 TWIN_NOT_READY` | 그대로 `409` 로 전달. 화면이 "아직 분석할 자료가 준비되지 않았다"를 표시한다 |
| 타임아웃·`5xx` | `503 AI_UNAVAILABLE`. **부분 성공이 없다** — `basis` 없이는 질문을 보낼 수 없다 |

`FIN-I02` 와 다른 점: 저쪽의 실패는 답변의 일부가 빠지는 것이고, 이쪽의 실패는 **진입 자체가 불가능**하다.

### 5. 검증 항목

- [x] 필수 헤더가 없으면 `401` 이다 (fail-closed)
- [x] 경로와 `X-Store-Id` 가 다르면 `404` 다 (`403` 아님)
- [x] 확정 Twin 이 없으면 `409` 다
- [x] `versionId` 를 주지 않으면 `requested` 가 `null` 이다
- [x] 타 매장의 `versionId` 는 `404` 다
- [x] `versionId` 가 `0`·음수·비숫자면 `400` 이다
- [x] 응답에 금액 필드가 하나도 없다
- [x] 응답에 내부 PK(`twin_version_id`·`financial_twin_id`)가 없다
- [x] 시각에 `+09:00` offset 이 있다
- [x] `FIN-I03`(`TwinVersionResolver`) 과 같은 `version_no` 를 가리킨다
- [x] 프론트 타입을 생성하는 `gateway-api` 공개 명세에 이 경로가 없다

> 앞서 쓴 계약들의 "`springdoc` 이 이 경로를 공개 명세에 담지 않는다" 는 문구는 오해를 불렀다. **Financial 의 `springdoc` 은 `/internal/**` 을 의도적으로 담는다** (`application.yml` 의 `paths-to-match` — 이 서비스가 가진 API 가 그것뿐이다). 담지 않는 것은 프론트 타입이 생성되는 `gateway-api` 의 명세다 — 그쪽은 `/api/**` 만 담는다.

---

## [FIN-I05] 반복 후보 목록

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** (`S15P21A308-237`) |
| 제공 | Financial Service |
| 소비 | Gateway — 공개 계약 `REC-01` 을 여기로 라우팅한다 |
| 타임아웃 | 호출자가 정한다 (§13.5). 목록 조회라 3초 안에 답한다 |
| 근거 | `REC-01`, `FR-NORM-005`, `FR-NORM-007`, `FR-NORM-008`, `FR-NORM-009`, `FR-NORM-011`, `FR-NORM-013` |

`FIN-I03` 이 세운 구조를 그대로 따른다 — `InternalContext` 헤더가 범위의 정본이고, 경로의 `storeId` 는 자원 식별자다. Spec: `docs/specs/2026-09-10-recurring-candidate-storage-and-review-api.md` §핵심 설계 3·7.

### 1. Request

```
GET /internal/stores/{storeId}/recurring-candidates?status={PatternStatus}&page={n}&size={n}
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID. **`X-Store-Id` 와 일치해야 한다** |
| `status` | | `DETECTED` · `CONFIRMED` · `MODIFIED` · `EXCLUDED`. 없으면 전체 |
| `page` | | 0부터. 기본 0 |
| `size` | | 기본 20, **1~100 으로 잘라낸다** (규약 §4 "최대 100") |

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` (§13.2)

> [!IMPORTANT]
> **`sort` 를 받지 않는다.** `REC-01` 은 *"정렬 기준은 클라이언트가 지정하지 않는다 — 서버가 고정 순서로 내린다"* (`FR-NORM-013`). 보내도 무시된다. 규약 §4 의 `sort` 는 "리소스별" 이고 이 리소스는 고정이다.
>
> **`store_id IS NULL` 후보를 포함한다.** 사업자 공용 고정비는 매장에 매이지 않는데, 매장 목록에서 빼면 어느 화면에서도 보이지 않아 확정할 수 없다.

### 2. 공개 계약과의 대응

| 계층 | 경로 |
|---|---|
| Gateway (공개, `REC-01`) | `GET /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates` |
| Financial (내부, `FIN-I05`) | `GET /internal/stores/{storeId}/recurring-candidates` |

**Gateway 라우팅은 아직 없다** (`FIN-I03` 과 같은 상태). 일반 라우팅 계층이 만들어지면 연결된다.

### 3. Response — 200 OK

`REC-01` 의 응답 본문과 **같다.** Gateway 는 변환하지 않고 그대로 전달한다. `content[]` 의 필드는 [`rec.md`](../endpoints/rec.md) §2 가 정본이다.

내부에서 파생하는 값 — 저장하지 않고 조회 시 만든다:

| 필드 | 어디서 |
|---|---|
| `classificationSource` | `confirmed_category` 가 있으면 `USER_INPUT`, 아니면 `category_source` |
| `suggestedCategory` | `V1` 시절 행의 `NULL` 은 `UNCLASSIFIED` 로 내린다 (`FR-NORM-009`) |
| `expectedNextAt` | 기준일(서버 시계, KST)로 계산. `ends_at` 이 지났거나 시작점이 없으면 없음 |
| `reflectedTwinVersionNo` | `financial_twin_pattern` ⋈ `financial_twin_version` 의 최대 `version_no`. 미반영이면 없음 |
| `note` | `payee_count` 가 있으면 `"급여성 반복 수취인 N명으로 추정됩니다."` |
| `counterparty` | **`PAYROLL` 이면 `김○○` 로 가린다** — 수취인은 사람이다 (CLAUDE.md §9). 나머지 분류의 상대방은 사업체라 그대로 |

정렬은 DB 가 한다 — 필터 → 5단계 `ORDER BY` → 페이지. 페이지 안에서만 정렬하면 확인할 후보가 뒤 페이지에 남는다.

### 4. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 모르는 `status` 값, 음수 `page` |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 `X-Store-Id` 불일치, 또는 `X-Store-Id` 없음 |

`REC-01` 의 `404 BUSINESS_NOT_FOUND` 는 여기 없다 — 사업장 판정은 Gateway 가 하고 Financial 에는 판정된 문맥만 도착한다.

### 5. 검증 항목

- [x] `needsReview: true` 후보가 첫 페이지에 온다 — 전체 정렬 후 페이지 분할 (`RecurringCandidateQueryTest`)
- [x] 같은 요청을 두 번 보내면 순서가 같다 (`candidateId` 동점 처리)
- [x] `store_id IS NULL` 후보가 포함되고 다른 매장·사업장은 보이지 않는다
- [x] 근거 거래가 최근 것부터, 시각은 `+09:00`
- [x] `PAYROLL` 후보의 `counterparty` 가 가려진다
- [x] 필수 헤더 누락 `401` · 매장 불일치 `404` · 모르는 `status` `400` (`RecurringCandidateControllerTest`)
- [x] `sort` 쿼리가 무시된다

---

## [FIN-I06] 반복 후보 확인·수정·제외

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** (`S15P21A308-237`) |
| 제공 | Financial Service |
| 소비 | Gateway — 공개 계약 `REC-02` 를 여기로 라우팅한다 |
| 타임아웃 | 호출자가 정한다 (§13.5). 단건 갱신이라 3초 안에 답한다 |
| 근거 | `REC-02`, `FR-NORM-006`, `FR-NORM-008`, `FR-NORM-010`, `BR-004`, `BR-029` |

### 1. Request

```
PATCH /internal/stores/{storeId}/recurring-candidates/{candidateId}
Content-Type: application/json
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID. **`X-Store-Id` 와 일치해야 한다** |
| `candidateId` | O | 후보 공개 식별자 (`rp_...`) |
| `status` | O | `CONFIRMED` · `MODIFIED` · `EXCLUDED` |
| `category` | △ | `RecurringCategory`. **`MODIFIED` 면 필수** |
| `amount` | | 확정 금액. 원 단위 정수, 0 이상 |
| `endsAt` | | 반복 종료 예정일 |
| `label` | | 사용자 지정 명칭 |
| `frequency` | | **받지 않는다.** 값이 오면 `400` — 아래 |

> [!IMPORTANT]
> **`PATCH` 의미론이다.** 보내지 않은 필드는 바뀌지 않는다.
>
> **`frequency` 보정은 이번 범위가 아니다.** 저장할 컬럼이 없어 받아두면 조용히 버려지고 사용자는 반영된 줄 안다. 무시하지 않고 `400` 으로 거절한다. 필요해지면 `confirmed_frequency`·`confirmed_expected_day` 를 더한다.

### 2. 공개 계약과의 대응

| 계층 | 경로 |
|---|---|
| Gateway (공개, `REC-02`) | `PATCH /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates/{candidateId}` |
| Financial (내부, `FIN-I06`) | `PATCH /internal/stores/{storeId}/recurring-candidates/{candidateId}` |

### 3. Response — 200 OK

`REC-02` 의 응답 본문과 **같다** — `candidateId` · `status` · `category` · `amount` · `label` · `twinRebuildRequired`.

| 필드 | 어떻게 만드는가 |
|---|---|
| `category` | `COALESCE(confirmed_category, suggested_category)`. 제외한 후보도 *"임대료로 추정했다"* 를 남긴다 |
| `amount` | `COALESCE(confirmed_amount, average_amount)` |
| `twinRebuildRequired` | **항상 `true`.** `REC-02` 성공은 Twin 의 입력이 바뀌었다는 뜻이다. Twin 이 없어도 사용자가 할 일은 같다 — `TWIN-01` 은 "생성·재생성" 이다 |

**추정값을 덮지 않는다.** `suggested_category`·`average_amount` 는 탐지값 그대로 남아 되돌리기의 원본이 된다 (`FR-NORM-010`). 확정 여부는 `confirmed_*` 가 말하고 `REC-01` 의 `classificationSource` 가 `USER_INPUT` 으로 파생된다.

### 4. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 모르는 `status`·`category`, `MODIFIED` 인데 `category` 누락, 음수 `amount`, `frequency` 전달, `status`=`DETECTED` |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 `X-Store-Id` 불일치 |
| `404` | `CANDIDATE_NOT_FOUND` | 후보가 없거나 다른 사업장의 것 |
| `409` | `CANDIDATE_ALREADY_PROCESSED` | `DETECTED` 가 아닌 후보 |

> [!NOTE]
> **404 가 두 코드로 갈린다.** §13.4 는 내부 호출의 404 를 `RESOURCE_NOT_FOUND` 로 정하고 `REC-02` 계약은 `CANDIDATE_NOT_FOUND` 를 요구한다. 조건이 다르므로 둘 다 쓴다 — 전자는 *"이 경로로 볼 수 있는 매장이 아니다"*, 후자는 *"그 후보가 없다"* 다. 둘 다 `404` 라 자원 존재 여부는 새지 않는다.

### 5. 동시 요청

확정 버튼을 두 번 누르면 두 요청이 같은 행을 읽는다. 잠금이 없으면 둘 다 `DETECTED` 를 보고 `200` 이 두 번 나가 `409` 가 의미를 잃는다.

**행 잠금(`SELECT … FOR UPDATE`)으로 막는다.** `@Version` 컬럼을 더하지 않아 스키마가 그대로이고, 진 쪽은 예외를 받는 대신 기다렸다가 갱신된 상태를 보고 정상적으로 `409` 를 만든다.

### 6. 사업자 공용 후보

`store_id` 가 `NULL` 인 후보(사업자 공용 고정비)는 **그 사업장의 어느 매장 경로로도 확정할 수 있다.** `FIN-I05` 가 목록에 포함하므로, 화면에 보이는데 누를 수 없는 상태를 만들지 않는다. 확정해도 매장에 매이지 않는다.

### 7. 검증 항목

- [x] `CONFIRMED`·`MODIFIED`·`EXCLUDED` 세 전이가 저장된다
- [x] 확정값이 추정값을 덮지 않는다 (`suggested_category`·`average_amount` 유지)
- [x] 보내지 않은 필드는 바뀌지 않는다
- [x] 이미 처리한 후보 → `409` (세 상태 모두에서)
- [x] 없는 후보·다른 사업장·다른 매장 → `404 CANDIDATE_NOT_FOUND`, 남의 행은 바뀌지 않는다
- [x] `MODIFIED` 인데 `category` 누락 → `400`, 아무것도 바뀌지 않는다
- [x] `frequency` 전달 → `400`
- [x] 사업자 공용 후보를 매장 경로로 확정할 수 있다
- [x] `EXCLUDED` 후보의 응답 `category` 가 추정값으로 채워진다

---

## [FIN-I07] 반복 후보 일괄 확정

| 항목 | 내용 |
|---|---|
| 상태 | **구현됨** (`S15P21A308-237`) |
| 제공 | Financial Service |
| 소비 | Gateway — 공개 계약 `REC-03` 을 여기로 라우팅한다 |
| 타임아웃 | 호출자가 정한다 (§13.5). 후보 수에 비례하므로 10초를 권한다 |
| 근거 | `REC-03`, `SCR-04`, `FR-NORM-006`, `BR-022` |

### 1. Request

```
POST /internal/stores/{storeId}/recurring-candidates/bulk-confirm
Idempotency-Key: {UUID}
Content-Type: application/json
```

| 항목 | 필수 | 내용 |
|---|---|---|
| `storeId` | O | 매장 ID. **`X-Store-Id` 와 일치해야 한다** |
| `Idempotency-Key` | O | 중복 실행 방지. 없으면 `400` |
| `candidateIds` | O | 후보 공개 식별자 목록. 빈 배열은 `400` |
| `status` | O | `CONFIRMED` 또는 `EXCLUDED` |

> [!IMPORTANT]
> **`MODIFIED` 는 일괄로 할 수 없다.** 후보마다 분류가 달라 한 요청으로 표현되지 않는다. 수정은 `FIN-I06` 로 하나씩 한다.
>
> 목록은 **중복을 없애고 정렬해서** 처리한다. 순서만 다른 요청은 같은 요청이고, 후보 잠금 순서가 고정돼 겹치는 두 배치가 서로를 기다리는 교착이 생기지 않는다.

### 2. 공개 계약과의 대응

| 계층 | 경로 |
|---|---|
| Gateway (공개, `REC-03`) | `POST /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates/bulk-confirm` |
| Financial (내부, `FIN-I07`) | `POST /internal/stores/{storeId}/recurring-candidates/bulk-confirm` |

### 3. Response — 200 OK

`REC-03` 의 응답 본문과 **같다** — `confirmedCount` · `failedCount` · `failures[]` · `twinRebuildRequired`.

> [!IMPORTANT]
> **부분 실패도 `200` 이다.** 후보 하나가 이미 처리됐다고 전체를 되돌리지 않는다. 실패는 예외가 아니라 `failures` 항목이고, 성공한 확정은 그대로 남는다.

| 실패 사유 | 언제 |
|---|---|
| `이미 처리된 후보입니다.` | `DETECTED` 가 아닌 후보 |
| `반복 거래 후보를 찾을 수 없습니다.` | 없는 후보, 다른 사업장·다른 매장의 후보 |

`confirmedCount` 는 계약의 이름이며 `EXCLUDED` 일괄에도 같은 필드를 쓴다 — 뜻은 "성공 건수" 다.

`twinRebuildRequired` 는 **항상 `true`** 다. 전부 실패한 경우에도 그렇다 — 그 후보들은 이미 확정돼 있고 그 확정이 아직 Twin 에 반영되지 않았을 수 있다. `false` 로 내리면 사용자가 재생성이 필요 없다고 읽는다.

### 4. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 빈 `candidateIds`, `Idempotency-Key` 누락, `CONFIRMED`·`EXCLUDED` 아닌 `status` |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 `X-Store-Id` 불일치 |
| `409` | `IDEMPOTENCY_KEY_REUSED` | 같은 키에 **다른 내용** |

**개별 후보의 404 는 없다.** 없는 후보는 `failures` 로 내려간다 — 하나 때문에 전체가 실패하면 일괄의 의미가 없다.

### 5. 멱등성

키는 `(business_id, store_id, idempotency_key)` 로 범위를 묶어 durable 하게 저장한다 (`BR-022`). Redis 에만 두면 소실 시 같은 일괄 확정이 두 번 적용된다.

| 재요청 | 처리 |
|---|---|
| 같은 키 · 같은 내용 | **저장된 당시 결과**를 그대로 준다 |
| 같은 키 · 다른 내용 | `409 IDEMPOTENCY_KEY_REUSED`. 저장된 결과를 주지 않는다 |
| 다른 매장 · 같은 키 | 별개 요청이다. 남의 결과를 받지 않는다 |

**현재 상태로 재판단하지 않는다.** 이 호출로 `CONFIRMED` 가 된 후보와 이미 `CONFIRMED` 라 실패한 후보가 지금은 둘 다 `CONFIRMED` 라 구분되지 않는다. 후보별 결과를 저장해 두고 거기서 조립한다.

동시 요청에서 키 INSERT 에 진 쪽은 `UNIQUE` 위반을 받고 **새 트랜잭션에서 이긴 쪽의 결과를 읽어** 돌려준다. 여기서 `500` 을 내면 멱등성 키를 둔 이유가 없어진다.

후보 상태 변경과 결과 저장은 **한 트랜잭션**이다. 갈리면 "확정은 됐는데 재요청이 실패로 답하는" 상태가 생긴다.

### 6. 검증 항목

- [x] 여러 후보가 한 번에 확정·제외된다
- [x] 일부 실패해도 성공한 확정이 남는다 (`200` + `failures`)
- [x] 같은 키 재요청이 **당시 결과**를 준다 — 재판단하면 `confirmedCount` 가 0 이 된다
- [x] 후보 순서만 다른 재요청도 같은 요청이다
- [x] 같은 키 · 다른 내용 → `409`, 아무것도 처리되지 않는다
- [x] 다른 매장이 같은 키를 써도 남의 결과를 받지 않는다
- [x] 없는 후보의 실패도 저장돼 재요청의 `failedCount` 가 흔들리지 않는다
- [x] 빈 목록 · 키 누락 · `MODIFIED` → `400`
- [x] 중복된 `candidateId` 는 한 번만 센다

---

## [FIN-I16] 거래 분류 변경·분석 제외

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`TX-02`](../endpoints/tx.md) |
| Spec | `docs/specs/2026-09-11-transaction-classification-and-rules.md` |

```
PATCH /internal/stores/{storeId}/transactions/{transactionId}
```

`businessId` 는 경로가 아니라 `X-Business-Id` 헤더에서 온다 (`common.md` §13.2).

요청·응답 본문은 `TX-02` 와 같다. `applyScope = SAME_MERCHANT` 이면 `scopeToken` 이 필수이고, 확인 시점과 대상이 달라졌으면 **아무것도 바꾸지 않고** `409 CLASSIFICATION_SCOPE_CHANGED` 를 낸다.

2026-09-19 247 승인 확장: 선택적 `oneTime`은 `THIS_ONLY`에서만 허용하고 생략 시 보존한다.
단독 변경을 허용하며 실제 값 변경과 연결 후보 재확인 전환·이력을 하나의 트랜잭션으로 저장한다.
Gateway뿐 아니라 Financial에서도 범위·입력 조건을 검증한다. 재확인 후보는 새 Twin의 반복
입력에 들어가지 않으며 기존 Snapshot·다른 거래·자동 재평가 설정은 보존한다.

| status | code |
|---|---|
| `200` | 성공 |
| `400` | `VALIDATION_ERROR` |
| `401` | 필수 문맥 헤더 없음 (fail-closed) |
| `404` | `TRANSACTION_NOT_FOUND` |
| `409` | `CLASSIFICATION_SCOPE_CHANGED` |

---

## [FIN-I17] 분류 규칙 목록

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`TX-03`](../endpoints/tx.md) |

```
GET /internal/stores/{storeId}/classification-rules
```

`revertible` 은 저장값이 아니라 `rule_status = ACTIVE` · `rule_type = USER_INPUT` · **매장 범위**일 때 참으로 파생한다. `appliedCount` 도 변경 이력에서 파생한다.

여기서 `rule_type`은 **원래 DB 저장값**이다. 응답 `createdBy`와 혼동하지 않는다. V1의
`MERCHANT`/`DESCRIPTION`/`AMOUNT_RANGE`는 사용자 규칙의 적용 대상이므로 생성 주체는
`USER_INPUT`으로 반환하지만, TX-02 형식의 복원 근거를 보장할 수 없어 `revertible=false`다.
사업장 공통 규칙(`store_id IS NULL`)도 매장 경로에서 되돌리지 않는다. 응답 필드·Enum은 유지한다.

### 규칙이 담는 결정 — 정규화(`BE-013`)가 재적용할 내용

`financial.classification_rule` 한 행이 거래처 하나에 대한 결정이다. **분류와 제외는 다른 축**이라 둘 다 담는다.

| 컬럼 | 뜻 |
|---|---|
| `merchant_name_normalized` · `direction` · `store_id` | 적용 대상 조건 |
| `category` | 확정 분류. **제외만 하는 규칙은 `NULL`** 이다 |
| `is_excluded` · `exclude_reason` | 분석 제외 결정 |
| `rule_status` | `ACTIVE` 만 적용한다. `REVERTED` 는 이력으로 남은 것이다 |

`category IS NOT NULL OR is_excluded` CHECK 가 **빈 결정의 규칙**을 막는다. 따라서 `ACTIVE` 규칙은 항상 적용할 내용을 갖는다.

> **`OQ-018` ③** — 재동기화가 새로 넣은 거래에도 이 규칙이 적용돼야 한다. `FR-NORM-008` 의 *"사용자 규칙이 유지된다"* 는 확정된 행을 지키는 것만이 아니다. 적용 주체는 거래를 넣는 `BE-013` 이며 계약은 아직 확정 전이다.

| status | code |
|---|---|
| `200` | 성공 |
| `401` | 필수 문맥 헤더 없음 |

---

## [FIN-I18] 분류 규칙 되돌리기

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`TX-04`](../endpoints/tx.md) |

```
DELETE /internal/stores/{storeId}/classification-rules/{ruleId}
```

**`204` 가 아니라 `200` + 본문**이다. 규칙 적용 이후 개별 수정된 거래는 되돌리지 않으므로(`BR-004`) 몇 건이 건너뛰어졌는지 알려야 한다.

```json
{ "ruleId": "rule_01JC7", "revertedCount": 9, "skippedCount": 3, "twinRebuildRequired": true }
```

건수는 **거래 단위**다. 같은 규칙이 한 거래의 소유를 여러 번 가져갔어도 하나로 센다.

| status | code |
|---|---|
| `200` | 성공 (`revertedCount: 0` 이어도 성공이다) |
| `401` | 필수 문맥 헤더 없음 |
| `404` | `RULE_NOT_FOUND` |
| `409` | `RULE_NOT_REVERTIBLE` — 이미 되돌림 · 내장 사전 규칙 · 매장 없는 사업장 공통 규칙 |

---

## [FIN-I19] 분류 적용 대상 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`TX-05`](../endpoints/tx.md) |

```
GET /internal/stores/{storeId}/transactions/{transactionId}/classification-scope?applyScope=
```

대상 **조건 · 건수 · 표본 · `scopeToken`** 을 내린다. `TX-02` 가 그 토큰으로 대상이 그대로인지 확인한다.

`scopeToken` 은 대상 ID 집합과 각 대상의 상태를 담은 **다이제스트**다. 서명이 아니며 **만료를 검증하지 않는다** — 상태가 같으면 오래된 토큰도 유효하고, 달라졌으면 `FIN-I16` 이 `409` 를 낸다. 자세한 근거는 Spec §핵심 설계 3.

2026-09-22 사용자 승인으로 `counterparty`는 거래처 원문을 표시한다. 사업장 접근 제어와 계좌번호 마스킹은 유지한다.

| status | code |
|---|---|
| `200` | 성공 |
| `400` | `VALIDATION_ERROR` — `applyScope` 누락·미정의 |
| `401` | 필수 문맥 헤더 없음 |
| `404` | `TRANSACTION_NOT_FOUND` |

## FE-013 scope 제한 Twin version reference — REVIEW

SCN-03이 저장된 내부 base Twin 참조를 공개 버전 번호로 해석하기 위한 metadata 전용 조회다.
`GET /internal/twin-version-references/{internalVersionId}`는 공통 trusted user/business/store
헤더를 필수로 받는다. Financial 소유 `financial_twin_version`과 Twin의 business/store가
정확히 일치하는 경우만 `{businessId,storeId,twinVersionId,versionNo}`(양의 정수)를 반환한다.
누락·다른 business/store·매장 헤더 없음은 404다. readiness를 주장하거나 변경하지 않는다.
Simulation은 외부 schema SQL을 실행하지 않으며 Gateway는 내부 PK를 공개하지 않는다.
정식 FIN-I 번호/READY 합의는 별도다. [306 구현 계약](../../specs/2026-09-17-scenario-public-execution-fe013.md).

---

## [FIN-I28] 이벤트 감사 추적 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`TX-10`](../endpoints/tx.md) |
| 요구사항 | FR-NORM-001 · FR-NORM-008 · FR-NORM-011 |

```
GET /internal/stores/{storeId}/transactions/{transactionId}/audit
```

`businessId` 는 경로가 아니라 `X-Business-Id` 헤더에서 온다 (`common.md` §13.2).

응답 본문은 `TX-10` 과 같다. 정규화 이벤트 한 건의 **원본 · 변환 규칙과 판 · 분류 근거 · 얼려진 Twin 스냅샷**을 낸다.

내부 PK 를 내지 않는다. 연결은 `data_source.public_id`, Twin 버전은 `financial_twin_version.public_id` 로 나간다. 계좌번호 원문은 어느 경로로도 나가지 않는다 (`NFR-006`).

`transformation` 과 `origin` 은 없을 수 있다 — 각각 BE-014 이전 변환 행과 원본 없는 이벤트(`BE-011`)다. **키를 유지하고 값을 `null` 로 낸다** (`tx.md` §6, `S15P21A308-449`). 빈 객체 `{}` 는 내지 않는다. 둘이 함께 `null` 일 때의 구분은 `tx.md` §4.1 에 있다.

**경로의 `storeId` 는 범위 조건이다.** 그 매장의 이벤트와 사업장 공용 이벤트(`store_id` 가 NULL)만 낸다. 스냅샷도 요청 매장의 Twin 과 사업장 공용 Twin 만 본다 — 공용 이벤트가 여러 매장 Twin 에 복사되므로 매장을 걸지 않으면 다른 매장 Twin 의 버전 공개 ID 가 실린다.

**경로의 `storeId` 와 `X-Store-Id` 가 다르면 `404` 다.** 이 서비스의 다른 매장 범위 내부 계약과 같다 (`FIN-I` 의 분류·패턴·정산 계열). 조회 조건은 경로 값을 쓰므로 이 검사가 없으면 헤더가 매장 B 인 호출자가 매장 A 경로로 물어 매장 A 의 데이터를 받는다 — 범위 조건만으로는 걸리지 않는다.

| status | code |
|---|---|
| `200` | 성공 |
| `401` | 필수 문맥 헤더 없음 (fail-closed) |
| `404` | `RESOURCE_NOT_FOUND` — 없는 이벤트 · 타 사업장 · **같은 사업장 다른 매장** · **경로와 `X-Store-Id` 불일치** |

## [FIN-I32] 정산 현황 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`SET-01`](../endpoints/set.md) |
| 요구사항 | FR-REC-002 · FR-REC-004 |

```
GET /internal/stores/{storeId}/settlements?from&to&platform
```

`businessId` 는 경로가 아니라 `X-Business-Id` 헤더에서 온다 (`common.md` §13.2).
응답 본문은 `SET-01` 과 같다.

**경로의 `storeId` 와 `X-Store-Id` 가 다르면 `404` 다.** 조회 조건은 경로 값을 쓰므로 이
검사가 없으면 헤더가 매장 B 인 호출자가 매장 A 경로로 물어 매장 A 의 데이터를 받는다.

매장은 정확히 일치를 본다 (`IS NOT DISTINCT FROM`). 사업자 공용 정산(`store_id` 가 NULL)은
공용 경로에서만 보인다 — `OR IS NULL` 을 쓰면 매장 화면에 공용이 섞여 합계가 매장마다
달라진다.

`feeAmount` 는 항상 `0` 이고 `platform` 은 지금 `CARD` 하나다. `settlementDiffAmount` 는
계약 축(`실제 − 예정`)이라 저장 컬럼과 부호가 반대다. 근거는 `set.md` §6 에 있다.

| status | code |
|---|---|
| `200` | 성공 |
| `400` | `INVALID_DATE_RANGE` — `from` 이 `to` 보다 뒤다 |
| `401` | 필수 문맥 헤더 없음 (fail-closed) |
| `404` | `RESOURCE_NOT_FOUND` — 경로와 `X-Store-Id` 불일치 |

## [FIN-I33] 대사 결과 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`SET-02`](../endpoints/set.md) |
| 요구사항 | FR-REC-003 · FR-REC-005 · FR-REC-007 |

```
GET /internal/stores/{storeId}/reconciliations?status
```

`reconciliationId`는 연결 행이 없을 때만 `null`이다. 미확정 자동 연결
(`DELAYED`·`AMOUNT_MISMATCH`)은 `UNMATCHED` 필터에 포함하며 해제용 ID는 유지한다.
수동 확정은 기존 연결을 해제한 뒤 새로 연결한다. `side`는 `EXPECTED`만 나온다 (OI-068).
후보의 `occurredAt`은 원본 입금 시각이며 자정으로 변환하지 않는다.

`candidateMatches` 는 BE-016 의 `SettlementMatchRule` 이 고른 후보다. 조회가 판정 규칙을
다시 만들지 않는다 — 그러면 화면의 점수와 스윕의 점수가 갈린다.

| status | code |
|---|---|
| `200` | 성공 |
| `401` | 필수 문맥 헤더 없음 |
| `404` | `RESOURCE_NOT_FOUND` — 경로와 `X-Store-Id` 불일치 |

## [FIN-I34] 대사 수동 연결

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`SET-03`](../endpoints/set.md) |
| 요구사항 | FR-REC-006 · FR-REC-008 |

```
POST /internal/stores/{storeId}/reconciliations
Idempotency-Key: <UUID>
{ "expectedEventId": "cfe_...", "depositEventId": "cfe_...", "reason": "..." }
```

허용 오차는 BE-016 의 `SettlementMatchRule` 것을 그대로 쓴다. **사람이 사유를 대면 허용
오차를 넘어도 연결한다** — 그것이 이 계약의 존재 이유이고, 자동 매칭이
`AMOUNT_MISMATCH` 로 남긴 것을 사람이 확정하는 경로다. 시차는 사유로 넘기지 않는다.

`match_method = 'MANUAL'` 이고 `confidence` 는 `NULL` 이다 — 사람이 고른 연결이라 점수가
없다.

**확정이므로 예정 이벤트가 잔액에서 빠진다** (FR-REC-006 · BR-003). 자동 매칭의
`MATCHED` 와 같다.

`twinRebuildRequired` 는 항상 `true` 다. `TwinInputStateReader` 의 입력 지문에
`settlement_status` 와 `settlement_match` 행이 들어가 연결을 만들면 반드시 달라진다.

| status | code |
|---|---|
| `201` | 연결 성공 |
| `200` | 동일 사용자·사업장·요청 키의 동일 payload 재전송. 원래 ID와 현재 연결 상태 반환 |
| `400` | 요청 키 누락·UUID 형식 오류 또는 reason 200자 초과 |
| `401` | 필수 문맥 헤더 없음 |
| `404` | `EVENT_NOT_FOUND` · 경로와 `X-Store-Id` 불일치 |
| `409` | `ALREADY_RECONCILED` — 같은 쌍(V21) · 이미 붙은 입금(V24) · 이미 연결된 예정 / `IDEMPOTENCY_KEY_REUSED` — 같은 키로 다른 매장·이벤트·사유 전달 |
| `422` | `RECONCILIATION_AMOUNT_MISMATCH` — 허용 오차 초과인데 사유가 없다 |

## [FIN-I35] 대사 연결 해제

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 공개 계약 | [`SET-04`](../endpoints/set.md) |
| 요구사항 | FR-REC-006 · FR-REC-008 |

```
DELETE /internal/stores/{storeId}/reconciliations/{reconciliationId}
```

`reconciliationId` 는 `rcn_` 이다.

**해제하면 예정이 잔액으로 돌아온다.** 순서가 강제된다 — BE-016 의 `restoreCashBalance` 가
`NOT EXISTS (settlement_match ...)` 를 보므로 연결을 먼저 지워야 갱신이 된다. 이력 적재 ·
삭제 · 상태 되돌림 · 잔액 복원이 한 트랜잭션이다.

`settlement_status` 는 `UNMATCHED` 로 간다. `PENDING` 은 "아직 안 봤다" 라는 뜻으로 쓰인다.

없는 대사를 지목하면 `404` 다. 이미 지워진 것을 다시 지우는 것도 그렇다 — 멱등하게 `204`
를 내면 사용자가 방금 자기가 지웠다고 읽는다.

| status | code |
|---|---|
| `204` | 해제 성공 |
| `401` | 필수 문맥 헤더 없음 |
| `404` | `RECONCILIATION_NOT_FOUND` · 경로와 `X-Store-Id` 불일치 |

## BE-004 계좌 연결·수집 내부 계약 (2026-09-18)

S15P21A308-234 사용자 승인 범위이며 팀 REVIEW/공유환경 배포는 별도다. 공개 접두사는 `/api/v1/businesses/{businessId}`다.

| 공개 계약 | Financial 내부 경로 |
| --- | --- |
| DS-06 | `GET /internal/bank-accounts?provider=SSAFY_FINANCE` (또는 MOCK) |
| DS-07 | `POST /internal/bank-account-verifications` |
| DS-08 | `POST /internal/bank-account-verifications/{verificationId}/verify` |
| DS-02 | `POST /internal/data-sources` |
| DS-04 | `POST /internal/data-sources/{dataSourceId}/reconnect` |
| SYNC-01 | `POST /internal/sync-jobs` |
| 수집 전용 상태 GET | `GET /internal/sync-jobs/{jobId}` (일반 JOB-01과 별도) |

헤더는 §13.2의 X-User-Id, X-Business-Id, X-Business-Public-Id, X-Request-Id, X-Internal-Caller: gateway-api다. 매장 문맥이 있으면 검증된 X-Store-Id를 추가한다. DS-07·02·04·SYNC-01은 Idempotency-Key UUID를 전달한다. 본문은 [DS](../endpoints/ds.md)와 [SYNC](../endpoints/sync.md)를 따른다. Gateway는 허용 응답 필드·안전한 오류 코드만 공개하고 Location을 다시 구성한다.

Financial은 SSAFY 계좌 조회·인증 시작·신규 연결의 공개 ID를 필수 검증하고 확인·재연결에 전달된 ID도 검사한다. provider_business_identity에 숫자 ID↔공개 ID를 영속 보존하며 재지정을 금지한다. Auth 권한·사업장 상세 복제나 core 조회는 없다. `{businessPublicId}@apseogage.local`로 회원 조회→없으면 생성→경합 시 재조회를 수행한다. userKey는 `financial:ssafy:userkey:v1:{businessPublicId}` Redis 캐시(1시간)에만 저장하고 DB·응답·로그에 기록하지 않는다. Worker는 영속 바인딩으로 캐시 만료 후 복구한다. 전역 USER_ID/USER_KEY는 PoC용이며 런타임 fallback이 아니다.

V27은 기존 REAL 인증의 미소비 PENDING/VERIFIED를 EXPIRED로 바꾸고 기존 미해제 REAL 소스를 FAILED로 보존한다. 새 소유 확인 전 credential_ref 없는 소스의 수집을 막는다. 과거 거래를 다른 사업장으로 이전하지 않는다. 실제 금융망 호출·공유 DB 적용은 로컬 스텁 검증으로 확인한 것이 아니다.
---

## [FIN-I36] AI 반복 후보 분류 실행

Rule이 `UNCLASSIFIED`로 남긴 사용자 미확정 반복 후보 하나를 AI-I06으로 보강한다.

| 항목 | 값 |
|---|---|
| Method / Path | `POST /internal/stores/{storeId}/recurring-candidates/{candidateId}/ai-classification` |
| 인증 범위 | `X-Business-Id`, `X-Store-Id` (`InternalContext`) |
| 요청 Body | 없음 |
| 성공 | `200 OK` |

```json
{
  "candidateId": "rp_01...",
  "suggestedCategory": "SUBSCRIPTION",
  "classificationSource": "AI_INTERPRETED",
  "categoryConfidence": 0.78,
  "categoryReason": "매월 반복되는 이용료 성격입니다.",
  "needsReview": true
}
```

- `confirmedCategory`와 후보 상태는 변경하지 않는다. 따라서 `DETECTED`인 AI 제안은 사용자 확인 전 기준 현금흐름에 반영되지 않는다.
- 신뢰도 `0.60` 미만은 `UNCLASSIFIED`로 저장한다.
- 저장 정밀도 변환이 신뢰도를 올려 `0.60`·`0.85` 임계값을 넘기지 않게 한다. 숫자가 아닌 AI 신뢰도를 자동 변환하지 않는다.
- 호출 전과 저장 직전에 상태를 다시 확인해 사용자 확정 또는 Rule 분류를 덮어쓰지 않는다.
- 의미 있는 허용 키워드·지원 분류 대안이 없으면 AI를 호출하지 않고 `200`으로 기존 미분류 상태를 반환한다. `200`이 언제나 새 AI 제안 저장을 뜻하지는 않는다.
- 원본 근거 거래의 사용자 결정·제외·일회성 여부도 검사한다. 호출 중 후보 또는 근거가 바뀌면 오래된 AI 결과를 저장하지 않는다.
- `PAYEE_COUNT_UNCERTAIN`·`MIXED_AMOUNTS` 등 기존의 더 강한 검토 경고를 보존한다.
- AI 장애 시 기존 후보는 그대로 남고 `AI_UNAVAILABLE`을 반환한다. 후보 목록과 `REC-02` 수동 확인 경로는 영향받지 않는다.
- 없는 후보·다른 사업장/매장 후보는 `404 CANDIDATE_NOT_FOUND`, 이미 처리한 Rule 후보는 `409 CANDIDATE_ALREADY_PROCESSED`, 미분류가 아닌 Rule 후보는 `400 VALIDATION_ERROR`다. 이미 AI 제안이 저장된 후보는 재호출 없이 현재 값을 반환한다. 잘못된 AI 응답은 `AI_SCHEMA_ERROR`로 처리한다.
- 운영 자동 경로는 성공한 계좌 수집 뒤 같은 Financial 애플리케이션 서비스를 호출한다. 후보·근거 저장을 먼저 커밋하고 최대 5개 AI 처리를 시도하며, 실패/미처리 대상은 이후 수집에서 재검토한다. 완료된 수집 상태를 AI 결과로 변경하지 않는다.
- 구현 Spec: `docs/specs/2026-09-18-ai-transaction-classification.md`.


## [FIN-I37] 일반 거래 분류 제안 — 2026-09-21 사용자 승인

`POST /internal/stores/{storeId}/transactions/{transactionId}/classification-suggestion`
Gateway → Financial. X-User-Id/X-Business-Id/X-Store-Id/X-Internal-Caller/X-Request-Id를 전달한다.
경로/헤더 매장 일치와 DB 사업장·매장 조건을 모두 검증한다. 본문 없음, 응답·오류는 [TX-11](../endpoints/tx.md#tx-11-일반-거래-분류-제안--2026-09-21-승인).
Financial은 사용자 결정·출처/일반 용어 규칙을 먼저 확인하고 필요할 때만 AI-I06 일반 경로를 한 번 호출한다.
분류 제안은 영속화하지 않는다. AI 호출 전후 원장 근거가 다르면 409. 확정은 기존 FIN-I16.
