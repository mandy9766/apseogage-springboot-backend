# Flyway 사용 가이드

> **DB 구조를 바꾸는 작업은 시작 전에 팀에 공유해주세요.**
> 스키마를 소유한 서비스가 4개라 마이그레이션 폴더도 4개입니다. 남의 서비스 폴더에 파일을 넣으면 안 됩니다.

---

## Flyway 란?

데이터베이스 **구조 변경 이력**을 관리하는 도구입니다.

개발하다 보면 테이블을 만들거나 컬럼을 추가하는 일이 계속 생깁니다. 이때 각자 DBeaver 에서 SQL 을 직접 실행하면
팀원마다 DB 구조가 달라집니다.

예를 들어 A 가 `business` 테이블에 컬럼을 추가했는데 B 는 그 SQL 을 실행하지 않았다면,
같은 코드를 받아도 **B 의 환경에서만 오류가 납니다.** 그리고 원인을 찾기가 매우 어렵습니다.

Flyway 를 쓰면 DB 변경 SQL 도 소스 코드와 함께 Git 으로 관리됩니다.
최신 코드를 받고 백엔드를 실행하면 **아직 적용하지 않은 SQL 을 Flyway 가 순서대로 자동 실행**합니다.

```
Entity 변경
   ↓
Migration SQL 작성
   ↓
Git 에 함께 커밋
   ↓
팀원이 최신 코드 Pull
   ↓
백엔드 실행
   ↓
Flyway 가 새 SQL 자동 적용
```

앞서가게는 JPA 가 임의로 테이블을 만들지 못하게 막고, DB 구조는 Flyway 로만 관리합니다.

```yaml
spring:
  jpa:
    hibernate:
      ddl-auto: none
```

`ddl-auto: none` 이라 **Entity 를 고쳐도 DB 는 절대 바뀌지 않습니다.**
DB 구조가 바뀌는 작업에서는 Entity 와 Migration SQL 을 **둘 다** 써야 합니다.

---

## ⚠️ 앞서가게가 다른 점 — 폴더가 4개다

전 프로젝트와 가장 크게 다른 부분입니다. **꼭 읽어주세요.**

**스키마를 소유한 서비스가 4개**고, 각 서비스는 자기 DB 스키마만 소유합니다.
`gateway-api`(Gateway)는 DB 커넥션이 없어 마이그레이션 폴더도 없습니다.
그래서 마이그레이션 폴더도 서비스마다 따로 있습니다.

| 서비스 | 마이그레이션 폴더 | 소유 스키마 | 히스토리 테이블 |
|---|---|---|---|
| auth-service | `backend/auth-service/src/main/resources/db/migration/` | `core` | `core.flyway_schema_history_core` |
| financial-service | `backend/financial-service/src/main/resources/db/migration/` | `financial` | `financial.flyway_schema_history_financial` |
| simulation-service | `backend/simulation-service/src/main/resources/db/migration/` | `simulation` | `simulation.flyway_schema_history_simulation` |
| notification-service | `backend/notification-service/src/main/resources/db/migration/` | `notification` | `notification.flyway_schema_history_notification` |

### 배포 단위 2개가 같은 폴더를 공유하는 경우 (v53)

`financial-service` 와 `simulation-service` 는 **같은 모듈이 프로파일 2개로 두 컨테이너**가 됩니다.
마이그레이션 폴더는 하나지만 **적용하는 쪽은 한쪽뿐**입니다.

| 컨테이너 | 프로파일 | Flyway | 이유 |
|---|---|---|---|
| financial-service | `api` | **ON** | 여기가 적용한다 |
| financial-batch | `batch` | OFF | 양쪽에서 돌면 같은 마이그레이션을 동시에 잡는다 |
| simulation-service (Server A) | `api,worker` | **ON** | 여기가 적용한다 |
| simulation-b (Server B) | `worker` | OFF | 같은 이유. `SPRING_FLYWAY_ENABLED=false` 로 못박았다 |

**마이그레이션을 추가할 때 달라지는 것은 없습니다.** 폴더도, 파일명 규칙도 그대로입니다.
다만 확인할 때는 **Flyway 가 켜진 쪽 로그**를 봅니다 — `financial-batch` 로그에는
`Successfully applied` 가 영원히 안 나옵니다. 그게 정상입니다.

로컬(`SPRING_PROFILES_ACTIVE=local`)에서 IDE 로 띄우면 프로파일이 `api` 쪽이므로
평소처럼 Flyway 가 돕니다.

### 여기서 따라오는 규칙 3가지

**1. 자기 서비스 폴더에만 넣습니다.**

`financial` 테이블을 바꾸고 싶으면 `financial-service` 폴더에 씁니다.
`auth-service` 폴더에 `financial` 스키마 SQL 을 넣으면 **`auth_app` 계정에 권한이 없어서 실패**합니다.

> `gateway-api`(Gateway)는 **Flyway 를 갖지 않습니다.** 스키마를 소유하지 않으므로
> `db/migration/` 폴더 자체가 없습니다. 여기에 마이그레이션을 넣으려 하지 마세요.

```
ERROR: permission denied for schema financial
```

이건 실수가 아니라 **의도한 동작**입니다. DB 레벨에서 막아뒀습니다.

**2. 버전 번호는 서비스별로 따로입니다.**

`financial-service` 의 `V2` 와 `notification-service` 의 `V2` 는 **충돌하지 않습니다.**
히스토리 테이블이 스키마마다 따로 있기 때문입니다.

버전 충돌은 **같은 서비스 안에서만** 신경 쓰면 됩니다.

**3. 다른 서비스 테이블을 참조하는 FK 를 만들지 않습니다.**

`simulation.scenario` 에서 `core.business` 로 FK 를 걸 수 없습니다.
`business_id` 는 **값만 복사**해서 들고 갑니다. 데이터가 필요하면 Internal REST 나 Kafka Event 를 씁니다.

> 이게 답답해 보일 수 있지만, 서비스를 나눈 이유가 이겁니다.
> FK 로 묶으면 배포도 같이 묶이고 스키마도 같이 묶입니다.

---

## 현재 상태

> **2026-09-09: 서비스별 V1 하나로 재생성했습니다.**
> 기존 V1~V4 는 ERD 보다 테이블 19개가 뒤처져 있었습니다 (46개 vs 64개).
> `docs/ERD.sql` 을 스키마별로 분할해 baseline 을 다시 만들었습니다.
>
> **checksum 이 바뀌었으므로 기존 DB 는 기동을 거부합니다.** 아래 "재생성 이후 해야 할 일"을 보세요.

```
auth-service/db/migration/
  V1__init_core.sql                   16 KB

financial-service/db/migration/
  V1__init_financial.sql              72 KB   ← 제일 큼
                                              (테이블 28 · 제약 74 · 인덱스 39)
simulation-service/db/migration/
  V1__init_simulation.sql             68 KB
                                              (테이블 21 · 제약 69 · 인덱스 38)
notification-service/db/migration/
  V1__init_notification.sql           12 KB
```

`core` 가 `gateway-api` 가 아니라 `auth-service` 로 옮겨진 것은 v53 결정입니다 (`NFR-011`).

| 스키마 | 현재 버전 | 테이블 수 | 소유 서비스 |
|---|---|---|---|
| `core` | V1 | 10 | auth-service |
| `financial` | V1 | 28 | financial-service |
| `simulation` | V2 | 21 | simulation-service |
| `notification` | V1 | 5 | notification-service |
| **합계** | | **64** | |

413에서 네 서비스의 V1을 재생성했다. 이후 정정은 새 버전으로 쌓는다. 224에서는 Simulation에 `V2__add_v6_storage_mapping.sql`을 추가했다. 회차 길이·효과 기준 시점·운영 정책 컬럼과 JSON 저장 계약을 보완하며, V1 체크섬과 기존 데이터는 보존한다. [V2 Spec](../specs/2026-09-09-simulation-storage-mapping.md)을 참고한다.

### 413 이전 V1을 사용하던 환경만 확인

기존 DB 가 있으면 **`flyway_schema_history_*` 에 옛 V1 의 checksum 이 남아 있어 기동이 거부됩니다.**
이 경우는 **413의 과거 baseline 교체**로 생긴 문제이며 이번 V2 추가와 다르다. 먼저 저장할 데이터·사용 중인 V1 체크섬을 확인하고 담당자와 이행 방법을 정한다. 아래 초기화는 데이터를 버려도 되는 본인 로컬 환경에서 명시적으로 동의한 경우에만 사용한다.

```bash
docker compose -f docker-compose.local.yml down -v
docker compose -f docker-compose.local.yml up -d
```

`-v`는 PostgreSQL·Kafka·MinIO 볼륨의 데이터를 삭제한다. 개발 데이터도 임의 삭제하지 않는다. **413의 새 V1을 이미 적용한 환경은 초기화 없이 V2만 적용한다. 이번 작업은 실제 개발/공용 DB를 초기화하지 않았다.**

### V1 에 들어 있는 것

ERD(`docs/ERD.sql`, 64개 테이블)를 4개 스키마로 배분한 결과입니다.
**손으로 쓰지 않고 자동 분할했습니다** — 문장 개수를 원본과 대조해 하나도 잃지 않은 것을 확인했습니다
(테이블 64 · 제약 169 · 인덱스 91 · 주석 613 · FK 76).

- 컬럼은 전부 `TIMESTAMPTZ` (`TIMESTAMP` 는 타임존을 버립니다)
- 금액 컬럼은 전부 `BIGINT` (원 단위 정수. `FLOAT`/`DOUBLE` 금지)
- FK 는 **같은 스키마 안에서만**
- 멱등성 UNIQUE 제약 (같은 거래·파일·Job 이 두 번 들어가지 않게)
- 부분 UNIQUE 인덱스 (`대표 사업장은 하나`, `대표 매장은 하나`)

팀원이 프로젝트를 처음 받아 백엔드를 실행하면 Flyway 가 자동으로 적용합니다.
**ERD SQL 을 DBeaver 에서 직접 실행할 필요 없습니다.**

---

## 언제 실행되나

Flyway 를 따로 실행하는 게 아니라 **Spring Boot 를 실행할 때 같이 돕니다.**

```
Spring Boot 실행
   ↓
PostgreSQL 연결
   ↓
Flyway 가 자기 서비스 db/migration 폴더 확인
   ↓
아직 적용 안 된 것만 버전 순서대로 실행
   ↓
히스토리 테이블에 기록
   ↓
Spring Boot 실행 완료
```

정상 적용되면 로그에 이렇게 나옵니다.

```
Migrating schema "simulation" to version "1 - init simulation"
Migrating schema "simulation" to version "2 - add v6 storage mapping"
Successfully applied 2 migrations to schema "simulation"
```

이미 적용된 상태면 이렇게 나옵니다.

```
Schema "core" is up to date. No migration necessary.
```

> **서비스마다 따로 돕니다.** `financial-service` 를 안 띄우면 `financial` 스키마는 마이그레이션되지 않습니다.
> 내 담당 서비스만 띄워도 됩니다.

---

## 파일 이름 규칙

```
V버전__설명.sql
```

- 앞은 **대문자 `V`**
- 버전과 설명 사이에 **언더바 2개**
- 설명은 소문자 + 언더바

**올바른 예**

```
V4__add_store_business_hours.sql
V5__create_alert_template.sql
V6__add_cash_flow_event_store_index.sql
```

**잘못된 예**

```
V4_add_store_business_hours.sql     언더바 1개
V4___add_store_business_hours.sql   언더바 3개
v4__add_store_business_hours.sql    소문자 v
add_store_business_hours.sql        버전 없음
```

파일명만 보고 무엇이 바뀌는지 알 수 있게 씁니다.

```
V4__change_db.sql                        ❌ 뭘 바꾸는지 모름
V4__add_store_business_hours_column.sql  ✅
```

---

## 새 테이블 만들기

**1) 어느 서비스인지 먼저 정합니다.** `docs/schema-ownership.md` 를 보면 테이블이 어느 스키마 소유인지 나옵니다.

**2) 그 서비스 폴더의 마지막 버전을 확인합니다.**

```bash
ls backend/financial-service/src/main/resources/db/migration/
```

**3) 다음 번호로 파일을 만듭니다.**

```
backend/financial-service/src/main/resources/db/migration/V3__create_payout_schedule.sql
```

**4) SQL 을 씁니다.**

```sql
CREATE TABLE financial.payout_schedule (
    payout_schedule_id  BIGINT       NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    business_id         BIGINT       NOT NULL,
    store_id            BIGINT       NULL,
    expected_amount     BIGINT       NOT NULL,
    scheduled_on        DATE         NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_payout_schedule PRIMARY KEY (payout_schedule_id),
    CONSTRAINT ck_payout_schedule_status
        CHECK (status IN ('EXPECTED', 'OBSERVED', 'CANCELLED'))
);

COMMENT ON TABLE financial.payout_schedule IS '정산 예정 (FR-REC-003)';
```

### 우리 프로젝트 SQL 작성 규칙

| 규칙 | 이유 |
|---|---|
| **스키마명을 붙인다** (`financial.payout_schedule`) | 안 붙이면 `search_path` 에 따라 엉뚱한 곳에 만들어질 수 있다 |
| PK 는 `BIGINT ... GENERATED BY DEFAULT AS IDENTITY` | `BIGSERIAL` 대신. ERD 전체를 이 방식으로 통일했다 |
| 금액은 **`BIGINT`** | 원 단위 정수 (FR-NORM-003). `FLOAT`/`DOUBLE`/`NUMERIC` 금지 |
| 시각은 **`TIMESTAMPTZ`** | `TIMESTAMP` 는 타임존을 버려서 KST 가 보장되지 않는다 |
| `business_id` · `store_id` 를 넣는다 | `business_id` 는 권한 경계, `store_id` 는 분석 단위 (기획서 §77) |
| FK 는 **같은 스키마 안에서만** | 스키마를 넘는 참조는 값 복사 |
| 상태값은 `CHECK` 제약으로 고정 | 오타가 데이터로 들어가는 것을 DB 가 막는다 |

**5) Entity 와 Repository 를 같은 브랜치에서 함께 씁니다.**

기존 Entity가 영향을 받으면 함께 수정한다. 아직 해당 CRUD/Entity가 없는 선행 저장 계약 작업은 예외로, Migration·SQL 저장/조회 테스트·매핑 문서를 먼저 추가하고 미구현 유스케이스를 명시한다. 224의 V2가 이에 해당한다.

---

## 기존 테이블에 컬럼 추가

`store` 테이블에 영업시간을 추가한다고 하면 — `store` 는 `core` 소유이므로 **`auth-service`** 폴더입니다.

```
backend/auth-service/src/main/resources/db/migration/V3__add_store_business_hours.sql
```

```sql
ALTER TABLE core.store
    ADD COLUMN opening_time TIME NULL,
    ADD COLUMN closing_time TIME NULL;

COMMENT ON COLUMN core.store.opening_time IS '영업 시작 시각';
```

Entity 에도 같은 컬럼을 반영합니다.

```java
@Column(name = "opening_time")
private LocalTime openingTime;
```

---

## 인덱스 추가

```
V4__add_cash_flow_event_store_index.sql
```

```sql
CREATE INDEX ix_cash_flow_event_store_date
    ON financial.cash_flow_event (store_id, occurred_on);
```

이름 규칙은 아래와 같습니다. (ERD 가 `ix_` 를 쓰고 있어서 맞춥니다)

```
ix_테이블명_컬럼들
uq_테이블명_컬럼들     UNIQUE 인 경우
```

인덱스는 조회를 빠르게 하지만 **INSERT/UPDATE 비용이 늘어납니다.**
실제 조회 조건을 확인한 뒤 넣습니다.

### "대표는 하나" 같은 규칙은 부분 인덱스로

```sql
CREATE UNIQUE INDEX uq_store_primary_per_business
    ON core.store (business_id)
    WHERE is_primary;
```

`UNIQUE (business_id, is_primary)` 로는 안 됩니다.
`is_primary = false` 인 행까지 하나로 묶어버려서 **비대표 매장을 2개 이상 못 만들게** 됩니다.

---

## ⚠️ 적용된 파일을 수정하면 안 되는 이유

Flyway 는 실행한 파일의 **체크섬**을 저장합니다. 실행 당시와 지금 파일이 같은지 확인하기 위해서입니다.

수정하면 백엔드 실행 시 이렇게 막힙니다.

```
Migration checksum mismatch for migration version 1
```

실제로 확인해봤습니다. V1 에 **주석 한 줄만 추가해도** 기동에 실패하고, 원복하면 정상으로 돌아옵니다.

### 413 이후 — 기존 V1은 고정하고 새 버전으로 정정

2026-09-09 합의에 따라 운영 배포 전이라도 공유된 V1을 다시 생성·수정하지 않는다. 기존 DB의 데이터·체크섬을 보존하고 변경분을 V2 이후 Migration에 추가한다. 새로운 baseline 재생성은 별도 팀 합의·데이터 이행 계획 없이는 수행하지 않는다.

```
V2__add_store_business_hour.sql        ← 오타로 컬럼명을 잘못 만듦
V3__rename_store_business_hour.sql     ← 여기서 고친다
```

```sql
ALTER TABLE core.store
    RENAME COLUMN business_hour TO business_hours;
```

**이미 적용된 파일의 이름을 바꾸거나 삭제하는 것도 같은 이유로 금지입니다.**

---

## ERD 가 바뀌면 — 검토 DDL과 새 Migration을 함께 수정

1. 고정 아키텍처와 소유 스키마를 확인한다.
2. 검토용 `docs/ERD.sql`에는 최종 구조를 반영한다.
3. 해당 서비스의 다음 버전 SQL에는 기존 구조 대비 변경분만 작성한다.
4. 빈 DB 전체 적용과 기존 V1 데이터가 있는 DB의 추가 적용을 모두 검증한다.

`infra/erd/convert_erd.py`는 기존 ERD 변환 도구이며 이 안내는 도구의 출력/동작을 변경하지 않는다. 도구 실행으로 공유된 V1 또는 최신 검토 DDL을 덮어쓰지 않도록 격리된 출력에서 먼저 확인한다. 413의 일회성 baseline 재생성을 일반 작업 순서로 반복하지 않는다.

---

## 여러 명이 동시에 작업할 때

**같은 서비스** 안에서 두 명이 각각 `V3` 을 만들면 충돌합니다.

```
financial-service/db/migration/V3__create_payout_schedule.sql
financial-service/db/migration/V3__add_transaction_index.sql   ← 충돌
```

Flyway 실행이 실패합니다.

```
Found more than one migration with version 3
```

### 만들기 전에 확인

```bash
git switch Develop
git pull origin Develop
ls backend/financial-service/src/main/resources/db/migration/
```

### 팀 채팅에서 번호 예약

**다른 서비스면 겹쳐도 됩니다.** 같은 서비스만 조율하면 됩니다.

```
financial-service V3  — 정산 예정 테이블 (담당: OO)
financial-service V4  — 거래 인덱스 (담당: XX)
auth-service       V3  — 매장 영업시간 (담당: △△)
```

MR 올리기 전에 최신 `Develop` 을 다시 받아 번호가 겹치지 않는지 확인합니다.
겹쳤다면 번호를 바꾸고 **빈 DB 에서 처음부터 다시 돌려서** 확인합니다.

---

## 적용 이력 확인

Flyway 가 스키마마다 히스토리 테이블을 만듭니다.

```sql
SELECT installed_rank, version, description, script, installed_on, success
FROM core.flyway_schema_history_core
ORDER BY installed_rank;
```

**4개 스키마를 한 번에 보려면**

```sql
SELECT 'core' AS schema, version, description, success
  FROM core.flyway_schema_history_core WHERE type = 'SQL'
UNION ALL
SELECT 'financial', version, description, success
  FROM financial.flyway_schema_history_financial WHERE type = 'SQL'
UNION ALL
SELECT 'simulation', version, description, success
  FROM simulation.flyway_schema_history_simulation WHERE type = 'SQL'
UNION ALL
SELECT 'notification', version, description, success
  FROM notification.flyway_schema_history_notification WHERE type = 'SQL'
ORDER BY 1, 2;
```

현재 정상 상태는 아래와 같습니다.

```
    schema    | version |       description        | success
--------------+---------+--------------------------+---------
 core         | 1       | init core                | t
 financial    | 1       | init financial           | t
 notification | 1       | init notification        | t
 simulation   | 1       | init simulation          | t
 simulation   | 2       | add v6 storage mapping   | t
```

`success` 가 전부 `t` 여야 합니다.

**터미널에서 바로 보려면**

```bash
docker exec -i apseogage-postgres psql -U apseogage -d apseogage -c "SELECT version, description, success FROM core.flyway_schema_history_core;"
```

---

## DBeaver 에서 직접 구조를 바꾸면 안 되는 이유

`ALTER TABLE` 을 직접 실행하면 **본인 DB 만** 바뀝니다. Git 에 안 남으니 다른 사람은 같은 구조를 만들 수 없습니다.

```
내 DB          컬럼 있음
팀원 DB        컬럼 없음
개발 서버 DB    컬럼 없음
```

조회하거나 테스트 데이터를 넣는 건 괜찮습니다. **구조를 바꾸는 SQL** 만 Migration 으로 관리합니다.

| 변경 | Migration 필요 |
|---|---|
| 테이블 생성·삭제 | 필요 |
| 컬럼 추가·삭제·타입 변경 | 필요 |
| 제약조건 추가·변경 | 필요 |
| 인덱스 추가·삭제 | 필요 |
| View 생성·변경 | 필요 |
| 개인 테스트 데이터 | 불필요 |

팀 공통으로 꼭 필요한 기준 데이터가 있다면 개인이 넣지 말고 팀 합의 후 Migration 으로 관리합니다.

---

## 데이터가 사라질 수 있는 변경

컬럼 삭제, 타입 변경, 테이블 삭제는 **되돌릴 수 없습니다.** 바로 머지하지 말고 팀에 먼저 공유해주세요.

```sql
ALTER TABLE core.store DROP COLUMN address;
DROP TABLE financial.payout_schedule;
```

운영이나 공용 DB 에 데이터가 있는 시점에는 이전·백업까지 함께 고려해야 합니다.
가능하면 **새 컬럼 추가 → 데이터 옮기기 → 기존 컬럼 제거** 순서로 나눠서 진행합니다.

> **금융 데이터입니다.** 잔액·거래·정산 관련 컬럼은 특히 조심해주세요.

---

## 로컬 DB 완전 초기화

Migration 을 처음부터 다시 검증하거나 꼬였을 때 씁니다.

```bash
docker compose -f docker-compose.local.yml down -v
docker compose -f docker-compose.local.yml up -d
```

`healthy` 확인 후 **Kafka 토픽도 다시 만들어야 합니다.**

```bash
docker exec -i apseogage-kafka bash < infra/kafka/create-topics.sh
```

Windows PowerShell:

```powershell
docker cp infra\kafka\create-topics.sh apseogage-kafka:/tmp/create-topics.sh
docker exec apseogage-kafka bash /tmp/create-topics.sh
```

그 다음 백엔드를 실행하면 Flyway 가 V1 부터 다시 적용합니다.

**평소 종료는 `-v` 없이 합니다.**

```bash
docker compose -f docker-compose.local.yml down
```

`-v` 를 붙이면 PostgreSQL 데이터·Kafka 토픽·MinIO 버킷이 **전부 사라집니다.**

---

## 오류가 났을 때

로그에서 **가장 먼저 나온 SQL 오류**를 확인합니다.
Migration 실패 뒤에는 Bean 생성 실패·서버 실행 실패가 줄줄이 따라옵니다.
**마지막 오류만 보지 말고 Flyway 가 출력한 최초 원인**을 찾아야 합니다.

| 확인 항목 | 내용 |
|---|---|
| 폴더 | **자기 서비스** 폴더에 넣었는지 |
| 스키마 | SQL 에 스키마명(`financial.`)을 붙였는지 |
| 파일명 | `V버전__설명.sql` 형식인지 |
| 언더바 | 2개인지 |
| 버전 | 같은 서비스 안에서 겹치지 않는지 |
| SQL | PostgreSQL 문법인지 |
| 순서 | 참조하는 테이블이 이전 버전에 있는지 |
| 체크섬 | 적용된 파일을 고쳤는지 |

**히스토리 테이블 행을 임의로 지우거나 `flyway repair` 를 바로 실행하지 마세요.**
공유된 이력을 손대면 팀원 간 DB 상태가 더 벌어집니다. 원인을 확인한 뒤 작성자와 함께 해결합니다.

### 자주 나오는 오류

**`Migration checksum mismatch`**

적용된 파일을 나중에 고쳤을 때 납니다.

- 공유된 파일이면 → 원래대로 되돌리고 새 버전을 만든다
- 내 로컬에서만 시험한 파일이면 → `down -v` 후 다시 적용

**`Found more than one migration with version N`**

같은 서비스에 같은 번호가 2개 있습니다. 최신 `Develop` 확인 후 하나를 다음 번호로 바꿉니다.

**`permission denied for schema xxx`** ⚠️ 우리 프로젝트에서만 나옴

**남의 서비스 폴더에 SQL 을 넣었을 수 있습니다.** 예를 들어 `auth-service` 폴더에 `financial` 스키마 SQL 을 넣으면
해당 계정에 권한이 없어서 막힙니다. 올바른 서비스 폴더로 옮기세요.

**`relation already exists`**

이미 있는 테이블·인덱스를 또 만들려 할 때 납니다.
DBeaver 에서 직접 만들었거나 다른 Migration 이 이미 만들었는지 확인합니다.
직접 만든 거라면 `down -v` 로 초기화하고 Migration 만으로 다시 만드는 게 깔끔합니다.

**`column does not exist`**

컬럼이 없거나 적용 순서가 틀렸습니다. 이전 버전에서 실제로 만들어졌는지 확인합니다.

**`null value in column "xxx_id" violates not-null constraint`**

PK 에 `GENERATED BY DEFAULT AS IDENTITY` 를 안 붙였습니다. 새 테이블에는 꼭 넣어주세요.

---

## MR 에 쓸 내용

Migration 이 포함된 MR 에는 아래를 적어주세요.

```
DB 변경 내용
  financial-service V3__create_payout_schedule.sql 추가
  financial 스키마에 payout_schedule 테이블을 만들었다.
  정산 예정 금액을 EXPECTED 상태로 관리하기 위한 변경이다 (FR-REC-003).

Entity 변경
  PayoutSchedule, PayoutScheduleRepository 추가

검증 내용
  격리된 PostgreSQL Testcontainer의 빈 DB에서 V1~V3 순차 적용 확인
  기존 DB에서 V3 만 추가 적용되는 것을 확인
  flyway_schema_history_financial 의 success 가 true
  ./gradlew test 통과
```

### MR 전 체크리스트

| 항목 | 기준 |
|---|---|
| 폴더 | **자기 서비스** 폴더에 넣었다 |
| 스키마 | SQL 에 스키마명을 붙였다 |
| 최신 브랜치 | 최신 `Develop` 을 반영했다 |
| 버전 | 같은 서비스 안에서 겹치지 않는다 |
| 파일명 | `V버전__설명.sql` 형식이다 |
| 기존 파일 | 이전 Migration 을 수정하지 않았다 |
| 타입 | 금액은 `BIGINT`, 시각은 `TIMESTAMPTZ` |
| PK | `GENERATED BY DEFAULT AS IDENTITY` |
| FK | 같은 스키마 안에서만 걸었다 |
| Entity | DB 변경과 Java 코드가 일치한다 |
| 빈 DB | 격리된 Testcontainer에서 V1 부터 끝까지 적용된다. 개발 볼륨 삭제 불필요 |
| 기존 DB | 새 Migration 만 정상 적용된다 |
| 이력 | `success = true` |
| 테스트 | `./gradlew test` 통과 |
| 데이터 손실 | 위험한 변경은 팀에 공유했다 |

---

## 앞서가게 Flyway 원칙

1. **자기 서비스 폴더에만** Migration 을 넣는다. 남의 스키마는 권한이 없다
2. SQL 에 **스키마명을 붙인다** (`financial.payout_schedule`)
3. 버전 번호는 **같은 서비스 안에서만** 겹치지 않게 한다
4. FK 는 **같은 스키마 안에서만** 건다. 스키마를 넘으면 값 복사
5. 금액은 `BIGINT`, 시각은 `TIMESTAMPTZ`, PK 는 `IDENTITY`
6. Migration 을 만들기 전에 최신 `Develop` 을 받는다
7. 같은 서비스를 동시에 건드릴 때는 팀 채팅에서 번호를 먼저 공유한다
8. Entity 변경과 Migration SQL 을 **같은 브랜치**에서 함께 관리한다
9. DBeaver 에서 테이블 구조를 직접 수정하지 않는다
10. **공유된 V1은 수정하지 않는다.** 변경은 새 버전으로만 정정한다
11. 오류가 나도 히스토리 테이블을 임의로 수정하지 않는다
12. 컬럼·테이블 삭제는 팀에 먼저 공유한다
13. ERD 검토 DDL과 새 Migration의 최종 구조를 맞춘다. 변환기로 공유된 V1을 덮어쓰지 않는다

**최종적으로 Git 에 있는 Migration 파일만으로 빈 데이터베이스를 똑같이 만들 수 있어야 합니다.**

---

## 참고

| 문서 | 내용 |
|---|---|
| `docs/schema-ownership.md` | 테이블이 어느 스키마 소유인지 |
| 각 기능 폴더 `README.md` | 그 기능의 담당 테이블 |
| `README.md` | 실행 방법 |
| `infra/erd/convert_erd.py` | ERD → DDL 변환기 |
| 로컬 개발 환경 실행 가이드 | Docker·환경변수 세팅 |
