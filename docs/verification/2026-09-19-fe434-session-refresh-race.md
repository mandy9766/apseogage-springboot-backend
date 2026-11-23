# S15P21A308-434 / FR-AUTH-003 — 세션 전환 중 토큰 재발급 경합 수정

기준: Develop `ee8ece24`, 브랜치 `fix/fe-session-refresh-race-S15P21A308-434`.

## 원인과 변경

이전 로그인에서 시작한 AUTH-05 응답이 늦게 도착하면 `signIn` 또는 `clear`가 현재 세션을
무조건 덮어썼다. 재발급 Promise도 전역 하나라 새 로그인에서 이전 요청을 공유했다.

- 로그인·로그아웃마다 메모리 세션 세대를 증가시킨다. 같은 사용자 재로그인도 새 세대다.
- 재발급 성공·실패는 시작 당시 세대가 유지된 경우만 반영한다. 오래된 응답은 false를
  반환하여 해당 재발급을 기다리던 API의 자동 재시도도 허용하지 않는다.
- 동일 세대는 재발급을 한 번만 실행한다. 새 세대는 이전 요청을 공유하지 않는다.
- 이전 요청의 finally는 자신이 현재 요청일 때만 진행 중 상태를 해제한다.

## 이번에 직접 실행한 검증

모든 명령은 frontend 디렉터리에서 Node 24로 실행했다.

1. 수정 전 `node node_modules/vitest/vitest.mjs run src/features/auth/__tests__/session-restore.test.ts`
   - 20건 중 신규 회귀 5건 실패, 기존 15건 통과.
   - 로그아웃/동일 사용자 재로그인/다른 사용자 로그인 후 늦은 성공, 늦은 401,
     새 세션의 독립 재발급과 이전 finally 경합을 확인했다.
2. 수정 후 `node node_modules/vitest/vitest.mjs run src/features/auth/__tests__`
   - 8파일 73건 모두 통과. jsdom의 기존 scrollTo 미구현 안내가 출력됐으며 실패는 없다.
3. `node node_modules/typescript/bin/tsc -b` — exit 0.
4. `node node_modules/oxlint/bin/oxlint src/features/auth/session.ts src/features/auth/__tests__/session-restore.test.ts` — exit 0.
5. `node node_modules/vite/bin/vite.js build` — 성공, 기존 500kB 초과 번들 경고 유지.

HTTP 응답은 테스트의 fetch 대역이다. 실제 배포 서버·브라우저·전체 FE/BE 테스트·원격 CI를
이번에 검증한 것은 아니다. 후속 사용자 요청으로 코드와 이 검증 문서를 함께 발행한다.
발행 전 fetch 기준 Develop은 같은 `ee8ece24`이며 추가 병합·운영 코드 변경은 없다.
독립 코드 리뷰에서 이번 같은 탭 세션 전환 범위의 추가 수정 지적은 없었다.
배포는 수행하지 않았다.

## 계약·문서 정합성과 범위

- FR-AUTH-003의 로그인 갱신·로그아웃 처리, 기존 AUTH-05·07 계약을 보완한다.
- 2026-09-14 세션 복원 Spec의 같은 세션 single-flight 원칙을 유지하고 세션 전환 경계만 수정했다.
  병합된 과거 Spec은 변경하지 않고 후속 결과를 이 문서와 CURRENT_STATE에 기록한다.
- API 필드/URL, 요구사항 의미, ERD/마이그레이션, 이벤트 계약, 고정 아키텍처는 바뀌지 않아
  해당 문서를 수정하지 않는다. 화면·프로토타입도 변경하지 않는다.
- 탭 간 세션 동기화 및 서버의 재사용 감지 후 Access Token 무효화(BE-040)는 별도 범위다.
