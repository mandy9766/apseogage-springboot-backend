# S15P21A308-250 / FE-005 예정 현금흐름 계산 연결

사용자가 2026-09-19 승인한 범위: FR-DATA-012 예정 단건·월간 반복을 새 Twin과 12개월 현금 예상에 연결한다. 기존 화면, 과거 동결 결과, 자동 갱신 기본 비활성은 보존한다. 커밋·푸시·배포 권한은 없다.

## 설계

- Financial V30에 `financial_twin_cash_flow.planned_schedule` JSONB를 추가한다. 새 PLANNED 행만 `{ "recurrence": null 또는 기존 규칙 }`을 복사한다. 과거 NULL은 미수집이며 현재 원장으로 보정하지 않는다.
- 새 Twin의 동결 행에서만 단건과 MONTHLY/1/LAST_CALENDAR_DAY 회차를 만든다. 월간은 KST 기준 오늘부터 기준월+11월 말까지, 시작/종료일을 포함한다. 시작은 기존 effectiveFrom(없으면 plannedAt)을 따른다. 오늘 날짜는 아직 예정인 당일 현금으로 포함한다. 과거 단건은 확인 필요로 남긴다.
- 원본 `cfe_` ID를 단건 키, `cfe_:YYYY-MM-DD`를 반복 회차 키로 사용한다. 같은 금액·날짜의 별도 예정은 합치지 않는다. 반복 원본을 별도의 단건으로 추가하지 않는다.
- 승인 기본 예상의 기존 scheduledCash → futureCash 경로를 재사용한다. Simulation schema 2가 이미 동일 futureCash를 사용하므로 신규 공개 DTO를 만들지 않는다. schema 1 과거 결과를 소급 변경하지 않는다.
- 입력 동결 내부 DTO에 userPlanned 표시를 추가해 날짜 정밀도와 기존 시각 정밀도의 차이를 구분한다. 기존 JSON의 누락 값은 false로 읽는다.
- 기존 replacesSourceKey에 의한 명시적 지급 대체와 중복 키 검사를 유지한다. 비용 지급과 관계가 미확인인 예정 지출은 기존 CASH_OUTFLOW_RELATION_UNCONFIRMED를 유지한다. 예정 등록만으로 매출·발생 비용을 추론하지 않는다.
- 반복 규칙을 변경 지문에 포함한다. 제외 항목은 기존 복사 조건으로 제거되며 과거 Twin은 그대로다.
- FE의 미연동 안내를 새 분석 생성·가정 확인 필요 안내로 바꾼다. 저장 성공을 분석 완료로 표시하지 않는다.

## 실행 계획

### 1. 동결·계산 회귀
Files: financial/twin의 PlannedCashProjectionTest 신규, ApprovedBaselineStorageTest, TwinInputStateReader.
- [x] 기존 writer→BaselineInputReader 테스트로 단건/반복 누락과 반복만 변경 시 지문 불변 실패를 확인한다.
- [x] V30·TwinRepository 복사·PlannedCashProjector/Reader·BaselineInputReader 입력을 구현한다.
- [x] 월말·윤년·당일·종료일·12개월·사업장/매장·제외·과거 불변을 검증한다.

### 2. 승인 계산·소비자
Files: BaselineInput.ScheduledCash, ApprovedBaselineProjector, ApprovedBaselineStorageTest.
- [x] 기존 승인 저장 경로에서 futureCash와 월별 증분을 검증한다.
- [x] 명시적 대체·미확인 중복 차단·과거 단건·동일 값 별도 예정 회귀를 확인한다.
- [x] Simulation의 schema2 기존 futureCash 소비 관련 검사를 실행한다.

### 3. 화면·문서·인수
Files: frontend planned-cashflows 컴포넌트/테스트, FR-DATA, tx.md, financial.md, ERD/schema ownership, CURRENT_STATE, 검증 기록.
- [x] 기존 레이아웃을 보존해 분석 조건 안내를 수정하고 FE 회귀를 실행한다.
- [x] Financial DB 테스트·빌드, FE 타입/린트, 가능하면 공개 HTTP 통합을 실행한다.
- [x] 독립 리뷰 후 실제 실행한 검사와 미검증 범위를 기록한다.

Ruling: 기존 승인 기본 예상의 안전 장치를 유지한다. 예정 금액이 들어왔다는 이유로 부족한 자료를 COMPLETE로 승격하지 않는다. 기존 가정과 중복 여부가 확인되지 않으면 사용자가 별도 지급 입력을 정리해야 한다.

리뷰 보완: 공개 Twin의 기존 지급 대체 선택 목록에도 동결 회차를 포함한다. Gateway는 기존 ULID만
허용하던 검증을 `cfe_<ULID>:YYYY-MM-DD`의 실제 달력 날짜까지 허용하도록 확장한다. 공개 필드·URL은
추가하지 않는다. 회차 선택과 공개 날짜 표시는 실제 HTTP 확장 인수에서 함께 확인한다.
