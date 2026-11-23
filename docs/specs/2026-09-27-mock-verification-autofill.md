# 시연용 목 계좌 1원 인증 번호 자동 채움

작성일: 2026-09-27

Jira: 미정 — 확인 필요 (관련: S15P21A308-471 · S15P21A308-473)

근거 Requirement:
- FR-DATA-024 — 사업용 계좌 연결은 제공자가 지원하는 소유 확인 절차를 거친다. 인증 성공 전 계좌를 활성화하지 않는다
- FR-DATA-015 — real·mock 이 같은 포트 계약을 구현한다

관련 API:
- DS-07 1원 인증 시작 (`docs/api-spec/endpoints/ds.md`) — 응답 `challengeCode`

관련 Event:
- 없음

이전 Spec:
- 없음 (S15P21A308-473 이 실제 SSAFY 경로의 `challengeCode` 읽기를 넣었다)

요구사항과 차이:
- 없음. 목 계좌는 코드가 원래 하나로 정해져 있어(`1234`) 새로 잃는 소유 확인이 없다. 실제 제공자 경로는 바꾸지 않는다

API 변경 여부:
- 없음 — DS-07 응답 필드는 그대로이고, 목 경로에서 비어 있던 `challengeCode` 가 채워진다

Event Contract 변경 여부:
- 없음

## 목표
시연(목) 계좌로 1원 인증을 시작하면 화면이 "칸을 누르면 인증번호를 채워 드려요"를 보이고, 칸을 누르면 번호가 채워지게 한다.

FE는 이미 `challengeCode` 가 오면 이렇게 동작한다(`BankAccounts.tsx`). 목 경로에서는 시드 거래내역에 1원 적요가 없어서 `challengeCode` 가 비어 있었다.

## 구현 범위
- `FinancialAccountPort` 에 기본 메서드 `knownOwnershipCode()`를 추가한다. 기본값은 빈 값이다.
- `MockFinancialAccountAdapter` 가 이 메서드를 재정의해 `FIXED_AUTH_CODE` 를 돌려준다.
- `AccountVerificationStartService.readChallengeCode` 는 포트가 코드를 알고 있으면 거래내역을 조회하지 않고 그 값을 돌려준다. 목에서 0.7초 간격으로 세 번 조회하며 기다리던 동작도 함께 없어진다.

## 제외 범위
- 실제 SSAFY 경로의 동작 (지금처럼 1원 적요에서 읽는다)
- FE 변경
- 소유 확인 단계를 남길지 없앨지에 대한 결정 (S15P21A308-471)

## 핵심 설계
- `datasource.application` 은 `integration.infrastructure` 를 참조하면 안 된다(`ArchitectureRulesTest`). 그래서 목 상수를 직접 읽지 않고 포트 메서드로 묻는다.
- 확인(DS-08)은 그대로 서버가 한다. 채워진 값도 사용자가 "확인하고 연결하기"를 눌러야 검증된다.
- 코드는 로그에 남기지 않는다(기존 규칙 유지).

## API 영향
- 없음

## DB 영향
- 없음

## Event 영향
- 없음

## 예외 상황
- 실제 제공자: 기본값이 빈 값이라 기존 거래내역 읽기 경로를 그대로 탄다.

## 테스트 기준
- 포트가 코드를 알면 `challengeCode` 가 그 값이고, 거래내역을 조회하지 않는다.
- 목 어댑터의 `knownOwnershipCode()` 가 자신이 검증하는 `FIXED_AUTH_CODE` 와 같다.
- 기존 `VerificationChallengeCodeTest`(적요 읽기·못 찾음·조회 실패), `ArchitectureRulesTest`, `FinancialAccountPortContractTest` 가 통과한다.
