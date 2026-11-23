# S15P21A308-411 — Notification 내부 REST 계약 검토

- 작성: 2026-09-15 · **APPROVED — 사용자 A/B/C 승인, 구현·통합 검증은 별도**
- 담당: 박재명 · 후속: S15P21A308-290 / BE-045
- 기준: Develop `f1162d5` (BE-010 `cbb92cc` 포함), 기존 작업 폴더의 411 문서 브랜치
- 요구사항: FR-ALERT-001~011, BR-005·006·016·019·033·048, NFR-009·010·011·019·020·024
- 정본: [내부 계약](../api-spec/internal/notification.md), [공개 ALT](../api-spec/endpoints/alt.md),
  [FR-ALERT](../requirements/FR-ALERT.md), [Event](../event-contract.md), [ERD](../ERD.sql),
  [스키마 소유권](../schema-ownership.md).

## 1. 이번 범위

2026-09-15 사용자가 “응 그렇게 해줘”로 A/B/C와 후속 BE-045 구현·프론트 연결을 승인했다.
아래 권장안을 채택한다. 계약 승인은 미커밋 문서의 MR 병합이나 실제 기능 완료와 다르므로 411은 In Progress를 유지한다.
구체 타입·조건은 위 승인된 내부 계약에 고정한다. 2~4절의 기존 저장소·문서 불일치 설명은 초안 작성 시점의 기준이다.
이 발행에는 승인 계약과 문서 검증만 포함하며, BE-045 구현·통합 검증은 별도 작업에서 관리한다.

NOTI-I01(목록/상세), I02(단건/전체 읽음), I03(설정 조회/변경)의 6개 호출 초안을 작성한다.
ALT-07은 Push Stretch다. 명확한 ALT 번호 매핑 및 24시간 쿨다운 예시 오류를 정정한다.
실제 REST/Kafka/DB/Gateway/프론트 구현은 BE-045이며 기존 Consumer/processed_event를 재사용한다.
초안만으로 Jira Done이나 API READY로 전환하지 않는다.

## 2. 검토 A — 사용자·사업장 범위

현재 `notification_preference`는 `UNIQUE(user_id)`, `alert.is_read`는 사업장 공용이다.
ALT-05/06의 사업장 경로, FR-ALERT-007의 사용자 동의, FR-ALERT-011의 선택 사업장 상태와 범위가 다르다.
Auth 계약의 OWNER/MANAGER/MEMBER를 고려하면 단일 사용자만 사용한다고 가정할 수 없다.

**권장: Preference를 `(user_id, business_id)`별로 저장하고 Alert 본문과 사용자 수신/읽음을 분리한다.**
본문은 business/dedup 기준 한 번, 수신은 `(alert_id, user_id)`로 한 번 저장한다. 동료가 읽어도 내 상태는 유지된다.
미설정 응답은 세 동의 boolean 모두 false, `updatedAt:null`이다. GET으로 동의를 생성하지 않는다.
설정·수신·읽음·변경 이력용 신규 migration이 필요하며 기존 V1 checksum은 바꾸지 않는다.
기존 설정의 사업장별 이전은 동의를 임의 확대하지 않는 별도 이전 정책이 필요하다.

수신 후보는 Notification의 business별 명시적 동의에서 찾는다. 현재 Auth에는 멤버십 철회/삭제 API가 없고
사업장 생성 시 OWNER/ACTIVE 생성만 있다. **저장된 수신 레코드와 실제 인앱 공개를 구분한다.**
모든 조회/읽음/설정은 기존 Gateway 권한 검사와 Notification의 사용자/사업장 범위 검사를 거친다.
Notification→Auth 새 경계나 권한 Redis 직접 읽기를 추가하지 않는다. 현재 권한 캐시는 Auth의 기존 5분 TTL/무효화 정책이다.
외부 SQL로 REVOKED를 변경해 캐시 무효화를 생략하면 즉시 차단을 보장하지 않는다. 향후 멤버십 철회/재가입 또는 Push를
구현할 때 수신 자격·철회 기간 저장 기록 처리까지 함께 연결해야 한다. 이는 현재 없는 멤버십 기능의 후속 조건이다.

대안은 사용자 공통 설정/사업장 공용 읽음을 유지하는 것이다. DB 변경은 작지만 한 사업장의 변경이
다른 사업장 또는 동료의 읽음에 영향을 준다. 이 동작을 숨긴 채 채택하지 않는다.

## 3. 검토 B — 판정 값 (OQ-050의 가)

문서는 `SAFE/WARNING/RISK`, 실제 저장·발행은 `SAFE/RESERVE_BREACH/CASH_GAP`다.
**권장: 실제 세 판정을 유지하고 Event/ERD 문서 값 목록을 맞춘다.** 최소 유지 잔액 위반과 Cash Gap을
합치지 않는다(BR-005·006). [OQ-050](../open-questions.md#oq-050--risk_verdict-값-집합이-계약-문서와-구현이-다르다)은 사용자 승인으로 (가)를 채택한다.

후속 BE-045의 심각도 제안: 새 Cash Gap/CASH_GAP 악화는 CRITICAL, RESERVE_BREACH 악화 또는
양수 기준 최저 월말 잔액이 30% 이상 감소하면 WARNING. 호전만 있는 이벤트는 위험 알림으로 게시하지 않는다.
기준값이 0 이하이면 감소율을 만들지 않고 판정/Cash Gap 악화로 평가한다. 여러 조건에 해당하면 원인 버전당
한 알림에 근거를 모으고 최고 심각도를 사용한다. Cash Gap 시점이 더 앞당겨지면 CRITICAL로 처리한다.

## 4. 검토 C — 원천 데이터 없는 필드

SCENARIO_RISK_CHANGED는 통계 탐지기의 표본/기간/원인 거래 배열을 제공하지 않는다.
V1에는 전체 근거·규칙·Twin 버전 스냅샷이 없으며 target ID만으로 삭제 여부를 알 수 없다.
아래 ALT 변경안을 사용자 승인에 따라 채택하고 공개/내부 필드 표에 반영한다.

| 위치 | 권장안 |
|---|---|
| ALT-01 `causeEventIds` | 배열 필수, 제공된 원인 공개 ID가 없으면 `[]`. Kafka UUID를 거래 ID로 넣지 않음 |
| ALT-01 `relatedRef.available` | `boolean \| null`: 확인 true/false, 미확인 null. 진입 후 404/권한 상실도 안전하게 처리 |
| ALT-02 `detector` | `object \| null`: 통계 탐지기 없는 재평가는 null. 존재 시 name/version 필수, 나머지는 출처가 있을 때 제공 |
| ALT-02 `evidence` | 배열 필수, 실제 금액 근거만 제공. 없는 값을 0으로 만들지 않음 |
| ALT-02 `twinVersion` | `integer \| null`: 원천 미제공은 null, 재평가 원천 버전은 그대로 보존 |
| ALT-02 추가 `changes` | `{metric,before,after,unit}[]`: 판정/최저 월말 잔액/Cash Gap의 실제 변화 스냅샷 |
| ALT-02 추가 `appliedRule` | `{version,conditions:[{metric,operator,value,unit}]}`: 당시 적용 규칙. 수치가 없는 판정 조건도 그대로 기록 |
| ALT-05 `updatedAt` | 미설정은 null, 실제 변경 후 offset timestamp |
| ALT-05/06 `thresholds` | salesDropWarning/cooldownMinutes 유지. 재료비 비중 0.03, 지연 1일, 고정비 0.05, 계획 현금 -0.30의 조회 필드 추가 |
| ALT-05/06 `salesDropCritical` | 기존 -0.25는 예시. 운영 합의값 없으면 null; 임의 CRITICAL 승격 금지 |

제안된 changes의 metric/unit은 `VERDICT/VERDICT`, `MINIMUM_MONTH_END_BALANCE/KRW`, `CASH_GAP/MONTH`다.
before/after는 각각 판정 문자열, 원 정수, `YYYY-MM` 또는 null이다. Cash Gap 없음은 null이다.
appliedRule의 조건 enum/버전명, 추가 threshold 이름/단위는 내부 계약의 승인된 DTO 보완 절에 정의한다.
공개 nullable/필드 추가는 OpenAPI·Gateway·프론트 타입을 동시에 변경해야 한다.

## 5. 생산자와 쿨다운 의존성

OQ-048의 승인 범위는 ACTIVE 재평가 이벤트다. Simulation Job 중단은 추가하지 않는다.
ANOMALY_DETECTED는 topic/listener만 있고 구체 payload가 없어 다섯 탐지 유형의 통합 완료로 볼 수 없다.
Financial 제공자와 사업장/매장 문맥, 원인 공개 ID/버전, 측정값/단위, 적용 기준/버전, 근거 및 대상 공개 ID를
합의해야 한다. 알림 소비자가 다른 소유 서비스의 schema를 직접 읽거나 Kafka 필드를 임의 추가하지 않는다.

쿨다운 권장 범위는 `(business, 수신자, 알림 유형, 관련 대상)`, 마지막 실제 게시부터 24시간이다.
다른 대상은 함께 억제하지 않는다. MVP에서 더 높은 심각도의 우회는 허용하지 않는 안이다.
동일 원인/버전은 영속 dedup, 서로 다른 원인/버전은 cooldown으로 구분한다.
운영 기준 변경 이력과 적용 스냅샷은 Notification 소유 저장소에서 보존한다.

## 6. 다음 구현 순서

1. 사용자 A/B/C 승인 반영 → OQ-050·051 결정 기록 → 공개/내부 계약 READY. 실제 사용 가능 여부는 구현 검증에서 확인.
2. BE-045 신규 migration·수신/설정 저장·읽음 API → Gateway 6개 경로 → 기존 알림 화면 연결.
3. 재평가 이벤트의 실제 생성·중복·쿨다운·철회 경합 검증. Financial 알림은 생산자 계약별 연결.
4. 공개 HTTP·프론트의 목록/상세/읽음/오류/사업장 전환을 직접 검증하고 이전 실행과 구분해 기록.

최종 프로토타입을 유지한다. 사용자가 제거한 `계획에 반영`/`평소예요` 및 시나리오 생성 화면을 복원하지 않는다.
이번 문서 검토는 애플리케이션 테스트·Docker·HTTP 통합 검증이 아니다.
