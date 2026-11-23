# S15P21A308-289 / BE-041 재평가 완료 정합성

기준: Develop `e724e22c`, `fix/be-reevaluation-job-consistency-S15P21A308-289`.

## 변경 및 계약

- FR-RES-021·BR-048: RUNNING 자동 재평가는 시작 Twin으로 성공 결과와 평가 이력을 보존한다. 완료 시 ACTIVE가 해제됐거나 시나리오 버전이 교체됐거나 더 최신 평가가 적용됐다면 `is_current`와 기존 저장 평가를 바꾸지 않고 위험 변화 Outbox를 생성하지 않는다.
- Worker 저장 트랜잭션은 `ScenarioLifecycleService`와 동일한 사업장 advisory transaction lock을 먼저 얻고 scenario row lock으로 상태·현재 버전을 읽는다. 기존 완료/취소/lease 확인과 결과 저장의 원자성은 유지한다.
- 알려진 최신 평가보다 Twin 번호가 낮은 이력에는 `is_stale=true`와 비교한 최신 Twin ID를 저장한다. 활성 해제만으로 Twin이 오래됐다고 추정하지 않는다.
- USER_REQUESTED SAVED 재평가는 계속 최신 평가를 갱신한다. `SavedScenarioHistoryQuery`는 `is_current`인 재평가만 대표 요약으로 제공하므로 늦게 완료한 이력이 Dashboard/히스토리 요약을 교체하지 않는다. 전체 평가 이력은 보존한다.
- 최신성은 현재 시나리오 버전 및 평가의 고정 Scenario/Twin 버전으로 판단한다. 완료 시각이 늦다는 이유로 과거 입력을 최신으로 취급하지 않는다.

## 실제 검증

Windows 실행 환경: JDK `21.0.12.1+1`, 기존 Gradle 사용자 cache, Docker PostgreSQL `17.11` Testcontainers. Windows 한글 경로의 test classpath 문제 때문에 기존 로컬 UTF-8 compilation init와 `-Dfile.encoding=MS949`를 사용했다. 저장소 설정은 바꾸지 않았다.

공통 실행 접두어:

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat '-Dfile.encoding=MS949' -I C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/utf8-compilation.gradle
```

1. RED: `:simulation-service:test --tests '*SimulationJobLifecycleTest*' --tests '*SimulationJobWorkerTest*' --tests '*TwinUpdatedReevaluationTest*' --console=plain` 실행에서 활성 해제 후 current 평가 교체를 재현했다. 269의 별도 재시도/엔진 결함도 같은 초기 실행에서 재현했다.
2. RED: `--tests '*TwinUpdatedReevaluationTest*olderTwinCompletion*'`에서 과거 Twin이 최신 current 평가를 교체함을 확인했다. 이후 `--tests '*TwinUpdatedReevaluationTest*completionForSuperseded*'`에서 변경 전 ScenarioVersion 결과의 승격을 재현했다.
3. RED: stale 이력 assertion과 `--tests '*SavedScenarioHistoryQueryTest*'`의 history-only 선두 이력 fixture가 각각 실패했다. 누락 mock 응답으로 인한 초기 NPE는 응답 fixture를 채운 뒤 `stale=false` assertion 실패로 재확인했다.
4. 분리 전 초기 수정 81개 테스트 통과. 최종 289 단독 브랜치 명령:

```text
:simulation-service:test --tests '*SimulationJobWorkerTest*' --tests '*TwinUpdatedReevaluationTest*' --tests '*ScenarioLifecycleServiceTest*' --tests '*SavedScenarioHistoryQueryTest*' :simulation-service:bootJar --console=plain
```

결과: **94 tests, 0 failures**, `bootJar` 성공(1m 3s). 실제 PostgreSQL에서 별도 트랜잭션이 lifecycle lock을 잡고 미커밋 활성 해제를 수행하는 동안 Worker가 advisory lock을 기다리고, 커밋된 SAVED 상태를 읽어 이력만 저장하는 회귀를 포함한다. 기존 사용자 재평가·위험 변화 발행·생명주기·취소/lease 테스트도 포함한다.

## 문서·경계·제한

고정 아키텍처, FR-JOB/RES/SIM·NFR·BR, 통합 요구사항, Job/Event 계약, ERD 및 schema ownership을 대조했다. 기존 계약을 복구한 내부 구현 수정이므로 공개 API/Event 필드, 요구사항, migration, 고정 아키텍처, 병합 완료 Spec은 변경하지 않았다. Gateway는 동일 projection을 전달하고 프론트 Dashboard와 히스토리는 그 `latestReevaluation`을 소비하므로 FE 변경은 없다.

검증은 실제 PostgreSQL과 Worker를 사용하지만 Financial Twin 입력은 기존 테스트 adapter다. 공개 HTTP→실제 Financial→Kafka 전체 E2E, 운영 배포, 전체 Simulation 재실행은 수행하지 않았다. 별도 269 브랜치가 재시도 멱등 매핑 및 지원하지 않는 엔진 버전 거부를 담당한다. 두 Worker 수정 위치는 서로 다른 메서드다.
