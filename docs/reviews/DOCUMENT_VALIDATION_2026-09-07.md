# 문서·첨부 ERD 통합 검증 보고서

> **수정 전 감사 기록**: 아래 판정·줄번호·통계는 최초 검토 시점 기준이다. 사용자 수정 요청 후의 현재 상태는 [문서 수정 결과](DOCUMENT_REMEDIATION_2026-09-07.md)와 [ERD 수정 결과](ERD_REMEDIATION_2026-09-07.md)를 읽는다. evidence의 정적 문서 검사 JSON은 재실행 시 최신 상태로 갱신되며 erd-results는 두 원문 비교를 유지한다.

검증일: 2026-09-07. 대상 브랜치: `docs/requirements-spec`. 기준 HEAD: `7e0ca52d172fc363be61f3e498f29868840bb3ac`와 검증 당시의 미커밋 문서 전체.

## 1. 판정

**문서의 수량·참조·형식은 정합하지만, 내용상 구현을 막는 계약 충돌과 누락이 있어 전체 검증 통과로 판정할 수 없다.** 요구사항과 API를 `READY`로 승인하기 전에 아래 항목을 수정·합의해야 한다.

첨부 ERD는 기존 저장소 ERD와 다른 확장본이다. 테이블·PK 목록은 정상적으로 연결되지만 PostgreSQL 실행용 DDL은 아니며, 최신 POS·계좌 인증·AI 대화 계약과 맞지 않는 구조가 남아 있다. 상세 분석과 60개 테이블 목록은 [ERD 검증 문서](ERD_REVIEW_2026-09-07.md)에 정리했다. [사용자 제공 SQL 원문](input/ERD-provided-2026-09-07.sql)은 바이트를 변경하지 않고 별도로 보관했다. 기존 `docs/ERD.sql`을 대체한 파일이 아니다.

이 보고서는 발견 사항과 수정 방향을 기록한다. 요구사항·API·ERD의 계약을 승인하거나 수정한 결과가 아니다.

## 2. 범위와 실제 검사 결과

원문 범위는 저장소 루트 `README.md`와 `docs/`의 기존 Markdown 69개, 아키텍처 HTML, 기존 ERD SQL이다. 새로 작성한 `docs/reviews/`는 원문 통계에서 제외했다. 상위 저장소의 `AGENTS.md`, `.agents/README.md`, `privateDocs`의 기준·충돌 기록도 읽었다. 문서에서 발견한 실행·멱등성 문제는 관련 설정과 일부 Backend 소스로 교차 확인했다.

| 검사 | 실제 결과 | 해석 |
| --- | --- | --- |
| 요구사항 정본·통합 행 비교 | 291 / 291건, 행 전체 불일치 0 | 요구사항 문구·인수/검증 기준·우선순위의 복제 정합성 통과 |
| 요구사항 ID | 중복·누락·추가·잘못된 파일 배치 0 | 요구사항 자체의 의미적 무모순을 보장하지는 않음 |
| 구현 업무 | 100건, 277 SP, 선행 관계 219개 | 없는 선행 ID·중복 업무·순환·뒤 Sprint 의존 0 |
| 요구사항 → 구현 업무 | 291건 모두 연결 | 최소 하나의 업무에 인용됨 |
| 업무 담당·집계 | 담당/Sprint 수량·SP 및 분담표 일치 | 실명 FE 담당 미배정 5건은 남음 |
| API | 23개 카테고리, 목록 119건, 상세 119건 | ID 및 Method+Path 중복 0 |
| API 상태 | REVIEW 108, DEPRECATED 11, READY 0 | 승인 완료 API 없음 |
| 활성 API 책임자 | 108건 각각 한 번 배정 | 분담표와 endpoint 담당 일치 |
| 활성 API 상세 절 | Request·Response·오류 절은 108건 모두 존재 | 중첩 필드 완결성과 API 간 의미 일치는 별도 발견 사항 참조 |
| API 검증 체크 | 612개 | AI-09는 별도 검증 절/체크 없음 |
| Markdown 구조 | 70파일, 표 1,151개, 코드 블록 939개 | 표 열 수 불일치·닫히지 않은 fence 0 |
| JSON 문법 | 279블록 | JSON 파싱 오류 0; 내용/Schema 적합성 통과라는 뜻은 아님 |
| 로컬 링크 | 485개 | 대상 파일·Markdown heading/명시적 anchor 누락 0 |
| Requirement/API ID 인용 | 5,599 / 629회 | 검사한 명시적 ID의 미존재 참조 0; 오래된 절 번호는 별도 문제 |
| Git 공백 검사 | `git diff --check` 통과 | 커밋·푸시·브랜치 변경 없음 |
| 첨부 SQL | 60테이블, 919컬럼, PK 60 | 테이블/컬럼 중복 및 PK 대상 누락 0 |
| 첨부 물리 제약 | FK 0, UNIQUE 0, CHECK 0, 보조 인덱스 0 | 주석의 제약 문구는 실제 제약으로 세지 않음 |

전달받은 이전 요약의 **290개 요구사항·118개 API·활성 107개·FE 미정 6개**는 현재 파일의 집계가 아니다. 현재 수치는 **291·119·108·5**다. `FR-AI-021`, `AI-13`과 FE-024 담당 배정이 현재 문서에 반영되어 있다. 상위 `privateDocs/PROJECT_CONTEXT.md`와 `SOURCE_INDEX.md`의 118/107 표기도 갱신이 필요하다. 현재 checkout의 정본을 우선한다.

## 3. 수정할 문서·계약 문제

P1은 핵심 흐름·데이터 무결성을 막아 먼저 해결할 항목, P2는 구현 전 수정할 계약 불일치, P3는 추적성과 인수 기준을 보완할 항목이다. SQL의 P1 항목은 별도 ERD 보고서에서 설명한다.

### DOC-01 · P2 · 월별 집계로 월중 위험 KPI까지 검증할 수 없음

근거: [FR-RES](../requirements/FR-RES.md) 63행의 FR-RES-018, [FR-TWIN](../requirements/FR-TWIN.md) 56행의 FR-TWIN-014, [FR-SIM](../requirements/FR-SIM.md) 44~50행, [SIM-02](../api-spec/endpoints/sim.md) 262~268·334행.

FR-RES-018과 SIM-02 검증은 최저 잔액 등 KPI를 월별 배열에서 재계산한 값과 일치시키도록 한다. 하지만 일별 최저 잔액·Cash Gap은 월말 잔액과 다르다. 현재 월별 예시에는 월중 최저/최초 위반의 원천값이 없다.

실행한 반례는 다음과 같다. 두 경로의 초기 잔액은 100만원이다.

| 경로 | 9월 10일 | 9월 20일 | 월 유입 / 유출 / 월말 | 일별 최저 | 최초 Cash Gap |
| --- | --- | --- | --- | --- | --- |
| A | 150만원 지출 | 200만원 입금 | 200 / 150 / 150만원 | -50만원 | 9월 10일 |
| B | 200만원 입금 | 150만원 지출 | 200 / 150 / 150만원 | 100만원 | 없음 |

월별 유입·유출·순현금흐름·종료 잔액이 같아도 위험 KPI는 달라진다. 월별 합계 검증과 원래 계산 해상도의 위험 KPI 검증을 구분하거나 월별 객체에 월중 위험 원천값을 보존해야 한다. 인수 조건에는 월중 음수 후 월말 회복 사례를 포함한다.

### DOC-02 · P2 · 복수 사업장 요구사항과 사업장 생성 제한 충돌

근거: [BIZ-01](../api-spec/endpoints/biz.md) 26·114행, [FR-AUTH](../requirements/FR-AUTH.md) 33~34행 FR-AUTH-004·005, [기획서](../기획서.md)의 대상·MVP 범위.

정본은 사용자가 복수 사업장을 선택하고 전체 데이터를 해당 사업장 기준으로 전환하도록 요구하지만 BIZ-01은 MVP 사용자당 사업장을 하나만 허용하며 기존 사업장 보유 시 409를 반환한다. 현재 API대로면 두 번째 사업장을 등록할 수 없다. 사업장 개수 정책과 오류 조건을 정본에 맞추고 사업장 목록·선택에 필요한 계약도 함께 점검해야 한다.

### DOC-03 · P3 · SIM-02의 축약 예시에서 12개월 시작 월이 불명확

근거: [SIM-02](../api-spec/endpoints/sim.md) 238·256·264·273행, [DASH-01](../api-spec/endpoints/dash.md) 65·71행, [FR-SIM](../requirements/FR-SIM.md) 44행 FR-SIM-003.

SIM-02는 `baseMonth=2026-09`인데 계획·기본 예상의 유일한 예시 월이 `2026-10`, 전년도는 `2025-10`이다. 정본은 기준월을 포함한 12개월이며 DASH 예시는 9월을 보여 준다. 1개 원소만 있는 축약 예시이므로 실제 배열 시작 월의 오류라고 단정할 수는 없다. 다만 이 예시 월을 시작 월로 해석해 구현하면 화면의 월 축이 한 칸 달라질 수 있다. 예시의 생략 규칙을 명시하고 인수 fixture에는 기준월부터 정확히 12개 월을 제공해야 한다.

### DOC-04 · P2 · Optimization 변경안이 구형 날짜 필드를 사용

근거: [OPT-02·03](../api-spec/endpoints/opt.md) 250~251·287~288·478행, [공통 규약](../api-spec/common.md) 214~220행, [CARD-02·03](../api-spec/endpoints/card.md).

카드 실행 계약은 비연속 `executionMonths/allowedMonths`인데 Optimization은 `field=startAt`, `from/to=YYYY-MM-DD`를 반환·적용한다. 여러 실행 월 중 무엇을 이동했는지 표현할 수 없고 카드 편집 응답과 연결되지 않는다. 후보 diff와 적용 결과를 같은 월 집합 계약으로 맞춰야 한다. 인수 조건은 비연속 3개 월 중 하나만 이동하고 나머지 월·잠금 조건을 유지하는 경우다.

### DOC-05 · P2 · 카드 효과의 반복·결제 방식 입력 계약 누락

근거: [CARD-02](../api-spec/endpoints/card.md) 153~158행 및 CARD-03, [FR-SCN](../requirements/FR-SCN.md) 52행 FR-SCN-008, [OPT-02](../api-spec/endpoints/opt.md) 288·309행.

FR-SCN-008은 반복주기·결제 방식 수정과 Snapshot 반영을 요구한다. 카드 효과 요청 표에는 유형·값·시작 오프셋·지속 기간만 있고 반복주기와 할부 조건의 공통 구조가 없다. 반면 Optimization은 이미 `paymentTerms.months`를 변경한다. 효과 요청·응답·편집 복원 Schema에 반복 및 결제 구조와 조건부 검증을 함께 정의해야 한다. 첨부 ERD의 `recurrence/payment_terms` 컬럼만으로 HTTP 계약 누락을 해결할 수는 없다.

### DOC-06 · P2 · 저장 전 직접 입력 카드의 AI 영향 요약 계약 누락

근거: [FR-SCN](../requirements/FR-SCN.md) 66행 FR-SCN-022, [FR-AI](../requirements/FR-AI.md) 41행 FR-AI-004, [AI API 목록](../api-spec/endpoints/ai.md), [CARD-02 응답](../api-spec/endpoints/card.md) 209행 이후.

저장 전 직접 입력한 카드의 복수 효과를 요약해야 하지만 이를 받는 활성 HTTP 요청/응답이 없다. AI-06은 최종 Simulation 결과 ID를 요구하고, AI-08은 성공 결과 기반 CFO이며, AI-10~13은 가게·저장 계획 질의응답이다. CARD-02 응답에도 요약이 없다. 미저장 효과와 일정 조건을 받는 요약 계약 및 장애 Fallback을 정의해야 한다. 폐기된 자연어 카드 생성 API를 대체 경로로 사용해서는 안 된다.

### DOC-07 · P2 · AI_CFO가 공통 Job 계약에서 빠짐

근거: [AI-08](../api-spec/endpoints/ai.md) 1236·1247·1278행, [JOB-01·02](../api-spec/endpoints/job.md) 68행, [공통 Enum](../api-spec/common.md) 443~444행.

AI-08은 `AI_CFO` Job과 JOB-01 Location을 반환하지만 공통 Job 유형·목록 필터·결과 유형·소유 서비스 연결에는 AI_CFO가 없다. 선언된 Enum을 쓰는 FE의 폴링·새로고침 복원 경로가 끊긴다. Job 유형, 조회 소유자, 완료 결과 참조 및 AI-09 연결을 일괄 합의해야 한다. Event 문서에 이름이 없다는 사실만으로 별도 Kafka 토픽이 반드시 필요하다고 판정하지는 않았다.

### DOC-08 · P2 · Job 멱등성의 사업장 범위와 Redis 유실 후 복원 누락

근거: [Event Contract](../event-contract.md) 173~191행, [FR-JOB](../requirements/FR-JOB.md) 35행 FR-JOB-006, [공통 비동기 규약](../api-spec/common.md) 422행. 첨부 SQL 197·825행도 같은 단독 키 UNIQUE를 설명한다.

Redis 키는 businessId를 포함하지만 DB 최종 방어선은 `idempotency_key` 단독 UNIQUE로 정의한다. 서로 다른 사업장에서 같은 키를 쓰면 하나의 작업이 차단될 수 있다. 또한 Redis 매핑 유실 후 새 jobId를 먼저 반환하고 Consumer가 DB 중복만 차단하면 새 ID와 원래 Job의 연결이 없다. 원래 Job/결과를 반환하라는 요구를 충족하지 못한다.

관련 Backend 소스의 키 단독 조회 후 중복 시 return 경로도 정적으로 확인했다. 이번 감사에서 서비스를 실행해 장애를 주입한 것은 아니다. 사업장·필요한 연산 범위의 복합 멱등 키와 영속 canonical Job ID 복원, 다른 본문으로 키 재사용 시 오류를 계약에 명시해야 한다. 사업장별 동일 키 및 Redis 매핑 유실 후 재시도를 인수 조건에 추가한다.

### DOC-09 · P2 · RES-04의 중복 조건 우선순위와 기존 결과 반환 방식이 불명확

근거: [RES-04](../api-spec/endpoints/res.md) 491·502행, [FR-RES](../requirements/FR-RES.md) FR-RES-021, [공통 규약](../api-spec/common.md) 422행.

같은 Twin의 최신 재평가가 있으면 409 `ALREADY_LATEST`를 반환한다고 하면서 기존 완료 결과는 재사용하도록 한다. 동일 Idempotency-Key 재시도와 같은 Twin 결과의 존재는 서로 다른 조건이지만, 두 조건이 겹칠 때 어떤 규칙을 우선하고 기존 결과를 어떻게 반환하는지 명시되어 있지 않다. 동일 키 재시도, 다른 키로 같은 계산 요청, 최신 결과 존재를 구분해 응답 우선순위와 기존 Job/결과 참조를 정의하고 오류 표·예시·검증을 동기화해야 한다.

### DOC-10 · P2 · FE-015 선행 업무가 히스토리·재평가 Backend를 포함하지 않음

근거: [통합 업무 상세](../요구사항%20정의서.md#work-fe-015) 3401·3406~3414행.

현재 선행은 `BE-035, FE-014`인데 상세는 히스토리 목록·상세·편집·활성화·RES-04·재평가 Job을 소비한다. 해당 Backend 업무인 BE-038·039·043·042는 직접·간접 선행 집합에 없다. BE-035는 Optimization 후보 선정 업무다. 실제 소비 계약의 준비 순서를 선행 관계에 반영해야 한다. 숫자·ID·순환 검사가 통과해도 업무 의미의 적합성은 별개다. FE-017과의 화면 책임 경계도 확인하되 중복 구현이라고 단정하지 않는다.

### DOC-11 · P2 · README의 호스트 bootRun 명령이 docker 프로필을 사용

근거: [루트 README](../../README.md) 90~91행, [.env.example](../../.env.example) 106행, [로컬 실행 가이드](../environment/로컬-개발환경-실행가이드.md) 300~304행, [docker 설정](../../backend/gateway-api/src/main/resources/application-docker.yml).

`.env.example`을 복사한 후 README의 `set -a && . ./.env && set +a`와 bootRun을 따르면 `SPRING_PROFILES_ACTIVE=docker`가 적용된다. 호스트에서 실행하는 앱이 Compose 내부 `postgres/redis/kafka` 이름을 사용하게 된다. 별도 로컬 가이드처럼 환경변수를 읽은 뒤 `SPRING_PROFILES_ACTIVE=local`을 명시해야 한다. 설정/명령의 정적 검증이며 이번 감사에서 bootRun을 실행한 것은 아니다.

### DOC-12 · P3 · 링크 검사로 잡히지 않는 구형 공통규약 절 번호

근거: [RES-01 구현 규칙](../api-spec/endpoints/res.md) 153~158행 등 21개 endpoint 파일, [현재 공통 규약](../api-spec/common.md).

`공통규약 §숫자` 형태로 시작하는 379회 표기 중 294회가 현재 목차에 없는 번호를 가리킨다. 예를 들어 §25·27·50·64·75·79는 현재 §1~12 및 중간 절 목차에 없다. 일부 존재하는 번호도 설명 주제와 달라 단순 번호 치환으로 해결되지 않는다. 현재 제목의 Markdown anchor 링크로 바꾸고 의미까지 검증해야 한다. 따라서 “Markdown 링크 오류 0”을 “모든 참조가 올바름”으로 확대 해석할 수 없다.

### DOC-13 · P3 · AI-09의 별도 검증 기준 누락

근거: [AI-09](../api-spec/endpoints/ai.md) 1287~1615행.

AI-09에는 Request·Response·오류는 있지만 다른 활성 API와 같은 검증 항목 절/체크가 없다. 미완료 결과, 해 없음, 권한, 잠금 조건, Engine 수치 일치 및 fallback을 인수 기준으로 명시해야 한다. “활성 108개 모두 검증 항목 확인”이라는 결론은 현재 파일에 대해서는 성립하지 않는다.

### DOC-14 · P3 · 우선순위 요약과 운영 유형 Enum 잔재

근거: [통합 요구사항](../요구사항%20정의서.md) 113·890행, [FR-AI](../requirements/FR-AI.md)의 FR-AI-016·018, [RES-05](../api-spec/endpoints/res.md) 567행, [CARD-06](../api-spec/endpoints/card.md) 638행.

AI Q&A는 정본과 업무 표에서는 High인데 Highest 범위 요약에 포함되어 있다. 또한 RES-05 예시의 `OperatingProfile=SAFETY_FIRST`는 CARD의 `STABLE/BALANCED/GROWTH`와 다르다. 우선순위 요약과 운영 유형 예시를 현행 정본에 맞춰야 한다. Requirement 행의 우선순위 복제 비교 자체는 통과했다.

## 4. 추가로 명확히 합의할 경계

아래 항목은 임의로 구현 결론을 정하지 않고 담당자 합의에 올릴 사항이다.

| 항목 | 현재 문구와 위험 | 합의할 내용 |
| --- | --- | --- |
| CARD-06 자동 배치 승인 | FR-SCN-030은 결과 확인 후 승인, CARD-06은 자동 배치 호출 시 `확정 월/확정 버전` 반환 | 후보 계산과 사용자 최종 승인 요청을 분리할지, 기존 다른 호출이 승인을 담당하는지 명시 |
| SAVED 수정 후 재평가 | CURRENT_STATE·업무 분담은 scenarioId+Twin+Engine이 같으면 재사용, 공통 규약은 이 조합을 ‘최소’ 기준으로 표현 | 수정된 ScenarioVersion/불변 입력 Snapshot을 키에 포함해 과거 결과를 재사용하지 않도록 명시 |
| 문서와 스키마의 분석 단위 | businessId는 권한 경계이고 storeId는 분석 단위이나 ACTIVE 규칙은 businessId당 1개 | 매장별 결과와 사업장 ACTIVE 선택을 함께 다루는 조회·전환 규칙 명확화 |

## 5. 첨부 ERD의 우선 수정 사항

정확한 위치, 영향, 수정 방향, 검증 인수 조건은 [ERD 검증 문서](ERD_REVIEW_2026-09-07.md)를 따른다.

1. PostgreSQL 17.11 문법·스키마별 DDL로 변환하고, 주석뿐인 UNIQUE·같은 스키마 FK·CHECK·조회 인덱스를 실제 제약으로 설계한다.
2. DS-07 인증은 DataSource 없이 저장 가능해야 하며 사용자·계좌 결합, 만료·시도 횟수·DS-02/04에서의 일회 소비를 보존해야 한다.
3. POS-05~08의 서비스 코드 검증·후보 Snapshot·명시적 확정·동일 모드 재연결 모델로 바꾼다.
4. 빈 대화, 여러 메시지, 답변 Job과 placeholder, 메시지별 출처, 외부 자료 동의, 마지막 활동·만료 정보를 저장할 수 있어야 한다.
5. ACTIVE 제약을 사업장 단위로 맞추고 안전마진 기준을 실행의 유효 최소 유지 잔액으로 통일한다.

## 6. 다음 작업과 완료 조건

| 담당 영역 | 선행 조치 | 재검증 기준 |
| --- | --- | --- |
| 기획·요구사항 | 월별/일별 위험 KPI, 자동 배치 승인, 재평가 입력 버전 확정 | 날짜별 반례와 수정 후 재평가 인수 시나리오 통과 |
| API 책임자와 FE·BE·AI | DOC-02~09, 운영 유형·검증/참조 정리 | 요청부터 최종 조회·재시도·새로고침 복원까지 같은 ID/Enum/버전 사용 |
| ERD 담당 | ERD 보고서의 구조·제약·현재 계약 반영 | PostgreSQL 빈 DB DDL 적용, 실제 중복·관계·범위 검증 |
| 업무 분담 책임자 | FE-015 선행 조정 및 FE 미배정 5건 확정 | API 준비 순서와 실제 소비 관계 일치 |
| 개발환경 담당 | README 호스트 프로필 수정 | 문서 명령대로 로컬 기동 재현 |
| 계약 승인자 | 위 문제와 외부 연동 범위 합의 후 READY 전환 | 현재 REVIEW를 승인 완료로 간주하지 않음 |

FE 미배정 5건은 FE-009·013·014·015·020이다. READY 승인, 실제 외부 API 접근 범위, 운영 보존 기간 합의는 여전히 팀 결정이다. 이 감사에서는 외부 POS·금융·상권 계정에 접속하지 않았다.

## 7. 재현 자료와 한계

- [문서 구조 검사기](tools/validate-docs.cjs) / [실제 결과](evidence/structural-results.json)
- [요구사항·API 상세 및 월중 위험 반례 검사기](tools/validate-contracts.cjs) / [실제 결과](evidence/contracts-results.json)
- [업무·담당·선행 관계 검사기](tools/validate-work-items.cjs) / [실제 결과](evidence/work-items-results.json)
- [ERD 구조 검사기](tools/validate-erd.cjs) / [실제 결과](evidence/erd-results.json)
- [원문 SHA-256 목록](evidence/source-snapshot.json)
- [첨부 ERD 원문](input/ERD-provided-2026-09-07.sql)

저장소 루트에서 실행한다.

```powershell
node docs/reviews/tools/validate-docs.cjs
node docs/reviews/tools/validate-contracts.cjs
node docs/reviews/tools/validate-work-items.cjs
node docs/reviews/tools/validate-erd.cjs
```

문서 검사기는 원문 Markdown의 명시적 ID, inline 로컬 링크, heading/명시적 anchor, 표 열 수, fence 및 JSON 구문을 검사한다. 범용 Markdown 렌더러나 API Schema validator는 아니다. 실제 내용 검토를 별도로 수행했고 그 결과를 위에 기록했다. 과거 프로토타입의 의도적인 구형 흐름이나 명시된 DEPRECATED 이력은 그 자체만으로 오류로 세지 않았다.

첨부 SQL 검사는 ERD export의 테이블/컬럼/PK와 명시적 DDL 제약을 정적으로 분석한 것이다. 이 환경에서 `psql`·`docker` 실행기를 찾지 못해 실제 PostgreSQL 적용·rollback·Flyway·동시성 검증은 실행하지 않았다. 애플리케이션 전체 빌드, 단위/통합/E2E 테스트, 외부 URL 가용성 검사를 수행한 결과로 해석해서는 안 된다.

이번 변경은 `docs/reviews/` 아래 검증 문서·제공 원문 사본·재현 자료 추가뿐이다. 기존 요구사항·API·ERD·Schema·Migration·Backend 원문 및 기존 Develop 작업은 수정하지 않았고 커밋·푸시·병합을 하지 않았다.
