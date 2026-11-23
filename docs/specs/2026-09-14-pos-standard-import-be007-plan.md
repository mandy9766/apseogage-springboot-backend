# BE-007 Implementation Plan

> For agentic workers: execute this approved scope in the current session; use executing-plans and TDD. Commit/push require a separate user request.

**Goal:** 저장된 표준 POS CSV를 기존 Financial 원본·일별 매출 테이블로 안전하게 반영한다.

**Architecture:** 기존 파서에 원본 행 추적을 추가한다. importfile/application의 내부 서비스가
settlement/infrastructure의 JDBC 저장소를 조립하며 Financial 소유 테이블만 사용한다.

**Tech Stack:** Java 21, Spring Boot 4, PostgreSQL 17, JUnit/Testcontainers.

**Spec:** [BE-007](2026-09-14-pos-standard-import-be007.md)

## Global Constraints

- 고정 아키텍처·DDL·외부 HTTP/Event·UI 변경 없음.
- 사전 업로드 및 IMPORTING 상태의 POS_SALES 등록은 BE-010 호출자 책임.
- 매출을 cash_flow_event로 생성하지 않는다. 원본/사업장/매장·파일 해시를 검증한다.
- 전체 유효 파일만 원자 반영하며 재처리 시 건수/합계와 최초 원본 참조를 보존한다.

## Task 1 — 파서 원본 추적·검증

- [x] FileImportTest 기준선 결과 확인.
- [x] integration/StandardPosFileParserSafetyTest.java에 음수 주문·영업 여부·CSV/헤더 오류와 원본 행 추적 실패 테스트 작성/실행.
- [x] StandardPosFileParser.Result에 sourceRows를 추가한다. ParsedRow(rowNumber, sourceLineNumber, rawLine, value)는 정상 행과 같은 순서다. 기존 parse/validRows 접근을 유지한다.
- [x] 해당 테스트와 기존 파일 파서 회귀 테스트 실행.

## Task 2 — 원자 저장

- [x] importfile/PosStandardImportServiceTest.java에 PostgreSQL fixture를 만들고 저장 호출 실패를 확인한다.
- [x] PosStandardImportService.importFile(long businessId, long storeId, long importId, String verifiedStoreCode, byte[] content)를 구현한다.
- [x] JdbcPosImportRepository가 scope와 소스/파일 상태를 잠금 조회하고 같은 일별 키를 검사한다. 같은 값은 중복, 다른 값은 DUPLICATE_IMPORT 오류, 신규만 source_record와 pos_daily_sales에 저장한다.
- [x] 모든 오류에서 기존 행 보존, 다른 사업장/매장 거절, 원본 해시 불일치·상태 위반 거절, 동시 재처리 후 1건만 저장됨을 검증한다.

## Task 3 — 통합 검증과 기록

- [x] Financial 전체 test와 bootJar 실행.
- [x] 파서/저장 코드 및 요구사항 대조 리뷰. 발견한 결함은 재현 테스트로 수정.
- [x] CURRENT_STATE, field-mapping, IMP 문서에 실제 구현과 남은 호출자 경계를 기록.
- [x] git diff --check 및 root 418 변경/ai.zip 보존 확인. 커밋·푸시하지 않고 결과 인계.
