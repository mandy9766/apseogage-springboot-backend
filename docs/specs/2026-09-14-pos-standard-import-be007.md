# S15P21A308-236 / BE-007 표준 POS 파일 정규화·저장

## 범위와 근거

2026-09-14 사용자가 제안된 다음 업무인 표준 POS 파일 처리의 진행을 승인했다.
최신 Develop `3c5a776`에서 기존 승인된 worktree에 236 브랜치를 만들었다.
FR-DATA-005·006·007·010·011, FR-NORM-003, BR-001을 구현 근거로 삼는다.
고정 아키텍처의 Financial Batch 원본 처리 책임과 financial 스키마 소유권을 유지한다.

기존 StandardPosFileParser와 확정된 capability-matrix §3.2 CSV 형식을 재사용한다.
파서를 새로 만들거나 Toss 설치 계약을 추측하지 않는다. POS 일별 집계는 현금 입금이
아니므로 cash_flow_event, Twin, 정산 예상, Job 성공 이벤트를 생성하지 않는다.

## 내부 처리 경계

- BE-010 호출자가 인증·사업장/매장 권한, 실제 원본 Object Storage 저장,
  import_file 등록과 실행 상태 전이를 맡는다. 공개 HTTP 엔드포인트는 추가하지 않는다.
- 내부 서비스는 businessId, storeId, importId, 서버가 확인한 매장 코드, 원본 bytes를 받는다.
  이 값은 브라우저가 임의로 제출하는 권한 증명이 아니다. 호출자는 저장소에서 읽은 원본을
  전달하고, 서비스가 등록된 file_hash와 SHA-256을 다시 대조한다.
- 기존 import_file과 data_source를 같은 사업장·단일 매장으로 조회/잠금한다.
  POS_SALES, POS 소스, CONNECTED/PARTIAL, IMPORTING 상태만 처리한다.
  다른 사업장/매장, 해제된 소스, 파일 바꿔치기, 미확인 매장 코드는 반영하지 않는다.
- 한 파일 전체가 유효한 경우에만 source_record와 pos_daily_sales를 원자적으로 저장한다.
  오류가 있으면 정상·오류 행 수/이유를 반환하고 저장하지 않는다. BE-010의 정상 행만
  선택 처리, 공통 업로드, 상태 전이, 사용자 선택 및 여러 소스 대사는 이번 범위 밖이다.
- 일별 키가 이미 있고 값이 같으면 기존 원본 참조를 보존하고 중복으로 반환한다.
  값이 다르면 기존 행을 덮어쓰지 않고 전체 트랜잭션을 롤백한다.
- 동일 소스에 대한 동시 파일 처리는 data_source 행 잠금으로 직렬화하고 기존 DB UNIQUE를
  최종 방어선으로 사용한다. 새 테이블·Migration·스키마 소유권 변경은 없다.

## 원본과 값 보존

source_record.import_file_id와 payload_location은 최초 반영 원본 파일을 참조한다.
payload_hash는 원본 CSV 데이터 행(줄바꿈 제외 UTF-8)의 SHA-256이다. 저장소의 파일과
해시를 대조하여 원본 행을 찾을 수 있다. source_fingerprint는 날짜·결제수단·매장·금액 등
정규화된 업무 값으로 계산하며 파일명·파일 ID·행 순서·수집 시각을 넣지 않는다.
occurred_at은 날짜만 제공되는 집계 파일에서 임의 시각을 만들지 않고 NULL로 둔다.
item_sales는 미제공이므로 NULL이다. provider/is_mock/seed_version은 원래 소스의 값을
유지하며 파서의 legacy provider=MOCK 값을 실연동 판정에 사용하지 않는다.

표준 파일에 한해 이미 CONFIRMED인 §3.2의 선택 열 기본값(취소/환불 0, 영업 Y)과
순매출 차감 계산을 유지한다. 이 규칙을 외부 POS 원본의 미제공 값에 확장하지 않는다.
음수 주문 수, 잘못된 영업 여부, 중복 헤더, 깨진 CSV/UTF-8은 오류로 반환한다.
원본 행 위치를 보존하고 기존 Result.validRows/invalidRows/totalRowCount 접근을 유지한다.
파일은 20 MiB 이내이며 정규화 전에 비어 있지 않은 데이터 행을 최대 10,001개까지 센다.
초과 시 행별 객체를 만들지 않고 파일 수준 오류 하나를 반환한다. 이때 totalRows=10,001은
관찰한 하한이며 전체 파일의 정확한 행 수나 정상/오류 분류 건수를 뜻하지 않는다.

## 공개 연결의 남은 의존성

IMP-01~03은 REVIEW이며 validate의 JSON Content-Type과 Binary Request Part가 충돌한다.
BE-010 업로드/Object Storage·실행 상태 처리, 표준 파일용 DataSource 준비와 Gateway 공개
경로가 아직 없다. POS-05~08은 설치 진위·merchantId 소유 매칭이 미확정이다.
기존 연결 화면은 파일명 시연이며 내부 서비스를 직접 연결하지 않는다.
이 구현과 DB 테스트만으로 FR-DATA-005 전체 업로드 흐름이나 BE-007 Done을 선언하지 않는다.

## 검증 계획

1. 기존 FileImportTest를 변경 전에 실행한다.
2. 원본 행 추적 및 잘못된 값 테스트를 먼저 실패시킨 뒤 파서를 보완한다.
3. 실제 PostgreSQL에서 원본/매출 저장, 수치/NULL 보존, 재처리, 충돌 롤백,
   잘못된 사업장/매장/소스/상태/해시, 동시 호출을 검증한다.
4. Financial 전체 테스트·bootJar 및 git diff --check를 실행하고 관찰한 결과만 기록한다.

커밋·푸시·MR·Jira 상태 변경, 운영/공유 DB 적용은 이번 요청에 포함되지 않는다.

## 직접 실행·리뷰 결과

2026-09-14 10:53 KST 최종 실행: `:financial-service:test :financial-service:bootJar --rerun-tasks`.
Java 21.0.12.1과 로컬 UTF-8 컴파일 init script를 사용했다.
**185 suites, 1,175개 테스트, 실패/오류/생략 0, BUILD SUCCESSFUL (3분 18초)**.
새 PostgreSQL 저장 테스트 19개와 파서 안전성 테스트 9개를 포함한다.
JAR 생성, 추적/신규 파일의 diff 공백 검사와 원래 418 작업의 보존도 확인했다.

변경 전 기존 FileImportTest는 통과했다. 새 파서 안전성 7개 중 6개가 기대한 결함으로
실패하는 것을 먼저 확인했고, 저장 테스트 최초 실행은 미구현 서비스 타입으로 컴파일이 실패했다.
구현 뒤 파서/저장 테스트를 통과시켰다. 이후 큰 정수 차감 오버플로를 추가 테스트로 재현·수정했다.
독립 정적 리뷰의 과다 행 파일 오류 객체 누적 지적은 실패 테스트로 재현하고 사전 제한으로 수정했다.
수정 재리뷰에서 추가 조치가 필요한 결함은 없었다. 리뷰 자체는 테스트 실행을 대신하지 않는다.

초기 1,174개 전체 통과 후 리뷰 수정 및 1개 테스트가 추가되어 위 최종 전체 실행을 다시 했다.
금융/POS 외부 API, Object Storage 업로드, 공개 HTTP와 프론트 연결, 다른 서비스의 전체 테스트는
이번 실행 범위가 아니다. 변경한 Java 클래스/주석 외 공통 복제 파일이나 빌드 의존성은 없다.
기존 deprecation 및 JVM class sharing 경고는 출력됐으며 테스트 실패는 없었다.
