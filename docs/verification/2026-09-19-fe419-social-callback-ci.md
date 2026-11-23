# S15P21A308-419 / FR-AUTH-011 · AUTH-11 CI 요청 대기 보완

## 원인과 수정

사용자가 제공한 Develop `e3c080c5`의 Pipeline #208323, frontend Job #585537에서
`social-callback-flow.test.tsx`의 Bearer 전달 검사가 실패했다. 타입/린트는 통과했고
테스트 1건이 `identitiesCall[1]`의 undefined 접근으로 실패했다 (1,354건 통과).

본인인증 화면 제목은 AUTH-11 Query 요청보다 먼저 렌더링될 수 있다. 같은 파일의 첫 테스트는
이미 실제 요청을 waitFor로 기다리지만 Bearer 테스트는 제목만 기다린 뒤 요청이 있다고 단정했다.
요청 존재와 정확한 Authorization 헤더를 하나의 waitFor에서 함께 검사하도록 수정했다.
고정 sleep, 타임아웃 확대, 테스트 skip 또는 기대값 완화는 하지 않았다.

로그인/본인인증 운영 코드·API·DB·이벤트·고정 아키텍처·화면 변경은 없다.
302 사용자 정의 카드와 분리한 `fix/fe-social-callback-ci-S15P21A308-419` 브랜치다.

## 검증

수정 전 로컬 단독 7건은 통과했다. 따라서 로컬에서 동일 실패를 재현했다고 주장하지 않는다.
실패 근거는 첨부 CI 로그와 해당 코드의 요청 전 접근이다.
수정 후 `vitest run --maxWorkers=2`: 117 files / 1,355 tests 통과 (157.28s).
`tsc -b`, `oxlint`, `vite build` 통과. 기존 lint 경고 5개·번들 크기 경고 유지.
테스트/문서만 변경하여 Docker·백엔드 검증은 재실행하지 않았다.

원격 CI 재실행 성공은 별도 확인 대상이며, 이미 실패한 Develop 파이프라인 이력이 자동으로 바뀌지는 않는다.
