# CARD-01~05 공개 API 배선 · FE-010 카드·복수 효과·잠금·타임라인 편집기 구현

작성일: 2026-09-15
Jira: S15P21A308-300 (Sprint 3) — FE-010
백엔드 배선분: **별도 이슈로 분리한다 (2026-09-15 결정 ①)** — `[BE] CARD-01~08 공개 API 및 Gateway 라우팅 구현`.
FE-010 은 그 이슈를 **선행**으로 두고 화면·상태·REST 어댑터 소비자 역할만 갖는다.
MR 범위와 테스트가 섞이지 않도록 §구현 범위 1~2(백엔드)와 3(FE)을 **다른 MR 로 낸다.**

근거 Requirement:
- FR-SCN-003 (고정 조건·추천 가능 시점 범위·선호·제외를 구분해 입력)
- FR-SCN-004 (필수값 누락 시 누락 항목과 입력 방법을 안내 · 미완성으로 Simulation 실행 금지)
- FR-SCN-006 (직접 구성한 카드·효과를 수정·저장·취소 · 저장하지 않은 변경으로 실행하지 않음)
- FR-SCN-007 (카테고리·검색 기반 라이브러리 또는 사용자 정의로 복수 카드 선택·금액 입력)
- FR-SCN-009 (카드 삭제·비활성 · 비활성 카드는 계산에서 제외)
- FR-SCN-013 (사용자 정의 카드 생성)
- FR-SCN-014 (켠 나비효과의 단일 비율과 적용 기간을 사용자가 직접 확정 · AI 자동 수치 입력 없음)
- FR-SCN-015 (한 번에 하나의 계획 초안 · 다른 계획의 카드·잠금·타임라인이 섞이지 않음)
- FR-SCN-016 (초안 이름 변경·전환·임시 저장 · 편집 세션 메모와 영속 초안을 구분)
- FR-SCN-017 (카드 잠금 — 자동 배치·탐색에서 변경되지 않음)
- FR-SCN-020 (한 카드 안에서 직접 효과와 나비효과를 구분해 금액·비율·분모·기간 기준·출처·켜짐 상태를 저장)
- FR-SCN-026 (카드·금액 → 회차 시작 월·기간 → 운영 유형 → 배치·나비효과 편집 → 결과의 5단계)
- FR-SIM-021 (편집기 상단 12개월 예상 월말 잔액·목표선·최저 잔액·목표 미달·잠금을 `PREVIEW` 로 표시)
- NFR-034 (요청·응답·로그에 불필요한 개인정보를 남기지 않음)

관련 API:
- `CARD-01` 기본 카드 프리셋 조회 · `CARD-02` 카드 추가 · `CARD-03` 카드 수정·비활성·잠금 · `CARD-04` 카드 삭제 · `CARD-05` 탐색 정책 수정 (`docs/api-spec/endpoints/card.md`, 모두 상태 `REVIEW`) — **이 작업이 공개 경로를 신설 배선한다.** 계약 자체는 바꾸지 않는다
- `CARD-06` 운영 유형 적용·자동 배치 · `CARD-07` 타임라인 실행 월 편집 · `CARD-08` 편집기 미리보기 — **내부 Controller 는 이미 있다.** 이 작업은 Gateway 공개 경로만 얹는다
- `CARD-09` 저장 전 영향 요약 — 레인 A(`docs/specs/2026-09-15-ai002-card-impact-summary.md`)가 담당한다. FE 는 소비만 한다

관련 Event:
- 없음 (카드 편집은 동기 저장이다. Job 접수는 `CARD-06`·`SIM-01` 경로이며 이 작업 범위 밖)

이전 Spec:
- `docs/specs/2026-09-15-rec-gateway-routing.md` (`S15P21A308-438` — REC-01~03 Gateway 공개 라우팅. **이 Spec 의 Gateway 부분은 이것을 복제한다**)
- `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md` (BE-032 — `scheduleMode`·실행 월·OperatingPolicy 저장)
- `docs/specs/2026-09-14-be044-editor-preview-and-result-kind.md` (BE-044 — `CARD-08` Preview 계산·`previewStatus`·`inputVersion`. **이 Spec은 그 결정을 따르고 바꾸지 않는다**)
- `docs/specs/2026-09-15-ai002-card-impact-summary.md` (레인 A — 같은 카드 입력 모델을 공유한다)

요구사항과 차이:
- **내부 호출 문맥 전달 방식의 편차가 정리됐다 (2026-09-15 결정 ②).** `common.md §13.2` 는 `X-Business-Id`·`X-Store-Id` **헤더**를 규정한다. `docs/api-spec/internal/simulation.md` 는 `InternalSimulationJobController` 의 `@RequestParam businessId` 를 "알려진 편차"로 적고 결정을 열어 뒀다. **정본(`common.md §13.2`)을 따른다.** 다만 실제 코드를 보면 CARD 계열의 편차는 작다 — `CARD-07`(`InternalTimelineController`)·`CARD-08`(`InternalScenarioPreviewController`)은 **이미 `InternalContext` 헤더 방식**이고, 쿼리 파라미터는 `OptimizationResultController` 쪽이며, `CARD-06`(`OperatingProfileController`)만 `businessId` 를 **요청 본문 필드**로 받는다. 신규 `CARD-01~05` 는 헤더, `CARD-06` 본문 계약은 이번 범위에서 유지, 전면 통일은 별도 이슈. §핵심 설계 2

API 변경 여부:
- 있음 — 공개 경로 신설 배선과 `internal/simulation.md` 에 CARD 내부 계약 추가. `endpoints/card.md` 의 CARD-01~08 **외부 계약은 변경하지 않는다**

Event Contract 변경 여부:
- 없음

---

## 재검토 보완 (2026-09-16)

- CARD-03 효과 교체 시 CARD-02와 같은 규칙으로 카드 수준 확정을 다시 계산한다. 효과 생략 시 기존 확정을 유지한다.
- 실행 월·허용 월뿐 아니라 회차 길이·모드 변경도 변경 후 유효 일정 전체로 검증한다. 모드 전환에서 생략된 목록은 저장 계층의 초기화 규칙을 따른다. 길이만 변경할 때 기존 월 메타데이터는 다시 쓰지 않는다.
- CARD 오류 `INCOMPLETE_CARD_EXISTS`, `INVALID_EXECUTION_MONTHS`, `LEGACY_CARD_RECONFIRMATION_REQUIRED`는 표준 메시지와 정제한 `details[].field/reason`을 전달한다. `value`와 내부 메시지는 전달하지 않는다. REC 오류 정책은 유지한다.
- 검증: 미확정 효과를 확정/다시 미확정으로 교체, 효과 생략, 회차 길이만 늘려 겹침 발생 시 422, 유효 길이·null 길이·모드 전환, 공개 Preview 422의 카드별 누락 필드 및 내부 값 비노출.
- 실행 결과: `./gradlew :gateway-api:test :simulation-service:test --tests '*card*' --no-daemon` — Gateway 전체 327건, Simulation 카드 190건 통과(실패·오류·건너뜀 0). 신규 PostgreSQL 저장 테스트 2건, Gateway 오류별 매개변수 테스트 3건 포함. 사용자 Gradle 캐시와 실행 중인 Docker를 사용했다. Simulation 전체 회귀 및 배포 E2E는 이번 수정에서 실행하지 않았다.

## 목표

카드 편집기가 Mock 이 아니라 **실제 서버**를 보고 동작하게 만든다.

지금 상태는 한쪽으로만 완성돼 있다 — `CardStorageService`·`CardPresetService`·`CardValidationService`·
`ScenarioPreviewService` 와 `simulation` 스키마의 카드 테이블은 **다 있는데 공개 HTTP 표면이 없다.**
`CardStorageService` 자신이 그렇게 적어 뒀다: *"BE-029 internal use cases. Caller must already
possess verified Auth/Gateway scope; **no public route is registered**."*
`internal/simulation.md` 도 *"Gateway 프록시는 아직 없다"* 를 명시해 뒀다.

이 작업이 그 표면을 만들고, 그 위에 5단계 편집기를 얹는다.

## 구현 범위

### 1. Scenario(`simulation-service`) 내부 Controller — CARD-01~05

이미 있는 응용 서비스를 HTTP 로 노출하기만 한다. **응용·도메인 로직을 새로 쓰지 않는다.**

| CARD | 기존 응용 서비스 | 신설 내부 경로 |
|---|---|---|
| `CARD-01` 프리셋 조회 | `CardPresetService.list` | `GET /internal/card-presets` |
| `CARD-02` 카드 추가 | `CardStorageService.add` | `POST /internal/scenarios/{scenarioId}/cards` |
| `CARD-03` 수정·비활성·잠금 | `CardStorageService.update` | `PATCH /internal/scenarios/{scenarioId}/cards/{cardId}` |
| `CARD-04` 삭제 | `CardStorageService.delete` | `DELETE /internal/scenarios/{scenarioId}/cards/{cardId}` |

**`CARD-05` 는 이 MR 에서 뺐다 (결정 ⑤).** `UPDATE simulation.search_policy` 는 `remapCopiedPolicies` 안에만 있고
`ScenarioStorageService` 에 정책 쓰기 유스케이스가 없다 — 배선이 아니라 application·infrastructure 신설이다.

`/internal/scenarios` 는 `InternalTimelineController`(CARD-07)·`InternalScenarioPreviewController`
(CARD-08)가 이미 쓰는 접두사다. **같은 접두사에 붙인다.**

다섯 Controller 모두 시그니처에 `InternalContext` 를 받아 문맥을 헤더로 얻는다(§핵심 설계 2).
`CardStorageService.Scope(userId, businessId, storeId)` 는 그 값으로 만든다.

### 2. Gateway 공개 라우트 — CARD-01~08

| CARD | 공개 경로 | Ownership |
|---|---|---|
| `CARD-01` | `GET /api/v1/card-presets` | 인증만. 사업장을 지목하지 않는다 |
| `CARD-02` | `POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards` | 사업장 + 매장 |
| `CARD-03` | `PATCH .../cards/{cardId}` | 사업장 + 매장 |
| `CARD-04` | `DELETE .../cards/{cardId}` | 사업장 + 매장 |
| `CARD-06` | `POST .../operating-profile` | 사업장 + 매장. **공개 본문 4개 필드만 골라 새 객체를 만들고 검증된 `businessId`·`storeId`·경로 `scenarioId` 를 주입한다** — 내부 Controller 가 범위를 본문으로 받기 때문이다. 클라이언트가 본문에 넣은 범위 값은 병합하지 않고 폐기한다 |
| `CARD-07` | `PATCH .../timeline` | 사업장 + 매장 |
| `CARD-08` | `POST .../preview` | 사업장 + 매장 |

### 2-1. `InternalRestSupport` 추출 (결정 ③)

`gateway/common/web/InternalRestSupport` 에 `client(...)` · `mapped(...)` · `publicMessage(...)` ·
`publicValidationDetails(...)` 를 옮기고, `RestRecurringCandidateClient`(438)와 신설 `RestCardClient`
둘이 쓴다. `Scope` · 헤더 조립 · `PUBLIC_*_ERRORS` · 경로 검증은 각 클라이언트에 남는다.
상세와 조건은 §결정 기록 ③.

### 3. FE-010 — 카드·복수 효과·잠금·타임라인 편집기

- `scenario-editor.tsx`(현재 230줄)를 실제 API 어댑터 위로 올린다
- 5단계 진행(FR-SCN-026): 카드·금액 → 회차 시작 월·기간 → 운영 유형 → 배치·나비효과 편집 → 결과
- 한 카드 안에서 **직접 효과와 나비효과를 시각적으로 구분**하고 각각의 금액·비율·분모·기간 기준·출처·켜짐 상태를 보존한다(FR-SCN-020)
- 잠금 토글(FR-SCN-017), 비활성(FR-SCN-009), 필수값 누락 안내(FR-SCN-004)
- 편집기 상단 12개월 예상 월말 잔액 그래프 — `CARD-08` 응답의 `monthly[].endingBalance` 를 쓴다(FR-SIM-021)
- `openapi` 재생성으로 `schema.d.ts` 갱신

## 제외 범위

- **`CARD-09` 영향 요약** — 레인 A 다. FE 는 붙기만 하고 이 Spec 이 계약을 정하지 않는다
- **`CARD-10` 정성 추천** — 별개 API
- **`CARD-06`·`CARD-07`·`CARD-08` 의 계산·저장 로직** — BE-032·BE-033·BE-044 가 이미 했다. **Gateway 경로만 얹는다**
- **Preview 결과의 저장·TTL·`prv_` 접두사** — BE-044(OQ-046)가 저장하지 않기로 확정했다. **되돌리지 않는다**
- **FE-011(최종 확인 화면)·FE-013(실행 월·운영 유형 선택 화면)** — 이 작업 결과를 받아 시작한다
- **카드 본체 Schema 변경** — 카드 테이블은 `V1`·`V2`·`V7`·`V10` 에 이미 있고 건드리지 않는다. 결정 ⑧ 으로 **멱등 기록 테이블 하나(`V20`)만** 신설한다 (§DB 영향)
- **`common.md §13.2` 헤더 규약 전면 통일** — 결정 ②가 별도 이슈로 넘겼다 (§후속 작업)
- **`RestDeliveryImportClient`(240)의 `InternalRestSupport` 이관** — 결정 ③ 조건 2. 담당자에게 공유만 한다
- **`CARD-05` 탐색 정책 수정** — 결정 ⑤. 저장 유스케이스가 없고 `searchableSchedules` 의 저장 위치가 미정이라 자기 Spec 을 갖는다
- **`OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION` 판정** — `BR-042` 가 뒷받침하는 **미구현 요구사항**이다. `card.md` 계약에 남겨 두고 "판정 미구현 — 후속 이슈" 를 표기했다. Gateway 화이트리스트에는 넣지 않는다 — 던지는 쪽이 생길 때 함께 추가한다 (결정 ⑨)
- **`CARD_LIMIT_EXCEEDED`** — 요구사항 근거가 없어 **계약에서 제거**했다 (결정 ⑨). 코드에는 원래 없었다
- **`SETTLEMENT_DELAY` 효과** — 저장 어휘에 대응하는 `effectType` 이 없다(결정 ⑥ 표). `400 VALIDATION_ERROR` 로 거절하고 MVP 제외를 명시한다
- **내부 `5xx` 코드의 통과** — `InternalRestSupport.mapped` 는 438 과 같이 **4xx 만** 공개 코드로 옮긴다. `CARD-06` 의 `503 SIMULATION_INTAKE_UNAVAILABLE`·`CARD-08` 의 `503 ENGINE_UNAVAILABLE` 은 Gateway 를 지나며 `503 SERVICE_UNAVAILABLE` 로 합쳐진다. 상태는 같고 코드만 잃는다 — FE 의 재시도 안내는 동작한다. 5xx 코드 통과가 필요해지면 헬퍼를 `HttpStatusCodeException` 으로 넓히는 별도 변경이다
- **`CARD-06` 이 실제로 던지는 `NO_SEARCHABLE_VARIABLE`·`NO_VALID_PLACEMENT`** 는 위 "던지지 않는 코드" 규칙의 **반대** 경우라 Gateway `ErrorCode` 에 **추가**하고 화이트리스트에 넣는다 (`OperatingProfileService`·`OptimizationJobExecutor` 가 던진다)

## 핵심 설계

### 1. Ownership 은 Gateway 에서만 판정한다

`RecurringCandidateGatewayController`(438)가 확립한 방식을 그대로 쓴다 —
`permissions.access(businessId).orElseThrow(notFound)` → `access.storeIds().contains(storeId)` →
`internalStoreIds.get(storeId)` → `Scope(userId, internalBusinessId, internalStoreId, requestId)`.
`DeliveryImportGatewayController.storeScope`(240)도 같은 판정이지만 438 이 더 최근이고
`Scope` 에 `requestId` 까지 싣는다.

```
JWT → GatewayUserContext.permissions(request)   (Redis 권한 캐시 · miss 시 Auth Internal REST)
    → permissions.access(businessId) 비었으면 404
    → access.business().storeIds().contains(storeId) 아니면 404
    → internalStoreIds.get(storeId) 로 내부 숫자 ID 획득
    → Scope 를 내부 호출에 넘긴다
```

- **없는 사업장·매장과 남의 것을 구분하지 않는다.** 둘 다 `404 RESOURCE_NOT_FOUND` 다. `403` 은 존재 여부를 알려 준다
- **Gateway 는 DB 를 보지 않는다.** 캐시 miss 를 DB 로 fallback 하지 않고, Redis·Auth 동시 장애면 fail-closed 로 `5xx` 다 (CLAUDE.md §5)
- **Scenario 내부 Controller 는 Ownership 을 다시 판정하지 않는다.** `CardStorageService.Scope(userId, businessId, storeId)` 를 이미 검증된 값으로 받는다 — 서비스 주석이 요구하는 전제가 그것이다

### 2. 내부 호출 문맥 — 신규는 헤더, 기존 계약은 손대지 않는다 (결정 ②)

```text
신규 CARD-01~05        : X-User-Id · X-Business-Id · X-Store-Id · X-Internal-Caller · X-Request-Id 헤더
기존 CARD-07 · CARD-08 : 이미 헤더(InternalContext). 그대로 부른다
기존 CARD-06           : businessId·storeId·scenarioId 가 요청 본문 필드. 이번 범위에서 바꾸지 않는다
전면 통일              : 별도 마이그레이션 이슈 (쿼리 파라미터는 OptimizationResultController·Job 계열)
```

정본은 `common.md §13.2` 다. **신규 내부 API 에 헤더 이외의 관례를 늘리지 않는다.**
`CARD-06` 의 본문 계약을 같이 바꾸면 이 작업의 MR 에 회귀 위험이 섞이므로 손대지 않고,
`RestCardClient` 는 `CARD-06` 호출에만 본문에 범위를 함께 싣는다. 이 과도기 규칙을
`internal/simulation.md` 에 남긴다.

**처음 적었던 "기존 CARD-06~08 은 쿼리 파라미터 유지"는 틀렸다.** 07·08 은 이미 헤더다.
그 문장대로 클라이언트를 만들면 07·08 을 잘못된 모양으로 부른다.

**필요한 것이 이미 다 있다.** `simulation-service` 의 `common/web/InternalContextResolver` 가
`X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Internal-Caller` 를 `InternalContext` 로 해석하고
**누락·형식 오류를 `401` 로 fail-closed** 처리한다. CARD-01~05 Controller 는 시그니처에
`InternalContext` 를 받기만 하면 된다 — 새 해석기를 만들지 않는다.

#### 외부에서 온 동명 헤더는 판정에 닿지 않는다

Gateway 는 들어온 헤더를 **지우는 대신 애초에 복사하지 않는다.** `RestAuthServiceClient.forward`
가 나갈 헤더를 직접 만들고, 문맥은 `토큰 → PermissionLookup → 내부 숫자 ID` 로만 생긴다.
**제거 목록을 두면 새 헤더가 늘 때 빠뜨리지만, 화이트리스트는 빠뜨릴 자리가 없다.**

CARD 용 내부 클라이언트(`RestCardClient`)는 **`RestRecurringCandidateClient`(438)를 복제한다** —
`exchange(...)` 가 `X-Internal-Caller: gateway-api` · `X-User-Id` · `X-Business-Id` · `X-Store-Id` ·
`X-Request-Id` 다섯을 `Scope` 값으로만 조립한다. 요청에서 헤더를 복사하는 코드를 쓰지 않는다.
타임아웃도 그대로다 — connect 5s · read 15s · bulk read 30s. 4xx 는 `PUBLIC_*_ERRORS` 화이트리스트에
있는 코드만 통과시키고 `VALIDATION_ERROR`에 메시지·정제된 `details`를 싣는다. 카드 입력 오류 3종은 §재검토 보완에 따라 표준 메시지와 정제된 `details`만 싣는다.
이것이 `X-Business-Id` 를 신뢰 가능하게 만드는 유일한 근거다.

#### ⚠ `ContextHeaderSpoofingTest` 는 **깨지지 않는다** — 그래서 직접 넓혀야 한다

`gateway-api` 의 `ContextHeaderSpoofingTest`(OQ-013 · `S15P21A308-418`)에 이런 주석이 있다.

> `X-Business-Id`·`X-Store-Id` 는 **아직 어느 내부 호출에도 싣지 않는다. 싣게 되는 날 이
> 테스트가 먼저 깨지도록 지금 고정해 둔다 — 그때가 위험이 생기는 시점이다.**

**이 작업이 그날이다. 그런데 그 테스트는 자동으로 깨지지 않는다.**
`standaloneSetup(new BusinessGatewayController(...))` 로 **BusinessGatewayController 하나만**
엮고, 단언도 `/api/v1/businesses/{businessId}` 경로의 **인바운드** 위조만 본다.
새 `CardGatewayController` 는 이 테스트를 아예 지나가지 않는다.

**즉 주석이 약속한 안전장치가 실제로는 동작하지 않는다.** 아무것도 실패하지 않은 채
주석만 거짓이 된다 — 조용히 틀리는 종류다. 따라서 구현자는:

- 기존 단언을 **지우지 않는다.** 그대로 두고 **CARD 경로용 케이스를 추가한다**
- `CardGatewayController` 를 `standaloneSetup` 에 엮은 케이스에서, 위조 `X-Business-Id`·`X-Store-Id` 를
  실은 요청이 `404` 를 받고 **토큰이 가리키는 사업장으로만** 판정되는지 확인한다
- **나가는 헤더를 직접 검증한다 — 새로 설계하지 않는다.** 438 의
  `RecurringCandidateGatewayTest.listUsesVerifiedScopeAndIgnoresForgedInternalHeaders` 가 이미
  정확히 이 일을 한다: 위조 `X-User-Id`·`X-Business-Id`·`X-Store-Id`=`999` 와 잘못된 `X-Request-Id` 를
  보내고, 실제로 나간 다섯 헤더가 **Gateway 판정값**(`7`·`31`·`41`·`gateway-api`·서버 발급 ID)인지
  단언한다. **그 테스트를 CARD 경로로 옮겨 쓴다**
- 실제 `GatewayAuthenticationFilter` 와 RS256 토큰을 계속 쓴다. 스텁으로 바꾸면
  "토큰이 헤더를 이긴다"를 증명하지 못한다
- 418 의 주석을 현재 사실에 맞게 고친다 — "CARD 경로가 싣는다. 그 경로의 단언은 여기 있다"

**이 지점이 이 작업에서 가장 위험하다.** 빠뜨리면 토큰 없이 헤더만 바꿔 남의 사업장 카드를
조회할 수 있게 되는데, **어떤 테스트도 실패하지 않는다.**

### 3. 버전 충돌 — 낙관적 동시성은 이미 구현돼 있다

`CardStorageService` 의 모든 쓰기 메서드가 `expectedVersion` 을 받는다
(`add` / `update` / `delete` / `applyTimeline`). **새 동시성 기법을 도입하지 않는다.**

| 계층 | 표현 |
|---|---|
| 클라이언트 → Gateway | `If-Match` 헤더 (ETag) |
| Gateway → Scenario | `expectedVersion` |
| 불일치 | `409 VERSION_CONFLICT` |

FE 는 `409` 를 **에러 토스트로 끝내지 않는다.** 최신 스냅샷을 다시 읽어 사용자의 미저장 입력과
나란히 보여 준다 — 편집기에서 충돌은 예외가 아니라 정상 흐름이다.

### 4. 잠금·복수 효과 충돌 응답을 새로 만들지 않는다

`endpoints/card.md` 가 이미 정의한 코드를 그대로 쓴다. **새 코드를 신설하지 않는다.**

| HTTP | code | 조건 |
|---|---|---|
| `409` | `VERSION_CONFLICT` | `If-Match`·기준 버전 충돌 |
| `409` | `IDEMPOTENCY_KEY_REUSED` | 같은 키를 다른 본문에 재사용 (`common.md`) |
| `422` | `CARD_LOCKED` | 잠긴 카드를 자동 이동하려 함 (FR-SCN-017) |
| `422` | `OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION` | 같은 대상·기간 효과의 확인 없는 합산 (BR-042) |
| `422` | `INVALID_EXECUTION_MONTHS` | 회차 중복·기간 초과·실행 월 규칙 위반 |
| `422` | `LEGACY_CARD_RECONFIRMATION_REQUIRED` | 구형 분모·기간 재확인 필요 |

**`400` 과 `422` 는 다르다.** 형식이 틀린 금액·분모는 `400` 이고, 일정 미선택 초안은 오류가 아니라
`INCOMPLETE` 카드로 저장되며 `missingFields` 를 돌려준다(CARD-02 처리 규칙). FE 는 이 둘을 다르게
보여 준다 — 미완성은 "아직 안 채웠다"이고 `400` 은 "잘못 채웠다"다.

### 5. `Idempotency-Key` — durable 저장한다 (결정 ⑧ — ④를 뒤집음)

- `CARD-02`(카드 추가)에 **필수**다. Gateway 가 UUID 형식을 검증하고, 누락·형식 오류는 `400 VALIDATION_ERROR` (`common.md §7·§8`). Simulation 내부 Controller 도 누락을 `400` 으로 스스로 거절한다
- 기록은 **`simulation.scenario_card_idempotency`(V20)** 에 `UNIQUE(scenario_id, idempotency_key)` 로 둔다. 대상은 내부 PK 가 아니라 **`card_public_id`** 다 — 카드 행은 버전마다 재삽입되므로 PK 를 가리키면 "생성 당시 행" 에 고정된다
- **판정 순서가 핵심이다.** 시나리오 행을 잠근 뒤 **멱등 조회를 가장 먼저** 한다 — `expectedVersion` 비교보다도, `DRAFT` 상태 검사보다도 앞이다. 뒤에 두면 "201 을 못 받아 화면을 새로 읽고 재시도" 라는 **중복이 실제로 생기던 경로**가 그 전에 `409 VERSION_CONFLICT` 로 떨어져 멱등성이 가장 필요한 곳에서 안 먹는다
- **최초 `201`, 재사용 `200`** + 기존 카드와 **현재** `ETag`. 생성 당시 스냅샷을 주면 `scenarioVersion`·`ETag` 가 낡아 클라이언트가 그 값으로 다음 편집을 하면 즉시 409 다. 선례도 200 이다 — BIZ-01(`BusinessController`)·Job 접수(`simulation-job-contract.md`)
- 같은 키 + 다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`. **요청 해시 재료에서 `expectedVersion`/`If-Match` 를 뺀다** — 넣으면 ETag 를 다시 읽고 재시도한 요청이 "다른 본문" 으로 판정돼 위 경로가 도로 409 가 된다. `SimulationJobIntake` 도 같은 이유로 추적 ID·토큰을 뺐다
- 그 카드가 `CARD-04` 로 지워진 뒤 같은 키가 오면 **`404`** 다. 새로 만들면 사용자가 의도적으로 지운 카드가 되살아난다
- 경합은 `versions.current(...,true)` 의 `FOR UPDATE OF s` 가 이미 직렬화한다. 멱등 조회가 **그 잠금 안**에 있으므로 진 쪽도 같은 답을 본다. UNIQUE 제약은 최종 방어선으로만 남긴다(`IdempotencyGuard` javadoc 의 NFR-003 규범과 같다)
- `CARD-03`·`CARD-04`·`CARD-05` 는 `If-Match` 로 충분하다 — 대상 자원이 이미 식별돼 있어 중복이 새 자원을 만들지 않는다. `CARD-08` Preview 는 쓰기가 없다
- `CARD-03`·`CARD-04`·`CARD-05` 는 `If-Match` 로 충분하다. **멱등 키를 붙이지 않는다** — 대상 자원이 이미 식별돼 있어 중복이 새 자원을 만들지 않는다
- `CARD-08` Preview 는 쓰기가 없다. 멱등 키도 `If-Match` 도 없다

### 6. Preview 의 `STALE → 진행 중 → 최신` 전이는 프런트가 소유한다

BE-044 가 정한 서버 동작은 단순하다 — **서버는 항상 현재 저장된 최신 상태로 계산하고 `200` 을
돌려준다.** `STALE` 은 "네가 말한 기준과 내가 계산한 기준이 다르다"는 **표시일 뿐 오류가 아니다.**
`inputVersion` 은 서버가 **해석하지 않고 그대로 되돌려 준다.**

그래서 전이는 이렇게 된다.

| 화면 상태 | 조건 | 표시 |
|---|---|---|
| 최신 | 응답의 `inputVersion` == 내 현재 `inputVersion`, `previewStatus=READY` | 그래프 적용 |
| 진행 중 | 요청 보냄, 응답 아직 없음 | 직전 그래프를 흐리게 유지. **비우지 않는다** |
| STALE | 입력이 바뀌어 내 `inputVersion` 이 올라감 | 직전 그래프에 "변경됨" 표시 + 재계산 요청 |
| 폐기 | 응답의 `inputVersion` != 내 현재 값 | **적용하지 않고 버린다** |

마지막 줄이 이 설계의 이유다. 카드를 빠르게 여러 번 옮기면 늦게 도착한 과거 응답이 최신 그래프를
덮어쓴다 — 조용히 틀리는 종류다. **`inputVersion` 이 다른 응답은 무조건 버린다.**

`STALE` 이어도 그래프를 지우지 않는다. 편집 중 화면이 빈 상태로 깜빡이면 FR-SIM-021 의
"편집기 상단에 항상 12개월 잔액을 표시"가 깨진다.

### 7. Mock 을 제품 경로에 넣지 않는다

`frontend/src/entities/prototype-data.ts` 는 **프로토타입 화면 전용**이다. FE-010 의 제품 경로는
`schema.d.ts` 로 생성된 타입과 실제 어댑터만 쓴다.

- Gateway 라우트(§구현 범위 2)가 **먼저** 머지된다. 그 뒤에 FE 어댑터를 붙인다
- 라우트가 늦어지면 FE 는 **화면·상태 모델·테스트까지만** 만들고 어댑터를 비워 둔다. `if (import.meta.env.DEV) return fakeCards()` 같은 분기를 제품 코드에 두지 않는다
- 이유: FE-006(`S15P21A308-247`)이 REC/TX 공개 라우트가 0개인 상태에서 화면을 먼저 만들어 재작업이 생겼다. 같은 실수를 반복하지 않는다

## API 영향

| 대상 | 변경 |
|---|---|
| `endpoints/card.md` CARD-01~08 | 상태는 `REVIEW` 그대로 둔다 — README §상태 값 상 `READY` 는 FE·BE·AI·DB 담당자 합의 뒤에 담당자가 바꾸는 값이라 이 MR 이 임의로 올리지 않는다. **CARD-02 오류 표에서 `422 CARD_LIMIT_EXCEEDED` 를 제거하고 `409 IDEMPOTENCY_KEY_REUSED` 를 추가했다**(결정 ⑨·⑧). 처리 규칙에 결정 ⑦(카드 확정 도출)과 결정 ⑧(멱등성 — 201/200·판정 순서·삭제 시 404)을 적었다. `OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION` 은 남기고 "BR-042 근거 · 판정 미구현" 을 표기했다 |
| `internal/simulation.md` | CARD-01~05 내부 계약 추가(헤더 방식). "Gateway 프록시는 아직 없다" 문단을 **실제 상태로 갱신**. **과도기 규칙 명시** — "CARD-01~05·07·08 은 헤더(`InternalContext`), CARD-06 은 본문 필드 유지, 전면 통일은 별도 이슈" |
| Gateway | 공개 라우트 8개 신설 |
| `frontend/src/shared/api/schema.d.ts` | 재생성 (레인 B 소유 — 레인 A 는 건드리지 않는다) |

## DB 영향

**`V20__card_idempotency.sql` 하나** (결정 ⑧). 카드 본체 테이블·인덱스는 `V1__init_simulation.sql` ·
`V2__add_v6_storage_mapping.sql` · `V7__card_effect_snapshot_metadata.sql` ·
`V10__version_scoped_card_identity.sql` 에 이미 있고 **건드리지 않는다.**

새 테이블 `simulation.scenario_card_idempotency` — `UNIQUE(scenario_id, idempotency_key)` ·
`request_hash` · `card_public_id` · `created_version_no` · `scenario` FK `ON DELETE CASCADE`.
기존 행을 건드리지 않으므로 백필이 없고, 되돌리려면 `DROP TABLE` 하나면 된다.

> **번호를 V20 으로 정한 경위.** 처음에 V19 로 잡았다가 검증에서 잡혔다 — `origin/Develop` 이
> 2026-09-15 17:14 에 `V19__simulation_job_progress_unit_round.sql`(440) 을 이미 머지했는데
> 이 브랜치가 그때 `453428b` 까지만 병합해 V19 가 비어 보였다. **머지 직전 `git fetch --prune` 후
> 전 원격 브랜치의 최고 번호를 다시 대조한다** — 이 저장소에서 반복된 실패 모드다.

## Event 영향

없음. Topic·Producer·Consumer·Outbox 어느 것도 추가하지 않는다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 인증 실패·만료 | `401 UNAUTHORIZED` |
| 남의 사업장·매장, 없는 사업장·매장 | `404 RESOURCE_NOT_FOUND` (구분하지 않는다) |
| Redis 권한 캐시 miss | Auth Internal REST 조회. **DB fallback 없음** |
| Redis·Auth 동시 장애 | fail-closed `5xx`. 통과시키지 않는다 |
| `Idempotency-Key` 누락 (CARD-02) | `400 VALIDATION_ERROR` |
| 같은 키 · 같은 본문 재시도 | `200` + 기존 카드와 현재 `ETag`. 카드를 새로 만들지 않는다 (결정 ⑧) |
| 같은 키 · 다른 본문 | `409 IDEMPOTENCY_KEY_REUSED`. 아무것도 저장하지 않는다 |
| 같은 키 · 그 카드가 삭제됨 | `404 RESOURCE_NOT_FOUND`. 지운 카드를 되살리지 않는다 |
| `If-Match` 불일치 | `409 VERSION_CONFLICT`. FE 는 최신 스냅샷을 다시 읽어 나란히 보여 준다 |
| 잠긴 카드 자동 이동 | `422 CARD_LOCKED` |
| 일정 미선택 | 오류가 아니다. `INCOMPLETE` 저장 + `missingFields` |
| 형식이 틀린 금액·분모 | `400`. 미완성과 구분한다 |
| Preview 응답이 뒤늦게 도착 | `inputVersion` 불일치면 **버린다** |
| Scenario 서비스 장애 | 편집기는 저장 실패를 알리고 **미저장 입력을 유지한다.** 입력을 날리지 않는다 |

## 테스트 기준

**정상 흐름 (백엔드)**
- [ ] CARD-02 로 복수 효과(직접 1 + 나비 1) 카드를 저장하고 `scenarioVersion` 이 1 증가한다
- [ ] CARD-03 으로 잠금을 켜면 이후 자동 배치가 그 카드를 옮기지 않는다 (FR-SCN-017)
- [ ] CARD-03 비활성 카드가 Preview 계산에서 제외된다 (FR-SCN-009)
- [ ] CARD-01 프리셋 목록이 카테고리·검색으로 필터된다
- [ ] CARD-08 이 `resultKind=PREVIEW` 와 12개월 `monthly[]` 를 돌려주고 **`simulation_run`·`simulation_result` 행을 만들지 않는다** (BE-044 결정)

**실패 흐름 (백엔드)**
- [ ] 남의 `businessId` → `404`. 없는 `businessId` 와 **응답이 구별되지 않는다**
- [ ] 사업장은 맞고 `storeId` 가 남의 것 → `404`
- [ ] `If-Match` 를 낡은 버전으로 → `409 VERSION_CONFLICT`, 저장되지 않는다
- [ ] `Idempotency-Key` 가 UUID 형식이 아니면 `400`, 내부 호출이 일어나지 않는다
- [ ] 유효한 `Idempotency-Key` 가 내부 호출 헤더에 **그대로** 실린다
- [ ] 같은 키 · 같은 본문 2회 → 카드가 **하나만** 생기고 두 번째는 `200` + 같은 `cardId`
- [ ] **201 을 못 받아 `ETag` 를 새로 읽고 재시도 → `409` 가 아니라 `200`** (결정 ⑧의 목표 시나리오)
- [ ] 같은 키 + 다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`, 아무것도 저장되지 않는다
- [ ] 같은 키로 **동시 4건** → 카드 하나, 실패는 `VERSION_CONFLICT` 뿐(중복 생성도 500 도 아니다)
- [ ] 다른 시나리오에 같은 키 → 별개 카드
- [ ] 그 카드를 `CARD-04` 로 지운 뒤 같은 키 → `404`
- [ ] 요청 해시가 `If-Match` 에 좌우되지 않는다 (같은 본문·다른 `If-Match` → 같은 해시)
- [ ] 잠긴 카드 자동 이동 → `422 CARD_LOCKED`
- [ ] `Idempotency-Key` 누락 → `400`
- [ ] Redis·Auth 동시 장애 → `5xx`. **통과하지 않는다**

**내부 문맥 헤더 (결정 ②)**
- [ ] CARD-01~05 내부 Controller 가 `X-Business-Id` 누락 시 `401` 로 거절한다 (fail-closed)
- [ ] `X-Internal-Caller` 누락 시 `401`
- [ ] **외부 클라이언트가 보낸 `X-Business-Id` 가 Gateway 의 나가는 헤더에 반영되지 않는다.** 토큰이 가리키는 사업장으로만 판정된다
- [ ] 위조 `X-Business-Id` 로 남의 사업장 카드를 조회하면 `404`
- [ ] `ContextHeaderSpoofingTest` 의 **기존 단언이 그대로 있고**, CARD 경로용 케이스가 **추가**돼 있다 (§핵심 설계 2)
- [ ] `RestCardClient` 가 보낸 `X-Business-Id` 가 **Gateway 판정값**이고 인바운드 헤더 값이 아님을 단언한다
- [ ] CARD-07·08 은 기존 `InternalContext` 헤더 계약으로, CARD-06 은 기존 본문 계약으로 **그대로** 동작한다 (회귀)

**`InternalRestSupport` 단위 (결정 ③) — 새로 둔다**
- [ ] 화이트리스트 밖 코드 → `503 SERVICE_UNAVAILABLE`
- [ ] 코드는 화이트리스트 안인데 HTTP 상태가 그 코드의 상태와 다르다 → `503`
- [ ] `VALIDATION_ERROR`는 메시지·`details`를 싣고, 그 외 공개 코드는 표준 문구를 쓴다. 카드 입력 오류 3종의 정제된 `details`도 전달하며 REC 정책은 유지한다.
- [ ] 메시지 240자 초과 → 표준 문구로 대체 · details 21건째부터 버림 · field 80자 / reason 240자 초과 항목 폐기
- [ ] `details[].value` 는 어떤 경우에도 응답에 실리지 않는다
- [ ] 빈 `field` 또는 빈 `reason` 항목은 폐기
- [ ] 본문이 JSON 이 아니거나 `code` 가 없는 4xx → `503`. 원문을 되돌려 주지 않는다
- [ ] `RecurringCandidateGatewayTest` 12건이 **수정 없이** 그대로 통과한다 (438 회귀 — 이관이 동작을 바꾸지 않았다는 증거)

**정상 흐름 (FE-010)**
- [ ] 5단계를 순서대로 진행하고 각 단계에서 이전 단계로 돌아가도 입력이 보존된다 (FR-SCN-026)
- [ ] 한 카드 안에서 직접 효과와 나비효과가 구분돼 보이고, 각각의 분모·기간 기준·출처가 저장·복원된다 (FR-SCN-020)
- [ ] 필수값 누락 시 누락 항목과 입력 방법을 안내하고 Simulation 실행 버튼이 막힌다 (FR-SCN-004)
- [ ] 편집기 상단 그래프가 `monthly[].endingBalance` 를 쓴다. `netCashFlow` 를 잔액으로 대신 표시하지 않는다 (FR-SIM-021)

**Edge Case (FE-010)**
- [ ] 카드를 빠르게 3번 옮겨 Preview 요청이 겹칠 때, **늦게 도착한 과거 응답이 최신 그래프를 덮지 않는다**
- [ ] `previewStatus=STALE` 응답에서 그래프를 **비우지 않고** 변경됨 표시만 한다
- [ ] `409 VERSION_CONFLICT` 시 사용자의 미저장 입력이 사라지지 않는다
- [ ] 저장 실패(네트워크 끊김) 후 재시도로 카드가 **둘 생기지 않는다** (같은 `Idempotency-Key` 재사용)
- [ ] 제품 경로 코드에 `prototype-data` import 가 없다 (§핵심 설계 7)

---

## 결정 기록 (2026-09-15)

① **백엔드 배선과 FE 를 별도 이슈로 분리한다.**
`[BE] CARD-01~08 공개 API 및 Gateway 라우팅 구현` 을 신설한다 — 범위는 CARD-01~05 내부 Controller
신설, CARD-01~08 Gateway 공개 라우팅, Gateway Ownership 검증, 내부 호출 계약 테스트.
**DB 변경은 `V20__card_idempotency.sql` 하나다** (결정 ⑧ 으로 추가 — 최초 작성 시엔 "없음" 이었다).
FE-010(300)은 이 이슈를 선행으로 두고 실제 API 연결만 한다.
이유: FE-010 은 화면·상태·어댑터 소비자이고 Controller·라우팅은 백엔드 책임이다. 한 이슈로 합치면
MR 범위와 테스트가 섞인다.

② **신규 CARD-01~05 부터 `X-Business-Id` 헤더를 표준으로 적용한다.**
정본 `common.md §13.2` 를 따르고 신규 내부 API 에 쿼리 파라미터 관례를 늘리지 않는다.
Gateway 가 Ownership 을 검증한 뒤 **신뢰 가능한** 값을 헤더로 넣고, 외부 클라이언트의 동명 헤더는
그대로 전달하지 않는다. `CARD-07`·`08` 은 이미 헤더 방식이라 그대로 부르고, `CARD-06` 의 본문 계약은
이번 범위에서 바꾸지 않는다. 전면 통일은 별도 마이그레이션 이슈다. 상세와 위험은 §핵심 설계 2.

③ **내부 REST 공통 지원을 뺀다 — `gateway/common/web/InternalRestSupport` (2026-09-15).**
소비자가 REC(438) · CARD(이 작업) · CARD-09(레인 A)로 **셋**이 된다. "요청 없는 공통화"가 아니라
세 번째 복제를 막는 일이고, 빼는 대상이 **순수 함수**라 동작 변경 위험이 없다. 범위는 좁게 잡는다.

| 뺀다 (`InternalRestSupport`) | 클라이언트마다 남긴다 |
|---|---|
| `client(baseUrl, connectTimeout, readTimeout)` — `JdkClientHttpRequestFactory` 팩토리 | `Scope` 레코드와 **헤더 조립** — REC 는 `long storeId` 필수, 240 은 `Long storeId` nullable + `forStore()`. 모양이 달라 억지로 합치면 일반화가 앞선다 |
| `mapped(HttpClientErrorException, ObjectMapper, Set<ErrorCode> publicCodes)` — 화이트리스트는 **파라미터**. 화이트리스트 밖 코드 · 상태 불일치 → `503`. `VALIDATION_ERROR` 메시지·정제 `details`, 그 외 공개 코드는 표준 문구. 추가 `detailCodes` 인자로 허용된 카드 입력 오류의 정제된 `details`를 전달한다 | 도메인별 `PUBLIC_*_ERRORS`·`CARD_DETAIL_ERRORS` 집합과 경로 검증(`segment` 정규식) |
| `publicMessage(JsonNode)` · `publicValidationDetails(JsonNode)` — 메시지 240자 · details 20건 · field 80자 · reason 240자 상한. `value` 는 싣지 않는다 | |

조건 셋:
1. **같은 MR 에서 `RestRecurringCandidateClient`(438)도 이 헬퍼로 옮긴다.** 안 옮기면 복제가 그대로 남는다. 438 의 12건 테스트가 동작 보존을 지킨다
2. **`RestDeliveryImportClient`(240)는 건드리지 않는다.** 그쪽 `mapped` 는 화이트리스트 없이 `ErrorCode.valueOf(name)` 에 상태 일치만 보므로, Financial 의 배선 오류 `401` 이 공개 `401` 로 그대로 나가 프런트가 로그아웃한다. 같은 헬퍼로 옮기면 닫히는 구멍이다 — 담당자에게 **공유**한다
3. `gateway/common` 은 Gateway 공통 영역이라 **418 담당자에게 공유**한다. 추가만 하고 기존 것을 바꾸지 않으니 승인 대기가 아니다

헬퍼의 단위 테스트는 **새로 둔다** — REC 테스트에서 옮기지 않는다. REC 테스트는 경로 전체를
지키는 역할이 따로 있다.

④ ~~**`CARD-02` `Idempotency-Key` 는 전달·검증까지.** 재사용 저장은 후속 이슈다.~~
**→ 결정 ⑧ 이 뒤집었다 (2026-09-15, 코드 리뷰 P1).** 공개 쓰기 엔드포인트를 여는 MR 에서
사용자 데이터 중복을 후속으로 미루면 안 된다는 지적이 옳았다. 아래 ⑧.

⑤ **`CARD-05` 는 이 MR 에서 제외 (2026-09-15).** 정책 쓰기 유스케이스가 없고 `searchableSchedules[].allowedMonths`
를 카드 행에 쓸지 `searchable_variables` jsonb 에 쓸지 미정이다. 자기 Spec 을 갖는다. FE-010 의 5단계 핵심
(카드·타임라인·운영 유형·미리보기)은 `CARD-06`·`07`·`08` 로 동작한다.

⑥ **공개 효과 어휘 ↔ 저장 어휘 어댑터를 아래 표대로 구현하고 `card-effect.md` 에 "저장 어휘 매핑" 절로 기록한다 (2026-09-15).**
`card-effect.md:114` 가 "API·DB Enum 은 동일하다고 가정하지 않는다 … 저장 Adapter 는 해당 CRUD 구현에서 계약 전체와
대조한다"고 이 작업에 위임했는데 표가 어디에도 없었다. `PresetInputMappingPolicy` 는 조합의 지원 여부만 판정하고
`prototype-v6.md §8` 은 세 필드만 다룬다. 각 행은 `CardInputValidator` 의 허용값 집합과 `CardPreset.EffectMeaning` 에서
도출했다. 담당자(BE-028 최태선)에게는 MR 로 **공유**한다.

| 공개 (`card.md` · `card-effect.md`) | 저장 (`CardEffectSnapshot`) |
|---|---|
| `effectType=ONE_TIME_EXPENSE` / `ONE_TIME_INCOME` | `effectType=ONE_TIME`, `direction=OUT` / `IN` |
| `RECURRING_EXPENSE` / `RECURRING_INCOME` | `RECURRING`, `OUT` / `IN` |
| `REVENUE_RATE_CHANGE` / `EXPENSE_RATE_CHANGE` | `SALES_RATE, IN` / `COST_RATE, OUT` |
| `SETTLEMENT_DELAY` | 저장 어휘 없음 → `400 VALIDATION_ERROR` (MVP 제외 명시) |
| `valueUnit=KRW` + `value` | `unit=AMOUNT`, `valueType=AMOUNT`, `amount=value` (원 단위 정수) |
| `valueUnit=RATE` + `value` | `unit=RATE`, `valueType=RATE`, `rate=value` |
| `direction=INCREASE/DECREASE` | `valueDirection` |
| `source=USER_INPUT` · `confirmedByUser` · `startOffsetMonths` | `effectSource=USER` · `userConfirmed` · `startOffsetMonth` |
| `scope{type, referenceKey}` | `scopeType`, `scopeReferenceKey` |
| `costLink{…}` · `paymentTerms{…}` | JSON 문자열 그대로 — `CardPaymentTerms` 가 그 형식을 파싱한다 |
| `inputMode` · `valueOperation` · `rateBasis` · `changeCause` · `periodAnchor` · `durationMonths` · `recurrence` · `effectRole` · `enabled` | 동명 그대로 |
| `effectId` | 응답에서 복원. `CARD-02` 요청에 있으면 `400` (`add` 가 거절), `CARD-03` 은 교체 목록 안의 식별자 |
| `rangeMin` / `rangeMax` (`inputMode=RANGE`) | `minimumValue` / `maximumValue`, `valueType=RANGE`. `amount`·`rate` 는 null |
| (공개 필드 없음) 효과 `name` · 카드 `source` · `creationMethod` | `CardInputValidator` 가 **필수**로 요구하지만 공개 계약에 없다. 어댑터가 채운다 — `name` = 공개 `effectType` 문자열, `source=USER_INPUT`, `creationMethod=DIRECT`(직접 카드 CRUD). 응답에 내보내지 않는다 |

응답은 역방향이다 — `IN/OUT` × `ONE_TIME/RECURRING/SALES_RATE/COST_RATE` 를 `…_INCOME/…_EXPENSE/REVENUE_RATE_CHANGE/EXPENSE_RATE_CHANGE` 로 되돌린다.
어댑터는 `card/presentation/CardEffectPayload` 하나에 두고 **양방향 라운드트립 테스트**로 표를 고정한다.

⑦ **카드 수준 확정은 "켠 효과가 전부 `confirmedByUser=true`" 로 도출한다 (2026-09-15).**
공개 계약에는 카드 수준 `confirmedByUser` 가 없고(효과 수준만 있다) `TimelineApprovalService` 도 세우지 않는데,
`CardInputValidator.missingFields` 는 카드 수준 값이 거짓이면 `confirmedByUser` 를 누락으로 넣는다 — 그대로 두면
어떤 공개 경로로도 카드가 `READY` 가 되지 못해 `CARD-06`·`07`·`08` 이 전부 `INCOMPLETE_CARD_EXISTS` 다.
`card.md` CARD-02 의 201 예시(두 효과 모두 확인 → `READY`)와 맞는 해석이며 새 공개 필드를 만들지 않는다.
규칙은 `CardCreateRequest.confirmed()` 한 메서드에만 있고, `card.md` CARD-02 처리 규칙에 한 줄로 적는다.

⑧ **`CARD-02` 멱등성을 이 MR 에서 durable 저장한다 (2026-09-15, ④를 뒤집음).**
코드 리뷰 P1 이 "공개 CARD-02 를 여는 이 브랜치에서는 사용자 데이터 중복이 발생하므로 분리하면
안 된다" 고 지적했고, 검증 결과 **중복 경로가 실재한다.** 다만 리뷰가 묘사한 "201 유실 후 재전송" 은
`If-Match` 때문에 그대로는 `409` 다 — 실제 경로는 **201 을 못 받아 화면을 새로 읽고(새 `scenarioVersion`)
저장을 다시 누르는 것**이고, 그때 `expectedVersion` 이 맞아 통과하며 새 `cardId` 가 생긴다.
`If-Match` 는 사고를 좁혔을 뿐 멱등성을 대신하지 못한다.

설계·판정 순서·응답 코드는 §핵심 설계 5, 스키마는 §DB 영향. 검토하고 **기각한** 대안:
`scenario_card` 에 컬럼 추가는 Copy-on-Write 가 카드 행을 버전마다 재삽입해 걸 수 있는 제약이
`UNIQUE(scenario_version_id, idempotency_key)` 뿐이고, 그것은 "v4 에서 만든 카드를 v5 에서 같은 키로
또 만든다" 는 이 이슈의 실패 모드를 막지 못하며 `CARD-04` 삭제 시 기록 자체가 사라진다.
Gateway+Redis 는 **BR-022 위반**(Redis 소실이 영속 업무 데이터 소실로 이어짐).
기존 `job_idempotency_key` 일반화는 **CLAUDE.md §8 위반** — 두 도메인의 멱등 규칙이 실제로 다르다
(Job 은 "같은 계산을 두 번 돌리지 않는다", 카드는 "같은 내용의 카드 두 장은 정상").

⑨ **`CARD_LIMIT_EXCEEDED` 는 계약에서 제거, `OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION` 은 유지 (2026-09-15, 코드 리뷰 P2).**
두 코드는 근거가 정반대다. 카드 **개수** 상한은 요구사항 3개 문서 어디에도 없고 `FR-SCN-007` 은 상한을
두지 않으며 저장 계층도 세지 않는다 — `FR-OPT-002`·`FR-OPT-003`·`NFR-013` 이 정하는 상한은
**탐색공간·후보 수**이고 그쪽은 이미 `SEARCH_SPACE_TOO_LARGE`(구현됨·화이트리스트 포함)가 담당한다.
반면 `OVERLAPPING` 은 `BR-042` 가 뒷받침하고 `prototype-v6.md`·`financial-calculation.md` 가 참조하는
**미구현 요구사항**이라 계약에 남기고 미구현을 표기한다. 지우면 상위 문서(BR)와 어긋난다.

리뷰의 "Gateway 가 계약된 422 대신 503 을 반환한다" 는 **현재 도달 불가능**하다 — Simulation `ErrorCode`
enum 에 `CARD_LIMIT_EXCEEDED` 상수 자체가 없어 던질 수가 없다. 런타임 결함이 아니라 문서-구현
불일치였다. 참고로 화이트리스트에만 코드를 넣어도 안 고쳐진다 — `InternalRestSupport.mapped` 의
`ErrorCode.valueOf` 가 먼저 터져 화이트리스트 검사에 닿지 못한다.

## 2026-09-16 공개 계약 리뷰 보완

- CARD-01의 최상위뿐 아니라 중첩 Schema를 공개 어휘로 변환한다. 직접 효과 누락과 일정 필드 누락을 보완한다.
  카탈로그 의미·미합의 상태는 유지하며 금액 기본값을 추정하지 않는다. 상세는 CARD-01 구현 메모를 따른다.
- POST의 `effects:[null]`, PATCH의 비객체 효과·잘못된 수치와 정수 오버플로우는 `400 VALIDATION_ERROR`다.
  허용된 미완성 카드·필드 부재 유지·기간 null 초기화와 실제 서버 오류 처리는 그대로다.
- 큰 양수 페이지의 인덱스 계산은 long으로 수행하고 범위를 넘으면 빈 페이지를 반환한다.
- Gateway의 JsonNode 전달 구조는 유지하되 OpenAPI는 별도 공개 Schema로 명시한다. 생성 타입에 CARD 요청·응답과
  실제 성공 상태 201·202·204, CARD-06의 동기/멱등 재전송 200을 반영한다. CARD-05는 여전히 제외한다.
- 승인된 Develop `e070616f` 통합에서 V20·V21 마이그레이션 검증을 함께 보존했다. 새 SQL은 추가하지 않았다.
  upstream 사용자 문맥 테스트의 신규 생성자 인자 누락도 테스트 코드에서만 맞췄다.
- 상세 재현·검증 결과와 미실행 범위는 [공개 카드 API 리뷰 보완 검증](../reviews/2026-09-16-card-public-api-review-fixes.md)을 따른다.

## 후속 작업

- ~~`[BE] CARD-02 Idempotency-Key 재사용 저장`~~ — **이 MR 에서 구현했다** (결정 ⑧)
- **`[BE] OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION 판정 구현`** (미생성) — `BR-042`. 같은 대상·기간 효과의 확인 없는 합산·복리 적용을 거절한다. `CardStorageService.rejectOverlap` 은 이름만 비슷하고 실행 월 회차 겹침을 다루는 다른 규칙이다
- **`[BE] CARD-05 탐색 정책 수정`** (미생성, 자기 Spec) — `ScenarioStorageService.replaceSearchPolicy` · 정책 쓰기 Repository · `searchableSchedules` 저장 위치 결정
- **`[BE] 내부 호출 문맥 전달 방식 전면 통일`** (미생성) — `OptimizationResultController`·`InternalSimulationJobController` 계열의 쿼리 파라미터와 `CARD-06`(`OperatingProfileController`)의 본문 범위 필드를 `common.md §13.2` 헤더로 수렴시킨다. 이 Spec 은 과도기 규칙만 남긴다
- FE-011(최종 확인 화면) · FE-013(실행 월·운영 유형 선택 화면) — 이 Spec 의 결과를 받아 시작한다

실행한 명령과 결과다. "안 돌렸지만 아마 된다"는 없다.

| 명령 | 결과 |
|---|---|
## 완료 검증 (2차) — 2026-09-15 리뷰 P1·P2 반영 후

리뷰 지적을 반영하고 **전체 회귀를 다시 돌렸다.** 1차에서 simulation 을 `card.*` 로만 돌린 것이
리뷰 지적대로 부족했다 — 전체를 돌리자 V20 이 스키마 가드 3건을 깨뜨린 것이 드러났다.

| 명령 | 결과 |
|---|---|
| `./gradlew :simulation-service:test` (전체) | **1,225 tests · 214 클래스 · 실패 1** |
| `./gradlew :gateway-api:test` (전체) | **324 tests · 32 클래스 · 실패 0** |

- 신규 `CardIdempotencyTest` **8/8** — 같은 키·같은 본문 → 200+같은 cardId · **ETag 새로 읽은 재시도 → 409 아닌 200**(결정 ⑧의 목표 시나리오) · 낡은 버전 재시도 → 200 · 다른 본문 → 409 · 시나리오 범위 격리 · **동시 4건 → 카드 1장** · 삭제 후 → 404 · 키 누락 → 400
- `InternalCardControllerTest` **13/13** (신규 3건 포함 — 키 누락 400, 재사용 200, 해시가 `If-Match` 에 안 좌우됨)
- V20 이 깨뜨린 스키마 가드 3건(`FlywayMigrationTest` 테이블 수, `SimulationStorageMigrationTest` 마이그레이션 수·테이블 수, `ScenarioStorageMigrationTest` checksum 제외 목록)은 **단언을 약화하지 않고** 새 테이블·버전을 등록해 복구했다. `keyTablesExist` 목록에 `scenario_card_idempotency` 를 추가했다
- **깨끗한 `origin/Develop` 체크아웃에서 이 3건이 통과하는 것을 실측**해 "내 변경이 원인" 임을 확인한 뒤 고쳤다

**남은 실패 1건은 이 브랜치와 무관하다** — `RequestIdLoggingTest.absentRequestIdIsExplicit`.
`JAVA_HOME` 이 JDK17 이라 Gradle 이 테스트 워커에 `-Dfile.encoding=x-windows-949` 를 넘기고,
Logback 이 MS949 로 쓴 로그를 테스트가 UTF-8 로 디코딩해 한글 마커가 깨진다. 이 브랜치가 건드린
파일이 아니고(`origin/Develop..HEAD` diff 0바이트) 깨끗한 Develop 체크아웃에서도 같은 조건이면 깨진다.
Linux CI 는 JDK21 런처라 `Charset.defaultCharset()=UTF-8` 이므로 재현되지 않을 것으로 본다(추측 — CI 로그 미확인).
**별도 INFRA 수정 대상이다.**

---

## 완료 검증 (1차) — 2026-09-15 백엔드 MR (`feature/be-card-public-api-S15P21A308-300`)

| `./gradlew :gateway-api:test` (전체) | **258 tests · 0 failures · 0 errors** (31 클래스). 포함: `CardGatewayTest` 9 · `InternalRestSupportTest` 7 · `RecurringCandidateGatewayTest` 12 (**무수정** — 결정 ③ 이관이 동작을 바꾸지 않았다는 증거) · `OpenApiSpecTest` 1 · `ContextHeaderSpoofingTest` 5 |
| `./gradlew :simulation-service:test --tests 'com.ssafy.apseogage.simulation.card.*'` | **150 tests · 0 failures** (Testcontainers `postgres` 기동). 포함: `CardStorageServiceTest` 37 (`schedule` 추출 회귀) · `TimelineApprovalServiceTest` 6 · `InternalTimelineControllerTest` 8 · `InternalScenarioPreviewControllerTest` 7 · `CardEffectPayloadTest` 13 |
| `./gradlew :simulation-service:test --tests '*InternalCardControllerTest' --tests '*InternalCardPresetControllerTest'` | **10 + 5 · 0 failures** |

§테스트 기준 대조:
- **백엔드 정상·실패 흐름** — 위 테스트가 덮는다. 멱등성 항목도 결정 ⑧ 으로 **전부 구현·검증**했다(`CardIdempotencyTest` 8건).
- **내부 문맥 헤더 (결정 ②)** — `CardGatewayTest.timelineUsesVerifiedScopeAndIgnoresForgedInternalHeaders`(위조 999 → 나가는 헤더 7·31·41·gateway-api) · `operatingProfileInjectsVerifiedScopeAndDiscardsClientScope`(본문 범위 주입·폐기) · `InternalCardControllerTest.missingBusinessHeaderIsUnauthorized`(401) · `missingStoreScopeIsNotFound`(404). `ContextHeaderSpoofingTest` 의 기존 단언은 그대로고 낡은 주석만 현실에 맞췼다.
- **`InternalRestSupport` 단위 (결정 ③)** — 7건 전부 통과. 438 12건 무수정 통과.
- **어휘 어댑터 (결정 ⑥)** — `CardEffectPayloadTest` 13건이 표의 6행 양방향 + 단위 분기 + RANGE + JSON 통과 + `SETTLEMENT_DELAY`/`DAY` 400 + 구형 행 읽기를 고정한다.
- **FE-010 항목** — 이 MR 범위 밖 (결정 ①). 손대지 않았다.

테스트로 검증하지 않은 것과 이유:
- **Gateway → 실제 Simulation 의 CARD 왕복** — 가짜 하류 서버로 경로·헤더·본문 조립만 검증했다. 두 서비스를 함께 띄우는 통합 테스트 체계가 저장소에 없다. Compose 기동 후 수동 확인은 FE-010 실연동 착수 시 함께 한다.
- **내부 `5xx` 코드의 `SERVICE_UNAVAILABLE` 합침** — 설계대로다 (§제외 범위).
- **리터럴 `..` 경로** — standalone MockMvc 에서 Spring MVC 가 컨트롤러 전에 **500** 을 낸다. Nginx 가 정규화하므로 운영 경로가 아니고 이 MR 범위도 아니지만, Gateway 공통 예외 처리에서 400 으로 닫을지는 별도 확인 대상으로 남긴다.
