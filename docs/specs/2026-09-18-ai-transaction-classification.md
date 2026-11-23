# AI 거래 분류 신뢰도·근거 제시

작성일: 2026-09-18

Jira: S15P21A308-320 (Sprint 4)

근거 Requirement:
- `FR-NORM-009` — 분류하지 못한 거래는 미분류로 보존한다.
- `FR-NORM-011` — AI 분류는 신뢰도·근거와 사용자 확인을 제공하고, 미확인 추정을 확정 현금흐름에 반영하지 않는다.
- `FR-NORM-008` — 사용자 확정 분류는 Rule·AI 추정보다 우선한다.
- `NFR-026` — AI 설명 근거를 포함한 핵심 동작에 자동 테스트를 둔다.
- `NFR-034` — AI에는 마스킹·집계된 최소 데이터만 전달한다.
- `BR-004` — 사용자 확정 분류는 Rule·AI보다 우선한다.
- `BR-013` — 불확실한 값을 0 또는 임의 기본값으로 확정하지 않는다.

관련 API:
- `REC-01` 반복비 후보 목록 조회
- `AI-I06` 거래 분류 제안 (신규 Internal REST)
- `FIN-I36` AI 반복 후보 분류 실행 (신규 Internal REST)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-09-recurring-detection-and-classification.md`
- `docs/specs/2026-09-10-recurring-candidate-storage-and-review-api.md`
- `docs/specs/2026-09-11-transaction-classification-and-rules.md`

요구사항과 차이:
- Jira의 “거래”는 선행 Spec이 정의한 3층 구조에 따라 `recurring_pattern` 후보의 근거 거래를 뜻한다. 모든 개별 `cash_flow_event`를 새로 분류하는 작업으로 확장하지 않는다.
- 기존 `REC-01`의 `suggestedCategory`·`classificationSource`·`categoryConfidence`·`categoryReason`·`needsReview` 계약을 사용한다.

API 변경 여부:
- 있음 — `docs/api-spec/internal/ai.md`에 `AI-I06`,
  `docs/api-spec/internal/financial.md`에 `FIN-I36`을 추가한다.
- `REC-01`의 외부 응답 필드는 변경하지 않는다.

Event Contract 변경 여부:
- 없음

## 목표

Rule이 분류하지 못한 반복 후보에 대해 AI가 카테고리·신뢰도·근거를 제안한다. 제안은 사용자가 확인할 수 있게 저장·조회하되, 사용자 확정 전에는 Financial Twin의 확정 현금흐름에 사용하지 않는다.

## 구현 범위

- Financial Service가 사용자 미확정이며 Rule 결과가 `UNCLASSIFIED`인 반복 후보를 AI 분류 대상으로 선별한다.
- Financial Service가 원문 거래를 제외한 분류용 Safe Context를 조립해 AI Service의 `AI-I06`을 동기 Internal REST로 호출한다.
- AI Service가 허용 카테고리 안에서 구조화된 분류 제안을 반환한다.
- Financial Service가 응답 카테고리·신뢰도·근거 길이와 불변식을 다시 검증한 뒤 `recurring_pattern`의 기존 추정 컬럼에 저장한다.
- 저장한 AI 제안을 `REC-01`의 기존 필드로 조회한다.
- 사용자 확정값과 Rule 확정값의 우선순위를 보존하고 AI 장애 시 기존 미분류 상태를 유지한다.
- 사용자 승인 후속: 성공한 계좌 수집의 정규화 거래를 기존 반복 탐지 엔진에 연결하고 후보·근거 거래 저장 후 AI 분류를 실행한다. 내부 API만 제공하고 운영 호출자를 비워 두지 않는다.
- 기존 반복 후보 확인 화면의 근거 영역에서 AI 출처·분류 신뢰도·확인 필요를 표시한다. 공개 API 필드와 화면 구조는 변경하지 않는다.
- AI Service와 Financial Service에 정상·거절·fallback·사용자 확정 보호 테스트를 추가한다.

## 제외 범위

- 전체 `cash_flow_event` 개별 분류와 `TX-01` 구현
- `REC-01` 공개 응답 필드 추가 또는 변경
- 사용자 확인 화면 재설계 (기존 근거 영역의 AI 메타데이터 표시는 포함)
- 새로운 Kafka Topic/Event 또는 `TRANSACTION_CLASSIFICATION_CORRECTED` 발행
- Financial Twin 재생성 로직 변경
- 새로운 DB 테이블·컬럼·Index·Migration
- AI Service의 DB 접근 또는 Tool 실행
- AI가 금액, 현금흐름, Twin 값을 계산·수정하는 기능

## 핵심 설계

### 1. 서비스 책임

- Financial Service가 후보 선별, Safe Context 생성, 호출, 응답 검증, 저장, 사용자 확정 우선순위와 Twin 반영 차단을 소유한다.
- AI Service는 DB가 없는 무상태 조언자다. 전달받은 Safe Context에서 분류 제안만 생성한다.
- 즉시 결과이므로 통신은 Internal REST를 사용한다. 현실 상태 변경 전파가 아니므로 Kafka를 추가하지 않는다.

### 2. 대상 선별과 우선순위

AI 호출 대상은 다음 조건을 모두 만족해야 한다.

1. `confirmed_category IS NULL`
2. 현재 `suggested_category = UNCLASSIFIED`
3. 현재 `category_source = MERCHANT_RULE`
4. 후보 상태가 사용자 결정 완료 상태가 아니다.

사용자 확정값이 있거나 호출 중 확정값이 생기면 AI 결과를 저장하지 않는다. Rule이 이미 지원 카테고리를 제안한 후보도 AI가 덮어쓰지 않는다.

### 3. Safe Context

AI-I06 요청은 다음 파생 정보만 허용한다.

- `direction`
- `frequency`
- `occurrenceCountBand`
- `amountPattern` (`STABLE` / `VARIABLE` / `MIXED`처럼 Financial이 판정한 코드)
- `merchantDescriptor`는 빈 문자열 (원문 상호와 수취인 이름을 전송하지 않음)
- 근거 거래의 적요에서 고정 허용 목록과 일치한 일반 분류 용어만 남긴 `memoKeywords`
- Rule이 찾은 `alternativeCategories`
- 허용 카테고리 목록

다음 값은 요청 모델에 필드 자체를 두지 않는다.

- 계좌번호, CI, Token, 사용자·수취인 실명
- 원문 거래 배열, 원문 적요, 원본 sourceId/publicId
- 개별 거래 금액·발생 시각·잔액
- `businessId`, `storeId`, `userId`

Financial Service는 전송 전에 허용 목록 기반으로 용어만 추출한다. 정규식 마스킹으로 실명을 모두 제거했다고 가정하지 않는다.
AI Service도 허용 목록 밖의 자유 문자열을 거절한다. 허용 용어와 지원 분류 대안이 모두 없으면
AI를 호출하지 않는다. 프롬프트와 응답 본문은 로그에 남기지 않고 requestId·성공/실패 코드만 기록한다.

### 4. AI-I06 구조화 계약

요청:

```json
{
  "direction": "OUT",
  "frequency": "MONTHLY",
  "occurrenceCountBand": "THREE_OR_MORE",
  "amountPattern": "STABLE",
  "merchantDescriptor": "",
  "memoKeywords": ["월 이용료"],
  "alternativeCategories": ["SUBSCRIPTION", "UTILITY"],
  "allowedCategories": ["RENT", "PAYROLL", "LOAN", "LEASE", "UTILITY", "SUBSCRIPTION", "SUPPLY"]
}
```

응답:

```json
{
  "category": "SUBSCRIPTION",
  "confidence": 0.78,
  "reason": "매월 반복되는 이용료 성격의 지출입니다."
}
```

- `category`는 요청의 `allowedCategories` 중 하나 또는 `UNCLASSIFIED`만 허용한다.
- `confidence`는 `0.0~1.0`의 JSON 숫자다. boolean·숫자 문자열의 자동 변환을 허용하지 않는다.
- `reason`은 공백이 아닌 사용자 표시용 문장이고 최대 500자다.
- AI가 `OTHER` 또는 지원하지 않는 값을 반환하면 응답 전체를 폐기한다.
- Pydantic Structured Output 검증 실패는 기존 AI 오류 계약의 `AI_SCHEMA_ERROR`를 사용한다.

### 5. 신뢰도 정책

숫자 임계값 판정은 Financial Service가 수행한다.
저장 정밀도로 변환하면서 `0.60` 또는 `0.85` 미만 값을 해당 경계 이상으로 올려서는 안 된다.
예를 들어 `0.59999`는 미분류, `0.84999`는 낮은 신뢰도 검토 대상이다.

| AI 신뢰도 | 저장 결과 | 사용자 확인 |
|---|---|---|
| `0.85 이상` | 제안 카테고리 + `AI_INTERPRETED` | 필요. 미확인 제안이다 |
| `0.60 이상 0.85 미만` | 제안 카테고리 + `AI_INTERPRETED` | 필요, `LOW_CONFIDENCE` |
| `0.60 미만` | `UNCLASSIFIED` 유지 | 필요, `UNCLASSIFIED` |

0.85 이상이어도 AI 제안은 사용자 확정값이 아니다. 기존 Rule의 “자동 적용”과 AI의 “사용자 확인 전 확정 금지”를 구분한다.

### 6. 저장과 확정값 분리

- AI 결과는 기존 `suggested_category`, `category_source`, `category_confidence`, `category_reason`에 저장한다.
- `confirmed_category`는 AI 경로에서 쓰지 않는다.
- AI 제안 저장 시 `needs_review = true`를 유지한다. 신뢰도 0.85 이상은 AI 제안의 발단인
  `UNCLASSIFIED`, 0.60 이상 0.85 미만은 `LOW_CONFIDENCE`, 0.60 미만은
  `UNCLASSIFIED`를 검토 사유로 사용하되, 기존 `PAYEE_COUNT_UNCERTAIN` 또는 `MIXED_AMOUNTS`는 더 강한 사유로 보존한다.
- Twin/기준선이 유효 분류를 읽을 때 `category_source = AI_INTERPRETED AND confirmed_category IS NULL`이면 해당 제안을 확정 분류로 사용하지 않는다.
- 사용자 확인은 기존 `REC-02` 흐름으로 `confirmed_category`를 기록한다.

### 7. 동시성·멱등성·Retry

- AI 호출 전 읽은 후보 상태와 저장 시점 상태를 비교해 사용자 확정 또는 Rule 갱신이 끼어들면 AI 결과를 버린다.
- 같은 Safe Context와 같은 AI 결과를 다시 적용해도 확정값이나 사용자 결정은 바뀌지 않는다.
- Financial Service 및 AI-I06 요청 경로에서는 자동 재시도를 하지 않는다. 구조화 출력 검증 실패는 해당 응답을 폐기하고 미분류 상태를 유지한다. 구현되지 않은 2회 재생성을 제공한다고 표시하지 않는다.
- AI 장애는 후보 조회·수동 확인 흐름을 실패시키지 않는다.

### 8. 수집 후 운영 연결 (사용자 승인 후속)

- 성공한 계좌 수집·정규화 커밋 후 Financial 내부에서 반복 탐지를 실행한다. 해당 사업장/매장에 속한 관측 유출 중 현금 반영 대상이며 제외·일회성이 아닌 자료를 사용한다.
- 기존 반복성·Rule 분류·수취인 묶음 엔진을 재사용한다. 후보와 근거 링크는 같은 트랜잭션에서 저장하며, 같은 범위의 탐지를 직렬화하고 처리 완료 후보는 보존한다.
- AI 호출은 후보 저장 커밋 후에만 수행한다. 수집 성공과 AI 분류 완료는 서로 다른 상태다. 후속 탐지·AI 실패로 이미 완료된 수집을 실패로 바꾸지 않는다.
- 한 수집 후 AI 처리 시도는 최대 5개로 제한한다. 실패·한도 초과로 남은 대상은 이후 수집에서 오래된 시도 순으로 다시 검토한다. 같은 HTTP 요청 안에서는 자동 재시도하지 않는다.
- 운영·로컬 `financial-batch` 배포 단위에도 `AI_INTERNAL_BASE_URL`을 전달한다. AI 장애를 수집 서비스 기동의 필수 의존 조건으로 만들지 않는다.
- 원본 거래의 사용자 분류와 일회성·제외 결정을 보존한다. 원본에 상충하는 사용자 분류나 해석할 수 없는 규칙 조건이 있으면 임의 선택하지 않고 수동 확인으로 남긴다.
- 거래 분류와 반복 후보 분류 enum은 같은 집합이 아니다. 예를 들어 거래의 `MATERIAL_COST`를 계약 없이 반복 후보 `SUPPLY`로 자동 치환하지 않는다. 지원되지 않는 사용자 분류는 수동 확인 대상으로 유지한다.
- SSAFY 어댑터가 상대방을 제공하지 않는 거래는 기존 탐지 조건을 충족하지 못한다. 적요에서 상대방 이름을 추측하거나 AI로 복원하지 않는다.

## API 영향

`docs/api-spec/internal/ai.md`에 다음 계약을 추가한다.

- `AI-I06 POST /internal/ai/transaction-classifications`
- 소비자: Financial Service
- 타임아웃: 10초 이내
- 응답/오류: `200`, `400 VALIDATION_ERROR`, `422 AI_SCHEMA_ERROR`, `429 AI_RATE_LIMITED`, `503 AI_UNAVAILABLE`

`docs/api-spec/internal/financial.md`에 다음 실행 계약을 추가한다.

- `FIN-I36 POST /internal/stores/{storeId}/recurring-candidates/{candidateId}/ai-classification`
- 요청 Body 없음, 성공 시 저장된 제안·신뢰도·근거를 반환한다.

`REC-01`은 기존 응답 필드를 그대로 사용하므로 외부 API 계약 변경이 없다.

## DB 영향

없음. `V2__recurring_pattern_classification.sql`이 추가한 다음 기존 컬럼을 사용한다.

- `suggested_category`
- `confirmed_category`
- `category_source`
- `category_confidence`
- `category_reason`
- `needs_review`
- `review_reason`

적용된 Migration은 수정하지 않는다.

## Event 영향

없음. 분류 제안은 Financial Service 내부 상태이며 별도 소비자가 없다. 사용자 확정 이후 Twin 변경 전파가 필요하면 기존 `FINANCIAL_TWIN_UPDATED.changeReason` 경로를 사용한다.

## 예외 상황

- AI Service 타임아웃·429·503: 기존 `UNCLASSIFIED`와 수동 확인 경로 유지
- Structured Output 오류: `AI_SCHEMA_ERROR`; Financial은 결과 미저장
- 허용되지 않은 카테고리, `OTHER`, NaN/범위 밖 신뢰도, 빈/500자 초과 근거: 결과 폐기
- 신뢰도 0.60 미만: 카테고리를 채택하지 않고 `UNCLASSIFIED`
- 호출 중 사용자가 확정: AI 결과 폐기, 사용자 값 유지
- 호출 중 Rule 분류가 성공: AI 결과 폐기, Rule 결과 유지
- redaction 후 의미 있는 특징이 없음: AI 호출 없이 `UNCLASSIFIED`
- AI 결과 저장 실패: 트랜잭션 롤백, 기존 후보 유지

## 테스트 기준

- Rule 미분류·사용자 미확정 후보만 AI-I06을 호출한다.
- 사용자 확정 또는 Rule 분류 후보는 AI를 호출하지 않고 기존 값을 보존한다.
- AI-I06 요청 모델이 계좌번호·원문 거래·식별자 필드를 수용하지 않는다.
- 지원 카테고리·0.85 이상 응답이 `AI_INTERPRETED` 제안으로 저장되지만 `confirmed_category`는 비어 있다.
- 0.60~0.85 응답은 `LOW_CONFIDENCE`와 함께 사용자 검토 대상으로 남는다.
- 0.60 미만, `OTHER`, 미지원 카테고리, 잘못된 신뢰도, 빈/과도한 근거는 `UNCLASSIFIED`를 유지한다.
- AI 장애·타임아웃·스키마 오류에도 후보 조회와 기존 수동 확인이 동작한다.
- AI 호출과 사용자 확정이 경합하면 사용자 확정이 이긴다.
- 미확인 AI 제안이 Twin/기준선의 확정 분류로 읽히지 않는다.
- 같은 입력을 반복해도 사용자 결정과 확정값이 변하지 않는다.
- 프롬프트·응답·PII가 로그에 남지 않는다.
- boolean·숫자 문자열 신뢰도는 Python 라우트와 Financial HTTP 클라이언트 모두 거절한다.
- `0.60`·`0.85` 직전/일치/직후 값과 `UNCLASSIFIED / 0.59999`를 실제 HTTP→분류 서비스→DB 경로에서 검증한다.
