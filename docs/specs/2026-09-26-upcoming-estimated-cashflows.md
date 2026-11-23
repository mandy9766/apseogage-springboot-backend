# 돈 흐름 "나갈 돈·들어올 돈"에 엔진이 아는 30일 예정 항목을 보여 준다

작성일: 2026-09-26

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-TWIN-020 (향후 30일 잔액과 주요 예정 유입·유출을 날짜 순서로)
- FR-TWIN-011 (실제/예정/추정을 구분해 표시)

관련 API:
- TWIN-02 · TWIN-03 (Twin 조회 응답에 표시 전용 배열 추가)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-26-demo-realism-polish.md

요구사항과 차이:
- 없음 (FR-TWIN-020 을 충족하는 방향)

API 변경 여부:
- 있음 — TWIN-02/03 응답에 `upcomingEstimatedCashflows` 추가 (기존 필드 변경 없음)

Event Contract 변경 여부:
- 없음

## 목표

2026-09-26 리허설: 돈 흐름 탭 "이번 달 나갈 돈 · 현재 등록된 지급 예정이 없어요", "들어올 돈 · 현재 등록된 입금 예정이 없어요" 가 비어 있다.
엔진(자동 기본 예상, `AutomaticBaselineEstimator` → `EstimatedCashSchedule`)은 10/20 대출 상환, 카드대금, 보험료, 세금, 정산 입금을
항목별 `futureCash` 로 이미 알고 30일 그래프(일별 합계)에 반영했지만, 항목 목록은 공개 응답에 없다.
`scheduledCashflows` 는 `cfe_` 원장 행(POS·USER)만 담는 계약이라 여기에 섞지 않는다.

## 구현 범위

1. **Financial `TwinViewService.twin()`**: 동결된 자동 기본 예상(또는 승인 예상)이 있고 일별 준비(`readiness.daily`)가 참이면
   그 `futureCash` 중 **기준일 다음 날부터 30일 이내**, 아래 종류만 날짜순으로 `upcomingEstimatedCashflows` 에 담는다.
   | sourceKey 접두어 | kind | 방향 |
   |---|---|---|
   | `loan-principal:` · `loan-interest:` | `LOAN_REPAYMENT` (같은 날·같은 대출은 한 줄로 합산) | OUT |
   | `card-bill:` · `card-unbilled:`(청구 확정 전 주기) | `CARD_BILL` | OUT |
   | `tax:` | `TAX` | OUT |
   | `documented-other:` | `SCHEDULED_EXPENSE` | OUT |
   | `settlement:` | `SETTLEMENT` | IN |
   - 제외: `cash-sales:`, `weekly-sales:`, `purchase:` (매일·매주 추정 매출·구매 — "주요 예정"이 아니다).
   - 항목: `{ date(YYYY-MM-DD), direction, amount(원 정수), kind, label }`. `label` 은 서버가 정한 사람이 읽는 이름
     (예: `대출 상환`, `카드대금`, `부가세`, 근거 문서 제목이 있으면 그 제목 — 예 `화재보험료`, 없으면 `예정 지출`, `카드·배달 정산 입금`).
   - 준비되지 않았거나 예상이 없으면 빈 배열.
2. **Gateway** `RestTwinClient`·응답 레코드: 새 배열을 검증 후 그대로 전달 (금액 안전 정수, 날짜 형식, kind 허용 목록).
3. **API 문서** `docs/api-spec/endpoints/twin.md` TWIN-02/03: 필드·예시·"표시 전용, 계산 입력 아님, 대체 선택 대상 아님" 명시. OpenAPI·`schema.d.ts` 재생성.
4. **Frontend** 돈 흐름 `ScheduledCards`/`scheduledView`: 등록 예정(`scheduledCashflows`)·확정 반복(`recurringOutflows`)과 함께 날짜순으로 보여 주고
   이 항목에는 **"예상"** 표시를 붙인다. 카드 제목은 "앞으로 30일 나갈 돈" / "앞으로 30일 들어올 돈" 으로 기간을 맞춘다.
   기존 등록 예정과 같은 날·같은 금액·같은 방향이면 한 번만 보인다. 빈 상태 문구는 셋 다 없을 때만.
   `AssumptionFields` 의 대체 가능 지급 목록에는 넣지 않는다.

## 제외 범위

- 계산(엔진·시뮬레이션) 변경 없음. 표시 전용.
- 반복 후보 확정 화면 복원 (9/22 결정 유지).
- 승인형 예상의 사용자 반복 비용 표시 변경.

## 핵심 설계

- 동결 스냅샷에서 읽는다 — 조회 시점에 다시 계산하지 않는다 (같은 Twin 버전은 같은 목록).
- 공개 ID 가 없는 항목이라 `cfe_` 계약과 섞지 않는 별도 배열이다.
- 금액은 엔진 값 그대로 (합산은 같은 대출·같은 날의 원금+이자만).

## API 영향

TWIN-02·TWIN-03 응답에 `upcomingEstimatedCashflows: Array<{date, direction, amount, kind, label}>` 추가. 기존 클라이언트는 무시해도 된다.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- 예상 미준비·스냅샷 없음 → 빈 배열.
- 기준일 이후 30일 안에 항목이 없으면 빈 배열.
- 알 수 없는 접두어 → 제외.

## 테스트 기준

- 자동 기본 예상 스냅샷으로 대출(원금+이자 합산)·카드대금·보험·세금·정산이 날짜순, 30일 밖·매출 추정 제외.
- 준비 안 됨 → 빈 배열. Gateway 검증(잘못된 kind·금액 거절). OpenAPI 단언.
- 프론트: "예상" 표시, 기간 제목, 중복 제거, 빈 상태, AssumptionFields 에 미포함.
- financial-service·gateway-api 전체, 프론트 전체.
