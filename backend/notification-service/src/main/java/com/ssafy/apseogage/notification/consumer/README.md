# consumer/ — Kafka Consumer

| | |
|---|---|
| 서비스 | `notification-service` |
| 소유 스키마 | `notification` |
| 요구사항 | NFR-020, NFR-021 |

## 이 폴더가 책임지는 것

1. `ANOMALY_DETECTED` · `SCENARIO_RISK_CHANGED` 를 Consume 한다.
2. 멱등성 키는 `(event_id, processor, processor_version)` 다. 같은 버전 재처리는 거부, `processor_version` 이 오르면 Replay 를 허용한다 (기획서 §49).
3. 실패는 Retry 후 DLT 로 보낸다. 조용히 삼키지 않는다.

## 담당 테이블

- `PROCESSED_EVENT` — 멱등성 키 `(event_id, processor, processor_version)`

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
