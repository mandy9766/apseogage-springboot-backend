# S15P21A308-306 / FE-013 Develop 통합 검증 — 2026-09-17

## 기준과 변경

- 기존 API 연결 보존 커밋: f4902d1a. 통합 기준 Develop: 47265a8f (화면 MR !182 포함).
- 브랜치: feature/fe-scenario-execution-integration-S15P21A308-306.
- CURRENT_STATE/ERD/Financial 내부 계약/스키마 소유 표/시뮬레이션 화면의 충돌을 양쪽 구현을 보존해 해결했다.
- 운영 정책의 코드와 표시 라벨을 분리하고 MAX_REVENUE/null 비율 저장을 보완했다.
- 초안 생성·계산의 readiness를 Financial 동결 자료 + 실제 Simulation baseline 계산 결과로 검증한다.
- V26 초안 영수증 유지. 현재 Simulation V25→V26, 후속 311의 V27 순서다.
- ERD CREATE TABLE 실집계: core13 + financial36 + simulation26 + notification10 = 85.
- 고정 아키텍처, 다른 작업 폴더, 303·311 보존 커밋은 변경하지 않았다.

## 이번에 직접 실행한 검사

| 검사 | 결과 |
| --- | --- |
| Vitest 전체 (`vitest run --maxWorkers 2`) | 89파일 / 1,083건 통과 |
| 정책 UI 추가 회귀 (`LiveScenarioEditor.test.tsx`) | 8건 통과. 전체 검사 이후 KEEP_RESERVE/MAX_REVENUE 매개변수화로 1건 추가; 위 수와 합산하지 않음 |
| 타입 (`tsc -b`) | 통과 |
| 린트 (`oxlint`) | 오류0, 기존 경고4 |
| 프론트 빌드 (`vite build`) | 통과, 500kB 초과 청크 경고 |
| Gateway 선택 테스트 | 11건 실패/skip0 |
| Simulation 선택 테스트 | 36건 실패/skip0 |
| Gateway/Simulation/Financial/Auth bootJar | 통과 |
| git diff --check / staged diff --check | 통과 |

백엔드 선택 명령(Gradle8.14.4 / Java21, UTF-8 compilation init 사용):

```text
:gateway-api:test --tests '*Scenario*' --tests '*SimulationJobRoutingTest'
:simulation-service:test --tests '*RestDraftTwinClientTest' --tests '*ScenarioDraftAdmissionTest'
 --tests '*ScenarioSimulationExecutionTest' --tests '*InternalScenarioDraftControllerTest'
 --tests '*InternalCardPresetControllerTest' --tests '*SimulationJobIntakeUserContextTest'
 --tests '*SimulationJobWorkerUserContextTest'
:gateway-api:bootJar :simulation-service:bootJar :financial-service:bootJar :auth-service:bootJar
```

Financial 준비 플래그가 false여도 동결 근거와 실제 계산 결과가 일치하면 진행하는 경우,
플래그가 true여도 계산이 PENDING이면 차단하는 경우, scope/버전/입력버전/최소잔액/가정/모델/asOf/
월 개수가 다르면 차단하는 경우를 확인했다. 실제 계산을 mock으로 대체한 단위 검증이므로
실제 금융 계산 완료/통합 성공 근거로 사용하지 않는다.

## 실패 및 미완료 — 병합 전 확인 필요

- 첫 전체 FE 검사에서 CARD-09 화면 테스트3개가 저장형 편집기 진입으로 실패했다.
  기존 화면 테스트에는 editorLive=false를 명시하여 실제 화면 조작·CARD-09 본문 검증을 보존했다.
  저장형 편집기는 별도 테스트로 검증한다. 수정 후 위 전체 검사가 통과했다.
- 최초 백엔드 넓은 선택 검사에서 Simulation304건 중143건, Financial1건이 실패했다.
  Testcontainers가 Docker 환경을 찾지 못한 오류와 관련 Spring context 초기화 실패였다.
  이를 테스트 성공/skip으로 처리하지 않았다.
- Docker Desktop 로그에서 Secrets Engine의 engine.sock → engine.sock.stale 이동 시
  `The file cannot be accessed by the system`로 엔진 시작이 실패한 것을 확인했다.
  Docker info도 응답하지 않아 종료했다. 공유 컨테이너/볼륨/설정을 초기화하거나 삭제하지 않았다.
- 따라서 최신 Develop 조합의 PostgreSQL/Flyway 동시 생성/Job DB 회귀 및
  실제 공개 HTTP 생성→카드 저장→실행→Job 성공, 브라우저 E2E는 재검증 미완료다.
- 2026-09-17-fe306-backend-http-verification.md는 이전 코드 조합의 과거 증거다.
  이번 통합의 실제 HTTP 검증 결과로 재사용하지 않는다.
- 실제 결과 화면/저장 이력은 303 / FE-014, 311 / FE-017 브랜치의 후속이다.
  저장형 배치의 드래그·추천 배치·나비효과 편집은 비활성 상태를 명시적으로 유지한다.
- API REVIEW 상태 유지. MR 생성/병합, Jira 상태 변경, 공유 DB 적용은 수행하지 않는다.