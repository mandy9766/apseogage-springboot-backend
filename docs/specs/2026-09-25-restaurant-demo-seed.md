# 싸피식당 시연용 식당 원장 생성기

작성일: 2026-09-25

Jira: 미정 (마감 시연 준비)

근거 Requirement:
- FR-DATA-021
- FR-BT-001

관련 API:
- 없음 (생성물은 기존 DS-02·sync-jobs·IMP-01·SEED_DOCUMENTED_V1 경로로 적재한다)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-23-auto-baseline-demo-design.md

요구사항과 차이:
- 없음. 화면의 출처 라벨("테스트 자료 기반" 등) 문구 변경은 FR-DATA-021 과 충돌할 수 있어 이 Spec 범위가 아니다

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

시연 사업장 `싸피식당`(RESTAURANT)에 넣을 24개월 합성 원장을 카페 원장과 같은 계약으로 만든다.
자동 기본 예상(`2.2.YYYYMMDD`) 경로가 요구하는 원본 근거를 그대로 통과하고,
화면에 노출되는 은행·거래처·카드·가맹점·대출 이름이 식당 맥락의 자연스러운 가상 이름이어야 한다.

## 구현 범위

- `infra/seed/tools/restaurant_seed.py` — `build_ledger(observation_end, settlement_delay_business_days)`.
  카페 `cafe_seed_210.py` 와 **같은 파일·필드·ID 규칙**을 쓰고 이름·금액·비율만 식당으로 바꾼다.
  - 식재료 카드 결제 분류명은 `MATERIAL_COST` 코드값을 직접 쓴다 (`AutomaticBaselineEstimator.category` 가 코드값을 그대로 인정한다). 백엔드 분류표는 바꾸지 않는다.
  - 은행 `category` 는 카페와 같은 한글 어휘(임차료·인건비·공과금·카드대금·대출원금·대출이자·사업주인출·계좌이체·세금납부·현금입금·정산입금·수선비·보험료)를 쓴다. 원본 근거 판독이 이 어휘에 묶여 있다.
  - 적요는 `GeneralClassificationPolicy` 키워드가 한 분류로만 걸리게 쓴다 (월세·급여·가스/수도·매출·부가세·설비·내부이체·사업주출금).
- `generate_cafe_auto_baseline.py` 에 `--profile cafe|restaurant` 를 추가한다. 기본은 `cafe` 이며 카페 생성물은 바이트 단위로 바뀌지 않는다. `--export-pos` 로 POS_STANDARD CSV 를 함께 쓴다.
- `infra/seed/tools/test_restaurant_seed.py`.
- 표시 이름은 실제 금융기관·거래처 명칭을 쓴다(KB국민은행·신한은행·신한카드·KB국민카드 등). 계좌·카드 번호는 형식만 맞춘 가상 값이다.
- 사장님이 거래 확인 화면에서 직접 분류할 **규칙 키워드 없는 일회성 출금**(`tx-misc-*`, `oneTime=true`)을 둔다 — 6개 거래처와 한우리마트.
- 이상변화 시연: 분석일의 "어제"(관측 마감일)에
  - `SALES_DROP` — 그날 판매를 계획의 60%로 둔다 (발주는 계획대로라 같은 달 다른 날은 분석일과 무관하게 같다).
  - `LARGE_EXPENSE` — 한우리마트 화·목·토 소액(2026-08-01~) + 마감일 480,000원. 사용자가 이 거래처를 확인(분류)한 뒤 재분석해야 판정된다.
- 시드 폴더 `infra/seed/2.2.20260925/`(리허설), `infra/seed/2.2.20260928/`(시연 9/28). 시연일 확정(9/28)에 따른다.

## 제외 범위

- 운영 전환(`ADAPTER_FINANCIAL=mock`, `SEED_VERSION`, `VITE_BANK_SEED_VERSION`)과 적재.
- 프런트 출처 라벨 문구, 백엔드 `DocumentedSettlementNormalizer` 의 "합성 원본 정산" 문구.
- 이상변화 알림 시연 자료.

## 핵심 설계

- 결정적 생성: 같은 `--as-of` 는 같은 바이트를 만든다. 난수를 쓰지 않는다.
- 가상임을 버리지 않는다: `provenance=TEST_FIXTURE`, `sourceType`, manifest `disclaimer` 는 유지한다. 바꾸는 것은 화면에 보이는 표시 이름뿐이다.
- 카페 2.2 와 같은 날짜 버전은 공존할 수 없다 (`^2[.][12][.][0-9]{8}$`). 식당 폴더 날짜는 카페 폴더와 겹치지 않게 정한다.
- 자동 기본 예상은 **Twin 생성일(KST) = 시드 기준일**일 때만 준비된다. 하루 이르게 쓴 시드(관측이 오늘까지)는 `BANK_SCOPE_OR_RECORDS_UNVERIFIED`·`SETTLEMENT_COLLECTION_OR_RECONCILIATION_UNVERIFIED` 로, 늦게 쓴 시드는 `CURRENT_OBSERVATION_GAP` 으로 수동 가정 경로가 된다 (2026-09-25 로컬 확인). 한 매장에 두 시드 버전을 연결하지 않는다 — 리허설은 다른 매장에서 한다.
- `BaselineE2eTest` 의 재료비 검산 집합에 코드값 `MATERIAL_COST` 를 더한다 (추정기가 이미 인정하는 값이다. 카페 경로 결과는 같다).

## API 영향

없음.

## DB 영향

없음. 생성물은 파일이다.

## Event 영향

없음.

## 예외 상황

- 운영 잔액이 음수가 되는 날이 생기면 생성을 거부한다.
- 지원하지 않는 분석일(2026-09-01..11-01 밖)은 카페와 같이 오류다.

## 테스트 기준

- 같은 입력 → 같은 바이트, manifest 해시가 파일과 일치.
- 카페 프로필 출력이 변경 전과 같다 (기존 seed 테스트 전부 통과).
- 식당 원장: 화면 노출 필드에 `합성`·`시연`·`테스트`·`카페`·영문 소문자 카드 참조가 없다.
- 카드 분류명이 모두 자동 예상 분류표 또는 코드값에 있다.
- 반복 비용(식재료 제외)이 직전 3개월 ±15% 안.
- 운영·예비 계좌 잔액이 전 기간 0 이상.
- 적요 키워드 규칙으로 분류되지 않는 은행 행이 카드대금·대출·정산 외에는 없다.
- 두 시연 분석일(9/25·9/28)의 어제에 SALES_DROP·LARGE_EXPENSE 판정 조건이 성립한다 (`AnomalyDetectionService` 규칙 복제).
- `baselineE2e -PcafeAutoBaselineE2e=true -PcafeAutoDirectory=<식당 폴더>` 가 `CAFE_AUTO_BASELINE_VERIFIED` 를 출력한다. 카페 폴더로도 같은 테스트가 통과한다.
- 이상변화 알림 게시(알림 수신 설정·분류 확인·재분석)는 E2E 자동 예상 모드가 검증하지 않는다 — 운영 리허설에서 확인한다.
