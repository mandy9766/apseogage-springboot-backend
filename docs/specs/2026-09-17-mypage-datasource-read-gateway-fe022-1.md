# S15P21A308-437 DS-01/03 조회·DS-05 해제 공개 Gateway

작성일: 2026-09-17

## 범위와 근거

FE-022-1 마이페이지의 데이터 소스 구획이 실제 저장된 연결 현황과 상세를 조회한다.
FR-DATA-014, NFR-006·015, BR-033 및 `api-spec/endpoints/ds.md`의 DS-01/03을 따른다.
사용자 요청으로 필요한 Backend 공개 경로까지 구현한다. 계약 REVIEW 상태는 유지한다.
고정 `아키텍쳐_v2.html`의 Nginx → Gateway → private Financial 경계를 지킨다.

## 구현

- `GET /api/v1/businesses/{businessId}/data-sources` → `/internal/data-sources`
- `GET /api/v1/businesses/{businessId}/data-sources/{dataSourceId}` → `/internal/data-sources/{dataSourceId}`
- `GatewayUserContext`의 인증 사용자와 Auth 권한 결과에서 내부 숫자 사업장 ID를 얻는다.
  미소유·없는 사업장은 동일한 `BUSINESS_NOT_FOUND` 404다. 내부 ID 매핑 실패는 503이다.
  사업장 범위 조회라 매장 선택을 강제하거나 외부 X-Store-Id를 전달하지 않는다.
- 사용자·사업장·요청 ID와 내부 호출자 헤더는 검증 문맥에서 새로 구성한다.
- Financial 응답은 명시적 공개 record로 투영한다. 추가 내부 필드, 원문 계좌 필드,
  임의 중첩 데이터는 전달하지 않는다. 마스킹 계좌 값은 별표 포함 및 최대 8자리 노출을 확인한다.
- 필수 필드·enum·금액 정수·날짜·최대 5건 이력을 검증한다. 상세 ID가 요청과 다르면 503이다.
- 개별 소스 실패는 200의 error로 유지한다. 저장된 공급자 진단 message/hint를 그대로 노출하지 않고
  공개 고정 안내를 사용한다. 상세 미존재만 DATA_SOURCE_NOT_FOUND 404로 매핑한다.
  내부 인증 실패, 알 수 없는 오류, 응답 형식 실패 및 전송 장애는 503이며 원문을 노출하지 않는다.
- 공통 ErrorCode에 BUSINESS_NOT_FOUND와 DATA_SOURCE_NOT_FOUND를 추가한다.

## 경계와 남은 일

DS-02/04/06/07/08, POS 연결 및 SYNC 실행은 이 구현에 포함하지 않는다.
OI-033의 SingleTenantCredentialResolver는 아직 사업장별 공급자 자격증명을 분리하지 못한다.
저장된 데이터를 business_id로 조회하는 DS-01/03에는 공급자 호출이 없지만 REAL 계좌 목록·인증·연결은
이 문제를 해결한 뒤 공개해야 한다. DS-07 문서와 내부 필수 adapterMode 차이도 별도 정리가 필요하다.
계정 삭제와 멤버 초대 API를 이 작업에서 새로 정의하지 않는다.

DB, ERD, migration, Event, 고정 아키텍처에는 변경이 없다. Financial 조회·계산 규칙도 변경하지 않는다.

## 검증

`DataSourceGatewayTest`는 실제 loopback HTTP 서버를 Financial 응답 대역으로 사용한다.
목록/빈 목록/상세, 마스킹·내부 필드 제외, requestId와 인증 범위, 다른 사업장,
매핑 누락, 잘못된 ID, 상세 404, 개별 소스 실패, 손상 응답과 전송 실패를 검사한다.
실제 Financial DB 및 브라우저 E2E는 이 테스트의 검증 범위가 아니다.

TDD: 구현 전 새 controller/client 없음으로 컴파일 실패 확인 후 구현했다.
최대 5건 제한 추가 테스트가 실패하는 것을 확인한 뒤 응답 가드를 추가했다.
Windows 한글 경로 테스트 실행은 JDK 21과 기존 UTF-8 컴파일 init script,
Gradle daemon `-Dfile.encoding=MS949` 설정을 사용한다. 저장소/전역 JVM 설정은 변경하지 않는다.

## DS-05 후속 연결

사업장별 제공자 자격증명 OI-033과 독립적인 기존 해제 서비스도 재사용한다.
공개 DELETE는 검증된 사업장·사용자 문맥으로 Financial 해제를 호출하고,
ID·DISCONNECTED 상태·실제 보존 건수·영향 기능·자격증명 폐기 여부만 반환한다.
마이페이지 상세에서 해제 확인/취소를 제공하며 확인한 경우에만 keepData=true로 호출한다.
오류를 성공으로 바꾸지 않고 명시적 재시도를 제공한다. 성공 후 해당 사용자·사업장의 목록/상세를 갱신한다.
기존 D-10의 물리 삭제 미지원 정책을 유지한다. UI에 자료 삭제 선택을 제공하지 않고 90일 등 미합의 기간을 약속하지 않는다.
SCN·계산·다른 담당자의 진행 중 작업에는 영향을 주지 않는다.
