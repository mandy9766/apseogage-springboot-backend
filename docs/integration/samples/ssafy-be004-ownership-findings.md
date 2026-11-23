# BE-004 계좌 소유 확인 실호출 결과

> `SsafyOwnershipVerificationPoCTest` 가 생성한다. 손으로 고치지 말고 테스트를 다시 돌린다.
> **다시 돌리면 1원 입금이 또 하나 남는다.** 되돌릴 수단이 없다.

실행 시각: 2026-09-11T17:06:05.326402200+09:00

이 문서는 `ssafy-poc-findings.md`(INF-001)와 별개다. 그 테스트를 다시 돌리면
계좌 A 이력이 바뀌어 수집 멱등성 근거가 무너진다 (OI-021).

## 0. 대상과 범위

계좌 B(목록 두 번째)만 사용한다. 계좌 A 는 읽지도 않는다 — 수집 멱등성 검증용이라 1원 입금이 들어가면 건수·합계 근거가 무너진다 (OI-021). 이번 실행의 1원 입금은 **1건**이다.

## 1. 한글 표시명

표시명 "앞서가게"(한글 4자, UTF-8 12바이트)로 openAccountAuth 가 성공했다. 제공자가 거절하지 않았고 transactionUniqueNo 를 돌려줬다. 명세는 "기업명 20자" 라고만 적고 그 20이 문자인지 바이트인지 말하지 않는데, **문자 기준이든 바이트 기준이든 이 길이는 통과한다**는 것까지만 확인된 것이다. 더 긴 한글 표시명은 시험하지 않았다.

## 2. 거래내역 반영과 안내 문구

1번째 폴링(약 2초)에 들어왔다. 간격 2초 · 최대 30초.

  실제 적요   : "앞서가게 ****"   (코드 자리는 가림)
  안내 문구   : "거래내역에서 '앞서가게' 이름으로 입금된 1원을 찾아, 이름 뒤에 적힌 숫자 4자리를 입력해 주세요."

형식이 "{표시명} {숫자}" 로 안내와 맞는다. 코드는 4자리다. 사용자는 거래내역에서 표시명을 찾고 그 뒤 숫자를 입력하면 된다.

## 3. 검증 결과

틀린 코드 2회 응답코드=[A1090, A1090] → IntegrationErrorType.VERIFICATION_MISMATCH → VerificationExceptionTranslator 가 422 BANK_ACCOUNT_VERIFICATION_FAILED 로 옮긴다. 거래내역에서 읽은 코드로는 verified=true. **상한 소진(429)은 일부러 확인하지 않았다** — 상한을 채우면 그 검증행이 닫혀 정상 경로를 이어갈 수 없어 1원 입금이 하나 더 영구히 남는다. 그런데 그 경로에는 제공자가 관여하지 않는다: recordAttempt 가 0행을 돌려주면 429 이고 그것은 우리 DB 와 우리 코드뿐이다. 제공자는 매번 A1090 만 주고 상한 판정에 참여하지 않는다(§4 의 6회 연속 통과). 그 경로는 AccountVerificationAttemptTest 와 BankAccountVerificationControllerTest.attemptsExceededIs429 가 덮는다.

## 4. expires_at 2단계 시계

PENDING 구간과 VERIFIED 구간의 값을 둘 다 남긴다.

  requested_at        2026-09-11T08:06:05.322404200Z
  expires_at (PENDING)  2026-09-11T08:16:05.322404200Z   = requested_at + PT10M   → DS-07 expiresAt
  verified_at         2026-09-11T08:06:05.323402Z
  expires_at (VERIFIED) 2026-09-11T08:16:05.323402Z   = verified_at + PT10M    → DS-08 usableUntil

두 값이 다르고 뒤엣것이 크다. DDL 의 expiry_ck(expires_at > requested_at)와 consumption_ck(used_at < expires_at)를 두 국면 모두 만족한다. **이 항목은 제공자 호출이 아니라 우리 계산이다** — 실호출로 확인할 것이 없어 값만 기록한다. 경계 검증은 VerificationPolicyTest 가 한다.

## 5. account_identity_hash

실제 응답의 bankCode(001)와 externalAccountId 로 fingerprint 를 만들었다. 길이 32자, VARCHAR(255)에 들어간다. 계좌번호 원문도 토큰도 값에 남지 않는다. bankCode 가 빈 값이 아니라는 것도 여기서 확인된다 — 비어 있으면 은행이 다른 같은 번호가 같은 해시가 되어 정상 연결이 409 로 막힌다.

