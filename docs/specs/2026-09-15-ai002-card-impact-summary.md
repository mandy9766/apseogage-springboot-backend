# AI-002 · CARD-09 저장 전 직접 카드 종합 영향 요약 구현

작성일: 2026-09-15
Jira: S15P21A308-292 (Sprint 3)

근거 Requirement:
- FR-SCN-022 (카드 저장 전 복수 효과의 종합 영향을 문장으로 요약 · AI가 새 금액·날짜·예측값을 생성하지 않음)
- FR-AI-004 (입력된 카드 효과를 요약 · 입력 요약에 새 효과를 섞지 않음)
- FR-AI-010 (잔액·이자·Cash Gap을 직접 계산·수정하지 않음 · 불일치 시 AI 응답 폐기)
- FR-AI-013 (AI 장애 시에도 직접 카드 편집·저장·Simulation 경로 유지)
- FR-AI-015 (영향 요약 단계의 상태·지연·오류를 요청 ID로 추적)
- NFR-034 (AI에 마스킹·집계 데이터만 전달 · Prompt·Payload·로그 민감정보 점검)
- BR-035 (종합 영향 요약은 확정 입력을 설명 · 근거 없는 금액·비율·날짜 생성 금지)

관련 API:
- `CARD-09` 저장 전 직접 카드 영향 요약 (`docs/api-spec/endpoints/card.md`, 상태 `REVIEW`) — **이 작업이 신설 구현한다.** 계약 자체는 바꾸지 않는다
- `AI-I02` 문장 생성 (`docs/api-spec/internal/ai.md`, 구현 완료) — **`purpose` 값을 하나 추가해 재사용한다**
- `CARD-10` 카드 나비효과 정성 추천 (`docs/api-spec/endpoints/card.md`) — 별개 API. 이 작업 범위 밖

관련 Event:
- 없음 (저장·Job 접수가 없는 동기 설명 요청이다)

이전 Spec:
- `docs/specs/2026-09-08-ai-tool-gateway.md` (AI Service 경계·오류 봉투 선행)
- `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md` (`scheduleMode`·실행 월 저장 계약의 선행)

요구사항과 차이:
- **`docs/api-spec/internal/ai.md:147` 의 `purpose` 값 목록이 코드와 어긋나 있다.** 문서는 4개(`DIAGNOSTICS_SUMMARY` / `CHAT_ANSWER` / `RESULT_EXPLANATION` / `ANOMALY_EXPLANATION`)를 적었는데 `ai/ai-service/app/api/schemas.py` 에는 `SETTLEMENT_ASSUMPTION_REVIEW` 가 더 있다(BE-008 잔여). 이 작업이 같은 행에 `CARD_IMPACT_SUMMARY` 를 추가하므로, **그 행을 코드 실제값에 맞춰 함께 채운다.** 누락된 값을 남겨두면 문서가 틀린 채로 유지된다
- 그 밖에 요구사항과의 차이 없음

API 변경 여부:
- 있음 — `AI-I02` Request 의 `purpose` 에 값 추가, 내부 신규 엔드포인트 1개 문서화. `CARD-09` 외부 계약은 변경 없음

Event Contract 변경 여부:
- 없음

---

## 목표

사용자가 아직 **저장하지 않은** 직접 입력 카드의 복수 효과를, 사용자가 입력한 값만 근거로
문장으로 설명한다. AI가 입력에 없는 금액·비율·날짜를 만들면 요약 전체를 버리고, 버려도
카드 저장과 Simulation 경로는 그대로 열려 있어야 한다.

## 구현 범위

1. **Scenario(`simulation-service`) 도메인** — 카드 단위 Safe Context(`CardSafeContext`)와
   생성 경계 인터페이스(`CardImpactNarrator`) 신설. 검증기는 기존 `ai/summary` 를 재사용한다
2. **입력값 → 검증 기준 수치 변환** — `effects[].value` · `durationMonths` · 실행 월을
   `SummaryMetric` 목록으로 만든다. **이 목록이 AI가 인용할 수 있는 숫자의 전부다**
3. **Scenario 내부 엔드포인트** — `POST /internal/stores/{storeId}/card-impact-summary`
4. **Gateway 공개 엔드포인트** — `POST /api/v1/businesses/{businessId}/stores/{storeId}/card-impact-summary`.
   Ownership 판정·타임아웃·`200 UNAVAILABLE` 축약을 여기서 한다
5. **AI Service** — `Purpose` 에 `CARD_IMPACT_SUMMARY` 추가, 전용 System Prompt,
   기존 `headline`·`body`·`limitations` 구조화 스키마 재사용
6. **문서** — `endpoints/card.md`(CARD-09 상태), `internal/ai.md`(purpose 행),
   `internal/simulation.md`(신규 내부 엔드포인트)

## 제외 범위

- **`CARD-01`~`CARD-05` 공개 카드 API** — 레인 B(FE-010 선행 작업)가 담당한다. 이 Spec은 카드를 저장하지 않으므로 의존하지 않는다
- **`CARD-10` 정성 나비효과 추천** — 입력 *전* 후보 안내다. CARD-09는 입력 *후* 요약이다 (AI 경계 가이드 §3.1.1)
- **FE 화면** — FE-010(편집기)·FE-011(확인 화면)이 소비자다. 이 작업은 API까지다
- **저장·Job·ScenarioVersion 생성** — 무상태 동기 요청이다
- **금융 예측·Cash Gap·잔액 계산** — Simulation Engine 영역이다. 요약은 "실제 잔액과 자금 부족 여부는 시뮬레이션 결과에서 확인합니다"로 넘긴다
- **AI-I02 의 기존 purpose 동작 변경** — 값 추가만 한다

## 핵심 설계

### 1. 기존 `SafeContext` 를 재사용하지 않는다 — 입력 타입이 다르다

`ai/summary/domain/SafeContext` 는 **월 단위**다(`month`, `unclassifiedCount`,
`dataCoverageDays`, `confidenceLevel`). 카드는 월이 아니라 효과 묶음이라 담을 자리가 없다.

`ai/chat` 이 같은 이유로 `ChatSafeContext` 를 따로 만든 선례를 그대로 따른다
(`AnswerNarrator` 주석 — "재사용하지 않는 이유는 입력 타입이다").

**재사용하는 것**: `SummaryVerifier` · `FigureExtractor` · `SafetyPolicyGuard` ·
`GeneratedSummary` · `SummaryMetric` · `MetricUnit` · `SummaryStatus`
**새로 만드는 것**: `CardSafeContext` · `CardImpactNarrator` · 매퍼 · Controller 2개

`CardSafeContext` 에 담기는 것은 **사용자가 방금 입력한 카드 필드뿐**이다 — 제목, 효과 목록,
`scheduleMode`, 실행 월. 계좌·거래·상대방 실명은 **담을 필드를 두지 않는다**(NFR-034).
기존 `SafeContext` 가 마스킹 함수 대신 타입으로 막은 방식을 그대로 쓴다.

### 2. 검증 기준 수치는 "사용자 입력값 그 자체"다

이 설계가 이 작업의 핵심이다. `SummaryVerifier.verify(summary, metrics)` 는 문장 속 금액·날짜가
`metrics` 에 있는지 대조하고 하나라도 어긋나면 문장 전체를 버린다. CARD-09에서 `metrics` 를
**사용자 입력값으로 채우면**, FR-SCN-022 의 수용 기준("AI가 새 금액·날짜·예측값을 생성하지
않는다")이 문구가 아니라 **코드로 강제된다.**

| 입력 | `SummaryMetric` |
|---|---|
| `effects[].value` (`valueUnit=KRW`) | `unit=KRW`, 원 단위 정수 |
| `effects[].value` (`valueUnit=RATE`, 예 `0.1`) | `unit=PERCENT`, `10.0` |
| `effects[].durationMonths` | `unit=COUNT` |
| `executionMonths` / `allowedMonths` | `SummaryMetric` 의 `from`·`to` 기간 |

**`RATE`(0.1) → `PERCENT`(10.0) 변환 지점을 매퍼 한 곳에만 둔다.** 두 군데에서 변환하면
LLM이 본 숫자와 대조하는 숫자가 갈라져, 맞는 요약이 폐기되거나 틀린 요약이 통과한다.

### 3. 내부 3상태를 외부 2상태로 축약한다

`SummaryStatus` 는 `VERIFIED` / `DISCARDED` / `UNAVAILABLE` 3개인데 CARD-09 응답의 `status` 는
`AVAILABLE` / `UNAVAILABLE` 2개다.

| 내부 | CARD-09 `status` | `summary` |
|---|---|---|
| `VERIFIED` | `AVAILABLE` | 문장 |
| `DISCARDED` (숫자 불일치) | `UNAVAILABLE` | `null` |
| `UNAVAILABLE` (장애·타임아웃·빈 응답) | `UNAVAILABLE` | `null` |

**축약은 응답에서만 하고 로그에서는 3개를 구분해 남긴다** — `DISCARDED` 와 `UNAVAILABLE` 은
원인이 다르고, FR-AI-015 가 요구하는 것은 요청 ID로 단계별 상태·오류를 구분하는 일이다.
화면이 두 경우를 다르게 안내할 필요가 생기면 그때 계약을 바꾼다. 지금 임의로 늘리지 않는다.

### 4. 실패는 전부 `200` 이다

AI 타임아웃·장애·숫자 불일치 어느 쪽도 `5xx` 가 아니다 — `200` + `status=UNAVAILABLE` +
`summary=null` 이다(공통 규약 §13.5, FR-AI-013). **AI 장애가 화면을 막지 않는다.**
`400`·`401`·`404`·`429` 는 AI를 부르기 *전* 단계에서만 난다.

### 5. 타임아웃은 호출자가 정한다

`Gateway → Scenario → AI Service` 에서 **AI Service 호출 상한 20초**(공통 규약 §13.5).
Nginx `proxy_read_timeout 60s` 보다 서버가 먼저 끊는다. 재시도는 두지 않는다 —
무상태 동기 요청이라 클라이언트가 같은 요청을 다시 보내면 되고 중복 상태가 생기지 않는다(§13.6).

### 6. 프롬프트와 응답 본문을 로그에 남기지 않는다

NFR-034. 남기는 것은 `requestId` · 단계 · 소요시간 · 내부 3상태 · 불일치 지표 **코드**뿐이다.
재생성을 하게 되더라도 어긋난 **값**은 다시 보내지 않는다 — 값을 보내면 모델이 그 값을 문장에
그대로 박아 통과시켜, 검증이 "AI가 맞는지"가 아니라 "지시를 따랐는지"를 보는 것이 된다
(`SafeContext.retryWith` 주석의 기존 판단과 같다).

### 7. 저장·Job·ScenarioVersion 을 만들지 않는다

CARD-09 처리 규칙 §4. 트랜잭션 경계가 없다. 멱등성 키도 두지 않는다 — 쓰기가 없어 중복 요청이
상태를 바꾸지 않는다.

## API 영향

| 대상 | 변경 |
|---|---|
| `CARD-09` (`endpoints/card.md`) | 계약 변경 **없음.** 상태 표기만 구현 반영 |
| `AI-I02` (`internal/ai.md`) | `purpose` 에 `CARD_IMPACT_SUMMARY` 추가. **같은 행의 누락값 `SETTLEMENT_ASSUMPTION_REVIEW` 도 함께 채운다** (위 "요구사항과 차이") |
| `internal/simulation.md` | `POST /internal/stores/{storeId}/card-impact-summary` 신규 문서화 |
| Gateway | `/api/v1/businesses/{businessId}/stores/{storeId}/card-impact-summary` 신규 공개 라우트 |

## DB 영향

없음. 테이블·컬럼·인덱스·Migration 모두 추가하지 않는다. 저장하는 것이 없다.

## Event 영향

없음. Topic·Producer·Consumer·Outbox 어느 것도 추가하지 않는다.

## 예외 상황

| 상황 | 처리 | 근거 |
|---|---|---|
| `effects` 가 비었거나 형식 위반 | `400 VALIDATION_ERROR`. AI를 부르지 않는다 | CARD-09 §3 |
| `scheduleMode=USER_SELECTED` 인데 `executionMonths` 가 빔 | `400 VALIDATION_ERROR` | 실행 월 공통 계약 |
| 인증 실패 | `401 UNAUTHORIZED` | CARD-09 §3 |
| 매장 없음 · Ownership 불일치 | `404 RESOURCE_NOT_FOUND` (403이 아니다 — 존재 여부를 노출하지 않는다) | CARD-09 §3 |
| 공통 AI 요청 제한 초과 | `429 TOO_MANY_REQUESTS` | CARD-09 §3 |
| AI Service 20초 초과 | `200` + `UNAVAILABLE` + `summary=null` | 공통 규약 §13.5 |
| AI Service 5xx·연결 실패 | `200` + `UNAVAILABLE` | FR-AI-013 |
| 빈 문장 반환 | `200` + `UNAVAILABLE`. **빈 문장을 정상으로 취급하지 않는다** | `GeneratedSummary.isBlank()` 기존 계약 |
| 문장에 입력에 없는 금액·날짜 | 문장 **전체** 폐기 → `200` + `UNAVAILABLE`. 부분 수정하지 않는다 | FR-AI-010, AI 경계 가이드 §6 |
| 문장에 금융상품명·가입 유도 | `SafetyPolicyGuard` 가 차단 | FR-AI-011 |
| LLM API Key 미설정 | 기동 실패가 아니라 호출 시 `UNAVAILABLE` | FR-AI-013 |

## 테스트 기준

**정상 흐름**
- [ ] 직접 효과 1개 + 나비효과 1개(복수 효과) 카드를 요약하고 `status=AVAILABLE` · `summary` 가 비어 있지 않다
- [ ] `limitations` 에 "직접 입력 효과 설명이며 금융 예측 결과가 아닙니다" 계열 한계가 포함된다
- [ ] 저장이 일어나지 않는다 — 요청 전후 카드·ScenarioVersion·Job 건수가 같다

**실패 흐름**
- [ ] AI Service 타임아웃 → `200` · `UNAVAILABLE` · `summary=null`. **같은 입력의 카드 저장·Simulation 경로가 계속 동작한다** (FR-AI-013)
- [ ] AI가 입력에 없는 금액(예 `1,200,000원`)을 넣은 문장 → 폐기되어 `UNAVAILABLE`
- [x] AI가 입력에 없는 날짜(예 `2026-12-01`)를 넣은 문장 → 폐기
- [!] **연-월 표기(`2026-12`)는 폐기되지 않는다** — 아래 "알려진 제한" 참고. 작성 당시 이 기준은 재사용 대상 추출기가 연-월을 읽는다고 전제했는데, 읽지 않는다
- [ ] 빈 문장 반환 → `UNAVAILABLE` (통과시키지 않는다)
- [ ] 다른 사업장의 `storeId` → `404`

**Edge Case**
- [ ] `valueUnit=RATE` `0.1` 을 AI가 `10%` 로 쓰면 **통과**하고 `1%` 나 `0.1%` 로 쓰면 **폐기** (단위 변환 지점이 하나임을 증명한다)
- [ ] `scheduleMode=AUTO_PLACED` + `allowedMonths` 여러 개 — 요약이 특정 월을 확정 사실로 단정하지 않는다
- [ ] 효과 10개 이상 — 20초 예산 안에 응답하거나 `UNAVAILABLE`
- [ ] 로그에 프롬프트 본문·응답 본문·카드 제목 원문이 남지 않는다 (NFR-034)
- [ ] 같은 요청 2회 전송 — 서버 상태가 달라지지 않는다

**회귀**
- [ ] `AI-I02` 의 기존 purpose(`DIAGNOSTICS_SUMMARY`·`CHAT_ANSWER`·`RESULT_EXPLANATION`·`ANOMALY_EXPLANATION`·`SETTLEMENT_ASSUMPTION_REVIEW`) 동작이 그대로다


---

## 구현 결과 — 2026-09-16

| 층 | 만든 것 |
|---|---|
| AI Service | `Purpose` 에 `CARD_IMPACT_SUMMARY`, `CardImpact` 문맥 타입, 전용 System Prompt·용도 안내 |
| Scenario 도메인 | `CardEffectInput` · `CardSafeContext` · `CardImpactInput` · `CardImpactSummary` |
| Scenario 응용 | `CardImpactMetricAssembler`(검증·단위 변환) · `CardImpactNarrator` · `CardImpactSummaryService` |
| Scenario 연동 | `AiServiceCardImpactNarrator` (`AI-I02`, 20초 상한, 재시도 없음) |
| Scenario 공개 | `POST /internal/stores/{storeId}/card-impact-summary` (`SIM-I03`) |
| Gateway | `POST /api/v1/businesses/{businessId}/stores/{storeId}/card-impact-summary` |

Spec 대비 달라진 것 하나 — **`CardSafeContext` 에 효과의 금액·비율을 담지 않는다.** 숫자는
`metrics` 로만 보내고 효과는 `metricCode` 로 그 목록을 가리킨다. 같은 값이 두 곳에 있으면
모델이 표기가 다른 쪽을 베끼는데 소비자는 `metrics` 하고만 대조하므로 멀쩡한 요약이 폐기된다.
설계 2("검증 기준 수치는 사용자 입력값 그 자체")를 더 강하게 지키는 방향이라 계약 변경은 없다.

## 해소됨 — 기간 주장 검증 (2026-09-16, 2차 리뷰 반영)

Spec 작성 시점에는 공용 `FigureExtractor`가 연-월과 개월을 읽는다고 전제했는데 읽지 않는다.
그래서 **이 기능이 만들도록 설계된 두 주장**("언제부터", "얼마 동안")이 교차검증 밖에 있었다.
게다가 1차 구현이 표기 어색함을 고치려고 프롬프트에 "'건'이 아니라 '개월'로 쓰라"를 넣어
검증 가능한 표기에서 검증 불가능한 표기로 모델을 밀어냈다 — 공백을 넓힌 셈이다.

**미루던 근거가 불완전했다.** "공용 추출기를 고치면 챗봇이 무너진다"는 참이지만, 공용 계층을
고칠 때만 성립한다. `ai/cardimpact` 안의 용도 전용 가드는 공유 클래스에 한 줄도 닿지 않는다.

`CardPeriodGuard`가 초안 문장에서 연-월·단독 월·적용 개월을 뽑아 대조한다.

| 항목 | 결정 |
|---|---|
| 허용 월 | `USER_SELECTED`면 확정 실행 월, `AUTO_PLACED`면 허용 월. **프롬프트가 출력하는 목록과 글자 그대로 같다** |
| 허용 개월 | 적용되는 효과의 `durationMonths`. 창 계산용 기본값 1은 넣지 않는다 |
| 지표 기간(`from`·`to`) | 허용하지 않는다. 프롬프트에 렌더링되지 않아 모델이 본 적이 없다 |
| `startOffsetMonths` | 허용하지 않는다. 모델에게 가는 경로가 없다 |
| 전체 날짜 | 뽑지 않는다. 공용 검증기의 영역이고 거기서 이미 폐기된다 |
| 공용 `VerificationResult` | 건드리지 않는다. `mismatchCount`의 계약은 "숫자 개수"이고 세 서비스가 같은 뜻으로 읽는다 |

검증 기준을 "모델에게 준 것"으로 좁힌 결과, 종료 월을 계산해 쓰거나(`2026-10부터 2026-12까지`)
기간을 더한 합계(`총 4개월`)를 말하면 폐기된다. AI가 기간을 계산하는 것을 합법화하지 않는다.

**제목 인용 처리.** 카드 이름에 월이 들어 있으면("12월 프로모션") 그 글자가 주장으로 오인되므로
제목과 글자 그대로 같은 구간을 지운다. 단 **제목이 기간 표기 그 자체면 지우지 않는다** —
제목은 공백만 아니면 되므로 `"3"`·`"3개월"` 도 유효한 제목이고, 그런 제목을 지우면 문장의 모든
`3` 이 사라져 사용자가 제목 한 글자로 기간 대조를 꺼 버릴 수 있다. 인용과 주장을 구분할 방법이
없는 경우에는 주장으로 본다(fail-closed).

**남은 한계.** 카드 제목을 변형해 인용한 월은 막지 못한다(글자 그대로의 인용만 지운다).
`startOffsetMonths`가 모델에게 가지 않아 오프셋이 있는 카드에서 시작 월을 정확히 말할 수단이
없다. 둘 다 별도 작업으로 남긴다(이슈 미생성).

## 미해결 — 공통 AI 요청 제한 (`429`)

Spec 예외 상황 표와 `CARD-09` 오류 계약이 `429 TOO_MANY_REQUESTS`를 적었는데 **구현이
없다.** Gateway 가 상류 `429`를 옮기기만 하고 상류에도 제한이 없다. 이 Spec 은 타임아웃
20초만 구현 범위로 다뤘고 요청 제한은 다루지 않았다 — 제외 범위에도 적지 않았다.
Spec 의 누락이다.

`effects[]` 개수 상한도 같은 줄기로 비어 있다. 저장소에 선례가 없어 임의로 숫자를
정하지 않았다.

범위 결정이 필요하다 — 공통 제한을 구현할지, 계약에서 `429`를 내릴지, 미구현 조항으로
남길지. 결정 전까지 계약을 바꾸지 않는다. 자세한 근거는 `endpoints/card.md` CARD-09
구현 메모에 있다.

## 검증

2026-09-16 리뷰 반영 후, `origin/Develop`(`be7976a`) 병합 상태 기준이다.

| 대상 | 결과 |
|---|---|
| AI Service `pytest` 전체 | 151건 통과 |
| `simulation-service` 신규 (`ai.cardimpact`) | 51건 통과 |
| `gateway-api` 신규 (`cardimpact`) | 12건 통과 |

## 리뷰 반영 — 2026-09-16 (1차)

| 지적 | 처리 |
|---|---|
| 큰 금액이 `400` 이 아니라 `503` 으로 나간다 | `MAX_METRIC_VALUE` 상한을 검증에 추가. `longValueExact` 가 던지는 `ArithmeticException` 은 `GlobalExceptionHandler` 의 `IllegalArgumentException` 분기에 걸리지 않아 500 이 됐다. 비율은 예외 없이 `Infinity` 가 됐다 |
| `AUTO_PLACED` 인데 확정 실행 월이 Safe Context 에 실린다 | 조립에서 `USER_SELECTED` 가 아니면 `executionMonths` 를 빈 목록으로 넘긴다. 프롬프트가 우연히 막고 있던 것을 타입 경계로 옮겼다 |
| 없는 테스트(`CardImpactRouteTest`)를 안전장치로 적었다 | `CardImpactContractParityTest` 를 실제로 만들어 두 서비스의 레코드 컴포넌트를 대조한다. 주석도 그 이름으로 고쳤다 |
| `schema.d.ts` 가 Develop 의 `--alphabetize` 도입과 충돌한다 | 병합에서 Develop 판을 받고 재생성했다. 결과는 Develop 판 + 102줄 추가, 삭제 없음 |
| `429` 가 계약에만 있고 구현이 없다 | 위 "미해결" 절에 기록. 범위 결정 전까지 계약을 바꾸지 않는다 |
| "별도 이슈로 분리했다"는 이슈가 없다 | "별도 작업으로 남긴다(이슈 미생성)"로 고쳤다 |

## 리뷰 반영 — 2026-09-16 (2차)

| 등급 | 지적 | 처리 |
|---|---|---|
| HIGH | 기간 주장이 교차검증 밖이다 | `CardPeriodGuard` 신설. 위 "해소됨" 절 |
| HIGH | `rateBasis`·`effectType`이 마스킹 없이 프롬프트에 원문으로 박힌다 | 분모는 허용목록, 유형은 형식 검사. **실제 차단선은 프롬프트** — 알려진 라벨만 싣고 모르면 절을 생략한다 |
| HIGH | 어댑터 179줄이 무테스트다 | `AiServiceCardImpactNarratorContractTest` 신설. 발신 본문을 실제 HTTP 로 잡아 수신 스키마와 대조한다 |
| MEDIUM | 받지 않는 `confirmedByUser`를 프롬프트가 단언한다 | 역할 라벨에서 확인 단언 제거. 필드는 계속 받지 않는다 — **payload 에 없는 사실을 단언하지 않는다**가 결정 근거다 |
| MEDIUM | 타 사업장·요청 ID 테스트가 없다 | Gateway 테스트 7건 추가. 사업장 거절과 매장 거절이 구분되지 않음도 고정 |
| MEDIUM | 거대 금액이 500 이다 | 1차에서 이미 닫혔다 |
| MEDIUM | `429`가 계약에만 있다 | 범위 결정. 위 "미해결" 절 |

2차 리뷰가 검토 대상을 `574019d`로 적었으나 그 커밋에 없던 파일을 근거로 들었다. 항목마다
관찰 시점이 섞여 있어 전부 현재 코드로 다시 확인한 뒤 반영했다.

**강제 수단을 두지 않기로 한 것.** 모델이 "사장님이 확인하신 …"을 쓰면 교차검증도
안전정책도 잡지 못한다. 문구 패턴을 안전정책에 넣지 않은 이유는 "확인"이 이 용도의 정상
어휘이기 때문이다 — 계약의 응답 예시가 "시뮬레이션 결과에서 확인합니다"다. CARD-09는
재생성이 없어 오탐 비용이 곧 `UNAVAILABLE`이다. 공용 클래스를 건드리지 않는 로컬 가드로
닫을 수는 있다는 사실을 함께 남긴다 — 다음 사람이 "방법이 없었다"로 읽지 않도록.

카드 제목 자유 텍스트를 통한 확인 단언 재유입은 이번 범위 밖이다. 제목은 마스킹 패턴만
거치고 내용은 그대로 전달된다.

## 리뷰 반영 — 2026-09-16 (6차)

| 등급 | 지적 | 처리 |
|---|---|---|
| HIGH | 같은 수치의 `RATE`·`RATE_POINT` 가 함께 있으면 단위 혼동이 통과한다 | 두 허용 집합의 교집합에 든 값은 **연결을 판정할 수 없으므로 폐기**한다(`Reason.AMBIGUOUS`) |
| MEDIUM | 정밀도 보존이 Python 수신 단계에서 끊긴다 | 라우터가 JSON 파서 단계에서 `Decimal` 로 읽고 `Metric.value` 를 `Decimal` 로 바꿨다 |

**①의 대가.** 두 비율 효과의 크기가 같으면 그 값을 언급한 **정상 문장도** 폐기된다. 값을
효과에 잇는 구조화 주장(응답 계약 변경)이 정공법이지만 이번 범위가 아니다. 통과시키는
쪽은 단위를 바꿔 말한 문장이 검증을 지나는 것이고 폐기하는 쪽은 요약이 비가용이 되는
것인데, 후자를 택했다 — 카드 저장과 Simulation 은 이 경로를 거치지 않는다(`FR-AI-013`).
읽지 못한 기간 표기를 불일치로 보는 판단과 같은 결이다.

**②는 애노테이션만으로 안 된다.** 실측했다 — `model_validate_json` 도 `float` 을 거쳐
`Decimal` 로 선언해도 잘린다. 정밀도는 JSON 파서에서 지켜야 하고,
`json.loads(body, parse_float=Decimal)` 의 결과를 Starlette 의 `Request._json` 캐시에
미리 채워 FastAPI 본문 처리가 그 값을 쓰게 했다. 요청 쪽 `float` 필드가 `Metric.value`
하나뿐이라 영향 범위가 좁다(`confidence` 는 LLM 응답 모델이다).

이 건의 피해는 "틀린 값이 통과"가 아니라 **"멀쩡한 요약이 폐기"** 다. 모델이 프롬프트의
값을 정확히 인용해도 소유 서비스가 원래 값과 대조해 버린다 — 숫자를 만들지 않았는데
요약이 사라진다.

## 리뷰 반영 — 2026-09-16 (5차)

| 등급 | 지적 | 처리 |
|---|---|---|
| HIGH | 입력 비율을 **반올림한 값**으로 검증한다 | `SummaryMetric#percent`(`double`, 소수점 첫째 자리 반올림) 대신 정규 생성자에 `BigDecimal` 을 그대로 넘긴다. 프롬프트도 기존 `exact` 경로를 이 용도까지 넓혔다. 공유 팩터리는 다른 소비자가 써서 그대로 둔다 |
| HIGH | `RATE_POINT` 의 `%p` 뜻이 전달에서 사라진다 | 효과 문맥에 `valueUnit` 을 싣고 프롬프트가 `%p` 를 쓰게 했다. **출력만으로는 안 닫힌다** — 공용 추출기가 `%` 와 `%p` 를 같은 패턴으로 잡으므로 `CardRateUnitGuard` 가 문장 표기를 입력 단위와 대조한다 |
| MEDIUM | 콤마 없는 네 자리 개월 수가 검증을 우회한다 | 정규식이 콤마 없는 정수도 잡는다. 자리 구분이 잘못된 표기(`1,0000개월`)는 읽지 못한 주장이므로 불일치로 본다 |

**입력 거절이 아니라 정밀도 보존을 택한 이유.** 자릿수를 검증에서 끊으면 현재 계약이
허용하는 입력 범위를 좁히는 별개 결정이 된다. 그리고 `SummaryVerifier` 가 대조 전에
`stripTrailingZeros` 로 정규화하므로 "자릿수를 고정하지 않으면 `10.0` 과 `10.00` 이 다른
키가 된다"던 기존 근거는 성립하지 않았다.

**공유 계층을 건드리지 않았다.** `MetricUnit` 에 값을 더하는 쪽이 정공법으로 보이지만,
그 enum 과 `SummaryMetric` 은 `validate-ai-contract-parity.cjs` 의 `required` 목록이라
financial·simulation 양쪽이 함께 바뀌고 챗봇·결과 설명·진단 요약이 같은 것을 읽는다.
`CardPeriodGuard` 와 같은 판단으로 용도 안에 가드를 하나 더 두었다.

`CardEffect` 의 `valueUnit` 은 어댑터 계약 테스트의 **금지 필드에서 뺐다.** 이 payload 가
막는 것은 *값*이지 값의 뜻이 아니다. `value` 는 계속 금지다.

## 리뷰 반영 — 2026-09-16 (3차)

| 등급 | 지적 | 처리 |
|---|---|---|
| LOW | 어댑터 계약 테스트가 수신 스키마를 **옮겨 적었다** | `schemas.py` 의 `CardEffect`·`CardImpact` 필드를 실제로 읽어 대조한다. 옮겨 적으면 Java 쪽 추가만 잡고 Python 쪽 변경은 못 잡는다 — 그게 이 테스트가 막으려던 실패 모양이다 |
| LOW | 숫자만으로 된 제목이 기간 가드를 무력화한다 | 재현 테스트로 확인 후 수정. 제목이 기간 표기 그 자체면 지우지 않는다 |
| LOW | 라벨 조회 실패가 아무 데도 남지 않는다 | 유형·분모 모두 `debug` 한 줄. 서버가 기계 토큰으로 좁혀 둔 값이라 남겨도 자유 텍스트가 아니다 |
| LOW | 효과 공통 계약의 교차 규칙 하나를 강제하지 않는다 | 지출 비율 변화 + 매출 분모를 `400` 으로 막는다. 유형 집합 전체를 닫지 않고 계약이 이름을 적어 둔 쌍만 막는다 |

`CardPeriodGuardTest` 가 공백 들여쓰기로 들어가 있던 것도 탭으로 맞췄다(`.editorconfig`).

**Develop 이 424(MR CI 게이트)를 되돌렸다.** `429ecef` 로 `--alphabetize` 와 `frontend/ci/` 검사,
CI 의 계약 드리프트 검사가 모두 사라졌다. 이 브랜치의 타입 파일은 되돌리기 전 기준으로 정렬본이라
병합 후 정렬 없이 재생성했다. 되돌림은 Develop 의 결정이므로 충돌 해결 중에 되살리지 않는다.
출력 순서 불안정도 함께 돌아왔고 그것을 잡아 주던 회귀 테스트가 없다 — 이 브랜치가 만든 문제가
아니다.
