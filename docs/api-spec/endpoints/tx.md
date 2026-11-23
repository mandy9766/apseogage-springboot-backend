# 거래·분류 API

> ID 접두사: `TX` · 등록 11건 · 기준 버전: v1.5

거래 조회와 분류 규칙 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

> 2026-09-19 S15P21A308-247 사용자 승인 보완: TX-01의 정확한 근거 거래 조회와
> TX-02의 선택 거래 일회성 여부를 연결한다. [승인 Spec](../../specs/2026-09-19-recurring-transaction-actions-fe006.md).
> 기존 상태를 일괄 승격하지 않으며 구현·런타임 검증 결과는 별도 기록한다.

> **`TransactionCategory` 의 정본은 `financial.cash_flow_event.category` 컬럼 주석**(`V1__init_financial.sql`)이며 출처는 기획서 §21이다. `docs/ERD.sql` 도 같다.
>
> 14개 값 — `SALES` · `MATERIAL_COST` · `PAYROLL` · `FIXED_OPEX` · `VARIABLE_OPEX` · `FACILITY` · `FINANCE_COST` · `DEBT_PRINCIPAL` · `FINANCE_INCOME` · `TAX_ETC` · `INTERNAL_TRANSFER` · `OWNER_INJECTION` · `OWNER_WITHDRAWAL` · `UNKNOWN`
>
> **`RENT` 은 분류가 아니라 `event_type` 이다.** 축을 섞으면 항상 0인 필드가 생긴다.
>
> 2026-09-11 — 이 문서에 있던 `LABOR_COST` · `FACILITY_EQUIPMENT` · `OWNER_CONTRIBUTION` 을 위 이름으로 정정했다. Notion 이관 중의 드리프트였고, 머지된 `FIN-I02` 집계가 스키마 쪽 이름을 쓴다 (`FinancialContextReader.java:187` — *"인건비의 분류값은 `PAYROLL` 이다"*). 옛 이름으로 저장하면 그 집계가 해당 행을 조용히 0 으로 센다. 정정 시점에 `TX-01`~`TX-04` 는 모두 미구현이라 깨지는 클라이언트가 없다 (`S15P21A308-426`).
>
> 이 목록을 늘리려면 **컬럼 주석과 이 문서를 함께** 고친다. DB CHECK 는 두지 않는다 — 아직 착수되지 않은 `BE-013` 정규화를 미리 묶지 않기 위해서다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `TX-01` | 거래 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/transactions` | `READY` | 박상은 |
| `TX-02` | 거래 분류 변경·분석 제외 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}` | `READY` | 박상은 |
| `TX-03` | 분류 규칙 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/classification-rules` | `READY` | 박상은 |
| `TX-04` | 분류 규칙 되돌리기 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/classification-rules/{ruleId}` | `READY` | 박상은 |
| `TX-05` | 분류 적용 대상 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/classification-scope` | `READY` | 박상은 |
| `TX-06` | 예정 현금흐름 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/planned-cashflows` | `REVIEW` | 김민서 |
| `TX-07` | 예정 현금흐름 등록 | `POST` | `/businesses/{businessId}/stores/{storeId}/planned-cashflows` | `REVIEW` | 김민서 |
| `TX-08` | 예정 현금흐름 수정 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/planned-cashflows/{plannedId}` | `REVIEW` | 김민서 |
| `TX-09` | 예정 현금흐름 삭제 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/planned-cashflows/{plannedId}` | `REVIEW` | 김민서 |
| `TX-10` | 이벤트 감사 추적 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/audit` | `REVIEW` | 김민서 |
| `TX-11` | 일반 거래 분류 제안 | `POST` | `/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/classification-suggestion` | `READY (2026-09-21 사용자 승인 범위)` | 320 후속 |

## 저장 계약 — CashFlowEvent 생성 규칙

> 상태: `REVIEW` · 담당: 김민서 (BE-013) · 요구사항: FR-NORM-001, FR-NORM-002, FR-NORM-003, FR-NORM-009

TX-01~04 는 조회·수정 계약이다. 이 절은 **조회 대상이 어떻게 만들어지는가**를 정한다.

### 1. 누가 만드는가

`cash_flow_event` 는 소스별 입력 위치에 따라 수집 워커 또는 Financial Batch의 정규화 스윕이 만든다.

| 소스 | 만드는 곳 | 시점 | 상태 |
| --- | --- | --- | --- |
| 계좌 거래 | SYNC-01 수집 워커 | 적재와 같은 트랜잭션 | 구현됨 (BE-013) |
| POS 일별 매출 | 정규화 스윕 | Import 이후, 별도 주기 | 구현됨 (BE-013) |
| POS 정산 예정 | 정산 예정 스윕 | 가정 승인 이후, 별도 주기 | 구현됨 (BE-015). 같은 POS 원본의 두 번째 이벤트다 |
| 배달 정산 | — | — | **만들지 않는다.** [BE-009 저장 계약](../../specs/2026-09-14-delivery-statement-storage-contract-be009.md)이 금지한다 (OI-055) |
| 카드 정산 | — | — | 원본을 만드는 코드가 없다 (OI-002) |
| 사용자 예정 수입·지출 | `TX-07` (BE-011) | 등록 요청과 같은 트랜잭션 | 구현됨 (BE-011). 원본 없이 이벤트만 만든다 |
| 대출 | — | — | 부채는 `cash_flow_event` 가 아니라 `loan_account` 다 (BE-006 구현됨, FR-DATA-020) |

**시점이 소스마다 다른 이유는 변환 입력이 어디 있느냐다.**

계좌 거래는 금액·방향·적요가 제공자 응답에만 있고 `source_record` 컬럼에는 없다.
포트가 정규화 값만 내보내므로 그 자리에서 변환하지 않으면 다시 만들 수 없다.

POS 는 파싱 결과가 `pos_daily_sales` 에 영속돼 있어 언제든 다시 변환할 수 있다.
Import 트랜잭션 밖에 두는 이유는 셋이다 — 이미 쌓인 원본은 파일을 다시 올려도 중복으로
거부돼 변환될 기회가 없고, BE-010 의 Import 결과 계약(`createdEvents=0 / NOT_APPLIED`)이
유지되며, 백필과 신규를 같은 코드가 처리한다.

**변환 여부는 `record_status` 로 판별하지 않는다.** 파일 경로는 적재 시점에 이미
`NORMALIZED` 이고 그 값은 "자기 소스 테이블로 파싱했다" 는 뜻이다 (OI-052).
`cash_flow_event` 존재 여부가 정본이다.

### 2. 계좌 거래 → `cash_flow_event`

원본 필드 매핑은 [field-mapping §3.2](../../integration/field-mapping.md)가 정본이다.
여기에는 그 표에 없는 값만 적는다.

| 컬럼 | 값 | 근거 |
| --- | --- | --- |
| `event_type` | `BANK_TRANSACTION` | DDL 주석 허용값 |
| `flow_status` | `OBSERVED` | 이미 발생한 거래다 |
| `source_type` | `BANK` | DDL 주석 허용값 |
| `affects_cash_balance` | `true` | 계좌 실입출금이다 (BR-001, BR-003) |
| `classification_source` | `UNCLASSIFIED` | 이 단계는 분류하지 않는다 |
| `classification_confidence` | `null` | 분류하지 않았으므로 신뢰도도 없다 |
| `category` | `UNKNOWN` | 미분류 보존 (FR-NORM-009). 임의 기본값 |
| `review_status` | `NEEDS_REVIEW` | 미분류를 우선 노출한다 (FR-NORM-013). 임의 기본값 |
| `is_one_time` | `false` | 사용자가 확정하는 값이다 (FR-NORM-012). 임의 기본값 |
| `is_excluded` | `false` | 사용자가 지정하기 전까지 (FR-DATA-013) |
| `user_confirmed` | `false` | 사용자 확정 전 |
| `counterparty_name_normalized` | 원본 이름의 NFKC·공백 정규화 값, 없거나 정규화 후 255자 초과면 `null` | S15P21A308-450 신규 BANK_TRANSACTION mappingVersion=2. 기존 행 백필 없음 — 아래 5절 |
| `recurrence_rule` | `null` | 사용자 등록 예정 항목의 값이다 (FR-DATA-012) |
| `expected_at` | `null` | 예정이 아니다 |

`description` 과 `counterparty_name` 은 255자로 자른다.
금액은 원 단위 정수 절댓값이고 부호는 `direction` 이 가진다 (FR-NORM-003).
`flow_status` 가 `OBSERVED` 인데 발생 시각이 없는 원본은 변환하지 않는다 —
완료 기준이 날짜 존재를 요구한다 (FR-NORM-001).

### 2-1. POS 일별 매출 → `cash_flow_event`

원본 필드 매핑은 [field-mapping §7.1](../../integration/field-mapping.md)이 정본이다.

| 컬럼 | 값 | 근거 |
| --- | --- | --- |
| `event_type` | `POS_SALE` | DDL 주석 허용값 |
| `source_type` | `POS` | DDL 주석 허용값 |
| `direction` | `IN` | 매출 발생 |
| `amount` | `net_sales_amount` | 총매출·취소·환불을 각각 이벤트로 만들지 않는다. 임의 기본값 |
| `flow_status` | `OBSERVED` | 이미 일어난 사건이다 |
| `affects_cash_balance` | **`false`** | BR-001 — 매출 발생 정보이며 계좌 현금 유입이 아니다 |
| `occurred_at` | `sales_date` 의 KST 자정 | 집계 행은 발생 시각을 주지 않는다. 파생값이며 `event_metadata.derivedOccurredAt` 이 그 사실을 남긴다. 임의 기본값 |
| `category` · `classification_source` · `review_status` | `SALES` · `RULE` · `NEEDS_REVIEW` | 2026-09-21 / 320 승인: POS 출처 규칙. confidence=1, user_confirmed=false. 기존 이벤트 갱신 없음 |

`OBSERVED` 와 `affects_cash_balance = false` 가 같이 붙는다. "일어났는가" 와 "현금인가" 는
다른 축이고, 섞으면 POS 매출을 둘 데가 없어진다. 현금이 되는 것은 정산 입금이며
그것은 계좌 거래로 따로 들어온다 (BE-015).

### 3. 저장 어휘와 응답 어휘

2026-09-17 S15P21A308-450 사용자 승인으로 eventType/sourceType은 저장 코드를 그대로
내려준다. 화면에서 한글로 표시한다. classificationSource만 아래 대응표로 변환한다.

| 필드 | 저장 (DDL 주석) | 응답 (TX-01) |
| --- | --- | --- |
| `event_type` / `eventType` | `BANK_TRANSACTION` `POS_SALE` `SETTLEMENT` `PAYROLL` `RENT` `UTILITY` `MATERIAL` `LOAN_REPAYMENT` `TAX` `EQUIPMENT` `INTERNAL_TRANSFER` `OWNER_INJECTION` `OWNER_WITHDRAWAL` `USER_PLANNED` | 저장 코드와 동일 |
| `source_type` / `sourceType` | `BANK` `POS` `SETTLEMENT_FILE` `LOAN` `USER` `SCENARIO` | 저장 코드와 동일 |
| `classification_source` / `classificationSource` | `USER` `RULE` `AI` `UNCLASSIFIED` | `USER_INPUT` `MERCHANT_RULE` `AI_INTERPRETED` `FINANCIAL_DATA` `UNCLASSIFIED` |

**저장에 두 어휘가 섞여 있다** — TX-02 구현이 `USER_INPUT` 을 저장하고 변환은 `UNCLASSIFIED` 를 저장한다 (OI-049).
계좌 원본은 변환 직후 전부 미분류이므로, 응답값이 없으면 목록에 미분류 거래가 한 건만 있어도 응답을 만들 수 없다.

**결정 (2026-09-17)** — 응답 어휘에 `UNCLASSIFIED` 를 더한다. 임의로 다른 값에 끼워 맞추지 않는다 —
분류하지 않은 것을 분류했다고 말하는 셈이 된다. **TX-01 조회 변환 한 곳이 저장 어휘 두 갈래를 모두 읽는다**:
`USER` `USER_INPUT` → `USER_INPUT` · `RULE` `MERCHANT_RULE` → `MERCHANT_RULE` · `AI` `AI_INTERPRETED` → `AI_INTERPRETED` ·
`UNCLASSIFIED` → `UNCLASSIFIED`. 저장 어휘 자체의 통일과 `CHECK` 추가는 이 결정에 포함되지 않는다 (OI-049 후속).

`flow_status` 와 `category` 는 어휘가 같아 변환이 없다.

### 4. 재처리 멱등

같은 원본을 두 번 변환해도 `cash_flow_event` 가 늘지 않는다. 코드 규율이 아니라
DB 가 막는다.

```sql
CREATE UNIQUE INDEX cash_flow_event_source_record_uq
  ON financial.cash_flow_event (source_record_id, event_type)
  WHERE source_record_id IS NOT NULL;
```

원본 1건이 **종류별로** 이벤트 1건이다. 원본 없는 이벤트(사용자 등록 예정 항목, 시나리오)는
제외된다.

축에 `event_type` 이 들어간 것은 BE-015 부터다 (V11). POS 원본 하나가 매출과 정산 예정
두 이벤트를 갖는다 — `POS_SALE`(OBSERVED, 현금 아님)과 `SETTLEMENT`(EXPECTED, 현금).
정산 예정을 파일이 아니라 POS 매출 + 승인 가정으로 계산하므로 예정 전용 원본이 없다
([field-mapping §8.1.1](../../integration/field-mapping.md)). 계좌 거래는 여전히 1:1 이다.

공통 저장기는 **이벤트 INSERT 전에** 원본 식별자·사업장·원본 종류가 실제 `source_record`와
일치하는지 확인하고 해당 행을 같은 트랜잭션이 끝날 때까지 잠근다 (NFR-007).
원본이 없거나 참조가 불일치하면 `FAILED`로 반환하며 이벤트·멱등 키·원본 상태를 변경하지 않는다.
잘못된 사업장의 호출이 올바른 소유자의 후속 적재를 막아서는 안 된다.

`source_record.record_status` 는 변환과 같은 트랜잭션에서 `RECEIVED → NORMALIZED` 로
전이한다. 변환하지 못한 원본은 기존 상태를 유지한다. 계좌는 `RECEIVED`, 이미 파싱된 POS는
`NORMALIZED`일 수 있으며, POS의 재시도 대상은 상태가 아니라 이벤트 부재로 판별한다.

POS 스윕은 실행 인스턴스별로 마지막 시도 ID와 순회 시작 시점의 최대 POS 원본 ID를 기억한다.
매 실행은 상한 이내에서 마지막 시도 ID 이후를 오름차순으로 최대 배치 크기만큼 **시도**한다.
실패한 행도 순회 위치는 전진시킨다. 상한까지의 순회가 끝나면 처음부터 다시 읽어 실패 행을
재시도하므로 앞의 실패 행이 후속 정상 행이나 다른 사업장을 계속 막지 않는다.
순회 중 새로 들어온 상한 초과 ID는 다음 순회에서 처리해 신규 유입이 이전 실패 행의 재시도를
무기한 미루지 않게 한다. 기본 배치 크기 500과 실행 간격 30초는 유지한다.
순회 위치는 메모리 상태로, 재기동하면 처음부터 다시 읽는다. 중복은 기존 DB 유니크로 방어하며
별도의 영속 재시도 큐·완료 시각 보장은 추가하지 않는다.

### 5. 결정된 항목 (2026-09-17)

계약 담당 박상은. 검토는 `API_WORK_ASSIGNMENT.md` §4-2 대로 소비 FE · 구현 BE · 데이터 소유가 한다.
**2026-09-17 사용자(박재명)의 명시적 결정으로 TX-02~05를 `READY`로 전환한다.**
이는 이번 MR의 계약 사용 승인 기록이며 다른 담당자의 개별 검토 회신을 대신 기록하지 않는다.
TX-01은 아래 `twinVersion` 의미를 확정하되 `REVIEW`를 유지한다. 저장 계약과 TX-06~09의 상태는 변경하지 않는다.
인수 구현은 S15P21A308-450에서 진행한다. `READY`는 공개 경로·직렬화·화면·통합 테스트 완료를 뜻하지 않는다.
TX-02·05는 거래처 정규화 값이 없는 경우 `THIS_ONLY`, 확인 이후 범위가 바뀐 경우 `409`·무변경을 유지한다.
정규화와 Seed 1.1.0이 배포됐다고 가정하지 않는다. TX-03·04의 `createdBy: USER_INPUT`과
`revertible: false` 조합 및 기존 되돌리기 제한도 그대로 승인 범위에 포함한다.

| 항목 | 결정 | 근거 |
| --- | --- | --- |
| `sourceId` | `source_record.external_record_id` 를 그대로 낸다. 필수 `O` → `X` 로 내린다 | `public_id` 신설은 마이그레이션·백필·`PublicId.Prefix` 5개 복제본 갱신을 부른다. 어느 안을 골라도 항상 채워지지 않는다 — 아래 참조 (OI-050) |
| `classificationSource` | 응답 어휘에 `UNCLASSIFIED` 를 더한다 (3절) | 계좌 원본이 변환 직후 전부 미분류라, 없으면 목록 응답 자체가 성립하지 않는다 (OI-049) |
| `matchCondition.counterparty` (TX-05) | 필수 `O` → `X` 로 내린다 | 구현이 `MaskingRules.personName(null)` 로 `null` 을 내리고 있어 계약이 실제와 달랐다 |
| `counterparty_name_normalized` | 최소 무손실 정규화 v1(NFKC · 앞뒤 공백 제거 · 연속 공백 축약)을 공용 유틸 한 곳에 둔다. 소급 백필은 하지 않는다 | 강한 규칙은 과결합이 `ux_classification_rule_active_merchant` 유니크 충돌로 나타나고, 되돌리려면 저장된 규칙 문자열까지 고쳐야 한다 (OI-053) |

**`sourceId` 의 의미** — 제공자가 준 원본 거래 식별자이며 **우리가 발급한 공개 식별자가 아니다.**
원본 추적 표시 전용이고 이 값으로 API 를 다시 호출하지 않는다. 공통 규약의 `{접두어}_{ULID}` 형식을
따르지 않는 예외다 ([API 공통 규약](../common.md#5-데이터-표기-규약)). 값이 없을 수 있는 이유는 셋이다 —
`cash_flow_event.source_record_id` 가 NULL 허용, 사용자 예정 항목·시나리오 이벤트는 원본 자체가 없음,
파일 원본은 `external_record_id` 가 비고 `source_fingerprint` 로만 식별될 수 있음.
**공개 식별자로의 전환은 값의 성격이 바뀌는 의미 변경이므로 별도 전환 계약에서 다룬다** (OI 신규).

**`counterparty_name_normalized` 의 적용 범위** — 정규화 규칙만으로는 일괄 적용이 살아나지 않는다.
계좌 어댑터가 `counterparty_name` 자체를 `null` 로 주기 때문이다 (FR-DATA-006 — 적요에서 상대방을 추측하지 않는다).
**MOCK 시드는 `counterpartyName` 을 채운 새 버전(`seedVersion` 1.1.0)으로 진행한다** — 기존 1.0.0 은 보존한다.
실 SSAFY 금융망 경로는 적요 추출 여부에 달려 있어 이 결정의 범위 밖이다.

### 5-1. `twinVersion` 결정 — 마지막 포함 이력

**2026-09-17 사용자(박재명) 결정: A안을 채택한다.** `twinVersion`은 요청한 사업장·매장 범위의
Twin 중 **해당 거래가 마지막으로 포함된 버전 번호**다. 현재 분류 변경이나 분석 제외의 반영 완료 표시가 아니다.

- `cash_flow_event_id` → `financial_twin_cash_flow.source_cash_flow_event_id` → `twin_version_id`
  → `financial_twin_version.version_no`를 따라 **거래별 `MAX(version_no)`**를 구한다.
- 버전의 부모 `financial_twin`이 요청 사업장과 매장에 정확히 일치해야 한다.
  `store_id IS NOT DISTINCT FROM :storeId`로 범위를 제한한다. 다른 매장이나 공용 Twin을 대체값으로 쓰지 않는다.
  거래가 여러 범위의 Snapshot에 들어가더라도 다른 범위의 버전 번호를 섞지 않는다.
- 해당 범위에 Twin이 없거나 거래가 어느 버전에도 포함되지 않았으면 **`twinVersion: null`**이다.
  키는 항상 포함한다(`X`, 6절). 이 경우에도 거래 목록은 정상 `200`이며 `TWIN_NOT_READY` 오류로 바꾸지 않는다.
- 분류 변경 후 재생성 전에는 과거 포함 버전이 그대로 나온다. 분석 제외가 새 Twin에 반영되면
  그 거래는 새 Snapshot에 없으므로 과거 포함 버전 또는 `null`을 유지한다.
- 화면은 숫자를 **"마지막 포함 버전"**, null을 **"해당 범위의 포함 이력 없음"**으로 해석한다.
  숫자가 있다고 "수정 반영 완료", null이라고 "반영 대기/실패"를 표시하지 않는다.

예: 거래가 v18에 포함된 뒤 분류를 수정하면 재생성 전 값은 18, 수정된 거래를 포함한 v19 생성 후에는 19다.
이후 분석 제외를 반영한 v20에서는 값이 19로 남는다. 한 번도 포함되지 않은 거래를 제외하면 null로 남는다.
어느 경우에도 `twinVersion`만으로 현재 변경의 반영 성공/실패를 판정하지 않는다.

포함 이력 없는 거래의 응답 필드 예시(아래는 전체 거래 객체가 아닌 발췌):

```json
{
  "twinVersion": null
}
```

450의 **분석 반영 완료 검증은 별도**로 수행한다. 승인된 재생성 흐름으로 만든 동일 범위의 Snapshot과
실제 분석 소비 결과에서 변경된 분류의 반영 또는 제외 거래의 부재를 확인한다. 이미 변경이 반영된 입력이라
기존 버전을 재사용하는 경우에도 입력 상태와 결과를 확인한다. 버전 번호 증가나 `twinRebuildRequired`만으로
성공을 판정하지 않는다. 새 공개 완료 필드나 상태 enum은 이번 결정에 추가하지 않는다.

OI-062의 의미 미결은 해소한다. **TX-01 전체의 `READY` 승격은 이번 요청 범위에 포함하지 않는다.**
분류 변경 전후·제외·Twin 없음·다른 범위·다중 거래 집합 조회 검증을 450의 신규 Spec과 테스트에 연결한다.

### 6. 응답의 `null` 표기

`financial-service` 와 `gateway-api` 는 둘 다 `spring.jackson.default-property-inclusion: non_null` 이다.
그대로 두면 `null` 필드가 **키째로 빠진다** — 문서는 `null`, JSON 은 키 없음, 생성된 타입은 optional 이 되어 셋이 어긋난다.

**TX 응답은 키를 항상 포함하고 값을 `null` 로 낸다.**

- 응답 DTO 에 `@JsonInclude(JsonInclude.Include.ALWAYS)` 를 명시한다 (`DiagnosticsSummaryResponse` 선례).
  `Map` 으로 조립하는 응답은 `TwinViewService.NullableFields` 선례를 쓴다
- **Gateway 에서 DTO 를 다시 만드는 지점도 같이 해야 한다** — 통과만 시키는 것이 아니다
- OpenAPI는 대상 키를 `required`에 포함하고 사용하는 버전에 맞게 null 허용을 표현한다.
  3.0은 `nullable: true`, 3.1은 null을 포함한 타입/스키마를 사용하여 생성 타입이 optional(`?`)이 아닌 `T | null`이 되게 한다
- 계약 테스트로 고정한다

대상 — `sourceId` · `twinVersion` · `matchCondition.counterparty` · 그 밖에 `필수` 열이 `X` 인 응답 필드.

---

## 상세 명세

> 상태는 상단 API별 표를 따른다: TX-01~05 `READY`, TX-06~10 `REVIEW`. 명세 책임자는 API별 담당자를 따른다.

> **2026-09-17 · S15P21A308-450 사용자 승인:** TX-01도 READY로 전환한다.
> 거래 종류(eventType)와 출처(sourceType)는 CashFlowEvent의 저장 도메인 열거값을 그대로 공개한다.
> 이전 449 이력의 TX-01 REVIEW 및 축약 어휘 설명보다 이 결정이 우선한다. category12개,
> classificationSource 변환, sourceId nullable, 마지막 포함 twinVersion은 유지한다.
> 현재 입금을 임의로 매출로, 대출/시나리오를 다른 출처로 치환하지 않는다.
> 화면은 한글 라벨로 표시하며 공개 enum은 내부 PK가 아니다.
> Spec: [450 거래 공개 연결](../../specs/2026-09-17-transaction-public-integration-450.md).

## [TX-01] 거래 목록 조회

2026-09-17 S15P21A308-450 사용자 승인 구현 세부 기준:
KST 날짜 양 끝 포함(미지정 to=오늘, from=to의 3개월 전), page=0/size=20(최대100),
occurredAt 또는 expectedAt 내림차순이다. 두 날짜가 모두 없는 행에 임의 날짜를 넣지 않는다.
현재 사업장·매장에 귀속된 거래만 조회하며, 공용 storeId=null 행은 제외한다.
summary는 페이지 전 전체 필터 결과다. POS 매출·계좌 입출금 등 서로 다른 사건의 합이므로
현금 잔액 또는 중복 제거 매출로 표시하지 않는다. category=null인 구형 거래는 UNKNOWN으로 반환한다.
UNCLASSIFIED 필터/건수는 UNKNOWN/null category 또는 UNCLASSIFIED 출처를 포함한다.
단 정산 파일의 입금 예정 행(`SETTLEMENT_FILE`·`SETTLEMENT`·`EXPECTED`)은 미분류 필터·건수와 `category=UNKNOWN` 에서 뺀다 — 분류 대상이 아니라 입금 예정이다. 계좌 정산 입금은 그대로 포함한다 (2026-09-26 demo-realism-polish).
nullable 응답 필드는 키를 유지한다. page에는 hasNext도 포함한다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-001, FR-NORM-002, FR-NORM-009, FR-NORM-011 |
| 관련 이벤트 | 없음 |

계좌 · POS · 정산 · 사용자 입력이 공통 CashFlowEvent로 변환된 결과를 조회합니다. 분류하지 못한 거래는 임의 분류하지 않고 `UNKNOWN`으로 보존됩니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/transactions
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/transactions?from=2026-08-01&to=2026-09-04&classification=UNCLASSIFIED&page=0&size=20`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| from / to | 조회 기간 (최대 24개월) | String | 최근 3개월 | X | `2026-08-01` |
| direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | 전체 | X | `OUT` |
| category | 분류 (콤마 다중). `SALES` \| `MATERIAL_COST` \| `PAYROLL` \| `FIXED_OPEX` \| `VARIABLE_OPEX` \| `FACILITY` \| `FINANCE_COST` \| `DEBT_PRINCIPAL` \| `FINANCE_INCOME` \| `TAX_ETC` \| `INTERNAL_TRANSFER` \| `OWNER_INJECTION` \| `OWNER_WITHDRAWAL` \| `UNKNOWN` | String(ENUM) | 전체 | X | `PAYROLL` |
| status | 현금흐름 상태. `OBSERVED` \| `EXPECTED` \| `PLANNED` \| `SCENARIO` | String(ENUM) | 전체 | X | `OBSERVED` |
| classification | 분류 확정 상태. `UNCLASSIFIED` \| `NEEDS_REVIEW` \| `CONFIRMED` | String(ENUM) | 전체 | X | `UNCLASSIFIED` |
| excluded | 분석 제외 거래 포함 | boolean | false | X | false |
| keyword | 적요·상대방 검색 | String | - | X | `김○○` |
| eventId | 근거 거래의 공개 ID로 정확 조회. 사업장·매장 격리는 동일. from/to 생략 시 이 모드에 한해 기본 기간 제한 없음 | String | - | X | `cfe_01JC1` |

근거 거래 편집은 `eventId`와 `excluded=true`, `page=0`, `size=1`로 현재 원장을 다시 읽는다.
반복 후보의 금액·분류를 거래 수정의 현재 값으로 대신 사용하지 않는다. 다른 범위의 ID는 결과가
없으며 ID 형식이 잘못되면 400이다. 일반 목록 조회의 기본 기간·필터는 유지한다.

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 거래 목록 | Array | O | `[{}]` |
| eventId | 이벤트 ID | String | O | `cfe_01JC1` |
| eventType | 이벤트 종류. `BANK_TRANSACTION` \| `POS_SALE` \| `SETTLEMENT` \| `PAYROLL` \| `RENT` \| `UTILITY` \| `MATERIAL` \| `LOAN_REPAYMENT` \| `TAX` \| `EQUIPMENT` \| `INTERNAL_TRANSFER` \| `OWNER_INJECTION` \| `OWNER_WITHDRAWAL` \| `USER_PLANNED` | String(ENUM) | O | `BANK_TRANSACTION` |
| direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| amount | 금액(원, 항상 양수) | number | O | 2500000 |
| status | 현금흐름 상태. `OBSERVED` \| `EXPECTED` \| `PLANNED` \| `SCENARIO` | String(ENUM) | O | `OBSERVED` |
| occurredAt | 실제 발생 시각 | String | X | `2026-09-05T09:12:00+09:00` |
| expectedAt | 예정일 (예정 건만) | String | X | `null` |
| category | 분류. TransactionCategory | String(ENUM) | O | `FIXED_OPEX` |
| counterparty | 거래 상대방 원문. 2026-09-22 사용자 승인으로 소유자 거래 목록의 이름 마스킹 제거. 사업장 접근 제어는 유지한다 | String | X | `합동식자재` |
| memo | 사용자 메모 | String | X | `이체` |
| description | 제공자 거래 적요. **마스킹하지 않는다** — 2026-09-21 결정. 계좌 거래의 절반이 `counterparty`·`memo` 가 모두 비어 화면이 금액만 보여주고 있었다. 적요에는 값이 있다 (`대출원금 상환`). 실계좌는 입금자 이름이 올 수 있어 실서비스 전 재검토 대상이다 (NFR-027) | String | X | `대출원금 상환` |
| sourceType | 출처. `BANK` \| `POS` \| `SETTLEMENT_FILE` \| `LOAN` \| `USER` \| `SCENARIO` | String(ENUM) | O | `BANK` |
| sourceId | 원본 식별자. 제공자가 준 원본 거래 ID 이며 우리가 발급한 공개 식별자가 아니다. `{접두어}_{ULID}` 형식을 따르지 않는다. **원본 이벤트가 있을 때만 값이 있다** (5절) | String | X | `"88213"` |
| recurringPatternId | 연결된 반복 패턴 | String | X | `rp_01JC9` |
| confidence | 분류 신뢰도. AI 제안은 0.60 미만 UNKNOWN, 그 이상도 사용자 확인 전 확정하지 않음. 0.0~1.0 | number | X | 0.91 |
| classificationSource | 분류 출처. 사용자 확정이 Rule·AI보다 우선. `USER_INPUT` \| `MERCHANT_RULE` \| `AI_INTERPRETED` \| `FINANCIAL_DATA` \| `UNCLASSIFIED` | String(ENUM) | O | `MERCHANT_RULE` |
| needsReview | 검토 필요 표시 | boolean | O | false |
| excluded | 분석 제외 여부 | boolean | O | false |
| oneTime | 선택 거래의 일회성 여부. 과거 거래의 현금 효과·분석 제외와 별개 | boolean | O | false |
| twinVersion | 요청 사업장·매장 범위에서 해당 거래가 마지막으로 포함된 Twin 버전 번호. 포함 이력이 없으면 키를 유지한 채 `null`. 현재 변경 반영 여부가 아님 (5-1절) | number | X | 18 |
| summary.totalIn | 기간 총 유입(원) | number | O | 18420000 |
| summary.totalOut | 기간 총 유출(원) | number | O | 15980000 |
| summary.unclassifiedCount | 미분류 건수 | number | O | 23 |

```json
{
  "content": [
    {
      "eventId": "cfe_01JC1",
      "eventType": "BANK_TRANSACTION",
      "direction": "OUT",
      "amount": 2500000,
      "status": "OBSERVED",
      "occurredAt": "2026-09-05T09:12:00+09:00",
      "expectedAt": null,
      "category": "FIXED_OPEX",
      "counterparty": "김○○",
      "memo": "이체",
      "description": "대출원금 상환",
      "sourceType": "BANK",
      "sourceId": "88213",
      "recurringPatternId": "rp_01JC9",
      "confidence": 0.91,
      "classificationSource": "MERCHANT_RULE",
      "needsReview": false,
      "excluded": false,
      "oneTime": false,
      "twinVersion": 18
    }
  ],
  "page": { "number": 0, "size": 20, "totalElements": 1842, "totalPages": 93 },
  "summary": { "totalIn": 18420000, "totalOut": 15980000, "unclassifiedCount": 23 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `INVALID_DATE_RANGE` · from > to, 기간 24개월 초과 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "INVALID_DATE_RANGE",
  "message": "조회 기간을 확인해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/transactions
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  Twin이 없거나 해당 범위에 포함 이력이 없으면 `200` + `twinVersion: null`이며 키가 존재하는가
- [ ]  동일 범위에서 해당 거래를 포함한 버전의 MAX만 반환하고 다른 매장·공용 Twin으로 대체하지 않는가
- [ ]  분류 변경 후 재생성 전 과거 버전, 재생성 후 새 포함 버전을 반환하는가
- [ ]  제외 반영 후 과거 포함 버전 또는 null을 유지하며 이를 반영 실패로 표시하지 않는가
- [ ]  분석 반영 완료는 입력 상태·Snapshot·실제 분석 결과로 별도 검증하고 버전 숫자만으로 판정하지 않는가
- [ ]  from > to, 기간 24개월 초과 → `400` `INVALID_DATE_RANGE`
- [ ]  미분류 거래가 `classificationSource: "UNCLASSIFIED"` 로 내려가는가 (계좌 원본은 변환 직후 전부 미분류다)
- [ ]  원본이 없는 이벤트(사용자 예정·시나리오)도 `200` 이고 `sourceId` 가 **키째 빠지지 않고 `null`** 로 오는가 (6절)
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `READY` · 담당자: 박상은 · 2026-09-17 사용자 결정 (449)

## [TX-02] 거래 분류 변경·분석 제외

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-008, FR-NORM-010, FR-DATA-013 |
| 관련 이벤트 | 없음 |

잘못 분류된 거래를 수정하거나 개인 거래를 분석에서 제외합니다. 같은 거래처의 일치 거래에 함께 적용할 수 있고, 확정 분류는 재동기화 후에도 유지됩니다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `transactionId` | 거래 ID | String | O | `cfe_01JC1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| category | 변경할 분류. TransactionCategory | String(ENUM) | △ (category·excluded·oneTime 중 최소 하나 필수) | `PAYROLL` |
| excluded | 분석 제외 지정 | boolean | △ (category·excluded·oneTime 중 최소 하나 필수) | false |
| oneTime | 선택 거래 일회성 여부. null·생략 시 보존. true/false 변경은 THIS_ONLY만 허용 | boolean 또는 null | △ (category·excluded·oneTime의 유효한 결정 중 최소 하나 필수) | true |
| excludeReason | 제외 사유. `PERSONAL` \| `INTERNAL_TRANSFER` \| `OTHER` | String(ENUM) | △ (`excluded=true`일 때 O) | `PERSONAL` |
| applyScope | 적용 범위. `THIS_ONLY` \| `SAME_MERCHANT` | String(ENUM) | O | `SAME_MERCHANT` |
| scopeToken | `TX-05`가 내려준 값을 그대로 돌려준다. 서버가 대상이 그대로인지 확인한다 | String | △ (`applyScope=SAME_MERCHANT`일 때 O) | `c1f2...` |
| memo | 사용자 메모 | String | X | `직원 급여 확정` |

```json
{
  "category": "PAYROLL",
  "excluded": false,
  "applyScope": "SAME_MERCHANT",
  "scopeToken": "c1f2a9b7e4d0...",
  "memo": "직원 급여 확정"
}
```

`scopeToken`은 **상태 비교 토큰**이며 일회용이 아니다. 클라이언트는 내용을 해석하지 않고 그대로 전달한다.

#### 선택 거래 일회성 확인 — 247 승인

```json
{ "applyScope": "THIS_ONLY", "oneTime": true }
```

일회성 확인은 실제 발생한 현금 유출 지출에 적용한다. 유입·예정 거래를 반복 지출로 해석하지 않는다.
`oneTime=false`는 일회성 지정을 해제하지만 연결된 반복 후보를 자동 확정하지 않는다.
`SAME_MERCHANT`에 `oneTime=true/false`를 넣으면 400이며, 일부 필드만 적용하지 않는다.
`oneTime=null`만 보낸 요청은 변경할 결정이 없으므로 400이다.
과거 거래 삭제·분석 제외·반복 후보 제외는 서로 다른 동작이다.

일회성 값이 바뀌면 연결된 제외 상태가 아닌 후보는 `DETECTED / EVIDENCE_CHANGED`로 재검토한다.
과거 확정 정보와 근거·변경 이력은 보존하지만, 재확인 전에는 새 반복 기준선에 복사하지 않는다.
자동 탐지·AI가 이 상태를 해소하지 않으며 유효한 반복 근거가 없는 후보는 재확정할 수 없다.
저장 성공 뒤 현재 거래와 후보를 재조회한다. 과거 Twin은 변경하지 않고 자동 재분석도 실행하지 않는다.

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| transactionId | 거래 ID | String | O | `cfe_01JC1` |
| category | 변경된 분류. TransactionCategory | String(ENUM) | O | `PAYROLL` |
| classificationSource | 분류 출처. `USER_INPUT` | String(ENUM) | O | `USER_INPUT` |
| excluded | 제외 여부. 제외해도 감사 이력은 보존 | boolean | O | false |
| oneTime | 실제 저장된 선택 거래의 일회성 여부 | boolean | O | false |
| appliedScope | 실제 적용 범위. `THIS_ONLY` \| `SAME_MERCHANT` | String(ENUM) | O | `SAME_MERCHANT` |
| affectedTransactionCount | 함께 변경된 거래 수 | number | O | 14 |
| createdRule.ruleId | 생성·갱신된 분류 규칙 ID | String | X | `rule_01JC7` |
| createdRule.counterpartyPattern | 규칙 적용 거래처 조건 | String | X | `박○○` |
| createdRule.revertible | 되돌리기 가능 여부 | boolean | X | true |

**`createdRule`이 `null`일 수 있습니다.** `THIS_ONLY`이거나, 재적용할 내용이 없는 요청(제외 해제만 하는 요청)일 때입니다. 규칙은 *"앞으로 들어올 거래에 다시 적용할 내용"*이고, 담을 결정이 없으면 만들지 않습니다.
| memo | 저장된 사용자 메모 | String | X | `직원 급여 확정` |
| twinRebuildRequired | Twin 재생성 필요 여부 | boolean | O | true |

```json
{
  "transactionId": "cfe_01JC1",
  "category": "PAYROLL",
  "classificationSource": "USER_INPUT",
  "excluded": false,
  "oneTime": false,
  "appliedScope": "SAME_MERCHANT",
  "affectedTransactionCount": 14,
  "createdRule": { "ruleId": "rule_01JC7", "counterpartyPattern": "박○○", "revertible": true },
  "memo": "직원 급여 확정",
  "twinRebuildRequired": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 변경 성공 |
| 400 | `VALIDATION_ERROR` · `excludeReason` 누락 · **제외하지 않는데 `excludeReason` 있음**(모순 입력, 조용히 지우지 않음) · `SAME_MERCHANT`인데 `scopeToken` 누락 |
| 404 | `TRANSACTION_NOT_FOUND` |
| 409 | `CLASSIFICATION_SCOPE_CHANGED` · 확인한 대상이 달라졌다 · 같은 거래처 규칙이 그 사이 되돌려져 재확보 상한을 넘었다 — 둘 다 **아무것도 바꾸지 않았다.** `TX-05` 재조회 후 재시도 |
| 409 | `TRANSACTION_LOCKED` · 재계산 진행 중 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`excludeReason` 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET  /stores/{storeId}/transactions/{transactionId}/classification-scope   ← TX-05, 사용자가 대상 확인
PATCH /stores/{storeId}/transactions/{transactionId}                       ← scopeToken 전달
→ 200
```

`SAME_MERCHANT`는 **`TX-05`로 대상을 확인한 뒤에만** 보낸다.

#### 응답을 받지 못했을 때 — 재전송이 `409`일 수 있다

변경이 실제로 성공했는데 네트워크 문제로 응답을 못 받는 경우가 있다. 그때 같은 요청을 다시 보내면 **`409 CLASSIFICATION_SCOPE_CHANGED`** 가 온다 — 첫 요청이 대상들의 상태를 이미 바꿔 놓았기 때문이다.

**이 `409`를 최초 요청 실패로 표시하지 않는다.** 재조회로 저장된 상태를 확인한 뒤 사용자에게 알린다.

| 재조회 결과 | 화면 |
| --- | --- |
| 원하던 값으로 저장돼 있다 | 성공으로 표시한다. 첫 요청이 성공한 것이다 |
| 그대로다 | `TX-05`를 다시 불러 재확인 후 다시 시도한다 |
| 다른 값이다 | 다른 사람이 바꿨다. 현재 상태를 보여주고 사용자에게 결정을 맡긴다 |

바꿀 것이 없던 요청은 대상의 버전이 오르지 않으므로 **같은 `scopeToken`으로 다시 성공**한다 (`affectedTransactionCount: 0`).

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| **`SAME_MERCHANT`의 대상은 서버가 정한다.** 클라이언트가 보낸 거래 목록을 받지 않는다 | FR-NORM-010 |
| **확인한 대상과 적용 시점 대상이 다르면 아무것도 바꾸지 않는다.** 부분 적용하지 않는다 | FR-NORM-010 |
| `affectedTransactionCount`는 **이번 호출이 실제로 바꾼 수**다. 같은 요청이라도 달라질 수 있다 | |
| **분류 없이 제외만 하는 요청도 정상이다.** 규칙에 임의의 분류를 채우지 않는다 — 사용자가 정하지 않은 분류가 Twin까지 간다 | BR-013 |
| **제외 해제만 하는 요청**은 거래에 적용하되 규칙을 만들지 않는다. 기존 규칙이 제외만 하던 것이면 그 규칙을 폐기한다 — 남겨 두면 앞으로 들어올 거래를 다시 제외한다 | FR-NORM-008 |
| 값이 같아도 **결정 주체가 규칙에서 사용자로 바뀌면** 저장한다. 그러지 않으면 되돌리기가 사용자 확정을 지운다 | BR-004 |
| **요청이 `SAME_MERCHANT`면 토큰을 검증한다** — 기준 거래의 거래처가 그 사이 비어 실제 범위가 `THIS_ONLY`로 줄었어도, 사용자가 확인한 것은 일괄이었다. `409`·무변경. 처음부터 거래처가 없던 거래는 `TX-05`가 `THIS_ONLY` 토큰을 내려 그대로 적용된다 | FR-NORM-010 |
| `createdRule.counterpartyPattern`은 `TX-05`와 같은 거래처 원문이다 (2026-09-22 사용자 승인) | 개인정보 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  변경 성공 → `200`
- [ ]  `SAME_MERCHANT`인데 `scopeToken` 누락 → `400` `VALIDATION_ERROR`
- [ ]  확인 이후 대상이 늘거나 줄거나 교체되면 → `409` `CLASSIFICATION_SCOPE_CHANGED`, **아무 거래도 바뀌지 않는가**
- [ ]  건수가 같아도 대상이 교체되면 `409`인가
- [ ]  바꿀 것이 없던 요청은 같은 `scopeToken`으로 다시 성공하는가 (`affectedTransactionCount: 0`)
- [ ]  `excludeReason` 누락 → `400` `VALIDATION_ERROR`
- [ ]  `category`·`excluded`·`oneTime` 모두 없으면 → `400`, 아무 거래도 확정되지 않는가
- [ ]  일회성만 변경해도 성공하고, 같은 거래처의 다른 거래와 과거 Twin은 보존되는가
- [ ]  일회성 변경 이후 규칙 되돌리기가 사용자의 후속 결정을 덮어쓰지 않는가
- [ ]  일회성 변경에 연결된 후보가 재확인 전 새 반복 기준선에서 제외되는가
- [ ]  정의되지 않은 분류·제외 사유 → `400`
- [ ]  `excluded=false`(또는 생략)인데 `excludeReason`이 있으면 → `400`, **500이 아닌가** (규칙 INSERT의 CHECK에 닿기 전에 API가 막는가)
- [ ]  규칙 INSERT와 잠금 사이에 같은 거래처 규칙의 되돌리기가 커밋돼도 → 500이 아니라 재확보 후 계속, 대상이 바뀌었으면 `409`
- [ ]  확인 뒤 기준 거래의 거래처가 비어 범위가 `THIS_ONLY`로 줄면 → `409`, **아무 거래도 바뀌지 않는가**
- [ ]  처음부터 거래처가 없는 거래를 `SAME_MERCHANT`로 요청하면 → `TX-05`의 `THIS_ONLY` 토큰으로 `200`, `appliedScope: THIS_ONLY`
- [ ]  `createdRule.counterpartyPattern`이 거래처 원문과 같고 DB 값은 그대로인가
- [ ]  감사 이력의 `request_id`가 **응답 헤더의 `X-Request-Id`와 같은가** — 헤더가 없거나 64자를 넘어도 서버가 만든 값이 저장되는가
- [ ]  분류 없이 제외만 하는 일괄 요청이 성공하고, 규칙의 분류가 비어 있는가
- [ ]  제외 해제만 하는 요청에서 규칙이 만들어지지 않는가
- [ ]  거래를 찾을 수 없습니다. → `404` `TRANSACTION_NOT_FOUND`
- [ ]  재계산 진행 중 → `409` `TRANSACTION_LOCKED`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박상은 · 2026-09-17 사용자 결정 (449)

## [TX-03] 분류 규칙 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-008 |
| 관련 이벤트 | 없음 |

사용자가 확정한 거래처별 분류 규칙 목록을 조회합니다. 재동기화 후에도 이 규칙이 유지됩니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/classification-rules
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 규칙 목록 | Array | O | `[{}]` |
| ruleId | 규칙 ID | String | O | `rule_01JC7` |
| counterpartyPattern | 적용 거래처 조건 | String | O | `박○○` |
| category | 확정 분류. TransactionCategory. **제외만 하는 규칙은 `null`** | String(ENUM) | X | `PAYROLL` |
| excluded | 이 규칙이 분석에서 제외하는가 | boolean | O | false |
| excludeReason | 제외 사유. `excluded=true`일 때만 | String(ENUM) | X | `PERSONAL` |
| appliedCount | 적용된 거래 수 | number | O | 14 |
| createdBy | 생성 주체. `USER_INPUT` \| `MERCHANT_RULE`. V1의 `MERCHANT`/`DESCRIPTION`/`AMOUNT_RANGE`는 사용자 규칙의 적용 대상이므로 `USER_INPUT`으로 반환한다. 생성 주체와 되돌리기 가능 여부는 별개다 | String(ENUM) | O | `USER_INPUT` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:45:00+09:00` |
| revertible | 원래 DB `rule_type=USER_INPUT`인 TX-02 형식의 규칙이며 `ACTIVE`이고 매장 범위일 때만 true. V1 사용자 규칙은 복원 근거를 보장할 수 없어 false이며, 사업장 공통 규칙도 false | boolean | O | true |

```json
{
  "content": [
    {
      "ruleId": "rule_01JC7",
      "counterpartyPattern": "박○○",
      "category": "PAYROLL",
      "excluded": false,
      "excludeReason": null,
      "appliedCount": 14,
      "createdBy": "USER_INPUT",
      "createdAt": "2026-09-05T10:45:00+09:00",
      "revertible": true
    }
  ],
  "page": { "number": 0, "size": 20, "totalElements": 7, "totalPages": 1 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |

---

---

### 4. 이후 흐름

```
GET /stores/{storeId}/classification-rules
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  **제외만 하는 규칙의 `category`가 `null`로 내려오는가**
- [ ]  `counterpartyPattern`이 거래처 원문과 같고 DB 값은 그대로인가
- [ ]  `size=200` → `content` 100건 · `page.size` 100 · `totalPages`가 그 크기로 계산되는가 (조회 **전에** 클램프)
- [ ]  V1 시절 규칙(`rule_type` `MERCHANT`/`DESCRIPTION`/`AMOUNT_RANGE`)이 있어도 `200`이고 `createdBy: USER_INPUT` · `revertible: false`인가 (`ACTIVE`·`ARCHIVED` 포함)
- [ ]  V1 사용자 규칙에 `store_id`가 있어도 출처만 사용자로 표시하고, TX-04는 `409 RULE_NOT_REVERTIBLE`로 거부하며 규칙·거래·이력을 변경하지 않는가
- [ ]  매장이 없는 사업장 공통 규칙(V1 시절)이 목록에 보이고 `revertible: false`인가
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박상은 · 2026-09-17 사용자 결정 (449)

## [TX-04] 분류 규칙 되돌리기

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-010 |
| 관련 이벤트 | 없음 |

분류 규칙을 폐기하고 **그 규칙이 지금도 소유한 거래**를 규칙 적용 직전 값으로 되돌립니다. 규칙 적용 이후 사용자가 개별로 고친 거래는 되돌리지 않습니다 — 더 최신 결정입니다.

행을 지우지 않습니다. 규칙은 `REVERTED` 상태로 남고 변경 이력도 보존됩니다 (`FR-DATA-013`).

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/stores/{storeId}/classification-rules/{ruleId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `ruleId` | 분류 규칙 ID | String | O | `rule_01JC7M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| ruleId | 되돌린 규칙 ID | String | O | `rule_01JC7` |
| revertedCount | 실제로 되돌린 거래 수 | number | O | 9 |
| skippedCount | 이후 개별 수정되어 건너뛴 거래 수 | number | O | 3 |
| twinRebuildRequired | Twin 재생성 필요 여부 | boolean | O | true |

```json
{
  "ruleId": "rule_01JC7",
  "revertedCount": 9,
  "skippedCount": 3,
  "twinRebuildRequired": true
}
```

**`204`가 아니라 `200`인 이유** — 규칙 적용 이후 사용자가 개별로 고친 거래는 되돌리지 않는다. 더 최신 사용자 결정이기 때문이다 (`BR-004`). 몇 건이 건너뛰어졌는지 알리지 못하면 사용자는 전부 되돌아간 줄 안다.

건수는 **거래 단위**다. 같은 규칙이 한 거래의 소유를 여러 번 가져갔어도 그 거래는 하나로 센다.

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 되돌리기 성공 (`revertedCount: 0`이어도 성공이다 — 규칙은 폐기됐다) |
| 404 | `RULE_NOT_FOUND` |
| 409 | `RULE_NOT_REVERTIBLE` · 이미 되돌렸거나, 사용자 규칙이 아니거나, **매장이 없는 사업장 공통 규칙**이다 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RULE_NOT_FOUND",
  "message": "분류 규칙을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /stores/{storeId}/classification-rules/{ruleId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| **매장이 없는 사업장 공통 규칙(V1 시절)은 매장 경로에서 되돌리지 않는다.** 다른 매장 사용자가 예고 없이 규칙을 잃는다 — 영향 범위가 요청 범위를 넘는다 | 기획서 §77 |
| 건수는 **거래 단위 중복 제거 집합**으로 센다. 이력 행 수로 세면 한 거래에 적용이 둘 쌓였을 때 정상 복원인데도 건너뜀이 된다 | |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  되돌리기 성공 → `200`, `revertedCount`·`skippedCount`가 있는가
- [ ]  사업장 공통 규칙(매장 없음) → `409` `RULE_NOT_REVERTIBLE`
- [ ]  적용 후 개별 수정한 거래가 **되돌아가지 않고** `skippedCount`에 잡히는가
- [ ]  되돌린 거래가 **분류뿐 아니라 제외·제외사유·메모까지** 복원되는가
- [ ]  `revertedCount: 0`이어도 `200`이고 규칙이 폐기되는가
- [ ]  분류 규칙을 찾을 수 없습니다. → `404` `RULE_NOT_FOUND`
- [ ]  이미 되돌린 규칙 · 내장 사전 규칙 → `409` `RULE_NOT_REVERTIBLE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박상은 · 2026-09-17 사용자 결정 (449)

## [TX-05] 분류 적용 대상 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-010 |
| 관련 이벤트 | 없음 |

`TX-02`를 `SAME_MERCHANT`로 보내기 전에 **무엇이 바뀔지** 보여줍니다. `FR-NORM-010`의 *"적용 범위를 확인하고"* 를 충족하는 경로이며, 적용 후 건수를 알려주는 것으로 대신하지 않습니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/classification-scope?applyScope=SAME_MERCHANT
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `transactionId` | 기준 거래 ID | String | O | `cfe_01JC1M7XKPZ9WY2RTBCDEF` |

#### Query Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| applyScope | 적용 범위. `THIS_ONLY` \| `SAME_MERCHANT` | String(ENUM) | O | `SAME_MERCHANT` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| appliedScope | 실제 적용될 범위 | String(ENUM) | O | `SAME_MERCHANT` |
| matchCondition.counterparty | 대상 거래처 원문 (2026-09-22 사용자 승인). **거래처가 없으면 `null` 이고 이때 `appliedScope` 는 `THIS_ONLY` 다** | String | X | `박○○` |
| matchCondition.direction | 방향. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| matchCondition.storeId | 매장 ID. 매장 경계를 넘지 않는다 | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| matchCondition.periodFrom | 대상 기간 시작. 전체면 `null` | String | X | `2026-03-01` |
| matchCondition.periodTo | 대상 기간 끝. 전체면 `null` | String | X | `2026-09-11` |
| affectedTransactionCount | 지금 기준 대상 건수 | number | O | 14 |
| sample | 대표 거래. 건수만으로는 판단이 어렵다 | Array | O | `[{}]` |
| sample[].transactionId | 거래 ID | String | O | `cfe_01JC1` |
| sample[].occurredAt | 발생 시각 | String | O | `2026-09-05T10:45:00+09:00` |
| sample[].amount | 금액(원) | number | O | 2800000 |
| sample[].category | 현재 분류 | String(ENUM) | X | `UNKNOWN` |
| scopeToken | `TX-02`에 그대로 돌려줄 값 | String | O | `c1f2a9b7e4d0...` |

```json
{
  "appliedScope": "SAME_MERCHANT",
  "matchCondition": {
    "counterparty": "박○○",
    "direction": "OUT",
    "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
    "periodFrom": null,
    "periodTo": null
  },
  "affectedTransactionCount": 14,
  "sample": [
    { "transactionId": "cfe_01JC1", "occurredAt": "2026-09-05T10:45:00+09:00", "amount": 2800000, "category": "UNKNOWN" }
  ],
  "scopeToken": "c1f2a9b7e4d0..."
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `VALIDATION_ERROR` · `applyScope` 누락·미정의 값 |
| 404 | `TRANSACTION_NOT_FOUND` |

---

### 4. 이후 흐름

```
GET   .../transactions/{transactionId}/classification-scope?applyScope=SAME_MERCHANT
→ 200 (사용자가 대상 확인)
PATCH .../transactions/{transactionId}   { "scopeToken": "..." }
→ 200 또는 409 CLASSIFICATION_SCOPE_CHANGED
```

`409`면 이 API를 다시 불러 재확인합니다.

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 대상은 **서버가 정한다.** 클라이언트가 조건이나 거래 목록을 보내지 않는다 | FR-NORM-010 |
| `scopeToken`은 **대상 ID 집합과 그 상태**를 담는다. 건수만으로는 같은 건수의 대상 교체를 감지할 수 없다 | FR-NORM-010 |
| **만료를 검증하지 않는다.** 상태가 같으면 오래된 토큰도 유효하다. 달라졌으면 `TX-02`가 `409`를 낸다 | |
| 거래처는 급여성 여부와 무관하게 원문을 표시한다 (2026-09-22 사용자 승인) | NFR-006 |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  대상 조건(거래처·방향·매장·기간)과 건수·표본이 함께 오는가
- [ ]  `scopeToken`이 있는가
- [ ]  `THIS_ONLY`면 건수가 1인가
- [ ]  거래처가 없는 거래는 `appliedScope: "THIS_ONLY"` 이고 `matchCondition.counterparty` 가 **키째 빠지지 않고 `null`** 로 오는가 (저장 계약 6절)
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  급여성 거래처가 마스킹되는가
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

## [TX-06~09] 예정 현금흐름 (2026-09-16, S15P21A308-242 / BE-011)

> **2026-09-18 · S15P21A308-250 사용자 승인**: FE-005의 예정 관리 연동은 이 계약을 기준으로 한다.
> SCH-01~04는 대체 이력으로 남기며 신규 사용하지 않는다. 이 기록은 사용자 구현 승인이지
> FE·BE·데이터 소유자 모두의 검토 완료를 대신하지 않으므로 상태는 REVIEW를 유지한다.

### 공개 전송 형태

- 경로: `/api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows`.
- GET 목록: 예정일 순 bare JSON 배열(`[]` 포함), 페이지 객체나 `data` envelope 없음.
- POST: `201`, PATCH `/{plannedId}`: `200`, DELETE `/{plannedId}`: `204`(본문 없음).
- GET `/{plannedId}`는 TX-06의 단건 조회이며 POST의 `Location`이 가리키는 공개 자원이다.
- POST는 UUID `Idempotency-Key` 필수. 인증 사용자·사업장·매장·키 범위에서 같은 정규화 요청은
  최초 `201` 응답과 Location을 재생하고, 다른 요청은 `409 IDEMPOTENCY_KEY_REUSED`다.
  최초 항목이 수정·삭제된 후에도 같은 키는 최초 응답을 재생하며 새 항목을 만들지 않는다.
  최신 상태는 GET으로 확인한다. 입력을 바꿔 새 등록을 의도할 때는 새 키를 사용한다.
- 요청: `direction` (`IN`/`OUT`), `amount` (0 이상 정수 원), `plannedAt` (`YYYY-MM-DD`) 필수.
  `category`는 TransactionCategory이며 생략 시 UNKNOWN, `description`은 255자 이하 선택값이다.
  `recurrence`는 아래 월간 규칙이며 생략하면 단건이다. PATCH도 필수 필드를 모두 보낸다.
- 응답: `plannedId`, `direction`, `amount`, `plannedAt`, `category`, `flowStatus: PLANNED`,
  `excluded`, `createdAt`, `updatedAt`. `description`·`recurrence`는 없을 때 생략될 수 있다.
- 범위: 인증된 사업장·매장으로 조회하고 타 사업장/다른 매장 항목은 404. 목록은 해당 매장과
  사업장 공용 항목을 포함한다. 분석 제외 변경은 TX-02를 사용하되, TX-02는 정확한 매장 귀속만
  허용하므로 기존 공용(`store_id=NULL`) 항목의 제외·복원은 현재 매장 경로에서 지원하지 않는다.
- 삭제 제한(사용자 승인): 과거 Twin·감사 이력이 참조하는 항목은 `409 PLANNED_CASHFLOW_REFERENCED`.
  항목·과거 분석을 보존하고 제외 가능한 매장 항목에 TX-02의 분석 제외를 안내한다.
  공용 항목은 제외 불가를 명시한다. 원본 없는 미참조 예정만 물리 삭제한다.

### 저장과 계산 반영의 구분 — 2026-09-18 확인

등록·수정·삭제 성공은 현재 원장 저장 성공이다. 새 분석 완료를 의미하지 않는다.
2026-09-19 S15P21A308-250 / FE-005 후속 승인: `TwinRepository.copyCashFlows`는 제외되지 않은
사용자 PLANNED의 반복 규칙을 V30 `planned_schedule`에 동결한다. 단건은 cfe_ ID, 매월은
`cfe_:YYYY-MM-DD` 회차별 키로 승인 기본 예상의 잔여 현금 입력에 들어간다. 기존 recurringFlows와
expectedFlows에 중복으로 넣지 않으며 FIN-I01 schema 2의 futureCash로 Simulation에 전달한다.
FE-005는 저장 후 새 분석 생성·가정 확인 필요, 과거 결과 보존, 중복 지출 확인을 안내한다.
동일 금액/날짜의 별도 예정은 병합하지 않는다. 기존 비용 지급과 관계가 확인되지 않은 예정 지출은
`CASH_OUTFLOW_RELATION_UNCONFIRMED`로 계산 준비를 보류한다. 기존 가정의 `replacesSourceKey`로
명시적으로 대체한 회차는 한 번만 센다. 예정 수입/지출 자체를 매출/발생 비용으로 추론하지 않는다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-012 |
| 관련 이벤트 | 없음 |

계좌에 나타나지 않은 예정 수입·지출을 사용자가 직접 등록·수정·삭제합니다. 원본 행 없이 `cash_flow_event` 만 만듭니다.

**분석 제외는 여기 없습니다.** `excluded`를 응답에 싣지만 바꾸지는 않습니다 — 지정은 `TX-02`가 합니다. BE-011의 티켓 문장이 "분석 제외 여부를 관리한다"를 포함하지만, `TX-02`의 요구사항 목록에 FR-DATA-013이 이미 있고 규칙 생성·되돌리기·감사 이력까지 그쪽에 구현돼 있습니다. 같은 컬럼을 두 경로가 갱신하면 그 이력이 갈립니다.

**`/transactions` 아래에 두지 않습니다.** `TX-01`의 조회 대상은 수집된 원본 거래이고 이쪽은 사용자가 만든 예정입니다. 같은 경로에 두면 `transactionId` 하나로 둘을 가리키게 되고 `TX-02`의 PATCH와 `TX-08`의 PATCH가 같은 주소에서 다른 일을 합니다.

`plannedId`는 `cash_flow_event.public_id`이며 접두사는 `cfe_`입니다. 같은 테이블이라 새 접두어를 만들지 않았습니다.

### 저장되는 값

V1 컬럼 주석의 허용값을 그대로 씁니다.

| 컬럼 | 값 |
|---|---|
| `event_type` | `USER_PLANNED` |
| `flow_status` | `PLANNED` |
| `source_type` | `USER` |
| `source_record_id` | `NULL` — 원본 행이 없습니다 (V9 부분 유니크의 대상 밖) |
| `occurred_at` / `expected_at` | `NULL` / 예정일 0시(KST) |
| `classification_source` | `USER_INPUT` — 아래 |
| `is_one_time` | 반복이 없으면 `true` (FR-NORM-012 · BR-029) |
| `affects_cash_balance` | `true` — 아래 |

`classification_source`가 컬럼 주석의 `USER`가 아닙니다. 그 컬럼에는 어휘가 둘 섞여 있고(`OI-049`) 실제로 쓰이는 값은 `UNCLASSIFIED`(BE-013)와 `USER_INPUT`(TX-02)입니다. BE-019의 입력 지문도 `classification_source = 'USER_INPUT'`으로 조회하므로 `USER`로 넣으면 사용자가 등록한 예정이 Twin 변경 감지에서 빠집니다.

**2026-09-19 후속 승인 범위의 `affects_cash_balance = true`**: 사용자 예정은 앞으로 들어오거나 나갈 현금의 명시적 계획이다. POS 매출 발생과 달리 매출/비용 실적으로 추론하지 않는다. 기존 비용 지급과 중복 관계가 미확인일 때의 차단 및 명시적 대체 규칙을 따른다. `monthToDate` 실적은 `flow_status='OBSERVED'`만 세므로 오염되지 않는다.

### 반복 규칙

`cash_flow_event.recurrence_rule` JSONB에 저장합니다. 그 컬럼 주석이 "FR-DATA-012 사용자 등록 예정 수입/지출의 반복 규칙"입니다.

필드 이름을 `FIN-I01`의 `recurringFlows[]`에 맞췄습니다. 나중에 사용자 예정을 반복 흐름으로 낼 때 변환이 없습니다.

```json
{
  "frequency": "MONTHLY",
  "interval": 1,
  "dayOfMonth": 25,
  "effectiveFrom": "2026-10-01",
  "effectiveTo": null,
  "invalidDayPolicy": "LAST_CALENDAR_DAY"
}
```

`amount`·`direction`·`category`는 담지 않습니다. 이벤트 행의 컬럼에 이미 있고 두 곳에 두면 어느 쪽이 정본인지 모르게 됩니다.

MVP는 `MONTHLY`·간격 1·`LAST_CALENDAR_DAY`만 표현합니다. 다른 주기는 월간으로 바꾸거나 조용히 제외하지 않고 `400`으로 거절합니다 — `FIN-I01`이 같은 경우에 `409 TWIN_NOT_READY`를 내는 것과 같은 판단입니다.

**이 규칙은 `FIN-I01.recurringFlows`에 중복 전송하지 않는다.** V30부터 Twin 원장에 규칙을 동결하고
기준월부터 12개월 내 회차를 `futureCash`에 전개한다. 시작은 effectiveFrom(없으면 plannedAt),
종료는 effectiveTo 포함이며 없는 일자는 그 달 말일이다. KST 당일은 날짜 정밀도의 미래 계획으로
포함하고 지난 월간 회차는 이월하지 않는다. 과거 단건은 미해결 예정으로 계산을 보류한다.
과거 Twin의 planned_schedule NULL은 미수집이므로 현재 원장으로 채우거나 소급 계산하지 않는다.

### Twin 반영

등록·삭제 및 금액·날짜·분류 변경은 `TwinInputStateReader`의 입력 지문을 바꿉니다 — 그쪽 `flows` 성분에 `flow_status` 필터가 없어 `PLANNED`도 들어갑니다.
2026-09-19부터 `recurrence_rule`도 지문 대상이므로 반복 규칙만 변경한 경우도 새 입력으로 감지한다.

**새 Twin 버전이 자동으로 만들어지지는 않습니다.** `apseogage.twin.refresh.enabled` 기본 비활성은 유지합니다.
기존 TWIN-01의 사용자 명시 재생성 경로는 별도로 존재하지만, 예정 CRUD는 이를 자동 호출하지 않습니다.
재생성은 새 원장/규칙을 동결한다. 승인 가정과 지급 관계까지 준비되어야 계산 결과를 사용할 수 있다.

### 수정은 전체 교체

`TX-08`은 항목 전체를 다시 받습니다. 반복을 없애려면 `recurrence`를 빼고 보냅니다. 부분 수정을 두지 않은 이유는 "반복을 없앤다"와 "이번 요청에 반복을 안 보냈다"를 구분할 표식을 계약에 새로 만들어야 하기 때문입니다.

### 오류

| 상태 | 사유 |
|---|---|
| `400 VALIDATION_ERROR` | 금액 음수 · 예정일 누락 · MVP 밖 주기 · 발생일 1~31 밖 · 설명 255자 초과 |
| `404 RESOURCE_NOT_FOUND` | 없는 `plannedId` · 타 사업장/다른 매장 · **수집 거래(`OBSERVED`)를 지목** |
| `409 IDEMPOTENCY_KEY_REUSED` | 같은 등록 요청 키를 다른 내용에 재사용 |
| `409 PLANNED_CASHFLOW_REFERENCED` | 과거 Twin·감사 이력에 참조된 항목 삭제 시도. 분석 제외로 전환 안내 |

수집 거래를 지목한 경우도 `404`입니다. `403`으로 답하면 그 거래가 존재한다는 사실을 알려줍니다(NFR-007). 티켓의 "OBSERVED 원본 금액 변경은 차단한다"가 이 경로입니다.

---

## [TX-10] 이벤트 감사 추적 조회 (2026-09-16, S15P21A308-265 / BE-014)

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-001, FR-NORM-008, FR-NORM-011 |
| 관련 이벤트 | 없음 |

정규화 이벤트 한 건에서 **원본 소스·행·거래, 변환 규칙과 판, 사용자 확인 여부, 추정 신뢰도**를 역추적합니다. 계산에 쓰이는 값이 아니라 그 값이 어디서 왜 나왔는지를 답하는 계약입니다.

**`TX-01` 과 다릅니다.** `TX-01`은 목록이고 계산에 쓸 값을 냅니다. 이쪽은 단건이고 근거를 냅니다. 목록 응답에 원본 payload 위치와 변환 판까지 실으면 화면이 쓰지 않는 값이 매 행마다 나갑니다.

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/audit
```

`transactionId` 는 `cash_flow_event.public_id` 이며 접두사는 `cfe_` 입니다.

**경로의 `storeId` 는 범위 조건입니다.** 그 매장의 거래와 사업장 공용 거래(`store_id` 가 NULL — 사업자 공용 계좌, `TX-07` 예정)만 보입니다. 같은 사업장이라도 **다른 매장의 거래는 `404`** 입니다 (NFR-007). 공용 거래를 매장 지정 조회에서 빼면 매장 화면에서 공용 지출이 사라지므로 포함합니다 — `BE-018` 의 Twin 복사 규칙과 같습니다.

### 2. Response — 200 OK

| key | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| `eventId` | 이벤트 공개 ID | String | O |
| `eventType` | `cash_flow_event.event_type` 저장값 | String | O |
| `flowStatus` | `OBSERVED` \| `EXPECTED` \| `PLANNED` \| `SCENARIO` | String | O |
| `direction` | `IN` \| `OUT` | String | O |
| `amount` | 금액(원, 절댓값) | number | O |
| `occurredAt` / `expectedAt` | 발생·예정 시각 | String | X |
| `createdAt` / `updatedAt` | 이벤트 행의 생성·수정 시각 | String | O |
| `origin` | 원본 | Object | X |
| `origin.sourceType` | `cash_flow_event.source_type` | String | O |
| `origin.recordType` | `source_record.record_type` | String | O |
| `origin.dataSourceId` | 연결의 공개 ID | String | X |
| `origin.externalRecordId` | 제공자의 원문 식별자 | String | X |
| `origin.dedupBasis` | `EXTERNAL_RECORD_ID` \| `FINGERPRINT` | String | O |
| `origin.payloadLocation` | 원본 전문의 Object Storage 키 | String | X |
| `origin.payloadHash` | 원본 payload 의 SHA-256 | String | X |
| `origin.receivedAt` | 수집 시각 | String | O |
| `origin.occurredAt` | 원본의 발생 시각 | String | X |
| `origin.recordStatus` | `source_record.record_status` | String | O |
| `transformation.normalizerId` | 변환기 식별자 | String | X |
| `transformation.mappingVersion` | 매핑의 판 | number | X |
| `transformation.derivedOccurredAt` | 발생 시각이 파생값인가 | boolean | X |
| `classification.source` | `classification_source` 저장값 | String | O |
| `classification.confidence` | 추정 신뢰도 `0.0~1.0` | number | X |
| `classification.category` | 분류 | String | O |
| `classification.userConfirmed` | 사용자 확정 여부 | boolean | O |
| `classification.reviewStatus` | `NONE` \| `NEEDS_REVIEW` \| `REVIEWED` | String | O |
| `classification.version` | `classification_version` | number | O |
| `snapshots[]` | 이 이벤트가 얼려진 Twin 버전들 | Array | O |
| `snapshots[].twinVersionId` | 버전 공개 ID | String | O |
| `snapshots[].versionNo` | 버전 번호 | number | O |
| `snapshots[].frozenAt` | 복사 시각 | String | O |
| `snapshots[].amount` · `category` · `flowStatus` | 그 버전에 얼려진 값 | — | O |
| `snapshots[].classificationSource` · `classificationConfidence` · `userConfirmed` | 그 버전 시점의 감사 축 | — | X |

```json
{
  "eventId": "cfe_01JC1",
  "eventType": "BANK_TRANSACTION",
  "flowStatus": "OBSERVED",
  "direction": "OUT",
  "amount": 2500000,
  "occurredAt": "2026-09-05T09:12:00+09:00",
  "createdAt": "2026-09-05T09:20:11+09:00",
  "updatedAt": "2026-09-05T09:20:11+09:00",
  "origin": {
    "sourceType": "BANK",
    "recordType": "BANK_TRANSACTION",
    "dataSourceId": "ds_01JAV8",
    "externalRecordId": "txn_88213",
    "dedupBasis": "EXTERNAL_RECORD_ID",
    "payloadLocation": "raw/2026/09/05/txn_88213.json",
    "payloadHash": "9f2c...",
    "receivedAt": "2026-09-05T09:20:10+09:00",
    "occurredAt": "2026-09-05T09:12:00+09:00",
    "recordStatus": "NORMALIZED"
  },
  "transformation": {
    "normalizerId": "BANK_TRANSACTION",
    "mappingVersion": 1
  },
  "classification": {
    "source": "UNCLASSIFIED",
    "category": "UNKNOWN",
    "userConfirmed": false,
    "reviewStatus": "NEEDS_REVIEW",
    "version": 0
  },
  "snapshots": [
    {
      "twinVersionId": "snp_01JC9",
      "versionNo": 18,
      "frozenAt": "2026-09-05T10:00:00+09:00",
      "amount": 2500000,
      "category": "UNKNOWN",
      "flowStatus": "OBSERVED",
      "classificationSource": "UNCLASSIFIED",
      "userConfirmed": false
    }
  ]
}
```

### 3. 변환 규칙과 판

`transformation` 의 두 값은 `cash_flow_event.event_metadata` JSONB 에서 옵니다. 키 이름과 허용값의 정본은 [field-mapping §0.2](../../integration/field-mapping.md)입니다.

**이 값이 없는 이벤트가 있습니다.** BE-014 이전에 변환된 행과 사용자가 직접 등록한 예정(`BE-011`)입니다. backfill 하지 않습니다.

그때 `transformation` 은 **키를 유지한 `null`** 입니다 (§6). 빈 객체 `{}` 는 내지 않습니다 — `{}` 를 내면 "있는데 비어 있다"와 "없다"가 섞입니다. 이 키는 `null` 이거나 값이 다 찬 객체 둘 중 하나입니다.

정규 컬럼이 아니라 JSONB 키인 이유와, 나중에 컬럼으로 옮길 조건은 field-mapping §0.2 에 있습니다.

### 4. 원본 없는 이벤트

`origin` 이 **키를 유지한 `null`** 입니다 (§6). 사용자가 등록한 예정 수입·지출(`TX-07`)과 시나리오 이벤트는 `source_record` 없이 만들어집니다 (V9 부분 유니크의 대상 밖).

### 4.1 `null` 두 개를 구분하는 법

`origin` 과 `transformation` 이 둘 다 `null` 일 수 있어 받는 쪽이 헷갈릴 수 있습니다. **키마다 `null` 의 뜻이 하나로 정해져 있고**, 둘을 함께 보면 갈립니다.

| `origin` | `transformation` | 뜻 |
| --- | --- | --- |
| 값 있음 | 값 있음 | BE-014 이후에 변환된 수집 이벤트 |
| 값 있음 | `null` | 변환은 거쳤는데 **판을 모른다** — BE-014 이전에 변환된 행 |
| `null` | `null` | **변환기를 거치지 않은 이벤트** — 사용자 등록 예정(`TX-07`)·시나리오 |
| `null` | 값 있음 | 나오지 않습니다. 변환은 원본에서 시작합니다 |

`origin` 이 `null` 인 것은 언제나 "원본 행이 없다" 하나입니다 — `cash_flow_event.source_record_id` 가 NULL 이라는 사실이고 추정이 아닙니다.

### 5. 얼려진 감사 축

`snapshots[]` 는 최근 버전부터 **최대 20건**입니다. 버전 수에 상한이 없어서 자동 갱신이 켜지면(`apseogage.twin.refresh.enabled`, BE-019) 한 이벤트가 수백 버전에 복사될 수 있습니다. 오래된 쪽을 자르는 이유는 "최근에 무엇이 바뀌었나"가 감사 질문이기 때문입니다.

`snapshots[]` 는 `financial_twin_cash_flow` 에서 옵니다. 감사 축 넷은 두 마이그레이션이 나눠 넣습니다.

| 컬럼 | 추가한 곳 |
| --- | --- |
| `source_record_id` · `user_confirmed` | V17 (`BE-020`, S15P21A308-259) |
| `classification_source` · `classification_confidence` | V19 (`BE-014`) |

`copyCashFlows` 가 복사 시점 값을 넷 다 얼립니다.

**각 컬럼이 생기기 전 버전은 그 축이 NULL 입니다.** backfill 하지 않습니다 — 그 버전들의 당시 값을 복구할 근거가 없습니다. `BE-019`(V13·V14)와 `BE-006`(V16)이 같은 방식입니다.

`amount` · `category` · `flowStatus` 는 이전 버전에도 있습니다. 그쪽은 `BE-018` 이 처음부터 얼렸습니다.

### 6. 변환 실패 원본

이벤트가 만들어지지 않은 원본은 이 계약으로 조회할 수 없습니다. 이벤트 ID 로 찾는 계약이기 때문입니다.

변환에 실패한 원본은 `source_record.record_status = 'FAILED'` 로 남습니다. **그 값은 재시도를 멈추지 않습니다** — 미변환 판별 기준이 `record_status` 가 아니라 `cash_flow_event` 부재이기 때문입니다 (`OI-052`). 자세한 것은 field-mapping §0.3.

### 7. 오류

| 상태 | 사유 |
| --- | --- |
| `404 RESOURCE_NOT_FOUND` | 없는 `transactionId` · 타 사업장 |

타 사업장의 이벤트도 `404` 입니다. `403` 으로 답하면 그 거래가 존재한다는 사실을 알려줍니다 (NFR-007).

### 8. 체크리스트

- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  계좌번호 원문이 없는가 (NFR-006)
- [ ]  `origin` · `transformation` 이 없는 이벤트에서 **키가 남고 값이 `null`** 인가 (§6)
- [ ]  그 둘이 빈 객체 `{}` 로 나오지 않는가
- [ ]  감사 축 컬럼이 생기기 전 버전의 `snapshots[]` 감사 축이 NULL 인가
- [ ]  **같은 사업장 다른 매장의 거래가 `404`** 인가 (§1 경로의 `storeId` 가 범위 조건이다)


## [TX-11] 일반 거래 분류 제안 — 2026-09-21 승인

S15P21A308-320 / AI-007 · FR-NORM-008·009·011·013. 사용자 승인 범위는
[후속 Spec](../../specs/2026-09-21-general-transaction-classification-320.md)을 따른다.

`POST /businesses/{businessId}/stores/{storeId}/transactions/{transactionId}/classification-suggestion`
본문 없음. 인증/사업장·매장 권한 필수. 원장·Twin을 변경하지 않는 명시적 단건 요청이며 자동 재시도하지 않는다.
대상은 같은 매장의 제외되지 않은 OBSERVED BANK_TRANSACTION/POS_SALE이다.

```json
{"transactionId":"cfe_example","category":"SALES","confidence":1,"source":"MERCHANT_RULE","reason":"POS 매출 원본에 따른 매출 분류입니다. 계좌 입금과는 별개입니다.","needsConfirmation":true}
```

- category: TX-01 12종. confidence: 0..1. source: MERCHANT_RULE/AI_INTERPRETED/UNCLASSIFIED/USER_INPUT.
- reason: 비어 있지 않은 500자 이하 설명. needsConfirmation: 항상 true. 제안 선택은 저장이 아니며 TX-02로 사용자가 확정한다.
- 정보 부족/0.60 미만은 UNKNOWN/UNCLASSIFIED/0. 0.60~0.85는 낮은 신뢰도 안내. 신규 POS 정규화는 SALES/RULE로 시작하되 사용자 확정은 false.
- 기존 사용자 분류를 우선 반환한다. 과거 UNKNOWN POS는 이 요청으로 제안만 받으며 일괄 변경하지 않는다.
- 404 TRANSACTION_NOT_FOUND/RESOURCE_NOT_FOUND: 대상 없음/범위 밖. 409 CLASSIFICATION_SCOPE_CHANGED: AI 대기 중 근거 변경.
- 502 AI_SCHEMA_ERROR, 503 AI_UNAVAILABLE, 429 AI_RATE_LIMITED: 오류 안내 후 수동 분류 가능. 가짜 성공·빈 제안으로 숨기지 않는다.
