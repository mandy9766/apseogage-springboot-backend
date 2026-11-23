# CI 가이드

> **CI 가 빨간 X 로 떴을 때 뭘 보면 되는지**를 정리한 문서입니다.
> 파이프라인 정의는 저장소 루트의 `.gitlab-ci.yml` 하나입니다.
>
> ⚠ **2026-09-01 변경**: CI 는 이제 **머지된 뒤 `Develop` 에서만** 돕니다.
> MR 화면에는 파이프라인이 뜨지 않습니다. 자세한 이유는 아래 "언제 도는가".

---

## CI 가 하는 일

`Develop` 에 머지되면, GitLab 이 우리 코드를 받아서 **테스트를 대신 돌려봅니다.**

왜 필요하냐면 — 사람은 "내가 고친 부분"만 확인합니다. 내가 고친 코드가 **남의 코드를 깼는지**는
전체 테스트를 돌려보기 전엔 모릅니다. 그런데 매번 전체를 돌리는 사람은 없습니다.

그래서 기계에게 시킵니다. 그게 CI 입니다.

요구사항 문서의 `NFR-026` 은 이렇게 쓰여 있습니다.

| ID | 항목 | 검증 방법 |
|---|---|---|
| NFR-026 | 핵심 계산·제약·AI Schema 에 자동 테스트가 있어야 한다 | **CI 통과** |

즉 CI 는 "있으면 좋은 것"이 아니라 요구사항의 **합격 기준 그 자체**입니다.

---

## 지금 CI 가 검사하는 것

파이프라인에는 job 이 5개 있습니다. **바뀐 영역의 job 만** 생성되고, Runner 설정상 **2개씩 병렬**로 돕니다.
하나가 실패해도 나머지는 끝까지 돌기 때문에 "프론트만 깨진 건지, 전부 깨진 건지"를 한 번에 알 수 있습니다.

| job | 검사 내용 | 개수 | 언제 도나 |
|---|---|---|---|
| **backend** | `./gradlew test` — 단위 + 통합 테스트 | 177개 | `backend/**` 등이 바뀌면 |
| **frontend** | `npm ci` → 타입검사 → 린트 → 테스트 → 빌드 | 21개 | `frontend/**` 가 바뀌면 |
| **ai** | `uv sync --frozen` → `pytest` | 2개 | `ai/**` 가 바뀌면 |
| **compose** | `docker compose config` — local / prod 양쪽 | 2개 파일 | compose·`infra/**`·`.env.example` 이 바뀌면 |
| **contract** | API 명세 ↔ 프론트 타입 드리프트 | 1개 | backend 와 같은 조건 (backend artifact 를 씀) |

### backend 안에는 이런 것들이 들어 있습니다

| 종류 | 뭘 막는가 |
|---|---|
| ArchUnit 규칙 | Scenario 가 Financial 스키마를 직접 조회하는 것 같은 **아키텍처 경계 위반** |
| 공통 에러 응답 | 컨트롤러마다 다른 형식으로 오류를 내는 것 (API 공통규약 §8.1) |
| 엔진 결정론 | 같은 입력인데 결과가 달라지는 것 (`NFR-001`) |
| 멱등성 | 같은 이벤트를 두 번 처리해서 금액이 두 배가 되는 것 (`NFR-003`) |
| Flyway 마이그레이션 | 마이그레이션 SQL 이 실제로 안 도는 것 |

---

## 언제 도는가

```
Develop 에 머지됐을 때        →  돈다
MR 을 열거나 push 했을 때     →  안 돈다
개인 브랜치에 push            →  안 돈다
```

**MR 단계에서는 아무것도 돌지 않습니다.** 머지하고 나서 결과를 봅니다.

이 팀은 MR 파이프라인 결과를 기다리지 않고 머지하기 때문에
(`Pipelines must succeed` 가 꺼져 있습니다), 결과가 나오기도 전에 무의미해지는
파이프라인이 Runner 를 25분씩 잡아먹고 있었습니다.

연달아 머지하면 앞의 파이프라인은 **자동으로 취소되고 마지막 것만** 돕니다.
5번 연속 머지해도 검사는 한 번입니다.

### 그래서 실패를 언제 아나

머지한 뒤입니다. `Develop` 이 잠시 빨간불일 수 있습니다.

**운영은 안전합니다.** 배포는 `infra/deploy.sh` 가 따로 하고,
컴파일이 깨지면 이미지 빌드 단계에서 멈춰 배포 자체를 하지 않으며,
기동이 안 되면 Health 판정 후 이전 버전으로 자동 롤백합니다.

고치는 방법은 **되돌리기(revert)가 아니라 정방향 수정**입니다.
고친 커밋을 머지하면 그 시점의 `Develop` 전체를 기준으로 CI 가 새로 돕니다.

---

## 빨간 X 가 떴을 때

### 1. 어떤 job 이 실패했는지 먼저 봅니다

MR 화면 하단에 job 이름이 뜹니다. 이름만 봐도 범위가 좁혀집니다.

### 2. backend 라면 — 로그를 먼저 뒤지지 마세요

MR 화면에 **실패한 테스트 이름이 직접 표시됩니다.** (`Tests` 탭)
JUnit 리포트를 아티팩트로 올려두기 때문입니다.

로컬에서 그 테스트만 다시 돌려봅니다.

```bash
./gradlew :simulation-service:test --tests '*MoneyTest'
```

### 3. frontend 라면 — 어느 스텝인지 봅니다

| 실패 스텝 | 의미 |
|---|---|
| `npm ci` | `package-lock.json` 이 `package.json` 과 안 맞습니다. `npm install` 후 lock 파일도 커밋했는지 확인 |
| `npm run typecheck` | **타입 에러입니다.** `vite build` 는 타입 에러를 무시하고 성공하기 때문에 이 스텝을 따로 둡니다 |
| `npm run lint` | oxlint 규칙 위반 |
| `npm test` | vitest 실패 |
| `npm run build` | 번들 단계 실패 (여기까지 왔다면 타입은 통과한 것) |

### 4. ai 라면

`uv sync --frozen` 실패는 대개 **`pyproject.toml` 을 고치고 `uv.lock` 을 같이 커밋하지 않은 경우**입니다.
로컬에서 `uv lock` 후 두 파일을 같이 커밋합니다.

### 5. compose 라면 — 십중팔구 `.env.example`

이 job 의 진짜 목적은 YAML 문법 검사가 아니라 **`.env.example` 이 최신인지** 확인하는 것입니다.

`docker-compose.*.yml` 에 새 환경변수를 추가했는데 `.env.example` 에 안 적으면 여기서 실패합니다.
그대로 두면 팀원은 clone 하고 기동할 때가 되어서야 그 사실을 알게 됩니다.

**compose 에 환경변수를 추가했으면 `.env.example` 에도 반드시 같은 키를 추가하세요.**

로컬에서 CI 와 똑같이 재현하는 법:

```bash
cp .env.example .env.ci
sed -i 's/^\([A-Z_][A-Z0-9_]*\)=$/\1=ci-placeholder/' .env.ci
docker compose --env-file .env.ci -f docker-compose.local.yml config -q
docker compose --env-file .env.ci -f docker-compose.prod.yml config -q
```

(`.env.ci` 는 `.gitignore` 의 `.env.*` 규칙에 걸려 커밋되지 않습니다)

---

## 올리기 전에 로컬에서 미리 돌리기

CI 를 기다리는 것보다 빠릅니다. CI 와 **같은 명령**입니다.

```bash
# backend  (약 50초)
./gradlew test

# frontend
cd frontend && npm ci && npm run typecheck && npm run lint && npm test && npm run build

# ai
cd ai/ai-service && uv sync --frozen && uv run pytest
```

backend 통합 테스트는 Testcontainers 가 PostgreSQL / Kafka 컨테이너를 띄우므로
**Docker Desktop 이 켜져 있어야** 합니다.

---

## 실패한 CI 를 통과시키는 방법

**테스트를 고치지 말고 코드를 고칩니다.**

특히 계산 결과가 안 맞아서 실패했을 때, 기대값을 실제값으로 바꿔서 통과시키면 안 됩니다.
그 테스트들은 `NFR-001`(결정론) · `NFR-002`(골든 데이터셋) · `NFR-003`(멱등성)을 지키려고 있는 것이고,
**금액이 조용히 틀어지는 것을 막는 마지막 방어선**입니다.

값을 바꿔야 할 정당한 이유가 있다면 MR 설명에 그 이유를 적습니다.

---

## CI 가 실패하면 배포되지 않습니다 (2026-09-02 추가)

**머지는 예전처럼 바로 됩니다.** 대신 배포가 CI 결과를 기다립니다.

```
머지 → Develop
        ├─ GitLab CI  (검증)
        └─ Jenkins    ── CI 결과 조회 ──> 통과일 때만 배포
```

Jenkins 가 `소스 갱신` 뒤 `CI 검증` 스테이지에서 그 커밋의 파이프라인 상태를 GitLab API 로
확인합니다. 상태별 동작은 이렇습니다.

| CI 상태 | Jenkins |
|---|---|
| `success` | 배포 진행 |
| `running` · `pending` | 끝날 때까지 대기 (최대 30분) |
| `failed` | **배포 안 함. Jenkins 빨간불** |
| `canceled` · `skipped` | 이 빌드는 넘김 (더 새 커밋이 온다는 뜻) |
| 파이프라인 없음 | 3분 기다린 뒤 경고와 함께 배포 (노란불) |

**머지 직후 배포가 바로 안 나가는 것이 정상입니다.** CI 가 끝나야 시작합니다.

`canceled` 를 실패로 치지 않는 이유는 위 "연달아 머지하면" 과 같습니다 — 앞 파이프라인이
취소된 것은 더 새로운 커밋이 있다는 뜻이고, 그 커밋을 다음 폴링이 배포합니다.

"파이프라인 없음" 은 문서만 고친 커밋에서 나옵니다. 잡이 전부 `rules:changes` 라
걸리는 파일이 없으면 파이프라인 자체가 만들어지지 않습니다. 이때 배포를 막으면
문서 수정이 영영 반영되지 않으므로, 경고만 남기고 진행합니다.

> 이 검증에는 `read_api` 스코프를 가진 Access Token 이 필요합니다.
> Jenkins Credential `gitlab-api-token` 으로 등록돼 있습니다 (EC2 배포 런북 §7-5).
> 기존 `gitlab-deploy-token` 은 Deploy Token 이라 API 를 호출할 수 없습니다.

---

## 아직 안 하는 것

| 항목 | 언제 |
|---|---|
| 이미지 빌드 · Registry Push · 배포 | Phase 7 (CD) |
| 골든 데이터셋 테스트 (`NFR-002`) | 데이터셋 확정 후 |
| AI ↔ Engine 교차검증 (`NFR-005`) | AI 설명 생성 경로 구현 후 |
| API 계약 드리프트 검사 | CI 에서 gateway-api 를 띄워 `/v3/api-docs` 를 뽑을 수 있게 된 후 |

**커버리지 게이트는 넣지 않습니다.** 요구사항에 없고, 스켈레톤 단계의 커버리지 임계값은
의미 없는 숫자 맞추기를 유발합니다.

---

## Runner 관련 (관리자용)

### 언제 도는가 — **머지된 뒤 Develop 에서만** (2026-09-01 변경)

MR 파이프라인은 돌지 않습니다. MR 을 올리거나 브랜치에 push 해도 아무것도 안 돕니다.
**`Develop` 에 머지된 뒤에 한 번** 돕니다.

왜 그렇게 했나:

- 이 팀은 MR 파이프라인 결과를 기다리지 않고 머지합니다
  (`Settings > Merge requests` 의 `Pipelines must succeed` 가 꺼져 있습니다).
  결과가 나오기도 전에 무의미해지는 파이프라인이 Runner 를 25분씩 잡아먹고 있었습니다
- 모든 파이프라인이 `Develop` 하나의 ref 가 되면서
  `Auto-cancel redundant pipelines` 가 완전히 작동합니다 —
  연달아 머지하면 앞의 파이프라인이 전부 취소되고 마지막 것만 남습니다.
  MR 파이프라인은 ref 가 달라 취소 대상이 아니었습니다

**대가**: MR 화면에 파이프라인이 뜨지 않고, 실패를 머지 후에 알게 됩니다.
`Develop` 이 잠시 빨간불일 수 있습니다. 운영은 `infra/deploy.sh` 의 Health 판정과
자동 롤백이 지키므로 배포까지 나가지는 않습니다.

**되돌리는 법** (팀원이 늘거나 시연을 준비할 때):
`.gitlab-ci.yml` 의 `workflow:rules` 에
`- if: $CI_PIPELINE_SOURCE == "merge_request_event"` 를 되살리고
`Pipelines must succeed` 를 켭니다.

### 바뀐 영역만 검사합니다

`rules:changes` 로 job 별 실행 조건을 걸었습니다.
README 오타 하나에 통합테스트 177개가 도는 일을 막습니다.

| 고친 것 | 도는 job |
|---|---|
| 문서만 | 없음 |
| `frontend/**` | frontend |
| `ai/**` | ai |
| `backend/**` | backend → contract |
| `infra/**`, compose, `.env.example` | compose |
| `.gitlab-ci.yml` | **전부** (파이프라인 정의 변경은 반드시 검증) |

> ⚠ **`contract` 의 조건은 `backend` 의 부분집합이어야 합니다.**
> `contract` 는 `backend` 의 artifact(`build/openapi.json`)를 받습니다.
> `backend` 가 skip 되면 artifact 가 없어 `contract` 가 실패합니다.
> 그래서 `frontend/src/api/**` 를 `backend` 목록에도 넣어두었습니다 —
> 생성 파일을 손으로 고친 경우에도 `backend` 가 같이 돌아야 드리프트 검사가 성립합니다.
> **`contract` 의 경로를 늘릴 때는 `backend` 에도 같이 넣으십시오.**

### backend job 은 Docker 가 필요합니다

Testcontainers 가 PostgreSQL / Kafka 컨테이너를 띄우기 때문에,
GitLab Runner 안에서 Docker 를 쓸 수 있어야 합니다 (`docker:28-dind` 서비스).

**dind 는 Runner 가 `privileged = true` 여야 동작합니다.**

### backend job 만 실패하고 로그에 Docker 연결 오류가 뜬다면

Runner 가 privileged 가 아니거나 dind 를 못 씁니다. 선택지는 둘입니다.

1. 팀 EC2 에 Runner 를 직접 등록한다 (`docker` executor + `privileged = true`)
2. backend job 을 **Docker 가 필요 없는 테스트만** 돌도록 축소한다

**현재 상태 (2026-09-01)**: 1번으로 해결했습니다. SSAFY GitLab 에는 이 프로젝트가 쓸 수 있는
Runner 가 하나도 없어서(Instance/Group/Project 전부 비어 있음) 팀 EC2 에 직접 등록했습니다.

```toml
# /home/ubuntu/gitlab-runner-config/config.toml
concurrent = 2                # job 2개 병렬. 3 은 하지 마십시오 (아래 참고)
[runners.docker]
  privileged = true           # dind 에 필요
  volumes = ["/cache"]        # 호스트 docker.sock 을 job 에 넣지 않습니다
```

> ⚠ **job 컨테이너에 `/var/run/docker.sock` 을 마운트하지 마십시오.**
> Testcontainers 가 호스트 데몬에 컨테이너를 만들어놓고 접속은 dind(`docker`)로 시도해
> `ConnectException` 이 납니다. 실제로 겪은 문제입니다.
> `.gitlab-ci.yml` 이 `docker:28-dind` 를 service 로 띄우고 `DOCKER_HOST=tcp://docker:2375` 를 쓰므로
> 소켓을 따로 넣을 이유가 없습니다. 보안상으로도 job 스크립트가 운영 컨테이너를 조작할 수 있게 됩니다.

**`concurrent` 는 2 까지만.** Runner 가 운영 서버와 같은 EC2 에 있습니다.

| | 메모리 |
|---|---|
| 운영 컨테이너 11개 | 5.4GB (`mem_limit` 합계) |
| backend job (Testcontainers 포함) | 약 3.3GB |
| frontend / ai / compose | 각 1GB 미만 |
| 전체 | 15GB |

같은 파이프라인의 job 2개가 동시에 돌면 약 9.2GB 로 여유가 있습니다.
3 으로 올리면 Jenkins 배포 빌드까지 겹칠 때 넘칩니다.

운영 컨테이너에는 `mem_limit` 이 걸려 있어 OOM Killer 는 제한 없는 CI job 을 먼저 죽입니다.
즉 자원이 모자라도 **운영이 아니라 CI 가 실패**합니다.

2번으로 축소해도 CI 는 여전히 의미가 있습니다.
ArchUnit 아키텍처 규칙, 공통 에러 응답 규약, 엔진 결정론 테스트는 전부 Docker 없이 돕니다.
즉 **경계 위반과 계산 회귀는 Runner 가 빈약해도 잡힙니다.**

### 캐시

`.gradle/caches/modules-2` (의존성 jar) 와 `.gradle/wrapper` 만 캐시합니다.

`.gradle/caches` 를 통째로 캐시하면 Gradle **build-cache** 까지 잡혀서
테스트가 `FROM-CACHE` 로 **실행되지 않고 통과 처리**됩니다.
CI 의 목적은 테스트를 실제로 돌리는 것이므로 그러면 안 됩니다.
