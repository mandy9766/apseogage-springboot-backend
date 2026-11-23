# 원본 필드 → DB 컬럼 매핑

> INF-001 · 기준일 2026-09-08
> 대상 스키마 `financial` (`V1__init_financial.sql` ~ `V3__public_id.sql`)
> 관련 요구사항 FR-DATA-002, FR-DATA-003, FR-DATA-006, FR-DATA-008, FR-DATA-009,
> FR-DATA-011, FR-DATA-019, FR-DATA-020, FR-NORM-003, BR-045

이 문서는 **컬럼 이름 수준의 계약**이다. BE-004·BE-005·BE-007~010 은 여기 적힌 컬럼에만
값을 넣는다. 새 테이블·새 컬럼은 별도 승인된 계약과 Migration을 따른다.
2026-09-14 S15P21A308-240 / BE-009는 아래 §8의 사용자 승인 V6 명세 저장 확장을 적용한다.
2026-09-16 S15P21A308-265 / BE-014는 §0.2 변환 규칙의 판과 §0.3 변환 실패 원본을 더한다.
2026-09-16 S15P21A308-235 / BE-005는 §2의 `accountCreatedDate`를 V20 `financial_account.opened_at`에 저장한다 (OI-029 종결).

## 0. 전역 규칙

| # | 규칙 | 근거 |
| --- | --- | --- |
| G1 | **원본에 없는 값은 만들지 않는다.** 컬럼이 NULL 허용이면 NULL, 화면 표기는 "미제공" | FR-DATA-006, BR-045 |
| G2 | 모든 금액은 **원 단위 정수(BIGINT)**. 부동소수 타입을 거치지 않는다 | FR-NORM-003, DDL 주석 |
| G3 | 모든 행은 `business_id` 를 갖는다. 조회는 항상 `business_id` 조건을 건다 | NFR |
| G4 | 계좌번호 원문을 저장하지 않는다. `account_number_masked` 만 저장한다 | NFR-006, DDL 주석 |
| G5 | 원본 응답 전문은 Object Storage(로컬 MinIO)에 두고 DB 에는 `payload_location` + `payload_hash` 만 남긴다 | INF-001 스코프 |
| G6 | 시각은 전부 `TIMESTAMPTZ`, `Asia/Seoul` 기준 | DDL 헤더 주석 |
| G7 | CASH(`financial_account`)와 DEBT(`loan_account`)를 상계하지 않는다. 적재 테이블부터 분리한다 | FR-DATA-020 |

### 0.1 개념명 ↔ 실제 컬럼

요구사항 9장의 개념명과 DDL 이 다른 지점은 **DDL 을 따른다**.

| 요구사항 개념명 | 실제 컬럼 |
| --- | --- |
| `status` (현금흐름 상태) | `cash_flow_event.flow_status` — 값은 `OBSERVED`/`EXPECTED`/`PLANNED`/`SCENARIO` 로 동일 |
| `confidence` | `cash_flow_event.classification_confidence` `DECIMAL(5,4)` |
| `sourceId` | **컬럼 없음.** 내부 참조는 `cash_flow_event.source_record_id` (FK), 원문 식별자는 `source_record.external_record_id` |

### 0.2 변환 규칙의 판 (BE-014 · FR-NORM-001)

변환기를 지나간 이벤트는 **어느 변환기가 어느 판으로 만들었는지**를 자기 안에 가진다.
이 문서의 §3.2 · §7.1 · §8.1 각 절이 한 변환기의 매핑 정본이고, 그 절을 고치면 판을 올린다.

| 저장 위치 | `cash_flow_event.event_metadata` JSONB |
| --- | --- |
| `normalizerId` | 변환기 식별자. 아래 표의 값만 쓴다 |
| `mappingVersion` | 그 매핑의 판. 1 부터 시작하는 정수 |

키 이름 둘은 **이 표가 정본**이다. JSONB 는 오타를 DB 가 막지 않으므로
`NormalizationRuleTest` 가 상수와 이 문서의 값을 함께 고정한다.

| `normalizerId` | 매핑 정본 | 현재 판 | 만드는 이벤트 |
| --- | --- | --- | --- |
| `BANK_TRANSACTION` | §3.2 | 2 | `event_type = BANK_TRANSACTION` |
| `POS_SALE` | §7.1 | 2 | `event_type = POS_SALE` |
| `SETTLEMENT_EXPECTATION` | §8.1 | 1 | `event_type = SETTLEMENT` |
| `SOURCE_SETTLEMENT` | §8.2 | 1 | `event_type = SETTLEMENT`, 원본 문서 정산 |

**판을 올리는 조건.** 같은 원본에서 다른 이벤트 값이 나오게 되는 변경이면 올린다 —
금액·방향·상태·시각·분류의 산출 규칙이 그것이다. 설명 문구를 다듬거나 주석을 고치는 것은
올리지 않는다. 올릴 때 기존 행을 backfill 하지 않는다 — 그 행들은 실제로 옛 판으로
만들어졌기 때문이다. 그것을 구분할 수 있게 하는 것이 이 값의 목적이다.

**컬럼이 아니라 JSONB 키인 이유.** 지금 이 값을 조건으로 걸어 행을 찾는 요구가 없다.
§7.1 의 `derivedOccurredAt` · §8.1 의 `assumptionVersion` 이 이미 같은 자리에 변환 과정의
사실을 남기고 있다. **"판 1 로 만든 행을 다시 변환한다" 는 요구가 실제로 생기면**
그때 `cash_flow_event` 의 정규 컬럼으로 옮긴다. 옮길 때 기존 행은 JSONB 에서 읽어 채울 수
있으므로 지금 둘 중 하나를 고를 때 되돌릴 수 없는 것은 없다.

### 0.3 변환 실패 원본 (BE-014)

변환기가 원본을 거부하면 `source_record.record_status = 'FAILED'` 로 전이한다.
거부하는 경우는 §7.1 의 "순매출이 음수인 날" 같은 것이다.

**`FAILED` 는 재시도를 멈추지 않는다.** 미변환 원본을 찾는 기준은 `record_status` 가
아니라 `cash_flow_event` 부재다 (OI-052). 스윕은 `FAILED` 행도 계속 집어가고, 다음에
성공하면 `NORMALIZED` 로 올라간다. 이 값은 “지금까지 변환되지 않았고 그 이유가 거부였다”
를 말할 뿐이다.

사유는 지금 **로그에만** 남는다. `source_record` 에 사유 컬럼을 두는 것은 사유 형식을
계약으로 만드는 일이라 미뤄둔다.

## 1. 공통 계층 — `source_record`

모든 제공자의 원본 1건은 먼저 `source_record` 1행이 된다. 정규화 결과는 그 다음이다.
`cash_flow_event` 를 `source_record` 없이 만들지 않는다 (사용자 직접 입력 제외).

| 컬럼 | 채우는 값 | 비고 |
| --- | --- | --- |
| `data_source_id` | 연결(DataSource) FK | |
| `business_id` | 격리 키 | G3 |
| `external_record_id` | 제공자의 불변 원문 식별자. **아래 1.1 규칙** | `UNIQUE(data_source_id, external_record_id)` |
| `source_fingerprint` | 원본 값들로 만든 결정적 해시. `external_record_id` 가 없을 때의 중복 방어선 | 아래 1.2 |
| `record_type` | `BANK_TRANSACTION` / `POS_SALE` / `CARD_SETTLEMENT` / `DELIVERY_SETTLEMENT` / `LOAN` / `USER_INPUT` | DDL 주석 |
| `occurred_at` | 원본의 거래·매출 발생 시각 | 없으면 NULL (G1) |
| `received_at` | 우리가 수집한 시각 | NOT NULL |
| `payload_location` | Object Storage 키 | G5 |
| `payload_hash` | 원본 payload 의 SHA-256 | G5 |
| `record_status` | 최초 `RECEIVED`, 정규화 성공 시 `NORMALIZED` | DDL 주석 |
| `financial_account_id` | 계좌 거래일 때 | |
| `import_file_id` | 파일 유래일 때 | |
| `store_id` | 매장 귀속이면 채우고 사업자 공용이면 NULL | |

### 1.1 `external_record_id` — providerTransactionId 를 쓸 수 있는가

DB 의 중복 방어선은 `UNIQUE(data_source_id, external_record_id)` 다.
그런데 하나의 DataSource 아래 **계좌가 여러 개** 붙을 수 있다
(`UNIQUE(data_source_id, external_account_id)` 가 계좌를 여러 행 허용한다).

따라서 SSAFY 의 `transactionUniqueNo` 를 그대로 넣어도 되는지는
**채번 범위가 전역인지 계좌 단위인지**에 달려 있다.

| 채번 범위 | `external_record_id` 구성 | 상태 |
| --- | --- | --- |
| 전역(모든 계좌 통틀어 유일) | `transactionUniqueNo` 그대로 | **SSAFY 는 전역으로 확인됨** (2026-09-09 호출) |
| 계좌 단위 | `{accountToken}:{transactionUniqueNo}` — 계좌를 원문 대신 결정적 토큰으로 | **우리가 채택하는 구성** |

`accountToken` 은 계좌번호 원문이 아니다 (G4). `financial_account.external_account_id` 에
저장하는 것과 같은 결정적 토큰을 쓴다.

> **전역으로 확인됐지만 계좌 토큰을 계속 붙인다.** 2026-09-09 PoC 에서 두 계좌에 교차로
> 거래를 만든 결과 번호 구간이 맞물리면서도 교집합이 0건이었다
> (`capability-matrix.md` §2.5 의 3.2). 그래도 구성을 `transactionUniqueNo` 단독으로
> 바꾸지 않는다 — **전역 채번은 SSAFY 교육용 샌드박스의 특성이지 제공자 일반의 성질이
> 아니다.** 계좌 단위로 채번하는 제공자가 붙는 순간 다른 계좌의 거래가 서로를 덮는다.
> 전역인데 계좌를 붙이면 유일성이 더 강해질 뿐 손해가 없고, 반대는 데이터가 사라진다.
> 손해가 비대칭이므로 확인 결과를 근거로 제약을 느슨하게 만들지 않는다.
>
> 같은 이유로 **`source_record` 의 유니크 제약은 `(data_source_id, external_record_id)`
> 복합키를 유지한다.** `external_record_id` 단독 유니크로 바꾸지 않는다.

### 1.2 `source_fingerprint`

`external_record_id` 가 있으면 그것이 1차 키다. `source_fingerprint` 는 보조 방어선이며,
파일 Import 처럼 제공자 식별자가 아예 없는 경우에는 **유일한** 방어선이다.

```
source_fingerprint = SHA-256(
    provider | dataSourceId | recordType |
    occurredAt(ISO-8601) | amount | direction | counterpartyRaw | externalRecordIdOrEmpty
)
```

- 재실행해도 같은 값이 나와야 하므로 입력에 수집 시각·랜덤·순번을 넣지 않는다.
- 파일 Import 는 여기에 `importFileId` 를 넣지 **않는다**. 넣으면 같은 내용을 다른 파일로
  다시 올렸을 때 중복이 통과한다 (FR-DATA-011 "동일 파일·동일 원본 거래").
  같은 파일 재업로드는 `UNIQUE(business_id, file_hash)` 가 따로 막는다.

> DDL 실제 제약은 `import_file_file_uq UNIQUE (business_id, file_hash)` 다
> (2026-09-09 재생성된 V1 기준. 이전 이름은 `uq_import_file_hash` 였다).
> 같은 파일을 다른 DataSource 로 올려도 막힌다. **컬럼 주석과 제약이 어긋나던 문제는
> 새 V1 에서 해소됐다** — 주석도 `UNIQUE(business_id, file_hash)` 로 같아졌다 (OI-012 종료).

## 2. SSAFY 금융망 → 계좌 (CASH)

`provider = SSAFY_FINANCE` · `source_type = BANK_ACCOUNT`
원본: `inquireDemandDepositAccountList` (§2.4.4)

`accountTypeCode = 1`(수시입출금) 만 `financial_account` 로 간다 (G7).

| 원본 필드 | → 컬럼 | 변환 |
| --- | --- | --- |
| `accountNo` | `financial_account.external_account_id` | 원문 저장 금지. 결정적 토큰으로 치환 (G4) |
| `accountNo` | `financial_account.account_number_masked` | 앞 4 + `*` + 뒤 4 (아래 6장) |
| `bankCode` | `financial_account.bank_code` | 그대로 |
| `bankName` | `financial_account.bank_name` | 그대로 |
| `accountTypeCode` | `financial_account.account_type` | `1` → `CHECKING`. `2`/`3` 은 MVP 미수집 (OI-009) |
| `accountBalance` | `financial_account.current_balance` | 응답이 문자열로 와도 정수 파싱 (G2) |
| `lastTransactionDate` | `financial_account.last_synced_at` 아님 | **매핑하지 않는다.** `last_synced_at` 은 우리가 성공적으로 수집한 시각이지 제공자의 최종거래일이 아니다. 최종거래일은 `data_source.collection_end_at` 산정에만 쓴다 |
| `accountCreatedDate` | `financial_account.opened_at` | 계좌 개설일. **2026-09-16 BE-005(V20)부터 저장한다** — 그 전에는 컬럼이 없어 버렸다 (OI-029). `data_source.collection_start_at` 하한 계산(아래 4장)과 `ds.md` `collectionGaps[NO_SOURCE_DATA]` 판정에 쓴다. V20 이전에 만들어진 행은 NULL 이고 backfill 하지 않는다 — 다음 수집이 NULL 인 행에만 채운다 |
| `accountName` | `financial_account.account_alias` 아님 | **매핑하지 않는다.** `account_alias` 는 사용자가 붙이는 별칭이다 (DDL 주석). 제공자 상품명을 넣으면 사용자 입력과 구분이 사라진다 |
| `currency` | 컬럼 없음 | KRW 가 아니면 수집 대상에서 제외하고 사유를 기록 |
| `userName` | 컬럼 없음 | 예금주명. 저장하지 않는다 (수집 목적 밖) |
| `dailyTransferLimit` / `oneTimeTransferLimit` / `accountExpiryDate` / `accountTypeName` | 컬럼 없음 | 저장하지 않는다 |

## 3. SSAFY 금융망 → 거래 (CASH FLOW)

원본: `inquireTransactionHistoryList` (§2.4.12) — `REC.list[]`

### 3.1 → `source_record`

| 원본 필드 | → 컬럼 |
| --- | --- |
| `transactionUniqueNo` | `external_record_id` (1.1 규칙 적용) |
| `transactionDate` + `transactionTime` | `occurred_at` — `YYYYMMDD` + `HHMMSS` 를 `Asia/Seoul` 로 결합 |
| — | `record_type = BANK_TRANSACTION` |
| — | `financial_account_id` = 조회한 계좌 |

### 3.2 → `cash_flow_event`

| 원본 필드 | → 컬럼 | 변환 |
| --- | --- | --- |
| `transactionType` | `direction` | `1`(입금) → `IN`, `2`(출금) → `OUT`. **`transactionTypeName` 문자열로 판정하지 않는다** (`입금`/`출금`/`입금(이체)`/`출금(이체)` 4종이라 파싱이 깨지기 쉽다) |
| `transactionBalance` | `amount` | 절대값 정수. 부호는 `direction` 이 가진다 |
| `transactionSummary` | `description` | 255자 절단 |
| `transactionSummary` | `counterparty_name` | 상대방을 추출할 수 있을 때만. 못 하면 NULL (G1) |
| — | `counterparty_name_normalized` | OI-053 v1 공용 유틸: 원본 거래처명에 NFKC → Unicode 공백 축약 → 앞뒤 공백 제거. null·공백뿐인 값·정규화 후 255자를 넘는 값은 NULL이며, 임의 절단으로 다른 거래처를 합치지 않는다. 대소문자·문장부호 제거 및 적요 추측 없음. 신규 BANK_TRANSACTION 매핑 판 2, 기존 행 백필 없음 |
| `transactionAccountNo` | `event_metadata.counterpartyAccountMasked` | 원문 저장 금지 (G4). 빈 문자열이면 키를 넣지 않는다 |
| `transactionAfterBalance` | `event_metadata.balanceAfter` | 잔액 정합성 대사용 (PoC 5번). 정규 컬럼이 없다 |
| `transactionMemo` | `event_metadata.memo` | 비어 있으면 키 없음 |
| — | `event_type = BANK_TRANSACTION` | DDL 주석 허용값. TX-01 응답 어휘와 다르다 — 변환은 조회 API 가 한다 ([tx.md 저장 계약 §3](../api-spec/endpoints/tx.md)) |
| — | `flow_status = OBSERVED` | 이미 발생한 거래다 |
| — | `source_type = BANK` | DDL 주석 허용값 |
| — | `occurred_at` | `source_record.occurred_at` 과 같은 값 |
| — | `expected_at = NULL` | 예정이 아니다 |
| — | `affects_cash_balance = true` | 계좌 실입출금이다 |
| — | `is_excluded = false` | 사용자가 지정하기 전까지 |
| — | `classification_source` | `UNCLASSIFIED`. 변환은 분류하지 않는다 — 분류는 `pattern/` 의 규칙과 BE-012 의 사용자 확정이 맡는다 |
| — | `classification_confidence = NULL` | 분류하지 않았으므로 신뢰도도 없다 (G1) |
| — | `user_confirmed = false`, `review_status` 기본값 | |

**내부 이체 주의** — `transactionTypeName` 이 `입금(이체)`/`출금(이체)` 인 건은 사업자 본인의
다른 계좌 간 이동일 수 있다. 이것을 `INTERNAL_TRANSFER` 로 판정하려면 양쪽 계좌를 모두
연결해야 알 수 있다. 이번 스코프에서는 판정하지 않고 `BANK_TRANSACTION` 으로 둔다.
FR-DATA-019(합산 시 중복 계상) 에 영향을 주므로 BE-018 착수 전에 정한다 (OI-013).

## 4. 수집 기간 — `data_source` (FR-DATA-002)

> **부분 수집도 표시 대상이다.** 제공자가 선언한 건수보다 적게 왔을 때
> `TransactionSlice` 는 불완전(partial)으로 온다. 그 목록은 기본 접근자
> `transactions()` 로는 꺼낼 수 없고 `transactionsAllowingPartial()` 을 명시적으로
> 불러야 한다 — 그 경로가 곧 "부족 기간·신뢰 수준을 표시하겠다" 는 선언이다.
> 기간 길이 참고값은 `CollectionWindow` 의 `coveredMonths()` / `shortfallMonths(36)` 이다. 이것만으로 중간 누락이나 무거래 기간의 수집 성공을 판정하지 않는다.
> 저장할 때는 `sync_job` 을 PARTIAL 로 남기고 수집 완료 지점을 전진시키지 않는다
> (open-issues OI-024). 부족 기간을 0으로 만들려고 없는 기간을 추정 생성하지 않는다 (BR-045).


FR-DATA-002 는 "제공자가 지원하는 **실제 수집 기간·거래 건수·부족 기간과 분석 신뢰 수준**"을
표시하라고 요구한다. 우리가 요청한 구간이 아니라 **실제로 받은 구간**을 저장해야 한다.

| 컬럼 | 채우는 값 |
| --- | --- |
| `collection_start_at` | 실제 반환된 거래 중 가장 이른 `occurred_at`. 거래가 0건이면 `max(요청 startDate, accountCreatedDate)` |
| `collection_end_at` | 실제 반환된 거래 중 가장 늦은 `occurred_at` |
| `last_success_at` | 수집이 성공한 시각 |
| `last_error_code` / `last_error_message` | 제공자 에러코드(`H1xxx`/`A1xxx`)와 메시지. **`apiKey`·`userKey`·계좌번호가 섞이지 않도록 정제 후 저장** |
| `is_mock` | `ADAPTER_*=mock` 으로 수집했으면 `true`. 시연 데이터를 실데이터로 오인하지 않게 하는 값이다 |

최대 36개월 요청 구간과 제공자가 확인한 조회 가능 범위·분할 요청 성공/실패 구간을 대조해 부족 기간을 표시한다. 처음·마지막 거래 날짜의 차이만으로 중간의 모든 기간이 확보됐다고 판단하지 않는다. 거래 0건인 정상 조회와 수집 실패를 구분한다. 확인하지 못한 구간을 임의로 0원 거래로 채우지 않는다(BR-045). [수집 기준](../api-spec/connection-flow-review.md#1-수집과-표시-범위)을 따른다.

**소급 거래를 만들 수단이 제공자에 없다** (capability-matrix 2.4) — 즉 SSAFY 계정으로는
"12개월치 실거래" 가 구조적으로 만들어지지 않는다. 시연용 12개월은 Mock/Seed 경로가
담당하고(FR-DATA-021, FR-DATA-022), `is_mock = true` 로 구분한다.

## 5. SSAFY 금융망 → 대출·마이너스통장 (DEBT)

`source_type = LOAN` · 적재 테이블 `loan_account` (G7 — `financial_account` 와 섞지 않는다)

### 5.1 대출 (§2.7.8, §2.7.9)

| 원본 필드 | → 컬럼 | 변환 |
| --- | --- | --- |
| `accountNo` (대출) | `loan_account.external_loan_id` | 결정적 토큰. `UNIQUE(data_source_id, external_loan_id)` |
| `accountName` | `loan_account.product_name` | |
| `loanBalance` | `loan_account.outstanding_balance` | Long → BIGINT |
| `remainingLoanBalance` | `loan_account.outstanding_balance` (§2.7.9 조회 시) | **Double 로 온다.** 아래 5.3 변환 규칙 |
| `interestRate` | `loan_account.interest_rate` `DECIMAL(10,6)` | Double → BigDecimal. `new BigDecimal(String.valueOf(v))` 로 문자열 경유 (`BigDecimal.valueOf(double)` 의 이진 오차 회피) |
| `maturityDate` | `loan_account.maturity_at` | `YYYYMMDD` → `Asia/Seoul` 자정 |
| `withdrawalAccountNo` | `event_metadata` / 미저장 | 컬럼 없음. 원문 저장 금지 (G4) |
| `loanDate` / `loanPeriod` | 컬럼 없음 | `remaining_months` 산출에만 사용 |
| `status`(개설/상환중/연체) | 컬럼 없음 | `data_source.connection_status` 가 아니다. 연체 여부는 `event_metadata` 로도 안 되므로 미저장 (OI-014) |
| `repaymentRecords[].paymentBalance` | `loan_account.repayment_amount` | 최근 회차 금액 |
| `repaymentRecords[].repaymentAttemptDate` | `loan_account.repayment_day` | 일(day) 성분만 |
| — | `loan_account.next_repayment_at` | 상환일 규칙(개설일 다음날부터 매일 08:30 자동상환, §2.7.9)으로 산출 |
| — | `loan_account.rate_type` / `repayment_type` / `prepayment_fee_rate` | 제공자가 주지 않는다 → NULL (G1) |

### 5.2 마이너스통장 (§2.17.6, §2.17.7)

마이너스통장은 **DEBT** 다. 잔액이 있는 현금 계좌처럼 보이지만 한도 대출이다.

| 원본 필드 | → 컬럼 |
| --- | --- |
| `loanAccountNo` | `loan_account.external_loan_id` (토큰화) |
| `productName` | `loan_account.product_name` |
| `usedAmount` | `loan_account.outstanding_balance` — **`creditLimit` 이 아니라 사용액이 부채다** |
| `interestRate` | `loan_account.interest_rate` |
| `maturityDate` | `loan_account.maturity_at` |
| `interestPaymentDay` | `loan_account.repayment_day` |
| `nextInterestDate` | `loan_account.next_repayment_at` |
| `repaymentType` | `loan_account.repayment_type` |
| `creditLimit` / `availableAmount` / `accruedInterest` / `overdueDays` / `linkedAccountNo` | 컬럼 없음 → 미저장 (OI-014) |

§2.17 응답은 금액이 전부 **String** 이다. `usedAmount` 등은 문자열 → 정수 파싱한다.

### 5.3 `remainingLoanBalance`(Double) → BIGINT 변환 규칙

```
long toWon(double v) {
    BigDecimal d = new BigDecimal(String.valueOf(v));      // 이진 오차 방지
    if (d.stripTrailingZeros().scale() > 0) {              // 소수부가 실제로 존재
        log.warn("소수부가 있는 금액 수신: scale={}", d.scale());   // 값 자체는 로그에 남기지 않는다
    }
    return d.setScale(0, RoundingMode.HALF_UP).longValueExact();
}
```

- **`HALF_UP` 반올림**이다. 버림·올림이 아니다 — §2.7.9 의 이자 산출식이 "반올림하여 이자 계산"
  이라고 명시하므로 제공자와 같은 규칙을 쓴다.
- 소수부가 실제로 있으면 경고를 남긴다. 조용히 잃지 않는다.
- `longValueExact()` 로 오버플로를 예외로 만든다.
- **이 변환은 이 한 지점에서만 한다.** Double 이 도메인 안쪽으로 흘러들어가지 않게
  Adapter 경계에서 즉시 `long` 으로 바꾼다 (G2).

## 6. 마스킹 규칙

| 대상 | 규칙 | 적용 지점 |
| --- | --- | --- |
| 계좌번호 | 앞 4자리 + `*`×(길이−8) + 뒤 4자리. 8자 이하면 전부 `*` | 저장(`account_number_masked`) · 로그 · 덤프 |
| `apiKey` / `userKey` | **전부 `*`.** 앞뒤 일부도 남기지 않는다 | 로그 · 덤프 · 에러 메시지 |
| 사업자등록번호 | `123-**-67890` | 저장 · 표시 |
| 연락처 | `010-****-5678` | 저장 · 표시 |
| CI / Token | 저장하지 않는다 | — |

계좌번호는 뒤 4자리를 남긴다 — 사용자가 어느 계좌인지 화면에서 구분해야 하기 때문이다
(FR-DATA-001 "마스킹 계좌번호"를 표시하라고 요구한다). 반대로 키는 식별 필요가 없으므로
남기지 않는다. 이 차이를 `MaskingRules` 한 곳에 두고 grep 검증 테스트로 고정한다.

## 7. POS → `pos_daily_sales`

### 2026-09-15 · S15P21A308-241 / BE-010 공통 Import 연결

공개 `POS_STANDARD/POS_STANDARD`는 `file_type=POS_SALES`, `provider=POS_STANDARD_FILE`,
`source_type=POS`로 매핑한다. 원본을 S3에 저장하고 1시간 검증·Job/Outbox·Batch로 처리한다.
새 DDL 없이 기존 BE-007 계보/지문과 V6 검증/결과 컬럼을 사용한다. 파일 저장 소스는
DISCONNECTED이며 외부 POS 연결 완료로 바꾸지 않는다. 공개 파일은 매장코드를 비우고
권한 확인된 선택 매장을 사용한다. 기존 내부 verifiedStoreCode 계약은 유지한다.

소스 간 같은 매장·영업일·결제수단의 동일 집계는 제외, 상충 값은 오류다. 기존 source_record의
최초 원본 참조를 유지한다. Batch에서 잠금 아래 재확인하고 SKIP/ABORT 선택을 적용한다.
일별 매출 저장 결과와 CSV 기간을 반환하지만 현금흐름은 `createdEvents=0/NOT_APPLIED`다.
기존 중복 데이터 정리·향후 실시간 POS/Twin 대사는 별도다.
[구현 Spec](../specs/2026-09-15-import-validation-be010.md).

### 2026-09-14 · BE-007 표준 파일 저장 구현

S15P21A308-236의 [Spec](../specs/2026-09-14-pos-standard-import-be007.md)은 등록된
`POS_SALES` 파일에 대한 내부 저장 단계다. 호출자는 실제 원본을 Object Storage에 보존하고
같은 사업장·단일 매장의 import_file을 `IMPORTING`으로 준비한다. 이 단계는 업로드 API나
Toss 연결 확인을 대신하지 않으며 source/Import/Sync 상태와 Twin을 갱신하지 않는다.

- 원본 bytes의 SHA-256은 `import_file.file_hash`와 같아야 한다.
- `source_record.import_file_id`와 `payload_location`은 최초 반영 파일과 그 Object Storage 키다.
  `payload_hash`는 원본 데이터 행 문자열(줄바꿈 제외 UTF-8)의 SHA-256이며 파일에서 해당 행을
  찾아 검증할 수 있다. 임의 줄 번호를 Object Storage 키에 붙이지 않는다.
- 집계 행은 발생 시각을 제공하지 않으므로 `occurred_at=NULL`, 상품 내역은 `item_sales=NULL`이다.
- POS 집계의 `source_fingerprint`는 `POS_SALE|dataSourceId|storeId|salesDate|paymentMethod|gross|cancel|refund|net|orderCount|businessDay`
  문자열의 SHA-256이다. 일반 거래의 금액/상대방 지문과 달리 집계의 업무 키·값을 모두 포함하고,
  파일 ID·파일명·행 순서·수집 시각은 포함하지 않는다.
- 같은 일별 키/값은 최초 원본 참조를 유지한다. 값이 다르면 파일 전체 반영을 롤백하고 재확인을
  요구한다. 여러 DataSource 사이의 대사와 정정 반영 정책은 BE-010/정규화 범위로 유지한다.
- 선택 열의 기본값과 순매출 계산은 확정된 표준 파일 §3.2만 따른다. 외부 POS 원본의 미제공을
  0이나 영업일로 보정하는 규칙이 아니다. parser의 legacy provider=MOCK도 소스 판정에 쓰지 않는다.

### 제공자 연결 매핑

표준 파일 스키마와 열 매핑은 [capability-matrix.md §3.2](./capability-matrix.md) 에 있다.
Toss Place API 경로(`ASSUMED`)의 매핑은 아래와 같다. 실제 호출로 확인하기 전까지
구현하지 않는다 (OI-001).

| Toss Place 필드 | → 컬럼 | 비고 |
| --- | --- | --- |
| `Order.id` | `source_record.external_record_id` | 주문 단위 원본 |
| `Payment.approvedAt` (일자 부분) | `pos_daily_sales.sales_date` | 일자 집계 후 적재 |
| `Payment.paymentMethod` | `pos_daily_sales.payment_method` | `CARD_NFC`/`CASH` → 우리 코드로 사상. 대응표는 실호출 확인 후 (OI-011) |
| `Payment.amount` 합 (state=APPROVED) | `gross_sales_amount` | |
| `Payment.amount` 합 (state=CANCELLED) | `cancel_amount` | 취소·환불 구분 가능 여부 미확인 (OI-011) |
| — | `refund_amount` | 구분 불가하면 `0` 으로 두고 `cancel_amount` 에 합산하되 그 사실을 표시 (G1) |
| 주문 건수 | `order_count` | |
| `merchantId` | `data_source.external_merchant_id` | `data_source_pos_identity_uq UNIQUE (store_id, provider, is_mock, external_merchant_id) WHERE source_type = 'POS'` — 부분 유니크 인덱스다. **`is_mock` 이 키에 있어 같은 가맹점의 mock 과 real 이 공존할 수 있다** |

`pos_daily_sales.net_sales_amount = gross - cancel - refund` 로 계산한다.
`day_of_week` 는 `sales_date` 의 결정적 파생값이라 생성 허용 (G1 예외).

**POS 매출은 현금 유입이 아니다** (BR-001, `settlement/README.md`). `pos_daily_sales` 를
`cash_flow_event` 로 바로 옮기지 않는다. 현금이 되는 것은 정산 입금이다.

### 7.1 POS 집계 → `cash_flow_event` (BE-013)

`pos_daily_sales` 1행이 `cash_flow_event` 1행이 된다. 원본은 `source_record`(`POS_SALE`)이고
세 테이블이 `source_record_id` 로 1:1로 묶인다.

**Import 트랜잭션 안에서 만들지 않는다.** BE-010 의 Import 결과가
`createdEvents=0 / NOT_APPLIED` 로 규정돼 있고, 이미 쌓인 원본은 파일을 다시 올려도
중복으로 거부돼 변환될 기회가 없다. 그래서 미변환 원본을 찾는 별도 스윕이 만든다.
판별 기준은 `record_status` 가 아니라 **`cash_flow_event` 부재**다 (open-issues OI-052).

| `pos_daily_sales` | → 컬럼 | 변환 |
| --- | --- | --- |
| `net_sales_amount` | `amount` | **순매출 하나만 이벤트가 된다.** `gross - cancel - refund = net` 이 적재 시점에 검증되고, 셋을 각각 이벤트로 내면 원본 1건이 이벤트 3건이 되어 멱등 유니크와 부딪힌다 (OI-054) |
| `sales_date` | `occurred_at` | **KST 자정으로 파생한다.** 집계 행은 발생 시각을 주지 않는다(§7). 비우면 완료 기준(날짜 존재)을 못 지키므로 만들되, `event_metadata.derivedOccurredAt = true` 로 파생값임을 남긴다 |
| `payment_method` | `description` | `POS 매출 {결제수단}`. 집계에는 적요가 없어 우리가 만든다 |
| `gross_sales_amount` · `cancel_amount` · `refund_amount` · `order_count` · `is_business_day` · `sales_date` · `payment_method` | `event_metadata` | `amount` 가 순매출 하나라 나머지가 컬럼에서 사라진다. 정산 대사와 객단가 분석이 쓰므로 보존한다 |
| — | `event_type = POS_SALE` | DDL 주석 허용값 |
| — | `direction = IN` | 매출 발생 |
| — | `flow_status = OBSERVED` | 이미 일어난 사건이다. 예정도 계획도 아니다 |
| — | `affects_cash_balance = false` | **BR-001** — 매출 발생 정보이며 계좌 현금 유입이 아니다. 현금이 되는 것은 정산 입금이고 그것은 계좌 거래로 따로 들어온다 |
| — | `expected_at = NULL` | 예정이 아니다 |
| — | `store_id` | `source_record.store_id`. POS 원본은 매장이 확정돼 있다 |
| — | `category = SALES` · `classification_source = RULE` · `classification_confidence = 1` | 2026-09-21 / 320 승인: 신규 POS 출처 분류. user_confirmed=false, NEEDS_REVIEW 유지. insert-only로 기존 사용자 변경 보존 |
| — | `counterparty_name`, `counterparty_name_normalized` | 둘 다 NULL. POS 집계에 상대방 개념이 없으므로 계좌용 정규화 규칙을 적용하지 않는다 |

`flow_status = OBSERVED` 와 `affects_cash_balance = false` 가 같이 붙는 것이 요점이다.
"일어났는가" 와 "현금인가" 는 다른 축이고, 섞으면 POS 매출을 둘 데가 없어진다.

**순매출이 음수인 날은 변환하지 않는다.** 환불이 매출보다 큰 날이 실제로 있을 수 있는데
그건 방향이 다른 사건이라 지금 구조로 표현할 수 없다. 지어내지 않고 거부하고 로그에 남긴다.

### 7.2 배달·카드 정산은 아직 변환하지 않는다

배달 정산 원본(`DELIVERY_SETTLEMENT`)은 쌓이지만 `cash_flow_event` 를 만들지 않는다.
[BE-009 저장 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md)이
금지한다 — 예정일·금액 기준·중복 식별 근거가 모두 없다. 자세한 내용은 open-issues OI-055.

카드 정산(`CARD_SETTLEMENT`)은 원본을 만드는 코드 자체가 없다 (OI-002).

## 8. 정산 파일 → `settlement_expectation`

> **후속 저장 구현(2026-09-14, S15P21A308-240 / BE-009):** 날짜 없는 이미지 명세는
> `import_file → source_record → delivery_statement_row`로 보관한다. 새 명세 행의
> `amounts`에 다단 헤더별 정수를, `source_cells`에 원본 위치/값을 보존한다.
> 기간·입금 시점은 미확인으로 두고 `settlement_expectation`/`cash_flow_event`를 생성하지 않는다.
> [스키마·원자 저장·완료 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md).
> `import_file.file_hash`는 XLSX bytes SHA-256이고 `source_record.payload_hash`와
> `delivery_statement_row.source_row_hash`는 같은 원본 행의 셀 위치·타입·값 SHA-256이다.
> `payload_location`은 불변 원본 파일 위치이며 명세의 시트/행/셀로 해당 행을 다시 검증한다.
> 아래 표는 **정산 예정 반영 조건이 갖춰진 기존 경로**이며 이 명세 저장 경로의 필수 열 목록이 아니다.

> 2026-09-14 S15P21A308-240 / BE-009: 대표 배달사는 쿠팡이츠다. 아래는 기존 목적지
> 구조다. 사용자가 승인한 이미지 기준 XLSX 파서는 날짜 없는 금액 사실을 별도로 반환하며
> 아래 정산 예정/현금흐름으로 자동 변환하지 않는다. 입금일 없이도 파일을 읽는다. 비용 합계와 구성 성분,
> 산정 전후 금액·환급을 중복 합산하지 않으며 플랫폼의 출금 가능 시각을 은행 입금
> 시각으로 간주하지 않는다. [이미지 기준 매핑과 원본 추적](../specs/2026-09-14-coupang-settlement-import-be009.md).

`import_file.file_type = CARD_SETTLEMENT` / `DELIVERY_SETTLEMENT`

실제 다운로드 파일의 전체 헤더는 미검증이므로 (OI-002, OI-003) 아래에서 정하는 것은 **목적지 컬럼과
계산 규칙**이다. 헤더 문자열 → 아래 개념 항목의 대응만 Mapping Profile 로 나중에 채운다.

| 개념 항목 | → 컬럼 | 규칙 |
| --- | --- | --- |
| 총매출 / 주문금액 / 매출금액 | `gross_amount` | 양수 BIGINT |
| 수수료 · 공제액 (여러 열이면 **합계**) | `deduction_amount` | 양수 BIGINT. 성분 내역은 `cash_flow_event.event_metadata` 에 원본 열 이름 그대로 보존 |
| 실정산액 / 입금액 / 최종지급액 | `expected_net_amount` | 양수 BIGINT |
| 정산 예정일 / 입금일 | `expected_settlement_at` | `NOT NULL`. 기존 CSV 정산 예정 어댑터는 누락 시 변환 실패. BE-009의 금액 읽기에는 요구하지 않으며 정산 예정으로 옮기기 전에 별도 확인 |
| 매출일 | `sales_date` | 건별 파일일 때 |
| 정산 기간 | `sales_period_start` / `sales_period_end` | 기간 집계 파일일 때 |
| — | `payment_channel` | 카드 → `CARD`, 배달 → `DELIVERY` (DDL 주석 허용값) |
| — | `settlement_status` | 최초 `PENDING`. 실입금과 매칭되면 `MATCHED` (**BE-016** 범위 — 2026-09-15 정정. BE-012 는 거래 분류·규칙이고 대사가 아니다. `PENDING` 적재는 BE-015) |

검증 규칙

1. `gross_amount - deduction_amount == expected_net_amount` 를 확인한다.
   어긋나면 **파일 값을 보존한 채** FR-DATA-010 오류 행으로 되돌린다. 어느 쪽도 보정하지 않는다.
2. 셋 중 하나라도 없으면 오류 행이다. 두 값으로 나머지 하나를 계산해 채우지 않는다 (G1).
3. 금액 문자열의 천 단위 구분자·통화 기호·괄호 음수 표기는 파싱 단계에서 제거하되,
   소수점이 있으면 **오류**다 (G2 — 원 단위 정수).

### 8.1 `cash_flow_event` 와의 관계

`settlement_expectation.cash_flow_event_id` 는 **NOT NULL** 이다. 즉 정산 예정 1건마다
`cash_flow_event` 1행을 **먼저** 만들어야 한다. 순서를 뒤집으면 적재가 불가능하다.

| 컬럼 | 값 |
| --- | --- |
| `event_type` | `SETTLEMENT` |
| `direction` | `IN` |
| `amount` | `expected_net_amount` 와 같은 값 (실제로 들어올 현금) |
| `flow_status` | `EXPECTED` — 아직 입금되지 않았다 (BR-002) |
| `occurred_at` | `NULL` |
| `expected_at` | `expected_settlement_at` 과 같은 값 |
| `source_type` | `SETTLEMENT_FILE` |
| `affects_cash_balance` | `true` |
| `event_metadata` | 공제 성분 내역 + 원본 열 이름 |

#### 8.1.1 POS 파생 경로 — 정산 파일이 없을 때 (2026-09-15, S15P21A308-257 / BE-015)

위 표는 **정산 파일에서 오는 경로**다. BE-008 이 승인받은 방식(§9.1)은 파일 없이 POS 매출과
사용자 승인 가정으로 정산 예정을 계산하므로 정산 예정 전용 `source_record` 가 없다.
그 경로는 아래 두 칸만 다르고 나머지는 위 표와 같다.

| 컬럼 | 파일 경로 | POS 파생 경로 | 이유 |
| --- | --- | --- | --- |
| `source_type` | `SETTLEMENT_FILE` | `POS` | 읽은 파일이 없다. 출처가 POS 매출과 승인 가정이다 |
| `source_record_id` | 정산 파일 원본 | **POS 매출 원본** (`POS_SALE` 이벤트와 같은 행) | 예정 전용 원본이 없다 |
| `event_metadata` | 공제 성분 + 원본 열 이름 | `grossAmount`·`deductionAmount`·`assumptionVersion`·`dayBasis`·`derivedFromAssumption` | 읽은 열이 없다. 대신 어느 승인값으로 계산했는지를 남긴다 |

**원본 1건이 이벤트 2건이 된다.** 같은 POS `source_record` 가 `POS_SALE`(OBSERVED,
`affects_cash_balance=false`)과 `SETTLEMENT`(EXPECTED, `affects_cash_balance=true`) 둘을
갖는다. V9 의 `cash_flow_event_source_record_uq` 가 `(source_record_id)` 였으므로
V11 에서 `(source_record_id, event_type)` 으로 바꿨다 (OI-054 가 예고한 경우).

계산식은 `SettlementEstimator.project` 하나이며 내부 계약
[`api-spec/internal/settlement-assumptions.md`](../api-spec/internal/settlement-assumptions.md)
의 문장을 구현한다 — 순입금 = 매출 − HALF_UP(매출 × 공제율), 날짜 = 매출일 + 달력일 지연.

만들지 않는 경우를 함께 고정한다. 아래는 오류가 아니라 **근거가 없어 만들지 않는 것**이다.

| 상황 | 이유 |
| --- | --- |
| 승인된 가정이 없거나 `DEFERRED` | 승인 전 값은 계산에 쓰지 않는다 (§9.1) |
| 한 POS 소스에 승인된 가정이 둘 이상 | 어느 공제율을 쓸지 정할 근거가 없다. 아무거나 고르지 않는다 |
| 조회 후 승인 가정의 식별자·버전·상태·개수·값 또는 POS 원본 값이 변경됨 | 쓰기 트랜잭션에서 같은 POS 소스 잠금 아래 재검증하고 이번 후보는 건너뛴다. 다음 순회에서 다시 조회한다 |
| 카드 외 결제수단 | 현금 매출에는 정산 단계가 없다. 예정을 만들면 오지 않을 입금을 잔액에 더한다. 간편결제·배달의 `payment_channel` 대응표는 아직 없다 |
| 매출일이 과거·당일 | BE-008 내부 계약이 거부한다. 이미 발생한 매출의 정산 예정을 만들려면 그 계약을 먼저 바꿔야 한다 |

마지막 줄의 대가를 적어 둔다 — **이미 적재된 POS 매출은 전부 과거라 예정이 만들어지지 않는다.**
BE-015 완료 기준("POS·정산·계좌가 함께 있어도 입금이 한 번만 반영")을 실데이터로 확인하려면
계약 변경이 선행이다. 별도 안건으로 남긴다.

2026-09-16 MR !133 리뷰 보완: FIN-I09 결정과 예정 생성은 같은 사업장·매장·POS 소스 행을
먼저 잠그고 트랜잭션 종료까지 유지한다. 이후 원본/매출 소유와 선택한 은행 가정의
현재 상태를 다시 확인한다. DEFERRED가 먼저 커밋되면 이전 승인 조회 결과로 새 예정을
만들지 않는다. writer가 먼저 완료한 기존 예정의 취소·재계산이나 대사는 이 수정의 범위가 아니다.
[동시성 Spec](../specs/2026-09-16-settlement-expectation-approval-race-be015.md).

### 8.2 수집 문서와 일치하는 합성 정산 원본 (2026-09-23 승인)

요청 기간의 완전성과 제공 기간의 원본 근거는 별개다. INITIAL의 36개월 요청에 합성 제공자가
24개월을 반환하면 소스 상태는 PARTIAL이고 기존 수집 완료 지점은 유지된다. 알려진 제공
기간을 포함한 요청·실제 선택 계좌의 소유 증거·성공 슬라이스의 선언/수신 건수·원본과 정규화
행의 정확한 집합을 확인한 경우에만 해당 범위의 문서를 보관한다. 이후 비용·대사 판정도
매번 실제 행과 대조하며 PARTIAL 표시나 문서 하나만으로 모든 계좌의 완전성을 부여하지 않는다.

`SEED_DOCUMENTED_V1` 가져오기는 원본의 `sourceRecordId`를
`{datasetVersion}:SETTLEMENT:{sourceRecordId}`로 보존한다. 원본 파일은 기존 Object Storage에
저장하고 source_record에는 파일 ID·위치·해시를 연결한다. 채널별 record_type은
`CARD_SETTLEMENT` 또는 `DELIVERY_SETTLEMENT`다.

`DocumentedSettlementNormalizer`는 `CashFlowEventWriter`를 통해 `SETTLEMENT/EXPECTED/IN`,
`amount=expectedNetAmount`, `expected_at=expectedSettlementDate`의 서울 자정,
`source_type=SETTLEMENT_FILE`, `user_confirmed=false`, `category=UNKNOWN`을 저장한다.
metadata에는 SOURCE_DOCUMENTED/TEST_FIXTURE, 버전/manifestHash, 원본 참조·채널·KRW,
`normalizerId=SOURCE_SETTLEMENT`, `mappingVersion=1`을 보존한다.
정산 소유 repository가 총액·공제·순액·sales_period_start/end·예정일을 기록한다.
기존 대사 writer만 연결/상태/잔액 반영 여부를 바꾸며, 날짜가 늦은 정확한 입금도
기존 판정에 따른 DELAYED를 유지한다. 비용·매출 예상값, golden, 가짜 사용자 승인 입력은 없다.

## 9. 미매핑 원본 필드 (의도적으로 버리는 것)

"컬럼이 없어서 못 넣었다"와 "안 넣기로 했다"를 구분해 남긴다. 나중에 컬럼을 늘릴지
판단하는 근거가 된다.

| 제공자 | 필드 | 버리는 이유 |
| --- | --- | --- |
| SSAFY | `userName` (예금주명) | 수집 목적 밖. 개인정보를 늘리지 않는다 |
| SSAFY | `dailyTransferLimit`, `oneTimeTransferLimit` | 이체를 하지 않으므로 무의미 (FR-DATA-017) |
| SSAFY | `accountExpiryDate`, `accountTypeName` | 분석에 쓰지 않는다 |
| SSAFY | `withdrawalAccountNo` (대출 출금계좌) | 계좌번호 원문 (G4). 토큰화해 넣을 컬럼도 없다 |
| SSAFY | 대출 `status`(개설/상환중/연체) | 대응 컬럼 없음 → OI-014 |
| SSAFY | 마이너스통장 `creditLimit`/`availableAmount`/`accruedInterest`/`overdueDays` | 대응 컬럼 없음 → OI-014 |
| Toss Place | `taxAmount`/`supplyAmount`/`taxExemptAmount`/`tipAmount` | `pos_daily_sales` 에 세부 컬럼 없음. 필요해지면 `event_metadata` |

## 9.1 BE-008 카드 입금 가정 — 2026-09-14 승인 변경

S15P21A308-239 / FR-DATA-008은 필수 카드 정산 파일 확보 대신 POS 카드 매출과 확인된 은행 정산 입금의 패턴을 계산하고 사용자에게 확인한다. 위 파일 매핑은 실제 파일 필드 변환 규칙으로 유지한다. 누락된 원본 필드를 추정값으로 채우지 않는다.

- 입력: `pos_daily_sales.net_sales_amount`(취소·환불 제외), `cash_flow_event`의 사용자 확인된 `SETTLEMENT / BANK / OBSERVED / IN`와 그 `source_record`.
- 출력: 실효 공제율·달력일 지연·표본별 근거. 실제와 Mock/seed 버전을 분리하고 원본 은행 거래의 중복 파생 이벤트는 근거에서 배제한다.
- 저장: `settlement_assumption_revision.estimate_snapshot`에 결정 당시 원본 추정, `approved_rate/approved_lag_days`에 사용자 입력/승인값. 승인 전과 DEFERRED는 계산에 미사용.
- 미래 EXPECTED 계산만 제공한다. 실제 원장·대사 링크·Twin 버전은 이 변경에서 생성하지 않는다. [계약과 통합 의존성](../api-spec/internal/settlement-assumptions.md).

## 10. 다음 단계

- [ ] PoC 2번 결과로 1.1 표의 `external_record_id` 구성을 확정한다
- [ ] Toss Place 실호출 자격 확보 후 7장을 `ASSUMED` → `CONFIRMED` 로 올린다
- [ ] 정산 엑셀 샘플 확보 후 8장에 Mapping Profile(헤더 문자열 대응표)을 추가한다
