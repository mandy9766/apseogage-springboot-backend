# 반복 후보 저장과 확인 API

작성일: 2026-09-10

- Jira: [S15P21A308-237](https://ssafy.atlassian.net/browse/S15P21A308-237) (`BE-012`) · Sprint 3
- 근거 Requirement: FR-NORM-003, FR-NORM-004, FR-NORM-005, FR-NORM-006, FR-NORM-007, FR-NORM-008, FR-NORM-009, FR-NORM-011, FR-NORM-013 / BR-004, BR-013, BR-022, BR-043
- 관련 API: [REC-01](../api-spec/endpoints/rec.md) · [REC-02](../api-spec/endpoints/rec.md) · [REC-03](../api-spec/endpoints/rec.md)
- 관련 Event: 없음
- 이전 Spec: [2026-09-09-recurring-detection-and-classification.md](2026-09-09-recurring-detection-and-classification.md) (머지·동결)
- 요구사항과 차이: 없음
- API 변경 여부: **있음.** 공개 계약 `REC-01` 응답에 `confirmedCategory` · `confirmedAmount` · `label` 3필드를 더한다(필수 X). Gateway↔Financial 내부 계약 3건을 [`internal/financial.md`](../api-spec/internal/financial.md) 에 새로 등록한다. §API 영향
- Event Contract 변경 여부: 없음

## 목표

이전 Spec 이 만든 **탐지·분류 산출물을 저장하고**, 사용자가 `REC-01~03` 으로 **확인·수정·제외**할 수 있게 한다.

이전 Spec 은 `AI-001`(탐지·분류)과 `BE-012`(확인 API)를 한 문서로 다뤘고 `AI-001` 만 구현한 채 머지됐다. 그 Spec 은 동결됐으므로([SDD 가이드](../SDD%20가이드.md) §11) 남은 `BE-012` 를 이 Spec 이 이어받는다.

## 구현 범위

**① 저장 계층** — 완료. §구현 검증 기록

- `V2` 마이그레이션 (분류 컬럼 10개)
- `RecurringPatternEntity` · `RecurringPatternEventEntity` 와 Repository
- `CandidateReview` — 1 층 금액 사실과 2 층 분류 사유를 합쳐 단일 `reviewReason` 산출

**② `V3` 마이그레이션** — 완료. 계약이 요구하는데 저장할 곳이 없던 6개 컬럼과 멱등성 저장소 2개. §DB 영향 · §구현 검증 기록 3

  판단이 필요했던 세 항목은 2026-09-10 리뷰로 확정했다. §결정 기록

**②-1 `REC-01` 응답 계약 보완** — `REC-02` 로 고친 값이 재조회에 보이도록 `confirmedCategory` · `confirmedAmount` · `label` 을 더한다. §API 영향

**②-2 다음 발생일 계산 공유** — `RecurringDetector` 의 `nextExpectedOn` 을 순수 타입으로 추출해 탐지 시점과 조회 시점이 **같은 함수**를 쓴다. 규칙은 바꾸지 않는다. §DB 영향

**③ `REC-01` 후보 목록 조회** — 완료. §구현 검증 기록 6

- 상태 필터 · 페이지네이션
- **전체 정렬 후 페이지 분할** 5단계 (`FR-NORM-013`)
- `classificationSource` 를 저장값에서 파생 (`FR-NORM-008`, `BR-004`)

**④ `REC-02` 단건 확인·수정·제외** (`FR-NORM-006`) — 완료. §구현 검증 기록 7

- 추정값을 덮지 않고 확정값을 따로 쓴다
- 이미 처리한 후보 재요청은 `409`. 동시 요청은 행 잠금으로 막는다

**⑤ `REC-03` 일괄 확정** (`FR-NORM-006`) — 완료. §구현 검증 기록 8

- `Idempotency-Key` durable 저장 (`BR-022`). 재요청은 저장된 당시 결과
- 부분 실패를 `failures` 로 반환. 성공한 확정은 되돌리지 않는다

## 제외 범위

- **`TX-02`·`TX-03`·`TX-04`** — 거래 분류 변경·규칙 목록·되돌리기(`FR-NORM-010`). 같은 `BE-012` 티켓이지만 별도 브랜치로 뗀다. `classification_rule` 은 현재 컬럼으로 충분하다는 것이 이전 Spec §DB 영향에서 확인됐다
- **반복비 / 일회성 구분** — `BR-029`·`FR-NORM-012`. `TWIN-01` 기준선과 맞물리므로 함께 정해야 한다
- **주기 보정 저장** — `REC-02` 의 `frequency` 는 선택 입력이고 응답에 없다. 받아서 버리지 않도록 **이번에는 받지 않는다.** §예외 상황
- **AI 카테고리 추정** — `AI-007` (`classificationSource = AI_INTERPRETED`)
- **화면** — `FE-006`
- **Twin 생성·재생성** — `TWIN-01`. 이 Spec 은 `twinRebuildRequired` 상태 표시까지만 만든다
- Jira 상태 변경 · 푸시 · MR 생성

## 핵심 설계

### 1. 저장 계층은 `pattern/infrastructure` 에 둔다

저장소의 다른 `@Entity` 6개는 모두 `{기능}/domain/` 에 있다. 그 클래스들은 **그 자체가 도메인 모델**이기 때문이다 — `SimulationRun` 말고 실행을 표현하는 다른 타입이 없다.

여기는 다르다. 반복 후보의 도메인 모델은 이미 있다 — `DetectedCandidate`(1 층) · `CategoryJudgement`(2 층) · `CandidateReview`(합성). 전부 `record` 이고 순수하다. Entity 는 그 모델을 **행 모양으로 옮긴 두 번째 표현**이지 세 번째 도메인 모델이 아니다.

기술적으로도 `domain/` 에 둘 수 없다. `record` 는 `@Entity` 가 될 수 없고, `pattern.domain` 은 결정론을 위해 프레임워크를 들이지 않는 계층이다. Simulation 이 같은 판단을 규칙으로 적어 두었다 — *"@Entity 를 붙이는 순간 도메인 모델이 테이블 구조에 묶인다"*. 그쪽은 순수 계층(`engine.domain`)과 저장 계층(`run.domain`)이 **기능으로** 갈리지만, 여기서는 `pattern/README.md` 가 두 테이블을 이 기능 소유로 못박았으므로 기능을 쪼개지 않고 레이어로 나눈다.

같은 규칙을 ArchUnit 이 강제한다 — `pattern.domain` 은 시계도 JPA 도 읽지 않는다.

### 2. `reviewReason` 은 하나만 저장하고 우선순위를 고정한다

컬럼은 하나인데 사유는 동시에 해당한다 — 미분류인데 금액도 섞인 후보, 급여 후보인데 신뢰도도 낮은 경우가 흔하다. 순위는 **사용자가 답할 수 있는 질문이 구체적인 순서**다.

| 순위 | 사유 | 사용자가 받는 질문 |
| --- | --- | --- |
| 1 | `PAYEE_COUNT_UNCERTAIN` | "직원이 6명 맞나요" — 바로 답한다 |
| 2 | `MIXED_AMOUNTS` | "금액이 섞인 것 같습니다" — 근거 거래를 보면 확인된다 |
| 3 | `UNCLASSIFIED` | "분류를 못 했습니다" — 선택지를 줘야 답한다 |
| 4 | `LOW_CONFIDENCE` | "신뢰도가 낮습니다" — 할 일이 가장 모호하다 |

순위를 `ReviewReason` 선언 순서에 기대지 않고 따로 적는다. enum 에 값을 더하거나 순서를 바꾸면 우선순위가 조용히 달라진다. 테스트가 **두 집합이 같은지** 검사해 새 값을 순위표에 넣는 것을 잊지 못하게 한다.

이전 Spec 3 차 리뷰가 *"`amountsLookMixed()` 를 최종 `needsReview` 로 합성하라"* 고 이 단계로 넘긴 항목이 여기서 닫힌다. 1 층이 발견한 금액 사실이 화면까지 도달한다.

### 3. `REC-01` 정렬은 DB 가 한다 — 필터 → 정렬 → 페이지

계약이 정한 5단계를 **애플리케이션에서 하면 안 된다.** 페이지를 먼저 자르고 그 안에서 정렬하면 확인해야 할 후보가 뒤 페이지에 남아 `FR-NORM-013` 의 *"우선 노출"* 이 지켜지지 않는다.

```sql
ORDER BY p.needs_review DESC,
         (COALESCE(p.suggested_category, 'UNCLASSIFIED') = 'UNCLASSIFIED') DESC,
         p.category_confidence ASC NULLS FIRST,
         p.confidence         DESC NULLS LAST,
         p.public_id          ASC
```

- `COALESCE` 를 쓰는 이유는 `V1` 시절 행의 `suggested_category` 가 `NULL` 이기 때문이다. `NULL = 'UNCLASSIFIED'` 는 `NULL` 이라 정렬 위치가 암묵적으로 정해진다. `V2` backfill 이 그 행을 `needs_review = true` · `review_reason = 'UNCLASSIFIED'` 로 만들었으므로 **미분류로 취급하는 것이 일관**되고, 그것을 식에 드러낸다
- `confidence DESC NULLS LAST` — PostgreSQL 의 `DESC` 기본값은 `NULLS FIRST` 다. 그대로 두면 탐지 신뢰도가 없는 행이 맨 위로 온다
- 5 번은 결정론이다. 앞 네 기준이 같은 후보들의 순서가 흔들리면 페이지 경계의 후보가 어느 페이지에도 안 나오거나 두 번 나온다. 계약이 `candidateId` 를 지정했으므로 내부 PK 가 아니라 `public_id` 로 정렬한다

인덱스는 `(business_id, store_id, pattern_status)` 필터용만 둔다. 정렬식에 표현식이 섞여 있어 전체를 덮는 인덱스를 만들 수 없고, 사업장당 후보가 수십 건 규모라 정렬 비용이 문제되지 않는다. 규모가 달라지면 그때 다시 본다.

### 4. 추정값과 확정값을 같은 컬럼에 쓰지 않는다

`V2` 가 `category` 를 `suggested_category` / `confirmed_category` 로 나눈 원칙을 금액에도 그대로 적용한다.

```text
confirmed_category IS NOT NULL  ->  classificationSource = USER_INPUT
그 외                            ->  category_source
```

`confirmed_amount` 도 같다. `average_amount` 를 덮으면 *"탐지는 74만원이라 했는데 사용자가 74만 3200원으로 고쳤다"* 는 이력이 사라지고 `FR-NORM-010` 되돌리기의 원본이 없어진다.

`REC-02` 응답의 `amount` 는 `COALESCE(confirmed_amount, average_amount)` 다. 파생은 Entity 의 `effectiveCategory()` · `effectiveSource()` 와 같은 자리에 둔다.

**저장만 하고 끝나지 않는다 — 수정 → 재조회 → Twin 까지 같은 값을 봐야 한다.** `REC-01` 은 `confirmedCategory` · `confirmedAmount` · `label` 을 그대로 내리고 `suggestedCategory` · `averageAmount` 는 탐지값을 유지한다(되돌리기 원본). `TWIN-01` 이 `recurring_pattern` 을 읽어 `financial_twin_pattern` 을 만들 때도 **확정값 우선**이어야 한다 — 그러지 않으면 화면은 74만 3200원인데 Twin 은 74만원으로 계산한다. `TWIN-01` 은 이 Spec 범위가 아니므로 담당에게 의존성으로 전달한다 (`twin.md` 316행의 `label` · `category` · `amount` 가 그 자리다).

### 5. `REC-02` 상태 전이

```text
DETECTED ──> CONFIRMED   제시된 내용 그대로
         ──> MODIFIED    분류·금액·명칭 중 하나 이상을 고쳐서
         ──> EXCLUDED    반복이 아니라고 판단

CONFIRMED / MODIFIED / EXCLUDED ──> 409 CANDIDATE_ALREADY_PROCESSED
```

`DETECTED` 가 아닌 후보에 다시 `PATCH` 하면 `409` 다. 재확정을 허용하면 "사용자가 이미 답한 질문"과 "아직 답하지 않은 질문"의 구분이 사라지고, `TWIN-01` 의 `UNCONFIRMED_CANDIDATES_EXIST` 판정 근거가 흔들린다.

**과거 거래는 지우지 않는다.** `EXCLUDED` 는 반복 기준선에서 빼는 표시이지 삭제가 아니다 (`BR-029`).

### 6. `REC-03` 멱등성 — 키와 후보별 결과를 같은 트랜잭션에 저장한다

**키를 durable 하게 저장한다.** Redis 에만 두면 소실 시 같은 일괄 확정이 두 번 적용된다 (`BR-022`). 키는 `(business_id, store_id, idempotency_key)` 로 범위를 묶고 요청 본문 해시를 함께 둔다.

**결과는 후보별 행으로 남긴다 (ⓒ, 2026-09-10 확정).** 세 안을 비교한 근거는 아래에 남긴다. 판단 기준은 *"첫 요청의 결과를 현재 DB 상태에서 항상 같게 재구성할 수 있는가"* 였다.

| 안 | 저장 | 재요청 응답 |
| --- | --- | --- |
| ⓐ 키만 | `idempotency_key` · `request_hash` | 현재 상태에서 재구성 |
| ⓑ 응답 본문 | ⓐ + `response_body JSONB` | 저장된 본문 그대로 |
| ⓒ 후보별 결과 | ⓐ + `bulk_confirm_item(후보, 성공·실패, 사유)` | 행에서 조립 |

**ⓐ 는 재구성이 깨진다.** 확인한 반례:

```text
후보 A  DETECTED  → 이 호출로 CONFIRMED   (성공)
후보 B  이미 CONFIRMED → 실패 처리          (실패)

지금 둘 다 pattern_status = CONFIRMED 다. 성공과 실패를 구분할 수 없다.
```

`updated_at` 비교로 우회해도 그 뒤 `REC-02` 가 한 번 오면 어긋난다. Simulation 의 `job_idempotency_key` 가 ⓐ 로 충분했던 것은 되살릴 자원(Job 행)이 있었기 때문이고, `REC-03` 은 즉시 처리라 가리킬 자원이 없다.

**ⓒ 를 고른 이유.** 재구성 문제가 없으면서 응답을 통째로 박제하지 않는다. 표현이 바뀌어도 저장된 사실은 그대로이고, *"이 일괄 확정에서 어느 후보가 왜 실패했는가"* 를 조회할 수 있어 감사에도 쓰인다. ⓑ 는 응답 형식을 바꾸면 옛 요청이 옛 형식을 반환한다.

**트랜잭션 경계.** 후보의 `pattern_status` 변경과 `recurring_bulk_confirm` · `_item` 저장을 **한 트랜잭션**에서 한다. 둘이 갈리면 "확정은 됐는데 재요청이 실패로 답하는" 상태가 생긴다.

**재요청 처리.** 같은 키 · 같은 해시 → 저장된 `_item` 행으로 응답을 조립해 **당시 결과**를 돌려준다. 현재 `pattern_status` 로 다시 판단하지 않는다. 같은 키 · 다른 해시 → `409 IDEMPOTENCY_KEY_REUSED` (`common.md` §8.4 기존 코드). 저장된 결과를 주지 않는다.

### 7. 경로는 `/internal` 이고 범위는 헤더가 정본이다

`rec.md` 의 공개 경로는 **Gateway 가 받는 경로**다. Financial 은 그 아래에 있다.

```text
공개  GET /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates
        ↓ Gateway 가 인증·Ownership 판정
내부  GET /internal/stores/{storeId}/recurring-candidates   + InternalContext 헤더
```

`businessId` 를 경로에 두지 않는다 — **범위는 헤더가 정본**이다 (`OQ-013`). 경로에 두면 출처가 둘이 되고, 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다. `DiagnosticsSummaryController` 가 이미 이 형태다.

`storeId` 는 경로에 있으므로 `InternalContext.matchesStore()` 로 헤더와 대조하고, 다르면 `403` 이 아니라 **`404`** 다. 존재 여부를 알려주지 않는다.

## API 영향

### 공개 계약 — `REC-01` 응답 3필드 추가

`REC-02` 는 `category` · `amount` · `label` 을 받는데 **`REC-01` 에는 그 값을 돌려주는 필드가 없었다.** `suggestedCategory` 는 *"시스템 추정 분류"* 이고 `averageAmount` 는 탐지 평균이다. 저장만 하고 재조회에서 예전 값을 보여주면 사용자에게는 수정이 안 된 것처럼 보인다 — 2026-09-10 리뷰 지적.

| 추가 필드 | 타입 | 필수 | 무엇 |
| --- | --- | --- | --- |
| `confirmedCategory` | `String(ENUM)` | X | 사용자 확정 분류. 없으면 `null` |
| `confirmedAmount` | `number` | X | 사용자 확정 금액(원). 없으면 `null` |
| `label` | `String` | X | 사용자 지정 명칭 |

`suggestedCategory` · `averageAmount` 의 의미는 바꾸지 않는다 — 탐지값 그대로 남아 되돌리기 원본이 된다 (`FR-NORM-010`). `classificationSource = USER_INPUT` 이 확정 여부를 알린다 (`FR-NORM-008`). 셋 다 필수 X 라 기존 소비자를 깨지 않는다.

`rec.md` 는 이 Spec 과 같은 변경에서 고쳤다. `REC-02` · `REC-03` 은 변경 없음.

### 내부 계약 — 3건 추가

`docs/api-spec/internal/financial.md` 는 Gateway·Simulation 이 Financial 을 호출하는 계약의 정본이다. 현재 `FIN-I01`~`FIN-I03` 이 등록돼 있고 `REC` 의 내부 경로는 없다. Gateway 가 라우팅할 대상이므로 **등록하지 않으면 계약이 없는 엔드포인트**가 된다.

| 신규 ID | 공개 계약 | 내부 경로 |
| --- | --- | --- |
| `FIN-I05` | `REC-01` | `GET /internal/stores/{storeId}/recurring-candidates` |
| `FIN-I06` | `REC-02` | `PATCH /internal/stores/{storeId}/recurring-candidates/{candidateId}` |
| `FIN-I07` | `REC-03` | `POST /internal/stores/{storeId}/recurring-candidates/bulk-confirm` |

`FIN-I03` 의 형식을 그대로 따른다 — 항목표 · Request · **공개 계약과의 대응** 표 · Response · 오류 · 검증 항목. 셋 다 2026-09-10 등록했다.

> **번호를 한 칸씩 밀었다.** 처음에 `FIN-I04~I06` 으로 잡았는데 Develop 머지에서 `FIN-I04` 가 이미 `AI-14`(Twin 기준 버전 조회, `S15P21A308-391`)에 쓰이고 있었다. 번호가 비었는지 확인할 때 **내 브랜치만 보고 `origin/Develop` 을 보지 않은 것**이 원인이다. 공용 ID 는 원격 기준으로 확인한다.

이 문서의 제공자 표기는 Financial Service 이고 `REC` 는 이 작업 범위이므로 추가 자체는 소유 범위 안이지만, **문서 머리말의 담당 표기가 다른 사람**이라 등록 시점에 알린다.

### ErrorCode 2개 추가

계약이 요구하는데 없다.

| 코드 | HTTP | 계약 |
| --- | --- | --- |
| `CANDIDATE_NOT_FOUND` | 404 | `REC-02` |
| `CANDIDATE_ALREADY_PROCESSED` | 409 | `REC-02` |

계약의 `BUSINESS_NOT_FOUND`(`REC-01` 404)는 Financial 에 만들지 않는다. 사업장 판정은 Gateway 가 하고 Financial 에는 이미 판정된 `InternalContext` 만 도착한다. 헤더가 없으면 `401`, 매장이 어긋나면 `RESOURCE_NOT_FOUND` 다 — 기존 `InternalContextResolver` 규약 그대로다.

## DB 영향

**`V3` 마이그레이션 — 작성 완료 (2026-09-10, `V3__recurring_pattern_review_storage.sql`).**

처음에는 *"스키마 소유 담당 회신 후 작성"* 으로 적었는데 틀린 절차였다. `financial` 스키마의 소유는 **Financial Service** 이고(`schema-ownership.md`), `recurring_pattern` · `recurring_pattern_event` 는 이 기능이 담당하며(`pattern/README.md`), `BE-012` 구현과 `REC` 계약 책임이 같은 사람이다. 승인받을 대상이 없다. `V2` 때의 회신은 컬럼을 *처음 설계할 때* 판단 3건을 물은 것이었고 그것을 절차로 일반화한 것이 오판이었다. 타 담당에게는 **공유**한다 — `TWIN-01` 의 확정값 우선 읽기 의존성, `FR-TWIN-008` 해석, `FIN-I05~I07` 등록. 결정을 기다리지 않는다.

### 왜 또 필요한가

`V2` 의 컬럼 안(2026-09-09 확정)은 **분류 관련 필드만** 대조했다. `REC-01` 응답 전체와 `REC-02` 요청 본문을 다시 대조하니 저장할 곳이 없는 필드가 남아 있다. 확정본의 누락이므로 보완이 필요하다.

| 계약 필드 | 계약 위치 | 현재 |
| --- | --- | --- |
| `amountVariance` | `REC-01` 응답 | 컬럼 없음 |
| `expectedNextAt` | `REC-01` 응답 | 파생 입력 없음 |
| `payeeCount` · `note` | `REC-01` 응답 | 컬럼 없음 |
| `alternativeCategories` | `REC-01` 응답 (필수) | 컬럼 없음 |
| `label` | `REC-02` 요청·응답 | 컬럼 없음 |
| `amount` 보정 | `REC-02` 요청 | 컬럼 없음 |
| `Idempotency-Key` | `REC-03` 헤더 (필수) | 저장소 없음 |

`label` 과 `amount` 보정이 가장 급하다. **없으면 사용자 수정이 `200` 을 받고 사라진다.**

**`V3` 는 계약이 막는 것이 아니라 우리가 고른 완성도다.** 위 7개 중 `amountVariance` · `expectedNextAt` · `payeeCount` 는 계약상 **필수 X** 이고 `alternativeCategories` 는 필수지만 빈 배열이 허용된다. 즉 optional 필드를 `null` 로, `alternativeCategories` 를 `[]` 로 내리면 **`V3` 없이도 계약을 충족하는 응답을 만들 수 있다.**

그렇게 하지 않는 이유는 `BE-012` 의 범위를 **탐지 결과와 사용자 수정값을 충분히 보존하는 방향**으로 잡았기 때문이다. `label` 과 `confirmed_amount` 는 그 방향에서 선택이 아니지만, 나머지는 선택이다. `V3` 합의가 길어지면 **범위를 줄여 먼저 내보내는 선택지가 남아 있다** — 그 판단은 팀이 한다.

### `financial.recurring_pattern` 추가 컬럼 6개

| 컬럼 | 타입 | NULL | 무엇 |
| --- | --- | --- | --- |
| `amount_variance` | `BIGINT` | O | 금액의 표본표준편차. `MIXED_AMOUNTS` 판정의 근거 숫자 |
| `last_occurred_on` | `DATE` | O | 마지막 관찰일. `WEEKLY` 의 `expectedNextAt` 계산 시작점 |
| `payee_count` | `INT` | O | 급여성 반복 수취인 수 (`FR-NORM-007`). **직원 수가 아니다** |
| `alternative_categories` | `VARCHAR(50)[]` | O | 규칙이 걸렸으나 채택하지 않은 분류. §결정 기록 1 |
| `label` | `VARCHAR(100)` | O | 사용자 지정 명칭 |
| `confirmed_amount` | `BIGINT` | O | 사용자 확정 금액. `average_amount` 를 덮지 않는다 |

CHECK 3개

```sql
amount_variance  IS NULL OR amount_variance  >= 0
payee_count      IS NULL OR payee_count      >= 2   -- PayeeCluster.MINIMUM_PAYEES
confirmed_amount IS NULL OR confirmed_amount >= 0
```

**`payee_count` 의 `NULL` 은 "급여가 없다" 가 아니다.** *"여러 수취인 묶음으로 산출되지 않았다"* 다. 수취인이 한 명인 가게의 급여는 `PAYROLL` 로 분류될 수 있지만 `payee_count` 는 `NULL` 이다 — `PayeeCluster.MINIMUM_PAYEES = 2` 라 묶음이 아니기 때문이다. 화면은 `NULL` 을 "수취인 수를 제시하지 않음" 으로만 읽는다. SQL `CHECK` 는 `NULL` 을 통과하므로 *"값이 있으면 2 이상"* 이 그대로 표현된다.

**`median_gap_days` 는 넣지 않는다.** 처음 안에는 있었으나 `expectedNextAt` 규칙을 머지된 코드로 통일하면서 소비자가 없어졌다 — `WEEKLY` 는 7일 고정이다. 아래 §`expectedNextAt`.

**왜 전부 `NULL` 허용인가.** 탐지가 만드는 새 행은 앞 3개를 항상 채우므로 `NOT NULL` 로 두고 싶지만, `V1` 시절 행에는 채울 근거가 없다. `last_occurred_on` 은 근거 거래의 `MAX(occurred_at)` 로 backfill 할 수 있으나 **근거 거래가 0건인 행**이 실제로 있다(`V2` 테스트 픽스처 2번). 없는 날짜를 지어내지 않는다 (`BR-013`). Entity 가 새 행에서 채우는 것을 테스트가 잠근다.

`amount_variance` · `last_occurred_on` 은 이미 `DetectedCandidate` 가 계산해 놓고 **버리고 있는 값**이다. 새 계산이 아니다.

**`first_occurred_on` 은 넣지 않는다.** `REC-01` 응답 필드에 관찰 시작일에 대응하는 것이 없고, `FR-TWIN-008` 의 "3개월" 은 매장 전체 수집 기간으로 확정했다 (§결정 기록 3). `PayeeClusterer` 가 쓰지만 탐지 시점 메모리에서만 쓴다 (`CLAUDE.md` §8).

### `expectedNextAt` — 저장하지 않고, 탐지와 같은 규칙으로 조회 시 계산한다

저장하면 재탐지 전까지 과거 날짜가 그대로 남는다. 조회 시 기준일로부터 계산한다.

**규칙은 머지된 `RecurringDetector.nextExpectedOn` 그대로다.** 처음 안은 `WEEKLY` 를 중앙값 간격으로, `BUSINESS_DAY` 를 `null` 로 하자는 것이었는데 **두 가지 이유로 철회했다.** 첫째, 그 규칙은 `AI-001` 리뷰 3회를 거쳐 머지된 코드·테스트와 충돌한다 — 같은 후보의 다음 발생일이 탐지 시점과 조회 시점에 달라진다. 둘째, `BUSINESS_DAY` 를 `null` 로 내리면 그 날짜를 쓰는 쪽(Twin 투영)이 **해당 지출을 계산에서 누락**할 수 있다. 날짜를 모른다고 지출이 없어지는 것이 아니다.

| 주기 | 규칙 | 코드 |
| --- | --- | --- |
| `MONTHLY` | 기준일 이후 처음 오는 `expected_day`. 그 달에 없는 날짜(31일 → 2월)면 말일 | `nextMonthlyOn` |
| `WEEKLY` | `last_occurred_on + 7 × k`, 기준일을 넘는 가장 작은 `k ≥ 1` | `nextByStep(…, 7)` |
| `BUSINESS_DAY` | 기준일 다음 평일. **주말만 건너뛴다** — 공휴일·휴업일은 모른다는 사실을 값의 의미로 남긴다 | `nextBusinessDay` |

**추가 규칙 두 개** — 조회 시점에만 생기는 조건이다.

- `ends_at` 이 있고 계산된 날짜가 그 뒤면 **`null`**. 종료된 반복의 다음 발생일을 만들지 않는다
- `WEEKLY` 인데 `last_occurred_on` 이 `NULL`(`V1` 시절 행)이면 **`null`**. 시작점이 없다. `MONTHLY` · `BUSINESS_DAY` 는 `last_occurred_on` 없이 계산된다

**같은 함수를 쓴다.** `RecurringDetector` 의 세 private 메서드를 `pattern.domain` 의 순수 타입(예: `NextOccurrence`)으로 추출하고, 탐지(`DetectedCandidate.nextExpectedOn`)와 조회(`REC-01` 응답)가 둘 다 그것을 호출한다. **규칙은 바꾸지 않으므로 `RecurringDetectorTest` 의 기존 단언은 그대로 통과해야 한다.** 그것이 추출이 순수 리팩터링이라는 증거다.

기준일은 `Clock` 빈에서 받는다. **도메인이 아니라 application 계층에서 읽는다** (`FR-NORM-004`). 같은 기준일이면 탐지 시점 값과 조회 시점 값이 같다 — 테스트가 그것을 잠근다.

### `note` 도 파생한다

`REC-01` 의 `note`(사용자 확인 요청 문구)는 `payee_count` 와 `review_reason` 이 있으면 만들 수 있다. 문구를 저장하면 표현을 고칠 때 기존 행이 옛 문구를 유지한다.

### `reflectedTwinVersionNo` 도 파생한다

`financial_twin_pattern.source_recurring_pattern_id` → `financial_twin_version.version_no` 조인이다. 컬럼을 더하지 않는다.

### 멱등성 저장소

공통 부분은 확정이다. Redis 에 두지 않는다 — `BR-022` 는 Redis 소실이 영속 업무 데이터 소실로 이어지면 안 된다고 정하고, 키가 사라지면 같은 일괄 확정이 두 번 적용된다.

```sql
CREATE TABLE financial.recurring_bulk_confirm (
  recurring_bulk_confirm_id BIGINT       GENERATED BY DEFAULT AS IDENTITY,
  business_id               BIGINT       NOT NULL,
  store_id                  BIGINT       NOT NULL,
  idempotency_key           VARCHAR(255) NOT NULL,
  request_hash              VARCHAR(64)  NOT NULL,
  created_at                TIMESTAMPTZ  NOT NULL,
  CONSTRAINT recurring_bulk_confirm_pk PRIMARY KEY (recurring_bulk_confirm_id),
  CONSTRAINT recurring_bulk_confirm_uq UNIQUE (business_id, store_id, idempotency_key)
);
```

**결과는 후보별 행으로 남긴다** (ⓒ — §핵심 설계 6 · §결정 기록 2). 후보 상태 변경과 같은 트랜잭션에서 쓴다.

```sql
CREATE TABLE financial.recurring_bulk_confirm_item (
  recurring_bulk_confirm_item_id BIGINT      GENERATED BY DEFAULT AS IDENTITY,
  recurring_bulk_confirm_id      BIGINT      NOT NULL,
  candidate_public_id            VARCHAR(40)  NOT NULL,
  succeeded                      BOOLEAN     NOT NULL,
  failure_reason                 VARCHAR(200) NULL,
  CONSTRAINT recurring_bulk_confirm_item_pk PRIMARY KEY (recurring_bulk_confirm_item_id),
  CONSTRAINT recurring_bulk_confirm_item_uq
    UNIQUE (recurring_bulk_confirm_id, candidate_public_id),
  CONSTRAINT recurring_bulk_confirm_item_pair_ck
    CHECK (succeeded = (failure_reason IS NULL)),
  CONSTRAINT recurring_bulk_confirm_item_confirm_fk
    FOREIGN KEY (recurring_bulk_confirm_id)
    REFERENCES financial.recurring_bulk_confirm (recurring_bulk_confirm_id) ON DELETE CASCADE
);
```

후보를 내부 PK 가 아니라 `public_id` 로 가리킨다 — 존재하지 않는 후보도 실패로 남겨야 하기 때문이다. 처음에는 FK 를 걸었다가 `REC-03` 구현 중에 고쳤다 (§결정 기록 9).

`succeeded` 와 `failure_reason` 의 짝 규칙은 `needs_review` / `review_reason` 과 같은 이유다 — 한쪽만 있는 행을 DB 가 막는다.

### 손대지 않는 것

- `financial.classification_rule` — `TX-02~04` 는 제외 범위이고 현재 컬럼으로 충분하다는 것이 이전 Spec 에서 확인됐다
- `financial.recurring_pattern_event` — 변경 없음
- **`docs/ERD.sql` 과 요구사항 9장 621행** — `financial` 스키마·요구사항 정본 소유 범위다. `V2` 의 10개 컬럼도 아직 반영되지 않았고 `V3` 의 7개가 더해진다. **반영 주체를 정해야 한다**

## 결정 기록

2026-09-10 리뷰로 확정했다. 근거를 남겨 나중에 "왜 이렇게 했나" 를 이 문서에서 답할 수 있게 한다.

### 1. `alternative_categories` — `VARCHAR(50)[]`

계약 예시가 `["RENT","UTILITY"]` 이고 `CategoryJudgement.alternatives` 가 `List<RecurringCategory>` 라 저장할 것이 enum 이름뿐이다. `FE-006`(확인 화면) 은 점수를 표시하지 않는다 — 화면 담당이 이 Spec 담당과 같아 여기서 정한다.

`{category, confidence}` 까지 저장할 요구가 생기면 그때 `JSONB` 로 바꾼다. `JSONB` 선례(`classification_evidence` · `event_metadata`)는 구조가 가변이라 그런 것이고 여기는 아니다. 배열 매핑 방식은 구현 시점에 확인한다.

### 2. `REC-03` 결과 저장 — ⓒ 후보별 결과 행

§핵심 설계 6. ⓐ(키만)는 현재 상태에서 성공·실패를 복원할 수 없다는 반례가 있고, ⓑ(응답 박제)는 응답 형식 변경에 취약하다. 후보 상태 변경과 결과 저장은 같은 트랜잭션, 재요청은 저장된 결과로 답한다.

### 3. `FR-TWIN-008` 의 "데이터 3개월" — 매장 전체 수집 기간

`REC-01` 구현 규칙의 *"데이터 3개월 미만이면 확정 표현을 쓰지 않는다"* 는 **해당 매장의 전체 수집 기간** 기준이다. `financial_twin_version.data_coverage_days` 가 그 값이므로 컬럼을 더하지 않는다. `first_occurred_on` 은 이 해석에서 필요 없다.

**전체 데이터가 충분해도 관측 횟수가 적은 개별 후보는 별도로 불확실하다.** 그것은 이미 `detectionConfidence` 가 표현한다 — `RecurringDetector.confidence(consistency, occurrences)` 가 발생 횟수를 입력으로 받아 3회 관측과 8회 관측을 다른 값으로 낸다. 화면은 `detectionConfidence` 로 개별 후보의 불확실성을, `data_coverage_days` 로 전체 기간의 불확실성을 각각 보인다. 새 필드는 없다.

`FR-TWIN-008` 의 소유 담당(`BE-018/019/020`)에게 이 해석을 알린다.

### 4. 변경 묶음 원칙

- **적용된 `V1` · `V2` 는 수정하지 않는다.** 정정은 `V3` 부터 쌓는다 (Flyway checksum)
- **`V3` · `docs/ERD.sql` · `rec.md` · 요구사항 9장 621행은 같은 변경에서 맞춘다.** 이번 누락은 `REC-02` 의 수정 기능이 계약에 먼저 들어가고 저장 구조가 따라가지 못한 것이다 — 한 곳만 고치면 같은 일이 반복된다. ERD · 요구사항 9장은 소유 범위가 달라 반영 주체를 정한 뒤 함께 낸다

### 5. `REC-01` 은 사업자 공용 후보(`store_id IS NULL`)를 매장 목록에 포함한다

사업자 공용 고정비는 매장에 매이지 않는다(`MerchantGroup`). 매장 목록에서 빼면 어느 화면에서도 보이지 않아 확정할 수 없고, `TWIN-01` 이 `UNCONFIRMED_CANDIDATES_EXIST` 로 막힌다. MVP 는 1 사업자 1 매장이라 실질 차이가 없지만, 규칙으로 남겨 두어 멀티매장이 되면 그때 다시 본다.

### 6. `counterparty` 는 `PAYROLL` 일 때만 가린다

급여성 반복의 상대방은 수취인, 즉 사람이다 (`FR-NORM-007`). 이름 원문을 응답에 두지 않는다 (CLAUDE.md §9). 나머지 여섯 분류의 상대방은 정의상 사업체라 가리지 않는다 — 가리면 "가○○○" 가 되어 어느 거래처인지 알 수 없다. 확정 분류가 있으면 그것으로 판단한다.

규칙(`김철수 → 김○○`)은 `MaskingRules.personName` 으로 **한 곳에** 뒀다 — 그 클래스가 *"마스킹 규칙을 한 곳에 둔다"* 를 목적으로 한다. 다른 규칙은 `*` 인데 이름만 `○` 인 이유는 한국어 화면 관례이고 계약 예시(`김○○`)와 같다.

**한계.** `UNCLASSIFIED` · `OTHER` 의 상대방이 사람일 수 있으나 도메인이 그것을 알 방법이 없다. 이름 모양 휴리스틱(2~4 자 한글)은 "우리마트" 같은 사업체를 잘못 가리므로 쓰지 않는다. 화면(`FE-006`)이 필요하면 표시 단계에서 추가로 판단한다.

### 7. `REC-01` 의 `sort` 는 무시하고 `size` 는 잘라낸다

- `sort` — 계약이 *"정렬 기준은 클라이언트가 지정하지 않는다"* 고 정했다. 규약 §4 의 `sort` 는 "리소스별" 위임이라 충돌이 아니다. 받아도 무시하고 `400` 을 내지 않는다 — 공통 클라이언트가 습관적으로 붙이는 파라미터로 목록이 깨지면 안 된다
- `size` — 규약이 "최대 100" 이라고만 정했다. 1~100 으로 잘라낸다. `page` 가 음수인 것은 잘라낼 방법이 없으므로 `400`
- `suggested_category` `NULL`(`V1` 시절 행)은 응답에서 `UNCLASSIFIED` 다 — 계약이 필수 필드로 두고, 정렬 규칙의 `COALESCE` 와 같은 해석이다

### 8. `REC-02` — `twinRebuildRequired` 는 항상 `true`, `404` 는 두 코드

**`twinRebuildRequired`.** `REC-02` 가 성공했다는 것은 사용자가 후보를 확정·수정·제외했다는 뜻이고, 그것은 Twin 이 쓰는 <b>입력이 바뀌었다</b>는 뜻이다. Twin 이 아직 없어도 사용자가 할 일은 같다 — `TWIN-01` 은 "생성·재생성" 이다. Twin 존재 여부를 조회해 `false` 를 내려도 화면의 다음 행동이 달라지지 않으므로 **조회하지 않는다.** 더 세밀한 신호가 필요해지면 낡음 판정의 주인인 `TWIN-01` 이 정한다.

**`404` 두 코드.** `common.md` §13.4 는 내부 호출의 404 를 `RESOURCE_NOT_FOUND` 로 정하고 `REC-02` 계약은 `CANDIDATE_NOT_FOUND` 를 요구한다. 조건이 다르므로 충돌이 아니다 — 경로/헤더 매장 불일치는 전자(`FIN-I03` 선례), 후보가 없거나 남의 것이면 후자다. 둘 다 `404` 라 자원 존재 여부는 새지 않는다.

**동시 요청.** 행 잠금으로 막는다. `@Version` 컬럼을 더하지 않아 스키마가 그대로이고, 진 쪽이 기다렸다가 갱신된 상태를 보고 정상적으로 `409` 를 만든다. 후보 확정은 초당 수천 건이 오는 경로가 아니라 대기 비용이 문제되지 않는다.

**사업자 공용 후보의 확정.** `store_id IS NULL` 후보는 그 사업장의 어느 매장 경로로도 확정할 수 있다. §결정 기록 5 가 목록에 포함하기로 했으므로 확정도 되어야 한다 — 아니면 화면에 보이는데 누를 수 없다.

### 9. `_item` 은 내부 PK 가 아니라 `candidate_public_id` 를 쓴다 — `V3` 정정

`V3` 를 쓸 때 `recurring_bulk_confirm_item.recurring_pattern_id BIGINT NOT NULL` + FK 로 뒀는데, `REC-03` 을 구현하며 그 설계가 계약을 담지 못한다는 것을 발견했다.

실패 사유 중 하나가 *"그 후보가 없다"* 다. 존재하지 않는 `candidateId` 는 가리킬 내부 PK 가 없어 FK 를 걸 수 없고, **그 행을 남기지 못하면 재요청의 `failedCount` 가 첫 응답과 달라진다** — 멱등성이 지켜지지 않는다. 응답의 `failures[].candidateId` 도 공개 식별자라 조립에 조인이 필요했다.

**`V4` 로 덧대지 않고 `V3` 를 고쳤다.** `V3` 는 아직 Develop 에 없고(확인함) 참조처가 이 저장소의 마이그레이션 테스트뿐이라, 미머지 마이그레이션의 오류를 정정 마이그레이션으로 쌓는 것보다 원본을 고치는 편이 낫다. **`V1` · `V2` 는 손대지 않는다** — 그 둘의 빈틈은 `V3` 에서 교정한다 (§결정 기록 17 · 18). `V2` 는 확인 결과 미적용이었지만 이 설계를 되돌리지 않는다 (§결정 기록 20).

> **적용 절차.** 개인 로컬 DB 에 `V3` 를 적용해 봤다면 `financial` 스키마를 지우고 다시 받으면 된다 — 로컬은 언제든 버릴 수 있다. **공유 환경에 이미 `V3` 가 적용돼 있다면 스키마를 지우지 않는다.** 그때는 기존 데이터와 Flyway 이력에 맞춰 정정 마이그레이션이나 `repair` 중 무엇을 쓸지 팀이 정한다 (2026-09-11 리뷰 지적). 현재 공유 환경 적용 여부는 운영 이력으로 확인해야 한다.

### 10. `REC-03` — 트랜잭션 경계를 두 빈으로 나눈다

키 INSERT 가 경합에서 지면 그 트랜잭션은 롤백되고, 저장된 결과를 읽으려면 새 트랜잭션이 필요하다. **한 클래스 안에서 `@Transactional` 메서드를 자기 호출하면 프록시를 타지 않아 애너테이션이 무시된다.** 그래서 `RecurringCandidateBulkConfirm`(검증·정규화·재시도)과 `BulkConfirmExecutor`(트랜잭션 단위)로 빈을 나눴다.

**`Idempotency-Key` 는 `@RequestHeader` 필수로 받는다.** 헤더가 아예 없으면 Spring 이 `MissingRequestHeaderException` 을 던지고 `GlobalExceptionHandler` 가 어느 헤더인지까지 `details` 에 담아 `400` 을 만든다. 빈 값과 과도한 길이는 그 예외로 잡히지 않으므로 유스케이스가 마저 본다.

> **처음에는 `required = false` 로 우회했다.** 당시 `MissingRequestHeaderException` 매핑이 없어 `500` 이 나갔기 때문이다. `BE-001` 소유 파일이라 고치지 않고 MR 에 공유했는데, **`S15P21A308-231` 이 5개 서비스에 매핑을 넣어 해결됐다.** 우회를 되돌렸다 — 남겨 두면 *"매핑이 없어 500 이 된다"* 는 주석이 거짓이 되고, 다음 사람이 그것을 근거로 같은 우회를 반복한다.

### 11. 사용자 입력 길이를 요청 경계에서 막는다 (2026-09-10 리뷰)

`label`(100) · `candidateIds[]`(40) · `Idempotency-Key`(255) 세 입력에 **검증이 없었다.** 컬럼을 넘으면 PostgreSQL 이 `22001` 로 거절하고, 그것이 `DataIntegrityViolationException` 이 되는데 `GlobalExceptionHandler` 에 매핑이 없어 `@ExceptionHandler(Exception.class)` 로 떨어져 **`500`** 이 나간다.

**`RecurringPatternEntity.fitReason` 이 이 실패 모드를 이미 알고 있었다** — *"PostgreSQL 은 초과를 잘라주지 않고 22001 을 낸다"* 고 적고 잘라 넣는다. 그런데 그 처리가 **시스템 생성값(`category_reason`)에만** 있고, 훨씬 길어질 수 있는 사용자 입력에는 없었다.

**`REC-03` 은 원인까지 가렸다.** 오버플로 → `DataIntegrityViolationException` → `apply()` 의 `catch` 가 멱등성 키 경합으로 오인 → `replay()` 가 롤백된 트랜잭션의 접수 행을 못 찾아 빈 값 → `orElseThrow` 로 원본 예외 재던짐. 진짜 원인이 멱등성 처리 뒤에 묻힌 채 `500` 이 된다.

**요청 DTO 에 제약을 걸고 컨트롤러에 `@Valid` 를 붙였다.** 셋 다 `400` 으로 정리된다.

| 입력 | 제약 |
| --- | --- |
| `label` | `@Size(max = 100)` |
| `candidateIds[]` | `@Size(max = 100)` 목록 · 원소 `@NotBlank @Size(max = 40) @Pattern("rp_[0-9A-Za-z]+")` |
| `Idempotency-Key` | 헤더라 DTO 가 없다. 유스케이스가 255 자를 검사 |

`@Pattern` 은 길이만이 아니라 **개행도 막는다.** `hashOf` 가 줄바꿈으로 목록을 잇는데 그 주석이 *"공개 식별자에 줄바꿈은 들어갈 수 없다"* 고 **가정만** 하고 강제하지 않았다 — 개행이 들어오면 서로 다른 요청이 같은 해시를 가질 수 있다.

**`candidateIds` 100건 상한**은 `REC-01` 과의 비대칭을 맞춘 것이다. 그쪽은 페이지를 100 으로 자르는데 `REC-03` 은 상한이 없어, 한 트랜잭션이 행 잠금을 무제한으로 쥘 수 있었다.

경합 오인 경로에는 **`log.warn` 을 남겼다.** 길이는 이제 앞에서 막지만, 막지 못한 다른 무결성 위반이 오면 멱등성 처리 뒤에 묻히지 않고 드러난다.

> `standaloneSetup` 은 Validator 를 자동으로 붙이지 않는다. 테스트에 `LocalValidatorFactoryBean` 을 넣지 않으면 **검증 테스트가 조용히 통과한다.**

### 12. 잠금 범위를 사업장까지 좁힌다 (2026-09-10 리뷰)

`findByPublicIdForUpdate(publicId)` 로 먼저 잠그고 그다음 소유를 확인했다. `publicId` 만 알면 **남의 사업장 행에 `PESSIMISTIC_WRITE` 를 걸 수 있다.** 데이터가 새지는 않고(`404`) Gateway 뒤의 내부 API 라 심각도는 낮지만, 잠금 경합 벡터다.

`businessId` 를 쿼리 조건에 넣어 **애초에 잠기지 않게** 했다. 매장은 `NULL`(사업자 공용)일 수 있어 호출자가 판단한다 — §결정 기록 5 와 짝이다.

### 13. 금액은 자르지 않고 거절한다 (2026-09-11 리뷰)

`amount` 를 `Long` 으로 선언하면 Jackson 이 `100.9` 를 **조용히 100 으로 자른다.** 그 뒤의 음수 검사도 `BIGINT` 컬럼도 원래 입력을 볼 수 없고, 사용자는 100 원으로 확정된 것을 모른다. `FR-NORM-003` 과 어긋난다.

**두 겹으로 막는다.**

1. `spring.jackson.deserialization.accept-float-as-int: false` — 이 서비스의 모든 엔드포인트에 적용된다
2. DTO 를 `BigDecimal` + `@Digits(integer = 18, fraction = 0)` 로 — **원래 숫자를 보존한 상태로** 정수 여부를 본다

1 만으로 부족한 것을 테스트가 알려줬다. `standaloneSetup` 은 Boot 이 만든 `ObjectMapper` 를 쓰지 않아 전역 설정이 적용되지 않았고, 소수 테스트가 `500`(mock 이 `null` 을 반환해 NPE)으로 떨어졌다. **다른 경로로 만들어진 매퍼는 여전히 자른다**는 뜻이라 DTO 에서도 막는다.

18 자리로 제한하는 이유는 그 범위가 언제나 `long` 안에 들어가 `longValueExact()` 가 넘칠 수 없기 때문이다.

### 14. 급여 근거는 파싱해서 가리지 않고 통째로 갈아치운다 (2026-09-11 리뷰 2·3차)

`CategoryClassifier` 는 규칙이 걸리면 근거에 **규칙 낱말을 그대로 넣는다** — *"사용자 규칙 '김철수' 일치"*. 급여 규칙의 낱말은 사람 이름일 가능성이 높아, `counterparty` 를 가려도 **같은 응답의 `categoryReason` 으로 원문이 나간다** (`NFR-006`). §결정 기록 6 의 "어느 분류를 가리는가" 와는 다른 문제다 — 정상적으로 `PAYROLL` 로 판정돼도 샌다.

**처음에는 따옴표 안을 정규식으로 가렸다. 두 가지로 깨졌다** (3차 리뷰가 실행으로 재현).

| 낱말 | 무슨 일이 났나 |
| --- | --- |
| `'김철수` | 근거가 `사용자 규칙 ''김철수' 일치` 가 되어 정규식이 **앞의 빈 쌍**만 잡는다. 이름은 그대로 나간다 |
| `$abc` | 치환 문자열의 `$` 를 그룹 참조로 읽어 `IllegalArgumentException`. 목록 **한 페이지 전체**가 죽는다 |

**표시용 문자열을 파싱해 민감한 부분을 찾아내려 한 것이 잘못이었다.** 낱말이 무엇이든 안전하려면 그 문장을 쓰지 않는 것이 유일하게 확실하다. `PAYROLL` 이면 고정 문구를 내린다. 따옴표·`$`·저장 길이로 닫는 따옴표가 잘린 경우가 전부 사라진다.

`PAYROLL` 근거는 **항상** 낱말을 품는다 — 여러 규칙이 엇갈린 경로는 `UNCLASSIFIED` 를 내므로 `PAYROLL` 로 올 수 없다. 그래서 조건 없이 갈아치운다.

**내장 사전으로 잡힌 급여도 함께 일반 문장이 된다.** 낱말이 사람 이름인지 엔진이 알 수 없으므로 개인정보 쪽으로 기운다. 어떤 규칙이 걸렸는지는 `TX-03` 규칙 목록에서 본다.

**저장된 근거는 그대로 둔다.** 판정 이유는 감사에 필요하다 — 가리는 것은 화면으로 나가는 값이다.

> 테스트는 근거 문장을 손으로 쓰지 않고 **실제 `CategoryClassifier` 를 돌린다.** 손으로 쓰면 분류기가 실제로 만드는 모양(따옴표 중첩)을 놓친다 — 2차 리뷰 때 그래서 통과했다.

### 15. "그대로 확정" 도 사용자 결정으로 남긴다 (2026-09-11 리뷰)

`CONFIRMED` 에 `category` 를 보내지 않으면 `confirmed_category` 가 비어 `effectiveSource()` 가 `MERCHANT_RULE` 을 돌려줬다. `REC-01` 의 *"사용자 확정이 Rule·AI 보다 우선"* 과 어긋나고, **정상적인 확정 경로 전체**가 그랬다 — 단건은 `category` 가 `MODIFIED` 일 때만 필수이고 일괄은 아예 받지 않는다.

`CONFIRMED` 면 `suggested_category` 를 `confirmed_category` 로 옮겨 적는다. 파생만 고치지 않은 이유는 **재동기화** 다 — 상태만 `CONFIRMED` 로 두면 재탐지가 `suggested_category` 를 갱신할 때 사용자가 받아들인 분류가 조용히 바뀐다 (`BR-004`). 확정과 수정의 구분은 `pattern_status` 가 계속 한다.

### 16. 사용자 결정 뒤 검토 사유를 다시 계산한다 (2026-09-11 리뷰)

미분류 후보를 `MODIFIED + category` 로 해결해도 `needs_review = true` · `review_reason = UNCLASSIFIED` 가 남았다. `REC-01` 이 그 후보를 다시 확인 목록 맨 위에 올리고, 사용자가 다시 누르면 `409` 로 막힌다.

**해소되는 것과 남는 것을 나눈다.**

| 사유 | 분류를 정하면 |
| --- | --- |
| `UNCLASSIFIED` | 해소 |
| `LOW_CONFIDENCE` | 해소 — 사용자가 판단했으므로 엔진 신뢰도를 더 물을 이유가 없다 |
| `MIXED_AMOUNTS` | **남는다.** 금액이 흩어진 사실은 분류와 무관하다 |
| `PAYEE_COUNT_UNCERTAIN` | **남는다.** 수취인 수는 다른 질문이다 |

`EXCLUDED` 는 전부 해소한다 — 반복이 아니라고 했으니 더 물을 것이 없다.

저장된 사유가 하나뿐이라 "원래 무엇이 걸렸는지" 를 되살릴 수 없지만, **`V3` 가 `amount_variance` 와 `payee_count` 를 저장하므로 사실에서 다시 판정**할 수 있다. 변동계수 산식은 `DetectedCandidate` 에서 static 으로 꺼내 공유한다 — 두 벌 두면 한쪽만 고쳐진다.

`alternativeCategories` 는 사용자가 결정한 뒤 **응답에서** 비운다 (`rec.md` §6). 저장은 지우지 않는다 — 엔진이 무엇을 의심했는지는 남긴다.

### 17. `V2` 의 빈틈은 `V2` 를 고치지 않고 `V3` 에서 바로잡는다 (2026-09-11 리뷰 2·3차)

`V2` backfill 은 미분류를 `suggested_category IS NULL` 로만 봤다. `V1` 의 `category` 는 `VARCHAR(50) NULL` 이라 문자열 `'UNCLASSIFIED'` 도 들어갈 수 있었고, 그런 행은 `needs_review = false` 로 남아 확인 목록에서 빠진다.

**2차 반영에서 `V2` 를 직접 고쳤는데 그것이 틀렸다.** 같은 문서가 *"`V1` · `V2` 는 적용됐으므로 그대로 둔다"* 고 적어 두고 `V2` 를 수정한 모순이었고, 이전 `V2` 를 적용한 DB 는 checksum 이 달라져 기동을 거부한다. 3차 리뷰 지적대로 **`V2` 를 원래대로 되돌리고 `V3` 에 교정 `UPDATE` 를 넣었다.**

`V3` 는 미머지임을 밝혀 둔 파일이지만, `V2` 는 그렇지 않다. 적용 여부를 확인할 수 없는 파일은 **적용됐다고 보고 행동한다.** — 그 뒤 실제로 확인했고, 결과는 §결정 기록 20 이다.

### 18. `V1` 시절 확정 행을 사용자 확정으로 이관한다 (2026-09-11 리뷰 3차)

§결정 기록 15 는 **새 확정 요청**만 고쳤다. `V1` 에서 이미 `CONFIRMED` · `MODIFIED` 였던 행은 그 경로를 지나지 않아 `confirmed_category` 가 비고, 응답의 `classificationSource` 가 `MERCHANT_RULE` 로 내려간다. 재동기화가 추정을 갱신하면 그 결정이 덮인다.

`V1` 은 분류 컬럼이 `category` 하나였다. **확정 행의 그 값이 곧 사용자가 확정한 값**이므로 `V3` 에서 `confirmed_category` 로 옮긴다. `category` 가 비어 있던 행은 옮기지 않는다 — 무엇을 확정했는지 알 수 없고 없는 값을 지어내지 않는다 (`BR-013`).

> 2차 반영의 승급 테스트가 `CONFIRMED:UTILITY:false` 만 봐서 이 문제를 통과시켰다. `confirmed_category` 와 `category_source` 까지 검사하도록 넓혔고, `DETECTED` 행에는 확정값이 생기지 않는 것도 확인한다.

### 19. 미분류 교정은 처리 상태를 봐야 한다 (2026-09-11 리뷰 4차)

§결정 기록 17 이 넣은 `V3` 의 문자열 미분류 교정은 **`pattern_status` 를 보지 않았다.** 그래서 사용자가 이미 `EXCLUDED` 한 후보까지 `needs_review = true` 로 되살아난다. `REC-01` 이 그 후보를 확인 목록 맨 위에 올리고, 사용자가 다시 누르면 `409` 로 막힌다 — 화면에서 치울 방법이 없다.

계약은 반대다. *"`EXCLUDED` 는 모두 사라진다"* (`rec.md` §5, `FR-NORM-013`). 신규 제외 요청은 §결정 기록 16 의 `recomputeReview()` 가 그렇게 하는데 **승급 경로만 어긋나 있었다.**

**교정할 곳이 한 군데가 아니다.** `V2` 의 원래 backfill(`needs_review = (suggested_category IS NULL)`) 도 상태를 보지 않아, **분류가 `NULL` 인 제외 행**도 같은 상태다. `V2` 는 손대지 않는다 (§결정 기록 17 · 20).

그래서 교정 `UPDATE` 에 상태 조건을 다는 대신 **제외 행의 검토 상태를 한 번에 정리하는 문장을 뒤에 둔다.** 두 경로가 함께 덮이고, 앞선 `UPDATE` 의 순서에 기대지 않는다.

`CONFIRMED` · `MODIFIED` 는 건드리지 않는다. 분류가 없는 확정 행에 `UNCLASSIFIED` 가 남는 것은 `recomputeReview()` 와 같은 판단이다 — 확정했어도 분류는 여전히 없다.

> 픽스처에 제외 행 둘(문자열 미분류 · `NULL` 분류)을 더했다. 교정을 끄면 **둘 다** `EXCLUDED:true:UNCLASSIFIED` 로 깨지는 것을 확인했다 — 한쪽만 두면 `V2` 경로를 놓친다.

### 20. 공유 DB 에 `V2` · `V3` 는 적용된 적이 없다 (2026-09-11 확인)

§결정 기록 17 은 *"적용 여부를 확인할 수 없으면 적용됐다고 본다"* 는 가정으로 움직였다. 머지 전에 그 가정을 확인했고, **둘 다 미적용**이었다.

| 확인 | 결과 |
| --- | --- |
| `origin/Develop` 의 마이그레이션 목록 | `V1__init_financial.sql` 하나뿐 |
| `V2` · `V3` 를 가진 원격 브랜치 | 이 작업 브랜치 하나 |
| Jenkins 배포 대상 | `DEPLOY_BRANCH = 'Develop'` 하드코딩 |
| 공유 DB 접근 경로 | `docker-compose.prod.yml` 의 `postgres` 에 `ports:` 가 없다 — `private-network` 전용 |

마이그레이션은 `api` 프로파일만 실행하고(`application-batch.yml` 이 `flyway.enabled: false`), 그 이미지는 `Develop` 에서만 빌드된다. 그래서 공유 DB 의 `flyway_schema_history_financial` 에는 `V1` 만 있다. **현재 상태로 머지해도 checksum 이 충돌하지 않는다.**

**그래도 설계를 되돌리지 않는다.** 미적용임을 알았으니 `V2` 를 직접 고치고 `V3` 의 교정 `UPDATE` 두 개를 지우는 쪽이 더 짧지만, 그 문장들은 이미 테스트로 잠겨 있고 바꿔서 얻는 것이 없다. 교정 `UPDATE` 는 `V1` 에서 올라오는 DB 에도 필요하다 — 거기서는 `V2` 가 만드는 상태를 실제로 통과한다.

> **작업 브랜치를 로컬에서 돌려 본 사람은 볼륨을 비워야 한다.** `V3` 는 이 브랜치에서 세 번 바뀌었고, 이전 `V3` 를 적용한 로컬 DB 는 `validate-on-migrate: true` 에 걸려 기동을 거부한다. 공유 DB 와 무관한 로컬 문제이고 `docker compose -f docker-compose.local.yml down -v` 로 끝난다.

## Event 영향

**없음.**

후보 확정은 Twin 을 낡게 만들지만 이 Spec 은 이벤트를 발행하지 않는다. `FINANCIAL_TWIN_UPDATED` 는 **Twin 이 실제로 갱신됐을 때** Financial 이 발행하는 것이고, 후보 확정은 Twin 갱신이 아니라 그 입력의 변경이다. `TWIN-01` 이 재생성할 때 발행한다.

계약도 같은 전제다 — `twinRebuildRequired` 는 *"현재 Twin 이 낡았다는 상태 표시이지 즉시 재생성 지시가 아니다"* 라고 못박고, `REC-02`·`REC-03` 의 관련 이벤트는 `없음` 이다.

## 예외 상황

| 상황 | 처리 | 근거 |
| --- | --- | --- |
| `MODIFIED` 인데 `category` 누락 | `400 VALIDATION_ERROR` | `REC-02` 계약 |
| `EXCLUDED` 인데 `category` 누락 | **허용한다.** 응답의 `category` 는 `COALESCE(confirmed_category, suggested_category)` 로 채운다 | 아래 |
| 이미 처리한 후보에 다시 `PATCH` | `409 CANDIDATE_ALREADY_PROCESSED` | `REC-02` 계약 |
| `candidateIds` 빈 배열 | `400 VALIDATION_ERROR` | `REC-03` 계약 |
| 같은 `Idempotency-Key` 재요청 | 저장된 응답을 그대로 반환 | `BR-022` |
| 같은 키에 다른 본문 | `409`. 저장된 응답을 주지 않는다 | §핵심 설계 6 |
| 일부 후보만 실패 | `200` + `failures`. 전체를 롤백하지 않는다 | `REC-03` 계약 |
| 경로 `storeId` ≠ 헤더 `storeId` | `404` (`403` 아님) | 공통규약 §7 |
| `category_reason` 500자 초과 | 앱에서 자르고 `…` 를 붙인다 | `V2` 컬럼 주석 · 구현 완료 |
| `BUSINESS_DAY` 후보의 `expectedNextAt` | 기준일 다음 평일. 주말만 건너뛰고 공휴일은 모른다 — 머지된 규칙 그대로 | §DB 영향 |
| `ends_at` 이 지난 후보의 `expectedNextAt` | `null`. 종료된 반복의 다음 날짜를 만들지 않는다 | `BR-013` |
| `V1` 시절 `WEEKLY` 행(`last_occurred_on` `NULL`)의 `expectedNextAt` | `null`. 시작점이 없다. `MONTHLY` · `BUSINESS_DAY` 는 계산된다 | `BR-013` |
| `payee_count` 가 `NULL` 인 `PAYROLL` 후보 | 정상. "묶음으로 산출되지 않음" 이며 급여가 없다는 뜻이 아니다 | §DB 영향 |
| `REC-02` 의 `frequency` 보정 | **이번에 받지 않는다.** 저장할 곳이 없어 조용히 버려진다 | 아래 |

**`EXCLUDED` 의 `category`.** 계약은 `REC-02` 응답의 `category` 를 필수(O)로 두는데, 제외한 후보에 사용자가 분류를 고를 이유가 없다. 요청에서는 선택으로 받고 응답에서는 추정값으로 채운다 — *"임대료로 추정했지만 사용자가 제외했다"* 가 남는다. 계약 문구를 바꾸지 않고 해석으로 처리하며, 팀이 다르게 읽으면 그때 계약을 고친다.

**`frequency` 보정.** 계약상 선택 입력이고 응답에도 없다. 저장 컬럼을 만들지 않기로 했으므로 **요청에 오면 무시하지 않고 명시적으로 거절**한다 — 받아놓고 버리면 사용자는 반영된 줄 안다. 필요해지면 `confirmed_frequency` · `confirmed_expected_day` 를 더한다.

## 테스트 기준

### 정상 흐름

- `REC-01` — 후보 목록과 근거 거래가 계약 필드대로 내려온다
- `REC-01` — `needsReview: true` 후보가 **첫 페이지**에 온다 (전체 정렬 후 분할)
- `REC-01` — 같은 요청 두 번이 같은 순서를 낸다 (`public_id` 동점 처리)
- `REC-01` — `status` 필터가 동작한다
- `REC-02` — `CONFIRMED` / `MODIFIED` / `EXCLUDED` 각각 상태가 바뀐다
- `REC-02` — `MODIFIED` 가 `confirmed_category` · `confirmed_amount` · `label` 을 쓰고 **추정값을 남긴다**
- `REC-02` — 확정 후 `classificationSource` 가 `USER_INPUT` 으로 파생된다
- `REC-03` — 여러 후보가 한 번에 확정된다

### 실패 흐름

- `REC-02` — `MODIFIED` 인데 `category` 없음 → `400`
- `REC-02` — 없는 `candidateId` → `404 CANDIDATE_NOT_FOUND`
- `REC-02` — 이미 처리한 후보 → `409 CANDIDATE_ALREADY_PROCESSED`
- `REC-03` — 빈 `candidateIds` → `400`
- `REC-03` — 일부 실패 시 `200` 이면서 `failures` 에 사유가 있다
- 전 API — 경로와 헤더의 `storeId` 불일치 → `404`
- 전 API — `InternalContext` 헤더 누락 → `401`

### Edge Case

- 정렬 — `category_confidence` 가 `NULL` 인 후보가 가장 앞
- 정렬 — `confidence` 가 `NULL` 인 후보가 뒤 (`NULLS LAST`)
- 정렬 — `suggested_category` 가 `NULL` 인 `V1` 시절 행이 미분류로 취급된다
- `expectedNextAt` — `MONTHLY` 는 기준일 이후 첫 `expected_day`
- `expectedNextAt` — `MONTHLY` 31일 패턴이 2월이면 28일, 윤년이면 29일
- `expectedNextAt` — `MONTHLY` 12월 기준일이면 다음 해 1월로 넘어간다 (기존 테스트 유지)
- `expectedNextAt` — `WEEKLY` 는 `last_occurred_on + 7k`. 기준일이 6주 뒤여도 한 번에 넘는다
- `expectedNextAt` — `BUSINESS_DAY` 금요일 기준일 → 다음 월요일
- `expectedNextAt` — `ends_at` 이 지났으면 `null`
- `expectedNextAt` — `V1` 행(`last_occurred_on` `NULL`): `WEEKLY` 는 `null`, `MONTHLY` 는 계산됨
- `expectedNextAt` — 기준일이 아무리 지나도 과거 날짜를 내지 않는다
- `expectedNextAt` — **탐지 시점 `DetectedCandidate.nextExpectedOn` 과 조회 시점 계산이 같은 기준일에서 일치한다** (같은 함수의 증거)
- `expectedNextAt` — 같은 기준일이면 몇 번 호출해도 같다 (`Clock` 주입, `FR-NORM-004`)
- `RecurringDetectorTest` 의 기존 `nextExpectedOn` 단언 3건이 추출 후에도 그대로 통과한다
- 멱등성 — 같은 키 재요청이 **당시 결과**를 준다 (`confirmedCount` 가 0 으로 바뀌지 않는다). 그 사이 `REC-02` 가 상태를 바꿨어도 같다
- 멱등성 — 같은 키·다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`
- 멱등성 — 후보 상태 변경과 `_item` 저장이 한 트랜잭션이다. `_item` 저장이 실패하면 상태 변경도 롤백된다
- 재조회 — `REC-02` `MODIFIED` 뒤 `REC-01` 에 `confirmedCategory` · `confirmedAmount` · `label` 이 보이고 `suggestedCategory` · `averageAmount` 는 탐지값 그대로다
- `payee_count` — 2 미만이면 CHECK 가 거절한다
- `V3` 재실행 안전성 · `V1`·`V2` checksum 불변

### 실행 명령

```bash
./gradlew :financial-service:test --tests '*RecurringPattern*' --tests '*Rec0*'
./gradlew test --continue
```

## 구현 검증 기록

### 1. `V2` 마이그레이션 (2026-09-10, 커밋 `999d5c7`)

분류 컬럼 10개 · CHECK 5개 · `COMMENT` 9개. `RecurringPatternStorageMigrationTest` 27건이 빈 DB 생성 · `V1`→`V2` 승급 · `V1` checksum 불변 · 재실행 안전성 · 행별 backfill 비대칭 · CHECK 위반(`23514`) · 501자 `category_reason`(`22001`)을 확인한다.

### 2. 저장 계층 (2026-09-10)

`CandidateReview` · `PatternStatus` · `RecurringPatternEntity` · `RecurringPatternEventEntity` · Repository 2개.

- `CandidateReviewTest` 16건 — 우선순위표가 `ReviewReason` 전체를 덮는지, 사유가 겹칠 때 하나만 나오는지, 인자 순서에 결과가 달라지지 않는지
- `RecurringPatternStorageTest` 14건 — `ddl-auto: validate` 통과, 전 컬럼 왕복, `store_id` `NULL` 과 특정 매장이 다른 키인지, 500자 절단, 근거 거래 짝
- `ArchitectureRulesTest` — `pattern.domain` 에 JPA 금지 규칙 추가

전체 회귀 824건 통과 (실패 0 · 오류 0 · 건너뜀 0).

### 3. `V3` 마이그레이션과 Entity 매핑 (2026-09-10)

`V3__recurring_pattern_review_storage.sql` — 컬럼 6개 · CHECK 3개 · 인덱스 2개 · 테이블 2개 · `COMMENT` 9개. `last_occurred_on` 은 `V2` 의 `occurrence_count` 와 같은 방식으로 근거 거래에서 backfill 하고 근거 0건 행은 `NULL` 로 둔다. `amount_variance` 는 SQL 로 재계산하지 않는다 — 도메인 산식(`SampleStatistics`)과 어긋날 수 있다.

`RecurringPatternEntity` 에 6개 필드를 매핑했다. `alternative_categories` 는 `String[]` + `@JdbcTypeCode(ARRAY)` 로 두고 enum 변환은 접근자가 한다 — `ddl-auto: validate` 가 `varchar(50)[]` 과 이 매핑을 통과시킨 것을 `RecurringPatternStorageTest` 기동으로 확인했다. 팩토리는 `payeeCount` 를 별도 인자로 받는다 — 묶기는 후보 여러 개를 보는 산출물이라 `DetectedCandidate` 안에 없다.

- `RecurringPatternStorageMigrationTest` 27 → **40건** — `V1`·`V2` checksum 불변, backfill 비대칭, 배열 컬럼, CHECK 3개(음수·`payee_count` 0/1), `payee_count NULL` 정상, 필터 인덱스, `recurring_bulk_confirm` 매장별 UNIQUE, `_item` 짝 CHECK · UNIQUE · FK
- `RecurringPatternStorageTest` 14 → **17건** — 6컬럼 왕복, 대안 배열 순서 유지, `payee_count` 저장, 수취인 1명 거부
- `FlywayMigrationTest` 의 테이블 수 가드 28 → 30 — 이 테스트의 목적이 *의도하지 않은* 스키마 변화를 잡는 것이고 `V3` 는 의도한 변화다

전체 회귀 **840건 통과** (실패 0 · 오류 0 · 건너뜀 0). 저장 계층 커밋 시점 824건에서 16건이 늘었다.

### 4. 이전 Spec 에서 이관된 항목

| 이관 항목 | 결과 |
| --- | --- |
| `amountsLookMixed()` 를 최종 `needsReview` 로 합성 | 완료 — `CandidateReview.of()` |
| 단일 `reviewReason` 선택 규칙 정의 | 완료 — §핵심 설계 2 |
| 사용자 확정 해제 · 재동기화 정책 | `REC-02` 구현에서 정한다 |

### 5. `NextOccurrence` 추출 (2026-09-10, 커밋 `1b83074`)

`RecurringDetector` 의 private 4개를 `pattern.domain.NextOccurrence` 로 옮겼다. 규칙 불변 — `RecurringDetectorTest` 의 `nextExpectedOn` 단언 3건이 그대로 통과했다. `forStored()` 가 조회 전용 규칙 2개(`ends_at` 뒤 · `WEEKLY` 시작점 없음 → 비움)를 얹고 `after()` 를 호출하므로 규칙 코드는 한 곳이다.

`NextOccurrenceTest` **26건** — 월말 28일 · 윤년 29일 · 2월 말일 기준 → 3월 31일 · 연말 · 7일 고정 · 6주 뒤 한 번에 · 요일 유지 · 금→월 · 주말 기준일 · **공휴일 모름(한글날 전날 → 한글날)** · 종료일 당일 유효 · 결측 · **탐지 값 == 조회 값**(MONTHLY · WEEKLY 픽스처를 `RecurringDetector` 에 실제로 넣어 비교). 전체 866건.

### 6. `REC-01` 후보 목록 (2026-09-10)

`RecurringCandidateController` (`/internal/stores/{storeId}/recurring-candidates`) · `RecurringCandidateQuery` · `RecurringCandidateView` · `RecurringCandidateResponse` · `RecurringPatternRepository.findForReview`(네이티브, 5단계 `ORDER BY`) · `RecurringPatternEvidenceReader`(`JdbcTemplate`, 타 기능 테이블 읽기) · `common/api/PageResponse`(gateway 사본) · `MaskingRules.personName`.

- `RecurringCandidateQueryTest` **14건** (Testcontainers, 시계 고정) — 5단계 정렬 순서, **전체 정렬 후 페이지 분할**, 결정론, `V1` 행 `UNCLASSIFIED`, 상태 필터, 사업자 공용 포함 · 타 매장 · 타 사업장 제외, 음수 페이지 `400`, `size` 절단, 근거 거래 최신순 · `+09:00`, Twin 버전 조인(최신), 기준일 계산, 종료된 반복 비움, 급여 마스킹 · `note`, 확정값이 추정값과 나란히
- `RecurringCandidateControllerTest` **6건** (standalone MockMvc) — 응답 모양 · 파라미터 전달 · `sort` 무시 · 매장 불일치 `404` · 헤더 누락 `401` · 모르는 `status` `400`
- `MaskingRulesTest` +5 — `김○○` · 한 글자 `○` · 원문 미노출 · trim · `null`
- `internal/financial.md` 에 `FIN-I05` 등록 (머지 시 번호 조정)

전체 회귀 **891건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 7. `REC-02` 확인·수정·제외 (2026-09-10)

`RecurringCandidateDecision`(application) · `RecurringCandidateDecisionRequest`·`Response` · `RecurringCandidateController.decide` · `RecurringPatternEntity.applyDecision`·`isProcessed` · `RecurringPatternRepository.findByPublicIdForUpdate`(`PESSIMISTIC_WRITE`) · `ErrorCode` +2(`CANDIDATE_NOT_FOUND` · `CANDIDATE_ALREADY_PROCESSED`).

- `RecurringCandidateDecisionTest` **17건** (Testcontainers) — 세 전이, 추정값 보존, `PATCH` 의미론(보내지 않은 필드 불변), 재처리 `409`(세 상태 모두), 없는 후보·타 사업장·타 매장 `404`(남의 행 불변), `MODIFIED` 분류 누락 `400`(롤백), `DETECTED` 거절, 음수 금액 거절, 사업자 공용 후보 확정, 응답 폴백·확정값 우선
- `RecurringCandidateControllerTest` +9 — 수정 결과 계약 필드, `endsAt` 전달, `frequency` `400`, 모르는 enum `400`, `DETECTED` `400`, `409`, `CANDIDATE_NOT_FOUND`, 매장 불일치 `RESOURCE_NOT_FOUND`, 헤더 누락 `401`
- `internal/financial.md` 에 `FIN-I06` 등록

전체 회귀 **917건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 8. `REC-03` 일괄 확정 (2026-09-10)

`RecurringCandidateBulkConfirm`(검증·정규화·경합 재시도) · `BulkConfirmExecutor`(트랜잭션 단위) · `BulkConfirmResult` · Entity 2 · Repository 2 · 요청·응답 DTO 2 · `RecurringCandidateController.bulkConfirm` · `ErrorCode` +1(`IDEMPOTENCY_KEY_REUSED` — 규약 §8.4 공통 코드인데 financial 에 없었다. Simulation 과 문구를 맞췄다).

`V3` 의 `_item` 을 `candidate_public_id` 로 정정했다 (§결정 기록 9).

- `RecurringCandidateBulkConfirmTest` **16건** (Testcontainers) — 일괄 확정·제외, 부분 실패에도 성공분 커밋, 타 사업장·타 매장 실패·불변, 사업자 공용 포함, 중복 제거, **재요청이 당시 결과**(재판단하면 0 이 되는 것을 단언), 순서 무관, 다른 내용 `409`+미처리, 상태만 달라도 `409`, 매장별 키 분리, **없는 후보 실패의 재요청 보존**, 빈 목록·`MODIFIED`·키 누락 `400`
- `RecurringCandidateControllerTest` +7 — 부분 실패 `200`, 전부 성공, 키 누락 `400`, 빈 목록, `MODIFIED`, `409`, 매장 불일치
- `internal/financial.md` 에 `FIN-I07` 등록

전체 회귀 **940건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 9. 리뷰 반영 — 입력 검증과 잠금 범위 (2026-09-10)

외부 리뷰 3건을 반영했다. §결정 기록 11·12 에 근거가 있다.

- 요청 DTO 에 `@Size` · `@NotBlank` · `@Pattern`, 컨트롤러에 `@Valid`. `Idempotency-Key` 는 유스케이스가 검사
- `findByPublicIdForUpdate` 에 `businessId` 조건 추가 — 남의 행을 잠그지 않는다
- `rec.md` 에 100건 상한 · 중복 제거 · 길이 제약을 명시
- 테스트 +26 — `label` 101자 `400`(100자 통과) · `candidateId` 40자 초과 · 개행 · 빈 문자열 · 101건(100건 통과) · 키 256자(255자 통과). 경계 케이스를 양쪽으로 잡았다
- `standaloneSetup` 에 `LocalValidatorFactoryBean` 을 붙였다 — 없으면 검증 테스트가 조용히 통과한다

최신 Develop 머지 후 전체 회귀 **1439건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 10. 2차 리뷰 반영 — 금액·마스킹·확정 출처·검토 사유 (2026-09-11)

외부 리뷰 4건(P1 2 · P2 2)과 마이그레이션 확인 사항 1건. §결정 기록 13~17 에 근거가 있다.

- `amount` 를 `BigDecimal` + `@Digits` 로 받고 전역 Jackson 도 `accept-float-as-int: false`
- `PAYROLL` 근거 문장의 따옴표 안을 마스킹
- `CONFIRMED` 가 `suggested_category` 를 `confirmed_category` 로 옮겨 적는다
- 사용자 결정 뒤 검토 사유 재계산, 확정 후 `alternativeCategories` 응답에서 비움
- `V2` backfill 에 문자열 `'UNCLASSIFIED'` 추가, 승급 픽스처에 문자열 미분류·기존 `CONFIRMED` 행
- 테스트 +30 — 소수·음수 소수·범위 초과 금액, 근거 마스킹(급여/비급여), 확정 후 대안 비움,
  재동기화가 확정을 덮지 않음, 사유별 해소·잔존 4건, 승급 2건

전체 회귀 **1469건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 11. 3차 리뷰 반영 — 마스킹 경계와 마이그레이션 (2026-09-11)

외부 리뷰 4건(HIGH 2 · MEDIUM 2). 모두 재현했다. §결정 기록 14 · 17 · 18.

- `PAYROLL` 근거를 정규식으로 가리지 않고 고정 문구로 갈아치운다 — 따옴표·`$` 경계가 사라진다
- `V2` 를 커밋 상태로 되돌리고 문자열 미분류 교정을 `V3` 로 옮겼다
- `V3` 가 `V1` 시절 `CONFIRMED` · `MODIFIED` 행의 분류를 `confirmed_category` 로 이관한다
- 테스트 +22 — 낱말 6종(`김철수` · `'김철수` · `$abc` · `김'` · `가` · `김철`)을 **실제 분류기로** 돌려 응답까지 확인, `$` 후보가 섞인 목록이 만들어지는지, 승급 후 확정값·출처, `DETECTED` 행에 확정값이 없는지

전체 회귀 **1491건 통과** (실패 0 · 오류 0 · 건너뜀 0).

### 12. 4차 리뷰 반영 — 승급이 제외를 되살렸다 (2026-09-11)

외부 리뷰 1건(MEDIUM). 재현했다. §결정 기록 19.

3차에서 넣은 문자열 미분류 교정이 `pattern_status` 를 보지 않아, 이미 `EXCLUDED` 인 후보가 확인 목록으로 돌아왔다. `V3` 에 제외 행의 검토 상태를 정리하는 문장을 더해 `V2` 가 만든 `NULL` 분류 제외 행까지 함께 덮는다.

- 픽스처 +2 (`rp_legacy_excluded_text` · `rp_legacy_excluded_null`)
- 테스트 +3 — 제외 행 둘이 승급 뒤 `EXCLUDED:false:-` 인지, 제외 행에 확정 분류가 생기지 않는지
- 교정을 끄면 두 행 모두 `EXCLUDED:true:UNCLASSIFIED` 로 깨지는 것을 확인했다 — 실패할 수 있는 테스트다

전체 회귀 **1899건 통과** (실패 0 · 오류 0 · 건너뜀 0) — auth 148 · financial 956 · gateway 87 · notification 42 · simulation 666. 3차(1491건)보다 크게 는 것은 그 사이 `Develop` 을 병합해 다른 작업의 테스트가 함께 도는 탓이다.
