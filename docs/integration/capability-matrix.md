# 외부 연동 Capability Matrix

> **2026-09-14 · S15P21A308-239 / BE-008 · FR-DATA-008 재확인:** 사용자 제공 `SSAFY_교육용_금융망_API_Inferface_예제.xlsx`의 CREDIT_CARD_10/12는 카드 이용자 결제·청구 데이터다. 가맹점 공제액/정산 예정일 제공 근거로 사용할 수 없다. [Toss Place Payment 공식 문서](https://docs.tossplace.com/reference/open-api/payment.html)는 결제/취소금액·시각, cardDetails(매입사 포함), settlementType/settlementSubject를 제공하지만 공제액·순입금액·입금예정일은 해당 객체에 없다. 문서 확인이며 실제 계정 API 수집 완료를 뜻하지 않는다.
>
> 사용자 승인 변경으로 BE-008은 필수 파일 Import 대신 POS 매출·확인된 은행 정산 입금에서 계산한 가정을 사용자에게 확인한다. 추정은 원본 필드가 아니며 실효 공제율/달력일 지연으로 별도 보관한다. 기존 파일 변환 규칙은 유지한다. [계약·제약](../api-spec/internal/settlement-assumptions.md).

> INF-001 · 외부 금융·POS·정산 연동 범위 및 접근성 검증
> 브랜치 `chore/infra-integration-poc-S15P21A308-229` · 기준일 2026-09-08
> 관련 요구사항 FR-DATA-001~018, FR-DATA-023, FR-DATA-024, BR-045

이 문서는 **연동 계약을 확정**한다. 이후 BE-003~BE-010 의 수집·정규화 구현은 여기 적힌 것만
전제로 삼는다. 여기에 없는 필드는 "없다"가 아니라 "아직 확인하지 않았다"이고, 그 경우
[open-issues.md](./open-issues.md) 에 항목이 있어야 한다.

## 0. 표기 규칙

> 2026-09-09 제품 기준: Initial Sync는 제공 가능한 과거 최대 3년(36개월)을 수집한다. 아래 12개월 PoC/Seed 기록은 당시 검증 범위이며 36개월 실이력 제공을 뜻하지 않는다. POS 공식 방향·보유 카드 계약 차이는 [연결 검토](../api-spec/connection-flow-review.md)를 따른다. 미확정 public HTTP 계약을 이 문서만으로 READY로 올리지 않는다.

**확인 상태**

| 값 | 뜻 |
| --- | --- |
| `CONFIRMED` | 근거가 있고 우리 구현이 이 값에 의존해도 된다 |
| `ASSUMED` | 제공자 문서에는 있으나 우리가 직접 호출해 확인하지 못했다. 구현은 하되 실패 경로를 남긴다 |
| `UNKNOWN` | 근거가 없다. 추측해 채우지 않는다. open-issues 에 차단 요인으로 올린다 |

**확인 방법** — `CONFIRMED` 는 반드시 둘 중 하나를 함께 적는다.

| 값 | 뜻 |
| --- | --- |
| `문서` | 제공자 명세 문서에 명시되어 있다 |
| `호출` | 우리가 실제로 호출해 응답으로 확인했다 (증거: `docs/integration/samples/`) |

문서와 호출이 어긋나면 **호출이 이긴다**. 어긋난 사실 자체를 이 문서에 남긴다.

**근거 출처 표기** — SSAFY 금융망 API 명세 원문은 보안상 커밋하지 않는다
(`.gitignore` 의 `docs/integration/reference/`). 따라서 이 문서에는 **섹션 번호만** 남기고
요청·응답 예시 JSON, 에러코드 전문, 원문 문단을 옮겨 적지 않는다.
원문은 각자 로컬 `docs/integration/reference/ssafy-finance-api-spec.md` 에 배치한다.

## 1. 요약

| # | 연동원 | 유형 | 접근 수단 | 확인 상태 | 대체 경로 | 담당자 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | SSAFY 교육용 금융망 API | 계좌·거래·대출·마이너스통장 | **확보** (apiKey + userKey) | `CONFIRMED` (문서 + 호출, 2026-09-09) | Mock Adapter + 12개월 Seed | **김민서** |
| 2 | Toss Place Open API | POS 주문·결제 | 미확보 (개발자센터 가입·앱 등록 필요) | `ASSUMED` (문서만) | 표준 POS 파일 Import (`POS_SALES`) | **미지정** — 개발자센터 가입·앱 등록 담당자 필요 |
| 3 | 카드 정산 예정내역 엑셀 | 정산 파일 | 미확보 (실제 샘플 없음) | `UNKNOWN` (열 이름) / `ASSUMED` (개념 항목) | Mock Adapter + Seed. 실제 파싱은 샘플 확보 후 | **미지정** — 실제 파일 확보 담당자 필요 |
| 4 | 쿠팡이츠 매출·정산 파일 (BE-009) | 정산 파일 | 이미지 구조의 XLSX 가정 승인, 실제 파일 미확보 | 사용자 승인 가정 양식 / 실제 파일 호환 미검증 | Financial 금액 파서 구현. 공개 업로드·반영 미연결 | 박재명 — S15P21A308-240 |
| 5 | 외부 상권 데이터 (FR-AI-017) | 상권·업종 통계 | **미조사** | **미조사 / INF-001 범위 판단 필요** (OI-019) | 미정 | **미지정** — INF-001 범위 판단 후 지정 |

**담당자 5칸 중 3칸이 `미지정` 이다.** INF-001 완료 기준이 "연동별 사용 가능 필드·제약·
**담당자**·대체 입력 경로가 문서화되고" 를 요구하므로 이 칸이 비어 있는 동안은 완료 기준
미달이다. 추측으로 사람 이름을 넣지 않는다 — 정해지면 채운다 (OI-022).

미지정 3건은 후행 작업을 실제로 막는다 — Toss Place 는 BE-007, 카드는 BE-008,
배달은 BE-009 의 real 경로가 담당자 없이는 시작되지 않는다 (OI-001, OI-002, OI-003).
외부 상권 데이터는 범위 자체가 미정이라 별도로 센다 (OI-019).

5번은 이번 INF-001 에서 **조사하지 않았다.** 제공 필드·이력 기간·호출 제한·대체 경로 어느 것도
확인한 바 없고, 애초에 INF-001(금융·POS·정산 연동) 범위에 들어가는지부터 정해지지 않았다.
추측으로 채우지 않고 행만 남긴다 — 판단은 OI-019 에서 한다.

1~4번은 모두 `ADAPTER_FINANCIAL` / `ADAPTER_POS` / `ADAPTER_SETTLEMENT` = `mock` 으로
전체 흐름을 수행할 수 있다 (FR-DATA-015, FR-DATA-021).

## 2. SSAFY 교육용 금융망 API

`data_source.provider = SSAFY_FINANCE` · `source_type = BANK_ACCOUNT` / `LOAN`

### 2.1 접근

| 항목 | 값 | 상태 | 확인 방법 | 근거 |
| --- | --- | --- | --- | --- |
| Base URL | `https://finopenapi.ssafy.io/ssafy/api/v1` | `CONFIRMED` | 문서 | §1 API 목록 |
| HTTP Method | 전 API `POST` (조회 포함) | `CONFIRMED` | 문서 | §1 API 목록 |
| 경로 구조 | 업무 API 는 `/edu/**`, 계정 API 는 `/member`·`/member/search`, 일괄 API 는 `/bulk/**`. **`/edu` 가 공통 접두사가 아니다** | `CONFIRMED` | 문서 | §1, §2.2, §2.22 |
| 인증 파라미터 | `apiKey`(앱 1개, 관리자 발급) + `userKey`(사용자별) **2개** | `CONFIRMED` | 문서 | §2.1, §2.2, §2.3.1 |
| **사전 확보가 필요한 비밀** | **`apiKey` 하나뿐이다.** `userKey` 는 발급받아 보관하는 값이 아니라 `apiKey` + `userId`(이메일)로 계정 API 에서 <b>얻는</b> 값이다 | `CONFIRMED` | 문서 | §2.2.1, §2.2.2 |
| `userKey` 획득 | `POST /member/search`(요청 `userId`, `apiKey`) → 응답 `userKey`. 계정이 없으면 `E4003` 이므로 `POST /member`(요청 `apiKey`, `userId`)로 생성하면 응답에 `userKey` 가 온다 | `CONFIRMED` | 문서 + 호출 | §2.2.1, §2.2.2, `samples/ssafy-poc-findings.md` §0 |
| `userKey` 형식 | 랜덤 UUID (§2.2.1 응답 명세). 만료·갱신 규정은 명세에 없다 | `CONFIRMED` (형식) / `UNKNOWN` (만료) | 문서 | §2.2.1 |
| 인증 위치 | HTTP Header 가 아니라 **Body 안 `Header` 키**. 단 계정 API(§2.2)는 공통 `Header` 를 쓰지 않고 최상위에 `apiKey`·`userId` 를 둔다 | `CONFIRMED` | 문서 | §2.2, §2.3.1 |
| env 변수 | **필수** `SSAFY_FINANCE_API_KEY`, `SSAFY_FINANCE_USER_ID` · **선택** `SSAFY_FINANCE_USER_KEY`(비우면 계정 API 로 확보) (+ `_BASE_URL`, `_INSTITUTION_CODE`, `_FINTECH_APP_NO`, `_CONNECT_TIMEOUT_SECONDS`, `_READ_TIMEOUT_SECONDS`) | `CONFIRMED` | 문서 | `.env.example` |

### 2.2 공통 Header (Body 안 `Header` 키)

| 필드 | 규칙 | 상태 | 확인 방법 | 근거 |
| --- | --- | --- | --- | --- |
| `apiName` | 호출 URI 의 마지막 path 명 | `CONFIRMED` | 문서 | §2.3.1 |
| `apiServiceCode` | `apiName` 과 동일 | `CONFIRMED` | 문서 | §2.3.1 |
| `transmissionDate` | `YYYYMMDD` | `CONFIRMED` | 문서 | §2.3.1 |
| `transmissionTime` | `HHMMSS`, 서버 시각 기준 **±5분** | `CONFIRMED` | 문서 | §2.3.1 |
| `institutionCode` | `00100` 고정 | `CONFIRMED` | 문서 | §2.3.1 |
| `fintechAppNo` | `001` 고정 | `CONFIRMED` | 문서 | §2.3.1 |
| `institutionTransactionUniqueNo` | 20자리. **매 요청 새 채번**. 중복이면 `H1007` 거절 | `CONFIRMED` | 문서 | §2.3.1 |
| `apiKey` / `userKey` | 40자 | `CONFIRMED` | 문서 | §2.3.1 |

> **명세 내부 불일치** — §2.2.1·§2.2.2 는 `apiKey` 길이를 10, `userKey` 를 60(랜덤 UUID)으로
> 적고 §2.3.1 은 둘 다 40으로 적는다. 길이 검증을 코드에 넣지 않는다 (OI-006).
>
> **실호출로 확인한 또 하나의 명세 오류** — 입금·출금 API 의 `transactionBalance` 는
> 요청 명세표에 TYPE=`Long` 이지만 실제로는 **문자열만 받는다** (숫자로 보내면 `Q1001`).
> 같은 절의 예시 JSON 이 맞다. 2026-09-09 확인, §2.5 의 3.6 (OI-020).
>
> **적용 범위 — 요청 방향**: 확인한 것은 `transactionBalance` 한 필드지만, 깨진 것은
> **명세표 TYPE 컬럼의 신뢰도 자체**다. 같은 표기 방식을 쓰는 다른 숫자형 요청 필드
> (이체 금액, 대출 상환 금액, 일괄 API 의 금액 열 등)도 같을 가능성이 있고 확인하지 않았다.
> "요청 본문의 숫자 필드는 문자열로 보낸다" 를 필드별 예외가 아니라 **provider 레벨 규칙**으로
> 올릴지 판단이 필요하다 (OI-020). 지금은 올리지 않았다 — 확인한 2개 API 외에는 근거가 없다.
>
> **적용 범위 — 응답 방향**: 응답의 금액 필드도 예시 JSON 상 문자열이다
> (`"accountBalance": "3290000"`). 우리 파서는 **Jackson 강제 변환에 의존하지 않는다** —
> `SsafyFinancialAccountAdapter` 의 `text()` → `asText()` → `Won.fromText()` 경로로 명시
> 처리한다. `asLong()` 은 문자열 노드에 조용히 `0` 을 돌려주므로 쓰지 않는다는 주석이
> 코드에 남아 있다. 즉 응답 방향은 이미 문자열·숫자 어느 쪽이 와도 같은 값이 나온다.

> **`userKey` 부트스트랩** — 위 §2.1 대로 `userKey` 는 계정 API 로 얻는 값이므로
> `SsafyUserKeyProvider` 가 **조회 → 없으면 생성 → 얻은 값 사용** 순서를 담당한다.
> 설정에 `SSAFY_FINANCE_USER_KEY` 가 있으면 계정 API 를 부르지 않는다.
> 기동 시점이 아니라 **첫 사용 시점**에 한 번 호출하고 캐시한다 — 기동 중에 외부를 부르면
> SSAFY 가 응답하지 않을 때 컨테이너가 아예 뜨지 않는다.
> 이 순서와 분기(`E4003` 계정 없음 / `E4002` 이미 존재 / `E4004` apiKey 오류)는
> `SsafyUserKeyBootstrapTest` 가 스텁 서버로 고정한다 — 자격증명 없이 CI 에서 돈다.
>
> **사용자마다 `userKey` 가 달라지는 실서비스에서 이 값을 어디에 둘지는 미결정이다 (OI-005).**

> **시계 동기화 전제** — `transmissionTime` ±5분 제약 때문에 컨테이너 TZ 는 `TZ=Asia/Seoul`
> (`.env`)를 따르고 호스트 시계가 NTP 동기화되어 있어야 한다. 시계가 밀리면 전 API 가
> `H1003` 으로 실패한다. 이 전제는 배포 체크리스트에 포함한다 (OI-007).

> **`institutionTransactionUniqueNo` 채번은 BE-005 멱등성 설계에 직결된다.**
> 재시도할 때 같은 번호를 재사용할 수 없으므로 "요청 재시도 = 같은 요청" 이 성립하지 않는다.
> 멱등성은 외부 요청 단위가 아니라 **우리 쪽 정규화 단계**에서 잡아야 한다
> (`source_record.source_fingerprint`). §2.22 일괄 API 는 반대로 "재시도 시 동일 값 사용"
> 이라고 적혀 있어 규칙이 단건 API 와 다르다 (OI-008).

### 2.3 제공 필드

원본 필드 → DB 컬럼 매핑은 [field-mapping.md](./field-mapping.md) 를 따른다. 여기서는
"무엇이 제공되는가"만 확정한다.

| 업무 | API (`apiName`) | 제공 필드 | 상태 | 확인 방법 | 근거 |
| --- | --- | --- | --- | --- | --- |
| 계좌 목록 | `inquireDemandDepositAccountList` | `bankCode` `bankName` `userName` `accountNo` `accountName` `accountTypeCode` `accountTypeName` `accountCreatedDate` `accountExpiryDate` `dailyTransferLimit` `oneTimeTransferLimit` `accountBalance` `lastTransactionDate` `currency`. 요청 파라미터는 Header 뿐 — **userKey 의 전 계좌를 한 번에 준다** | `CONFIRMED` | 문서 | §2.4.4 |
| 거래 내역 | `inquireTransactionHistoryList` | 요청 `accountNo` `startDate` `endDate` `transactionType`(M/D/A) `orderByType`(ASC/DESC). 응답 `REC.totalCount` + `REC.list[]`: `transactionUniqueNo` `transactionDate` `transactionTime` `transactionType`(1/2) `transactionTypeName` `transactionAccountNo` `transactionBalance` `transactionAfterBalance` `transactionSummary` `transactionMemo` | `CONFIRMED` | 문서 | §2.4.12 |
| 거래 내역(단건) | `inquireTransactionHistory` | 위와 동일 항목의 단건 | `CONFIRMED` | 문서 | §2.4.13 |
| 계좌 잔액 | `inquireDemandDepositAccountBalance` | `accountNo` `accountBalance` 등 | `CONFIRMED` | 문서 | §2.4.7 |
| 1원 인증 | `openAccountAuth` | 요청 `accountNo` `authText`(기업명, 20자). 응답 `transactionUniqueNo` `accountNo`. 4자리 인증코드가 거래내역에 `"{authText} {code}"` 형식으로 기록된다. **원화 수시입출금 전용** | `CONFIRMED` | 문서 | §2.9.1 |
| 1원 인증 검증 | `checkAuthCode` | 요청 `accountNo` `authText` `authCode`. 응답 `status`(SUCCESS/FAIL) `transactionUniqueNo` `accountNo` | `CONFIRMED` | 문서 | §2.9.2 |
| 대출 계좌 목록 | `inquireLoanAccountList` | `accountNo` `accountName` `status`(개설/상환중/연체) `accountTypeUniqueNo` `loanPeriod` `loanDate` `maturityDate` `loanBalance` `interestRate`(Double) `withdrawalAccountNo`. 요청은 Header 뿐 | `CONFIRMED` | 문서 | §2.7.8 |
| 대출 상환 내역 | `inquireRepaymentRecords` | `loanBalance` `remainingLoanBalance`(**Double**) + `repaymentRecords[]`: `installmentNumber` `status`(SUCCESS/FAIL) `paymentBalance` `repaymentAttemptDate` `repaymentAttemptTime` `repaymentActualDate` `repaymentActualTime` `failureReason` | `CONFIRMED` | 문서 | §2.7.9 |
| 마이너스통장 목록 | `inquireMinusAccountList` | 계좌 목록 + 현재 상태 | `CONFIRMED` | 문서 | §2.17.7 |
| 마이너스통장 상세 | `inquireMinusAccount` | `loanAccountNo` `linkedAccountNo` `productName` `creditLimit` `usedAmount` `availableAmount` `interestRate` `accruedInterest` `interestPaymentDay` `repaymentType` `nextInterestDate` `startDate` `maturityDate` `status`(NORMAL/OVERDUE/CLOSED) `overdueDays` `createdAt`. **금액이 전부 String 타입** | `CONFIRMED` | 문서 | §2.17.6 |

**FR-DATA-004(대출 잔액·원리금·상환일) 는 대체 경로 없이 API 로 충족된다** — `loanBalance`,
`remainingLoanBalance`, `repaymentRecords[]`, `maturityDate` 가 모두 제공된다 (§2.7.8, §2.7.9).
"미지원 시 반복 출금 후보로 대체" 경로는 SSAFY 제공자에 한해 필요 없다.

**FR-DATA-020(부채 분리) 의 판별 근거**: 계좌 목록의 `accountTypeCode` 로 나눈다.
`1`=수시입출금 → CASH(`financial_account`), `4`=대출 → DEBT(`loan_account`).
마이너스통장은 별도 API 군(`/edu/loan/inquireMinusAccount*`)이므로 DEBT 로 적재한다.
`2`(정기예금)·`3`(정기적금)은 MVP 수집 범위 밖이다 (OI-009).

**FR-DATA-017 — 존재만 기록하고 구현하지 않는 API**:
`updateDemandDepositAccountWithdrawal`(§2.4.8), `updateDemandDepositAccountDeposit`(§2.4.9),
`updateDemandDepositAccountTransfer`(§2.4.10), `/bulk/demandDeposit/{withdrawals,deposits,transfers}`(§2.22.3~5),
`updateRepaymentLoanBalanceInFull`(§2.7.10), 예약이체 API 군(§2.16).
**PoC 테스트 거래 생성 용도로만 호출**하며, 사용자 화면·AI Tool·Adapter 포트에 노출하지 않는다.
`FinancialAccountPort` 에 자금 이동 메서드를 두지 않는 것으로 이 제약을 코드에 고정한다.

### 2.4 이력·페이징·호출 제한

| 항목 | 값 | 상태 | 확인 방법 | 근거 |
| --- | --- | --- | --- | --- |
| 거래내역 페이징 파라미터 | **없다.** `startDate`~`endDate` 구간 전체를 한 번에 반환한다 | `CONFIRMED` | 문서 | §2.4.12 요청 명세 |
| 소급 거래 생성 수단 | **없다.** 입금·출금·이체·일괄입금 어디에도 거래일자 지정 파라미터가 없다. 생성한 거래는 호출 시점 일자로만 기록된다 | `CONFIRMED` | 문서 | §2.4.8~10, §2.22.3~5 CSV 열 목록 |
| 실제 반환 최소 날짜 | **계좌개설일 이전은 반환되지 않는다.** 개설일 `20260909` 계좌에 2024-09-09 부터 요청 → 최소 거래일 `2026-09-09`, 10건 | `CONFIRMED` | 호출 | `samples/ssafy-poc-findings.md` §1 |
| `transactionUniqueNo` 채번 범위 | **전역 채번.** 두 계좌에 교차로 거래를 만든 결과 A `191618~191636` / B `191621~191644`, **교집합 0건**. 같은 구간 2회 조회 시 번호 동일 | `CONFIRMED` | 호출 | `samples/ssafy-poc-findings.md` §2 |
| 12개월 일괄 조회 한계 | 10건 규모에서 성공. `totalCount` == 목록 길이(잘림 없음), 3,316 bytes, 81~94 ms. **건수가 커질 때의 상한은 여전히 미확인** — 실계좌 이력이 10건뿐이라 부하를 만들 수 없었다 | `CONFIRMED` (이 규모) / `UNKNOWN` (상한) | 호출 | `samples/ssafy-poc-findings.md` §3 |
| 1원 인증 시도 제한 | 틀린 코드 **6회 연속 전부 `A1090`** — 6회까지 시도 제한이 걸리지 않았다. 정확한 코드로는 `verified=true`. 만료 시간 값은 여전히 미기재 | `CONFIRMED` (6회까지 제한 없음) / `UNKNOWN` (만료 시간) | 문서 + 호출 | §2.9.2 에러코드, `samples/ssafy-poc-findings.md` §4 |
| 잔액 정합성 | 마지막 거래 `transactionAfterBalance` == `accountBalance` (3,290,000, 차이 0원). 거래 누적으로 잔액을 재구성할 수 있다 | `CONFIRMED` | 호출 | `samples/ssafy-poc-findings.md` §5 |
| Rate limit | 명세에 규정 없음. PoC 연속 2회 실행(각 수십 회 호출) 동안 제한 응답을 받지 않았으나 **임계값은 여전히 모른다** | `UNKNOWN` | — | (OI-010) |
| 일괄 API 상한 | CSV 최대 1,000행 | `CONFIRMED` | 문서 | §2.22 |

### 2.5 호출 검증 결과 (PoC)

> **2026-09-09 실행. `SsafyFinancePoCTest` 8항목 전부 통과(skip 0, 실패 0), 연속 2회.**
> 증거는 `docs/integration/samples/` — 마스킹된 응답 덤프 2개와 테스트가 생성한
> `ssafy-poc-findings.md` 다. 이 표는 그 파일에서 옮긴 것이고, 원본은 손으로 고치지 않는다.

| # | 검증 항목 | 결과 | 증거 |
| --- | --- | --- | --- |
| 3.1 | `accountCreatedDate` 이전을 `startDate` 로 넣었을 때 실제 반환되는 최소 날짜 | 개설일 `20260909` 계좌에 2024-09-09 부터 요청 → **최소 거래일 = 개설일 당일**. 개설 전 거래는 없다 | `findings` §1 |
| 3.2 | 같은 구간 2회 조회 시 `transactionUniqueNo` 동일 여부 / 전역 채번 vs 계좌 단위 채번 | 2회 조회 번호 **동일**. 두 계좌 교차 생성 후 A `191618~191636` / B `191621~191644`, **교집합 0건 → 전역 채번** | `findings` §2 |
| 3.3 | 12개월 한 번에 조회 시 응답 크기·소요 시간·실패 여부 | 성공. `totalCount`=10 == 목록 길이 10 (잘림 없음), 3,316 bytes, 81~94 ms | `findings` §3, `ssafy-02-transactions-12m.json` |
| 3.4 | 1원 인증 시도 제한·만료 | 틀린 코드 6회 연속 전부 `A1090`, **제한 미관측**. 정확한 코드로 `verified=true` | `findings` §4 |
| 3.5 | `transactionAfterBalance` 누적과 `accountBalance` 일치 여부 | 일치. 3,290,000 == 3,290,000, 차이 0원 | `findings` §5 |
| 3.6 | (추가) 자금 이동 API 의 `transactionBalance` 타입 | **명세표가 틀렸다.** TYPE=`Long` 이라고 적혀 있으나 JSON 숫자로 보내면 `Q1001` 로 거절되고, 예시 JSON 처럼 **문자열**이어야 `H0000` 이 온다 | `findings` §0-1 |
| 3.7 | (추가) `H1007` 중복 거절 | 같은 `institutionTransactionUniqueNo` 재사용 → 두 번째 호출이 `H1007` | `findings` §6 |
| 3.8 | (추가) **제공자 응답의 반복 조회 안정성** | 같은 구간을 연속 2회 조회했을 때 건수 10 → 10, 합계 4,010,000 → 4,010,000, `external_record_id` 목록 동일. **저장 멱등성(FR-DATA-011)을 확인한 것이 아니다** — 아래 주석 참고 | `findings` §7 |

#### 3.8 이 확인한 것과 확인하지 않은 것

3.8 은 **같은 거래 목록을 두 번 조회했을 때 제공자 응답이 같은지**를 본 것이다.
DB 를 거치지 않았으므로 **FR-DATA-011 의 저장 멱등성("동일 파일·동일 원본 거래를 다시
수집해도 중복 적재되지 않는다")은 확인하지 않았다.**

저장 멱등성은 `UNIQUE(data_source_id, external_record_id)` 와 정규화 규칙이 함께
만드는 성질이라, 실제로 두 번 적재해 봐야 알 수 있다. **BE-005 등 저장 경로의 통합
테스트로 남긴다.** 여기서 확인한 것은 그 전제 조건 하나다 — 제공자가 같은 요청에
같은 식별자를 돌려준다는 것. 이것이 깨지면 저장 멱등성은 애초에 성립할 수 없다.

#### 이 결과가 뒤집는 것 · 뒤집지 못하는 것

- **뒤집는 것** — 3.6. 명세 요청 명세표의 TYPE 칸을 믿으면 자금 이동 API 는 전부 실패한다.
  §0 표기 규칙대로 **호출이 이긴다**. 우리 조회 API 는 전부 문자열 파라미터라 영향이 없지만,
  테스트 거래 생성 하네스는 이 규칙을 따라야 한다 (OI-020).
- **뒤집지 못하는 것** — 3.1 이 확정한 것은 "개설일 이전은 없다" 이지 "12개월을 받을 수 있다"
  가 아니다. **이 제공자로는 12개월 실이력을 만들 수 없다** — 소급 거래 생성 수단이
  명세에 없기 때문이다. 12개월 데이터가 필요한 검증은 Seed(mock) 로만 가능하다.
- **잘렸을 때 무엇을 하는가는 정해졌다.** 제공자 선언 건수와 실제 건수가 다르면
  `TransactionSlice` 가 **불완전(partial)** 으로 반환된다. 부분 데이터를 버리지 않는
  이유가 FR-DATA-002 다 — "실제 수집 기간·거래 건수·부족 기간과 분석 신뢰 수준" 을
  표시하려면 부분이라도 있어야 한다. 그 화면 경로가 `transactionsAllowingPartial()`
  이고, 그것을 부르는 쪽이 `CollectionWindow.shortfallMonths()` 로 부족 기간을 표시한다.
  기본 경로인 `transactions()` 는 불완전하면 던진다 — 모르고 부분 저장할 수 없다 (OI-024).
- 3.3 의 "성공" 은 **10건 기준**이다. 페이징 파라미터가 없다는 사실은 그대로이고,
  건수가 커졌을 때의 상한은 여전히 모른다.

#### 전역 채번의 해석 범위 (저장 계층이 여기에 기대지 않는다)

**전역 채번 확인됨 (2026-09-09 호출). 단 제공자 특성이므로 `source_record` 의 유니크
제약은 `(data_source_id, external_record_id)` 복합키를 유지한다.**

전역 유일성은 SSAFY 교육용 샌드박스가 그렇게 구현되어 있다는 사실이지, 우리가 붙일
제공자 전부에 해당하는 성질이 아니다. 저장 계층이 "번호 하나면 전역에서 유일하다" 에
기대면 계좌 단위로 채번하는 제공자가 붙는 순간 **다른 계좌의 거래가 서로를 덮는다.**
확인 결과를 근거로 제약을 느슨하게 만들지 않는다 — 확인은 "지금 제공자에서 충돌이
없다" 를 보장할 뿐이고, 손해는 여전히 비대칭이다 (`field-mapping.md` §1.1).

#### PoC 계좌 2개의 역할 분리 (후행 작업이 지켜야 한다)

| 계좌 | 역할 | 규칙 |
| --- | --- | --- |
| **A** (목록 첫 번째) | 반복 조회 안정성·잔액 정합성·12개월 조회 검증 | **1원 인증을 호출하지 않는다.** 이 계좌의 이력이 변하면 3.8 의 판정이 무의미해진다 |
| **B** (목록 두 번째) | 1원 인증(`openAccountAuth`) 전용 | **이력을 신뢰할 수 없다.** 실행마다 1원 입금 1건이 영구히 쌓인다. 건수·합계를 근거로 쓰지 않는다 |

`openAccountAuth` 는 실제 1원 입금 거래를 만들고, **되돌릴 수단이 없다**. BE-004·BE-005
개발 중 이 테스트를 반복 실행하면 B 의 이력은 계속 오염된다. 수집 로직 검증은 A 에서만
한다 (`samples/README.md`, OI-021).

#### 반복 실행 비교

연속 2회를 돌린 뒤 전체 테스트 스위트에서 두 번 더 돌아 총 4회분이 있다.
저장소에 커밋된 `samples/ssafy-poc-findings.md` 는 **4회차**의 것이다.

| 항목 | 1회차 | 2회차 | 3회차 | 4회차 | 판정 |
| --- | --- | --- | --- | --- | --- |
| 통과 / 건너뜀 / 실패 | 8 / 0 / 0 | 8 / 0 / 0 | 8 / 0 / 0 | 8 / 0 / 0 | 동일 |
| 계좌 A 건수·합계 | 10건 · 4,010,000원 | 10건 · 4,010,000원 | 10건 · 4,010,000원 | 10건 · 4,010,000원 | **불변** |
| 계좌 A `external_record_id` 목록 | — | — | — | — | **동일** (3.8) |
| 계좌 A 번호 범위 | `191618~191636` | `191618~191636` | `191618~191636` | `191618~191636` | **불변** |
| 계좌 B 건수 | 12건 | 13건 | 14건 | 15건 | **매 실행 +1** |
| 12개월 조회 소요 | 94 ms | 91 ms | — | — | 측정 오차 |

계좌 B 가 늘어나는 것은 수집이 비멱등이어서가 아니다. **3.4 의 1원 인증이 실행마다
1원 입금 거래를 1건 새로 만든다** (`openAccountAuth`). 반복 조회 안정성 확인(3.8)은
인증을 걸지 않는 계좌 A 에서 한다.

한 번은 계좌 B 의 최대 번호가 `191638` → `191640` 으로 **2 늘었는데 우리가 만든 거래는
1건**이었다. 우리가 만들지 않은 거래에 `191639` 가 배정됐다는 뜻이고, 3.2 의 "전역 채번"
판정과 일치한다 (교육용 금융망을 다른 수강생과 공유한다).

## 3. Toss Place Open API (POS)

`data_source.provider = TOSS_PLACE` · `source_type = POS`

**접근 수단 없음.** 아래는 전부 공개 문서 근거이며 우리가 호출해 확인한 것이 아니다.
따라서 제공 필드는 `ASSUMED` 로 둔다 (FR-DATA-015 에 따라 Mock 과 표준 파일 경로를 먼저 만든다).

| 항목 | 값 | 상태 | 확인 방법 | 근거 |
| --- | --- | --- | --- | --- |
| Base URL | `https://open-api.tossplace.com/api-public/openapi/v1/` | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html) |
| 인증 방식 | HTTP Header **2개**: `x-access-key`, `x-secret-key`. 개발자센터에서 앱 등록 시 발급, Secret 은 1회만 노출 | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html), [튜토리얼](https://docs.tossplace.com/guide/pos-integration/open-api/develop-tutorial.html) |
| 가맹점 식별 | 모든 업무 API 경로에 `{merchantId}` 필요. 앱을 가맹점에 연결하면 발급 | `ASSUMED` | 문서 | [튜토리얼](https://docs.tossplace.com/guide/pos-integration/open-api/develop-tutorial.html) |
| 응답 봉투 | `resultType`(SUCCESS/FAIL) + `success` / `error{errorCode, reason, data}`. 추적용 `x-toss-event-id` 헤더 | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html) |
| 페이징 | `page`(1부터) `size`(1~500, 기본 100) `sortOrder`(ASC/DESC) | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html) |
| 호출 제한 | Token Bucket, 가맹점당 **초당 10 토큰 / 최대 100 적재**. 초과 시 429. 응답 헤더 `x-ratelimit-limit` `x-ratelimit-remaining` `x-ratelimit-reset` | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html) |
| 시각 형식 | ISO 8601 (`2025-09-01T00:00:00Z`) | `ASSUMED` | 문서 | [공통 가이드](https://docs.tossplace.com/reference/open-api/common.html) |
| 주문 목록 | `GET /merchants/{merchantId}/order/orders` — `from` `to`(결제내역 변동 시점 기준) `orderStates`(기본 COMPLETED,CANCELLED) `sources` `page` `size` `sortOrder`. 응답 `Order[]` (`orderLineItems` 로 품목·수량 포함) | `ASSUMED` | 문서 | [주문 조회](https://docs.tossplace.com/reference/open-api/order/order-methods.html) |
| 결제 단건 | `GET /merchants/{merchantId}/payment/payments/{paymentId}` | `ASSUMED` | 문서 | [Payment API](https://docs.tossplace.com/reference/open-api/payment.html) |
| 주문별 결제 | `GET /merchants/{merchantId}/payment/payments/by-order-id?orderId=` | `ASSUMED` | 문서 | [Payment API](https://docs.tossplace.com/reference/open-api/payment.html) |
| 결제 필드 | `id` `merchantId` `orderId` `state`(APPROVED/CANCELLED/UNDEFINED) `sourceType` `paymentMethod`(CARD_NFC, CASH 등) `amount` `taxAmount` `supplyAmount` `taxExemptAmount` `tipAmount` `approvedNo` `approvedAt` `cancelledAt` `createdAt` `updatedAt` | `ASSUMED` | 문서 | [Payment API](https://docs.tossplace.com/reference/open-api/payment.html) |
| 가맹점 정보 | `GET /merchants/{merchantId}` — 매장명·사업자등록번호·주소·영업시간 (FR-DATA-023 사업장 확인에 대응) | `ASSUMED` | 문서 | [소개](https://docs.tossplace.com/reference/open-api/intro.html), [튜토리얼](https://docs.tossplace.com/guide/pos-integration/open-api/develop-tutorial.html) |
| 이력 제공 기간 | 문서에 최대 조회 구간 규정을 찾지 못함 | `UNKNOWN` | — | (OI-011) |
| 상품별 매출 (FR-DATA-007) | `orderLineItems` 로 제공될 가능성이 높으나 필드명·수량 타입 미확인 | `UNKNOWN` | — | (OI-011) |
| 샘플 확보 | 없음 | — | — | — |

### 3.1 접근에 필요한 것 (차단 요인 → OI-001)

1. [developers.tossplace.com](https://developers.tossplace.com/) 개발자센터 가입
2. "내 애플리케이션 → 애플리케이션 등록"에서 유형 `API` 로 앱 생성 (앱 이름·ID·회사명 입력)
3. Access Key / Access Secret 발급 (Secret 은 최초 1회만 노출 → 즉시 `.env` 에 보관)
4. "테스트 가맹점 관리"에서 테스트 가맹점 생성·연결 → `merchantId` 확보
5. 해당 가맹점에 앱 활성화

문의처: `developer-support@tossplace.com`

**FR-DATA-023 과의 관계** — 우리 화면 계약(`pos.md` POS-05)은 사용자가 입력한 `serviceCode`
로 사업장을 확인하는 흐름이다. Toss Place 공개 문서에서 확인한 것은 `merchantId` 기반
가맹점 조회이고, `serviceCode` → `merchantId` 교환 절차는 공개 문서에서 찾지 못했다.
이 간극은 실제 연동 자격을 얻은 뒤에 확정한다 (OI-001).

### 3.2 대체 경로 — 표준 POS 파일 (접근 여부와 무관하게 필요)

2026-09-15 · S15P21A308-241 / BE-010: 기존 표준 CSV를 공개 IMP-01~03에 연결한다.
요청 `POS_STANDARD/POS_STANDARD` → DB `POS_SALES`, 파일 provider `POS_STANDARD_FILE`이며
외부 POS 연결 완료로 표시하지 않는다. 공개 파일의 매장코드는 비워 두고 인증된 선택 매장을
적용한다. 비어 있지 않은 외부 코드는 소유 매핑이 없어 행 오류로 처리한다. 같은 매장·일자·
결제수단의 소스 간 같은 집계는 제외하고 다른 값은 오류로 반환한다(OI-023, 신규 DDL 없음).
아래 순매출 불일치의 “경고” 규칙과 BE-007 파서의 “행 오류” 구현 차이는
[BE-010 Spec](../specs/2026-09-15-import-validation-be010.md)에 기록했다. 현재 공개 경로는
불일치를 오류로 반환하고 원본을 보존하며 값을 자동 보정하지 않는다. 실시간 Toss 계약은 별도다.

`import_file.file_type = POS_SALES` · FR-DATA-005 "실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수 있다"

우리가 정의하는 스키마이므로 `CONFIRMED` 다. 열 이름은 한국어 헤더를 정본으로 하고
영문 별칭을 함께 허용한다.

| # | 열 (정본) | 영문 별칭 | 필수 | 타입 | → `pos_daily_sales` |
| --- | --- | --- | --- | --- | --- |
| 1 | 영업일자 | `salesDate` | O | `YYYY-MM-DD` | `sales_date` |
| 2 | 결제수단 | `paymentMethod` | O | `CARD`/`CASH`/`EASY_PAY`/`DELIVERY_APP`/`OTHER` | `payment_method` |
| 3 | 총매출금액 | `grossSalesAmount` | O | 원 단위 정수 | `gross_sales_amount` |
| 4 | 취소금액 | `cancelAmount` | X (기본 0) | 원 단위 정수 | `cancel_amount` |
| 5 | 환불금액 | `refundAmount` | X (기본 0) | 원 단위 정수 | `refund_amount` |
| 6 | 순매출금액 | `netSalesAmount` | X | 원 단위 정수 | `net_sales_amount` |
| 7 | 주문건수 | `orderCount` | O | 정수 | `order_count` |
| 8 | 영업여부 | `isBusinessDay` | X (기본 Y) | `Y`/`N` | `is_business_day` |
| 9 | 매장코드 | `storeCode` | X | 문자열 | `store_id` 해석용 |

규칙

- 중복 방어선은 DB 의 `pos_daily_sales_daily_uq UNIQUE (data_source_id, store_id, sales_date, payment_method)` 다.
  파일 안에 같은 조합이 두 행 있으면 적재 전에 FR-DATA-010 검증 오류로 되돌린다.
  **`data_source_id` 가 키에 들어 있다는 점에 주의한다** — 같은 매장·같은 날·같은 결제수단이어도
  DataSource 가 다르면 **두 행이 들어간다.** 즉 Toss Place 연동과 표준 파일 Import 를 같은
  매장에 동시에 붙이면 같은 매출이 두 번 계상될 수 있고, DB 제약은 그것을 막지 않는다.
  컬럼 주석도 "여러 소스의 합산·중복 제외는 정규화 규칙으로 검증한다" 로 그 책임을 넘긴다 —
  BE-010 이 다뤄야 할 몫이다 (OI-023).
  `pos_daily_sales.store_id` 는 `NOT NULL` 이므로 표준 파일 Import 에는 **매장 지정이 필수**다
  (열 9가 비면 연결된 DataSource 의 단일 매장을 쓰고, 매장이 여럿이면 오류).
- 6번 순매출금액이 비어 있으면 `총매출 - 취소 - 환불` 로 계산한다. 값이 있는데 계산과
  다르면 **파일 값을 보존**하고 검증 경고를 남긴다 (임의 보정 금지).
- `day_of_week` 는 `sales_date` 에서 파생한다. 원본에 없는 값을 만드는 것이 아니라
  날짜의 결정적 함수이므로 허용한다.
- 상품명·수량(FR-DATA-007)은 이 표준 파일에 **없다**. 일자·결제수단 단위 집계 파일이다.
  "미제공" 으로 보존하고 연결 화면에 그렇게 표시한다.

## 4. 카드 정산 예정내역 엑셀

`data_source.provider = CARD_SETTLEMENT_FILE` · `import_file.file_type = CARD_SETTLEMENT`
· `settlement_expectation.payment_channel = CARD`

**실제 샘플 없음.** 아래 개념 항목은 카드사·여신금융협회가 공개한 설명에서 가져온 것이고,
**실제 엑셀 헤더 문자열은 확인 전이다.** 헤더가 확정되지 않으면 BE-008 의 Mapping Profile 을
만들 수 없다 (OI-002).

| 개념 항목 | 확인된 표현 | 상태 | 확인 방법 | → `settlement_expectation` |
| --- | --- | --- | --- | --- |
| 매출일자 | "매출일자" | `ASSUMED` | 문서 | `sales_date` |
| 매출금액 | "매출금액" | `ASSUMED` | 문서 | `gross_amount` |
| 가맹점수수료 | "가맹점수수료" | `ASSUMED` | 문서 | `deduction_amount` |
| 입금액 | "입금액" | `ASSUMED` | 문서 | `expected_net_amount` |
| 입금(예정)일 | "입금일" | `ASSUMED` | 문서 | `expected_settlement_at` |
| 카드사 구분 | 파일이 카드사별로 나뉜다 | `UNKNOWN` | — | `payment_channel` 보조 / `event_metadata` |
| 봉사료·부가세 분리 열 | 카드사별로 있을 수 있음 | `UNKNOWN` | — | 확인 후 결정 |

근거: [BC카드 매출입금안내](https://merchant.bccard.com/app/merchant/SaleRcpGuid.do?tabNo=9) —
매출일자·매출금액·가맹점수수료·입금액·입금일. 일반 가맹점은 매출표 접수일로부터 평균
5영업일, EDC 자동청구 가맹점은 판매일로부터 약 3영업일 후 입금.
[여신금융협회 가맹점 매출거래정보 통합조회시스템](https://www.cardsales.or.kr/) — 승인·매입·입금
내역을 카드사 통합으로 제공하나, 공개 페이지에 열 이름·엑셀 규격·API 는 공개되어 있지 않다.

- **정산일 산정**: 카드사마다 영업일 기준이 다르다. 파일에 입금(예정)일 열이 있으면
  그 값을 그대로 쓴다. 없으면 `expected_settlement_at` 을 우리가 계산하지 않고
  Import 를 실패시킨다 (FR-DATA-008 이 "정산 예정일이 변환된다"를 요구하므로,
  추정값으로 채우면 BR-045 위반이다).
- **부호 규칙**: `gross_amount`, `deduction_amount`, `expected_net_amount` 는 모두 양수로
  저장한다. `gross - deduction = expected_net` 이 성립하지 않으면 검증 오류로 되돌린다.

## 5. 배달 정산내역 엑셀

`data_source.provider = DELIVERY_SETTLEMENT_FILE` · `import_file.file_type = DELIVERY_SETTLEMENT`
· `settlement_expectation.payment_channel = DELIVERY`

2026-09-14 S15P21A308-240 / BE-009: 사용자가 **쿠팡이츠**를 대표 배달사로 지정했다.
공식 안내 및 헤더 이미지에서 확인한 내용은 [구현 Spec](../specs/2026-09-14-coupang-settlement-import-be009.md)에 출처와 함께 기록했다.
사용자가 이미지와 같은 XLSX 구조를 가정해 구현하도록 승인했다. `COUPANG_EATS_IMAGE_V1`
파서는 입금일 없이 금액을 읽고 원본 행을 추적한다. 실제 쿠팡 파일 검증 완료와 구분한다(OI-003·016).

| 개념 항목 | 현재 근거 | 목적지 적용 조건 |
| --- | --- | --- |
| 판매자 매출 / 고객 결제액 | 이미지 기준 별도 금액으로 파싱 | 실제 현금 유입으로 변환하지 않음 |
| 비용 합계 / 구성 성분 / 세금 | 상위 경로별 금액과 합계 관계 검사 | 합계와 성분을 중복 합산하지 않음 |
| 초기 / 최종 정산과 환급 | 각각 원본 값 유지 | 반영할 기준을 자동 선택하거나 환급을 재합산하지 않음 |
| 정산·출금·입금 시점 | 입금일은 금액 Import 필수값 아님 | 날짜 없는 사실은 `expected_settlement_at` 미매핑 |
| 주문/기간 단위·식별자 | 파일 해시·시트·실제 행·셀을 보존 | 원본 위치를 거래 중복 키로 대신 사용하지 않음 |

과거 배민 자료를 근거로 적은 단순 공제 공식과 고객 결제액=주문 매출 가정은
쿠팡이츠 구현 기준으로 사용하지 않는다. 문서로 확인한 용어와 실제 파싱 성공을 구분한다.

## 6. 스키마 이름 불일치 (구현 전 정리 필요)

| 지점 | DDL (`V1__init_financial.sql`) | API 명세 (`docs/api-spec`) | 이 문서가 따르는 것 |
| --- | --- | --- | --- |
| 표준 POS 파일 유형 | `import_file.file_type = POS_SALES` | `imp.md` `importType = POS_STANDARD` | **DDL (`POS_SALES`)** |

DB 계약이 확정본이므로 DDL 을 따른다. API 계약 쪽 표기를 맞출지 변환 계층을 둘지는
BE-010 착수 전에 정한다 (OI-004).

## 7. 다음 단계

- [x] 2.5 PoC 표를 실제 호출 결과로 채운다 — 2026-09-09 실행, 8/8 통과, 연속 2회 동일
  - 실행 방법이 바뀌었다: `./gradlew :financial-service:ssafyPoc` (일반 `test` 에서는
    제외된다 — 교육용 금융망에 계좌·거래를 실제로 만들기 때문이다, OI-021)
- [x] **`ADAPTER_FINANCIAL` / `ADAPTER_POS` 전환이 실제로 동작한다** — MR 리뷰 P1-1 로
  **한 번 미달이었다.** PoC 는 Adapter 를 직접 조립해 돌렸고 테스트도 JSON 매퍼 빈을
  스스로 만들어 줘서, 정작 `ADAPTER_FINANCIAL=real` 로 앱을 띄우면 빈 생성 단계에서
  실패하는 것을 아무도 잡지 못했다. Jackson 3 통일로 고쳤고, 이제
  `AdapterSelectionTest` 가 **Boot 기본 자동 설정만으로** 컨텍스트가 뜨는지 확인한다
- [ ] [field-mapping.md](./field-mapping.md) — 원본 필드 → `source_record` → `cash_flow_event`
- [ ] Adapter 포트 인터페이스 3종 + 정규화 DTO
- [ ] Mock Adapter + 12개월 Seed 픽스처 + 계약 테스트
- [ ] [open-issues.md](./open-issues.md)
