# 앞서가게 SDD 적용 가이드

> **한 줄 요약**
> `FR / NFR / BR` → `Spec` → `API / Event / DB` → `Code` → `Test`
>
> Requirements · API 명세 · Event Contract는 **현재 시스템의 정본(Living Document)** 으로 계속 유지하고,
> 중요한 작업은 **구현 전에 짧은 Spec**으로 방향을 맞춘 뒤 개발한다.
> 완료된 Spec은 Merge 시 **동결**하여 변경 당시의 설계 기록으로 남긴다.

이 가이드는 특정 AI Agent(Claude Code, Codex 등)나 개인 하네스에 의존하지 않는다.
도구는 각자 자유롭게 고르되, **아래 공통 개발 절차는 팀 전원이 지킨다.**

---

## 0. Agent 사용법 (먼저 읽는 절)

### 0-1. 이 문서를 읽어야 하는 신호

| 신호 | 이 문서에서 볼 절 |
|---|---|
| 기능 구현을 시작하려 함 | §1, §13, §14 |
| Spec을 써야 하는지 판단 | §25 |
| Spec 파일을 새로 작성 | §8, §9 |
| Requirement ID를 인용 | §4 |
| API 계약이 바뀔 것 같음 | §5, §19 |
| Kafka Topic/Payload가 바뀔 것 같음 | §7, §20 |
| "이걸 바꾸면 어떤 문서를 고쳐야 하지?" | §21 변경 판단표 |
| 요구사항이 확정되지 않음 / 문서끼리 충돌 | §17 OQ |
| 구현이 끝나 검증 중 | §23 |

### 0-2. Agent가 반드시 지키는 행동 규칙

```
작업 시작    → Requirement(FR/NFR/BR)부터 확인
Spec 작성    → API / Event / DB / 기존 코드 영향 확인
Spec 확인 전 → 구현 시작하지 않음
구현         → 확인된 Spec 범위만
충돌·미결정  → 임의 결정하지 않고 OQ로 기록
완료         → Requirement · 계약 · Spec · 코드 · 테스트 일치 검증
```

### 0-3. 절대 하지 않는 것 (Agent 기준)

- 존재하지 않는 Requirement ID를 만들어 인용하지 않는다.
- Spec 안에서 **새 Requirement를 정의하지 않는다.** (§10)
- Requirement 문구를 임의로 해석·변경하지 않는다.
- 코드를 먼저 바꾸고 문서를 나중에 맞추지 않는다. (§22)
- 이미 Merge된 Spec을 수정하지 않는다. (§11)

---

## 1. SDD란?

SDD(Specification-Driven Development)는 기능을 구현하기 전에
**무엇을 만들어야 하고, 어떤 조건을 만족해야 하는지**를 먼저 명확히 한 뒤,
이를 기준으로 구현하는 개발 방식이다.

AI Agent를 쓰면 자연어 지시만으로 빠르게 코드를 작성할 수 있지만,
**요구사항을 잘못 이해하면 잘못된 방향으로도 매우 빠르게 구현할 수 있다.**

```
요구사항 확인
    ↓
관련 API · 이벤트 · DB 확인
    ↓
작업별 Spec 작성
    ↓
팀원 확인
    ↓
구현
    ↓
검증
    ↓
MR
```

**핵심은 코드를 작성하기 전에 방향을 한 번 확인하는 것이다.**

SDD의 목적은 문서를 많이 만드는 것이 아니라,
**요구사항 · API · 이벤트 계약 · 구현 사이의 해석 차이를 코드 작성 전에 발견하는 것**이다.

---

## 2. 문서의 역할 구분

```
                     Requirements
            무엇을 만들어야 하는가
          FR / NFR / Business Rule
                        │
                        ▼
                    작업별 Spec
             이번 작업을 어떻게 할 것인가
                        │
           ┌────────────┼────────────┐
           ▼            ▼            ▼
       API 명세     Event Contract    DB
       HTTP 계약      서비스 계약    Schema
           │            │            │
           └────────────┼────────────┘
                        ▼
                       코드
                        │
                        ▼
                      테스트
```

| 문서 | 답하는 질문 | 수명 |
|---|---|---|
| **Requirements** (FR/NFR/BR) | 시스템이 무엇을 해야 하는가 | Living |
| **API 명세** | 클라이언트가 어떤 HTTP 계약으로 쓰는가 | Living |
| **Event Contract** | 서비스 간 비동기 계약은 무엇인가 | Living |
| **작업별 Spec** | **이번 작업**에서 무엇을 어떻게 바꾸는가 | Merge 시 **동결** |
| 코드 | Spec을 실제로 구현한 결과 | — |
| 테스트 | 구현이 Requirements·Spec을 만족하는지 검증 | — |

### 2-1. Requirements — 최상위 기준(Source of Truth)

**FR — Functional Requirement**
사용자 또는 시스템이 제공해야 하는 기능 요구사항.

```
FR-TWIN-003
Twin 생성 기준 시점과 버전을 관리해야 한다.

FR-TWIN-004
신규 데이터나 사용자 수정 반영 시 새 버전을 생성해야 한다.
```

**NFR — Non-Functional Requirement**
성능, 정합성, 안정성, 결정론, 멱등성 등 시스템이 만족해야 하는 비기능 요구사항.

```
NFR-001
NFR-020
NFR-021
```

NFR은 단순 부가 조건이 아니다.
Simulation Engine의 **결정론**, **Outbox**, **멱등성** 등 **아키텍처 설계의 근거**가 되는 요구사항도 포함된다.

**BR — Business Rule**
도메인에서 반드시 지켜야 하는 업무 규칙.

```
BR-002
BR-005
BR-016
BR-025
BR-026
```

Requirements는 현재 시스템 기준으로 계속 갱신하는 **Living Document**다.

### 2-2. API 명세

다음을 정의한다.

```
API ID
Endpoint
HTTP Method
인증 · 인가
Request
Response
HTTP Status
Error Code
API에서 보장하는 동작
관련 Requirement
관련 Event
```

API 명세는 Requirements보다 **상위 문서가 아니다.** 충돌하면:

```
API 명세가 잘못됨
→ API 명세 수정

Requirement 자체를 바꿔야 함
→ 팀 논의
→ Requirement 수정
→ API 영향 확인
```

### 2-3. Event Contract

서비스 간 비동기 통신에서 지켜야 하는 계약. **정본은 다음 한 파일이다.**

```
docs/event-contract.md
```

정의 대상:

```
Event Envelope · Topic · DLT · schemaVersion
Producer 책임 · Outbox 규칙
Consumer 책임 · 멱등성 · Consumer Group 규칙
Simulation Job 접수 경로
```

Event Contract는 단순 구현 참고 문서가 아니라,
**Producer와 Consumer가 서로 지켜야 하는 서비스 간 계약**이다. → Living Document.

> 향후 이벤트 수가 크게 늘어 문서가 지나치게 커지면 `docs/event-spec/` 으로 분리할 수 있다.
> **현재는 분리하지 않는다.**

### 2-4. 작업별 Spec

구현 전에 작성하는 **작업 단위 설계 계약**. 포함 내용:

```
근거 Requirement · 관련 API · 관련 Event
목표 · 구현 범위 · 제외 범위 · 핵심 설계
API 영향 · DB 영향 · Event 영향
예외 상황 · 테스트 기준
```

Spec은 시스템 전체를 설명하는 문서가 아니다.
**특정 변경 작업에서 무엇을 어떻게 바꿀 것인지** 정의하는 문서다.

### 2-5. 코드와 테스트

리뷰에서는 "이 코드가 동작하는가?"만 보지 않는다.

- Requirements를 만족하는가?
- API 계약을 지키는가?
- Event Contract를 지키는가?
- Spec대로 구현됐는가?
- 테스트로 검증되는가?

---

## 3. 문서 구조

```
docs/
│
├─ requirements/
│  ├─ README.md
│  │
│  ├─ FR-AUTH.md
│  ├─ FR-DATA.md
│  ├─ FR-NORM.md
│  ├─ FR-REC.md
│  ├─ FR-TWIN.md
│  ├─ FR-SCN.md
│  ├─ FR-SIM.md
│  ├─ FR-OPT.md
│  ├─ FR-RES.md
│  ├─ FR-BT.md
│  ├─ FR-JOB.md
│  ├─ FR-ALERT.md
│  ├─ FR-AI.md
│  │
│  ├─ NFR.md
│  └─ BR.md
│
├─ api-spec/
│  ├─ README.md
│  │
│  ├─ common/
│  │  ├─ common-policy.md
│  │  └─ error-code.md
│  │
│  ├─ auth/
│  ├─ financial/
│  ├─ simulation/
│  └─ ...
│
├─ event-contract.md
│
├─ specs/
│  ├─ 2026-09-05-twin-rebuild.md
│  ├─ 2026-09-06-outbox-publisher.md
│  └─ ...
│
└─ open-questions.md
```

> 현재 저장소의 실제 상태는 **부록 A**를 확인한다.

---

## 4. Requirements 관리 단위

### 4-1. FR — Prefix 1개 = 파일 1개

현재 프로젝트에서 사용하는 FR Prefix는 **13개**다.

```
FR-AUTH-*  → requirements/FR-AUTH.md
FR-DATA-*  → requirements/FR-DATA.md
FR-NORM-*  → requirements/FR-NORM.md
FR-REC-*   → requirements/FR-REC.md
FR-TWIN-*  → requirements/FR-TWIN.md
FR-SCN-*   → requirements/FR-SCN.md
FR-SIM-*   → requirements/FR-SIM.md
FR-OPT-*   → requirements/FR-OPT.md
FR-RES-*   → requirements/FR-RES.md
FR-BT-*    → requirements/FR-BT.md
FR-JOB-*   → requirements/FR-JOB.md
FR-ALERT-* → requirements/FR-ALERT.md
FR-AI-*    → requirements/FR-AI.md
```

여러 Prefix를 하나의 거대한 파일에 몰아넣지 않는다.

```
❌ 60-simulation.md 하나에 FR-SCN / FR-SIM / FR-OPT / FR-RES / FR-JOB / FR-BT 전부

✅ FR-SCN.md · FR-SIM.md · FR-OPT.md · FR-RES.md · FR-JOB.md · FR-BT.md 로 분리
```

### 4-2. NFR

```
requirements/NFR.md
```

FR과 마찬가지로 Spec에서 근거 Requirement로 참조한다.

```
근거 Requirement:
- NFR-020
- NFR-021
```

### 4-3. BR

```
requirements/BR.md
```

Spec은 기능 요구사항뿐 아니라 **필요한 경우 Business Rule도 반드시 참조한다.**

```
근거 Requirement:
- FR-SIM-004
- NFR-001
- BR-016
```

---

## 5. API 명세 관리 단위

**도메인별 폴더 + API 하나당 Markdown 파일 하나.**

```
api-spec/financial/
├─ TWIN-01-create-financial-twin.md
├─ TWIN-02-get-financial-twin.md
└─ TWIN-03-rebuild-financial-twin.md
```

이유:

- 관련 API만 선택적으로 읽을 수 있다.
- MR에서 어떤 API가 변경됐는지 쉽게 확인할 수 있다.
- 여러 팀원이 다른 API를 수정할 때 Conflict가 줄어든다.
- API 문서가 지나치게 커지는 것을 방지한다.
- API ID와 문서를 쉽게 연결할 수 있다.

---

## 6. API 공통 규칙

모든 API에 적용되는 내용을 개별 API 문서마다 반복하지 않는다.

```
api-spec/common/
├─ common-policy.md   → 공통 Response Format, JWT 인증 규칙,
│                       Pagination, 날짜/시간 Format, HTTP Status 기준
└─ error-code.md      → COMMON-* / AUTH-* / TWIN-* / SIM-* ...
```

개별 API는 필요한 공통 문서를 **참조**한다.

---

## 7. Event Contract 관리

정본: `docs/event-contract.md`

**확인·수정이 필요한 변경:**

```
새 Event 발행 · 기존 Event Payload 변경
Topic 추가/삭제/변경 · schemaVersion 변경 · DLT 변경
Producer 책임 변경 · Consumer 책임 변경
Consumer Group 규칙 변경 · Outbox 정책 변경 · 멱등성 정책 변경
```

**수정하지 않는 변경 (계약이 동일한 내부 구현):**

```
Consumer 내부 클래스 분리
메서드 이름 변경
Repository 구현체 변경
```

---

## 8. Spec 관리 단위

**작업 하나당 Markdown 파일 하나.** 파일명은 **API ID에 종속시키지 않는다.**

```
❌ specs/TWIN-03-financial-twin-rebuild.md
✅ specs/2026-09-05-twin-rebuild.md
```

이유: API가 없는 작업도 많기 때문이다.

```
Kafka Consumer · Outbox Publisher · Batch Job · Scheduler
Simulation Engine 내부 로직 · DB Migration · Retry 정책 · Infra 변경
```

하나의 Spec이 여러 API 또는 여러 Event를 변경할 수도 있다.
따라서 **연결 관계는 Spec 내부에서 명시한다.**

```
근거 Requirement:
- FR-TWIN-004
- NFR-001

관련 API:
- TWIN-03

관련 Event:
- FINANCIAL_TWIN_UPDATED
```

없으면 반드시 `없음`이라고 적는다.

```
관련 API: 없음
관련 Event: 없음
```

---

## 9. Spec 기본 형식

파일 위치: `docs/specs/YYYY-MM-DD-{작업명}.md`

````markdown
# 작업명

작성일: YYYY-MM-DD

근거 Requirement:
- FR-...
- NFR-...
- BR-...

관련 API:
- API-ID
- 또는 없음

관련 Event:
- EVENT_NAME
- 또는 없음

이전 Spec:
- 없음
- 또는 이전 Spec 경로

요구사항과 차이:
- 없음
- 또는 관련 OQ

API 변경 여부:
- 없음
- 있음

Event Contract 변경 여부:
- 없음
- 있음

## 목표

이번 작업에서 달성해야 하는 결과.

## 구현 범위

- 이번에 구현하는 것

## 제외 범위

- 이번 작업에서 하지 않는 것

## 핵심 설계

- 주요 구현 방식
- 트랜잭션
- 동시성
- 멱등성
- Retry 등 필요한 핵심 판단

## API 영향

없음 또는 구체적 변경 내용

## DB 영향

없음 또는 Schema/Data 변경 내용

## Event 영향

없음 또는 Topic/Payload/Consumer/Producer 변경 내용

## 예외 상황

- 실패 상황
- 경계 조건

## 테스트 기준

- 정상 흐름
- 실패 흐름
- 주요 Edge Case
````

**해당 사항이 없더라도 항목 자체를 생략하지 않고 `없음`을 명시한다.**

---

## 10. Spec에서 Requirement를 다시 만들지 않는다

```
❌ Spec
   └─ Added Requirements
      ├─ Requirement A
      └─ Requirement B
```

Requirement는 **기존 정본을 참조**한다.

```
Requirements

FR-TWIN-004
      │
      │ 참조
      ▼

Spec

근거 Requirement:
- FR-TWIN-004
```

새로운 FR·NFR·BR이 필요하다면 **먼저 팀에서 Requirement 변경 여부를 판단한다.**
가이드의 예시에서도 실제 존재하는 Requirement를 잘못 해석하거나 새 의미를 만들어내지 않는다.

---

## 11. Spec의 수명 — Merge 시 동결

Spec은 Living Document가 **아니다.** 특정 변경 작업의 **설계 기록**이다.

```
Spec 작성 → 팀원 확인 → 구현 → 검증 → MR → Merge → Spec 동결
```

Merge 이후 현재 구현에 맞추려고 기존 Spec을 계속 수정하지 않는다.
**같은 기능을 다시 변경하면 새 Spec을 작성한다.**

```
2026-09-05-simulation-job-routing.md
        ↓  Merge
추가 변경 발생
        ↓
2026-09-20-simulation-job-retry.md
```

새 Spec에서 이전 Spec을 연결한다.

```
이전 Spec:
- 2026-09-05-simulation-job-routing.md
```

---

## 12. Living Document와 동결 문서

```
Living Document
├─ Requirements (FR / NFR / BR) → 현재 시스템이 무엇을 해야 하는가
├─ API Spec                     → 현재 HTTP API 계약
└─ Event Contract               → 현재 비동기 서비스 계약

동결 문서
└─ Spec → 특정 작업의 변경 설계, Merge 후 동결
```

---

## 13. 실제 개발 흐름

```
작업 내용 확인
      ↓
관련 Requirement 확인
      ↓
관련 API 확인
      ↓
관련 Event Contract 확인
      ↓
DB · 기존 코드 확인
      ↓
Spec 작성
      ↓
팀원 또는 담당자 확인
      ↓
구현
      ↓
테스트
      ↓
검증
      ↓
MR
```

Spec과 코드를 **별도 MR로 분리할 필요는 없다.** 같은 MR에 들어가도 된다.
중요한 것은 **코드 구현 전에 Spec을 확인했다는 사실**이다.

---

## 14. Spec 작성 단계

```
1. 관련 FR 검색
2. 관련 NFR 검색
3. 관련 BR 검색
4. 관련 API 명세 검색
5. 관련 Event Contract 검색
6. 관련 DB Schema 확인
7. 기존 코드 확인
8. 아키텍처 규칙 확인
9. 영향 범위 분석
10. Spec 작성
```

저장 위치: `docs/specs/`

### 핵심 원칙 — Spec 작성 단계에서는 구현하지 않는다

```
Requirement 분석    O
API 분석            O
Event 분석          O
DB 분석             O
코드 분석           O
Spec 작성           O

실제 기능 구현      X
```

이를 **어떤 방식으로 강제할지는 각 팀원이 사용하는 AI Agent 또는 하네스에 맡긴다.**
팀 공통 가이드에서는 특정 Slash Command·Hook·Permission 설정을 강제하지 않는다.

---

## 15. 구현 단계

구현 전에 다음 연결을 다시 확인한다.

```
FR / NFR / BR
      ↓
API / Event Contract
      ↓
Spec
```

그리고 **확인된 Spec 범위만 구현한다.**
Spec 범위를 넘어서는 중요한 설계 변경이 필요하면 **임의로 진행하지 않는다.**

---

## 16. 구현 중 새로운 문제가 발견된 경우

```
Requirement에는 A라고 되어 있음
실제 구현에서는 추가 결정 B가 필요함
```

이때 구현자가 임의로 Requirement 또는 계약을 바꾸지 않는다.

```
충돌 또는 미결정 발견
        ↓
Open Question 기록
        ↓
팀 논의 → 결정
        ↓
필요하면 Requirement 수정
        ↓
API 영향 확인 → Event 영향 확인
        ↓
필요한 Living Document 수정
        ↓
현재 Spec 수정
        ↓
구현 재개
```

- 아직 Merge되지 않은 **현재 Spec은 수정할 수 있다.**
- 이미 Merge된 Spec은 **수정하지 않는다.**

---

## 17. Open Question(OQ)

`open-questions.md`는 Requirement나 설계가 확정되지 않았을 때 사용한다.

````markdown
## OQ-004 Simulation Job 접수 경로

### 관련 Requirement

관련 FR / NFR / BR

### 문제

Simulation Job을 어떤 경로로 접수할지 확정이 필요하다.

### 선택지

A. API 요청에서 직접 Job 생성

B. Event 기반 비동기 접수

### 영향

- API
- Event Contract
- Outbox
- Consumer
- 멱등성
- Job 상태 관리

### 결정

미정
````

실제 OQ 문서의 내용이 존재한다면 **그 정본을 그대로 기준으로 사용하고, 임의로 새로운 사실을 만들지 않는다.**
**결정 전에는 구현자가 임의로 선택하지 않는다.**

---

## 18. Requirement 변경 규칙

### FR — "기능의 행동이 달라지는가?"

```
단일 처리 → 다중 처리
사용자가 결과만 조회 → 결과 재생성 가능
```

### NFR — "만족해야 하는 품질·기술적 보장 조건이 달라지는가?"

```
멱등성 보장 방식 변경
결정론 보장 조건 변경
성능 목표 변경
장애 복구 조건 변경
```

NFR **내용 자체**가 달라지면 수정한다.
NFR을 만족하기 위한 **내부 구현만** 바뀌는 경우는 수정하지 않는다.

### BR — "비즈니스 규칙 자체가 달라지는가?"

```
처리 가능 조건 변경
정산 기준 변경
재계산 규칙 변경
업무 상태 전이 변경
```

### Requirement를 수정하지 않는 경우 (내부 구현 변경)

```
클래스 분리 · 메서드명 변경 · JPA → QueryDSL
Cache 적용 · DB Index 추가 · Repository 구현 변경
내부 Consumer 클래스 구조 변경
```

시스템이 지켜야 할 **외부 행동이나 규칙이 그대로라면** Requirement는 수정하지 않는다.
필요하면 **Spec만** 작성한다.

---

## 19. API 명세 변경 규칙

판단 기준: **클라이언트나 다른 서비스가 사용하는 HTTP API 계약이 달라지는가?**

```
Endpoint 변경 · HTTP Method 변경
Request 필드 변경 · Response 필드 변경
Status Code 변경 · Error Code 변경
API에서 보장하는 동작 변경
```

---

## 20. Event Contract 변경 규칙

판단 기준: **Producer와 Consumer 사이의 이벤트 계약이 달라지는가?**

```
Topic 추가/삭제/변경 · Payload 필드 변경 · schemaVersion 변경
DLT 변경 · Consumer Group 규칙 변경
Producer 책임 변경 · Consumer 책임 변경
Outbox 정책 변경 · 멱등성 계약 변경
```

Consumer 내부 메서드 분리처럼 **계약이 동일한 내부 구현 변경**이라면 수정하지 않는다.

---

## 21. 변경 판단 예시 (핵심 표)

| 변경 | Requirement | API 명세 | Event Contract | Spec |
|---|---|---|---|---|
| 클래스 분리 | X | X | X | 필요 시 |
| JPA → QueryDSL | X | X | X | O |
| Cache 추가 | X | X | X | O |
| DB Index 추가 | X | X | X | O |
| Response 필드 추가 | 영향 확인 | O | X | O |
| Request 구조 변경 | 영향 확인 | O | X | O |
| Endpoint 변경 | 영향 확인 | O | X | O |
| Kafka Payload 변경 | 영향 확인 | X | O | O |
| 새 Topic 추가 | 영향 확인 | X | O | O |
| Consumer 내부 클래스 분리 | X | X | X | 필요 시 |
| 멱등성 계약 변경 | NFR/BR 영향 확인 | X | O | O |
| 업무 규칙 변경 | O | 영향 확인 | 영향 확인 | O |

---

## 22. 변경 순서

Requirement 자체가 변경되는 경우:

```
Requirement
   ↓
API 영향 확인
   ↓
Event 영향 확인
   ↓
필요한 Living Document 수정
   ↓
Spec
   ↓
팀원 확인
   ↓
코드
   ↓
테스트
```

API 또는 Event에 영향이 없다면 해당 단계는 생략한다.
**코드를 먼저 변경하고 나중에 Requirements나 계약 문서를 맞추는 것을 기본 흐름으로 사용하지 않는다.**

---

## 23. 검증 단계 (구현 완료 후 체크리스트)

```
FR / NFR / BR
       ↓
API Spec / Event Contract
       ↓
Spec
       ↓
Code
       ↓
Test
```

관련 API나 Event가 없다면 해당 항목은 생략한다.

**Requirements 검증**
- [ ] 참조한 FR이 실제 존재하는가?
- [ ] 참조한 NFR이 실제 존재하는가?
- [ ] 참조한 BR이 실제 존재하는가?
- [ ] Requirement와 Spec의 해석이 일치하는가?
- [ ] 존재하지 않는 Requirement 의미를 Spec에서 새로 만들지 않았는가?

**API 검증**
- [ ] 관련 API ID가 실제 존재하는가?
- [ ] API 계약 변경이 명세에 반영됐는가?
- [ ] Controller / DTO와 API 명세가 일치하는가?

**Event 검증**
- [ ] 관련 Topic/Event가 실제 계약에 존재하는가?
- [ ] Payload와 Event Contract가 일치하는가?
- [ ] schemaVersion이 일치하는가?
- [ ] Producer / Consumer 책임이 계약과 일치하는가?
- [ ] 멱등성 · Outbox 규칙을 위반하지 않는가?

**Spec 검증**
- [ ] 구현 범위가 명확한가?
- [ ] 제외 범위가 명확한가?
- [ ] API · DB · Event 영향이 작성됐는가?
- [ ] 작업 범위를 넘어선 구현이 없는가?

**코드 검증**
- [ ] Spec대로 구현됐는가?
- [ ] 기존 아키텍처 규칙을 위반하지 않는가?
- [ ] Spec에 없는 중요한 설계 변경이 들어가지 않았는가?

**테스트 검증**
- [ ] 정상 흐름을 검증하는가?
- [ ] 실패 흐름을 검증하는가?
- [ ] 중요한 Edge Case가 누락되지 않았는가?

---

## 24. CI에서 검사할 내용

**CI는 Requirement의 의미를 판단하지 않는다.** CI가 담당하는 것은 **형식과 문서 연결 검사**다.

### CI FAIL로 처리 가능한 항목

```
Spec의 Requirement ID가 실제로 존재하지 않음
FR-SIM-*이 FR-SIM.md가 아닌 파일에 존재
FR-AI-*이 FR-AI.md가 아닌 파일에 존재
NFR-*이 NFR.md가 아닌 파일에 존재
BR-*이 BR.md가 아닌 파일에 존재
존재하지 않는 API ID 참조
API 파일명과 문서 내부 API ID 불일치
"요구사항과 차이: 있음" 인데 관련 OQ가 없음
"API 변경 여부: 있음" 인데 해당 API 명세 변경이 없음
"Event Contract 변경 여부: 있음" 인데 event-contract.md 변경이 없음
Spec 파일명 형식 오류
```

Requirement 파일 위치 검사 규칙:

```
FR-XXX-* → requirements/FR-XXX.md
NFR-*    → requirements/NFR.md
BR-*     → requirements/BR.md
```

### CI가 판정하면 안 되는 항목 (의미 판단 필요)

```
이 작업에 Spec이 필요한가?
이 변경이 핵심 데이터 변경인가?
이 작업이 작은 리팩터링인가?
이 변경이 실제 Requirement 변경인가?
```

### Spec 누락은 WARNING

```
backend/**/src/main/** 변경
+
docs/specs/** 변경 없음
```

```
⚠️ WARNING

구현 코드가 변경됐지만 이번 MR에 새 Spec이 없습니다.
Spec 생략 가능한 작업인지 Reviewer가 확인하세요.
```

오타 수정·작은 리팩터링에도 걸릴 수 있으므로 **CI 실패로 처리하지 않는다.**

---

## 25. 어떤 작업에 Spec을 작성하는가

**모든 작업에 Spec을 강제하지 않는다.**

| 구분 | 대상 |
|---|---|
| **Spec 생략 가능** | 오타 수정 · 주석 수정 · 단순 문구 변경 · Formatter · 기능 변화 없는 작은 리팩터링 |
| **간단한 Spec 작성** | 일반 기능 개발 · API 추가 · DB 조회/저장 로직 변경 · API 내부 로직 변경 · DB Index 변경 · Batch Job · Scheduler |
| **반드시 Spec 확인 후 구현** | 서비스 간 연동 · Kafka Event · Kafka Consumer/Producer · Outbox · 멱등성 · Transaction 경계 · 동시성 · 결제 · 정산 · 원장 · 핵심 데이터 변경 · 인증/인가 · AI Pipeline · Financial Twin · Simulation Engine · 여러 도메인에 영향을 주는 작업 |

---

## 26. 좋은 Spec 체크리스트

**근거**
- [ ] 관련 FR이 연결되어 있는가?
- [ ] 관련 NFR이 연결되어 있는가?
- [ ] 관련 BR이 연결되어 있는가?
- [ ] 실제 존재하는 ID를 사용했는가?

**목적**
- [ ] 왜 이 작업을 하는지 알 수 있는가?

**범위**
- [ ] 구현할 내용이 명확한가?
- [ ] 구현하지 않을 내용도 명확한가?

**API**
- [ ] 관련 API가 연결되어 있는가? 없다면 `없음`이라고 명시했는가?

**Event**
- [ ] 관련 Event가 연결되어 있는가? 없다면 `없음`이라고 명시했는가?
- [ ] Event Contract 영향 여부가 분명한가?

**DB**
- [ ] DB 변경 여부가 명확한가?

**예외**
- [ ] 정상 흐름뿐 아니라 실패 상황도 작성되어 있는가?

**테스트**
- [ ] 구현 완료 여부를 테스트로 판단할 수 있는가?

**공통 이해**
- [ ] 사람이 읽었을 때와 AI Agent가 읽었을 때 **비슷한 구현 결과**를 예상할 수 있는가?

→ YES라면 충분한 Spec이다.

---

## 27. MR에서 확인할 내용

**실제로 영향을 받는 문서와 코드만 수정한다.** 모든 MR에서 모든 문서를 수정할 필요는 없다.

| 변경 종류 | MR에 포함되는 것 |
|---|---|
| 내부 구현 변경 | Spec + Code + Test |
| API 계약 변경 | API Spec + Spec + Code + Test |
| Event 계약 변경 | Event Contract + Spec + Code + Test |
| Requirement 변경 | Requirements + (영향 시) API Spec + (영향 시) Event Contract + Spec + Code + Test |

---

## 28. 실제 작업 예시 — Financial Twin 새 버전 생성

**1. Requirement 확인** — `requirements/FR-TWIN.md`

```
FR-TWIN-003
Twin 생성 기준 시점과 버전을 관리해야 한다.

FR-TWIN-004
신규 데이터나 사용자 수정 반영 시 새 버전을 생성해야 한다.
```

결정론이나 다른 비기능 요구사항에 영향이 있다면 관련 NFR도 함께 확인한다.

**2. 관련 API 확인** — `api-spec/financial/...`
없다면 Spec에 `관련 API: 없음`으로 명시한다.

**3. Event Contract 확인** — Twin 갱신 완료 시 Event가 발행된다면 `docs/event-contract.md`에서 실제 계약을 확인한다.

**4. 기존 코드와 DB 확인** — 현재 구현과 Schema를 확인한다.

**5. Spec 작성** — `docs/specs/2026-09-05-twin-version-create.md`

```
근거 Requirement:
- FR-TWIN-003
- FR-TWIN-004

관련 API:
- 실제 관련 API 또는 없음

관련 Event:
- 실제 관련 Event 또는 없음
```

Requirement 문구를 작성자가 임의로 바꾸거나 새로운 의미를 만들지 않는다.

**6. 팀원 확인** — Requirement 해석 / 구현 범위 / 제외 범위 / API·Event·DB 영향 / 예외 처리 / 테스트 기준

**7. 구현 및 테스트** — 확인된 Spec 범위만 구현한다.

**8. 검증** — `Requirements → API/Event Contract → Spec → Code → Test` 일치 확인

**9. MR 및 Merge** — 영향을 받은 문서와 코드만 함께 올린다. Merge되면 해당 Spec은 동결한다.

---

## 29. AI Agent / 하네스 관련 원칙

팀원은 서로 다른 AI Agent 또는 하네스를 사용할 수 있다. (Claude Code, Codex, IDE Agent, 직접 Prompt 기반 개발 등)

**따라서 이 가이드에서는 다음을 강제하지 않는다.**

```
특정 Slash Command · 특정 Agent 이름 · 특정 Hook
특정 Permission · 특정 Prompt 구조 · 특정 Harness
```

**대신 행동 규칙은 공통으로 지킨다.** (→ §0-2)

> SDD는 **팀의 개발 규칙**이고, 하네스는 그 규칙을 지키기 위한 **개인별 구현 수단**이다.

---

## 30. SDD에서 하지 않는 것

```
모든 작은 수정에 Spec 강제
Requirement 하나당 파일 하나 생성
여러 FR Prefix를 거대한 파일 하나에 몰아넣기
NFR과 BR을 Requirement 체계 밖에 두기
API 공통 규칙을 각 API마다 반복 작성
Event 계약을 Spec 안에서만 관리
Spec에서 새로운 Requirement 생성
실제 Requirement와 다른 예시를 가이드에 작성
Spec 파일명을 API ID에 종속
Merge된 Spec을 계속 수정
Spec 확인만을 위한 별도 MR 강제
AI가 Requirement를 임의로 변경
Spec 확인 전에 구현
특정 AI Agent나 하네스 강제
CI가 의미 판단을 해야 하는 규칙을 FAIL로 설정
Jira와 SDD 문서를 자동 동기화
```

---

## 31. 핵심 규칙 (전체 요약)

1. Requirements를 프로젝트 최상위 기준으로 사용한다.
2. Requirement는 FR / NFR / BR 모두 포함한다.
3. FR은 실제 13개 Prefix 단위로 파일을 나눈다.
4. `NFR-*`는 `requirements/NFR.md`에서 관리한다.
5. `BR-*`는 `requirements/BR.md`에서 관리한다.
6. 존재하지 않는 Requirement ID나 의미를 예시에서도 임의로 만들지 않는다.
7. API 명세는 도메인별 폴더로 나눈다.
8. API 하나당 Markdown 파일 하나를 사용한다.
9. API 공통 규칙은 별도 문서로 관리한다.
10. `event-contract.md`를 서비스 간 Event 계약의 정본으로 사용한다.
11. Requirements, API Spec, Event Contract는 Living Document다.
12. Spec은 작업 하나당 Markdown 파일 하나를 사용한다.
13. Spec 파일명은 API ID에 종속시키지 않는다 — `YYYY-MM-DD-{작업명}.md`
14. Spec은 Requirement를 새로 정의하지 않는다.
15. Spec에서 관련 FR·NFR·BR을 참조한다.
16. 관련 API와 Event를 Spec 내부에서 연결한다.
17. 관련 API/Event가 없다면 `없음`이라고 명시한다.
18. 구현 전에 Requirement·API·Event·DB·기존 코드를 확인한다.
19. Spec 확인 전 구현을 시작하지 않는다.
20. 구현은 확인된 Spec 범위만 따른다.
21. 미결정이나 충돌은 OQ로 처리한다.
22. Requirement가 바뀌면 Requirements를 먼저 수정한다.
23. API 계약이 바뀌면 API 명세를 수정한다.
24. Event 계약이 바뀌면 Event Contract를 수정한다.
25. 내부 구현만 변경된다면 Living Document를 불필요하게 수정하지 않는다.
26. 완료 후 Requirements·API·Event·Spec·Code·Test의 일치를 확인한다.
27. CI는 형식과 문서 연결을 검사한다.
28. Spec 필요 여부처럼 의미 판단이 필요한 항목은 CI FAIL로 만들지 않는다.
29. 필요하면 "코드 변경 + Spec 없음"은 WARNING으로 표시한다.
30. Merge된 Spec은 동결한다.
31. 같은 기능을 다시 변경하면 새 Spec을 만들고 이전 Spec을 연결한다.
32. 특정 AI Agent나 하네스를 팀 공통 규칙으로 강제하지 않는다.

---

## 32. 전체 개발 흐름

```
                 작업 시작
                     │
                     ▼
             Requirements 확인
             FR / NFR / BR
                     │
                     ▼
               관련 API 확인
                (있을 경우)
                     │
                     ▼
          Event Contract 확인
                (있을 경우)
                     │
                     ▼
           DB / 기존 코드 확인
                     │
                     ▼
                 Spec 작성
                     │
                     ▼
                 팀원 확인
                     │
                     ▼
                    구현
                     │
                     ▼
                코드 + 테스트
                     │
                     ▼
                    검증
                     │
                     ▼
                     MR
                     │
                     ▼
                   Merge
                     │
                     ▼
                 Spec 동결
```

구현 중 충돌 또는 미결정 사항이 발견되면:

```
충돌 / 미결정 발견
        ↓
       OQ
        ↓
     팀 합의
        ↓
필요한 Requirement 수정
        ↓
API / Event 영향 확인
        ↓
Living Document 수정
        ↓
현재 Spec 수정
        ↓
    구현 재개
```

이미 Merge된 기능을 다시 변경하면:

```
새 변경 작업
    ↓
새 Spec 생성
    ↓
이전 Spec 연결
    ↓
팀원 확인
    ↓
구현
```

---

## 부록 A. 현재 저장소 상태 (2026-09-07 기준)

이 가이드가 정의하는 **목표 구조**와 현재 저장소에 **실제로 존재하는 파일**은 다르다.
Agent는 아래 표를 확인한 뒤 경로를 사용한다. **존재하지 않는 경로를 존재하는 것처럼 인용하지 않는다.**

| 가이드상 위치 | 현재 저장소 |
|---|---|
| `docs/requirements/FR-*.md`, `NFR.md`, `BR.md` | **존재** — v1.5 FR·NFR·BR 정본, `docs/요구사항 정의서.md`는 통합 기획 문서 |
| `docs/api-spec/**` | **존재** — Git 기준 API 계약 정본 |
| `docs/event-contract.md` | **존재** (정본) |
| `docs/specs/**` | **미생성** |
| `docs/open-questions.md` | 현재는 `.claude/harness/open-questions.md` |

요구사항 분할과 API 명세 이관은 완료됐다. `docs/specs/`와 `docs/open-questions.md` 신설은
**별도 결정·별도 작업**이며, 이 문서만을 근거로 임의 생성하지 않는다.
