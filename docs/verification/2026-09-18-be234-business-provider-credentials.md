# S15P21A308-234 / BE-004 — 사업장별 금융망 자격증명 검증

- 날짜: 2026-09-18
- 기준: Develop `db944abb`, 작업 브랜치 `feature/be-business-credentials-S15P21A308-234`
- 관련: OI-033, FR-DATA-024·014·015, NFR-006·007·008·011
- 사용자 승인: 사업장 공개 ID의 영속 바인딩, 사업장별 제공자 계정·Redis 캐시, 기존 REAL 재인증, 공개 Gateway와 기존 화면 연결.

## 구현

- Auth가 확인한 내부/공개 사업장 ID만 Gateway에서 Financial로 전달한다. Financial은 권한 사본 없이 제공자 식별 바인딩을 보존한다.
- `{businessPublicId}@apseogage.local`로 기존 SSAFY 회원 조회/생성을 재사용하고 Redis userKey 캐시를 사업장별로 분리한다. 캐시 소실 시 같은 계정으로 복구하고 공통 userKey fallback은 차단한다.
- Financial V27은 과거 REAL 연결의 재인증을 요구한다. 소비 전 과거 인증은 만료시키고 과거 거래·수집 이력은 보존한다. 기존 연결이 새 사업장 제공자 계정에 보이지 않으면 자동 이전하지 않는다.
- DS-02/04/06/07/08, SYNC 요청과 별도의 공개 수집 Job 상태 경로를 추가했다. JOB-01의 소유권 fallback은 변경하지 않았다.
- 온보딩의 기존 실연결 위치에서 계좌 조회→소유 확인→연결/재연결→수집 상태 확인을 제공한다. 실패를 샘플 성공으로 대체하지 않는다.
- REAL 수집은 해당 소스가 소유 확인한 계좌 하나만 사용한다. 과거 다른 계좌 행은 삭제하지 않고 이번 수집에서 제외한다. MOCK의 기존 계좌 집합은 유지한다.
- Redis 장애로 실제 입금 없는 PENDING 인증이 남지 않도록 입금 자격증명을 PENDING 저장 전에 확보한다.

## 이번에 실행한 검증

1. 기존 SingleTenant 구현에서 사업장 자격증명 분리 회귀 테스트가 실패하는 것을 확인한 뒤 수정했다.
2. Redis 조회 실패 회귀 테스트가 기존 구현에서 PENDING writer 호출로 실패하는 것을 확인한 뒤 수정했다.
3. Docker 기반 PostgreSQL·Redis를 사용한 Financial 관련 470건 통과 (실패/오류/skip 0). 대상은 datasource, sync, FlywayMigrationTest, AdapterSelectionTest, ArchitectureRulesTest다.
4. 이후 보강한 BusinessCredentialHttpIntegrationTest 2건 통과. 실제 localhost HTTP + REAL Adapter + 모의 금융망으로 두 사업장 키 격리, 공개 ID 충돌·누락 거절, 캐시 소실 복구, 소유 확인 시작/검증/연결 DB 저장을 확인했다. 응답에 원문 계좌번호와 자격증명이 없음을 단언한다. 470건과 2건에는 중복이 있으므로 합계로 표시하지 않는다.
5. Gateway 전체 555건 통과 후 최근 수집 상태 QUEUED/CANCELLED 보완 관련 최종 22건 통과. 두 실행은 중복이며 합산하지 않는다.
6. FE 전체 100파일·1,150건 통과. `tsc -b`, 변경 파일 `oxlint`, Vite production build 통과. 기존 500kB 초과 bundle 경고는 남는다. 잘못 선택한 기존 연결 재선택, 재연결 응답 유실 후 동일 키 재시도, 수집 중 Job 복원, 사업장 전환을 포함한다.
7. 최종 diff whitespace 검사를 통과했다. 외부 실호출/브라우저 검증과 테스트 모의 응답 검증은 아래 제한대로 구분한다.

실행 명령 (JDK 21, Docker Desktop Linux engine):

```powershell
./gradlew.bat '-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul' -I '<로컬 UTF-8 JavaCompile init>' :financial-service:test --tests '*datasource*' --tests '*sync*' --tests '*FlywayMigrationTest' --tests '*AdapterSelectionTest' --tests '*ArchitectureRulesTest' --console=plain
./gradlew.bat '-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=MS949 -Duser.timezone=Asia/Seoul' -I '<로컬 UTF-8 JavaCompile init>' :financial-service:test --tests '*BusinessCredentialHttpIntegrationTest' --console=plain
```

Java 경로: `.codex-tmp/be231-java21/jdk-21.0.12.1+1` (저장소 상위 작업 폴더).
Init: `.codex-tmp/be231-java21/utf8-compilation.gradle`. Windows 한글 경로의 Gradle argfile 때문에 daemon 인코딩 MS949, Java 소스/테스트는 UTF-8로 실행했다.

## 실패 원인과 수정

- 초기 Docker 미기동과 stale Unix socket으로 DB 통합 검증이 실행되지 못했다. Docker 프로세스를 멈춘 뒤 임시 `Docker/run`, `docker-secrets-engine` 소켓 디렉터리를 `*.be234-backup-*`으로 보존하고 재시작했다. 이미지·볼륨·DB는 삭제하지 않았다. 이후 Docker 기반 검증은 통과했다.
- 첫 회귀 묶음 467건 중 14건 실패: 새 resolver의 adapter 참조 계층, V27 테이블 수, 기존 테스트의 사업장 바인딩/필수 헤더 누락이었다. resolver를 infrastructure로 옮기고 테스트의 정상 인증 문맥을 추가했다. 권한 거절 검증은 제거하지 않았다. 후속 470건은 통과했다.
- 모의 제공자가 A1088 인증번호 불일치를 반환할 때 남은 횟수 detail이 빠지는 회귀를 재현했다. 제공자 오류 경로도 DB의 실제 남은 횟수만 공개하도록 보완했다.
- 리뷰의 인증 PENDING 및 기존 REAL 재연결 진입 누락을 수정했다. 계좌 하나 선택 후 제공자 전체 계좌를 수집하던 기존 위험도 이번 REAL 연결에서 제한했다.

## 인수 범위와 남은 확인

- 실제 SSAFY 계정 생성·1원 입금, 배포 환경, 원격 CI는 실행하지 않았다. 외부 실계좌 인수를 완료했다고 주장하지 않는다.
- 로컬 HTTP 검증의 금융망은 합성 응답 서버다. Gateway는 별도 경계 테스트, FE는 API 모의 응답 테스트로 확인했으며 로그인부터 실제 외부 제공자까지 하나의 브라우저 통합 검증은 아니다.
- 새 사업장 제공자 계정에 실제 계좌가 준비되어 있어야 목록이 나타난다. 계좌가 없으면 빈 목록을 그대로 표시한다.
- 기존 연결의 이력은 자동 이관/삭제하지 않는다. 과거 중복 집계 자료의 일괄 정정은 별도 범위다.
- Financial V27과 다른 서비스의 동일 번호는 별도 Flyway 이력이다. 동시 브랜치의 새 Financial migration과는 병합 시 재대조해야 한다.
- 구현 검증 시점에는 미커밋 상태였다. 이후 사용자 커밋·푸시 요청을 받아 아래 발행 검증을 추가했다. MR 생성·병합·Jira 수동 변경은 하지 않는다.

최종 인증 오류 보완 후 재실행: `*BusinessCredentialHttpIntegrationTest` + `*Verification*` 158건, 실패 0·오류 0·skip 0. 앞선 470건과 중복 포함이며 합산하지 않는다.

## 커밋·푸시 전 추가 확인 (2026-09-18)

- origin fetch 성공, 최신 Develop `ce5efa93`. 작업 기준 `db944abb` 이후 6개 커밋은 README/시연 운영 문서와 Simulation CI 테스트 보완이며 이번 변경 경로와 직접 겹치지 않는다. 로컬 병합 권한이 없으므로 기준을 바꾸지 않고 발행한다. 최신 Develop 통합·전체 CI 검증 완료로 표시하지 않는다.
- 공개 계좌·수집 API 추가에 따라 OpenApiSpecTest를 재실행해 통과했다. `openapi-typescript`로 `frontend/src/shared/api/schema.d.ts`를 재생성하고 다시 생성해 동일함을 확인했다. 기존 JOB-03 설명 드리프트도 현재 Gateway 생성 결과에 포함된다.
- 생성 후 `tsc -b` 통과. 전체 oxlint는 오류 없이 통과하나 기존 Auth/Alert/AI 파일의 경고 4개가 남는다. 추가로 실행한 `--deny-warnings` 검사는 이 기존 경고 때문에 종료 1이며 실제 CI의 기본 lint 명령은 종료 0이다.
- 위 구현 검증의 Financial/Gateway/FE 테스트·build 결과는 앞선 구현 단계 결과다. 이번 발행 단계에 전체 테스트를 다시 실행했다고 표시하지 않는다.
