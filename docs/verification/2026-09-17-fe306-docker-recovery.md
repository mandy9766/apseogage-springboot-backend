# S15P21A308-306 / FE-013 Docker 복구 및 실제 실행 재검증

기준: 2026-09-17, 구현 커밋 498991a4. 아래 테스트 보완 4파일과 검증 문서는 사용자 요청으로 함께 커밋·푸시한다.
이 기록은 이전 `2026-09-17-fe306-develop-integration.md`의 Docker 차단 이후 재검증이다.

## Docker 복구

Docker Desktop 4.91.0이 Secrets Engine의 engine.sock에 접근하지 못해 시작 실패했다.
정상 `docker desktop stop --timeout 30`도 실패했다. 설치 경로를 확인한 Docker Desktop/backend
프로세스만 종료하고, 통신 소켓만 든 디렉터리를 삭제 없이 백업했다.
Secrets Engine 경로를 복구한 뒤 Ingest server의 sailor-ingest.sock에서도 같은 오류가 확인돼
Docker/run 디렉터리도 백업 후 재시작했다. 이후 Docker Engine 29.8.0이 정상 응답했다.

로컬 보존 위치:
- `%LOCALAPPDATA%/docker-secrets-engine.backup-20260917-200417`
- `%LOCALAPPDATA%/Docker/run.backup-20260917-200601`

컨테이너·이미지·DB 볼륨 초기화/삭제, WSL 초기화, Docker 설정 변경은 하지 않았다.
백업은 런타임 통신 소켓이며 애플리케이션 비밀 값을 읽거나 출력하지 않았다.
반복 발생의 근본 OS 원인까지 확정한 것은 아니며, 이번 관측된 시작 차단은 해소했다.

## 실제 공개 HTTP 검증

별도 Testcontainers PostgreSQL17.11/Redis7.4.11/Kafka4.1.2에 실제 Auth/Financial/Simulation/Gateway
bootJar를 구동했다. 서버 코드는 498991a4이며 공급자 원천 자료는 기존 baseline E2E 합성 fixture다.
실 공급자/공유 환경 연동 성공을 뜻하지 않는다. 요청은 실제 JWT 로그인 및 공개 Gateway 경로를 사용했다.

기존 `BaselineE2eTest`를 외부 검증 폴더에 복사한 ScenarioPublicE2eTest에서
SQL 시나리오 생성 대신 SCN-02를 호출하고 다음을 검증했다.

1. 승인 가정 저장 → Kafka/기본 예상 Worker → Twin2의 공개 simulationReady.
2. SCN-02 초안 생성201, 동일 키 재시도200/동일 응답, 새 키로 두 번째 DRAFT 생성409.
3. 공개 초안 목록1개, 상세 Twin2 및 ETag1 확인.
4. CARD-02로 광고 지출 카드 저장201, 카드 적용 전후 12개월 Preview의 실제 1,500원 차이 확인.
5. timeline 정책을 MAX_REVENUE/null 비율로 저장200, 상세 scenarioVersion3 확인.
6. SIM-01 접수202 및 동일 키 재시도200/동일 Job 확인.
7. 실제 Worker 완료 후 공개 JOB SUCCEEDED와 실제 resultRef 확인. simulation_run1개 확인.
8. 같은 멱등 키로 scenarioVersion을 바꾼 재요청409 확인.
9. 원천 잔액·Auth 최소 잔액을 변경해도 과거 Twin2 baseline/승인 요청 replay가 불변임을 확인.

관측된 임시 식별자(실 사용자 자료 아님):
- 초안 scn_01M2QH1WSC66EDPFFFDDDMAEG8
- Job job_01M2QH1Y424C2ZCEE8BX375MCJ
- 결과 res_01M2QH1YNYR4ZN6PH8X30XGGGA
- Twin2 기준 기본 예상 최종 잔액334,000원, 카드 반영 Preview332,500원.

JUnit `ScenarioPublicE2eTest`: 1건, 실패/오류/skip0. BUILD SUCCESSFUL.

## 실제 브라우저 검증

검증용 Vite5206을 실제 Gateway57662로 프록시했다. 합성 계정으로 로그인 후 검증 매장을 선택했다.
- sim-type에서 공개 실행 검증 초안과 최고 매출형 선택 상태 복원 확인.
- 다음 단계에서 실제 timeline 저장 및 sim-place의 12개월 예상 잔액332,500원 확인.
- 결과 보기 → 확정 → 대기 상태 → **계산을 마쳤어요 / 계산 결과 보기** 확인.
- 결과 상세 진입은 FE-014 후속 범위이므로 이번에 완료했다고 주장하지 않는다.

검증 후 브라우저 탭·Vite·4개 임시 서버·이번 Testcontainers를 종료했다. Docker 엔진은 유지한다.

## DB 회귀 중 확인한 테스트 결함

첫 실행은 Simulation358건 중50건 실패했다. Docker 장애가 아니라 다음 검증 코드 문제였다.
- ScenarioStorageMigrationTest가 V11~V25를 열거해 제외하여 V26을 기존 checksum 변경으로 오인했다.
  원래 보존 대상인 V1~V10만 비교하도록 수정했다.
- ResultExplanationReaderIntegrationTest가 최적화 후보/결과를 남겨 후속 테스트의 FK/공개 ID 충돌을 일으켰다.
  기존 clean을 AfterEach에도 실행한다.
- 반복 실행에서 SimulationJobIntakeTest의 Job이 남아 ChatScenarioResolverTest17건에 FK 실패가 드러났다.
  초기화의 데이터 정리 부분을 AfterEach에도 실행한다.
- SimulationJobWorkerCauseContributionsRoundTripTest도 자신이 만든 결과/Job/버전을 종료 시 정리한다.

테스트4파일만 수정했으며 제품 코드·SQL migration·고정 아키텍처는 변경하지 않았다.
최종 동일 범위 Simulation358건 + Financial Twin참조2건 = **360건**, 실패/오류/skip0.
Gateway11건은 직전 통과 결과가 Gradle UP-TO-DATE로 재사용되어 이번 직접 실행 수와 합산하지 않는다.
별도 실제 HTTP E2E1건도 실패/오류/skip0이다. 브라우저 검증은 JUnit 수에 포함하지 않는다.
`git diff --check` 통과. 이번 변경은 테스트 코드4파일과 검증/상태 문서이며 사용자 요청으로 함께 커밋·푸시한다.
검증 종료 후 Engine29.8.0 및 기존 프로젝트 AI/Kafka/Redis/Postgres 컨테이너의 healthy를 확인했다.

## 재현 자료

저장소 외부 작업 폴더 `.codex-tmp/fe306-docker-recovery`:
- src/ScenarioPublicE2eTest.java: 기존 baseline E2E 기반 공개 초안·실행 검증.
- scenario-e2e.gradle: 이 임시 테스트만 추가하는 Gradle init.
- public-e2e.log, regression.log, regression-fixed.log, regression-final.log.
- runtime/: 격리 서버 출력. 실제 비밀 값은 검증 문서에 복사하지 않는다.

실행은 Java21/Gradle8.14.4, UTF-8 compilation init, JVM file.encoding=MS949/user.timezone=Asia/Seoul을 사용했다.

```text
:financial-service:baselineE2e --tests '*ScenarioPublicE2eTest' -PbaselineE2eHoldSeconds=600
:simulation-service:test --tests '*Scenario*' --tests '*RestDraftTwin*' --tests '*SimulationJob*' --tests '*InternalCardPreset*'
:gateway-api:test --tests '*Scenario*' --tests '*SimulationJobRoutingTest'
:financial-service:test --tests '*TwinVersionReference*'
```

MR 생성·병합·Jira 상태 변경은 하지 않았다. 저장형 드래그/추천/효과 편집 및 FE-014/FE-017은 기존 후속 범위다.

발행 전 fetch에서 Develop bb35382e의 정산 대사4커밋 추가를 확인했다. 이번 테스트4파일과 겹치지 않으며, 이 새 Develop 조합의 병합·통합 검증은 수행하지 않았다.

## 후속: Develop bb35382e 로컬 병합 충돌 해결

S15P21A308-306 / FE-013에서 사용자 승인으로 Develop bb35382e를 로컬 병합했다.
충돌은 docs/schema-ownership.md의 테이블 집계 1개 파일이었다.
Financial reconciliation_request_receipt와 Simulation scenario_draft_receipt를 모두 보존했다.
합쳐진 ERD의 CREATE TABLE을 직접 집계하여 core 13 / financial 37 / simulation 26 /
notification 10, 총 86개로 정리했다. 두 서비스별 Flyway 버전 중복은 0개다.
자동 병합된 ERD와 Financial 내부 API 문서에서도 양쪽 추가 내용을 보존했음을 확인했다.
고정 아키텍처와 기존 migration 번호/SQL은 충돌 해결을 위해 수정하지 않았다.

Docker Engine 29.8.0에서 새 조합의 관련 테스트를 실행했다.
Simulation ScenarioStorageMigrationTest 1건 + Financial 106건 = 107건 통과,
실패/오류/skip 0건. BUILD SUCCESSFUL, 2분 52초.

```text
:simulation-service:test --tests '*ScenarioStorageMigrationTest'
:financial-service:test --tests '*Reconciliation*' --tests '*SettlementReviewQueryTest'
 --tests '*FlywayMigrationTest' --tests '*RecurringPatternStorageMigrationTest'
 --tests '*TwinVersionReferenceTest'
```

외부 로그: .codex-tmp/fe306-docker-recovery/merge-bb35382e.log.
첫 시도는 backend 하위 폴더에서 Gradle을 실행해 프로젝트 경로 오류가 났고,
저장소 루트에서 다시 실행한 위 결과가 최종 결과다.
이 병합 조합에서 전체 FE·전체 서비스·HTTP E2E·브라우저 검증은 다시 실행하지 않았다.
이전 360건/HTTP/브라우저 결과는 앞선 커밋의 검증이며 이번 107건과 구분한다.
미해결 충돌 0개 및 git diff --cached --check 통과. 사용자 후속 요청에 따라 병합 커밋·푸시한다. 발행 전 fetch에서 Develop bb35382e와 원격 306의 변경 없음도 확인했다.