# 앞서가게 Jira · Git Convention

> 적용 프로젝트: `S15P21A308` 앞서가게
> 협업 도구: Jira · GitLab · Mattermost
> 기본 브랜치 흐름: `작업 브랜치 → Develop → master`

---

## 1. 목적

이 문서는 앞서가게 프로젝트의 Jira 업무 관리, 브랜치, 커밋, Merge Request(MR), 코드 리뷰 및 병합 규칙을 정의한다.

모든 작업은 Jira 이슈를 기준으로 진행하며, 작업 브랜치·커밋·MR에는 동일한 Jira 이슈 키를 포함한다.

```text
Jira 이슈 확인
→ Develop 최신화
→ 작업 브랜치 생성
→ 개발 및 검증
→ Merge Request 생성
→ 코드 리뷰 및 Approve
→ Develop 병합
→ Jira Done 확인
```

---

## 2. 기본 브랜치 정책

| 브랜치 | 역할 | 직접 Push | 병합 방식 |
| --- | --- | --- | --- |
| `Develop` | 기능 통합 및 공동 개발 | 금지 | 작업 브랜치의 MR을 통해 병합 |
| `master` | 시연·배포·최종 제출 가능한 버전 | 금지 | `Develop → master` MR을 통해 병합 |

### 핵심 원칙

- 공식 개발 브랜치명은 대소문자를 포함해 정확히 `Develop`로 작성한다.
- 모든 일반 작업 브랜치는 `Develop`에서 생성한다.
- 기능·수정·문서 작업은 `Develop`을 Target으로 MR을 생성한다.
- `master`에는 팀에서 검증한 버전만 반영한다.
- `Develop`, `master`에는 직접 Push하거나 Force Push하지 않는다.

---

## 3. Jira 업무 관리

### 3.1 Jira 구조

```text
Epic
└── Story 또는 Task (작업 브랜치 단위)
```

- **Epic**: 대단위 기능 또는 프로젝트 영역
- **Story**: 사용자 관점의 화면·기능 단위
- **Task**: 문서, 인프라, 설계, 기술 검증 등 업무 단위
- **Sub-task는 신규 생성하지 않는다.** 더 작게 나눈 작업도 독립 Task/Story로 만들고 같은 Epic 및 선행/관련 이슈 링크로 연결한다.
- 작업 브랜치 하나는 실제 구현·검증 가능한 Jira 이슈 하나에 대응한다. 업무 묶음 이슈가 남아 있다면 하위 범위와 중복 구현·중복 SP 산정을 하지 않도록 역할을 명시한다.

### 3.2 Jira 이슈 키

```text
S15P21A308-31
```

브랜치·커밋·MR에서 사용하는 Jira 키는 해당 작업의 실제 Jira 이슈 키와 같아야 한다.

### 3.3 Jira 상태

| 상태 | 의미 |
| --- | --- |
| `To Do` | 아직 작업을 시작하지 않음 |
| `In Progress` | 작업 브랜치를 만들고 업무를 진행 중 |
| `Done` | MR 병합과 인수조건 확인을 완료함 |

별도의 `Review` 상태는 사용하지 않으며 리뷰 진행 상황은 GitLab MR에서 관리한다.

### 3.4 Jira · GitLab 자동화

- `[GitLab] Branch Created → In Progress`
- `[GitLab] MR Merged → Done`
- Jira 키가 포함된 브랜치를 생성하면 `To Do → In Progress`로 자동 전환한다.
- Jira 키가 포함된 MR을 병합하면 해당 Jira 이슈를 `Done`으로 자동 전환한다.
- 자동화가 동작하려면 브랜치명과 MR 제목에 올바른 Jira 키가 포함되어야 한다.
- 자동 전환에 실패하면 Jira 자동화 감사 로그와 GitLab 브랜치·MR 이름을 확인한다.

#### ⚠ MR 본문에 다른 이슈의 전체 키를 쓰지 않는다

**병합 시 자동화는 작업 이슈 하나가 아니라 MR 본문에 등장하는 모든 Jira 키를 `Done`으로 바꾼다.**

제외 범위·후속 작업·관련 이슈를 설명하려고 다른 이슈의 전체 키를 적으면, 그 이슈들이 **구현되지
않은 채 완료 처리된다.** 남의 담당 이슈도 예외가 아니다.

실측 사례 — `2026-09-11` MR `!79`(작업 이슈 `295`) 병합 시:

| MR 본문에 쓴 형태 | 결과 |
| --- | --- |
| `S15P21A308-263` · `-298` · `-392` · `-393` (전체 키) | 4건 모두 `Done` 전환 — **오전환** |
| `394` (숫자만) | 전환되지 않음 |

같은 사고가 `2026-09-10`에도 있었다(`393`). 우연이 아니라 구조적으로 재발한다.

**작성 규칙**

- 다른 이슈는 **업무 ID**로 가리킨다: `S15P21A308-298` (X) → `AI-009` (O)
- 업무 ID가 없으면 숫자만 쓰거나(`#298`) 링크 텍스트를 업무명으로 둔다.
- 커밋 메시지와 MR 제목에는 **이번 작업의 Jira 키 하나만** 쓴다. 이 둘도 스캔 대상이다.
- 이 규칙은 브랜치·커밋·MR 제목의 Jira 키 규칙(§5·§6·§7)과 충돌하지 않는다. 제한 대상은
  **본문에서 참조용으로 언급하는 다른 이슈**다.

**이미 오전환됐다면** 해당 이슈를 병합 직전 상태로 되돌리고(`Done` → `To Do` 또는 `In Progress`),
담당자에게 알린다. 상태를 되돌리면 `resolution`은 워크플로가 함께 해제한다.

---

## 4. 작업 영역

| 영역 | 코드 | 대상 |
| --- | --- | --- |
| Frontend | `fe` | React 화면, 상태 관리, API 연동, 사용자 경험 |
| Backend | `be` | Gateway API, 인증, 금융, 시뮬레이션, 알림 서비스 및 공통 서버 기능 |
| AI | `ai` | AI Orchestrator, Structured Output, Tool Calling 및 모델 연동 |
| Infra | `infra` | Docker, CI/CD, 서버, 네트워크, 배포 및 모니터링 |
| Common | `common` | 공통 문서, 아키텍처, API 명세, ERD 및 프로젝트 설정 |

작업이 여러 영역에 영향을 주는 경우 변경의 중심이 되는 영역 하나를 사용하고, 나머지 영향 범위는 MR 설명에 작성한다.

---

## 5. 브랜치 규칙

### 5.1 브랜치 형식

```text
<type>/<part>-<task-slug>-<jira-key>
```

예시:

```text
feature/fe-social-login-S15P21A308-40
feature/be-cashflow-api-S15P21A308-41
feature/ai-structured-output-S15P21A308-42
fix/infra-redis-healthcheck-S15P21A308-43
docs/common-git-convention-S15P21A308-31
```

### 5.2 브랜치 Type

| Type | 용도 |
| --- | --- |
| `feature` | 새로운 기능 구현 |
| `fix` | 버그 수정 |
| `refactor` | 기능 변화 없는 코드 구조 개선 |
| `test` | 테스트 코드 추가·수정 |
| `docs` | 문서 작성·수정 |
| `chore` | 공통 설정 및 기타 작업 |
| `build` | 빌드·의존성 설정 |
| `ci` | CI/CD 설정 |
| `hotfix` | `master`의 긴급 오류 수정 |

### 5.3 작성 규칙

- Type과 Part는 영문 소문자를 사용한다.
- 작업 설명은 영문 kebab-case로 작성한다.
- Jira 키는 브랜치명의 마지막에 작성한다.
- 브랜치 하나에는 하나의 Jira 작업만 포함한다.
- 의미가 불분명한 `test`, `work`, `update`만으로 브랜치명을 만들지 않는다.

### 5.4 브랜치 생성 예시

```bash
git switch Develop
git pull --ff-only origin Develop
git switch -c docs/common-git-convention-S15P21A308-31
```

---

## 6. 커밋 메시지

### 6.1 형식

```text
[<jira-key>] <type>: <작업 설명>
```

예시:

```text
[S15P21A308-40] feat: 카카오 로그인 화면 구현
[S15P21A308-41] feat: 현금흐름 조회 API 추가
[S15P21A308-42] test: AI 결과 설명 응답 테스트 추가
[S15P21A308-43] fix: Redis 상태 확인 오류 수정
[S15P21A308-31] docs: Jira 및 Git 컨벤션 작성
```

### 6.2 Commit Type

| Type | 설명 |
| --- | --- |
| `feat` | 새로운 기능 추가 |
| `fix` | 버그 수정 |
| `refactor` | 기능 변화 없는 리팩터링 |
| `style` | 포맷, 공백 등 동작에 영향 없는 수정 |
| `test` | 테스트 코드 추가·수정 |
| `docs` | 문서 작성·수정 |
| `chore` | 공통 설정 및 기타 작업 |
| `build` | 빌드와 의존성 변경 |
| `ci` | CI/CD 설정 변경 |
| `perf` | 성능 개선 |

### 6.3 작성 규칙

- Jira 키를 맨 앞에 대괄호로 작성한다.
- Type은 영문 소문자로 작성한다.
- 작업 설명은 한국어 또는 명확한 영어로 작성할 수 있다.
- 제목 끝에 마침표를 붙이지 않는다.
- 하나의 커밋에는 하나의 논리적인 변경만 담는다.
- `수정`, `작업`, `임시`처럼 변경 내용을 알 수 없는 메시지를 사용하지 않는다.
- 관련 없는 파일을 한 커밋에 포함하지 않는다.

---

## 7. Merge Request

GitLab에서는 Pull Request가 아니라 **Merge Request(MR)**라는 용어를 사용한다.

### 7.1 MR 제목 형식

```text
[<jira-key>][<PART>] <type>: <작업 설명>
```

예시:

```text
[S15P21A308-40][FE] feat: 카카오 로그인 화면 구현
[S15P21A308-41][BE] feat: 현금흐름 조회 API 추가
[S15P21A308-42][AI] test: 구조화 응답 검증 추가
[S15P21A308-43][INFRA] fix: Redis 상태 확인 오류 수정
[S15P21A308-31][COMMON] docs: Jira 및 Git 컨벤션 등록
```

### 7.2 MR 생성 규칙

1. Jira 이슈와 연결된 작업 브랜치에서 작업한다.
2. 기본 Target branch는 `Develop`로 설정한다.
3. MR 제목과 설명에 Jira 이슈 키를 작성한다.
4. 본인을 제외한 Reviewer를 최소 1명 지정한다.
5. MR 템플릿의 필수 항목과 체크리스트를 작성한다.
6. 실행한 테스트와 실행하지 못한 테스트를 구분해 기록한다.
7. API, DB, 환경변수 또는 인터페이스가 바뀌면 관련 문서를 함께 수정한다.
8. 모든 리뷰 의견을 확인하고 필요한 수정 사항을 반영한다.
9. 최소 1명의 Approve 후 병합한다.
10. 기본 병합 방식은 Squash Merge를 사용한다.
11. 병합 후 Source branch를 삭제한다.

### 7.3 Draft MR

기능이 완료되지 않았지만 설계나 구현 방향을 공유해야 한다면 Draft MR을 사용한다.

```text
Draft: [S15P21A308-42][AI] feat: 구조화 응답 처리 구현
```

빌드 실패, 주요 기능 미완료, 필수 테스트 미실행 상태에서는 Draft를 해제하지 않는다.

### 7.4 Breaking Change

다음 변경은 MR 설명의 `Breaking Change` 항목에 영향과 적용 방법을 작성한다.

- API URL 또는 HTTP Method 변경
- Request·Response 필드 변경
- DB Schema 변경
- 공통 DTO 및 타입 변경
- Kafka 메시지·이벤트 구조 변경
- 환경변수 추가 또는 이름 변경
- 인증·인가 방식 변경
- 기존 기능 사용 방법 변경

---

## 8. 코드 리뷰

### 작성자

- MR 생성 전 변경 내용을 스스로 검토한다.
- Reviewer가 이해할 수 있도록 작업 목적과 검증 결과를 작성한다.
- 실행하지 않은 테스트를 실행한 것처럼 표시하지 않는다.
- 리뷰 의견을 반영하거나, 반영하지 않는 경우 이유를 남긴다.
- 논의가 끝나지 않은 Thread를 임의로 Resolve하지 않는다.

### Reviewer

- Jira 요구사항과 인수조건이 구현에 반영됐는지 확인한다.
- 기능 오류, 예외 처리, 보안 및 데이터 정합성을 확인한다.
- API와 서비스 간 인터페이스 호환성을 확인한다.
- 단순 취향과 반드시 수정해야 하는 문제를 구분한다.
- 수정 요청에는 이유와 기대 결과를 함께 작성한다.
- 문제가 없다면 Approve한다.

### 리뷰 우선순위

```text
1. 요구사항 및 인수조건 충족
2. 오류와 보안 문제
3. 데이터 정합성
4. API 및 인터페이스 호환성
5. 성능
6. 유지보수성
7. 가독성과 스타일
```

---

## 9. 병합 및 완료 기준

### Develop 병합 조건

- 본인 제외 최소 1명 Approve
- Conflict 없음
- 관련 빌드와 테스트 성공
- CI가 구성된 경우 필수 Pipeline 성공
- MR 체크리스트 작성 완료
- 브랜치·커밋·MR의 Jira 키 일치
- 민감 정보 및 불필요한 파일 미포함
- API·DB·환경변수 변경 문서 반영
- Jira 인수조건 확인

### master 병합 조건

- `Develop → master` MR 사용
- 팀장이 최종 변경 범위를 확인
- 주요 기능과 통합 시나리오 검증
- 배포·시연 설정과 환경변수 확인
- 릴리스 문서 또는 변경 요약 작성

---

## 10. 환경변수와 민감 정보

- 실제 `.env` 파일을 커밋하지 않는다.
- 비밀번호, Access Token, API Key, Secret Key를 코드·문서·로그에 작성하지 않는다.
- 필요한 환경변수 이름은 `.env.example`에 값 없이 작성한다.
- 외부 서비스 자격 증명은 GitLab CI/CD Variable 또는 승인된 Secret 저장소로 관리한다.
- 민감 정보가 커밋된 경우 단순 삭제 커밋으로 끝내지 말고 즉시 팀장과 인프라 담당에게 알린다.

---

## 11. 전체 작업 흐름 예시

```bash
# 1. Develop 최신화
git switch Develop
git pull --ff-only origin Develop

# 2. 작업 브랜치 생성
git switch -c feature/be-cashflow-api-S15P21A308-41

# 3. 변경 사항 확인
git status
git diff

# 4. 관련 파일만 커밋
git add <변경한 파일>
git commit -m "[S15P21A308-41] feat: 현금흐름 조회 API 추가"

# 5. 원격 브랜치 등록
git push -u origin feature/be-cashflow-api-S15P21A308-41
```

MR 작성 예시:

```text
Source: feature/be-cashflow-api-S15P21A308-41
Target: Develop
Title: [S15P21A308-41][BE] feat: 현금흐름 조회 API 추가
```

---

## 12. 금지 사항

- Jira 이슈 없이 기능 개발 시작
- `Develop`, `master` 직접 Push
- Jira 키가 없는 브랜치·커밋·MR 생성
- 서로 다른 Jira 키를 브랜치·커밋·MR에 사용
- 하나의 브랜치에서 관련 없는 여러 Jira 작업 수행
- 코드 리뷰와 승인 없이 병합
- 확인하지 않은 테스트를 성공으로 표시
- API Key, 비밀번호, Token 등 민감 정보 커밋
- 대용량 원본 데이터, 모델 가중치 및 불필요한 생성 파일 커밋
- 다른 팀원의 브랜치 임의 삭제
- 공유 브랜치 Force Push 및 임의 이력 변경
- Conflict를 이해하지 못한 상태에서 임의 해결

예외가 필요한 경우 작업 전에 팀장 및 관련 담당자와 합의한다.

---

## 13. 요약

```text
브랜치
<type>/<part>-<task-slug>-<jira-key>

커밋
[<jira-key>] <type>: <작업 설명>

Merge Request
[<jira-key>][<PART>] <type>: <작업 설명>
```

```text
Jira 이슈 하나
→ 작업 브랜치 하나
→ 동일한 Jira 키로 커밋
→ 동일한 Jira 키로 MR
→ 본인 외 1명 리뷰 및 Approve
→ Develop 병합
→ Jira Done 확인
```
