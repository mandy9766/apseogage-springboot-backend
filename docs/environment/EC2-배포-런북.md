# EC2 배포 런북 (Phase 5~6)

> 대상 서버: `j15a308.p.ssafy.io` (43.201.146.153, ap-northeast-2)
> 접속 키: `privateDocs/J15A308T.pem` — **저장소에 커밋하지 않는다** (`.gitignore` 25·36행)
>
> 이 문서는 SSAFY 공용 가이드가 아니라 **앞서가게 전용 절차서**다.
> 컨테이너 12개(+ 확장 시 13개)·`.env` 값·스키마 초기화까지 이 프로젝트 기준으로 채워져 있다.

## 이 문서가 만드는 상태

```
j15a308.p.ssafy.io
└─ EC2 (Ubuntu)
   ├─ [앱] docker compose -f docker-compose.prod.yml   ← 10 컨테이너
   │   nginx(80/443) · edge · auth · financial · scenario · notification
   │   · ai · postgres · redis · kafka
   └─ [배포] jenkins 컨테이너 (127.0.0.1:8080, 외부 비노출)
```

---

# 0. 사전 확인

## 0-1. pem 권한 (Windows)

`ssh` 가 `UNPROTECTED PRIVATE KEY FILE` 로 거부하면 상속 권한을 끊는다.

```powershell
icacls "privateDocs\J15A308T.pem" /inheritance:r
icacls "privateDocs\J15A308T.pem" /grant:r "$env:USERNAME:(R)"
```

## 0-2. 접속

```bash
ssh -i privateDocs/J15A308T.pem ubuntu@j15a308.p.ssafy.io
```

> **터미널을 2~3개 열어둔다.** 방화벽을 잘못 건드려 SSH 가 끊기면 복구 수단이 없다.
> (SSAFY ufw 가이드 1번이 같은 이야기를 한다)

## 0-3. Security Group — 여기서 정한 것이 실제 통제다

AWS 콘솔 → EC2 → 해당 인스턴스 → Security → Inbound rules

| 포트 | Source | 이유 |
|---|---|---|
| 22 | **팀원 IP만** | SSH. 전체 개방하면 무차별 대입 대상이 된다 |
| 80 | 0.0.0.0/0 | HTTPS 리다이렉트 + Let's Encrypt 갱신 |
| 443 | 0.0.0.0/0 | 서비스 |
| 8080 | **열지 않는다** | Jenkins 는 SSH 터널로만 접근 (7장) |
| 5432 / 6379 / 9092 | **열지 않는다** | prod compose 가 호스트 포트를 매핑하지 않는다 (NFR-009/010) |

### ⚠ ufw 로는 컨테이너 포트를 통제할 수 없다

SSAFY 가이드는 `sudo ufw allow 8080` 을 안내하지만, **Docker 는 ufw 를 우회한다.**

```
ufw 규칙      → iptables INPUT 체인 (서버 자신에게 온 패킷)
Docker 포트   → PREROUTING 에서 DNAT → FORWARD 체인 (INPUT 을 안 거친다)
                + Docker 가 FORWARD 에 자기 ACCEPT 규칙을 ufw 보다 앞에 넣는다
```

결과:

- `ufw allow 80` — **안 해도 이미 열려 있다**
- `ufw deny 8080` — **막히지 않는다.** 막았다고 믿는 것이 가장 위험하다

직접 확인:

```bash
sudo ufw status                              # 8080 이 없어도
sudo iptables -L DOCKER -n --line-numbers    # 여기에 ACCEPT 가 보인다
```

**컨테이너 포트 통제는 전부 Security Group 에서 한다.** ufw 는 SSH(22) 보호 용도로만 믿는다.

---

# 1. Docker 설치

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl gnupg git

sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg

echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo $VERSION_CODENAME) stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null

sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io \
                        docker-buildx-plugin docker-compose-plugin

# sudo 없이 쓰기 위해 그룹에 추가 — 반영하려면 재로그인해야 한다
sudo usermod -aG docker $USER
```

재로그인 후 검증:

```bash
docker --version
docker compose version   # v2. "docker-compose" (하이픈) 가 아니다
docker run --rm hello-world
```

## 1-1. 메모리 확인 — 여기서 걸리면 뒤가 전부 무의미하다

```bash
free -h
```

`docker-compose.prod.yml` 의 `mem_limit` 합계는 상시 **약 5.8GB / 12 컨테이너** 다.

```
nginx 128m + gateway 512m + auth 512m + financial 512m + financial-batch 512m
+ simulation 512m + notification 512m + ai 384m
+ postgres 768m + redis 192m + kafka 896m + minio 384m = 5,824m
```

`--profile scale` 로 Simulation Server B(512m)를 켜면 **약 6.3GB / 13 컨테이너** 가 된다.

```
5,824m + simulation-b 512m = 6,336m
```

- **8GB 미만이면 컨테이너가 `exit 137`(OOM Killer)로 죽는다.** t3.medium(4GB)에서는 기동조차 안 된다
- 8GB 라면 앱 5.8GB + OS 약 0.5GB → 여유 **1.7GB**. Jenkins(약 1GB)를 얹으면 0.7GB 만 남는다.
  거기서 `build-images.sh` 가 **JDK 빌드 컨테이너를 7회** 돌리므로 8GB 에서는 배포 중 OOM 이 사실상 확정이다
- **16GB 를 쓴다.** 상시 5.8GB + Jenkins 1GB + OS 0.5GB → 여유 약 8.6GB.
  Server B 를 켜도 8.1GB 가 남는다

스왑이 없으면 최소한의 완충을 만들어 둔다.

```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile
sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
free -h
```

---

# 2. 소스 배치

`docker-compose.prod.yml` 이 `./infra/nginx/`, `./infra/postgres/init` 을 상대경로로 마운트한다.
저장소가 서버에 있어야 한다.

```bash
cd /home/ubuntu
git clone <GitLab 저장소 URL> apseogage
cd apseogage
git checkout Develop
```

---

# 3. `.env` 작성

**`.env` 는 커밋하지 않는다.** `.env.example` 을 복사해 서버에서 직접 채운다.

```bash
cp .env.example .env
chmod 600 .env
```

## 3-1. 반드시 채워야 하는 값

| 키 | 값 | 비고 |
|---|---|---|
| `POSTGRES_DB` | `apseogage` | |
| `POSTGRES_USER` | `apseogage` | |
| `POSTGRES_PASSWORD` | 생성 | 관리자 계정 |
| `AUTH_DB_PASSWORD` | 생성 | `03-roles.sh` 가 `auth_app` 계정을 만들 때 쓴다. **`EDGE_DB_PASSWORD` 는 폐지됐다** — Gateway 는 DB 커넥션이 없다 |
| `FINANCIAL_DB_PASSWORD` | 생성 | |
| `SIMULATION_DB_PASSWORD` | 생성 | |
| `NOTIFICATION_DB_PASSWORD` | 생성 | |
| `REDIS_PASSWORD` | 생성 | |
| `KAFKA_CLUSTER_ID` | 아래 명령으로 생성 | **한 번 정하면 바꾸지 않는다** |
| `JWT_PRIVATE_KEY_BASE64` / `JWT_PUBLIC_KEY_BASE64` | 아래 명령으로 생성 | **RS256 비대칭키.** `JWT_SECRET`(대칭키)은 폐지. 개인키는 auth-service 만, Gateway 는 공개키만 받는다 |
| `CI_HASH_SECRET` | 생성 | |
| `S3_BUCKET_NAME` | `apseogage-import` | Import 원본 버킷. **비우면 업로드가 항상 503 이다** |
| `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | 생성 | MinIO root 자격증명. 운영도 실제 S3 가 아니라 MinIO 다 (`docs/specs/2026-09-21-prod-object-storage-minio.md`). **비우면 compose 가 기동을 거부한다** |
| `REGISTRY` | `apseogage` | **Registry 주소가 아니다.** 이미지 이름 접두사 (OQ-008) |
| `IMAGE_TAG` | 배포할 Commit SHA | `git rev-parse --short HEAD`. `latest` 금지 |

> **DB 계정은 스키마를 소유한 서비스 4개만 갖는다** — `auth_app` / `financial_app` /
> `simulation_app` / `notification_app`. Gateway 와 AI 는 계정이 없다
> (Spec `docs/specs/2026-09-07-auth-service-split.md`).

비밀번호 생성:

```bash
openssl rand -base64 24     # 각 비밀번호마다 한 번씩
```

JWT RS256 키페어 (**최초 1회**):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem

# .env 에는 base64(PEM) 를 한 줄로 넣는다
openssl base64 -A -in jwt-private.pem     # → JWT_PRIVATE_KEY_BASE64
openssl base64 -A -in jwt-public.pem      # → JWT_PUBLIC_KEY_BASE64

rm jwt-private.pem jwt-public.pem         # .env 에 넣은 뒤 파일은 지운다
```

> ### ⚠ PEM 원문을 `.env` 에 그대로 넣지 않는다
>
> `.env` 파서는 **multi-line 값을 지원하지 않는다.** PEM 을 여러 줄로 두면
> compose 가 base64 내용을 변수명으로 읽어
> `unexpected character "+" in variable name` 으로 **파일 전체를 거부**한다.
> 그러면 `up -d` 뿐 아니라 `ps`·`down` 까지 막혀 운영이 멈춘다 (2026-09-07 실측).
>
> `\n` 으로 치환하는 방법(`awk`/`sed`/`perl`)은 구현마다 백슬래시 처리가 달라
> 서버에서 조용히 실패한다. **base64 만 쓴다.**

넣은 뒤 검증한다.

```bash
grep '^JWT_PRIVATE_KEY_BASE64=' .env | cut -d= -f2- \
  | openssl base64 -d -A | openssl rsa -check -noout      # → RSA key ok
grep -c '^-----BEGIN' .env                                 # → 0 (0이 아니면 줄이 퍼진 것)
docker compose -f docker-compose.prod.yml config -q        # → 출력 없음
```

`*.pem` 은 `.gitignore` 대상이지만 서버에 남겨둘 이유가 없다.

Kafka 클러스터 ID (**최초 1회만**):

```bash
docker run --rm apache/kafka:4.1.2 /opt/kafka/bin/kafka-storage.sh random-uuid
```

> 이 값을 나중에 바꾸면 `kafka-data` 볼륨과 불일치해서
> 브로커가 `InconsistentClusterIdException` 으로 기동 실패한다.

## 3-2. Phase 4 전까지 비워둬도 되는 값

`KAKAO_*` · `TOSS_*` · `PORTONE_*` · `LLM_API_KEY`

> `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` 는 **더 이상 비워둘 수 없다.**
> MinIO root 자격증명으로 쓰이므로 비우면 compose 가 기동을 거부한다 (3-1 참조).

`ADAPTER_*` 는 `mock` 으로 두면 외부 연동 없이 기동된다.

```bash
ADAPTER_FINANCIAL=mock
ADAPTER_POS=mock
ADAPTER_IDENTITY=mock
ADAPTER_LLM=mock
```

## 3-3. 검증

```bash
# 미정의 변수가 없는지 — 경고가 한 줄도 안 나와야 한다
docker compose -f docker-compose.prod.yml config -q

# 이미지 이름이 제대로 만들어졌는지 (REGISTRY/IMAGE_TAG 확인)
docker compose -f docker-compose.prod.yml config | grep "image:"
```

## 3-4. 이미 배포된 서버에 v53 을 도입할 때 (1회성)

> Spec `docs/specs/2026-09-07-auth-service-split.md` 와
> `docs/specs/2026-09-07-deploy-topology-v53.md` 적용 시 **한 번만** 하는 절차다.
> 새로 구축하는 서버는 3-1~3-3 만 하면 된다.
> **두 Spec 을 한 번에 적용한다.** 둘 다 `down -v` 를 요구하므로 나눠 하면 정지가 두 번 생긴다.

**왜 필요한가**: `03-roles.sh` 는 `/docker-entrypoint-initdb.d` 에 있어 **PGDATA 가 빈 경우에만**
실행된다. 기존 볼륨이 있으면 파일을 고쳐도 `auth_app` 이 생기지 않고, `core` 소유자도
`edge_app` 으로 남아 auth-service 가 Flyway 히스토리 테이블에 쓸 수 없다.

### ⓪ 먼저 Jenkins 잡을 멈춘다

이 절차는 **Develop 머지 직후**에 하게 되고, 그때 Jenkins 도 같은 커밋을 배포하려 한다.
두 배포가 겹치면 한쪽 Health 판정이 다른 쪽이 재생성 중인 컨테이너를 보고 실패한다 —
2026-09-07 에 실제로 그렇게 됐다 (Jenkins #22 가 `10/11` 에서 420초 초과로 FAILURE).

`deploy.sh` 의 flock 이 이제 Jenkins ↔ SSH 를 막지만, 막히는 쪽 빌드가 **빨간불로 뜨는 것은
그대로**다. 그리고 `down -v` 는 `deploy.sh` 밖에서 하므로 락이 보호하지 않는다.
그래서 절차 전에 잡을 멈춘다.

```
Jenkins (http://127.0.0.1:8080, ssh 터널 필요)
  → apseogage-deploy → Configure → "이 프로젝트 비활성화" 체크 → 저장
```

절차가 끝나고 검증까지 통과한 뒤 다시 활성화한다. 그다음 **지금 빌드**를 한 번 눌러
Jenkins 경로로도 초록불이 나오는지 확인한다 (같은 커밋 재배포라 정지 없음).

**순서를 지킨다. 뒤집으면 복구가 안 된다.**

```bash
cd /home/ubuntu/apseogage

# ① 업무 데이터가 정말 없는지 먼저 확인한다 (Flyway 히스토리만 남아야 한다)
docker exec apseogage-postgres-1 psql -U apseogage -d apseogage -tAc \
  "SELECT schemaname, relname, n_live_tup FROM pg_stat_user_tables WHERE n_live_tup > 0;"
#   → flyway_schema_history_* 외에 행이 있으면 여기서 멈추고 백업부터 한다 (§Backup)

# ② .env 백업 후 값 교체
cp .env .env.bak.$(date +%Y%m%d)
#   [Auth 분리]
#   - EDGE_DB_URL / EDGE_DB_USERNAME / EDGE_DB_PASSWORD  삭제
#   - AUTH_DB_PASSWORD / AUTH_PORT=8084 / AUTH_INTERNAL_BASE_URL
#     / OWNERSHIP_CACHE_TTL_SECONDS=300  추가
#   - JWT_SECRET 삭제, JWT_PRIVATE_KEY_BASE64 / JWT_PUBLIC_KEY_BASE64 추가 (3-1 의 keygen 참고)
#
#   [v53 개명·분리]
#   - SCENARIO_DB_URL / SCENARIO_DB_USERNAME / SCENARIO_DB_PASSWORD
#     → SIMULATION_DB_URL / SIMULATION_DB_USERNAME / SIMULATION_DB_PASSWORD
#   - SIMULATION_DB_USERNAME 값도 scenario_app → simulation_app
#   - SCENARIO_PORT → SIMULATION_PORT
#   - FINANCIAL_BATCH_PORT=8085 추가
#
#   ⚠ simulation_app 은 새 DB 역할이다. 03-roles.sh 는 빈 PGDATA 에서만 돌기 때문에
#     이 개명도 ⑤ 의 `down -v` 를 반드시 거쳐야 반영된다. 업무 데이터가 있으면 하지 않는다.
docker compose -f docker-compose.prod.yml config -q   # 통과해야 다음으로

# ③ 새 이미지를 먼저 빌드한다 — 볼륨을 지우기 전에 해야 한다
git pull
bash infra/build-images.sh                            # 7개

# ④ 롤백 자산 보관
#
#    ⚠ `bash infra/build-images.sh "$PREV"` 를 쓰지 않는다. 그 명령은
#      **현재 checkout 코드에 옛 태그를 붙인다** — 가짜 롤백 대상이 된다.
#      게다가 서비스를 새로 추가하는 배포라면 옛 코드에는 그 모듈이 없어
#      이미지를 만들 수조차 없다 (2026-09-07 실측: PREV 시점에 auth-service 부재).
#
#    대신 **옛 compose 파일과 .env 를 보관**한다. 옛 compose 는 옛 이미지만 참조하므로
#    이미 보관된 이미지로 그대로 되돌릴 수 있다.
PREV=$(cat /home/ubuntu/.apseogage/CURRENT_VERSION)
git show "$PREV:docker-compose.prod.yml"        > /home/ubuntu/rollback-$PREV-compose.yml
git show "$PREV:infra/postgres/init/03-roles.sh" > /home/ubuntu/rollback-$PREV-roles.sh
cp .env /home/ubuntu/rollback-$PREV.env

# 그 compose 가 요구하는 이미지가 다 남아 있는지 확인한다 (하나라도 없으면 롤백 불가)
for n in gateway-api financial-service simulation-service notification-service ai-service frontend; do
  docker image inspect "apseogage/$n:$PREV" >/dev/null 2>&1 \
    && echo "  OK $n:$PREV" || echo "  MISSING $n:$PREV"
done

# ⑤ 볼륨 초기화 — 여기서 서비스가 내려간다
docker compose -f docker-compose.prod.yml down -v

# ⑥ 배포
bash infra/deploy.sh                                  # HEAD

# ⑦ Kafka 토픽 재생성 (down -v 로 kafka-data 도 지워졌다)
docker exec -i apseogage-kafka-1 bash < infra/kafka/create-topics.sh

# ⑧ 검증
docker exec apseogage-postgres-1 psql -U apseogage -d apseogage -tAc \
  "SELECT nspname, pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname='core';"
#   → core | auth_app
docker exec apseogage-postgres-1 psql -U apseogage -d apseogage -tAc \
  "SELECT rolname FROM pg_roles WHERE rolname LIKE '%\_app' ORDER BY 1;"
#   → auth_app / financial_app / notification_app / simulation_app  (edge_app 없음)
curl -s https://j15a308.p.ssafy.io/api/v1/health
```

> ### ⚠ Jenkins 자동 배포를 먼저 멈춘다
> `Jenkinsfile` 의 `pollSCM('H/2 * * * *')` 이 머지 2분 뒤 배포를 시작한다.
> 위 절차 중간에 끼어들면 `.env` 가 아직 안 고쳐진 상태로 배포가 돌아 실패한다.
>
> ```bash
> docker stop jenkins      # 절차 시작 전
> docker start jenkins     # ⑧ 검증 끝난 뒤
> ```
>
> Jenkins 가 CI 게이트에서 대기 중이면 아직 배포에 도달하지 않은 것이다
> (`docker logs jenkins` 에 `CI running — 완료 대기 중`). 그 사이에 멈추면 안전하다.

### 3-4-1. 이 절차가 실패했을 때 되돌리는 법

④에서 보관한 자산으로 되돌린다. **`infra/deploy.sh` 는 쓰지 않는다** — 그 스크립트는
현재 저장소의 compose 를 쓰므로 새 서비스 이미지를 찾다가 실패한다.

```bash
PREV=<이전 SHA>
cd /home/ubuntu/apseogage

# 새 스택을 내린다 (볼륨은 남긴다 — 옛 계정이 필요하면 아래 주석 참고)
docker compose -f docker-compose.prod.yml down

# 보관한 옛 compose + 옛 .env 로 기동
cp /home/ubuntu/rollback-$PREV.env .env
IMAGE_TAG=$PREV docker compose -f /home/ubuntu/rollback-$PREV-compose.yml up -d

curl -s https://j15a308.p.ssafy.io/api/v1/health
echo "$PREV" > /home/ubuntu/.apseogage/CURRENT_VERSION
```

> DB 계정까지 옛 상태로 돌려야 한다면 볼륨을 비우고(`down -v`)
> `/home/ubuntu/rollback-$PREV-roles.sh` 가 init 으로 실행되도록
> 저장소를 `$PREV` 로 checkout 한 뒤 기동한다. **데이터가 사라진다.**

---

# 4. 이미지 빌드와 기동

## 4-0. Registry 를 쓰지 않는다 (OQ-008)

SSAFY GitLab 에는 Container Registry 가 없다. `lab.ssafy.com/v2/` 는
`service="dependency_proxy"` — Docker Hub pull-through 캐시이고 우리 이미지를 push 할 수 없다.

빌드 머신과 실행 머신이 같은 EC2 이므로 Registry 가 필요하지 않다.
**Docker 로컬 이미지 저장소가 보관 역할을 한다.** 태그가 다르면 덮어쓰지 않으므로
이전 SHA 이미지가 남아 롤백이 된다.

`.env` 의 두 값은 이렇게 쓴다.

```bash
REGISTRY=apseogage     # Registry 주소가 아니라 이미지 이름 접두사
IMAGE_TAG=<commit sha> # git rev-parse --short HEAD
```

> ### ⚠ `docker system prune -a` 를 쓰지 않는다
>
> 실행 중이 아닌 이미지를 **태그가 있어도** 삭제한다. 롤백 대상이 전멸한다.
>
> 디스크 정리는 이걸 쓴다.
> ```bash
> docker builder prune        # 빌드 캐시만. 실측 8.2GB 중 6.5GB 회수 가능
> docker image ls             # 남길 태그를 눈으로 확인한 뒤
> docker rmi apseogage/gateway-api:<오래된sha>   # 필요하면 하나씩
> ```
> 실제로 자리를 차지하는 것은 이미지(3.4GB)가 아니라 **빌드 캐시(8.2GB)** 다.

## 4-1. 빌드

```bash
cd /home/ubuntu/apseogage
git pull
bash infra/build-images.sh          # HEAD 의 short SHA 로 태깅
```

2026-09-21 S15P21A308-317 / INF-007: 빌드는 깨끗한 현재 HEAD의 SHA만 허용한다.
같은 SHA의 7개 이미지가 이미 있으면 재사용하고, 일부만 있으면 덮어쓰지 않고 중단한다.
코드·의존성·빌드 인자를 바꿔 다시 만들 때는 새 커밋을 사용한다. 이전 SHA를 인자로
주어 현재 소스를 옛 버전으로 태깅하는 것은 금지한다.
직접 빌드도 `/home/ubuntu/.apseogage/image-build.lock`을 공유해 동시에 태그를 게시하지 않는다.
Jenkins/SSH의 기존 공유 상태 디렉터리 권한을 사용하며 `flock`이 없거나 잠금 중이면 중단한다.

7개(edge / auth / financial / scenario / notification / ai / frontend)를 임시 태그로 빌드한 뒤
**전부 성공했을 때만** 최종 SHA 태그를 붙인다. 일부만 성공한 상태로 배포되면 옛 이미지와
새 이미지가 섞이기 때문이다.

콜드 빌드는 약 25분이다 (Gradle bootJar 4회 + Node + Python). 코드만 바뀌면 Docker 레이어
캐시가 걸려 훨씬 짧다.

## 4-2. 기동

```bash
SHA=$(git rev-parse --short HEAD)
sed -i "s/^IMAGE_TAG=.*/IMAGE_TAG=$SHA/" .env
docker compose -f docker-compose.prod.yml up -d
docker compose -f docker-compose.prod.yml ps
```

전부 `healthy` 가 될 때까지 기다린다 (Spring 5개는 `start_period: 60s`).

```bash
watch -n 5 'docker compose -f docker-compose.prod.yml ps'
```

> 인증서가 아직 없는 새 서버라면 5-3 을 먼저 보고 nginx 설정을 HTTP 로 되돌린 뒤 기동한다.

## 4-3. 롤백

```bash
# 보관 중인 태그 확인
docker images --format '{{.Repository}}:{{.Tag}}' | grep apseogage/gateway-api

# 이전 SHA의 보관 이미지만 선택한다. 빌드·태그 변경 없음.
bash infra/deploy.sh <이전sha>
```

인자가 없는 `deploy.sh`는 현재 HEAD 이미지를 준비한 뒤 배포한다. SHA 인자가 있으면
이미지 7개 존재 여부를 먼저 확인하고, 하나라도 없으면 `.env`·컨테이너를 변경하지 않는다.
이 경로는 현재 Compose/DB와 호환되는 이미지 롤백용이다. 서비스 구성·DB 이력이 달라지는
복구는 §3-4의 백업 Compose·환경·DB 복구 절차를 따른다. 이미지 롤백은 DB downgrade가 아니다.

> ### ⚠ `IMAGE_TAG=x docker compose up -d` 로 직접 하지 않는다
>
> 그 방식은 환경변수만 덮어써서 **`.env` 는 옛 값 그대로 남는다.**
> 다음에 누가 `docker compose up -d` 를 치면 `.env` 값으로 되돌아간다.
>
> 실제로 검증 중에 재현됐다.
> ```
> 도는 이미지 : 3f362c4     ← 롤백된 상태
> .env        : b38b418     ← 파일은 안 바뀜   → 어긋남
> ```
> `deploy.sh` 는 `.env` 를 함께 고치고 Health 까지 확인한다.

**검증됨** (2026-09-01, 실서버):

| 검증 | 결과 |
|---|---|
| 수동 롤백 `b38b418` → `3f362c4` | 9/9 healthy, HTTPS 200 |
| 롤백이 실제로 옛 코드인지 | `/internal/health` → **404** (Phase 7 코드가 없는 버전) |
| 복귀 `3f362c4` → `b38b418` | 9/9 healthy, 집계 Health 전부 UP |

## 4-3-1. 자동 롤백 (배포 실패 시)

`infra/deploy.sh` 가 Health 판정에 실패하면 **스스로 이전 버전으로 되돌린다.**
Jenkins 는 그래도 빨간불이다 — 배포 자체는 실패했기 때문이다.

```
빌드 → up -d → Health 판정 (컨테이너 12개 이상 + Gateway 집계)
    성공 → CURRENT_VERSION 기록, exit 0
    실패 → FAILED_VERSION 기록 → 이전 버전으로 기동 → Health 재확인 → exit 1
```

**검증됨** (2026-09-01, 실서버): gateway-api 의 DB 호스트를 존재하지 않는 값으로 바꿔
`faulty-test` 태그로 배포 → Health 실패 감지 → `b38b418` 자동 롤백 →
9/9 healthy, 집계 UP, `CURRENT_VERSION` 은 `b38b418` 유지 (실패 버전을 기록하지 않음).

상태 파일 (`/home/ubuntu/.apseogage/`):

| 파일 | 뜻 |
|---|---|
| `CURRENT_VERSION` | 지금 떠 있는 버전 |
| `PREVIOUS_VERSION` | 그 직전 버전 |
| `FAILED_VERSION` | 마지막으로 배포에 실패한 버전 |

**자동 롤백이 안 되는 경우 3가지.** 셋 다 `deploy.sh` 가 시도하지 않고 멈춘 뒤 사람을 부른다 —
시도해서 부분 기동으로 더 나빠지는 것보다 낫다.

| 경우 | 왜 | 어떻게 |
|---|---|---|
| **첫 배포** | `CURRENT_VERSION` 이 없어 되돌릴 대상을 모른다 | `docker images` 로 태그를 확인해 수동 롤백 |
| **되돌릴 버전의 이미지가 없다** | 새 서비스를 추가한 배포를 롤백하면 옛 SHA 에 그 이미지가 없다. 하나만 없어도 `depends_on` 사슬 때문에 80/443 이 함께 죽는다 | 보관한 옛 compose·`.env` 로 수동 복구 (§3-4 ④) |
| **같은 커밋 재배포가 실패했다** | `CURRENT` 와 `TARGET` 이 같아, 그대로 되돌리면 방금 실패한 버전을 다시 띄운다 | `PREVIOUS_VERSION`(한 세대 더 뒤)으로 자동 시도한다. 그것도 없으면 멈춘다 |

상태 파일 두 개의 관계를 알아두면 로그가 읽힌다.

- `CURRENT_VERSION` — 지금 떠 있는 버전. **다음 배포의 1차 롤백 대상**이다
- `PREVIOUS_VERSION` — 그보다 한 세대 뒤. 같은 커밋을 재배포할 때 **갱신하지 않는다.**
  갱신하면 `CURRENT == PREVIOUS` 가 되어 롤백 대상이 사라진다

`deploy.sh` 는 배포 성공·롤백 성공 시 `롤백 대상 : <sha>` 를 로그로 남긴다.
거기에 `없음` 이 찍혔다면 다음 실패는 수동 개입이 필요하다는 뜻이다.

## 4-4. Kafka 토픽 생성

`KAFKA_AUTO_CREATE_TOPICS_ENABLE=false` 라서 토픽은 명시적으로 만든다.
오타 난 토픽명이 조용히 새 토픽을 만들면 Producer 는 성공하고 Consumer 는 영원히 기다린다.

```bash
docker exec -i $(docker compose -f docker-compose.prod.yml ps -q kafka) \
  bash < infra/kafka/create-topics.sh

# 확인 — 12개 (원본 6개 + DLT 6개)
docker exec -i $(docker compose -f docker-compose.prod.yml ps -q kafka) \
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list | wc -l
```

멱등하다. 이미 있으면 건너뛴다.

> **v53 에서 토픽 2개가 늘었다** (`FINANCIAL_SYNC_REQUESTED` · `AI_EXPLANATION_REQUESTED`).
> `deploy.sh` 는 토픽을 만들지 않으므로, v53 을 처음 배포할 때는 **`up -d` 전에** 이 절을
> 한 번 실행한다. 순서가 뒤바뀌면 Consumer 가 없는 토픽을 구독해 기동이 지연된다.

## 4-5. 확인

```bash
curl -I http://j15a308.p.ssafy.io          # 200
curl  http://j15a308.p.ssafy.io/api/v1/health # Edge 응답
```

브라우저에서 열리면 4장 완료다. HTTPS 적용 후에는 `http://` 가 301 로 `https://` 로 넘어간다.

## 4-6. Simulation Server B — 필요할 때만 켠다

Server B 는 `simulation-service` 와 **같은 이미지**로, Spring 프로파일만 다르다 —
A 는 `docker,prod,worker,api`, B 는 `docker,prod,worker`.
API 를 끄고 워커만 돌려 `SIMULATION_JOB_REQUESTED` 파티션을 Server A 와 나눠 가진다.
평소에 띄우지 않으므로 `scale` 프로파일로 분리해 뒀다 — `deploy.sh` 도 켜지 않는다.

```bash
cd /home/ubuntu/apseogage
set -a && . ./.env && set +a

# 켜기 (12번째 컨테이너, +512m)
docker compose -f docker-compose.prod.yml --profile scale up -d simulation-b

# 파티션이 실제로 나뉘었는지 — 같은 그룹에 CONSUMER-ID 가 2개여야 한다
docker exec -i $(docker compose -f docker-compose.prod.yml ps -q kafka)   /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092   --group simulation-twin-live --describe

# 끄기
docker compose -f docker-compose.prod.yml --profile scale stop simulation-b
docker compose -f docker-compose.prod.yml --profile scale rm -f simulation-b
```

지켜야 할 것:

- **Nginx 에 등록하지 않는다.** B 는 API 가 없다. 호스트 포트도 열지 않는다
- **Flyway 는 B 에서 꺼져 있다** (`SPRING_FLYWAY_ENABLED=false`). 양쪽에서 돌면 같은
  마이그레이션을 동시에 잡는다. B 를 켤 때 A 가 이미 스키마를 올려둔 상태여야 한다
- `deploy.sh` 의 컨테이너 개수 검사는 `-ge 11` 이라 B 를 켠 상태(12개)에서도 통과한다.
  `-eq` 로 되돌리면 정상 배포가 300초 대기 후 롤백된다
- 메모리는 5.4GB → 5.9GB. 16GB 서버에서는 문제없다

Lag/CPU 를 보고 자동으로 켜는 판단 체계는 아직 없다. NFR-030 이 "고급 모니터링은
Highest 완료 후" 로 규정하므로, 현재는 **사람이 위 명령으로 켠다.**

---

# 5. HTTPS

## 5-1. certbot 설치

certbot 은 **컨테이너가 아니라 호스트에 설치한다.**
prod compose 가 `/etc/letsencrypt` 를 읽기전용(`:ro`)으로 마운트하기 때문이다.

```bash
sudo apt-get install -y certbot
sudo mkdir -p /var/www/certbot
```

## 5-2. 발급

nginx 가 80 으로 떠 있는 상태에서 실행한다.
`/.well-known/acme-challenge/` 는 `nginx.conf` 에 이미 열려 있다.

```bash
# 먼저 리허설 — Let's Encrypt 는 같은 도메인에 주 5회 제한이 있다.
# 실패를 반복하면 일주일간 발급이 막힌다.
sudo certbot certonly --webroot \
  -w /var/www/certbot \
  -d j15a308.p.ssafy.io \
  --dry-run

# 리허설이 통과하면 실제 발급
sudo certbot certonly --webroot \
  -w /var/www/certbot \
  -d j15a308.p.ssafy.io \
  --non-interactive --agree-tos --register-unsafely-without-email
```

> 이메일을 등록하지 않았다. 만료 경고 메일을 못 받는 대신 개인정보가 외부로 나가지 않는다.
> 갱신은 5-4 의 `certbot.timer` + deploy hook 이 담당한다.
> 팀 공용 메일로 경고를 받으려면 `--register-unsafely-without-email` 대신
> `--email <주소> --no-eff-email` 을 쓴다.

확인:

```bash
sudo ls -l /etc/letsencrypt/live/j15a308.p.ssafy.io/
# fullchain.pem, privkey.pem 이 보이면 성공
```

## 5-3. TLS 설정으로 교체

저장소의 `docker-compose.prod.yml` 은 이미 `nginx-tls.conf` 를 마운트한다 (인증서 발급 완료 상태 기준).

**인증서가 없는 새 서버에서 최초 기동할 때만** HTTP 설정으로 되돌린 뒤 5-2 를 하고 다시 돌린다.

```bash
# 최초 기동용 (인증서 없을 때만)
sed -i 's#./infra/nginx/nginx-tls.conf:#./infra/nginx/nginx.conf:#' docker-compose.prod.yml
# 발급 후 되돌리기
git checkout docker-compose.prod.yml
```

적용:

```bash
docker compose -f docker-compose.prod.yml up -d nginx
docker compose -f docker-compose.prod.yml exec nginx nginx -t
```

> nginx healthcheck 는 `curl -fk https://localhost/` 로 이미 맞춰져 있다.
> HTTP 는 301 리다이렉트가 되므로 `curl -f http://localhost/` 는 실패한다 (`-f` 는 3xx 를 성공으로 보지 않는다).

## 5-4. 자동 갱신 — cron 을 걸지 않는다

Let's Encrypt 인증서는 **90일**이면 만료된다.

Ubuntu 의 certbot 패키지는 **`certbot.timer` (systemd) 를 이미 설치한다.** 확인:

```bash
systemctl list-timers certbot.timer --all
```

**여기에 cron 을 추가하면 갱신이 이중으로 돌아 Let's Encrypt 요청을 낭비한다.**
필요한 것은 갱신 뒤 Nginx 를 reload 하는 hook 하나뿐이다.
타이머는 갱신 성공 시 `/etc/letsencrypt/renewal-hooks/deploy/*` 를 실행한다.

```bash
sudo cp infra/nginx/certbot-deploy-hook.sh         /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
sudo chmod +x /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
```

> hook 이 없으면 갱신은 되지만 **Nginx 가 옛 인증서를 계속 들고 있다가 만료된다.**
> HTTPS 장애의 가장 흔한 원인이다.

리허설 (hook 까지 실제로 도는지 확인):

```bash
sudo certbot renew --dry-run
```

## 5-5. 확인

```bash
curl -I http://j15a308.p.ssafy.io      # 301 → https
curl -I https://j15a308.p.ssafy.io     # 200
curl  https://j15a308.p.ssafy.io/api/v1/health
```

---

# 6. 검증 (Phase 5 완료 판정)

```bash
# 1. 내부 포트가 외부에서 안 열렸는지 — 전부 실패해야 정상
nc -zv j15a308.p.ssafy.io 5432
nc -zv j15a308.p.ssafy.io 6379
nc -zv j15a308.p.ssafy.io 9092
nc -zv j15a308.p.ssafy.io 8080

# 2. 차단 경로 — 전부 404
curl -o /dev/null -w "%{http_code}\n" https://j15a308.p.ssafy.io/internal/foo
curl -o /dev/null -w "%{http_code}\n" https://j15a308.p.ssafy.io/actuator/health
curl -o /dev/null -w "%{http_code}\n" https://j15a308.p.ssafy.io/v3/api-docs

# 3. SPA 딥링크 — 200 (404 면 FR-JOB-004 / E2E-09 가 깨진다)
curl -o /dev/null -w "%{http_code}\n" https://j15a308.p.ssafy.io/scenarios/123

# 4. 실측 메모리 — mem_limit 재조정 근거
docker stats --no-stream

# 5. 재부팅 후 자동 복구 (restart: unless-stopped)
sudo reboot
# 2~3분 후 재접속
docker compose -f docker-compose.prod.yml ps
curl -I https://j15a308.p.ssafy.io
```

체크리스트 §5 대응:

- [ ] EC2 재부팅 후 복구
- [ ] 5432/6379/9092 외부 접근 불가
- [ ] HTTPS 정상
- [ ] Edge Health 정상
- [ ] 내부 Service 직접 인터넷 접근 불가
- [ ] `certbot renew --dry-run` 성공

---

# 7. Jenkins (배포 전용)

## 7-1. 역할 — 빌드 검증을 하지 않는다

| 단계 | 담당 |
|---|---|
| 컴파일 · 테스트 · 린트 · 계약 검사 | **GitLab CI** (`.gitlab-ci.yml`) |
| **이미지 빌드 · 배포 · Health · 롤백** | **Jenkins** |

Jenkins 에서 Gradle/Testcontainers 를 돌리면 통합테스트가 PostgreSQL·Kafka 컨테이너를
또 띄워 운영 컨테이너와 메모리를 다툰다. 빌드 검증은 GitLab CI 에 맡긴다.

> 이미지 빌드는 Jenkins 가 한다. Registry 가 없어서 EC2 에서 빌드해야 하기 때문이다 (§4-0).
> 다만 Gradle 은 각 서비스 Dockerfile 의 멀티스테이지 **안**에서 돌고,
> Jenkins 는 `docker build` 를 호출할 뿐이라 Jenkins 자체에는 JDK/Node 가 필요 없다.

## 7-2. 이미지 — 순정 이미지로는 배포할 수 없다

`jenkins/jenkins:lts` 에는 docker CLI 가 없다. `infra/jenkins/Dockerfile` 이 이를 채운다.

```bash
cd /home/ubuntu/apseogage
docker build -t apseogage/jenkins:lts -f infra/jenkins/Dockerfile infra/jenkins
```

들어가는 것: `docker-ce-cli` · **`docker-buildx-plugin`** · `docker-compose-plugin` · `tzdata`

> **`TZ=Asia/Seoul` 을 반드시 넣는다.** 호스트 EC2 는 UTC 다.
> 안 넣으면 Jenkins 빌드 시각과 `deploy.sh` 로그가 운영 컨테이너·PostgreSQL 로그와
> **9시간 어긋난다.** 장애가 나면 어느 로그가 어느 시점인지 맞출 수 없다.
> `TZ` 와 `/etc/localtime` 링크만으로 셸과 JVM 이 둘 다 KST 를 쓴다
> (검증: `java.util.TimeZone.getDefault()` → `Asia/Seoul`).

> **buildx 를 빼면 안 된다.** 없으면 `docker build` 가 legacy builder 로 떨어지는데,
> legacy 와 BuildKit 은 **빌드 캐시 저장소가 다르다.** 호스트가 만든 캐시를 못 읽어
> 배포마다 Gradle 배포판부터 새로 받는 콜드 빌드가 된다.
> 실측: legacy 25분 → buildx **4분 45초**.

## 7-3. 실행 — 외부에 열지 않는다

```bash
mkdir -p /home/ubuntu/jenkins-data /home/ubuntu/.apseogage
sudo chown -R 1000:1000 /home/ubuntu/jenkins-data /home/ubuntu/.apseogage

DOCKER_GID=$(getent group docker | cut -d: -f3)

sudo docker run -d   --name jenkins   --restart unless-stopped   -p 127.0.0.1:8080:8080   --group-add "$DOCKER_GID"   -v /var/run/docker.sock:/var/run/docker.sock   -v /home/ubuntu/jenkins-data:/var/jenkins_home   -v /home/ubuntu/apseogage:/home/ubuntu/apseogage   -v /home/ubuntu/.apseogage:/home/ubuntu/.apseogage   --memory 1g   apseogage/jenkins:lts
```

각 옵션이 필요한 이유:

| 옵션 | 이유 |
|---|---|
| `-p 127.0.0.1:8080:8080` | 외부 비노출. Jenkins 는 호스트 Docker 를 제어하므로 뚫리면 EC2 전체가 넘어간다 |
| `--group-add $DOCKER_GID` | 호스트 `docker.sock` 에 접근할 권한 |
| `-v /var/run/docker.sock` | Docker 데몬을 호스트 것으로 빌려 쓴다 (Docker-out-of-Docker) |
| **`-v /home/ubuntu/apseogage:/home/ubuntu/apseogage`** | **호스트와 같은 경로**여야 한다. Jenkins 가 호스트 데몬에 명령하므로 compose 의 `./infra/...` 상대경로가 호스트 기준으로 해석된다. 경로가 다르면 빈 디렉터리가 마운트돼 nginx·postgres init 이 깨진다 |
| `-v /home/ubuntu/.apseogage` | 배포 상태 파일(`CURRENT_VERSION` 등) |

> SSAFY 가이드의 `-p 8080:8080` 과 다르다. 가이드 §0 도
> *"인터넷 전체에 직접 노출하기보다 접속 IP 제한"* 을 권장한다.
> **`ufw allow 8080` 은 하지 않는다** — Docker 가 ufw 를 우회하므로 무의미하다 (§0-3).

## 7-4. 접속 — SSH 터널

각자 로컬에서:

```bash
ssh -i privateDocs/J15A308T.pem -L 8080:127.0.0.1:8080 ubuntu@j15a308.p.ssafy.io
```

터널을 연 채로 브라우저에서 `http://localhost:8080`.

초기 비밀번호:

```bash
sudo cat /home/ubuntu/jenkins-data/secrets/initialAdminPassword
```

> 이 값을 저장소·메신저·문서에 남기지 않는다.

초기 설정은 SSAFY 가이드 §4 대로 (Install suggested plugins → 관리자 계정 생성).
보안 설정 (가이드 §3): Jenkins 자체 사용자 DB · `Allow anonymous read access` **해제**.

## 7-5. Credential

```
Jenkins 관리 → Credentials → System → Global → Add
  Kind     : Username with password
  Username : gitlab+deploy-token-XXXX
  Password : GitLab Deploy Token (read_repository 만)
  ID       : gitlab-deploy-token      ← Jenkinsfile 이 이 ID 를 참조한다
```

> **ID 를 비워두면 Jenkins 가 랜덤 UUID 를 넣는다.** 그러면
> `Could not find credentials entry with ID 'gitlab-deploy-token'` 으로 배포가 실패한다.

### CI 검증용 토큰 (2026-09-02 추가)

Jenkins 가 배포 전에 그 커밋의 GitLab 파이프라인 상태를 조회한다 (CI 가이드 참조).
위 Deploy Token 은 **API 를 호출할 수 없다** — 스코프가 `read_repository`/`read_registry`
뿐이라 `/api/v4/**` 는 401 이 된다. 별도 토큰이 필요하다.

```
GitLab 프로젝트 → Settings → Access tokens → Add new token
  Name   : jenkins-ci-status
  Role   : Reporter
  Scopes : read_api        ← 이것만

Jenkins 관리 → Credentials → System → Global → Add
  Kind   : Secret text
  Secret : glpat-...       ← 위에서 발급한 값
  ID     : gitlab-api-token    ← Jenkinsfile 이 이 ID 를 참조한다
```

> `Settings > Access tokens` 메뉴가 없으면 SSAFY GitLab 이 Project Access Token 을
> 막아둔 것이다. 팀원 계정의 Personal Access Token(`read_api`)으로 대체한다.
>
> 이 토큰은 `.env` 에 넣지 않는다. `.env` 는 애플리케이션 런타임 설정이고 이건
> 파이프라인용이다. 무엇보다 `withCredentials` 로 넣어야 Jenkins 가 빌드 로그에서
> 값을 마스킹한다 — 셸 변수로 두면 `set -x` 나 curl 에러 한 번에 콘솔로 샌다.
>
> 운영 Secret 은 Jenkins 에 넣지 않는다. `.env` 가 이미 서버에 `chmod 600` 으로 있고,
> Jenkins 에 또 넣으면 노출 지점만 늘어난다.

## 7-6. Pipeline Job

```
New Item → apseogage-deploy → Pipeline
  Triggers : ☑ Poll SCM   H/2 * * * *
  Pipeline : Pipeline script from SCM
    SCM              : Git
    Repository URL   : https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308.git
    Credentials      : gitlab-deploy-token     ← ★ 반드시 선택. 기본값 `- none -` 이면
                                                  HTTP Basic: Access denied 가 난다
    Branch Specifier : */Develop
    Script Path      : Jenkinsfile
```

**Webhook 이 아니라 Polling 이다.** Jenkins 가 `127.0.0.1` 바인딩이라 GitLab 이 밖에서
들어올 수 없다. 나가는 방향인 polling 은 제약이 없다.

> **첫 빌드는 수동으로 한 번 돌려야 한다.** 폴링은 "지난 빌드의 커밋"과 비교하는 방식이라
> 기준점이 없으면 `No changes` 로 판정한다 (`Took 0 ms` 가 그 신호다).
> `Build Now` 를 한 번 누르면 그다음부터 자동으로 돈다.

## 7-7. 알아둘 동작 — Pipeline 은 재시작에도 살아남는다

Jenkins 컨테이너를 재시작해도 **돌던 빌드가 죽지 않고 이어서 재개**된다
(`Resuming build ... after Jenkins restart`).

컨테이너를 갈아끼워 설정을 바꿨는데 옛 빌드가 옛 설정으로 계속 도는 상황이 생긴다.
이럴 때는 빌드를 **명시적으로 중단**(Console 의 정지 → 안 죽으면 `Terminate`)하고
새로 `Build Now` 한다.

# 8. 문제 해결

| 증상 | 원인 | 조치 |
|---|---|---|
| Spring 5개 중 하나가 `Failed to configure a DataSource: 'url' attribute is not specified` | `SPRING_PROFILES_ACTIVE` 에 `docker` 가 빠짐. 접속정보는 `application-docker.yml` 에만 있다 | `docker,prod` 인지 확인 |
| `role "auth_app" does not exist` | 최초 기동 때 `03-roles.sh` 가 실패 (`AUTH_DB_PASSWORD` 등 누락) | `.env` 확인 후 **볼륨을 지우고 재기동**. init 스크립트는 빈 볼륨에서만 실행된다 |
| Kafka `InconsistentClusterIdException` | `KAFKA_CLUSTER_ID` 가 볼륨과 불일치 | 원래 값으로 되돌리거나 `kafka-data` 볼륨 삭제 |
| 컨테이너가 `exit 137` | OOM Killer | `free -h` / `docker stats` 확인. 인스턴스 증설 또는 `mem_limit` 조정 |
| `invalid reference format` | `REGISTRY`/`IMAGE_TAG` 미설정 | `.env` 확인 |
| certbot `Challenge failed` | 80 이 막혔거나 ACME 경로가 SPA 에 먹힘 | Security Group 80, `nginx.conf` 의 `/.well-known/` location 위치 확인 |
| nginx 기동 실패 (`cannot load certificate`) | 인증서 없이 TLS 설정을 올림 | `nginx.conf`(HTTP)로 되돌리고 5-2 부터 다시 |
| 배포 후에도 옛 화면 | `index.html` 캐시 | 설정상 `no-cache` 다. 브라우저 강력 새로고침으로 확인 |
| Jenkins `Unable to find Jenkinsfile` | `Develop` 에 `Jenkinsfile` 이 없다 | 머지 여부 확인. clone 은 됐다는 뜻이라 Credential 은 정상이다 |
| Jenkins 폴링이 `No changes`(`Took 0 ms`) | 비교할 기준 빌드가 없다 | `Build Now` 로 한 번 수동 실행 |
| Jenkins `Could not find credentials entry` | Credential ID 가 `gitlab-deploy-token` 이 아니다 | ID 를 비워두면 랜덤 UUID 가 들어간다. 다시 만든다 |
| Jenkins `GitLab API 가 HTTP 401` | `gitlab-api-token` 이 Deploy Token(`gldt-`) 이다 | `read_api` 스코프의 Access Token(`glpat-`)으로 교체. §7-5 |
| Jenkins `CI 가 ...초 안에 끝나지 않았다` | GitLab CI 가 30분을 넘겼거나 Runner 가 멈췄다 | GitLab 파이프라인 화면 확인. Runner 문제면 CI 가이드 §Runner |
| Jenkins 가 `NOT_BUILT` 로 끝난다 | CI 가 `canceled` — 더 새 커밋이 머지됐다 | 정상이다. 다음 폴링이 최신 커밋을 배포한다 |
| Jenkins Git `HTTP Basic: Access denied` | Job 의 Credentials 가 `- none -` | Credential 등록과 **Job 에서 선택**은 별개다 |
| 배포마다 콜드 빌드 (25분) | Jenkins 이미지에 buildx 가 없다 | legacy 와 BuildKit 은 캐시가 다르다. §7-2 |
| 설정을 바꿨는데 옛 빌드가 계속 돈다 | Pipeline 이 재시작에도 재개된다 | 빌드를 명시적으로 중단 후 재실행. §7-7 |
| 롤백했는데 다음 `up -d` 가 되돌아간다 | `IMAGE_TAG=x` 를 앞에 붙여 `.env` 가 안 바뀜 | `bash infra/deploy.sh <sha>` 를 쓴다. §4-3 |
| Jenkins 빌드 시각이 9시간 어긋난다 | 컨테이너에 `TZ` 미설정. 호스트 EC2 가 UTC 다 | 이미지에 `TZ=Asia/Seoul` + `tzdata`. §7-2 |
| Jenkins 컨테이너를 갈아끼웠는데 옛 빌드가 계속 돈다 | Pipeline 이 재시작에도 재개된다 | 빌드를 명시적으로 중단 후 재실행. §7-7 |

## 볼륨 초기화 (개발 중에만)

```bash
docker compose -f docker-compose.prod.yml down -v   # ⚠ DB 데이터 전멸
docker compose -f docker-compose.prod.yml up -d
```

`down -v` 는 `postgres-data` 를 지운다. **운영 데이터가 쌓인 뒤에는 절대 쓰지 않는다.**

---

# 9. 로그

```bash
docker compose -f docker-compose.prod.yml logs -f gateway-api
docker compose -f docker-compose.prod.yml logs --tail=200 postgres
docker logs -f jenkins
```

로그는 `json-file` 드라이버로 10MB × 3개까지만 보관된다 (디스크 고갈 방지).

**로그에 남으면 안 되는 것** (CLAUDE.md §9): 계좌번호 · 개인정보 · CI 원문 · Token · 비밀번호.
배포 후 실제 출력으로 한 번 확인한다.
