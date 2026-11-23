# twin/ — Financial Twin

| | |
|---|---|
| 서비스 | `financial-service` |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-001, FR-TWIN-002, FR-TWIN-003, FR-TWIN-004, FR-TWIN-008, FR-TWIN-009 · FR-DATA-019, FR-DATA-020, BR-031 |

## 이 폴더가 책임지는 것

1. Twin 은 **버전이 있는 스냅샷**이다. 과거 버전을 덮어쓰지 않는다.
2. **매장당 Twin 은 하나다** (기획서 §77). 매장이 없는 사업장은 **사업자당 공용 Twin 하나**를 갖는다 — V12 가 `store_id` 를 NULL 허용으로 바꾸고 부분 유니크 둘로 나눴다 (OI-040). `store_id IS NOT NULL` 이면 `(store_id)`, `NULL` 이면 `(business_id)` 다.
2. `GET /internal/twins/{businessId}/versions/{twinVersion}` 로 Scenario 에 제공한다.
3. **1 SimulationRun = 1 Twin Snapshot** — 한 Run 안에서 후보마다 다시 주지 않는다 (CLAUDE.md 6).
4. Twin 이 갱신되면 `FINANCIAL_TWIN_UPDATED` 를 발행한다.

## 담당 테이블

- `FINANCIAL_TWIN`
- `FINANCIAL_TWIN_VERSION`
- `FINANCIAL_TWIN_CASH_FLOW`
- `FINANCIAL_TWIN_PATTERN`
- `FINANCIAL_TWIN_ASSUMPTION`

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `domain/` | 업무 규칙과 상태. 프레임워크에 의존하지 않는 쪽을 지향한다. |
| `application/` | 유스케이스 조립 · 트랜잭션 경계. 여기서 `@Transactional` 을 건다. |
| `infrastructure/` | JPA Repository · 외부 API · Kafka Producer 등 바깥과 닿는 코드. |
| `presentation/` | Controller · Request/Response DTO. 도메인 객체를 그대로 노출하지 않는다. |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
여기에 적는 것은 *코드를 읽어도 알 수 없는 것* — 요구사항 ID, 업무 규칙, 소유 범위다.

## 지금 상태 (2026-09-16 · BE-019)

동일 범위 생성은 잠금·재시도로 직렬화하고 같은 생성 키는 당시 버전을 재사용한다.
배치 입력 비교는 변경이 있을 때만 새 버전을 만든다. 원본 정규화·사용자 분류·확정 반복비
변경을 순회 시점의 하나의 Snapshot으로 묶으며 중간 모든 DB 상태의 CDC는 아니다.
현재 원본을 읽어 과거 예상 흐름의 출처를 바꾸지 않는다. 비식별 계좌별 잔액 근거도 보존한다.
매장 버전은 Outbox를 함께 저장하며 공용 Twin은 가짜 storeId로 이벤트를 만들지 않는다.
자동 갱신은 api/batch 모두 기본 비활성이다. 자동 재평가의 FIN-I01 시스템 인증 계약과 실제
연결을 검증한 뒤 batch에서 명시적으로 활성화한다. 사용자 ID를 임의로 만들지 않는다.
공개 Twin API와 자동 재평가 시스템 인증의 미결 범위는
`docs/specs/2026-09-16-twin-version-management-be019.md`를 따른다.

## BE-018 구현 이력 (2026-09-15)

Twin 을 만드는 코드가 생겼다. `TwinVersionWriter` 가 Twin 행 확보 · 버전 INSERT · 현금흐름
스냅샷 복사를 한 트랜잭션으로 한다. 현금 합계는 소유 확인된(`VERIFIED`) 계좌 잔액의 합이고
합계와 계좌별 구성 내역을 같이 만들어 둘이 어긋날 수 없게 했다 (FR-DATA-019).

~~**부채 잔액은 NULL 이다.** `loan_account` 에 적재하는 코드가 서비스 전체에 없다 (BE-006
미착수).~~ → BE-006 에서 해소됐다. 아래 참고. 0 으로 채우면 "부채가 없다" 로 읽혀 BR-031 의
취지와 반대로 작동한다는 판단은 그대로 유지된다.

**버전을 언제 만들지는 여기서 정하지 않는다.** 명시적 호출뿐이고 스케줄러가 없다.
`generation_reason` 다섯 값이 "사건이 계기" 라는 뜻이고, 무엇이 사건인지 판정하는 것은
기획서 §72 `material_change_triggers` 와 함께 **BE-019** 범위다.

`FINANCIAL_TWIN_UPDATED` 발행도 아직 없다 — 위와 같은 이유로 BE-019 와 함께 붙인다.

## BE-006 구현 이력 (2026-09-16)

부채가 이 폴더에 들어왔다. `DebtBalanceReader` 가 `CashBalanceReader` 와 짝이고,
`TwinVersionWriter` 가 `debt_balance` 를 채운다.

**현금과 부채를 섞지 않는다** (BR-031 · FR-DATA-020). 두 Reader 가 서로 다른 테이블만 읽고
(`financial_account` · `loan_account`) 합산 결과도 다른 컬럼으로 간다
(`current_cash_balance` · `debt_balance`). 스냅샷 컬럼도 따로다
(`account_balance_snapshot` · `debt_snapshot`). 한 자리에 섞으면 상계하지 않는다는 규칙이
저장 구조에서부터 흐려진다.

**NULL 과 0 은 뜻이 다르다.** 부채 소스가 연결되지 않았으면 NULL("모른다")이고, 연결돼
있는데 부채가 0건이면 0("확인했고 없다")이다. `DebtBalanceReader` 가 `loan_account` 행 수만
보지 않고 `data_source` 에 `LOAN` 소스가 있는지를 함께 보는 이유다. `limitations` 가 그
구분을 문장으로 말한다.

**부채 구성 내역은 버전에 고정된다.** V16 의 `debt_snapshot` 을 읽고 현재 `loan_account` 를
다시 읽지 않는다 (FR-TWIN-004). V14 의 `account_balance_snapshot` 과 같은 원칙이다.
V16 이전 버전은 `debtSchedule` 키를 내지 않는다 — `409 TWIN_NOT_READY` 로 막지 않는 이유는
빈 배열이 아니라 키 부재라 오해가 없고 나머지 필드는 전부 정상이기 때문이다.

**원금·이자 분리를 만들지 않는다.** 상환 방식별 상각 규칙이 계약에 없고
`repayment_type` 이 enum 이 아닌 자유 문자열이다. 12개월 전개는 `monthlyBaseline` 을 만드는
**BE-020** 이 같은 서비스 안에서 한다 (OQ-031).

매장이 둘 이상이면 공용 부채가 중복 계상된다 (OI-058). 현금 쪽 공용 계좌와 같은 한계이고
배분 규칙이 계약에 없어 만들지 않는다.
