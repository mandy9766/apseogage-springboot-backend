# requestId 로그 연결 — 감사 로그가 실제로 추적 가능해지도록

작성일: 2026-09-10

Jira: [S15P21A308-341](https://ssafy.atlassian.net/browse/S15P21A308-341) (Sprint 3) — `[BE-037-2] AI 요청·응답 검증·마스킹·감사 로그 구현` · 고대영

> **리뷰 요청 대상: 박재명 (`INF-006` 관측성 소유).**
> 이 Spec 은 `341` 의 "감사 로그" 완료 조건을 채우다가 **5개 서비스 전부의 로그 설정을
> 건드리게 된 경위**를 남긴다. 내 담당(`AI-004`/`BE-037`) 밖으로 나간 변경이므로
> 관측성 소유자가 판단할 수 있게 근거를 적는다. §6 이 확인 요청 항목이다.

이전 Spec:
- [2026-09-08-ai-tool-gateway.md](2026-09-08-ai-tool-gateway.md) — `ToolAuditLogger` 를 도입한 Spec (동결)
- [2026-09-10-ai-boundary-validation.md](2026-09-10-ai-boundary-validation.md) — `341` 1·2차: 오류 반사 차단 · 자유 텍스트 마스킹 (동결, `!63`)

근거 Requirement:
- `NFR-024` (관측성) — "Sync·Import·Simulation·AI 영향 요약·결과 설명의 성공·실패를 추적해야 한다. **검증 방법: requestId로 로그 연결**"
- `FR-AI-015` — "영향 요약·Tool 결과 검증·결과 설명 단계를 각각 추적해야 한다. **단계별 상태·지연·오류를 요청 ID로 확인한다.**"
- `NFR-006` (보안) — "계좌번호·개인정보를 화면·**로그**에서 마스킹해야 한다."
- `FR-AI-019` — "요청·응답 로그에서 민감정보가 노출되지 않는다."

관련 API: 없음

관련 Event: 없음

요구사항과 차이: 없음

API 변경 여부: 없음

Event Contract 변경 여부: 없음

DB 변경 여부: 없음

---

## 1. 무엇이 잘못돼 있었나

### 1-1. requestId 가 로그에 한 글자도 찍히지 않았다

`ToolAuditLogger` 는 주석에 이렇게 적어 두고 있었다.

> `requestId` 는 `RequestIdFilter` 가 MDC 에 넣어둔 값이 **로그 패턴으로 따라온다.**
> 그래서 여기서 다시 찍지 않는다 — 중복이면 그 중 하나가 틀릴 수 있다.

**그 패턴이 존재하지 않았다.** 확인한 것:

| 확인 항목 | 결과 |
|---|---|
| `backend/*/src/main/resources/logback*.xml` | **없음** (5개 서비스 전부) |
| `application.yml` 의 `logging:` 절 | **없음** (5개 서비스 전부) |
| `micrometer-tracing` 의존성 | **없음** — Boot 의 `LOG_CORRELATION_PATTERN` 이 빈 문자열로 남는다 |
| Spring Boot 기본 콘솔 패턴의 MDC 출력 | **하지 않는다** |

즉 `RequestIdFilter` 는 MDC 에 값을 **넣고만** 있었고, 아무도 그것을 읽지 않았다.
`NFR-024` 의 검증 방법이 "requestId로 로그 연결"인데 **연결할 값이 로그에 없었다.**

`341` 완료 조건 "마스킹·오류·**감사 로그** 테스트를 MR 에 기록"을 채우려고 감사 로그를
들여다보다 발견했다. 감사 로그 코드 자체는 멀쩡했고, 그 로그가 쓸모 있으려면 필요한
**바깥쪽 설정**이 없었다.

### 1-2. 같은 종류의 공백이 이번 스프린트에서 세 번째다

| # | 무엇 | 단위 테스트 | 실제 동작 |
|---|---|---|---|
| 1 | `apseogage.ai.base-url` (`!57`) | 통과 | **챗봇이 LLM 을 한 번도 호출할 수 없었다** — 설정 키 미선언 + compose 미주입 |
| 2 | `logging.pattern.correlation` (이 Spec) | 통과 | **감사 로그에 requestId 가 없었다** |
| 3 | `ToolExecutor` 의 MDC 전파 | **테스트 없음** | 동작은 했으나 지워져도 아무도 몰랐다 (2 때문에 어차피 안 찍혔다) |

공통점은 **"코드는 맞는데 그 코드를 실제로 동작시키는 배선이 없다"** 이다.
단위 테스트는 배선을 보지 않으므로 전부 통과한다. 그래서 이번에는 **배선이 사라지면
실패하는 테스트**를 함께 넣었다 (§7).

## 2. 목표

`FR-AI-015` · `NFR-024` 가 요구하는 **"requestId 로 로그를 연결한다"** 를 실제로
성립시킨다. 설정값이 선언돼 있다는 것으로 끝내지 않고, **로그 줄에 값이 찍히는 것**까지
테스트로 고정한다.

## 3. 구현 범위

**설정 (5개 서비스)**

`backend/{auth-service,financial-service,gateway-api,notification-service,simulation-service}/src/main/resources/application.yml`

```yaml
logging:
  pattern:
    correlation: "[${spring.application.name:-},%X{requestId:--}] "
```

각 파일에 **왜 이 설정이 필요한지** 주석으로 남겼다. 설정 한 줄만 있으면 다음 사람이
"기본값이면 되지 않나" 하고 지운다.

**테스트 (4개)**

| 테스트 | 무엇을 고정하는가 |
|---|---|
| `common/web/RequestIdLoggingTest` (신규, 3건) | 표준 출력을 가로채 **실제 로그 줄**에 requestId 가 찍히는지 · MDC 가 비면 `-` 인지 · `application.yml` 이 그 패턴을 선언하는지 |
| `ai/toolgateway/ToolAuditLoggerTest` (신규, 9건) | 감사 로그가 남기는 것과 **남기지 않는 것** |
| `ai/toolgateway/ToolExecutorTest$Traceability` (추가, 2건) | requestId 가 Tool 실행 **스레드 경계**를 넘는지 · 풀 스레드에 앞 요청 ID 가 남지 않는지 |
| `ai/chat/ChatQuestionControllerTest$NoInternalLeak` (추가, 3건) | **오류 응답 본문**에 내부 Tool 이름·SQL·예외 스택이 없는지 |

## 4. 제외 범위

- **로그 수집·검색 인프라** (ELK / Loki 등). 이 Spec 은 로그 줄에 값을 넣는 데까지다.
- **Kafka Consumer · Scheduler 경로의 requestId 전파** — §8 에 남긴다. `INF-006` 범위다.
- **로그 레벨·보존 기간·포맷(JSON 여부) 정책** — 운영 정책이고 관측성 소유자 결정이다.
- `micrometer-tracing` / `traceId`·`spanId` 도입. §5-4 참고.

## 5. 핵심 설계

### 5-1. `logging.pattern.correlation` 을 쓴다 (전체 패턴 복사 아님)

Spring Boot 의 기본 콘솔 패턴은 `${LOG_CORRELATION_PATTERN}` 을 **정해진 자리**
(로그 레벨과 PID 사이)에 이미 끼워 두고 있다. 그 변수만 채우면 된다.

`logging.pattern.console` 로 전체 패턴을 복사해 오면 Boot 가 기본 패턴을 바꿀 때
따라가지 못하고, 5개 서비스에 같은 긴 문자열이 복제된다.

### 5-2. 값이 없을 때 빈 문자열이 아니라 `-`

```
%X{requestId:--}       ← MDC 에 requestId 가 없으면 `-`
```

`:-` 가 기본값 구분자이고 그 뒤의 `-` 가 기본값이다. 빈 칸으로 두면
**"필터를 타지 않은 로그"** 와 **"ID 가 빈 문자열인 로그"** 를 구분할 수 없다.
운영 중 "왜 이 줄만 ID 가 없지"를 판단할 근거가 필요하다.

서비스 이름을 함께 넣은 것도 같은 이유다 — 5개 서비스 로그가 한 곳에 모이면
`[simulation-service,req-...]` 처럼 어느 서비스의 어느 요청인지 한 줄로 읽힌다.

### 5-3. 5개 서비스에 전부 넣는다 (내 서비스만 아님)

**이것이 내 담당 밖으로 나간 유일한 변경이고, §6 에서 확인을 요청하는 지점이다.**

`requestId` 는 Gateway → 도메인 서비스로 **전파되는** 값이다
(`RequestIdFilter` 가 `X-Request-Id` 헤더를 읽고, 없으면 만든다 — 5개 서비스 모두
`MDC_KEY = "requestId"` 로 동일하다). 추적 축은 **구간이 아니라 사슬**이라
한 서비스만 빠져도 그 구간에서 끊긴다. `simulation-service` 만 고치면
"Gateway 에서 들어와 Financial 을 거쳐 Simulation 으로" 라는 경로를 여전히
못 따라간다.

변경은 **설정 파일 최상단 블록 추가 한 건뿐**이고, 기존 설정을 건드리지 않았다.
스크립트로 넣기 전에 `logging:` 절이 이미 있는지 · `spring:` 으로 시작하는지를
파일마다 확인했고, 어긋나면 건너뛰고 보고하도록 했다 (전부 조건을 만족했다).

### 5-4. `micrometer-tracing` 을 도입하지 않는다

`traceId`·`spanId` 를 붙이면 서비스 간 상관관계가 더 정확해지지만,
의존성 추가 + 5개 서비스 설정 + 수집기가 필요하다. `341` 은 그 범위가 아니고
관측성 스택 선택은 `INF-006` 결정이다. 지금 필요한 것은
**"`NFR-024` 가 명시한 requestId 가 로그에 있다"** 이고, 이 설정으로 충족된다.
나중에 `micrometer-tracing` 을 넣어도 이 설정과 충돌하지 않는다 —
그때 `correlation` 패턴을 traceId 포함으로 바꾸면 된다.

### 5-5. 감사 로그는 payload 를 **구조적으로** 받지 않는다

`ToolAuditLogger` 는 `ToolResult` 를 받지만 `result.payload()` 를 읽지 않는다.
"조심해서 안 넣는다"가 아니라 **로그 포맷에 payload 자리가 없다.**
`NFR-006` · `FR-AI-019` 가 요구하는 것이 이것이고, 이번에 테스트로 고정했다.

예외도 **종류만** 남긴다 (`cause.getClass().getSimpleName()`). 메시지에는 조회 실패
원문이, 스택에는 SQL·내부 경로가 섞이므로 로그 수집기를 거쳐 밖으로 나갈 수 있다.

## 6. 박재명 확인 요청 (`INF-006`)

| # | 항목 | 내가 정한 것 | 확인이 필요한 이유 |
|---|---|---|---|
| 1 | **5개 서비스 전부 수정** | `application.yml` 최상단에 `logging.pattern.correlation` 블록 추가 | 4개는 내 담당(`AI-004`/`BE-037`) 밖이다. 추적 사슬이 끊기지 않으려면 전부 필요하다고 판단했으나, 공통 설정 소유자의 확인이 맞다 |
| 2 | **패턴 형식** | `[{서비스명},{requestId}] ` · 값 없으면 `-` | 로그 수집기를 붙일 때 파싱 규칙이 여기에 묶인다. JSON 로깅으로 갈 계획이 있으면 지금 정하는 편이 낫다 |
| 3 | **`micrometer-tracing` 미도입** (§5-4) | 이번 범위에서 제외 | 관측성 스택 선택은 `INF-006` 결정이다. 도입 예정이면 이 설정을 그때 맞춰 바꾸면 된다 |
| 4 | **Kafka Consumer·Scheduler 미전파** (§8) | 이번 범위에서 제외 | 확인된 공백이고 `INF-006` 범위다. 별도 이슈로 올릴지 판단 요청 |
| 5 | **로그 레벨·보존 정책** | 손대지 않음 | 감사 로그를 INFO 로 남기는데, 보존 기간·수집 대상 판단이 필요할 수 있다 |

1·2 에 이견이 있으면 되돌리기 쉽다 — 각 파일의 **최상단 블록 하나**이고 다른 설정과
섞여 있지 않다.

## 7. 테스트 기준

### 7-1. 정상 흐름

- [x] MDC 에 `requestId` 가 있으면 **실제 로그 줄**에 그 값이 나온다 (표준 출력 가로채기)
- [x] 감사 로그가 `businessId`·`storeId`·`tool`·`capability`·`outcome`·`warning`·`twinVersion`·`scenarioVersion`·`elapsedMs` 를 남긴다
- [x] 성공은 `INFO`, 비가용·실패는 `WARN` 이다 — 사용자가 답을 못 받은 경로가 조회 로그에 묻히지 않는다
- [x] `requestId` 가 Tool 실행 스레드까지 따라간다

### 7-2. 실패 흐름

- [x] MDC 가 비면 `-` 가 찍힌다 (빈 칸과 구분된다)
- [x] 예외는 **종류만** 남는다 — 메시지에 섞인 원문이 로그로 옮겨지지 않는다
- [x] 예상하지 못한 예외의 메시지·스택·SQL 이 **오류 응답 본문**에 없다 (`500` 은 `requestId` 만 준다)
- [x] 모르는 Tool 이름을 제안해도 오류 응답이 Tool 목록을 알려주지 않는다

### 7-3. Edge Case

- [x] `application.yml` 이 실제로 그 패턴을 선언한다 — 주입한 값으로만 테스트하면 배포 설정이 비어도 통과한다
- [x] 감사 로그가 `payload` 를 남기지 않는다
- [x] 버려진 예약 파라미터는 **이름만** 남고 값은 남지 않는다
- [x] 버릴 것이 없으면 아무것도 남기지 않는다 (정상 호출마다 한 줄씩 늘면 이상 신호를 못 찾는다)
- [x] 스레드 풀에 **앞 요청의 requestId 가 남지 않는다** (1-스레드 풀로 두 요청을 같은 스레드에 태워 확인)

### 7-4. 테스트가 실제로 무언가를 잡는지 확인 (역돌연변이)

새 테스트가 항상 통과하는 껍데기가 아닌지, 지키려는 코드를 **일부러 망가뜨려**
확인했다. 확인 후 전부 되돌렸다.

| 망가뜨린 것 | 결과 |
|---|---|
| `ToolAuditLogger` 로그에 `payload={}` 추가 | `payload 를 남기지 않는다` **FAILED** (9건 중 1건) |
| `ToolExecutor.submit` 의 `parentMdc` 를 `null` 로 | `Tool 실행 스레드가 호출자의 requestId 를 본다` **FAILED** (20건 중 1건) |
| `application.yml` 의 `logging` 블록 제거 | `RequestIdLoggingTest` 의 선언 검증 **FAILED** |

### 7-5. 실행 결과

```
:simulation-service:test
  RequestIdLoggingTest                       3 tests, 0 failed
  ToolAuditLoggerTest$Traceable              6 tests, 0 failed
  ToolAuditLoggerTest$Redacted               3 tests, 0 failed
  ToolExecutorTest                          20 tests, 0 failed   (Traceability 2건 포함)
  ChatQuestionControllerTest$NoInternalLeak  3 tests, 0 failed
```

## 8. 이 Spec 으로 해결되지 않는 것

### 8-1. Kafka Consumer · Scheduler 에는 requestId 가 없다

확인한 진입점 — **어느 것도 MDC 를 설정하지 않는다.**

| 서비스 | 진입점 |
|---|---|
| simulation | `SimulationJobListener` (`@KafkaListener`) · `OutboxPublishScheduler` · `QueuedJobDispatchScheduler` · `JobLeaseRecoveryScheduler` |
| financial | `OutboxPublishScheduler` |
| notification | `AnomalyEventListener` (`@KafkaListener`) |

이 경로의 로그는 `[simulation-service,-]` 로 찍힌다. 형식은 일관되지만
**요청과 연결되지는 않는다.** `NFR-024` 가 추적 대상으로 명시한 것 중
`Simulation`(비동기 Job) 이 여기 걸린다.

해결하려면 Event Payload 또는 Kafka 헤더에 `requestId` 를 실어 Consumer 가 MDC 에
복원해야 하고, 그건 **Event Contract 변경**이다 (`docs/event-contract.md`).
`341` 범위 밖이고 `INF-006`·`INF-009` 결정이 필요하다 → §6 의 4번.

### 8-2. 로그를 모아서 검색할 곳이 없다

지금은 컨테이너 표준 출력뿐이다. `requestId` 로 **서비스를 넘나들며** 찾으려면
수집기가 필요하다. `INF-006` 범위다.

### 8-3. `AI Service`(FastAPI) 는 다른 축이다

Python 쪽 로그는 이 설정과 무관하다. `341` 1차에서 오류 로그가 **필드 경로만** 남기고
값은 남기지 않도록 고쳤다 ([2026-09-10-ai-boundary-validation.md](2026-09-10-ai-boundary-validation.md) §5).

**헤더는 이미 넘어가고 있다.** Java 클라이언트 4개
(`AiServiceAnswerPlanner`·`AiServiceAnswerNarrator`·`RestTwinBasisClient`·`StoreFinancialReadTool`)
가 `X-Request-Id` 를 실어 보낸다. 빠진 것은 **받는 쪽**이다 — `ai-service` 는
`logging.getLogger` 를 기본 설정으로 쓰고 헤더를 읽지 않아서, Python 로그에는
요청 식별자가 없다. Java 는 사슬이 이어졌고 Python 구간만 끊긴 상태다.

FastAPI middleware + `contextvars` + `logging.Filter` 로 붙이면 되고 규모는 작지만,
로그 포맷 결정(§6 의 2번)과 같이 가는 편이 낫다고 판단해 이 Spec 에 넣지 않았다.
