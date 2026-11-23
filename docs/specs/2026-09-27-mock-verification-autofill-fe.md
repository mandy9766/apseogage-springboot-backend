# 시연용 목 계좌 1원 인증 번호 자동 채움 — 서버 응답 대신 화면에서

작성일: 2026-09-27

Jira: 미정 — 확인 필요

근거 Requirement:
- FR-DATA-024 — 사업용 계좌 연결은 제공자가 지원하는 소유 확인 절차를 거친다. 인증 성공 전 계좌를 활성화하지 않는다
- FR-DATA-015 — real·mock 이 같은 포트 계약을 구현한다

관련 API:
- DS-07 1원 인증 시작 — 응답 변경 없음 (이전 Spec 의 `challengeCode` 채움을 되돌린다)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-27-mock-verification-autofill.md (서버가 목 경로에서 `challengeCode` 를 채움 — 이 Spec 이 대체한다)

요구사항과 차이:
- 없음

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표
이전 Spec 은 목 경로의 DS-07 응답에 인증번호(`1234`)를 실었다. 그 결과 Develop CI 에서 `BankAccountVerificationControllerTest` 두 건이 실패했다.
- **누출 검사:** "DS-07·DS-08 응답 어디에도 인증값이 없다". 인증값이 응답에 실리면 소유 확인의 의미가 사라진다.
- **201/200 모양:** 새 시작과 복원 응답의 본문 구조가 같아야 한다. 새 시작에만 `challengeCode` 가 생겨 모양이 갈렸다.

보안 테스트를 약화하지 않는다. 서버 변경은 되돌리고, 같은 사용자 경험(칸을 누르면 번호가 채워짐)을 **시연 연결에서만 화면이** 제공한다.

## 구현 범위
- 이전 Spec 의 서버 변경(`FinancialAccountPort.knownOwnershipCode`, 목 어댑터 재정의, `readChallengeCode` 분기, 해당 테스트)을 되돌린다.
- `features/bank-connection/BankAccounts.tsx`
  - `MOCK_AUTH_CODE = '1234'` 를 둔다. 서버 `MockFinancialAccountAdapter.FIXED_AUTH_CODE` 와 같은 공개 고정값이다.
  - 칸을 누르면 채울 번호 = 서버가 준 `challengeCode`. 없고 연결이 시연(`adapterMode === 'MOCK'`)이면 `MOCK_AUTH_CODE`. 둘 다 아니면 채우지 않는다.
  - 채울 번호가 있으면 안내 문구를 "칸을 누르면 인증번호를 채워 드려요"로 바꾼다(기존 문구 재사용).

## 제외 범위
- 실제 SSAFY 경로 동작 (서버가 1원 적요에서 읽어 `challengeCode` 로 주는 기존 동작 그대로)
- 누출 검사·응답 모양 테스트 변경
- 소유 확인 단계 존폐 (S15P21A308-471)

## 핵심 설계
- 인증값은 서버 응답에 싣지 않는다. 목 번호는 코드에 공개된 고정값이라, 화면이 알고 있어도 새로 드러나는 비밀이 없다.
- 확인(DS-08)은 그대로 서버가 한다.

## API 영향
- 없음

## DB 영향
- 없음

## Event 영향
- 없음

## 예외 상황
- 실제 연결인데 서버가 코드를 못 읽었으면 칸은 비어 있고 기존 안내 문구가 보인다.

## 테스트 기준
- 시연 연결이고 응답에 `challengeCode` 가 없어도 칸을 누르면 `1234` 가 채워지고 안내 문구가 바뀐다
- 실제 연결이고 응답에 코드가 없으면 칸을 눌러도 비어 있다
- 기존 `BankAccounts.test.tsx`(서버가 준 코드 채움 포함)가 통과한다
- 서버: `VerificationChallengeCodeTest` · `ArchitectureRulesTest` · `FinancialAccountPortContractTest` 통과. `BankAccountVerificationControllerTest`(Docker 필요)는 CI 에서 통과해야 한다
