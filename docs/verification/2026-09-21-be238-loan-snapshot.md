# S15P21A308-238 / BE-006 — 현재 대출 목록 검증

2026-09-21 · Develop `1066907d` · `fix/be-loan-snapshot-S15P21A308-238`.
커밋·푸시·병합·공유 DB·배포·Jira 상태 변경은 하지 않았다.

## 수정

성공한 전체 대출 조회만 소스 조회시각을 단조 증가시키고, upsert와 누락 행의 is_current=false를
한 트랜잭션으로 반영한다. 현재 부채 합계·새 Twin·입력 변경 지문은 같은 DebtBalanceReader의
현재 행을 사용한다. 원본 대출 행·외부 식별자·이전 Twin은 보존한다.

외부 조회는 DB 트랜잭션 밖이며, 결과 반영은 기존 Job heartbeat의 RUNNING/worker/attempt 확인과
행 잠금 뒤 수행한다. completeSuccess와 적재는 함께 커밋한다. 기존 정책대로 단순 시각 만료 자체가
아니라 복구/다른 worker·attempt로 실행 자격이 바뀐 경우 반영을 거부한다.

## 이번 실행

Java 21.0.12.1+1 / Gradle 8.14.4 / PostgreSQL 17.11 및 Redis Testcontainers.
기존 재사용 worktree의 잔여 .class 방지를 위해 Financial clean 후 실행했다.

- RED: `:financial-service:clean :financial-service:test --tests '*LoanAccountCollectionTest'`.
  13건 중 새 6건이 예상한 부채 금액 assertion으로 실패했다. 원래 수집 6건과 제공자 실패 보존 1건은 통과.
  누락·빈 목록·오래된 응답·소스 격리·행 중간 저장 실패·실행 attempt 상실을 실제 DB에서 재현했다.
- GREEN: LoanAccountCollectionTest 13건, SyncJobLeaseTest 8건, LoanSnapshotMigrationTest 1건,
  DebtBalanceTest 12건 — 총 34건 통과(1분 32초). Financial bootJar 성공.
  V32 기존 데이터의 잔액·행 보존과 최대 last_synced_at 기반 watermark 초기화를 실제 DB에서 확인했다.
- 전체 Financial 결과: 320 suites / 2,192개 통과, 실패·오류·skip 0. BUILD SUCCESSFUL 9분 10초. 앞선 bootJar 성공과 함께 확인했다.

## 문서·배포 경계

FR-DATA·통합 BE-006·FIN 내부 부채 계약·ERD·schema ownership·새 Spec을 정렬한다.
V34는 기존 이력을 현재로 보존하고 source watermark를 MAX(last_synced_at)으로 초기화한다.
신규 DB 적용과 기존 V32 DB에서 V34로 승급하는 fixture를 검증한다.
동시에 준비하는 233의 V33보다 먼저 V34를 공유 DB에 적용하면 안 된다. 실제 배포에서는
V33 → V34 순서를 지키고 outOfOrder 옵션이나 과거 migration 변경으로 우회하지 않는다.

DS 목록의 이름·재연결 자원 식별용 LoanAccountRepository는 역사 조회를 유지한다.
잔액 합계에는 사용되지 않는다. 프런트·공개 HTTP DTO·Event·고정 아키텍처·과거 동결 Spec은
해당 구조·계약 변경이 없어 유지한다. docs의 활성 Excel counterpart는 없다.

공유 환경 배포·실제 외부 금융 API·브라우저 E2E는 이번 테스트에 포함하지 않는다.
CURRENT_STATE 통합 인덱스는 상위 작업이 관리한다.
로그: 작업 공간 밖 `.codex-tmp/loan238-red.log`, `loan238-green.log`, `loan238-full.log`.

## 게시 순서 충돌 검증 (2026-09-21)

- Develop `1066907d` 기준으로 281 → 233 → 238 → 319 → 305 → 293 → 317 순서의 가상 병합을 검사했다.
- 수정 전 238에서 ERD.sql 끝에 추가한 설명과 BE-003 receipt 테이블 정의가 충돌했다.
- 두 컬럼의 COMMENT를 각 CREATE TABLE 바로 아래로 이동했다. 컬럼 정의·설명 값·실제 Flyway V34·서비스 코드는 변경하지 않았다.
- 수정 후 7단계 모두 `git merge-tree --write-tree` exit 0. 브랜치 ref·Develop·작업 인덱스를 병합하지 않고 임시 commit-tree 객체로 순서를 검증했다.
- 이번 변경은 설명 위치만 이동하므로 서비스 테스트를 다시 실행하지 않았다. 앞선 전체 2,192개 테스트 결과는 기존 구현 검증 기록이다.
- 다른 변경이 Develop에 추가되면 병합 직전에 다시 확인해야 한다. 이 검사는 텍스트 병합 충돌 검사이며 통합 런타임 검증을 대신하지 않는다.
