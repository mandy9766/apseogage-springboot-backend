# 질의 가능 범위 조회 (`AI-14`) 와 Twin 기준 버전 계약 (`FIN-I04`)

작성일: 2026-09-10

Jira: [S15P21A308-391](https://ssafy.atlassian.net/browse/S15P21A308-391) (Sprint 3) — `[AI-010-1] AI 질의 컨텍스트 조회·동기 질의응답 구현` · 고대영 · High · `해야 할 일`

> 2026-09-10 Jira 실조회 결과다. 391 의 범위는 **Controller 2개** — `AI-14`(질의 컨텍스트 조회)와 `AI-11`(동기 질의응답)이다. `AI-11` 은 [S15P21A308-415](https://ssafy.atlassian.net/browse/S15P21A308-415) 에서 이미 구현했고(`!53` 승인 대기), **이 Spec 이 남은 절반인 `AI-14` 를 맡는다.** 391 의 상태·담당자·SP 를 이 Spec 작성만으로 바꾸지 않는다.
>
> `FIN-I04` 는 Financial Service 소관(김민서)이지만 `AI-14` 없이는 존재 이유가 없으므로 391 안에서 함께 만들고, 계약 `READY` 승인은 제공자에게 받는다.

이전 Spec:
- [2026-09-08-ai-tool-gateway.md](2026-09-08-ai-tool-gateway.md) — Tool Registry · Capability · Gate (동결)
- [2026-09-09-diagnostics-summary-controller.md](2026-09-09-diagnostics-summary-controller.md) — `/internal` 엔드포인트 패턴 (동결)
- [2026-09-09-chatbot-answer-orchestration.md](2026-09-09-chatbot-answer-orchestration.md) — `AI-11` 오케스트레이션 (미병합, `!53`)

근거 Requirement: `FR-AI-014` · `FR-AI-016` · `FR-AI-017` · `FR-AI-018` · `FR-AI-019` · `FR-AI-021` · `BR-020` · `BR-044` · `BR-045` · `NFR-007` · `NFR-034`

근거 결정: [`OQ-013`](../open-questions.md) (문맥 전달) · `OQ-014` (`twinVersion` 의 정체) · `OQ-020` (기준 버전 전달) · **`OQ-026`** (이 Spec 이 만든다 — `basis` 의 출처와 `stale` 의 뜻)

관련 API:
- `AI-14` 질의 가능 범위 조회 (`REVIEW` · 고대영) — 구현
- `FIN-I04` Twin 기준 버전 조회 — **신설**
- `AI-11` 질문 전송 — 소비자. 계약 변경 없음

관련 Event: 없음

요구사항과 차이: `OQ-026` 참조 (`basis.stale` 의 정의가 구현 가능한 형태가 아니었다)

API 변경 여부: **있음** — `FIN-I04` 신설, `AI-14` 계약 정정

Event Contract 변경 여부: 없음

---

## 1. 왜 지금 이것인가

`AI-11`(챗봇)은 구현이 끝났고 테스트도 통과한다. 그런데 **아무도 부를 수 없다.**

```
ChatQuestionController.java:71
    long twinVersion = request.requireTwinVersion();   // 없으면 400
```

`OQ-020` 이 `expectedBasis.twinVersion` 을 필수로 확정했고, 그 값의 출처를 `AI-14` 로 지정했다 (`AI-14` §5 — "`basis` 를 `AI-11` 의 `expectedBasis` 로 그대로 전달한다"). `AI-14` 가 없으면 챗봇 전체가 도달 불가능하다.

> [!IMPORTANT]
> **`OQ-020` 의 `BR-020` 인용이 틀렸다** (2026-09-10 확인, `OQ-026` 에 정정 기록). `BR-020` 원문은 "장기 Job 은 시작 시점 Twin 버전으로 완료한다"이며 "서버가 최신을 해석하지 않는다"가 아니다. `FIN-I01` 은 계약상 `latest` 를 허용한다 (`api-spec/internal/financial.md` §1).
> 
> `FIN-I04` 가 여전히 필요한 이유는 다르다 — `FIN-I01` 은 **제공자가 없고**, 돌려주는 것이 반복 흐름·예정 흐름·잔액까지 담은 **계산 입력 전체**이며, `base_twin_version_id`(PK) → `version_no` 변환을 하지 않는다.

### `OQ-020` 이 남긴 구멍

`OQ-020` 의 결정문은 이렇게 끝난다.

> 남은 개선 여지는 `409` 왕복뿐이다. 조회 전에 버전을 대조하려면 "최신 버전만 돌려주는" 계약이 따로 필요한데, **지금 그것을 만들 이유가 없다**

**이 문장은 `AI-14` 가 그 값을 이미 안다고 전제했다. 그 전제가 틀렸다.** `AI-14` 도 Simulation Service 소관이고, Simulation 은 `financial` 스키마를 읽을 수 없다 (CLAUDE.md §6). 즉 "최신 버전만 돌려주는 계약"은 `409` 왕복을 줄이는 선택적 최적화가 아니라 **`AI-14` 의 전제 조건**이다.

`OQ-026` 에 이 사실을 기록하고 `FIN-I04` 를 만든다.

---

## 2. 목표

챗봇 화면 진입 시 한 번 호출해서 **무엇을 물어볼 수 있는지**와 **어느 기준 시점인지**를 돌려준다. 서버 상태를 만들지 않는다 (`FR-AI-021`, `BR-044`).

```
FE 챗봇 진입
   │
   ├─→ [AI-14] GET .../ai/context?scenarioId=...
   │        │
   │        ├─→ ChatScenarioResolver   (simulation 스키마 — 자기 소유)
   │        │       계획 존재·권한·최신 버전·base_twin_version_id
   │        │
   │        └─→ [FIN-I04] GET /internal/stores/{id}/twin-basis?versionId=...
   │                 (financial 스키마 — 소유자만 읽는다)
   │                 최신 version_no · as_of_at · 요청 버전의 번호
   │
   │   ← { retention, retentionNotice, basis, capabilities[], suggestedQuestions[] }
   │
   └─→ [AI-11] POST .../ai/questions   { expectedBasis: <위 basis 그대로> }
```

---

## 3. 구현 범위

| 서비스 | 항목 | 위치 |
|---|---|---|
| Financial | `FIN-I04` — 최신 확정 Twin 의 `version_no`·`as_of_at`·`source_synced_at`, 그리고 (선택) 지정한 `twin_version_id` 의 번호 | `financial/ai/basis/**` |
| Simulation | `AI-14` — `GET /internal/stores/{storeId}/ai/context` | `simulation/ai/chat/**` |
| Simulation | `CapabilityResolver` 확장 — 상태와 함께 `reasonCode` 를 산출 | 기존 파일 |
| Simulation | `ChatScenarioResolver` 확장 — 최신 버전 **행**의 `base_twin_version_id`·`created_at`·`name` 반환 | 기존 파일 |
| Simulation | `suggestedQuestions` 생성 — `AVAILABLE` 인 기능만으로 | `simulation/ai/chat/application` |

### 패키지를 `ai/context` 가 아니라 `ai/chat` 에 둔다

이 Spec 의 초안은 Simulation 쪽을 `ai/context` 로 적었다. 구현하면서 `ai/chat` 으로 바꿨다.

`AI-14` 와 `AI-11` 은 **같은 기능의 두 반쪽**이다 — Jira `S15P21A308-391` 이 둘을 "Controller 2개" 로 한 작업에 묶었고, `CapabilityResolver`·`ChatScenarioResolver` 를 공유하며, `AI-14` 의 응답이 그대로 `AI-11` 의 요청이 된다. 두 패키지로 쪼개면 `ai/context` 가 `ai/chat` 의 내부 타입 3개를 import 하게 되고, 하네스의 기능 우선 배치(`{서비스}/{기능}/{역할}`)와 어긋난다.

Financial 쪽은 반대다. `FIN-I04` 는 `FIN-I02`(`ai/context`)와 소비자만 같을 뿐 읽는 테이블도 책임도 다르므로 `ai/basis` 로 분리했다.

## 4. 제외 범위

- **Gateway 라우팅.** 공개 경로 `/api/v1/businesses/{businessId}/stores/{storeId}/ai/context` 는 라우팅 계층 몫이고 그 계층이 아직 없다. `FIN-I03`·`AI-11` 과 같은 상태다.
- **`COMMERCIAL_AREA_READ` Adapter** — `INF-001`(김민서). 계약상 `CAPABILITY_NOT_INTEGRATED` 로 안내만 한다.
- **`FE-024` 화면** — 별도 업무.
- **실데이터 E2E** — §11 참조.
- **`AI-06`·`AI-07`** — 결과 설명·이상변화 설명. 별도 Spec.

---

## 5. 핵심 설계

### 5.1 `FIN-I04` 는 숫자를 주지 않는다

돌려주는 것은 **버전 번호와 시각뿐**이다. 잔액·매출을 하나라도 담으면 `FIN-I01`(계산 입력)·`FIN-I02`(설명 근거)와 책임이 겹치고, "어느 계약으로 무엇을 받는가"가 다시 흐려진다.

`AI-14` 는 금액을 표시하지 않는 화면이므로 이걸로 충분하다.

### 5.2 `versionId` 를 선택 파라미터로 받는 이유 — `OQ-014` 의 잔여물

`simulation.scenario_version.base_twin_version_id` 는 **내부 PK 만 들고 있고 버전 번호가 없다.** 그래서 Simulation 은 "이 계획이 딛고 선 Twin 이 최신보다 낮은가"를 스스로 판정할 수 없다.

`FIN-I04` 가 PK → 번호 변환을 함께 해 준다. 두 책임을 한 엔드포인트에 두는 것은 **둘 다 "이 매장 Twin 버전들의 메타데이터"** 이기 때문이고, 왕복을 하나로 줄여 챗봇 진입 지연을 낮춘다.

**`stale` 판정 자체는 Financial 이 하지 않는다.** Financial 은 시나리오를 모른다. 두 숫자를 주고, 비교는 Simulation 이 한다.

### 5.3 `basis.stale` 의 뜻 — `OQ-026`

계약의 정의는 "최신 Twin 보다 오래됐는지"다. 그런데 `AI-14` 는 **항상 최신을 고정**하므로, 글자 그대로 읽으면 이 필드는 언제나 `false` 이고 프런트 처리(§4 — "`stale=true` 이면 오래된 기준임을 표시")는 도달할 수 없는 분기가 된다.

의미가 성립하는 유일한 읽기는 **`basis` 전체(Twin + Scenario)가 최신 Twin 보다 오래됐는가**다.

```
stale = (scenarioId 를 지정했고) && (그 계획의 base twin version < 최신 twin version)
```

계획을 지정하지 않으면 `basis` 는 최신 Twin 그 자체이므로 `false` 다.

이 판정은 사용자에게 실제로 쓸모가 있다 — "이 계획의 숫자는 3주 전 자료로 계산됐다"를 알리고 `RES-04` 재평가로 유도한다.

### 5.4 `capabilities[].reasonCode` 매핑

계약이 값을 6개로 못박았다 (`CapabilityReason`). 늘리지 않는다.

| 기능 | 조건 | status | reasonCode |
|---|---|---|---|
| `STORE_FINANCIAL_READ` | Tool 등록됨 | `AVAILABLE` | `null` |
| `STORE_FINANCIAL_READ` | Tool 미등록 (Financial 미연동) | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |
| `PLAN_RESULT_READ` | `scenarioId` 지정 + 계획 존재 | `AVAILABLE` | `null` |
| `PLAN_RESULT_READ` | `scenarioId` 미지정 | `UNAVAILABLE` | `NO_DATA_AVAILABLE` |
| `COMMERCIAL_AREA_READ` | Adapter 없음 (현재) | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |

> `scenarioId` 미지정에 `NO_DATA_AVAILABLE` 을 쓰는 것은 정확한 대응이 아니다. 계약의 6개 값 중 "조회할 대상을 지정하지 않았다"에 해당하는 것이 없다. 값을 늘리면 프런트가 모르는 코드를 받게 되므로, **가장 가까운 값을 쓰고 이 한계를 여기 적는다.** `AI-14` 계약에도 같은 표를 넣는다.

`DEGRADED` 는 현재 어떤 경로에서도 나오지 않는다. Enum 에는 남기되 산출하지 않는다 — 외부 Adapter 가 붙으면 그때 쓴다.

**`asOf`**: `STORE` 는 Twin 의 `as_of_at`, `PLAN` 은 계획 버전의 `created_at`, `EXTERNAL` 은 `null`.

### 5.5 `suggestedQuestions`

`AVAILABLE` 인 기능만으로 만든다 (`AI-14` §5). **LLM 을 부르지 않는다** — 진입 화면이 20초를 기다릴 이유가 없고, 추천 질문은 창의성이 필요한 대상이 아니다. 기능 조합별 고정 문안을 코드에 둔다.

| 가용 조합 | 질문 |
|---|---|
| `STORE` | "지난달 대비 재료비가 얼마나 늘었어?" · "최근 3개월 순현금흐름은 어때?" |
| `PLAN` | "이 계획에서 가장 위험한 달은 언제야?" · "이 계획대로 하면 잔액이 언제 가장 낮아?" |
| `EXTERNAL` | (Adapter 없음 — 현재 없음) |

### 5.6 무상태 — 반복 호출이 아무것도 만들지 않는다

`SELECT` 만 한다. `INSERT`·`UPDATE` 가 없고 트랜잭션 경계도 읽기 전용이다. 멱등성 키를 쓰지 않는다 — 만들 레코드가 없으므로 중복될 것도 없다 (`FR-AI-021`).

### 5.7 `retention` 은 상수다

`SESSION_ONLY` 하나뿐이며 설정으로 바꿀 수 없다. 설정 가능하게 만들면 `BR-044`("대화 내역을 서버에 저장하지 않는다")가 배포 설정에 달린 것이 된다.

---

## 6. API 영향

### 6.1 `FIN-I04` (신설)

```
GET /internal/stores/{storeId}/twin-basis?versionId={twinVersionId}
```

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` (`common.md` §13.2)

| 필드 | 설명 | 타입 |
|---|---|---|
| `latest.twinVersion` | 최신 확정 Twin 의 `version_no` | number |
| `latest.asOf` | 그 버전의 기준 시각 | datetime |
| `latest.sourceSyncedAt` | 원천 동기화 시각. 없으면 `null` | datetime |
| `requested` | `versionId` 를 준 경우만. 아니면 `null` | object |
| `requested.twinVersion` | 그 PK 의 `version_no` | number |
| `requested.asOf` | 그 버전의 기준 시각 | datetime |

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | `versionId` 가 양수가 아님 |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락·형식 오류 (fail-closed) |
| `404` | `RESOURCE_NOT_FOUND` | 경로 `storeId` 와 `X-Store-Id` 불일치, 또는 `versionId` 가 이 매장 Twin 의 것이 아님 |
| `409` | `TWIN_NOT_READY` | 확정 Twin 이 없다 |

타임아웃 3초. `FIN-I02` 와 같다.

> `versionId` 가 남의 매장 것이면 `404` 다. "존재하지만 당신 것이 아니다"를 구분해 알려주지 않는다 (공통규약 §13.4).

### 6.2 `AI-14` (계약 정정)

| 항목 | 현재 문서 | 정정 |
|---|---|---|
| `capabilities[].code` 설명 | "내부 Tool 이름을 노출하지 않음" — 예시는 `STORE_FINANCIAL_READ` (내부 `ToolCode` 와 동일) | 규칙을 실제 설계에 맞춘다. `CapabilityCode` 는 **공개 기능 코드**이고 내부 `ToolCode` 와 1:1 이 아니다 (`PLAN_RESULT_READ` ← `SCENARIO_READ` + `SIMULATION_RESULT_READ`). 이름이 겹치는 것은 우연이며, 겹침 자체가 계약 위반은 아니다. 문구를 "내부 Tool 목록·이름 체계를 그대로 노출하지 않는다"로 고친다 |
| `basis.stale` | "최신 Twin 보다 오래됐는지" | §5.3 의 정의로 명확히 한다 |
| `reasonCode` | 6개 값 나열만 | §5.4 의 매핑 표를 추가 |
| 오류표 | `401`·`404`·`409` | `403` 을 쓰지 않는 이유를 `FIN-I03` 과 같게 명시 |

`AI-11` 계약은 바뀌지 않는다.

## 7. DB 영향

**없음.** Migration 없음. 읽는 컬럼은 전부 기존이다.

| 스키마 | 테이블 | 컬럼 | 읽는 서비스 |
|---|---|---|---|
| `financial` | `financial_twin`, `financial_twin_version` | `version_no`, `as_of_at`, `source_synced_at`, `business_id`, `store_id` | Financial (소유자) |
| `simulation` | `scenario`, `scenario_version` | `public_id`, `business_id`, `store_id`, `version_no`, `base_twin_version_id`, `created_at` | Simulation (소유자) |

**각 서비스가 자기 스키마만 읽는다.** 교차 조회 없음 (CLAUDE.md §6).

## 8. Event 영향

없음.

---

## 9. 예외 상황

| 상황 | 동작 |
|---|---|
| 확정 Twin 없음 | `409 TWIN_NOT_READY`. **빈 `basis` 로 `200` 을 주지 않는다** — 그 응답을 `AI-11` 에 넘기면 근거 없는 버전으로 답하게 된다 |
| `FIN-I04` 타임아웃·5xx | `AI-14` 는 `503 AI_UNAVAILABLE`. `basis` 없이 화면을 열면 질문을 보낼 수 없으므로 **부분 성공이 없다**. `AI-11` 의 "조회 실패해도 답한다"와 다른 이유: 저쪽은 답변의 일부가 빠지는 것이고 이쪽은 진입 자체가 불가능하다 |
| `scenarioId` 가 없거나 남의 것 | `404 RESOURCE_NOT_FOUND` (`403` 아님) |
| `scenarioId` 는 유효한데 계획 버전이 하나도 없음 | `PLAN_RESULT_READ` 만 `UNAVAILABLE` + `NO_DATA_AVAILABLE`. 전체 실패 아님 |
| Financial 미연동 (`base-url` 미설정) | 빈이 없다. `STORE_FINANCIAL_READ` 가 `CAPABILITY_NOT_INTEGRATED` 이고, `basis` 를 만들 수 없으므로 `503`. **`@ConditionalOnExpression` 으로 공백 문자열을 "미설정"으로 판정한다** — `@ConditionalOnProperty` 는 빈 문자열을 "설정됨"으로 본다 (`2026-09-09-chatbot-answer-orchestration.md` §E12 에서 확인) |
| 헤더 누락·형식 오류 | `401`. fail-closed (`FIN-I03` 과 동일) |
| 경로 `storeId` ≠ `X-Store-Id` | `404` |

---

## 10. 테스트 기준

### 정상 흐름
- `scenarioId` 없이 호출 → `200`, `basis.twinVersion` = 최신, `basis.scenarioVersion` = `null`, `stale=false`
- `scenarioId` 지정 + 계획이 최신 Twin 기반 → `stale=false`, `capabilities` 에서 `PLAN_RESULT_READ` = `AVAILABLE`
- `scenarioId` 지정 + 계획이 낡은 Twin 기반 → `stale=true`
- `retention` 이 항상 `SESSION_ONLY`, `retentionNotice` 가 비어 있지 않다
- `suggestedQuestions` 에 `UNAVAILABLE` 기능을 유도하는 질문이 없다
- 같은 요청을 3회 반복해도 `simulation`·`financial` 어느 테이블에도 행이 늘지 않는다

### 실패 흐름
- 확정 Twin 없음 → `409 TWIN_NOT_READY`
- `FIN-I04` 타임아웃 → `503 AI_UNAVAILABLE`
- 타 사업장 `scenarioId` → `404`
- 헤더 누락·`0`·음수·비숫자 → `401`
- 경로/헤더 `storeId` 불일치 → `404`
- `FIN-I04` 에 타 매장 `versionId` → `404`

### Edge
- 최신 Twin 과 계획의 base twin 이 **같은 번호** → `stale=false` (경계)
- 계획 버전이 여럿일 때 최신 버전의 `base_twin_version_id` 를 쓴다 (`MAX(version_no)` 행)
- 응답에 내부 `ToolCode` 이름(`SCENARIO_READ`·`SIMULATION_RESULT_READ`)이 없다
- 응답에 내부 PK(`scenario_id`·`twin_version_id`)가 없다
- 시각에 `+09:00` offset 이 있다

### 실행

```bash
./gradlew :financial-service:test :simulation-service:test --rerun-tasks --console=plain
```

### 실제로 작성한 테스트 (2026-09-10)

| 테스트 | 건수 | 무엇을 막는가 |
|---|---|---|
| `TwinBasisReaderTest` (Testcontainers) | 11 | 최신 버전 선택이 **삽입 순서가 아니라 `version_no` 순서**인가 · 사업장·매장 격리 · PK→번호 변환 · 조회 전용 |
| `TwinBasisControllerTest` (MockMvc) | 10 | fail-closed `401` · 매장 불일치 `404` · `409` · **응답에 금액·내부 PK 없음** |
| `RestTwinBasisClientTest` (HttpServer) | 14 | 헤더 5종 전달 · `versionId` 쿼리 · `404`/`409`→`TwinNotReady` · `5xx`→`Unavailable` · 예외에 본문 미포함 · 배선 조건 |
| `QueryContextServiceTest` | 20 | **`stale` 5분기** · 기능×사유 전수 · 추천 질문 · Twin 조회 전에 계획을 끊는가 |
| `QueryContextControllerTest` (MockMvc) | 13 | 응답 모양 · `retention` 상수 · 내부 이름 미노출 · 반복 조회 동일 |
| `ChatScenarioResolverTest` (Testcontainers) | 11 | **SQL 회귀** — `MAX`+`GROUP BY` → `ORDER BY`+`LIMIT` 변경. 격리 3종 |

`ChatScenarioResolverTest` 는 이 작업이 만든 것이 아니라 **원래 없던 공백**을 메운 것이다. 그 클래스는 `AI-11` 도 쓰는데 유일한 사용처에서 mock 으로 대체돼, 격리 SQL 이 한 번도 DB 로 검증되지 않았다.

---

## 11. 이 Spec 으로 완료되지 않는 것

**실데이터로 동작하지 않는다.** `backend/financial-service/.../financial/twin/` 은 빈 패키지다 — Twin 을 **읽는** 코드는 이제 5개가 되지만 **쓰는** 코드는 여전히 0개다 (`TWIN-01~06`·`BE-018`, 김민서).

따라서 `FIN-I04` 는 항상 `409 TWIN_NOT_READY` 를 돌려주고, `AI-14` 는 항상 `503` 이며, 챗봇은 여전히 도달 불가능하다. **검증은 Testcontainers 픽스처를 직접 넣는 데까지다.**

이 Spec 의 완료 판정은 "계약과 코드가 맞고 픽스처 테스트가 통과한다"까지이며, "챗봇이 실제로 답한다"가 아니다. MR·Jira 에 같은 문장을 적는다.

남은 것:
- Gateway 라우팅 (`AI-11`·`AI-14`·`AI-15` 공개 경로) — 담당 미정, 이슈 신설 필요
- `FE-024` 화면
- `COMMERCIAL_AREA_READ` Adapter (`INF-001`)
