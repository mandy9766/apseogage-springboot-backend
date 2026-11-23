"""`app.reduction_graph` — LangGraph 병렬 제안 루프 (AI-011,

Spec 2026-09-15-ai011-langgraph-parallel-reduction §테스트 기준).

`reduction_graph.run()`을 직접 부른다 — FastAPI를 거치지 않는다. 실제 LLM
대신 호출 인자를 기록하고 미리 정한 결과를 돌려주는 가짜 클라이언트를 쓴다.
"""

from __future__ import annotations

import asyncio
import time

import pytest

from app import reduction, reduction_graph
from app.llm.client import LlmUnavailable


def card(card_id: str, months: list[tuple[str, int]], locked: bool = False) -> dict:
    return {
        "cardId": card_id,
        "locked": locked,
        "months": [{"month": m, "score": s} for m, s in months],
    }


def reduce_to(card_id: str, months: list[str]) -> dict:
    return {"cardId": card_id, "months": months}


def base_cards() -> list[dict]:
    return [
        card("card_a", [("2026-10", 90), ("2026-11", 60), ("2026-12", 30),
                         ("2027-01", 20), ("2027-02", 10), ("2027-03", 5)]),
        card("card_b", [("2026-10", 80), ("2026-11", 40), ("2026-12", 20),
                         ("2027-01", 10), ("2027-02", 5)]),
        card("card_c", [("2026-10", 70), ("2026-11", 30)]),
    ]  # N = 6*5*2 = 60


TARGET_PROPOSAL = {
    "reducedCards": [
        reduce_to("card_a", ["2026-10", "2026-11", "2026-12", "2027-01"]),
        reduce_to("card_b", ["2026-10", "2026-11", "2026-12", "2027-01"]),
        reduce_to("card_c", ["2026-10", "2026-11"]),
    ]
}  # 4*4*2 = 32


class RecordingClient:
    """호출 인자를 기록하고, `responses`에서 순서대로(또는 지연 후) 답을 낸다."""

    def __init__(self, responses: list, *, delay: float = 0.0):
        self._responses = list(responses)
        self._delay = delay
        self.calls: list[dict] = []
        self.started_at: list[float] = []

    async def complete(self, *, system, user, schema_name, schema, temperature=None, timeout=None):
        self.started_at.append(time.monotonic())
        self.calls.append({
            "system": system, "schema_name": schema_name,
            "temperature": temperature, "timeout": timeout,
        })
        if self._delay:
            await asyncio.sleep(self._delay)
        if not self._responses:
            raise AssertionError("응답을 더 요청했지만 준비된 것이 없다")
        item = self._responses.pop(0)
        if isinstance(item, Exception):
            raise item
        return item


async def _run(client, *, target_n=200, floor_n=20, max_rounds=3, budget_seconds=20.0):
    return await reduction_graph.run(
        client,
        cards=base_cards(),
        target_n=target_n,
        floor_n=floor_n,
        max_rounds=max_rounds,
        operating_policy="KEEP_RESERVE",
        budget_seconds=budget_seconds,
    )


class TestCallShape:
    @pytest.mark.asyncio
    async def test_exactly_two_calls_per_round(self):
        """한 라운드에 LLM 이 정확히 2회(안전형·과감형) 호출된다."""
        client = RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL])
        state = await _run(client)

        assert state["rounds"] == 1
        assert len(client.calls) == 2

    @pytest.mark.asyncio
    async def test_temperatures_are_zero_and_seven(self):
        """안전형은 0.0, 과감형은 0.7 이다."""
        client = RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL])
        await _run(client)

        assert client.calls[0]["temperature"] == 0.0
        assert client.calls[1]["temperature"] == 0.7

    @pytest.mark.asyncio
    async def test_system_prompts_differ(self):
        """두 호출의 시스템 프롬프트가 서로 다르다 — 같으면 temperature=0인

        안전형 쪽만 재현되고 병렬이 무의미해진다.
        """
        client = RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL])
        await _run(client)

        assert client.calls[0]["system"] != client.calls[1]["system"]

    @pytest.mark.asyncio
    async def test_calls_are_concurrent_not_sequential(self):
        """두 호출이 동시에 나간다 — 순차라면 두 번째 시작 시각이

        지연 시간만큼 늦어야 하는데, 병렬이면 거의 같은 시각에 시작한다.
        """
        client = RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL], delay=0.05)
        started = time.monotonic()
        await _run(client)
        elapsed = time.monotonic() - started

        # 순차였다면 0.1초 이상 걸린다. 병렬이면 0.05초 남짓이어야 한다.
        assert elapsed < 0.09
        assert abs(client.started_at[1] - client.started_at[0]) < 0.02

    @pytest.mark.asyncio
    async def test_timeout_is_positive_and_shrinks_across_rounds(self):
        """호출마다 `timeout`이 남은 예산 이하·양수이고, 뒤 라운드일수록 작다."""
        partial = TARGET_PROPOSAL  # 32 — targetN(5) 미달, 계속 돈다
        second = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
                reduce_to("card_c", ["2026-10"]),
            ]
        }  # 2*2*1 = 4
        client = RecordingClient([partial, partial, second, second])
        await _run(client, target_n=5, floor_n=1)

        assert len(client.calls) == 4
        for call in client.calls:
            assert 0 < call["timeout"] <= 20.0
        # 같은 라운드의 두 호출은 같은 남은 예산을 쓴다.
        assert client.calls[0]["timeout"] == client.calls[1]["timeout"]
        # 2라운드(뒤)의 남은 예산은 1라운드(앞)보다 같거나 작다.
        assert client.calls[2]["timeout"] <= client.calls[0]["timeout"]


class TestResilience:
    @pytest.mark.parametrize("bad", [
        None, "invalid", [None],
        TARGET_PROPOSAL["reducedCards"] + [TARGET_PROPOSAL["reducedCards"][0]],
        [reduce_to("card_a", ["2026-10", "2026-10"]), *TARGET_PROPOSAL["reducedCards"][1:]],
        [{"cardId": "card_a", "months": "2026-10"}, *TARGET_PROPOSAL["reducedCards"][1:]],
        [{"cardId": "card_a", "months": [{"month": "2026-10"}]}, *TARGET_PROPOSAL["reducedCards"][1:]],
    ])
    def test_invalid_structure_is_rejected_not_coerced(self, bad):
        assert reduction.validate_round(base_cards(), bad) is False

    @pytest.mark.parametrize("bad", [
        [None], [1], {"cardId": "card_a"},
        [{"cardId": [], "months": []}],
        [{"cardId": "card_a", "months": [None]}],
        [{"cardId": "card_a", "months": [{"month": "2026-10"}]}],
        TARGET_PROPOSAL["reducedCards"] + [TARGET_PROPOSAL["reducedCards"][0]],
    ])
    @pytest.mark.parametrize("bad_side", [0, 1])
    @pytest.mark.asyncio
    async def test_malformed_candidate_does_not_break_valid_peer(self, bad, bad_side):
        responses = [TARGET_PROPOSAL, TARGET_PROPOSAL]
        responses[bad_side] = {"reducedCards": bad}
        state = await _run(RecordingClient(responses), target_n=40)
        assert state["n"] == 32
        assert state["rounds"] == 1
        assert state["stop"] == "TARGET_REACHED"

    @pytest.mark.asyncio
    async def test_both_malformed_candidates_finish_stream_with_original_cards(self):
        client = RecordingClient([{"reducedCards": [None]}, {"reducedCards": "invalid"}])
        states = [state async for state in reduction_graph.stream(
            client, cards=base_cards(), target_n=40, floor_n=1, max_rounds=1,
            operating_policy="KEEP_RESERVE", budget_seconds=20,
        )]
        assert states[-1]["n"] == 60
        assert states[-1]["cards"] == base_cards()
        assert states[-1]["rounds"] == 1

    @pytest.mark.asyncio
    async def test_one_side_failure_still_uses_the_other(self):
        """한쪽만 예외를 던져도 나머지 안으로 라운드를 완성한다."""
        client = RecordingClient([LlmUnavailable("safe down"), TARGET_PROPOSAL])
        state = await _run(client)

        assert state["rounds"] == 1
        assert state["n"] == 32
        assert not state.get("abort")

    @pytest.mark.asyncio
    async def test_both_sides_failing_aborts_without_counting_round(self):
        """둘 다 실패하면 즉시 중단하고, 그 라운드는 시도 횟수에 안 들어간다."""
        client = RecordingClient([LlmUnavailable("x"), LlmUnavailable("x")])
        state = await _run(client)

        assert state["rounds"] == 0
        assert state.get("abort") is True
        assert state.get("provider_error_code") == "AI_UNAVAILABLE"


class TestDeterminism:
    @pytest.mark.asyncio
    async def test_same_stub_yields_identical_result(self):
        """같은 스텁으로 두 번 실행하면 완전히 같은 축소 결과가 나온다 (NFR-002)."""
        first = await _run(RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL]))
        second = await _run(RecordingClient([TARGET_PROPOSAL, TARGET_PROPOSAL]))

        assert first["n"] == second["n"]
        assert first["cards"] == second["cards"]
        assert first["stop"] == second["stop"]


class TestStatelessness:
    def test_no_checkpointer_configured(self):
        """체크포인터를 쓰지 않는다 — `OQ-015`("AI Service는 무상태 조언자")를

        유지한다. 그래프 상태는 요청 처리 중에만 존재해야 한다.
        """
        assert reduction_graph.compiled_graph.checkpointer is None
