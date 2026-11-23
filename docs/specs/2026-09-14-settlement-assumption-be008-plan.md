# Settlement assumption implementation plan

> **For agentic workers:** Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** S15P21A308-239 / BE-008에서 근거 있는 카드 입금 가정을 추정·확인·보관하고 승인값만 예상 계산에 제공한다.

**Architecture:** Financial 내부 settlement 도메인에서 계산하고 같은 financial 스키마의 JDBC 저장소를 사용한다. Gateway/private, Twin/대사 소유 경계는 유지한다.

**Tech Stack:** Java 21, Spring Boot 4, JDBC, PostgreSQL 17, Flyway, JUnit 5, Testcontainers.

**Spec:** [승인 범위](2026-09-14-settlement-assumption-be008.md)

## Global constraints

- FR-DATA-008, FR-REC-001·005·006, BR-001~004·013·043.
- 추정은 0~14 달력일, 최소 3표본, 70% 커버리지, 공제율 0~10%, 표본 차이 0.25%p 이내.
- 사용자 입력 공제율 [0,1), 소수 최대 6자리, 달력일 0~60.
- 고정 아키텍처·기존 원장·기존 UI·미커밋 418 작업은 보존. 커밋·푸시 없음.

## Task 1 — 추정 및 승인 계산

Files: `backend/financial-service/src/{main,test}/java/com/ssafy/apseogage/financial/settlement/`.

Interfaces: `SettlementEstimator.estimate(List<Sale>, List<Deposit>) -> Estimate`, `SettlementAssumptionService.forecast(businessId,storeId,posSourceId,bankSourceId,amount,date) -> Optional<Forecast>`.

- [x] 실패 테스트: `assertThat(estimate(sales, deposits).lagCalendarDays()).isEqualTo(2)`; 후보가 둘이면 `AMBIGUOUS`, 2개면 `INSUFFICIENT_DATA`.
- [x] `:financial-service:test --tests '*SettlementEstimatorTest'`로 RED 확인.
- [x] 날짜별 일대일 가설을 만들고 BigDecimal 공제율/범위 계산, 승인 상태 검사 후 정수 원 계산을 구현한다.
- [x] 같은 테스트에 Long.MAX_VALUE 합산·소수 반올림·보류 거부를 포함하여 GREEN 확인.

## Task 2 — 조회·결정 저장

Files: `settlement/infrastructure/SettlementEvidenceReader.java`, `SettlementAssumptionStore.java`, `settlement/application/SettlementAssumptionService.java`, `resources/db/migration/V5__settlement_assumptions.sql`.

Interfaces: `inspect(businessId,storeId,posSourceId,bankSourceId) -> View`, `decide(..., DecisionRequest,userId) -> Decision`.

- [x] PostgreSQL 테스트에서 존재하는 소스 쌍의 추정·확인·원본/이력 보존을 먼저 작성하고 RED 확인.
- [x] 소스 범위 검증, 근거 해시, 잠금/낙관 버전, 같은 요청 재전송, 승인값 조회를 구현한다.
- [x] 다른 매장/Mock 혼용/수정·제외된 근거/동시 결정/원장 무변경을 검증한다.

## Task 3 — HTTP·문서·검증

Files: `settlement/presentation/SettlementAssumptionController.java`, `docs/api-spec/internal/settlement-assumptions.md`, 관련 요구사항·정의서·정책·ERD·schema ownership·CURRENT_STATE.

- [x] MockMvc에서 필수 헤더와 매장 범위/입력 검증 테스트를 작성하고 RED 확인한다.
- [x] FIN-I08 GET / FIN-I09 PATCH를 연결한다. 공개 Gateway 변환 계약이 없다는 근거를 명시한다.
- [x] Financial 전체 테스트/bootJar, 공통 소스 parity 및 diff 검증을 실행하고 실제 결과를 기록한다.
- [x] 독립 코드 리뷰에서 발견한 결함을 수정하고 필요한 검증만 반복한다.
- [x] 418 및 ai.zip 보존을 재확인한다. 통합 미완료 범위를 포함하여 인계한다.

## 실행 결과 — 2026-09-14 14:16 KST

Financial 186 suites / 1,179 tests (새 기능 32개 포함), 실패·오류·생략 0. bootJar 및 공통 parity 통과. 실제 임시 HTTP 서버와 PostgreSQL로 조회·확인·재조회를 검증했다. 공개 Gateway/화면/Twin 연결은 Spec에 명시한 계약·소비자 의존성으로 미완료이며 원본 작업·브랜치는 미커밋으로 보존한다.

## Task 4 — 사용자 승인 후 기존 AI 연결

Files: `ai/ai-service/app/api/{schemas,routes}.py`, `app/llm/prompts.py`, `tests/test_settlement_review.py`; Financial `settlement/application/SettlementExplanationService.java`, `settlement/infrastructure/AiSettlementNarrativeClient.java`, `settlement/presentation/SettlementExplanationController.java`, 관련 테스트와 AI-I02/FIN-I10 계약.

Interfaces: `explain(businessId,storeId,posSourceId,bankSourceId) -> Explanation`; `AiSettlementNarrativeClient.generate(Context) -> Narrative`.

- [x] Python 계약 테스트 RED: 새 purpose·필수 상태 문맥, 정밀 비율 프롬프트, 기존 purpose 영향 없음, API 오류 응답.
- [x] 기존 narrative 라우트·LLM 클라이언트를 재사용하여 새 용도와 상태 문맥을 지원한다.
- [x] Java 테스트 RED: 검증된 설명/질문, 소수 정밀도, 근거 없는 수치/날짜 폐기, 미설정/장애/표본 부족 상태, AI 호출의 DB 트랜잭션 분리.
- [x] AI adapter·설명 조립·FIN-I10을 구현하고 기존 검증기를 재사용한다. 질문도 body와 함께 검증한다.
- [x] 실제 HTTP 계약·전체 Financial/AI 테스트와 빌드, parity를 검증한다. 키가 있으면 합성 집계로 실제 모델 호출도 별도 확인한다.
- [x] 독립 리뷰·문서 정합성·기존 작업 보존 확인 후 실제 연결 수준을 인계한다. 커밋·푸시 없음.

## 후속 실행 결과 — 2026-09-14 14:58 KST

Financial 189 suites / 1,195 tests, 실패·오류·생략 0, bootJar 성공(14:55 KST, 2분 21초). Python AI 111 tests 통과, 기존 deprecation 경고 1개. 공통 parity 46개 일치. HTTP 계약 검증은 임시 Java 서버의 응답 대역이며 실제 모델 생성 성공으로 보고하지 않는다. 실제 AI 주소/키가 작업 환경에 없고 로컬 기존 컨테이너는 문장 생성 경로를 제공하는 이 프로젝트 서버가 아니므로 실제 모델 호출은 미검증이다. 키 없는 StructuredLlm 503는 확인했다.

독립 리뷰의 지표 의미 바꿔 쓰기·인식되지 않는 숫자/날짜·승인 문구를 재현하고 지표별 인용문 검증과 상태/수치 표기 검사를 보완했다. 최종 회귀 및 재리뷰 완료. 기존 418/ai.zip 보존, 현재 239 브랜치/HEAD 유지, 커밋·푸시 없음. 공개 Gateway/확인 UI/Twin 연결은 별도 의존성으로 남는다.
