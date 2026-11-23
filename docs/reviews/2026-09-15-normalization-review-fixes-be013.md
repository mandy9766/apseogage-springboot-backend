# MR !129 정규화 리뷰 보완 검증

> 후속 기록(2026-09-15): 아래는 `9a88ad4` 당시의 검증 이력이다. 당시 남았던 POS 동시 Import
> 오류는 사용자 후속 요청으로 수정했으며, 현재 결과와 V10 적용 안내는
> [POS 동시 Import 후속 검증](2026-09-15-import-concurrency-fix.md)을 따른다.

## 범위와 기준

- 작업: S15P21A308-256 / BE-013, MR !129의 원본 사업장 격리·POS 실패 행 정체 두 지적 보완.
- 시작 소스: `bf11348d9465a8df2e29b939ca6ab95d6c503b98`.
- 브랜치: `feature/be-normalize-cashflow-S15P21A308-256`, Target: `Develop`.
- 대조한 원격 Develop: `453428b1ea80d4eb3a694a46840df4de6b41bd35`.
  소스에 없는 알림 관련 2개 커밋은 이번 정규화 코드와 겹치지 않으며 별도 병합하지 않았다.
- 사용자 승인: 두 문제 수정, 별도 worktree, 해당 소스 브랜치 커밋·푸시. 기존 인증 작업의 미커밋 파일은 보존한다.
- FR-NORM-001·008·009, NFR-003·007, BR-001·004, 통합 정의서 BE-013 및 TX 저장 계약을 기준으로 한다.

## 변경

### 원본 참조 검증

`CashFlowEventWriter`는 원본 식별자·사업장·원본 종류가 DB와 일치하는지 `SELECT ... FOR UPDATE`로
검증한 다음 같은 트랜잭션에서 이벤트 INSERT와 원본 상태 UPDATE를 수행한다.
불일치·삭제/부재는 `FAILED`이며 어떤 이벤트·멱등 키·상태도 만들거나 변경하지 않는다.
이미 `NORMALIZED`인 유효 원본과 기존 이벤트 재호출은 허용해 POS 백필·멱등성을 유지한다.
원본 소유자를 검사한 뒤 INSERT 전까지 바뀌지 않도록 행 잠금을 유지한다.

### POS 순회 정체 방지

인스턴스별 마지막 시도 ID와 순회 시작 시 최대 POS 원본 ID를 관리한다.
한 실행의 시도 수는 기존 배치 크기로 제한하고 실패에도 커서를 전진시킨다.
상한 도달/잔여 행 소진 시 처음으로 돌아가므로 실패 접두 구간이 후속 사업장을 계속 막지 않는다.
새 원본이 계속 유입돼도 현재 순회 상한을 늘리지 않아 앞의 실패 원본을 다시 방문한다.
인스턴스 안에서는 순회 호출을 직렬화한다. 다른 인스턴스의 중복 적재는 기존 DB 유니크로 방어한다.
재기동하면 커서는 초기화된다. 영속 큐나 정확한 재시도 완료 시각을 보장하는 변경은 아니다.

## 직접 실행한 검증

환경: Windows PowerShell, Java 21.0.12.1+1, Gradle 8.14.4, 격리 Testcontainers PostgreSQL/Redis.
외부 금융망 쓰기 PoC(`external-write`)는 기본 제외를 유지했으며 실행하지 않았다.
한글 경로의 테스트 출력 문제를 피하도록 저장소 밖의 Gradle init script로 출력 폴더를 ASCII 임시 경로로
지정하고 UTF-8 인코딩을 사용했다. 프로젝트 빌드 설정은 수정하지 않았다.

| 단계 | 실행·결과 |
| --- | --- |
| 수정 전 기준 | 저장기 6 + POS 스윕 6 = 12개 통과 |
| 회귀 테스트 추가, 구현 수정 전 | 16개 중 5개 실패. 타 사업장 참조의 CREATED 반환, DB 원본 종류 무검증, 없는 원본의 FK 오류, 실패 배치 정체, 신규 유입 중 순회 순서 오류를 확인 |
| 원본 검증 수정 후 | 저장기 8개 통과 |
| 두 수정 적용 후 | 저장기 8 + POS 스윕 8 = 16개 통과, 실패·오류·생략 0 |
| Financial 전체 / 캐시 없이 재실행 | 238 suites / 1,486 tests, **1,485 통과·1 실패**, 오류·생략 0. bootJar는 성공했으나 전체 명령은 테스트 실패로 exit 1 (4분 38초) |
| 관련 범위 + POS Import 재실행 | 41 suites / 230 tests, **229 통과·1 실패**, 오류·생략 0. 정규화·거래·Sync 워커·관련 마이그레이션/정산 가정 212개는 모두 통과, POS Import 18개 중 동일한 1개 실패 (2분 12초) |
| 수정 전 bf11348 사본 대조 | 같은 POS 동시 업로드 테스트 단독 실행 **1개 실패**, 같은 SERVICE_UNAVAILABLE 예외 (45초). 이번 두 수정이 없는 코드에서도 재현됨 |

집중 검증 명령(Windows에서는 `gradlew.bat`, 실행 시 위 환경용 init script 지정):

```text
./gradlew --offline --no-daemon --console=plain :financial-service:test \
  --tests '*CashFlowEventWriterTest' --tests '*CashFlowNormalizationSweepTest'
```

전체 검증과 실패 대조 명령:

```text
./gradlew --offline --no-daemon --console=plain :financial-service:test :financial-service:bootJar \
  --rerun-tasks --no-build-cache --max-workers=3

./gradlew --offline --no-daemon --console=plain :financial-service:test \
  --tests '*PosFileImportTransactionTest' --tests '*transaction*' --tests '*SyncJobWorkerTest' \
  --tests '*FlywayMigrationTest' --tests '*RecurringPatternStorageMigrationTest' \
  --tests '*SettlementAssumptionServiceTest'

# 수정 전 bf11348 사본에서, 별도 빌드 출력·격리 DB로 실행
./gradlew --offline --no-daemon --console=plain :financial-service:test \
  --tests '*PosFileImportTransactionTest.simultaneousFilesReconcileNewlySavedIdenticalRows'
```

중복 실행 건수는 합산하지 않는다. 이번 두 지적에 대한 독립 코드 리뷰에서는 추가 차단 사항을
찾지 못했다. 실제 코드·호출자·테스트·계약을 대조했으며, 리뷰어가 Gradle을 별도로 실행한 것은 아니다.

### 남은 실패 — 머지 전 별도 보완 필요

`PosFileImportTransactionTest.simultaneousFilesReconcileNewlySavedIdenticalRows()`의
동시 파일 처리 Future가 `BusinessException(SERVICE_UNAVAILABLE)`로 실패한다.
해당 Import 경로는 새 writer/스윕을 호출하지 않고, `test` 프로파일에서는 정규화 스케줄러도 꺼져 있다.
수정 전 사본에서도 같은 실패를 확인했으므로 이번 두 수정의 회귀로 보지 않는다.
**그러나 전체 테스트 통과 또는 MR 전체 머지 가능으로 보고하지 않는다.**

정적 조사에서 기존 `V7__sync_job_worker_lease.sql`의 `sync_job_one_running_per_source_uq`가
`job_type`과 무관하게 소스당 RUNNING 1개를 제한하는 점을 확인했다.
같은 소스를 쓰는 두 IMPORT Job이 `DeliveryImportWorker`에서 RUNNING으로 전이할 때 충돌할 수 있다.
`DeliveryImportRepository`가 원인 DB 예외를 일반 서비스 오류로 감싸므로 관찰 증상과 맞지만,
이번 실행의 원본 SQLState/제약 오류 로그를 얻지는 못해 **정확한 실행 원인은 추가 확인 대상**이다.
이 제한의 적용 범위·Import 재시도 정책 변경은 승인된 두 수정 범위 밖이므로 구현하지 않았다.

컴파일의 기존 deprecated API 안내와 JVM class-data-sharing 경고는 남아 있다.
외부 PoC를 실행하거나 경고/실패를 감추도록 테스트 설정을 바꾸지 않았다.

## 문서·계약 영향과 제한

- TX 저장 계약: 실제 원본 검증, 실패 상태 보존, 커서 순회·재시도 방식과 POS 정규화 배치의 기존 모순 문구를 보완했다. HTTP 계약의 `REVIEW` 상태는 유지한다.
- CURRENT_STATE: 이번 리뷰 보완의 범위와 검증 기록을 연결했다.
- FR/NFR/BR·통합 정의서: 기존 인수 조건을 구현하는 버그 수정이어서 요구사항/담당자/우선순위를 변경하지 않았다. 활성 Excel 대응본 변경도 없다.
- 공개 API/프론트/이벤트/금액 계산: 변경 없음. 공개 HTTP·브라우저 E2E는 이번 검증 범위가 아니다.
- ERD·스키마 소유권·기존 V1~V9 마이그레이션·고정 아키텍처: 구조/소유/통신 변경이 없어 그대로 보존했다. 공유 DB 적용은 수행하지 않았다.
- 이전에 잘못 저장된 운영 데이터의 자동 교정은 포함하지 않는다. 실제 존재 여부를 확인하지 않은 상태에서 기존 행을 삭제하거나 재할당하지 않는다.
- OI-048(스케줄러 실행 슬롯), OI-049~055(어휘·원본 ID·후속 분류/정산 범위 등), 신규 거래 규칙 적용 등 원래 공개된 미완료 사항은 이번 두 수정으로 닫지 않는다.
- 재현용 음수 POS 금액은 DB의 과거 적재/백필 오류를 가정한 합성 fixture다. 현재 정상 Import 파서가 이 값을 허용한다는 주장이 아니다.
- 전체 서비스/프론트 테스트, 공유 배포, 실제 외부 제공자, GitLab Pipeline·승인 상태는 별도다. MR 생성·병합·Jira 수동 변경은 하지 않는다.
