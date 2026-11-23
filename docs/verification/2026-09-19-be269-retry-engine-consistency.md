# S15P21A308-269 / BE-042 재시도 멱등성·엔진 고정

기준: Develop `e724e22c`, `fix/be-job-retry-engine-S15P21A308-269`.

## 수정 내용

- JOB-03 / FR-JOB-006: 실패한 A를 K1으로 재시도해 B가 생성되고, B 실행 중 K2가 B로 병합된 뒤 B가 완료돼도 K2 재요청은 B를 돌려준다. `job_idempotency_key` canonical 매핑을 먼저 읽고, 최초 키만 Job 행에 남은 기존 재시도를 위해 Job 키 조회를 fallback으로 유지한다.
- 원본 Job ID를 포함한 retry request hash 비교는 유지한다. 같은 별칭 K2를 다른 원본 재시도에 사용하면 `IDEMPOTENCY_KEY_REUSED`로 거절한다. UNIQUE 경합 복구도 같은 조회를 쓴다. 재사용 응답은 Intake 공통 조립을 사용해 완료 재평가의 resultRef를 유지한다.
- FR-SIM-015 / NFR-001 / INF-004: Worker는 Twin fetch·Engine 실행 전에 고정 `engineVersion`이 현재 지원 버전인지 검증한다. BACKTEST는 `BacktestExecutor.VERSION`, SIMULATION/REEVALUATION/OPTIMIZATION은 `SimulationEngine.ENGINE_VERSION`을 사용한다. 지원하지 않는 고정 버전은 기존 `UNSUPPORTED_ENGINE_VERSION`, `retryable=false`로 실패하며 현재 엔진으로 몰래 바꾸지 않는다.

## 실제 검증

JDK `21.0.12.1+1`, Docker PostgreSQL `17.11` Testcontainers, 기존 Gradle cache를 사용했다. 기본 Windows UTF-8 daemon은 한글 경로 test classpath를 읽지 못해 ClassNotFoundException이 발생했다. 기존 로컬 init와 MS949 daemon으로 재실행했으며 소스·test I/O는 UTF-8을 유지했다. 저장소 환경 설정을 변경하지 않았다.

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat '-Dfile.encoding=MS949' -I C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/utf8-compilation.gradle :simulation-service:test --tests '*SimulationJobLifecycleTest*' --tests '*SimulationJobWorkerTest*' --tests '*InternalBacktestControllerTest*' :simulation-service:bootJar --console=plain
```

- RED: 분리 전 289 작업폴더에서 `--tests '*SimulationJobLifecycleTest*' --tests '*SimulationJobWorkerTest*' --tests '*TwinUpdatedReevaluationTest*'`를 실행했다. 새 `mergedRetryKeyStillReplaysAfterCanonicalJobCompletes`는 B 대신 C가 생성되어 실패했고, `retryWithUnavailablePinnedEngineFailsBeforeFetchingOrCalculating`은 FAILED가 아니라 SUCCEEDED가 되어 실패했다.
- GREEN: 초기 통합 수정에서 81개 테스트 통과 후 269 코드를 별도 브랜치로 분리했다. 위 최종 269 단독 명령은 **75 tests, 0 failures** 및 `bootJar` 성공(1m 4s). 기존 Backtest 실행 성공을 포함하며 타입별 엔진 버전 구분을 확인했다.
- 추가 타입 경로 검증: 같은 접두어로 `:simulation-service:test --tests '*OperatingProfileServiceTest*' --console=plain` 실행, **14 tests, 0 failures**(25s). 기존 OPTIMIZATION Worker 정상 실행을 포함한다. 두 단독 실행 합계 89개이며 전체 Simulation suite 통과를 뜻하지 않는다. `git diff --check`도 통과했다.
- 새 재시도 테스트는 Job/Outbox가 2건을 유지하고 B의 SUCCEEDED 상태를 돌려주며 다른 원본에 같은 키를 재사용하면 충돌함을 확인한다. 엔진 테스트는 원본의 `retired` 버전 복사, 명시 오류 코드, 비재시도 상태, Twin fetch 0회, Run/Result 0건을 확인한다.

## 경계·문서·제한

고정 아키텍처, FR-JOB/SIM·NFR, 통합 요구사항, Job/Event 계약, ERD/schema ownership을 대조했다. 기존 멱등·고정 Snapshot·실패 코드 계약을 복구하므로 공개 API/Event 필드, migration, 요구사항, 고정 아키텍처 및 병합 완료 Spec을 변경하지 않았다. 기존 Job 조회/재시도 프론트 경로는 같은 응답/오류 계약을 사용한다.

Financial 입력은 기존 테스트 adapter이고 실제 PostgreSQL에서 Job/Outbox/결과를 검증했다. 공개 HTTP→실제 Financial→Kafka E2E, 전체 Simulation 재실행, 운영 배포는 수행하지 않았다. 289의 생명주기 정합성 변경은 이 브랜치에 포함하지 않는다. 양쪽 Worker diff를 반대 작업폴더에 `git apply --check`하여 서로 다른 메서드의 수정이 충돌 없이 함께 적용 가능함을 확인했다(실제 적용/병합은 하지 않음).
