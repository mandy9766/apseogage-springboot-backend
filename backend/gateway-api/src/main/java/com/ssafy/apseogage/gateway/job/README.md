# job/ — Job 접수

| | |
|---|---|
| 서비스 | `gateway-api` |
| 소유 스키마 | `core` |
| 요구사항 | FR-JOB-003, FR-JOB-006 |

## 이 폴더가 책임지는 것

1. Simulation 실행 요청은 동기 처리하지 않는다. `SIMULATION_JOB_REQUESTED` 를 발행하고 `202 Accepted` + `jobId` 를 즉시 반환한다 (아키텍처 v41).
2. `idempotency key -> jobId` 매핑은 Redis 에 둔다 (OQ-004). 같은 키로 다시 오면 같은 `jobId` 를 돌려준다.
3. Job 의 실제 상태 원본은 Scenario 의 `SIMULATION_JOB` 이다. Edge 는 조회를 위임한다.

## 담당 테이블

- (없음 — Redis 매핑만 보유)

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
