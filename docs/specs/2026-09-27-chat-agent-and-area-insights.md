# 챗봇 에이전트·상권 인사이트·그래프 연출

작성일: 2026-09-27

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-AI-005 (Tool 반환값만 금융 결과로 사용)
- FR-AI-009 (하나의 Plan 을 최적안으로 강요하지 않는다)
- FR-AI-010 (AI 는 잔액·Cash Gap 등을 직접 계산하지 않는다)
- FR-AI-016 (AI에게 물어보기)
- FR-AI-017 (외부 상권 근거)
- FR-AI-018 (출처·근거 수치 표시)
- FR-AI-020 (질의응답은 조회·설명 전용 — 명시적 확인 전 상태 변경 금지)

관련 API:
- AI-11 질의응답 (응답에 필드 추가: `chart.highlight`, `collect`; chart kind·series key 추가)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-26-chat-accuracy-and-tone.md
- docs/specs/2026-09-26-chat-explore-tools.md

요구사항과 차이:
- 없음 — 계산은 저장 없이, 시뮬레이션 저장·실행은 사장님이 화면에서 한다(FR-AI-020).

API 변경 여부:
- 있음 (응답 필드 추가, 하위 호환)

Event Contract 변경 여부:
- 없음

## 목표

9/28 시연의 챗봇 세 장면.

1. **알바 3연타 그래프 연출** — "뽑으면?" → "언제?" → "얼마까지?" 그래프를 한눈에 읽히고 멋있게.
2. **대화형 에이전트** — 계획에 필요한 조건(무엇·금액·시작 달·기간)을 챗봇이 대화로 물어 모으고, "모은 조건" 카드가 턴마다 채워지고, 다 모이면 엔진을 저장 없이 돌려 결과를 보여 준다. "이 조건 그대로 시뮬레이션 열기" 는 시뮬레이션 화면을 **채운 채로** 연다(저장·실행은 사장님).
3. **상권 인사이트 3종** — 적재된 서울시 상권분석 데이터(6분기)로 ① 같은 구 동네 랭킹 ② 동네 vs 우리 가게 6분기 추세 대결 ③ 2호점 후보 Top 5.

## 응답 계약 추가 (AI-11, 하위 호환)

`ChatAnswerResponse`

- `chart.highlight: Integer | null` — `chart.months` 에서 강조할 칸 인덱스(우리 동네). 없으면 null.
- `chart.kind` 추가: `AREA_RANKING`, `AREA_TREND`, `AREA_EXPANSION`. 이 kind 에서 `chart.months` 는 **x축 라벨**(동 이름 "역삼1동" · 분기 "2025년 1분기" · 후보 "마포구 서교동")이다. `reserve` 는 null.
- `chart.series[].key` 추가:
  - `AREA_PER_STORE_SALES` "점포당 월평균 매출"(원)
  - `STORE_MONTHLY_SALES` "우리 가게 월평균 매출"(원)
  - `AREA_STORE_COUNT` "경쟁 점포 수"(개, 원 아님)
- `collect: Collect | null` — 가정 계산(WHAT_IF_SIMULATE·BEST_START·LIMIT) 턴에만. 되묻기(NEEDS_INPUT)와 계산 완료(COMPUTED) 모두.
  - `Collect(String tool, String title, String presetId, Long amount, String startMonth, Integer durationMonths, List<String> missing)`
  - `tool`: `WHAT_IF_SIMULATE | WHAT_IF_BEST_START | WHAT_IF_LIMIT`
  - `missing` ⊆ `WHAT | AMOUNT | START_MONTH` — 그 도구가 요구하는 것 중 빠진 것. COMPUTED 면 빈 배열.
  - 값은 가드를 통과한(사장님이 말한) 값만. 서버가 짐작한 값은 넣지 않는다.

시뮬레이션 DTO(`ChatAnswerResponse`)·게이트웨이 OpenAPI 계약(`AiPublicContract`)·`docs/api-spec/endpoints/ai.md`·프론트 `schema.d.ts` 를 함께 바꾼다.

## 구현 범위 — 서버 (simulation-service, ai-service, gateway 계약)

### 상권 Tool 3종 (capability `COMMERCIAL_AREA_READ` 그대로 — 새 capability 없음, parity 영향 없음)

공통: 사업장 상권 프로필(동·업종)이 없으면 빈 결과(NO_DATA). 점포당 월평균 매출 = `total_sales_amount / store_count / 3`(원, 정수 반올림), `store_count` 가 0·null 인 행은 제외. 구 = 행정동 코드 앞 5자리, 구 이름은 서울 25개 구 고정 표(11110 종로구 … 11740 강동구). 출처는 기존 상권 출처(서울시 상권분석서비스, 분기).

1. `COMMERCIAL_AREA_RANKING` — 같은 구·같은 업종·최신 분기의 동을 점포당 월평균 매출 내림차순. 차트 `AREA_RANKING`: 라벨=동 이름, series `AREA_PER_STORE_SALES`, `highlight`=우리 동. 지표: `AREA_RANK_POSITION`(COUNT, 우리 순위) `AREA_RANK_TOTAL`(COUNT) `AREA_RANK_OUR_PER_STORE`(KRW) `AREA_RANK_TOP_PER_STORE`(KRW) `AREA_RANK_GU_AVERAGE`(KRW, 구 동들의 단순 평균). 1위 동 이름·구 이름은 payload 문자열.
2. `COMMERCIAL_AREA_TREND` — 우리 동·업종의 모든 분기(최대 6) 점포당 월평균 매출 vs 우리 가게의 같은 분기 월평균 매출(POS 우선, POS 가 없는 달이 있으면 입금 기준; FIN-I02 를 12개월 이하 구간으로 나눠 불러 합친다). 두 값이 모두 있는 **완결 분기**만. 차트 `AREA_TREND`: 라벨="2025년 1분기", series `AREA_PER_STORE_SALES`·`STORE_MONTHLY_SALES`. 지표: `AREA_TREND_AREA_CHANGE`(PERCENT, 첫→마지막 분기) `AREA_TREND_STORE_CHANGE`(PERCENT) `AREA_TREND_AREA_LAST`(KRW) `AREA_TREND_STORE_LAST`(KRW) `AREA_TREND_QUARTERS`(COUNT). 분기 2개 미만이면 NO_DATA.
3. `COMMERCIAL_AREA_EXPANSION` — 서울 전체·같은 업종·최신 분기, 우리 동 제외, 점포 수 3 이상, 점포 수가 그 업종 서울 중앙값 이하(경쟁이 덜한 곳)인 동을 점포당 월평균 매출 내림차순 Top 5. 차트 `AREA_EXPANSION`: 라벨="구 동"(5개 + 마지막 "우리 동네 역삼1동"), series `AREA_PER_STORE_SALES`·`AREA_STORE_COUNT`, `highlight`=마지막(우리 동). 지표: `AREA_EXPANSION_{1..5}_PER_STORE`(KRW) `AREA_EXPANSION_{1..5}_STORE_COUNT`(COUNT) `AREA_EXPANSION_OUR_PER_STORE`(KRW) `AREA_EXPANSION_MEDIAN_STORE_COUNT`(COUNT). limitation: "매출과 경쟁 점포 수만 본 순위예요. 임대료·유동인구는 반영하지 않았어요." (FR-AI-009 — 추천이 아니라 비교)

플래너(ai-service `prompts.py`) 규칙: 동네 순위·등수 → RANKING, 동네 추세·시장 흐름·우리 가게와 비교 → TREND, 2호점·확장·새 매장 어디 → EXPANSION. 기존 `COMMERCIAL_AREA_READ` 는 단순 "우리 동네 평균" 질문. 서술 지시: 접두사 `AREA_RANK_` `AREA_TREND_` `AREA_EXPANSION_` 별 가이드 — 숫자는 지표로만, "가장 ~" 은 순위 지표로만, 첫 문장이 답, ~예요 말투.

후속 질문 템플릿: 상권 답변 뒤 → "강남구에서 우리 동네는 몇 등이야?" "동네 한식 시장이랑 우리 가게 추세 비교해줘" "2호점 내면 어디가 좋아?" 중 방금 답하지 않은 것. 첫 화면 추천 질문에 셋 중 하나 이상(상권 프로필이 있을 때).

### 대화형 에이전트 — `collect`

`WhatIfAnswers.clarification`(NEEDS_INPUT)과 COMPUTED 경로에서 도구 payload 의 `presetId/title/amount/startMonth/durationMonths/missing` 을 `collect` 로 싣는다. 되묻기 문구는 지금처럼 서버 문장. 빠진 게 여러 개면 한 번에 하나씩 묻는다(기존 순서 WHAT → AMOUNT → START_MONTH). 엔진 계산은 기존 가정 계산 경로 그대로(저장 없음).

## 구현 범위 — 화면 (frontend)

1. **그래프 연출** (`WhatIfChart`·`StartMonthChart`) — 선이 왼쪽부터 그려지는 애니메이션(`prefers-reduced-motion` 이면 끔), 최소 유지 잔액 기준선 + 그 아래 위험 구간 옅은 음영, 계획 시작 이후 가장 빠듯한 달 핀("가장 빠듯한 달" + 금액), 두 선 끝 라벨. 시작 달 막대: 1년 최저 잔액을 가장 덜 낮추는 막대 강조("가장 덜 낮춰요"), 막대 자라나는 애니메이션. 한도: "이 금액까지 최소 잔액 위" 표시. 표시 값은 차트 배열·지표에서만 — 화면이 새 숫자를 만들지 않는다.
2. **상권 차트 3종** (새 컴포넌트) — 랭킹: 가로 막대 내림차순, 우리 동 브랜드색·순위 배지, 막대 자라남. 추세: 두 선 그려짐, 마지막 분기 라벨, 지표의 변화율 칩("동네 +13.8% · 우리 가게 +x%"). 2호점: 1~5위 카드/막대(점포당 매출 + 경쟁 점포 수), 우리 동네는 비교 기준으로 흐리게.
3. **모은 조건 카드** — `collect` 가 있으면 답변 위에 무엇·금액·시작 달·기간 네 칸. 채워진 칸 ✓ 과 값, 빠진 칸은 "물어보는 중"(missing 의 첫 항목 강조), 기간 없음은 "끝까지(선택)". 턴마다 새 값이 들어오면 체크 애니메이션.
4. **시뮬레이션 채워서 열기** — "이 조건 그대로 시뮬레이션 열기" 클릭 시 payload(presetId·amount·startMonth·durationMonths)를 화면 메모리 핸드오프에 담고 `#sim-pick` 으로 이동. `LiveScenarioEditor` 가 한 번 읽어 로컬 상태(카드 선택·금액 만원·시작 달 일정)를 채우고 비운다. 이 시점에 API 를 부르지 않는다 — 저장은 사장님이 "다음" 을 눌러야(FR-AI-020). 상단에 "대화에서 모은 조건을 채웠어요. 확인하고 다음을 눌러 주세요." 이미 다른 DRAFT 가 있으면 그 카드 목록에 이 카드를 더한다.

## 제외 범위

- 스트리밍, 음성 출력, 두 계획 비교, 지도 히트맵, 시간대·연령대 매출(적재 안 됨).
- 시뮬레이션 자동 저장·자동 실행.

## 핵심 설계

- 숫자는 전부 서버. 순위·평균·중앙값·변화율·Top 5 선정은 Tool 이 계산해 지표로. LLM 은 고르지 않는다. 검증기 그대로.
- 상권 조회는 읽기 전용 SQL(단일 업종·분기 필터, 인덱스 `(dong, industry, quarter)` 외 업종 전체 스캔은 분기당 수백 행).
- 2호점은 "경쟁 적고 점포당 매출 높은" 두 기준만 — limitation 으로 밝힌다.

## API 영향

AI-11 응답에 `chart.highlight`, `collect` 추가, chart kind 3·series key 3 추가. 기존 필드 변경 없음.

## DB 영향

없음(읽기만). 운영: 시연 가게 상권 프로필 등록(데이터, 코드 아님).

## Event 영향

없음.

## 예외 상황

- 프로필 없음·데이터 없음 → 기존 "상권 자료 없음" 처리.
- 추세의 완결 분기 < 2 → NO_DATA. 2호점 후보 < 5 → 있는 만큼.
- `collect` 없는 옛 응답 → 카드 없음(하위 호환).

## 테스트 기준

- 서버: 랭킹 순위·총수·구 평균, 추세 변화율·완결 분기만, 2호점 필터(우리 동 제외·점포 3 이상·중앙값 이하)·정렬·Top 5, 프로필 없음 NO_DATA, `collect` 가 되묻기·완료 턴에 실리고 짐작 값이 없음, 계약 테스트(OpenAPI), 플래너 규칙(pytest).
- 화면: 각 차트 렌더·강조·지표 칩, 모은 조건 카드 상태, 핸드오프가 API 없이 채우고 한 번만 소비, 애니메이션 reduced-motion.
- simulation·gateway·financial(영향 시) 전체, AI pytest, 프론트 전체, 계약 복제 검사.
