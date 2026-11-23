# 사용자 업로드 POS 파일을 기본 예상 매출 커버리지로 인정

작성일: 2026-09-25

Jira: 미정 — 사용자 확인 필요

근거 Requirement:
- FR-DATA-005 — 사용자는 POS를 연결하거나 표준 POS 파일을 업로드할 수 있어야 한다. **실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수 있다**
- FR-DATA-010 — 업로드 전 파일 유형·필수 열·행 값을 검증해야 한다 (오류 행이 있는 파일의 기간 판정에 사용)
- FR-DATA-011 — 동일 파일·동일 원본 거래의 중복 반영을 방지해야 한다 (겹치는 파일 처리에 사용)
- FR-TWIN-008 — 자료가 부족한 구간은 신뢰 수준·부족 항목·근사 가정·검증 한계를 표시해야 한다. 3개월 미만 자료를 확정값으로 표현하지 않는다
- FR-TWIN-012 — 기본 예상은 최근 매출 수준·**영업일**·완만한 추세와 근거 있는 계절성을 반영한다
- BR-030 — 기본 예상은 최근 수준·영업일·검증 가능한 추세/계절성을 반영한다. 추정 근거를 버전으로 추적한다
- NFR-001 — 동일 입력 → 동일 결과 (휴무로 채운 날의 `knownAt` 결정에 사용)

관련 API:
- TWIN-05 기준 미래 조회 (`GET /api/v1/businesses/{businessId}/stores/{storeId}/baseline`) — **계약 변경 없음.** `monthly[].dataStatus.revenue`의 값만 실제 판정을 반영한다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-22-baseline-coverage-and-draft-save-diagnostics.md` — `revenueCoverage`를 `RevenueForecaster.sufficientHistory`(90일·빈 날 없음)로 판정하게 했다. 이 Spec은 그 판정 규칙을 유지하고, 판정에 들어가는 "확인된 날"의 출처만 넓힌다
- `docs/specs/2026-09-23-auto-baseline-demo-design.md` — "관측 없는 날은 0원 휴무가 아니다. 수집 완료가 확인된 0원/휴무만 영업 패턴 근거로 쓴다"(§52). 이 Spec은 이 원칙을 유지한다. **성공적으로 적재된 사용자 POS 파일을 그 파일 기간의 "수집 완료 확인"으로 인정**하는 것이 추가되는 부분이다
- `docs/specs/2026-09-14-pos-standard-import-be007.md` — 표준 POS 파일 적재 경로. 변경하지 않는다

요구사항과 차이:
- 없음. 현재 구현은 FR-DATA-005("표준 파일로 전체 흐름을 수행할 수 있다")를 충족하지 못한다 — 이 Spec이 그 차이를 메운다
- 설계 결정(사용자 결정 2026-09-25): 사용자 POS 파일 기간 안에서 행이 없는 날은 **휴무(매출 0)**로 본다. 매장 휴무 요일 설정(B안)은 채택하지 않았다

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

운영 증상: 싸피커피(business 2 / store 1)에서 시뮬레이션 유형 정하기 화면의 지키기형 카드가 "달마다 남길 돈 — 자료 부족"으로 표시된다.

운영 DB 조회로 확인한 원인 (2026-09-25, 읽기 전용):

| 항목 | 값 |
|---|---|
| POS 매출 | 2026-08-22 ~ 2026-09-25, 35일, 빠진 날 없음. 출처는 전부 `import_file` `provenance_kind=USER_FILE`, `SUCCEEDED` |
| Twin v37 `forecastBasis.dataQuality.revenueCoverage` | `INCOMPLETE` |
| `monthlyBaseline[].dataStatus.revenue` | 12개월 전부 `INCOMPLETE` (금액 자체는 월 4,354만~4,821만 원으로 존재) |
| `minimumReserveAmount` | 3,000,000 (정상) |

코드상 원인:

1. `BaselineInputReader.read`가 `SalesDay.complete`를 `BaselineEvidenceReader.posCompleteDays`에 **들어 있는 날**로만 정한다.
2. `posCompleteDays`는 **MOCK 시드 원본 문서(`baseline_source_document`)와 대조된** `TEST_FIXTURE` 행만 인정한다. 원본 문서가 없으면 `SOURCE_DOCUMENT_MISSING`으로 빈 목록이다.
3. 그래서 사용자 파일로 올린 매출은 **기간과 상관없이** 확인된 날이 0일이다. `sufficientHistory`가 항상 거짓이 되고, `revenueCoverage`는 항상 `INCOMPLETE`다.
4. 프론트(`readRippleBasis`)는 `AVAILABLE`이 아닌 달의 매출을 쓰지 않는다. 그 결과 지키기형 금액이 "자료 부족"으로 표시된다.

이 작업은 사용자가 올린 표준 POS 파일을 "확인된 날"의 출처로 인정해 FR-DATA-005를 충족시킨다. 7일 내내 영업하지 않는 매장을 위해, 파일 기간 안의 빈 날은 휴무로 본다.

## 구현 범위

`financial-service` · `twin/infrastructure/BaselineInputReader.java` 한 곳.

1. **파일 출처 조회** — `pos(scope, asOf)` 조회에 각 행의 적재 파일 정보를 함께 읽는다.
   - `pos_daily_sales.source_record_id → source_record.import_file_id → import_file`
   - 필요한 값: `import_file_id`, `provenance_kind`, `file_type`, `status`, `invalid_row_count`, `completed_at`
2. **인정 파일 조건** — 아래를 **모두** 만족하는 파일을 "인정 파일"이라 한다.
   - `file_type = 'POS_SALES'`
   - `provenance_kind IN ('USER_FILE', 'UNKNOWN')` — `TEST_FIXTURE`는 기존 시드 대조 경로가 판정하므로 제외한다
   - `status = 'SUCCEEDED'` 이고 `completed_at <= asOf`
3. **인정 행** — 인정 파일에서 온 행 중 `normalize`를 통과한 날(충돌·제외·일회성으로 빠지지 않은 날)은 `SalesDay.complete = true`로 둔다.
4. **파일 기간** — 인정 파일마다 그 파일 행의 `min(sales_date) ~ max(sales_date)`를 파일 기간으로 한다. DB에서 계산하므로 새 칼럼·Migration은 없다.
5. **휴무 채우기** — `invalid_row_count = 0`인 인정 파일의 기간 안에서 아래 조건을 모두 만족하는 날을 `SalesDay(date, revenue=0, complete=true, open=false, knownAt=그 파일의 completed_at)`으로 추가한다.
   - 그 날짜의 POS 행이 **원본 조회 결과(`pos`)에 하나도 없다** (정규화에서 버려진 날과 구분)
   - `sales_date <= today`
   - 조회 창(`from`) 이후다
6. **판정 합치기** — `complete = 시드 대조로 인정된 날 ∪ 인정 파일 행의 날 ∪ 휴무로 채운 날`
7. **추적 표시** — 휴무로 채운 날이 하나라도 있으면 `limitations`에 `POS_FILE_GAP_ASSUMED_CLOSED`를 추가한다.
8. `revenueCoverage` 판정식(`RevenueForecaster.sufficientHistory(asOf, days)`)은 그대로 쓴다. 90일·빈 날 없음 규칙을 바꾸지 않는다.
9. **`ApprovedBaselineProjector.checkClosures` 한 줄** (구현 중 추가, 2026-09-25) — 사용자가 TWIN-04로 확인한 휴무일(`confirmedClosedDates`)에 5번에서 채운 0원 휴무가 겹치면 "Approved closure conflicts with known POS observation"으로 계산이 중단된다. 두 진술은 같은 뜻이므로, `salesDays` 충돌 검사에서 `open=false`이면서 `revenue=0`인 날은 제외한다. 실제 POS 행과의 충돌 검사(`posObservations`)는 그대로 유지한다.

## 제외 범위

- `BaselineEvidenceReader` (시드 원본 대조) — 변경 없음. 시드 사업장(business 4 / 6)의 판정이 바뀌지 않는다
- `AutomaticBaselineEstimator` (자동 추정, `inputVersion 3`) — 변경 없음. 은행·카드·정산 원본 문서도 있어야 동작하므로, 사용자 파일만 있는 매장은 원래 대상이 아니다
- `RevenueForecaster` · `RevenueModels` · `SeasonalRevenueModel` — 변경 없음. 휴무일(`open=false, revenue=0, complete=true`)은 이미 처리한다
- Toss POS 등 실제 Adapter로 수집한 POS 매출의 커버리지 판정 — 이 Spec의 대상이 아니다
- 매장 휴무 요일 설정(B안), 휴무일 입력 UI
- 일회성·제외 표시가 된 날이 커버리지를 끊는 현재 동작 — 시드 경로와 같은 규칙이며 이번에 바꾸지 않는다
- 프론트엔드 — 변경 없음. 백엔드가 `AVAILABLE`을 주면 기존 화면이 금액을 표시한다
- 싸피커피 12개월 CSV 생성·업로드, Twin 재생성 — 배포 후 운영 작업. 저장소에 CSV를 커밋하지 않는다
- 기존 Twin 버전(v37 이하)의 재계산 — 동결된 스냅샷은 바꾸지 않는다. 새 Twin부터 적용된다

## 핵심 설계

**"행이 있다"가 아니라 "적재가 끝났다"를 근거로 한다.**
이전 Spec의 원칙("Coverage is an explicit source attestation, never row existence")을 유지한다. 증거는 두 가지다.
- 시드 경로: 원본 문서와 대조한 결과
- 파일 경로(이번 추가): `import_file.status='SUCCEEDED'`. 검증(FR-DATA-010)과 중복 방지(FR-DATA-011)를 통과해 적재가 끝났다는 서버 기록이다

**휴무로 보는 범위를 좁게 잡는다.**
- 파일 **기간 안**에서 **행이 전혀 없는 날**만 휴무로 본다
- 파일 기간 밖은 기존처럼 자료 없음이다. 파일이 끝난 뒤 오늘까지 빈 날이 있으면 `INCOMPLETE`가 유지된다 (오래된 자료로 확정 표시하지 않음 — FR-TWIN-008)
- 오류 행이 하나라도 있는 파일(`invalid_row_count > 0`)은 기간을 보증하지 않는다. 오류로 빠진 날이 휴무로 둔갑하지 않게 하기 위해서다. 그 파일의 정상 행은 3번 규칙으로 인정된다
- 정규화에서 버려진 날(값이 충돌하는 중복, 제외 표시)은 원본 행이 있으므로 휴무로 채우지 않는다

**결정론 (NFR-001)**
- 휴무로 채운 날의 `knownAt`은 파일의 `completed_at`이다. 같은 `asOf`면 같은 입력이 나온다
- `completed_at > asOf`인 파일은 인정하지 않는다 (미래 누출 금지)

**트랜잭션 · 동시성 · 멱등성**
- 읽기 전용 조회 로직 변경이다. 새 쓰기·트랜잭션·Retry가 없다
- Twin 버전 생성 시점에 한 번 읽고 동결한다. 기존 흐름 그대로다

## API 영향

없음. `TwinBaselineResponse` 필드는 그대로이며, 사용자 파일 기반 매장에서 `monthly[].dataStatus.revenue`가 조건 충족 시 `AVAILABLE`로 바뀐다. `limitations`에 `POS_FILE_GAP_ASSUMED_CLOSED`가 나타날 수 있다 (자유 문자열 배열이므로 계약 변경 아님).

## DB 영향

없음. 기존 `pos_daily_sales` · `source_record` · `import_file`을 읽기만 한다. Migration 없음.

## Event 영향

없음.

## 예외 상황

| 상황 | 결과 |
|---|---|
| 사용자 파일 90일 이상, 파일 기간 안 빈 날 있음(휴무) | 휴무로 채움 → `revenueCoverage=AVAILABLE`, `POS_FILE_GAP_ASSUMED_CLOSED` 표시 |
| 사용자 파일 90일 미만 | `INCOMPLETE` 유지 (FR-TWIN-008) |
| 파일 끝 ~ 오늘 사이 빈 날 | `INCOMPLETE` 유지 |
| 두 파일 사이에 빈 기간 | 어느 파일 기간에도 속하지 않음 → `INCOMPLETE` |
| 오류 행이 있는 파일 | 정상 행은 인정, 기간 안 빈 날은 채우지 않음 → 빈 날이 있으면 `INCOMPLETE` |
| `VALIDATED` / `FAILED` / `IMPORTING` 파일 | 인정하지 않음 |
| 같은 날·같은 결제수단의 값이 다른 행(충돌) | 기존대로 그 날 제외, 휴무로 채우지 않음 → `INCOMPLETE` |
| 파일 행에 `영업여부=false`가 명시됨 | 기존 행 그대로(휴무) + 인정됨 |
| `TEST_FIXTURE` 파일 | 이 규칙 미적용, 기존 시드 대조 판정 |
| POS 행이 전혀 없음 | 기존대로 `NO_OBSERVED_OPEN_SALES_DAYS`, 12칸 없음 |

## 테스트 기준

**신규 — `PosFileRevenueCoverageTest`** (`BaselineInputReader` 통합 테스트. 기존 `BaselineCompleteMonthsTest`와 같은 `@SpringBootTest` + Testcontainers PostgreSQL 방식)
**신규 — `ApprovedBaselineProjectorTest.approvedClosureAgreesWithAFileFilledClosedDay`** (구현 범위 9번)

정상 흐름
- `USER_FILE`·`SUCCEEDED` 파일로 120일 연속 매출 → `revenueCoverage == AVAILABLE`, 모든 행 `complete == true`
- 같은 파일에 매주 월요일 행 없음 → 월요일이 `open=false, revenue=0, complete=true`로 채워지고, `revenueCoverage == AVAILABLE`, `limitations`에 `POS_FILE_GAP_ASSUMED_CLOSED`
- 채운 날의 `knownAt == import_file.completed_at`

실패 흐름
- 60일 파일 → `INCOMPLETE`
- 파일 마지막 날이 오늘보다 5일 앞 → `INCOMPLETE`
- `invalid_row_count > 0` 파일 안의 빈 날 → 채우지 않음 → `INCOMPLETE`
- `status = VALIDATED` 파일 → 행 `complete == false` → `INCOMPLETE`
- `completed_at > asOf` 파일 → 인정하지 않음

Edge Case
- 두 파일(기간 연속) → 합쳐서 인정
- 두 파일 사이 3일 공백 → `INCOMPLETE`
- 충돌 중복 행이 있는 날 → 휴무로 채우지 않음
- `TEST_FIXTURE` 파일만 있는 사업장 → 결과가 변경 전과 동일

**회귀** — 변경 전후 동일해야 한다
- `RevenueForecasterTest`, `BaselineCompleteMonthsTest`, `PlannedCashProjectionTest`, `ApprovedBaselineProjectorTest`
- `AutomaticBaselineEstimatorTest`, `AutomaticBaselineReviewRegressionTest`, `Seed210SourceCollectionTest` (시드 경로 불변)

실행 명령
```bash
./gradlew :financial-service:test --tests "*PosFileRevenueCoverageTest" --tests "*BaselineCompleteMonthsTest" --tests "*RevenueForecasterTest" \
  --tests "*ApprovedBaselineProjectorTest" --tests "*AutomaticBaseline*" --tests "*Seed210SourceCollectionTest" --tests "*PlannedCashProjectionTest"
./gradlew :financial-service:test
```

**운영 인수 확인** (배포 후, SQL로 상태를 꾸미지 않는다)
1. 싸피커피에 2025-09-01 ~ 2026-08-21 표준 POS CSV 업로드 (휴무일 행 없음)
2. 새 Twin 생성 → 가정 확인
3. TWIN-05 응답에서 12개월 `dataStatus.revenue == AVAILABLE`
4. 유형 정하기 → 지키기형 카드에 "평균 N만원"과 월별 그래프 표시
