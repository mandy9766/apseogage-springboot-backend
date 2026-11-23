# S15P21A308-276 / BE-028 카드 효과 저장 구조

상태: 로컬 구현·DB 저장 매핑 리뷰 대상. 공유/운영 DB 적용 및 공개 API 계약 승인을 뜻하지 않는다.

## 업무 인계와 첫 구현 범위

2026-09-10 사용자가 아래 일곱 업무를 인계하고 시작을 요청했다. 같은 날 Jira의 실제 Assignee가
모두 `jaemyungp47`임을 확인했다. Description 안의 옛 담당자 문구와 실제 배정 필드는 구분한다.

| Jira | 코드 | 범위 | 순서 |
|---|---|---|---|
| S15P21A308-276 | BE-028 | 카드·복수 효과 저장 구조 | 이번 첫 구현 |
| S15P21A308-277 | BE-029 | 카드 CRUD·잠금·활성 상태 | 276 저장 매핑 검토 이후 |
| S15P21A308-279 | BE-031 | 복수 효과·필수값 검증 API | 277과 같은 입력 경계에서 연결 |
| S15P21A308-278 | BE-030 | 프리셋·효과 상세·직접 입력 | 공통 카드 입력에 연결 |
| S15P21A308-285 | BE-038 | 저장 시나리오 CRUD·버전 Snapshot | 카드 저장 후 |
| S15P21A308-286 | BE-043 | DRAFT·SAVED·ACTIVE·ARCHIVED 생명주기 | 285와 결과 저장 계약에 연결 |
| S15P21A308-290 | BE-045 | 알림 읽음·중복 억제·기본 임계값 API | 별도 Notification 업무; BE-041/Auth 의존성 확인 |

418의 미커밋 변경은 원래 작업 폴더에 보존했다. 사용자 승인으로 `.worktrees/be-card-scenario`에
Develop `e3ef1e7` 기반 `feature/be-card-effect-schema-S15P21A308-276`을 만들었다.
이번 브랜치는 276의 저장 구조와 이후 사용자 요청에 따른 공통 FE 통신 보완을 다룬다.
관련 277/285의 실제 카드·초안 API는 구현하지 않았으며 다른 여섯 업무를 완료 처리하지 않는다.

## 근거와 현재 차이

- 요구사항: FR-SCN-007·010·020·030, BR-034·047. 직접 금액·나비효과 역할·분모·기간·단위·방향·출처·확정을 보존한다.
- 고정 `아키텍쳐_v2.html`: Scenario/Card는 Simulation Server A와 simulation 스키마의 책임이다.
- Simulation V1에 카드/효과/허용 월/실행 월 테이블이 있고, 224의 V2가 회차 길이·기간 anchor를 추가했다.
  이 구조를 재생성하거나 이미 적용된 V1~V6를 편집하지 않는다.
- 현재 효과 테이블에는 역할·개별 enabled·증감 방향·분모·범위·원인·원가 연동 정보를 별도로
  보존할 위치가 없다. 기존 `direction`은 IN/OUT 현금 흐름 방향이며 증감 방향과 같은 의미가 아니다.
- `start_offset_month NOT NULL DEFAULT 0`은 새 효과의 미입력을 0으로 채운다.
  요구사항의 미입력과 명시적 0 구분을 위해 nullable·기본값 없음으로 보완한다. 기존 값은 유지한다.

## 저장 매핑 보완안

V7에 nullable 컬럼 9개를 추가한다. 과거 행을 임의로 DIRECT/true/기본 분모로 채우지 않는다.

| 도메인 속성 | 저장 컬럼 | 규칙 |
|---|---|---|
| effectRole | effect_role | DIRECT / BUTTERFLY 또는 NULL |
| enabled | enabled | boolean 또는 NULL. NULL은 구형/미확정으로 취급할 후속 adapter 대상 |
| direction(증감) | value_direction | INCREASE / DECREASE 또는 NULL. 기존 direction(IN/OUT)은 보존 |
| valueOperation | value_operation | DELTA / REPLACE 또는 NULL |
| rateBasis | rate_basis | BASELINE_REVENUE / BASELINE_OPERATING_EXPENSE / BASELINE_COST_ITEM 또는 NULL |
| scope.type | scope_type | STORE / MENU / CHANNEL / COST_ITEM 또는 NULL |
| scope.referenceKey | scope_reference_key | text 또는 NULL. 실제 대상 권한 검증은 Gateway/조회 계약에 의존 |
| changeCause | change_cause | SALES_VOLUME / SELLING_PRICE / COST_CHANGE / USER_ESTIMATE 또는 NULL |
| costLink | cost_link | JSON object 또는 SQL NULL. 내부 필드 조합 검증은 BE-031·계산 계약에 의존 |

`amount/rate/minimum_value/maximum_value`, 출처·확정·반복·지불 조건, V2 기간 컬럼은 재사용한다.
카드 본체에 중복 amount나 새 Snapshot 테이블을 만들지 않는다. 효과별 금액이 저장의 단일 원본이다.
물리 enum과 공개 enum의 변환, RANGE 실행 대표값은 이번 DDL로 확정하지 않는다.
구형 NULL 메타데이터를 재확인 없이 실행 입력으로 바꾸지 않는다.

기본 CHECK는 새 enum·JSON 객체 모양만 검사한다. 미완성 초안을 저장할 수 있어야 하므로
완료 상태 판정, 분모/유형 조합, 사용자 확인과 실행 가능 여부는 이후 서비스 검증에서 처리한다.
특히 저장이 가능하다는 사실은 비용 %에 매출 분모를 사용해도 된다는 뜻이 아니다.

## 구현·검증 경계

PostgreSQL Testcontainers에서 V1 fixture → V6 → V7 업그레이드와 재실행을 검증한다.
기존 행·구형 값·V1~V6 checksum을 보존하고, NULL/0·개별 enabled·비율 분모·기간·출처가
실제 SQL 저장 후 유지되는지 확인한다. 비활성화는 값 삭제가 아니다.

카드 CRUD·JSON Schema/HTTP DTO·ScenarioVersion 복제·영속 Snapshot 서비스·Engine 연결은
후속 업무다. 이번 SQL 검증을 이 기능들의 구현 완료로 보고하지 않는다.
공개 CARD/SCN 계약은 REVIEW 상태를 유지하고, ERD/신규 Migration은 담당자 코드 리뷰 대상이다.
공유 DB 적용, 커밋·푸시·MR 생성/병합, Jira 개발 상태 변경은 이번 요청에 포함하지 않는다.

이후 사용자가 API 구현 시 기존 프론트 실제 연결까지 같은 작업에 포함하도록 요청했다.
276에 대한 최신 연결 확인·공통 전송 보완·미구현 선행 조건은
[카드 API 연동 후속](2026-09-10-card-api-integration-followup.md)을 따른다.

## 문서 영향

새 Spec·계획, 검토 ERD, 저장 매핑 설명·소유권 컬럼 수·CURRENT_STATE를 동기화한다.
요구사항/통합 정의서/Excel의 제품 정책, HTTP/Event payload, 고정 아키텍처와 UI는 바꾸지 않는다.

## 시작 시 직접 검증

Develop `e3ef1e7`에서 Simulation 전체 **106개 suite·472개 테스트**, 실패/오류/건너뜀 0개를 확인했다.
이는 새 구현 전 baseline이다. 최종 변경의 검증 결과는 아래에 별도로 기록한다.

## 최종 직접 검증 — 2026-09-10

- V7 구현 전 새 테스트 14개 중 12개가 컬럼 누락·미입력 offset 저장 실패 등으로 실패했고,
  기존 기간 제약을 확인하는 2개는 통과했다. V7 구현 후 14개 모두 통과했다.
- `:simulation-service:test :simulation-service:bootJar`를 실행해 **107개 suite·486개 테스트**,
  실패·오류·건너뜀 0개와 실행 JAR 생성을 확인했다. 위 baseline 기록과 별도의 최종 실행 결과다.
- PostgreSQL 17.11 Testcontainers의 일회용 DB에서 기존 행·V1~V6 checksum 보존,
  V7 재실행 안전성, NULL/0 구분, 독립 효과의 값·분모·활성 상태 및 SQL 제약을 검증했다.
- 읽기 전용 독립 코드 리뷰에서 P0~P2 정확성·회귀 결함이 발견되지 않았다.
  이는 DB 담당자의 계약 승인이나 공개 API READY 승격을 대신하지 않는다.
- V7과 검토 ERD의 31개 효과 컬럼·새 제약·주석을 대조했다. 기존 V1~V6,
  고정 아키텍처·프론트와 원래 폴더의 418 변경·무관한 `ai.zip`은 보존했다.

Snapshot 테스트는 기존 `simulation_run.input_snapshot`에 SQL로 저장한 복사본의 보존을
확인한다. Snapshot 생성 서비스·실행 입력 변환·API 연동의 인수 검증은 아니다.
공유/운영 DB에는 적용하지 않았으며 BE-028 전체와 다른 6개 이슈는 완료 처리하지 않는다.
