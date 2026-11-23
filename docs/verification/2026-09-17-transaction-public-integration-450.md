# S15P21A308-450 · TX-01~05 구현·연결 검증

요구사항: FR-NORM-001·002·008·009·010·011, FR-DATA-013, NFR-006·011.
기준: Develop `45a9b88a`, 로컬 `feature/be-fe-transaction-integration-S15P21A308-450`.
2026-09-17 사용자가 TX-01 저장 종류 코드 공개 설계안을 승인했다. 커밋·푸시·MR·Jira 상태 변경은 하지 않았다.

## 구현

- Financial TX-01: 사업장·매장 범위, KST 기간, 분류/제외/검색 필터, 페이지와 전체 필터 집계.
  동일 읽기 트랜잭션에서 목록·집계를 조회한다. 원본/반복 패턴 조인도 소유 범위를 제한한다.
  반복 패턴 연결이 여러 개여도 거래를 중복하지 않는다. 마지막 포함 Twin 버전은 같은 매장만 사용한다.
- Gateway TX-01~05: Auth의 사용자·사업장·매장 매핑을 재사용하며 검증한 내부 문맥만 전달한다.
  공개 응답을 필드별 검증·구성하고 숫자 매장 ID는 검증 후 공개 ID로 바꾼다.
  잘못된 성공·비JSON·리다이렉트·타임아웃은 503, 승인된 400/404/409 오류는 표준 문구로 반환한다.
- 기존 TX-02~05 저장/규칙/되돌리기 구현을 재사용하고 nullable 키만 명시했다.
- FE `#transaction-review`: 실제 목록, 제외 거래 포함, 검색·페이지 이동, 한글 종류 표시,
  단건 변경·일괄 대상/표본 확인·scopeToken 저장, 규칙 페이지/되돌리기 연결.
  변경한 축만 PATCH하며 메모 삭제는 빈 문자열로 보낸다. 범위 변경 시 화면 상태를 초기화한다.
  409 재확인·불확실한 쓰기 응답 재조회·늦은 응답 폐기를 처리한다.
- REC의 `#twin-review`를 보존하고 화면에 별도 진입 버튼을 유지했다.
  기존 620px 모달 제목·거래처 카드·선택 버튼·두 개의 하단 버튼 구성을 따랐다.
  category12, 제외 사유, 실제 대상 확인은 승인 데이터 계약에 맞춰 표시한다.

## 구현 단계 실행 결과 (이전 실행)

| 범위 | 결과 |
| --- | --- |
| Financial `TransactionListHttpBoundaryTest` + `TransactionClassification*Test` | 실제 PostgreSQL, **79건 통과**. 목록 8건 포함 |
| Gateway `TransactionGatewayTest` | 실제 로컬 하류 HTTP 서버 기반 **21건 통과** |
| Gateway `OpenApiSpecTest` | **1건 통과**, 필수 nullable·원본 종류 enum·메모 길이 확인 |
| Auth/Financial/Gateway bootJar | 빌드 통과 |
| 프런트 전체 Vitest | **68파일·803건 통과**, 실패 0 |
| 최종 표시 정리 후 TX + PrototypeV7App 집중 회귀 | **53건 통과**, 전체 803에 추가 합산하지 않음 |
| TypeScript | 통과 |
| oxlint / Vite build | 통과. 기존 타 기능 lint 경고 3건·큰 번들 안내 유지 |
| OpenAPI → `frontend/src/shared/api/schema.d.ts` | 생성 성공, `twinVersion: number \| null` 등 확인 |
| 실제 Auth → Gateway → Financial HTTP | 일회용 PostgreSQL/Redis 및 합성 fixture에서 **70개 assertion 통과** |
| 브라우저 | 실제 로그인·사업장 선택·목록·2건 대상 확인·일괄 저장·규칙 되돌리기 확인 |

실제 브라우저에서 “2건을 저장했습니다. 분석 갱신이 필요합니다.”와
“2건을 되돌렸고 0건은 이후 수정되어 유지됩니다.”를 확인하고 목록 재조회 결과까지 확인했다.
테스트용 JVM/Vite와 작업 라벨·컨테이너 ID가 일치하는 일회용 DB만 종료했다.

Gradle은 Java21 및 기존 UTF-8 컴파일 init을 사용했다. Windows 한글 작업 경로 때문에
daemon에는 `-Dfile.encoding=MS949`를 지정하고 소스/테스트 I/O는 UTF-8로 유지했다.
초기 실패는 없는 신규 클래스(RED), 실행 디렉터리/오프라인 의존성, 테스트의 Jackson2 주입,
테스트 fixture 잔여 FK 문제였다. 수정 후 위 최종 결과를 확인했으며 실패 기록을 성공으로 집계하지 않았다.

재현 명령의 핵심 task:

```text
:financial-service:test --tests '*TransactionListHttpBoundaryTest' --tests '*TransactionClassification*Test'
:gateway-api:test --tests '*TransactionGatewayTest' --tests '*OpenApiSpecTest'
:auth-service:bootJar :financial-service:bootJar :gateway-api:bootJar
vitest run
tsc -b
oxlint
vite build
```

로컬 증거는 작업 폴더 `.superpowers/tx450-final-backend.log`, `tx450-final-financial.log`,
`tx450-final-ui.log`, `tx450-final-vitest.json`, 모듈별 `build/test-results/test`에 있다.
실제 HTTP 결과는 상위 작업 공간 `.codex-tmp/tx450-public-integration/http-tx-results.json`이다.
해당 디렉터리의 `state.json`·JAR·서비스 로그는 로컬 실행용이며 저장소 발행 대상이 아니다.

## 2026-09-17 커밋 전 추가 검증

- 최신 원격 Develop `6dd16f22`를 fetch하고 Seed 디렉터리·원격 Seed 브랜치를 확인했다.
  Seed는 여전히 1.0.0만 존재한다. 사용자는 **Seed 인수 미완료 명시 후 검증·커밋·푸시**를 승인했다.
- `TransactionTwinPropagationTest`를 추가하고 실제 격리 PostgreSQL/Redis에서 실행했다.
  Financial HTTP PATCH → 실제 TwinVersionWriter 갱신 → HTTP Twin/부분 기본 예상 조회로 확인했다.
  분류 UNKNOWN → MATERIAL_COST가 새 Snapshot에 복사되고, 미분류 수가 0이 된다.
  분석 제외 후 새 버전의 거래 수는 0, 근거가 없어진 현금 지출은 null이다.
  제외 해제 후 7,300원 지출이 복원된다. 버전 1·2의 Snapshot/진단/기본 예상은 그대로이며,
  입력 변화 없는 재갱신은 버전을 만들지 않고 원본 거래도 삭제하지 않는다.
- 이번 Financial 회귀는 **80건 통과**(위 전파 테스트 1건 포함), 실패·오류 0이다.
- 프런트 전체 **803건**, TypeScript, oxlint, Vite build를 재실행해 통과했다.
  기존 타 기능 lint 경고 3건과 큰 번들 안내는 유지된다.
- Gateway 계약 검사는 최초 호출 시 UP-TO-DATE였으므로 별도 `--rerun`으로 재실행했다.
  **22건 통과**(Gateway 21 + OpenAPI 1), 실패·오류 0이다.
- 증거: `.superpowers/tx450-publish-verification.log`, `tx450-publish-gateway.log`,
  `tx450-publish-vitest.json`, `tx450-publish-build.log`, 각 모듈 JUnit XML.
  로컬 로그·실행 credential은 커밋에 포함하지 않는다.

## 남은 인수 조건

- **Seed 1.1.0 인수 미완료**: 준비된 실제 Seed가 없다. 합성 fixture를 1.1.0으로 바꾸어 보고하지 않는다.
- 새 Twin의 Snapshot·진단·부분 기본 예상 반영은 위 서비스 통합 테스트로 확인했다.
  공개 Gateway → 비동기 Job/Worker → FE 분석 화면 전체 E2E와 Engine/AI 소비 결과는 아직 미검증이다.
  자동 재평가는 켜지 않았고 UI는 `twinRebuildRequired`를 분석 갱신 필요로만 표시한다.
- 이전 실제 HTTP 70 assertions·브라우저 검증은 이번에 재실행하지 않았다.
- 원격 CI·배포 검증은 미실행이다. Jira Done과 MR 생성·병합은 하지 않는다.
- 최신 Develop 변경은 병합하지 않았다. 작업 기준은 `45a9b88a`이며 최신 통합본 검증은 별도다.

## 문서·병렬 작업 보존

TX 문서, 내부 Financial 목록 계약(FIN-I30), 신규 Spec/계획, CURRENT_STATE, 생성 타입을 맞췄다.
원본 ERD·마이그레이션·Event·고정 아키텍처·완료된 426 Spec은 변경하지 않았다.
병렬 기본 예상 259/448 및 다른 FE 작업 폴더를 수정하지 않았다.
Develop FIN-I28은 감사 추적에서 사용 중이다. 병렬 259 초안의 같은 ID 사용은 별도 조정이 필요하며
이번 목록 계약은 충돌을 피하여 FIN-I30을 사용했다.
