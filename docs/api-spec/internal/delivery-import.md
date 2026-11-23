# Internal — 파일 Import

2026-09-25 시연 가게 불러오기: POST `/internal/demo-seed-imports/pos`,
POST `/internal/demo-seed-imports/settlements`. 본문 없음, UUID `Idempotency-Key`와 `X-Store-Id` 필수,
권한 헤더는 아래 FIN-I12와 같다. 응답은 FIN-I12와 같은 202/200 `{jobId,type,status}`이며
라우팅 없음 404, 정산 근거 없음 409 `SEED_SOURCE_NOT_COLLECTED`. 세부는 [공개 IMP](../endpoints/imp.md).
GET `/internal/demo-seed`는 같은 권한 헤더로 `{enabled,seedVersion}`(꺼짐이면 `seedVersion:null`)을 돌려주며 제공자를 호출하지 않는다.

2026-09-23 합성 정산 확장: FIN-I11/12는 기존 multipart/Job 경로에서
`DELIVERY_SETTLEMENT/SEED_DOCUMENTED_V1` JSON을 받는다. 같은 사업장·매장의 먼저 수집한
MOCK 문서와 버전/manifestHash 및 정산 원본 전체가 일치해야 한다. 세부 조건과 결과의
`APPLIED` 의미는 [공개 IMP 계약](../endpoints/imp.md)을 따른다. GET에 쓰기를 추가하지 않는다.

2026-09-18 사용자 승인: FIN-I11의 선택 multipart `provenance` JSON 문자열과 검증/결과의
`provenance` 객체는 [IMP 출처 계약](../endpoints/imp.md)을 따른다. V29의 파일별 kind/version/hash를
원본 해시와 함께 재사용 검사하며 워커 저장도 POS 중복의 TEST_FIXTURE 출처를 확인한다.
기존 행은 UNKNOWN, 신규 기본은 USER_FILE이다. 인증 헤더·Job·이벤트 계약과 REVIEW는 유지한다.

2026-09-15 추가: S15P21A308-241 / BE-010(FR-DATA-005·010·011)은 같은 FIN-I11~15를
`POS_STANDARD/POS_STANDARD` CSV에도 사용한다. 경로·권한 헤더·Job wrapper·이벤트는 유지한다.
[BE-010 Spec](../../specs/2026-09-15-import-validation-be010.md)의 공개 유형→DB 유형 매핑,
부분 저장·중복 대사·파일 소스 DISCONNECTED 규칙을 적용한다. 새 내부 API ID나 마이그레이션은 없다.

S15P21A308-240 / BE-009 · FR-DATA-009~011, FR-NORM-001·003, FR-JOB-003~006.
제공: Financial API / 실행: Financial Batch / 소비: Gateway. 사용자 승인 구현 범위이며 팀 전체 READY는 별도다.
[저장·완료 계약](../../specs/2026-09-14-delivery-statement-storage-contract-be009.md)과
[공개 IMP](../endpoints/imp.md), [JOB](../endpoints/job.md)를 따른다.

| ID | Method / 경로 | 본문·응답 |
|---|---|---|
| FIN-I11 | POST `/internal/imports/validate` | multipart `file`; `DELIVERY_SETTLEMENT/COUPANG_EATS` XLSX 또는 `POS_STANDARD/POS_STANDARD` CSV; IMP-01 검증 응답 |
| FIN-I12 | POST `/internal/imports` | `{validationId,errorRowPolicy}`; 202 신규/200 멱등 재조회 `{jobId,type,status}` |
| FIN-I13 | GET `/internal/imports/{importId}` | IMP-03 저장 결과. 기간은 nullable, 현금흐름은 NOT_APPLIED |
| FIN-I14 | GET `/internal/import-jobs/{jobId}` | 아래 Private Job wrapper |
| FIN-I15 | POST `/internal/import-jobs/{jobId}/retry` | 실패 Job 재시도. 아래 wrapper 안의 JOB-03 접수 결과 |

## 권한 문맥

- `X-User-Id`, `X-Business-Id`는 Auth가 확인한 내부 양의 숫자 ID다. 파일 검증/접수/결과는
  `X-Store-Id`도 필수다. `X-Internal-Caller: gateway-api`, `X-Request-Id`를 전달한다.
- Gateway는 JWT 사용자와 AUTH-I01의 `internalBusinessId`·`internalStoreIds`로 해석한다.
  외부의 동일 이름 헤더를 전달하거나 ULID를 숫자로 변환하지 않는다. Financial은 core DB에 접근하지 않는다.
- FIN-I12/15는 UUID `Idempotency-Key` 필수. FIN-I15는 먼저 FIN-I14에서 매장 접근을 확인한 뒤
  검증한 `X-Store-Id`로 호출한다. 권한을 확인하기 전에 재시도 쓰기를 실행하지 않는다.
- 다른 사업장/매장/없는 리소스는 404다. FIN-I14/15는 `JOB_NOT_FOUND`, 검증 만료는 `VALIDATION_NOT_FOUND`.

## Private Job wrapper

```json
{
  "storeId": 42,
  "job": {
    "jobId": "job_01JAV8K3M2Q8XZPWY4RTBCDEFG",
    "type": "IMPORT",
    "status": "SUCCEEDED",
    "progress": 100,
    "retryable": false,
    "resultRef": {"type": "IMPORT", "id": "imp_01JAV8K3M2Q8XZPWY4RTBCDEFG"}
  }
}
```

위 `job`은 핵심 필드만 보인 예시다. 실제 JOB-01의 단계·행 수·시각·오류 필드를 함께 반환한다.
외부 응답은 **job만** 반환한다. 내부 숫자 `storeId`를 Auth의 허용 매장 매핑과 대조하고 제거한다.
FIN-I15의 job은 `{jobId,retriedFromJobId,type,status}`이며 원본 실패 Job은 보존한다.
같은 재시도 키는 새 Job을 다시 만들지 않는다. 원본 파일·파서 기준·오류 행 선택은 재시도로 바뀌지 않는다.

## 저장·실패 경계

2026-09-15 동시성 보완: 파일 ID가 있는 IMPORT는 파일당 RUNNING 1개로 제한한다(Financial V10).
서로 다른 파일은 같은 파일 소스를 사용해도 원본 읽기·검증을 병렬로 수행할 수 있다.
실제 POS 저장은 아래 사업장 잠금과 재검사를 그대로 사용한다. 같은 파일의 중복 실행,
일반 수집의 소스별 동시 실행 및 파일 ID가 없는 과거 IMPORT의 소스별 제한은 유지한다.
일반 수집 스윕의 소스/Job 조회 및 선점은 IMPORT를 제외하고, 파일은 기존 Import Consumer가 처리한다.
HTTP 필드·상태 값·이벤트·권한은 바뀌지 않는다. [검증/적용 기록](../../reviews/2026-09-15-import-concurrency-fix.md)을 따른다.

검증 성공은 원본 S3 저장과 검증 메타데이터 commit 이후다. 실행 접수는 IMPORT sync_job과
Financial Outbox의 동일 commit 이후다. Batch는 원본 SHA와 고정된 해석 해시를 확인한 후
명세·계보·완료 결과·processed_event를 원자 저장한다. 입금일 부재는 오류 행이 아니다.

파일은 20 MiB/10,000행 제한이며 파서의 ZIP/XML 제한도 적용한다. 정상 행 0개는 실행422,
ABORT_ALL과 오류 행은 실행422다. SKIP_ERROR_ROWS의 제외 수는 오류가 있는 실제 행 수다.
S3/DB 장애는 성공으로 대체하지 않는다. 저장 완료 전에는 완료 문구와 진행률100을 노출하지 않는다.
검증되지 않은 금액/원본 셀/스토리지 위치/내부 PK는 공개 응답이나 오류 로그에 담지 않는다.

POS는 UTF-8/행 수 제한을 검사하고 기존 JSON 컬럼에 열·제외 행·중복 후보 정보를 보관한다.
과거 배달 오류 배열과 해시도 읽는다. 공유 사업장 잠금 아래 일별 집계를 다른 소스와 대조한 뒤
source_record·pos_daily_sales·결과·Job·processed_event를 같은 트랜잭션으로 저장한다.
POS의 기간은 원본 영업일자에서 계산한다. 두 파일 유형 모두 `createdEvents=0/NOT_APPLIED`다.

배포 시에는 소비자와 private 권한 매핑을 먼저 준비하고 공개 업로드를 연다.
공유/운영 환경 배포와 실제 사용자 원본의 완전한 호환성은 코드/합성 데이터 검증과 구분한다.
