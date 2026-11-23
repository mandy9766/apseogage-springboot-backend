# Auth 서비스 분리와 core 스키마 이관

작성일: 2026-09-07
Jira: S15P21A308-NN (Sprint N) — 이슈 미발급, 발급 후 갱신

근거 Requirement:
- FR-AUTH-001 — 토스·카카오·자체 이메일 3종 로그인, 동일 형식 서비스 Token 발급 (Highest)
- FR-AUTH-002 — 비밀번호 원문 미저장, 단방향 Hash (Highest)
- FR-AUTH-003 — 갱신·로그아웃·만료·제공자 연결 해제. **만료·해지된 자격증명으로 민감 요청 불가** (Highest)
- FR-AUTH-007 — PortOne V2 본인인증 서버 검증 (Highest)
- FR-AUTH-008 — 복수 AuthIdentity, provider+providerUserId 유일 (Highest)
- FR-AUTH-009 — CI 일치와 명시적 동의 동시 충족 (Highest)
- FR-AUTH-011 — 로그인 수단 조회·해제, 마지막 수단 해제 차단, 재인증 후 변경 (Highest)
- FR-AUTH-012 — 비밀번호 재설정 Token 일회용·30분 만료 (Highest)
- NFR-007 — 타 사업장 데이터 접근 차단. 검증: 권한 우회 테스트 차단 (Highest)
- NFR-008 — Token 원문 로그 금지, 영속 연결정보·Refresh Token 암호화 저장 (Highest)
- NFR-009 — Public Endpoint를 Edge/API Server로 제한 (Highest)
- NFR-010 — 금융·Simulation·AI·Notification은 Private (Highest)
- NFR-011 — **Auth/Identity Service가 인증·계정 연결을 처리하고 API Server가 서비스 Token과 권한을 검증**해 내부 요청에 사용자·사업장 문맥을 전달 (Highest)
- NFR-019 — Redis는 Session·**인가 결과**·외부 API Access Token·멱등성·단기 Job 상태·알림 Dedup/Cooldown 용도로 제한 (Highest)
- NFR-020 — PostgreSQL을 System of Record로 사용 (Highest)
- NFR-028 — 개발·시연 환경의 설정과 시크릿 분리 (Highest)
- NFR-031 — 외부 API Access Token은 TTL로 Redis 저장, **로그아웃·연결 해제·폐기 시 삭제** (Highest)
- NFR-032 — CI는 보호된 값으로만 저장, 화면·로그·일반 API 응답 미노출 (Highest)
- BR-022 — Redis 데이터 소실이 영속 업무 데이터 소실로 이어지면 안 된다
- BR-033 — 사용자·시스템·AI는 현재 선택 사업장의 데이터만 조회·계산·표시

관련 API:
- 없음 — `docs/api-spec/**` 은 다른 팀원이 아키텍처 v53 기준으로 재작성 중이다. 이 Spec 은 HTTP 계약을 정의하지 않고 **모듈 경계·배포 단위·스키마 소유권** 만 동결한다.

관련 Event:
- 없음 — Auth Service 는 Kafka Producer/Consumer 를 갖지 않는다.

이전 Spec:
- 없음 (저장소 첫 Spec)

요구사항과 차이:
- **OQ-002 재판정 필요.** 현재 `RESOLVED` 결정 2 는 "Auth 는 Edge 내부 모듈. 별도 서비스로 분리하지 않는다" 다. 이 Spec 은 그 결정을 뒤집는다. 사용자 승인(2026-09-07)을 받았고 NFR-011 이 "Auth/Identity Service" 를 명명하므로 요구사항과 모순되지 않는다. `open-questions.md` 의 `SUPERSEDED` 처리는 `2026-09-07-deploy-topology-v53.md` 범위다.
- **`BUSINESS_MEMBER` 이중 소유.** `edge/ownership/README.md` 와 `edge/business/README.md` 가 같은 테이블을 각자 담당으로 적고 있다. v53 이전부터 있던 결함이며 이 Spec 에서 단일 소유자로 확정한다.
- **권한 캐시 TTL·무효화 트리거는 요구사항에 없다.** NFR-031 이 외부 API Token 에 대해 확립한 "TTL + 로그아웃·연결 해제 시 삭제" 패턴을 내부 인가 결과에 유추 적용한다. 사용자 결정(2026-09-07): TTL 300초 + Auth 동기 DEL.

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

`core` 스키마의 소유권을 `edge-api` 에서 신설 `auth-service` 로 이관하고, Gateway 가 DB 커넥션 없이 JWT 로컬 검증과 Ownership 판정을 수행할 수 있는 구조를 만든다. NFR-011 의 "Auth 가 처리, API Server 가 검증" 분담을 배포 단위로 구현한다.

기능 구현이 아니라 **경계 확정** 이 목표다. 이 Spec 이 끝나면 auth-service 가 자기 스키마로 기동하고, Gateway 에 DataSource 가 없으며, 권한 캐시 계약이 문서로 확정된 상태가 된다.

## 구현 범위

1. **루트 `build.gradle` `subprojects` 블록 해체 (선행 조건)**
   `spring-boot-starter-data-jpa`(`:44`) · `runtimeOnly postgresql`(`:45`) · `spring-boot-starter-flyway`(`:67`) 를 `subprojects` 에서 제거하고 필요한 모듈의 개별 `build.gradle` 로 내린다. Gateway(현 `edge-api`)와 `ai-service` 는 받지 않는다.
   이 단계를 건너뛰면 auth-service 가 `Failed to configure a DataSource: url attribute is not specified` 로 기동하지 못한다.

2. **`auth-service` Gradle 모듈 신설**
   `settings.gradle` 에 `include 'auth-service'` + `projectDir = file('backend/auth-service')`. `Dockerfile`, `application{,-local,-docker,-test}.yml`, `AuthApplication.java` 를 기존 모듈 구조와 동일하게 둔다.

3. **`core` Flyway 마이그레이션 이동**
   `backend/edge-api/src/main/resources/db/migration/` 의 `V1__init_core.sql`, `V2__pk_identity.sql`, `V3__public_id.sql` 을 `backend/auth-service/src/main/resources/db/migration/` 로 **파일명·내용 그대로** 이동한다. `flyway.schemas: core` · `default-schema: core` · `table: flyway_schema_history_core` 설정을 auth-service 로 옮기고 `edge-api` 에서 제거한다.

4. **`edge-api` 에서 DB 계층 제거**
   JPA·Flyway·DataSource 설정 삭제. `DataSourceConfigTest`(`edge-api`) 도 함께 제거하거나 DataSource 부재를 단정하는 테스트로 대체한다.

5. **DB 계정·스키마 소유자 변경** — `infra/postgres/init/03-roles.sh`
   - `auth_app` 신설, `core` 스키마 OWNER 를 `auth_app` 으로
   - `edge_app` **폐지** (Gateway 가 DB 를 갖지 않으므로 계정이 불필요)
   - 타 스키마 REVOKE 조합(`:42-46`)을 새 계정 목록으로 재작성
   - `search_path`·`timezone` 설정에 `auth_app` 추가
   - `02-schema.sql` 의 `core` 스키마 COMMENT 문구를 Auth Service 로 수정

6. **JWT 를 RS256 비대칭키로 전환**
   `.env.example` 에서 `JWT_SECRET`(대칭) 자리를 `JWT_PRIVATE_KEY`(auth-service 전용) / `JWT_PUBLIC_KEY`(Gateway 전용) 로 나눈다. **키페어를 생성하지 않는다** (CLAUDE.md §9) — 생성 명령만 `.env.example` 주석과 로컬 실행 가이드에 적는다.

7. **Redis 권한 캐시 계약 확정**
   키 형식·TTL·writer·무효화 트리거를 `.env.example` 과 `application*.yml` 설정 키로 고정한다. 실제 캐시 읽기/쓰기 코드는 이 Spec 범위가 아니다(제외 범위 참조).

8. **외부 인증 Credential 환경변수 이전**
   `KAKAO_*` · `TOSS_*` · `PORTONE_*` · `CI_HASH_SECRET` 을 `edge-api` 에서 `auth-service` 전용으로 옮긴다.

9. **`docker-compose.local.yml` · `docker-compose.prod.yml` 에 `auth-service` 추가**
   포트 8084, `private-network` 전용, host port 는 local 에서만 개방. `mem_limit: 512m`. `depends_on`: postgres·redis. `AUTH_DB_PASSWORD` 필수 체크 추가.

10. **ArchUnit**
    `auth-service` 에 `ArchitectureRulesTest` 를 기존 모듈과 동일 구조로 신설한다. 기존 4개 모듈의 cross-service 금지 목록에 `com.ssafy.apseogage.auth..` 를 추가한다.

11. **패키지 폴더 이관과 `BUSINESS_MEMBER` 단일 소유 확정**
    `edge/auth/` 와 `edge/business/` 를 `auth-service` 로 옮긴다. **README 만 옮기면 안 된다** —
    이 저장소는 기능 폴더의 4레이어 골격을 `{domain,application,infrastructure,presentation}/.gitkeep`
    으로 git 에 올리는 관례다(전체 82개). `.gitkeep` 8개를 함께 `git mv` 해야
    ⑴ 팀원이 clone 할 때 auth-service 에 4레이어 폴더가 생기고
    ⑵ edge-api 에 README 없는 유령 폴더가 남지 않는다.
    옮긴 뒤 `edge-api` 쪽 빈 디렉터리는 디스크에서도 제거한다.

    `edge/ownership/` 은 Gateway 에 남긴다(README + `.gitkeep` 4개 유지). 단
    **담당 테이블을 `없음` 으로 바꾸고** 판정 경로(JWT claim + Redis 캐시 + Auth Internal REST)를
    기술한다. 이로써 `BUSINESS_MEMBER` 소유자는 `business/`(auth-service) 하나가 된다.

## 제외 범위

- **로그인·토큰 발급·계정 연결의 기능 구현.** Controller·Service·Repository·DTO 를 만들지 않는다. API 명세가 확정된 뒤 별도 Spec 으로 다룬다.
- **Gateway 의 캐시 읽기 코드와 Ownership Interceptor 구현.** 계약만 확정하고 구현은 별도 Spec.
- **모듈·패키지 개명** (`edge-api` → `gateway-api`, `scenario-service` → `simulation-service`). `2026-09-07-deploy-topology-v53.md` 범위다. 이 Spec 에서는 기존 이름 `edge-api` 를 그대로 쓴다.
- **Kafka Topic 변경, Health 집계 확장, `deploy.sh`·`nginx`·CI·문서 갱신.** 같은 후속 Spec 범위.
- **RS256 키페어 생성** (CLAUDE.md §9 — Secret 을 만들지 않는다).
- **OAuth·PortOne 실제 외부 연동.**
- **요구사항 명세와 API 명세 수정.** 다른 팀원이 v53 기준으로 작성 중이다.
- **`AUDIT_LOG` 쓰기 API 구현.** 배치만 확정한다(핵심 설계 참조).
- v53 문서 자체의 불일치 정정 — B&B 서술, `SIMULATION_JOB_REQUESTED` Producer 표기, Gateway `② Auth 연동` 문구, `<title>` 의 `v54` 오타.

## 핵심 설계

### `core` 를 쪼개지 않는다

`V1__init_core.sql` 의 7테이블(`app_user`, `auth_identity`, `user_identity`, `business`, `business_member`, `store`, `audit_log`)을 통째로 auth-service 가 가져간다.

근거: 스키마 내부에 FK 가 **6개** 있다 — `fk_business_owner_user`, `fk_business_member_business`, `fk_business_member_user`, `fk_store_business`, `fk_audit_log_business`, `fk_audit_log_user`. `architecture-rules.md` §2 가 "스키마를 넘는 DB FK 를 걸지 않는다" 고 규정하므로, `core` 를 나누는 즉시 참조 무결성이 애플리케이션 코드로 내려온다.

`AUDIT_LOG` 도 `core` 에 남긴다. 기록 주체가 Financial·Simulation·Auth 세 서비스라 어디에 두어도 한 서비스는 남의 스키마에 써야 하고, FK 2개가 `core` 안에 있으므로 `core` 유지가 FK 를 보존하는 유일한 배치다. 쓰기는 Auth Internal REST 로 통일한다(구현은 별도 Spec).

`BUSINESS` 의 최소 유지 잔액(FR-AUTH-006)도 `core` 에 남긴다. 값은 Auth 가 보관하고 안전마진 계산은 Simulation 이 한다.

### Gateway 는 DB 커넥션을 갖지 않는다

NFR-011 이 검증 주체를 API Server 로 지정하므로, Gateway 는 Auth 를 매 요청 호출하지 않고 스스로 판정한다.

```
① 인증   Gateway 가 JWT 서명·만료를 로컬 검증 (공개키)        네트워크 0회
② 인가   Redis authz:{userId}:{businessId} 조회
             HIT   통과                                       네트워크 0회
             MISS  Auth Internal REST 로 채움
③ 라우팅 사용자·사업장 문맥을 붙여 도메인 서비스로 전달
```

**성립 조건 4개 — 하나라도 어기면 CLAUDE.md §6 위반이다.**

1. Gateway 는 PostgreSQL 커넥션을 갖지 않는다. 캐시 miss 는 DB 가 아니라 **Auth Internal REST** 로 채운다.
2. 캐시 **writer 는 Auth 하나** 다. Gateway 는 read-only.
3. 권한 변경·로그아웃·연결 해제 시 Auth 가 캐시를 **즉시 삭제** 한다. TTL 을 기다리지 않는다.
4. 캐시 소실 시 Auth REST 로 복구된다. Redis 는 System of Record 가 아니다 (NFR-020, BR-022).

이 구조가 §6 을 위반하지 않는 이유: §6 이 허용하는 3수단은 Internal REST · Kafka Event · **명시된 Contract** 다. Gateway 가 읽는 것은 `core` 테이블이 아니라 Auth 가 서명한 JWT claim 과 Auth 가 채운 캐시이며, 세 번째 수단에 해당한다. 데이터의 SoT 는 `core` 이고 소유자는 Auth 하나다.

### 권한 캐시 계약

| 항목 | 값 | 근거 |
|---|---|---|
| 키 | `authz:{userId}:{businessId}` | — |
| 값 | 접근 가능 여부 + 역할 | NFR-007, BR-033 |
| TTL | **300초** (`OWNERSHIP_CACHE_TTL_SECONDS`) | 요구사항 미규정. NFR-031 패턴 유추 + 사용자 결정 |
| writer | **Auth 단독** | 무효화 책임 단일화 |
| reader | Gateway (read-only) | NFR-011 |
| 즉시 무효화 트리거 | `BUSINESS_MEMBER` 변경 · 로그아웃 · 제공자 연결 해제 | FR-AUTH-003 인수 조건 |
| 소실 시 | Auth REST 로 복구 | BR-022, NFR-020 |

TTL 만 믿으면 권한 회수가 300초 지연되어 NFR-007 의 "권한 우회 테스트 차단" 을 통과하지 못한다. **즉시 삭제가 1차 수단이고 TTL 은 무효화 실패 시의 안전망이다.**

Redis 용도는 NFR-019 가 열거한 허용 목록의 "인가 결과" 에 해당한다.

### JWT RS256

Auth 가 개인키로 서명하고 Gateway 는 공개키만 갖는다. 대칭키를 두 컨테이너에 공유하면 검증 키가 곧 서명 키여서 Gateway 침해 시 토큰 위조가 가능해진다. `docker-compose.prod.yml` 의 "서비스는 자기 계정 비밀번호 하나만 받는다" 원칙과도 RS256 이 맞는다.

| 컨테이너 | 갖는 것 |
|---|---|
| `auth-service` | `JWT_PRIVATE_KEY` (서명) + `JWT_PUBLIC_KEY` (자체 검증) |
| Gateway (`edge-api`) | `JWT_PUBLIC_KEY` **만** |

Refresh Token 은 NFR-008 에 따라 암호화 저장하고 원문을 로그에 남기지 않는다.

### Flyway 이동은 파일명이 키다

`flyway_schema_history_core` 가 기록하는 것은 `script`(파일명)와 `checksum`(내용)이며 **경로가 아니다.** 따라서 파일명과 내용을 그대로 두고 디렉터리만 옮기면 `validate-on-migrate: true` 를 통과한다. **파일명을 바꾸거나 내용을 손대면 기동이 거부된다.**

EC2 에 데이터가 없으므로(사용자 확인, 2026-09-07) 볼륨을 지우고 재기동해 `03-roles.sh` 를 재실행시킨다. `/docker-entrypoint-initdb.d` 는 PGDATA 가 빈 경우에만 실행되므로, 볼륨을 남긴 채 스크립트만 고치면 `auth_app` 이 생기지 않는다.

## API 영향

없음. Gateway 의 외부 엔드포인트 경로(`/api/v1/**`)와 내부 경로(`/internal/**`)는 변경되지 않는다. `ApiPaths` 상수도 서비스명과 무관하다.

Auth Internal REST 엔드포인트(권한 조회·감사 기록)는 **이 Spec 에서 정의하지 않는다.** API 명세가 확정된 뒤 별도 Spec 에서 다룬다.

## DB 영향

| 항목 | 변경 |
|---|---|
| 스키마 | **없음.** `core`/`financial`/`simulation`/`notification` 4개 유지 |
| 테이블 | **없음.** `core` 7테이블 그대로 |
| 신규 Migration | **없음.** 기존 V1~V3 을 파일명 그대로 이동만 한다 |
| 스키마 소유자 | `core`: `edge_app` → **`auth_app`** |
| DB 계정 | `auth_app` 신설, `edge_app` **폐지** |
| Flyway 실행 주체 | `core`: `edge-api` → `auth-service`. `edge-api` 는 Flyway 를 갖지 않는다 |
| Index·제약 | 변경 없음 (`uq_business_primary_per_owner`, `uq_store_primary_per_business` 유지) |

## Event 영향

없음. Auth Service 는 Kafka Producer 도 Consumer 도 갖지 않는다. 권한 캐시 무효화는 Kafka 가 아니라 Auth 의 동기 Redis 삭제다 — 전달 지연을 허용하는 채널로는 NFR-007 을 보장할 수 없고, 소비자가 Gateway 하나뿐이라 토픽으로 만들 가치도 없다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| Redis 다운 | Gateway 가 매 요청 Auth Internal REST 로 판정한다. 지연이 늘지만 NFR-007 은 유지된다 |
| Redis·Auth 동시 다운 | 권한 판정 불가 → 요청 거부(5xx). **열어주지 않는다.** NFR-007 이 Highest 이므로 fail-closed 가 맞다 |
| 캐시 무효화 삭제 실패 | TTL 300초 내 자연 소멸. 무효화 실패를 로그로 남긴다(NFR-024 requestId 연결) |
| Gateway 기동 시 DataSource 부재 오류 | 구현 범위 1(subprojects 해체)이 선행되지 않은 것이다. Flyway·JPA 의존이 남아 있는지 확인한다 |
| Flyway checksum 불일치로 auth-service 기동 거부 | 파일명 또는 내용이 바뀐 것이다. 원복한다. **`validate-on-migrate` 를 끄지 않는다** |
| `auth_app` 계정이 없어 auth-service 인증 실패 | `03-roles.sh` 가 기존 볼륨에서 실행되지 않았다. 볼륨을 지우고 재기동 (데이터 없음) |
| `AUTH_DB_PASSWORD` 미설정 | 필수 체크로 postgres 컨테이너가 기동을 거부한다. **`.env` 갱신이 compose 변경보다 먼저 와야 한다** |
| `JWT_PUBLIC_KEY` 미설정 | Gateway 가 기동을 거부한다. 필수 체크를 넣는다 |
| 마지막 로그인 수단 해제 요청 | FR-AUTH-011 인수 조건에 따라 차단한다 (기능 구현은 별도 Spec) |

## 테스트 기준

### 정상 흐름

```bash
# 빌드 — 모듈 5개 (edge-api, auth-service, financial-service, scenario-service, notification-service)
./gradlew clean build

# 스택 초기화 재기동 (데이터 없으므로 안전)
docker compose -f docker-compose.local.yml --profile all down -v
docker compose -f docker-compose.local.yml --profile all up -d

# core 스키마 소유자가 auth_app 인지
docker exec -it apseogage-postgres psql -U postgres -c "\dn+" | grep core
docker exec -it apseogage-postgres psql -U postgres -c "\du" | grep -E "auth_app|edge_app"
# auth_app 존재, edge_app 부재

# Flyway 히스토리가 auth-service 에서 적용됐고 checksum 이 유지됐는지
docker exec -it apseogage-postgres psql -U postgres -c \
  "SELECT script, checksum, success FROM core.flyway_schema_history_core ORDER BY installed_rank;"
# V1__init_core.sql / V2__pk_identity.sql / V3__public_id.sql, success=true

# core 7테이블 전부 존재
docker exec -it apseogage-postgres psql -U postgres -c "\dt core.*"

# auth-service 기동
curl -s localhost:8084/internal/health

# Gateway 에 DB 커넥션이 없음
docker compose -f docker-compose.local.yml logs edge-api | grep -i "hikari\|flyway"
# 출력 없음이 정상

# ArchUnit 이 auth 를 실제로 검사하는지
./gradlew :auth-service:test --tests '*ArchitectureRulesTest*'
grep -rn "com.ssafy.apseogage.auth" backend/financial-service/src/test backend/scenario-service/src/test backend/notification-service/src/test backend/edge-api/src/test
# 기존 4개 모듈 전부에서 발견돼야 한다

# 폴더 골격이 git 에 올라갔는지 — 빈 디렉터리는 git 이 추적하지 않는다
git ls-files backend/auth-service/src/main/java/com/ssafy/apseogage/auth | grep -c gitkeep
#   → 8 (auth 4 + business 4)
git ls-files | grep -c gitkeep
#   → 82 (이동만 했으므로 총수가 변하지 않아야 한다)
git ls-files backend/edge-api/src/main/java/com/ssafy/apseogage/edge/auth \
             backend/edge-api/src/main/java/com/ssafy/apseogage/edge/business
#   → 출력 없음 (edge-api 에 유령 폴더가 남지 않아야 한다)
```

### 실패 흐름

```bash
# Gateway 가 core 를 직접 조회할 수 없음 (계정 폐지 확인)
docker exec -it apseogage-postgres psql -U edge_app -d apseogage -c "SELECT 1;"
# role "edge_app" does not exist

# auth-service 가 남의 스키마를 건드릴 수 없음
docker exec -it apseogage-postgres psql -U auth_app -d apseogage \
  -c "SELECT * FROM financial.outbox_event LIMIT 1;"
# permission denied for schema financial

# AUTH_DB_PASSWORD 없이 기동 시 거부
docker compose -f docker-compose.prod.yml config
# required variable AUTH_DB_PASSWORD is missing
```

### 주요 Edge Case

| # | 케이스 | 기대 |
|---|---|---|
| 1 | Flyway 파일명을 바꿔서 이동 | auth-service 기동 거부 (checksum 불일치). **이것이 정상 동작이다** |
| 2 | `subprojects` 해체 없이 auth-service 추가 | `Failed to configure a DataSource` — 구현 범위 1 의 필요성을 증명 |
| 3 | Redis 정지 후 요청 | Auth REST 경유로 정상 응답 (지연 증가) |
| 4 | Redis·auth-service 동시 정지 후 요청 | 5xx. **200 을 반환하면 실패** (fail-closed) |
| 5 | `edge_app` 으로 `core` 접근 시도 | 계정 부재로 실패 |
| 6 | 볼륨을 남긴 채 `03-roles.sh` 만 수정 후 재기동 | `auth_app` 미생성 → auth-service 인증 실패. 이 함정을 로컬 가이드에 기록 |

### 완료 판정

위 정상 흐름 명령이 전부 통과하고, 실패 흐름 3건이 전부 의도대로 거부되며, `./gradlew clean build` 가 성공한다. Edge Case 1·2·4 는 의도적으로 재현해 기대 동작을 확인한다.

**작성할 수 없는 테스트와 사유**: RS256 키 로딩 검증은 실제 키페어가 필요하나 이 Spec 은 키를 생성하지 않는다(CLAUDE.md §9). 대신 필수 환경변수 체크로 부재 시 기동 실패만 보장하고, 키 검증은 로그인 기능 Spec 에서 다룬다. EC2 실배포 검증은 SSH 접근이 없어 실행할 수 없으므로 런북 절차 갱신(후속 Spec)과 사용자 실행으로 남긴다.

## 후속 Spec

- `docs/specs/2026-09-07-deploy-topology-v53.md` — 모듈 개명, Financial/Simulation 프로파일 분리, Kafka Topic 4→6, Health 집계 확장, `deploy.sh`·`nginx`·CI·문서, OQ-002/OQ-004 `SUPERSEDED` 처리
- (미작성) Auth 로그인·토큰 발급·계정 연결 기능 구현 — API 명세 확정 후
- (미작성) Gateway Ownership Interceptor 와 캐시 읽기 구현
