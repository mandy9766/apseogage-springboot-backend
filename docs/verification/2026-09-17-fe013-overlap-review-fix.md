# S15P21A308-306 / FE-013 회차 겹침 후속 검증

## 변경과 결정

검토한 MR 원본 5bb50d83, 대상 feature/fe-sim-when-type-steps-S15P21A308-306.
사용자 승인: 같은 카드의 겹침은 안내하고 별도 광고는 별도 카드로 처리.
BR-047·FR-SCN-019·030에 맞춰 카드 내부의 반복 회차만 비교한다.
입력은 보존하며 기간 선택 안내와 CARD-09 미호출로 처리한다. 다른 카드의 동시 실행은 허용한다.
서버 저장/계산 계약, API 필드, DB, Event, 고정 아키텍처 변경 없음.

## 이번 직접 실행

- RED: 겹침 상태·요약 요청 차단·모달 안내 테스트 3건 실패, 나머지 68건 통과.
- 기간 선택 안내 RED: 신규 1건 실패(같은 파일의 기존 7건은 선택 제외).
- GREEN: 관련 전체 12파일 204건 통과, 실패 0.
  `vitest run src/app/prototype/card09Request.test.tsx src/app/prototype/simulationSteps.test.tsx src/features/scenario-draft src/features/card-effect --maxWorkers=2`
- `tsc -b`, `oxlint`, `vite build` 통과.
- 기존 lint 경고 4개(SocialCallback 의존성, AlertCards effect, PrototypeAiChat export 2개), 번들 크기 경고 유지.
- UI 통합 테스트에서 기간 조정 시 안내 제거, 카드명 범위, CARD-09 미호출 확인.
- 서로 다른 카드 동일 일정 허용, 인접한 비중첩 반복 회차 허용 확인.
- 로그: 저장소 밖 `.codex-tmp/306-overlap-red.log`, `306-period-red.log`, `306-overlap-tests.log`.

## 범위와 한계

이 검증은 jsdom 화면/요청 어댑터 테스트다. 실제 브라우저·외부 AI·전체 FE/BE 테스트·원격 CI는 재실행하지 않았다.
기존 MR의 실제 초안 저장/계산 요청/Job 공개 연결 미완료는 그대로 남는다.
원격 Develop 8ea9961f의 추가 2개 커밋은 458의 Financial TransactionAuditTest 수정과 병합이며
이번 FE 변경과 파일이 겹치지 않는다. 이를 임의로 로컬 병합하지 않았다.
303 d5718ef2와 311 bcd6996f는 기존 브랜치에 보존했다. MR 병합·Jira 상태 변경 없음.
