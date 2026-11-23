# 진단 요약 Controller · 내부 문맥 헤더 해석

작성일: 2026-09-09

Jira: S15P21A308-414 (Sprint 3)

이전 Spec:
- [2026-09-08-diagnostics-summary-ai.md](2026-09-08-diagnostics-summary-ai.md) — Tool·데이터 경로 (동결)
- [2026-09-09-diagnostics-summary-assembly.md](2026-09-09-diagnostics-summary-assembly.md) — 조립·교차검증 (동결)

근거 Requirement: `FR-AI-022` · `FR-AI-010` · `FR-AI-013` · `FR-AI-014` · `FR-AI-019` · `NFR-007` · `NFR-034`

근거 결정: [`OQ-012`](../open-questions.md) (계약 위치) · `OQ-013` (문맥 전달) · `OQ-016` (AI 장애 응답)

---

## 목표

`AI-15` 를 **HTTP 로 노출한다.** 조립·교차검증은 이미 끝났고 진입점만 없었다.

**이 작업이 저장소 최초의 도메인 서비스 엔드포인트다.** 여기서 정하는 구조가 나머지 4개 서비스의 기준이 된다.

## 구현 범위

| 파일 | 역할 |
|---|---|
| `common/api/ApiPaths.java` | gateway-api 것을 복제 (`package` 줄만 다름) |
| `common/web/InternalContext.java` | Gateway 가 판정해 넘긴 문맥 (값 타입) |
| `common/web/InternalContextResolver.java` | 헤더 → 문맥. **fail-closed** |
| `common/web/WebConfig.java` | Resolver 등록 |
| `ai/summary/infrastructure/TwinVersionResolver.java` | 기준 버전 고정 |
| `ai/summary/presentation/DiagnosticsSummaryController.java` | `FIN-I03` |
| `ai/summary/presentation/DiagnosticsSummaryResponse.java` | 응답 DTO |

계약: [`FIN-I03`](../api-spec/internal/financial.md) 신설.

## 핵심 설계

### 설계 1 — 경로는 `/internal` 이다. 공개 경로는 Gateway 몫이다

`AI-15` 명세의 경로는 `/api/v1/businesses/{businessId}/stores/{storeId}/diagnostics/summary` 다. 그런데 **도메인 서비스는 외부 진입점이 아니다.**

`InternalHealthController` 의 javadoc 이 이미 정해 뒀다.

> 내부 서비스(auth · financial · simulation · notification)는 반대로 `/internal/**` 만 담는다.
> 그쪽은 외부 진입점이 아니라 가진 API 가 그것뿐이다.

`financial-service` 의 `springdoc.paths-to-match` 도 이미 `/internal/**` 이다. **설정은 처음부터 이 구조를 전제하고 있었고 Controller 만 없었다.**

| 계층 | 경로 |
|---|---|
| Gateway (공개) | `GET /api/v1/businesses/{businessId}/stores/{storeId}/diagnostics/summary` |
| Financial (내부) | `GET /internal/stores/{storeId}/diagnostics/summary` |

**Gateway 라우팅은 이 범위 밖이다.** 일반 라우팅 계층 자체가 없고, 그건 AI 기능이 아니라 공통 인프라다.

### 설계 2 — `businessId` 를 경로에 두지 않는다

공개 경로에는 있고 내부 경로에는 없다. **범위는 헤더가 정본이다** (`OQ-013`).

경로에도 두면 출처가 둘이 되고, 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다. `storeId` 는 경로에 있지만 **헤더와 일치하는지 검사하고 다르면 `404`** 다 — REST 자원 식별자로서의 역할만 하고 권한 판정에는 쓰지 않는다.

### 설계 3 — 헤더 해석은 필터가 아니라 Resolver 다

필터로 만들면 값을 request attribute 에 담아야 하고 그 키 이름이 규약이 된다. Resolver 는 **Controller 시그니처에 타입으로 드러난다** — 이 엔드포인트가 문맥을 요구한다는 사실이 코드에 보인다.

### 설계 4 — 헤더가 없으면 `401` 이다 (fail-closed)

**DB 권한은 스키마 단위라 사업장을 구분하지 못한다.** 사업장 격리(`NFR-007`)는 전적으로 이 헤더의 신뢰성에 달려 있다. 값이 없을 때 통과시키면 격리가 무너진다.

형식 오류도 `401` 이다. `400` 이 아닌 이유: 이 값은 클라이언트 입력이 아니라 **Gateway 가 붙이는 인증 결과**다. 형식이 틀렸다면 호출자가 규약을 지키지 않은 것이고 그건 인증 실패다.

오류 메시지에 **어느 헤더가 빠졌는지 담지 않는다** — 규약을 탐색하는 수단이 된다.

### 설계 5 — 매장 불일치는 `404` 다. `403` 이 아니다

`403` 은 "그 자원은 있는데 권한이 없다"를 알려준다. 존재 여부가 새어 나가면 `/stores/1`, `/stores/2` 를 찍어보게 된다 (공통규약 §7·§13.4).

### 설계 6 — 기준 버전을 서버가 먼저 고정한다

`AI-15` 는 클라이언트가 버전을 지정하지 않는다 — "이번 달 상황"을 묻는 화면이라 최신 확정본이 곧 답이다. 그런데 `AiRequestContext` 는 기준 버전 없이 만들 수 없다 (그게 재현성의 전제다, `FR-AI-014`).

그래서 **Tool 을 호출하기 전에** `TwinVersionResolver` 가 최신 확정 버전을 한 번 읽어 고정한다. 이후 그 요청의 모든 조회가 같은 버전을 본다.

| 경로 | 버전을 정하는 주체 |
|---|---|
| `AI-11` 챗봇 | 클라이언트 (대화 중 답이 바뀌면 안 된다) |
| `AI-15` 진단 요약 | **서버** (최신 확정본) |

어느 쪽이든 "기준 버전을 먼저 정하고 그 안에서만 읽는다"는 규칙은 같고 **누가 정하는지만** 다르다.

### 설계 7 — `TwinReadTool` 의 잠재 결함을 함께 고쳤다

`VERSION_SQL` 이 `ORDER BY version_no DESC LIMIT 1` 로 **항상 최신을 읽고 `context.basis()` 를 무시하고 있었다.**

요청이 v18 을 고정했는데 조회 도중 v19 가 확정되면 v19 를 읽는다 — 응답의 숫자와 `basis.twinVersion` 이 어긋난다. `FR-AI-014` 가 막으려는 바로 그 상황이고, **`AI-11` 챗봇 경로에서 실제로 재현될 수 있었다.**

`AND v.version_no = :versionNo` 로 바꿔 고정한 버전만 읽게 했다.

### 설계 8 — `capabilities` 를 Financial 이 판정한다

Gateway 는 어느 서비스가 무엇을 읽을 수 있는지 모른다. `STORE_FINANCIAL_READ` 는 이 서비스가 **자기 스키마를 직접 읽으므로** 항상 `AVAILABLE` 이다 (CLAUDE.md §6).

`allowExternalSources` 는 `false` — 진단 요약은 외부 상권 자료를 쓰지 않는다 (`FR-AI-019`).
`scenarioId` 는 `null` — 확정 실적만 본다. 계획 기반 설명은 `AI-11`·`RES-*` 영역이다.

### 설계 9 — 응답 DTO 를 도메인과 분리한다

도메인은 계산에 편한 모양이고 응답은 계약이 정한 모양이다. 도메인을 리팩터링할 때 계약이 따라 바뀌면 안 된다.

**어긋난 지표 코드(`mismatchedCodes`)를 응답에 넣지 않는다.** 개수만 알린다 — 코드를 노출하면 AI 가 무엇을 틀렸는지가 사용자 화면에 드러난다.

## API 영향

공개 계약 `AI-15` 를 **바꾸지 않았다.** 내부 계약 `FIN-I03` 을 신설했다.

`springdoc.paths-to-match: /internal/**` 이 이미 설정돼 있어 **이 엔드포인트는 `gateway-api` 의 `openapi.json` 에 섞이지 않는다.** `frontend/src/shared/api/schema.d.ts` 무차이를 확인했다 — `contract` CI 잡이 깨지지 않는다.

## DB 영향

없다. `SELECT` 만 한다. `TwinVersionResolver` 가 조회 하나를 추가한다 (`version_no` 단건, `LIMIT 1`).

## Event 영향

없다.

## 예외 상황

### E1 — Gateway 라우팅이 없다 (범위 제외)

공개 경로에서 이 엔드포인트까지 닿는 경로가 아직 없다. Gateway 의 일반 라우팅 계층은 공통 인프라 작업이다. **후속 이슈로 분리한다.**

지금은 컨테이너 안에서 직접 호출해 검증했다.

### E2 — `month` 기본값이 현재 월이다

월초에 아직 집계가 없으면 `TwinReadTool` 이 미래 월로 판정해 `400` 을 낼 수 있다. 그때는 사용자가 이전 달을 지정해야 한다.

기본값을 "최신 확정 월"로 하려면 Twin 의 집계 상태를 한 번 더 읽어야 한다. **계약이 `month` 를 선택 항목으로 뒀으므로 지금은 단순하게 둔다** — 프런트가 진단 화면에서 월을 명시하는 것이 자연스럽다.

### E3 — `basis.stale` 이 항상 `false` 다

이 경로는 최신 확정 버전만 읽으므로 정의상 최신이다. 필드는 계약에 있으므로 채우되, 판정 근거가 생기면(예: `sourceSyncedAt` 이 임계 시간보다 오래됨) 그때 고친다.

### E4 — `SummaryGenerator` 가 없어도 동작한다

미연동이면 `200` + `UNAVAILABLE` + 수치를 반환한다 (`OQ-016`). AI Service 는 현재 health 엔드포인트만 있는 골격이다.

**실제 컨테이너에서 확인했다** — `200` 응답에 `metrics` 9개와 `basis.twinVersion=18` 이 담기고 `notice` 가 안내를 준다.

### E5 — 런타임 예외 처리

| 상황 | 응답 |
|---|---|
| 필수 헤더 누락·형식 오류 | `401 UNAUTHORIZED` |
| 경로·헤더 매장 불일치, `X-Store-Id` 없음 | `404 RESOURCE_NOT_FOUND` |
| 확정 Twin 없음 | `409 TWIN_NOT_READY` |
| `month` 형식 오류 | `400 VALIDATION_ERROR` |
| 미래 월 | `400 VALIDATION_ERROR` (`TwinReadTool` 판정) |
| AI 실패·미연동 | `200` + `UNAVAILABLE` |

## 테스트 기준

### HTTP 경계 (`DiagnosticsSummaryControllerTest`, Docker 불필요)

- `VERIFIED` 면 문장과 수치가 함께 온다
- `month` 생략 시 현재 월
- 금액은 정수, 시각에 `+09:00`
- **기준 버전을 서버가 고정해 서비스에 넘긴다** (`ArgumentCaptor` 로 확인)
- `UNAVAILABLE`·`DISCARDED` 도 `200` 이고 수치가 남는다
- 어긋난 지표 코드를 응답에 노출하지 않는다
- 헤더 없음 / `X-User-Id` 없음 / `X-Internal-Caller` 없음 / 숫자 아님 / 0·음수 → 전부 `401`
- 매장 불일치 → `404` 이고 **서비스를 호출하지 않는다**
- 확정 Twin 없음 → `409` 이고 **서비스를 호출하지 않는다**
- 오류 응답에 `X-Request-Id` 가 담긴다

### 실제 컨테이너 (수동)

```
헤더 없음                  → 401 UNAUTHORIZED
헤더 완비 · Twin 없음      → 409 TWIN_NOT_READY
경로·헤더 매장 불일치      → 404 RESOURCE_NOT_FOUND
month=2026-13              → 400 VALIDATION_ERROR
Twin 적재 후               → 200 + UNAVAILABLE + metrics 9개 + basis.twinVersion=18
```

### 실행 명령

```bash
./gradlew test --rerun-tasks
cd frontend && npm run api:types:file && cd .. && git diff --exit-code -- frontend/src/shared/api/schema.d.ts
docker compose -f docker-compose.local.yml --profile all up -d --build financial-service
```

## 후속 작업

1. **Gateway 라우팅** — 공개 `/api/v1/...` → `FIN-I03`. 공통 인프라
2. **`SummaryGenerator` 구현체** — AI Service 에 `AI-I02` 신설 후
3. **`AI-11` 챗봇 Controller** — 같은 Resolver 를 simulation 에 복제해 쓴다
4. `basis.stale` 판정 근거 확정 (E3)
