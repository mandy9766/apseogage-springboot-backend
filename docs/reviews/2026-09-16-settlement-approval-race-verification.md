# S15P21A308-257 / MR !133 — 승인 가정 동시성 수정 검증

## 범위와 기준

2026-09-16, 사용자 승인 리뷰 수정. 전용 worktree `be257-review-fix`,
브랜치 `feature/be-pos-settlement-split-S15P21A308-257`, 기준 HEAD `e201cea`.
커밋·스테이징·푸시·MR 변경·Jira 변경은 하지 않았다.

문제는 스윕이 승인 가정을 조회한 뒤 FIN-I09가 DEFERRED 또는 새 결정을 커밋했는데도,
writer가 분리된 과거 조회값만 검사해 새 EXPECTED를 생성할 수 있다는 점이다.
[수정 Spec](../specs/2026-09-16-settlement-expectation-approval-race-be015.md)에 따라
FIN-I09의 가정 잠금과 writer 모두 POS `data_source` 행의 `FOR NO KEY UPDATE`를 먼저 획득한다.
writer는 같은 트랜잭션에서 원본/매출의 소유 범위를 잠그고 현재 승인 가정을 다시 읽는다.
선택 당시 POS/은행 식별자·버전·상태·승인 개수·금액·지연·매출 값이 달라지면 건너뛴다.

기존 이벤트 writer의 원본 소유 확인·멱등 INSERT와 예정 INSERT는 같은 트랜잭션에 남는다.
POS 범위 잠금은 다른 은행의 최초 승인도 직렬화한다. NO KEY UPDATE는 FK 확인의
KEY SHARE와 충돌하지 않으며 결정은 POS→가정, writer는 POS→원본/매출→이벤트 순서다.

## Docker 복구 전 실행 이력

| 실행 | 결과 | 해석 |
| --- | --- | --- |
| 수정 전 `SettlementExpectationWriterTest.selectedApprovalWithoutCurrentApprovalIsSkipped` | 1개 실패, 예상 SKIPPED / 실제 FAILED | 기존 writer가 현재 승인 부재를 확인하지 않고 쓰기 경로로 진입하는 단위 경계 RED. 실제 DB DEFERRED 동시성 재현 성공을 뜻하지 않는다 |
| 수정 후 최초 writer 단위 테스트 | 8개 통과 | 현재 후보 부재와 선택 당시 값 변경 차단 |
| DB 포함 집중 실행 | 총 51개 중 30개 통과, 21개 실패 | 21개 모두 Sweep Spring context/Testcontainers 초기화 실패. DB 테스트 본문·잠금 검증은 실행되지 않았다 |
| 최종 DB 비의존 집중 실행 | **31개 통과, 실패·오류·생략 0** | writer 9개, estimator 11개, normalizer 11개. 앞선 실행 건수와 중복 합산하지 않는다 |
| Financial `bootJar` | 성공 | DB 포함 실행에서 실제 생성, 최종 실행에서도 UP-TO-DATE 성공. 앱 기동 성공을 뜻하지 않는다 |
| 전체 테스트 소스 컴파일 | 성공 | 추가 DB 회귀 소스도 컴파일되었다 |
| `git diff --check` | 성공 | Git의 기존 LF→CRLF 안내는 출력됨 |
| Financial migration V1~V11, 고정 아키텍처 | HEAD Git blob과 일치 | 파일을 변경하지 않았다. 실제 DB 적용 검증은 아니다 |

최종 실행 명령(저장소 루트, PowerShell):

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat :financial-service:test --tests '*SettlementExpectationWriterTest' --tests '*SettlementExpectationNormalizerTest' --tests '*SettlementEstimatorTest' :financial-service:bootJar --offline --no-daemon --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be257-review.init.gradle'
```

DB 포함 실행은 위 테스트 필터에 `--tests '*SettlementExpectationSweepTest'`를 추가했다.
테스트 결과/빌드는 저장소 밖 `C:/Users/SSAFY/AppData/Local/Temp/codex-be257-review/`에 생성했다.
첫 sandbox 시도는 Gradle 배포본을 찾지 못해 네트워크 차단으로 실패했고,
기존 사용자 Gradle 캐시를 명시하고 승인된 실행 권한으로 다시 수행했다.
JDK class sharing 및 기존 deprecated API 경고가 있었으며 실패 원인은 아니다.

## 추가한 PostgreSQL 회귀

기존 Sweep 11개에 다음 10개를 추가했다. 리뷰의 `reviewDeferredAfterSelectionMustNotCreateNewExpectation`
초안을 실제 FIN-I09 서비스 결정 호출로 보완했다.

- 조회 뒤 실제 DEFERRED 커밋: 새 이벤트·예정 없음.
- 새 MODIFIED 버전 커밋: 과거 후보 건너뜀, 다음 순회에서 새 금액·버전 사용.
- 두 번째 은행 승인: 모호한 후보 건너뜀.
- 동일 버전·숫자의 다른 은행 가정으로 대체: 식별자 불일치로 건너뜀.
- 원본/매출 소유 범위 불일치 및 매출 금액 변경: 과거 후보 차단(2개).
- 결정 선행, writer 선행, writer 중 다른 은행 최초 승인: 실제 `pg_blocking_pids` 대기를 확인한 뒤 트랜잭션 해제(3개).
- 같은 후보의 동시 writer: 이벤트·예정 1개, CREATED/ALREADY_PRESENT.

복구 전 실행에서는 Docker 엔진이 사용 불가하여 `DockerClientProviderStrategy: Could not find a valid Docker environment`
에서 context 초기화가 실패했다. 그 실행 당시 테스트용 PostgreSQL/Redis가 시작되지 않았고,
SQL 실행, JDBC/JPA의 실제 동일 트랜잭션 참여, DB 잠금/동시성, 실제 HTTP 동작을 검증 완료로 보고하지 않았다.
이 당시의 미검증 항목은 아래 Docker 복구 후 실제 실행으로 확인했다.

## 2026-09-16 Docker 복구 후 실제 검증

복구된 Docker에서 별도 Testcontainers PostgreSQL `17.11` / Redis `7.4.11`로 실행했다.
이 테스트는 공유 사용자 DB에 접속하거나 변경하지 않고 전용 컨테이너에서 실행했다.
빌드/테스트 출력은 `C:/Users/SSAFY/AppData/Local/Temp/codex-be257-recovery/financial-service/build/`다.
ArchUnit의 테스트 클래스 제외가 인식하는 `/build/` 구조를 유지했고 별도 init script로
UTF-8, `maxParallelForks=1`을 설정했다. Gradle 8.14.4, Java 21, offline, `--max-workers=2`를 사용했다.

첫 실제 집중 실행은 67개 중 4개가 테스트 fixture 정리에서 실패했다.
`sourceOwnershipChangedAfterSelectionCannotCreateExpectation`이 의도적으로 매출의 사업장을 바꾼 뒤
복원하지 않아 이후 `source_record` 정리가 `pos_daily_sales_source_record_id_fk`에 걸렸다.
테스트에 `finally` 복원을 추가했으며 운영 코드는 추가 변경하지 않았다.

재실행은 **67개 통과, 실패·오류·생략 0**(43초)이었다.
Sweep 21개, AssumptionService 15개, Writer 9개, Estimator 11개, Normalizer 11개다.
앞선 실행 건수와 중복 합산하지 않는다. 다음 항목이 실제로 실행됐다.

- FIN-I09 결정 선행/예정 writer 선행과 다른 은행의 최초 승인을 `pg_blocking_pids`로 확인한 후 커밋.
- DEFERRED·변경된 버전·다른 은행/승인 수·원본 불일치·금액 변경 차단, 다음 순회의 최신 승인 사용.
- 동일 후보 동시 writer의 CREATED/ALREADY_PRESENT와 이벤트/예정 1행 보장.
- 기존 `actualHttpReadsConfirmsAndReloadsUsingPostgres`의 내부 HTTP 무권한 401 및 조회→확정→재조회 200.

집중 실행 명령:

```powershell
./gradlew.bat :financial-service:test --tests '*SettlementExpectationSweepTest' --tests '*SettlementAssumptionServiceTest' --tests '*SettlementExpectationWriterTest' --tests '*SettlementEstimatorTest' --tests '*SettlementExpectationNormalizerTest' --offline --no-daemon --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be257-recovery.init.gradle'
```

이어서 실행한 **Financial 전체 242 suites / 1,540 tests, 실패·오류·생략 0**, `bootJar`가
모두 성공했다(5분 11초, 10:16 KST 종료). XML 집계 기준이며 집중 67개를 다시 더하지 않는다.
전체 실행에서도 Sweep 21개·AssumptionService 15개가 통과했다.
ArchitectureRules 5개, FlywayMigration 9개, ImportJobConcurrencyMigration 6개,
RecurringPatternStorageMigration 47개, TransactionClassificationStorageMigration 15개를 포함한다.
기본 테스트의 `external-write` 태그 제외 정책은 유지했으므로 실제 외부 금융망 쓰기 PoC는 실행하지 않았다.

전체 실행 명령:

```powershell
./gradlew.bat :financial-service:test :financial-service:bootJar --offline --no-daemon --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be257-recovery.init.gradle'
```

보고서: `C:/Users/SSAFY/AppData/Local/Temp/codex-be257-recovery/financial-service/build/reports/tests/test/index.html`.
전체 XML: 같은 build의 `test-results/test/TEST-*.xml`.
패키지: 같은 build의 `libs/financial-service-0.0.1-SNAPSHOT.jar`(129,105,305 bytes).
최종 `git diff --check` 및 V1~V11/고정 아키텍처 HEAD blob 보존 확인도 통과했다.
이번 복구 후 저장소 변경은 소유권 불일치 테스트의 finally 복원과 검증 문서 갱신뿐이다.
스테이징·커밋·푸시·MR/Jira 변경은 하지 않았다.

## 2026-09-16 Docker Desktop 4.91.0 업데이트 후 캐시 없는 재검증

사용자 승인 업데이트 후 Docker Desktop 4.91.0 / Engine 29.8.0 환경에서 같은 코드를 다시 검증했다.
`--rerun-tasks --no-build-cache`로 컴파일·리소스·테스트·bootJar를 모두 새로 실행했고,
**7 actionable tasks: 7 executed / BUILD SUCCESSFUL in 7m 3s**를 확인했다(10:41 KST 종료).
새 XML 집계는 **242 suites / 1,540 tests, 실패·오류·생략 0**이다.
Sweep 21개와 AssumptionService 15개도 다시 통과했다. 이전 1,540개와 중복 합산하지 않는다.

```powershell
./gradlew.bat :financial-service:test :financial-service:bootJar --rerun-tasks --no-build-cache --offline --no-daemon --max-workers=2 -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be257-docker491.init.gradle'
```

Java 21/기존 Gradle 캐시 및 `maxParallelForks=1`은 유지했다.
새 결과는 `C:/Users/SSAFY/AppData/Local/Temp/codex-be257-docker491/financial-service/build/`에 보관했다.
`reports/tests/test/index.html`, `test-results/test/TEST-*.xml`과 `libs/financial-service-0.0.1-SNAPSHOT.jar`
(129,105,305 bytes)를 확인했다. 앞선 `codex-be257-recovery` 보고서 242 suites/1,540개도 그대로 보존됐다.
이번 재검증에서는 코드·마이그레이션을 변경하지 않았으며 별도 결과 경로 helper와 문서만 갱신했다.

### Docker 상태와 코드 검증의 구분

코드 테스트의 통과가 Docker 재시작 문제의 영구 해결을 뜻하지 않는다.
별도 환경 복구 점검에서는 4.91.0 정상 종료/재시작 후
`run/sailor-ingest.sock` → `.stale` rename이 Win32 1920으로 다시 실패했다.
4.83.0 때의 `dockerInference` remove 1920과 경로/연산은 다르며, 업데이트만으로 재발이 해소되지 않았다.
런타임 폴더를 보존·격리하여 기동은 다시 복구했지만 **정상 재시작 시 재발 문제는 미해결**이다.
테스트 진행 중에는 Docker를 다시 시작하지 않았다.

환경 복구 담당의 전후 점검에서는 기존 컨테이너 ID 12개와 Compose named volume 4개가 동일했고,
원래 가동 중이던 PostgreSQL/Redis/Kafka/AI 4개만 복원하여 모두 healthy를 확인했다.
기존 설정 키/값은 같고 `UpdateInstallTime`·`UpdatePreviousVersion`만 추가됐다.
이 Financial 검증은 공유 사용자 DB에 접속·변경하지 않고 전용 Testcontainers에서 실행했다.

## 문서 정합성 및 보존

FIN-I09 명세와 field-mapping §8.1.1에 현재 승인 재확인/직렬화만 보완하고 새 리뷰 Spec을 작성했다.
CURRENT_STATE에 구현·검증 결과와 환경 복구 전 이력을 구분했다. 기존 병합 BE-008 Spec은 수정하지 않았다.
FR-REC·BR·NFR, 통합 요구사항, ERD/schema ownership, Event 계약은 기존 의미·테이블·이벤트가
유지되므로 변경하지 않았다. 이 범위에 함께 관리되는 Excel 계약 파일은 확인되지 않았다.
과거/당일 매출 허용, 기존 예정 취소/재계산, 대사·Twin·공개 API/프론트 연결은 추가하지 않았다.

공개 Gateway/브라우저 E2E·실제 외부 금융망·공유 배포 검증은 이번 테스트 결과에 포함하지 않는다.

## 커밋·푸시 승인 후 발행 전 확인

사용자가 두 MR의 커밋·푸시를 승인했다. 이 기록과 관련 Spec/API 문서를 코드와 함께 발행한다.
fetch 후 작업 브랜치와 원격은 모두 `e201cea`였고, Develop은 `be7976a`였다.
공통 조상 `e192e63` 이후 Develop의 6커밋은 CI/프런트 관련 변경으로 이 수정의 Java/DDL 변경과
겹치지 않는다. 최신 Develop 병합본을 테스트했다는 뜻은 아니며 자동 병합·rebase는 하지 않는다.
전체 원격 ref에서 Financial V11은 이 브랜치, V12는 Twin 브랜치에만 있고 V13 중복은 없었다.
원격에 아직 푸시하지 않은 다른 개발자의 예약까지 확인한 것은 아니다.

동일 소스·검증 경로로 `:financial-service:test :financial-service:bootJar`를 다시 호출하여
BUILD SUCCESSFUL / 7 task UP-TO-DATE를 확인했다. 실제 DB 전체 실행 결과는 위 10:41 KST의
1,540건이며 XML도 다시 집계해 실패·오류·생략 0을 확인했다. 새 1,540건 실행으로 합산하지 않는다.
머지·Jira 수동 변경·공유 배포는 이번 발행의 범위가 아니다.

## 2026-09-16 11:08 KST — Develop 충돌 해결 후 확인

사용자가 MR !133 충돌의 확인·수정을 요청했다. fetch 결과 작업 원격/HEAD는 `01cc5a8`,
Develop은 `be7976a`였다. `git merge-tree --write-tree --name-only HEAD origin/Develop`에서
`docs/CURRENT_STATE.md` 한 파일의 내용 충돌을 재현했다. 양쪽이 같은 문서 시작 위치에
서로 다른 작업 기록을 추가한 것이 원인이며 Java/DDL 충돌은 아니었다.

깨끗한 기존 전용 worktree에서 `git merge --no-commit --no-ff origin/Develop`을 실행한 뒤
이 문서의 양쪽 기록을 결합했다. 한쪽 전체 채택으로 다른 기록을 버리지 않았다.

- 병합 전 HEAD 문서 1,287줄, Develop 문서 1,318줄 모두 해결본에 원래 순서대로 포함됨을 검사했다.
- Develop에서 들어온 나머지 CI/프런트 9개 파일은 원격 blob과 일치한다.
- backend, Gradle 설정 및 고정 아키텍처는 병합 전 작업 HEAD와 같으며 새 migration 변경도 없다.
- `git ls-files -u`는 비어 있고 충돌 표시 검사와 `git diff --cached --check`를 통과했다.
- 동일 helper로 `:financial-service:test :financial-service:bootJar`를 호출해
  **BUILD SUCCESSFUL in 9s / 7 task UP-TO-DATE**를 확인했다. 새 테스트 실행이 아니다.
- 프런트 의존성 설치/테스트 및 원격 GitLab CI는 이 단계에서 실행하지 않았다.

충돌 해결 단계에서는 이 검증 기록을 포함해 로컬 index에 준비하고 커밋·푸시하지 않았다.
이후 사용자가 커밋·푸시를 승인했다. 발행 전 fetch에서 작업 원격 `01cc5a8`과 Develop
`be7976a`가 그대로임을 확인했으며 두 부모를 보존하는 병합 커밋으로 발행한다.
원격 MR 병합·배포는 하지 않는다. 원격 CI 최종 결과는 별도로 확인해야 한다.
#258 worktree는 수정하지 않았다.
