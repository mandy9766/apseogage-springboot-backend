> 2026-09-21 S15P21A308-233 사용자 승인 결함 수정: DS-02·04는 연결 변경/소유 확인 소비와
> 최초 응답 receipt를 같은 Financial DB 트랜잭션에 저장한다. 같은 사업장·operation·키의
> 동일 요청은 Redis 장애에도 최초 마스킹 응답을 재생하며, 다른 본문·사용자·대상은
> `409 IDEMPOTENCY_KEY_REUSED`다. 새 요청의 Redis 선점 실패는 여전히 503이다.
> 기존 Redis-only 키는 본문 동일성 검증이 불가능하여 409로 거절한다. V33 배포는 별도다.
# FR-DATA — 데이터 연결·수집

2026-09-21 BE-006 후속: 성공한 전체 대출 목록의 누락 항목은 현재 부채 합계에서 제외하되
원본 행과 과거 Twin은 보존한다. 실패·오래된 응답·실행 자격을 잃은 워커는 최신 현재 목록을
변경하지 않는다. [Spec](../specs/2026-09-21-loan-current-snapshot.md).

> 2026-09-18 사용자 승인 후속: 보유 카드 연결·저장은 [상세 설계](../specs/2026-09-18-held-card-storage-analysis-design.md)와 [HC-01~05 REVIEW](../api-spec/endpoints/held-card.md)를 따른다. 기존 카드 매출 정산과 별개이며 승인/청구는 현금 유출로 합산하지 않는다. 요청36개월·관측 UNKNOWN·분석 미반영을 구분한다. 신규 Requirement ID를 만들지 않으며 이전 연결 기준의 카드 계약 차단은 이 승인 범위에서 구체화되었다.

> 2026-09-18 · S15P21A308-250 사용자 승인: FR-DATA-012 예정 관리의 공개 계약은 TX-06~09,
> FR-DATA-013 제외·복원은 TX-02를 사용한다. 참조된 예정 삭제는 과거 분석 보존을 위해 제한하며,
> 등록 재시도는 영속 요청 키로 중복 생성을 막는다. 2026-09-19 S15P21A308-250 후속 승인으로
> 단건·월간 예정을 새 Twin에 동결하여 승인 기본 예상의 12개월 현금 입력에 반영한다.
> 저장만으로 새 분석이 완료되지는 않는다. 새 분석 생성·가정 확인과 중복 지급 관계 확인이 필요하며
> 과거 버전은 보존한다. 상세 조건은 [TX 명세](../api-spec/endpoints/tx.md)를 따른다.

> 2026-09-09 연결 보완: 과거 최대 3년(36개월) 수집, 실제 제공 범위·누락 표시, POS 코드 방향 교정, 보유 카드 계약 차단 및 연결 시연/오류 복구는 [연결 기준](../api-spec/connection-flow-review.md)을 함께 적용한다. 12개월 화면·전망·Seed와 구분하며 HTTP REVIEW는 유지한다.

> ID 접두사: `FR-DATA` · 요구사항 수: 25 · 기준 버전: v1.5

이 문서는 데이터 연결·수집 영역의 기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 22건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [BE-003](../요구사항%20정의서.md#work-be-003) | 데이터 소스 등록·연결 요약·상태·재시도 API 구현 | 김민서 | Highest | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-023, FR-DATA-024, FR-DATA-025 |
| [BE-004](../요구사항%20정의서.md#work-be-004) | 사업용 계좌 1원 인증·복수 계좌·최대 36개월 Initial Sync 구현 | 김민서 | Highest | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-019, FR-DATA-024 |
| [BE-005](../요구사항%20정의서.md#work-be-005) | 계좌 거래 증분 동기화·중복 방지 구현 | 김민서 | Highest | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [BE-006](../요구사항%20정의서.md#work-be-006) | 부채 계정·대출 잔액·상환 정보 분리 구현 | 김민서 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-020 |
| [BE-007](../요구사항%20정의서.md#work-be-007) | Toss POS 서비스 코드·사업장 확인·표준 Import 구현 | 김민서 | Highest | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-023 |
| [BE-008](../요구사항%20정의서.md#work-be-008) | 카드 입금 가정 추정·사용자 확인 구현 | 박재명 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [BE-009](../요구사항%20정의서.md#work-be-009) | 배달 정산내역 Import 구현 | 박재명 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [BE-010](../요구사항%20정의서.md#work-be-010) | Import 사전 검증·부분 오류·중복 처리 구현 | 박재명 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [BE-011](../요구사항%20정의서.md#work-be-011) | 예정 수입·지출 등록과 분석 제외 API 구현 | 김민서 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [BE-018](../요구사항%20정의서.md#work-be-018) | Financial Twin 현금·부채·구성요소 조회 구현 | 김민서 | Highest | FR-DATA-019, FR-DATA-020 |
| [BE-042](../요구사항%20정의서.md#work-be-042) | 공통 비동기 Job 상태·재시도·멱등성 API 구현 | 최태선 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [FE-003](../요구사항%20정의서.md#work-fe-003) | POS·계좌 단계형 연결 안내·데이터 연결 센터 구현 | 김민서 | Highest | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-019, FR-DATA-020, FR-DATA-023, FR-DATA-024, FR-DATA-025 |
| [FE-004](../요구사항%20정의서.md#work-fe-004) | 카드·배달 파일 업로드와 오류 결과 화면 구현 | 김민서 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [FE-005](../요구사항%20정의서.md#work-fe-005) | 예정 현금흐름·제외 거래 관리 화면 구현 | 김민서 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018 |
| [FE-008](../요구사항%20정의서.md#work-fe-008) | 한 화면 대시보드·실제 12개월·적용 결과 전망 구현 | 박재명 | Highest | FR-DATA-019, FR-DATA-020 |
| [FE-020](../요구사항%20정의서.md#work-fe-020) | Initial Sync·Simulation·SAVED 재평가 Job 상태 UI 구현 | 박재명 | High | FR-DATA-025 |
| [INF-001](../요구사항%20정의서.md#work-inf-001) | 외부 금융·POS·정산 연동 범위 및 접근성 검증 | 김민서 | High | FR-DATA-001, FR-DATA-002, FR-DATA-003, FR-DATA-004, FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-008, FR-DATA-009, FR-DATA-010, FR-DATA-011, FR-DATA-012, FR-DATA-013, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-017, FR-DATA-018, FR-DATA-023 |
| [INF-003](../요구사항%20정의서.md#work-inf-003) | 12개월 비식별 Seed·골든 정답 Fixture 구성 | 최태선 | Highest | FR-DATA-021, FR-DATA-022 |
| [QA-002](../요구사항%20정의서.md#work-qa-002) | Sprint 1 인증·복수 사업장/계좌·Import·분류 통합 검증 | 박재명 | High | FR-DATA-019, FR-DATA-020 |
| [QA-005](../요구사항%20정의서.md#work-qa-005) | v1.3 핵심 E2E·5단계 사용성·브라우저 호환 검증 | 박재명 | High | FR-DATA-021 |
| [QA-006](../요구사항%20정의서.md#work-qa-006) | 권한·민감정보·외부 장애·성능 통합 검증 | 최주연 | High | FR-DATA-024 |
| [QA-008](../요구사항%20정의서.md#work-qa-008) | 12개월 Seed 시연·운영 체크리스트·대체 경로 확정 | 박재명 | High | FR-DATA-021, FR-DATA-022 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 요구사항 | 인수 조건 | 우선순위 |
| --- | --- | --- | --- |
| FR-DATA-001 | 사용자는 선택 사업장에 하나 이상의 사업용 계좌를 연결 또는 선택할 수 있어야 한다. | 계좌별 은행명, 마스킹 계좌번호, 현재 잔액, 마지막 성공 시각을 표시한다. | Highest |
| FR-DATA-002 | 최초 연결 시 현재 잔액과 가능한 범위의 최근 거래를 수집하되 수집 기준일 이전 최대 36개월 중 제공되는 범위를 수집해야 한다. | 제공자가 지원하는 실제 수집 기간·거래 건수·부족 기간과 분석 신뢰 수준을 표시한다. | Highest |
| FR-DATA-003 | 시스템은 마지막 성공 지점 이후의 신규 거래만 증분 수집해야 한다. | 같은 외부 거래가 재수집되어도 중복 저장되지 않는다. | Highest |
| FR-DATA-004 | 대출 정보 제공 시 잔액·원리금·상환일을 수집해야 한다. | 미지원 시 반복 출금 후보와 사용자 확인으로 대체한다. | Highest |
| FR-DATA-005 | 사용자는 POS를 연결하거나 표준 POS 파일을 업로드할 수 있어야 한다. | 실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수 있다. | Highest |
| FR-DATA-006 | POS에서 일시·결제금액·결제수단·취소·환불·주문 수를 수집해야 한다. | 원본에 없는 값은 ‘미제공’으로 보존한다. | Highest |
| FR-DATA-007 | POS가 제공하면 상품명·수량·상품별 매출을 수집해야 한다. | 제공 여부를 연결 화면에 표시한다. | Medium |
| FR-DATA-008 | 사용자는 POS 카드 매출과 확인된 실제 정산 입금을 근거로 제안된 공제율·입금 지연 가정을 확인·수정하거나 보류할 수 있어야 한다. | 추정 원본·근거와 사용자 승인값을 구분한다. 기존 AI Service는 계산된 추정의 설명·확인 질문만 생성하며 수치·날짜·정책 검증 실패 또는 AI 장애에도 직접 확인·수정·보류할 수 있다. 근거 부족·모호함은 숫자를 꾸며내지 않는다. 승인된 가정만 EXPECTED 계산에 사용하고 실제 OBSERVED와 중복 반영하지 않는다. 기존 정산 파일 어댑터는 유지하되 파일 확보를 필수로 요구하지 않는다. [S15P21A308-239 / BE-008 Spec](../specs/2026-09-14-settlement-assumption-be008.md) | Highest |
| FR-DATA-009 | 사용자는 배달 정산 엑셀 1종을 업로드할 수 있어야 한다. | 쿠팡이츠 이미지 기준 금액·공제 구성·산정 전후 정산·환급과 원본 행이 보존된다. 입금일은 필수가 아니다. 정상 명세 행의 영속 저장·재조회로 Import가 완료되며 날짜 없는 자료는 현금흐름으로 자동 반영하지 않는다. 저장 완료와 현금흐름 미반영을 응답·화면에서 구분한다. [240 / BE-009 사용자 승인 저장·완료 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md) | Highest |
| FR-DATA-010 | 업로드 전 파일 유형·필수 열·행 값을 검증해야 한다. | 오류 행과 오류 이유, 정상 행 수를 반환한다. | Highest |
| FR-DATA-011 | 동일 파일·동일 원본 거래의 중복 반영을 방지해야 한다. | 동일 데이터를 두 번 처리해도 건수와 합계가 증가하지 않는다. | Highest |
| FR-DATA-012 | 사용자는 예정 수입·지출을 직접 등록할 수 있어야 한다. | 금액·예정일·반복 여부·분류·설명을 저장한다. | Highest |
| FR-DATA-013 | 사용자는 개인 거래 또는 분석 제외 거래를 지정할 수 있어야 한다. | 제외 거래는 Twin과 Simulation 계산에서 빠지며 감사 이력은 남는다. | Highest |
| FR-DATA-014 | 데이터 소스별 수집 기간·건수·마지막 성공 시각·오류를 표시해야 한다. | 일부 실패 시에도 성공한 소스의 기존 데이터를 조회할 수 있다. | Highest |
| FR-DATA-015 | 실제 API 접근이 불가한 소스는 동일 내부 계약의 Mock Adapter를 제공해야 한다. | Mock과 실제 Adapter가 같은 정규화 결과를 생성한다. | Highest |
| FR-DATA-016 | 사용자는 데이터 소스를 재연결하거나 연결을 해제할 수 있어야 한다. | 연결 해제 시 영향 범위와 보존 정책을 안내한다. | Highest |
| FR-DATA-017 | 계좌이체 API는 테스트 거래 생성 범위로 제한해야 한다. | 일반 사용자 화면과 AI Tool에서 자동 송금을 제공하지 않는다. | Highest |
| FR-DATA-018 | 3~5년 연도별 매출 또는 부가가치세 자료를 보조 입력으로 받을 수 있어야 한다. | 장기 자료 미입력으로 Highest 흐름이 차단되지 않는다. | Medium |
| FR-DATA-019 | 복수 현금성 계좌 잔액을 합산하되 계좌별 원본과 합계의 구성 내역을 유지해야 한다. | Dashboard 현재 현금 합계와 계좌별 잔액 합계가 원 단위까지 일치한다. | Highest |
| FR-DATA-020 | 대출·마이너스통장 등 부채 계정은 현금성 계좌와 별도로 수집·표시해야 한다. | 가용 현금과 부채 잔액을 상계한 하나의 숫자로 표시하지 않는다. | Highest |
| FR-DATA-021 | 실제 금융·POS 과거 데이터 연동이 불가능한 시연 환경에는 실제 Adapter와 동일한 내부 계약의 비식별 합성 Seed를 `adapterMode=MOCK`으로 제공해야 한다. 별도 표준 POS 파일은 승인된 Import 경로에서 TEST_FIXTURE 출처로 제공할 수 있다. | MOCK 응답에서 `seedVersion`을 식별하고 REAL 이력과 분리하며, Seed로 연결 이후 Dashboard·카드·Simulation·비교·알림 흐름을 재현하는 기존 기준을 유지한다. 파일 출처(USER_FILE/TEST_FIXTURE/UNKNOWN)와 교육용 출처(EDUCATIONAL_PROVIDER)는 전송 방식과 별도다. TEST_FIXTURE 버전·manifest 해시를 원본/동결 분석까지 보존하고 혼합 분석도 테스트 자료 기반으로 표시한다. 미기록 과거 출처는 UNKNOWN이며 USER_FILE은 실데이터 인증이 아니다. | Highest |
| FR-DATA-022 | 기존 12개월 Seed 1.0.0/1.1.0을 불변 보존하고, 2.0.0은 고정 24개월(2024-09~2026-08)의 POS 매출·취소·환불, 정산 예정·실입금, 복수 현금성 계좌, 부채 상환, 반복비·일회성·예정 지출 및 카드 2장의 승인·청구·지급 상태를 제공한다. 전망은 별도 12개월이다. | 같은 버전을 반복 수집해도 원본 건수·합계가 증가하지 않는다. Manifest 기간·시간대·Schema·해시와 결정론적 ID, TEST_FIXTURE 출처를 검증한다. 제공기간 밖은 완전수집으로 위장하지 않고 카드 승인·청구를 은행 출금과 이중 계산하지 않는다. | Highest |
| FR-DATA-023 | Toss POS 연결은 앞서가게가 안내하는 앱 서비스 코드를 POS 단말에 입력하는 안내와 연결 후보 사업장 확인 절차를 제공해야 한다. | 사업장명·사업자번호 마스킹값·대표자·연락처·주소·영업시간 중 제공 가능한 항목을 확인한다. 서버의 설치·사업장 소유 검증과 사용자 확정 전에는 DataSource를 만들지 않는다. 앱 공통 코드만으로 소유를 인정하지 않는다. | Highest |
| FR-DATA-024 | 사업용 계좌 연결은 계좌번호 입력 후 1원 인증 등 제공자가 지원하는 소유 확인 절차를 거쳐야 한다. | 인증 성공 전 계좌를 활성화하지 않으며, 서비스가 조회만 수행하고 송금 권한을 갖지 않는다는 점을 표시한다. | Highest |
| FR-DATA-025 | 데이터 연결 완료 화면은 연결된 POS·마스킹 계좌·수집 예정 범위와 다음 Initial Sync 단계를 요약해야 한다. | 사용자가 연결 대상을 확인·수정할 수 있고, 선택 항목의 건너뜀과 연결 성공을 구별한다. 실제 연결 완료 후에만 동기화를 접수하며 시연에서는 실제 연결·업로드·분석 미실행을 명시한다. | Highest |
