# FIN-I01 Simulation 사용자 문맥 누락 조사 — BE-258

상태: **수동 사용자 문맥 전달 구현·DB 및 두 서비스 전체 검증 완료, 자동 실행 계약 의존성 유지**.
2026-09-16, MR !134의 `767c1a3334e19c7712d3a4da0b189d020601b51d` 기준.
공통 X-User-Id와 기존 requested_by_user_id 컬럼을 이용한 리뷰 보완이다. 새 인증 정책을 만들지 않는다.

## 이번 변경

Gateway 접수 DTO가 인증 완료 userId를 필수 인자로 받고 HTTP 클라이언트가 표준 사용자·사업장·매장·호출자 헤더를 전달한다.
Simulation Job/운영 유형 Controller는 기존 InternalContextResolver를 사용해 누락·잘못된 사용자 헤더를 401로 거절하고,
본문 business/store와 헤더가 다르면 404로 거절한다. 사용자 값은 계산 본문이나 Event payload에 추가하지 않는다.

접수된 사용자는 기존 nullable `simulation_job.requested_by_user_id`에 매핑한다.
canonical Job 재사용은 원래 실행 주체를 바꾸지 않고, 사용자 재시도도 원본 실행의 사용자 문맥을 복사한다.
Worker의 Simulation/Optimization, 동기 운영 유형 평가·탐색, 비동기 최적화 접수·동기 감사 Job 저장 및
이미 사용자 Scope가 있던 CARD-08 미리보기에 같은 문맥을 연결했다.
Twin 포트는 사용자를 전달받아 실제 FIN-I01 요청의 X-User-Id에 싣는다.

기존 actor 없는 팩토리·Command 및 Twin 호출 형태는 nullable 문맥으로 유지한다.
실제 HTTP 어댑터는 null·0·음수 actor를 네트워크 호출 전에 거절한다.
Worker는 기존 INVALID_JOB_INPUT / retryable=false 처리로 종료한다.
legacy/자동 Job을 사용자 요청으로 가장하거나 임의 사용자로 보정하지 않는다.

Gateway 접수 중계 클래스에는 현재 공개 Controller 호출자가 없다. 이 변경은 기존 중계 계층의
인증 완료 사용자 인자 경계를 준비하며, 새 공개 SIM-01/CARD-06 경로나 브라우저 연동 완료를 뜻하지 않는다.

## 변경 전 확인한 원인

`RestTwinSnapshotClient.fetchBody`는 FIN-I01에 business/store/request/caller 헤더만 보낸다.
`TwinSnapshotPort.fetchProjectionInputs`도 사용자 인자를 받지 않는다.
Financial의 필수 사용자 문맥 검증을 유지하면 이 요청은 Twin 조회 전에 거절된다.

조사 당시 사용자 문맥은 다음 경로 전체에서 빠져 있어 마지막 HTTP 헤더만 추가할 수 없었다.

| 경계 | 현재 소스와 확인 내용 |
| --- | --- |
| Gateway 접수 | `gateway/job/application/SimulationJobAcceptor.IntakeRequest`에 사용자 필드 없음. `gateway/job/infrastructure/RestSimulationJobIntakeClient.submit`은 Idempotency-Key와 X-Request-Id만 전달 |
| Simulation 접수 | `run/presentation/InternalSimulationJobController.accept`가 X-User-Id를 받지 않음. `run/application/SimulationJobIntake.IntakeCommand`에도 사용자 없음 |
| 영속 Job | `run/domain/SimulationJob`이 요청 사용자 필드를 매핑하지 않음. 다만 `V1__init_simulation.sql`에는 nullable `requested_by_user_id`가 이미 있으므로 새 컬럼이 반드시 필요한 것은 아님 |
| Worker | `SimulationJobWorker`의 일반 Simulation/재평가 및 Optimization 양쪽 모두 Job의 business/store/version만 Twin 포트로 전달 |
| 동기 최적화 | `OperatingProfileController` 및 `OperatingProfileService.Command`에 사용자 없음. `evaluateWithoutSearch`와 `runTrackA` 모두 동일한 actor 없는 포트를 사용 |
| 비동기 최적화 | `OperatingProfileService.acceptTrackB`가 actor 없는 IntakeCommand를 생성 |
| 자동 재평가 | `TwinUpdatedReevaluation.accept`는 사용자·Gateway가 없는 Kafka 경로임을 명시. FINANCIAL_TWIN_UPDATED Envelope/Payload에도 사용자 없음 |

경로는 모두 `backend/` 아래 해당 서비스의 `src/main/java/com/ssafy/apseogage/`를 기준으로 한다.
Scenario 작성자/소유자는 해당 실행을 요청한 사용자라는 근거가 없으며, 임의 사용자나 고정 system 사용자로 대체할 수 없다.

## 계약 대조 및 남은 결정

- [공통 계약 §13.2](../api-spec/common.md#132-사용자사업장-문맥-전달)은 Gateway가 판정한 사용자 ID와 business/store 문맥을 요구하며, 서비스 JWT·공유키를 추가하지 않는다고 명시한다.
- [Simulation Job 내부 접수 계약](../api-spec/simulation-job-contract.md#내부-접수)은 서비스 JWT를 별도로 기술하고 accepting user 전달/저장 필드는 명시하지 않는다. 이 불일치를 코드 변경만으로 임의 해소하지 않는다.
- [Event 계약 §5](../event-contract.md#5-simulation-job-접수-경로-확정-계약)의 Job 이벤트는 실행 신호이며, 계산 문맥은 영속 Job에서 읽는다. 사용자 전달을 위해 Kafka payload를 임의 확장할 필요는 없다.
- FR-JOB-005의 사용자 재시도는 원본 계산 입력을 유지한다. 이번 수정은 원본 실행의 문맥을 복사하며 canonical Job 병합도 이미 접수된 실행 주체를 바꾸지 않는다. 재시도 버튼을 누른 사용자의 별도 감사 주체나 실행 시 재인가 정책을 새로 정의하지 않는다.
- 기존 `requested_by_user_id IS NULL` Job과 사용자 없는 ACTIVE 자동 재평가의 FIN-I01 호출 정책이 필요하다. fail-closed를 유지하면서 사용자 문맥을 위조하지 않는 서비스 호출 계약 또는 명시적으로 승인된 위임 주체 정책이어야 한다.

수동 사용자 경로는 공통 문맥 계약과 기존 저장 컬럼으로 구현했다.
남은 정책 결정은 사용자 없는 자동 재평가의 서비스 호출 권한이다.
원본 실행 문맥 보존은 현재 재시도/중복 접수의 입력 보존 의미를 유지하며, 실행 시점 멤버십 재검증을 새로 도입하지 않는다.

## 검증 범위

첫 RED는 `RestTwinSnapshotClientUserContextTest.missingActorIsRejectedBeforeAnyHttpRequest` 1개 실패로 확인했다.
기존 코드는 실제 HTTP 요청을 보내고 401을 TwinUnavailableException으로 바꾸어 로컬 actor 누락 거절 기대와 달랐다.

집중 GREEN: Simulation 21 suites / 82 tests, Gateway 2 suites / 5 tests, 실패·오류·생략 0.
두 서비스 bootJar도 통과했다. Java 21.0.12.1, Gradle 8.14.4 offline, 별도 임시 build 디렉터리를 사용했다.

실제 loopback HTTP 테스트는 Gateway 헤더/본문 분리, FIN-I01 사용자·사업장·매장·추적·호출자 헤더,
Worker의 SIMULATION/OPTIMIZATION 및 동기 최적화 평가/탐색 경로를 검증한다.
Controller MockMvc는 actor 전달/누락/본문 범위 불일치를 검증하고, 접수 저장 경계 테스트는
생성된 엔티티의 actor와 재시도/중복 접수 보존을 검증한다. 이는 실제 Financial 서비스나 PostgreSQL 통합 실행과 구분한다.

기존 PostgreSQL 접수·비동기 최적화 테스트에도 requested_by_user_id read-back 단언을 추가했으나,
Docker 불가로 최초 집중 실행에서는 제외했다. 당시 실제 DB 왕복은 미검증이었으며 아래 복구 후 검증과 구분한다.
초기 테스트 필터를 마지막 Gradle task에만 적용한 실행은 Simulation 전체 1,058개 중 193개가 실패했다.
Docker 의존 초기화/컨텍스트 실패와 ArchitectureRulesTest의 run/engine→ai 및 금액 BigDecimal 규칙 실패가 포함된다.
전체 백엔드 통과로 보고하지 않으며, 이후 각 task별 필터를 지정해 위 집중 검증을 완료했다.

후속 확인에서 아키텍처 2개 실패는 코드가 아닌 임시 빌드 경로 문제로 확인됐다.
기준 `767c1a3`와 수정본의 위반 문구가 같고 모두 테스트 클래스였다. `/build/` 없는 경로 때문에
ArchUnit의 DO_NOT_INCLUDE_TESTS가 작동하지 않았으며, 별도 helper 출력 경로를
`/<service>/build`로 교정한 후 기준본·수정본 각각 아키텍처 9/9 통과했다.
저장소 코드는 이 확인에서 바꾸지 않았고 기존 집중 82/5 결과도 보존했다.

## Docker 복구 후 집중 검증 — 2026-09-16 10:13 KST

복구된 Docker에서 PostgreSQL을 사용하는 접수·Worker·내부 HTTP·동기/비동기 최적화 경로를 포함해
Simulation **43 suites / 157 tests, 실패·오류·생략 0**을 통과했다. 실행 시간은 1분 18초다.
`SimulationJobIntakeTest`는 저장된 `requested_by_user_id`를 실제 SQL로 읽어 953임을 확인하고,
`OperatingProfileServiceTrackBTest`는 비동기 최적화 Job의 동일 사용자 문맥을 재조회했다.
이제 해당 저장·재조회 경로의 Docker/DB 미검증 제한은 해소됐다.

같은 명령의 Gateway **2 suites / 5 tests**는 이전과 동일한 입력의 Gradle 캐시 결과다.
집중 XML은 임시 `codex-be258-sim-recovery/focused-results/{simulation-service,gateway-api}`에 별도 보존했다.
기존 82/5 실행과 중복되므로 합산하지 않는다. 공개 Gateway 진입점/브라우저 연동 및
실제 Financial 서비스와의 왕복을 검증한 것으로 해석하지 않는다.

## Docker 복구 후 전체 검증 — 2026-09-16 10:18 KST

Java 21.0.12.1, Gradle 8.14.4, `GRADLE_USER_HOME=C:/Users/SSAFY/.gradle`에서
두 서비스 전체 테스트와 bootJar를 실행했다. `--offline --no-daemon --max-workers=2
--rerun-tasks --no-build-cache`, 테스트 JVM `maxParallelForks=1`을 적용했다.
별도 helper의 출력은 `%TEMP%/codex-be258-sim-recovery/<service>/build`이며
ArchUnit 테스트 제외 규칙이 인식하는 `/build/` 경로를 유지했다.

| 서비스 | XML suites | tests | 실패 | 오류 | 생략 | bootJar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Simulation | 215 | 1,205 | 0 | 0 | 0 | 성공 |
| Gateway | 31 | 310 | 0 | 0 | 0 | 성공 |

총 4분 26초, Gradle 13 task 모두 실제 실행이다. 이전 집중 실행이나 기준본 비교는 합산하지 않는다.
복구 뒤 추가 production/test 수정은 없었으며, 저장·재조회·Worker/최적화 경로와
아키텍처 규칙을 포함한 이번 두 서비스 전체 결과가 현재 검증 기준이다.
컴파일의 기존 deprecated/unchecked 안내와 테스트 JVM의 CDS 경고는 남아 있으며 오류는 없다.

XML 원본:

- `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-sim-recovery/simulation-service/build/test-results/test/TEST-*.xml`
- `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-sim-recovery/gateway-api/build/test-results/test/TEST-*.xml`

bootJar는 각 서비스의 같은 임시 `build/libs/`에 있다. task 범위 `git diff --check`도 통과했다.
이 실행은 실제 PostgreSQL 통합 테스트의 제한을 해소하지만, 사용자 없는 자동 재평가 권한 계약,
미구현 공개 접수 경로, 브라우저·실제 Financial 서비스 간 통합 검증을 대신하지 않는다.

## Docker 4.91.0 업데이트 후 전체 재검증 — 2026-09-16 10:39 KST

사용자가 승인한 Docker Desktop 4.91.0 업데이트와 런타임 복구 이후 다시 검증했다.
이 실행 직전 Docker Server 버전은 CLI로 **29.8.0**임을 직접 확인했다.
앞선 10:18 결과를 보존하고 새 `%TEMP%/codex-be258-sim-docker491/<service>/build` 경로를 사용했다.
Java·Gradle·사용자 캐시·동시성 설정은 앞 실행과 같으며 `--rerun-tasks --no-build-cache`로
두 서비스 전체 테스트와 bootJar의 13 task를 모두 새로 실행했다.

| 서비스 | XML suites | tests | 실패 | 오류 | 생략 | bootJar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Simulation | 215 | 1,205 | 0 | 0 | 0 | 성공 |
| Gateway | 31 | 310 | 0 | 0 | 0 | 성공 |

실행 시간은 **5분 14초**다. 코드·테스트 변경 없이 통과했으며 이전 실행 건수와 합산하지 않는다.
업데이트 후 검증 XML은 다음 경로에 있고, bootJar는 각 서비스의 같은 `build/libs/`에 있다.

- `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-sim-docker491/simulation-service/build/test-results/test/TEST-*.xml`
- `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-sim-docker491/gateway-api/build/test-results/test/TEST-*.xml`

**Docker 재시작 재발 문제는 미해결이다.** 상위 작업에서 업데이트 후 정상 재시작 때
`sailor-ingest.sock` stale rename의 Win32 1920 오류가 다시 발생했고 런타임 폴더 격리로 재복구했다.
여기의 성공은 재복구된 엔진에서 애플리케이션 테스트·빌드가 완료됐다는 뜻이며,
Docker 재시작 안정성이 해결됐다는 근거가 아니다. 이 검증 작업에서는 Docker를 재시작하거나
사용자 컨테이너·런타임 폴더를 변경하지 않았다.

고정 아키텍처·기존 마이그레이션·Financial 인증·Event payload는 변경하지 않았다.
API 및 MR 전체 검증 기록은 상위 작업에서 함께 관리한다. 커밋·푸시·MR 변경은 하지 않았다.
