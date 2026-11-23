# MR !129 · POS 동시 Import 후속 수정

## 범위와 기준

사용자가 앞선 검증에서 남은 POS 동시 업로드 오류의 수정·전달을 요청했다.
기존 MR !129 작업 브랜치와 전용 worktree에서 이어 진행하며 기준은 `9a88ad4`다.
커밋 직전 fetch에서 Develop은 `28bcf10`이다. 검증 중 추가된 알림·AI·Simulation 변경은
별도 병합하지 않았다. Financial 마이그레이션은 여전히 V8까지이며 V10 번호 중복은 없다.
기존 정규화 저장기·POS 스윕 수정과 주 작업 폴더의 미커밋 작업은 보존한다.

근거: FR-DATA-005·009·010·011, FR-JOB-001·002·005·006, NFR-007·014,
BE-009 저장/완료 계약, BE-010 부분 저장·중복·동시성 계약과 FIN-I11~15.
원본 I/O는 업무 저장 트랜잭션 밖이며 POS 중복 재검사·원본/결과/Job/processed_event의
원자 저장을 유지한다. 새 API·금액 계산·현금흐름 반영 기능은 추가하지 않는다.

## 재현된 원인

1. 두 파일의 검증·접수는 정상이며 같은 POS_STANDARD_FILE 소스를 재사용한다.
2. 첫 Import가 RUNNING을 커밋하고 S3를 읽는 동안 두 번째 Import도 RUNNING으로 전환한다.
3. V7의 `sync_job_one_running_per_source_uq`가 IMPORT에도 적용되어 두 번째 전환을 거부한다.
   직접 DB 회귀 테스트에서 `DuplicateKeyException`과 이 제약 이름을 확인했다.
   기존 Worker 통합 테스트에서는 DB 오류가 SERVICE_UNAVAILABLE로 매핑되어 Future가 실패한다.
4. 관련 소유 경계도 잘못돼 있었다. 일반 수집 스윕/다음 Job 조회/선점이 IMPORT를 제외하지 않는다.
   실제 Import 접수 후 조회하면 `SyncTrigger.MANUAL` enum 해석 오류가 발생했고,
   직접 선점은 Import를 가져간다. 파일 작업은 기존 Import Consumer가 소유해야 한다.

## 수정 및 DB 적용

- V7과 기존 V1~V9 파일은 수정하지 않는다. 새 `V10__import_job_running_scope.sql`에서
  실행 중인 일반 수집·파일 ID 없는 과거 IMPORT는 소스별 1개로 유지한다.
- 파일 ID가 있는 IMPORT는 `import_file_id`별 RUNNING 1개다. 다른 파일의 원본 준비는 병렬이며
  동일 파일 중복 실행은 소스가 잘못 달라도 DB가 거부한다. FAILED 부모 이후 새 재시도는 허용한다.
- 일반 수집의 대기 소스 조회·다음 Job 조회·직접 선점에서 IMPORT를 제외한다.
- 기존 사업장 advisory lock, POS 업무 키·값 재검사, processed_event, 저장 트랜잭션은 변경하지 않는다.
- Flyway의 PostgreSQL 트랜잭션 안에서 인덱스를 교체한다. Job/파일 데이터 삭제·상태 보정은 없다.
  이미 잘못된 동일 파일 RUNNING 중복이 있다면 migration을 실패시키며 임의로 정리하지 않는다.
- 적용 주체는 기존 Financial API Flyway다. `down -v`, V7 checksum 변경, 데이터 초기화는 필요 없다.
  공유/운영 DB에는 이번 작업으로 직접 적용하지 않는다. API 재시작/업그레이드 시 V10 적용을 확인한다.
- 작성 직전 fetch한 Develop에는 Financial V8까지, 현재 MR에는 V9가 있다.
  로컬에서 조회 가능한 전체 Git 이력에 Financial V10 예약 파일은 없었다.
  아직 푸시되지 않은 팀원 작업까지 확인한 것은 아니므로 병합 직전 번호를 다시 확인한다.

## 검증

- 수정 전 기존 POS 동시 처리 + 직접 DB 실행 전환: 2건 모두 실패(의도한 유니크 충돌).
- 새 V9 승급/실행 제한 테스트 6건: 수정 전 2건 실패, 4건 통과.
  다른 파일 허용·동일 파일 보호의 누락을 재현하고 기존 수집/legacy 제한을 비교 기준으로 확인했다.
- 수집 워커 경계 테스트: 실제 접수한 Import의 잘못된 enum 조회 및 선점을 재현했다.
- 수정 후 선택 회귀: **6 suites / 73건, 실패·오류·생략 0**, 2분 9초.
  POS 24(동시 처리 5회 포함), 배달 19, 승급 6, 수집 Worker 8, 수집 lease 8, Flyway 8이다.
- 독립 읽기 전용 리뷰에서 V10/쿼리/회귀 테스트/문서에 추가 차단 지적은 없었다.
  리뷰어가 테스트를 실행한 것은 아니며 아래 직접 실행 결과와 구분한다.
- 최종 Financial 전체 검증(2026-09-15 17:18 KST): **239 suites / 1,498건 모두 통과**,
  실패·오류·생략 0, bootJar 성공, 전체 명령 exit 0(5분 48초). 캐시 없이 재실행했다.
  이전 정규화 테스트 및 ArchUnit 검사도 포함하며 다른 서비스 전체 테스트를 뜻하지 않는다.
- 첫 전체 실행은 1,498건 중 1,495건 통과·3건 실패(6분 4초)였고 bootJar는 성공했다.
  실패는 RecurringPatternStorageMigrationTest의 V9 기준 migration 개수 검사 3곳뿐이었다.
  V1 이후 9건, 빈 DB 10건, V2 이후 8건으로 갱신했다. 기존 데이터·체크섬·34개 테이블 보존
  검사는 유지했고 위 최종 전체 검증을 다시 실행했다. 이 기대값 보정도 별도 읽기 리뷰를 받았다.

```powershell
# JAVA_HOME=Java 21, 저장소 밖 init script로 ASCII 출력 경로/UTF-8 지정
.\gradlew.bat --offline --no-daemon --console=plain `
  -I C:/Users/SSAFY/Desktop/특화프로젝트/reviews/mr129-fix.init.gradle `
  :financial-service:test --tests '*PosFileImportTransactionTest' `
  --tests '*DeliveryImportTransactionTest' --tests '*ImportJobConcurrencyMigrationTest' `
  --tests '*SyncJobLeaseTest' --tests '*SyncJobWorkerTest' --tests '*FlywayMigrationTest' `
  --rerun-tasks --no-build-cache --max-workers=3

# 최종 전체 검증
.\gradlew.bat --offline --no-daemon --console=plain `
  -I C:/Users/SSAFY/Desktop/특화프로젝트/reviews/mr129-fix.init.gradle `
  :financial-service:test :financial-service:bootJar `
  --rerun-tasks --no-build-cache --max-workers=3
```

환경은 Java 21.0.12.1, Gradle 8.14.4, PostgreSQL 17.11 Testcontainers다.
실제 DB를 사용하며 외부 S3는 테스트 대역이다. 동시 파일 테스트는 두 원본 읽기를 barrier로
겹치게 하고 5회 반복한다. I/O 중 DB 트랜잭션이 열리지 않음과 최종 저장/중복 합계 1건씩도 검사한다.
별도 소유 컨테이너에서 V9 기존 데이터를 V10으로 승급해 행·checksum 보존, 두 guard 및 재적용을 검증한다.
기존 deprecated API 및 JVM class sharing 경고는 있었으며 실패는 없었다.
`git diff --check`와 추가 문서 상대 링크 확인도 통과했다.

## 문서 영향과 제외 범위

수정: ERD의 실행 인덱스 메모, 내부 Import 저장 경계, CURRENT_STATE와 이 검증 기록.
앞선 정규화 검증 기록에는 이 후속 기록의 링크만 추가하고 당시 실패·수치·범위는 보존했다.
고정 아키텍처·서비스/스키마 소유권·테이블/컬럼 수·공개 HTTP·이벤트·ENGINE_VERSION은 불변이다.
FR/NFR/BR 및 통합 요구사항은 기존 인수 조건을 복원하는 수정이므로 문구를 바꾸지 않는다.
기존 병합된 BE-007/009/010 Spec과 과거 검증 기록은 이력으로 보존한다.
활성 Excel 원본 변경 대상은 없으며 프런트/다른 서비스·실제 S3/Kafka·공유 DB·배포·원격 CI는
이 로컬 DB 회귀 검증으로 완료했다고 주장하지 않는다. MR 병합·Jira 상태 변경은 하지 않는다.
