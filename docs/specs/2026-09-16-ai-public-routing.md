# AI 기능 4종의 Gateway 공개 라우팅

| 항목 | 내용 |
| --- | --- |
| Jira | `S15P21A308-443` |
| 담당자 | 고대영 |
| Story Point | 3 |
| 작성일 | 2026-09-16 |
| 선행 작업 | `S15P21A308-418`(공통 계층, 완료) · `S15P21A308-438`(REC 라우팅, 완료) |
| 관련 요구사항 | `NFR-011` · `FR-AI-013` · `FR-AI-014` · `NFR-034` |
| 계약 | `docs/api-spec/endpoints/ai.md` `[AI-06]` `[AI-11]` `[AI-14]` `[AI-15]` |

---

## 배경

AI 기능 4종의 백엔드는 구현·검증이 끝났는데 **프런트가 호출할 주소가 없다.** 네 컨트롤러가
전부 `ApiPaths.INTERNAL` 아래에만 있다.

| 업무 | 내부 경로 | 서비스 |
| --- | --- | --- |
| `AI-14` 질의 가능 범위 | `GET /internal/stores/{storeId}/ai/context` | Simulation |
| `AI-11` 질문 전송 | `POST /internal/stores/{storeId}/ai/questions` | Simulation |
| `AI-06` 결과 설명 | `GET /internal/stores/{storeId}/simulation-results/{resultId}/explanation` | Simulation |
| `AI-15` 진단 요약 | `GET /internal/stores/{storeId}/diagnostics/summary` | **Financial** |

Gateway 의 `*GatewayController` 는 auth · business · notification · recurring · importfile
다섯 개뿐이고 AI 것이 없다. `FE-024`·`FE-024-1`·`FE-024-2` 세 이슈가 전부 여기 막혀 있다.

---

## 목표

네 경로를 Gateway 를 통해 열되, **Gateway 가 금융 판단을 하지 않는다.** 인증·Ownership 만
판정하고 응답 본문은 그대로 전달한다.

---

## 구현 범위

1. `AiGatewayController` — 네 공개 경로.
2. `RestAiClient` — 내부 호출. Simulation 3개, Financial 1개.
3. 오류 허용 목록 — 계약이 정한 코드만 통과시키고 나머지는 `SERVICE_UNAVAILABLE` 로 덮는다.
4. Gateway `ErrorCode` 에 `RESULT_NOT_FOUND`·`EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW` 추가.

## 제외 범위

- **`AI-12`·`AI-13`(대화 상세·목록).** 챗봇 대화를 서버에 저장하지 않기로 한 뒤
  (`FR-AI-021`·`BR-044`) `AI-10` 은 `DEPRECATED` 다. 저장하지 않는 대화의 목록을 여는 것은
  없는 자원을 여는 것이다.
- **응답 본문 재가공.** 아래 §핵심 설계 2.
- **`SIM-0x`·`OPT-0x`·`CARD-0x` 공개 라우팅.** 다른 담당의 몫이다.

---

## 핵심 설계

### 1. Gateway 가 먼저 끊지 않는다

이 네 개는 **LLM 을 동기로 기다리는 경로**다. 계약이 예산을 정해 두었다.

| 업무 | 하류 예산 | 근거 | Gateway 읽기 상한 |
| --- | --- | --- | --- |
| `AI-11` | 40초 | `ResponseBudget.TOTAL` | **45초** |
| `AI-15` | 25초 | `DiagnosticsSummaryService.BUDGET` | **30초** |
| `AI-06` | 계약 예산 없음. 생성 15초 + 재생성 8초 | `AiServiceExplanationNarrator` | **30초** |
| `AI-14` | 없음 — DB 조회뿐 | — | **15초** |

**Gateway 상한이 하류 예산보다 짧으면 안 된다.** 짧으면 하류는 예산 안에 성공했는데 Gateway
가 먼저 끊어 사용자는 실패를 본다. 게다가 LLM 호출 비용은 이미 지불된 뒤다.

반대로 무한정 길게 두지도 않는다. 하류가 예산을 넘겨 응답하지 않는 상황은 하류의 결함이고,
그때는 Gateway 가 커넥션을 붙잡고 있을 이유가 없다. **예산 + 여유분**이 맞는 값이다.

### 2. 응답을 재가공하지 않는다

`JsonNode` 로 받아 그대로 내린다. Gateway 에 DTO 를 만들지 않는다.

계약 정본이 둘이 되기 때문이다. `AI-11` 응답의 `metrics[].sourceIds` 가 `sources[].sourceId`
를 가리키는 것 같은 내부 일관성은 하류가 이미 지킨다 — Gateway 가 자기 DTO 로 옮겨 담으면
필드 하나를 빠뜨려도 **컴파일도 테스트도 통과하고** 화면에서만 근거 배지가 사라진다.

이것은 `CLAUDE.md` §5 의 "Gateway 는 금융/시나리오 계산을 하지 않는다"와 같은 선이다.

**다만 공개 명세에 `JsonNode` 를 그대로 노출하지 않는다.** springdoc 이 Jackson 의 내부 구조
(`isArray`·`isBigDecimal` …)를 스키마로 적고, CI 가 그것으로 프런트 타입을 생성한다 —
**계약에 없는 Java 구현 세부가 프런트 타입이 된다.**

더 나쁜 것은 **그 속성 순서가 생성할 때마다 바뀐다**는 점이다. 리플렉션이 돌려주는 메서드
순서에 보장이 없기 때문이다. CI 의 `contract` job 은 재생성한 `schema.d.ts` 를
`git diff --exit-code` 로 판정하므로, **API 를 하나도 바꾸지 않은 MR 도 무작위로 떨어졌다.**

```
run 1: array empty null float string missingNode
run 2: array empty null float container boolean
run 3: array empty null float nodeType bigDecimal
```

**컨트롤러마다 애노테이션으로 막지 않는다.** 그렇게 하면 컨트롤러가 늘 때마다 다시 새어
나간다 — 실제로 그렇게 됐다. `REC` 를 막아 놓았더니 `CARD`(`S15P21A308-300`)가 들어오며
되살아났다. 명세를 만드는 **마지막 단계에서 한 번 지우는 것**이 유일하게 새지 않는 자리다.

`JsonNodeSchemaCustomizer`(`OpenApiCustomizer`, `LOWEST_PRECEDENCE`)가 그 일을 한다. 다른
customizer 가 `$ref` 를 이름 붙은 스키마로 바꾼 뒤에 남은 것만 정리한다. 런타임은 건드리지
않는다 — 응답은 여전히 하류에서 받은 것을 그대로 전달한다.

### 3. 오류는 허용 목록으로만 통과시킨다

하류 오류를 그대로 흘리면 내부 구조가 새어 나간다. 계약이 각 업무에 정해 둔 코드만 통과시키고
나머지는 `SERVICE_UNAVAILABLE` 로 덮는다 (`REC-01~03` 과 같은 방식).

| 업무 | 통과시키는 코드 |
| --- | --- |
| `AI-06` | `RESULT_NOT_FOUND`(404) · `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW`(409) · `VALIDATION_ERROR`(400) |
| `AI-11` | `RESOURCE_NOT_FOUND`(404) · `VALIDATION_ERROR`(400) · `AI_UNAVAILABLE`(503) |
| `AI-14` | `RESOURCE_NOT_FOUND`(404) |
| `AI-15` | `TWIN_NOT_READY`(409) · `VALIDATION_ERROR`(400) · `AI_UNAVAILABLE`(503) |

**코드 이름이 같아도 상태 코드가 다르면 덮는다.** 같은 이름이 서로 다른 상태로 쓰이면
어느 쪽이 맞는지 알 수 없고, 그때 추측하면 클라이언트의 재시도 판단이 틀어진다.

### 4. `AI` 장애는 오류가 아니다

`AI-06`·`AI-15`·`AI-11` 은 AI 가 죽어도 **`200` 에 상태값**(`UNAVAILABLE`/`DISCARDED`)으로
답하도록 설계돼 있다 (`OQ-016` RESOLVED). Gateway 가 그 `200` 을 보고 `5xx` 로 바꾸지
않는다 — 숫자는 확정돼 있고 화면은 그 숫자를 보여줘야 한다.

`503 AI_UNAVAILABLE` 은 **응답 예산 초과일 때만** 하류가 낸다. 그건 그대로 전달한다.

### 5. 경로 값은 보내기 전에 검증한다

`resultId`(`res_…`)·`scenarioId`(`scn_…`)는 내부 호출 URL 에 들어간다. 형식을 먼저 확인하고
어긋나면 `400` 이다 — 하류까지 가서 `404` 를 받는 것보다 낫고, 경로 조작을 Gateway 에서
끊는다 (`REC-01~03` 의 `segment()` 와 같은 관례).

---

## API 영향

**계약 변경 없음.** `docs/api-spec/endpoints/ai.md` 가 이미 이 네 경로를 공개 경로로 적고
있다. 지금까지 그 주소에 아무것도 없었을 뿐이다.

## DB 영향

없음. **Gateway 는 DB 커넥션을 갖지 않는다** (`NFR-011`, `CLAUDE.md` §5).

## Event 영향

없음.

---

## 예외 상황

1. **권한 캐시 miss + Auth 장애** — 공통 계층이 fail-closed(5xx)로 처리한다. DB fallback 하지 않는다.
2. **하류 서비스 미기동** — `SERVICE_UNAVAILABLE`. 스택트레이스를 내보내지 않는다.
3. **타 사업장·타 매장** — `404`. `403` 을 쓰지 않는다 — 자원 존재를 알려주지 않는다 (공통규약 §13.4).
4. **하류가 내부 PK 를 담아 보낸다** — Gateway 가 고칠 수 없다. 하류의 결함이고 `AI-06` 은
   `S15P21A308-421` 에서 그 경로를 이미 막았다.
5. **`AI-11` 본문이 크다** — `history` 최근 10턴·4000자는 하류가 검증한다. Gateway 는 세지 않는다 —
   두 곳에서 세면 한계가 어긋난다.

---

## 테스트 기준

### 정상 흐름

1. 네 경로가 각각 내부 경로로 전달되고 응답이 그대로 내려온다.
2. `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id` 가 내부 ID 로 채워진다.
3. 외부가 보낸 `X-Business-Id` 헤더를 **쓰지 않는다** (위조 차단).
4. `AI-15` 는 Financial, 나머지 셋은 Simulation 으로 간다.

### 실패 흐름

5. 타 사업장·타 매장 → `404`, 내부 호출이 **일어나지 않는다**.
6. 허용 목록 밖 오류 → `503 SERVICE_UNAVAILABLE` (하류 코드가 새지 않는다).
7. 하류 무응답 → `503`.

### Edge Case

8. 하류가 `200` + `explanationStatus=UNAVAILABLE` → Gateway 도 `200`.
9. `resultId` 형식 오류 → `400`, 내부 호출이 일어나지 않는다.
10. `AI-06` `409 EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW` 가 그대로 전달된다.

### 역돌연변이 — 테스트가 실제로 잡는지

- 오류 허용 목록을 없애 모든 코드를 통과시킨다 → 6번이 실패해야 한다.
- `AI-15` 를 Simulation 으로 보낸다 → 4번이 실패해야 한다.

### 실행 명령

```
./gradlew :gateway-api:test
./gradlew test
```

---

## Living Document — 팀 확인 후 수정

없다. 계약이 이미 이 네 경로를 공개 경로로 적고 있다.
