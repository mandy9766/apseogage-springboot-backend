# 카페 24개월 Seed·보유 카드 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 카페 운영 24개월과 카드 2장의 합성 원장을 기존 공개 연결·수집·조회·분석 경로로 제공한다.

**Architecture:** Financial 버전형 Seed와 HeldCardPort의 MOCK 구현을 확장한다. 기존 저장·SYNC·Twin/Gateway 경계를 재사용하며 출처를 공개 DTO와 FE까지 보존한다. REAL 오류를 MOCK으로 대체하지 않는다.

**Tech Stack:** Python unittest/정수 계산, Java21/Spring/Jackson3/PostgreSQL/Flyway, React/TypeScript/Zod/Vitest, Docker E2E.

**Spec:** `docs/specs/2026-09-22-cafe-seed-24months-design.md` (사용자 승인).

## 실행 현황 (2026-09-22)

아래 상세 체크리스트는 승인 당시 계획이다. 실제 대체 경로와 검증 결과는 이 표 및 [검증 기록](../../verification/2026-09-22-cafe-seed-24months.md)을 따른다.

| 단계 | 상태 |
| --- | --- |
| 1 원장 생성·검산 | 구현 완료. Seed 테스트6개, 구버전 포함 재현 검증 통과 |
| 2 Loader·MOCK 카드 | 구현 완료. 버전·해시·사업장 토큰 경계 회귀 통과 |
| 3 연결·수집 | 구현 완료. 실DB 검증, 명시적으로 확인된 Seed 계좌 활성화 회귀27개 통과 |
| 4 공개 출처·Twin | 구현 완료. Gateway 기본 예상의 개별 카드 출처도 보존 |
| 5 기존 화면 | 구현 완료. 영향 범위87개·타입 검사 통과, 브라우저 시각 검증은 미실행 |
| 6 공개 통합·문서 | 공개 E2E 1개·Financial 전체2,293개·독립 리뷰 통과. 정산 원장의 완전한 공개 가져오기는 보류, 원격 CI·배포 미실행 |

계획 변경: 운영 Clock을 고정하지 않고 실행일 기준 미래12개월을 검증한다. POS는 미구현 서비스코드 연결 대신 같은 원장을 공개 POS_STANDARD 가져오기로 공급한다. 정산 XLSX는 날짜·근거 계약 부족 때문에 완전 수집으로 꾸미지 않는다. 세부 판단은 설계 §9와 실행 원장에 기록한다.

## Global Constraints

후속 승인(2026-09-22): 기존 고정 원장을 보존하는 날짜별 이상변화 시연을 추가한다. 사용자 선택으로 큰 지출·영업일 매출 감소만 구현하며 고정비 재수정은 제외한다. 생성기·관측기간 보완·공개 알림 통합 검증·독립 리뷰는 [후속 검증 기록](../../verification/2026-09-22-cafe-anomaly-demo.md)을 따른다.

- 역사 구간: 2024-09-01~2026-08-31, 완전한 24개월, Asia/Seoul.
- 시연 기준월: 2026-09. 운영 전망과 E2E는 실행월부터 미래12개월이며 고정 과거24개월과 혼합하지 않는다.
- 기존 1.0.0/1.1.0 생성물과 골든은 불변 보존. 카드 원본 스키마를 포함하는 새 `2.0.0`/inputSchemaVersion 2를 추가하고 구버전 Loader 호환을 유지한다.
- 기존 최근 12개월 보고서/분석 계약을 24개월 화면으로 자동 변경하지 않는다. 원장은 24개월이며 기존 소비자는 계약에 맞는 기간을 선택한다.
- 승인·청구만으로 cash_flow_event를 만들지 않는다. 실제 은행 원장에 존재하는 카드대금 출금만 현금 유출이다. 같은 구매를 별도 은행 재료비로 또 만들지 않는다.
- 실제 금융망 쓰기, 배포 DB 초기화·덮어쓰기, 공유 환경 설정 변경, 커밋·푸시·MR 생성·병합·배포는 포함하지 않는다.
- 현재 worktree는 `.worktrees/cafe-seed-24months`, detached HEAD `fad45709`. 개발 Jira 키를 추정하지 않는다. 사용자 계획 검토·실행 방식 선택 전 제품코드/데이터를 변경하지 않는다.

## Review Focus

1. 36개월 요청에 24개월만 존재: 기간 밖을 정상0건/완전수집으로 위장하지 않는다(Task3/6).
2. 후보 발급 후 모드·버전 변경: 다른 모드/버전 연결은 거절하고 완료된 동일 요청 재생은 원래 source를 유지한다(Task3).
3. 취소 승인·월말 미청구·다음 달 지급: 이중 차감이나 미래 지급의 관측 원장 삽입이 없다(Task1/4).
4. null 생략 실제 응답은 호환되지만 TEST_FIXTURE 필수 메타데이터 누락은 오류다(Task5).
5. 반복 수집·해제·동시 실행·타 사업장: source/lease/권한 경계와 과거Twin을 보존한다(Task3/4/6).

## 실행 규칙

아래 MAIN은 `backend/financial-service/src/main/java/com/ssafy/apseogage/financial`, TEST는 `backend/financial-service/src/test/java/com/ssafy/apseogage/financial`이다. 각 경로 접두사를 그대로 확장한다.

테스트 작성→실패 확인→최소 구현→성공 확인을 각 단계에 적용한다. Gradle은 저장소 루트, Node는 frontend에서 실행한다. python/node/gradle은 확인된 로컬 실행파일로 치환하며 전역 설정은 바꾸지 않는다. 단계별 diff는 검토하되 커밋하지 않는다.

## Task 1. 원장 생성과 독립 검산

**Files:** 새 `infra/seed/tools/{generate_seed_200,cafe_seed_200,test_seed_200}.py`, `infra/seed/hand-check/2.0.0.md`, 생성물 `infra/seed/2.0.0/`.

**Interfaces:** `cafe_seed_200.build_ledger() -> dict`, `generate_seed_200.build() -> dict[str,bytes]`. 후자는 manifest 포함 상대경로→UTF-8 바이트를 반환하며 쓰기는 명시 생성 CLI만 한다. 새 원본 `raw/held-cards.json`의 cards, `raw/held-card-transactions.json`의 transactions, `raw/held-card-bills.json`의 bills 배열을 추가한다. sourceRecordId/cardRef로 연결하며 카드 투영 필드는 기존 HeldCardPort.Transaction/WeeklyBill에 대응한다.

- [ ] 테스트에 아래 단언과 기존 버전 파일 hash 불변을 추가한다.

```python
files = build()
m = json.loads(files['manifest.json'])
self.assertEqual({'start':'2024-09-01','end':'2026-08-31'}, m['period'])
self.assertEqual(2, m['inputSchemaVersion'])
self.assertEqual(2, len(json.loads(files['raw/held-cards.json'])['cards']))
self.assertEqual(files, build())
```

- [ ] `python -B -m unittest discover -s infra/seed/tools -p test_seed_200.py`로 새모듈 미구현 실패를 확인한다.
- [ ] 월요일 휴무·요일/계절/연차 계수·설계 사건을 날짜/금액 상수로 구현한다. 재료는 수량×단가, 원두 인상8%, 카드별 주차청구·지급요일을 사용한다. 잔액은 기초+정렬입출금으로 계산하고 음수를 임의보정하지 않는다.

```python
def half_up_ratio(numerator: int, denominator: int) -> int:
    return (2 * numerator + denominator) // (2 * denominator)
```

- [ ] 수작업 검산에 승인12,000+18,000원 중18,000원 취소→유효승인/청구/지급 각12,000원, 8월말 미청구7,000원→지급0원 예제를 고정한다. POS수수료·정산·대출·이체 소표도 적는다.
- [ ] `golden/card-reconciliation.json`에 승인ID→청구키→은행sourceRecordId, 카드별 유효승인/미청구/지급/미지급 합계를 생성한다. 24개월 매출·비용·잔액 요약과 실제 사건 ID/금액을 별도 검산한다.
- [ ] 테스트 통과 후 생성 CLI와 `--verify`를 실행한다. verify는 읽기전용이며 생성기는 예상 밖 파일을 삭제하지 않는다. 기존 두 생성기 verify와 test_seed_110.py로 이전 버전 불변을 확인한다.

## Task 2. Loader와 MOCK 카드 어댑터

**Files:** 수정 MAIN/integration/infrastructure/seed의 `SeedFixture.java`, `SeedFixtureLoader.java`, `SeedDataset.java`, `SeedDatasets.java`; MAIN/integration/infrastructure/config/HeldCardAdapterConfig.java. 새 MAIN/integration/infrastructure/seed/SeedHeldCardData.java, MAIN/integration/infrastructure/mock/MockHeldCardAdapter.java; TEST/integration/Seed200FixtureTest.java, MockHeldCardAdapterTest.java.

**Interfaces:** 기존 fromDirectory(Path,String)/fromClasspath(String) 유지. SeedHeldCardData는 immutable 카드/거래/청구와 manifestHash를 보관한다. schema1은 카드 빈 집합, schema2는 새파일3개 필수. MockHeldCardAdapter는 기존 HeldCardPort 메서드들을 구현하고 고정 버전 SeedDatasets를 생성자로 받는다. manifestHash는 manifest 원본바이트 SHA-256이다.

- [ ] v2카드2개/각24개월, schema1호환, 누락파일/잘못된hash/schema3거절, 타사업장token거절 테스트를 먼저 쓴다.

```java
var f = SeedFixtureLoader.fromClasspath("2.0.0");
assertThat(f.periodStart()).isEqualTo(LocalDate.of(2024, 9, 1));
assertThat(f.periodEnd()).isEqualTo(LocalDate.of(2026, 8, 31));
```

- [ ] `gradle :financial-service:test --tests '*Seed200FixtureTest' --tests '*MockHeldCardAdapterTest'` 실패 확인.
- [ ] schema1/2만 수용하고 필수INPUT 해시 검증 후 객체를 만든다. 기존 constructor 호환을 유지한다. business+version+cardRef를 기존HMAC 방식으로 opaque token화한다. 원문PAN/실제회원키는 쓰지 않는다.
- [ ] 날짜/월 양끝포함·안정정렬·취소상태를 구현한다. 제공기간 밖은 정상빈응답 대신 기존 IntegrationException으로 구분한다. 기본1.0.0/REAL 설정은 바꾸지 않는다.
- [ ] 새 테스트 및 SeedFixtureTest/Seed110FixtureTest/SeedVersionSelectionTest/SsafyHeldCardAdapterTest 회귀 실행.

## Task 3. MOCK 연결·선택 토큰·수집 경계

**Files:** MAIN/datasource/application/HeldCardQueryService.java; MAIN/heldcard/application의 HeldCardSelectionService/HeldCardConnectionService/HeldCardCollector/HeldCardEvidenceWriter.java; MAIN/heldcard/infrastructure/HeldCardConnectionRepository.java. 새 MAIN/heldcard/domain/HeldCardSourceIdentity.java. TEST/heldcard/HeldCardConnectionTest.java, HeldCardCollectionTest.java.

새 migration은 `backend/financial-service/src/main/resources/db/migration/V36__held_card_seed_identity.sql`. 현재 최대V35지만 생성 직전 원격/예약 번호를 재확인하고 충돌 시 빈 번호로 재배정한다. V28은 수정하지 않는다.

**Interfaces:**

```java
record HeldCardSourceIdentity(String provider, boolean mock,
    String seedVersion, String manifestHash,
    String bindingPublicId, Instant bindingCreatedAt) {}
```

REAL은 기존 provider binding, MOCK은 selection/source에 고정된 식별을 사용한다. 가짜 provider_business_identity 행을 만들지 않는다. Batch는 현재설정 대신 source버전을 읽고 미지원버전은 실패한다.

- [ ] 금융키없는MOCK, 후보발급후버전변경, REAL실패시Seed미호출, 동일키원래source재생, 수집중해제후쓰기거절 테스트를 먼저 추가하고 실패 확인.
- [ ] selection에 provider/seed_version/manifest_hash, link에 dataset_version/manifest_hash 추가. 기존REAL 의미를 유지하고 기존CHECK 실명 확인 후 새migration으로 확장한다.

```sql
CHECK (provenance IN ('EDUCATIONAL_PROVIDER', 'TEST_FIXTURE'));
CHECK (provenance <> 'TEST_FIXTURE' OR
       (dataset_version IS NOT NULL AND manifest_hash ~ '^[0-9a-f]{64}$'));
```

- [ ] 고정SSAFY_FINANCE/false를 validated identity로 대체하되 user/business/store/expiry/consumed/세대검증과 advisory lock 유지. source.seed_version과 link메타데이터 불일치 거절.
- [ ] writer의 not-is_mock를 무조건 삭제하지 않고 expected provider/mock/version/hash 일치검사로 교체. 36개월요청 대비24개월제공 차이를 기존SYNC 부분수집/실패 구간으로 기록한다.
- [ ] 실DB 연결/수집/migration 테스트. 전체2회·부분후전체 원본/거래/청구/revision건수 불변, 타사업장/매장차단, 모드혼합차단, 해제·재연결을 검증한다.

## Task 4. 공개 출처와 Twin·현금 정합성

**Files:** MAIN/heldcard/presentation/HeldCardResponses.java, MAIN/heldcard/application/HeldCardStoredQueryService.java, MAIN/datasource/application/DataSourceAssembler.java. MAIN/twin/infrastructure/BaselineInputReader.java, MAIN/twin/domain/HeldCardEvidence.java 및 생성경로의 출처매핑 확인/수정. TEST/twin/application/HeldCardDiagnosticTest.java, TEST/twin/HeldCardPaymentProjectionTest.java, TEST/heldcard/HeldCardControllerTest.java.

**Interfaces:** HC Candidates/Page에 TEST_FIXTURE와 nullable datasetVersion/manifestHash 추가. Seed면 두값 필수. coverageStatus UNKNOWN/analysisApplied false 유지. 현재설정이 아닌 저장source의 출처를 반환한다.

- [ ] 카드수집만 수행한 전후 은행잔액/현금이벤트 불변, 취소추가채무제외, 과거Twin출처불변 테스트를 먼저 작성·실패 확인.

```java
assertThat(afterCashEventCount).isEqualTo(beforeCashEventCount);
assertThat(afterBankBalance).isEqualTo(beforeBankBalance);
```

- [ ] REAL호환DTO constructor를 유지하고 Seed메타데이터 검증. 동결Twin에 출처복사, 혼합자료 경고 유지. 미지급 추가반영은 기존 사용자 가정확인 경로만 사용한다.
- [ ] DTO·카드지급투영·은행/POS정규화·Twin회귀 실행. 지급12,000원이 현금24,000원 감소로 중복되지 않음을 원단위 검증.

## Task 5. 기존 화면 출처와 24개월 내역 조회

**Files:** frontend/src/features/held-cards/api.ts, HeldCardHistory.tsx, held-cards.test.tsx. `rg -n 'heldCardApi|EDUCATIONAL_PROVIDER' frontend/src`로 연결화면 소비자를 찾아 카드관련표시만 변경한다. Gateway OpenAPI 작업으로 frontend/src/shared/api/schema.d.ts 재생성. docs/api-spec/endpoints/held-card.md, ds.md와 README에 연결된 SYNC 계약 보완.

**Interfaces:** TEST_FIXTURE버전/hash필수, REALnullable/생략응답호환. transactions/bills에 optional page/from/to 인수를 추가하고 기존caller를 유지한다.

- [ ] Seed출처표시, REAL호환, null생략, Seed메타데이터누락오류, 다음페이지/기간필터의2024-09조회, 실패상태 테스트를 먼저 작성·실패 확인.

```ts
const seedMetadata = z.object({
  provenance: z.literal('TEST_FIXTURE'),
  datasetVersion: z.string().min(1),
  manifestHash: z.string().regex(/^[0-9a-f]{64}$/),
})
// 기존 EDUCATIONAL_PROVIDER 스키마와 discriminated union으로 결합한다.
```

- [ ] paging/filter와 기존내역구획의 최소페이지조작·출처표시 구현. 연결화면REAL가드를 공개모드계약과 정렬한다. 최근20건으로24개월확인 완료라 하지 않는다. 새메뉴/화면재설계/샘플fallback 금지. 시각변경 전 PROTOTYPE_FINAL_ALIGNMENT를 읽는다.
- [ ] Vitest held-cards 및 연결/마이페이지 회귀, tsc -b, lint/build, 생성계약의 nullable·생략규칙 검증.

## Task 6. 공개 통합·문서·시연 절차

**Files:** TEST/e2e/BaselineE2eTest.java, backend/financial-service/build.gradle; docs/requirements/FR-DATA.md, docs/요구사항 정의서.md, docs/ERD.sql, docs/schema-ownership.md, docs/CURRENT_STATE.md. 새 docs/verification/2026-09-22-cafe-seed-24months.md, docs/runbooks/cafe-seed-24months-demo.md.

**Interfaces:** 독립 cafeSeedE2e 모드, 실행일Clock·격리business/store·SEED_VERSION2.0.0·mock설정. 기존모드/공유compose/.env 보존. 공개HC/DS/SYNC/Twin/Simulation 사용, ledger직접삽입/readiness강제수정 금지.

- [ ] 실제Gateway/Financial/DB 기반 연결·카드2장·24개월월집합·출처보존·현금비중복·재수집불변 테스트부터 작성한다.
- [ ] 기존 heldCardE2e 방식과 같은 구조로 새property를 전달한다.

```groovy
systemProperty 'baseline.e2e.cafeSeed', providers.gradleProperty('cafeSeedE2e').getOrElse('false')
```

- [ ] `gradle :financial-service:baselineE2e -PcafeSeedE2e=true` 실행. 실행수>0/skip0 검사. 일반 test 태스크는 E2E 태그를 제외한다. 필요한가정은 공개명시확인으로 입력하고12개월출력 기간·출처·금액을 검사한다.
- [ ] 현재V7포함 policyVersion을 독립검산표에 적고 이전V6골든을 복제하지 않는다. 2년자료를 예측정확도실증으로 설명하지 않는다.
- [ ] Financial전체/Gateway관련/Simulation카드·Twin회귀/frontend전체/Python전체Seed/타입/lint/build. 실패·기존실패·미실행 구분.
- [ ] FR-DATA-022는 구버전불변+24개월v2지원, HC/DS/SYNC·ERD는 출처·버전·migration 동기화. 기존Spec/고정아키텍처 보존. 현행Excel이 있으면 해당스킬로 같은항목만 동기화한다.
- [ ] 시연절차를 연결→수집→24개월내역→분류/가정확인→분석→12개월시뮬레이션으로 작성하고 부분수집/미지원기간을 설명한다.
- [ ] 최종독립리뷰로 diff·권한·모드경계·기존데이터보존·검증증거를 확인한다. 배포/원격CI는 별도 미확인으로 남기며 요청 전commit/push/deploy하지 않는다.

## 자기 검토와 실행 인계

설계§1~4→Task1/2, §5→Task1/4, §6→Task3/5, §7→Task1~6, §8→Task6이다. source버전과서버설정버전 불일치를 후보와Batch 양쪽에서 방어한다. V28 단일provenance CHECK 때문에 새migration이 필요함을 확인했다. 비밀/PAN/실제회원은 추가하지 않는다.

승인받은 동일 담당 순차 구현+마지막 독립리뷰로 진행했다. 원장→Loader→연결경계→출처→FE→E2E 의존이 강하므로 구현을 병렬화하지 않았다. 변경은 별도 worktree에 미커밋으로 유지한다.
