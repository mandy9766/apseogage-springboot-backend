# reevaluation/ — 재평가

| | |
|---|---|
| 서비스 | `simulation-service` |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-011~014 |

## 이 폴더가 책임지는 것

1. `FINANCIAL_TWIN_UPDATED` 를 Consume 해 `ACTIVE` 시나리오를 다시 평가한다.
2. 위험도가 바뀌면 `SCENARIO_RISK_CHANGED` 를 발행한다.
3. 결과 종류는 `REEVALUATED` 다. 원래 `FINAL` 결과를 덮어쓰지 않는다.

## 담당 테이블

- `SIMULATION_RUN`
- `SIMULATION_RESULT`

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
