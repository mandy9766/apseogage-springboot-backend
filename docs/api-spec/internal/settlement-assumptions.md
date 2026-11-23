# FIN-I08 / FIN-I09 / FIN-I10 — 카드 입금 가정 조회·결정·AI 설명

> S15P21A308-239 / BE-008 · FR-DATA-008, FR-REC-001·005·006, BR-001~004·013·043.
> 사용자 승인 범위의 신규 내부 계약. 팀 계약 상태는 REVIEW. 공개 API·Gateway 배선 및 Twin 소비 연결은 미완료.

제공: Financial / 박재명. 소비: Gateway(사용자 확인), Financial Twin 생성(승인 가정). 공통 헤더·오류는 [common §13](../common.md#13-내부-호출-규약-internal-rest)을 따른다.

## FIN-I08 조회

`GET /internal/stores/{storeId}/settlement-assumptions/{posSourceId}/{bankSourceId}`

- `storeId`: 내부 숫자 매장 ID. `X-User-Id`, `X-Business-Id` 양의 정수 및 `X-Internal-Caller`는 필수이며 누락/잘못된 값은 401이다. 매장 경로에서는 `X-Store-Id`도 필요하며 누락·잘못된 값 또는 경로 매장과 다르면 404이다(공통 InternalContextResolver의 매장 판정과 동일).
- `posSourceId`, `bankSourceId`: 기존 `ds_…` 공개 ID. Financial이 같은 사업장/매장의 POS·BANK_ACCOUNT 소스를 확인한다. 사업장 공용 은행 소스는 허용하되 거래의 매장 범위는 정확히 일치해야 한다.
- 실제와 Mock 혼합, 서로 다른/누락된 Mock seedVersion은 400. 타인 소스/다른 타입/범위는 404.
- 조회는 추정·사용자 결정을 덮어쓰지 않는다.

응답 필드:

| 필드 | 의미 |
| --- | --- |
| posSourceId / bankSourceId | 선택한 소스 공개 ID |
| isMock / seedVersion | 실제/샘플 구분. 실제는 seedVersion 없음 |
| algorithmVersion | `calendar-v1` |
| dayBasis | `CALENDAR_DAYS`; 영업일 계산이 아님 |
| from / through / salesThrough | KST 최근 90일 조회 범위 / 입금 조회 종료일 / 14일 대기 구간을 뺀 매출 학습 종료일 |
| salesDayCount / depositCount | 조건에 맞는 매출일/입금 건수. 확률 신뢰도가 아님 |
| evidenceHash | 범위·소스·알고리즘·입력 근거의 SHA-256. 결정 시 그대로 전송 |
| estimate.status | `ESTIMATED` / `INSUFFICIENT_DATA` / `AMBIGUOUS` |
| estimate.effectiveDeductionRate | 금액 가중 실효 공제율. `0.02` = 2%, 계약 수수료율로 단정하지 않음 |
| estimate.minimumRate / maximumRate | 표본별 공제율 범위 |
| estimate.lagCalendarDays | 유일하게 성립한 달력일 지연 |
| estimate.evidence[] | `salesDate`, `salesAmount`(취소/환불 제외), `transactionId`(cfe_…), `depositedOn`, `depositAmount`, `deductionRate` |
| estimate.reason | `UNIQUE_STABLE_PATTERN`, `INSUFFICIENT_OBSERVATIONS`, `NO_STABLE_PATTERN`, `MULTIPLE_PLAUSIBLE_LAGS`, `MULTIPLE_SALES_PER_DAY`, `INVALID_OBSERVATION` |
| decision | 없으면 null/생략. 현재 사용자 결정 `{version,status,effectiveDeductionRate,lagCalendarDays,evidenceHash,decidedAt}` |

추정이 없으면 숫자는 null/생략이고 evidence는 빈 배열이다. 계좌번호·입금자명·내부 PK는 응답에 포함하지 않는다. 3표본/70% 커버리지/공제율과 지연 제한은 [Spec](../../specs/2026-09-14-settlement-assumption-be008.md)의 추정 제한 조건이다. 사용자가 정산 입금으로 확인한 OBSERVED 은행 거래만 사용한다. 기록되지 않은 실제 입금이나 SSAFY 개인 카드 청구서를 가맹점 정산 근거로 만들지 않는다.

## FIN-I09 결정

`PATCH /internal/stores/{storeId}/settlement-assumptions/{posSourceId}/{bankSourceId}`

```json
{
  "expectedVersion": 0,
  "evidenceHash": "GET 응답의 64자리 소문자 SHA-256",
  "status": "MODIFIED",
  "effectiveDeductionRate": 0.02,
  "lagCalendarDays": 2
}
```

- `expectedVersion`: 최초 0, 이후 decision.version. 정수이며 음수 금지.
- CONFIRMED: 현재 추정값 그대로 승인. 숫자 필드 전송 금지. 추정이 없으면 400.
- MODIFIED: 공제율 `[0,1)`/소수 최대 6자리 및 달력일 지연 정수 `0~60` 모두 필수. 근거 부족에도 사용자 입력 가정으로 저장할 수 있다.
- DEFERRED: 잘 모르겠음. 숫자 필드 전송 금지. 기존 승인값은 비활성화되며 이력은 보존한다.
- BE-015의 새 정산 예정 생성과 결정은 같은 POS 소스 범위에서 직렬화한다. 결정이 먼저 커밋되면 이전 조회 결과로 새 EXPECTED를 만들지 않고 식별자·버전·상태·승인 개수를 다시 확인한다. 이미 생성된 예정의 취소·재계산·대사는 이 결정 API의 보장으로 추가하지 않는다. [MR !133 동시성 보완 Spec](../../specs/2026-09-16-settlement-expectation-approval-race-be015.md).
- 추정 원본은 revision.estimate_snapshot, 승인 값은 approved_*에 별도로 저장. 사용자 내부 ID와 결정 시각은 감사 기록에 남는다.
- 근거 해시/버전 불일치는 409 VERSION_CONFLICT. 동일 사용자·같은 요청의 즉시 재전송은 기존 결정과 버전을 반환한다. 다른 내용의 동시 결정은 409. 별도 Idempotency-Key 대신 버전+요청 해시로 이 자원 변경의 멱등성을 보장한다.
- 응답 200은 decision 객체다. 승인 성공은 실제 입금 확인 또는 Twin 반영 성공을 의미하지 않는다.

오류: 400 VALIDATION_ERROR, 401 UNAUTHORIZED(필수 context 누락/잘못됨), 404 RESOURCE_NOT_FOUND(소스 또는 매장 범위), 409 VERSION_CONFLICT. 공통 오류 envelope와 requestId를 사용한다.

## FIN-I10 AI 설명·확인 질문 (S15P21A308-239 / BE-008)

`GET /internal/stores/{storeId}/settlement-assumptions/{posSourceId}/{bankSourceId}/ai-explanation`

권한·소스 범위 검증은 FIN-I08과 같다. DB 조회를 마친 뒤 기존 AI-I02를 호출하며 입력 수치는 Financial만 만든다. FIN-I08/09는 AI를 호출하지 않는다. 확인 요청은 여전히 FIN-I09로 사용자가 직접 보낸다.

200 응답은 `evidenceHash`, `expectedVersion`(현재 결정 버전, 없으면 0), `estimateStatus`, `decisionStatus`(없으면 NONE), `dayBasis`, `isMock`, `status`, `headline`, `body[]`, `limitations[]`, `confirmationQuestion`, `notice`다.

- status=GENERATED: 모델 생성과 검증 통과. 가정 승인·실제 입금 완료가 아니다.
- NOT_APPLICABLE: 표본 부족/모호함으로 설명할 추정 없음. AI 호출 안 함.
- UNAVAILABLE: AI 주소 미설정·모델/통신 장애. 문장·질문은 비우고 원래 추정/결정은 보존.
- DISCARDED: 숫자/날짜/정책/출력 형태 검증 실패. 문장·질문은 비운다.
- notice는 서버의 고정 안내로 모델이 변경할 수 없다. 현재 추정은 저장된 사용자 승인값과 다를 수 있다.
- AI에 전달하는 값은 `EFFECTIVE_DEDUCTION_RATE`, `MIN_DEDUCTION_RATE`, `MAX_DEDUCTION_RATE`(비율×100, PERCENT), `SETTLEMENT_LAG`(DAYS), `SAMPLE_COUNT`(COUNT)다. 모든 수치는 FIN-I08 현재 추정에서 가져오며 원본 거래 ID/소스 ID/계좌/이름은 전달하지 않는다.
- 최대 연결 2초 + 읽기 20초, 자동 재시도 없음. 생성 오류는 위 상태로 알리며 가짜 설명을 성공으로 대체하지 않는다. 400/401/404의 사용자 입력·권한 오류는 FIN-I08처럼 처리한다.
- 응답 해시·버전으로 어떤 추정에 대한 설명인지 구분한다. 화면 연결 시 새 조회와 다르면 설명도 다시 조회해야 한다. 이 endpoint는 승인 가정·원장·Twin을 저장하지 않는다.
- 출력은 headline 500자, body 1~5개/각 1,000자, limitations 0~5개/각 1,000자, 질문 1~3개/각 200자 범위로 검증한다. 질문을 포함한 모든 문장을 검사하고 숫자가 없는 첫 확인 질문을 반환한다. 공통 검증기는 인용 수치·단위·날짜를 대조하며 문장 의미 전체의 정확성을 보증하는 것은 아니다. 고정 안내와 사용자 확인을 함께 유지한다.
- 공통 수치 검증에 앞서 [AI-I02 지표별 인용문](ai.md#ai-i02-문장-생성)과 문장 전체를 대조한다. headline은 대표 공제율 문장으로 고정하고, 숫자/한글 수치가 있는 문장은 해당 지표의 인용문과 일치해야 한다. 값은 맞지만 다른 지표를 설명하는 문장과 추출기가 읽지 못하는 날짜/숫자도 폐기한다. 승인·완료 상태 설명은 고정 notice가 담당한다.

## 승인값 계산 및 공개 경로의 남은 의존성

Financial의 `SettlementAssumptionService.forecast`는 승인 상태만 미래 기준 매출의 EXPECTED 계산에 사용한다. 순입금 = 매출 − HALF_UP(매출 × 공제율), 날짜 = 매출일 + 달력일 지연. 과거·당일 매출 요청은 거부하며 원장/대사/Twin을 쓰지 않는다. 소비자는 같은 기준 매출을 다른 경로로 중복 반영하지 말고, Twin 버전에 가정 버전을 고정해야 한다.

origin/Develop ec1e3f6 확인 기준, AUTH-I01의 Gateway BusinessAccess에는 공개 사업장·매장 ID가 있지만 Financial에 전달할 내부 숫자 business/store ID 매핑이 없다. 신규 공개 경로와 이 매핑을 합의·구현하기 전 프론트는 이 내부 API를 직접 호출하지 않는다. Financial→AI-I02 설명 연결과 별개로 사용자 확인 UI 및 승인 가정의 Twin 생성/AI 챗봇 소비 연결은 아직 완료되지 않았다. 이 문서는 기존 REC-01~03/IMP-01 계약을 다른 의미로 재사용하지 않는다.
