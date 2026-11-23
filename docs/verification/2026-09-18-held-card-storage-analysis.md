# 보유 카드 저장·분석 연결 로컬 검증 — 2026-09-18

상태: **관련 로컬/DB 검증·실제 격리 HTTP E2E·로컬 브라우저 카드/Twin 확인 통과**.
JUnit 최종 종료와 Gateway OpenAPI 생성까지 성공했다. 실제 생성 타입에 맞춘 보정 후 컨트롤러가 FE 144건·타입 검사·빌드까지 다시 통과시켰으며 공유 배포는 하지 않았다.
사용자가 승인한 이번 구현 범위이며 팀 전체의 API READY 승인이 아니다. HTTP REVIEW 유지.
커밋·푸시·배포·공유 DB 적용·신규 외부 제공자 쓰기는 수행하지 않았다.

## 최종 리뷰 P2 프런트 보정 — 2026-09-18

SYNC 접수(POST)는 `jobId/requestId/type/status/acceptedAt`만 담고, 상태 조회(GET)는
`partial/processedCount/sources`를 포함하는 별도 공개 DTO다. 카드 연결 화면은 접수 재생이 이미
`SUCCEEDED`여도 항상 GET을 읽는다. `SUCCEEDED + partial=true`이면 0건과 일부 수집 건수를
구분해 카드 단계에 남기고, 실패도 완료로 처리하지 않는다. 종료된 부분/실패 Job은 사용자가 기존
CTA로 명시적으로 다시 수집할 때만 새 SYNC 키를 발급한다. 미완료/조회 불확실성은 기존 접수 키를
유지해 같은 Job을 재조회하며 자동 추가 Job을 만들지 않는다. 연결 receipt와 사업장·인증 사용자·토큰
epoch 보호는 유지했다. 정상 0건 완료는 부분 수집으로 오인하지 않는다.

프런트 일곱 파일 Vitest 재실행은 최종 143/143 통과, `tsc -b`, Vite build, 변경 파일 oxlint,
`git -c core.safecrlf=false diff --check`는 exit 0이었다. 신규 회귀는 partial 0/2건,
종료 접수 재생의 GET 강제, 실패 후 명시적 재시도, 진행 중 타임아웃 후 같은 접수 키 재조회와
기존 stale-context/연결 receipt를 포함한다. 추가 wire-nullability 회귀는 진행 중 상태의
`completedAt` 누락과 정상 완료 source의 `errorCode` 누락을 실제 공개 투영대로 검사한다.
이 두 nullable 필드만 선택적으로 해석하고 `partial`/수집 건수는 필수로 유지한다.
일부 Vitest 실행에서 React `act(...)` 경고가 관측됐으나 원인은 확인되지 않았다.
Vite의 500 kB 초과 chunk 경고도 관측됐다. 정확한 명령·RED/GREEN은
`.superpowers/sdd/2026-09-18-held-card-storage-analysis-plan/final-fix-report.md`에 기록했다.
이 프런트 보정은 PostgreSQL/Flyway V28/V29, MinIO/공개 HTTP E2E, OpenAPI 생성,
실제 브라우저와 공유 환경 배포 인수를 대신하지 않는다. Docker 복구 이후 실제 실행은 아래 후속 절에 별도로 기록한다.

## 구현과 실제 실행의 경계

Task1은 HELD_CARD 후보/연결/재연결·동기화·마스킹 영속 이력·안전한 공개 응답을 구현했다.
Task2는 일반 파일 Import의 USER_FILE/TEST_FIXTURE 출처와 버전/manifestHash, 동결 Twin 근거,
명시적 카드 지급 가정 및 저장 Simulation 결과 출처를 구현했다. Task3는 기존 연결/내 정보/
Import/Twin 화면에서 이를 연결했다. 주 메뉴·고정 아키텍처는 바꾸지 않았다.

Task4의 `BaselineE2eTest`는 기존 mock/core/recovery/seed 모드를 보존한 별도
`-PheldCardE2e=true` 모드다. 아래는 **인수 시나리오 정의**이며 실제 통과 범위는 후속 실행 결과와 구분한다.

1. 자체 PostgreSQL/Redis/Kafka, 비공개 MinIO 버킷, 합성 SSAFY 루프백 서버와 서비스 jar를 띄운다.
   Financial의 api,batch를 같은 프로세스에서 실행해 제공자/스토리지를 공유한다. 네트워크·키는
   합성 로컬 설정만 전달하고 상속된 제공자·스토리지 자격증명을 제거한다.
2. 공개 회원가입/로그인/사업장/매장 생성을 수행한다. 외부 본인 확인용 CI와 비밀 없는 제공자
   사업장 식별만 격리 DB fixture다. 계좌·카드·Import·Twin·결과를 직접 SQL로 넣지 않는다.
3. 공개 bank-accounts → 소유 확인 시작/확인 → BANK_ACCOUNT/REAL 연결 → INITIAL 수집으로
   VERIFIED 잔액 1,000,000원을 준비한다. 1원 인증은 합성 루프백 응답이며 실제 입금을 호출하지 않는다.
   과거 거래는 빈 응답이다. 요청한 36개월을 확보한 이력으로 표시하지 않는다.
4. HELD_CARD 연결/수집 후 12,000원·18,000원과 미발행 청구 빈 목록을 저장 API로 재조회한다.
   재수집 중복 방지, UNKNOWN 카드 coverage, 카드 승인 후 은행 잔액/현금 이벤트 불변을 검증한다.
5. 실제 POS 생성 도구의 표준 CSV를 multipart IMP-01로 업로드하고 MinIO 원본을 정상 Import한다.
   출처는 TEST_FIXTURE, `held-card-e2e-v1`, 생성 manifest의 SHA-256이다. 생성기는 이전 완전한
   12개월과 당월 경과 일자만 포함하며 실제 매출로 주장하지 않는다.
6. 공개 Twin 생성과 가정 승인을 수행한다. 합성 테스트는 비용 없음, 현금 수입 조건, 현금 범위/
   대사 확인을 명시하고, 카드 2건은 다음 달 15일의 ADDITIONAL_OBLIGATION으로 명시한다.
   자동 카드 지출 합산이나 준비도 강제 수정은 없다. 카드 비용 대체 규칙 자체는 Task2 단위 검증 대상이다.
7. 실제 Simulation Worker 결과 12개월과 다음 달 현금 지급 합계 30,000원을 검사한다.
   과거 cashCoverage는 INCOMPLETE를 유지한다. 공개 결과와 저장된 `result_json`의 같은 Twin 버전,
   testDataBased, 데이터셋 버전/해시를 모두 확인한다. 이후 제공자 합성 승인 금액을 변경하여
   정상 재수집해도 과거 결과/동결 근거/출처가 그대로인지 재조회한다.
8. 카드 관련 저장 행·공개 응답·서비스 로그에서 원문 카드번호/CVC/userKey 유출을 검사한다.

REAL은 여기서 실제 어댑터의 전송 경로다. 합성 루프백 응답을 교육용 금융망 실호출 또는
실제 금융기관 자료로 주장하지 않는다. 현재 도메인이 반환하는 EDUCATIONAL_PROVIDER 출처와
TEST_FIXTURE가 함께 표시되며, 이 로컬 하네스의 제공자 응답은 테스트 더블임을 별도로 기록한다.

## 이번에 실제 실행한 검증

- TDD RED: 루프백 fixture가 아직 요청을 제공하지 않을 때 실제 카드/은행 어댑터 테스트 2건 실패.
  은행 구현 후 카드 wire 상태가 정규화 값으로 잘못 작성된 1건 실패를 확인하고, 실제 제공자 계약인
  `승인`/`미결제`로 수정했다. 최종 두 테스트 모두 통과했다.
- 최종 Financial 로컬 7건: 카드/은행 실제 어댑터 2, Node 생성 CSV→실제 StandardPosFileParser 1,
  기존 실제 AWS SDK/S3ImportObjectStorage 로컬 HTTP 계약 4. 실패/오류/skip 0.
  파서는 766행/오류 0/순매출 합계 138,622,550원을 확인했다. 통합 하네스도 이 실행에서 컴파일했다.
- Node `provision.test.mjs`+`pos-fixture.test.mjs` 17건, 실패/skip 0. 외부 금융망 호출 없음.
- Gateway·Simulation test compile은 초기 실행에서 UP-TO-DATE. 초기 하네스 변경은 test 코드뿐이었으며,
  이후 정상 은행 경로에서 발견한 production 보정은 아래 런타임 절에 별도로 기록한다.
- 초기 컨트롤러 별도 재검증: FE 관련 7파일 134건(23.63초)·tsc-b 성공; 이후 최종143건은 위 절을 따른다.
  Task3 빌드/변경 파일 lint도 성공했다.
  Financial/Gateway/Simulation 관련 non-DB 380건과 bootJar 4개(17초)도 컨트롤러의 별도 실행 기록이다.
  겹치는 회귀/후속 실행 수를 합산해 전체 검증 수로 부풀리지 않는다.
- `git -c core.safecrlf=false diff --check` 성공. 기존 deprecation 및 LF/CRLF 안내는 남아 있다.

실행 위치는 저장소 루트의 ASCII junction
`C:/Users/SSAFY/AppData/Local/Temp/codex-finance-tests-20260918-a30f`이다.

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
& 'C:/Users/SSAFY/.gradle/wrapper/dists/gradle-8.14.4-bin/92wwslzcyst3phie3o264zltu/gradle-8.14.4/bin/gradle.bat' :financial-service:test --tests '*HeldCardLocalProviderContractTest' --tests '*GeneratedPosFixtureContractTest' --tests '*S3ImportObjectStorageTest' -PposGeneratorContract=true -g C:/Users/SSAFY/.gradle --offline --no-daemon
node --test scripts/test-finance/provision.test.mjs scripts/test-finance/pos-fixture.test.mjs
```

`posGeneratorContract`는 Node가 있는 로컬 환경에서만 명시적으로 켜는 계약 검사다. 일반 Backend
테스트에 Node 설치 의존성을 추가하지 않는다. 카드/은행 계약 2건은 일반 non-Docker 테스트다.

## 남은 인수와 실행 절차

초기 검증 당시 Docker Desktop은 Windows run 디렉터리 reparse/socket 문제로 기동에 실패했다.
이 상태에서 DB 테스트를 skip 처리하거나 정상 E2E로 대체해 통과했다고 보고하지 않았다.
이후 사용자 승인 복구 결과와 실제 실행 범위는 아래에 기록한다. 재현할 때 다음 항목을 순차 실행한다.

```powershell
# 재현 명령. 실제 실행 결과와 아직 남은 항목은 아래 런타임 절을 따른다.
gradle :financial-service:baselineE2e -PheldCardE2e=true --offline --no-daemon
gradle :financial-service:test --tests '*HeldCardConnectionTest' --tests '*FlywayMigrationTest' --tests '*RecurringPatternStorageMigrationTest' --tests '*PosFileImportTransactionTest' --tests '*TwinBaselineIntegrationTest' --tests '*ApprovedBaselineStorageTest' --offline --no-daemon
gradle :gateway-api:test --tests '*OpenApiSpecTest' --offline --no-daemon
# frontend 디렉터리에서 생성된 backend/gateway-api/build/openapi.json을 사용한다.
npm run api:types:file
```

이후 관련 datasource/sync 회귀 및 서비스별 확대 검증을 한 번에 하나씩 실행하고,
생성 타입에 맞춰 프런트 관련 테스트·타입·빌드·린트를 다시 확인한다. 생성 schema.d.ts를 손으로
수정하지 않는다. 하네스 output은 `backend/financial-service/build/baseline-e2e`이며 합성 POS 파일과
서비스 로그만 남긴다. 외부 원본 계정, 기존 mock 사업장 및 제공자 준비 journal은 건드리지 않는다.

실제 청구서 발행/결제·은행 출금 대사, 공유 환경 배포, 배포 후 공개 브라우저 흐름은 별도 인수다.
과거 [교육용 제공자 준비](2026-09-18-test-finance-provider.md)의 실호출 성공은 이번 카드 저장/
Import/Twin/Simulation 기능의 배포 완료 근거가 아니다. 독립 전체 변경 리뷰와 아래 수정분 재리뷰는 완료했지만 실행 인수는 남아 있다.

## 최종 컨트롤러 확인

전체 변경 리뷰에서 발견한 부분 SYNC 성공 오표시와 후속 nullable 필드 생략 계약 오류를
회귀 테스트로 보완했다. 최종 범위 재리뷰에서 중요 코드 지적은 남지 않았다. 부분 수집은
건수를 안내하고 멈추며, 이미 종료된 접수 재생도 상세 상태를 GET한다. 명시적 실패 재시도는
새 수집 요청 키를 사용하고 결과가 불확실한 요청은 기존 키를 유지한다.

최종 수정 후 컨트롤러가 관련 7개 파일의 Vitest **143건/실패 0건(24.89초)**,
`tsc -b`, Vite build, `git diff --check`를 다시 확인했다. 이 Vitest 실행에서는 React act
경고가 관측되지 않았지만 앞선 실행에서 보고된 경고의 원인은 확정하지 않았다. Vite의
기존 500 kB 번들 경고는 남아 있다. 관련 백엔드 380건과 로컬 계약 7건은 위 별도 실행 기록이며
최종 프런트 실행으로 재검증한 DB/HTTP 결과가 아니다.

경미한 후속 항목은 수집기 예외의 안전한 분류/진단 개선, 서로 다른 카드 근거의 동일 비용 월
대체 및 취소 근거 직접 회귀 테스트, POS 도구의 0~99년 Date.UTC 처리다. 현재 연도 시나리오에서
추가로 확인된 계산 결함으로 보고한 항목은 아니며, 인수 범위와 함께 계속 추적한다.
원격 Develop을 다시 조회한 결과 `f3fdce90`, Financial V27까지였으며 새 V28/V29 번호 충돌은 없었다.
자동 병합·커밋·푸시·배포는 하지 않았다.

### 사용자 승인 후 Docker 복구 시도

2026-09-18 23:30 KST, Docker가 정지했고 `AppData/Local/Docker/run`에 0바이트
reparse 임시 소켓 4개만 있음을 재확인한 뒤, 승인 범위대로 폴더를
`run.backup-held-card-20260918-233034`로 이름 변경했다. 삭제·볼륨·데이터·설정 초기화는 하지 않았다.
재시작은 이 지점을 지나갔지만, 별도 `AppData/Local/docker-secrets-engine/engine.sock`을
`.stale`로 바꾸지 못하는 동일 계열 오류로 23:30:38 KST에 실패했다.
새 폴더에는 0바이트 reparse 소켓 하나만 있음을 목록으로 확인했으며 파일 내용은 읽지 않았다.
새 위치의 변경은 기존 승인 범위 밖이므로 별도 백업·재시작 승인을 요청했다.
Docker 엔진은 사용 가능해지지 않았고 DB/E2E/OpenAPI 실행 인수도 아직 미실행이다.

추가 승인을 받아 Secrets Engine 임시 폴더를 `docker-secrets-engine.backup-held-card-20260918-233411`로
백업했다. 재시작 실패가 다시 남긴 run 소켓은 Docker 공식 `desktop stop --force --timeout 20`으로
종료 후 `run.backup-held-card-20260918-233529`로 분리했다. 두 승인 대상이 동시에 깨끗한 상태에서
재시작한 결과 **23:35 KST `docker info` 서버 버전 29.8.0, 종료 코드 0**을 확인했다.
소켓 폴더는 삭제하지 않았고 컨테이너·볼륨·설정·자격증명 초기화는 하지 않았다. DB/E2E 검증은
이 시점부터 실제 실행을 시작하며, 엔진 기동만으로 통과로 처리하지 않는다.

## 문서 정합성

CURRENT_STATE의 최신 구현 상태와 과거 미완료 기록을 구분했다. Task1~3의 FR-DATA/FR-TWIN,
IMP/HC/TWIN/Internal Simulation, ERD/schema ownership, 프로토타입 예외 변경은 보존했다.
Task4 런타임 결함 보정은 DS-02 구현 지침에 기존 FR-DATA-024의 소유 증거→계좌 활성화 경계를 명시했다.
제품 요구·HTTP 입출력·이벤트·마이그레이션은 바꾸지 않았다.
고정 아키텍처 원본은 그대로다. Jira·공유 문서·배포 환경에 쓰지 않았다.

## Docker 복구 이후 실제 DB/HTTP 실행 — 2026-09-18~19

- 격리 PostgreSQL 관련 13개 클래스 **189건 통과**, 실패/오류/skip 0, Gradle 3분 5초.
  V28/V29 포함 migration, HeldCardConnection 12, Import 26, Twin 15, approved baseline 17,
  datasource/sync/lease 회귀를 실제 Testcontainers로 실행했다. 전체 Backend suite 결과가 아니다.
- 첫 E2E는 31초 실패: Docker Hub의 고정 MinIO release 조회가 404였다. 캐시된 동일 release의
  공식 Quay 경로로 하네스 registry만 수정했으며 버전·운영 의존성은 바꾸지 않았다.
- 두 번째 E2E는 1분 49초 실패: 네 서비스 기동·공개 계좌 소유 확인/연결/INITIAL 수집은 성공했지만,
  수집 계좌가 UNVERIFIED에 머물러 VERIFIED 잔액 합계가 NULL이었다. 잔액/준비도 직접 seed로 우회하지 않았다.
- 컨트롤러 승인 후 실제 worker 회귀 두 건(신규/기존 계좌)의 RED를 확인했다. 이어 소비된 REAL 소유 증거,
  사업장/provider/source/계좌 fingerprint와 현재 provider binding을 조건으로만 활성화하는 작은 보정을 적용했다.
  proof/source/binding 잠금은 기존 짧은 쓰기 트랜잭션 안에 있고 MOCK/미확인/다른 계좌는 활성화하지 않는다.
  59건 관련 회귀 및 financial bootJar가 1분 45초 통과했다. 독립 리뷰가 수집 가능한 FAILED/CONNECTING 재시도
  상태 누락을 찾아 네 RED를 추가 관측했고, 해당 상태만 포함한 최종 관련 **63건/실패·오류·skip 0**,
  financial bootJar가 1분 54초 통과했다. 후속 독립 재리뷰는 추가 지적 없음이었다.
- 세 번째 E2E는 은행/카드 공개 저장·재조회·중복·현금 불변 검증 후 생성 CSV 파일 부재로 실패했다.
  Windows junction과 Node main-entry 경로 비교 문제였으며, 실제 CLI 파일 출력 회귀 RED 19초를 확인했다.
  하네스에서만 스크립트 realpath를 전달해 해결했고 생성기 자체는 바꾸지 않았다. 최종 로컬 계약은
  generator 2/provider 2/S3 4의 **8건 통과**, 24초였다.
- 네 번째 E2E는 2026-09-19 00:10경 **전체 단언을 통과**하여 유한 브라우저 hold에 진입했다.
  2026-09-19 기준 768행을 실제 multipart→비공개 MinIO→일반 Import로 적재했고 동결 Twin2와 실제 Simulation
  12개월 결과를 확인했다. TEST_FIXTURE 버전/manifestHash 및 EDUCATIONAL_PROVIDER 표시는 저장 결과에서도
  같고 과거 cashCoverage는 INCOMPLETE였다. 이후 카드 정정13000+18000/재수집에도 동결30000 지급 결과는 불변이었다.
  고정 2026-09-18 단위 fixture의 766행과 날짜 차이를 구분한다.
- 컨트롤러의 브라우저 확인 후 hold를 해제했고 E2E는 **10분 17초 BUILD SUCCESSFUL**, XML1건/실패·오류·skip0으로
  종료했다. 소요 시간은 브라우저 hold를 포함한다. 실제 교육용 금융망 호출과 합성 루프백 실행은 별도다.
- 컨트롤러가 별도 프로필의 로컬 headless Chrome에서 실제 로그인→내 정보 카드 상세(정정 후13000+18000,
  UNKNOWN, 현금 아님, 빈 청구)를 확인했다. 같은 세션의 Twin에서 펼친 표12행(2026-09~2027-08),
  테스트 출처, 준비 완료, INCOMPLETE, page error0을 확인하고 최종 스크린샷을 검토했다.
  추가 Dashboard 시도는 networkidle timeout으로 인수하지 않았다. 별도 브라우저 간 로그인 유지 시도는
  테스트 하네스가 회전 cookie를 잃어 실패했으며 제품 버그/성공으로 판정하지 않았다.
- E2E 종료 뒤 `:gateway-api:test --tests '*OpenApiSpecTest'`를 직렬 실행해 **27초 성공, XML1건/실패·오류·skip0**을
  확인했다. 실제 `backend/gateway-api/build/openapi.json`은389,364bytes이며 보유 카드/Import 경로를 포함한다.
  컨트롤러에 정상 프런트 타입 생성 입력으로 전달했고 생성 파일은 손으로 수정하지 않았다.
  마지막 E2E 소유 컨테이너5개가 모두 종료됐음을 읽기 전용 Docker 조회로 확인했다.
  공유 기능 배포·실제 청구/출금 대사는 여전히 미실행이다.

정확한 명령, 이전 실패와 재실행 수, 변경 파일은
`.superpowers/sdd/2026-09-18-held-card-storage-analysis-plan/task-4-report.md`에 기록한다.

## 실제 생성 API 계약 최종 대조 — 2026-09-19

- 실제 OpenAPI를 `openapi-typescript 7.13.0`으로 생성한 뒤 타입 검사에서 카드 처리 방식 초기화의
  `null` 2곳이 선택형 enum 계약과 불일치했다. 선택 해제·재선택 행동 회귀를 먼저 실패시킨 뒤
  `undefined`/JSON 생략으로 맞췄다. 생성 파일을 손으로 수정하거나 계약을 느슨하게 만들지 않았다.
- 생성 diff에서 카드 `Connect`가 기존 계좌 연결 `Connect` 스키마를 덮는 것을 확인했다.
  요청 `$ref`와 속성을 검사하는 실제 OpenAPI 회귀가 1건 실패한 뒤, 신규 카드 요청·응답 8종에만
  고유한 `HeldCard*` 스키마 이름을 지정했다. HTTP JSON 필드나 런타임 연결 동작은 바꾸지 않았다.
- 최종 Gateway 검증은 OpenAPI1·계좌8·카드5 = **14건/실패·오류·skip0**, 40초.
  기존 계좌 `Connect` 속성과 신규 `HeldCardConnectRequest.selectionToken`이 별개로 생성된다.
- 컨트롤러가 최종 OpenAPI로 타입을 재생성하고 `tsc -b`를 통과시켰다.
  관련 FE 7파일 **144건/실패0** 재실행 15.44초, Vite 빌드 1.05초 성공.
  기존 번들 500kB 경고는 남아 있다. 구현자의 변경 파일 oxlint도 통과했다.
- 위 수치는 앞선 검증과 중복되므로 총합으로 제시하지 않는다. 전체 프로젝트 테스트나 공유 배포 성공을 뜻하지 않는다.
- 두 보정의 독립 범위 리뷰는 명세/품질 모두 통과했으며 추가 중요 지적은 없었다.
  컨트롤러가 실제 생성 문서의 계좌/카드 `$ref`와 각 속성, 최종 XML 및 `git diff --check`도 확인했다.

## Develop 병합 후 발행 전 재검증 — 2026-09-19

사용자가 이번 작업의 Jira 번호 생략 예외와 커밋·푸시를 승인했다. Jira 이슈는 생성하지 않았고
가짜 번호를 사용하지 않았다. `feature/be-held-card-storage-analysis`에서 구현을 `73490a69`로
보존한 뒤 최신 확인 Develop `f3fdce90`을 `a7fff663`으로 병합했다. 충돌은 없었으며 양쪽
CURRENT_STATE 기록을 보존했다. 고정 아키텍처와 기존 사용자 작업은 수정하지 않았다.

- JDK21/Gradle8.14.4, `--offline --no-daemon --rerun-tasks`로 관련 회귀와 서비스4개 bootJar를
  재실행했다. **3분25초 성공**, XML 기준 Financial204·Gateway24·Simulation2·Auth20 =
  **250건, 실패/오류/skip0**. V28/V29와 실제 PostgreSQL Testcontainers, 신규 감사 로그의
  DB·오류 마스킹 검증을 포함한다. 전체 Backend suite는 아니다.
- Financial 필터: `*HeldCard*`, `*CardTokensTest`, `*SsafyHeldCardAdapterTest`, `*ImportProvenanceTest`,
  `*BaselineProvenanceTest`, `*FinancialAccountOwnershipPropagationTest`, `*SyncJobWorkerTest`,
  `*FlywayMigrationTest`, `*RecurringPatternStorageMigrationTest`, `*PosFileImportTransactionTest`,
  `*TwinBaselineIntegrationTest`, `*ApprovedBaselineStorageTest`.
- Gateway 필터: `*OpenApiSpecTest`, `*HeldCardGatewayControllerTest`, `*BankAccountGatewayControllerTest`,
  `*DeliveryImportGatewayTest`. Simulation: `*BaselineProvenanceSerializationTest`.
  Auth: `*Audit*Test`, `*ErrorResponseMaskingTest`.
- FE `tsc -b`, 관련7파일 Vitest **144건/실패0 (27.95초)**, Vite build **1.88초 성공**.
  테스트 경로는 connection-flow, mypage-data-sources, held-cards, importfile, twin,
  TwinAssumptionsDialog, assumptions이며 `--maxWorkers=2`로 실행했다. 기존500kB 번들 경고 유지.
- Node provision/pos-fixture **17건 통과**. 새 OpenAPI로 schema.d.ts를 재생성했으며 Git 차이0.
- 범위139파일의 명시적 경로 staging과 비밀키 패턴 확인, `git diff --check`를 수행했다.
  실제 환경 파일·개인키·원본 금융 journal·로컬 하네스·빌드 결과는 커밋하지 않았다.

교육용 제공자 준비와 로컬 합성 제공자 E2E는 구분하며 공유 환경 배포·실제 청구/출금 대사·
원격 CI·MR 승인/병합은 이번 검증 결과에 포함하지 않는다.

병합본의 `:financial-service:baselineE2e -PheldCardE2e=true --offline --no-daemon`도
**1분57초 성공**했다. 공개 계좌 소유 확인·연결·수집→카드 연결/수집/저장 재조회→POS768행 일반
Import→Twin2→Simulation12개월을 다시 통과했다. 카드 정정·재수집 후 동결 결과 불변과
cashCoverage INCOMPLETE 유지도 확인했다. 출력은
`HELD_CARD_LOCAL_E2E_VERIFIED provider=LOOPBACK_SYNTHETIC adapter=REAL importedRows=768 twinVersion=2 months=12 cashCoverage=INCOMPLETE`다.
이번 재실행에는 별도 브라우저 hold/화면 재검증을 추가하지 않았다.
