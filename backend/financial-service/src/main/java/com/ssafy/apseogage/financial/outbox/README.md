# outbox/ — Transactional Outbox

| | |
|---|---|
| 서비스 | `financial-service` |
| 소유 스키마 | `financial` |
| 요구사항 | NFR-020 |

## 이 폴더가 책임지는 것

1. 도메인 트랜잭션과 **같은 트랜잭션**에서 `OUTBOX_EVENT` 를 쓴다. Kafka 로 직접 쏘지 않는다.
2. 발행 실패는 재시도한다. 이벤트 키는 `businessId` 다.
3. **레퍼런스 B (완성)** — 4레이어 구조의 예시다.
   `domain` 상태·규칙 / `application` 트랜잭션 경계 / `infrastructure` JPA·Kafka / `presentation` 없음(외부 API 가 아니다).
4. `OutboxAppender` 는 `Propagation.MANDATORY` 다. 트랜잭션 없이 부르면 **예외로 막는다** —
   새 트랜잭션을 열어주면 도메인 변경과 분리돼 Outbox 의 의미가 조용히 사라진다.
5. 재시도 상한(5)을 넘기면 `FAILED` 다. 무한 재시도하면 깨진 이벤트 하나가 뒤를 영원히 막는다.

## 담당 테이블

- `OUTBOX_EVENT`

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
