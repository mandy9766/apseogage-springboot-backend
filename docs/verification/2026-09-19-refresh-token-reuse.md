# BE-040 Refresh Token 재사용 후 Access Token 차단 보완

> 아래는 `81baa617`의 당시 검증 기록이다. 같은 초·캐시 경계의 승인 후속은
> [세션 버전 검증 기록](2026-09-19-session-version-revocation.md)을 따른다.

## 범위와 상태

기준 Develop `ee8ece24`, 별도 `refresh-token-reuse` worktree에서 수정했다.
사용자 요청의 319 / BE-040 결함만 다룬다. 검증 후 사용자 승인으로
`fix/be-refresh-token-reuse-S15P21A308-319`에 커밋·푸시하며 Jira 상태 변경·배포는 하지 않는다.

## 원인과 수정

`SessionService.rotate`의 usedAt 재사용 분기는 살아 있는 Refresh Token만 폐기했다.
로그아웃/전체 종료와 달리 `core.app_user.sessions_invalidated_at`을 갱신하거나 권한 캐시를
제거하지 않아 Gateway가 이미 발급한 Access Token을 차단할 근거가 없었다.

재사용 감지 시 Refresh 폐기와 사용자 무효화 시각을 같은 트랜잭션에 저장한다.
기존 `noRollbackFor=RefreshTokenReusedException` 및 `401 REFRESH_TOKEN_INVALID`를 유지한다.
권한 캐시는 DB 커밋 이후 삭제한다. 커밋 전 삭제로 다른 요청이 이전 DB 상태를 캐시에 다시
채우는 불필요한 창을 피한다. 새 API·DTO·DB migration·이벤트·서비스 의존성은 없다.
정상 rotation, 단순 만료, 로그아웃으로만 폐기된 토큰은 사용자 전체 무효화를 실행하지 않는다.

## 재현과 검증

- 최초 Gradle 실행은 한글 경로에서 테스트 클래스 로딩 ClassNotFoundException으로 실패했다.
  같은 worktree를 영문 임시 junction으로 참조한 뒤 기존 SessionService/SessionPersistence/
  LoggedOutTokenRejection 기준선이 38초에 통과했다. 이를 제품 결함 RED로 계산하지 않는다.
- 신규/강화 회귀: 19건 중3건이 무효화 시각 null로 실패했다. 하나는 실제 PostgreSQL/Redis를
  사용하며 오류 응답 후 영속 무효화와 캐시 삭제를 확인한다. 첫 보정 후 관련 회귀가 통과했다.
- 커밋 순서 회귀1건은 커밋 전 캐시가 삭제돼 실패했다. 이후 커밋 callback으로 옮겼다.
- JDK21·Gradle8.14.4 `--offline --no-daemon --rerun-tasks` 최종 실행은1분1초 성공.
  Auth40건 + Gateway5건 = **45건, 실패/오류/skip0**, Auth bootJar 성공.
  실제 Docker PostgreSQL/Redis 및 인증 동시성 회귀를 포함한다. 전체 서비스 테스트는 아니다.

```text
:auth-service:test
  --tests '*SessionServiceTest' --tests '*SessionPersistenceTest'
  --tests '*PermissionCacheTest' --tests '*AuthConcurrencyRegressionTest'
:gateway-api:test --tests '*LoggedOutTokenRejectionTest'
:auth-service:bootJar
```

## 남은 경계 — 전체 보안 인수 완료 아님

2026-09-19 커밋 직전 위 관련 회귀 및 Auth bootJar를 `--rerun-tasks`로 다시 실행했고
1분6초에 성공했다. 전체 Backend suite는 실행하지 않았다.

Gateway의 기존 `issuedTokenStillValid`는 JWT iat의 초 단위 절삭 때문에 같은 초를 허용한다.
따라서 재사용 감지와 같은 초에 발급된 Access Token까지 완전히 차단했다는 뜻이 아니다.
이 정책 강화는 사용자에게 별도 확인을 요청했으며 현재 구현은 기존 정책을 변경하지 않는다.
Redis 삭제 실패 시 기존 TTL 동안 오래된 권한이 남을 수 있는 정책도 유지한다. 이번 수정은
분산 캐시의 모든 동시 읽기/쓰기 순서 및 장애를 원자적으로 해결하는 변경이 아니다.
실제 배포 HTTP 인수·전체 Backend suite·원격 CI는 미실행이다.

## 문서 정합성

AUTH-05와 AUTH-I01에 재사용 시 무효화·커밋·캐시 동작을 기록하고, AUTH 문서의 오래된
로그아웃 미구현 표시는 당시 기록으로 구분했다. FR-AUTH-003/NFR-011 기존 요구 구현 보완이므로
요구사항 ID·통합 정의서·ERD·스키마 소유권·Event·고정 아키텍처는 변경하지 않는다.
