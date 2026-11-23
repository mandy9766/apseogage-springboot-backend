# S15P21A308-333 / BE-002-3 — 매장 온보딩 검증

## 기준과 범위

- Develop `f47735fd19d2419e7db492bb195353090820ba23`에서 만든
  `feature/be-store-onboarding-S15P21A308-333`의 로컬 변경이다.
- 요구사항 FR-AUTH-004·005·006, FR-TWIN-016, BR-033,
  [승인된 Spec](../specs/2026-09-16-store-onboarding-be002-3.md)을 따른다.
- 사용자는 상속 중인 매장 설정만 사업장 변경을 따르고 Gateway가 실제 Financial 정보를 합성하는 안을 승인했다.
- 기존 Jira 333의 Done 사업장 권한 구현을 재구현하거나 상태를 변경하지 않았다.
- 실제 실행 결과만 아래에 기록한다. 과거 검증 수치는 합산하지 않는다.

## 직접 실행한 테스트

| 범위 | 결과 | 확인한 동작 |
| --- | --- | --- |
| Auth 전체 | 409건, 실패·오류·생략 0 | 신규 매장 HTTP/DB/Redis 24건, V4→V5 보존 1건 포함. 멱등·동시 생성·동시 BIZ 변경·상속/직접 지정·전체 멤버 캐시 삭제 |
| Gateway 전체 | 381건, 실패·오류·생략 0 | 신규 매장 경계 9건 포함. 허용 범위, 내부 ID 비노출, Financial 실패, 재시도, 잘못된 내부 응답 |
| Gateway 명세 후속 | OpenApiSpecTest + StoreGatewayTest 10건 통과 | 기존 operation ID를 유지하도록 신규 operation ID를 고정한 뒤 재검증 |
| Financial 신규 범위 | HTTP/PostgreSQL 30건 + 아키텍처 5건 통과 | 같은 사업장 공용/매장 소스, 실제 연결 상태, 매장 Twin, 요청 문맥, DB 장애의 오류 반환 |
| Financial 전체 | 1,635건, 실패·오류·생략 0 | `--rerun-tasks`로 253 suite 실행. 기존 Twin·데이터 연결 회귀 포함 |
| Frontend 전체 | 57파일·652건 통과 | 2026-09-16 16:51:54 KST 시작, 88.72초. 부분 실패·응답 유실·재진입·PREPARING·계정 전환·목록 페이지·다중 탭 등록 회귀 포함 |
| Frontend 정적 검사·빌드 | `tsc -b`, `oxlint`, `vite build` 종료 코드 0 | 기존 lint 경고 2건과 번들 크기 경고는 남음. 경고가 없는 결과로 보고하지 않음 |

전체 회귀 테스트는 중복 실행을 제외하고 **3,077건**이다. Gateway 명세 후속 10건과
Financial 신규 범위 35건은 각 전체 수에 포함하므로 다시 합산하지 않았다.
Frontend 최종 로그는 `frontend/node_modules/.cache/be333-frontend-full.log`에 보존했다.
테스트 로그에는 React `act` 안내도 남아 있으며 실패는 없다.

독립 코드 리뷰에서 발견한 이전 계정의 늦은 응답, 21번째 이후 사업장 조회,
다른 탭에서 먼저 등록한 매장의 409 복구를 각각 실패 테스트로 확인하고 수정했다.
관련 재리뷰에서 추가 중요 결함은 발견하지 못했다. 첫 전체 회귀에서는 2건이 실패했다.
불필요하게 추가한 계정 전환 시 사업장 선택 초기화를 기존 로그아웃 시 초기화로 되돌리고,
사업장 화면 테스트가 새 계정의 목록 응답과 폼 표시를 기다리도록 수정한 뒤 위 전체 검사를 재실행했다.
기존 알림 구현·테스트는 변경하지 않았다. 실패 로그도 별도 보존했다.

먼저 확인한 실패는 Auth의 미구현 경로 404(23건), V5 부재(1건), Gateway의 미구현
경로 404(8건), Financial의 미구현 경로다. 프론트도 매장 생성 없이 이동하는 상태와
부분 실패·계정 전환·PREPARING 진입의 실패 테스트를 먼저 확인했다.

백엔드 실행 환경: Java 21.0.12, PostgreSQL 17.11·Redis 7.4.11 Testcontainers.
로컬 Windows 한글 경로를 위한 기존 UTF-8 compilation init script 및 아래 옵션을 사용했다.
저장소나 전역 Java 설정은 바꾸지 않았다.

```text
gradlew.bat --console=plain -I <local utf8-compilation.gradle>
  -Dorg.gradle.jvmargs="-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul"
  :auth-service:test :auth-service:bootJar --max-workers=2

같은 공통 옵션으로 :gateway-api:test :gateway-api:bootJar
Financial 신규 HTTP·아키텍처 test 및 :financial-service:bootJar
같은 공통 옵션으로 :financial-service:test --rerun-tasks

frontend: vitest run, tsc -b, oxlint, vite build
```

## 실제 3서비스 HTTP 검증 — 2026-09-16 16:38 KST

기존 실행 환경과 분리한 임시 PostgreSQL·Redis에 Auth/Financial 실제 Flyway migration을 적용하고,
세 서비스의 bootJar를 직접 실행했다. 요청은 실제 Gateway HTTP와 JWT 서명 검증, AUTH-I01,
Auth·Financial 내부 HTTP 및 실제 DB/Redis를 통과했다. 이 경로의 서비스 응답을 stub으로 대체하지 않았다.

사용자 2명·일회성 서명 키·POS 소스 한 건은 **격리된 로컬 검증 fixture**다.
외부 본인인증·SSAFY 금융망·Toss POS의 실제 연결을 검증했다는 뜻은 아니다.

1. 사업장 등록 201 → 매장 등록 201.
2. 같은 키·본문 200, 다른 본문 409, 다른 키로 두 번째 매장 생성 409.
3. 매장 목록의 실제 대표 ID 및 BIZ 목록의 갱신된 대표 매장 ID 확인.
4. 새 매장의 `dataSourceCount=0`, `twinVersion=null` 확인.
5. Financial에 연결된 POS fixture 추가 후 공개 매장 목록에서 연결 수 1·posLinked=true 확인.
6. BIZ-03 업종·최소 잔액 변경 후 기존 생성 키로 조회한 매장이 새 상속 값을 반환하는지 확인.
7. 다른 사용자 JWT로 같은 매장 목록을 요청하면 404.
8. 공개 응답에 내부 매장 ID가 없는지 확인.

로컬 증거: workspace 상위 `.codex-tmp/be333-store-20260916/runtime-results.json` 및 서비스 로그.
재현 스크립트 `runtime.ps1`은 임시 컨테이너·JAR 실행용이며 제품 코드가 아니다.
검증 후 이번 작업의 Java 프로세스·라벨이 일치하는 임시 컨테이너만 종료했고 일회성 개인키를 제거했다.

## 문서·구조 보존 및 남은 경계

- 변경: STORE·Auth/Financial 내부 계약, FR-AUTH·통합 요구사항의 후속 설명,
  ERD·schema ownership, Spec·계획·현재 상태·본 검증 기록, OpenAPI 생성 타입.
- 유지: 고정 아키텍처, 기존 V1~V4 migration, Event 계약, NFR/BR 정책, 과거 Spec,
  최종 프로토타입의 화면 배치·스타일. 새 이벤트·소유권 변경이 필요하지 않다.
- UI는 사업장 생성 뒤 실제 매장까지 완료돼야 이동하며 부분 실패는 같은 키·사업장에서 복구한다.
- 미래 영업일의 PREPARING 매장은 기존 AUTH-I01 정책에 따라 데이터 연결 진입을 막는다.
  STORE-03~05 상세·수정·대표 전환 및 PREPARING 상태 전환은 이번 구현 범위 밖이다.
- 직접 브라우저 조작으로 온보딩 전체를 재현한 결과와 공유 환경 배포 검증은 포함하지 않는다.
- 구현 검증 시점에는 계약의 팀 REVIEW→READY 변경, 커밋·푸시·MR·배포·Jira 수정을 수행하지 않았다.

## 발행 전 확인

검증 이후 사용자가 S15P21A308-333 / BE-002-3 구현·문서의 커밋과 푸시를 승인했다.
새로 fetch한 `origin/Develop`과 구현 기준 HEAD는 모두 `f47735fd`이며 차이는 0/0이다.
검증 이후 제품 코드 변경은 없고 위 실행 결과를 유지한다. `git diff --check`를 다시 통과했다.
이 발행에 MR 생성·병합·배포·Jira 직접 변경은 포함하지 않는다.

## Develop 충돌 해결 재검증 — 2026-09-16 17:20 KST

사용자가 발행 후 발생한 충돌 해결을 요청했다. 원격 작업 브랜치는 `656cae50`과 같았고,
Develop은 `109caff8`까지 4커밋 진행돼 있었다. 병합 미리보기와 실제 병합에서 모두
`frontend/src/shared/api/schema.d.ts` 한 파일의 충돌을 확인했다.
매장 목록 타입과 AI 설명 타입이 같은 생성 위치에 추가된 것이 원인이다.

- 최신 Develop을 로컬 병합하고 Gateway의 OpenAPI 추출 테스트 결과로 타입을 재생성했다.
- Develop 대비 생성 타입은 매장 계약 **221줄 추가·삭제 0**이다. 한쪽 타입을 버리지 않았다.
- 자동 병합된 ErrorCode에는 STORE_LIMIT_EXCEEDED와 AI 오류가 모두 있고,
  ERD에는 매장 멱등 테이블과 새 상권 테이블이 모두 있다.
- 고정 아키텍처·Auth V5·기존 migration·매장 구현·기존 UI는 이번 충돌 해결에서 수정하지 않았다.

| 이번 실행 | 결과 |
| --- | --- |
| `:gateway-api:test :gateway-api:bootJar` | 44 suites / 386건 통과. 신규 AI 공개 계약·기존 STORE 경계·OpenAPI 추출 포함 |
| `:financial-service:test --tests '*StoreOnboardingSummaryHttpTest' :financial-service:bootJar` | 실제 PostgreSQL·HTTP 30건 통과 |
| `openapi-typescript backend/gateway-api/build/openapi.json -o frontend/src/shared/api/schema.d.ts` | 생성 성공, 충돌 제거 및 양쪽 타입 보존 |
| `vitest run` | 57파일 / 652건 통과, 17:19:24 시작·23.50초 |
| `tsc -b`, `oxlint`, `vite build` | 모두 종료 코드 0. 기존 lint 경고 2건·번들 경고 유지 |
| 미해결 경로·`git diff --cached --check` | 미해결 경로 없음, 공백 오류 없음 |

이번 테스트 합계는 **1,068건**이며 실패·오류·생략은 없다. 백엔드 명령은 앞 절과 같은 Java 21·
로컬 UTF-8 compilation 옵션으로 실행했고 1분 25초, 13개 task 중 10개 실행·3개 UP-TO-DATE였다.
로그는 workspace 상위 `.codex-tmp/be333-store-20260916/merge-develop-backend.log`와
`merge-develop-frontend.log`다. 프론트 테스트에는 jsdom의 scrollTo 미구현 안내가 남는다.

이전 Auth 전체 409건·Financial 전체 1,635건과 실제 3서비스 HTTP는 이번에 재실행하지 않았다.
Simulation 전체, 원격 CI, 브라우저 전체 E2E, 공유 환경 배포도 이번 검증 범위 밖이다.
커밋 전 재조회한 Develop과 MERGE_HEAD는 모두 `109caff8`, 원격 333은 여전히 `656cae50`이다.

## Develop c6131bf0 병합 재검증 — 2026-09-17 09:30 KST

사용자가 333·359의 최신 Develop 로컬 병합과 검증을 승인했다. 이 절은 333만 다루며,
작업 HEAD `ef8a5ef9`에 Develop `c6131bf0`를 `--no-commit --no-ff`로 통합한 결과다.
이번 승인에는 커밋·푸시·MR 생성/병합·배포·Jira 변경이 포함되지 않는다.

충돌 4개 파일을 다음과 같이 해결했다.

- `CURRENT_STATE.md`: 양쪽 이력을 모두 보존했다. HEAD와 Develop 원문의 비어 있지 않은 줄이
  누락되지 않았음을 스크립트로 확인했고, 신규 날짜의 재검증은 기존 333 기록 아래에 구분했다.
- `internal/financial.md`: 333의 FIN-I20과 Develop의 FIN-I21~27을 모두 유지했다.
  FIN-I20을 아직 원격에서만 진행하는 예약 번호로 설명하던 문구는 병합된 현재 계약에 맞췄다.
- `schema-ownership.md`: 병합 ERD의 CREATE TABLE을 집계해 core 13 / financial 34 /
  simulation 24 / notification 10, 합계 81로 정정했다. 적용 DB 집계와 구분한다.
- `schema.d.ts`: 병합된 Gateway의 실제 OpenAPI에서 `openapi-typescript 7.13.0`으로 재생성했다.
  Develop 대비 **221줄 추가·삭제 0**으로 매장 타입과 Twin·AI 공개 계약을 함께 보존했다.

자동 병합된 `onboarding.tsx`는 333의 사업장→매장 등록 복구 흐름과 Develop의 실제 Twin 분석/
보고서 화면 연결이 서로 다른 구간에 남아 있다. Gateway 오류 enum에는 STORE_LIMIT_EXCEEDED와
신규 Twin 오류가 모두 있다. ERD에는 Auth 매장 멱등 테이블과 Financial baseline·TWIN_BUILD
테이블이 함께 있다. Auth 전체 소스·migration, FIN-I20 구현 및 고정 아키텍처는 병합 전 HEAD와 같다.
매장 `onboardingComplete`의 기존 정의와 부분 Twin의 `simulationReady=false`는 서로 다른 조건으로 유지한다.

| 초기 실행 — 아래 복구 후 최종 결과와 구분 | 관측 결과 |
| --- | --- |
| `:gateway-api:test :gateway-api:bootJar :financial-service:test --tests '*StoreOnboardingSummaryHttpTest' :financial-service:bootJar --rerun-tasks` | 13개 task 실행, 1분 30초. 두 bootJar·main/test compile 성공. 전체 명령은 Docker 초기화 오류로 실패 |
| Gateway XML 집계 | 45 suites / 409건 중 390건 통과, 19건 실패, 오류·생략 0. 실패는 계약·매장 테스트의 Docker 컨텍스트 초기화 |
| Financial 매장 HTTP XML 집계 | 1 suite / 30건 모두 Docker 컨텍스트 초기화 실패, 오류·생략 0. 실제 DB 동작 통과로 보고하지 않음 |
| Gateway 실제 `/v3/api-docs` | 테스트 프로파일 JAR를 `127.0.0.1:18333`에 임시 실행해 47 paths / 157 schemas 추출. `servers` 제거 후 타입 생성; 임시 JAR 프로세스 종료 |
| OpenAPI 생성 타입 재확인 | 같은 입력으로 재생성한 임시 타입과 줄바꿈 정규화 후 동일. 기존 OpenApiSpecTest 통과를 대신 주장하지 않음 |
| `vitest run --maxWorkers=2` | **58파일 / 694건 통과**, 09:27:22 시작, 101.35초 |
| `tsc -b`, `oxlint`, `vite build` | 모두 종료 코드 0. 기존 lint 경고 2건·번들 크기·jsdom scrollTo 안내 유지 |

Java 21·기존 UTF-8 compilation init script·MS949 Gradle JVM 및 최대 worker 2 옵션은 이전 절과 같다.
일반 sandbox 실행은 Gradle 배포본 네트워크 접근에서 막혀 기존 캐시/로컬 Docker 접근이 가능한
실행으로 재시도했다. 실제 테스트 실패의 원인은 Docker 엔진이 꺼져 있었기 때문이다.
기동 시도에서도 Docker Desktop 4.91.0의 기존 `sailor-ingest.sock → .stale` rename 접근 오류가
09:26 KST 로그에 재발했다. 제품 코드를 변경해 이 환경 오류를 우회하지 않았다.

이번 로컬 증거는 작업 트리의 ignored `build/merge-333-docker-unavailable/`(XML·summary.json),
`build/merge-333-frontend-tests.log`, `build/merge-333-frontend-static.log`,
`build/merge-333-openapi-runtime.*.log` 및 `backend/gateway-api/build/openapi.json`이다.
의존성은 기존 설치본을 이 작업 트리의 ignored node_modules로 복사해 다른 작업 트리의 캐시를 쓰지 않았다.

이전 Auth 전체 409건·Financial 전체 1,635건·Gateway 386건·실제 3서비스 HTTP는 이번 신규
통과 결과로 재사용하지 않는다. Auth/Financial 전체 회귀, Simulation 전체, 실제 3서비스 HTTP,
브라우저 전체 E2E, 원격 CI·공유 배포는 이번에 실행하지 않았다. 고정 아키텍처·승인 Spec·요구사항·
Event 계약은 의미를 바꾸지 않아 추가 편집하지 않았다.

### Docker 복구 후 백엔드 재검증 — 2026-09-17 09:40 KST

중단된 Docker의 두 런타임 IPC 경로를 보존한 뒤 재기동해 Engine 29.8.0이 복구됐다.
기존 DB/Redis/Kafka/AI 컨테이너와 데이터는 보존했고 위와 같은 백엔드 명령을 다시 실행했다.
**BUILD SUCCESSFUL, 1분 35초, 13개 task 모두 실행**이며 캐시 재사용 결과가 아니다.

- Gateway **45 suites / 409건**, Financial 매장 HTTP **1 suite / 30건** 모두 통과했다.
  두 모듈의 실패·오류·생략은 각각 0이다. 초기 실패 실행과 합산하지 않는다.
- 두 bootJar 및 표준 OpenApiSpecTest 추출을 통과했다. 이 표준 산출물로 생성 타입을 다시
  만들었고, 앞선 실제 JAR OpenAPI 기반 타입과 줄바꿈 정규화 후 동일함을 확인했다.
- 증거: `build/merge-333-backend-rerun.log`, `build/merge-333-backend-rerun-summary.json`,
  각 모듈 `build/test-results/test/TEST-*.xml`. 복구 전 실패 XML도 별도로 보존했다.

### 병합 소비자 호환성 보완

추가 리뷰에서 333의 사업장 선택기는 전체 페이지를 읽지만 Develop의 `useTwinScope`는
첫 페이지만 조회해, 21번째 이후에 선택한 사업장의 분석 화면이 매장 문맥을 찾지 못함을 확인했다.
둘째 페이지의 선택 사업장에 대한 공개 목록→Twin→baseline 응답을 실제 화면으로 읽는 회귀
테스트가 기존 코드에서 실패했다(선택 안내만 남고 분석 결과가 표시되지 않음).
`useTwinScope`가 기존 `businessApi.listAll(signal)`을 사용하도록 한 줄 수정해 모든 페이지와
요청 취소를 함께 처리한다. API 계약·화면 배치·매장/사업장 권한 정책은 바꾸지 않는다.
수정 후 Twin·business 집중 **5파일 / 82건**과 타입 검사·린트·빌드는 통과했다.
RED/GREEN 증거: `build/merge-333-pagination-red.log`, `build/merge-333-pagination-green.log`.

### 최종 수정 후 프론트 전체·인계 확인 — 2026-09-17 09:47 KST

최종 프론트 전체 **58파일 / 695건** 통과(09:44:32 시작, 103.64초).
타입 검사·린트·빌드도 수정 뒤 다시 종료 코드 0을 확인했고 기존 경고만 남아 있다.
최종 백엔드 439건과 프론트 695건은 합계 **1,134건**이다. 초기 실패, 수정 전 694건 및
집중 82건은 여기에 더하지 않는다. 이번 테스트는 로컬 DB/HTTP 및 테스트 adapter 범위이며
인증된 브라우저 전체 E2E·공유 배포를 의미하지 않는다.

최종 로그: `build/merge-333-frontend-tests-final.log`, `build/merge-333-frontend-static-final.log`.
두 원본 CURRENT_STATE의 비어 있지 않은 줄(HEAD 1,164개 / Develop 1,206개)은 원래 순서대로
보존됐으며 고정 아키텍처·Auth V5·FIN-I20 소스는 HEAD와 같다. 미해결 index 항목과 충돌 표시는
없고 working/cached diff 검사는 통과했다. 커밋·푸시·MR·배포·Jira 변경은 하지 않았다.

359의 최종 수정 트리와 `c6131bf0`을 공통 기준으로 `merge-tree --write-tree --merge-base`
사전 검사를 수행해 추가 텍스트 충돌이 없음을 확인했다. 359도 동일한 전체 사업장 조회·계정별
캐시 기준을 소비하며, 실제 두 작업 브랜치나 공유 Develop을 서로 병합하거나 커밋하지 않았다.

마지막 확인에서 Develop에 CARD-10(`586b99c2`)과 내부 Swagger 설명(`b7a7658f`)이 추가됐다.
333 해결 트리는 최신 대상과도 텍스트 충돌이 없었다. 359는 CARD-10 통합 후 전체 프론트를
재검증했으며 해당 검증 문서를 따른다. 333의 실제 로컬 병합·테스트 기준은 위 `c6131bf0`이다.
