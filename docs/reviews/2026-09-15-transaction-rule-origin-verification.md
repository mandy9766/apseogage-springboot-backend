# 기존 사용자 분류 규칙 출처 보완 검증

## 범위와 기준

- 작업: `S15P21A308-426`, MR !101의 기존 사용자 규칙 출처 오표시 수정.
- 기준 커밋: `fb13b8897e2f46c0f7309e24f94f10a4b199f405`.
- 브랜치: `feature/be-transaction-classification-rules-S15P21A308-426`.
- 커밋 전 재조회에서도 MR 원격은 `fb13b889`, Develop은 `66d14ab5`였다. MR이 포함한 `416e1fe0` 이후 Develop 차이는 공통 PublicId 주석 4개이며 이 브랜치에 별도 병합하지 않았다.
- 사용자는 수정·커밋과 별도 worktree 사용을 승인했다. 푸시·MR 병합은 이번 범위가 아니다.
- 관련 기준: FR-NORM-008·010, BR-004, NFR-007·026, TX-03·04 / FIN-I17·18.

## 변경

V1의 `MERCHANT`, `DESCRIPTION`, `AMOUNT_RANGE`는 사용자 규칙의 적용 대상이다.
`RuleType.fromColumn()`이 이를 `USER_INPUT` 생성 주체로 반환하도록 고쳤다.
저장소는 원래 `rule_type` 문자열을 유지하고 응답용 생성 주체를 별도로 파생한다.

되돌리기 조건은 기존과 동일하다: 원래 저장값 `USER_INPUT` + `ACTIVE` + 매장 범위.
V1 사용자 규칙은 매장이 있더라도 복원 근거를 보장할 수 없어 되돌리지 않는다.
사업장 공통 규칙·비활성 규칙·시스템 규칙 제한과 거부 시 무변경 동작도 유지한다.

TX 명세, 내부 Financial 명세와 미병합 작업 Spec을 함께 맞췄다.
응답 필드·Enum·경로·오류 코드, 기존 DB 행, V1~V8 마이그레이션은 변경하지 않았다.
V8의 잘못된 과거 컬럼 주석은 checksum 보존을 위해 그대로 두고 Spec에서 명시적으로 정정했다.

## 직접 실행한 검증

Windows Java 21.0.12 / 캐시된 Gradle 8.14.4를 사용했다. 외부 금융망 실호출 태스크는 실행하지 않았다.
로컬 한글 경로에서 테스트 클래스 로딩 오류가 있어, 저장소 밖 init script로 빌드 출력만
`C:/Users/SSAFY/AppData/Local/Temp/codex-mr101-origin-fix/` 아래로 옮겼다. 저장소 빌드 설정은 그대로다.

### 수정 전 재현

```text
:financial-service:test --tests '*RuleTypeTest' --tests '*ScopeTokenTest' --rerun-tasks
14개 중 기존 ScopeToken 11개 통과, 신규 출처 재현 3개 실패.
MERCHANT / DESCRIPTION / AMOUNT_RANGE 모두 USER_INPUT 기대에 MERCHANT_RULE을 반환.
```

### 수정 후 단위·회귀·아키텍처·빌드

```text
:financial-service:test --tests '*transaction.domain.*' \
  --tests '*ClassificationRuleOriginTest' --tests '*pattern.domain.*' \
  --tests '*ArchitectureRulesTest' :financial-service:bootJar --rerun-tasks
166 tests / failures 0 / errors 0 / skipped 0, BUILD SUCCESSFUL (1분 7초).
```

- 신규 출처 변환 3개 + 실제 저장값 매퍼·조회·응답·되돌리기 거부 22개.
- 기존 ScopeToken 11개 + 반복 탐지/분류 도메인 125개 + 아키텍처 5개.
- 신규 22개 검증은 DB/JDBC 경계를 대체한다. 실제 PostgreSQL/HTTP 통합 검증과 구분한다.
- 기존 승급 테스트·컨트롤러 회귀 테스트의 잘못된 출처 기대값도 보완했으며 테스트 소스 컴파일을 통과했다.
- 신규 테스트 작성 중 중첩 Mockito stubbing 오류가 있었고, 실제 매핑 결과를 먼저 구한 뒤 stubbing하도록 고쳐 위 재실행에서 해소했다.
- 기존 deprecated API·JVM class-sharing 경고는 남아 있다.

### DB 통합 검증

```text
:financial-service:test --tests '*TransactionClassificationStorageMigrationTest' \
  --tests '*TransactionClassificationReviewRound3Test*' --rerun-tasks
22 tests / failures 0 / errors 0 / skipped 0, BUILD SUCCESSFUL (1분 2초).
```

Testcontainers가 Windows Npipe의 실행 중인 Docker 엔진을 발견해 `postgres:17.11`을 기동했다.
V1 → V8 승급·기존 데이터 보존·출처 매핑·마스킹·페이지 크기·범위 토큰을 실제 DB로 검증했다.
Docker CLI가 PATH와 일반 설치 경로에 없다는 사실만으로 엔진 부재를 판단하지 않았다.
컨트롤러는 Spring 테스트 컨텍스트에서 직접 호출하며 공개 HTTP/브라우저 검증은 아니다.

### 문서·리뷰

- TX 명세 JSON 예시 9개 파싱 통과. 파싱만으로 모든 계약을 검증했다고 주장하지 않는다.
- 독립 코드 리뷰: 차단할 코드 결함 없음. Spec 개정 이력의 표 연결 서식을 지적받아 수정했다.
- 고정 아키텍처·ERD·schema ownership·Event 계약 및 마이그레이션 파일은 diff가 없다.

### 최종 묶음 재실행

```text
:financial-service:test --tests '*transaction.*' \
  --tests '*TransactionClassificationStorageMigrationTest' \
  --tests '*pattern.domain.*' --tests '*ArchitectureRulesTest' \
  :financial-service:bootJar --rerun-tasks
237 tests / failures 0 / errors 0 / skipped 0, BUILD SUCCESSFUL (1분 46초).
```

실제 PostgreSQL 기반 거래 분류 통합·동시성·HTTP 경계·규칙 확보·V1 승급 검증까지 포함한다.
HTTP 경계는 테스트 컨텍스트 검증이며 공개 Gateway/브라우저 실행과 구분한다.
앞선 166개·22개 실행과 겹치므로 테스트 수를 합산하지 않는다. 최종 보고 수치는 **237개**다.
Financial bootJar와 최종 `git diff --check`도 통과했다.

## 변경하지 않은 범위

- 요구사항 정의서/FR·NFR·BR: 기존 사용자 출처·권한·되돌리기 의도를 복원하는 수정이므로 제품 요구사항을 바꾸지 않았다.
- ERD/마이그레이션/소유권/Event: 스키마·소유·비동기 계약 변경이 없다. 공유 DB나 운영 데이터를 수정하지 않았다.
- Gateway·프론트·UI: 내부 응답 의미의 한정된 오류 수정이다. 새로운 공개 경로나 화면 연동을 추가하지 않았다.
- Jira 상태·원격 MR·배포·외부 금융 API: 변경하거나 실행하지 않았다.
- 전체 백엔드/프론트 테스트 및 실제 브라우저 검증을 이번 선택 검증으로 대체하지 않는다.
