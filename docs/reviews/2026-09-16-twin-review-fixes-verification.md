# MR !134 / S15P21A308-258 리뷰 수정 검증

## 기준과 범위

2026-09-16, MR 소스 `767c1a3`, 기반 Develop `e192e63`. 전용 worktree `be258-review-fix`.
사용자가 두 MR별 별도 worktree 수정을 승인했다. 커밋·스테이징·푸시·머지·배포·Jira 변경은 하지 않았다.

수정한 경계:

- Twin 버전 생성 때 확정 반복비를 `financial_twin_pattern`으로 복사. 사용자 확정 금액·분류 우선,
  공개 ID·KST 시작일·종료일 보존. 과거 버전 조회는 현재 원본을 읽지 않는다.
- 잔액·거래·반복비·자료 범위를 사업장 전체 또는 해당 매장+공용으로 일치시켰다.
  Twin 식별/조회는 여전히 사업장·매장·버전이 정확히 같은 행으로 한정한다.
- V13은 복사 완료 플래그와 세 필드를 추가한다. 구버전은 false로 보존하여 `TWIN_NOT_READY`이며,
  현재 반복비로 소급 backfill하지 않는다. 생성 트랜잭션은 REPEATABLE_READ다.
- 주간·영업일·다개월 간격·잘못된 지급일은 현재 월간 계약으로 위장하지 않고 `TWIN_NOT_READY`다.
- 실제 사용자 문맥을 Gateway 접수 인자 → 표준 내부 헤더 → 영속 Job → Worker/Twin에 전달한다.
  최적화와 CARD-08도 포함하며 재시도/canonical Job은 원본 문맥을 유지한다.

상세 설계: [Twin](../specs/2026-09-16-twin-snapshot-review-fixes-be258.md),
[사용자 문맥](../specs/2026-09-16-simulation-twin-user-context-be258.md).

## 최초 실행 증거 — Docker 복구 전

| 검사 | 결과 | 한계 |
| --- | --- | --- |
| 수정 전 월간 지급일 누락 단위 재현 | 1건 실패 확인 | 예외가 없어 정상 Snapshot이 반환됨. DB 재현과 다름 |
| 수정 전 actor 누락 단위 재현 | 1건 실패 확인 | 로컬 거절 대신 실제 HTTP 호출 후 실패 |
| Financial 집중 최종 | 14건 통과: 준비 상태 9 + 아키텍처 5 | 실제 DB 복사/마이그레이션 검증 아님 |
| Simulation 집중 | 82건 / 21 suites 통과 | loopback HTTP·MockMvc·저장 경계 단위 검증 |
| Simulation 아키텍처 추가 확인 | 수정본 9건 통과, 기준본도 9건 통과 | 기준본 결과는 수정본 성공 건수에 더하지 않음 |
| Gateway 집중 | 5건 / 2 suites 통과 | 실제 브라우저→서비스 연동 아님 |
| Financial / Simulation / Gateway bootJar | 성공 | 앱·DB 통합 기동 성공을 뜻하지 않음 |
| Financial DB 집중 | 27개 실패: migration 초기화 1 + Snapshot 15 + Writer 11 | 모두 Docker/Testcontainers 또는 Spring context 초기화 단계. 테스트 본문은 실행되지 않음 |
| 최초 Simulation 전체 시도 | 1,058개 중 193개 실패 | 필터를 마지막 Gradle task에만 붙인 실행. Docker context 실패와 임시 경로 때문에 발생한 아키텍처 2개 실패 포함. 아래에서 원인을 구분함. 전체 통과 아님 |
| `git diff --check` | 통과 | 스테이징 없음 |

집중 성공 합계는 이 MR에서 110건이다. 반복 실행 횟수와 기준본 실행은 더하지 않는다.
MR !133의 31건은 해당 MR의 `docs/reviews/2026-09-16-settlement-approval-race-verification.md`에 별도 기록했다.
테스트/빌드는 저장소 밖 `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-review/` 및
`codex-be258-sim-fix/`에 생성했다. Java 21.0.12.1, Gradle 8.14.4, offline 캐시 사용.

아키텍처 실패 2건은 기준 `767c1a3`와 수정본에서 위반 문구까지 같았으며 모두 테스트 클래스였다.
임시 빌드 출력 경로에 `/build/`가 없어 ArchUnit의 `DO_NOT_INCLUDE_TESTS`가 테스트 클래스를
제외하지 못했다. 저장소 코드는 그대로 두고 별도 helper 출력 경로만 `/<service>/build`로 바꾸자
기준본·수정본 각각 9/9가 통과했다. 정상 결과는 `codex-be258-arch-baseline/` 및
`codex-be258-arch-current/`에 보존했다. 실제 아키텍처 회귀로 분류하지 않는다.

Financial 재실행 (이 worktree 루트):

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat --offline --no-daemon --console=plain --max-workers=2 :financial-service:test --tests '*TwinSnapshotReadinessTest' --tests '*ArchitectureRulesTest' :financial-service:bootJar
```

당시 미실행 DB 회귀의 필터는 `--tests '*TwinSnapshotServiceTest' --tests '*TwinVersionWriterTest' --tests '*RecurringPatternStorageMigrationTest'`였다. 아래 복구 후 실행에서는 더 넓은 `*Twin*Test` 및 migration 필터와 전체 테스트로 검증했다.
최종 테스트 클래스 전체 컴파일은 통과했고, V13 기존 데이터/체크섬 보존 테스트도 추가했다.
마이그레이션 적용 개수는 병렬 MR의 V11/V12 합류로 바뀌므로 실제 pending 수와 모두 적용됐는지를 검증하며,
기존 값·체크섬·테이블 수 검사는 유지했다.

## Docker 4.83.0 임시 복구 후 실제 실행 결과

| 대상 전체 테스트 | Suites | 테스트 | 실패 / 오류 / 생략 |
| --- | ---: | ---: | --- |
| Financial | 242 | 1,534 | 0 / 0 / 0 |
| Simulation | 215 | 1,205 | 0 / 0 / 0 |
| Gateway | 31 | 310 | 0 / 0 / 0 |

이 MR의 대상 세 서비스 전체 테스트는 **3,049건 통과**다. 다른 MR의 테스트와 중복 합산하지 않는다.
세 서비스 `bootJar`도 성공했다. Simulation/Gateway는 `--rerun-tasks --no-build-cache`로
13개 task를 실제 실행했고 4분 26초 걸렸다. 실제 PostgreSQL의 `requested_by_user_id` 저장·재조회,
Worker 전달, 내부 HTTP와 최적화 Track A/B 검증을 포함한다. Docker 복구 뒤 해당 코드의 추가 수정은 없었다.

Simulation/Gateway 전체 결과는 `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-sim-recovery/` 아래
`<service>/build/test-results/test/`에 보존했다. 집중 실행의 Simulation 157건과 캐시 복원된 Gateway 5건은
`focused-results/`에 별도 보존하되 위 전체 결과에 더하지 않았다.

Financial 실행 상세:

- 집중 실행: Twin 관련 테스트 + `RecurringPatternStorageMigrationTest` **125건 통과**, 실패·오류·생략 0. `bootJar`도 생성됐다.
- 전체 실행: Financial **242 suites / 1,534건 통과**, 실패·오류·생략 0. `BUILD SUCCESSFUL in 5m 44s` (10:18 KST).
- 전체 실행의 `:financial-service:test`는 캐시 복원이 아닌 실제 실행이었다. `bootJar`는 집중 실행에서 생성한 동일 입력의 결과를 재사용했다.
- PostgreSQL 반복비 복사·사용자 확정값·집계 범위·과거 버전 불변성과 V13 마이그레이션을 포함한다.
- 최초 Docker 실패 건수, 집중 테스트 건수와 전체 테스트 건수는 서로 더하지 않는다.

XML/HTML 보고서는 `C:/Users/SSAFY/AppData/Local/Temp/codex-be258-recovery/financial-service/build/`의
`test-results/test/` 및 `reports/tests/test/`에 있다. `/build/`를 포함한 별도 출력 경로로
앞서 발견한 ArchUnit 테스트 제외 문제도 피했다.

전체 실행 명령(앞의 Java/Gradle 환경 변수 설정 후 이 worktree 루트):

```powershell
./gradlew.bat --offline --no-daemon --console=plain --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be258-recovery-validation.init.gradle' :financial-service:test :financial-service:bootJar
```

## Docker 복구와 보존 — 2026-09-16 후속 검증

사용자가 Docker 복구 후 검증을 추가 요청했다. Docker Desktop 4.83.0은 프로젝트를 실행하기도 전에
`run/dockerInference` 소켓 정리에 실패해 엔진이 시작되지 않았다. 해당 0바이트 reparse point에
대한 개별 이동·rename·조회는 Windows 오류 1920(파일 접근 불가)으로 실패했다.
설정이나 Linux 데이터 디스크 문제로 단정하지 않는다. 로컬 로그로 확인한 직접 원인은 런타임 소켓이다.

실제 데이터가 없는 임시 통신 폴더의 내용과 절대 경로를 확인한 뒤, 종료된 Docker의 런타임 폴더만
통째로 백업했다. 첫 재시작에서 같은 오류가 `docker-secrets-engine/engine.sock`에서도 드러나
그 폴더도 보존하고 재시작했다. 백업은 다음 경로에 남아 있다.

- `%LOCALAPPDATA%/Docker/run-backup-20260916-recovery`: 기존 임시 소켓 3개와 앞서 만든 빈 백업 폴더.
- `%LOCALAPPDATA%/Docker/run-backup-20260916-second`: 첫 재시작에서 생성된 `dockerInference` 소켓.
- `%LOCALAPPDATA%/docker-secrets-engine-backup-20260916`: `engine.sock`만 있던 런타임 폴더.
- `%LOCALAPPDATA%/Docker/run-backup-20260916-restart-check` 및
  `%LOCALAPPDATA%/docker-secrets-engine-backup-20260916-restart-check`: 아래 정상 재시작 검증에서 재발한 소켓의 보존본.
- 같은 두 경로의 `-backup-20260916-pre491` 및 `-backup-20260916-post491-restart` 접미사 폴더:
  각각 업데이트 직후 구버전 잔여 소켓, 4.91.0 정상 재시작 실패 후 소켓 보존본.

이후 `docker version`, `docker info`, 컨테이너·볼륨·이미지 조회와 PostgreSQL/Redis Testcontainers
기동이 성공했다. Engine은 29.6.2다. 기존 프로젝트 PostgreSQL·Redis·Kafka 컨테이너와 named volume을
확인했고, 테스트는 별도 임시 컨테이너에서 실행했다. `docker_data.vhdx`·`ext4.vhdx`, 설정, 기존
컨테이너·볼륨·이미지는 삭제하거나 초기화하지 않았다. 테스트가 끝나면 테스트 전용 컨테이너는
Testcontainers가 정리한다. 오래된 다른 개발용 컨테이너의 재시작이나 데이터 검증은 이 범위가 아니다.

동일 소켓 증상과 상위 폴더 rename 우회는 [Docker 이슈 #460](https://github.com/docker/desktop-feedback/issues/460)에도
보고돼 있다. 이번 조치는 접근 불가 소켓을 격리하여 기동을 복구한 것이며 Windows/Docker 내부 결함이
영구 수정됐다는 뜻은 아니다. 무조건적인 factory reset·볼륨 삭제·WSL unregister는 하지 않는다.

전체 테스트 종료 뒤 10:20 KST에 공식 `docker desktop restart --timeout 60`으로 정상 재시작을
시도하자 동일 `dockerInference` 오류가 재발했다. 따라서 폴더 격리만으로 재발을 해결했다고
판정하지 않는다. 재발한 두 런타임 폴더도 보존해 다시 기동시켰다.

공식 [4.89.0 릴리스 노트](https://docs.docker.com/desktop/release-notes/#4890)의 Windows 수정 목록은
비정상 종료 후 남은 소켓 때문에 시작하지 못하는 문제를 명시한다. 사용자에게 4.83.0→4.91.0
업데이트를 승인받았고, 공식 `docker desktop update --check-only`도 4.91.0 제공을 확인했다.
설정은 `%LOCALAPPDATA%/Temp/codex-docker-4.83-settings-backup-20260916/`에 별도 복사하고
공식 인플레이스 업데이터 `docker desktop update --quiet`를 실행했다. 재설치/삭제/초기화 방식이 아니다.

### 4.91.0 적용과 재시작 재검증

- 설치 로그 `install-log.txt`는 10:27 KST `Installation succeeded`를 기록했고 실행 파일은
  **4.91.0.239619**, 서버 응답은 **Docker Desktop 4.91.0 / Engine 29.8.0**으로 확인했다.
  업데이터 CLI는 재기동 중 exit 1이어서 그 명령의 종료 코드만으로 설치 성공을 판단하지 않았다.
- 최초 새 버전 기동은 구버전 `dockerInference`의 `.stale` rename에서 Windows 1920 오류였다.
  남아 있던 런타임 폴더를 보존·격리한 뒤 새 버전 엔진 기동이 성공했다.
- **10:30 KST 정상 재시작 검증은 실패했다.** 이번에는 4.91.0이 만든
  `run/sailor-ingest.sock` → `sailor-ingest.sock.stale` rename이 같은 파일 접근 오류로 막혔다.
  관련 프로세스가 모두 실제 사용자 `SSAFY`로 실행됐음을 확인했다. 최신 버전 적용만으로
  이 PC의 소켓 재시작 문제까지 해결되었다고 보고하지 않는다.
- 실패 런타임 폴더를 다시 보존·격리하여 기동을 복구했다. 이후 임의 OS 변경·WSL 삭제·
  Windows 재부팅은 수행하지 않았다. Windows 재부팅 뒤 재현 여부 확인은 사용자 작업을
  종료시키므로 별도 승인과 후속 검증이 필요하다. 재부팅이 반드시 해결한다는 보장은 없다.
- 업데이트 전후 기존 **컨테이너 ID 12개와 Compose named volume 4개가 동일**했다.
  기존에 켜져 있던 PostgreSQL·Redis·Kafka·AI 4개만 동일 ID로 다시 시작했다.
  이전부터 정지된 개발용 컨테이너는 임의로 시작하지 않았다. 이 비교는 사용자 DB의 모든
  행을 검증했다는 뜻이 아니라 초기화/교체 없이 기존 컨테이너·볼륨이 보존됐다는 확인이다.
- 복원한 네 서비스는 모두 healthy였다. 설정의 의미값 비교에서 달라진 것은 `UpdateInstallTime`과
  `UpdatePreviousVersion` 두 관리 항목뿐이며 기존 설정값은 유지됐다. 설정 내용을 외부로 전송하지 않았다.

따라서 상태는 **새 버전 설치·현재 기동 복구 / 정상 재시작 재발 미해결**로 구분한다.
아래 대상 MR의 코드 테스트 성공과 Docker 재시작 결함 해결 여부는 별개다.

### 업데이트 후 최종 코드 재검증 — 4.91.0 / Engine 29.8.0

소켓 격리로 새 엔진을 재기동한 뒤 전체 검증을 다시 실행했다. 아래는 앞선 4.83.0 결과를
재사용한 것이 아니라 `--rerun-tasks --no-build-cache`로 실제 실행한 새 결과다.

| 전체 테스트 | 테스트 수 | 실패 / 오류 / 생략 | 빌드 |
| --- | ---: | --- | --- |
| Financial | 1,534 | 0 / 0 / 0 | bootJar 성공, 7개 task 전부 실행, 7분 6초 |
| Simulation | 1,205 | 0 / 0 / 0 | bootJar 성공 |
| Gateway | 310 | 0 / 0 / 0 | bootJar 성공 |

Simulation/Gateway는 함께 13개 task 전부 실행, 5분 14초였다. 최종 대상 세 서비스는
**3,049건 모두 통과**했다. 이전 실행과 더하지 않는다. Java 21 / Gradle 8.14.4,
offline, max-workers 2, 테스트 fork 1, 실제 PostgreSQL/Redis Testcontainers를 사용했다.
추가 코드 수정은 없었다. MR !133의 업데이트 후 검증은 해당 검증 문서에 별도로 기록한다.

새 XML 보고서:

- Financial: `%LOCALAPPDATA%/Temp/codex-be258-docker491/financial-service/build/test-results/test/`
- Simulation/Gateway: `%LOCALAPPDATA%/Temp/codex-be258-sim-docker491/<service>/build/test-results/test/`

앞선 `codex-be258-recovery/` 및 `codex-be258-sim-recovery/` 결과는 덮어쓰지 않고 보존했다.
Financial 재실행 명령은 위 명령의 init script를 `reviews/be258-docker491-validation.init.gradle`로
바꾸고 `--rerun-tasks --no-build-cache`를 추가했다.

## 남은 경계 / 머지 전 확인

PostgreSQL·동시성·마이그레이션 검증의 Docker 환경 차단은 해소됐다. 다음 범위는 그대로 남는다.

1. 주간/영업일 반복 입력의 전체 계산 지원은 Financial·Simulation 계약 확장이 필요하다.
2. actor 없는 ACTIVE 자동 재평가/구 Job에는 승인된 서비스 실행 권한이 없다. 임의 사용자로 대체하지 않고
   HTTP 전에 거절한다. Worker는 `INVALID_JOB_INPUT`, retryable=false로 처리한다.
3. 기존 Gateway Job 접수 중계에는 공개 Controller 호출자가 없다. 새 공개 경로를 만들지 않았으며
   이번 내부 변경을 브라우저 연동 완료로 주장하지 않는다. 기존 CARD-08 사용자 문맥은 연결했다.
4. 새 Twin 생성 트리거(BE-019), 12개월 기본 예상(BE-020), 부채 적재(BE-006), 공용 계좌 다매장 배분은
   기존 후속 범위다. V13 적용 후 구버전을 사용하려면 새 버전 생성이 필요하다.
5. V13 번호는 작업 시작 시 원격 모든 ref의 Financial migration과 대조했지만 미푸시 예약까지 보장하지 않는다.

## 문서 정합성

FR-TWIN-004와 통합 정의서 인수조건, FIN-I01, 검토 ERD, ERD 변경 가이드, 스키마 소유 문서,
CURRENT_STATE 및 새 수정 Spec/검증 문서를 함께 정리했다. API REVIEW를 READY로 바꾸지 않았다.
Event payload와 서비스/스키마 소유권, 공개 API 모양은 그대로이므로 해당 원칙/이벤트 정의는 바꾸지 않았다.
고정 아키텍처·기존 migration·원본 checkout의 미커밋 변경을 보존했다. 함께 관리되는 Excel 파일은 없다.

결론: 리뷰 보완 코드의 실제 DB 회귀와 대상 세 서비스 전체 테스트·빌드 검증은 완료됐다.
제품 전체 E2E·실제 외부 금융망·공유 환경 배포나 위 후속 기능의 완료를 뜻하지 않는다.
위 구현·환경 검증 단계에서는 스테이징·커밋·푸시·머지를 하지 않았다.

## 커밋·푸시 승인 후 발행 전 확인

사용자가 두 MR의 커밋·푸시를 승인했으며 관련 Spec/API/스키마/검증 문서를 코드와 함께 발행한다.
fetch 후 이 작업 브랜치와 원격은 `767c1a3`, Develop은 `be7976a`였다.
공통 조상 `e192e63` 이후 Develop의 6커밋은 CI/프런트 관련 변경으로 이 수정의 Java/DDL과
겹치지 않는다. Develop을 임의 병합·rebase하지 않았으며 최신 통합본 검증으로 주장하지 않는다.
원격 모든 ref의 Financial migration을 대조하여 V11은 POS 브랜치, V12는 이 브랜치에만 있고
V13 중복이 없음을 확인했다. 미푸시 예약은 개발자 간 별도 확인 대상이다.

최종 XML을 다시 집계해 Financial 1,534건, Simulation 1,205건, Gateway 310건의 실패·오류·생략 0을
확인했다. 이 집계는 위 Docker 4.91.0 실제 실행 결과의 재확인이며 새 실행 건수로 합산하지 않는다.
동일 소스로 테스트·bootJar 명령도 다시 호출하여 Financial 7 task 및 Simulation/Gateway 13 task가
모두 UP-TO-DATE이고 BUILD SUCCESSFUL임을 확인했다. 커밋 직전 재확인에서 테스트를 새로 실행한 것은 아니다.
MR 병합·Jira 수동 변경·공유 배포는 이번 발행의 범위가 아니다.

## 2026-09-16 12:16 KST · Develop 합류 충돌 해결 후 검증

사용자가 #258 충돌 확인·수정을 요청했다. 별도 worktree의 시작 상태는 깨끗했고 HEAD와 원격 소스는
모두 `dbf9aef61942879ceeadda801bbd19ce8c92c260`이었다. fetch한 Develop은
`9e43e48a228e65c27208afbd7a0197f0367ad948`로, 앞선 검증 이후 BE-015가 병합됐다.
`git merge --no-commit --no-ff origin/Develop`으로 로컬 병합했고 다음 두 파일을 해결했다.

| 충돌 파일 | 해결 및 보존 확인 |
| --- | --- |
| `docs/CURRENT_STATE.md` | BE-015와 BE-018 기록을 모두 보존. 병합 전 HEAD 1,292줄과 Develop 1,384줄이 각각 원래 순서대로 모두 남는지 검사했다. |
| `RecurringPatternStorageMigrationTest.java` | Develop의 V11 기준 고정 실행 개수 대신 기존 BE-018 `migrateAllPending()`을 유지. 실제 pending 수와 적용 수 일치·미적용 0을 검사하며 기존 값·체크섬·34개 테이블·V13 과거 데이터 검증을 보존했다. 설명에 V11·V13을 함께 명시했다. |

병합 후 Financial migration은 V1~V13으로 중복이 없다. V11은 Develop과, V12·V13은 병합 전
HEAD와 같은 SQL이다. BE-015 settlement/transaction 운영 코드와 `FlywayMigrationTest`는 Develop과
동일하고, Twin 운영 코드와 Simulation/Gateway 변경은 병합 전 HEAD와 동일하다. 별도 제품 동작이나
새 API/DDL을 추가하지 않았다. 자동 병합된 `open-issues.md`의 BE-015·BE-018 변경도 함께 보존했다.
고정 아키텍처와 기존 요구사항/API/ERD/Event 계약은 이번 충돌 해결에서 추가 수정하지 않았다.

### 실제 실행 결과

| 검증 | 결과 | 실행 구분 |
| --- | --- | --- |
| Financial 전체 테스트 | 245 suites / **1,576건**, 실패·오류·생략 0 | `--rerun-tasks --no-build-cache` 새 실행 |
| Financial bootJar | 성공 | 7개 task 모두 실행, 전체 5분 17초 |
| Simulation/Gateway 테스트·bootJar | BUILD SUCCESSFUL, 13개 task UP-TO-DATE, 13초 | 동일 입력의 기존 결과 재사용, 신규 테스트 실행 아님 |
| 충돌·공백 검사 | 미해결 index·충돌 표시 없음, `git diff --cached --check` 통과 | 로컬 병합본 검사 |

Financial 전체 결과에는 충돌했던 `RecurringPatternStorageMigrationTest` 48건,
`FlywayMigrationTest` 9건, `TwinSnapshotServiceTest` 15건, `TwinVersionWriterTest` 11건,
`TwinSnapshotReadinessTest` 9건, `SettlementExpectationSweepTest` 21건이 포함된다.
집중 범위와 전체 결과를 중복 합산하지 않는다. 실제 PostgreSQL/Testcontainers를 사용했고,
기존 Docker 엔진을 재시작하거나 사용자 데이터·설정·볼륨을 삭제하지 않았다.

실행 명령(worktree 루트):

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat --offline --no-daemon --console=plain --max-workers=2 --rerun-tasks --no-build-cache -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be258-merge-9e43e48.init.gradle' :financial-service:test :financial-service:bootJar
./gradlew.bat --offline --no-daemon --console=plain --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be258-sim-docker491.init.gradle' :simulation-service:test :simulation-service:bootJar :gateway-api:test :gateway-api:bootJar
```

Financial XML/HTML 보고서는 `%LOCALAPPDATA%/Temp/codex-be258-merge-9e43e48/financial-service/build/`의
`test-results/test/` 및 `reports/tests/test/`에 별도 보존했다. 앞선 1,534건 결과를 덮어쓰지 않았다.
외부 init script는 빌드 출력을 위 경로로 옮기고 UTF-8 및 테스트 fork 1을 지정할 뿐,
테스트 필터·제외·검증 로직을 바꾸지 않는다. Java 21.0.12.1 / Gradle 8.14.4다.
Simulation/Gateway 기존 XML도 각각 1,205건·310건, 실패·오류·생략 0임을 재확인했지만
이번 새 실행 1,576건에 더하지 않는다.

프런트 테스트·원격 CI·공개 브라우저 E2E·공유 배포는 실행하지 않았다. 앞서 기록한 Docker 정상
재시작 문제와 BE-019/BE-020 등 후속 구현 경계는 그대로다. 충돌 해결 파일을 스테이징한 로컬
병합 준비 상태이며 이번 요청에서는 커밋·푸시·원격 MR 병합·Jira 변경을 하지 않는다.

### 충돌 해결 후 커밋·푸시 승인 및 발행 전 재확인

사용자가 이어서 커밋·푸시를 승인했다. 새 fetch에서도 원격 소스는 `dbf9aef`, Develop은
`9e43e48`로 유지됐다. 위 Financial 명령에서 `--rerun-tasks --no-build-cache`만 제외하여
재확인한 결과 7개 task가 모두 UP-TO-DATE / BUILD SUCCESSFUL(18초)이었다.
Simulation/Gateway 명령도 13개 task UP-TO-DATE / BUILD SUCCESSFUL(11초)이었다.
Financial XML 245 suites / 1,576건의 실패·오류·생략 0을 다시 집계했으며 새 DB 실행으로
중복 합산하지 않는다. 병합본 코드에는 추가 수정이 없다.

검토한 충돌 해결과 검증 기록만 기존 로컬 병합에 추가 스테이징했다. Develop에서 들어온
CI/프런트·BE-015 코드는 원격 원본과 동일하고, 로컬 하네스·비밀정보·빌드 산출물은 추가하지 않았다.
검증 기록을 포함해 기존 작업 브랜치에 병합 커밋으로 발행하며 force push·원격 MR 병합·
Reviewer/승인 상태 변경·Jira 수동 변경·배포는 수행하지 않는다.
