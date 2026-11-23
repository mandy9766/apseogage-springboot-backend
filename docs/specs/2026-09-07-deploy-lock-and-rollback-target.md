# 배포 동시 실행 차단과 롤백 대상 보존 정정

작성일: 2026-09-07
Jira: S15P21A308-NN (Sprint N) — 이슈 미발급, 발급 후 갱신

근거 Requirement:
- NFR-029 — PostgreSQL과 업로드 파일의 백업·복구 절차를 제공해야 한다. 인수: **복원 리허설 성공** (Highest)

> 락 자체에 직접 대응하는 Requirement는 없다. `729ad7f`("동시 배포 차단 + Nginx 보안 헤더")에서
> 팀이 이미 채택한 안전장치이고, 이 Spec은 **그 안전장치가 실제로 동작하지 않는다는 결함**을 고친다.
> 롤백 대상 보존은 NFR-029의 "복구 절차"가 실제로 복구를 수행할 수 있어야 한다는 요구에 걸린다.

관련 API:
- 없음

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-07-deploy-topology-v53.md` (`deploy.sh`의 `EXPECTED_CONTAINERS`·`HEALTH_TIMEOUT`을 마지막으로 바꾼 Spec)

요구사항과 차이:
- 없음

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

2026-09-07 v53 배포 중 실측한 결함 3건을 고친다. 셋 다 **배포 실패 시 복구 경로**에 관한 것이다.

### 결함 1 — flock이 Jenkins ↔ SSH 사이를 막지 못한다

`infra/deploy.sh:37`은 `/var/lock/apseogage-deploy.lock`을 잡는다.
Jenkins는 이 스크립트를 **`jenkins` 컨테이너 안에서** 실행하고, 그 컨테이너의 마운트는 4개다.

```
/home/ubuntu/jenkins-data -> /var/jenkins_home
/var/run/docker.sock      -> /var/run/docker.sock
/home/ubuntu/.apseogage   -> /home/ubuntu/.apseogage
/home/ubuntu/apseogage    -> /home/ubuntu/apseogage
```

`/var/lock`이 없다. 즉 컨테이너 안의 `/var/lock/apseogage-deploy.lock`과 호스트의 같은 경로는
**서로 다른 파일**이고, 두 배포는 각자 자기 락을 잡고 나란히 진행한다.

`729ad7f`의 주석은 "사람이 SSH로 이 스크립트를 직접 실행하는 경로는 막혀 있지 않았다"고 적었는데,
정작 그 경로를 막지 못한다. Jenkins끼리는 `disableConcurrentBuilds()`가 막으므로
**이 락이 존재하는 유일한 이유가 Jenkins ↔ SSH 조합인데, 그게 안 된다.**

실측(2026-09-07 UTC):

| 시각 | Jenkins #22 | SSH (수동 v53 절차) |
|---|---|---|
| 07:24 | CI 통과 → 배포 시작 | |
| 07:30 | `up -d` | |
| 07:32 | Health 판정 시작 (`8/11` → `10/11`) | |
| 07:35 | (계속 폴링) | **`down -v`** — 스택을 지움 |
| 07:36 | (계속 폴링) | `deploy.sh` 시작 |
| 07:39:07 | **420s 초과 → FAILURE** | |
| 07:39:48 | | **배포 성공** |

락이 동작했다면 07:36의 수동 배포가 거절됐거나 07:24의 Jenkins 배포가 거절됐다.

### 결함 2 — 같은 커밋 재배포가 롤백 대상을 덮어쓴다

```bash
TARGET="${1:-$(git rev-parse --short HEAD)}"
PREVIOUS="$(cat "$CURRENT_FILE" 2>/dev/null || echo "")"
...
echo "$TARGET"   > "$CURRENT_FILE"
[ -n "$PREVIOUS" ] && echo "$PREVIOUS" > "$PREVIOUS_FILE"
```

`TARGET == PREVIOUS`(같은 커밋 재배포)면 `PREVIOUS_VERSION`에 `CURRENT_VERSION`과 **같은 값**이 들어간다.
실측 결과가 그렇다.

```
CURRENT_VERSION  = 5c7a0ce
PREVIOUS_VERSION = 5c7a0ce
```

이 상태에서 다음 배포가 실패하면 `deploy.sh`는 "이전 버전으로 되돌리기"를 수행하는데,
그 이전 버전이 지금 버전과 같아서 **아무것도 되돌리지 않는다.** 자동 롤백이 조용히 무력화된다.

같은 커밋 재배포는 예외 상황이 아니다 — 배포가 실패해 다시 누르거나, 오늘처럼
수동 절차 뒤에 Jenkins가 확인 삼아 한 번 더 도는 경로에서 일상적으로 발생한다.

### 결함 3 — 런북에 "수동 절차 전 Jenkins 정지" 안내가 없다

`docs/environment/EC2-배포-런북.md` §3-4는 `down -v`를 포함한 1회성 수동 절차다.
그런데 이 절차를 하는 시점은 **Develop 머지 직후**이고, 그때 Jenkins도 같은 커밋을 배포하려 한다.
결함 1을 고쳐도 Jenkins 빌드가 빨간불로 뜨는 것은 그대로이므로, 절차에 명시해야 한다.

## 구현 범위

1. **락 파일을 공유 경로로 옮긴다** — `infra/deploy.sh`
   - `/var/lock/apseogage-deploy.lock` → `/home/ubuntu/.apseogage/deploy.lock`
   - 이 디렉터리는 상태 파일(`CURRENT_VERSION` 등)이 이미 있는 곳이고 Jenkins 컨테이너에
     bind mount돼 있다. 양쪽이 이미 같은 파일로 상태를 주고받고 있으므로 **새 마운트가 필요 없다.**
   - 락 획득 전에 `mkdir -p` 한다. 신규 서버에는 이 디렉터리가 없다.
   - 주석에 **왜 `/var/lock`이 아닌지**를 남긴다. 그게 없으면 다음 사람이 "표준 경로"로 되돌린다.

2. **롤백 대상을 보존하고, 실제로 쓴다** — `infra/deploy.sh`
   - `TARGET != PREVIOUS` 일 때만 `PREVIOUS_FILE`을 갱신한다
   - 같은 커밋 재배포임을 배포 시작 시 로그로 알린다
   - **되돌릴 버전을 `ROLLBACK_TO` 로 한 곳에서 정한다.** 보존만 하고 쓰지 않으면 변경이
     무의미하다 — 기존 코드는 롤백 대상이 `PREVIOUS`(= `CURRENT_VERSION`)라서, 같은 커밋
     재배포가 실패하면 **방금 Health 를 통과하지 못한 그 버전으로 되돌리려 한다.**
     `TARGET == PREVIOUS` 면 `PREVIOUS_FILE`(한 세대 더 뒤)을 쓴다
   - 실패 경로가 **두 개**(`compose up` 실패 · Health 실패)이므로 `ROLLBACK_TO` 를 상단에서
     한 번 계산해 양쪽이 같이 쓴다. 각자 계산하면 한쪽만 고쳐지고 다른 쪽이 남는다
   - **자동 롤백 시 `PREVIOUS_FILE` 을 덮어쓰지 않는다.** 기존 코드는
     `echo "$PREVIOUS" > "$PREVIOUS_FILE"` 로 롤백 직후 `CURRENT == PREVIOUS` 를 만들어,
     성공 경로에서 막은 붕괴를 실패 경로에서 그대로 재현했다
   - 배포·롤백 성공 시 `롤백 대상 : <sha>` 를 로그로 남긴다. `없음` 이면 다음 실패는
     수동 개입이라는 뜻이 로그에 보여야 한다

3. **런북에 Jenkins 정지 안내** — `docs/environment/EC2-배포-런북.md`
   - §3-4 시작부에 Jenkins 잡을 멈추고 절차를 수행한 뒤 다시 켜는 순서를 넣는다
   - §4-3-1(자동 롤백)에 **자동 롤백이 안 되는 3가지**를 표로 명시한다 — 첫 배포 /
     되돌릴 이미지 부재 / 같은 커밋 재배포 실패. `CURRENT_VERSION`·`PREVIOUS_VERSION`
     두 파일의 관계도 함께 적는다

## 제외 범위

- **`deploy.sh`가 `down -v`를 수행하게 만드는 것.** 볼륨 삭제는 되돌릴 수 없고, 자동 배포 경로에
  두면 사고가 난다. DB 역할·계정 변경이 필요한 배포는 계속 런북 §3-4의 수동 절차로 한다.
- **Jenkins 잡을 스크립트가 자동으로 멈추는 것.** Jenkins API 토큰을 `deploy.sh`에 넣어야 하고
  (CLAUDE.md §9 — Secret을 늘린다), 사람이 하는 1회성 절차라 자동화 이득이 없다.
- **`disableConcurrentBuilds()` 변경.** Jenkins끼리는 이미 막혀 있다.
- **Jenkins 컨테이너 마운트 추가.** `/var/lock`을 마운트하는 대안도 있으나, 이미 공유 중인
  디렉터리를 쓰면 컨테이너 재생성이 필요 없다. 배포 스크립트만 고쳐서 끝낸다.
- **`PREVIOUS_VERSION`을 여러 세대로 쌓는 것(스택).** 지금 필요한 것은 1세대 롤백이고,
  옛 이미지 보존 정책(`build-images.sh`의 태그 유지)이 그 이상을 보장하지 않는다.

## 핵심 설계

### 락 경로를 `$STATE_DIR`로 두는 이유

상호 배제는 **두 프로세스가 같은 inode를 보는 것**으로만 성립한다.
`deploy.sh`가 이미 `/home/ubuntu/.apseogage/CURRENT_VERSION`을 통해 Jenkins와 상태를 공유하고 있으므로,
그 디렉터리는 **정의상 양쪽이 같은 inode를 보는 곳**이다. 락을 여기 두면 마운트 설정에 의존하지 않는다.

`/var/lock`을 Jenkins 컨테이너에 마운트하는 대안은 컨테이너 재생성이 필요하고,
Jenkins를 다시 만들 때 그 마운트를 빠뜨리면 **경고 없이 다시 무력화된다.**
락 파일이 상태 파일 옆에 있으면 그런 실수가 구조적으로 불가능하다.

`flock`은 파일 잠금이므로 NFS가 아닌 bind mount에서는 정상 동작한다.

### 락 경로 변경 자체는 1회 무보호 구간을 만든다

구 경로를 잡고 있는 배포와 신 경로를 잡는 배포는 서로를 못 본다.
따라서 **이 변경을 배포하는 그 1회는 여전히 동시 실행이 가능하다.**
피할 방법이 없으므로(양쪽 경로를 다 잡는 과도기 코드는 복잡도만 늘린다) 런북에 적고 넘어간다.
배포가 없는 시점에 적용하면 실질 위험은 0이다.

### 롤백 대상 보존 조건

`TARGET != PREVIOUS` 하나만 본다. 더 정교한 규칙(예: N세대 스택)은 옛 이미지 보존 정책이
뒷받침하지 않으므로 만들지 않는다.

같은 커밋 재배포에서 `PREVIOUS_FILE`을 **건너뛰는** 것이지 지우는 것이 아니다.
따라서 재배포를 여러 번 해도 롤백 대상은 마지막으로 실제 버전이 바뀐 시점의 값으로 남는다.

### 멱등성·동시성·트랜잭션

- 멱등성: `mkdir -p`와 상태 파일 쓰기 모두 멱등하다. 스크립트를 여러 번 돌려도 같은 결과다
- 동시성: 이 Spec의 본체다. `flock -n`은 대기하지 않고 거절하므로 배포가 큐에 쌓이지 않는다
- 트랜잭션: DB 트랜잭션은 관여하지 않는다

## API 영향

없음.

## DB 영향

없음. 스키마·Migration·DB 계정을 건드리지 않는다.

## Event 영향

없음.

## 예외 상황

| 상황 | 동작 |
|---|---|
| `/home/ubuntu/.apseogage`가 없다 (신규 서버) | `mkdir -p`가 만든다. 실패하면 `exec 200>`가 에러를 내고 스크립트가 멈춘다 |
| `flock` 명령이 없다 (Git Bash 등) | 기존과 같이 **경고만 내고 진행**한다. 락 없이라도 배포는 되어야 한다 |
| 다른 배포가 진행 중 | `flock -n` 즉시 실패 → `exit 1`. 어느 쪽이 잡고 있는지 확인 명령을 함께 출력한다 |
| 첫 배포 (`CURRENT_VERSION` 없음) | `PREVIOUS`가 빈 값 → `PREVIOUS_FILE`을 쓰지 않는다 (기존 동작 유지) |
| 같은 커밋 재배포 | `PREVIOUS_FILE`을 갱신하지 않고, 그 사실을 로그로 알린다 |
| 락 파일이 남아 있는데 프로세스가 죽었다 | `flock`은 fd를 닫으면 자동 해제된다. 프로세스가 죽으면 커널이 해제한다 — stale lock이 남지 않는다 |

## 테스트 기준

### 정상 흐름

1. `bash -n infra/deploy.sh` — 문법 통과
2. **락 상호 배제 실검증** — 호스트에서 락을 잡은 상태로 Jenkins 컨테이너에서 같은 락을 시도한다
   ```bash
   # 호스트
   exec 200>/home/ubuntu/.apseogage/deploy.lock && flock -n 200 && echo "호스트 획득"
   # 다른 셸에서
   docker exec jenkins sh -c 'exec 200>/home/ubuntu/.apseogage/deploy.lock; flock -n 200 && echo "컨테이너 획득(실패해야 정상)" || echo "거절됨 — 정상"'
   ```
   → **`거절됨 — 정상`** 이 나와야 한다. 변경 전에는 `컨테이너 획득`이 나온다 (결함 재현)
3. **롤백 대상 보존** — 같은 태그로 재배포하고 상태 파일을 확인한다
   → `CURRENT_VERSION == PREVIOUS_VERSION` 이 **되지 않아야** 한다
4. 실제 재배포 1회 — 11개 이상 healthy, Gateway 집계 UP, `FAILED_VERSION` 미생성

### 실패 흐름

1. 배포 중 다른 배포 시도 → `ERROR: 다른 배포가 진행 중이다` 로 즉시 거절, `exit 1`.
   **진행 중인 배포는 영향을 받지 않는다**
2. `flock` 미설치 환경 → `WARNING` 출력 후 배포 계속. 배포가 락 때문에 막히지 않는다
3. 같은 커밋 재배포 뒤 다음 배포가 Health 실패 → 자동 롤백이 **실제로 다른 버전으로** 되돌아간다
   (변경 전에는 같은 버전으로 되돌려 무의미했다)

### 주요 Edge Case

- `deploy.sh <sha>` 로 수동 롤백할 때 `TARGET`이 `PREVIOUS`와 같은 경우 → 갱신 건너뛰고 로그로 알림
- 락 파일 소유자가 다른 uid로 만들어진 경우 → 상태 파일이 이미 `ubuntu:ubuntu`로 양쪽에서
  쓰이고 있으므로 같은 uid다. 그렇지 않게 되면 `exec 200>`가 권한 오류로 즉시 실패해
  **조용히 무력화되지 않는다** (현재 결함과 반대 방향)
- 락 획득 후 `cd` 실패 등으로 조기 종료 → fd 닫힘과 함께 락 해제

### 완료 판정

- 위 정상 흐름 4개, 실패 흐름 3개 전부 통과
- `docs/environment/EC2-배포-런북.md` §3-4에 Jenkins 정지·재개 순서가 있고, §4-3-1에
  롤백 대상이 없는 두 경우(첫 배포·같은 커밋 재배포)가 적혀 있다
