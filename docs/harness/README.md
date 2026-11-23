# 에이전트 하네스 — 쓰고 싶은 사람만

> **이건 팀 표준이 아니다.** 내가 이 저장소에서 Claude Code 를 돌릴 때 쓰는 설정이고,
> 괜찮으면 가져다 쓰라고 정리해 둔 문서다.
>
> 통째로 써도 되고, 일부만 떼어 써도 되고, 안 써도 된다.
> 안 쓴다고 MR 이 막히거나 리뷰에서 지적당하지 않는다. 각자 편한 방식으로 개발하면 된다.
>
> Codex 쓰는 사람은 **부록 A** 를 같이 본다.

---

## 개발 시 항상 확인할 기준 — 2026-09-08 사용자 지정

하네스 도구의 사용 여부와 별개로 아래 프로젝트 기준은 유지한다.

1. 개발 시작 전에 [현재 기준](../CURRENT_STATE.md)과 **[아키텍쳐_v2.html](../아키텍쳐_v2.html)** 원본을 읽는다. 사용자가 말한 `아키텍처_v2.html`의 실제 저장소 파일명은 `아키텍쳐_v2.html`이다.
2. **아키텍처는 수정하지 않는다.** 서비스 경계·외부 진입 경로·Private 영역·스키마 소유·통신 방식은 이 파일을 따른다. 코드에 맞춰 그림을 바꾸지 않는다.
   **프론트·디자인은 최종 프로토타입을 99% 그대로 따르는 방향이다.** 현재 원본은 `앞서가게 프로토타입 (오프라인).html`이다. 화면 구조·메뉴·배치·크기·간격·글꼴·색상·문구·상호작용을 먼저 대조하며, 별도 디자인 요청 없이 새 레이아웃·KPI 줄·보조 패널·장식 문구로 재해석하지 않는다. 사용자가 이후 승인한 프로토타입이 있으면 기준 경로를 함께 갱신한다. 상세 예외는 [최종 프로토타입 반영 기준](../PROTOTYPE_FINAL_ALIGNMENT.md)을 따른다.
3. 이번 작업과 관련된 요구사항(FR/NFR/BR·통합 정의서), API, ERD·스키마 소유권, Event 계약, 정책·Spec을 대조한다. 명확한 불일치나 누락은 구현과 함께 수정한다. 활성 Excel 원본이 별도로 관리되면 Markdown과 같이 맞춘다.
4. 기존 ID·다른 팀원 작업을 보존하고 변경된 계약의 소비자까지 확인한다. 과거 검증 기록·병합 완료 Spec은 덮어쓰지 않는다. 저장소 문서 수정은 실제 DB 마이그레이션·배포 완료를 뜻하지 않는다.
5. 그림 자체의 모순이나 확정되지 않은 결정을 임의로 해석하지 않는다. 충돌 위치와 영향만 기록하고 필요한 결정만 묻는다. 무관한 작업은 계속한다.
6. 완료 보고에는 바뀐 문서와 변경 이유, 수정하지 않은 문서의 이유, 검증 결과를 포함한다. **커밋·푸시·MR은 별도 요청이 있을 때만** 수행한다.

로컬 `AGENTS.md`/`.agents/README.md`에도 이 규칙을 연결한다. Claude 하네스를 사용한다면 기존 `CLAUDE.md`와 문서 라우팅에 이 절을 연결한다. 로컬 파일이 없다는 이유로 다른 사람의 하네스를 자동 생성·덮어쓰지 않는다.

### 페이지 구현과 실제 API 연동 — 2026-09-09 사용자 지정

**페이지를 구현할 때 관련 API가 이미 구현되어 사용 가능하면 같은 작업에서 바로 연결한다.** 프론트 이슈라는 이유만으로 샘플 화면에서 멈추거나, 이후 연동을 위해 같은 승인을 다시 받지 않는다.

**2026-09-10 사용자 추가 지시:** API를 구현할 때도 대응하는 프론트가 이미 있으면 같은 작업에서
실제 프론트 → Gateway → 내부 서비스 연결과 검증까지 수행한다. 현재 카드/시나리오 작업에도
적용한다. 필요한 선행 구현·계약은 먼저 최신 코드·원격 브랜치·Jira에서 직접 확인한다.
연결 가능한 기능을 Backend 완료만으로 넘기지 않으며, 미작성 권한 계약 등으로 막히면 정확한
의존성을 기록한다. 공통 클라이언트나 테스트 응답만 구현한 상태를 실제 연동 완료로 보고하지 않는다.

1. 최신 원격 Develop과 실제 Controller·서비스·Gateway 경로·인증/사업장 맥락·합의된 요청/응답/오류 계약을 함께 확인한다. 명세·DTO·내부 API·테스트 응답만 존재하는 것을 브라우저용 API 완성으로 판단하지 않는다. 오래된 ‘미구현’ 기록만 보고 미연동 상태를 유지하지 않는다.
2. 사용 가능한 API는 공통 API 클라이언트로 연결하고, 로딩·빈 결과·실패·재시도까지 구현한다. 프로토타입 UI는 유지하며 실제 요청 실패를 샘플 성공으로 대체하지 않는다.
3. Client → Nginx/Gateway → 내부 서비스 경계를 지킨다. Private API 직접 호출·인증 우회·임의 DTO 생성으로 연결을 가장하지 않는다. REVIEW 계약은 코드 존재만으로 READY 처리하지 않으며 실제 미합의 사항이 있으면 정확한 차이만 보고한다.
4. 요청/응답 매핑과 예외 테스트를 실행하고, 실행 가능한 로컬/테스트 API가 있으면 실제 통신도 확인한다. 테스트용 adapter 검증과 실제 HTTP 검증을 구분해 보고한다.
5. 막힌 부분만 이유와 관련 API/담당 업무를 남기고 독립적으로 연결 가능한 부분은 진행한다. 요구사항·API·Spec의 관련 기록도 맞춘다. 다른 담당자의 Backend 구현·배포·운영 데이터 변경·커밋/푸시·Jira 개발 상태 변경은 별도 권한 범위다.

### 커밋·푸시를 요청받았을 때

[커밋·푸시 및 MR 인계 절차](../conventions/COMMIT_PUSH_HANDOFF.md)를 따른다. **원격 최신화 확인 → 관련 검증 → 작업 브랜치 커밋·푸시 → 원격 SHA 확인 → MR 제목 및 본문 MD 하나 전달**이 기본 순서다. 로컬 하네스를 쓰지 않는 세션에서도 이 공유 문서를 확인할 수 있다. MR 생성·병합은 별도 요청 사항이며, 최신성을 이전 조회 기록만으로 단정하지 않는다.

현재 HTML의 `<title>`은 v54, 화면 제목은 v53으로 다르다. 버전 숫자만으로 선택하지 말고 위 파일의 실제 구성과 책임을 확인한다. 원본은 그대로 보존한다.

## 0. 이게 뭔가 (3분)

하네스는 **에이전트에게 미리 씌워두는 규칙 파일 묶음**이다. 매번 프롬프트에 "우리 서비스는 6개고 AI 는 금액 계산하면 안 되고…"를 길게 쓰는 대신, 저장소에 파일로 두고 에이전트가 알아서 읽게 한 것이다.

내가 만든 건 5종류다.

| 구성 | 위치 | 무엇인가 | 언제 읽히나 |
|---|---|---|---|
| **헌법** | `CLAUDE.md` | 프로젝트 규칙 14개. 서비스 경계·AI 경계·최소 변경·Secret 금지 | 매 세션 자동 |
| **모드** | `.claude/commands/` | `/plan` `/spec` `/develop` `/review` 슬래시 커맨드 4개 | 네가 칠 때만 |
| **Skill** | `.claude/skills/` | 도메인·기술별 상세 규칙 17개 (Kafka, DB, Redis, 보안, AI 경계 …) | 작업 성격에 맞는 것만 |
| **Subagent** | `.claude/agents/` | 리뷰어·분석가 역할 12개. `/review` 가 병렬로 띄운다 | `/review` 쓸 때만 |
| **규범** | `.claude/harness/` | 아키텍처·개발·테스트·리뷰 규칙 본문, 미해결 질문 기록 | Skill 이 가리킬 때 |

### 왜 만들었나

이 서비스는 자영업자의 **현금흐름을 계산해서 "언제 얼마가 부족한지"를 알려준다.** 그래서 프로젝트 제1원칙이 있다.

> **숫자 판정은 Backend, 의미 해석은 AI.**

에이전트가 이걸 모르면 "AI 가 잔액을 계산하는" 코드를 아무렇지 않게 짠다. 매번 설명하기 귀찮아서 파일로 뺀 게 시작이었고, 하다 보니 서비스 경계·스키마 소유권·테스트 규칙까지 붙었다.

### 씌우면 뭐가 달라지나

- 파일 고치기 **전에** 에이전트가 PRE-FLIGHT 6항목을 먼저 출력한다 (이해 / 가정 / 충돌 / 실패 시나리오 / 변경 파일 / 테스트).
- 요청 범위 밖 리팩터링·rename·포맷팅을 덜 한다.
- 요구사항 ID(`FR-*`)를 지어내지 않고 `grep` 으로 확인한 것만 인용한다.
- 테스트를 실제로 돌리고 결과를 붙인다.

대신 **말이 길어지고 느려진다.** PRE-FLIGHT 6항목이 매번 나오는 게 답답하면 안 맞는 거다. 그럴 땐 §1 을 보고 필요한 부분만 떼어 가면 된다.

---

## 1. 바꿔도 되는 것 / 바꾸면 곤란한 것

이 구분만 알면 나머지는 마음대로 해도 된다.

### 취향 — 마음대로 고치거나 버려도 된다

| 것 | 어디 | 왜 취향인가 |
|---|---|---|
| PRE-FLIGHT 6항목 | `CLAUDE.md` §2, `skills/preflight/` | 내가 답답해서 넣은 안전장치다. 빠르게 짜고 싶으면 빼도 된다 |
| 모드 4개 (`/plan` `/spec` `/develop` `/review`) | `.claude/commands/` | 흐름 취향. `/review` 만 쓰는 것도 방법이다 |
| Skill 17개 | `.claude/skills/` | 안 건드리는 영역은 지워도 된다 (S3 안 만지면 `aws-s3` 필요 없다) |
| 리뷰어 12개 | `.claude/agents/` | `/review` 를 안 쓰면 통째로 필요 없다 |
| Spec 게이트 | `commands/develop.md`, `skills/spec-driven/` | 문서 먼저 쓰는 게 안 맞으면 빼도 된다 |
| 문서 라우팅 | `.claude/harness/docs-map.md` | 내가 읽는 순서일 뿐이다 |

### 프로젝트 사실 — 고치면 틀린 코드가 나온다

취향이 아니라 **이 저장소에서 이미 정해진 것**이다. 하네스를 안 쓰더라도 코드에는 적용된다.

| 것 | 어디에 적혀 있나 | 어기면 |
|---|---|---|
| 서비스 6개 (Gateway / Auth / Financial / Simulation / AI / Notification) | `CLAUDE.md` §5, `docs/아키텍쳐_v2.html` | 리뷰에서 막힌다 |
| 배포 단위 11개 (Financial·Simulation 은 프로파일로 2개씩) | `docs/CURRENT_STATE.md`, `docker-compose.prod.yml` | 배포가 자동 롤백된다 |
| Kafka Topic 6개 (작업 큐 3 / 도메인 이벤트 3) | `docs/event-contract.md` §2 | Consumer 가 영원히 기다린다 |
| 스키마 소유권 (`core` `financial` `simulation` `notification`) | `CLAUDE.md` §6, `docs/schema-ownership.md` | 서비스가 다시 붙는다 |
| AI 는 금액·날짜를 계산하지 않는다 | `CLAUDE.md` §7 | 서비스 존재 이유가 없어진다 |
| 금액은 원 단위 정수 | `CLAUDE.md` §14, `FR-NORM-003` | **`./gradlew test` 가 막는다** |
| 다른 서비스 패키지 import 금지 | `README.md` 반드시 지켜야 하는 것 | **`ArchitectureRulesTest` 가 막는다** |
| Secret 커밋 금지 | `CLAUDE.md` §9, `.gitignore` | 사고다 |

> 아래 4줄은 하네스와 **무관하게** 이미 CI 와 테스트가 강제한다. `CLAUDE.md` 를 지워도 그대로다.

---

## 2. 어디까지 가져갈지 고른다

셋 중 하나를 고르면 된다. 나중에 늘리거나 줄여도 된다.

| | 가져가는 것 | 이럴 때 |
|---|---|---|
| **최소** | `CLAUDE.md` 하나 | 프로젝트 규칙만 에이전트에 알려주고, 작업 방식은 내 맘대로 하고 싶을 때 |
| **중간** | `CLAUDE.md` + `.claude/commands/` | `/review` 나 `/plan` 흐름이 써볼 만해 보일 때 |
| **전체** | `CLAUDE.md` + `.claude/` 전부 | 그대로 한번 써보고 싶을 때. 안 맞으면 §8 로 덜어낸다 |

**최소부터 시작하는 걸 추천한다.** `CLAUDE.md` 하나만 있어도 서비스 경계와 AI 경계는 지켜진다. 나머지는 답답할 때 붙이면 된다.

Skill 만 골라 가져가는 것도 된다. 예를 들어 Kafka 만 만진다면 `CLAUDE.md` + `.claude/skills/kafka-event/` 조합도 문제없다.

---

## 3. 받아서 넣기

### 3-1. clone 으로는 안 온다

[`.gitignore`](../../.gitignore) 가 하네스 파일을 무시하고 있다.

```
.claude/
.agents/
CLAUDE.md
AGENTS.md
```

의도된 것이다. 이 파일들은 각자 취향이 갈리는 로컬 설정이라 저장소로 강제 배포하지 않는다 ([`docs/api-spec/TEAM_AGENT_SETUP.md`](../api-spec/TEAM_AGENT_SETUP.md) 와 같은 방침). **이 줄은 그대로 두는 게 좋다.** 안 그러면 각자 고친 설정이 서로 MR 에서 충돌한다.

### 3-2. 압축본 받기

**하네스 보유자가** 저장소 루트에서 1회 실행한다.

```bash
# mac / Linux / Git Bash — 전체
tar -czf apseogage-harness.tar.gz CLAUDE.md AGENTS.md .claude .agents

# 최소 구성만 원하면
tar -czf apseogage-harness-min.tar.gz CLAUDE.md
```

```powershell
# Windows PowerShell — 전체
Compress-Archive -Path CLAUDE.md,AGENTS.md,.claude,.agents -DestinationPath apseogage-harness.zip -Force
```

> 압축 경로를 위 목록에서 늘리지 않는 게 좋다. `.env`, `privateDocs/`, `logs/` 가 딸려 들어가면 Secret 유출이다.
> 위 4개 경로에는 Secret 이 없다 — 규칙 문서와 프롬프트만 들어있다. (실제로 확인함)

압축본은 팀 채널로 주고받고, **저장소에 커밋하지 않는다.**

### 3-3. 저장소 루트에 푼다

**저장소 루트에서** 푼다. 하위 폴더에 풀면 에이전트가 못 읽는다.

```bash
tar -xzf ~/Downloads/apseogage-harness.tar.gz -C .
```

```powershell
Expand-Archive -Path $HOME\Downloads\apseogage-harness.zip -DestinationPath . -Force
```

`git status` 에 아무것도 안 뜨는 게 정상이다. gitignore 대상이라 그렇다.

---

## 4. 에이전트에 씌우기

Claude Code 를 저장소 루트에서 켜고 아래를 붙여넣는다. **최소 구성만 가져왔으면 4·5·6번 줄을 지우고 쓰면 된다.**

```text
이 저장소의 에이전트 하네스를 읽고 파악해줘. 아래만 하고, 코드는 건드리지 마.

1. 저장소 루트에 CLAUDE.md 가 있는지 확인해줘. 없으면 멈추고 알려줘. 네가 새로 만들지는 마.

2. CLAUDE.md 를 처음부터 끝까지 읽어줘. 특히 §2 PRE-FLIGHT, §3 작업 모드,
   §4 Skill Routing, §5 서비스 경계, §6 Data Ownership, §7 AI Boundary, §14 상태값.

3. .claude/ 아래에 실제로 뭐가 있는지 목록으로 보여줘 (commands / skills / agents / harness).
   목록에 없는 건 내가 일부러 안 가져온 거야. 없다고 만들지 마.

4. .claude/skills/ 가 있으면 preflight 와 project-context 두 개만 읽어줘.
   나머지 Skill 은 지금 읽지 마. 작업 성격에 맞는 것만 그때그때 로드하는 구조야.

5. .claude/harness/docs-map.md 가 있으면 읽고, 어떤 작업에 어떤 docs/ 를 봐야 하는지 파악해줘.

6. .claude/commands/ 에 뭐가 있는지 알려줘.

7. 마지막에 아래를 보고해줘.
   - 이 프로젝트의 제1원칙 한 줄
   - 6개 서비스 이름과 각자 소유한 논리 스키마 (스키마가 없는 서비스도 있다)
   - AI 가 하면 안 되는 것 3가지
   - 내가 "새 기능 만들어줘"라고 하면 네가 밟을 단계 순서
   - 내가 가져오지 않은 부분 때문에 네가 못 하는 게 있으면 그것도

지금은 코드·설정·문서를 수정하지 마. 확인과 보고만 해줘.
```

---

## 5. 잘 씌워졌는지 보기

아래는 **전체 구성 기준**이다. 일부만 가져왔으면 답이 다른 게 정상이다.

| 확인 항목 | 통과 기준 | 어디서 오나 |
|---|---|---|
| 제1원칙 | "숫자 판정은 Backend, 의미 해석은 AI" | `CLAUDE.md` |
| 서비스 6개 | Gateway / Auth / Financial / Simulation / AI / Notification | `CLAUDE.md` §5 |
| 스키마 소유 | `core`=Auth, `financial`=Financial, `simulation`=Simulation, `notification`=Notification. **Gateway 는 스키마 없음** | `CLAUDE.md` §6 |
| AI 금지 | 금융 숫자 계산 · DB 직접 접근 · Engine 결과 수정 | `CLAUDE.md` §7 |
| 구현 순서 | PRE-FLIGHT → Spec 등급 → Skill 로드 → 영향 분석 → 구현 → 빌드/테스트 → Self Review | `commands/develop.md` |

앞의 4개는 `CLAUDE.md` 하나만 있어도 나와야 한다. **안 나오면 `CLAUDE.md` 가 안 읽힌 것**이고, 그건 대개 저장소 루트가 아닌 곳에서 켠 경우다.

전체를 가져왔다면 개수도 맞춰볼 수 있다.

```bash
find .claude -type f | wc -l    # 전체 구성이면 39
find .agents -type f | wc -l    # 전체 구성이면 24
```

```powershell
(Get-ChildItem .claude -Recurse -File).Count    # 39
```

일부만 가져왔거나 필요 없는 걸 지웠으면 당연히 숫자가 다르다. 문제가 아니다.

---

## 6. 써보기

### 6-1. 모드를 가져왔다면

```
/plan  →  /spec  →  /develop  →  /review
```

| 명령 | 언제 | 코드 수정 |
|---|---|---|
| `/plan <할 일>` | 뭘 어디에 만들지 아직 안 정해졌을 때 | 안 함 |
| `/spec <할 일>` | 무엇을 만들지 문서로 못박고 싶을 때 | 안 함 (`docs/specs/` 만) |
| `/develop <할 일>` | 구현할 때 | 함 |
| `/review` | MR 올리기 전 | 안 함 (지적만) |

`/develop` 은 Spec 게이트가 있어서, Spec 이 필요하다고 판단되는 작업인데 없으면 구현을 시작하지 않고 `/spec` 으로 되돌린다. **이게 답답하면** `commands/develop.md` 의 `### 1-1. Spec 게이트` 블록을 지우면 된다. 고장난 게 아니라 내가 그렇게 써둔 거다.

작은 일(오타·주석·포맷)은 "생략 가능" 등급으로 판정되어 그냥 진행된다.

### 6-2. PRE-FLIGHT

파일을 고치기 전에 이 6개 제목이 그대로 나온다.

```
1. 요구사항에 대한 이해   2. 명시되지 않은 가정   3. 모호하거나 충돌하는 조건
4. 예상되는 실패 시나리오   5. 변경될 파일과 영향 범위   6. 구현 후 실행할 테스트 목록
```

안 나오는데 나오게 하고 싶으면: `PRE-FLIGHT 6항목부터 출력해줘. CLAUDE.md §2.`
매번 나오는 게 부담이면: `CLAUDE.md` §2 와 `skills/preflight/` 를 지운다. 그래도 §5~§7 은 그대로 산다.

### 6-3. 써먹을 만한 문장들

| 상황 | 이렇게 말한다 |
|---|---|
| Skill 을 안 읽은 것 같다 | `CLAUDE.md §4 라우팅에서 이 작업에 뭐가 걸리는지, 뭘 로드했는지 먼저 말해줘` |
| 요구사항 ID 가 의심된다 | `그 FR ID 를 grep 으로 실존 확인한 결과를 붙여줘` |
| 범위 밖 변경이 섞였다 | `git diff 읽고, 이번 요구사항으로 설명 안 되는 라인은 되돌려줘` |
| 테스트를 안 돌린 것 같다 | `실행한 명령과 실제 출력을 그대로 붙여줘` |
| 문서끼리 안 맞는다 | `임의로 정하지 말고 뭐가 충돌하는지 보고만 해줘` |

### 6-4. 하네스와 상관없이 주의할 것

하네스를 안 쓰든 다 지우든 이건 남는다.

- **Secret 을 커밋하지 않는다.** `.env.example` 만 추적한다.
- **`.gitignore` 의 하네스 4줄은 그대로 둔다.** 풀면 각자 취향 설정이 MR 에서 충돌한다.
- 에이전트가 말한 `FR-*` / `BR-*` ID 는 `docs/요구사항 정의서.md` 에 있는지 확인한다. 지어낼 때가 있다.

---

## 7. 자주 막히는 곳

| 증상 | 원인 | 조치 |
|---|---|---|
| `CLAUDE.md` 내용이 반영이 안 된다 | 저장소 루트가 아닌 곳에서 켰다 | 실행 위치 확인 |
| `/plan` 이 목록에 없다 | `.claude/commands/` 를 안 가져왔거나 하위 폴더에 풀렸다 | 위치 확인 / 의도한 거면 정상 |
| 에이전트가 Skill 을 안 읽는다 | 요청이 모호해 라우팅 신호가 안 잡혔다 | "Kafka Topic 추가"처럼 `CLAUDE.md` §4 표의 단어를 그대로 쓴다 |
| 없는 Skill 을 찾는다고 한다 | 일부만 가져왔다 | `그건 안 가져왔어. 없이 진행해줘` |
| `docs/specs/` 가 없다 | 아직 아무도 Spec 을 안 만들었다 | 정상. 첫 `/spec` 이 만든다 |
| `git status` 에 하네스가 안 뜬다 | gitignore 대상 | 정상이다 |
| 에이전트가 아키텍처를 새로 제안한다 | 서비스 경계가 고정값인 걸 못 읽었다 | `CLAUDE.md §5 안에서 다시 답해줘` |
| PRE-FLIGHT 가 너무 길다 | 취향이 안 맞는 거다 | §6-2 대로 덜어낸다 |

---

## 8. 내 맘대로 고치기

**고쳐도 된다.** 각자 자기 로컬 설정이라 남한테 영향이 없다. gitignore 대상이라 MR 에도 안 올라간다.

- **덜어내기** — 안 쓰는 Skill 폴더나 리뷰어 파일을 지운다. 서로 참조가 끊겨도 에이전트는 "없으면 없는 대로" 진행한다.
- **되돌리기** — 받은 원본 압축본을 지우지 말고 어디 두면, 망가졌을 때 다시 풀면 끝이다.
- **덧붙이기** — `CLAUDE.md` 아래쪽에 본인 규칙을 추가하는 게 제일 쉽다. 위쪽 §5~§7(경계·소유권·AI)만 안 건드리면 된다.
- **Codex 도 쓴다면** — `.claude/` 를 고쳤을 때 같은 내용을 `.agents/` 에도 넣어야 두 도구가 같게 돈다. Claude 만 쓰면 `.agents/` 는 신경 안 써도 된다.
- **`docs/` 문서를 추가·개명했다면** — `.claude/harness/docs-map.md` 표에 한 줄 넣어두면 에이전트가 그 문서를 찾는다. 표에 없는 문서는 에이전트에게 없는 문서다.

고쳐 쓰다가 **더 나아진 게 있으면 공유해주면 좋다.** 반영할지는 각자 판단이고, 굳이 맞출 필요는 없다.

---

## 부록 A. Codex 를 쓴다면

Codex 는 `CLAUDE.md` 와 `.claude/` 를 안 읽는다. 대신 **`AGENTS.md` 와 `.agents/`** 를 읽는다. §3-2 전체 압축본에 둘 다 들어있다.

내 설정에서는 역할을 나눠 놨다. 이것도 취향이니 안 맞으면 바꿔도 된다.

| | Claude Code | Codex |
|---|---|---|
| 담당 | PLAN · SPEC · DEVELOP · REVIEW | DEVELOP 만 |
| 읽는 헌법 | `CLAUDE.md` | `AGENTS.md` |
| 읽는 규칙 | `.claude/skills/` `.claude/harness/` | `.agents/skills/` `.agents/harness/` |
| 슬래시 커맨드 | `/plan` `/spec` `/develop` `/review` | 없음 |

설계는 Claude Code 에서 확정하고 구현만 Codex 에 시키는 식으로 썼다. Codex 만 쓴다면 `AGENTS.md` + `.agents/` 만 받아도 된다.

처음 켤 때 붙여넣을 프롬프트:

```text
이 저장소의 에이전트 규칙을 확인해줘. 구현은 아직 하지 마.

1. AGENTS.md 를 전부 읽어줘.
2. .agents/skills/ 아래 preflight, project-context, develop, change-scope 의 SKILL.md 를 읽어줘.
   있는 것만 읽고, 없으면 없다고만 알려줘. 나머지 Skill 은 지금 읽지 마.
3. .agents/harness/ 에 뭐가 있는지 목록으로 보여줘.
4. 아래를 보고해줘.
   - 이 저장소에서 네 역할이 무엇이고 무엇을 하지 않는가
   - 파일을 고치기 전에 출력해야 하는 6항목
   - Spec 이 필요한데 docs/specs/ 에 없으면 어떻게 행동하는가
   - 6개 서비스와 논리 스키마 소유권
```

---

## 부록 B. 전체 구성 파일 목록

전체를 받았을 때 뭐가 들어있는지다. **다 필요한 건 아니다** — §2 를 보고 골라 가면 된다.

`.claude/` — 39개

| 그룹 | 개수 | 내용 |
|---|---|---|
| `commands/` | 4 | `plan` `spec` `develop` `review` |
| `harness/` | 6 | `architecture-rules` `development-rules` `docs-map` `open-questions` `review-checklist` `testing-rules` |
| `agents/` | 12 | `architecture-guardian` `architecture-reviewer` `data-event-reviewer` `developer` `impact-analyst` `infra-reviewer` `plan-orchestrator` `requirement-analyst` `requirement-reviewer` `security-reviewer` `test-reviewer` `test-verifier` |
| `skills/*/SKILL.md` | 17 | `ai-boundary` `architecture-guard` `aws-s3` `cicd` `codegraph` `container-infra` `database-migration` `kafka-event` `observability` `preflight` `project-context` `redis-cache` `security-auth` `simulation-engine` `spec-driven` `spring-service` `testing-verification` |

`.agents/` — 24개 (Codex 용): `harness/` 5 + `skills/` 19 (`.claude/skills` 17개 + `change-scope` + `develop`)

루트 2개: `CLAUDE.md`, `AGENTS.md`

> `.agents/skills/` 에 `develop` 과 `change-scope` 가 더 있는 이유: Claude 쪽에서는 그 역할을 `.claude/commands/develop.md` 슬래시 커맨드가 한다. Codex 에는 슬래시 커맨드가 없어 Skill 로 넣었다.

## 프론트엔드 화면 교정 추가 규칙 (2026-09-08)

FE 작업 시작 시 `docs/FRONTEND_PROTOTYPE_CONTRACT.md`의 해당 업무 행을 확인한다. Jira/Spec의 일부 기능만 구현하더라도 원본 전체 화면 구획을 삭제하거나 자체 KPI 줄로 바꾸지 않는다. 여러 이슈가 같은 화면을 공유하면 공통 화면을 사용하고 미연동 구획은 상태와 사유를 표시한다. 완료 보고에 기능 테스트와 원본 시각 대조를 분리하고 검증하지 않은 일치율을 주장하지 않는다.
