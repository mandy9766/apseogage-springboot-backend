# FE-007 / S15P21A308-274 정산·입금 대사 구현·검증

## 기준과 변경 범위

- 기준: origin/Develop `d5486f97`, 별도 worktree `fe274-settlement-integration`.
- 브랜치: `feature/fe-settlement-integration-S15P21A308-274`.
- Jira FE-007 및 FR-REC-001~008, SET-01~04, 실제 BE-017(#270) Financial 구현을 대조했다.
- 사용자 요청으로 검증 후 이 브랜치에 커밋·푸시한다. MR 생성·병합 및 Jira 직접 변경은 하지 않는다.
  Financial/DB/마이그레이션/자동 재평가 설정은 변경하지 않았다.

## 구현

1. Gateway SET-01~04를 FIN-I32~35에 연결했다. 인증된 권한에서 내부 사용자·사업장·매장 ID를 얻는다.
   임의 내부 헤더는 전달하지 않고 타 사업장/매장 요청은 404로 차단한다.
2. 공개 DTO를 명시적으로 투영하고 필수 키·null·금액 안전 정수·날짜·상태·후보 점수를 검증한다.
   내부 PK/계좌 정보/내부 Location/제공자 오류 메시지를 공개하지 않는다.
3. 월별 동결 거래와 거래 분류 화면에서 현재 정산·입금 대사로 진입한다. 새 주 메뉴는 없다.
   기존 프로토타입의 돈 흐름 탭·4개 요약·표·필터·상세 모달을 재사용했다.
4. 정산 현황과 대사 보정은 별도 조회다. 공통 연결 ID가 없어 날짜/금액으로 임의 조인하지 않는다.
   기간은 매출일 기준이며 대사 보정은 전체 기간이다. 서버 전체 목록을 로컬에서 8건씩 표시한다.
5. 후보를 명시적으로 선택하고 필요 사유를 입력해 연결한다. 미확정 연결은 해제 후 후보를 다시 조회한다.
   통신 실패 시 같은 UUID/본문으로 재확인하며, 가게/사용자 변경은 이전 화면·응답을 격리한다.
6. 해제 응답 유실 뒤 같은 요청이 404로 돌아오면 오래된 확인 창을 닫고 현재 목록을 조회한다.
   이번 요청이 삭제했다고 단정하지 않고 변경/부재와 새 분석 필요성을 안내한다.
7. 보정 뒤 현재 목록을 무효화하고 새 Twin 분석 필요를 안내한다. 동결 Twin 근거를 덮어쓰거나 자동 분석하지 않는다.
   기존 분석이 SUCCEEDED이면 사용자가 '현재 자료로 새 분석 시작'을 눌러 `USER_CONFIRMATION`으로 접수할 수 있다.
   재접수 사유와 키는 세션에 함께 보존하고 기존 INITIAL 키도 호환한다.
8. OpenAPI와 생성 타입을 갱신했다. 기존 scenario-list GET의 두 핸들러를 합친 문서가 없는 JsonNode 참조를
   oneOf에 넣어 전체 타입 생성을 막았다. 그 목록의 문서만 실제 ObjectNode/Map 공통인 free-form object로 보정했다.
   런타임 시나리오 계약/라우팅은 바꾸지 않았다. 생성 타입에는 Develop에 이미 병합됐지만 이전 생성물에 없던 경로도 반영된다.

## 직접 검증

| 검증 | 결과 | 경계 |
| --- | --- | --- |
| 프런트 전체 Vitest | 96개 파일, 1,127건 통과 | 실제 컴포넌트/어댑터, HTTP 응답은 fixture |
| Gateway 전체 테스트 | 530건 통과, 실패·오류·skip 0 | 기존 Redis Testcontainers OpenApiSpecTest 및 ArchUnit 포함 |
| Financial 전체 테스트 | 1,947건 통과, 실패·오류·skip 0 | PostgreSQL/Redis 통합, 대사 연결·해제·범위 격리 및 ArchUnit 포함 |
| 타입 검사·프런트 빌드 | 통과 | Vite 기존 큰 번들 경고 유지 |
| Gateway bootJar | 통과 | 런타임 DB 통합의 대체 증거 아님 |
| 변경 FE 파일 lint | 경고·오류 없음 | 전체 lint는 기존 다른 기능 경고 4건, 종료 코드 0 |
| OpenAPI → TypeScript | 통과, 반복 생성 해시 동일 | 실제 Spring 문서 경로, 문서 전용 테스트에서 Redis mock |
| git diff --check | 통과 | 줄끝 변환 경고는 공백 오류 아님 |
| 브라우저 | 1280×900 / 390×844 확인 | 합성 자료 전용 임시 페이지, 서버·DB 통합 아님 |

Gateway 테스트는 실제 RestClient가 로컬 HTTP fixture를 호출한다. 인증 권한 조회는 mock이며
실제 로그인/Financial/PostgreSQL까지 연결한 E2E로 세지 않는다.

브라우저에서 정산 요약·차이/시차 상세·후보 선택·사유 입력·연결 후 재조회 및 새 분석 안내를 확인했다.
모바일 모달, 두 열 요약, 표의 가로 스크롤 구조를 확인했다. 접근성 테스트로 모달 닫기 후 초점 복귀도 검증했다.
시각 검증용 HTML/TSX 및 서버는 종료·제거했고 합성 자료 코드는 제품에 남기지 않았다.

재현 후 고친 테스트: 최초 공개 경로 404, 재분석 버튼 부재, 초기 분석 사유 오전달,
해제 응답 유실 후 404 복구, 모달 초점 복귀. 각 실패를 먼저 확인한 뒤 수정·재실행했다.

### 실행 명령

```powershell
# frontend (Node 24)
node node_modules/vitest/vitest.mjs run
node node_modules/typescript/bin/tsc -b
node node_modules/vite/bin/vite.js build
node node_modules/oxlint/bin/oxlint
node node_modules/openapi-typescript/bin/cli.js ../backend/gateway-api/build/openapi.json -o src/shared/api/schema.d.ts

# 저장소 루트 (JDK 21)
./gradlew.bat -I <로컬-init-script> :gateway-api:test :financial-service:test :gateway-api:bootJar --console=plain
```

이 Windows 환경에서는 한글 경로의 테스트 클래스 로딩 문제를 피하려고 로컬 전용 Gradle init script로
빌드 출력만 영문 임시 디렉터리로 지정했다. 최종 검증은 로컬 init script의 `tasks.withType(Test).configureEach { maxHeapSize = '2g' }`를 적용했다.
소스·저장소 빌드 설정은 바꾸지 않았다. 기본 test 태스크가 제외하는 외부 실호출 `external-write`는 실행하지 않았다.

## Docker 복구와 재검증 (2026-09-17)

- Docker Desktop 4.91.0 시작 로그에서 `sailor-ingest.sock`, `engine.sock`의 stale rename 실패를 확인했다.
- Docker 프로세스만 종료하고 `Docker/run` 및 소켓 하나만 들어 있는 `docker-secrets-engine` 폴더를
  같은 상위 경로의 `*.backup-fe274-20260917-*`로 이동한 뒤 재시작했다. 개별 engine.sock 이동은 실패하여
  폴더 단위 백업으로 전환했다. 파일 삭제·공장 초기화·볼륨 삭제·WSL 배포 삭제는 하지 않았다.
- Docker 서버 29.8.0 응답 및 PostgreSQL/Redis Testcontainers 기동을 확인했다.
- 복구 전 시작한 전체 백엔드 검증은 Docker 연결 실패로 실패했다. 이 결과를 통과로 취급하지 않고
  복구 후 새 테스트 프로세스에서 동일 명령을 다시 실행했다.
- 첫 복구 후 실행에서 Gateway 530건은 통과했으나 Financial 테스트 JVM이 `OutOfMemoryError: Java heap space`로
  중단됐다. 제품 assertion 실패와 구분하며, 로컬 init script에서 테스트 JVM 최대 heap만 2GB로 올려 재실행했다.
  저장소 Gradle/CI 설정은 변경하지 않았다.
- 최종 명령은 `BUILD SUCCESSFUL`(6분 6초), Gateway 530건·Financial 1,947건 모두 실패·오류·skip 0이다.
  대사 명령 DB 테스트 21건, 범위 격리 DB 테스트 8건, 내부 컨트롤러 12건도 포함된다.
- 프런트 전체 96개 파일/1,127건, 타입 검사·빌드·lint를 재실행해 통과했다. 기존 lint 경고 4건과 번들 경고는 유지된다.

## 실제 로그인·대사·새 Twin 통합 검증 (2026-09-17 후속)

- 구현 커밋 `7ae4eaca`에서 기존 `:financial-service:baselineE2e`를
  `-PbaselineE2eHoldSeconds=1800`으로 실행했다. 실제 Auth/Gateway/Financial/Simulation 프로세스와
  PostgreSQL/Redis/Kafka Testcontainers를 사용했다. 외부 금융·본인인증은 호출하지 않고 격리 합성 계정·자료만 사용했다.
- 자동 테스트 1건 실패·오류·skip 0, `BUILD SUCCESSFUL`(10분 41초). 브라우저 수동 검증은 이 1건에 포함되지 않는다.
- Vite에서 실제 Gateway를 프록시하고 로그인 폼으로 로그인했다. 거래 확인 → 정산·입금 대사 → 후보 선택·사유 입력 →
  연결·해제·재조회 → 새 분석 확인 → 현재 자료로 새 분석 시작 → 분석 결과 화면까지 실제 공개 API로 확인했다.
- 예정 97,500원 / 실제 97,400원 / 화면 차이 -100원 / 시차 2일을 확인했다.
  DB의 수동 연결은 `MANUAL/MATCHED`, 차이 절댓값 100원이었다.
- 자동 매칭이 조회와 수동 연결 사이에 먼저 처리한 경우 서버가 충돌을 반환했고 UI도 실패를 표시했다.
  새로 조회한 미확정 연결을 화면에서 해제하고 수동으로 다시 연결해 성공했다.
- 새 작업은 `USER_CONFIRMATION → USER_CORRECTION`, `SUCCEEDED`, Twin 버전 3이었다.
  버전 3 동결 거래에서 EXPECTED 97,500원은 `affects_cash_balance=false`, OBSERVED 97,400원은 true였다.
  사용자의 명시적 실행으로 생성했으며 자동 재평가는 활성화하지 않았다.
- 공개 baseline API로 버전 2·3 모두 계산 성공과 월별 12건을 확인했다. 기존 버전 2의 최종 잔액 334,000원·
  최소 유지 잔액 999원은 유지됐고, 새 버전 3은 변경된 설정 2,222원을 반영했다. 전체 과거 JSON의 동일성까지
  보정 후 재비교한 것은 아니며, 이번 추가 확인은 이 값들과 버전 3 동결 거래에 한정한다.
- 처음 넣은 입금 96,500원은 기존 후보 금액 허용 범위 밖이라 후보가 나오지 않았다. 격리 자료를 97,400원으로
  조정해 기존 허용 흐름을 검증했으며 제품의 후보 규칙은 바꾸지 않았다. 큰 차액의 임의 수동 연결은 검증 성공으로 세지 않는다.
- 검증 종료 후 테스트 소유 서비스·컨테이너와 Vite를 종료했다. 실사용 데이터·설정은 변경하지 않았다.

## 아직 검증하지 못한 것 / 제품 범위 한계

- 기존 Docker 차단과 Redis Testcontainers `OpenApiSpecTest` 실패는 위 재검증에서 해소했다.
  실제 로그인·Gateway→Financial→PostgreSQL 왕복은 위 후속 검증에서 확인했다. 원격 CI와 배포 환경은 미검증이다.
- 현재 제공자는 CARD 정산 예정만 제공한다. 독립 미대사 입금/분할·합산 대사/배달 정산 예정은 미지원이다.
  기존 OI-055·068의 제공자 한계를 화면에서 숨기거나 가짜 데이터로 채우지 않았다.
- 제공자는 수수료와 기타 공제를 나누지 못해 `feeAmount=0`, 공제 전액을 `deductionAmount`로 준다.
- 대사 보정→접수→Worker/새 버전 완료는 통과해 이 미검증 사유로 Draft를 유지할 필요는 없다.
  전체 FR-REC 완료나 즉시 병합 승인과는 다르며, 제공자 한계·원격 CI·리뷰 승인은 별도로 확인한다.
