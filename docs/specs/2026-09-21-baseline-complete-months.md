# 기준 미래 월평균이 항상 "자료 부족" 인 문제와 미분류 집계 누락

작성일: 2026-09-21

근거 Requirement:
- FR-TWIN-008 (3개월 미만 자료에서 확정 표현 금지 — 완전한 달의 정의가 이 경계를 지탱한다)

관련 API:
- 없음 (응답 필드는 그대로다. 값만 채워진다)

관련 Event:
- 없음

이전 Spec:
- 없음

요구사항과 차이:
- 없음

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음 (기존 `financial.data_source.collection_start_at` / `collection_end_at` 을 읽기만 한다)

---

## 1. 증상 (2026-09-21 운영 실측)

`가게 분석 결과` 화면이 거래를 225건 갖고도 이렇게 표시했다.

- 월평균 들어오는 돈 / 나가는 돈 / 남는 돈 → **전부 "자료 부족"**
- 분석 기간 2025-10-01 ~ 2026-09-21, 전체 225건 · **월평균 계산 가능 0개월**
- **확인할 거래 0건** (실제로는 미분류가 대부분)
- 12개월 예상 비용 · 예상 순현금흐름 → 전부 "자료 부족"

운영 DB 실측:

```
 category   | flow_status | count      -- financial.financial_twin_cash_flow
 UNKNOWN    | OBSERVED    |   564
 FIXED_OPEX | OBSERVED    |     1
```

## 2. 원인

### ① `completeCashMonths` 가 항상 빈 리스트

`BaselineInputReader.read` 가 `BaselineInput` 의 16번째 인자에 `List.of()` 를 그대로 넘겼다.

```java
actual, scheduled, Coverage.INCOMPLETE, Coverage.INCOMPLETE, Coverage.INCOMPLETE,
List.of(),   // ← completeCashMonths
recurring.size(), ...
```

그 결과 `BaselineAssembler.actualMonth` 의 판정이 항상 `INCOMPLETE` 가 된다.

```java
input.completeCashMonths().contains(month) ? Coverage.AVAILABLE : Coverage.INCOMPLETE
```

평균의 분모 `count` 는 `Coverage.AVAILABLE` 일 때만 증가하므로 **구조적으로 항상 0** 이고,
`count == 0 ? null : 평균` 이 항상 `null` 을 반환해 화면이 "자료 부족" 을 띄운다.

계산 로직 자체는 정상이다. `BaselineAssemblerTest` 는 이 목록에 실제 값을 넣어 통과한다 —
**운영 경로만 값을 공급하지 않았다.**

### ② 미분류 집계가 실제 저장값을 놓친다

`BaselineAssembler.diagnostic` 이 `null` 과 `"UNCLASSIFIED"` 만 셌다. 저장되는 값은 `UNKNOWN` 이다.

같은 저장소의 다른 두 곳은 올바르게 센다 — 이 한 곳만 기준이 달랐다.

| 위치 | 판정 |
|---|---|
| `TransactionListReader:75` | `category='UNKNOWN' OR category IS NULL OR classification_source='UNCLASSIFIED'` |
| `AnomalyEvidenceReader:85` | `category IS NULL OR category IN ('UNKNOWN','UNCLASSIFIED') OR ...` |
| `BaselineAssembler:104` (수정 전) | `category == null \|\| "UNCLASSIFIED".equals(category)` |

## 3. 결정 — 완전한 달의 정의

사용자 결정 (2026-09-21): **수집 구간이 그 달 전체를 덮으면 완전**으로 본다.

`BaselineInput` 의 계약을 지킨다 — *"Coverage is an explicit source attestation, never row existence."*
거래가 있다는 사실로 판정하지 않고, 출처가 진술한 `collection_start_at` / `collection_end_at` 만 본다.
그래서 조용한 달은 "누락" 이 아니라 "실제로 적었다" 로 남는다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 거래가 1건이라도 있으면 그 달을 완전으로 본다 | `BaselineInput` 주석이 명시적으로 금지한다. 반쪽 달이 한 달치로 분모에 들어가 **평균이 실제보다 낮아진다.** 현금 부족 시점을 계산하는 서비스라 버는 돈이 낮게 잡히면 위험을 과장한다 |
| 사용자가 화면에서 월별로 확인한다 | 가장 정확하나 신규 화면·신규 저장 항목이 필요하다. 남은 일정에 비해 범위가 크다 |

### 세부 규칙

- **한 소스가 그 달을 통째로 덮어야 한다.** 구간을 병합(union)하지 않는다.
  반쪽씩 가진 두 소스를 합쳐 인정하는 쪽이 이론상 더 많은 달을 살리지만,
  보수적으로 빼는 것은 남은 달의 평균을 왜곡하지 않는다. 구현도 짧다.
- 현금에 영향을 주는 `BANK_ACCOUNT` 만 본다. `HELD_CARD` · `POS` 는 수집 구간이 `NULL` 이다.
- `CONNECTED` / `PARTIAL` 만 센다. `DISCONNECTED` 는 제외한다.
- **아직 끝나지 않은 이번 달은 후보에서 제외**한다.
- 평균 창은 `completed`(= `base-12` ~ `base-1`) 다. **끝난 달 12개**를 쓴다. §3-1 참조.
- `is_mock` 소스를 **제외하지 않는다.** 지금 동작을 그대로 유지한다 — §6 참조.

### 3-1. 평균을 내는 창 — `analyzed` 가 아니라 `completed`

`BaselineAssembler.diagnostic` 은 월 목록을 두 개 만든다.

| 목록 | 범위 | 성격 |
|---|---|---|
| `analyzed` | `base-11` ~ `base` (12칸) | 마지막 칸이 **진행 중인 이번 달** |
| `completed` | `base-12` ~ `base-1` (12칸) | **전부 완결된 달** |

수정 전에는 `analyzed` 를 돌면서 이번 달만 제외했다. 그러면 분모가 **최대 11개월**이다.
12개월 평균이 필요하므로 `completed` 를 쓴다 — 창을 한 달 과거로 옮기는 것이지
미완료 달을 넣는 것이 아니다. "끝난 달만 센다" 는 원칙은 그대로다.

`BaselineInputReader.completeCashMonths` 의 후보 범위도 같은 `base-12` ~ `base-1` 로 맞춘다.
맞추지 않으면 `base-12` 가 영원히 미인정이라 분모가 11에서 멈춘다.

`analyzed` 는 화면의 "분석 기간" 표시용으로 그대로 둔다 —
API 계약(`twin-public-partial.md:88`)이 두 목록을 구분해 정의한다.

> 사용자 결정 (2026-09-21): 12개월. "한 달 더 과거까지 봐야 한다."

## 4. 구현 범위

| 파일 | 변경 |
|---|---|
| `twin/infrastructure/BaselineInputReader.java` | `completeCashMonths(scope, asOf)` private 메서드 추가, `List.of()` 교체 |
| `twin/domain/BaselineAssembler.java` | 평균 창을 `completed` 로, 미분류 판정에 `UNKNOWN` 추가 |
| `twin/BaselineCompleteMonthsTest.java` | 신규 9건 |
| `twin/BaselineAssemblerTest.java` | 12개월 평균 · 당월 제외 · `UNKNOWN` 집계 3건 추가 |

새 클래스 · 테이블 · 설정 항목 · 환경변수를 만들지 않는다.

매장 범위 조회는 저장소가 이미 쓰는 관용구
`store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)` 를 그대로 쓴다
(`FinancialContextReader:54` 등 5곳). `(:storeId IS NULL OR store_id = :storeId)` 로 쓰면
사업자 공용 범위에서 드라이버가 타입 없는 null 을 보내
`BadSqlGrammarException` 으로 **Twin 생성 경로 전체가 깨진다** (2026-09-21 구현 중 실측, 29건 실패).

## 5. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | financial-service 만 |
| 무영향 | Gateway / Auth / Simulation / AI / Notification |
| API 계약 · DB Schema · Kafka Topic · 환경변수 · 인프라 | 변경 없음 |
| 화면 | 월평균 3종, 비용 집계, `eligibleMonthCount`, "확인할 거래 N건" |
| 승인 경로 | `ApprovedBaselineProjector:79` 가 `input.completeCashMonths()` 를 전달하므로 같이 채워진다 |

**고치면 화면 숫자가 처음으로 나타난다.** "자료 부족" 이던 자리에 금액이 찍히고,
"확인할 거래 0건" 이 실제 미분류 건수로 바뀐다. 사용자에게는 새 변화로 보인다.

### 5-1. 운영 실데이터 기준값 (2026-09-21, business 2)

배포 후 화면이 이 값과 맞아야 한다. 운영 DB 에서 직접 계산했다.

| 항목 | 수정 전 | 수정 후 기대값 |
|---|---|---|
| 월평균 계산 가능 | 0개월 | **12개월** (2025-09 ~ 2026-08) |
| 월평균 들어오는 돈 | 자료 부족 | **38,202,967원** |
| 월평균 나가는 돈 | 자료 부족 | **37,470,467원** |
| 월평균 남는 돈 | 자료 부족 | **732,500원** |
| 확인할 거래 | 0건 | **225건** |

## 6. 남는 문제 (이 Spec 범위 밖)

1. **MOCK 소스가 실계좌와 섞여 있다.** 운영 business 2 에 `is_mock=true` 인 `CONNECTED`
   은행 소스가 실계좌 2개와 공존한다. 시연 데이터와 실제 데이터가 한 사업장에서 합산된다.
   `is_mock` 을 평균에서 제외해야 하는지 판단 근거를 찾지 못해 **이번에는 건드리지 않았다.**
2. **`classification_rule` 이 전체 0건.** 사용자 규칙이라 신규 계정에는 없는 것이 정상이며,
   그래서 초기 동기화의 "거래 분류하기" 단계가 즉시 끝난다. 버그가 아니다.
   다만 규칙을 만들 진입점이 사용자에게 충분히 보이는지는 별도 확인이 필요하다.
3. **개별 거래 자동 분류가 없다.** AI 분류(`RecurringCandidateAiClassification`, AI-I06)는
   **반복 거래 후보**를 보강하는 것이지 거래 225건을 하나씩 분류하지 않는다.
   이 Spec 은 그 범위를 바꾸지 않는다.
