# S15P21A308-233 / BE-003 — 연결 멱등 결과 검증

기준 Develop `1066907dd135b504df203791dcb13e11da932aed`, 로컬 브랜치
`fix/be-durable-connect-receipt-S15P21A308-233`, 2026-09-21.

## 변경

- DS-02/04 연결 변경·검증 소비와 최초 마스킹 응답 receipt를 같은 DB 트랜잭션에 저장한다.
- 사업장/operation/key transaction lock 후 전체 정규화 요청 fingerprint를 비교한다.
  다른 사용자/본문/대상/credential은 `409 IDEMPOTENCY_KEY_REUSED`다.
- 신규 요청 Redis 선점 실패는 503을 유지한다. DB 완료 후 Redis 캐시 쓰기 실패는 성공 결과를
  잃지 않으며 완료 receipt는 Redis가 없어도 재생한다. 원문 credential은 저장/로그에 남기지 않는다.
- Financial V33을 추가했다. 기존 Redis-only 키는 비교 근거가 없어 409로 거절한다.
  기존 Redis TTL은 캐시 수명이며 DB receipt는 소스와 함께 보존한다.

## 실행 증거

Java 21.0.12.1, 기존 Gradle cache, `-Dfile.encoding=MS949`와 UTF-8 compile init script 사용.

1. 수정 전 `DataSourceCompletionFailureUnitTest` 1건은 Redis complete 장애가 성공 이후
   BusinessException으로 흘러가 실패했다 (`be233-unit-red.log`). 수정 후 같은 기대 1건 통과.
2. 초기 DB 회귀 28건은 Docker 초기화 실패로 assertions에 도달하지 못했다. 결함 재현으로 집계하지 않는다.
3. Docker 복구 후 재사용 checkout의 오래된 `SingleTenantCredentialResolver.class`가 현재 bean과 충돌했다.
   소스에는 해당 클래스가 없음을 확인했고 `:financial-service:clean`으로 빌드 산출물을 재생성했다.
4. clean 후 `DataSourceConnectRollbackTest` 9, `DataSourceReconnectAndDisconnectTest` 18,
   `DataSourceReceiptRecoveryTest` 1, `DataSourceCompletionFailureUnitTest` 1 — 총 29건 통과 (1분43초).
   실제 PostgreSQL·Redis testcontainers이며 테스트의 바깥 `@Transactional`은 없다.

5. 최종 `:financial-service:test --tests '*datasource*'` — 43개 클래스 / 407건,
   실패 0·오류 0·skip 0, 2분18초 (`be233-final.log`). 신규 `DataSourceReceiptRecoveryTest` 8건 포함:
   Redis 완료 장애, 소비된 은행 인증의 Redis 없이 재생, 다른 credential, 동일 요청 동시성,
   다른 본문 동시성, receipt INSERT 장애 시 소스/은행 인증 소비 롤백과 같은 키 재시도,
   신규 요청의 Redis 장애 차단, 기존 Redis-only 결과의 안전한 거절.
   Redis 장애 주입은 guard mock이며 DB 변경·잠금·롤백은 실제 PostgreSQL에서 검증했다.
   나머지 datasource 테스트에는 실제 Redis 기반 선점·실패 변환도 포함한다.

6. `--tests '*MigrationTest'` 84건 중 82건 통과, 기존 테이블 수 가드 두 건만
   `expected 51 / actual 52`로 실패했다 (`be233-migration.log`). V33 CREATE TABLE 1개를
   확인해 두 가드를 52로 갱신하고 핵심 테이블 존재 검사에 receipt를 추가했다.
   ERD는 Financial 49개 / 전체 100개, 실제 Flyway 스키마는 52개로 별도 집계했다.
   영향받은 두 클래스 60건을 재실행해 실패·오류·skip 없이 모두 통과했다 (2분12초, `be233-migration-green.log`). 나머지 24건은 앞 실행에서 통과했으며 변경 영향이 없어 반복하지 않았다. 연결 407건과 마이그레이션 84건, 서로 다른 491건의 관련 검증을 완료했다.

git diff --check도 통과했다.

## 범위와 한계

기존 Gateway `RestBankConnectionClient`가 이미 `IDEMPOTENCY_KEY_REUSED`를 공개 오류로 전달하며,
프론트 `BankAccounts`도 기존 Gateway 연결/재연결 경로를 사용한다. 공개 DTO·UI 변경은 필요 없다. DS-02의 기존 Controller는 재생도 201을 반환하므로 문서의 이전 200/현재 상태 문구를 최초201응답 재생과 DS-03 현재 상태 조회로 정렬했다. REVIEW 상태는 유지한다.
실제 외부 금융 제공자, 공개 Gateway 전체 E2E, 공유 DB 적용·배포는 이번 검증이 아니다.
현재 production 호출자는 트랜잭션이 없는 DataSourceController 두 메서드뿐이므로 receipt가
커밋 경계를 소유한다. 새 상위 트랜잭션 호출자는 Redis 완료 순서를 재검토해야 한다.

변경 문서: CURRENT_STATE, FR-DATA, 통합 요구사항 정의서, DS API, ERD, schema ownership, 새 Spec/검증 기록.
고정 아키텍처·Event·BR은 소유권/통신/업무 정책이 바뀌지 않아 유지했다. 문서 내 활성 XLSX는 찾지 못했다.
기존 병합 Spec은 수정하지 않았다. 커밋·푸시·MR·배포·Jira 상태 변경은 하지 않았다.
