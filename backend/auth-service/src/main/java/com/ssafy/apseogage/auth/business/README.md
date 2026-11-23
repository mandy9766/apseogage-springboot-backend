# business/ — 사업장

| | |
|---|---|
| 서비스 | `auth-service` |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-004, FR-AUTH-005 |

## 이 폴더가 책임지는 것

1. 한 사용자가 여러 사업장을 가질 수 있다. 대표 사업장을 하나 지정한다 (FR-AUTH-005).
2. 한 사업장이 여러 **매장**(`STORE`)을 가진다. 대표 매장도 하나다 (기획서 §77).
3. **`business_id` 는 권한 경계, `store_id` 는 분석 단위다.** 이 구분이 전 서비스에 걸쳐 있다.
4. "대표는 하나" 는 부분 UNIQUE 인덱스로 강제한다 — `CONSTRAINT` 로는 표현할 수 없다.

## 담당 테이블

- `BUSINESS`
- `BUSINESS_MEMBER` — **이 폴더가 유일한 소유자다.** 이전에는 `ownership/` 도 자기 소유로
  적고 있었으나(v53 이전 결함), `ownership/` 은 Gateway 에 남아 테이블을 갖지 않는다.
  Gateway 는 Auth 가 채운 권한 캐시를 읽어 판정만 한다.
- `STORE`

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
