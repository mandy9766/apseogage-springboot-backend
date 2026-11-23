# 시드 가게 진단의 분류별 유출을 공개 거래 분류로 낸다

작성일: 2026-09-25

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-DATA-021 (시드로 Dashboard·진단 흐름을 재현)

관련 API:
- TWIN-02 · TWIN-03 (`diagnostic.monthlyAverageCashOutByCategory`)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-25-demo-rehearsal-fixes.md

요구사항과 차이:
- 없음

API 변경 여부:
- 없음 (계약대로 `category` 를 공개 거래 분류 값으로 맞춘다)

Event Contract 변경 여부:
- 없음

## 목표

2026-09-25 리허설에서 시드 가게(business 6)의 Twin v2 가 만들어졌는데 "내 가게 진단"이 "분석 다시 확인"만 보였다.
`/twins/current` 는 200 인데, `diagnostic.monthlyAverageCashOutByCategory` 에 `RENT`·`UTILITY`·`CARD_PAYMENT`·`LOAN_PRINCIPAL`·
`LOAN_INTEREST`·`TAX`·`OPERATING_COST` 가 섞여 나와 프런트 검증(`checkedTwin`, 공개 14분류만 허용)이 Twin 전체를 거절했다.

원인: 자동 기본 예상(`AutomaticBaselineEstimator.diagnosticInput`)이 진단 입력의 실제 현금 행을 근거 문서의 은행 거래로 바꾸면서
분류를 **추정기 내부 어휘**로 넣는다. 완결 월이 0개일 때는 분류별 집계가 null 이라 드러나지 않았고,
수집 기간 기록(이전 Spec §1)으로 완결 월 12개가 생기자 처음 채워졌다. 로컬카페도 다음 분석에서 같은 증상이 난다.

## 구현 범위

- `diagnosticInput` 이 은행 근거 행의 분류를 정할 때
  1. 같은 거래(`sourceKey` = 거래 public id)의 원장 분류(Twin 스냅샷 `actualCash`)가 있으면 그것을 쓴다 — 거래 화면·미분류 개수와 같다.
  2. 없으면 추정기 어휘를 공개 분류로 옮긴다 (RENT·UTILITY·SUBSCRIPTION→FIXED_OPEX, COMMISSION·MARKETING·OPERATING_COST→VARIABLE_OPEX,
     EQUIPMENT→FACILITY, LOAN·LOAN_PRINCIPAL→DEBT_PRINCIPAL, LOAN_INTEREST→FINANCE_COST, TAX→TAX_ETC, 나머지 동일).
  3. 옮길 수 없는 것(CARD_PAYMENT — 여러 비용이 섞인 카드대금)은 UNKNOWN.

## 제외 범위

- 추정기의 비용·현금 계산(내부 어휘 그대로 사용). `diagnosticInput` 은 진단에만 쓰인다.
- 프런트 검증 완화.
- 이미 저장된 Twin v2 스냅샷 수정 — 다시 분석하면 새 버전이 만들어진다.

## 핵심 설계

진단은 사용자가 보는 거래 분류와 같은 말을 써야 한다. 내부 어휘는 계산용이고 공개 계약에 없다.

## API 영향

없음. 계약(`twin.md` TWIN-02 `monthlyAverageCashOutByCategory`)에 맞게 값이 공개 분류로만 나온다.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- 원장 분류가 UNKNOWN 이면 UNKNOWN 으로 집계한다 (미분류를 다른 분류에 섞지 않는 기존 규칙).

## 테스트 기준

- 완결 월 1개, 원장 분류가 있는 RENT 근거 → 원장 분류(FIXED_OPEX). 원장에 없는 LOAN_INTEREST → FINANCE_COST, CARD_PAYMENT → UNKNOWN.
- 분류별 집계의 모든 `category` 가 `TransactionCategory` 값이다. 수정 전 코드로는 실패한다.
- financial-service 전체 테스트 통과.
