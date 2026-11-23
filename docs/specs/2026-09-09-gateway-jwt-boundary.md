# Gateway JWT·Private 서비스 경계 기반

작성일: 2026-09-09

Jira: S15P21A308-228 (INF-008)

근거 Requirement:
- NFR-006
- NFR-007
- NFR-008
- NFR-009
- NFR-010
- NFR-011
- NFR-019
- NFR-026

관련 API:
- `AUTH-02` 이메일 회원가입 — `POST /api/v1/auth/signup` (Gateway가 Auth로 라우팅한다)
- 공통규약 §2의 Public 엔드포인트 8개 — 인증 필터의 allowlist가 이 목록이다

관련 Event:
- 없음

이전 Spec:
- [2026-09-07-auth-service-split.md](2026-09-07-auth-service-split.md)
- [2026-09-07-deploy-topology-v53.md](2026-09-07-deploy-topology-v53.md)

선행 의존성:
- S15P21A308-331은 `Develop`에 병합됐고, 이 브랜치는 그 병합 커밋을 포함한 최신
  `Develop`을 다시 병합했다. Gateway가 호출하는 `POST /internal/auth/signup`은
  Auth의 `LocalAuthController`가 제공한다.
- Gateway 소비자 테스트와 Auth 제공자 테스트를 모두 실행해 경로·헤더·최초
  `201`·재요청 `200`·계약 오류 상태가 맞는지 확인한다.

요구사항과 차이:
- 고정 아키텍처 그림에는 Gateway가 JWT·권한 판정을 Auth에 위임한다고 적혀 있으나 `CURRENT_STATE.md`와 NFR-011의 구체화는 Gateway가 RS256 공개키로 서비스 Token을 로컬 검증하도록 정한다. 이번 작업은 후자를 따른다.
- 인증이 필요 없는 `AUTH-02` 회원가입부터 Public Controller를 연결한다.
- JWT 필터 allowlist는 공통규약 §2의 Public 엔드포인트 8개로 지금 확정한다. 라우팅이 아직
  없는 경로도 목록에 넣는다 — 나중에 채우기로 하면 그때 빠뜨린 경로가 조용히 막히거나 열린다.

API 변경 여부:
- `POST /api/v1/auth/signup`을 Auth의 `POST /internal/auth/signup`으로 전달한다.
- Gateway는 UUID `Idempotency-Key`를 검증하고, `X-Request-Id`와
  `X-Internal-Caller: gateway`를 내부 호출에 추가한다.
- Auth가 반환한 최초 `201`, 동일 요청 재시도 `200`, 계약 오류 상태와 본문을 보존한다.

Event Contract 변경 여부:
- 없음

## 목표

Gateway가 Auth 개인키나 DB 연결 없이 RS256 Access Token의 서명·만료·사용자 공개 ID를 로컬 검증할 수 있게 한다.
기존 Compose·Nginx의 Public/Private 네트워크 경계를 회귀 검증할 수 있는 기반을 유지한다.

## 구현 범위

- Gateway 전용 RSA 공개키 설정
- RS256 Access Token 서명·만료·필수 Claim·`usr_` 공개 ID 검증기
- 공개키 누락·형식 오류를 기동 시 거부하는 설정 검증
- **검증기를 실제 요청 경로에 거는 인증 필터**와 Public 엔드포인트 allowlist
- `AUTH-02` 회원가입 Gateway Controller와 그 OpenAPI 명세
- 단위·설정·아키텍처 테스트와 필터 HTTP 경계 테스트

## 제외 범위

- Access Token 발급과 개인키 처리
- 검증된 사용자의 `X-User-Id` 내부 헤더 전달 — 그 헤더는 내부 숫자 ID인데 Token의 `sub`는
  `usr_` 공개 ID라 변환에 Auth 조회가 필요하다. 지금 라우팅된 경로(회원가입)는 공개 경로라
  문맥이 없다. 첫 인증 필요 라우트를 붙일 때 매핑과 함께 넣는다.
- 회원가입 외 Auth 라우팅 (`AUTH-01`·`03`~`14`)
- Redis 권한 Cache 조회·miss 시 Auth Internal REST
- Refresh Token 발급·저장·Rotation
- Compose·Nginx 토폴로지 재설계

## 핵심 설계

- Gateway에는 `JWT_PUBLIC_KEY_BASE64`만 주입한다. 개인키 설정과 서명 메서드는 두지 않는다.
- 공개키는 base64로 감싼 X.509 PEM을 읽고 RSA 키인지 확인한다.
- RS256 표준 최소인 2048-bit보다 짧은 RSA 키는 기동 시 거부한다.
- JWT는 정확히 RS256이어야 하며 `sub`, `iat`, `exp`를 필수로 검사한다.
- `sub`는 `usr_` Public ID만 허용한다. 내부 BIGINT나 개인정보 Claim을 신뢰하지 않는다.
- 만료만 `ACCESS_TOKEN_EXPIRED`, 위조·형식·Claim 오류는 `UNAUTHORIZED`로 통합한다.
- 인증 필터는 **fail-closed**다. `/api/` 아래는 기본이 인증 필요이고 allowlist만 예외로
  지나간다. 버전이 아니라 `/api/` 전체를 보므로 `/api/v2`가 생겨도 열리지 않는다.
- 경로 판정은 `requestURI` 원문이 아니라 DispatcherServlet과 같이 context-path를 제거하고
  디코딩한 application path로 한다. 배포 context-path가 붙어도 `/api/` 인증을 우회하지 못한다.
- allowlist는 Method까지 본다. `/auth/**`로 뭉뚱그리지 않는다 — 같은 접두어 아래에
  로그아웃·계정 연결처럼 인증이 필요한 경로가 있다 (`AUTH-07`·`10`·`11`·`12`).
- 필터는 `@RestControllerAdvice`보다 바깥이라 401 본문을 직접 규약 §8.1 형식으로 쓴다.
  `RequestIdFilter` 뒤에 두어 그 응답에도 `requestId`가 들어간다.
- 401에 `WWW-Authenticate: Bearer`를 넣고, 401·토큰 발급 응답은
  `Cache-Control: no-store`·`Pragma: no-cache`로 브라우저·중간 캐시에 남지 않게 한다.

## API 영향

- `POST /api/v1/auth/signup`이 공개 명세(`/v3/api-docs`)에 추가된다.
- 전달만 하는 핸들러라 시그니처가 `String → String`이다. 그대로 두면 springdoc이
  요청·응답을 `application/json: string`으로 적고 그 명세가 `frontend/src/shared/api/schema.d.ts`로
  생성된다. `SignupRequest`·`SignupResponse`를 **명세 전용 스키마**로 두고
  `@ApiResponses`로 `201`·`200`·`400`·`409`·`503`을 적어 실제 계약과 맞춘다.
- 본문 역직렬화는 여전히 하지 않는다. 검증 규칙은 Auth가 소유한다 — Gateway가 같은 규칙을
  한 번 더 들고 있으면 두 곳이 어긋날 때 오류 상세가 계약과 달라진다.
- `consumes = application/json`을 강제한다. 없으면 `text/plain` 요청을 받아 Auth에는
  JSON이라고 넘긴다. 규약 §8.2에 415 코드가 없어 `VALIDATION_ERROR`(400)로 모은다.

## DB 영향

없다. Gateway는 DataSource·JPA·Flyway 의존성을 갖지 않는다.

## Event 영향

없다.

## 예외 상황

- 공개키가 누락되거나 base64·PEM·X.509 형식이 아니면 운영 Bean 생성을 거부한다.
- RS256 외 알고리즘, 위조 서명, 누락 Claim, 잘못된 `sub`는 인증 실패로 처리한다.
- `now >= exp`이면 만료로 처리한다.

## 테스트 기준

- Auth와 같은 RSA 키 쌍으로 만든 RS256 Token에서 동일한 `usr_` ID를 읽는다.
- 위조·다른 키·RS512·누락 Claim·잘못된 사용자 ID를 거부한다.
- 만료 직전은 통과하고 정확한 만료 시각부터 거부한다.
- 공개키 설정 누락·잘못된 PEM은 Application Context 생성을 실패시킨다.
- 2048-bit 미만 RSA 공개키는 Application Context 생성을 실패시킨다.
- 검증기가 등록되면 인증 필터도 같은 스위치로 함께 등록된다 — 검증기만 있고 아무도
  부르지 않는 상태가 다시 생기지 않는다.
- Public 엔드포인트 8개는 토큰 없이 지나가고, `/auth` 아래라도 목록에 없으면 `401`이다.
- 토큰 누락·다른 스킴·위조 서명은 `UNAUTHORIZED`, 만료는 `ACCESS_TOKEN_EXPIRED`로
  규약 §8.1 형식의 본문과 함께 답하고 **뒤 단계를 부르지 않는다.**
- context-path 뒤의 `/api/` 요청도 동일하게 인증하고, 401은 인증·캐시 방지 헤더를 포함한다.
- 회원가입으로 받은 Access·Refresh Token 응답은 캐시 금지 헤더를 포함한다.
- `text/plain` 회원가입 요청은 Auth를 호출하기 전에 `400`으로 막힌다.
- Gateway ArchitectureRulesTest와 전체 테스트가 통과한다.
