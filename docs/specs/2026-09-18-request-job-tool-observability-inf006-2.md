# 요청·Job·Tool 추적 연결

- Jira: S15P21A308-354 / INF-006-2. 요구사항: NFR-024, FR-JOB-001, FR-AI-015, FR-AI-019, NFR-034.
- 기준: Develop `09b1cc2c`, 344 병합 후. Jira의 선행 INF-006-1은 기존 353 구현을 재사용한다.
- 사용자가 승인한 범위: 기존 requestId·Job·Tool 전파 점검, 끊긴 비동기/AI 경로 보완, 344 공개 E2E 재사용.

## 확인된 공백과 구현

HTTP 필터와 ToolExecutor의 스레드 문맥 전파·Tool 감사 로그는 이미 있다.
Simulation Worker는 jobId만 설정하고 requestId를 설정하지 않아 FIN-I01에 `worker`를 전달하거나
동기 실행 호출자의 다른 요청 ID를 사용했다. Financial Sync·Import·Twin Worker도 저장된 ID를 복원하지 않았다.
AI FastAPI는 X-Request-Id를 받지만 Python 로그에는 연결하지 않았다.

1. 서비스별 JobTraceScope는 검증된 요청 ID와 Job ID만 설정하고, 정상·예외 종료 모두 원래 MDC를 복원한다.
   1~64자의 ASCII 영숫자·하이픈·밑줄만 허용한다. 원래 요청 ID가 없거나 부적합하면 Job ID로 연결한다.
2. Simulation은 같은 서비스 DB에 이미 영속화한 SIMULATION_JOB_REQUESTED Outbox에서 사업장·aggregate·eventType을
   제한하여 접수 요청 ID를 읽는다. Kafka Consumer도 기존 payload를 복원하며 Worker/heartbeat는 별도 실행 문맥을 사용한다.
   스케줄러 복구도 같은 경로를 탄다. Event envelope·payload·Job 입력 JSON·DB 구조를 바꾸지 않는다.
3. Financial은 sync_job.request_id, twin_build_job.request_id를 재사용한다. Import 조회에는 추적용 alias만 추가한다.
   성공/실패·lease·멱등 처리와 기존 트랜잭션을 유지한다.
4. AI는 ContextVar 기반 ASGI 문맥과 애플리케이션 로그 필터를 사용한다. 정상/처리된 오류 응답에 같은 헤더를 반환하고,
   예외·동시 요청에서도 문맥을 격리한다. 완료 로그에는 route template·status·durationMs만 추가한다.
   프롬프트/금융 원문/헤더/URL query/예외 메시지는 새 로그에 넣지 않는다. 미처리 예외는 그대로 상위 서버로 전파한다.
5. 기존 Tool 로그의 성공·실패·소요시간·requestId 연결과 입력/출력 원문 미기록은 기존 회귀로 확인한다.

## 경계와 운영 조건

- 고정 아키텍처, UI, API Body, 이벤트 구조·버전, ERD·마이그레이션, Engine 계산식은 변경하지 않는다.
- Outbox 보관 자료를 제거하면 해당 Simulation의 원래 HTTP ID를 복원할 수 없다. 이때 Job ID로 추적하며
  원래 요청과 같다고 주장하지 않는다. 보관/정리 정책 도입 시 진행 중·복구 가능한 Job의 추적 자료를 보존하거나
  별도 영속 컬럼으로 이전하는 계약을 먼저 정한다. 현재 자동 삭제 구현은 없다.
- 로그 수집 제품 신규 도입·운영 배포·외부 금융망/LLM 실호출·알람 임계값은 이번 변경에 포함하지 않는다.
  기존 컨테이너 로그에서 requestId→jobId/eventId→Tool 실행을 검색하는 절차를 검증 기록에 남긴다.
- HTTP 요청이 없는 자동 이벤트에는 존재하지 않는 사용자 요청 ID를 꾸며 넣지 않는다.

## 검증

실패 회귀: 다른 호출자의 ID가 Simulation/Sync 내부 로그에 남는 결함과 AI 응답 헤더 누락을 먼저 확인했다.
정상/실패/중첩 실행의 MDC 복원, 저장된 ID와 Kafka 문맥, Import/Twin·Tool 회귀, Python 동시 요청 격리를 확인한다.
344 E2E의 실제 공개 SIM-01 요청에 지정 ID를 보내고 실제 Worker 로그에서 같은 ID·Job 연결을 확인한다.
실행 결과와 미검증 경계는 별도 검증 문서에 기록한다.
