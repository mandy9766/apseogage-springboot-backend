# 12개월 비식별 Seed·골든 정답 Fixture 구현

작성일: 2026-09-10

Jira: S15P21A308-227 (Sprint 1) — INF-003

상태: 구현 완료. Fixture·Loader·Mock Adapter·골든 대조까지. DB 적재 계열은 §제외 범위.

근거 Requirement:
- FR-DATA-021
- FR-DATA-022
- FR-BT-001
- FR-BT-002
- FR-BT-003
- FR-SIM-003
- FR-TWIN-007
- NFR-001
- NFR-002
- NFR-003
- NFR-004
- NFR-006
- BR-001
- BR-002
- BR-030
- BR-031

관련 API:
- 없음 (이번 범위에서 HTTP 계약을 바꾸지 않는다 — §제외 범위 참조)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-09-golden-seed-fixture.md` (설계 확정. Develop 에 병합됨 — 수정하지 않는다)

요구사항과 차이:
- FR-BT-002 의 `기준월 중복` 미충족 — OQ-021
- 프로덕션이 30일 축 뒤에 12개월을 붙여 13개월을 만든다 — OQ-022 (BE-023 에서 수정 확정)

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

이전 Spec 이 확정한 설계를 구현한다. 그 위에 2026-09-10 리뷰가 찾은 결함을 고친다 —
특히 **골든이 Engine 을 복제해 요구사항 위반을 정답으로 굳히고 있던 문제**다.

## 구현 범위

### Fixture 정본

- `infra/seed/tools/generate_seed.py` — 난수 없는 결정론적 생성기. `--verify` 로 재생성 동일성 확인
- `infra/seed/hand-check/1.0.0.md` — **사람이 손으로 쓴 검산 문서.** 생성기가 만들지 않으므로
  생성 디렉터리 밖에 두고 복사만 한다
- `infra/seed/1.0.0/` — manifest · calendar · raw 5종 · normalized · golden 6종 (자동 생성)

### 두 축을 따로 계산한다 (FR-SIM-003, FR-TWIN-007)

일단위 30일(`2026-09-01~09-30`)과 월단위 12개월(**기준월 포함** `2026-09~2027-08`)을
**같은 입력으로 각각** 돌린다. 이어 붙이면 13개월이 된다.

`golden/baseline-result.json` 과 `scenario-results.json` 은 축별 판정을 따로 담는다.
월중 Cash Gap 은 일단위에서만, 장기 Cash Gap 은 월단위에서만 보인다.

### 골든 정답의 독립성 (FR-BT-003)

- 생성기가 Engine 을 호출하지 않고 같은 규칙을 독립 구현해 계산한다
- `hand-check.md` 의 값을 테스트가 **리터럴로** 단언한다. 기대값을 전부 JSON 에서 읽으면
  생성기 규칙을 잘못 바꿔 재생성했을 때 데이터와 기대값이 함께 움직여 통과한다
- `calculation-notes.md` 는 생성물이므로 그 자체를 근거로 쓰지 않는다

### Java

- `SeedFixture` · `SeedFixtureLoader` (신규) — 파일 읽기와 해시 검증
- `SeedDataset` · `SeedDatasets` — 런타임 생성기를 파일 뷰로 대체
- `MockFinancialAccountAdapter` — 현금성 계좌 2개, 계좌별 거래 필터
- 계좌번호는 `SecretText` 로만 들고 다닌다 (NFR-006)

### 빌드·배포

- `infra/seed/` 한 벌만 커밋하고 Gradle 이 classpath 로 복사
- **운영 jar 에는 `scope=INPUT` 만** 넣는다. 기대 결과가 운영 기동을 좌우하면
  골든을 고칠 때마다 Financial 을 재배포해야 한다
- Dockerfile 이 `infra/seed` 를 COPY 한다. 없으면 Gradle Copy 가 조용히 건너뛰어
  jar 는 성공하고 기동만 실패한다
- `.gitattributes` 로 `infra/seed/**` 를 LF 고정. CRLF 로 바뀌면 해시가 전부 어긋난다
- `.gitlab-ci.yml` — 픽스처 변경이 골든 대조 테스트를 트리거하고, 별도 job 이 생성기 드리프트를 본다

## 제외 범위

- **DB 적재 계열 전부** — SYNC-01 재적재 건수 불변, DS·POS 응답 `seedVersion`,
  예정 지출의 SCH 영속화. financial-service 의 `transaction`·`twin`·`settlement`·`pattern`·`batch`
  패키지가 비어 있고 `financial` 스키마 Entity 가 하나도 없다. 적재할 대상이 없다.
  DS/POS Controller Spec 이 `seedVersion` 노출을 필수 항목으로 승계해야 한다 (FR-DATA-021)
- **프로덕션 축 결합 수정** — `SimulationJobWorker` 가 두 축을 이어 붙이는 문제(OQ-022).
  `SimulationResult` 저장 구조와 SIM-02 응답이 BE-023·BE-024 소유이므로 Fixture 업무인
  여기서 Migration 을 추가하지 않는다. **2026-09-10 사용자 확인으로 BE-023 에서 함께 고치기로 했다.**
  골든은 요구사항 축으로 서 있어 그 작업의 목표가 된다
- **FR-BT-002 `기준월 중복`** — 기준일이 월중이어야 재현된다. 이 Fixture 는 월초라
  기준월 실제 누적이 0 이다. `scenario-inputs.json` 의 `unmetRequirements` 에 선언했다. OQ-021
- **CASE-04·05 의 원가율 연동** — 현재는 고정 금액 사례다. 매출 연동 비용의 중복 방지
  (FR-SCN-020)는 Engine 이 그 입력을 받게 된 뒤에 다룬다
- **운영 프로파일 Loader 차단** — 코드로 막지 않고 `docker-compose.prod.yml` 에서
  `ADAPTER_*` 를 필수 값으로 바꿔 "빠뜨리면 조용히 mock" 을 없앴다

## 핵심 설계

이전 Spec §Fixture 구조와 버전 · §Fixture 바인딩 · §MOCK·REAL 격리 · §골든 정답을 그대로 따른다.
아래는 이번 구현에서 더해진 판단이다.

### manifest 의 scope

`files[]` 에 `scope: INPUT | GOLDEN` 을 둔다. Loader 는 INPUT 만 해시 검증하고,
`requiredInputs` 목록이 전부 `files[]` 에 있는지 먼저 본다 — 그러지 않으면 manifest 에서
항목을 지운 픽스처가 검증 없이 통과한다.

### 정산 Raw 의 경계

매출 기간이 수집 기간 안에서 **끝난** 정산만 Raw 에 넣는다. `salesPeriodStart` 로 자르면
기간이 걸친 주가 들어오고 그 총액에 미래 매출이 섞인다 — 기준일 시점 Adapter 가 줄 수 없는 값이다.

### 계좌 잔액

역사 구간 어느 시점에도 잔액이 음수가 되지 않는다. 마이너스 통장 계약이 Fixture 에 없으므로
OBSERVED 원장의 음수 잔액은 있을 수 없는 값이고, Dashboard 현재 잔액·이상 탐지 시연을 왜곡한다.

## API 영향

없음. DS·POS·SYNC 응답의 `seedVersion` 노출은 해당 Controller 가 생길 때 그 Spec 에서 다룬다.

## DB 영향

없음. Migration 을 추가하지 않는다. 기존 `financial.data_source.seed_version` 과
`financial.source_record` 의 `(data_source_id, external_record_id)` 부분 유니크 인덱스를
쓸 수 있도록 `externalRecordId` 를 `{seedVersion}:{sourceType}:{sourceRecordId}` 로 만든다.

## Event 영향

없음.

## 예외 상황

- Manifest 와 파일 해시 불일치: 적재 전부 거부, 부분 반영 금지
- `requiredInputs` 가 `files[]` 에 없음: 적재 거부 (검증되지 않은 파일을 읽지 않는다)
- 지원하지 않는 `inputSchemaVersion`: 적재 거부
- 기대한 `seedVersion` 과 다름: 적재 거부
- classpath 에 픽스처 없음: 기동 실패. 빌드 시점에도 `processResources` 가 먼저 막는다
- 골든 정답과 Engine 결과 불일치: 골든 파일을 고치지 않고 요구사항 → 손검산 → 구현 순으로 재검토

## 테스트 기준

- 손검산 앵커를 리터럴로 단언: 매출 1칸(400,200원) · 대출 이자·원금(114,800 / 1,035,200원) ·
  Twin 시작 잔액(18,007,900원) · 월단위 첫 구간(22,003,600원) · 두 축의 Baseline 판정
- 월단위 축이 기준월 포함 12칸이고 `2027-08-31` 에 끝난다
- 두 축의 타임라인 전 구간이 골든과 원 단위로 일치, 시나리오 9건 × 2축
- BR-001: 계좌 유입 = 정산 실입금 + 현금 주간입금 + 예금이자. 정산 입금이 총액이 아닌 실정산액
- BR-002: OBSERVED · EXPECTED · PLANNED 가 Raw 와 1:1, 같은 원본을 두 번 세지 않음
- 거부 경로: 해시 변조 · `requiredInputs` 누락 · `inputSchemaVersion` 불일치 · `seedVersion` 불일치
- `SEED_DIRECTORY` 경로 로딩 결과가 classpath 결과와 동일
- 두 사업장이 같은 Seed 를 읽으면 금액·건수 동일, `businessId` 스탬프만 다름
- 계좌 잔액이 어느 시점에도 음수가 아니고 누적이 계좌 잔액과 일치
- POS 일별 매출이 (매장, 일자, 결제수단) 으로 유일
- 계좌번호 원문이 정규화 결과·픽스처 `toString` 어디에도 없음
- FR-BT-002 필수 사례 14개 전원 존재 + `unmetRequirements` 선언
- `generate_seed.py --verify` 재생성 동일성
