"""`AI-I04` 탐색공간 축소 계약 검증 (Spec 2026-09-15-ai012-reduction-progress-streaming).

**실제 LLM 을 부르지 않는다** — `test_internal_ai.py`와 같은 방식으로
`StructuredLlm` 을 의존성 오버라이드로 바꾼다.

**AI-012부터 응답이 SSE(`text/event-stream`)다.** `TestClient`는 스트림을
끝까지 모아 `res.text`로 준다 — 실제 네트워크 스트리밍처럼 조각조각 오지
않는다. `parse_sse()`로 프레임을 `(event, data)` 목록으로 바꿔서 검증한다.

요청 검증(모르는 필드 등)은 스트림을 열기 전에 끝나므로 그 오류는 여전히
일반 HTTP `400` JSON이다 — SSE로 바뀌지 않는다.

AI-011부터 라운드마다 **안전형·과감형 두 프롬프트를 병렬 호출**한다. 이 파일의
기존 테스트(라운드당 응답 하나만 준비하던 시절 것)는 `per_round()`로 각 응답을
두 번씩 넣어 라운드당 호출 2개에 맞춘다 — **최종 `result`/`error` 이벤트의
내용에 대한 단언은 하나도 바꾸지 않았다**(응답 형태가 JSON 본문 -> SSE 이벤트로
바뀐 것만 반영했다). 채택 세부 로직은 `test_reduction_select.py`·
`test_reduction_graph.py`가 검증한다.
"""

from __future__ import annotations

import json

import pytest
from fastapi.testclient import TestClient

from app.api.routes import llm
from app.llm.client import LlmSchemaError, LlmUnavailable
from app.main import app

client = TestClient(app)


class SequencedLlm:
    """호출마다 미리 정해둔 결과나 예외를 순서대로 돌려준다.

    여러 라운드를 흉내 내려면 라운드마다 다른 응답이 필요하다 — `FakeLlm`(단일
    응답)로는 표현할 수 없다.
    """

    def __init__(self, responses: list):
        self._responses = list(responses)
        self.calls: list[dict] = []

    async def complete(self, *, system, user, schema_name, schema, temperature=None, timeout=None):
        self.calls.append(
            {"system": system, "user": user, "temperature": temperature, "timeout": timeout})
        if not self._responses:
            raise AssertionError("응답을 더 요청했지만 준비된 것이 없다")
        item = self._responses.pop(0)
        if isinstance(item, Exception):
            raise item
        return item


def use(fake: SequencedLlm):
    app.dependency_overrides[llm] = lambda: fake
    return fake


@pytest.fixture(autouse=True)
def _clear_overrides():
    yield
    app.dependency_overrides.clear()


def card(card_id: str, months: list[tuple[str, int]], locked: bool = False) -> dict:
    return {
        "cardId": card_id,
        "locked": locked,
        "months": [{"month": m, "score": s} for m, s in months],
    }


def base_request(**overrides) -> dict:
    request = {
        "currentN": 600,
        "targetN": 200,
        "floorN": 20,
        "operatingPolicy": "KEEP_RESERVE",
        "cards": [
            card("card_a", [("2026-10", 90), ("2026-11", 60), ("2026-12", 30),
                             ("2027-01", 20), ("2027-02", 10), ("2027-03", 5)]),
            card("card_b", [("2026-10", 80), ("2026-11", 40), ("2026-12", 20),
                             ("2027-01", 10), ("2027-02", 5)]),
            card("card_c", [("2026-10", 70), ("2026-11", 30)]),
        ],
        "maxRounds": 3,
    }
    request.update(overrides)
    return request


def reduce_to(card_id: str, months: list[str]) -> dict:
    return {"cardId": card_id, "months": months}


def per_round(*items):
    """라운드마다 안전형·과감형이 **같은** 응답을 받도록 각 항목을 두 번씩 편다.

    `[a, b]` -> `[a, a, b, b]`. 두 성향이 같은 값을 받으면 어느 쪽이 채택되든
    결과가 같으므로, 이 파일의 기존 단일-제안 시절 단언을 그대로 쓸 수 있다.
    """
    return [item for original in items for item in (original, original)]


def parse_sse(text: str) -> list[tuple[str, dict]]:
    """SSE 본문을 `(event, data)` 목록으로 바꾼다. 빈 줄로 프레임을 나눈다."""
    frames = []
    for block in text.strip("\n").split("\n\n"):
        if not block.strip():
            continue
        event = None
        data = None
        for line in block.split("\n"):
            if line.startswith("event: "):
                event = line[len("event: "):]
            elif line.startswith("data: "):
                data = json.loads(line[len("data: "):])
        assert event is not None and data is not None, block
        frames.append((event, data))
    return frames


def post(payload: dict) -> list[tuple[str, dict]]:
    res = client.post("/internal/ai/search-reductions", json=payload)
    assert res.status_code == 200
    assert res.headers["content-type"].startswith("text/event-stream")
    return parse_sse(res.text)


def final_event(frames: list[tuple[str, dict]]) -> tuple[str, dict]:
    """마지막 프레임 — `result` 또는 `error`."""
    event, data = frames[-1]
    assert event in ("result", "error"), f"마지막 이벤트가 {event} 다"
    return event, data


class TestSuccessFlow:
    def test_malformed_output_finishes_with_contract_error(self):
        use(SequencedLlm([{"reducedCards": [None]}] * 6))
        frames = post(base_request())
        event, body = final_event(frames)
        assert event == "error"
        assert body["code"] == "AI_SCHEMA_ERROR"
        assert [data["round"] for name, data in frames if name == "round_completed"] == [1, 2, 3]

    def test_reaches_target_in_one_round(self):
        """currentN=6*5*2=60... 목표를 600 으로 낮게 잡을 필요는 없다.

        3*3*2=18 <= 200 이 되도록 한 라운드 제안을 준다.
        """
        proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        use(SequencedLlm(per_round(proposal)))
        frames = post(base_request())

        event, body = final_event(frames)
        assert event == "result"
        assert body["stopReason"] == "TARGET_REACHED"
        assert body["targetReached"] is True
        assert body["rounds"] == 1

        # 라운드가 끝날 때마다 진행 이벤트가 먼저 나간다 (AI-012).
        assert frames[0] == ("round_completed", {"round": 1, "totalRounds": 3, "remainingN": 18})

    def test_result_n_matches_actual_product(self):
        """`resultN`은 서버가 곱셈으로 구한 값이다 — LLM 이 다른 수를 말해도 무시된다."""
        proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        use(SequencedLlm(per_round(proposal)))
        _, body = final_event(post(base_request()))

        assert body["resultN"] == 2 * 2 * 2
        product = 1
        for c in body["reducedCards"]:
            product *= len(c["months"])
        assert body["resultN"] == product

    def test_deterministic_with_same_stub(self):
        """같은 스텁으로 두 번 호출하면 완전히 같은 이벤트 흐름이 나온다 (NFR-002)."""
        proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        use(SequencedLlm(per_round(proposal)))
        first = post(base_request())
        use(SequencedLlm(per_round(proposal)))
        second = post(base_request())

        assert first == second

    def test_calls_are_temperature_zero_and_seven(self):
        """안전형(첫 호출)은 0.0, 과감형(두 번째 호출)은 0.7 이다."""
        proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        fake = use(SequencedLlm(per_round(proposal)))
        post(base_request())

        assert fake.calls[0]["temperature"] == 0.0
        assert fake.calls[1]["temperature"] == 0.7

    def test_each_round_is_capped_by_remaining_budget(self):
        """호출마다 **남은 예산**을 상한으로 넘긴다.

        이게 없으면 설정값(`LLM_TIMEOUT_SECONDS` 기본 20초)짜리 호출 하나가 AI 예산
        20초를 통째로 넘겨, 소비자(25초)가 먼저 끊고 이미 줄여둔 결과까지 버린다.
        """
        partial = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        second = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
                reduce_to("card_c", ["2026-10"]),
            ]
        }
        fake = use(SequencedLlm(per_round(partial, second)))
        post(base_request(targetN=5, floorN=1))

        assert len(fake.calls) >= 4
        for call in fake.calls:
            # 예산(20초) 안이어야 하고, 양수여야 한다.
            assert 0 < call["timeout"] <= 20.0
        # 같은 라운드의 두 호출(안전형·과감형)은 같은 남은 예산을 쓴다.
        assert fake.calls[1]["timeout"] == fake.calls[0]["timeout"]
        # 뒤 라운드일수록 남은 예산이 줄어든다 — 1라운드(calls[0]) vs 2라운드(calls[2]).
        assert fake.calls[2]["timeout"] <= fake.calls[0]["timeout"]

    def test_progress_events_fire_once_per_round(self):
        """라운드마다 `round_completed` 이벤트가 하나씩, 마지막에 `result` 하나 (AI-012)."""
        partial = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }  # 4*4*2 = 32
        second = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
                reduce_to("card_c", ["2026-10"]),
            ]
        }  # 2*2*1 = 4
        use(SequencedLlm(per_round(partial, second)))
        frames = post(base_request(targetN=5, floorN=1))

        events = [event for event, _ in frames]
        assert events == ["round_completed", "round_completed", "result"]
        assert frames[0][1] == {"round": 1, "totalRounds": 3, "remainingN": 32}
        assert frames[1][1] == {"round": 2, "totalRounds": 3, "remainingN": 4}


class TestFailureFlow:
    def test_out_of_bounds_month_reverts_round(self):
        """원본에 없는 월을 제안하면 그 라운드는 버려지고 직전 상태가 유지된다."""
        bad_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2099-01"]),  # 원본에 없는 월
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12", "2027-01", "2027-02"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        good_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        use(SequencedLlm(per_round(bad_proposal, good_proposal)))
        _, body = final_event(post(base_request()))

        # 1라운드는 버려지고 2라운드에 성공했다 — 시도 횟수(2)가 세어진다.
        assert body["rounds"] == 2
        assert body["stopReason"] == "TARGET_REACHED"

    def test_touching_locked_card_reverts_round(self):
        """잠긴 카드의 월을 바꾸면 그 라운드는 버려진다."""
        request = base_request(cards=[
            card("card_a", [("2026-10", 90), ("2026-11", 60), ("2026-12", 30)], locked=True),
            card("card_b", [("2026-10", 80), ("2026-11", 40), ("2026-12", 20),
                             ("2027-01", 10), ("2027-02", 5)]),
        ], currentN=15, targetN=5, floorN=1)

        bad_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10"]),  # locked 인데 건드림
                reduce_to("card_b", ["2026-10", "2026-11"]),
            ]
        }
        good_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
            ]
        }
        use(SequencedLlm(per_round(bad_proposal, good_proposal)))
        _, body = final_event(post(request))

        assert body["rounds"] == 2
        # locked 카드는 그대로 3개월 다 남아 있어야 한다.
        locked_result = next(c for c in body["reducedCards"] if c["cardId"] == "card_a")
        assert set(locked_result["months"]) == {"2026-10", "2026-11", "2026-12"}

    def test_all_rounds_fail_returns_error_event(self):
        """모든 라운드가 검증에 실패하면 줄인 것이 없다 — `error` 이벤트다."""
        bad_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2099-01"]),
                reduce_to("card_b", ["2026-10"]),
                reduce_to("card_c", ["2026-10"]),
            ]
        }
        use(SequencedLlm(per_round(bad_proposal, bad_proposal, bad_proposal)))
        event, body = final_event(post(base_request()))

        assert event == "error"
        assert body["code"] == "AI_SCHEMA_ERROR"

    def test_provider_unavailable_before_any_reduction(self):
        """줄인 것이 하나도 없는 상태에서 제공자 장애 — `error` 이벤트로 알린다.

        스트림이 이미 `200`으로 열렸으므로 HTTP 상태 코드로는 표현할 수 없다.
        """
        use(SequencedLlm(per_round(LlmUnavailable("no key"))))
        frames = post(base_request())

        assert len(frames) == 1  # round_completed 없이 곧장 error
        event, body = frames[0]
        assert event == "error"
        assert body["code"] == "AI_UNAVAILABLE"

    def test_provider_unavailable_after_partial_reduction(self):
        """1라운드는 성공했는데 2라운드에서 제공자가 죽으면 — 그때까지 줄인 것을

        `result` 이벤트로 낸다. 안 줄인 것보다 낫다.
        """
        partial_proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_b", ["2026-10", "2026-11", "2026-12", "2027-01"]),
                reduce_to("card_c", ["2026-10", "2026-11"]),
            ]
        }
        # 목표(200)에 못 미치는 수준으로만 줄여서 루프가 계속 돌게 한다: 4*4*2=32,
        # 이미 targetN(200) 이하다 -- 대신 targetN 을 낮게 잡아 계속 돌게 만든다.
        request = base_request(targetN=10, floorN=1)
        use(SequencedLlm(per_round(partial_proposal, LlmUnavailable("provider down"))))
        frames = post(request)

        assert frames[0] == ("round_completed", {"round": 1, "totalRounds": 3, "remainingN": 32})
        event, body = final_event(frames)
        assert event == "result"
        assert body["rounds"] == 1
        assert body["targetReached"] is False
        # 예산 소진이 아니라 제공자 장애다. 둘을 한 코드로 묶으면 운영자가 원인을
        # 잘못 읽는다 (2026-09-14 결정).
        assert body["stopReason"] == "PROVIDER_ERROR"


class TestEdgeCases:
    def test_floor_reached_stops_reduction(self):
        """다양성 하한에 닿으면 그 밑으로 줄이지 않고 멈춘다."""
        request = base_request(targetN=1, floorN=6)  # 목표는 낮지만 floor 가 더 높다
        proposal = {
            "reducedCards": [
                reduce_to("card_a", ["2026-10", "2026-11", "2026-12"]),
                reduce_to("card_b", ["2026-10", "2026-11"]),
                reduce_to("card_c", ["2026-10"]),
            ]
        }
        use(SequencedLlm(per_round(proposal)))
        _, body = final_event(post(request))

        assert body["resultN"] == 3 * 2 * 1  # == 6, floorN
        assert body["stopReason"] == "FLOOR_REACHED"
        assert body["targetReached"] is False

    def test_rejects_unknown_field(self):
        """규약 밖 필드는 조용히 무시되지 않는다 — 400 이고 값이 되비치지 않는다.

        **스트림을 열기 전** 요청 검증 단계라 여전히 일반 HTTP 400 JSON이다 —
        SSE로 바뀌지 않는다.
        """
        use(SequencedLlm(per_round()))
        payload = dict(base_request(), rawAccount="110-123-456789")
        res = client.post("/internal/ai/search-reductions", json=payload)

        assert res.status_code == 400
        assert res.headers["content-type"].startswith("application/json")
        assert res.json()["code"] == "VALIDATION_ERROR"
        assert "110-123-456789" not in res.text
        assert "rawAccount" not in res.text
