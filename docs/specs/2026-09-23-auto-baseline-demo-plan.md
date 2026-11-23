# 현실적인 카페 원장과 자동 기본 예상 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 24개월의 서로 대사 가능한 카페 원본을 수집해 필수 가정 확인 없이 향후 12개월 기본 예상과 카드 시뮬레이션을 실행한다.

**Architecture:** Financial이 근거와 자동 추정 입력을 동결하고 Simulation이 기존 엔진으로 계산한다. 기존 공개 수집·분석 요청과 이벤트를 재사용하고 Gateway/Frontend는 범위·버전·출처를 보존한다.

**Tech Stack:** Java 21/Spring/Jackson 3/PostgreSQL/Gradle, TypeScript/React/Vitest, Python 표준 라이브러리 Seed 생성·검증.

**Spec:** [승인 설계](2026-09-23-auto-baseline-demo-design.md).

## 실행 상태 — 2026-09-24

아래 체크리스트는 최초 계획이다. 실제 실행·검증과 조정 범위는 [검증 기록](../verification/2026-09-23-auto-baseline-demo.md)을 따른다.

- Task1~6: 원장·자동 입력·수집 근거·예측 후보·현금 일정·선택 편집을 구현하고 기능별 테스트와 독립 리뷰를 수행했다.
- Task7: 공개 수집→가정 PUT 없이 자동12개월→정상 카드 실행, 기존 이상변화 E2E 각각2/2 통과. 브라우저에서 선택 수정과 지원 카드의 최종 결과까지 확인했다. 전체 Financial2,405·Gateway625·Simulation2,028개 실패0(기존 수동 벤치마크2개 생략).
- Task8: 요구사항·API·소유권·원장·시연 절차를 연결했다. 최종 검증 결과와 미완료 범위를 계속 갱신한다. 커밋·푸시·배포는 하지 않았다.
- 계획 조정: 카드의 자동 `costLink` 재료비 연동과 별도 `SETTLEMENT_DELAY`는 기존 엔진 미지원이 확인돼 새 엔진 구현으로 확대하지 않았다. 기본 예상의 변동비·원본 지급 일정과 명시적인 카드 추가 비용·분할 지급을 검증했다. 작년 실제 비교/AI 설명 등 결과의 모든 구획이 채워졌다는 의미가 아니다.

## Global Constraints

- 기준 Develop `15515996`, 기존 수정 없는 별도 worktree. 아직 detached HEAD이며 커밋·푸시 권한 없음.
- 발행된 Seed 1.0.0/1.1.0/2.0.0 불변. 신규 기본 버전은 2.1.0; 실행 시점 변형은 별도 manifest/hash로 식별.
- 운영 데이터 변경·배포·Jira 변경 없음. 로컬 격리 DB/사업장만 사용한다.
- 합성 자료 표시, 원 단위 결정론, 최소 유지 잔액 최초 동결, 실제와 예상 분리, GET 부작용 금지.
- 과거 schema1/2 읽기·사용자 승인 API 유지. 자동값을 사용자 승인으로 기록하지 않는다.
- 고정 아키텍처·기존 화면 구조·ACTIVE 자동 재평가 설정 보존.
- 실제 개인/상점/계좌 식별자·API 비밀정보 사용 금지. 합성 금융 조건은 실제 금융사 약관으로 표현하지 않는다.

## Review Focus

1. 월말 미청구 카드가 다음 달 청구/계좌 지급으로 넘어갈 때 중복이나 누락이 없어야 한다 — Task 1/3/5.
2. 같은 매출이 POS·배달·은행 정산에 존재해도 매출은 한 번이어야 한다 — Task 3/7.
3. 자료 없는 휴무와 진짜 결측을 구분하고 장기 미수집 이후 0원 예상을 만들지 않아야 한다 — Task 4/5.
4. 입력 수정·사업장 전환 중 늦은 계산 결과는 이전 Twin에만 남고 현재 화면을 덮지 않아야 한다 — Task 2/6.
5. 기존 사용자 승인 만료/부분 확인과 자동 추정을 섞을 때 가짜 승인이나 누락된 세금 0원이 생기면 안 된다 — Task 2/5.

## 파일 영역 표기

아래 `FIN`, `SIM`, `GW`는 각각 `backend/{financial-service,simulation-service,gateway-api}/src/main/java/com/ssafy/apseogage/{financial,simulation,gateway}`이다. 테스트는 대응 모듈의 `src/test/java`와 같은 패키지 구조를 따른다. 실제 변경 전 하위 AGENTS와 관련 FR/API/Event를 읽는다.

## Task 1 — 대사 가능한 카페 원장 2.1.0

**Files:** 신규 `infra/seed/tools/cafe_seed_210.py`, `generate_seed_210.py`, `test_seed_210.py`, `infra/seed/hand-check/2.1.0.md`, 생성물 `infra/seed/2.1.0/`. 기존 생성기는 수정하지 않는다.

**Interfaces:** `build_ledger() -> dict[str, dict]`와 `build() -> dict[str, bytes]`; 기존 raw 파일의 의미/필드 유지. 신규 `raw/business-evidence.json`에 합성 사업장 범위·세금 고지·카드 결제 조건·채널 정산 조건을 넣고 INPUT manifest에 포함한다. 정답은 golden에만 둔다.

- [ ] 실패 테스트 작성: 24개월/결정론/발행 버전 해시 불변/월별 청구/월 경계/계좌 잔액.

```python
ledger = build_ledger()
bank = {r['sourceRecordId']: r for r in ledger['raw/bank-transactions.json']['transactions']}
transactions = ledger['raw/held-card-transactions.json']['transactions']
for bill in ledger['raw/held-card-bills.json']['bills']:
    included = [t for t in transactions if t.get('billRef') == bill['sourceRecordId'] and t['status'] == 'APPROVED']
    assert bill['totalAmount'] == sum(t['amount'] for t in included)
    if bill['status'] == 'PAID':
        assert bank[bill['bankPaymentRef']]['amount'] == bill['totalAmount']
```

- [ ] `python -m unittest discover -s infra/seed/tools -p test_seed_210.py`로 미구현 실패 확인.
- [ ] 고정 난수·날짜로 주문 수와 객단가에서 일매출 생성. 주말/여름/휴무/취소와 재현 가능한 변동 반영. 입금은 채널별 정산에서 생성.
- [ ] 재료는 발주일·포장 단위·구매량·단가로 생성. 임대료/급여는 고정비, 공과금은 계절 변동, 장비/수리는 일회성. 카드는 월 마감·익월 결제하고 실제 지급에만 계좌 기록 생성. 마지막 미청구/미지급 보존.
- [ ] 고객 카드매출과 사업용 카드지출 ID 구분. 합성 세금 고지·대출 조건을 입력 자료로 생성. 잔여 원금·이자·사업주 인출·내부이체 구분 검증.
- [ ] 테스트 통과 후 생성하고 `--verify`로 바이트 일치 확인. 생성기와 독립된 수식으로 하루 매출·청구·정산·월말 잔액 수작업 검증. 목표 잔액에 맞춘 보정 거래 금지.

## Task 2 — 자동 입력 출처·동결 계약

**Files:** 신규 `FIN/twin/domain/FrozenEstimatedBaseline.java`, `AssumptionEvidence.java`; 수정 `TwinBaselineRepository.java`, `TwinBaselineWriter.java`, `TwinViewService.java`, `SIM/baseline/application/BaselineFrozenInput.java`, `SIM/engine/infrastructure/ApprovedBaselineInputAdapter.java`, `GW/twin/BaselineComposition.java` 및 관련 DTO.

**Interfaces:** 새 wire는 `inputVersion:3`, `estimatedBaseline`에 `assumptionVersion, modelVersion, asOf, userId, requestId, minimumReserveAmount, readiness, futureCash, evidence`. `evidence` 항목은 `itemId, origin, method, sourceRefs, limitations`. 출처는 SYSTEM_ESTIMATED/SOURCE_DOCUMENTED/USER_CONFIRMED. 기존 schema2 `approvedBaseline`은 유지하고 양쪽 동시 지정은 거절.

- [ ] schema3 파싱·재시도 해시·승인자 위조 거절·잘못된 scope/version/reserve 거절 실패 테스트 작성.

```text
schema3 + estimatedBaseline + no approvedByUserId -> valid
schema3 + estimatedBaseline + approvedBaseline -> reject
same frozen body twice -> same hash
different business/store/version/reserve -> reject
schema1/schema2 historical fixture -> previous result unchanged
```

- [ ] `./gradlew :financial-service:test --tests '*BaselineProvenanceTest' :simulation-service:test --tests '*BaselineProvenanceSerializationTest' :gateway-api:test --tests '*BaselineCompletionGatewayTest'`로 실패 확인.
- [ ] JSONB 새 envelope 저장·읽기 분기 추가. 기존 행·과거 JSON 불변. 승인/추정 입력은 공통 계산 값으로 변환하되 승인 메타데이터 공유 금지.
- [ ] 최초 요청자/최소 잔액을 Twin 문맥에서 동결. GET 생성 금지. 재시도는 동결 입력만 사용하고 schema1/2 회귀 포함 통과 확인.

## Task 3 — 원본 공개 수집·근거 저장

**Files:** `FIN/integration/infrastructure/seed/SeedDatasets.java`, `SeedFixtureLoader.java`, `SeedHeldCardData.java`, `FIN/heldcard/application/HeldCardEvidenceWriter.java`, `FIN/twin/infrastructure/BaselineInputReader.java`; 신규 `FIN/twin/infrastructure/BaselineEvidenceReader.java`, `FIN/integration/infrastructure/seed/SeedBusinessEvidence.java`. 기존 정규화·정산 writer를 재사용하고 결과 직접 삽입 금지.

**Interfaces:** `BaselineEvidenceReader.read(TwinScope scope, Instant asOf) -> BaselineEvidence`; 신규 `FIN/twin/domain/BaselineEvidence.java`에 분류된 구매·청구/지급 연결·정산 조건·확정 예정·수집 기간/범위/출처 저장. 범위 밖이나 asOf 이후 관측 금지.

- [ ] 2.1.0 선택→공개 계좌/카드 수집→같은 범위 근거 읽기, 재수집 중복 0·타 사업장 조회 0을 DB 실패 테스트로 작성.
- [ ] 정산 INPUT은 기존 정규화·예정/실제 입금 대사 경로 사용. 금액만 아니라 제공자 ID/계좌/기간/통화/방향 검증. 불명확하면 미대사 유지.
- [ ] 문서 근거를 서비스 소유 입력 기록에 저장. 필요한 migration은 작성 직전 기존 번호/예약을 확인해 미사용 번호 사용. 발행된 migration 수정 금지.
- [ ] `./gradlew :financial-service:test --tests '*Seed210*' --tests '*HeldCardSeedProvenanceTest' --tests '*BaselineEvidence*'` 통과 확인. POS/배달/정산 매출 삼중 합산·카드 청구 이중 합산 방지 테스트.
- [ ] 공개 경로에서 수집되지 않은 근거는 완료로 표시하지 않는다. 내부 API 직접 호출/결과 DB 삽입을 공개 E2E 성공에 포함하지 않는다.

## Task 4 — 季節売上候補

**Files:** 신규 `FIN/twin/domain/SeasonalRevenueModel.java`, 수정 `RevenueModels.java`, `RevenueForecaster.java`; 테스트 `SeasonalRevenueModelTest.java`, `RevenueForecasterTest.java`.

**Interfaces:** `SeasonalRevenueModel.fit(Map<LocalDate, RevenueForecaster.SalesDay> known, LocalDate origin) -> Optional<RevenueModels.Fit>`. 기존 ORDER에 계절 후보 추가. 후보 수 3 고정 평가를 후보별 적격 기간 평가로 수정.

- [ ] 24개월 계절/비계절/정기 휴무/결측/수준 변화/미래 누출/윤일을 독립 합성 시계열 실패 테스트로 작성.

```text
change observations after origin -> forecast at origin unchanged
closed Monday with complete coverage -> expected Monday zero
missing Monday without coverage -> not inferred closed
same inputs -> identical won amounts
constant seasonal-free series -> no artificial annual wave
```

- [ ] 완전한 월의 요일 조정 수준을 연도 수준으로 정규화해 계절 계수 계산. 최근 수준도 계절 조정 후 미래에 재적용. 0 나누기·자료 부족이면 후보 제외.
- [ ] 공통 과거 시점 재학습·MAE 비교, 동점은 단순 후보 우선. 1/3/12개월 평가 구분. Seed 생성 상수를 예측 모델에서 참조하지 않는지 확인.
- [ ] `./gradlew :financial-service:test --tests '*SeasonalRevenueModelTest' --tests '*RevenueForecasterTest'` 통과. 관측 실제값을 예측으로 바꾸지 않는 회귀 검증.

## Task 5 — 자동 비용·잔여 현금 일정

**Files:** 신규 `FIN/twin/domain/AutomaticBaselineEstimator.java`, `AutomaticBaselineEstimate.java`, `EstimatedCashSchedule.java`; 수정 `TwinBaselineWriter.java`, `TwinViewService.java`. 승인 projector를 가짜 승인으로 호출하지 않고 공통 금액 계산만 추출.

**Interfaces:** `AutomaticBaselineEstimator.estimate(BaselineInput input, BaselineEvidence evidence, RevenueForecaster.DailyForecast revenue) -> AutomaticBaselineEstimate`. 결과의 projection/futureCash/readiness/evidence를 Task2 envelope에 저장.

- [ ] 재료비율/최근 고정비/계절 공과금/원금/세금/사업주 인출/카드 미지급/수수료 공제의 독립 기대값 실패 테스트 작성.

```text
sales=1000000, materials=300000, fixed=200000 -> operatingResult=500000
card materials bill=300000 -> cost remains 300000, cashOut once on dueDate
tax facts absent -> tax unknown blocker, not zero
user confirmed valid value -> used instead of estimate
expired approval -> not silently renewed as user-confirmed
```

- [ ] 최근 완전한 월의 분류된 구매/매출 합계 비율 추정, 재고 차이 한계 표시. 반복 근거 있는 고정비만 최근 값 유지. 계절 공과금·일회성·기타 현금 구분.
- [ ] 근거 있는 정산 마감/지연/지급 조건과 카드 월 마감/결제일로 일별 현금 생성. 기지급/취소 제외, 당월 실제/잔여 분리. 미래 세금/채무는 문서 일정 우선.
- [ ] 원금·내부이체·사업주 인출을 운영비와 구분. 잔액/위험을 목표값에 맞추는 보정 금지.
- [ ] `./gradlew :financial-service:test --tests '*AutomaticBaseline*' --tests '*TwinBaselineIntegrationTest' :simulation-service:test --tests '*BaselineCalculation*'` 실제 DB 통과. 이벤트 중복·재시도 입력/결과 중복 방지 검증.

## Task 6 — 자동 결과를 먼저 보여주는 기존 화면

**Files:** `frontend/src/features/twin/TwinPlanEntry.tsx`, `TwinAssumptionsDialog.tsx`, `useTwin.ts`, `model.ts`, `assumptions.ts`, `decimal.ts`; `GW/twin/BaselineComposition.java` 및 공개 DTO/schema 생성물.

**Interfaces:** 기존 readiness/calculation 유지, 출처/근거 추가. 자동값은 사용자 승인 assumptions와 별개인 `estimatedAssumptions`로 공개. 실행 가능 여부는 서버 성공 상태로 판정.

- [ ] 최초 분석 성공 확인 모달 없음/PENDING 시작 불가/FAILED 재시도/부족 항목만 질문/사업장 이동 후 옛 응답 폐기를 Vitest 실패 테스트로 작성.

```text
automatic SUCCEEDED + matching Twin -> enabled start, no approval PUT
automatic PENDING -> progress, no auto retry POST
automatic evidence -> visible test-data label and optional edit
edit save -> genuine userConfirmed request, new Twin selected
```

- [ ] 기존 배치의 설명·선택 수정 링크만 변경. 자동값으로 편집 초안을 만들되 동의 checkbox 사전 선택 금지. 알 수 없는 값을 0으로 초기화 금지.
- [ ] `npm --prefix frontend run test -- src/features/twin`, 타입 검사·build 실행. 기존 schema 생성 절차와 새 필드의 정확한 decimal 전송 적용.

## Task 7 — 공개 E2E·설명 가능한 시연

**Files:** 新規 `infra/e2e/cafe_auto_baseline/run.py`, `README.md`, `docs/verification/2026-09-23-auto-baseline-demo.md`; 更新 `docs/runbooks/cafe-seed-24months-demo.md`。

- [ ] 로컬 Docker 격리 데이터로 실행. 기존 서버 자료 재생성 금지. 고정 origin의 24개월+당월 자료를 쓰고 지원 날짜 밖은 명시 오류.
- [ ] 공개 로그인/연결/수집/가져오기/분석 API 사용. 필수 가정 저장 PUT 0회로 12개월 baseline 성공 확인.
- [ ] 카드 1개 저장 후 기존 SIM 경로 실행. 카드 없는 경우와의 차이·재료 연동·결제 지연·실행 월 변경을 독립 기대값과 비교.
- [ ] 원본 결측/세금 근거 제거/타 사업장 ID에서 정상으로 위장하지 않는지 확인. 서버 장애 때 화면 fixture 대체 금지.
- [ ] Financial/Gateway/Simulation 전체 테스트, Seed 검증, FE 전체 테스트·타입·lint·build 실행. 실제 건수/실패/미실행 기록.
- [ ] 브라우저 수집→분석→기본 예상→카드 비교→근거/선택 수정 확인. 계절 그래프와 월 금액의 Twin 일치 확인. 이상변화 Seed 후속 회귀 확인.

## Task 8 — 계약·인계 정합성

**Files:** `docs/requirements/FR-TWIN.md`, `docs/api-spec/baseline-completion.md`, `financial-simulation-input.md`, `endpoints/twin.md`, `internal/financial.md`, `internal/simulation.md`, `docs/event-contract.md`, `docs/CURRENT_STATE.md`, 변경 시 ERD/소유권/관련 Spec.

- [ ] Task2/3/5/6의 새 입력·근거·부족 조건과 구현 대조. 기존 승인 필수 문구는 신/구 경로 구분. REVIEW 유지.
- [ ] 필드/경로/schema 버전과 생성 OpenAPI 대조, 문서 예제 파싱·타입 검증. 동결 이력/기존 Seed 불변 diff 확인.
- [ ] `git diff --check`, 미완료·미실행 기록. 코드/테스트/문서는 미커밋으로 인계. 승인 없는 push/배포 금지.

## 계획 자체 검토

설계 1~11은 Task1~8에 대응. 현실적 카페 추가 조건은 Task1/3/5/7, 출처/구 schema는 Task2, 미래 누출/휴무는 Task4, 사용자 값/세금은 Task5, 조작/늦은 응답은 Task6에서 검증. 실제 DB/브라우저 미실행 시 통과를 주장하지 않고 미검증 범위 보고.

계획 검토 후 실행 방식 선택. 금액·출처·서비스 간 계약이 연결돼 있어 기능별 구현과 독립 리뷰 분리를 권장한다.
