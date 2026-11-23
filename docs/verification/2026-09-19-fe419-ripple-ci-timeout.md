# FE CI 나비효과 테스트 시간 초과 수정

## 실패 근거

- 사용자 제공 GitLab Job `585249`, Pipeline `208245`, Develop `9609d63e`.
- `rippleAdvice.test.tsx`의 `추천이 없어도 비율 직접 입력과 실행 경로가 남는다 (FR-AI-013)`가 `Test timed out in 15000ms`로 실패했다(기록 15,391ms).
- 112파일 / 1,320건 중 해당 1건만 실패했다. 타입 검사 통과, lint 오류 0 / 기존 경고 4였다.
- CI는 node:24-alpine 공유 러너이며 전체 테스트 663.72초였다. 로컬 동일 기준 수정 전 5건은 통과했고 해당 테스트는 1,000ms였다. 로컬에서 15초 시간 초과 자체를 재현하지는 못했으며, 실패 증거는 제공된 CI 로그다.

## 수정 범위와 이유

- 기존 합산 확정 helper는 각 카드를 열 때마다 전체 화면에서 모달 버튼을 찾았다. 열린 dialog 안에서 버튼을 찾도록 범위를 줄인다. 실제 클릭, 전체 카드 순회, 합계 확인을 그대로 유지한다.
- 직접 입력 테스트도 해당 dialog 내부에서 입력/적용 버튼을 찾는다. 기존 입력값·결과 보기 활성 assertion을 유지하고 적용 후 모달 닫힘 확인을 추가한다.
- 여러 카드 확정부터 직접 입력·적용까지 수행하는 실패 테스트 한 건에만 30초 유한 상한을 둔다. 전역 testTimeout/hookTimeout 15초, Testing Library 대기 상한 5초, CI Job 15분, assertion과 재시도 정책은 변경하지 않는다.
- 제품 UI/인증/금융 로직, API, DB, Event, 요구사항·고정 아키텍처, dependency/lockfile 및 CI 설정은 변경하지 않는다. FR-AI-013 자체는 그대로이므로 명세 변경도 없다.
- #437 변경을 포함하지 않는 최신 Develop 기반 독립 브랜치다. 이미 발행한 #437 커밋과 브랜치는 보존했다. 깨끗한 기존 작업 폴더를 재사용했으며 새 worktree나 공유 의존성 변경은 없다.

## 검증

frontend의 설치된 의존성과 번들 Node로 실행했다. node_modules는 실제 독립 폴더이며 lockfile은 기존과 동일하다.

| 명령 | 실제 결과 |
| --- | --- |
| `node node_modules/vitest/vitest.mjs run src/app/prototype/rippleAdvice.test.tsx --maxWorkers=1 --reporter=verbose` (수정 전) | 5건 통과, 대상 1,000ms |
| `node node_modules/vitest/vitest.mjs run src/app/prototype/rippleAdvice.test.tsx src/app/prototype/simulation-execution.test.tsx --maxWorkers=1 --reporter=verbose` | 17건 통과, 대상 906ms |
| `node node_modules/vitest/vitest.mjs run --reporter=dot` | 112파일 / 1,320건 통과, 42.11초 |
| `node node_modules/typescript/bin/tsc -b` | 통과 |
| `node node_modules/oxlint/bin/oxlint` | 오류 0 / 기존 경고 4 |
| `node node_modules/vite/bin/vite.js build` | 통과, 기존 대형 청크 경고 |
| `git diff --check` | 통과 |

단일 로컬 실행의 1,000→906ms 차이만으로 CI 속도 개선을 보장하지 않는다. 테스트에서 기존 React act/jsdom scrollTo 경고가 남는다. 로컬 Windows 실행은 Linux 공유 러너와 같지 않으며, 수정 브랜치의 원격 CI 통과를 확인한 뒤 병합해야 한다.

## 인계

- 사용자 승인: 수정·검증·커밋·푸시. MR 생성/병합·배포는 하지 않는다.
- 브랜치: `fix/fe-ripple-advice-ci-S15P21A308-419`, Target: `Develop`.
- CI 성공 확인 후 본 수정 → 기존 #437 순으로 병합한다. 로컬 통과를 원격 CI 성공으로 표시하지 않는다.
