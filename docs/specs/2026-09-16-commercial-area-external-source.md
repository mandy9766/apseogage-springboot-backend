# 외부 상권 근거 연동 — 서울시 상권분석 OpenAPI

작성일: 2026-09-16

Jira: S15P21A308-392 (Sprint 4) — `[AI-010-2] 외부 상권 동의·capability·상세 출처 처리` · 고대영 · 상태 `해야 할 일`

> 상위 업무 `AI-010`(`S15P21A308-299`)은 `sprint-3` 라벨이고 `-392` 자체에는 Sprint 라벨이 없다.
> 현재 진행 중인 Sprint 4에 넣어 쓴다. 선행 `[AI-010-1]`(`S15P21A308-391`)은 `완료`다.

근거 Requirement:
- `FR-AI-017` — 허용된 경우 외부 상권 데이터로 지역·업종 지표를 조회해 답변에 활용. 제공 기관·기준 지역·기준 기간·갱신 시점을 표시하며 연동 불가 시 이용 불가를 명확히 안내
- `FR-AI-018` — 출처·근거 수치·해석 한계·후속 질문을 함께 제공. 근거가 내 가게·계획·외부 상권 중 어디에서 왔는지 구분 가능
- `FR-AI-016` — 권한이 확인된 현재 사업장의 조회 Tool 결과만 사용
- `FR-AI-019` — 원문 계좌번호·인증정보·불필요한 개인정보를 AI에 전달하지 않음
- `FR-AI-020` — 조회·설명 전용. 상태 변경 금지
- `FR-AI-013` — AI 장애 시에도 조회 수치 경로 유지
- `NFR-034` — AI Tool은 마스킹·집계 데이터만 전달
- `NFR-007` — 사업장 격리
- `BR-045` — **외부 상권 데이터 답변은 제공 기관·지역·기간·갱신 시점을 표시하고 연결되지 않은 지표를 추정해 채우지 않는다**
- `BR-013` — AI의 모든 금액·날짜는 Engine 또는 승인 입력으로 추적 가능해야 한다

관련 API:
- `AI-11` (`docs/api-spec/endpoints/ai.md`) — `sources[]`의 `EXTERNAL` 필수 필드를 채운다
- `AI-14` (동 문서) — `capabilities[]`의 `COMMERCIAL_AREA_READ` 상태가 `CAPABILITY_NOT_INTEGRATED`에서 벗어난다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-08-ai-tool-gateway.md` — Tool Allowlist·Gateway 구조
- `docs/specs/2026-09-09-chatbot-answer-orchestration.md` — `AI-11` 오케스트레이션·교차검증 루프
- `docs/specs/2026-09-10-ai-query-context.md` — `AI-14` capability 판정·동의 게이트

요구사항과 차이:
- **`OQ-054`** — 기준 지역(행정동)·업종을 Simulation이 얻을 경로가 없었다. **`RESOLVED`(2026-09-16)** — `simulation` 스키마에 사업장별 상권 프로필을 두고 사용자가 설정하는 (1)안을 채택했다. 근거와 선택지는 `docs/open-questions.md` `OQ-054`. 아래 §핵심 설계 1이 그 결정의 구현 형태다.
- `OQ-054`에 **팀 확인이 남은 항목**이 하나 있다 — `FR-AI-017`에 "사용자가 지역·업종을 고른다"는 문구가 없다. 이것을 `FR-AI-017`이 말하는 "지역·업종 지표 조회"의 전제로 읽을 수 있는지 팀이 확인한다. 읽을 수 없다면 `FR-AI-017` 수정이 선행되어야 한다.

API 변경 여부:
- **공개 HTTP 계약(`docs/api-spec/**`) 변경 없음.** `AI-11` 계약은 이미 `sources[].provider`·`dataset`·`region`·`period`·`updatedAt`·`retrievedAt`·`freshness`를 `EXTERNAL`일 때 필수로 정의한다. 현재 구현이 이 필드를 담지 않을 뿐이므로 **기존 계약의 미구현분을 채우는 것**이지 계약 변경이 아니다.
- **Simulation Internal REST 2개를 신설한다** (상권 프로필 설정·조회). `/internal/**`은 Nginx를 통해 외부로 라우팅하지 않으므로(`.claude/harness/architecture-rules.md`) 공개 계약이 아니다.
- 단 `docs/api-spec/endpoints/ai.md`의 **서술 2곳이 이 작업으로 사실과 어긋난다** (§API 영향 참조). 수정은 사용자 승인 후 별도로 한다.

Event Contract 변경 여부:
- 없음

---

## 원자료 규격 — 2026-09-16 실측

| 항목 | 값 |
| --- | --- |
| 추정매출-행정동 | `VwsmAdstrdSelngW` (`OA-22175`) |
| 점포-행정동 | `VwsmAdstrdStorW` (`OA-22172`) |
| 엔드포인트 | `http://openapi.seoul.go.kr:8088/{KEY}/{TYPE}/{SERVICE}/{START}/{END}/{STDR_YYQU_CD}` |
| 공통 키 | `STDR_YYQU_CD`(`20262` = 2026년 2분기) · `ADSTRD_CD` · `SVC_INDUTY_CD` |
| 쓰는 값 | `THSMON_SELNG_AMT`(분기 총매출) · `THSMON_SELNG_CO`(매출건수) · `SIMILR_INDUTY_STOR_CO`(동종업종 점포수) |
| 제약 | 1회 최대 1000행 · 갱신주기 **분기** · 공공누리 1유형 · 제공기관 서울신용보증재단 |

> **`OA-22175`의 `/S/1/` 경로는 "종료된 서비스" 안내를 띄운다.** 데이터셋은 살아 있고
> `/A/1/`(OpenAPI 탭)에서 정상 조회된다. 종료로 오인하지 않는다.

### Spec 정정 — 점포수는 연간이 아니라 분기다

§핵심 설계 4는 처음에 "매출은 분기 갱신, 점포수는 연간 갱신"이라고 적었으나, 실측 결과
**점포 자료도 `STDR_YYQU_CD`를 가진 분기 단위**다. 분자·분모의 기준 시점이 어긋날 수 있다는
결론은 그대로이고 단위만 연→분기로 바뀐다. 컬럼은 `store_count_base_year_quarter`다.

---

## 목표

챗봇이 "우리 동네 같은 업종은 보통 얼마나 파나?" 류의 질문에 **서울시 상권분석 서비스의 확정 수치**로 답할 수 있게 한다.

핵심은 두 가지다.

1. **`COMMERCIAL_AREA_READ` Tool 구현체를 붙인다.** 나머지 경로(동의 게이트·capability 판정·경고 전달·교차검증)는 이미 구현되어 있고 구현체만 비어 있다.
2. **내 가게 값과 상권 값을 비교하는 파생 지표를 Backend가 만든다.** 이것이 없으면 "상권 평균 대비 1.4배"를 AI가 계산하게 되고, 그 숫자는 `metrics`에 없어 `SummaryVerifier`가 답변 **전체를 폐기**한다. 비교 질문이 영구히 실패한다.

### 답할 수 있게 되는 질문 / 답할 수 없는 질문

| 답할 수 있다 | 근거 지표 |
| --- | --- |
| 우리 동네 같은 업종 평균 매출은 얼마야? | `AREA_AVG_MONTHLY_SALES` |
| 우리 가게는 상권 평균 대비 어느 정도야? | `STORE_VS_AREA_AVG_RATIO` (파생) |
| 이 동네에 우리 업종 가게가 몇 개나 있어? | `AREA_STORE_COUNT` |

| 답하지 않는다 | 이유 |
| --- | --- |
| **우리 가게 매출이 상권 상위 몇 %야?** | 원자료가 상권 합계만 제공하고 점포별 분포(분위수·중앙값)를 제공하지 않는다. 분포를 가정해 백분위를 만드는 것은 `BR-045`가 금지한 "연결되지 않은 지표를 추정해 채우는" 행위다 |
| 옆 가게·특정 경쟁점 매출 | 개별 점포 자료가 없다 |
| 이번 달·지난주 상권 | 분기 단위이며 2~3분기 지연된다 |
| 서울 외 지역 | 서울시 자료다 |

**"상위 몇 %"는 이 Spec의 명시적 비목표다.** 사용자가 그렇게 물으면 평균 대비 비교로 답하고, 백분위를 낼 수 없다는 사실을 `limitations`로 함께 반환한다.

---

## 구현 범위

1. `simulation` 스키마에 테이블 3개를 추가한다 — 상권 참조 2개 + 사업장 상권 프로필 1개 (Flyway `V24`).
2. 서울시 상권분석 CSV/OpenAPI 원자료를 참조 테이블로 적재하는 **일회성 적재 경로**를 만든다.
3. 사업장 상권 프로필 **설정·조회 Internal REST 2개**를 추가한다 (`OQ-054` (1)안).
4. `CommercialAreaReadTool`(`ReadOnlyTool` 구현체)을 추가한다. 프로필 + 참조 테이블만 읽는다.
5. `ChatMetricAssembler`에 `COMMERCIAL_AREA_READ` 매핑과 **STORE × EXTERNAL 교차 파생 지표** 단계를 추가한다.
6. `AnswerSource`·`ChatAnswerResponse.Source`에 `EXTERNAL` 필수 필드를 추가한다.
7. 외부 근거를 쓴 답변에 **백분위 불가 한계 문구를 Backend가 주입**한다.
8. 자료가 기준 분기보다 오래되면 `DATA_STALE` 경고를 낸다.
9. `application.yml`·`.env.example`에 설정 키를 추가한다. **키 값은 넣지 않는다.**

---

## 제외 범위

- **백분위·순위·분위수 산출** — 원자료에 없다. `BR-045`.
- **요일별·시간대별·성별·연령대별 분해 지표** — 원자료에는 있으나 1차 범위에서 제외한다. `metrics` 개수가 폭증해 교차검증 대상이 커지고, 비교 질문 하나를 성립시키는 것이 이번 목표다.
- **서울 외 지역** — 자료가 없다. `NO_DATA_AVAILABLE`.
- **상권(골목상권) 단위** — 사업장 주소를 골목상권 폴리곤에 매칭하는 수단이 없다. 행정동 단위로 시작한다.
- **주기적 갱신 배치·Scheduler** — 분기 갱신 자료다. 1차는 수동 적재로 하고, 자동화는 필요해지면 별도 업무로 뺀다.
- **상권 프로필의 공개 API·Gateway 라우팅·설정 화면** — 이 Spec은 Simulation Internal REST까지다. 프런트가 쓰려면 공개 API ID 신규 발급(`docs/api-spec`) + Gateway 라우팅이 필요하고, 그건 `FE-024`와 함께 별도 업무로 뺀다. **그전까지 프로필은 운영자가 Internal REST로 설정한다** — 이 Spec의 범위에서 사용자가 화면으로 설정할 수는 없다. §결정 완료 참조.
- **프런트 화면** — `FE-024` 범위다. 이 Spec은 Backend 계약까지다.
- **`AI-11` 응답의 다른 미구현 필드** — `basis.asOf`·`basis.stale`·`warnings[].message`·`sources[].navigation`·`metrics[].sourceIds`의 지표별 세분화는 계약에 있으나 현재 미구현이다. **이 작업으로 생긴 문제가 아니므로 건드리지 않는다.** `sources[].navigation`만 `EXTERNAL` 필수라 §핵심 설계 5에서 최소한으로 다룬다.
- **소상공인시장진흥공단 상가정보·소상공인365** — 전자는 매출이 없고 후자는 API가 아닌 1회성 파일이다. 후보에서 제외한다.

---

## 핵심 설계

### 1. 기준 지역·업종은 사업장 상권 프로필에서 온다 — `OQ-054` (1)안

`CommercialAreaReadTool`은 **행정동코드 + 서울시 서비스업종코드**가 있어야 조회할 수 있는데 Simulation은 둘 다 갖고 있지 않다. 주소는 `core.store.address`(Auth)·`financial.store_profile.address`(Financial)에 있고, 업종은 `core.business.business_type`(Auth)에 있다. 셋 다 읽을 수 없다 (CLAUDE.md §6).

**접근 경로만의 문제가 아니다.** `core.business.business_type`은 `CAFE`/`RESTAURANT`/`ETC` **3종뿐**이고(`docs/ERD.sql` `COMMENT ON COLUMN core.business.business_type`, `FR-AUTH-004`) 서울시 생활밀접업종은 100개다. `ETC`는 어떤 업종코드에도 대응하지 않는다. **어디서 값을 가져오든 자동 매핑이 원리적으로 성립하지 않는다.**

따라서 `simulation.business_commercial_profile`에 사업장별로 행정동코드·업종코드를 보관하고, **사용자가 확인한 값만 넣는다.** 추정하지 않는다.

```
PUT  /internal/businesses/{businessId}/commercial-profile   설정
GET  /internal/businesses/{businessId}/commercial-profile   조회
```

규칙:

- **`businessId`는 경로가 아니라 헤더(`X-Business-Id`)가 정본이다.** 기존 Internal 호출(`StoreFinancialReadTool`)과 같은 규약을 쓴다. 경로 값과 헤더가 다르면 거절한다.
- **LLM은 이 값을 고를 수 없다.** `businessId`는 `ToolCode.RESERVED_PARAMETERS`에 있어 `OwnershipGuard`가 걷어내고, Tool은 `AiRequestContext`의 범위만 쓴다 (`FR-AI-016`, `NFR-007`).
- **쓰기 Tool을 만들지 않는다.** 이 설정은 Internal REST이고 `ToolCode`에 등록하지 않는다. AI가 프로필을 바꿀 수 있으면 자기가 비교 대상을 고르게 된다 (`FR-AI-020`).
- 프로필이 없으면 Tool은 **빈 `Map`을 반환**한다 (§8).
- 설정값은 `confirmed_by_user_id`·`confirmed_at`과 함께 저장한다. `BR-045`가 요구하는 "기준 지역 표시"의 출처가 사용자 확인이라는 사실을 추적 가능하게 둔다.

> **남은 한계.** 사용자가 화면에서 이 값을 고르려면 공개 API ID + Gateway 라우팅이 필요하고 그건 이 Spec 범위 밖이다(§제외 범위). 그때까지 프로필은 운영자가 Internal REST로 넣는다.

### 2. 실시간 호출이 아니라 사전 적재

분기 갱신 자료를 질문마다 외부로 호출할 이유가 없다. 사전 적재하면,

- `ToolExecutionPolicy`의 타임아웃을 외부 기관 응답에 걸지 않는다. `EXTERNAL_PROVIDER_UNAVAILABLE`이 사실상 사라진다.
- 인증키가 런타임 요청 경로에 없다.
- `ToolExecutor`의 per-tool 타임아웃 안에서 안정적으로 끝난다.

원자료는 공공누리 1유형(출처표시, 상업적 이용·변경 가능)이라 재배포·가공에 제약이 없다.

### 3. 파생 지표는 Backend가 만든다 — 이 Spec의 핵심

`ToolExecutor`는 Tool을 각각 독립 실행하므로 어떤 Tool도 "내 가게 매출 ÷ 상권 평균"을 만들 수 없다. 그렇다고 두 값만 넘기고 AI가 나누게 두면, 그 결과는 `ChatSafeContext.metrics`에 없는 숫자다. `SummaryVerifier`가 불일치로 잡고 재생성 1회 후 `DISCARDED`가 된다. **비교 질문이 구조적으로 실패한다.**

따라서 `ChatMetricAssembler`가 Tool별 매핑을 마친 뒤 **교차 파생 단계**를 한 번 더 돈다.

```
storeMetrics()        → SALES_2026_07 …
commercialAreaMetrics() → AREA_AVG_MONTHLY_SALES, AREA_STORE_COUNT
        ↓
derive()  ← 두 결과가 모두 있을 때만
        → STORE_VS_AREA_AVG_RATIO (PERCENT)
```

규칙:

- **두 근거가 모두 성공했을 때만 만든다.** 한쪽이 없으면 파생 지표도 없다. 억지로 만들면 `BR-045`의 "추정해 채우기"가 된다.
- 비교 대상 월은 **내 가게 조회 기간 중 상권 자료 기준 분기와 겹치는 달**의 평균을 쓴다. 겹치는 달이 없으면 만들지 않는다.
- 단위는 `PERCENT`다. `140.0`이 "평균의 1.4배"다. `MetricUnit`에 새 값을 만들지 않는다.
- 파생 지표의 `period`는 **내 가게 쪽 기간**이다. 상권 쪽 기준 기간은 `sources[].period`로 따로 표시된다 (`BR-045`).

이 계산은 Backend의 결정론적 산술이므로 제1원칙("숫자 판정은 Backend")을 지킨다.

### 4. 평균의 분모 — 기준 시점 불일치를 숨기지 않는다

상권 평균 매출 = `상권 총매출(분기) ÷ 동종업종 점포수 ÷ 3`인데, 두 자료가 **별개의 데이터셋**이라 제공 기관이 한쪽만 갱신하면 분모와 분자의 기준 분기가 어긋난다. (초안은 점포수를 연간으로 적었으나 실측 결과 분기다 — §원자료 규격 참조.)

- 두 값의 기준 시점을 **각각** 참조 테이블에 저장한다.
- 답변의 `sources[].period`는 **매출 쪽 기준 기간**을 쓴다. 그것이 사용자가 비교하는 값이다.
- 점포수 기준 분기가 매출 기준 분기와 다르면 `limitations`에 그 사실을 남긴다.

### 5. `sources[]`의 `EXTERNAL` 필수 필드

`AI-11` 계약(`ai.md`)은 `EXTERNAL`일 때 아래를 **필수**로 정의하는데 현재 `AnswerSource`·`ChatAnswerResponse.Source`에 필드 자체가 없다.

| 필드 | 값 |
| --- | --- |
| `provider` | `서울열린데이터광장` |
| `dataset` | `서울시 상권분석서비스(추정매출-행정동)` |
| `region` | `{ code, name }` — 행정동코드와 이름 |
| `period` | `{ from, to }` — 기준 분기의 시작·종료일 |
| `updatedAt` | 원자료 갱신 시각 (적재 시 기록) |
| `retrievedAt` | 조회 시각 |
| `freshness` | `CURRENT` / `STALE` |
| `reference` | `null` (계약이 `EXTERNAL`이면 null로 정의) |
| `navigation` | `{ kind: "EXTERNAL", href, label }` |

`navigation.href`는 **적재 시 참조 테이블에 저장한 고정 URL**을 쓴다. 계약이 못박는다 — "`navigation.href`는 Backend가 생성한 허용된 내부 경로 또는 외부 제공기관 URL만 반환하며 LLM이 임의 URL을 만들지 못하게 한다."

`STORE`·`PLAN` 출처에서는 이 필드들을 `null`로 둔다. 기존 응답 모양은 필드 추가만 되고 바뀌지 않는다.

### 6. 한계 문구는 Backend가 주입한다

`limitations`는 지금 AI가 만든 `draft.limitations()`를 그대로 내보낸다. 백분위를 낼 수 없다는 사실은 **AI의 판단에 맡길 문제가 아니다** — 말하지 않으면 사용자가 평균 비교를 순위로 오해한다.

외부 근거가 답변에 쓰였으면 `ChatAnswerService`가 고정 문구를 `limitations` 앞에 붙인다. AI가 만든 문구는 그대로 두고 **추가만** 한다.

### 7. `DATA_STALE`

적재된 자료의 기준 분기가 현재 분기보다 설정값(기본 3분기) 이상 오래되면 `ToolResult`에 `DATA_STALE` 경고를 붙이고 `sources[].freshness = STALE`로 둔다. `CapabilityGate.degradedReason`이 이미 `DATA_STALE`을 다루지만 그 경로는 `CapabilityStatus.DEGRADED`를 전제한다. 여기서는 **자료 자체의 나이**를 Tool이 판정해 경고를 만든다.

### 8. 서울 밖 사업장

행정동코드가 참조 테이블에 없으면 **빈 `Map`을 반환한다.** `ReadOnlyTool` 계약상 0건은 오류가 아니며 `ToolExecutor`가 `NO_DATA_AVAILABLE` 경고로 바꾼다. 예외를 던지면 사용자에게 장애로 보이고, 서울 밖에서 장사하는 것은 장애가 아니다.

### 9. 인증키

서울 열린데이터광장 인증키는 **생성하지 않는다** (CLAUDE.md §9). `.env.example`에 키 이름과 빈 값만 넣고 실제 값은 사용자에게 요청한다. 적재 경로에서만 쓰고 런타임 조회 경로에는 두지 않는다 (§2).

---

## API 영향

**계약 변경 없음.** `AI-11`·`AI-14` 계약은 이 작업이 채울 내용을 이미 정의하고 있다.

다만 `docs/api-spec/endpoints/ai.md`의 **서술 2곳이 이 작업 이후 사실과 어긋난다.** Living Document 수정 대상이며 **사용자 승인 후 별도로 고친다.**

| 위치 | 현재 서술 | 어긋나는 이유 |
| --- | --- | --- |
| `[AI-14]` capability 판정 표 | `COMMERCIAL_AREA_READ` / Adapter 없음 (**현재 상태**) | Adapter가 생긴다. "현재 상태" 표시가 틀리게 된다 |
| 같은 절 아래 주석 | "`DEGRADED`·`DATA_STALE`·`EXTERNAL_PROVIDER_UNAVAILABLE`은 현재 어떤 경로에서도 산출되지 않는다. 외부 상권 Adapter(`INF-001`)가 붙을 때 이 표를 다시 본다" | `DATA_STALE`이 산출되기 시작한다. 문서가 "다시 보라"고 지목한 시점이 지금이다 |

> `INF-001`(`S15P21A308-229`, 김민서)은 `완료` 상태이고 그 산출물은 연동 **가능성 검토**다(`S15P21A308-388`). Adapter 구현체는 이 업무(`AI-010-2`)에 남아 있다.

---

## DB 영향

`simulation` 스키마에 테이블 3개를 추가한다. Flyway `V24`.

> **버전 번호 확인.** 전 브랜치(로컬·원격) 스캔 결과 현재 최대는 `V23__backtest_execution.sql`이다. 미병합 브랜치가 선점할 수 있으므로 **구현 직전에 다시 확인한다.**

### `simulation.commercial_area_stat`

행정동 × 업종 × 분기의 상권 집계 하나.

| 컬럼 | 타입 | 비고 |
| --- | --- | --- |
| `commercial_area_stat_id` | BIGINT IDENTITY | PK |
| `admin_dong_code` | VARCHAR(20) | 행정동코드 |
| `admin_dong_name` | VARCHAR(100) | 표시용. `sources[].region.name` |
| `service_industry_code` | VARCHAR(20) | 서울시 서비스업종코드 |
| `service_industry_name` | VARCHAR(100) | 표시용 |
| `base_year_quarter` | VARCHAR(10) | `2025Q4` |
| `period_from` / `period_to` | DATE | 기준 분기의 시작·종료일. `sources[].period` |
| `total_sales_amount` | BIGINT | 분기 총매출. **원 단위 정수** (CLAUDE.md §14) |
| `total_sales_count` | BIGINT | 분기 매출건수 |
| `store_count` | INT | 동종업종 점포수 |
| `store_count_base_year_quarter` | VARCHAR(10) | 점포수 기준 **분기**. 매출과 다를 수 있다 (§핵심 설계 4) |
| `source_updated_at` | TIMESTAMPTZ | 원자료 갱신 시각. `sources[].updatedAt` |
| `created_at` | TIMESTAMPTZ | |

- UNIQUE `(admin_dong_code, service_industry_code, base_year_quarter)` — 재적재 멱등성.
- INDEX `(admin_dong_code, service_industry_code, base_year_quarter DESC)` — 최신 분기 조회.
- **평균을 저장하지 않는다.** 총매출 ÷ 점포수는 조회 시 계산한다. 저장하면 분모가 바뀔 때 조용히 틀린 값이 남는다.

### `simulation.commercial_area_dataset`

출처 메타데이터. `BR-045`가 요구하는 제공 기관·자료명·원본 URL을 답변마다 하드코딩하지 않기 위해 둔다.

| 컬럼 | 타입 | 비고 |
| --- | --- | --- |
| `commercial_area_dataset_id` | BIGINT IDENTITY | PK |
| `provider` | VARCHAR(100) | `서울열린데이터광장` |
| `dataset_name` | VARCHAR(200) | `sources[].dataset` |
| `dataset_url` | VARCHAR(500) | `navigation.href` |
| `license` | VARCHAR(100) | `공공누리 1유형` |
| `loaded_at` | TIMESTAMPTZ | |

`commercial_area_stat`이 이 테이블을 FK로 참조한다.

### `simulation.business_commercial_profile`

사업장의 기준 지역·업종. **사용자가 확인한 값만 들어간다** (`OQ-054` (1)안, §핵심 설계 1).

| 컬럼 | 타입 | 비고 |
| --- | --- | --- |
| `business_commercial_profile_id` | BIGINT IDENTITY | PK |
| `business_id` | BIGINT | **UNIQUE.** MVP는 1사업자 1매장 |
| `admin_dong_code` | VARCHAR(20) | 기준 행정동 |
| `service_industry_code` | VARCHAR(20) | 서울시 서비스업종코드 |
| `confirmed_by_user_id` | BIGINT | 누가 확인했는가 |
| `confirmed_at` | TIMESTAMPTZ | 언제 확인했는가 |
| `created_at` / `updated_at` | TIMESTAMPTZ | |

- **`core.business`를 FK로 걸지 않는다.** 다른 스키마이고 소유자가 다르다 (CLAUDE.md §6). `business_id`는 값으로만 보관한다.
- 주소 원문을 저장하지 않는다. 행정동코드면 충분하고, 주소는 `NFR-034`가 최소화를 요구하는 개인정보에 가깝다.

**다른 서비스의 스키마를 읽지 않는다.** 세 테이블 모두 `simulation` 소유이고 `simulation_app` 계정으로 접근한다. 신규 DB 계정은 만들지 않는다.

---

## Event 영향

없음. Kafka Topic·Payload·Consumer를 건드리지 않는다.

---

## 예외 상황

| 상황 | 처리 |
| --- | --- |
| `allowExternalSources=false` | `CapabilityGate`가 `EXTERNAL_SOURCE_CONSENT_REQUIRED`로 막는다. 외부 조회를 하지 않는다. **기존 동작이며 변경 없음** |
| 사업장의 상권 프로필 미설정 | 빈 `Map` → `NO_DATA_AVAILABLE` 경고. 답변은 내 가게·계획 근거로 계속 만든다. `CAPABILITY_NOT_INTEGRATED`가 아니다 |
| 프로필 설정 요청의 헤더 `businessId`와 경로가 불일치 | 거절한다. 조용히 헤더를 따르지 않는다 — 어느 사업장을 고치려 했는지가 모호해진다 |
| 존재하지 않는 행정동·업종 코드로 프로필 설정 | 참조 테이블에 없는 코드는 거절한다. 넣어 두면 조회가 영구히 0건이고 사용자는 이유를 알 수 없다 |
| 서울 밖 행정동 | 위와 같다. 오류로 올리지 않는다 |
| 해당 업종 자료 없음 | 위와 같다 |
| 참조 테이블 미적재 | 위와 같다. `CAPABILITY_NOT_INTEGRATED`가 아니다 — Tool 빈은 존재하기 때문 |
| 자료가 3분기 이상 오래됨 | 조회는 성공. `DATA_STALE` 경고 + `freshness=STALE` |
| 점포수 0 또는 null | 평균을 만들지 않는다. **0으로 나누지 않고, 1로 바꾸지도 않는다.** 총매출·점포수만 반환 |
| 내 가게 조회 실패, 상권만 성공 | 파생 지표 없음. 상권 지표만으로 답한다 |
| 상권만 실패, 내 가게 성공 | 계약이 정한 동작이다 — "외부 Tool만 실패하고 내 가게·계획 근거로 답할 수 있으면 Job을 실패시키지 않고 `warnings`에 기록한다" |
| 사용자가 "상위 몇 %"를 물음 | 평균 대비 비교로 답하고 `limitations`에 백분위 불가를 명시. **추정 백분위를 만들지 않는다** (`BR-045`) |
| AI가 `metrics`에 없는 비율을 만듦 | `SummaryVerifier`가 폐기. **기존 동작이며 변경 없음** |

---

## 테스트 기준

### 정상 흐름

- [ ] `allowExternalSources=true` + 행정동·업종 설정됨 → `AREA_AVG_MONTHLY_SALES`·`AREA_STORE_COUNT`가 `metrics`에 담긴다
- [ ] 내 가게 근거와 상권 근거가 모두 성공하면 `STORE_VS_AREA_AVG_RATIO`가 생성된다
- [ ] `sources[]`의 `EXTERNAL` 항목에 `provider`·`dataset`·`region`·`period`·`updatedAt`·`retrievedAt`·`freshness`가 모두 채워진다
- [ ] 같은 응답의 `STORE` 출처에는 위 필드가 `null`이고 `reference`가 채워진다
- [ ] 외부 근거를 쓴 답변의 `limitations`에 백분위 불가 문구가 포함된다
- [ ] `AI-14` 응답의 `COMMERCIAL_AREA_READ` 상태가 동의 없이는 `EXTERNAL_SOURCE_CONSENT_REQUIRED`다 (`CAPABILITY_NOT_INTEGRATED`가 아니다)
- [ ] 상권 프로필을 `PUT`으로 설정하고 `GET`으로 같은 값이 돌아온다
- [ ] 같은 사업장에 `PUT`을 두 번 해도 행이 하나다 (UNIQUE + upsert)

### 실패 흐름

- [ ] `allowExternalSources=false`면 외부 조회가 **일어나지 않는다** (Tool 호출 0회를 검증한다)
- [ ] 행정동 자료가 없으면 `NO_DATA_AVAILABLE` 경고 + 내 가게 근거로 답변이 성립한다
- [ ] 상권 조회만 실패해도 응답이 `200`이고 내 가게 `metrics`가 담긴다
- [ ] 점포수 0이면 평균 지표가 생성되지 않고 예외도 발생하지 않는다
- [ ] 내 가게 근거가 없으면 파생 비율이 생성되지 않는다
- [ ] 자료가 오래되면 `DATA_STALE` 경고와 `freshness=STALE`이 함께 나온다

### Edge Case

- [ ] 상권 기준 분기와 내 가게 조회 기간이 겹치지 않으면 파생 비율을 만들지 않는다
- [ ] 점포수 기준 분기 ≠ 매출 기준 분기면 `limitations`에 그 사실이 남는다
- [ ] 같은 CSV를 두 번 적재해도 행이 중복되지 않는다 (UNIQUE 멱등성)
- [ ] 금액이 `long` 정수로만 다뤄진다. 부동소수점 누적이 없다
- [ ] 다른 사업장의 행정동 자료가 응답에 섞이지 않는다 (`NFR-007`)
- [ ] 프로필이 없는 사업장의 질문이 다른 사업장의 프로필로 답하지 않는다
- [ ] 존재하지 않는 행정동·업종 코드로 프로필을 설정하면 거절된다

### 안전·경계

- [ ] 외부 LLM에 가는 `ChatSafeContext`에 계좌·거래 원본·주소 원문이 없다 (`NFR-034`, `FR-AI-019`)
- [ ] 로그에 인증키·사업장 주소가 남지 않는다
- [ ] `navigation.href`가 참조 테이블의 고정 URL과 일치한다. LLM이 만든 URL이 아니다
- [ ] AI Service 미연동 상태에서도 상권 `metrics`가 `UNAVAILABLE` 응답에 담긴다 (`FR-AI-013`)
- [ ] `ToolCode`에 쓰기 Tool이 추가되지 않았다 (`FR-AI-020`)

### 회귀

- [ ] 기존 `ChatAnswerServiceTest`·`ToolGateway` 테스트가 그대로 통과한다
- [ ] `STORE`·`PLAN`만 쓰는 기존 답변의 응답 모양이 바뀌지 않는다 (필드 추가만, 값은 `null`)

---

## 결정 완료 — `OQ-054`

**기준 지역(행정동코드)과 업종(서울시 서비스업종코드)을 어디서 얻는가.**

**결정(2026-09-16): `simulation` 스키마에 사업장별 상권 프로필을 두고 사용자가 설정한다.** 선택지 4개와 각각의 영향은 `docs/open-questions.md` `OQ-054`에 기록했다.

핵심 근거: `core.business.business_type`이 `CAFE`/`RESTAURANT`/`ETC` 3종이라 **Financial·Auth 어느 쪽에서 값을 가져와도 100개 업종코드로 매핑할 수 없다.** 자동화가 원리적으로 불가능하므로 사용자 확인이 불가피하고, 그렇다면 값을 Simulation이 직접 보관하는 편이 계약 의존이 가장 적다.

### 이 결정이 남긴 두 가지

1. **팀 확인 대상** — `FR-AI-017`에 "사용자가 지역·업종을 고른다"는 문구가 없다. 사용자 설정을 `FR-AI-017`이 말하는 "지역·업종 지표 조회"의 전제로 읽을 수 있는지 팀이 확인한다. 읽을 수 없다면 `FR-AI-017` 수정이 선행되고, 그때는 Living Document 수정 → `AI-11`·`AI-14` 영향 확인 → Spec 수정 순서를 따른다 (SDD §22).

2. **후속 업무 필요** — 사용자가 화면에서 프로필을 설정하려면 공개 API ID 신규 발급(`docs/api-spec`) + Gateway 라우팅 + `FE-024` 화면이 필요하다. 이 Spec은 Simulation Internal REST까지이고, 그전까지 프로필은 운영자가 직접 넣는다. **이 한계를 숨기지 않고 데모 시나리오에 반영한다.**

---

## 구현 결과 — 2026-09-16

브랜치 `feature/be-commercial-area-external-source-S15P21A308-392`. Flyway `V24`.

### 설계와 달라진 것

| 항목 | Spec 초안 | 구현 | 이유 |
| --- | --- | --- | --- |
| 점포수 기준 단위 | 연도 | **분기** | 원자료 실측 (§원자료 규격) |
| `DATA_STALE` 전달 경로 | "`ToolResult`에 경고를 붙인다" | `ReadOnlyTool#warningFor(payload)` 기본 메서드 신설 | `CapabilityGate.degradedReason`은 **요청 문맥**으로 판정하므로 조회 전에 아는 것만 다룬다. 자료의 나이는 조회해 봐야 안다. `ToolExecutor`가 payload의 매직 키를 들여다보게 하는 대신 타입으로 드러냈다 |
| 증적이 빠진 외부 payload | 미정 | **근거 전체를 버린다** | `BR-045`는 제공 기관·지역·기간 표시를 조건이 아니라 의무로 둔다. 일부만 채워 내보내면 계약의 "EXTERNAL일 때 필수"가 깨진다. 예외를 던지지 않는 이유는 나머지 근거로 만든 답변까지 죽이기 때문이다 |
| 한계 문구 주입 위치 | `ChatAnswerService` | `ChatMetricAssembler`가 판정하고 `ChatAnswer#plusLimitations`가 합친다 | 판정 근거(Tool payload)가 있는 곳에서 판정한다. 합치는 것은 상태와 무관해야 해서 도메인에 뒀다 — `DISCARDED`·`UNAVAILABLE`에서도 `metrics`는 화면에 남으므로 한계도 남아야 한다 |
| 적재 트리거 | "일회성 적재 경로" | `SeoulCommercialAreaLoader.load(YearQuarter)`. **호출 엔드포인트는 만들지 않았다** | 운영자 전용 적재 트리거는 인증 경계를 새로 만드는 일이라 이 범위에서 결정하지 않는다. 아래 §남은 일 |

### 테스트

- `ChatMetricAssemblerCommercialAreaTest` 16건 — 지표 매핑·증적 필수 필드·파생 비율의 **만들지 않아야 하는 경우** 6건
- `CommercialAreaReadToolIntegrationTest` 11건 — 실제 PostgreSQL. 사업장 격리·0 분모·재적재 멱등성·프로필 검증
- 갱신한 기존 테스트 — `ReadToolIntegrationTest`(Adapter 부재를 고정하던 2건), `ChatMetricAssemblerTest`(2건), Migration 인벤토리 3건
- `./gradlew test` 전체 **1533건 통과**

### 남은 일 — 이 Spec의 범위 밖

1. **인증키.** `SEOUL_OPEN_DATA_API_KEY`가 비어 있어 **실제 적재를 한 번도 실행하지 않았다.**
   키가 들어오기 전까지 `AI-11`의 외부 상권 근거는 `NO_DATA_AVAILABLE`이다. 키를 만들지
   않는다 (CLAUDE.md §9) — 사용자가 `data.seoul.go.kr`에서 발급해 `.env`에 넣는다.
2. **적재 실행 경로.** `SeoulCommercialAreaLoader`를 부를 운영자 엔드포인트나 CLI가 없다.
   지금은 테스트·수동 호출로만 부를 수 있다.
3. **Gateway 공개 계약.** MR `!146`(`S15P21A308-444`)이 `AiChatSource`를 OpenAPI 타입으로
   선언하는데 그 정의에 `provider`·`dataset`·`region`·`period`·`updatedAt`·`retrievedAt`·
   `freshness`·`navigation`이 **없다.** 두 브랜치가 병합되면 Simulation은 이 필드를 채워
   보내지만 프런트 타입(`schema.d.ts`)에는 나타나지 않는다. **병합 순서와 무관하게 한 번은
   맞춰야 한다** — 나중에 병합되는 쪽에서 `AiPublicContract`에 필드를 더한다.
4. **프로필 설정 화면.** 공개 API ID 발급 + Gateway 라우팅 + `FE-024`가 필요하다.
   그전까지 프로필은 운영자가 `SIM-I04`로 넣는다.
5. **`OQ-054`의 팀 확인 항목.** `FR-AI-017`에 "사용자가 지역·업종을 고른다"는 문구가 없다.
   미해소 상태로 구현했다 (사용자 지시 2026-09-16).
