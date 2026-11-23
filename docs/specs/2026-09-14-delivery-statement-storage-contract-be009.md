# S15P21A308-240 / BE-009 날짜 없는 정산 명세 저장·Import 완료 계약

## 상태와 결정 범위

2026-09-14 사용자가 저장 방식과 완료 계약을 권장하는 방향으로 정리하도록 요청했다.
이 문서는 **구체적인 권고 계약(REVIEW)** 이다. 이어진 사용자 `구현해줘` 요청으로 아래 범위의
구현이 승인됐으며 [구현 계획](2026-09-14-delivery-import-implementation-plan.md)에 따라 진행한다.
사용자 구현 승인과 팀 전체 HTTP/DB/소비자 READY·배포 완료는 구분한다.
기존 파서는 `84d212b`로 발행됐고, 대조한 Develop은 `77f1a78`이다.
관련 요구사항은 FR-DATA-009·010·011, FR-NORM-001·003, BR-001·002다.

**권고: 명세를 영속 저장하면 Import는 완료한다. 현금흐름 반영 여부는 별도로 표시한다.**
입금일·매출 기간·원본 거래 ID를 모르면 NULL/미확인으로 보존한다. 업로드 시각이나
플랫폼 정산일을 은행 입금일로 채우지 않는다. 사용자에게 날짜 입력을 강제하지 않는다.

| 검토한 방법 | 판단 |
| --- | --- |
| 별도 명세 행에 금액 사실을 저장하고 Import 완료 | 권고. 날짜 없이도 재조회·근거 확인이 가능하고 실제 현금과 구분된다 |
| 기존 정산 예정 테이블의 날짜/FK를 nullable로 변경 | 제외. 예정 현금흐름의 기존 의미와 소비자 조건을 바꾼다 |
| S3에 파일만 보관하고 나중에 매번 다시 파싱 | 제외. 저장 시점 해석·행 오류·금액을 안정적으로 조회하기 어렵다 |

## 1. 저장 위치와 소유권

고정 아키텍처의 Nginx → Gateway → Financial API → Financial Batch 경로를 유지한다.
원본은 Private S3, 데이터는 `financial` 소유다. Gateway·AI·Simulation은 직접 DB에 쓰지 않는다.

| 대상 | 저장 위치 / 의미 |
| --- | --- |
| 업로드 XLSX | 기존 Private Import Bucket. 불변 object key/version과 서버 계산 SHA-256으로 확인 |
| 파일 메타데이터·검증·완료 결과 | 기존 `financial.import_file` 확장 |
| 원본 행 식별·계보 | 기존 `financial.source_record`; `record_type=DELIVERY_SETTLEMENT`, `occurred_at=NULL` 허용 |
| 해석한 금액 명세 | 신규 제안 `financial.delivery_statement_row` |
| 비동기 실행 | 기존 `financial.sync_job`의 `job_type=IMPORT` 및 Financial Outbox |
| 예정/실제 현금 | 기존 `settlement_expectation`·`cash_flow_event`. 이 Import 경로에서는 생성하지 않음 |

### 명세 행의 최소 스키마 권고

| 컬럼 | 타입 / 규칙 |
| --- | --- |
| `delivery_statement_row_id` | 내부 BIGINT PK. 공개 응답에 노출하지 않음 |
| `import_file_id`, `source_record_id` | Financial 내부 FK, NOT NULL. `source_record_id` UNIQUE |
| `business_id`, `store_id` | 검증된 내부 숫자 ID, NOT NULL. Auth의 core 테이블 직접 조회 금지 |
| `sheet_name`, `row_number` | 실제 시트명·1부터 시작하는 물리 행. `UNIQUE(import_file_id, sheet_name, row_number)` |
| `format_version` | `COUPANG_EATS_IMAGE_V1` 등 해석 기준. 같은 버전의 의미를 조용히 변경하지 않음 |
| `amounts` | JSONB object. 헤더 전체 경로 → 음수 아닌 원 단위 정수. 누락 항목은 키 자체를 생략 |
| `source_cells` | JSONB object. 셀 주소 → 원문. 민감 원문을 공개 응답/로그에 그대로 전달하지 않음 |
| `source_row_hash` | 원문·셀 위치·타입 기반 SHA-256. 업무 거래 중복 키와 구분 |
| `sales_period_start`, `sales_period_end` | DATE NULL. 원본으로 범위가 확인될 때만 함께 저장; 현재 이미지 파서에서는 둘 다 NULL |
| `created_at` | 저장 시각. 매출일·입금일로 사용하지 않음 |

서비스이용료의 공급가액/세액/총액, 산정 전 기본/프로모션/산정 후 정산금액,
환급을 각각 보존한다. `amounts` 전체를 더하거나 산정 전후 중 하나를 자동 선택하지 않는다.
비용 성분을 `cash_flow_event.event_metadata`에 넣기 위해 가짜 현금흐름 행을 만들지 않는다.

`source_record.record_status=NORMALIZED`는 명세 형태로 해석해 저장했다는 의미다.
이 상태만 보고 현금흐름/Twin 입력으로 사용하면 안 된다. 실제 소비에는 별도 적격 조건이 필요하다.
원본 위치는 `payload_location`, 행 원문 해시는 `payload_hash`에 연결한다.

### import_file의 추가 메타데이터 권고

- `validation_public_id`: `val_` 공개 검증 ID, UNIQUE. `import_file.public_id`의 `imp_`와 구분한다.
- `validation_expires_at`: 검증 완료부터 1시간. 만료 전 접수된 Job은 실행 중 만료로 실패시키지 않는다.
- `format_version`, `validation_result_hash`: 검증에 사용한 파서 기준과 정상/오류 행 결정 결과의 해시.
  원본 bytes·scope·format을 고정하고 Batch 재해석 결과를 대조한다. 다르면 재검증 오류로 종료한다.
  해시 입력은 시트/행/셀 경로 순으로 정렬한 값·오류·건수이며, 검증 시각 같은 가변 값은 제외한다.
- `result_summary`: 최종 행 수, `cashFlowStatus`, 경고, 기간을 담은 버전 있는 JSONB.
  금액 원문 전체를 기존 `validation_errors`에 숨겨 넣지 않는다.

구체 DDL·인덱스·신규 public ID 등록은 후속 Migration에서 구현한다. 기존 V1이나
발행된 Migration을 덮어쓰지 않는다. 이 문서 작성만으로 ERD 테이블 수나 적용 DB 수를 늘리지 않는다.

## 2. 검증 → 접수 → 저장 흐름

1. IMP-01: 권한 확인 → 파일 제한/파싱 → 원본 S3 저장 확인 → 검증 메타데이터 commit → `200`.
   S3/DB 저장 실패에는 `validationId` 성공 응답을 주지 않는다. 이 단계는 업무 명세 행을 저장하지 않는다.
2. 검증 ID는 사업장·매장·소스·파일 해시·format에 결합한다. 클라이언트의 S3 key/해시/내부 ID를 신뢰하지 않는다.
   파일 소스는 `source_type=DELIVERY_SETTLEMENT`, `provider=DELIVERY_SETTLEMENT_FILE`로 구분하고
   플랫폼은 `COUPANG_EATS`로 고정한다. 외부 API 연결 성공이나 금융 동기화 완료로 표시하지 않는다.
3. IMP-02: `validationId`, `errorRowPolicy`, `Idempotency-Key`로 접수한다.
   검증 메타데이터 잠금·권한·만료·원본·오류 정책 확인 후 동일 트랜잭션에서 IMPORT Job과 Outbox를 저장한다.
   commit 이후에만 `202 {jobId, type: IMPORT, status: QUEUED}`를 반환한다.
4. Financial Batch는 불변 원본을 읽어 해시/고정된 해석 결과를 확인한다. 데이터 저장 트랜잭션 전에 S3 I/O를 끝낸다.
5. 정상 행의 `source_record`와 `delivery_statement_row`, 최종 건수·Import/Job 완료·이벤트 처리 기록을
   **하나의 Financial DB 트랜잭션**으로 반영한다. 최대 10,000행이며 batch insert를 사용할 수 있다.
   처리 중 실패하면 신규 명세 행 전부 rollback 후 별도 실패 기록을 남긴다.
   commit 이후 응답/메시지 확인이 유실돼도 SUCCEEDED를 FAILED로 덮지 않는다. Job/파일 잠금과
   상태 전이 조건으로 완료 결과를 보호하고 재전달에는 이미 저장한 결과를 사용한다.
6. JOB-01의 `resultRef.type=IMPORT`와 `resultRef.id=imp_...`로 IMP-03을 조회한다.
   Gateway는 Financial의 영속 Job 상태를 중계한다. Simulation Job에 대신 등록하지 않는다.

S3와 DB는 단일 트랜잭션이 아니다. DB 등록에 실패한 참조 없는 임시 object는 정리 대상이며,
완료 파일/실행 중 파일에 연결된 object는 정리하지 않는다. 재시도는 같은 불변 원본을 사용한다.

### 상태와 오류 정책

| 상황 | 결과 |
| --- | --- |
| 입금일 또는 매출 기간 없음 | 정상 금액 행으로 허용. 경고/NULL만 남기며 Job을 대기 상태로 붙잡지 않음 |
| 행 오류 + `ABORT_ALL` | 접수 전 `422 IMPORT_HAS_ERROR_ROWS`, 업무 행/Job/Outbox 생성 없음 |
| 행 오류 + `SKIP_ERROR_ROWS` | 정상 행만 원자 저장. 성공 시 `SUCCEEDED`, 오류 건수는 `skippedRows` |
| 정상 행 0개 | `422 IMPORT_NO_VALID_ROWS`, 실행 Job 생성 없음 |
| 파일 유형/헤더/크기/자원 제한 위반 | 파일 전체 거절. 읽은 앞부분만 정상 데이터로 실행하지 않음 |
| DB/원본 I/O 실패 | `FAILED`; 저장 중 rollback. 실패를 건너뛴 행이나 0원으로 바꾸지 않음 |
| 같은 Job/메시지 재실행 | 이미 commit된 결과 재사용. 저장 건수·금액·완료 결과를 늘리지 않음 |

파일 상태 `VALIDATING → VALIDATED → IMPORTING → SUCCEEDED/FAILED`와
Job 상태 `QUEUED → RUNNING → SUCCEEDED/FAILED`를 구분한다. 입금 확인은 이 상태 전이의 선행 조건이 아니다.
Job `SUCCEEDED`, 진행률 100, `processedAt`은 최종 DB commit 뒤에만 노출한다.
실패 뒤 재시도는 기존 Job 재시도 계약을 따르며 파서 기준/원본/행 선택을 변경하지 않는다.

## 3. Import 성공과 현금흐름 반영의 계약

**SUCCEEDED = 선택된 정상 행과 원본 근거·결과를 영속 저장하여 재조회할 수 있음.**
입금 완료, 정산 대사 완료, Twin 갱신 완료를 뜻하지 않는다. 이 경로의 정상 완료는
`appliedRows > 0`, `createdEvents = 0`, `cashFlowStatus = NOT_APPLIED`가 될 수 있다.

- `appliedRows`: 해당 Import에서 새로 저장한 업무 행 수. 쿠팡이츠는 명세 행, POS는 기존 POS 정규화 행이다.
- `skippedRows`: 사용자가 SKIP 정책으로 제외한 오류 행 수.
- `duplicatedRows`: 식별 근거로 동일함이 확인되어 새로 저장하지 않은 행 수. 금액이 비슷하다는 이유로 세지 않는다.
- SUCCEEDED일 때 `totalRows = appliedRows + skippedRows + duplicatedRows`. 빈 행은 제외하고 합계/소계 오류 행은 포함한다.
  저장 실패로 rollback한 FAILED 결과의 appliedRows/createdEvents는 0이며 성공 건수 등식은 적용하지 않는다.
- `createdEvents`: 해당 Import 트랜잭션에서 실제 생성한 CashFlowEvent 수. 명세 저장 경로는 0이다.
- `cashFlowStatus`: `NOT_APPLIED | PARTIALLY_APPLIED | APPLIED`. 명세 저장 경로는 항상 `NOT_APPLIED`.
  다른 경로도 실제 반영 결과로 판단한다. 반영 0건은 NOT_APPLIED, 저장한 현금흐름 대상 행 중
  일부만 의미/날짜 조건이 충족되어 반영되면 PARTIALLY_APPLIED, 모두 반영되면 APPLIED다.
  PARTIALLY_APPLIED는 DB 실패를 부분 성공으로 처리하는 상태가 아니다.
- `periodFrom/periodTo`: 입금 기간이 아닌 원본 매출 자료의 기간. 둘 다 알 때만 값을 주고, 그 외에는 둘 다 NULL.
  파일명·업로드일·임의의 월초/월말에서 추론하지 않는다.
- `processedAt`: 완료/실패 시각, `QUEUED/RUNNING`이면 NULL. 진행 중 행 수는 완료 집계로 오인되지 않도록 0이며 JOB-01로 진행률을 조회한다.
- `warnings`: 코드와 안내 문구. `CASH_FLOW_NOT_APPLIED`, `SALES_PERIOD_UNKNOWN`,
  `CROSS_FILE_IDENTITY_UNVERIFIED`를 해당할 때 반환한다. 금액/계좌 원문은 넣지 않는다.

IMP-03 권고 응답 예시(합성, 저장 9행·오류 제외 1행):

```json
{
  "importId": "imp_01JB5",
  "importType": "DELIVERY_SETTLEMENT",
  "status": "SUCCEEDED",
  "appliedRows": 9,
  "skippedRows": 1,
  "duplicatedRows": 0,
  "createdEvents": 0,
  "cashFlowStatus": "NOT_APPLIED",
  "periodFrom": null,
  "periodTo": null,
  "fileName": "쿠팡이츠_매출내역.xlsx",
  "processedAt": "2026-09-14T16:30:00+09:00",
  "warnings": [
    {"code": "CASH_FLOW_NOT_APPLIED", "message": "파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요."},
    {"code": "SALES_PERIOD_UNKNOWN", "message": "파일에서 매출 기간을 확인하지 못했어요."},
    {"code": "CROSS_FILE_IDENTITY_UNVERIFIED", "message": "다른 파일과 같은 거래인지 아직 확인되지 않았어요."}
  ]
}
```

## 4. 중복·부분 실패·원본 식별

1. 같은 Idempotency-Key와 같은 요청: 기존 Job/결과를 `200`으로 반환한다.
   요청 해시가 다르면 공통 `409 IDEMPOTENCY_KEY_REUSED`. 키 범위는 사업장·매장·IMPORT 작업이다.
2. 동일 파일 재실행: 기존 `(business_id, file_hash)` UNIQUE를 유지한다.
   다른 키의 중복 실행은 `409 DUPLICATE_IMPORT`. 권한 밖 매장 파일의 존재/ID는 노출하지 않고 `404`로 처리한다.
3. 동일 파일 재검증: 미접수·미만료 검증은 재사용할 수 있다. 만료됐지만 미접수면 같은 원본의
   검증 ID/결과를 새로 발급한다. 이미 접수/완료된 파일은 새 실행을 만들지 않는다.
4. 같은 파일의 동일 행은 파일·시트·행 UNIQUE로 방지한다. `source_fingerprint`에는
   `STATEMENT_FILE_ROW_V1` 접두와 파일 해시·시트·행·행 해시를 길이 구분 canonical로 해시한 값을 쓴다.
   이는 파일 내 행 식별이며 금융 거래의 전역 식별자가 아니다.
5. 다른 파일의 동일 금액 행은 임의로 합치거나 버리지 않는다. 안정된 원본 거래 ID/기간 단위가
   없는 현재 이미지 양식은 파일별 근거로 저장하고 `CROSS_FILE_IDENTITY_UNVERIFIED`를 표시한다.
   여러 파일의 매출/현금흐름/Twin 합계에 자동 합산하지 않는다. FR-DATA-011 전체 대사 완료로 표시하지 않는다.

## 5. 후속 현금흐름·AI·화면

예정 현금흐름은 정산금액 기준·예정일·중복 식별 근거가 확인되는 별도 유스케이스에서 만든다.
실제 은행 입금은 은행 거래의 OBSERVED 한 건을 사용하며 명세 매칭이 새 입금 한 건을 더 만들지 않는다.
이후 대사해도 과거 Import의 `createdEvents`/완료 결과를 바꾸지 않는다. 대사 이력은 별도다.

명세 저장만으로 `FINANCIAL_TWIN_UPDATED`나 이상 탐지 이벤트를 발행하지 않는다.
AI는 권한이 확인된 특정 파일 범위의 금액 설명을 할 수 있지만 입금 완료/정산일/기간 합계를
확정해 말할 수 없다. 이 권고안은 새 AI API나 Tool 연결 구현을 포함하지 않는다.

기존 파일 선택·진행·결과 영역을 그대로 사용한다. `SUCCEEDED + NOT_APPLIED`에는
“파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.”를 안내하고, 날짜 입력 화면이나
별도의 새 화면을 필수 단계로 만들지 않는다. 일부 오류는 저장/제외 행 수를 함께 보여준다.
전송 실패·검증 실패·Job 실패·새로고침 복원은 실제 Gateway/IMP/JOB 응답으로 처리한다.

## 6. 후속 구현과 인수 검증

1. 위 명세 행/검증 메타데이터의 Migration·권한·멱등 저장을 구현한다.
2. IMP-01 multipart 검증/보관, IMP-02 영속 접수/Outbox, Financial Batch 및 JOB-01 소유자 조회를 연결한다.
3. IMP-03의 nullable 기간·저장/현금흐름 구분을 적용하고 기존 프론트에 연결한다.
4. 날짜 없는 정상 파일 → 저장/재조회 성공·현금흐름 0, SKIP/ABORT, 만료, 교차 매장 404,
   같은 키/파일/메시지 재시도, 다른 파일 동일 금액 보존, 저장 중 실패 rollback, 원본/파서 결과 불일치,
   브라우저 재조회까지 검증한다. 모든 단계에서 금액은 long/JSONB 정수로 유지한다.

최초 작성 시에는 문서만 정리했다. 이후 사용자 구현 승인에 따라 HTTP/DB/Event와 프론트를
연결한다. [내부 HTTP 매핑](../api-spec/internal/delivery-import.md)과 구현 계획의 검증 결과를 함께 본다.
공유 DB 적용·배포·커밋·푸시·MR·Jira 상태 변경은 이 구현 요청의 범위에 포함하지 않는다.
