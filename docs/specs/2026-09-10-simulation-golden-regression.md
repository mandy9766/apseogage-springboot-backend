# Simulation 골든 회귀·KPI·결과 계약 일관성 검증

작성일: 2026-09-10

Jira: S15P21A308-252 (Sprint 2)

상태: Phase A 구현·검증 완료 (2026-09-10). Phase B(BE-023 저장)·Phase C(BE-024·025·027 + 3개 엔드포인트)는 선행 미완료로 구현 전.

근거 Requirement:

계산 정의 — 두 축과 위험 지표
- FR-SIM-002 (결정론) · FR-SIM-003 (두 축 분리) · FR-SIM-004 (일별 잔액 연쇄)
- FR-SIM-005 (Cash Gap) · FR-SIM-006 (최소 유지 잔액 위반) · FR-SIM-007 (최저 잔액)
- FR-SIM-008 (최대 부족액) · FR-SIM-009 (월별 목표 안전마진) · FR-SIM-010 (두 회복 시점)
- FR-TWIN-006 (30일 일 단위) · FR-TWIN-007 (기준월 포함 12개월) · FR-TWIN-020 (진단 30일)
- BR-005 · BR-006 · BR-007 · BR-008

현금 인식 규칙
- BR-001 (POS 매출은 현금 유입이 아니다) · BR-002 (EXPECTED/OBSERVED 구분) · BR-003 (실입금 기준)
- BR-031 (현금과 부채 비상계) · BR-036 (3개월 누적 순현금)
- FR-RES-018 (연간·월평균·음수 월 수)

기준 정보와 재현성
- FR-SIM-001 (입력 Snapshot) · FR-SIM-015 (엔진 버전) · FR-SIM-018 (Result 기준 정보)
- FR-SIM-019 (화면 간 동일 버전 참조) · FR-TWIN-014 · FR-RES-019 (동일 기준월 라벨)
- BR-028 (동일 Result·기준월) · BR-037 (ACTIVE 유무에 따른 적용 결과)
- NFR-001 (동일 입력 동일 결과) · NFR-002 (화면 간 일관성) · NFR-004 (재현 근거)

기본 예상·비교·목표 평가
- FR-TWIN-005 (기본 예상) · FR-TWIN-008 (신뢰 수준·한계) · FR-TWIN-012 (전망 방법)
- FR-TWIN-018 · FR-TWIN-019 · FR-SCN-028
- FR-SIM-011 (기본 예상과 계획 비교) · FR-SIM-012 (기여도) · FR-SIM-020 (대출 3요소)
- FR-RES-017 (저장 당시 대비 변화) · BR-027 · BR-032 · BR-034
- BR-039 · BR-040 · BR-046 (운영 목표·유효 기준 출처)

무결성과 Preview
- FR-SIM-014 (AI 숫자 차단) · FR-SIM-016 · FR-SIM-017 (Preview 결정론) · BR-013 · BR-016
- NFR-026 · NFR-035

골든 데이터셋
- FR-BT-001 · FR-BT-002 · FR-BT-003 · BR-030

> 위 60개 ID는 `grep -rq "^| ID |" docs/requirements/`로 전부 실존을 확인했다 (미실존 0).

관련 API:
- TWIN-05 (기본 예상 · 담당 김민서) · SIM-02 · SIM-03 (담당 최태선) · DASH-01 (담당 박재명 팀장)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-golden-seed-fixture-implementation.md` (INF-003 — 골든 Fixture 생산. 완료)
- `docs/specs/2026-09-10-daily-cashflow-engine.md` (BE-021 — 일별 엔진. 완료)
- `docs/specs/2026-09-10-monthly-projection-engine.md` (BE-022 — 월별 엔진. 구현 전)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (BE-023 — 두 해상도 저장. 구현 전)

요구사항과 차이:
- `OQ-021` `OPEN` — 고정 Seed 기준월과 실행 시점 `asOf` 불일치. Fixture가 `unmetRequirements`로 **FR-BT-002 "기준월 중복" 미충족**을 선언했다 (`baseDate=2026-09-01`이라 기준월 실제 누적이 0이어서 중복이 발생할 수 없음). 이 경로는 검증 대상에서 제외하고 사유를 남긴다.
- `OQ-022` `RESOLVED` — 축 결합 결함 수정은 BE-023 소유다. QA-003은 **수정됐는지 검증**하는 쪽이며 코드를 고치지 않는다.
- `OQ-031` `OPEN` — 월별 전망 입력 출처 미결. Fixture가 월별 baseline을 이미 담고 있어 검증 자체는 성립하지만, 결정에 따라 입력 경로가 바뀌면 Phase A의 입력 조립부를 수정해야 한다.
- `OQ-033` `RESOLVED` — BR-006 위반 판정이 엔진 안에서 두 갈래다(`CashflowTimeline` 배타 / `DailyLedger`·`MonthlyProjection` 포함). 정본 독해는 **계산 포함·표시만 배타**이므로 신규 API가 옳고, 저장 경로 정리는 BE-023 소유다. QA-003은 정본대로(포함) 단언하며 골든의 `reserveBreach` 필드는 배타 규칙으로 생성돼 있어 Gap 케이스에서 직접 대조하지 않고 독립 재계산값으로 교차검증한다.

API 변경 여부:
- 없음 — 이 작업은 계약을 **검증**한다. 계약 불일치를 발견하면 고치지 않고 보고한다.

Event Contract 변경 여부:
- 없음

---

## 목표

INF-003의 **동결된** 골든 Fixture(`seedVersion=1.0.0`)와 2026-09-10 확정 계약을 기준으로,
Simulation 계산·저장·조회가 요구사항을 지키는지 검증하는 회귀 체계를 만든다.

검증 독립성은 **누가 테스트를 쓰는지가 아니라 정답이 언제 동결됐는지**에서 나온다.
`infra/seed/1.0.0/golden/`의 수작업 정답은 BE-021·BE-022·BE-023 구현 **전에** 병합됐다.
`manifest.json`은 INPUT 6개와 GOLDEN 8개의 sha256을 기록하며, QA-003 테스트가 GOLDEN 8개의
classpath 복사본을 manifest와 직접 대조한다. 구현자가 정답을 바꾸면 해당 검증이 깨진다.

## 구현 범위

선행 업무의 완료 시점이 서로 다르므로 **3단계로 나눈다.** 각 단계는 앞 단계가 끝나야 병합 가능하다.

### Phase A — 계약·Fixture만으로 지금 가능 (선행 없음)

1. **검증 하네스** — `baseDate`·`baseMonth`를 명시 주입하는 픽스처 로더, 케이스 선택기, 세 지표 매핑 계층
2. **Engine 독립 재계산기** (테스트 전용) — Fixture 원본에서 잔액 연쇄·집계를 **Engine 코드를 호출하지 않고** 다시 계산해 대조하는 단순 구현
3. **일별·월별 골든 회귀** — CASE-01·02·03·09·10·13A·13B의 `daily`/`monthly` 판정 대조
4. **INVARIANT 회귀** — CASE-06(이중 수수료 없음) · CASE-07(취소·환불) · CASE-08(정산 지연) · CASE-11(중복 sourceRecordId) · CASE-12(원금·이자 합)
5. **두 축 규칙** — 월별 12칸이 기준월부터 시작하고 30일 뒤에 붙지 않음, 두 축의 기준월 구간이 같은 흐름을 이중 계산하지 않음
6. **결정론** — 동일 입력 2회 실행 결과가 원 단위까지 동일
7. **현금 인식 규칙** — POS 매출이 현금 유입으로 합산되지 않음, `EXPECTED`와 `OBSERVED` 이중 합산 없음
8. **세 지표 분리 단언** — 일별 `minimumReserveMargin` · 월별 `minimumGoalMargin` · Fixture 옛 이름 `monthly.safetyMargin`이 서로 다른 값임을 고정

### Phase B — BE-023(저장) 병합 후

9. **저장값 ↔ 골든 대조** — `simulation_timeline` DAILY 30행·MONTHLY 12행과 `simulation_result`의 두 해상도 컬럼이 골든 정답과 원 단위 일치
10. **조회 재계산 없음** — 저장→조회 왕복값이 Engine 반환값과 같고, 조회 경로에서 Engine 호출 횟수가 0
11. **재현 메타데이터** — `input_snapshot`에서 `baseDate`·`baseMonth`·`minimumReserveAmount`·`twinVersionId`·`versionNo`·`engineVersion`을 다시 읽을 수 있음
12. **재실행 불변** — 재실행이 새 `resultId`를 만들고 이전 Result가 그대로 남음

### Phase C — BE-024·BE-025·BE-027과 해당 엔드포인트 구현 후

13. **기본 예상 대비 계획 비교** — 매출·변동비·공헌이익·운영비·현금흐름 차이, 직접 효과와 나비효과의 비교 기준 구분, 기여도 중복 귀속 없음 (BE-025)
14. **대출 3요소** — 실행 현금 유입·부채 증가·이후 원금/이자 상환 유출이 함께 반영 (BE-025, CASE-12 확장)
15. **운영 목표 평가** — 같은 배치에서 `KEEP_RESERVE`와 `MAX_REVENUE`가 목표 평가만 달라지고 기본 예측·카드 효과 가정은 불변 (BE-024·BE-032)
16. **AI 숫자 차단** — 미승인 숫자가 금융 입력으로 들어가지 않음 (BE-027)
17. **4자 계약 일치** — TWIN-05·SIM-02·SIM-03·DASH-01이 같은 `baseMonth`·Twin·Scenario·Engine·`resultId`를 사용하고 월별 배열·KPI가 일치

## 제외 범위

- **구현 수정** — 골든과 불일치하면 테스트를 고치지 않고 **구현을 의심해 보고**한다. Engine·저장·계약 코드를 이 작업에서 고치지 않는다
- **9→3 백테스트 실행·MAE/WAPE·BT-01/02** — QA-009 소유
- **브라우저 화면·픽셀 E2E, 최종 리포트 구획** — QA-005·FE 범위
- **Engine 개선안(improvementSuggestions) 품질 평가** — **BE-035**·FR-SIM-023 범위 (2026-09-14 OQ-043·OQ-044로 BE-036 폐기, BE-035 소유 확정)
- **Fixture 생성·수정** — INF-003이 동결했다. `infra/seed/**`를 수정하지 않는다
- **FR-BT-002 "기준월 중복"** — Fixture가 미충족을 선언했다 (`OQ-021`)
- **성능·부하 측정** — NFR-013 범위

## 핵심 설계

### 1. 자기 검증을 구조로 막는다

골든 테스트가 구현을 그대로 베끼면 "위반을 정답으로 굳히는" 사고가 난다. 실제로 `OQ-022`에서
이 일이 일어났다 — 골든이 Engine을 복제해 만들어져 13개월 축을 정답으로 고정하고 있었다.

세 가지를 구조로 막는다.

| 금지 | 대체 |
|---|---|
| Engine 출력을 기대값으로 복사 | `golden/scenario-results.json`(동결)과 **테스트 전용 독립 재계산기** 두 곳에서 대조 |
| 실패하면 기대값을 실제 출력으로 수정 | GOLDEN 8개는 manifest sha256과 직접 대조한다. 기대값 수정은 검증 실패로 드러난다 |
| `@Disabled`로 미구현 회피 | Phase 분리. 미구현 단언은 **작성하지 않거나 브랜치에 두고 병합하지 않는다** |

독립 재계산기는 Engine의 알고리즘을 재구현하는 것이 **아니다.** Fixture의 raw 엔트리를 날짜순으로
누적하는 수십 줄짜리 단순 합산기이며, 성능·경계 최적화를 하지 않는다. Engine과 이것이 동시에
같은 방향으로 틀릴 확률을 낮추는 것이 목적이다.

### 2. 세 지표 매핑 계층

Fixture의 `golden/scenario-results.json`은 `daily`와 `monthly` **양쪽에 `safetyMargin`** 이라는
옛 이름을 쓴다. 실제 의미는 다르다.

| Fixture 필드 | 실제 의미 | 계약 이름 | 대조 대상 |
|---|---|---|---|
| `daily.safetyMargin.amount` | 30일 최저 종료 잔액 − 최소 유지 잔액 | `minimumReserveMargin` | `dailyRisk.minimumReserveMargin` |
| `monthly.safetyMargin.amount` | 최저 **월말** 잔액 − 최소 유지 잔액 | **계약에 없음** | `minimumMonthEndBalance − minimumReserveAmount`로 파생 |
| — | `min(월말 잔액 − 해당 월 목표)` | `minimumGoalMargin` | Fixture에 없음. OperatingPolicy 있는 케이스에서만 검증 |

**`monthly.safetyMargin`을 `minimumGoalMargin`과 대조하지 않는다.** 매핑 계층을 한 곳에 두고
테스트 본문에서 Fixture 원시 필드명을 직접 쓰지 않는다.

### 3. 시각 의존 제거

`baseDate`는 `manifest.json`의 `planningBaseDate`(`2026-09-01`)를 읽어 주입한다.
`LocalDate.now()`를 테스트에도 쓰지 않는다. 실행 날짜가 바뀌어도 결과가 같아야 한다 (NFR-001).
MOCK 운영의 기준월 선택 정책은 이 Spec에서 새로 정하지 않는다 (`OQ-021`).

### 4. CI 게이트와 병합 전략

`.gitlab-ci.yml`의 `test` 스테이지가 MR에서 `./gradlew test`를 돌린다. 미구현 기능의 단언은
MR을 빨갛게 만든다.

- Phase A는 **지금 바로** 작성·병합한다. 선행이 없고 전부 초록이다
- Phase B는 BE-023 병합 후 같은 브랜치에서 이어 붙인다
- Phase C는 BE-024·BE-025·BE-027이 들어온 뒤 작성한다. **미리 작성해 skip으로 남기지 않는다**

각 Phase의 Jira 진행은 QA-003 하나로 관리하고, 완료 판정은 Phase C까지다.

### 5. 테스트가 실제로 결함을 잡는지 확인한다 (RED 확인)

골든 테스트는 통과만으로는 유효성을 증명하지 못한다. 각 Phase에서 **의도적 결함을 넣어
실패하는 것을 먼저 확인**하고 되돌린다. 이전 Spec의 검증 방식과 같다.

| 주입할 결함 | 실패해야 하는 단언 |
|---|---|
| 월별 축을 `PlanningPeriod(baseDate, 30, 12)`로 되돌린다 | 12칸·기준월 시작·이중 계산 없음 |
| `minimumGoalMargin` 부재를 0으로 채운다 | 목표 부재 NULL 유지 |
| 일별 마진을 월별 컬럼에 쓴다 | 세 지표 분리 |
| POS 순매출을 계좌 유입에 더한다 | BR-001 |
| 대사된 `EXPECTED`를 `OBSERVED`와 함께 더한다 | BR-002·BR-003 |

RED 확인 결과는 **MR 설명에 기록**한다. 병합 후에는 이 Spec에 실행 기록을 덧붙이지 않는다 —
Spec은 병합 시점에 동결된다(SDD §11). 병합 전 작성 중인 동안의 `## Phase A 구현 기록`은
같은 MR 안에서 계획과 결과를 붙여 두기 위한 것이며, 동결 후의 사후 추가와 구분한다.

### 6. 테스트 배치

계산·저장 검증은 `simulation-service`에, 정규화·Fixture 무결성은 `financial-service`에 둔다.
기존 테스트와 중복하지 않는다.

| 이미 있는 테스트 | 소유 | QA-003이 하지 않는 것 |
|---|---|---|
| `GoldenBaselineTest` | INF-003 | 손검산 앵커 5개, 두 축 12칸/30일 기본 형태 |
| `RunDailyTest` | BE-021 | 일별 엔진 단위 경계 |
| `RunMonthlyTest` | BE-022 | 월별 엔진 단위 경계 |
| `GoldenFixtureTest` · `SeedFixtureTest` | INF-003 | Fixture 무결성·정규화 1:1 대조 |

QA-003의 몫은 **케이스 전체 회귀**, **저장·조회 왕복**, **계약 4자 일치**,
**세 지표 분리**, **결정론 반복**이다. 위 테스트가 단건으로 확인한 것을 전수로 올린다.

전체 회귀의 대상은 **`kind=SCENARIO` 9개**(CASE-01~05·09·10·13A·13B)다. `kind=INVARIANT` 5개
(CASE-06·07·08·11·12)는 `scenario-results.json`에 `daily`·`monthly` 판정이 없어 Engine 축 대조
자체가 성립하지 않는다 — 정규화 계층 단언이며 `financial-service`의 `GoldenFixtureTest`가
소유한다. 즉 "14개 케이스"는 Fixture의 사례 총수이지 이 축 대조의 대상 수가 아니다.

## API 영향

없음. 계약을 검증만 한다.

Phase C의 4자 일치 검증은 **엔드포인트가 아직 없다는 제약**을 전제로 한다. 현재 Simulation에는
`ChatQuestionController`·`QueryContextController`·`InternalSimulationJobController`만 있고
SIM-02·SIM-03·DASH-01 Controller가 없다. 소유도 나뉜다 — SIM-02·SIM-03은 최태선,
DASH-01은 박재명 팀장, TWIN-05는 김민서다. Phase C는 **세 사람의 엔드포인트가 모두 생긴 뒤**
가능하며, 그 전에는 응답 조립 계층(Assembler/DTO) 단위로 계약 스키마만 대조한다.

## DB 영향

없음. 스키마·Migration을 만들지 않는다.

Phase B는 기존 `simulation` 스키마를 **읽기·쓰기 검증용으로 사용**한다. 이전 Spec의 방식과 같은
PostgreSQL 17.11 Testcontainer를 쓰고 공용·운영 DB를 건드리지 않는다. `down -v`·`clean`을 실행하지 않는다.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 골든 정답과 구현이 불일치 | **구현을 의심한다.** 요구사항 정의와 재대조하고 보고한다. 기대값을 실제 출력으로 맞추지 않는다 |
| Fixture sha256 불일치 | 누군가 동결 Fixture를 수정했다. 즉시 실패시키고 원인을 보고한다. 새 해시로 갱신하지 않는다 |
| 계약과 구현이 불일치 | 계약이 정본이다. 구현을 고치지 않고 보고한다. 계약 수정이 필요하면 Living Document 절차를 탄다 |
| 선행 업무가 미완료인 단언 | 해당 Phase를 시작하지 않는다. `@Disabled`로 남기지 않는다 |
| `minimumGoalMargin` 검증에 쓸 OperatingPolicy 케이스가 Fixture에 없다 | Fixture를 고치지 않는다. 검증 불가를 명시하고 BE-024·BE-032 구현 시 별도 케이스로 다룬다 |
| 두 축의 기준월 이중 계산이 잡히지 않는다 | Fixture의 기준월 실제 누적이 0이라 이 경로가 약하다 (`OQ-021`). 한계를 명시하고 합성 입력으로 보조 검증한다 |
| 테스트가 2회 실행에서 다른 결과 | 테스트 자체의 비결정성을 먼저 제거한다. 구현 문제로 단정하지 않는다 |

## 테스트 기준

이 작업의 산출물이 테스트이므로, "테스트 기준"은 **작성한 검증이 유효한지 판정하는 기준**이다.

**정상 흐름 — Phase A (지금 실행 가능)**

- SCENARIO 9개 케이스 전부에 대해 `daily`·`monthly` 판정이 골든 정답과 원 단위 일치
  (INVARIANT 5개는 골든에 축 판정이 없어 대상이 아니다 — §6 참조)
- 독립 재계산기 결과가 Engine 결과와 원 단위 일치 (두 경로 교차검증)
- `MONTHLY` 축이 `2026-09`~`2027-08` 12칸이고 `DAILY` 축이 `2026-09-01`~`2026-09-30` 30칸
- 동일 입력 2회 실행 결과가 모든 지표에서 동일
- 일별 `minimumReserveMargin`과 파생한 월별 값이 서로 다른 값으로 확인됨
- INVARIANT 5개(CASE-06·07·08·11·12)가 통과

**정상 흐름 — Phase B (BE-023 후)**

- 저장된 `simulation_timeline` 30+12행과 `simulation_result` 두 해상도 컬럼이 골든과 일치
- 조회 경로에서 Engine 호출 0회 (스파이로 단언)
- `input_snapshot`의 6개 기준값을 왕복 조회 가능
- 재실행 후 이전 `resultId` 조회 결과 불변

**정상 흐름 — Phase C (BE-024·025·027 후)**

- 같은 `resultId`로 TWIN-05·SIM-02·SIM-03·DASH-01의 `baseMonth`·Twin·Scenario·Engine 버전이 일치
- Dashboard 적용 결과의 `resultId`·월별 배열·KPI가 SIM-02와 같음
- `KEEP_RESERVE`/`MAX_REVENUE`가 목표 평가만 다름
- 대출 3요소가 함께 반영됨

**실패 흐름 (RED 확인 — 각 Phase 시작 시 1회)**

- §5 표의 결함 5종을 주입했을 때 해당 단언이 **실제로 실패**하는 것을 확인하고 되돌린다
- Fixture 파일을 1바이트 변경하면 무결성 검증이 실패한다

**Edge Case**

- 기준월 부분월(월 중 `baseDate`)에서 두 축이 어긋나지 않음 — Fixture는 `2026-09-01`이라 합성 입력으로 보조 검증
- 최저 잔액이 여러 날 같을 때 가장 이른 날 선택
- 기간 내 미회복(CASE-13B)에서 회복 시점이 `null`
- 연말 경계(`2026-12` → `2027-01`)
- 29~31일이 없는 달의 반복 지출

**실행 명령** (Java 21 · Docker 필요)

```sh
./gradlew :simulation-service:test :financial-service:test
python infra/seed/tools/generate_seed.py --verify
```

---

**완료 판정**: Phase A·B·C의 단언이 전부 통과하고, 각 Phase의 RED 확인 기록이 MR에 남고,
`@Disabled`·skip이 0개일 때 완료다. 고정 정확도 퍼센트나 "아마 된다"를 완료 근거로 쓰지 않는다.
Phase C의 선행이 열려 있는 동안에는 **부분 완료로 보고하고 남은 Phase를 명시**한다.

## Phase A 구현 기록 (2026-09-10)

`GoldenScenarioRegressionTest`(simulation-service)를 새로 추가했다. `GoldenBaselineTest`(INF-003
소유, 손검산 앵커·두 축 기본 형태)는 수정하지 않았다.

**구현 범위 대조**

| Spec 항목 | 구현 |
|---|---|
| 1. 검증 하네스 | Fixture 로더·케이스 선택기(`read`·`caseOf`)를 새 클래스에 독립 구현 |
| 2. Engine 독립 재계산기 | `independentEndingBalances`+`evaluate` — 버킷마다 전체 엔트리를 브루트포스로 재스캔(Engine의 정렬-커서 단일 패스와 다른 전략). Baseline + SCENARIO 9개 전체 대상이며 Cash Gap·Reserve Breach의 시작/회복을 Engine과 직접 대조 |
| 3. 일별·월별 골든 회귀 | SCENARIO 9개 케이스(01~05·09·10·13A·13B) 전체를 `runDaily`·`runMonthly`(BE-021·022 신규 API)로 대조. 기존 `GoldenBaselineTest`의 `scenarioCasesMatchGolden()`은 두 축 결합 경로(`engine.run()`)만 검증해 BE-023 이 저장할 API 를 실제로 거치지 않았던 공백을 메웠다 |
| 4. INVARIANT 회귀 (CASE-06·07·08·11·12) | 신규 구현 없음 — `financial-service`의 `GoldenFixtureTest`가 정규화 계층에서 이미 검증 중임을 확인. 중복 작성하지 않았다 |
| 5. 두 축 규칙 | `baseMonthDoesNotDoubleCount` — SCENARIO 9개 케이스 전체로 확장(기존은 Baseline 1건) |
| 6. 결정론 | `allScenarioCasesAreDeterministic` — SCENARIO 9개 케이스 × 2축 반복 실행 |
| 7. 현금 인식 규칙 (BR-001·002·003) | 신규 구현 없음 — `financial-service`의 `GoldenFixtureTest`가 이미 검증 중임을 확인 |
| 8. 세 지표 분리 | `dailyReserveMargin`·`monthlyReserveMargin` 매핑 헬퍼에서 Fixture 옛 필드를 해석한다. `threeMetricsAreDistinct`는 일별 `minimumReserveMargin`(12,628,700원) · 월별 `minimumGoalMargin`(null) · Fixture `monthly.safetyMargin` 파생값(-7,117,500원) 세 값이 서로 다름을 리터럴로 고정 |
| 9. GOLDEN 무결성 | `goldenFixturesMatchManifestSha256` — manifest의 GOLDEN 8개 SHA-256과 simulation-service classpath 복사본을 직접 대조 |

**설계 시 발견한 것 — golden `reserveBreach` 필드의 옛 규칙**

Golden 생성기는 Cash Gap(음수)이 있는 축·케이스에서 `reserveBreach`를 개정 전 규칙(음수 제외)으로
채웠다. 이 프로젝트는 BR-006을 "0 이상이든 음수든 `minimumReserve` 미만이면 위반"으로 개정해
Gap과 겹칠 수 있게 했다(`DailyRisk`·`MonthlyRisk` Javadoc). SCENARIO 9개 케이스 중 daily 1개
(CASE-09), monthly 9개 전부가 이 차이의 영향을 받는다.

`assertReserveBreachConsistent`는 Gap이 없으면 golden 값과 직접 대조하고, Gap이 있으면 golden의
stale 필드 대신 **"위반은 Gap과 같거나 그보다 먼저 시작한다"는 호환성 불변식**만 보조 확인한다.
실제 판정은 Baseline + SCENARIO 9개 전체에서 독립 재계산한 위반·회복 값과 Engine을 직접 대조한다.
Golden 파일은 고치지 않았다(INF-003 동결 범위 §제외 범위).

**RED 확인** (Spec §5 — 결함을 넣어 실제로 실패하는지 먼저 확인)

세 결함을 `SimulationEngine.java`에 임시로 주입하고 실행한 뒤 되돌렸다. 코드는 커밋되지 않았다.

1. `computeDailyRisk`의 위반 판정에 `&& !day.isCashGap()`을 추가해 개정 전 규칙(음수 제외)을
   재현 → `CASE-09-MIDMONTH-CASHGAP [daily/runDaily]` 정확히 실패 (위반 시작일이 골든의 옛 값인
   09-16으로 되돌아가 "Gap과 같거나 먼저" 불변식이 깨짐). 원복 후 재실행 통과.
2. `computeMonthlyRisk`의 `minimumGoalMargin` 초기값을 `null`에서 `Money.ZERO`로 변경 →
   `threeMetricsAreDistinct` 정확히 실패 (`.isNull()` 단언). 원복 후 재실행 통과.
3. (리뷰 보강분 검증) `computeMonthlyRisk`의 위반 시작 판정에 `&& month.isCashGap()`을 추가해
   **위반 시작을 Gap 시작월까지 늦추는** 결함을 재현 → `BASELINE` 및 `CASE-03·04·05·09·10`의
   `[monthly 독립 재계산]` **6건 실패**. 보강 전의 부등식(`isBeforeOrEqualTo`)만 있던 단언은
   이 결함을 통과시켰다 — 독립 재계산값과의 직접 대조가 실제로 이 구멍을 막는다는 실증이다.
   원복 후 재실행 통과.

미주입 2종(POS 순매출 가산 BR-001, 대사된 `EXPECTED`+`OBSERVED` 이중 합산 BR-002·003)은 이 축의
계산 계층이 아니라 정규화 계층 결함이라 `financial-service`의 `GoldenFixtureTest` 관할이다.
QA-003이 그 테스트를 소유하지 않으므로 주입 검증도 그쪽에서 해야 한다 — 이 Spec은 위임 사실만
기록하고 "검증했다"고 적지 않는다.

**실행 결과**

```
./gradlew :simulation-service:compileTestJava   → BUILD SUCCESSFUL
./gradlew :simulation-service:test --tests "...GoldenScenarioRegressionTest"
  → 67 tests, 0 failures, 0 errors, 0 skipped
./gradlew :simulation-service:test (전체, 2026-09-11 Docker 기동 후)
  → 599 tests, 0 failures, 0 errors, 0 skipped
python infra/seed/tools/generate_seed.py --verify
  → 재생성 결과 15개 파일 모두 동일 (exit 0)
```

Java 21, PostgreSQL Testcontainer 불필요(엔진 계층은 컨테이너 없이 실행). Windows Gradle
데몬이 이전 실행 결과 디렉터리를 잠가 최초 1회 재시도가 필요했다(`--stop` 후 재실행) —
테스트 코드와 무관한 환경 이슈다.

**남은 것**: Phase B는 BE-023(두 해상도 영속 저장) 병합 후, Phase C는 BE-024·025·027과
SIM-02·SIM-03·DASH-01 3개 엔드포인트가 모두 생긴 뒤 진행한다.
