# scenario/ — 시나리오 · 버전

| | |
|---|---|
| 서비스 | `simulation-service` |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-005, FR-RES-010 |

## 이 폴더가 책임지는 것

1. 상태는 `DRAFT`/`SAVED`/`ACTIVE`/`ARCHIVED` 만 쓴다.
2. 버전은 카드·정책·가정의 **Snapshot** 이다. 참조가 아니라 값을 복사해 고정한다.
3. v6 `operatingPolicy`는 `scenario_version.operating_policy` JSONB에 저장한다. `KEEP_RESERVE`/`MAX_REVENUE`, 비율·분모·목표 지표·정책 버전을 함께 보관한다. MAX_REVENUE 비율은 JSON null이며 0이 아니다.
4. 구형 `operation_mode`·`reserve_policy_*`는 과거 해석용으로 보존하고 v6와 이중 쓰기하거나 자동 변환하지 않는다. 상세 저장 계약은 `docs/api-spec/prototype-v6.md` §8을 따른다.
5. 카드 편집은 시나리오 행을 잠근 뒤 현재 버전을 읽고 비교한다. 잠금 대기 중 바뀐 현재 포인터를 이전 버전 JOIN으로 판정하지 않는다. 새 버전·검색 제약·카드 입력과 현재 포인터 변경은 한 트랜잭션이다.
6. BE-038 이름 변경도 DRAFT의 예상 버전과 같은 행 잠금을 사용한다. 버전 당시 이름·전망 기간은 Snapshot에 보존한다. 기존 미기록 값을 현재 이름·12개월로 역추정하지 않는다.
7. SAVED/ACTIVE 복제는 새 DRAFT와 새 카드/효과 ID를 만든다. 입력·정책·제약은 깊이 복사하고 평가·Run·Result·Job은 복제하지 않는다.
   검색 제약의 명시적 cardId/fixedCardIds는 새 카드 ID로 연결하며, 설명·구형 필드·숫자 정밀도를 보존한다.
8. 삭제는 `deleted_at`으로 숨겨 과거 입력·결과 참조를 보존한다. ACTIVE 삭제를 거절하고 삭제된 계획의 카드·AI 계획 조회도 차단한다. 결과 ID의 기존 권한 있는 과거 조회는 유지한다.
9. 내부 저장 scope와 Twin 식별자는 검증을 마친 호출자만 제공한다. 내부 타입 자체가 권한을 증명하지 않으며 공개 SCN/Gateway 계약의 대체물이 아니다. 생성 멱등성·제한, 실제 Twin 선택, 공개 DTO/ETag와 FE 연결은 별도 통합 경계다.

## 담당 테이블

S15P21A308-286 / BE-043은 DRAFT의 성공한 현재 FINAL 결과를 SAVED_SNAPSHOT으로 고정하고,
SAVED → ACTIVE 및 SAVED → ARCHIVED를 처리한다 (FR-RES-005·006·008·010·016, BR-016·017).
저장 표시명은 바꿀 수 있지만 계산 당시 버전 이름·카드·제약·Run·Result를 덮어쓰지 않는다.
계산 완료 시각과 저장 시각은 구분한다. SAVED 상태만 있고 원래 FINAL 평가가 없는 행은
대표 계획으로 선택할 수 없다. 저장 후 편집은 기존의 독립 DRAFT 복제 흐름을 사용한다.

상태 전환은 사업장 advisory transaction lock → 시나리오 행 잠금 순서다. 이전 ACTIVE를
같은 트랜잭션에서 SAVED로 해제하며 사업장별 부분 UNIQUE를 유지한다. 매장이 달라도
ACTIVE는 사업장당 하나다. 실패하면 이전 상태·평가 변경을 모두 롤백한다.
활성화 자체는 재평가 동의나 Job 접수가 아니다. 다른 스키마와 공개 HTTP 계약은 변경하지 않는다.
[286 Spec](../../../../../../../../../../docs/specs/2026-09-14-scenario-lifecycle-be043.md)의
공개 snapshotId·버전·동의·Gateway 계약이 준비돼야 기존 프론트에 연결할 수 있다.

- `SCENARIO`
- `SCENARIO_VERSION`
- `SCENARIO_EVALUATION`

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `domain/` | 업무 규칙과 상태. 프레임워크에 의존하지 않는 쪽을 지향한다. |
| `application/` | 유스케이스 조립 · 트랜잭션 경계. 여기서 `@Transactional` 을 건다. |
| `infrastructure/` | JDBC/JPA Repository · 외부 API · Kafka Producer 등 바깥과 닿는 코드. |
| `presentation/` | Controller · Request/Response DTO. 도메인 객체를 그대로 노출하지 않는다. |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
여기에 적는 것은 *코드를 읽어도 알 수 없는 것* — 요구사항 ID, 업무 규칙, 소유 범위다.
