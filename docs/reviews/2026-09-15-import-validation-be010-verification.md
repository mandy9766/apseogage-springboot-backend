# S15P21A308-241 / BE-010 검증 기록

요구사항: FR-DATA-005·010·011, FR-NORM-001·003, FR-JOB-003~006, NFR-014, BR-001·002.
기준: Develop `4b7a1af`, 브랜치 `feature/be-import-validation-flow-S15P21A308-241`.
[Spec](../specs/2026-09-15-import-validation-be010.md).

BE-009의 과거 검증 건수는 이번 BE-010 실행에 합산하지 않는다.

## 2026-09-15 12:11 KST · 커밋·푸시 전 직접 재검증

사용자가 구현과 관련 검증 문서의 발행을 승인했다. 기존 최종 리뷰 후 구현 변경 없이
아래 명령을 다시 실행했다. 이 절과 아래 구현 단계의 테스트 건수를 합산하지 않는다.

- Java 21 / Docker에서
  `gradlew :financial-service:test :gateway-api:test :financial-service:bootJar :gateway-api:bootJar --rerun-tasks --no-build-cache --max-workers=3`:
  **3분 30초 성공, 13개 task 실제 실행**. Financial **197 suites / 1,290 tests**,
  Gateway **27 suites / 213 tests**, 실패·오류·생략 모두 0. 두 bootJar 성공.
  Windows 한글 경로의 기존 UTF-8 컴파일 init script와 MS949 Gradle JVM 설정을 사용했다.
- `node node_modules/vitest/vitest.mjs run`: 최종 전체 **49 suites / 557 tests**, 40.23초 통과.
  이전 전체 실행 뒤 추가된 UI 확인 테스트까지 포함하며 아래 이전 556개 기록을 덮어쓰지 않는다.
- `tsc -b`, `oxlint`, `vite build`: 모두 종료 코드 0. 기존 exhaustive-deps 경고 1개와
  jsdom scrollTo 안내, Vite 933.37 kB / gzip 262.32 kB 청크 경고는 남아 있다.
- 이번 Gateway 테스트가 만든 OpenAPI에서 타입을 별도 생성해 추적 파일과 SHA가 같음을 확인했다.
- 새로 fetch한 Develop `bc4a292`는 작업 기준 `4b7a1af`보다 39개 커밋 앞선다.
  겹치는 `frontend/src/pages/ui/onboarding.tsx`, `docs/integration/open-issues.md`는
  Git 정규화한 별도 사본의 3-way 검사에서 각각 종료 코드 0이다.
  실제 merge/rebase 없이 현재 작업 브랜치를 발행하므로 최신 Develop 통합 검증 완료를 뜻하지 않는다.
- 원래 418의 HEAD/status/20개 파일 SHA와 무관한 ai.zip SHA를 다시 확인해 모두 보존했다.
  고정 아키텍처·ERD/소유권·기존 마이그레이션은 변경하지 않았다.

발행 증거·로그는 저장소 밖 `.codex-tmp/be241-publish-20260915/`에 보관한다.
이번 단계에서 실제 공개 HTTP·브라우저·Auth 전체 테스트는 반복하지 않았다.
원격 GitLab Pipeline, 공유 배포, 실제 판매자 파일과 외부 POS 제공자 연결은 검증하지 않았다.
MR 생성·병합·Jira 상태 수동 변경은 요청 범위에 없다.

## 2026-09-15 11:22 KST · 구현 단계 최종 직접 실행

- Financial: Java 21, Docker PostgreSQL 17.11, 최종 전체 **197 suites / 1,290 tests**, 실패·오류·생략 0.
  `:financial-service:test :financial-service:bootJar --rerun-tasks --no-build-cache --max-workers=2`;
  3분 30초, 7개 task 실제 실행. 새 POS 정상/오류/권한/만료/멱등성·동시 접수·동시 legacy 저장·
  rollback/자식 Job 재시도·원본/메타데이터 보존과 배달·기존 POS 파서 회귀를 포함한다.
- Gateway: 최종 전체 **27 suites / 213 tests**, 실패·오류·생략 0.
  `:gateway-api:test :gateway-api:bootJar :financial-service:bootJar --rerun-tasks --no-build-cache --max-workers=3`;
  51초, 10개 task 실제 실행. 공개 요청 조합·권한 헤더·오류 상세·OpenAPI 계약을 검증했다.
  Auth JAR는 기존 변경 없는 산출물을 사용했으며 Auth 전체 테스트를 이번에 반복하지 않았다.
- 프론트: 1차 전체 **49 suites / 556 tests**, 타입 검사·린트·빌드 성공.
  이후 UI 리뷰 보완의 최종 관련 **2 suites / 24 tests**도 통과했고 타입 검사·린트·빌드를 다시 통과했다.
  두 실행의 테스트 수를 합산하지 않는다. Gateway OpenAPI로 타입을 다시 생성했다.
- 실제 공개 HTTP **15개** 검증 통과: 로그인·미인증 거절, 요청 조합·누락 열 상세·UTF-8·매장코드,
  접수/멱등성, 실제 Kafka Batch 저장·결과·타 매장 거절, 동일 파일 409·다른 파일 동일 집계 제외,
  상충/오류 행 ABORT·SKIP, 10,001행 거절, 10,000행 저장.
- 실제 MinIO 중단/복구 **4개** 검증 통과: 먼저 검증한 원본을 읽지 못하면 실패/처리 0,
  복구 후 새 자식 Job 접수 및 같은 재시도 키 200 재조회, 부모 실패 기록과 SKIP 정책 보존,
  자식 성공·정상 1행/오류 제외 1행 저장. 검증 전용 MinIO만 중단했다 복구했다.
- NFR-014: 합성 표준 CSV **10,000행**, 5개 결제수단×2,000일. 정상 기동한 로컬 서비스에서
  공개 multipart 검증 **400ms**, 검증 요청 시작→접수→Kafka/Batch→공개 성공 결과까지 **2,264ms**.
  원본 MinIO와 실제 DB 저장을 포함하고 250ms Job 폴링을 사용했다. 30초 목표를 충족했다.
  PostgreSQL 테스트의 별도 1,199ms 수치는 원본 저장소를 대체한 테스트이므로 이 실측에 합산하지 않는다.
- Financial 독립 리뷰의 기존 BE-007 null 검증 메타데이터 재업로드 500을 회귀로 재현하고
  기존 행을 보존하는 409로 수정했다. CSV 자원 상한·기존 null 계보 보존도 실패 테스트 후 통과했다.
  Financial 재리뷰는 승인됐다. UI의 누락 열/중복 후보 사전 안내와 긴 파일명 표시를 보완했다.
  UI 수정의 재검토와 전체 최종 리뷰도 승인됐으며 남은 중대한 지적은 없다.
- 원래 418 작업: HEAD/status 및 20개 파일 SHA가 사전 스냅샷과 같고 `ai.zip`도 같은 SHA다.
  고정 아키텍처·ERD·소유권·기존 마이그레이션의 diff는 없다.
  최종 `git diff --check` 및 새 OpenAPI 산출물로 재생성한 타입의 SHA 일치도 확인했다.

## 실행 환경·증거

격리 Auth 28084 / Gateway 28080 / Financial API 28081 / Batch 28085와
`be240-import-http` PostgreSQL 25432·Kafka 29092·Redis 26379·MinIO 29000을 재사용했다.
주 프로젝트의 기존 서비스 컨테이너와 5173 서버는 변경하지 않았다. Financial Flyway는 기존 V1~V6다.
스크립트·로그·합성 파일·JSON 결과는 로컬 `.codex-tmp/be241-import-validation-20260915/`에 보관한다.
개발용 비밀키 파일은 Git에 추가하지 않는다.
검증이 끝난 뒤 이 작업이 시작한 네 Java 서비스와 Vite, 격리 컨테이너만 종료했다.
기존 프로젝트 서버와 작업 파일은 보존하고 검증 데이터·로그는 남겼다.

첫 서비스 기동 직후 Auth 내부 권한 조회가 타임아웃으로 503을 반환했다. 초기화가 끝난 후
정상 조회됐으며 인증/타임아웃 정책은 완화하지 않았다. 이어 실제 공개 테스트에서 Gateway의
누락 열 상세 유실을 발견해 제한된 field/reason 전달로 수정하고 최종 15개를 다시 통과했다.
최종 성공 수에 이 실패 시도를 포함하지 않는다.

기존 경고: Java deprecated API/CDS 안내, 프론트 jsdom의 `scrollTo` 안내,
SocialCallbackScreen의 기존 exhaustive-deps 경고, Vite의 500kB 초과 청크 안내.
새 실패는 없으며 관련 없는 경고 제거를 위한 코드 변경은 하지 않았다.

## 실제 브라우저 연결

별도 Vite 25173에서 공개 Gateway로 프록시하고 합성 계정으로 로그인했다. 기존 `/connections#connect`의
POS 패널에서 실제 파일 선택기로 CSV를 올려 검증했다. 정상 2행/오류 1행, `알 수 없는 열: 비고`,
중복 후보 1행과 물리 4행의 금액 오류를 확인한 뒤 `오류 행 제외하고 저장`을 선택했다.
실제 저장 완료에서 신규 1행·오류 제외 1행·중복 제외 1행과 현금흐름 미반영을 표시했고,
새로고침 후 공개 Job/결과 조회로 같은 결과가 복원됐다. 연결 카운터는 0/2를 유지했다.

DB에서도 해당 파일 `SUCCEEDED`, 결과 1/1/1·`createdEvents=0/NOT_APPLIED`를 확인했다.
기존 9월 1일 CARD 집계는 1행·100,000원으로 보존됐다. 검증 전체의 POS 일별 집계는 10,004행,
현금흐름은 0행이며 파일 소스는 `DISCONNECTED`, 상품별 제공 여부 false다.
560px/세 그룹의 기존 배치를 DOM·스크린샷으로 확인했다. 모든 화면의 픽셀 비교나
실제 외부 POS 연결·본인인증 제공자 흐름 전체를 검증한 것은 아니다.

## 범위와 제한

격리된 합성 데이터로 검증하며 실제 사용자/판매자 데이터와 외부 POS 제공자를 호출하지 않는다.
파일 저장과 현금흐름/Twin 반영·외부 POS 연결을 구분한다. 공유 배포와 원격 Pipeline은 별도다.
고정 아키텍처·기존 마이그레이션·물리 스키마·이벤트 필드는 유지한다.
위 구현 단계에서는 커밋·푸시·MR을 하지 않았으며, 이후 발행 요청의 재검증은 첫 절에 구분했다.
