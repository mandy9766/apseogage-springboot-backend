# 진단 요약 문장 고정 · 평소와 다른 점 꺾은선 · 장비 구매 카드

작성일: 2026-09-28
Jira: S15P21A308-493 (최종 시연 QA)

근거 Requirement:
- FR-AI-022 (요약 리포트 문장)
- FR-TWIN-015, FR-TWIN-021 (이상 변화 목록 · 근거 거래와 평소 범위)
- FR-ALERT-003 (이상 탐지 7종)

관련 API:
- `GET /api/v1/businesses/{businessId}/alerts/{alertId}` (응답 `evidence` 항목이 늘어날 뿐 형식은 같다)

관련 Event:
- `ANOMALY_DETECTED` (schemaVersion 1 유지)

이전 Spec:
- docs/specs/2026-09-27-demo-qa-polish.md

요구사항과 차이:
- FR-AI-022 — 사용자 결정(2026-09-27): 요약 리포트·돈 흐름 위 문장을 AI 대신 Twin 숫자로 화면이 쓴다.
  AI 요약 API(`AI-15`)와 챗봇은 그대로 둔다. 원인: LLM 응답이 20초 읽기 상한을 넘으면
  (`2026-09-27 23:08` 운영 로그 durationMs=20614) `UNAVAILABLE` 이 되고 화면은 아무것도 붙이지 않아 빈칸이 됐다.
  화면은 `staleTime: Infinity` 라 새로고침 전까지 다시 부르지 않았다.

API 변경 여부:
- 없음 (필드 추가 없음. `evidence` 배열 원소 수만 늘어난다)

Event Contract 변경 여부:
- 있음 — `evidence` 에 담는 내용 규칙을 추가한다 (필드·타입·schemaVersion 은 같다)

## 목표

1. 요약 리포트: "최근 1년 동안 순현금흐름은 X원으로, 월평균 Y원이 남았어요." 한 문장만.
2. 돈 흐름: "N월 순현금흐름은 X원이에요." / "순현금흐름이 최근 1년 월평균보다 N만원 더(덜) 남았어요."
3. 평소와 다른 점: 매출 감소·큰 출금 알림을 판정에 쓴 과거 값의 꺾은선으로 보여 준다.
4. 시뮬레이션 카드 "커피머신 구매" → "장비 구매".

## 구현 범위

- FE `TwinDiagnostics.tsx`: 두 곳의 `TwinAiSummary` 를 Twin 숫자 문장으로 바꾼다. 평균은
  `monthlyAverageNetCashFlow`, 차이는 기존 `averageDifference`·`manwon`(반올림) — 아래 "최근 1년 평균보다" 칸과 같은 값.
- Financial `AnomalyDetectionService`: `SALES_DROP`·`LARGE_EXPENSE`(거래처·분류) 의 `evidence` 뒤에
  판정 표본을 날짜와 함께 덧붙인다.
  - `{"label":"평소 YYYY-MM-DD","amount":…}` — 판정에 쓴 표본 전부, 날짜 오름차순.
  - `{"label":"이번 YYYY-MM-DD","amount":…}` — 이번 값.
  - 앞의 `비교 기준`·`현재 값` 두 원소는 그대로 맨 앞에 둔다.
- FE `AlertCards.tsx`: 카드마다 상세를 읽어(GET, 읽음 처리 없음) 표본이 있으면 꺾은선, 없으면(옛 알림·다른 유형)
  평소·이번 막대를 그린다. 꺾은선: 평소 점은 회색, 이번 점은 강조색과 금액 라벨, 평소 값은 점선 기준선,
  아래에 날짜 눈금. 펼친 근거 목록에는 표본 줄을 다시 적지 않는다(그래프가 보여 준다).
- 카드 이름: FE 프리셋·프로토타입 데이터·BE `StaticCardPresetCatalog` 의 이름만 바꾼다. 프리셋 ID
  `buy-coffee-machine` 은 유지. 옛 이름으로 저장된 초안은 같은 카드로 읽는다. 챗봇 낱말 "장비구매" 를 같은 프리셋으로.

## 제외 범위

- 이미 만들어진 알림의 근거는 바꾸지 않는다 (동결 근거). 새 분석부터 꺾은선이 나온다.
- Notification·Gateway 코드 변경 없음 (`{label,amount}` 검증을 그대로 통과한다).
- 그 밖의 5개 유형(재료비 비중·정산·고정비·예상 대비)은 표본이 1~2개라 그래프를 두지 않는다.
- 탐지 규칙·임계값·표본 수 변경 없음.

## 핵심 설계

- 숫자는 Backend 판정 표본 그대로다. 화면은 좌표만 계산한다.
- 라벨 규칙이 곧 계약이다: `^(평소|이번) \d{4}-\d{2}-\d{2}$`. 화면은 이 규칙에 맞는 원소만 그래프로 쓴다.
- 매출 표본은 1~4주 전 같은 요일 중 영업·채널이 같은 날만(기존 규칙) — 날짜는 그 날이다.
- 거래처 출금 표본은 직전 28일 같은 거래처 출금 — 하루에 여러 건이면 같은 날짜가 여러 번 나온다.

## API 영향

- 없음. 상세 응답 `evidence` 원소가 늘어난다 (`List<Amount>` 그대로).

## DB 영향

- 없음. `financial.anomaly_detection.payload_snapshot` 에 늘어난 `evidence` 가 함께 저장된다.

## Event 영향

- `docs/event-contract.md` BE-045 `evidence` 행에 표본 라벨 규칙을 적는다. schemaVersion 1 유지 —
  Consumer 는 원소 수를 제한하지 않는다.

## 예외 상황

- 표본이 없거나 알림이 옛 형식이면 막대 그래프.
- 상세 조회 실패 시에도 막대 그래프 (목록의 평소·이번 값).
- 표본 금액이 모두 같으면 기준선과 점이 겹친다 — 세로 범위는 최소 폭을 둔다.

## 테스트 기준

- FE: 1년 문장·달 문장(더/덜/같아요, 평균 없음), 옛 이름 초안 → 장비 구매, 꺾은선(점 수·이번 라벨·기준선)과 막대 대체.
- BE Financial: `SALES_DROP`·`LARGE_EXPENSE` payload `evidence` 에 `평소 날짜`·`이번 날짜` 원소가 표본 수만큼.
- BE Simulation: 카드 이름 변경 반영, "장비구매" 낱말 → `buy-coffee-machine`.
- 전체 테스트: frontend vitest·tsc·oxlint, financial-service·simulation-service·notification-service test.
