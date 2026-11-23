# 진단 요약 리포트 AI 요약 · Financial Tool Gateway

작성일: 2026-09-08

Jira: S15P21A308-404 (Sprint 4)

근거 Requirement:
- FR-AI-022 — 진단 요약 리포트는 확정 Twin 수치를 근거로 문장 요약
- FR-AI-010 — 잔액·이자·Cash Gap을 직접 계산·수정하지 않음
- FR-AI-013 — AI 장애 시에도 기존 조회 경로를 유지
- FR-AI-014 — 가정·데이터 기준 시점·Twin 버전 표시
- FR-AI-019 — 원문 계좌번호·인증정보·불필요한 개인정보 미전달
- FR-AI-020 — 조회·설명 전용, 상태 변경 금지
- FR-NORM-002 — 현금흐름 상태값 `OBSERVED` / `EXPECTED` / `PLANNED` / `SCENARIO`
- NFR-006 — 민감정보 마스킹
- NFR-007 — 사업장 격리
- NFR-034 — AI Tool은 마스킹·집계 데이터만 전달

관련 API:
- AI-15 (`REVIEW`) — `GET .../diagnostics/summary`. 이 Spec이 그 계약을 구현한다
- TWIN-02 · TWIN-03 — 같은 Twin을 조회하지만 수치 전달용이고 AI 요약이 아니다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-08-ai-tool-gateway.md` — 게이트 기계의 원본. 이 Spec은 그것을 financial로 복제한다

요구사항과 차이:
- 있음 — `E3` 내부 컨텍스트 전달 규약 미정 · `E4` `twinVersion` 의미 불일치

API 변경 여부:
- 있음 — `AI-15`의 미정 항목 2개를 이 Spec에서 확정한다 (아래 `## API 영향`)

Event Contract 변경 여부:
- 없음

---

## 목표

`AI-15`(진단 요약 리포트)를 구현할 수 있도록 **`financial-service`에 Tool Gateway를 두고 `TwinReadTool`을 만든다.**

`AI-15`의 근거는 `financial` 스키마의 확정 Twin이다. 그러면 게이트도 financial에 있어야 한다 — 다른 서비스의 게이트를 REST로 부르면 주인이 아닌 쪽이 금융 숫자를 검증하게 되고, 원본이 마스킹 관문을 우회한다 (AI 경계 가이드 §4).

---

## 구현 범위

### 1. 게이트 기계 복제

`simulation/ai/toolgateway`의 기계를 `financial/ai/toolgateway`로 복제한다. 패키지 선언과 `ErrorCode`·`BusinessException` import만 바꾸고 **로직은 동일하게 유지한다.**

| 계층 | 파일 |
|---|---|
| `domain/` | `ToolCode` `CapabilityCode` `CapabilityStatus` `CapabilityReason` `SourceType` `ToolOutcome` `ToolBasis` `AiRequestContext` `ToolCallRequest` `SanitizedToolCall` `ToolResult` `ReadOnlyTool` |
| `application/` | `ToolRegistry` `ToolCallValidator` `OwnershipGuard` `BasisGuard` `CapabilityGate` `ToolExecutor` `ToolExecutionPolicy` `ToolAuditLogger` `ToolGatewayConfig` |

`ToolCode`의 항목은 financial 것으로 바꾼다 — `TWIN_SUMMARY_READ` 하나다. `simulation`의 4종을 그대로 가져오지 않는다.

### 2. `TwinReadTool` — financial 고유

확정 Twin 버전과 해당 월 집계를 읽는다. **Internal REST가 아니라 자기 스키마 직접 조회다** (CLAUDE.md §6 — 소유 서비스의 정상 경로).

| 근거 테이블 | 용도 |
|---|---|
| `financial.financial_twin` | 사업장·매장 → Twin 연결. 격리 조건이 여기 걸린다 |
| `financial.financial_twin_version` | 확정 버전·기준 시각·현재 잔액·미분류/미대사 건수 |
| `financial.financial_twin_cash_flow` | 월 유입·유출·카테고리별 집계 |

세 테이블 모두 `V1__init_financial.sql`에 있다. **새 Migration이 필요하지 않다.**

### 3. `ErrorCode`에 `AI_RATE_LIMITED` 추가

`ToolExecutor`가 큐 초과 시 던진다. simulation에만 있어서 financial에도 넣는다 — 복제 비용이 처음 드러나는 지점이다.

### 4. 계약값 정합 테스트

두 서비스의 `CapabilityReason`·`CapabilityStatus`·`ToolOutcome` 값 집합이 같은지 테스트로 잠근다. 복제의 최대 위험은 **한쪽만 값을 늘려 프런트가 모르는 값을 받는 것**이다.

---

## 제외 범위

| 항목 | 이유 |
|---|---|
| `AI-15` Controller | 이 Spec은 게이트와 Tool까지다. 엔드포인트는 후속 이슈 |
| AI Service 호출 · 프롬프트 | 게이트 위 계층 |
| 요약 문장 교차검증기 | 게이트 위 계층. 규칙은 `AI-15` §6에 있다 |
| PII 마스킹 규칙 구현 | Twin 집계값은 이미 마스킹 대상이 아니다. 원문 거래를 읽지 않는다 |
| Flyway Migration | 읽기만 한다 |
| 게이트 기계의 공통 모듈화 | 두 번째 복제다. 세 번째가 생기면 그때 판단한다 (CLAUDE.md §8) |

---

## 핵심 설계

### 설계 1 — 원본과 로직을 다르게 하지 않는다

복제의 유일한 정당화는 **같음**이다. 다르게 만들면 두 서비스의 AI 게이트가 서로 다른 규칙으로 동작하고, 그건 복제보다 나쁘다.

그래서 `simulation` 원본과 다음이 동일하다.
- `businessId`·`storeId`를 Tool 파라미터로 선언하지 않는다 (`RESERVED_PARAMETERS` 폐기)
- 쓰기 Tool 인터페이스가 없다 (`ReadOnlyTool`만)
- 거절 6종과 부분 실패 격리
- 전용 Executor·Timeout·유계 큐

바꾸는 것은 **`ToolCode` 항목**뿐이다. 그건 서비스마다 다른 것이 정상이다.

### 설계 2 — `TwinReadTool`은 확정 실적만 센다

```sql
WHERE cf.flow_status = 'OBSERVED'      -- 확정만. EXPECTED·PLANNED·SCENARIO 제외
  AND cf.affects_cash_balance = TRUE   -- 잔액에 영향 없는 항목 제외
```

요약은 "이번 달 무슨 일이 있었나"다. 예정·계획을 섞으면 사용자가 실적으로 읽는다. 향후 전망은 `TWIN-05`(기준 미래)·`SIM-*` 영역이다 (FR-AI-022 인수 조건).

`INTERNAL_TRANSFER`는 집계에서 제외한다 — 계좌 간 이동은 매출도 비용도 아니다 (기획서 §21).

### 설계 3 — 월 경계는 KST로 자른다

`occurred_at`은 `TIMESTAMPTZ`이고 전 구간 KST다 (`ClockConfig`, 컨테이너 TZ, 컬럼 타입이 모두 일치). UTC로 자르면 매월 1일 09:00 이전 거래가 앞 달로 밀린다.

경계는 `[월초 00:00+09:00, 다음 달 1일 00:00+09:00)` 반열린 구간으로 계산한다.

### 설계 4 — 미래 월은 거절한다

Twin에 데이터가 없으면 0원 요약이 만들어지고, 사용자는 그걸 "이번 달 매출 0원"으로 읽는다. 기준 시각(`as_of_at`)보다 뒤인 월은 `VALIDATION_ERROR`로 막는다.

### 설계 5 — 미분류·미대사를 감춘다면 요약이 거짓이 된다

`financial_twin_version`의 `unclassified_transaction_count`·`unmatched_settlement_count`를 payload에 함께 담는다. `AI-15`의 `coverage`가 이 값이고, 0보다 크면 화면이 "미분류 거래가 남아 있습니다"를 표시한다.

요약 문장이 "매출이 늘었습니다"라고 말할 때 미분류 30건이 숨어 있으면, 그 문장은 근거가 부족한 것이다.

### 설계 6 — 반환값이 요약의 정본이다

`TwinReadTool`이 돌려준 값이 교차검증의 기준이다. 상위 계층은 AI 문장의 금액·비율을 이 값과 대조하고, 하나라도 다르면 **요약 전체를 폐기**한다 (FR-AI-010, FR-AI-022).

금액은 모두 원 단위 정수다. 비율만 소수점을 쓰고, 그건 금액이 아니므로 `NFR`의 정수 규칙에 걸리지 않는다.

### 설계 7 — `version_no`를 반환한다

`AI-15`의 `basis.twinVersion`은 **버전 번호**다. financial이 `version_no`를 소유하므로 그대로 쓴다.

`simulation`의 `SimulationResultReadTool`은 `twin_version_id`(내부 PK)로 매칭한다 — financial 스키마를 읽을 수 없어 번호↔id 변환 수단이 없기 때문이다. **두 서비스가 같은 이름으로 다른 값을 쓰고 있고, 그게 `E4`다.**

---

## API 영향

`AI-15`의 미정 항목 2개를 이 Spec에서 확정한다. `api-spec/endpoints/ai.md`를 같은 변경에서 수정한다.

| 항목 | 확정 |
|---|---|
| AI 장애 시 응답 | `503` 대신 **`200` + `summaryStatus=UNAVAILABLE`** + `metrics`·`basis`. `FR-AI-013`(화면 유지)에 맞다 |
| `month`와 Twin 버전 관계 | **최신 확정 버전 + 그 버전의 해당 월 집계.** 월별로 버전을 되감지 않는다 |

Controller는 만들지 않으므로 `schema.d.ts` 재생성은 필요 없다.

---

## DB 영향

없음. `financial` 스키마를 **읽기만** 한다.

| 테이블 | 용도 |
|---|---|
| `financial.financial_twin` | 사업장·매장 격리 |
| `financial.financial_twin_version` | 확정 버전·기준 시각·잔액·coverage |
| `financial.financial_twin_cash_flow` | 월 유입·유출·카테고리 집계 |

Migration 파일을 만들지 않는다. 다른 서비스 스키마에 접근하지 않는다.

`financial_twin_*`에 데이터를 쓰는 코드는 아직 없다 (`BE-016`~`BE-018`, 김민서). 테스트는 픽스처로 한다.

---

## Event 영향

없음.

---

## 예외 상황

### E1 — 게이트 기계를 복제한다 (결정)

`financial`이 `simulation`의 게이트를 import 할 수 없다. `ArchitectureRulesTest`의 `noCrossServiceDependency`가 막고, 공유 라이브러리 모듈도 없다 (`settings.gradle`에 앱 5개).

**결정**: 복제한다. 이 저장소가 `PublicId`·`ErrorCode`·`BusinessException`·`RequestIdFilter`를 **5개 서비스에 각각** 두는 관례와 같다 (`PublicId`는 package 줄만 다르고 내용이 동일).

**대안과 비용**

| 안 | 비용 |
|---|---|
| 복제 (채택) | 게이트 기계 약 1,230줄. 버그 수정이 2곳 |
| 공통 모듈 신설 | `settings.gradle` 변경 + 5개 서비스 빌드 영향. **기존 관례를 깨는 결정**이라 팀 승인 필요 |
| AI Service로 몰기 | 독립 검증 상실 (생성자 = 검증자). 금융 서비스에서 받아들이기 어렵다 |

**세 번째 복제가 생기면 다시 판단한다.** `AI-07`(이상변화 설명)이 Notification 소유로 확정되면 그때가 세 번째다.

### E2 — 계약값이 어긋날 위험 (테스트로 잠금)

복제의 최대 위험은 한쪽만 enum 값을 늘리는 것이다. 컴파일도 기존 테스트도 잡지 못한다.

두 서비스의 `CapabilityReason`·`CapabilityStatus`·`ToolOutcome` 값 이름 집합을 비교하는 테스트를 둔다. 다르면 실패한다.

`ToolCode`는 서비스마다 다른 것이 정상이므로 비교하지 않는다.

### E3 — 내부 컨텍스트 전달 규약이 정의되지 않았다 (팀 확인 필요)

`OwnershipGuard`가 신뢰할 `businessId`의 출처가 미정이다. `architecture-rules.md` §1.1의 한 줄이 전부이고 헤더 이름·서명 방식이 없다.

이전 Spec(`2026-09-08-ai-tool-gateway.md` E3)과 같은 문제이며 같은 방식으로 우회한다 — `AiRequestContext`를 값 타입으로 두고 HTTP 해석 구현체를 만들지 않는다.

### E4 — `twinVersion`이 두 서비스에서 다른 값을 가리킨다 (팀 확인 필요)

| 서비스 | 사용 값 | 이유 |
|---|---|---|
| financial | `version_no` (버전 번호) | Twin 소유자라 번호를 안다 |
| simulation | `twin_version_id` (내부 PK) | `financial` 스키마를 읽을 수 없어 변환 수단이 없다 |

`TWIN-03`은 경로 변수를 "Twin 버전 번호"로 설명하고 `AI-11`·`AI-15`의 `basis.twinVersion`도 번호로 보인다. **simulation 쪽이 계약과 어긋나 있다.**

김민서(Twin 소유)·최태선(SimulationRun 소유)과 확정이 필요하다. 확정 방향 2개 — ① Twin Internal REST에 번호→id 조회를 추가하거나, ② `simulation_run`에 `twin_version_no`를 함께 저장한다.

### E5 — 런타임 예외 처리

| 상황 | 처리 |
|---|---|
| 확정 Twin이 없다 | 빈 결과. 게이트가 `NO_DATA_AVAILABLE` 경고로 바꾼다. 상위가 `409 TWIN_NOT_READY` 판정 |
| 요청 월에 확정 흐름이 0건 | 오류가 아니다. 금액 0과 `NO_DATA_AVAILABLE` 경고 |
| 기준 시각보다 미래 월 | `VALIDATION_ERROR` |
| Tool Timeout | 해당 Tool만 실패. `AI-15`는 Tool이 하나라 결과적으로 요약 불가 |
| 미분류·미대사가 많다 | 요약은 만들되 `coverage`로 노출한다 |

---

## 테스트 기준

### 정상 흐름

- 확정 Twin의 최신 버전과 해당 월 유입·유출·순현금흐름을 반환한다
- 카테고리 집계로 재료비 비중을 계산한다
- `version_no`·`as_of_at`·`sourceSyncedAt`·`coverage`가 payload에 담긴다
- 금액이 모두 원 단위 정수다

### 실패 흐름

- 다른 사업장 컨텍스트로는 읽히지 않는다 (`NFR-007`)
- 다른 매장 컨텍스트로는 읽히지 않는다
- 확정 Twin이 없으면 빈 결과다 (오류 아님)
- `EXPECTED`·`PLANNED`·`SCENARIO` 흐름은 집계에서 제외된다 (설계 2)
- `affects_cash_balance=false`·`INTERNAL_TRANSFER`는 제외된다
- 기준 시각보다 미래 월은 거절된다 (설계 4)

### Edge Case

- 월 경계 거래(1일 00:30 KST)가 그 달에 포함된다 (설계 3)
- 요청 월에 흐름이 0건이면 금액 0 + `NO_DATA_AVAILABLE`
- 미분류 거래가 있으면 `coverage`에 노출된다 (설계 5)
- 게이트가 쓰기 Tool 이름을 거절한다
- LLM이 제안한 `businessId`를 버리고 컨텍스트 범위로 실행한다
- **두 서비스의 `CapabilityReason`·`CapabilityStatus`·`ToolOutcome` 값 집합이 같다** (E2)

### 실행 명령

```bash
./gradlew :financial-service:test
./gradlew test
```

`PostgresTestSupport`로 Testcontainers를 띄우고 픽스처를 적재한다. `financial_twin_*`에 쓰는 코드가 없으므로 테스트 픽스처를 직접 만든다. **`@AfterEach`로 반드시 정리한다** — 공유 컨테이너를 오염시키면 다른 테스트가 FK 위반으로 깨진다 (이전 Spec 구현에서 실제로 겪었다).
