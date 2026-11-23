# auth/ — 인증·Ownership 검증

| | |
|---|---|
| 서비스 | `gateway-api` (Gateway) |
| 소유 스키마 | **없음** |
| 요구사항 | FR-AUTH-003, NFR-007, NFR-008, NFR-011 |

## 이 폴더가 책임지는 것

1. 요청한 사용자가 그 `businessId` 에 접근 가능한지 **Gateway 에서** 판정한다.
   NFR-011 이 검증 주체를 "API Server" 로 지정한다 — Auth 에 위임하지 않는다.
2. 하위 서비스는 Ownership 을 다시 검사하지 않는다 — Gateway 를 통과한 요청만 받는다.
   다만 하위 리소스가 그 사업장 소속인지는 **소유 서비스가 조회 조건으로** 판정한다.
3. `/internal/**` 은 Nginx 에서 차단된다. 외부에서 직접 부를 수 없다.
4. **DB 를 조회하지 않는다.** 판정 입력은 세 가지다
   (Spec `docs/specs/2026-09-11-business-authz-and-permission-cache.md`):

```
① 인증  JWT 서명·만료를 공개키로 로컬 검증        네트워크 0회
② 인가  Redis edge:perm:{userPublicId} 조회
            HIT   통과                              네트워크 0회
            MISS  Auth Internal REST (AUTH-I01) 로 채움
③ 라우팅 사용자·사업장 문맥을 붙여 도메인 서비스로 전달
```

5. **캐시 miss 를 DB 로 fallback 하지 않는다.** `core` 는 `auth-service` 소유이고,
   Gateway 가 직접 SELECT 하면 CLAUDE.md §6 위반이다. Auth Internal REST 로만 채운다.
6. 캐시 **writer 는 Auth 단독**이다. 이 폴더는 read-only 다.
7. Redis·Auth 가 동시에 죽으면 **판정 불가 → 요청 거부(5xx)** 다. 열어주지 않는다 —
   NFR-007 이 Highest 이므로 fail-closed 가 맞다.
8. **로그아웃한 Access Token 을 거절한다** (FR-AUTH-003 · Spec `2026-09-18-be040-authz-audit-hardening.md`).
   무상태 JWT 라 서명만으로는 알 수 없어, AUTH-I01 이 함께 주는 `sessionsInvalidatedAt` 과
   토큰의 `iat` 를 비교한다. 폐기 목록을 따로 두지 않으므로 Redis 왕복이 늘지 않는다.

## 담당 테이블

- **없음.** `BUSINESS_MEMBER` 와 `AUDIT_LOG` 는 `auth-service` 가 소유한다 (`core` 스키마).
  이 폴더는 판정 로직만 갖는다.

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).

## 레이어

| 폴더 | 무엇을 두는가 |
|---|---|
| `application/` | 유스케이스 조립 · 권한 조회 포트(`PermissionLookup`)와 그 결과 타입. |
| `infrastructure/` | JWT 검증 · Redis 캐시 읽기 · Auth Internal REST 호출. |
| `presentation/` | Controller · Request/Response DTO. 도메인 객체를 그대로 노출하지 않는다. |
| `web/` | 서블릿 필터와 요청 문맥 — 인증 경계가 여기서 선다. |

---

이 README 에는 **클래스명·메서드 시그니처를 적지 않는다.**
코드가 바뀌면 README 가 거짓말이 되고, 거짓말하는 문서는 없는 문서보다 나쁘다.
여기에 적는 것은 *코드를 읽어도 알 수 없는 것* — 요구사항 ID, 업무 규칙, 소유 범위다.
