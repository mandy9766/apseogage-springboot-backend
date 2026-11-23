# PostgreSQL 초기화 스크립트

`/docker-entrypoint-initdb.d/` 에 마운트되어 **최초 기동 시 1회만** 실행된다.
이미 데이터 볼륨이 있으면 실행되지 않는다.

## 실행 순서

| 파일 | 내용 | Phase |
|---|---|---|
| `01-timezone.sql` | DB 기본 타임존 `Asia/Seoul` | 2 |
| `02-schema.sql` | 논리 스키마 4종 (`core`/`financial`/`simulation`/`notification`) | **3** |
| `03-roles.sql` | 서비스별 계정 4종과 권한 | **3** |

스키마·계정은 Phase 3 에서 추가한다.
Flyway 는 계정을 만들지 못하므로 이 스크립트가 먼저 만들어야 한다.

## 다시 실행하려면

```bash
docker compose -f docker-compose.local.yml down -v   # 볼륨까지 삭제
docker compose -f docker-compose.local.yml up -d
```

`-v` 없이 `down` 하면 볼륨이 남아 초기화 스크립트가 실행되지 않는다.
