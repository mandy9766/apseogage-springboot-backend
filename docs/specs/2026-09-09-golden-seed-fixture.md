# 12개월 비식별 Seed·골든 정답 Fixture 구성

작성일: 2026-09-09

Jira: S15P21A308-227 (Sprint 1) — 문서 업무 INF-003

상태: 2026-09-09 사용자 승인 추천안 반영. Backend 구현 전 팀 대조 필요.

근거 Requirement:
- FR-DATA-021
- FR-DATA-022
- FR-BT-001
- FR-BT-002
- FR-BT-003
- NFR-001
- NFR-002
- NFR-004
- NFR-006
- BR-030

관련 API:
- DS-01 · DS-02 · DS-03 · DS-04
- POS-05 · POS-06 · POS-08
- SYNC-01

관련 Event:
- 없음

이전 Spec:
- 없음

요구사항과 차이:
- 기존 INF-003의 실제 9→3 Backtest 실행·오차 계산 범위를 QA-009로 분리한다.

API 변경 여부:
- 있음

Event Contract 변경 여부:
- 없음

## 목표

외부 금융망·POS 이력을 사용할 수 없어도 실제 Adapter와 같은 내부 계약으로 적재할 수 있는 12개월 합성 Seed와, 정규화·Twin·Baseline·대표 Simulation을 독립적으로 검증할 수 있는 원 단위 골든 정답을 제공한다.

## 구현 범위

- 고정 기간 `2025-09-01~2026-08-31`, 시간대 `Asia/Seoul`, Simulation 기준월 `2026-09`
- 사업자 1개, 매장 1개, 현금성 계좌 2개, 부채 계좌 1개, POS 채널 1개, 정산사 1개
- POS 일별 매출·취소·환불·결제수단·주문 수, 정산 예정·실입금, 계좌 입출금, 반복비·일회성·예정 지출, 부채 원금·이자, 성수기·비수기와 정산 지연
- `infra/seed/1.0.0/manifest.json`
- `infra/seed/1.0.0/raw/{accounts,bank-transactions,pos-sales,settlements,planned-expenses}.json`
- `infra/seed/1.0.0/normalized/cash-flow-events.json`
- `infra/seed/1.0.0/golden/{financial-twin,baseline-result,scenario-results,expected-metrics}.json`
- Financial Mock Adapter가 동일 계약으로 Seed를 읽는 Loader/Factory
- 같은 Seed 재적재의 데이터 멱등성 검증
- 골든 Fixture Schema·파일 해시·수작업 계산 근거 검증

## 제외 범위

- BT-01·BT-02 Controller와 실제 9→3 Backtest 실행
- MAE·WAPE·Benchmark 계산
- Dashboard·비교·알림 전체 E2E와 시연 Runbook
- 실제 사용자 금융·POS 원본의 익명화 또는 반입
- 운영 Public Seed reset/load API

## 핵심 설계

### Fixture 구조와 버전

`manifest.json`은 `seedVersion=1.0.0`, `inputSchemaVersion`, 기간, 시간대, 기준월, 파일별 SHA-256, 생성 규칙 버전을 가진다. 공개된 버전은 덮어쓰지 않는다. 잘못된 값 수정은 PATCH, 호환 사례 추가는 MINOR, Schema 파괴 변경은 MAJOR 버전으로 새 디렉터리를 만든다.

모든 원본은 결정론적 `sourceRecordId`를 가진다. 멱등 키는 `businessId + dataSourceId + seedVersion + sourceType + sourceRecordId`다. 같은 파일의 전체·부분 재적재와 다른 Idempotency-Key의 재동기화에서도 같은 원본을 upsert한다.

### MOCK·REAL 격리

Seed DataSource는 `adapterMode=MOCK`과 `seedVersion`을 함께 저장·반환한다. REAL·FILE DataSource에는 Seed를 합치지 않는다. Mock↔Real 전환은 기존 DataSource를 재활성화하지 않고 별도 연결·이관 작업으로 다룬다. 운영 프로파일에서는 임의 Loader 실행을 비활성화하고 Secret·실제 계좌번호·개인정보를 Fixture와 로그에 넣지 않는다.

### 골든 정답

Raw 입력, 정규화 기대 결과, Twin 기대 결과, Engine 기대 결과를 분리한다. 골든 정답은 현재 Engine 출력을 복사하지 않고 독립된 수작업 계산표에서 만든다. 모든 금액은 원 단위 정수이며 나눗셈은 마지막 단계에서만 `HALF_UP`을 적용한다.

필수 사례는 채용, 장비 일시불·분할, 원재료 사용량·단가 변화, 비용 대체, 수수료 중복 방지, POS 취소·환불, 정산 지연, 월중 Cash Gap, 최소 유지 잔액 위반, 기준월 중복, 부채 원금·이자, 기간 내 회복·미회복이다. Cash Gap과 최소 유지 잔액 위반은 별도 정답으로 둔다.

## API 영향

- DS-01·02·03·04: `adapterMode=MOCK` 응답에 `seedVersion` 필수
- POS-05·06·08: MOCK 연결 세션과 확정 DataSource의 `seedVersion` 유지
- SYNC-01: 같은 Seed 반복 적재 시 거래·POS·정산 건수와 합계 불변
- 신규 외부 API 없음

## DB 영향

- 기존 `financial.data_source.seed_version`을 사용한다.
- 기존 `financial.source_record`의 외부 ID 또는 fingerprint 중복 방지 계약을 사용한다.
- 이번 Spec 자체는 Migration을 추가하지 않는다. 구현 분석에서 위 계약으로 멱등성을 보장할 수 없으면 적용된 Migration을 수정하지 않고 새 Spec·새 Migration으로 보완한다.

## Event 영향

없음. Seed 적재는 Financial 내부 수집·정규화 계약이며 새 Kafka Topic이나 Payload를 만들지 않는다.

## 예외 상황

- Manifest와 파일 해시 불일치: 적재 전부 거부, 부분 반영 금지
- 지원하지 않는 `inputSchemaVersion`: 적재 거부
- MOCK DataSource의 `seedVersion` 누락·불일치: 연결 또는 동기화 거부
- 같은 Seed 재적재: 성공 처리하되 신규 원본 건수 0, 기존 합계 불변
- REAL과 MOCK 혼합 시도: 거부하고 기존 이력 유지
- 골든 정답과 Engine 결과 불일치: 골든 파일을 Engine 결과로 덮지 않고 요구사항·수작업 근거·구현 순으로 재검토

## 테스트 기준

- Manifest Schema와 모든 파일 SHA-256 검증
- 같은 Seed 전체 적재 2회 후 원본 건수·월 합계·Twin 입력 합계 동일
- 부분 적재 후 전체 재적재 결과가 최초 전체 적재와 동일
- MOCK 응답에 같은 `seedVersion`이 DS·POS 흐름 전체에서 유지
- REAL DataSource와 Seed 원본이 결합되지 않음
- 정규화 기대 결과가 Raw 입력과 원 단위로 일치
- 골든 경계 사례가 독립 수작업 정답과 일치
- 같은 입력·엔진·규칙 버전 2회 실행 결과가 원 단위까지 동일
