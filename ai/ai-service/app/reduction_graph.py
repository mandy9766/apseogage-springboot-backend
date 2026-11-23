"""`AI-I04` 축소 루프의 LangGraph 그래프 (AI-011,

Spec `2026-09-15-ai011-langgraph-parallel-reduction.md`).

**요구사항 정의서의 "기술·연동" 칸이 LangGraph를 명시한다** — 이전(AI-003) 구현은
파이썬 `while` 루프였다. 이 모듈이 같은 루프를 그래프로 이식한다. 노드는 2개뿐이다.

* `propose` — 라운드마다 **안전형·과감형 두 프롬프트를 병렬 호출**하고, 결정론적
  규칙(`app.reduction.select_proposal`)으로 하나를 채택한다. LLM을 부르는
  유일한 노드다.
* 종료 판정은 노드가 아니라 **조건부 엣지**(`_should_continue`)다 — LLM을
  부르지 않으므로 별도 노드로 둘 이유가 없다.

**체크포인터를 쓰지 않는다.** `OQ-015`("AI Service는 무상태 조언자")를 유지한다.
그래프 상태는 이 요청을 처리하는 동안에만 메모리에 존재하고, 요청이 끝나면 사라진다.
Tool을 실행하는 노드도 없다(CLAUDE.md §7).

**그래프는 모듈 로드 시 1회 컴파일해 재사용한다** — 토폴로지가 요청마다 달라지지
않으므로 매 요청 다시 만들 이유가 없다. 요청별로 달라지는 것(LLM 클라이언트)은
`ainvoke(..., config={"configurable": {"client": ...}})`로 주입한다 — 상태에
클라이언트 객체를 섞지 않는다.
"""

from __future__ import annotations

import asyncio
import logging
import time
from collections.abc import AsyncIterator
from typing import Any, TypedDict

from langchain_core.runnables import RunnableConfig
from langgraph.graph import END, StateGraph

from app import reduction
from app.llm import prompts
from app.llm.client import LlmRateLimited, LlmSchemaError, LlmUnavailable, StructuredLlm

log = logging.getLogger(__name__)

#: 남은 예산이 이보다 적으면 라운드를 시작하지 않는다. 어차피 타임아웃인데
#: 호출 비용만 나간다 (`AI-I04` §0).
MIN_ROUND_SECONDS = 2.0

#: 3라운드 상한을 크게 웃도는 값이다. 무한루프 방어용이지 실제로 걸릴 일은 없다
#: — 라운드 상한(조건부 엣지)이 먼저 걸린다.
RECURSION_LIMIT = 10

#: `client.complete()`가 던지는 예외를 계약 오류 코드로 바꾼다. FastAPI 의존성을
#: 이 모듈이 알 필요가 없도록, `JSONResponse`가 아니라 문자열 코드로만 돌려준다
#: — HTTP 매핑은 라우터(`app/api/routes.py`)의 몫이다.
_ERROR_CODES: dict[type[Exception], str] = {
    LlmRateLimited: "AI_RATE_LIMITED",
    LlmSchemaError: "AI_SCHEMA_ERROR",
    LlmUnavailable: "AI_UNAVAILABLE",
}


class ReductionState(TypedDict, total=False):
    """그래프가 라운드를 넘나들며 들고 다니는 상태.

    `cards`는 매 라운드 반영된 최신 상태(원본의 `{month, score}` 구조를 유지)다.
    `stop`이 정해지거나 `abort`가 서면 조건부 엣지가 `END`로 보낸다.
    """

    cards: list[dict[str, Any]]
    n: int
    original_n: int
    target_n: int
    floor_n: int
    max_rounds: int
    rounds: int
    deadline: float
    operating_policy: str
    stop: str | None
    abort: bool
    provider_error_code: str | None


async def _invoke(
    client: StructuredLlm,
    *,
    system: str,
    user: str,
    name: str,
    schema: dict[str, Any],
    temperature: float,
    timeout: float,
) -> tuple[dict[str, Any] | None, str | None]:
    """LLM 을 부르고 실패를 계약 오류 코드로 바꾼다.

    <b>로그에 프롬프트와 응답 본문을 남기지 않는다</b> (`NFR-034`). 예외 종류만 남긴다.
    """
    try:
        data = await client.complete(
            system=system, user=user, schema_name=name, schema=schema,
            temperature=temperature, timeout=timeout,
        )
        return data, None
    except (LlmRateLimited, LlmSchemaError, LlmUnavailable) as exc:
        return None, _ERROR_CODES[type(exc)]


def _prepare(
    original_cards: list[dict[str, Any]], proposal_cards: list[dict[str, Any]]
) -> tuple[list[dict[str, Any]], int] | None:
    """제안 하나를 검증하고, 통과하면 `(반영된 카드, 결과 N)`을 돌려준다.

    검증 실패면 `None` — 호출자는 이 안을 후보에서 뺀다.
    """
    if not reduction.validate_round(original_cards, proposal_cards):
        return None
    applied = reduction.apply_proposal(original_cards, proposal_cards)
    return applied, reduction.combination_count(applied)


async def _propose(state: ReductionState, config: RunnableConfig) -> dict[str, Any]:
    """라운드 하나 — 안전형·과감형을 병렬 호출하고 하나를 채택한다."""
    client: StructuredLlm = config["configurable"]["client"]

    remaining = state["deadline"] - time.monotonic()
    if remaining < MIN_ROUND_SECONDS:
        return {"stop": "BUDGET_EXHAUSTED"}

    payload = {
        "operatingPolicy": state["operating_policy"],
        "currentN": state["n"],
        "targetN": state["target_n"],
        "floorN": state["floor_n"],
        "cards": state["cards"],
    }
    user_message = prompts.search_reduction_user_message(payload)

    started = time.monotonic()
    (safe_data, safe_error), (aggressive_data, aggressive_error) = await asyncio.gather(
        _invoke(
            client,
            system=prompts.SEARCH_REDUCTION_SYSTEM_CONSERVATIVE,
            user=user_message,
            name="search_reduction_safe",
            schema=prompts.SEARCH_REDUCTION_SCHEMA,
            temperature=0.0,
            timeout=remaining,
        ),
        _invoke(
            client,
            system=prompts.SEARCH_REDUCTION_SYSTEM_AGGRESSIVE,
            user=user_message,
            name="search_reduction_aggressive",
            schema=prompts.SEARCH_REDUCTION_SCHEMA,
            temperature=0.7,
            timeout=remaining,
        ),
    )
    # 라운드가 실제로 몇 초 걸리는지는 측정된 적이 없다. 예산(20초)이 적절한지
    # 판단하려면 이 값이 필요하다 — 프롬프트·응답 본문은 남기지 않는다(NFR-034).
    log.info(
        "축소 라운드 종료. round=%d elapsed=%.2fs remaining_after=%.2fs safe_ok=%s aggressive_ok=%s",
        state["rounds"] + 1, time.monotonic() - started,
        state["deadline"] - time.monotonic(), safe_error is None, aggressive_error is None,
    )

    if safe_error is not None and aggressive_error is not None:
        # 둘 다 응답을 못 받았다 — 이 라운드는 시도로 세지 않고 즉시 중단한다
        # (단일 호출이던 시절과 같은 의미론: 호출 자체가 실패하면 rounds 를
        # 늘리지 않는다).
        #
        # 두 코드가 다르면(예: 안전형 AI_UNAVAILABLE, 과감형 AI_RATE_LIMITED)
        # 안전형 것을 보고한다. 둘 다 사실이라 어느 쪽을 골라도 틀리지 않고,
        # 고정된 쪽을 쓰면 같은 장애가 같은 코드로 보고돼 지표가 흔들리지 않는다.
        return {"abort": True, "provider_error_code": safe_error}

    rounds = state["rounds"] + 1  # 최소 하나는 응답했다 — 시도로 센다

    safe_candidate = (
        _prepare(state["cards"], safe_data.get("reducedCards") or [])
        if safe_data is not None else None
    )
    aggressive_candidate = (
        _prepare(state["cards"], aggressive_data.get("reducedCards") or [])
        if aggressive_data is not None else None
    )

    winner = reduction.select_proposal(
        current_n=state["n"],
        target_n=state["target_n"],
        floor_n=state["floor_n"],
        remaining_rounds=state["max_rounds"] - state["rounds"],
        safe=safe_candidate,
        aggressive=aggressive_candidate,
    )
    if winner is None:
        # 둘 다 무효(검증 실패 또는 하한 미만) — 직전 상태를 유지하고 되돌린다.
        log.info("축소 라운드 검증 실패 — 직전 상태 유지. round=%d", rounds)
        return {"rounds": rounds}

    cards, n = winner
    stop = reduction.stop_reason(
        result_n=n,
        target_n=state["target_n"],
        floor_n=state["floor_n"],
        round_no=rounds,
        max_rounds=state["max_rounds"],
        prev_n=state["n"],
    )
    return {"cards": cards, "n": n, "rounds": rounds, "stop": stop}


def _should_continue(state: ReductionState) -> str:
    if state.get("abort") or state.get("stop"):
        return END
    if state["rounds"] >= state["max_rounds"]:
        return END
    return "propose"


def _build_graph():
    graph = StateGraph(ReductionState)
    graph.add_node("propose", _propose)
    graph.set_entry_point("propose")
    graph.add_conditional_edges("propose", _should_continue, {"propose": "propose", END: END})
    # checkpointer 를 넘기지 않는다 — 기본값 None. OQ-015(무상태) 유지.
    return graph.compile()


#: 모듈 로드 시 1회 컴파일. 토폴로지는 요청마다 같으므로 재사용한다.
compiled_graph = _build_graph()


def _initial_state(
    *,
    cards: list[dict[str, Any]],
    target_n: int,
    floor_n: int,
    max_rounds: int,
    operating_policy: str,
    budget_seconds: float,
) -> ReductionState:
    n = reduction.combination_count(cards)
    return {
        "cards": cards,
        "n": n,
        "original_n": n,
        "target_n": target_n,
        "floor_n": floor_n,
        "max_rounds": max_rounds,
        "rounds": 0,
        "deadline": time.monotonic() + budget_seconds,
        "operating_policy": operating_policy,
        "stop": None,
        "abort": False,
        "provider_error_code": None,
    }


def _config(client: StructuredLlm) -> RunnableConfig:
    return {"configurable": {"client": client}, "recursion_limit": RECURSION_LIMIT}


async def run(
    client: StructuredLlm,
    *,
    cards: list[dict[str, Any]],
    target_n: int,
    floor_n: int,
    max_rounds: int,
    operating_policy: str,
    budget_seconds: float,
) -> ReductionState:
    """축소 루프를 끝까지 돌리고 최종 상태만 돌려준다 (AI-011).

    반환된 상태의 `cards`/`n`이 채택된 축소 결과, `rounds`가 시도 횟수다.
    `stop`이 없으면(=`None`) 예산이 다한 것이고, `abort`가 서 있으면 두 호출
    모두 제공자 오류로 끝난 것이다 — 호출자(라우터)가 최종 `stopReason`과
    HTTP 응답으로 옮긴다.
    """
    initial = _initial_state(
        cards=cards, target_n=target_n, floor_n=floor_n, max_rounds=max_rounds,
        operating_policy=operating_policy, budget_seconds=budget_seconds,
    )
    return await compiled_graph.ainvoke(initial, config=_config(client))


async def stream(
    client: StructuredLlm,
    *,
    cards: list[dict[str, Any]],
    target_n: int,
    floor_n: int,
    max_rounds: int,
    operating_policy: str,
    budget_seconds: float,
) -> AsyncIterator[ReductionState]:
    """`run()`과 같은 루프를 돌되, **라운드가 끝날 때마다** 중간 상태를 낸다

    (AI-012, Spec 2026-09-15-ai012-reduction-progress-streaming). 호출자
    (라우터)가 이 스냅샷을 진행 이벤트(SSE `round_completed`)로 바꾼다.

    `compiled_graph.astream(..., stream_mode="values")`은 **초기 상태도 먼저
    한 번 낸다**(아직 라운드를 돌기 전). 그 스냅샷은 `rounds`가 0이므로
    호출자가 "직전 대비 rounds가 늘었는가"로 자연스럽게 걸러낸다 — 이 함수가
    따로 건너뛰지 않는다.

    마지막으로 나오는 스냅샷이 `run()`이 돌려주는 것과 같은 최종 상태다.
    """
    initial = _initial_state(
        cards=cards, target_n=target_n, floor_n=floor_n, max_rounds=max_rounds,
        operating_policy=operating_policy, budget_seconds=budget_seconds,
    )
    async for state in compiled_graph.astream(
        initial, config=_config(client), stream_mode="values"
    ):
        yield state
