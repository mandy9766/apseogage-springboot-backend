# S15P21A308-306 / FE-013 — 실제 초안·실행 연결

기준: Develop `baeced70`, 2026-09-17. 사용자 요청으로 기존 화면과 공개 API 연결에 필요한
백엔드 선행 구현을 포함한다. 커밋·푸시·MR·Jira 변경은 포함하지 않는다.

## 범위와 기존 업무

SCN 내부 저장은 285 / BE-038, CARD 저장은 277 / BE-029, 입력 검증은 279 / BE-031,
Job 접수/Worker는 269 / BE-042의 기존 코드를 재사용한다. 이들을 다시 구현하지 않는다.
이 브랜치는 SCN 공개 연결과 실제 초안 문맥을 FE-013에 공급하고, 기존 SIM/JOB 실행
서비스의 공개 adapter를 추가한다. 303 / FE-014의 결과 조회와 311 / FE-017의 저장
계획 조회·재평가는 별도 브랜치다. 448 / BE-020-1, 394 / FE-024-2, 451 / AI-010-3의
진행 중 코드를 보존하며 `simulationReady` 차단을 우회하지 않는다.

관련 요구사항: FR-SCN-005·008·016·017·018·019·020·023·026·027·030,
FR-JOB-003·006, BR-020·033. 화면은 최종 오프라인 프로토타입의 구획·크기·색·글꼴을 유지한다.
고정 아키텍처는 변경하지 않는다. 외부 진입은 Nginx → Gateway, 저장·접수는 Simulation이다.

## 사용자 확정 — 2026-09-17

사용자·사업장·매장별 삭제되지 않은 DRAFT는 1개로 제한한다. 기존 초안이 있으면 이어서
편집한다. 새 초안을 원하는 경우 기존 초안을 버리겠다는 사용자 확인 후에만 삭제·생성한다.
생성 실패나 응답 유실 때문에 기존 초안을 자동 삭제하거나 새 멱등 키로 재요청하지 않는다.
다른 사용자의 초안을 본인 초안으로 선택하거나 이 제한 때문에 삭제하지 않는다.

## 경계와 정합성

- SCN-02 생성은 인증된 scope, 요청 내용의 해시, 멱등 키, 같은 scope에서 확인한 Twin을
  사용한다. 동일 키 재시도는 최초 생성 결과를 재사용하며 다른 본문은 409다.
- 동시 생성은 사용자·사업장·매장 scope 잠금으로 직렬화한다. 재요청 확인을 초안 제한
  검사보다 먼저 수행한다. 생성과 멱등 기록은 같은 DB 트랜잭션이다.
- `baseTwinVersion` 생략은 최초 접수 시 최신 버전을 고정한다. 재시도에서 최신 버전으로
  바꾸지 않는다. Financial 응답의 사업장·매장·버전과 내부 PK를 검증한다.
- SCN-03은 공개 ID와 실제 scenarioVersion/ETag, 카드 전체 효과·기간·운영 정책을 반환한다.
  SCN 문서의 평가 예시와 표 충돌은 2026-09-14 OQ-047의 명시적 결정인
  `evaluation.saved/latest` 구조를 따른다. 내부 PK를 공개하지 않는다.
- 공개 JOB 조회는 기존 IMPORT/TWIN_BUILD 조회를 보존한다. 없는 Job만 다른 소유 서비스에서
  조회하며 권한 실패/통신 실패를 다른 서비스 성공으로 덮지 않는다.
- 실제 입력에 프로토타입의 예시 금액·효과율·연도 없는 월을 주입하지 않는다.
  성공한 서버 응답만 저장 성공으로 표시한다. 변경 시 이전 Preview/추천은 STALE이다.
- API `REVIEW` 표시는 팀 합의 완료 표시로 임의 변경하지 않는다. 이 문서는 요청된 구현의
  범위와 사용자 확정 정책을 기록하며 실제 검증 결과와 구분한다.

## 검증 계획 — 아직 실행하지 않음

생성 멱등·동시 제한·다른 사용자/사업장/매장 격리, Twin 범위·버전 불일치, 기존 초안 보존,
If-Match 충돌, 실제 공개 경로의 실패/재시도, 뒤로가기 입력 보존을 검증한다.
테스트·타입 검사·빌드와 격리 실제 HTTP 결과는 실행 뒤 별도 검증 문서에 기록한다.
448 선행 구현이 병합되기 전에는 실제 사용자 데이터의 전체 Simulation 성공을 주장하지 않는다.

## 구현된 범위 — 2026-09-17

- SCN-01은 `status=DRAFT` 요청만 이 adapter가 처리한다. 작성자·사업장·매장 범위로 조회한다.
  저장 계획/히스토리 목록은 311의 별도 adapter가 담당한다.
- SCN-02는 새 초안 201 / 동일 키 재조회 200, `ETag: "1"`, 공개 Location을 반환한다.
  생성 응답은 `scenarioId/name/status/scenarioVersion/baseTwinVersion/horizonMonths/cards/createdAt`이다.
- SCN-03은 `twinVersion`을 공개 버전 번호로 반환하며 `evaluation.saved/latest`는 초안에서 null이다.
  내부 Twin PK는 Financial의 scope 제한 metadata 조회로만 해석한다. 기존 초안 읽기는 readiness를 요구하지 않는다.
- SCN-05 초안 폐기는 204이며 기존 계약에 없는 If-Match를 새로 요구하지 않는다.
  CARD 읽기/수정도 DRAFT 작성자 검사를 수행하여 같은 사업장의 다른 사용자 초안을 보호한다.
- SIM-01은 현재 초안의 명시적 scenarioVersion/twinVersion, horizonMonths=12를 받는다.
  부분 카드 실행을 지원하지 않는 기존 Worker 때문에 비어 있지 않은 includeCardIds는 400으로 거부한다.
  최소 유지 잔액은 Auth의 정확한 StoreView에 저장된 override/상속 결과를 조회해 고정한다.
  public body의 임의 minimumReserve나 사업장 기본값으로 대체하지 않는다.
- Simulation의 기존 durable intake를 사용하며 새 접수 guard는 멱등 replay/dedup 뒤에 실행한다.
  작성자/버전 잠금, 활성 카드 존재, 정확한 Twin readiness를 확인한 뒤 Job/Outbox를 함께 commit한다.
  UUID 키의 202/200 응답은 실제 `jobId/type/status/scenarioVersion/twinVersion/acceptedAt`이다.
- JOB-01/03은 IMPORT → TWIN_BUILD → Simulation 순으로 **소유 서비스의 JOB_NOT_FOUND**에서만 넘어간다.
  통신 실패와 매장 권한 실패는 다른 서비스로 넘기지 않는다. Simulation requester user와 business를
  먼저 검증하고 숫자 store를 Gateway의 허용 목록에 대조한 뒤 공개 businessId/storeId/scenarioId를 붙인다.
  오류 원문과 내부 PK를 반환하지 않는다. JOB-02 목록 복원은 이 작업 범위에 추가하지 않았다.

## 추가 내부 계약 — REVIEW

Financial `GET /internal/twin-version-references/{internalVersionId}`는 trusted user/business/store
헤더를 받는다. 정확한 business/store 소유 버전에 한해
`{businessId,storeId,twinVersionId,versionNo}`를 반환하고 그 외에는 404다.
Financial만 Financial schema를 읽으며 Simulation/Gateway에서 해당 테이블에 접근하지 않는다.
이 경로의 내부 숫자 PK는 public 응답에 포함하지 않는다.

Simulation `POST /internal/scenarios/{scenarioId}/simulations`는 trusted scope와 UUID 멱등 키,
`{scenarioVersion,twinVersion,horizonMonths:12,minimumReserve}`를 받는다. minimumReserve는
Gateway가 Auth의 StoreView로 확인한 값이다. 기존 IntakeResponse와 202/200을 사용한다.
`GET /internal/public-simulation-jobs/{jobId}`는
`{storeId,scenarioId,job:JobDetail}`의 private envelope를 반환하며 타 requester/business는 404다.
동일 경로의 `/retry` POST는 정확한 store 헤더까지 확인해 기존 retry service를 호출한다.

V26 `simulation.scenario_draft_receipt`는 Simulation 소유의 생성 멱등 영수증이다.
V25는 진행 중 448 작업이 예약했으므로 사용하지 않는다. 기존 초안 삭제/중복 정리는 수행하지 않는다.
초안이 폐기된 뒤에도 동일 키 replay는 원래 생성 응답이며 새 초안을 복구하지 않는다.

## 검증 기록

SCN 생성 동시성/영수증 replay/타 사용자 읽기·폐기·CARD 차단은 실제 PostgreSQL 17.11
Testcontainers와 전체 Simulation Flyway migration으로 확인했다. Gateway SCN 계약과 HTTP
ETag, Twin scope/version/reference 검증을 통과했다. SIM/JOB·CARD01 포함 최종 실행 결과는
별도 인수 기록에 실행 결과를 기준으로 남긴다. 현재 Financial `simulationReady=false`는 그대로이며
전체 실제 금융 데이터 계산 성공을 주장하지 않는다.

JOB authorization supplement (REVIEW): SIMULATION remains requester-user scoped. REEVALUATION may
reuse another requester's/system's canonical job under the existing business-scoped basis rule.
It is readable only when its persisted source scenario is an undeleted SAVED/ACTIVE/ARCHIVED plan
with the exact Job business/store. Gateway still enforces authenticated business membership and
that store's permission. This exception does not apply to DRAFT or SIMULATION jobs.

SIM public replay supplement (REVIEW): Gateway validates current Auth permissions, then calls
`POST /internal/scenarios/{id}/simulation-replays` with the original public versions/horizon/key
before fetching mutable StoreView policy. A missing durable key returns 204; an existing matching
request returns 200 with the original Job. Simulation compares requester/business/store/scenario/
scenarioVersion/twinVersion/horizon against the durable record and the server `publicOperation=SIM01`
marker; it never recomputes the captured reserve. Submit repeats this lookup before DRAFT status
checks, so saving the plan after acceptance does not invalidate replay. Different public input is
409; other requester/store is hidden. A raced internal hash conflict retries the public receipt
comparison. No extra schema or mutable policy default was added.

## CARD-01 프리셋 유형 보완 — 사용자 승인

CARD-02 필수 actionType을 기존 ERD 유형으로 서버 프리셋 목록에 제공한다.
채용→EMPLOYEE_HIRING, 장비→EQUIPMENT_PURCHASE, 인테리어→INTERIOR,
광고→ADVERTISING, 대출상환→LOAN_PREPAYMENT, 신규대출→LOAN_DRAWDOWN,
가격인상→PRICE_CHANGE, 비용계약변경→COST_STRUCTURE_CHANGE,
매출감소→SALES_DROP, 원가상승→MATERIAL_COST_RISE, 정산지연→SETTLEMENT_DELAY,
돌발지출→EMERGENCY_EXPENSE를 명시한다. 기타는 null로 유지하고 임의 CUSTOM을 넣지 않는다.
유형이 있어도 금액 단위·입력 의미가 불명확하면 프론트 저장을 막는다.
기존 API REVIEW 상태와 진행 중301 / FE-011 CARD-09/10 작업은 그대로 보존한다.

## Migration 적용 순서 — 배포 선행 조건

448의 Simulation V25를 먼저 통합·적용한 뒤 306의 V26, 이어서 311의 V27을 적용해야 한다.
파일명이 겹치지 않는다는 것만으로 순서 문제가 해결되지 않는다. 기본 Flyway 설정에서 V26을
먼저 적용한 DB에 뒤늦게 도착한 V25는 자동 적용되지 않는다. 이번 독립 테스트 DB의 V26
검증은 448/V25 통합 인수를 대체하지 않는다. 이미 V26이 선행 적용된 공유 DB가 있다면
배포를 멈추고 이력과 데이터를 확인해 명시적 대응을 결정한다. 자동 `outOfOrder` 활성화,
`repair`, 이력 삭제, 볼륨 초기화는 하지 않는다. 공유·운영 DB에는 이번 migration을 적용하지 않았다.

SIM01 replay rejects `retryOfJobId != null`: JOB03 operation keys cannot be presented as original
SIM01 request keys even when retryOf copies the publicOperation marker and frozen input. Lookup
uses the canonical intake-key mapping first, then the Job row key used by the existing retry service.

## 2026-09-17 후속 통합 — Develop 47265a8f / MR !182 이후

사용자가 병합한 FE-013 기간·운영 유형·5단계 화면을 유지하면서 기존 API 연결을 통합한다.
사용자 승인 범위는 작업 보존 커밋, 최신 Develop 로컬 병합, 검증·커밋·푸시이며 MR 생성/병합은 제외한다.

- 운영 유형은 KEEP_RESERVE/MAX_REVENUE 코드로 끝까지 전달한다. 표시 라벨을 서버 정책으로
  해석하지 않으며, 최고 매출형을 저장할 때 reserveRatio는 null이다.
- 같은 카드의 회차 겹침 안내와 별도 카드의 동시 실행 허용을 보존한다.
- 새 Twin 준비 상태는 Financial 내부 simulationReady 단독 값으로 판단하지 않는다.
  Financial 동결 baseline의 monthly 준비 상태와 Simulation의 실제 SUCCEEDED 계산을 확인하고,
  사업장·매장·Twin 버전·schema2·asOf·가정 버전·모델·최소 잔액·12개월이 일치해야 생성/실행한다.
  미완료 계산은 TWIN_NOT_READY이며 불일치는 SERVICE_UNAVAILABLE이다. 기존 초안 조회는 이 차단과 분리한다.
- Develop에는 기본 예상 V25가 포함돼 있다. V26은 그대로 유지하고 311의 V27은 별도 후속이다.
- 저장형 배치 화면의 드래그·추천 배치·나비효과 편집은 여전히 연결 대상 후속으로 비활성이다.
  기존 화면 확인용 CARD-09 테스트는 화면 모드에서 유지한다. 이 통합으로 AI 편집까지 완료됐다고 주장하지 않는다.
- 이번 환경에서 Docker Desktop Secrets Engine이 시작 실패하여 DB/공개 HTTP/브라우저 통합 재검증은
  완료하지 못했다. 과거 격리 HTTP 기록은 이번 Develop 조합의 검증을 대체하지 않는다.
  상세 명령·실행 결과는 verification/2026-09-17-fe306-develop-integration.md에 기록한다.