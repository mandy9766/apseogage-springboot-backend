# 보유 카드 병합 후 CI 검사 재현

## 기준과 제한

- 구현 브랜치 `feature/be-held-card-storage-analysis`, HEAD `080747d1`.
- 조회한 Develop 병합 커밋은 `ee8ece24`이며, `git diff origin/Develop HEAD --stat` 결과는 비어 있었다.
- GitLab 브라우저 조회가 `project.ssafy.com` 리디렉션 접근 정책에 막혀 원격 job 로그는 읽지 못했다. 아래는 CI 명령의 로컬 재현 결과이며 원격 실패 원인의 최종 대조나 원격 CI 성공을 의미하지 않는다.
- 다른 worktree의 Refresh Token 재사용 차단 수정은 포함하지 않았다.

## 재현과 수정

프런트 전체 `vitest run`에서 108파일/1,287건 중 1건이 실패했다.
`mypage-business.test.tsx`의 미지원 연결 버튼 검증이 `지금 받기` 버튼을 화면 전체에서 하나만 찾았다.
보유 카드 구획 추가 후 카드 단말기와 보유 카드 양쪽에 해당 버튼이 있으므로 `Found multiple elements`가 발생했다.

실제 화면이나 비활성 정책은 변경하지 않았다. `within`으로 각 구획을 선택해 각각의 버튼이 존재하고 비활성이며 미지원 안내가 표시되는지 검증한다.
테스트 삭제·skip·timeout 상향은 하지 않았다.

## 수정 후 검증

- 해당 파일: 13건 통과.
- 프런트 전체: 108파일, 1,287건 모두 통과 (50.53초).
- `tsc -b`, `oxlint`, Vite build 성공. 기존 린트 경고 4건과 번들 크기 경고는 유지.
- 새 Gateway 테스트 산출물로 OpenAPI 타입 재생성 후 `schema.d.ts` Git 차이 없음.
- 백엔드 전체 `test --continue --offline --no-daemon`: 9분21초 성공. XML 기준 Auth 434·Financial 2,103·Gateway 568·Notification 73·Simulation 1,869 = **5,047건, 실패/오류/skip 0**. Docker Testcontainers 통합 테스트를 포함하며, 기본 test에서 제외하는 외부 금융망 쓰기 PoC와 별도 baselineE2e 태스크는 이번에 실행하지 않았다.
- `git diff --check` 통과.

최초 검증 시 커밋·푸시는 하지 않았다. 이후 사용자 승인으로 기존 보유 카드 브랜치에
수정 테스트와 이 검증 기록을 함께 발행한다. 배포·원격 파이프라인 재실행은 하지 않는다.
