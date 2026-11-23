# S15P21A308-251 / FE-023 — 계정·세션 경계 검증

기준: 2026-09-19, origin/Develop `e724e22c`. 관련 AUTH-05/10/11, FR-AUTH-003/009/010/011.

## 수정 범위

- AUTH-10 성공 시 검증된 응답 `userId`를 새 세션 주체로 사용한다. 기존 `keep`을 보존한다.
  이메일·닉네임은 응답에 없으므로 null/빈 문자열로 비운다. AUTH-06은 REVIEW이며 Gateway에
  구현되지 않았으므로 사용자 조회 API나 응답 필드를 임의로 추가하지 않았다.
- 연결 요청 중 다른 로그인/로그아웃이 발생하면 늦은 성공 응답이 새 세션을 덮어쓰지 않는다.
  정상 refresh는 같은 로그인 세대로 유지하므로 AUTH-10의 401→refresh→성공 재시도는 허용한다.
- AUTH-11 키에 사용자 ID를 포함하고 비로그인 조회를 막는다. AbortSignal을 전달해 이전 계정
  요청을 취소하고 목록 캐시를 제거한다. 앱 QueryClient는 화면이 닫힌 뒤에도 사용자 주체
  변경 시 모든 캐시를 비운다. 선택 사업장도 대상 사용자 전환 즉시 비운 후 기존 목록 검증으로 복원한다.
- AUTH-05는 같은 오리진 Web Locks 안에서 저장된 최신 refreshToken을 읽고 갱신·저장한다.
  서로 다른 모듈 인스턴스/탭의 동시 요청도 같은 이전 토큰을 보내지 않는다.
- sessionStorage 복제 탭, 응답을 잃은 회전 요청은 단순 직렬화만으로 안전하지 않다. 서버 전송
  전에 SHA-256(token)와 사용 시각만 공유 localStorage에 기록해 소비 가능성이 있는 토큰을
  재전송하지 않는다. Access/Refresh 토큰 원문, 사용자 ID, 이메일은 이 기록에 넣지 않는다.
  기록은 계약의 refresh 수명 14일 후 정리하며 4096개를 넘으면 살아 있는 기록을 지우는 대신
  로컬에서 재발급을 거절한다. 다른 탭에 복제 자격증명이 남을 수 있어 로그아웃/계정 전환 때
  사용 기록을 삭제하지 않는다. 서버 replay 방어·세션 버전 검증은 변경하지 않았다.
- 타 탭 로그아웃·다른 계정 저장 이후에는 이전 갱신 결과/401이 새 저장 상태를 변경하지 않는다.

## 실행 검증

- RED: 최초 identity 경계 3건이 이전 사용자 A 유지/keep=true 강제/취소 신호 부재로 실패했다.
  늦은 AUTH-10 응답과 화면 언마운트 후 로그아웃 캐시도 각각 실패를 확인한 뒤 수정했다.
- RED: 별도 session 모듈 인스턴스 두 개의 동시 refresh가 같은 토큰을 전송함을 확인했다.
  복제 sessionStorage와 불확실 네트워크 실패 재시도도 두 번 전송해 실패했다.
  타 탭 로그아웃·계정 변경 중 응답, 타 계정/삭제된 저장분의 메모리 fallback도 실패 후 수정했다.
  AUTH-10의 정상 401 갱신을 로그인 변경으로 오인하는 참조 guard도 RED 확인 후 세대 guard로 바꿨다.
- GREEN: `node frontend/node_modules/vitest/vitest.mjs run src/features/auth src/features/identity src/features/business src/app/prototype/connection-flow.test.tsx src/features/alerts/__tests__/alerts.test.tsx --root frontend`
  — 최종 20개 파일, 203개 테스트 통과. jsdom 기존 scrollTo 미구현 경고 존재.
- 전체 FE 최초 실행은 125개 파일·1418건 중 1416건 통과, 2건 실패였다. 실패 2건은 계정 변경 후에도
  선택 사업장이 남는다고 가정한 alerts/connection-flow 테스트였다. 선택 초기화 단언과 새 계정의
  검증된 사업장 복원 절차를 추가하여 해당 2개 파일 40건 통과, 최종 위 203건에도 포함해 재검증했다.
  최종 추가된 정상 refresh 연결 회귀 1건 및 세대 guard 변경 뒤 전체 1419건은 반복하지 않았다.
- 타입 검사: `node node_modules/typescript/bin/tsc -b` 통과.
- 린트: `node node_modules/oxlint/bin/oxlint` 오류 0, 기존 경고 5개.
- 빌드: `node node_modules/vite/bin/vite.js build` 통과, 기존 500kB 청크 경고.
- 브라우저를 띄워 두 탭을 실행한 E2E, 실제 AUTH/PortOne HTTP 인수, 배포는 수행하지 않았다.
  동시성 테스트는 별도 모듈 인스턴스와 공유 잠금 큐/localStorage를 사용한다. 비영구 복제는
  A 회전 뒤 B의 원래 sessionStorage 사본을 복원해 이전 토큰 재사용 여부를 확인한다.

## 지원 조건·한계

Web Locks와 Web Crypto는 HTTPS 보안 컨텍스트에서 사용한다. Web Locks는 현대 주요 브라우저에
지원되며 [MDN 공식 문서](https://developer.mozilla.org/en-US/docs/Web/API/Web_Locks_API)를 확인했다.
잠금 미지원/스토리지 차단/소비 기록 손상·상한/이미 시도한 토큰은 불확실한 서버 재사용 대신
`false`로 복구를 중단한다. 초기 복원은 기존 로그인 흐름으로 돌아가며, 실행 중 API는 원래
오류를 유지하므로 재로그인이 필요하다. 네트워크 실패·5xx는 자격증명 저장 자체를 지우지
않지만 같은 토큰을 자동 재시도하지 않는다. 수동 사이트 데이터 삭제는 브라우저의 사용 기록도
지우며, refresh 수명 운영값을 14일 초과로 바꾸면 이 보존 기간도 계약과 함께 조정해야 한다.

정상 단일 탭·영구 세션·비영구 세션은 기존 저장 위치를 유지한다. 복제 비영구 탭의 이전
토큰은 새 토큰을 영구 저장하거나 추정해서 복원하지 않고 재로그인을 요구한다.

## 문서 정합성

FR-AUTH와 AUTH API 문서에 소비자 동작 및 안전 조건을 추가했다. 고정 아키텍처, HTTP 필드,
OpenAPI 스키마, ERD/migration, Event 계약, 원본 프로토타입 및 완료된 과거 Spec은 변경하지 않았다.
서비스 경계·DB·이벤트·화면 구조 변경이 없기 때문이다. CURRENT_STATE는 상위 통합 담당이 관리한다.
