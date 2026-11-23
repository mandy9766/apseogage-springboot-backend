# 시연 리허설에서 드러난 수집·분류·알림·표시 보정

작성일: 2026-09-25

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-DATA-002 (최초 수집 36개월 요청)
- FR-DATA-021 (시드 MOCK 출처·표시)
- FR-NORM-009 (분류 못 한 거래는 미분류로 남긴다)
- FR-ALERT-007 (알림 수신 설정)

관련 API:
- DS-01 (데이터 소스 목록 — 상태·`lastSucceededAt`·`adapterMode` 값이 바뀐다)
- ALT-05 / ALT-06 (기존 조회·저장을 그대로 호출한다)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-25-demo-connect-flow.md
- docs/specs/2026-09-25-scoped-demo-seed-routes.md

요구사항과 차이:
- OQ-060 — 화면의 시드 표시 문구를 숨긴다 (FR-DATA-021 "테스트 자료 기반으로 표시"와 충돌, 사용자 결정)
- OQ-061 — 분석하기를 시작하면 인앱 알림 수신을 켠다 (FR-ALERT-007 은 알림 탭 진입 시에만 켠다, 사용자 결정)

API 변경 여부:
- 없음 (필드·경로 그대로. 값의 의미만 아래처럼 보정)

Event Contract 변경 여부:
- 없음

## 목표

2026-09-25 싸피식당 리허설(business 6)에서 나온 다섯 문제를 고친다.

| # | 증상 | 원인 |
|---|---|---|
| 1 | Twin 이 만들어졌는데 첫 화면이 "자료 부족" | 36개월 요청 중 시드가 가진 기간만 와서 PARTIAL. PARTIAL 경로는 `collection_end_at` 을 쓰지 않아 완전한 달이 0개 |
| 2 | 미분류 841건 | 분석 한 번에 300건만 분류. 키워드 규칙으로 바로 분류될 거래도 상한에 막힌다 |
| 3 | 이상 탐지(SALES_DROP)가 됐는데 알림이 안 보인다 | 인앱 수신 기본값이 꺼짐. 알림 탭에 들어가야만 켜진다 |
| 4 | 마이페이지 POS "연결 해제됨", 배달 정산 "연결 실패" | 파일 소스는 DISCONNECTED 로만 만들어지고 가져오기 성공이 소스에 남지 않는다. 시드 정산 소스는 잘못된 수집 시도로 FAILED 가 되면 다시 가져올 수 없다 |
| 5 | 화면에 "시연용 자료 / 테스트 자료 기반 / 합성" 문구 | 사용자 결정으로 화면 문구만 숨긴다 |

## 구현 범위

### 1. 시드 기간 한계 수집의 실제 수집 기간 기록 (Financial)
- `SyncJobWorker.finish` PARTIAL 분기에서 `SeedSourceEvidenceCollector` 가 **시드 기간 전체가 빠짐없이 들어왔다고 검증한 경우에만**
  (`verifiedAvailableHistory` 가 참) 소스의 수집 기간을 시드 기간으로 기록한다.
  - `collection_start_at = max(요청 시작, 시드 period.start)` 00:00 KST
  - `collection_end_at = min(요청 끝, 시드 period.end) + 1일` 00:00 KST (기존 `endOfDay` 와 같은 배타 끝)
- 상태는 PARTIAL 그대로 둔다 (36개월을 다 받은 것은 아니다).
- 검증에 실패한 PARTIAL(실제 금융망의 진짜 일부 수집 포함)은 지금처럼 `collection_end_at` 을 쓰지 않는다 (OI-024 유지).

### 2. 키워드 규칙 분류는 전체, 상한은 AI 에만 (Financial)
- `BulkClassificationPass.run` 이 상한 루프 **전에** 미분류 전체에 결정적 규칙(`GeneralClassificationPolicy.rule`)만 적용한다. AI 는 부르지 않는다.
- 이어지는 기존 루프(상한 300, AI 포함)는 규칙으로 못 한 거래만 본다.
- 보호 조건은 기존과 같다: `user_confirmed`, 출처 USER/USER_INPUT/RULE/MERCHANT_RULE/AI_INTERPRETED 는 대상이 아니고, 버전 조건부 갱신을 쓴다.

### 3. 분석하기를 시작하면 인앱 알림을 켠다 (Frontend)
- 분석하기(수집 → Twin 생성)를 시작할 때 ALT-05 로 조회해 `inAppAlertEnabled=false` 이면 ALT-06 으로 `true` 를 저장한다.
  `autoReevaluationEnabled`·유형 설정은 보존한다. 이미 true 면 저장하지 않는다. 알림 탭의 기존 동작과 같다.
- 저장이 실패해도 분석은 계속한다 (알림은 보조 기능).
- Notification 서버의 기본값·동의 판정은 바꾸지 않는다.

### 4. 파일·시드 가져오기 성공을 소스에 남긴다 (Financial + Frontend)
- `DeliveryImportWorker` 가 가져오기에 성공하면 그 파일 소스의 `last_success_at` 을 기록한다. 상태는 DISCONNECTED 그대로 둔다
  (CONNECTED 로 바꾸면 사업장 단위 수집이 파일 소스를 골라 FAILED 로 만든다 — `SyncJobIntake.resolveTargets`).
- `POS_STANDARD_FILE` 을 `adapterMode=FILE` 로 노출한다 (지금은 공급자 목록에 없어 REAL 로 보인다).
- 시드 정산 가져오기(`DocumentedSettlementImportSupport`)는 소스가 FAILED 여도 받는다. 성공하면 소스를 CONNECTED, `last_error_code` 비움, `last_success_at` 기록.
- 마이페이지(`DataSourceGroup`): `adapterMode=FILE` 이고 `lastSucceededAt` 이 있으면 "연결됨"으로 표시한다. 없으면 지금 문구 그대로.

### 5. 화면의 시드 표시 문구 숨김 (Frontend + Financial 설명 문구)
- 화면에 보이는 "시연용 자료", "테스트 자료 기반 · 버전", "합성 달력", "합성 시연 계좌", "합성 원본 정산" 문구를 지운다.
- API·DB 의 `adapterMode`, `seedVersion`, provenance(TEST_FIXTURE·버전·manifest 해시)는 **그대로 둔다.** 표시만 바꾼다.

## 제외 범위

- Notification 서버 기본값·Flyway 기본값 변경, 기존 계정 일괄 변경.
- 파일 소스 상태를 CONNECTED 로 바꾸는 것, `SyncJobIntake` 대상 선택 변경.
- 실제 금융망 PARTIAL 의 처리 변경.
- AI 분류 상한 값(300) 변경.
- 리허설 가게(business 6)의 기존 FAILED 정산 소스 데이터 수정 — 새 코드로 다시 가져오면 복구된다.

## 핵심 설계

- **1번은 검증이 전제다.** 이미 있는 `verifiedAvailableHistory`(행 단위로 시드 전체와 DB 가 일치)를 통과한 경우만 기간을 쓴다.
  같은 트랜잭션(완료 선점과 함께 커밋) 안에서 쓴다.
- **2번의 규칙 패스는 트랜잭션을 길게 잡지 않는다.** 건별 조건부 갱신이며 LLM 호출이 없어 lease 안에 끝난다. `checkpoint` 를 건마다 호출한다.
- **3번은 알림 탭과 같은 계약(ALT-05/06)을 쓴다.** 서버 계약은 그대로다.
- **4번은 상태가 아니라 성공 기록으로 보인다.** 파일 소스는 수집 대상이 아니므로 DISCONNECTED 가 동작상 맞다.

## API 영향

경로·필드 변경 없음. DS-01 값 변화:
- 시드 은행 소스의 `collectedFrom`/`collectedTo` 가 시드 기간으로 채워진다.
- 파일 소스의 `lastSucceededAt` 이 채워진다. `POS_STANDARD_FILE` 의 `adapterMode` 가 `FILE`.

## DB 영향

스키마 변경 없음. `financial.data_source` 의 `collection_start_at`·`collection_end_at`·`last_success_at`·`connection_status`·`last_error_code` 값만 위 조건에서 갱신.

## Event 영향

없음.

## 예외 상황

- 시드 검증 실패 → 1번 기록 안 함 (지금과 같음).
- 규칙 패스 중 사용자가 같은 거래를 직접 분류 → 버전 조건부 갱신 0행, 건너뜀.
- ALT-06 실패 → 분석 계속, 오류 표시 없음.
- 정산 시드 소스가 DISCONNECTED(사용자가 해제) → 지금처럼 거절.

## 테스트 기준

1. 시드 PARTIAL 검증 성공 → `collection_start_at`=시드 시작, `collection_end_at`=시드 끝+1일, 상태 PARTIAL. 완전한 달 12개.
   검증 실패 PARTIAL → `collection_end_at` NULL 유지.
2. 미분류 400건(규칙 대상 350 + AI 대상 50), 상한 10 → 규칙 350건 모두 분류, AI 호출 10건 이하. 사용자 확정 거래는 바뀌지 않는다.
3. 분석하기 시작 시 `inAppAlertEnabled=false` → PUT true(재평가 값 보존). true → PUT 없음. PUT 실패 → 분석 진행.
4. 파일 가져오기 성공 → `last_success_at` 기록, 상태 DISCONNECTED 유지. POS 파일 소스 `adapterMode=FILE`.
   FAILED 시드 정산 소스 → 가져오기 성공 후 CONNECTED. 마이페이지 FILE+성공 → "연결됨".
5. 화면 스냅샷/문구 테스트에서 위 시드 문구가 나오지 않는다. API 응답의 provenance 는 그대로.
