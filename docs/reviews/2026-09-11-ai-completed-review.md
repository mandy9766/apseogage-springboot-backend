# 고대영 완료 이슈 검토 기록

검토일: 2026-09-11. 기준: `origin/Develop`의 `0312796`.
수정 브랜치: `fix/ai-twin-version-id-S15P21A308-421`. Jira: `S15P21A308-421`.
설계 기록: [완료된 AI 연동 결함 정정](../specs/2026-09-11-ai-completed-review.md).

## 범위와 현재 상태

로그인된 Jira에서 고대영으로 필터링해 완료 11건을 확인했다. 아래는 완료 이슈에 대한 코드·계약·로컬 테스트 검토이며 실운영 검증을 의미하지 않는다.

| Jira (S15P21A308-) | 완료 범위 | 검토 근거 / 결과 |
|---|---|---|
| 340 | 읽기 전용 Tool Gateway | allowlist·scope·기준 버전·실패 처리와 ReadToolIntegrationTest. 결과 조회 결함 수정 |
| 391 | 질의 컨텍스트·동기 응답 | QueryContextService/Controller, ChatQuestionController, ChatAnswerService 테스트. 응답 예산 보완 |
| 404 | 진단 요약 | TwinReadToolIntegrationTest, DiagnosticsSummaryServiceTest. Financial 수치 기반 생성·fallback 확인 |
| 407 | 계약 CI 복구 | OpenAPI 생성 결과와 프런트 schema.d.ts 일치, AI 공유 계약 parity 통과 |
| 408 | Internal REST·읽기 도구 연결 | FinancialContextController/Reader, StoreFinancialReadToolWiringTest 및 HTTP 클라이언트 테스트 |
| 409 | 요약 조립·숫자 검증 | SummaryVerifierTest, DiagnosticsSummaryServiceTest. 불일치 폐기 및 수치 보존 확인 |
| 413 | 서비스 Flyway V1 재구성 | 백엔드 PostgreSQL 통합 테스트를 통한 스키마 기동·쿼리 확인. 운영 기존 DB 마이그레이션은 검증 대상 아님 |
| 414 | 요약 Controller·내부 문맥 헤더 | DiagnosticsSummaryControllerTest, FinancialContextControllerTest |
| 415 | AI Service LLM·문장 생성·챗봇 Controller | Python 제공자 MockTransport·API 테스트, Java 챗봇 테스트. 비정상 제공자 응답 처리 수정 |
| 417 | AI 빈 배선·SCENARIO_READ 출처 키 | AiServiceWiringTest의 실제 YAML/compose 속성 검증 및 ReadToolIntegrationTest |
| 419 | 프런트 테스트 timeout | npm ci 후 전체 360개 테스트 통과 |

진행 중인 294(시뮬레이션 설명), 341(검증·redaction·감사 로그)은 새 작업을 진행하지 않았다. Develop에 이미 합쳐진 부분은 기존 회귀 테스트에 포함된다. 294 브랜치는 보존하고 Develop에서 수정 브랜치를 분리했다. 미착수 392/393/394/420 및 외부 상권 어댑터 등은 구현하지 않았다.

## 수정한 결함과 결정

1. **Twin 번호/PK 혼용:** 공개 번호 14와 내부 PK 1400을 분리하자 기존 조회 테스트가 실패했다. 원인은 `twin_version_id` 라는 같은 이름이 `simulation_job`(공개 번호)과 `simulation_run`(내부 PK)에서 다른 번호 체계라는 점이다. **`simulation_job` 으로 JOIN** 해 공개 번호를 읽는다 — 마이그레이션도, Financial 재호출도 없다.
   - 초안은 `FIN-I01` 을 다시 호출해 PK 를 얻는 방식이었으나 채택하지 않았다. 챗봇 응답마다 왕복 1회가 붙고, 예산 안에 새 실패 모드가 생기며, `AI-06` 의 역방향(PK→번호)은 해결하지 못한다.
   - **같은 결함이 `AI-06` 결과 설명(`ResultExplanationReader`, 294)에도 있었다.** 내부 PK 를 `basis.twinVersion` 으로 내보내고 있었고 같은 JOIN 으로 함께 고쳤다. 그쪽은 SQL 통합 테스트가 아예 없어 결함이 통과했다 — `ResultExplanationReaderIntegrationTest` 를 신설했다.
2. **월별 데이터 누락:** 조회의 `MONTH`를 엔진이 저장하는 `MONTHLY`로 정정했다. fixture도 실제 저장값을 사용한다.
3. **잘못된 제공자 응답이 500으로 누출:** 숫자·배열·객체 content와 깨진 외부 JSON/인코딩 5건을 재현했다. 기존 `LlmSchemaError`(422)로 정규화하며 본문을 오류 메시지에 싣지 않는다.
4. **응답 예산:** 남은 5초로 연결 2초+읽기 20초 호출을 시작할 수 있었다. 검증 여유까지 24초가 있을 때만 생성/재생성한다. 생성이 예산을 넘긴 경우 성공 응답 대신 기존 503으로 처리한다. 재생성은 최대 1회이며 시간이 부족하면 수행하지 않는다. HTTP timeout은 전체 요청의 강제 취소 장치가 아니므로 느린 분할 전송 등 엄밀한 wall-clock 제한은 별도 과제로 남는다.

## 동료가 참고할 연동 조건

- 챗봇은 Backend가 허용한 도구 중 질문에 필요한 도구만 선택·실행한다. 세 데이터를 항상 일괄 조회하지 않는다. 이번 수정의 FIN-I01도 SIMULATION_RESULT_READ가 선택될 때만 호출한다.
- 대화 저장소를 추가하지 않았다. 현재 서버는 질문마다 동기 응답하며, 이전 대화의 숫자를 외부 LLM에 재전송하지 않는 기존 정책을 유지한다.
- 프로토타입의 진단·시뮬레이션 요약·챗봇 화면은 제품 의도를 확인하는 참고다. 화면 모형과 실제 API 연동 완료는 구분한다. 프런트 챗봇 실연동(393/394), 외부 상권 어댑터는 여전히 후속 업무다.
- 결과 Tool은 FIN-I01의 고정 Twin Snapshot 조회가 가능해야 한다. 요청 번호와 응답 버전 및 매장 검증은 기존 RestTwinSnapshotClient가 담당한다. 조회 실패는 도구 비가용 처리이며 다른 Twin으로 대체하지 않는다. 현재 전체 Snapshot을 받아 PK를 얻으므로 왕복 1회와 Snapshot 파싱 비용이 추가된다.
- 금융 매출/현금흐름의 구분과 준비 상태는 Financial 계약의 의미를 따른다. 미완성 upstream을 AI 계산으로 보충하지 않는다.
- 현재 챗봇의 Safe Context는 수치·기간 중심이다. 별도 사건 시점(timepoints)은 검증에 쓰지만 생성 입력에 직접 전달하지 않는다. 정확한 현금 부족 발생일의 자연어 설명 품질까지 완료로 판정하지 않았다.
- 출처별 지표 매핑·상세 경고는 기존 후속 업무(392), 설명 확장(294/420)과 구분한다. 수치 검증 통과가 모든 문장의 의미적 정확성을 보장하지는 않는다.

## 검증

- 수정 전 `./gradlew.bat test`: 전체 성공. 이후 현실적인 fixture로 ReadToolIntegrationTest 3건 실패 재현, 수정 후 16건 통과.
- 최종 `./gradlew.bat test`: **BUILD SUCCESSFUL**. 현재 5개 Java 모듈의 XML 결과 합계 **1,287건, 실패/오류/skip 0** (Auth 148, Financial 502, Gateway 87, Notification 42, Simulation 508). 변경 없는 모듈은 Gradle up-to-date 판정이며, 폐지된 edge/scenario 폴더의 과거 산출물은 집계에서 제외했다.
- `uv run --frozen pytest -q`: **94 passed**. Starlette/httpx deprecation 경고 1건.
- `npm ci --no-audit --fund=false` 후 `npm run test`: **29 files / 360 tests passed**.
- `npm run typecheck`, `npm run lint`, `npm run build`: 통과. 번들 500 kB 초과 경고는 기존 상태이며 이번 범위에서 분할하지 않았다.
- `npx --no-install openapi-typescript ../backend/gateway-api/build/openapi.json -o <임시 파일>`: 추적 중인 schema.d.ts와 줄바꿈 정규화 후 동일.
- `node docs/reviews/tools/validate-ai-contract-parity.cjs`: 공통 파일 42개 일치.
- `node docs/reviews/tools/validate-contracts.cjs`: API 124개(활성 110개), 누락 절/중복 ID/중복 route 없음. **분할/통합 요구사항 BR-007, FR-SIM-009, FR-TWIN-007 문구 불일치 발견.** AI 완료 이슈 밖의 팀 문서 사항이므로 임의 동기화하지 않았다. 해석은 정본인 분할본을 따른다. 스크립트는 발견 사항이 있어도 exit 0이므로 완전 통과로 간주하지 않는다.
- CodeGraph 도구는 사용할 수 없어 Git·rg·호출부·테스트로 영향 분석했다.
- `git diff --check`: 통과. API/Event/DB 스키마 변경 및 테스트 skip 추가 없음. 변경 파일은 Spec·본 기록과 AI 파싱/Java 조회·예산 로직 및 해당 테스트로 제한했다.
- 실제 GMS/상권 API 및 배포 환경 E2E는 실행하지 않았다. 실키·접속 가능한 upstream과 배포 설정이 필요하다. 로컬 테스트에 별도 외부 자격증명을 사용하지 않았다.

커밋·푸시·MR 및 Jira 상태 변경은 하지 않았다.
