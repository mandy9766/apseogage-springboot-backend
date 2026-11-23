# 가게 분석 결과의 '자료 부족' 세 자리 — 월평균 순현금흐름과 관측 지출 분류별 집계

작성일: 2026-09-22

Jira: [S15P21A308-481](https://ssafy.atlassian.net/browse/S15P21A308-481)

근거 Requirement:
- FR-TWIN-017 (Initial Sync 완료 후 최근 12개월 기준의 최초 분석 보고서를 생성해야 한다 — **분석 기간·거래 수·반복 패턴 수·월평균 유입·유출·순현금흐름·비용 구성·미분류 건수를 표시한다**)
- FR-TWIN-022 (내 가게 진단은 직전 12개월의 월별 유입·유출·순현금흐름과 비용 구성을 조회할 수 있어야 한다)
- NFR-035 (현재 잔액·순현금흐름·기본 예상을 서로 다른 개념으로 표시해야 한다)

관련 API:
- TWIN-02 `GET /businesses/{businessId}/stores/{storeId}/twin` (`diagnostic` 응답 필드 추가)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-general-transaction-classification-320.md` (분류 어휘 정본)

요구사항과 차이:
- 없음. FR-TWIN-017 이 요구한 두 항목(월평균 순현금흐름·비용 구성)이 계약에 없어 화면이 '자료 부족'으로 남아 있었다.

API 변경 여부:
- **있음.** TWIN-02 `diagnostic` 에 `monthlyAverageNetCashFlow`, `monthlyAverageCashOutByCategory` 추가. 기존 필드 불변.

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- **없음.** 진단 근거는 `financial.diagnostic_snapshot.diagnostic_basis` JSONB 에 `Diagnostic` 레코드 전체가 직렬화돼 저장된다 (`TwinBaselineRepository.insertDiagnostic`). 새 필드는 그 JSONB 안으로 들어가므로 Flyway 마이그레이션이 필요 없다.

---

## 1. 증상

`#twin` 가게 분석 결과 화면에서 세 자리가 '자료 부족'으로 남는다. 월평균 유입·유출은 정상 표시되는 상태에서도 그렇다.

```
월평균 들어오는 돈   19,101,483원
월평균 나가는 돈     18,735,233원
월평균 남는 돈       자료 부족          ← (1)

돈은 어디에 쓰이나요                     ← (2)
비용 분류별 집계 자료가 아직 제공되지 않았어요.
        자료 부족
        지출 비중과 가장 큰 지출을 확인할 수 없어요.

가장 큰 지출         자료 부족          ← (3)
비용 분류별 집계 미제공

분석 기간            2025-10-01 ~ 2026-09-21
분석 기간 전체 212건 · 월평균 계산 가능 12개월
확인할 거래 64건
```

## 2. 원인

FE 버그가 아니다. 공개 계약에 필드가 없어 화면이 정직하게 미제공을 표시하고 있었다.

**(1) 월평균 남는 돈** — `TwinDiagnostic` 에 `monthlyAverageCashIn`/`monthlyAverageCashOut` 는 있으나 월평균 순현금흐름 필드가 없다. `TwinReport.tsx` 가 그 자리에 `null` 을 하드코딩했다.

**(2)(3) 비용 구성** — 관측 지출의 분류별 집계가 계약에 없다.

`baseline.costComponents` 는 대체물이 **아니다**. `BaselineInputReader` 를 보면 그 목록은 확정 반복지출(`CONFIRMED_RECURRING`)과 승인된 재료비율 가정 둘뿐이고, 계약도 "부분 구성 목록이 전체 비용 확인을 뜻하지 않는다"(`docs/api-spec/financial-calculation.md` §4)고 명시했다. 이것으로 비중을 그리면 분모 없는 퍼센트가 된다. 스크린샷의 "반복으로 잡힌 항목 2개"가 그 목록의 전부다.

## 3. 자료는 이미 있다

`BaselineAssembler.diagnostic()` 이 이미 `input.actualCash()` 를 분석 기간으로 훑으며 `row.category()` 를 읽고 있다 — 미분류 건수를 세는 그 루프다.

```java
for (var row : input.actualCash()) {
    if (row.occurredAt().isBefore(start) || row.occurredAt().isAfter(input.asOf())) continue;
    transactions = Math.incrementExact(transactions);
    if (row.category() == null || "UNKNOWN".equals(row.category())
            || "UNCLASSIFIED".equals(row.category())) unclassified = Math.incrementExact(unclassified);
}
```

`BaselineInput.ActualCash(sourceKey, occurredAt, direction, amount, category, sourceType)` 는 `direction` 과 원 단위 양수 `amount` 를 갖는다. 같은 루프에서 `OUT` 을 카테고리별로 더하면 된다. **새 조회도, 새 테이블도 필요하지 않다.**

## 4. 분류별 집계는 월평균 유출과 같은 창을 쓴다

이 화면에는 **서로 다른 두 기간**이 이미 공존한다. 새 집계를 어느 쪽에 붙일지가 이 Spec 의 핵심 판단이다.

| 값 | 기간 | 근거 |
|---|---|---|
| `monthlyAverageCashIn` / `CashOut` | `completed` = `base-12 … base-1` 중 `dataStatus=AVAILABLE` 인 달만 (`eligibleMonthCount`) | 12개월 평균을 내려면 완결된 12칸이 필요하다 (`BaselineAssembler` 주석) |
| `transactionCount` / `unclassifiedCount` / `analysisStart..analysisEnd` | `analyzed` = `base-11 … base` (이번 달 포함) | 화면의 "분석 기간" 표시용 |

**둘 다 월평균 창을 쓴다.** 프로토타입 초기 디자인이 이 구획을 "나가는 돈 8,330,000원을 카테고리로 나눈 월평균이에요"라고 말한다. 그 문장이 성립하려면 **부분의 합이 `monthlyAverageCashOut` 이어야** 한다. 분석 기간 창을 쓰면 이번 달 부분치가 섞이고 완결되지 않은 달이 들어와 합이 어긋난다.

- `monthlyAverageNetCashFlow` → 월평균과 같은 창·같은 분모(`count`).
- `monthlyAverageCashOutByCategory[].monthlyAverage` → 같은 창에서 분류별 합계를 같은 `count` 로 나눈 **월평균**.

그래서 네 `monthlyAverage*` 가 한 화면에서 정합한다. `transactionCount`·`unclassifiedCount` 는 그대로 분석 기간 창이며, 이 둘을 분류별 집계의 분모로 쓰지 않는다.

**별도 총액 필드를 만들지 않는다.** 총액은 이미 `monthlyAverageCashOut` 이다.

### 반올림

각 분류의 월평균을 원 단위로 개별 반올림하므로 **부분의 합이 `monthlyAverageCashOut` 과 몇 원 어긋날 수 있다.** 화면은 만원 단위로 표시하므로 보이지 않는다. 분류별 값을 다시 합쳐 총액으로 쓰지 않는다.

## 5. 핵심 설계

### 5.1 월평균 순현금흐름은 합계에서 낸다

두 평균을 각각 원 단위로 반올림한 뒤 빼면 참값과 1원 어긋날 수 있다. 합계 차이를 한 번만 반올림한다.

```java
count == 0 ? null : won(BigDecimal.valueOf(sumIn - sumOut).divide(BigDecimal.valueOf(count), 24, RoundingMode.HALF_UP))
```

`count == 0` 이면 `null` 이다. **`0` 으로 대체하지 않는다** — "남는 돈이 0원"과 "계산할 완결 월이 없음"은 다른 뜻이다. 기존 두 평균과 같은 규칙이다.

### 5.2 분류 어휘는 `TransactionCategory` 정본을 쓴다

`financial.cash_flow_event.category` 컬럼 주석이 정본이고 `TransactionCategory` enum 이 그것이다 (14개). FE 는 `features/transaction-review/model.ts` 의 `categoryLabels` 로 이미 14개 전부의 한글 라벨을 갖고 있다 — **새 라벨 맵을 만들지 않는다.**

`BaselineAssembler` 의 기존 `OPERATING`/`NON_OPERATING` 상수(`RENT`·`UTILITY`·`SUBSCRIPTION`·`LOAN`·`EQUIPMENT` …)를 **재사용하지 않는다.** 그것은 `recurring_pattern.category` 의 다른 축이며, `TransactionCategory` 에는 `RENT` 가 없다 (enum 주석: "RENT 는 분류가 아니라 event_type 이다. 축을 섞으면 항상 0 인 필드가 생긴다").

> 참고로 남긴다 — 그 두 상수가 `costComponents` 분류(`BaselineAssembler:50`)에 쓰이는데 축이 맞는지 이 Spec 은 판정하지 않았다. **이번 범위에서 고치지 않는다.** 별도 확인이 필요하다.

### 5.3 미분류를 숨기지 않는다

`category` 가 `null`·`UNKNOWN`·`UNCLASSIFIED` 인 지출은 `UNKNOWN` 한 칸으로 모아 **목록에 그대로 낸다.** 다른 분류에 섞거나 목록에서 빼지 않는다.

현재 미분류 64건이라 이 칸이 가장 클 수 있다. 그것이 정확한 상태이고, `#transaction-review` 거래 분류 화면으로 유도하는 근거가 된다. 미분류를 지우고 나머지만 보여주면 **분모가 조용히 줄어** 남은 분류의 비중이 부풀려진다.

### 5.4 비중은 표시용이다

응답은 원 단위 정수 금액과 건수만 준다. 화면이 보여주는 퍼센트는 `monthlyAverage / monthlyAverageCashOut` 의 표시값이며 **어떤 판정·계산의 입력으로도 쓰지 않는다.**

목록은 **금액 내림차순**으로 내려준다. '가장 큰 지출'은 첫 원소이며 FE 가 정렬하지 않는다. 금액이 같으면 카테고리 이름 순으로 안정 정렬한다 — 순서가 흔들리면 같은 Twin 버전에서 화면이 달라진다.

프로토타입의 '가장 큰 지출'은 `매출의 20.9%` 를 곁들인다. 그 분모는 `monthlyAverageCashIn` 이다. 표시용이며 판정에 쓰지 않는다.

### 5.5 완결 월이 없으면 빈 배열이 아니라 `null`

완결 월이 없는 경우와 "나간 돈이 없다"를 화면이 구분할 수 없으면 "지출 0원"이라는 틀린 확정을 표시한다. `count == 0` 이면 `monthlyAverageCashOutByCategory` 를 `null` 로 둔다 — `monthlyAverageCashOut` 이 `null` 인 것과 같은 조건이다. 완결 월이 있고 `OUT` 만 없으면 빈 배열이다. 그때는 "나간 돈이 없음"이 관측 사실이다.

## 6. 계약 변경

`TwinDiagnostic` 에 추가한다. 기존 필드·순서·의미는 바뀌지 않는다.

| 필드 | 타입 | 의미 |
|---|---|---|
| `monthlyAverageNetCashFlow` | `integer \| null` | 원 정수. `monthlyAverageCashIn`/`CashOut` 과 **같은 완결 월 집합·같은 분모**. 완결 월이 없으면 `null` |
| `monthlyAverageCashOutByCategory` | `array \| null` | `{category, monthlyAverage, transactionCount}` 금액 내림차순. 같은 완결 월 창이라 합이 `monthlyAverageCashOut` 이다(반올림 오차 제외). `category` 는 `TransactionCategory` 14개 중 하나이며 `UNKNOWN` 을 포함한다. 완결 월이 없으면 `null` |

`monthlyAverage` 는 원 정수 양수(지출 크기), `transactionCount` 는 그 창에서 그 분류의 건수다.

## 7. 변경 파일

**financial-service**
- `twin/domain/BaselineProjection.java` — `Diagnostic` 에 2개 필드 추가, `CategoryAmount` 레코드 신설
- `twin/domain/BaselineAssembler.java` — `diagnostic()` 의 기존 루프에서 `OUT` 을 분류별 합산, 순현금 평균 산출
- `twin/application/TwinViewService.java` — `diagnostic()` 응답 map 에 2개 추가
- `twin/application/ApprovedBaselineMetadata.java` — `Diagnostic` 재조립 시 2개 전달

**gateway-api**
- `twin/TwinResponses.java` — `Diagnostic` 에 2개 필드, `CategoryAmount` 레코드
- `twin/RestTwinClient.java` — `money()` 검증에 `monthlyAverageNetCashFlow` 추가, 분류 배열 원소 검증

**frontend**
- `shared/api/schema.d.ts` — 계약 반영
- `features/twin/TwinReport.tsx` — 프로토타입 초기 디자인(막대 그래프·가장 큰 지출)으로 렌더링
- `features/twin/model.ts` — `checkedTwin` 금액 검증에 새 필드 추가

## 8. 테스트

| 대상 | 검증 |
|---|---|
| `BaselineAssemblerTest` | 완결 월 2개에서 순현금 평균 = (합계차/2), 완결 월 0개면 `null` |
| `BaselineAssemblerTest` | 분류별 **월평균**과 건수, 금액 내림차순, `null`/`UNKNOWN`/`UNCLASSIFIED` 가 `UNKNOWN` 한 칸으로 모임, 부분의 합 = `monthlyAverageCashOut` |
| `BaselineAssemblerTest` | `IN` 이 분류별 집계에 섞이지 않음 |
| `BaselineAssemblerTest` | 분류별 집계가 **월평균 창**을 따름 — 분석 기간 밖·평균 창 안의 달이 들어가고 `transactionCount` 에는 안 들어감 |
| `BaselineAssemblerTest` | 완결 월 없으면 `null`, 완결 월 있고 `OUT` 만 없으면 빈 배열 |
| `TwinGatewayTest` | 새 필드 통과, `null` 허용, 정수 아닌 금액 거절 |
| `twin.test.tsx` | 막대 그래프·가장 큰 지출·월평균 남는 돈 표시, `null` 이면 '자료 부족' 유지, 미분류 칸이 목록에 보임 |

**월평균 순현금흐름 = 표시된 두 평균의 차와 최대 1원 어긋날 수 있다**는 점을 테스트로 고정한다. 화면에서 뺄셈이 안 맞아 보일 수 있으므로 의도된 동작임을 남긴다.

## 9. 하지 않는 것

- `baseline.costComponents` 로 비중을 그리지 않는다 (§2).
- FE 에서 유입−유출 뺄셈으로 월평균 남는 돈을 만들지 않는다 (제1원칙).
- `/transactions` 목록을 FE 에서 페이지마다 받아 합산하지 않는다.
- Flyway 마이그레이션을 추가하지 않는다 (§DB 변경 여부).
- `BaselineAssembler` 의 `OPERATING`/`NON_OPERATING` 축 문제를 고치지 않는다 (§5.2).
- `#transaction-review` 화면 수정은 이 Spec 범위가 아니다. 별도 Spec 으로 잇는다.

## 10. 2026-09-22 기존 스냅샷 조회 호환 보완

481 구현을 런타임 수정 작업에 재사용했다. 기존 버전의 `forecast_snapshot`에 두 필드가 **누락**되어 있으면 `FrozenDiagnosticReader`가 같은 버전의 `input_snapshot`만 읽어 집계를 보완한다. schema 1 원본과 schema 2의 `observation` 모두 지원한다. 원장 재조회, 재예측, 가정 재승인, DB 갱신은 하지 않는다.

동결 입력의 asOf, 완료 월별 관측값/자료 상태, eligibleMonthCount, 기존 월평균 유입·유출이 저장된 결과와 일치할 때만 새 필드를 보완한다. 이미 저장된 명시적 null과 값은 유지한다. 입력 누락·잘못된 형식·기간 또는 관측 불일치는 보완하지 않고 unknown(null)으로 남긴다. 따라서 null은 계산할 완료 월 없음뿐 아니라 안전하게 복구할 동결 근거 없음도 뜻한다. 다른 모든 기존 예상·승인 금액은 보존한다.

Gateway는 순차 배포 중 구형 Financial이 두 필드를 생략해도 기존 보고서를 전달한다. 새 Financial/Gateway 배포 후 동결 근거가 충분한 기존 보고서는 새 Twin 생성이나 이력 backfill 없이 읽을 수 있다. 근거가 부족한 버전만 이후 새 분석으로 새 버전 생성이 필요하다.

검증: BaselineAssemblerTest는 반올림·완료 월 범위·UNKNOWN 포함 분류·null/0 구분과 schema 1/2 동결 입력 복원 및 근거 누락/불일치를 검증한다. TwinGatewayTest는 신규 집계 검증과 구형 Financial 응답 호환을 검증한다. 실제 DB/운영 HTTP 배포 검증은 별도다.