# 시연 가게 연결 흐름 — 화면만으로 준비·시연

작성일: 2026-09-25

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-DATA-002 (최대 36개월 중 제공 범위 수집, 부족 기간 표시)
- FR-DATA-008 (배달·카드 정산 자료 가져오기)
- FR-DATA-021 (시연 Seed 연결 이후 Dashboard·Simulation 흐름 재현, TEST_FIXTURE 출처 보존)

관련 API:
- IMP-01·IMP-02 (가져오기 검증·적용, 기존) · DS-02 (소스 연결, 기존 LOAN 포함) · DS-06 (연결 가능 계좌 조회 — 응답 필드 추가) · HC-01·HC-02 (보유 카드 후보·연결, 기존)
- 신규: `POST /businesses/{b}/stores/{s}/demo-seed/pos-import`, `POST /businesses/{b}/stores/{s}/demo-seed/settlement-import`

관련 Event:
- 없음 (가져오기는 기존 IMPORT Job·Outbox 경로를 그대로 쓴다)

이전 Spec:
- docs/specs/2026-09-25-scoped-demo-seed-routes.md
- docs/specs/2026-09-25-restaurant-demo-seed.md

요구사항과 차이:
- 없음. 시드 라우팅 사업장에서만 동작하는 시연 경로다. 실계좌 사업장의 동작은 바꾸지 않는다

API 변경 여부:
- 있음 — 신규 2개, DS-06 응답에 `loanAccounts` 추가 (하위 호환)

Event Contract 변경 여부:
- 없음

## 목표

시드 라우팅 가게(싸피식당·리허설)의 준비와 시연을 **운영자 스크립트 없이 화면만으로** 한다.

```
① POS 연결      [POS 연결] (시드 가게) · CSV 업로드(유지)
② 계좌 연결      N개 선택 → 1원 인증을 차례로 → 대출 선택·연결
③ 카드 연결      N장 선택 → 선택한 카드만 연결
④ 정산 자료 연결  [카드·배달 정산 불러오기] (시드 가게, 접수만) · 쿠팡이츠 엑셀(유지)
⑤ 분석하기       계좌·대출 수집 → (접수된) 정산 불러오기 → 카드 수집 → 분석
```

## 구현 범위

### Financial
1. `BusinessDemoPort.importSources(business)` → `Optional<DemoSeedImportSources(datasetVersion, manifestHash, posCsv, settlementsJson)>`.
   `DemoSeedRouting` 이 사업장별 디렉터리를 기억하고, 호출 시 `manifest.json`·`raw/settlements.json` 을 다시 읽어 manifest 의 sha256 과 대조한다. POS CSV 는 fixture 의 POS 행으로 `generate_seed_200.pos_csv` 와 같은 바이트를 만든다.
2. `DemoSeedImportService.importPos / importSettlements` — 기존 `DeliveryImportService.validate` + `accept` 를 그대로 호출한다 (TEST_FIXTURE 출처, `ABORT_ALL`). 같은 파일을 이미 적용했으면(`DUPLICATE_IMPORT`) 기존 Job 을 200 으로 돌려준다.
3. 정산은 은행 수집의 시드 근거(`baseline_source_document`)가 없으면 **`SEED_SOURCE_NOT_COLLECTED` (409)** — 은행 수집 뒤 다시 부르라는 뜻.
4. `POST /internal/demo-seed-imports/pos`, `POST /internal/demo-seed-imports/settlements` (Idempotency-Key UUID 필수). 라우팅되지 않은 사업장은 404.
5. DS-06 응답에 `loanAccounts: [{loanId, productName, outstandingBalance, connected}]` — 시드 라우팅 사업장만 채우고 그 밖은 빈 배열.

### Gateway
6. `POST /api/v1/businesses/{b}/stores/{s}/demo-seed/pos-import`, `.../settlement-import` → 위 내부 경로. 권한 확인(`UserPermissions.access`)과 매장 매핑은 기존 가져오기와 같다. 응답은 기존 가져오기 접수(`jobId`, `status`)와 같은 모양, `Location: /api/v1/businesses/{b}/jobs/{jobId}`.
7. `SEED_SOURCE_NOT_COLLECTED` 를 그대로 전달한다. DS-06 투영에 `loanAccounts` 를 추가한다.
8. OpenAPI·`frontend/src/shared/api/schema.d.ts` 재생성, `docs/api-spec/endpoints/{imp,ds}.md` 갱신.

### Frontend
9. POS 단계: 시드 가게면 **[POS 연결]** 버튼 → pos-import → Job 완료까지 진행 표시 → 요약에 "POS 연결 완료 · N건". CSV 업로드는 그대로 둔다.
10. 계좌: 고른 계좌를 **차례로** 인증한다 (`allDone` 을 "고른 계좌가 모두 끝났을 때"로). 인증 박스 문구는 "N개 중 k번째". 계좌가 끝나면 **대출** 묶음(`loanAccounts`)을 보여주고, 고른 대출은 DS-02 `{type:LOAN, provider:MOCK, adapterMode:MOCK, seedVersion}` 로 연결한다 (이미 연결된 대출은 `connected`).
11. 카드: 여러 장 선택(토글). 선택한 카드만 연결한다. 계좌 완료 시 모든 카드를 자동 연결하던 동작과 정의되지 않은 `setAutoCards` 호출을 없앤다.
12. 정산 단계: 시드 가게면 **[카드·배달 정산 불러오기]** — 요청을 기록(draft `settlementRequested`)만 한다. 쿠팡이츠 엑셀 업로드는 그대로 둔다.
13. 분석하기(`collectBeforeAnalysis`): 수집 순서를 계좌·대출 → 정산 불러오기(요청된 경우, `SEED_SOURCE_NOT_COLLECTED` 면 오류로 멈추지 않고 안내 후 재시도 가능) → 카드로 바꾼다. 영수증(sessionStorage)으로 끝난 단계는 다시 하지 않는다.

## 제외 범위

- 실계좌(SSAFY) 사업장의 흐름 변경, 실제 POS사·카드매출 조회 연동.
- 화면 출처 라벨 문구("시연용 자료", "테스트 자료 기반") 변경.
- 로그인 후 연결 화면으로 가는 동작(시연에 쓰기로 해 유지).
- REAL 대출 연결(authorizationCode).

## 핵심 설계

- **실제 가져오기 파이프라인 재사용**: 새 서비스는 검증·적용·Job·Outbox 를 새로 만들지 않는다. 운영자 스크립트와 같은 바이트·같은 출처라 파일 해시·중복 판정이 같다.
- **시드 라우팅 사업장만**: 라우팅이 없으면 404. 실패한 시드가 다른 경로로 대체되지 않는다.
- **정산 순서 제약은 분석하기가 푼다**: 정산 단계는 요청만 기록하고, 은행 수집 직후 실행한다. 서버는 근거가 없으면 409 로 알려 준다.
- **멱등성**: 신규 두 경로는 Idempotency-Key 로 접수 재시도를 합치고, 같은 파일 재적용은 기존 Job 을 돌려준다. 대출은 `loanAccounts.connected` 와 소스 목록으로 중복 연결을 막는다.

## API 영향

- 신규 2개 (위), DS-06 응답 필드 추가(하위 호환). `docs/api-spec/endpoints/imp.md`, `ds.md` 갱신.

## DB 영향

- 없음 (기존 `import_file`·`sync_job`·`data_source` 를 그대로 쓴다).

## Event 영향

- 없음.

## 예외 상황

- 라우팅되지 않은 사업장의 신규 경로 호출 → 404.
- 시드 파일 해시가 manifest 와 다르면 → 오류(적재하지 않는다).
- 정산 요청이 있지만 은행 수집이 실패하면 → 분석하기가 수집 실패로 멈춘다(기존 동작).
- 계좌 인증 시작 한도(`VERIFICATION_MAX_BUSINESS_STARTS`, 기본 10) 초과 → 기존 RATE_LIMITED 안내.

## 테스트 기준

- Financial: 은행 수집 전 정산 → 409 / 수집 후 → SUCCEEDED / 재호출 → 같은 Job 200 / POS 바이트 = Python `pos_csv` / 라우팅 없음 → 404 / 해시 변조 → 거부. DS-06 `loanAccounts` 시드·비시드.
- Gateway: 신규 경로 권한·매장 매핑·오류 전달, 위조 헤더 무시, OpenAPI 경로 존재.
- Frontend: 계좌 2개(및 3개) 차례 인증 후 onDone 1회·길이 N / 카드 N장 선택·N번 연결 / POS 버튼 → Job 완료 표시 / 정산 요청 → 분석하기가 은행 뒤·카드 앞에 불러오기, 409 처리 / 기존 연결 흐름 테스트 유지.
- 운영 리허설: 스크립트 없이 화면만으로 자동 기본 예상 12개월·알림까지.
