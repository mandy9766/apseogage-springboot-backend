# 거래 목록에 적요를 보여준다 — 절반이 "거래처 정보 없음" 이던 문제

작성일: 2026-09-21

근거 Requirement:
- FR-NORM-013 (최초 분석 확인 화면은 미분류 거래를 우선 노출하고 **사용자는 거래별 근거를 보고** 단건 또는 일괄 적용 범위를 선택할 수 있어야 한다)
- FR-NORM-010 (사용자는 분류 변경을 이번 거래 또는 같은 거래처의 일치 거래에 적용할 수 있어야 한다)
- NFR-027 (업로드 원본은 Private 저장소와 최소 권한 — 개인정보 노출 판단 근거)

관련 API:
- TX-01 거래 목록 (응답 필드 추가)

관련 Event:
- 없음

이전 Spec:
- 없음

요구사항과 차이:
- 없음

API 변경 여부:
- **있음.** TX-01 응답에 `description` 추가 (선택 필드, 기존 필드 불변)

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음 (`cash_flow_event.description` 이 이미 있다. 노출만 안 하고 있었다)

---

## 1. 증상

거래 확인 화면이 금액만 보여주고 무슨 거래인지 알려주지 않는다.

```
거래처 정보 없음
2026. 08. 10. 11:30 · 계좌 · 계좌 거래      -6,900,000원   미분류
```

사용자는 690만 원이 무엇인지 알 수 없다. **분류하라는 화면인데 분류할 근거를 주지 않는다.**

## 2. 원인 — 화면이 비어 있는 칸만 보고 있다

목록은 `counterparty ?? memo ?? '거래처 정보 없음'` 으로 제목을 만든다
(`TransactionReview.tsx:259`). 그런데 그 두 칸이 대부분 비어 있다.

운영(business 2) 계좌 거래 실측:

| 항목 | 건수 |
|---|---|
| 전체 계좌 거래 | 242 |
| `counterparty_name` 없음 | 121 |
| `memo` 없음 | 241 |
| **화면이 아무것도 못 띄움** | **121 (50%)** |
| **`description` 없음** | **0** |

적요에는 242건 전부 값이 있다.

| 화면 표시 | 실제 `description` | 건수 |
|---|---|---|
| 거래처 정보 없음 | `현금매출 입금` | 51 |
| 거래처 정보 없음 | `대출원금 상환` | 12 |
| 거래처 정보 없음 | `대출이자 상환` | 12 |
| 거래처 정보 없음 | `고정비 자동이체` | 12 |
| 거래처 정보 없음 | `공과금 자동이체` | 12 |
| 거래처 정보 없음 | `예금이자` | 4 |

`합○○○○` 처럼 보이는 것은 정상이다 — `MaskingRules.personName` 이 거래처 실명을 가린 결과다.

더 근본적으로, **`description` 은 API 응답에 아예 없었다.** 백엔드가 `counterparty`(마스킹)와
`memo` 만 내려준다. 화면이 게으른 것이 아니라 받을 방법이 없었다.

## 3. 결정 — 적요를 마스킹 없이 내보낸다

> 2026-09-21 사용자 결정.

### 왜 마스킹하지 않는가

`MaskingRules.personName` 은 첫 글자만 남기고 전부 가린다. 적요에 씌우면
`대출원금 상환` 이 `대○○○○○○○` 가 된다 — **문제가 그대로 남는다.**

### 남는 위험 — 반드시 다시 볼 것

적요는 제공자가 준 값이다. **한국 은행 계좌는 입금 적요에 보낸 사람 이름이 그대로 오는 경우가
많다.** 지금 연결 대상이 SSAFY 교육용 금융망이라 실제 개인 계좌가 아니어서 노출 위험이 없다고
보고 그대로 내보낸다.

**실서비스 계좌를 붙이기 전에 이 결정을 재검토한다** (NFR-027).
같은 문장을 `TransactionListResponse.Row` javadoc 과 `tx.md` 에 남겼다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 적요에 새 마스킹 규칙 (공백·숫자 없는 2~4자 한글이면 이름으로 보고 가림) | 새 판정 규칙이라 오탐이 생긴다 — `수도` · `가스` 같은 정상 적요가 가려진다 |
| 적요 대신 허용 어휘에 걸린 단어만 표시 | 121건 중 상당수가 어휘에 안 걸린다. **문제가 풀리지 않는다** |
| `personName` 을 적요에 그대로 적용 | `대○○○○○○○`. 의미 없음 |

## 4. 구현 범위

| 파일 | 변경 |
|---|---|
| `transaction/infrastructure/TransactionListReader.java` | `Row` 에 `description`, SELECT 에 `e.description` |
| `transaction/presentation/TransactionListResponse.java` | 응답 `Row` 에 `description` (마스킹 없음) + 결정 근거 javadoc |
| `gateway/transaction/TransactionResponses.java` | `Item` 에 `description` |
| `gateway/transaction/TransactionContract.java` | 응답 검증에 `text(n,"description",true)` |
| `frontend/.../transaction-review/api.ts` | zod 스키마에 `description` |
| `frontend/.../transaction-review/TransactionReview.tsx` | 제목 fallback 에 `description` 삽입 |
| `frontend/.../transaction-review/ClassifyDialog.tsx` | 분류 모달 제목·부제에 `description` |
| `docs/api-spec/endpoints/tx.md` | TX-01 응답 필드·예시 |
| `frontend/src/shared/api/schema.d.ts` | **생성 파일 재생성** |

### 4-1. 표시 우선순위

```
목록 제목 : counterparty ?? description ?? memo ?? '거래처 정보 없음'
모달 제목 : counterparty ?? description ?? '거래처 정보 없음'
모달 부제 : memo ?? (거래처가 있을 때만) description ?? '선택한 거래'
```

거래처가 있으면 그대로 쓴다 — 마스킹된 실명이 적요보다 사람에게 익숙하다.
거래처가 있는 경우 적요는 부제로 내려 둘 다 보이게 한다.

### 4-2. 생성 타입을 반드시 같이 갱신한다

TX-01 계약이 바뀌므로 `schema.d.ts` 를 재생성하지 않으면 **CI `contract` 잡이 실패한다.**
2026-09-21 320 이 같은 실수로 Develop 파이프라인을 깨뜨렸다 (MR !258 로 수습).

```bash
./gradlew :gateway-api:test --tests '*OpenApiSpecTest*'
cd frontend && npm run api:types:file
```

## 5. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | financial-service · gateway-api |
| 무영향 | Auth / Simulation / AI / Notification |
| API | TX-01 응답에 선택 필드 1개 추가. **기존 필드 불변 — 하위 호환** |
| DB Schema · Kafka Topic · 인프라 · 환경변수 | 변경 없음 |
| 화면 | 거래 목록 제목, 분류 모달 제목·부제 |

## 6. 검증

```bash
./gradlew :financial-service:test --tests "*TransactionList*" --console=plain
./gradlew :gateway-api:test --tests "*Transaction*" --console=plain
cd frontend && npm test -- transaction-review
git diff --exit-code -- frontend/src/shared/api/schema.d.ts   # CI contract 잡과 같은 판정
```

## 7. 남는 문제

1. **실계좌 적요의 개인정보** — §3 참조. 실서비스 전 재검토.
2. **키워드 매칭이 한국어 접미사를 못 넘는다.** `임대료` 의 `임대`, `현금매출` 의 `매출` 이
   토큰 경계 때문에 안 잡힌다. 어휘에 `정산` · `공과금` · `고정비` · `원금` 도 없다.
   실측상 미분류 181건 중 대부분이 이 때문이며, 고치면 20건 안팎까지 줄어든다.
   320 영역이라 별건으로 올린다.
3. `tx.md` 가 `memo` 를 "적요" 라고 적고 있었다. 실제로는 사용자 메모다.
   이번에 "사용자 메모" 로 고쳤고, 제공자 적요는 `description` 이다.
