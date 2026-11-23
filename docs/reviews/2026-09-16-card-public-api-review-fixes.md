# CARD 공개 API 리뷰 보완 및 Develop 통합 검증

## 범위와 기준

- 작업 이슈: S15P21A308-300. 기존 MR 소스 `feature/be-card-public-api-S15P21A308-300`의
  `a6bedc773ac44dcf57970ef646b30c41115e448b`에서 격리 작업 폴더를 만들었다.
- 사용자 승인으로 Develop `e070616f1a6559f8175cc27533f5ee080cda4dc1`을 병합한다.
  여기에는 BE-018 Twin과 AI 결과·계획 설명이 포함되어 있다. 과거 임시 통합 작업 폴더의 커밋은 포함하지 않는다.
- 기존 리뷰 4건의 수정·테스트·문서·생성 타입이 범위다. MR 원격 병합·배포·Jira 상태 변경은 하지 않는다.

## 수정 및 재현 근거

| 항목 | 수정 전 | 수정 |
| --- | --- | --- |
| CARD-01 중첩 Schema | 공개 `effectType`·`valueUnit`·기간 범위가 없고 내부 레코드 필드가 노출됨 | 전용 DTO로 변환하고 직접 효과를 `effectSchemas`에 포함 |
| CARD-02/03 잘못된 효과 | null 요소, PATCH 비객체·잘못된 숫자·정수 범위 초과가 500 | 요청 경계에서 `400 VALIDATION_ERROR`; 서버 내부 오류를 일괄 400으로 바꾸지 않음 |
| Gateway OpenAPI | JsonNode 구현 속성이 타입으로 생성되고 201·202·204 누락 | 실제 공개 요청·응답 Schema와 성공 코드 명시, 프런트 타입 재생성 |
| 프리셋 페이지 | `page=2147483647&size=20`의 곱셈 오버플로우로 500 | long 계산·범위 제한 후 빈 페이지 반환 |

실패를 먼저 확인했다. 프리셋 신규 검증에서는 중첩 필드·일정 누락 2건과 큰 페이지 3건이 실패했고,
오버플로우가 없는 size=1 대조군은 통과했다. 입력 검증 신규 7건은 모두 기대 400 대신 500으로 실패했다.
OpenAPI 초기 6건도 실제 Spring `/v3/api-docs` 응답을 대상으로 실패를 확인한 뒤 수정했다.

독립 최종 리뷰에서 `autoPlace=false`의 동기 응답은 `optimizationId`를 생략하는데 OpenAPI는 필수로 선언한
문제 1건을 추가 확인했다. 필수 목록에서 제외하고 검색 시에만 존재함을 명시했다. 추가 계약 테스트도
실패를 먼저 확인한 뒤 7개 계약 테스트 전체 통과를 확인했다. 재검토에서 추가 P1/P2는 없었다.

## 보존한 의미

- `TOTAL`·`MONTHLY`·`PER_EXECUTION`과 증감 방향·분모를 보존한다. `UNRESOLVED`를 임의 확정하지 않는다.
- 입력 예시를 기본 금액으로 채우지 않는다. 전역 NON_NULL 설정에서도 `defaultValue=null` 및 미합의 범위의
  명시적 null을 유지한다. 미완성 카드 저장과 PATCH의 부재/null 구분은 기존 규칙을 유지한다.
- 업종 프리셋 제안·CARD-05·미지원 `SETTLEMENT_DELAY`/`DAY` CRUD는 구현했다고 간주하지 않는다.
- 계약 상태는 `REVIEW` 그대로다. 공개 API 생성 타입 변경은 프런트 화면의 실연동 완료를 뜻하지 않는다.

## Develop 통합

충돌 두 곳은 기존 V20과 Develop V21을 함께 검증하도록 해결했다.

- `ScenarioStorageMigrationTest`: 이전 마이그레이션 체크섬 보존 검사에서 신규 V20·V21을 모두 구분한다.
- `SimulationStorageMigrationTest`: V1 이후 V2~V21 20개 적용, 테이블 23개를 검증한다. V21은 컬럼 추가다.
- Develop 원본 `SimulationJobWorkerUserContextTest`가 신규 `PlanNarrationPort` 선택 인자를 누락해
  compileTestJava가 실패함을 확인했다. 프로덕션 클래스·해당 테스트가 원격 Develop과 동일함을 먼저
  대조한 뒤 테스트 생성자에 `Optional.empty()`만 추가했다. 실제 작업자 동작은 바꾸지 않았다.
- 이번 리뷰 수정은 새 마이그레이션·SQL 변경을 추가하지 않는다. 기존 V20과 병합된 V21을 보존한다.

## 검증 환경과 명령

JDK 21.0.12.1, Gradle 8.14.4, Node 24.19.0, Docker PostgreSQL/Testcontainers를 사용했다.
Gradle 빌드 결과는 작업별 외부 디렉터리로 분리하고 Java/테스트 인코딩을 UTF-8로 명시했다.
외부 init script는 빌드 위치·인코딩·병렬 수만 설정하며 테스트를 제외하거나 단언을 바꾸지 않는다.

```text
./gradlew --offline --no-daemon --console=plain --max-workers=2 --rerun-tasks \
  -I <검증용 init> :gateway-api:test :simulation-service:test \
  :gateway-api:bootJar :simulation-service:bootJar
node node_modules/openapi-typescript/bin/cli.js ../backend/gateway-api/build/openapi.json -o src/shared/api/schema.d.ts
node node_modules/typescript/bin/tsc -b --force
node node_modules/vitest/vitest.mjs run
node node_modules/vite/bin/vite.js build
git diff --check
```

## 최종 결과 — 2026-09-16 13:19 KST

| 검증 | 실제 결과 |
| --- | --- |
| Simulation 전체 | 227 suites · **1,294건**, 실패/오류/생략 0 |
| Gateway 전체 (마지막 선택 필드 수정 후 재실행) | 34 suites · **336건**, 실패/오류/생략 0 |
| 두 서비스 bootJar | 성공 |
| 프런트 전체 Vitest | 56 files · **637건**, 실패 0 |
| 최종 OpenAPI 재추출 → 타입 재생성 → `tsc -b --force` | 성공. 공개 필드·성공 코드·선택 optimizationId 컴파일 단언 포함 |
| 새 타입 단언 파일 대상 oxlint · Vite 빌드 | 성공 |
| 공개 카드 명세 JSON 20블록 파싱 · diff 공백 검사 | 통과 |

서버 전체 실행은 `--rerun-tasks`로 새로 수행했다(두 서비스 4분 38초, 이후 Gateway 1분 7초).
중간 집중 테스트를 전체 수에 다시 더하지 않았다. DB 마이그레이션·멱등성·동시성·카드 저장 검증도 포함한다.
프런트에서는 JSDOM scrollTo 미구현 안내와 번들 500kB 초과 경고가 있었으나 테스트·빌드는 성공했다.

## 문서 정합성과 제한

- 변경 문서: 공개 CARD·내부 Simulation API, 해당 미병합 Spec의 후속 검토 기록, CURRENT_STATE, 이 검증 기록.
- FR/NFR/BR·통합 요구사항·ERD·이벤트 계약·고정 아키텍처는 이번 리뷰 수정에서 변경하지 않는다.
  기존 공개 계약 구현을 복구하는 작업이며 새 제품 요구·계산식·스키마·이벤트를 만들지 않기 때문이다.
  Develop에서 가져온 변경은 별도로 보존한다.
- 두 서비스와 인증까지 함께 실행한 실제 브라우저 E2E·배포·원격 CI는 미실행이다. MockMvc/HTTP 전송 검사와
  DB 통합 테스트를 실제 프런트 연결 완료로 표현하지 않는다.
- Jira 300은 실제로 FE-010 이슈다(이번 확인 시 담당 박상은·In Progress). 기존 Spec의 백엔드 분리 범위를
  따랐으며, 이 수정만으로 FE-010 전체 인수조건이 완료되었다고 판단하지 않는다. 병합 자동화의 Done 처리에 주의한다.
