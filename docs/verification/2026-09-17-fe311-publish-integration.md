# S15P21A308-311 / FE-017 발행 전 Develop 통합 검증

2026-09-17. 사용자 승인으로 Develop 65ca0536(306 공개 실행 연결 포함)을 로컬 병합했다.
기존 구현과 검증 이력을 보존했다. ERD·schema-ownership 두 문서 충돌 해결. V26 초안 영수증과 V27 Snapshot/재평가 영수증 모두 보존. ERD 88개(core13/financial37/simulation28/notification10), 서비스별 migration 중복0개.
고정 아키텍처와 기존 migration SQL/번호는 수정하지 않았다.

## 이번 직접 검증

- FE 전체 1098건 통과: vitest run --maxWorkers 2.
- tsc -b, oxlint, vite build 통과. 기존 lint 경고4개와 번들 크기 경고 유지.
- Gateway/Simulation 관련 BE 44건 통과, 실패/오류/skip0. Java21, Gradle8.14.4, Docker 사용.
- 로그: .codex-tmp/fe311-publish-frontend.log 및 fe311-publish-backend.log.
- git diff --check 및 미해결 충돌0개 확인 후 사용자 요청대로 커밋·푸시한다.

## 범위와 제한

303은 공개 결과 조회/저장 소비자이며 저장 제공자는 311이다. 311의 결과 상세는 303을 함께 배포해야 한다.
Simulation 마이그레이션 적용 순서는 V25 → 306 V26 → 311 V27을 유지한다.
이전 별도 303/311 통합 사본에서 실제 Engine→저장→재평가와 브라우저 왕복 검증은 수행됐으나,
이번 Develop 병합 조합에서는 HTTP E2E·브라우저를 다시 실행하지 않았다. 이번 테스트 수와 과거 기록을 합산하지 않는다.
전체 Backend/ArchUnit·원격 CI·공유 DB 적용은 미검증이다. MR 생성·병합·Jira 상태 변경은 수행하지 않는다.
BE 선택: :gateway-api:test --tests '*SavedScenario*'; :simulation-service:test --tests '*SavedScenario*' --tests '*SavedReevaluation*' --tests '*ScenarioLifecycle*' --tests '*ScenarioStorageMigration*'.

## 303 병합 후 후속 충돌 해결

사용자 요청으로 Develop adc2e394를 311에 병합했다. CURRENT_STATE와 내부 Simulation API
두 문서의 같은 위치 추가 충돌을 양쪽 내용 보존으로 해결했다. 코드·마이그레이션의 충돌은 없었다.
새 조합에서 결과·저장 이력 FE 13파일/196건, Gateway12건 + Simulation54건 = BE66건 통과.
실패/오류/skip0. 타입 검사·린트·빌드 통과(기존 lint4건·번들 크기 경고 유지).
FE 명령: vitest run src/features/result-comparison src/features/simulation-history --maxWorkers 2.
BE 명령: :gateway-api:test --tests '*SavedScenario*' --tests '*SimulationResultGatewayTest'
:simulation-service:test --tests '*SavedScenario*' --tests '*SavedReevaluation*'
 --tests '*ScenarioLifecycle*' --tests '*ScenarioStorageMigration*'
 --tests '*InternalSimulationResultControllerTest' --tests '*SimulationResultQuery*'.
외부 로그: .codex-tmp/fe311-after303-frontend.log, fe311-after303-backend.log.
전체 FE·HTTP·브라우저·원격 CI는 이번 후속에서 재실행하지 않았다.
미해결 충돌0개와 diff check 확인 후 요청에 따라 검증 기록과 함께 커밋·푸시한다.