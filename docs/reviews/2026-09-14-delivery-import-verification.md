# S15P21A308-240 / BE-009 검증 기록

## 2026-09-15 09:57 KST MR 충돌 해결 후 재검증

기준: 작업 브랜치 `860b9a9` + fetch한 Develop `d784499`.
사용자의 MR 충돌 수정 요청에 따라 같은 브랜치에서 일반 병합으로 해결하며 이력을 재작성하지 않는다.
BE-009의 FR-DATA-009~011, FR-NORM-001·003, FR-JOB-003~006, BR-001·002 범위를 유지한다.

### 재현과 해결

- `git merge-tree --write-tree --name-only HEAD origin/Develop`에서 CURRENT_STATE와 ERD 2개 충돌을 재현했다.
- Develop이 삭제한 기존 상태 이력과 Financial V5 대응 정산 가정 정의, 이번 V6 대응 배달 명세 정의를 보존했다.
  새 Simulation 설명과 소셜 로그인 화면 연결은 함께 반영한다. Financial IMPORT Event 구현을 누락한 상태 표도 맞췄다.
- 자동 병합 후 공통 PublicId 검사 4건이 실패했다. Simulation에만 추가된 `opt_`/`cnd_`를 나머지 서비스에
  같은 정의로 반영했다. 기존 `val_` 등 ID를 유지하고 정합 검사 규칙을 약화하지 않았다(NFR-026).
- AI 테스트의 기존 정산 설명 5건이 400 응답으로 실패했다. Develop에서 제거된
  `SETTLEMENT_ASSUMPTION_REVIEW`/`settlementReview`와 정확한 백분율·상태 설명·안전 문구를 복원했다.
  새 AI-I04와 호출 시간/temperature 계약은 유지하며 기존 테스트 대역도 확장된 호출 인자를 받도록 맞췄다.
  이는 BE-008의 FR-DATA-008, FR-AI-010·013·019·020 동작 보존이다.

### 이번 실행 결과

Java 21, Docker Engine 29.6.2, 기존 UTF-8 compilation init script/KST 설정에서
`test bootJar --rerun-tasks --no-build-cache --max-workers=3` 실행:
`BUILD SUCCESSFUL in 5m 10s`, 34개 task 모두 실제 실행, 서비스 5개 bootJar 성공.

| 서비스 | Suites | Tests | 실패/오류/생략 |
|---|---:|---:|---|
| Auth | 37 | 371 | 0 / 0 / 0 |
| Gateway | 27 | 211 | 0 / 0 / 0 |
| Financial | 196 | 1,271 | 0 / 0 / 0 |
| Simulation | 194 | 1,099 | 0 / 0 / 0 |
| Notification | 5 | 42 | 0 / 0 / 0 |
| 합계 | 459 | 2,994 | 0 / 0 / 0 |

- 프론트: 49 suites / 552 tests, `tsc -b`, oxlint, Vite build 통과.
- AI: `python -m pytest -q` 123개 통과. 기존 정산 설명과 새 탐색 축소 검증을 함께 포함한다.
- 공통/AI 계약 parity 46개 일치. 새 Gateway OpenAPI artifact에서 생성한 타입이 추적 schema.d.ts와 일치한다.
- 로컬/운영 Compose `config -q` 통과. CI와 같은 임시 placeholder 환경을 사용하며 서비스를 배포하지 않았다.
- 네트워크를 차단한 일회용 PostgreSQL 17.11의 빈 DB에 ERD 전체를 `ON_ERROR_STOP=1`로 적용해 성공했다.
  core 12 / financial 31 / simulation 21 / notification 5, 총 69개 테이블이다. 기존 개발 DB는 사용하지 않았다.
- 기존 소셜 콜백의 React Hook 의존성 경고 1건, jsdom scrollTo 안내, 번들 500 kB 경고,
  Java deprecation 및 Starlette TestClient 경고는 실패가 아니며 남아 있다.

별도 공개 HTTP·브라우저·실제 모델 호출은 이번에 반복하지 않았다. 아래 09:34 HTTP 검증은 이전 실행이며,
이번 증거는 병합 코드의 자동 테스트·빌드·계약 검사와 독립 ERD 실행이다. 실제 판매자 파일·공유 배포도 별도다.
로그와 집계는 저장소 외부 `.codex-tmp/be240-mr-conflict-20260915/`에 보관한다.
GitLab 웹 조회는 자동 승인 검토가 `project.ssafy.com` 접근을 범위 밖으로 판단해 차단됐다.
원격 Git 기준으로 충돌을 해결하며 실제 MR 웹 표시·원격 Pipeline 성공을 확인한 것으로 보고하지 않는다.

## 2026-09-15 09:34 KST Docker 복구 후 전체 재검증

사용자가 Docker 복구까지 포함해 재검증하도록 요청했다. 발행 커밋 `5e2359e`의 구현을
변경하지 않고 아래 새벽 검증의 환경 제한을 해소했다. 재검증 후 사용자 요청에 따라 이 검증 기록과
CURRENT_STATE를 같은 240 브랜치의 후속 문서 커밋에 포함한다. MR 생성·병합은 하지 않았다.

### Docker 시작 오류와 복구

로그에서 `Docker/run/dockerInference`, 이어서 `docker-secrets-engine/engine.sock`의
오래된 AF_UNIX 소켓 접근 오류를 확인했다. 첫 번째 경로를 새로 만든 뒤 두 번째 경로에서
시작이 실패하며 첫 번째 소켓도 다시 남았으므로, 두 경로가 모두 새 상태에서 시작하도록 정리했다.
원본은 삭제하지 않고 아래 디렉터리로 보존했다. 설정·컨테이너·볼륨·이미지 초기화는 하지 않았다.

- `%LOCALAPPDATA%/Docker/run.stale-be240-20260915`
- `%LOCALAPPDATA%/Docker/run.stale-be240-20260915-restart`
- `%LOCALAPPDATA%/docker-secrets-engine.stale-be240-20260915`

복구 후 `docker info`의 Engine 29.6.2 응답과 기존 개발 컨테이너 기동을 확인했다.
아래 새벽의 자동 승인 거절/복구 승인 대기는 이 후속 사용자 요청과 실제 복구로 해소됐다.

### 이번 실행 결과

Java 21에서 Gradle `test bootJar --rerun-tasks --no-build-cache --max-workers=3`를 실행했다.
기존 UTF-8 compilation init script와 KST 설정을 사용했으며 제품 코드는 수정하지 않았다.
`BUILD SUCCESSFUL in 5m 28s`, 34개 task 모두 실제 실행했다. JUnit XML 집계는 다음과 같다.

| 서비스 | Suites | Tests | 실패/오류/생략 |
|---|---:|---:|---|
| Auth | 37 | 371 | 0 / 0 / 0 |
| Gateway | 27 | 209 | 0 / 0 / 0 |
| Financial | 196 | 1,271 | 0 / 0 / 0 |
| Simulation | 178 | 986 | 0 / 0 / 0 |
| Notification | 5 | 42 | 0 / 0 / 0 |
| 합계 | 443 | 2,879 | 0 / 0 / 0 |

- 5개 서비스 bootJar 성공. 실제 PostgreSQL·Redis·Kafka Testcontainers를 포함한다.
- 프론트 `vitest run` 47 suites / 528 tests, `tsc -b`, oxlint, Vite build 재실행 통과.
- 새 Gateway OpenAPI artifact에서 타입을 다시 생성해 추적 중인 `schema.d.ts`와 일치함을 확인했다.
- `validate-ai-contract-parity.cjs`: 공통/AI 계약 복제 파일 46개 일치.
- 로컬·운영 Compose `config --quiet` 통과. 임시 검증 환경값을 사용했으며 운영 배포는 하지 않았다.
- 기존 jsdom scrollTo 안내·번들 500 kB 경고 및 Java deprecation 안내는 실패가 아니며 그대로 남아 있다.

### 실제 공개 HTTP·저장·장애 복구

새 JAR 사본을 별도 로컬 포트의 Auth 28084/Gateway 28080/Financial API 28081·Batch 28085로 실행했다.
의존 서비스는 기존 격리 Docker 환경의 PostgreSQL 25432/Kafka 29092/Redis 26379/MinIO 29000이며
공유 개발 데이터와 섞지 않았다. 모든 서버 health가 UP인 것을 확인한 뒤 합성 XLSX로 실행했다.

- 공개 검증 12개 통과: 미인증 401, 실제 로그인, 내부 ID 비노출, multipart/위조 헤더 무시,
  영속 202/Location, 같은 키 재접수 200, 다른 요청 409, 실제 Event/Batch 완료 및 결과,
  다른 매장 404, 동일 파일 409, 부분 오류 ABORT 422, SKIP 정상 저장.
- 실제 장애 검증 4개 통과: 정상 1행/오류 1행 검증 후 테스트 MinIO만 중단해
  FAILED/SERVICE_UNAVAILABLE·처리 0행을 확인했다. MinIO 복구 후 새 자식 Job을 만들고
  같은 재시도 키로 동일 자식 Job이 반환되는 것을 확인했다. 자식 SUCCEEDED/저장 1행·제외 1행,
  원래 부모 FAILED/처리 0행과 원래 정책이 보존됐다.
- DB 명세 전체는 보존된 7행에서 10행으로 증가했다. 이번 새 명세 3행 모두 기간 NULL이고,
  검증 사업장의 `cash_flow_event`는 0건이었다.
- 이번에는 브라우저 조작을 반복하지 않았다. 이전 브라우저 정상·복원·장애 검증은 아래 9월 14일 기록이며,
  새 실행은 실제 HTTP/Event/DB 경로와 프론트 전체 자동 테스트의 검증이다.

실제 판매자 다운로드 파일의 완전한 호환성, 공유 환경 S3/IAM·배포와 팀 전체 READY는 여전히 별도다.
검증 산출물은 저장소 외부 `.codex-tmp/be240-docker-reverify-20260915/`에 보관한다.
검증 종료 후 이번 임시 Java 서버 4개와 격리 테스트 컨테이너만 중지했다. Docker Engine 29.6.2와
기존 개발 컨테이너 4개는 정상 실행/healthy 상태를 유지하며 테스트 데이터도 삭제하지 않았다.

## 2026-09-15 발행 전 재검증

- 사용자 커밋·푸시 승인. 최신 fetch 결과 Develop `ed1c256`은 기존 파서 `84d212b`를 포함한다.
  현재 브랜치에는 Develop의 추가 변경을 병합하지 않았다. 겹치는 `.env.example`,
  `docs/integration/open-issues.md`, `frontend/src/pages/ui/onboarding.tsx`는 LF 정규화 후
  3-way merge-file 사전 검사 모두 0이었다. 실제 병합/통합 실행 검증과 구분한다.
- 프론트 전체 47 suites / 528 tests, `tsc -b`, oxlint, Vite build 재실행 통과.
  기존 scrollTo 안내와 500 kB 번들 경고는 남아 있다.
- Financial `DeliveryImportControllerTest`, `S3ImportObjectStorageTest`, `Coupang*Test`는
  3 suites / 29 tests, Gateway `DeliveryImportGatewayTest`, `CachingPermissionLookupTest`는
  2 suites / 22 tests를 이번에 재실행해 실패·오류·생략 0으로 통과했다.
- Auth `PermissionMappingTest` 1개는 `--rerun-tasks`로 캐시 없이 다시 실행해 통과했다.
- Financial/Gateway/Auth bootJar와 Simulation/Notification compileJava를 이번에 실행했다.
  기존 OpenAPI JSON에서 타입을 임시 파일로 다시 생성해 커밋 대상 schema.d.ts와 일치함을 확인했다.
  Docker에 의존하는 OpenAPI 테스트의 이번 재생성을 뜻하지 않는다.
- 전체 백엔드 회귀를 먼저 시도했으나 Docker 데몬 부재로 실패해 중단했다. 기존 Docker Desktop을
  시작했지만 `run/dockerInference`의 오래된 AF_UNIX 소켓 접근 오류로 엔진이 시작되지 않았다.
  [Docker 이슈 #554](https://github.com/docker/desktop-feedback/issues/554)의 동일 증상과 로그가 일치했다.
  프로세스 종료 및 임시 소켓 폴더 이름 변경은 자동 승인 검토에서 시스템 전역 영향을 이유로 거절됐다.
  복구 승인을 별도로 요청했으며 해당 시스템 변경은 수행하지 않았다. 컨테이너/볼륨/이미지는 삭제하지 않았다.
- 아래의 전체 테스트·실제 HTTP/브라우저 검증은 9월 14일 실행 기록이다. 이번 발행에서
  전체 백엔드·공유 배포·실제 판매자 파일까지 다시 검증한 것으로 보고하지 않는다.

## 2026-09-14 구현 검증

대상은 날짜 없는 쿠팡이츠 이미지 기준 XLSX의 원본·명세 저장 및 기존 프론트 연결이다.
FR-DATA-009~011, FR-NORM-001·003, FR-JOB-003~006, BR-001·002를 적용한다.
사용자 승인 [저장·완료 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md)과
[구현 계획](../specs/2026-09-14-delivery-import-implementation-plan.md)을 따른다.
현재 240 브랜치의 `84d212b` 이후 작업이며 커밋·푸시·병합·공유 환경 배포는 하지 않았다.

## 코드 및 회귀 검증

| 범위 | 실제 실행 결과 |
|---|---|
| Financial 전체 회귀 | 195 suites / 1,268 tests, 실패·오류·생략 0; bootJar 성공 |
| Financial 최종 범위 재검증 | 4 suites / 29 tests, 실패·오류·생략 0; bootJar 성공. 앞의 전체 실행 뒤 수정된 결과 조회·재시도 scope·소비자 초기 offset을 포함 |
| Gateway 전체 회귀 | 27 suites / 209 tests, 실패·오류·생략 0; bootJar 성공 |
| Auth 전체 회귀 | 37 suites / 371 tests, 실패·오류·생략 0; bootJar 성공 |
| Gateway 최종 OpenAPI | 전체 실행 뒤 nullable/required/multipart 스키마 수정 후 계약 테스트 1개 및 bootJar 통과 |
| 프론트 최종 검증 | 47 suites / 528 tests 통과; 타입 검사·린트·프로덕션 빌드 통과. 최종 재시도 응답 유실 수정 후 전체 실행 |
| 나머지 공통 코드 소비자 | Simulation·Notification compileJava 통과. 이 두 서비스의 전체 테스트는 실행하지 않음 |

테스트 수는 실행별 기록이며 겹치는 테스트를 합산하지 않는다. Financial은 실제 PostgreSQL
Testcontainers를 사용한다. S3 어댑터 테스트는 실제 AWS SDK와 loopback HTTP 서버를 사용하며,
별도의 아래 통합 검증은 실제 MinIO를 사용한다. 교육용 금융망에 쓰는 별도 PoC 테스트는 실행하지 않았다.

리뷰와 검증 중 수정한 문제:

- Financial 재시도에 매장 헤더가 누락되거나 잘못됐을 때 쓰기가 실행되지 않도록 controller/service 모두 검사한다.
- 같은 eventId를 다른 Job에 결합하지 못하게 영속 접수의 eventId와 대조한다.
- 결과와 활성 Job을 한 번에 읽고, 저장 완료 전에는 성공 문구를 반환하지 않는다.
- 신규 Kafka 소비자의 기본 `latest` 설정으로 이미 발행된 Import가 누락되는 현상을 실제 Kafka에서
  실패 테스트로 재현했다. Import listener만 `earliest`로 지정한 뒤 동일 테스트가 통과했다.
- Gateway·Simulation에 이미 있던 Job 오류 enum과 중복된 추가 선언을 제거해 전체 모듈 컴파일을 복구했다.
- OpenAPI의 nullable 객체가 `null`만 허용하던 문제와 누락된 required 목록을 재현·수정했다.

## 실제 로컬 HTTP·Event·저장 검증

기존 개발 컨테이너/데이터와 분리한 `be240-import-http` 환경을 사용했다.
Auth 28084, Gateway 28080, Financial API 28081 / Batch 28085, PostgreSQL 25432,
Kafka 29092, Redis 26379, MinIO 29000 및 private versioned bucket이다.
임시 합성 로그인 계정과 합성 XLSX만 사용했다. 파일 bytes는 기존 이미지 기준 파서가 읽는 양식이다.

최종 Gateway JAR에서 아래 12개 공개 검증을 실행했다:

1. 인증 없는 요청 401.
2. 실제 Gateway → Auth 로그인 및 JWT 사용.
3. 공개 사업장 목록에 내부 숫자 매핑이 없음.
4. 실제 multipart 검증, 외부의 위조 내부 ID 헤더 무시.
5. 영속 접수 202 및 실제 Job Location.
6. 같은 Idempotency-Key/요청은 같은 Job으로 200.
7. 같은 키/다른 정책은 409 IDEMPOTENCY_KEY_REUSED.
8. 실제 Outbox → Kafka → Batch 완료 후 IMP-03 재조회.
9. 다른 매장의 Import 결과 404.
10. 접수된 동일 파일 재업로드 409.
11. 오류 행 포함 ABORT_ALL은 422.
12. SKIP_ERROR_ROWS는 정상 1행 저장·오류 1행 제외 후 성공.

일반 파일과 부분 오류 파일의 두 차례 독립 실행 후 합성 사업장 47의 DB에 명세/원본 각 4행,
완료 Job 4개와 오류 제외 합계 2행을 확인했다. 명세 기간 및 source occurred_at은 모두 NULL,
cash_flow_event는 0건이었다. 별도 내부 HTTP smoke의 사업장 247도 명세/원본 각 1행,
cash_flow_event 0건이었다. 이후 브라우저 검증에서 추가되는 합성 행은 위 집계와 구분한다.

## 브라우저·프론트 검증

기존 5173 서버를 건드리지 않고 Vite 25173을 테스트 Gateway에 연결했다.
브라우저에서 실제 이메일 로그인 후 기존 `/#connect-delivery` 단계로 이동했다.
계정 본인인증과 다른 POS/계좌/카드 단계의 실제 연동을 검증한 것으로 보고하지 않는다.

실제 파일 선택 → 공개 검증/접수 → 저장 중 표시 → 저장 1행/제외 0행/중복 0행과
“파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.”를 확인했다.
새로고침 후 Auth 복원·사업장 권한 재확인·Job/IMP 결과 재조회로 같은 저장 결과가 복원됐다.
560px 기존 파일 패널 및 단계/배치/스타일을 유지하고 상태·오류 처리는 같은 영역에 추가했다.

프론트 최종 전체 검증은 47 suites / 528 tests 통과, 타입 검사·린트·프로덕션 빌드 통과다.
독립 리뷰에서 사업장 A의 복원 정보가 B의 업로드로 덮어써지는 문제와 재시도 202 유실 후
부모 Job이 retryable=false가 되어 자식 Job을 찾지 못하는 문제를 재현했다. 사용자/사업장/매장별
복원 맵과 같은 부모/UUID 재요청으로 수정했고, 최종 수정 후 전체 테스트를 다시 실행했다.
기존 jsdom scrollTo 안내와 번들 크기 경고는 남아 있으나 실패 테스트나 빌드 오류는 없다.

실제 장애 재시도도 브라우저에서 확인했다. 정상 1행/오류 1행 검증 후 테스트 MinIO만 중단하고
SKIP_ERROR_ROWS를 선택했다. 실패 문구·재시도 버튼이 나타났고 DB는 FAILED/SERVICE_UNAVAILABLE,
처리·생성 0행이었다. MinIO 재시작 후 같은 파일 재시도로 새 자식 Job이 SUCCEEDED,
저장 1행·제외 1행이 됐다. 원래 FAILED Job과 같은 정책이 보존됐고 현금흐름은 여전히 0건이었다.
네 단계의 독립 리뷰에서 발견한 사항은 수정·재리뷰 후 남은 조치가 없었다.

## 설정·문서·잔여 경계

- 로컬·운영 Compose 구문 검사를 임시 환경값으로 통과했다. 실제 운영 배포 검증은 아니다.
- 로컬 MinIO의 Docker Hub pull denied를 확인한 뒤 [공식 컨테이너 안내](https://min.io/docs/minio/container/index.html)에 따른 Quay의 같은 MinIO/MC 릴리스를 받아 기동했다.
- Financial API/Batch만 S3 설정을 받는다. 운영은 IAM Role을 사용하며 Gateway에 S3 자격증명을 주지 않는다.
- 파일 자체는 20 MiB, Gateway/Financial multipart와 Nginx 전체 요청은 21 MiB로 맞췄다.
- ERD 69개(Financial 31개), 실제 Financial migration 33개로 집계를 확인했다. V3의 기존 2개 차이를 유지한다.
- FR 정본·통합 정의서·IMP/JOB·공통 오류·AUTH-I01/FIN-I11~15·Event·ERD·소유 배분·매핑·Spec을 함께 유지했다.
  고정 아키텍처는 변경하지 않았으며 이 범위에 활성 Excel 대응본은 없다.
- 실제 판매자 다운로드 파일의 완전한 호환성, 공유 환경 S3/IAM·배포 및 팀 전체 READY는 별도다.
  날짜 없는 명세를 예정/실제 현금흐름·Twin·AI 판단에 자동 반영하는 기능은 포함하지 않는다.
- S3와 DB는 단일 트랜잭션이 아니므로 DB 실패/동시 검증 후 참조되지 않은 S3 객체가 남을 수 있다.
  이번 작업은 원본 삭제 작업을 실행하거나 자동 정리기를 추가하지 않는다.

## 최종 보존·정리

원래 418 작업의 HEAD와 변경 파일 20개의 해시가 보존 스냅샷과 일치했다.
무관한 `docs/api-spec/endpoints/ai.zip`도 동일 해시로 보존했다. 240 브랜치/HEAD는 `84d212b`를
유지하고 고정 아키텍처 diff는 없으며 최종 `git diff --check`와 권한 fixture JSON 검사를 통과했다.
검증 종료 후 확인한 PID의 임시 Java 서버 4개와 Vite 25173, `be240-import-http` 컨테이너만 중지했다.
합성 데이터와 재현 파일은 삭제하지 않았고 기존 5173 서버·개발 컨테이너는 변경하지 않았다.
