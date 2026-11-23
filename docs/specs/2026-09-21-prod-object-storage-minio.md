# 운영 Object Storage 를 자체 호스팅 MinIO 로 전환

작성일: 2026-09-21

근거 Requirement:
- NFR-027 (업로드 원본은 Private 저장소와 최소 권한을 사용해야 한다)
- NFR-009 (Public Endpoint 는 Edge/API Server 로 제한해야 한다)
- NFR-010 (금융·Simulation·AI·Notification 서비스는 Private 영역에 배치해야 한다)
- NFR-028 (개발·시연 환경의 설정과 시크릿을 분리해야 한다)

관련 API:
- 없음 (Import 업로드 경로의 동작만 복구된다. 계약 변경 없음)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-07-deploy-topology-v53.md`

요구사항과 차이:
- NFR-029 (업로드 파일 백업·복구 절차) 는 이번 범위 밖이다. §7 참조

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음

---

## 1. 배경 — 왜 지금 바꾸는가

운영에서 Import 원본 업로드가 **항상 503** 이다. 추측이 아니라 실측이다.

```
$ docker exec apseogage-financial-service-1 env | grep -E '^(S3_|AWS_REGION)'
AWS_REGION=ap-northeast-2
S3_BUCKET_NAME=
S3_PATH_STYLE_ACCESS=false
```

`S3ImportObjectStorage` 는 bucket 이 비면 `client` 를 만들지 않고, `available()` 이
`SERVICE_UNAVAILABLE` 을 던진다.

```java
// backend/financial-service/.../S3ImportObjectStorage.java
if(bucket.isBlank()) { client=null; return; }
...
private void available() { if(client==null || bucket.isBlank()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
```

## 2. 원래 계획이 왜 성립하지 않는가

기존 문서는 **"운영 = 실제 AWS S3 + EC2 IAM Role"** 을 전제했다.

- `docs/APSEOGAGE_PROJECT_SETUP_CHECKLIST.md:180` — `(+ 로컬 개발용 Access Key, EC2는 IAM Role)` 이 `[x]`
- `docs/APSEOGAGE_PROJECT_SETUP_CHECKLIST.md:570` — `운영은 실제 S3 + IAM Role (Access Key 미사용)`
- `docker-compose.prod.yml:5` — `MinIO 없음 — 실제 S3 + IAM Role 사용`
- `.env.example:262` — `운영 compose는 S3_ENDPOINT/정적 자격증명을 전달하지 않고 IAM Role을 사용한다`

실제 배포 대상(`j15a308.p.ssafy.io`)에서 확인한 결과 이 전제가 성립하지 않는다.

| 확인 항목 | 명령 | 결과 |
|---|---|---|
| 인스턴스 역할 | IMDSv2 `meta-data/iam/security-credentials/` | `AmazonLightsailInstanceRole` |
| AWS CLI | `aws sts get-caller-identity` | `Command 'aws' not found` |

`AmazonLightsailInstanceRole` 은 AWS 가 자동 부여한 기본 역할이며 우리가 만든 것이 아니다.
인스턴스가 SSAFY 계정 소유라 **AWS 콘솔 접근 수단이 없고**, 따라서 다음이 모두 불가능하다.

1. Import 용 버킷 생성
2. 커스텀 IAM Role 부착 또는 기존 Role 의 정책 수정

즉 **권한 유무를 떠나 쓸 버킷 자체를 만들 수 없다.** 실행 불가능한 계획이므로 폐기한다.

> 사용자 결정 (2026-09-21): 운영에도 MinIO 를 올린다. 외부 AWS 계정에 의존하지 않는다.

## 3. 결정

운영 Compose 에 **MinIO 컨테이너를 추가**하고, Financial API/Batch 가 그것을 S3 endpoint 로
바라보게 한다. 로컬에서 이미 쓰는 구성을 그대로 옮긴다.

**애플리케이션 코드는 변경하지 않는다.** `S3ImportObjectStorage` 는 AWS SDK 의 `S3Client` 에
`endpointOverride` + path-style 을 걸면 MinIO 에 그대로 붙는다. 이 경로는 로컬에서 검증했다
(조건부 쓰기 `If-None-Match: *` 가 신규 키에 `200`, 같은 키 재요청에 `412 PreconditionFailed`).

`minio` + `minio-init` 조합 자체도 2026-09-21 로컬에서 실제로 기동해 확인했다 — 컨테이너
healthy, 버킷 생성 후 `private` 설정, 같은 네트워크에서 객체 쓰기·목록·삭제 성공.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 팀원 개인 AWS 계정 + 정적 Access Key | 카드 등록 필요, 개인이 요금 책임, 운영 서버에 장기 정적 Secret 상주 |
| 로컬 파일시스템 어댑터 신규 구현 | 새 어댑터·새 테스트·새 분기. MinIO 재사용이면 코드 0 줄 |
| Import 기능 운영 비활성화 | 요구사항 후퇴 (CLAUDE.md §10) |

## 4. 구현 범위

### 4-1. `docker-compose.prod.yml`

- `minio` 서비스 추가
  - 이미지는 로컬과 같은 고정 태그 `quay.io/minio/minio:RELEASE.2025-04-22T22-12-26Z`
  - **`ports:` 를 두지 않는다** — NFR-009/NFR-010. `private-network` 안에서 `minio:9000` 으로만 접근
  - Console(9001) 도 노출하지 않는다
  - `minio-data` named volume (볼륨 없이 올리면 컨테이너 재생성마다 원본 전부 소실)
  - `mem_limit: 384m`, healthcheck, `restart: unless-stopped`
- `minio-init` 서비스 추가 — 버킷 1회 생성 + `mc anonymous set none` (NFR-027 Private)
- `minio-data` volume 선언 추가
- `x-financial-integration-env` 수정
  - `S3_ENDPOINT: http://minio:9000`
  - `S3_PATH_STYLE_ACCESS: "true"` (MinIO 는 virtual-host 스타일을 쓰지 않는다)
  - `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` 전달, **`:?` 로 필수화**
  - `S3_BUCKET_NAME` 기본값 `apseogage-import`
- `financial-service` / `financial-batch` 에
  `depends_on: minio-init: {condition: service_completed_successfully}` 추가
- 머리말 주석(`MinIO 없음 — 실제 S3 + IAM Role 사용`) 정정

자격증명을 `:?` 로 필수화하는 이유: 빈 값으로 조용히 떠서 **런타임에 503 을 내는 지금 상태를
반복하지 않기 위해서**다. 값이 없으면 기동 단계에서 즉시 멈춘다.

### 4-2. `infra/deploy.sh`

`EXPECTED_CONTAINERS` 를 **11 → 12** 로 올린다. `minio` 가 healthcheck 를 가진 상시 컨테이너로
하나 늘어난다. `minio-init` 은 완료 후 종료하므로 `(healthy)` 집계에 잡히지 않는다.

비교는 기존대로 `-ge` 를 유지한다 (Server B 를 켠 13 컨테이너 상태에서도 통과해야 한다).

### 4-3. 문서

| 파일 | 내용 |
|---|---|
| `.env.example` | Object Storage 절 주석을 현실에 맞게 재작성 |
| `docs/APSEOGAGE_PROJECT_SETUP_CHECKLIST.md` | `IAM Role` 전제 항목 정정 |
| `docs/environment/EC2-배포-런북.md` | `.env` 필수 항목에 MinIO 자격증명 추가, 컨테이너 수 12 반영 |

### 4-4. 범위 밖 (건드리지 않는다)

- 애플리케이션 코드 전부
- `docker-compose.local.yml` (이미 정상 동작)
- Nginx 설정 (MinIO 를 외부로 프록시하지 않는다)
- `scripts/dev.sh` / `dev.ps1` 의 호스트 실행 시 S3 환경변수 누락 — **별건.** §7 참조

## 5. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | `financial-service`, `financial-batch` (환경변수만) |
| 무영향 | Gateway / Auth / Simulation / AI / Notification |
| 상시 컨테이너 | 11 → **12** (+ 1 회성 `minio-init`) |
| 메모리 | 5,440m → **5,824m** (실측 여유 10.8GB) |
| 디스크 | 업로드 원본이 EC2 디스크 사용. 현재 여유 53G / 309G (83% 사용 중) |
| 호스트 노출 포트 | **변화 없음** (Nginx 80/443 만) |
| DB Schema · Kafka Topic · API 계약 | 변경 없음 |
| 운영 `.env` 신규 필요값 | `S3_BUCKET_NAME`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` |

## 6. 검증

### 6-1. 배포 전 (로컬에서 실행)

```bash
# 운영 Compose 문법·치환
docker compose -f docker-compose.prod.yml --env-file <dummy>.env config

# 호스트 노출 포트가 80/443 뿐인지 (9000/9001 이 나오면 실패)
docker compose -f docker-compose.prod.yml --env-file <dummy>.env config | grep -n "published"

# 자격증명 누락 시 fail-fast 하는지 (0 이 아닌 종료코드여야 한다)
docker compose -f docker-compose.prod.yml --env-file <no-creds>.env config; echo "exit=$?"

# 로컬 Compose 회귀 없음
docker compose -f docker-compose.local.yml config >/dev/null && echo local-ok
```

### 6-2. 배포 후 (EC2 에서 실행)

```bash
# 1. 컨테이너 12 개가 healthy
docker compose ps

# 2. financial 컨테이너가 MinIO 를 보고 있는지
docker exec apseogage-financial-service-1 env | grep -E '^S3_'
#    기대: S3_BUCKET_NAME=apseogage-import / S3_ENDPOINT=http://minio:9000 / S3_PATH_STYLE_ACCESS=true

# 3. 버킷 생성 확인
#    minio 컨테이너 안의 `mc ls local/` 은 쓰지 않는다 — 그 alias 에는 자격증명이 없어
#    healthcheck(`mc ready local`)에는 쓰이지만 목록 조회는 Access Denied 다 (2026-09-21 실측).
docker logs apseogage-minio-init          # → "Bucket created successfully" / "bucket ready"

#    다시 확인이 필요하면 같은 네트워크에 1회성 mc 컨테이너를 띄운다.
docker run --rm --network apseogage_private-network --entrypoint sh \
  quay.io/minio/mc:RELEASE.2025-04-16T18-13-26Z \
  -c 'mc alias set t http://minio:9000 "$KEY" "$SECRET" >/dev/null && mc ls t/'

# 4. MinIO 가 외부에서 안 보이는지 (연결 거부여야 정상)
curl -m 5 http://j15a308.p.ssafy.io:9000 ; echo "exit=$?"

# 5. 실제 Import 업로드 1 건 → 503 이 아닌 정상 응답
```

### 6-3. 테스트를 작성하지 않는 항목과 이유

인프라 구성 변경이라 애플리케이션 단위 테스트 대상이 아니다. `S3ImportObjectStorage` 의 동작은
기존 테스트가 이미 덮고 있고 이번 변경으로 코드가 바뀌지 않는다. 구성의 정합성은 §6-1 의
`docker compose config` 와 §6-2 의 실기동 확인으로 검증한다.

## 7. 남는 문제 (이번 Spec 범위 밖)

1. **NFR-029 업로드 파일 백업·복구 절차 없음.** `infra/` 에 백업 스크립트가 존재하지 않는다.
   이번 변경으로 새로 깨지는 것은 아니지만, 원본이 EC2 디스크에 놓이면서 실질 위험이 된다.
   MinIO 는 단일 노드라 디스크·인스턴스 장애 시 원본이 소실된다.
   완화: 원본은 재업로드 가능한 입력물이고, 파싱 결과는 PostgreSQL 에 있다.

2. **`scripts/dev.sh` / `dev.ps1` 이 호스트 실행 앱에 S3 환경변수를 넘기지 않는다.**
   `SPRING_PROFILES_ACTIVE` 만 호스트용(`local`)으로 덮어쓰고 `S3_ENDPOINT` 는 컨테이너용
   (`http://minio:9000`) 그대로 둔다. IDE·`dev.sh` 로 Financial 을 띄우면 업로드가 503 이다.
   컨테이너로 띄우면(`--profile all`) 정상이다.

3. **NFR-027 "최소 권한" 의 해석.** MinIO 는 root 자격증명 하나만 사용하며 IAM 수준의
   세분화된 권한이 없다. Private network 미노출 + 익명 접근 차단으로 충족한 것으로 본다.
