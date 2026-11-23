# 팀원용 Codex·Claude 설정 안내

API 작업을 시작하기 전에 각 팀원이 자신의 에이전트에게 아래 문구를 전달한다.

현재 v1.5 레지스트리는 23개 카테고리·등록 124건·활성 `REVIEW` 110건·`DEPRECATED` 14건이다.

## 그대로 복사해서 보낼 문구

```text
이 저장소에서 API 관련 작업을 시작하기 전에 다음 문서를 순서대로 읽어줘.

1. docs/CURRENT_STATE.md
2. docs/requirements/README.md와 관련 FR/NFR/BR
3. docs/api-spec/AGENT_RULES.md
4. docs/api-spec/README.md
5. docs/api-spec/common.md
6. 이번 작업과 관련된 docs/api-spec/endpoints/*.md

Git의 docs/requirements/가 제품 요구사항 정본이고 docs/api-spec/가 API 계약의 기준 원본이야.
현재 v1.5 API 레지스트리는 23개 카테고리, 등록 124건, 활성 REVIEW 110건, DEPRECATED 14건이야.
필수 항목이 모두 작성된 READY API만 신규 구현 계약으로 사용하고, DRAFT·REVIEW·DEPRECATED 또는 placeholder가 남은 항목은 구현 기준으로 사용하지 마.
REVIEW API라면 구현하지 말고 담당자와 요청·응답·오류 계약을 합의하는 작업부터 진행해.
AI-01~05, SIM-04~05, POS-01~04는 DEPRECATED이므로 신규 구현하거나 호출하지 마.
POS 연결은 POS-05 → POS-06 → POS-08 순서로 진행하고 취소는 POS-07을 사용해. 실패·연결 해제된 POS 재연결도 이 흐름을 사용하되 기존 DataSource ID와 수집 이력을 유지해. 계좌 연결은 DS-07 → DS-08 → DS-02 순서로 소유 확인 후 DataSource를 생성해.
AI 질의응답은 AI-14로 질의 가능 범위를 받고 AI-11로 질문해 동기 응답을 받아. 대화를 서버에 저장하지 않으니 Job·폴링·대화 복원이 없고, 멀티턴 맥락은 요청의 history 로 보내. AI-10·AI-12·AI-13은 DEPRECATED야.
명세에 없는 필드를 임의로 만들지 말고, 코드와 명세가 충돌하면 구현 전에 충돌 내용을 알려줘.
API 계약을 변경하는 작업이라면 코드와 관련 Markdown을 함께 수정하고, 완료 전에 요청·응답·오류 예시가 실제 코드와 일치하는지 확인해줘.
```

## 개인 하네스에 고정하는 방법

팀원의 로컬 `AGENTS.md` 또는 `CLAUDE.md`가 이미 있다면 덮어쓰지 말고 아래 블록만 추가한다.
이 두 파일은 개인 도구 설정일 수 있으므로 저장소에서 강제로 배포하지 않는다.

```md
## Shared API specification rule

Before any API-related task, read:

1. `docs/CURRENT_STATE.md`
2. `docs/requirements/README.md` and the relevant FR/NFR/BR files
3. `docs/api-spec/AGENT_RULES.md`
4. `docs/api-spec/README.md`
5. `docs/api-spec/common.md`
6. The relevant file under `docs/api-spec/endpoints/`

Treat `docs/requirements/` as the product-requirements source of truth and `docs/api-spec/` as the HTTP-contract source. Use only fully populated `READY` APIs as contracts for new implementation. `DRAFT`, `REVIEW`, `DEPRECATED`, and placeholder values are not approved contracts for new work. A `REVIEW` API needs owner agreement before implementation. Do not invent undocumented fields. Report code/spec conflicts before implementation, and update the relevant Markdown whenever an approved API contract changes.

The v1.5 registry has 23 categories, 124 registered APIs, 110 active `REVIEW` APIs, and 14 `DEPRECATED` APIs. Never implement or call `AI-01~05`, `AI-10`, `AI-12`, `AI-13`, `SIM-04~05`, or `POS-01~04` for new work. Connect Toss POS through `POS-05 → POS-06 → POS-08` (`POS-07` cancels); reconnect failed or disconnected POS sources through the same confirmation flow while preserving the existing DataSource ID and collected history. Connect a bank account through `DS-07 → DS-08 → DS-02` so that ownership is verified before creating the DataSource. Handle AI Q&A through `AI-14` (query scope) then `AI-11` (synchronous answer). Conversations are never persisted server-side, so there is no job, polling, or conversation restore; send multi-turn context in the request `history`.
```

- Codex 사용자는 위 블록을 로컬 `AGENTS.md`에 추가한다.
- Claude Code 사용자는 위 블록을 로컬 `CLAUDE.md`에 추가한다.
- 두 도구를 모두 쓰면 두 파일에 같은 블록을 추가한다.
- Notion 토큰이나 별도 Connection은 필요하지 않다.
