# 자체 계정 인증 기반

작성일: 2026-09-09

Jira: S15P21A308-331 (BE-002-1)

근거 Requirement:
- FR-AUTH-001
- FR-AUTH-002
- FR-AUTH-003
- FR-AUTH-012
- NFR-006
- NFR-008
- NFR-009
- NFR-011
- NFR-019
- NFR-020
- NFR-026

관련 API:
- AUTH-01
- AUTH-02
- AUTH-03
- AUTH-05
- AUTH-07
- AUTH-13
- AUTH-14

관련 Event:
- 없음

이전 Spec:
- 없음

요구사항과 차이:
- 작업 시작 당시 AUTH-01~03·05·07·13·14는 `REVIEW`였다. 이후 담당자 합의로 `READY` 전환해
  Auth Service의 `/internal/auth/**` Controller·DTO를 같은 브랜치에 구현했다. 공개
  `/api/v1/auth/**` 라우팅과 응답 조립은 Gateway 작업에 남아 있다.
- Refresh Token은 담당자 결정에 따라 `core.refresh_token` 테이블에 Hash로 저장하고 Redis는 보조로 둔다.
  ERD·Flyway V1에 저장 모델이 없어 Flyway V2로 추가했다.
- AUTH-05 예시의 `rt_01JAV7K3M2Q8XZ`는 그대로 쓰지 않았다. ULID는 앞 10자가 생성 시각이라 비밀값에 맞지 않다.
  Token 원문은 난수이고 `rt_`는 `public_id`에만 붙인다. 계약 `READY` 검토 때 예시를 불투명 문자열로 고칠 것을 함께 올린다.
- AUTH-03·05 응답의 `onboardingStep`은 Financial Service의 연결 상태까지 봐야 하므로 이번 범위가 아니다.
  Token 부분만 구현했고 응답 조립은 Controller 단계로 남는다.
- AUTH-13·14의 오류 계약 중 `RESET_TOKEN_EXPIRED`·`RESET_TOKEN_ALREADY_USED`만 `ErrorCode`에 추가했다.
  두 코드는 `api-spec/common.md` §8.3 표에 없으므로 AUTH-13·14가 `READY`로 갈 때 표에 함께 넣어야 한다.
- `PASSWORD_POLICY_VIOLATION`은 추가하지 않았다. 같은 비밀번호 정책을 AUTH-02는 `VALIDATION_ERROR`로,
  AUTH-14는 `PASSWORD_POLICY_VIOLATION`으로 적어 두 계약이 어긋난다. 기존 §8.2에 있는 `VALIDATION_ERROR`를
  양쪽에 쓰고, 계약 전환 시 어느 쪽으로 맞출지 결정한다.
- `PublicId.Prefix`에 `prt_`를 추가했다. 규약 §5 표에는 없지만 ERD의 `password_reset_token.public_id`
  주석이 정해둔 값이며 임의로 만든 접두어가 아니다. 이 ID는 응답에 나가지 않는다.

API 변경 여부:
- AUTH-01·02·03·05·07·13·14를 `READY`로 전환했다.
- Gateway → Auth의 `AUTH-I02`~`AUTH-I08` Internal REST 계약과 Controller·DTO를 추가했다.

Event Contract 변경 여부:
- 없음

## 목표

자체 이메일 계정의 가입·로그인과 RS256 Access Token 발급에 필요한 Auth Service 내부 기반을 만든다.
비밀번호 원문과 개인키가 저장소·응답·로그로 노출되지 않고, 로그인 실패 응답으로 계정 존재 여부를 구분할 수 없게 한다.

## 구현 범위

- `app_user`, `auth_identity`, `password_reset_token` 기존 테이블에 대응하는 JPA Entity와 Repository
- 이메일 정규화·중복 확인, 자체 회원가입, 자체 로그인 Application Service
- 회원가입 `Idempotency-Key`를 PostgreSQL advisory lock으로 직렬화하고 요청 Hash와 사용자만 저장
- 8~64자 및 영문·숫자·특수문자 중 2종 이상 비밀번호 정책
- BCrypt 단방향 비밀번호 Hash
- RS256 Access Token 발급·검증과 키 설정 검증
- 비밀번호 재설정 Token 발급·확정 Application Service (일회용·30분 만료·재발급 시 이전 Token 폐기)
- `core.refresh_token` 테이블(Flyway V2)과 세션 발급·Rotation·폐기 Application Service (14일 만료)
- 단위 테스트 및 PostgreSQL 통합 테스트

## 제외 범위

- Gateway의 `/api/v1/**` Public Controller·Request·Response DTO
- Redis Access Token·인가·멱등성 Cache
- 비밀번호 재설정 메일 발송
- 비밀번호 재설정 성공 시의 Redis 세션·인가 Cache 제거 (AUTH-14 §5). Refresh Token 폐기는 구현했다
- Rotation 재사용 탐지 시 해당 사용자 세션 전체 폐기 (보안 하드닝 BE-040)
- AUTH-13의 이메일·IP 요청 제한 (`RATE_LIMITED`)
- Toss·Kakao OAuth
- PortOne CI 본인인증과 계정 연결
- 사업장 생성·조회·선택

제외 항목은 같은 BE-002 상위 업무에 포함되지만, 각각 S15P21A308-230·332·243·333의 선행 구현 또는 `REVIEW → READY` 계약 전환이 필요하다.

## 핵심 설계

### 사용자와 로그인 수단 분리

Canonical 사용자는 `app_user` 한 행이며 자체 로그인 수단은 `auth_identity(provider=LOCAL)`로 저장한다.
외부에는 BIGINT PK가 아니라 `usr_`·`aid_` Public ID만 사용할 수 있게 Entity 경계에서 생성한다.

### 비밀번호 보호

비밀번호는 BCrypt strength 12로 Hash한 값만 `password_hash`에 저장한다.
정책 오류의 상세에는 입력 원문을 포함하지 않는다. BCrypt의 72-byte 한계도 가입 전에 검사한다.

### 계정 열거 방지

로그인 실패는 이메일 미존재·비밀번호 불일치·비활성 사용자 모두 `INVALID_CREDENTIALS` 하나로 처리한다.
이메일이 없더라도 dummy BCrypt Hash 비교를 수행해 명백한 처리 시간 차이를 줄인다.

### 비밀번호 재설정 Token

Token 원문은 32byte 난수의 Base64URL이고 DB에는 SHA-256 Hash만 저장한다.
원문이 사용자가 고른 비밀번호가 아니라 256bit 난수이므로 BCrypt의 Work Factor가 필요 없고,
결정적 Hash여야 `UNIQUE(token_hash)`로 한 번에 조회할 수 있다.

없는 Token과 만료된 Token은 모두 `RESET_TOKEN_EXPIRED` 하나로 답한다.
구분하면 유효한 Token을 찾는 수단이 되므로 로그인 실패를 하나로 합친 것과 같은 기준을 쓴다.
비활성 사용자와 사라진 LOCAL 수단도 같은 코드로 처리한다.

Token 검사를 비밀번호 정책보다 먼저 한다. 만료된 링크라면 비밀번호를 고쳐도 다시 요청해야 하므로
정책 오류를 먼저 보여주면 사용자가 두 번 헛수고하고, 인증되지 않은 요청의 비밀번호를 Hash하게 된다.

### 세션 — Access Token 과 Refresh Token

Auth Service만 PKCS#8 RSA 개인키로 RS256 서명한다. 공개키는 X.509 형식으로 검증에 사용한다.
JWT에는 `sub=usr_...`, `iat`, `exp`만 넣고 개인정보를 넣지 않는다. 설정된 키 쌍은 기동 시 서명·검증으로 일치 여부를 확인한다.

Access Token은 서명만으로 검증되므로 서버가 발급 목록을 갖지 않는다. 그래서 **Refresh Token이 세션의 기준**이고,
그것을 끊으면 남은 Access Token TTL(최대 30분) 안에 접근이 멈춘다. Redis는 그 30분을 줄이는 보조 수단이며
세션의 소유자가 아니다 — Redis만 쓰면 재시작·장애 때 전원이 로그아웃되고 폐기 이력을 남길 곳도 없다.

재발급마다 Refresh Token도 새로 준다(Rotation). 14일 동안 같은 값을 계속 쓰면 한 번 새어나간 값이
14일 내내 유효하다. `used_at`과 `revoked_at`을 나눈 이유는 정상 Rotation과 강제 폐기를 구분해야 하기 때문이다.

로그인·재설정·Refresh Token 변경은 같은 사용자의 `app_user` 행을 `PESSIMISTIC_WRITE`로 먼저 잠근다.
항상 존재하는 사용자 행을 공통 잠금점으로 삼아 최초 재설정 Token 발급, Token 일회 소비,
비밀번호 변경과 세션 폐기를 사용자 단위로 직렬화한다. 이 경계 때문에 오래된 비밀번호 검증 결과가
재설정 완료 뒤 세션을 만들거나 이전 Hash를 다시 저장할 수 없다.

로그아웃은 모르는 Token이 와도 성공으로 둔다. 여러 번 눌려도 같은 결과여야 하고, "그런 세션 없음"을
알려주면 남의 Token 값을 확인해 주는 셈이 된다.

## API 영향

관련 Public API를 `READY`로 전환했고, Gateway가 호출할 `AUTH-I02`~`AUTH-I08` Controller와 DTO를
추가했다. `/internal/auth/**`는 `X-Request-Id`와 `X-Internal-Caller: gateway`가 모두 있어야 하며,
누락·공백·잘못된 호출자는 Controller 진입 전에 `401 UNAUTHORIZED`로 거절한다.

## DB 영향

가입·로그인·비밀번호 재설정은 기존 Flyway V1의 `core.app_user`·`core.auth_identity`·
`core.password_reset_token`을 그대로 쓴다. 적용된 V1 파일은 수정하지 않는다.

**Refresh Token 저장을 위해 `V2__add_refresh_token.sql`로 `core.refresh_token`을 추가했다.**
저장 방식은 `core.password_reset_token`과 같고 컬럼도 8개로 같다 — 원문 대신 Hash만,
`UNIQUE(token_hash)`, `app_user` FK, 살아 있는 행만 고르는 부분 인덱스다.

`core` 스키마의 물리 테이블이 10개에서 11개로 늘었다. `docs/ERD.sql`,
`docs/schema-ownership.md`, `FlywayMigrationTest`의 테이블 수 단정을 함께 맞췄다.
검증은 격리된 PostgreSQL Testcontainer에서만 하며 공용·개발·운영 DB에는 적용하지 않는다.
기존 개발 DB에 반영할 때는 V2가 새로 적용되므로 볼륨을 지울 필요는 없다.

## Event 영향

없다. Auth Service는 Kafka Producer·Consumer를 갖지 않는다.

## 예외 상황

- 잘못된 이메일·표시명·비밀번호 정책은 원문을 노출하지 않는 검증 오류로 처리한다.
- 동시 중복 가입은 사전 조회뿐 아니라 DB Unique 제약 위반도 `EMAIL_ALREADY_EXISTS`로 변환한다.
- 이메일 미존재·비밀번호 불일치·비활성 계정은 모두 `INVALID_CREDENTIALS`로 처리한다.
- JWT 키 누락·형식 오류·키 쌍 불일치·0 이하 TTL은 애플리케이션 기동을 실패시킨다.
- 만료 시각과 현재 시각이 같으면 Access Token과 재설정 Token은 만료된 것으로 처리한다.
- 재설정 요청의 이메일 형식 오류만 거부하고, 계정 미존재·비활성은 빈 결과로 돌려 응답이 갈리지 않게 한다.
- 사용·폐기된 재설정 Token은 `RESET_TOKEN_ALREADY_USED`, 만료·미존재는 `RESET_TOKEN_EXPIRED`로 처리한다.
- 재설정 확정의 비밀번호 정책 위반은 Token을 소비하지 않아 같은 링크로 다시 시도할 수 있다.

## 테스트 기준

- 유효한 회원가입은 사용자와 LOCAL Identity를 각각 한 건 저장한다.
- 저장된 Hash와 오류 메시지에 비밀번호 원문이 없다.
- 이메일은 trim·소문자 정규화 후 중복을 판정한다.
- 존재하지 않는 이메일과 잘못된 비밀번호가 같은 오류 코드를 반환한다.
- JWT는 RS256과 필수 Claim만 사용하며 위조·다른 알고리즘·만료·잘못된 사용자를 거부한다.
- 개인키·공개키 누락 및 불일치 설정은 Bean 생성을 거부한다.
- 재설정 Token은 원문을 저장·로그하지 않고, 같은 원문이 같은 Hash가 되어 `UNIQUE(token_hash)`로 조회된다.
- 재발급하면 이전 Token 행이 폐기 상태로 남고 그 Token으로는 확정할 수 없다.
- 재설정 후 새 비밀번호로 로그인되고 이전 비밀번호와 사용한 Token은 막힌다.
- 로그인은 `core.refresh_token` 행을 남기고 원문을 저장하지 않으며 `public_id`가 `rt_`로 시작한다.
- Refresh Token은 14일, Access Token은 30분(`expiresIn` 1800)이다.
- 재발급은 이전 행을 소비 처리하고 같은 Token을 두 번 쓰면 `REFRESH_TOKEN_INVALID`다.
- 로그아웃한 Token으로는 재발급할 수 없고, 모르는 Token으로 로그아웃해도 조용히 성공한다.
- 만료된 Refresh Token은 `REFRESH_TOKEN_EXPIRED`이고 만료 시각과 현재 시각이 같으면 만료다.
- 비밀번호 재설정은 살아 있던 모든 세션을 끊는다.
- 로그인과 비밀번호 재설정이 겹쳐도 새 비밀번호가 유지되고 이전 비밀번호 세션은 남지 않는다.
- Refresh Token과 재설정 Token의 동시 소비는 한 요청만 성공한다.
- 같은 회원가입 `Idempotency-Key`의 동시 요청은 사용자 한 명만 생성하고, 다른 본문 재사용은 거절한다.
- 가입 재시도는 현재 LOCAL 자격증명까지 사용자 잠금 안에서 다시 확인해, 비밀번호 변경 전
  가입 요청이 새 세션을 발급하는 별도 인증 수단이 되지 않게 한다.
- 동시 재설정 발급 뒤에는 사용할 수 있는 Token이 하나만 남는다.
- 비밀번호 재설정 요청은 계정 조회 트랜잭션이 끝난 뒤 HTTP 응답시간을 최소 250ms로 맞춘다.
- SUSPENDED·WITHDRAWN 사용자는 기존 Refresh Token으로 재발급할 수 없다.
- Internal Auth 요청은 두 필수 헤더가 없으면 fail-closed로 거절한다.
- 가입 재시도가 사용자 행 잠금을 기다린 경우 잠금 획득 후 계정 상태를 DB에서 다시 읽으며,
  그 사이 SUSPENDED·WITHDRAWN으로 변경됐다면 세션을 발급하지 않는다.
- Internal 경로는 MVC와 동일하게 디코딩해 판정하므로 `/%69nternal`·`/int%65rnal` 표현도
  필수 내부 헤더 없이 호출할 수 없다.
- 전체 Auth 테스트와 ArchitectureRulesTest를 JDK 21에서 실행한다.

## 검증 기록

2026-09-10 `./gradlew :auth-service:check --rerun-tasks` (JDK 21, Temurin 21.0.12.1)
**145개 전부 통과**다. 실제 PostgreSQL 동시성 회귀 10개와 Internal HTTP 경계 회귀를
함께 실행했다.

| 테스트 | 개수 |
| --- | --- |
| `CommonErrorContractTest` | 23 |
| `PasswordResetServiceTest` | 15 |
| `AuthInternalApiTest` | 18 |
| `AuthConcurrencyRegressionTest` | 10 |
| `AuthInternalHeaderIntegrationTest` | 4 |
| `JwtProviderTest` | 13 |
| `SessionServiceTest` | 13 |
| `LocalAuthServiceTest` | 8 |
| `SecretTokenTest` | 7 |
| `DataSourceConfigTest` | 5 |
| `FlywayMigrationTest` | 5 |
| `SessionPersistenceTest` | 4 |
| `PasswordPolicyTest` | 4 |
| `JwtConfigurationTest` | 4 |
| `SessionConfigurationTest` | 3 |
| `ArchitectureRulesTest` | 3 |
| `PasswordResetPersistenceTest` | 2 |
| `LocalAuthPersistenceTest` | 3 |
| `PasswordResetResponseTimingTest` | 1 |

통합 테스트는 격리된 PostgreSQL 17.11 Testcontainer에서 실행했다. **Flyway V2·V3 적용과
`core.refresh_token`·`core.signup_idempotency` 매핑이 실제 DB에서 확인됐고**,
`FlywayMigrationTest`의 테이블 수 단정(12개)도 통과한다. 공용·개발·운영 DB에는 적용하지 않았다.

작업 중 한때 Docker Hub에서 `postgres:17.11` 이미지를 받지 못해 통합 테스트 17개가
실행되지 않았다. 이미지 수급이 복구된 뒤 전체를 다시 실행해 위 결과를 얻었다.

## 이 브랜치를 벗어나는 후속 작업

| 할 일 | 어디서 | 선행 |
| --- | --- | --- |
| 공개 `/api/v1/auth/**` 를 `/internal/auth/**` 로 라우팅 | Gateway 경계 `S15P21A308-228` | 없음 |
| 재설정 메일 발송 | `S15P21A308-416` | AUTH-13 계약 `READY` (완료) |
| Redis 세션·인가 Cache와 요청 제한 | `S15P21A308-230` | 230 병합 |
| 응답의 `user.businessId` 채우기 | `S15P21A308-333` | 없음 |
| 응답의 `onboardingStep` 채우기 | Financial 연동 | 내부 API 확정 |
| Rotation 재사용 탐지 대응 | 보안 하드닝 BE-040 | 없음 |
| `AUTH-04`·`06`·`08`~`12` 계약 전환과 구현 | `S15P21A308-332`·`243`·`333` | 담당자 합의 |
