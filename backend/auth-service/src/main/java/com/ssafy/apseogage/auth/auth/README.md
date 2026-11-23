# auth/ — 인증 · Identity

| | |
|---|---|
| 서비스 | `auth-service` |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-001~003, FR-AUTH-007~008, NFR-032 |

## 이 폴더가 책임지는 것

1. Canonical Account 는 `APP_USER` 하나다. 소셜/자체 로그인은 `AUTH_IDENTITY` 행으로 붙는다 (FR-AUTH-008).
2. PortOne CI 는 원문을 저장하지 않는다. 보호값만 `USER_IDENTITY` 에 둔다 (NFR-032).
3. 비밀번호는 단방향 Hash 다. 복호화 경로를 만들지 않는다.
4. Auth 는 **별도 서비스**다. `core` 스키마 전체를 소유한다 (NFR-011).
   Gateway 는 DB 커넥션을 갖지 않고, Ownership 판정은 JWT claim 과
   Auth 가 채운 Redis 권한 캐시로 한다. 캐시 miss 는 Auth Internal REST 로 채우며
   **DB 로 fallback 하지 않는다** — 그것은 남의 스키마 직접 조회이고 CLAUDE.md §6 위반이다.
   Spec: `docs/specs/2026-09-07-auth-service-split.md`.
   (이전 결정 OQ-002 "Edge 내부 모듈" 은 아키텍처 v53 채택으로 폐기됐다.)
5. **JWT 는 RS256** 이다. 개인키는 이 서비스에만 있고 Gateway 는 공개키로 검증만 한다.
   대칭키를 공유하면 검증 키가 곧 서명 키여서 Gateway 침해 시 토큰 위조가 가능해진다.
6. 권한 캐시의 **writer 는 이 서비스 단독**이다. `BUSINESS_MEMBER` 변경·로그아웃·
   제공자 연결 해제 시 **즉시 삭제**한다 (FR-AUTH-003). TTL 은 무효화 실패 시의 안전망일 뿐이다 —
   TTL 만 믿으면 권한 회수가 그만큼 지연되어 NFR-007 을 깬다.

## 담당 테이블

- `APP_USER`
- `AUTH_IDENTITY`
- `USER_IDENTITY`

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
