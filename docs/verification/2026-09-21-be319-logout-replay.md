# S15P21A308-319 / BE-040 로그아웃 재요청 검증

2026-09-21, 기준 `origin/Develop 1066907d`, 로컬 브랜치 `fix/be-logout-replay-S15P21A308-319`.
커밋·푸시·병합·배포·Jira 변경은 하지 않았다.

## 변경과 근거

SessionService.close가 사용자 잠금 후 토큰을 다시 조회하고, 이미 폐기·회전·만료됐거나
없는 경우 세션 버전·캐시·감사 기록을 변경하지 않게 했다. 정상 첫 로그아웃은 기존대로
Refresh 폐기와 Access 버전 무효화를 수행한다.

READY AUTH-I06은 Refresh 자격증명으로 대상을 정하고 X-User-Id를 받지 않는다고 명시한다.
Access 주체 결합은 별도 계약 결정 없이 추가하지 않았다. AUTH-12 해제 정책도 보존했다.

## 이번 실행

Java 21.0.12.1+1, Gradle 8.14.4, UTF-8 compilation init script와 `-Dfile.encoding=MS949` 사용.
기본 sandbox에서 Gradle cache lock 쓰기가 거절돼 승인된 확장 실행으로 검증했다.

- RED: `:auth-service:test --tests '*SessionServiceTest'` — 23개 중 새 4개가 예상한 상태값 assertion 실패.
  재로그인 후 폐기 Refresh 재요청, 회전 토큰, 만료 경계, 사용자 잠금 대기 중 토큰 폐기 조건이다.
- GREEN 전체 시도: `:auth-service:test :gateway-api:test :auth-service:bootJar :gateway-api:bootJar`.
  Auth 453개 중 337 통과 / 116 실패, Gateway 611개 중 590 통과 / 21 실패.
  실패는 Docker environment 탐색 실패로 PostgreSQL/Redis test context를 초기화하지 못한 경우다.
- 변경한 SessionServiceTest 23개는 모두 통과했다. 두 서비스 bootJar는 성공했다.
- 새 SessionVersionIntegrationTest는 실제 Auth HTTP·DB/Redis와 Gateway verifier/filter를 연결해
  A 로그아웃 → B 로그인 → A 재요청 후 B Access 및 Refresh 회전 성공을 검사하도록 작성했다.
  이번에는 Docker 초기화 실패로 테스트 본문을 실행하지 못했다. 실제 통합 통과로 집계하지 않는다.
- JVM CDS 경고가 출력됐다. `git diff --check`도 확인했다.

전체 실패 클래스 (실패 수):

| 모듈 | 클래스 | 실패 |
| --- | --- | --- |
| auth-service | AuditLogPersistenceTest | 3 |
| auth-service | AuthConcurrencyRegressionTest | 10 |
| auth-service | IdentityLinkPersistenceTest | 6 |
| auth-service | IdentityVerificationPersistenceTest | 17 |
| auth-service | LocalAuthPersistenceTest | 3 |
| auth-service | PasswordResetPersistenceTest | 2 |
| auth-service | SessionPersistenceTest | 4 |
| auth-service | SessionStateHttpTest | 2 |
| auth-service | SessionVersionIntegrationTest | 6 |
| auth-service | SocialLoginPersistenceTest | 6 |
| auth-service | AuthInternalHeaderIntegrationTest | 4 |
| auth-service | BusinessPersistenceTest | 9 |
| auth-service | PermissionCacheTest | 8 |
| auth-service | StoreApiPersistenceTest | 24 |
| auth-service | DataSourceConfigTest | 5 |
| auth-service | FlywayMigrationTest | 5 |
| auth-service | SessionVersionMigrationTest | 1 |
| auth-service | StoreOnboardingMigrationTest | 1 |
| gateway-api | AiOpenApiContractTest | 2 |
| gateway-api | CardOpenApiContractTest | 9 |
| gateway-api | OpenApiSpecTest | 1 |
| gateway-api | StoreGatewayTest | 9 |
## 문서 정렬 및 남은 검증

FR-AUTH, 통합 요구사항 BE-040, 공개 AUTH-07, 내부 AUTH-I06과 새 Spec에 종료 토큰의 멱등성을
명확히 했다. 기존 동결 Spec은 수정하지 않았다. core 소유권·ERD·마이그레이션·Event와 고정
아키텍처는 구조 변화가 없어 유지했다. 저장소 docs에 유지 중인 xlsx counterpart는 없었다.
프런트 기존 useLogout → authApi → Gateway 연결을 확인했으며 공개 payload 변경이 없어 UI는 유지했다.
CURRENT_STATE 묶음 인덱스는 상위 작업에서 관리한다.

Docker 복구 후 clean 전체 회귀 재실행 완료: Auth 453개(46 suites), Gateway 611개(68 suites), 실패·오류·skip 0. 양쪽 bootJar 성공, BUILD SUCCESSFUL 3분 9초. 위 Docker 초기 실패 표는 이전 실행 이력이며 최종 결과가 아니다. 실제 배포 Gateway HTTP 인수는 별도다.
이번 검증은 운영 배포·외부 시스템·브라우저 E2E 결과를 포함하지 않는다.
실행 로그는 작업 공간 밖 `.codex-tmp/auth319-red.log`, `auth319-green.log`에 보관했다.

최종 실행 로그: .codex-tmp/auth319-final-full.log (exit 0).
