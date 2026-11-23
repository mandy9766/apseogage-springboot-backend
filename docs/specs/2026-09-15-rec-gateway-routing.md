# REC 공개 Gateway 라우팅

작성일: 2026-09-15
Jira: S15P21A308-438

근거 Requirement:
- FR-NORM-005, FR-NORM-006, FR-NORM-007, FR-NORM-008, FR-NORM-009, FR-NORM-011, FR-NORM-013
- BR-004, BR-029, BR-033

관련 API:
- REC-01, REC-02, REC-03
- FIN-I05, FIN-I06, FIN-I07

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-recurring-candidate-storage-and-review-api.md`
- `docs/specs/2026-09-14-recurring-review-screen-fe006.md`

요구사항과 차이:
- 없음

API 변경 여부:
- 있음 — 기존 공개 REC 계약의 상태·오류·멱등 키 설명을 현재 구현과 공통 규약에 맞춘다.

Event Contract 변경 여부:
- 없음

## 목표

Gateway가 공개 REC-01~03을 받아 사업장·매장 ownership을 검증한 뒤 Financial의 FIN-I05~07에 연결한다. 외부 클라이언트는 `/internal/**` 또는 Financial을 직접 호출하지 않는다.

## 구현 범위

- Gateway에 REC-01 조회, REC-02 단건 결정, REC-03 일괄 확정 공개 경로를 추가한다.
- Gateway가 사업장·매장 ownership을 판정하고 Financial FIN-I05~07을 Internal REST로 호출한다.
- 공개 가능한 REC 오류만 전달하고 내부 배선 오류와 장애는 fail-closed로 처리한다.
- 조회·단건·일괄 호출에 유한한 connect/read timeout을 둔다.

## 제외 범위

- Financial 반복 후보 저장·탐지·확정 로직
- TX-02~05 Gateway 라우팅
- DB migration, Kafka event, Twin 재생성 실행
- Gateway와 Financial 프로세스를 함께 띄우는 배포 환경 E2E

## 핵심 설계

| 공개 경로 | Internal Financial 경로 |
| --- | --- |
| GET `/api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates` | GET `/internal/stores/{storeId}/recurring-candidates` |
| PATCH `.../recurring-candidates/{candidateId}` | PATCH `.../recurring-candidates/{candidateId}` |
| POST `.../recurring-candidates/bulk-confirm` | POST `.../recurring-candidates/bulk-confirm` |

Gateway는 `GatewayUserContext`가 확인한 내부 사용자·사업장·매장 ID만 `X-User-Id`, `X-Business-Id`, `X-Store-Id`, `X-Request-Id`, `X-Internal-Caller: gateway-api` 헤더로 전달한다. 외부 요청의 동명 헤더는 사용하지 않는다. 타 사업장·타 매장은 404이며 Financial을 호출하지 않는다. Auth·권한 캐시 장애와 내부 숫자 ID 매핑 누락은 503이며 Financial을 호출하지 않는다.

성공 응답 JSON은 의미 변환 없이 전달한다. `twinRebuildRequired`는 Twin 반영 완료가 아니라 재생성 필요 신호다. REC-03의 `Idempotency-Key`는 UUID 형식을 확인한 원문을 전달하며 Gateway가 키를 생성하거나 재시도하지 않는다.

Financial 오류는 `VALIDATION_ERROR`, `CANDIDATE_NOT_FOUND`, `CANDIDATE_ALREADY_PROCESSED`, `IDEMPOTENCY_KEY_REUSED`만 공개한다. 내부 헤더 이상에서 발생하는 401·403, 내부 경로와 헤더 불일치의 `RESOURCE_NOT_FOUND`, 알 수 없는 4xx는 503으로 바꾼다. `VALIDATION_ERROR`는 사용자에게 필요한 구체 메시지와 안전한 `field/reason`만 크기 제한 후 전달하고 원본 `value`는 제거한다. 나머지 공개 오류는 Gateway 표준 메시지를 사용한다.

연결 timeout은 5초다. 조회·단건 read timeout은 15초, 최대 100건을 처리하는 일괄 read timeout은 30초다. `size` 1~100 보정은 Financial `RecurringCandidateQuery`가 소유하며 Gateway는 쿼리를 그대로 전달한다.

## API 영향

- REC-01~03 상태를 `구현됨`으로 변경한다.
- REC-01 권한 경계 오류를 공통 규약의 `404 RESOURCE_NOT_FOUND`로 정정한다.
- REC-03 `Idempotency-Key` 오류 조건을 UUID 형식 오류로 정정한다.
- 요청·응답 필드나 Endpoint는 변경하지 않는다.

## DB 영향

없음. Gateway는 DB에 접근하지 않으며 멱등성 저장은 기존 Financial REC-03 소유다.

## Event 영향

없음. 후보 확정 후 Twin 재생성 필요 여부는 기존 응답 신호이며 이 작업은 Event를 발행하지 않는다.

## 예외 상황

- 타 사업장·타 매장: 404, Financial 호출 없음
- Auth·권한 캐시 장애 또는 내부 ID 매핑 누락: 503, Financial 호출 없음
- Financial connect/read timeout·5xx·알 수 없는 4xx·내부 인증/범위 오류: 503, 내부 원문 비노출
- REC 검증 실패: 400과 안전한 사용자 메시지·필드 오류 전달
- REC-03 일부 후보 실패: 200과 `failures[]`를 그대로 전달
- `Idempotency-Key` 누락·UUID 형식 오류: 400, Financial 호출 없음

## 테스트 기준

- 소유한 매장 요청은 경로·쿼리·본문·멱등 키와 신뢰 헤더가 Financial에 전달된다.
- 위조한 내부 헤더, 타 사업장·타 매장, 미인증 요청은 Financial 호출 없이 차단된다.
- Auth·권한 캐시 장애와 내부 ID 매핑 누락은 Financial 호출 없이 503이다.
- 정제된 `X-Request-Id`가 응답 헤더와 Financial 호출에서 동일하다.
- REC-02 `MODIFIED`·`EXCLUDED` 본문과 REC-03 부분 실패 200 body가 보존된다.
- 공개 가능한 후보 오류는 동일 코드로 전달되고 구체적인 `VALIDATION_ERROR` 메시지·안전한 details가 보존된다.
- Financial timeout·연결 실패·5xx·내부 인증/범위 오류·알 수 없는 4xx는 503이며 원문을 노출하지 않는다.
- `Idempotency-Key` 누락과 UUID 형식 오류는 Financial 호출 없이 400이다.
