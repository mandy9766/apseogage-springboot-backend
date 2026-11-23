# 정산·대사 API

> ID 접두사: `SET` · 등록 4건 · 기준 버전: v1.5

정산과 실제 입금 대사 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

### 2026-09-17 · FE-007 (#274) 공개 연결 기준

- Gateway가 인증된 사용자의 사업장·매장 권한을 확인하고 FIN-I32~35를 호출한다. 브라우저가 보낸 내부 ID 헤더는 신뢰하지 않는다.
- SET-01/02는 현재 **전체 목록 응답**이며 서버 페이지 파라미터·`page` 객체가 없다. UI는 받은 목록을 8건씩 나눈다. SET-01 기간은 **매출일** 양끝 포함, SET-02는 전체 기간이다.
- SET-01의 `sch_`와 SET-02의 `cfe_`는 다른 식별자다. 두 목록을 날짜·금액으로 임의 조인하지 않는다.
- 미확정 연결의 입금액·시차도 관측값이면 표시하되 완료로 표시하지 않는다. `depositedTotal`은 연결 입금 합계이며 가용 현금이 아니다.
- SET-03의 201 `Location`은 실제 존재하는 공개 대사 **목록 URL**이다. 개별 대사 GET은 없다. 재전송 200은 현재 상태가 `UNMATCHED`일 수도 있다.
- 연결·해제 뒤 목록을 다시 조회하고 **새 Twin 분석 필요**를 안내한다. 보정 자체는 자동 분석·자동 재평가를 실행하지 않으며, 기존 동결 Twin 근거도 덮어쓰지 않는다.
- SET-04는 204만 성공이다. 연결이 이미 없으면 404다. 해제 응답 유실 후 재조회에서는 변경 가능성을 안내하되 이번 요청이 삭제했다고 단정하지 않는다.
- 현재 제공 범위: CARD 예정 건, 예정→입금 후보 대사. 독립 미대사 입금 목록·분할/합산 대사·배달 예정 행은 별도 선행 구현이 필요하며 화면에서 만들어내지 않는다.

기존 `REVIEW` 상태를 유지한다. [구현 및 검증 기록](../../verification/2026-09-17-fe274-settlement.md)을 참고한다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SET-01` | 정산 현황 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/settlements` | `REVIEW` | 김민서 |
| `SET-02` | 대사 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/reconciliations` | `REVIEW` | 김민서 |
| `SET-03` | 대사 수동 연결 | `POST` | `/businesses/{businessId}/stores/{storeId}/reconciliations` | `REVIEW` | 김민서 |
| `SET-04` | 대사 연결 해제 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/reconciliations/{reconciliationId}` | `REVIEW` | 김민서 |

## 6. 2026-09-17 계약 정정 (S15P21A308-270 / BE-017)

구현하면서 계약과 스키마가 어긋난 자리 넷을 고쳤다. 고친 쪽은 전부 계약이다 — 스키마와
이미 발급된 식별자를 바꾸는 편이 비싸기 때문이다.

| 자리 | 전 | 후 | 왜 |
| --- | --- | --- | --- |
| `settlementId` 접두사 | `stl_` | `sch_` | `settlement_expectation.public_id` 가 `sch_` 로 발급된다 (V1 컬럼 주석 · BE-015 의 `PublicId.Prefix.SCHEDULE`). `stl_` 은 레지스트리에 없다. 공개 식별자는 클라이언트가 저장할 수 있어 바꾸는 쪽이 비싸다 (OI-063 과 같은 성질) |
| `platform` 값 | `SHINHAN_CARD` / `BAEMIN` / `COUPANG_EATS` | `CARD` / `DELIVERY` / `EASY_PAY` | `payment_channel` 의 허용값이다 (V1 컬럼 주석). 카드사 구분을 저장한 적이 없고 배달은 정산 예정 행 자체가 없다 (OI-055). 지금 실제로 나오는 값은 `CARD` 하나다 |
| `reconciliationStatus` 값 | 셋 | 여섯 | `settlement_status` 의 허용값이다. `DELAYED`(금액은 맞고 날짜가 밀림)와 `AMOUNT_MISMATCH`(금액이 어긋남)를 `PARTIAL` 로 접으면 사용자가 할 일이 달라지는 둘이 같아진다 — FR-REC-005 의 "자동으로 일치 처리하지 않는다" 가 그 구분을 요구한다 |
| `SET-03`·`SET-04` 의 `(Stretch)` | Stretch | 본 범위 | BE-017 티켓의 상세 동작이 "**Medium 범위에서** 오매칭 해제와 수동 연결을 지원한다" 이고 완료 기준도 "수동 연결·해제 후 관계와 재계산 상태가 갱신된다" 다. FR-REC-008 의 우선순위도 Medium 이다. 티켓이 요구하는 것을 계약이 Stretch 로 적고 있었다 |

`feeAmount` 는 항상 `0` 이다. `settlement_expectation` 에 공제 컬럼이 하나뿐이고
`SettlementEstimator.project` 가 승인 공제율 하나로 한 번 계산한다. 카드사 수수료와 기타
공제를 나눌 근거가 제공자 응답에 없다 — 전액이 `deductionAmount` 로 가고 합계
(`expectedSettlementAmount`)는 어느 쪽이든 맞다. 제공자가 둘을 나눠 주기 시작하면 그때
채운다.

`settlementDiffAmount` 의 축을 다시 적는다. **계약은 `실제 − 예정`** 이고 저장 컬럼
(`settlement_match.amount_difference`)은 **`예정 − 실제`** 라 부호가 반대다. 응답에서
뒤집어 낸다. 축이 다른 값이 둘 있는 자리라 `SettlementQueryResponses.Settlement` 의
javadoc 에도 같은 내용을 적었다 — 한쪽만 보고 고치면 부호가 뒤집힌다.

`settlementLagDays` 도 축이 둘이다. **응답에 나가는 것은 `실제 입금일 − 매출일`** 이고
(V21 컬럼 주석 · FR-REC-004·007), 자동 확정 판정에 쓰는 축은 `실제 입금일 − 예정일` 이다.
승인 지연일이 매출일에서 예정일까지를 이미 담고 있어 둘이 갈린다.

`SET-02` 의 `side` 는 `EXPECTED` 만 나온다. 대사의 축이 정산 예정이라 예정 쪽만 훑을 수
있고, 붙지 못한 입금(`DEPOSIT`)을 내려면 어느 입금이 정산 입금인지를 예정 없이 판별해야
한다. OI-068 에 적었다.

---

## 7. 응답의 `null` 표기

**`tx.md` §6 의 규칙을 그대로 따른다.** 규칙의 정본은 그쪽 하나다 — 같은 규칙을 두 문서에
따로 적으면 나중에 갈린다. 여기서는 SET 에도 적용된다는 사실만 적는다.

> **TX 응답은 키를 항상 포함하고 값을 `null` 로 낸다.**
> — [`tx.md` §6 응답의 `null` 표기](tx.md) (`S15P21A308-449`)

SET 응답도 같다. `필수` 열이 `X` 인 필드가 `null` 일 때 키를 유지한다. 응답 DTO 에
`@JsonInclude(JsonInclude.Include.ALWAYS)` 를 명시한다.

대상은 `SET-01` 의 `actualDepositAmount` · `actualDepositDate` · `settlementDiffAmount` ·
`settlementLagDays` · `summary.averageLagDays`, `SET-02` 의 `reconciliationId` 다. 미대사면
연결 행이 없는 항목은 `null`이고 0으로 채우지 않는다. 미확정 자동 연결은 ID와 관측된
입금 값을 유지하지만 확정 대사로 표시하지 않는다. 평균은 시차가 있는 행만 집계한다.

---

## 상세 명세

### 2026-09-17 리뷰 보완 — S15P21A308-270

- `SET-02.status=MATCHED`는 확정 대사만 뜻한다. `DELAYED`·`AMOUNT_MISMATCH` 등 미확정 연결은 `UNMATCHED` 필터에 포함하고 `status=UNMATCHED`로 반환한다. 기존 연결을 해제할 수 있도록 `reconciliationId`는 유지한다. 미확정 연결을 바꾸거나 수동 확정하려면 `SET-04` 해제 후 `SET-03`을 호출한다. 연결이 남은 동안 후보 목록은 비어 있다.
- `SET-01.summary.unmatchedCount`도 확정되지 않은 건수를 센다. 연결 행 존재 여부만으로 완료 처리하지 않는다.
- `SET-03`은 필수 UUID `Idempotency-Key`를 받는다. 사업장·사용자·키 단위로 요청과 결과를 원자 저장한다. 같은 키와 같은 매장·이벤트·사유는 200으로 원래 ID를 반환하고, 다른 본문/매장은 409 `IDEMPOTENCY_KEY_REUSED`다. 해제 후 재시도해도 새 연결을 만들지 않고 원래 ID와 현재 `UNMATCHED` 상태를 반환한다. 새 연결에는 새 키가 필요하다. 사유는 최대 200자다.

- 자동·수동 연결·해제는 같은 사업장 트랜잭션 잠금을 공유한다. 자동 판정은 저장 전에 기존 연결 여부를 다시 확인한다.
- 확정 연결의 `cashFlowStatus`는 실제 입금 이벤트를 기준으로 한다. 후보 `occurredAt`은 원본 입금 시각을 보존한다.

기존 REVIEW 상태를 유지한다. #270 리뷰 당시 공개 Gateway 연결은 범위 밖이었으며 #274에서 연결한다.

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [SET-01] 정산 현황 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-REC-001 ~ 004, BR-001, BR-002, FR-REC-002, FR-REC-004, FR-REC-006 |
| 관련 이벤트 | 없음 |

매출액 · 정산 예정액 · 정산 차이 · 정산 시차를 한 흐름에서 확인합니다. POS 매출은 실제 현금 유입으로 합산하지 않습니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/settlements
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/settlements?from=2026-08-01&to=2026-08-31&platform=CARD`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| from / to | 매출일 조회 기간, 양끝 포함 | String | X | `2026-08-01` |
| platform | 플랫폼 필터. `CARD` \| `DELIVERY` \| `EASY_PAY` | String | X | `CARD` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 정산 목록 | Array | O | `[{}]` |
| settlementId | 정산 건 ID | String | O | `sch_01JE1` |
| platform | 플랫폼. `settlement_expectation.payment_channel` 값이다 | String | O | `CARD` |
| salesDate | 매출 발생일 | String | O | `2026-09-01` |
| grossSalesAmount | 총매출(원) | number | O | 1500000 |
| feeAmount | 수수료 별도 구분 미지원, 현재 0 | number | O | 0 |
| deductionAmount | 수수료 포함 공제액(원) | number | O | 33000 |
| expectedSettlementAmount | 정산 예정액 = 매출 - 수수료 - 공제 | number | O | 1467000 |
| expectedSettlementDate | 정산 예정일 | String | O | `2026-09-03` |
| actualDepositAmount | 실제 입금액(원) | number | X | 1320000 |
| actualDepositDate | 실제 입금일 | String | X | `2026-09-04` |
| settlementDiffAmount | 정산 차이 = 실제 - 예정 | number | X | -147000 |
| settlementLagDays | 실제 입금일 − 매출일(일) | number | X | 3 |
| reconciliationStatus | 대사 상태. `PENDING` \| `MATCHED` \| `DELAYED` \| `AMOUNT_MISMATCH` \| `UNMATCHED` \| `PARTIAL` | String(ENUM) | O | `MATCHED` |
| cashFlowStatus | 현금흐름 상태. 실제 입금 확인 시 OBSERVED가 잔액 기준. `EXPECTED` \| `OBSERVED` | String(ENUM) | O | `OBSERVED` |
| summary.expectedTotal | 기간 정산 예정 합계(원) | number | O | 42350000 |
| summary.depositedTotal | 기간 정산에 연결된 입금 합계(원), 미확정 연결 포함 | number | O | 40100000 |
| summary.unmatchedCount | 미대사 건수 | number | O | 3 |
| summary.averageLagDays | 평균 정산 시차(일), 근거 없으면 null | number | X | 2.4 |

```json
{
  "content": [
    {
      "settlementId": "sch_01JE1",
      "platform": "CARD",
      "salesDate": "2026-09-01",
      "grossSalesAmount": 1500000,
      "feeAmount": 0,
      "deductionAmount": 33000,
      "expectedSettlementAmount": 1467000,
      "expectedSettlementDate": "2026-09-03",
      "actualDepositAmount": 1320000,
      "actualDepositDate": "2026-09-04",
      "settlementDiffAmount": -147000,
      "settlementLagDays": 3,
      "reconciliationStatus": "MATCHED",
      "cashFlowStatus": "OBSERVED"
    }
  ],
  "summary": { "expectedTotal": 1467000, "depositedTotal": 1320000, "unmatchedCount": 0, "averageLagDays": 3 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `INVALID_DATE_RANGE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "INVALID_DATE_RANGE",
  "message": "조회 기간을 확인해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/settlements
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  조회 기간을 확인해 주세요. → `400` `INVALID_DATE_RANGE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [SET-02] 대사 결과 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-REC-003, FR-REC-005, FR-REC-007 |
| 관련 이벤트 | 없음 |

정산 예정 건과 실제 입금 후보의 연결 상태를 조회합니다. 매칭되지 않은 건은 자동으로 일치 처리하지 않고 미대사로 표시합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/reconciliations
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/reconciliations?status=UNMATCHED`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| status | 대사 상태 필터. `MATCHED` \| `UNMATCHED` | String(ENUM) | X | `UNMATCHED` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 대사 목록 | Array | O | `[{}]` |
| reconciliationId | 대사 ID. 연결 행이 없으면 null, 미확정 자동 연결은 해제용 ID 유지 | String | X | `null` |
| status | 대사 상태. `MATCHED` \| `UNMATCHED` | String(ENUM) | O | `UNMATCHED` |
| side | 미대사 방향. `EXPECTED` \| `DEPOSIT` | String(ENUM) | O | `EXPECTED` |
| eventId | 대상 이벤트 ID | String | O | `cfe_01JE7` |
| platform | 결제 채널, 현재 CARD | String | X | `CARD` |
| amount | 금액(원) | number | O | 842000 |
| expectedAt | 정산 예정일 | String | X | `2026-09-03` |
| candidateMatches | 연결 후보 목록 | Array | O | `[{}]` |
| candidateMatches[].eventId | 후보 이벤트 ID | String | O | `cfe_01JE9` |
| candidateMatches[].amount | 후보 금액(원) | number | O | 842000 |
| candidateMatches[].occurredAt | 후보 발생 시각 | String | O | `2026-09-05T14:02:00+09:00` |
| candidateMatches[].score | 일치 점수. 0.0~1.0 | number | O | 0.92 |
| candidateMatches[].lagDays | 실제 입금일 − 매출일. 자동 판정의 예정일 대비 지연과 다름 | number | O | 2 |

```json
{
  "content": [
    {
      "reconciliationId": null,
      "status": "UNMATCHED",
      "side": "EXPECTED",
      "eventId": "cfe_01JE7",
      "platform": "CARD",
      "amount": 842000,
      "expectedAt": "2026-09-03",
      "candidateMatches": [
        { "eventId": "cfe_01JE9", "amount": 842000, "occurredAt": "2026-09-05T14:02:00+09:00", "score": 0.92, "lagDays": 2 }
      ]
    }
  ]
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |

---

---

### 4. 이후 흐름

```
GET /stores/{storeId}/reconciliations
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [SET-03] 대사 수동 연결

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-REC-008 |
| 관련 이벤트 | 없음 |

자동 매칭되지 않은 정산 예정 건과 실제 입금 건을 사용자가 직접 연결합니다. 연결 후 새 Twin 버전으로 재계산할 수 있습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/reconciliations
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| expectedEventId | 정산 예정 이벤트 ID | String | O | `cfe_01JE7` |
| depositEventId | 실제 입금 이벤트 ID | String | O | `cfe_01JE9` |
| reason | 허용 오차 초과 시 연결 사유, 최대 200자 | String | △ (허용 오차 초과 시 O) | `원본 정산 내역 확인` |

```json
{
	"expectedEventId": "cfe_01JE7",
	"depositEventId": "cfe_01JE9"
}
```

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 공개 대사 목록 URL (201만) | `/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/reconciliations` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| reconciliationId | 생성된 대사 ID | String | O | `rcn_01JE9` |
| status | 대사 상태. `MATCHED` | String(ENUM) | O | `MATCHED` |
| diffAmount | 금액 차이(원) | number | O | 0 |
| lagDays | 시차(일) | number | O | 2 |
| twinRebuildRequired | Twin 재생성 필요 여부 | boolean | O | true |

```json
{
  "reconciliationId": "rcn_01JE9",
  "status": "MATCHED",
  "diffAmount": 0,
  "lagDays": 2,
  "twinRebuildRequired": true
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 연결 성공 |
| 404 | `EVENT_NOT_FOUND` |
| 409 | `ALREADY_RECONCILED` |
| 422 | `RECONCILIATION_AMOUNT_MISMATCH` · 허용 오차 초과 (사유 필수) |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "EVENT_NOT_FOUND",
  "message": "거래를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/reconciliations
→ 201
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  연결 성공 → `201`
- [ ]  거래를 찾을 수 없습니다. → `404` `EVENT_NOT_FOUND`
- [ ]  이미 연결된 정산 건입니다. → `409` `ALREADY_RECONCILED`
- [ ]  허용 오차 초과 (사유 필수) → `422` `RECONCILIATION_AMOUNT_MISMATCH`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [SET-04] 대사 연결 해제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-REC-008 |
| 관련 이벤트 | 없음 |

잘못 연결된 대사를 해제합니다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/stores/{storeId}/reconciliations/{reconciliationId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `reconciliationId` | 대사 ID | String | O | `rcn_01JE9M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 204 No Content

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

본문 없음 (`204 No Content`)

---

### 3. Status

| status | response content |
| --- | --- |
| 204 | 해제 성공 |
| 404 | `RECONCILIATION_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RECONCILIATION_NOT_FOUND",
  "message": "대사 내역을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /stores/{storeId}/reconciliations/{reconciliationId}
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  해제 성공 → `204`
- [ ]  대사 내역을 찾을 수 없습니다. → `404` `RECONCILIATION_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
