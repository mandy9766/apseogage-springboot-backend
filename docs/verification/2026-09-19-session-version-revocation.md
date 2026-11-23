# S15P21A308-319 / BE-040 — 세션 버전 기반 Access 무효화 검증

## 범위

기존 Refresh 재사용 보완 `81baa617`의 같은 초·권한 캐시 경계를 해소하는 사용자 승인 후속이다.
Develop `7a9abfee`를 로컬 `1bd0d932`에서 통합했다. 루트의 다른 인증 변경은 건드리지 않는다.
MR 생성·병합·배포·Jira 상태 변경은 범위가 아니다.

Auth는 세션 버전을 증가시키고 JWT `sv`에 현재 값을 넣는다. Gateway는 모든 보호 요청에서
AUTH-I17을 호출하며, 사업장 권한 캐시를 세션 확인의 대체 근거로 쓰지 않는다.
[승인 설계](../specs/2026-09-19-session-version-revocation.md)와
[구현 계획](../specs/2026-09-19-session-version-plan.md)을 기준으로 검증한다.

## 프런트 호환 검증 — 직접 실행

현재 worktree의 FE 코드를 Node 24.19.0으로 실행했다. `package-lock.json` SHA256이 동일한
로컬 설치본에서 의존성만 별도 복사했으며, 다른 worktree의 FE 코드를 대신 실행하지 않았다.

```text
node node_modules/vitest/vitest.mjs run src/features/auth/__tests__
node node_modules/typescript/bin/tsc -b
node node_modules/vitest/vitest.mjs run
node node_modules/vite/bin/vite.js build
```

- 인증 8파일 73건 통과, 32.07초. FE-434의 이전 세션 재발급 경합 회귀를 포함한다.
- 타입 검사 exit 0.
- 전체 FE 108파일 1,292건 통과, 68.52초.
- Vite 빌드 성공, 384모듈. 기존 500kB 초과 번들 경고는 유지한다.
- 기존 jsdom `Window.scrollTo()` 미구현 안내는 남아 있다. 테스트 실패는 아니다.
- fetch 응답을 사용하는 프런트 단위/컴포넌트 검증이다. 배포 서버 브라우저 인수가 아니다.

Gateway 전체 테스트에서 11:35:41에 생성한 `build/openapi.json`을 사용해
`node node_modules/openapi-typescript/bin/cli.js ../backend/gateway-api/build/openapi.json -o src/shared/api/schema.d.ts`
실행 후 `git diff --exit-code -- src/shared/api/schema.d.ts`가 0이었다. 공개 API 타입 변경은 없다.

## 백엔드·통합 검증

JDK 21·Gradle 8.14.4, ASCII junction 작업 경로에서 Docker PostgreSQL/Redis를 사용했다.

```text
gradle :auth-service:test :gateway-api:test :auth-service:bootJar :gateway-api:bootJar --offline --no-daemon --continue
```

- Auth 446건·Gateway 574건 = 1,020건, 실패/오류/skip 0. 최종 명령 2분 31초 성공.
  Gateway는 직전 전체 실행에서 통과한 뒤 변경이 없어 최종 명령에서 UP-TO-DATE였다.
  Auth 최종 전체 실행과 빌드는 직접 재실행됐고, Gateway 빌드는 직전 실행 결과를 재사용했다.
- 수정 전 신규 테스트가 `sv` 누락/비정상 버전 허용으로 2건 실패했고, 수정 후 같은 2건이 통과했다.
  내부 API 404 및 필터의 미확인 접근 허용도 별도 2건의 실패로 확인한 뒤 수정했다.
- 같은 초의 최초/rotation 토큰은 재사용 후 모두 Gateway 401, 재로그인 토큰은 200.
  실제 Redis에 과거 권한을 남기고 DEL 예외를 발생시켜도 차단했다.
- Auth 실제 HTTP 서버·DB·Redis와 Gateway의 실제 verifier/filter/HTTP client를 결합했다.
  Gateway 필터 입력/응답은 servlet 테스트 객체다. 두 서비스의 배포 서버를 띄운 인수는 아니다.
- 사용자 행 잠금 대기와 stale JPA 객체 갱신, 발급→무효화 및 무효화→발급 순서를 동기화해 검증했다.
  소셜 로그인·계정 연결/해제의 버전 발급·증가도 검증했다.
- V7→V8 업그레이드에서 기존 사용자 자료를 보존하고 기본 버전 0을 확인했다. 음수/null은 DB가 거절한다.
- 내부 헤더·no-store·unknown/inactive 사용자, 14종 잘못된 JSON·204·통신 실패·1초 timeout을 확인했다.
- 첫 전체 Auth 실행의 기존 signup 단위 테스트는 새 잠금 조회 fixture가 없어 실패했다.
  실제 signup 통합은 통과한 상태였고, fixture를 보완한 최종 전체 실행은 통과했다.
- 기존 deprecated API·JVM CDS 안내, Gradle Problems 안내 및 장애 재현용 Redis/통신 경고 로그는 남아 있다.

구현 `e04fd074` 독립 리뷰는 Spec 준수·품질 승인, Critical/Important 0건이다.
기존/의도된 경고 로그 정리가 Minor로 남아 있으며 기능 차단 사유로 판단하지 않았다.
전체 backend `gradle test --offline --no-daemon`도 7분 50초, exit 0으로 성공했다.
XML 집계는 Auth 446 / Gateway 574 / Financial 2,103 / Simulation 1,869 / Notification 73,
총 **5,065건, 실패·오류·skip 0**이다. 이 명령에서 Financial 테스트를 직접 실행했고,
변경 없는 Simulation·Notification 테스트는 FROM-CACHE, Auth·Gateway는 위 전체 실행 이후
변경이 없어 UP-TO-DATE였다. 모든 테스트를 이 마지막 명령에서 새로 실행했다는 뜻은 아니다.
문서 포함 전체 브랜치 `7a9abfee..29502d1a`의 독립 최종 리뷰도 Critical/Important 0건,
추가 조치가 필요한 Minor 0건으로 코드 기준 병합 가능 판정이었다. 기존 경고 출력은 문서에
명시되어 있고 차단 사유가 아니다. Draft 원인이었던 같은 초·Redis 폐기 경계는 로컬 검증상
해소됐다. 원격 필수 CI·팀 승인·배포 인수까지 확인한 판정은 아니다.

## 배포·보장 경계

Auth 마이그레이션·AUTH-I17·새 JWT 발급을 먼저 배포한 뒤 Gateway를 배포해야 한다.
Gateway 선배포는 기존 Auth에 endpoint가 없어 보호 요청이 503이 되므로 금지한다.
기존 `sv` 없는 Access는 401 후 기존 Refresh로 한 번 갱신한다.
Auth 장애 시 권한 캐시가 남아 있어도 접근을 허용하지 않는다.
무효화 커밋 전에 인증을 통과한 진행 중 요청의 취소 및 모든 사업장 권한 캐시 경합은 범위 밖이다.
원격 CI·실제 배포 인수는 아직 확인하지 않았다.

## 문서 정합성

공통 JWT 규약, AUTH-05/07·AUTH-I01/I17, 내부 API 색인, FR-AUTH-003 후속 설명,
ERD의 app_user 두 컬럼 및 스키마 소유권을 정리한다. 기존 V6 시각 컬럼의 ERD 누락도 보완한다.
요구사항 ID·통합 정의서의 기존 기능 의미·공개 응답 DTO·이벤트·ENGINE_VERSION·고정 아키텍처는
변경하지 않는다. 과거 검증 기록은 당시 결과로 보존하며 후속 링크만 추가한다.
