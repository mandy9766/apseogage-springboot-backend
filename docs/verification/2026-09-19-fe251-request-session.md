# S15P21A308-251 / FE-023 — API 재시도의 로그인 경계

- 기준: Develop `e9c855b2`, FR-AUTH-003·008·010.
- 원인: 공통 API가 요청 시작 당시 로그인 세대를 기억하지 않아 지연된 401/403 이후 새 계정의 세션을 갱신하고 같은 요청을 재전송할 수 있었다.
- 변경: 기존 세션 generation을 콜백으로 공통 클라이언트에 제공한다. 최초 전송 전 세대를 기록하고 갱신 전·후에 비교한다. 달라지면 원래 API 오류를 반환하며 재전송하지 않는다. 같은 로그인에서 토큰만 회전하면 한 번 재시도한다.
- UI·공개 HTTP 계약·DB·고정 아키텍처 변경 없음. shared가 features를 직접 참조하지 않는다.

## 검증

- 새 회귀 6건: 수정 전 5건 실패/정상 회전 1건 통과를 확인했다.
- 수정 후 인증·identity·공통 API 16개 파일 141건 통과.
- 테스트의 mock 호출 인덱스 타입 오류를 후속 보완했다. 최종 `npm run build`(tsc -b 포함)와 새 회귀 6건 재검증 통과. 기존 번들 크기 경고는 유지된다.
- 기존 jsdom scrollTo 경고와 린트 5개 경고가 있다. 린트 오류는 없다.
- 실제 배포 HTTP·실제 브라우저 계정 전환·전체 프론트 테스트는 이번 범위에서 실행하지 않았다.

## 별도 437 / FE-022-1 확인

`origin/feature/fe-mypage-alert-types-S15P21A308-437`의 유형별 설정 구현은 Develop에 없다.
merge-tree 사전 검사에서 BaselineE2eTest.java, CURRENT_STATE.md, ERD.sql,
endpoints/alt.md, internal/notification.md, FR-ALERT.md 충돌을 확인했다.
실제 로컬/원격 병합이나 기존 브랜치 수정은 하지 않았다.
