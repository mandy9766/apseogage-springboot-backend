# BE-020 최초 분석·부분 기본 예상 공개 연결 검증

## 범위와 기준

- 사용자 승인: 수동 최초 분석 Job 영속화, 공개 Twin/부분 기본 예상 조회, 기존 화면 연결 후 기존 #259 MR에 커밋·푸시.
- 작업 브랜치: `feature/be-baseline-forecast-S15P21A308-259`, 기존 MR !148 → Develop.
- 시작 HEAD: `7289897847a55426da411c985e63031b09ec81af`; 시작 시 원격 Develop `f47735fd19d2419e7db492bb195353090820ba23` 포함.
- [설계](../specs/2026-09-16-twin-public-partial-be020.md), [공개 계약](../api-spec/twin-public-partial.md), [내부 계약](../api-spec/internal/twin-public.md).
- 고정 아키텍처, Develop V1~V16, 자동 Twin 갱신/자동 재평가 기본 비활성은 보존한다. MR 병합·배포는 범위 밖이다.

## 검증 기록 원칙

아래는 실제 실행 결과다. 후속 보완이 있는 영역은 그 영역의 마지막 전체 결과를 사용한다.
앞선 내부 통합 검증 3,233건과 이번 실행 건수를 합산하지 않는다. 테스트용 서버/자료는 공용 환경 실사용 자료가 아니다.

| 검증 영역 | 현재 증거 |
|---|---|
| 시작 기준 | BaselineAssemblerTest 새 test task 통과; 전체 검증 아님 |
| Financial | 접수/복구/동결 조회 RED→GREEN. 전체 최초 실행 1,682건 중 구형 테이블 수 기대값 1건 실패; 37개로 수정. 당월 자료 부족 리뷰 수정 후 집중 72건 통과. 19:50:50 KST 전체 261 suites / 1,703건 실패·오류·생략 0, bootJar 통과 |
| Gateway | 공개 접수·권한·동결 조회·Job 분기·짧은 재시도 응답·중첩 null·조건부 include·OpenAPI 검증. 리뷰 I1~I3 및 schema 충돌 수정 후 20:26:54 KST 전체 44 suites / 400건 실패·오류·생략 0, bootJar 통과 |
| Frontend | 최종 상세 경계 수정 후 23:52:50 KST 시작 전체 57 files / 679건 통과(124.07초), tsc·Vite build 통과, lint 오류 0·기존 경고 2 |
| 통합 빌드·회귀 | 19:50 KST 3개 모듈 3,695건/세 bootJar 통과 후 Gateway만 수정·400건 재실행. 모듈별 최신 결과 Financial 1,703 + Gateway 400 + Simulation 1,598 = 3,701건, 실패·오류·생략 0 |
| 독립 코드 리뷰 | Financial·부채 통합·Gateway 및 수정 2회·Frontend 단계별 Spec/품질 검토 승인. 전체 브랜치 리뷰의 Important I1을 한 번 보완하고 범위 재검토 ADDRESSED, 새 Critical/Important 없음 |

### Financial 단계 회귀

실제 HTTP·PostgreSQL로 중복/동시 접수, 다른 본문 충돌, 진행 중 중복, 후보 미확인,
Job/Outbox 롤백, worker 완료 기록 장애와 동일 버전 복구, owner fencing, 재시도,
당시 feature V15→V16(Develop 부채 통합 후 현재 V17→V18) 데이터/이전 체크섬 보존,
구버전 동결 조회와 12개월 null을 검증했다.
최초 전체 실행의 유일한 실패는 기존 `RecurringPatternStorageMigrationTest` 테이블 수 36 고정이었다.
운영 코드 완화 없이 당시 새 V16(현재 V18)을 포함한 37로 기대값/설명을 수정했다.

독립 리뷰에서 과거 월에만 거래가 있어도 당월 금액이 0으로 표시되는 I1을 발견했다.
전월 관측 유입 3,000원·당월 자료 없음 fixture의 HTTP 검사를 먼저 실패시킨 뒤,
동결된 당월 ActualMonth 근거로 baseline/diagnostic/월별 자료의 null 판정을 통일했다.
수정 후 `*TwinBuild*` 22건 + 관련 migration 50건, 총 72건이 통과했고 root가 결과 XML도 대조했다.
금액/버전/과거 JSON을 소급 수정하지 않는다.

기록한 Minor M1: 복구 dispatch는 20건 제한이나 소진된 expired Job의 종료 정리 UPDATE는 일괄이다.
대규모 지연 작업이 쌓이면 정리 트랜잭션이 길어질 수 있다. 최종 리뷰에서 현재 수동 실행 범위의
비차단 P3 후속 작업으로 분류했다. Financial 응답 조립의 압축된 코드 가독성 M2도 비차단 후속이다.

### Gateway 경계 검증

실제 MVC와 로컬 stub HTTP를 사용해 인증 문맥, 매장 권한, UUID/reason/version/include 입력,
Location/ETag, IMPORT 부재일 때만 Twin Job 조회, 원본 매장 확인 후 재시도를 검증했다.
Financial의 짧은 재시도 접수 응답은 전체 Job 상태와 다른 decoder로 읽는다.
중첩 미확인 금액은 null로 보존하며 분수 원 금액·잘못된 월 축·정의되지 않은 일별 배열은 거절한다.
미요청 daily/monthly 구간은 생략하고 요청한 미계산 daily는 명시적 null로 응답한다.
오류는 공개 allowlist·안전한 문구만 전달한다. 공개 OpenAPI의 IMPORT/TWIN_BUILD Job은 oneOf다.

단계 최종 전체 실행은 `:gateway-api:test` **1분 5초 / 394건 통과**다.
이는 배포된 Financial worker→Gateway→브라우저 전체 E2E가 아니다. 같은 소스의 최종 서버 통합
재실행을 별도로 기록하며 중복 합산하지 않는다. OpenAPI는 `backend/gateway-api/build/openapi.json`에 생성했다.

### 서버 전체 실행 — 19:50 KST

```text
./gradlew.bat :financial-service:test :gateway-api:test :simulation-service:test :financial-service:bootJar :gateway-api:bootJar :simulation-service:bootJar --rerun-tasks --offline --no-daemon --max-workers=2 --console=plain -I C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be259-baseline.init.gradle

BUILD SUCCESSFUL in 7m 29s / exit 0 / 20 actionable tasks: 20 executed
Financial 261 suites / 1,703 tests (XML 19:50:50)
Gateway 44 suites / 394 tests (XML 19:44:49)
Simulation 275 suites / 1,598 tests (XML 19:50:03)
합계 3,695건, failures/errors/skipped 모두 0
```

Java 21과 기존 Gradle 캐시를 사용했다. 첫 sandbox 실행은 wrapper cache lock 접근 거부로
테스트 시작 전 종료됐으며 승인된 권한으로 같은 명령을 다시 실행했다. init script는 출력 경로만
ASCII 임시 경로로 옮긴다. Docker/PostgreSQL·Redis Testcontainers 테스트가 포함된다.
deprecated API, 기존 unchecked 연산, JVM class sharing/Byte Buddy dynamic-agent 경고는 있었으며
경고가 없는 실행으로 표시하지 않는다. 운영 코드·테스트 검증을 완화해 숨기지 않았다.

이 실행은 Gateway 리뷰 I1~I3 보완 전 소스다. 상태값 누락의 500 처리, 인식되는 중첩 필드의
내부 식별자, 예측 검증 fold 금액의 정수 검증은 이후 Gateway 재현/수정/재검증 기록으로 보충한다.
Financial·Simulation의 운영 소스는 이 전체 실행 이후 변경하지 않는 범위로 검증을 유지한다.

### Gateway 리뷰 수정 — 19:55 KST

I1~I3용 6개 테스트를 추가한 실행은 기존 17건은 통과하고 신규 6건만 실패했다.
누락/null 상태는 500 대신 503으로 처리하고, 내부 가정 식별자가 인식되는 필드로 들어와도
반환하지 않도록 같은 응답의 `component_N` 참조·공개 반복 패턴 ID·미보유 예정 ID를 검사했다.
비어 있지 않은 예측 검증 fold의 실제/예상 매출도 존재·null 여부·정수 원 범위를 확인한다.
정상 Financial producer 형식은 유지하며 다른 계약으로 변환하거나 소급 재생성하지 않는다.

집중 검증 41건 후 `:gateway-api:test :gateway-api:bootJar`를 실행해
**1분 2초 / 44 suites / 400건 실패·오류·생략 0**을 확인했다. 6 task 중 3개 실행, 3개는
변경 없는 compile/resource 재사용이며 test XML은 19:55:07 KST의 새 결과다.
Financial 1,703건과 Simulation 1,598건의 동일 소스 전체 검증은 그대로 유효하다.
합계 **3,701건**은 모듈별 마지막 전체 결과만 사용하며 앞선 Gateway 실행을 중복 가산하지 않는다.

### 생성 OpenAPI와 기존 업로드 계약 대조

프런트 타입을 실제 OpenAPI로 생성하면서 서로 다른 `ResultRef` 클래스의 schema 이름 충돌을 발견했다.
기존 `ImportJobResponse.resultRef`가 Twin의 `{type,twinVersion}`으로 덮여 기존 업로드의 `id` 접근이
타입 검사에서 실패했다. OpenAPI 회귀 검사를 먼저 실패시킨 뒤 Twin에만 `TwinResultRef`·`TwinJobError`
이름을 부여했다. Import의 `{type,id}`와 필수 필드는 유지한다. 집중 OpenAPI 검사는 통과했고,
같은 `:gateway-api:test :gateway-api:bootJar` 명령으로 **2분 2초 / 44 suites / 400건, 실패·오류·생략 0**을
다시 확인했다(XML 20:26:54 KST). 실제 JSON은 253,954 bytes이며 nullable union을 유지한다.
이 결과가 최종 Gateway 전체 결과이고 서버 합계 3,701건은 변하지 않는다. 이 JSON으로 생성한
프런트 타입 검사 결과는 프런트 검증에서 별도로 기록한다.

### 프런트 전체 검증 — 최종 상세 경계 보완 전

실제 Gateway OpenAPI에서 `schema.d.ts`를 다시 생성했다. 새 이름의 Twin schema와 기존 Import
`resultRef.id`가 함께 보존되며 수동 DTO/any 우회는 없다. 명령은 `frontend`에서 준비된 Node 24로 실행했다.

```text
node node_modules/openapi-typescript/bin/cli.js ../backend/gateway-api/build/openapi.json -o src/shared/api/schema.d.ts
node node_modules/vitest/vitest.mjs run --maxWorkers=2
node node_modules/typescript/bin/tsc -b
node node_modules/oxlint/bin/oxlint
node node_modules/vite/bin/vite.js build

OpenAPI 생성 exit 0 / 512.3ms
Vitest 57 files / 673 passed / exit 0 / 161.22s (20:48:41 KST 시작)
TypeScript exit 0
Lint exit 0 / 0 errors / 기존 2 warnings
Vite exit 0 / 320 modules / 3.06s
```

전체 수치는 집중 실행을 합산하지 않는다. root는 Vitest 결과 캐시의 57개 파일 모두 `failed=false`,
생성 빌드 파일 시각/크기와 리뷰 대상 소스 snapshot을 대조했다. 집중 Twin HTTP·실제 주소 경계
35건과 기존 Job 56건을 포함한다. 422 후보 확인, 409 진행 작업 복원, 로컬 과거 Job 대신 서버 최신
작업 복원, 실패와 조회 timeout 구분, 사업장 전환의 늦은 응답, 로그인/404/503의 데모 대체 금지,
정확한 완료 버전 선택을 검증했다. 저장소가 막힌 완료 응답이 최신 버전으로 바뀌는 회귀도 먼저
실패시킨 뒤 사용자별 메모리 식별자 fallback으로 보완했다. 금융 응답이나 토큰을 저장하지 않는다.

기존 디자인 전용 테스트는 격리된 readiness fixture로 입력/키보드/초안/undo·redo 검증을 보존한다.
새 Twin suite는 이 fixture나 hook/client mock을 사용하지 않고 공유 HTTP의 fetch 경계에서 응답하며
실제 `PrototypeV7App` 주소를 검증한다. 운영용 우회 경로나 테스트 전용 preview prop은 추가하지 않았다.

경고/한계: 기존 SocialCallbackScreen exhaustive-deps, AlertCards set-state-in-effect 경고 2개,
jsdom `Window.scrollTo()` 미구현 안내, Vite 500kB 초과 bundle 및 plugin timing 안내가 있다.
오류·실패는 없지만 경고 없는 출력으로 표현하지 않는다. 빌드 JS는 973.54kB(gzip 274.62kB)이며
이번 범위에서 번들 분할·의존성 업그레이드를 추가하지 않았다.

## 기능 완료와 데이터 완전성의 경계

### 최종 리뷰 I1 — 실제 진단에서 예시 거래 상세로 넘어가는 경로

전체 리뷰는 새 실제 `#first-flow`의 상세 버튼과 `#month-detail` 직접 주소가 기존 정적
`MonthDetail`로 이어지는 문제 1건을 발견했다. root도 미로그인 브라우저에서 버튼을 눌러
고정 합계 15,300,000 / 8,330,000 / 6,970,000원과 19건 예시가 안내 없이 노출되는 것을 재현했다.
기존 Task3 브리프/보고서의 “실제 월별 거래 상세 연결 유지”라는 표현은 사실과 달라 정정한다.
실제 진단의 상세 버튼·직접 주소를 미연결 안내로 보호하고 원래 구획을 유지하도록 보완했다.
현재 거래와 과거 동결 자료를 섞는 API를 임의로 추가하지 않으며, 상세 adapter는 후속 의존성이다.

`node node_modules/vitest/vitest.mjs run src/features/twin/twin.test.tsx -t 'I1 live monthly detail boundary' --maxWorkers=2`:
23:46:41 KST 수정 전 6건 실패(16.71초) → 23:50:33 수정 후 6건 통과(5.05초).
부분 성공·조회 실패·미로그인 각각의 상세 버튼/직접 주소를 검증한다. 같은 suite와
`src/app/prototype/PrototypeV7App.test.tsx`를 함께 실행해 23:51:09 **2 files / 83건 통과**(7.44초)를 확인했다.
그 뒤 타입 검사가 새 테스트의 지원하지 않는 `getByRole` 옵션 `exact`를 발견했다.
해당 옵션만 제거했고 첫 전체 테스트 시도는 중단해 통과 건수로 세지 않았다.
수정한 테스트 소스의 tsc는 4.37초/exit 0, Vite build는 320 modules/18.24초 성공,
lint는 오류 0·기존 경고 2다. 빌드 JS는 974.03kB(gzip 274.75kB)로 큰 번들 경고는 유지한다.

root 브라우저 재검증: `#month-detail` 새로고침 시 4개 지표가 자료 부족이고 예시 합계·거래·수정
버튼은 없다. 원래 제목·탭·열 제목·돌아가기 배치는 유지한다. 돌아가기 후 `#first-flow`의
상세 버튼이 비활성이고 미연결 사유가 보인다. 독립 범위 재검토는 I1을 ADDRESSED로 판정했고,
6개 수정 파일과 호출부에서 새 결함을 발견하지 않았다. 남은 Critical/Important는 없다.

최종 `node node_modules/vitest/vitest.mjs run --maxWorkers=2`는 **23:52:50 KST 시작 / 124.07초 /
57 files / 679 tests 모두 통과 / exit 0**다. 이 실행 시작 이후 소스·테스트 변경은 없다.
이것이 최종 프런트 전체 결과이며 앞선 673건·집중 83건과 합산하지 않는다. 기존 jsdom scrollTo
안내는 남았다. root는 23:54:54 결과 캐시의 57개 파일 `failed=false`, 새 빌드 파일 시각·크기를
독립 대조하고 tsc도 다시 실행해 exit 0을 확인했다. 인증된 전체 서비스 E2E를 대신하지 않는다.

### 로컬 브라우저 시각·이동 확인

Vite `127.0.0.1:5187`에서 로그인하지 않은 상태로 실제 연결 화면을 확인했다.
`#twin`의 3열 월평균·하단 2열 구성, `내 가게 진단 보기 → #first` 이동,
진단의 기존 메뉴·탭·4열 관측 지표·월별 유입·알림 구획을 확인했다.
`#first-flow`는 미제공 현금/가용 현금/30일 그래프를 예시 금액으로 채우지 않는다.
`#sim-pick` 직접 진입은 계산 준비 안내와 비활성 버튼이고, 히스토리 메뉴는 계속 접근 가능하다.
기존 히스토리의 미로그인 예시는 명시적으로 샘플 표시되며 실데이터 조회 성공으로 보지 않는다.
`#sync`는 로그인 전에도 6단계 구획을 보존하고 자동 접수·가짜 진행률을 만들지 않는다.

화면의 인증된 실제 서버 응답까지 실행한 E2E는 아니다. 로컬 인증 서버·전체 서비스는 실행하지
않았고, 사용자 자격 증명이나 실금융 자료를 입력하지 않았다. 인증/자료 부족/실패/범위 전환은
별도 프런트 HTTP 테스트 증거로 구분한다. 픽셀 단위 자동 비교 또는 모바일 실기기 검증은 미실행이다.

### Develop 부채 기능 통합

추가 사용자 승인으로 보존 커밋 `d5543827` 이후 Develop `f31c61ad` 통합을 진행했다.
Develop의 Financial V15(대출 멱등 키)·V16(부채 구성 동결)은 변경하지 않고,
BE-020의 미병합 기본 예상과 수동 Job 파일을 각각 V17·V18로 이동한다.
부채 Snapshot과 기본 예상은 같은 Twin 버전에 보관하고 과거 조회에서 현재 원본을 보충하지 않는다.

통합 집중 검증은 `*Twin*`, `*Debt*`, `*MigrationTest`와 Financial bootJar다.
2026-09-16 19:08:53 KST 결과 XML **33 suites / 231건, 실패·오류·생략 0**을 대조했다.
부채와 기본 예상이 한 버전에 고정되고, 원본 부채 변경 후에도 멱등 재처리/과거 조회가
같은 값을 반환하며, 부채가 있어도 미확인 현금 예상이 INCOMPLETE인 회귀를 포함한다.
첫 실행의 부채 테스트 11건 실패는 baseline FK 정리 누락이었다. 테스트 삭제 순서만 수정했고
본 검증 조건과 운영 코드의 FK를 완화하지 않았다. 이 집중 결과를 전체 모듈 검증으로 보고하지 않는다.

종전 작업 브랜치 V15·V16을 이미 적용한 DB는 업데이트 전에 적용 이력·데이터를 따로 대조해야 한다.
테스트용 새 DB의 통과가 그런 DB의 업그레이드 성공을 입증하지 않는다. 이 작업에서는
`repair`, 이력 삭제, 운영 DB 변경, 볼륨 초기화를 실행하지 않는다.

Develop의 자동 refresh 입력 지문은 아직 부채만의 변경을 감지하지 않는다. 명시적 수동 생성은
현재 부채를 캡처하지만 자동 갱신은 본래 승인대로 비활성이다. 이 통합으로 자동 갱신 완성을 주장하지 않는다.

`TWIN_BUILD=SUCCEEDED`는 Snapshot·기본 예상 저장 완료이며 전체 비용/현금흐름 예측 준비 완료가 아니다.
계약상 공개 부분 결과는 `availability=INCOMPLETE`, `simulationReady=false`이고 미확인 값은 null이다.
매출 전망을 입금/순현금/가용 현금으로 바꾸거나 기본 예상을 ACTIVE 계획으로 표시하지 않는다.

현재 입력의 비용·대출/세금·지급 일정·전체 원천 커버리지와 동일 버전 Simulation/Auth 완전 결과는 별도 선행 작업이다.
자동 Twin 갱신과 자동 재평가는 본 변경으로 활성화하지 않는다. 공개 화면 코드가 연결되어도 배포·공용 환경 E2E는 별도 검증이다.

## 설계 판단

- 수동 분석 Job은 Financial 전용 `twin_build_job`에 둔다. source 필수인 기존 sync_job 의미를 완화하지 않는다. 공용 Job 조회에는 저장소 분기가 하나 늘어난다.
- 새 baseDate는 요청일 KST 오늘만 받는다. 실제 기준 시각은 최초 성공 캡처의 asOf다. 임의 과거 날짜 재현은 지원하지 않는다.
- 이미 승인한 설계를 코드/문서로 구체화하며, 이 기록은 팀 전체 API READY 승인이나 #259 전체 Done 선언이 아니다.
- 실제 거래 상세는 연결 전 비활성/조회 준비 안내로 둔다. 종전 “실제 상세 연결” 기록을 정정하며,
  그 대가로 월별 거래 목록은 별도 계약·adapter가 마련될 때까지 제공하지 않는다.

## 발행 확인

2026-09-16 23:59 KST 구현 커밋 `567b434d7bb14ffb04ff78f4644199c8a279e6bd`
(`[S15P21A308-259] feat: 최초 분석과 부분 기본 예상 화면 연결`)를 기존 작업 브랜치에 푸시했다.
푸시 직전 fetch의 Develop은 `f31c61ad`, 작업 원격은 `72898978`로 바뀌지 않았으며,
푸시 후 `ls-remote`의 작업 브랜치 SHA가 로컬 구현 커밋과 같았다. 기존 MR !148에 반영됐다.
이 발행 확인 기록은 후속 문서 커밋으로 함께 전달한다. 원격 MR 제목·본문·Jira 상태·배포는
변경하지 않았고 MR을 병합하지 않았다. 최종 문서 커밋의 원격 SHA는 채팅 인계에서 별도로 확인한다.

커밋은 검토한 39개 경로만 stage했으며 불필요한 로컬 설정/빌드 결과는 제외했다.
이전 보존/통합 커밋의 hook 도구 탐색 경고는 최종 커밋에서 프로세스 전용 Git sh PATH로 해소했다.
저장소 hook·시스템 PATH는 수정하지 않았고, 최종 커밋은 hook 도구 오류 없이 성공했다.

발행 전 보조 검사: 변경 문서 24개에서 상대 링크 455개/누락 0, 작업 파일 112개에서
개인키·주요 토큰 패턴 일치 파일 0, `git diff --check` 통과. 패턴 검사는 모든 비밀정보의 부재를
증명하는 검사가 아니므로 공개 DTO/테스트 fixture도 리뷰했다. Develop V1~V16과 고정 아키텍처는
차이가 없다. 요구사항·API·Event·ERD/schema ownership·환경 예시·Spec·화면 기준·현재 상태를
같은 작업에서 정리했다. 고정 아키텍처와 과거 병합 Spec은 변경하지 않았고, 유지 중인 Excel 대응본은 확인되지 않았다.
