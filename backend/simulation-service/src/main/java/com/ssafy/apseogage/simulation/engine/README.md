# engine/ — Simulation Engine (순수 도메인)

| | |
|---|---|
| 서비스 | `simulation-service` |
| 소유 스키마 | `simulation` |
| 요구사항 | NFR-001, FR-SIM-002~010, FR-RES-014, BR-005, BR-006 |

## 이 폴더가 책임지는 것

1. **레퍼런스 A**. 이 프로젝트에서 규칙이 가장 엄격한 폴더다.
2. `domain/` 에 Spring · JPA · Repository 를 두지 않는다. ArchUnit 이 막는다.
3. `LocalDate.now()` 를 부르지 않는다 — **기준일을 인자로 받는다**.
4. Twin 을 조회하지 않는다 — **Twin Snapshot 을 인자로 받는다**.
5. 같은 engineVersion + 같은 입력 = 원 단위까지 같은 결과 (NFR-001).
6. `CashGap`(BR-005) 과 `ReserveBreach`(BR-006) 는 **다른 타입**이다 (FR-RES-014).

## 담당 테이블

- (없음 — 순수 계산. 영속화는 run/ 이 한다)

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `domain/` | 업무 규칙과 상태. 프레임워크에 의존하지 않는 쪽을 지향한다. |
| `application/` | 유스케이스 조립 · 트랜잭션 경계. 여기서 `@Transactional` 을 건다. |
| `infrastructure/` | JPA Repository · 외부 API · Kafka Producer 등 바깥과 닿는 코드. |
| `presentation/` | Controller · Request/Response DTO. 도메인 객체를 그대로 노출하지 않는다. |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
여기에 적는 것은 *코드를 읽어도 알 수 없는 것* — 요구사항 ID, 업무 규칙, 소유 범위다.
