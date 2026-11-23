"""`DIAGNOSTICS_YEAR_SUMMARY` — 요약 리포트의 최근 1년 요약 (OQ-065).

소비자(financial)가 모든 숫자·달을 metrics 와 대조해 폐기하므로, 여기서 확인할 것은
**용도가 받아들여지고, 프롬프트가 주어진 값만 인용하라고 지시하는지**다.
"""

from __future__ import annotations

import pytest
from fastapi.testclient import TestClient

from app.api.routes import llm
from app.llm import prompts
from app.main import app

client = TestClient(app)

YEAR_REQUEST = {
    "purpose": "DIAGNOSTICS_YEAR_SUMMARY",
    "metrics": [
        {
            "code": "YEAR_NET_CASH_FLOW",
            "label": "최근 1년 순현금흐름 합계",
            "value": 10000000,
            "unit": "KRW",
            "period": {"from": "2025-10-01", "to": "2026-09-30"},
        },
        {
            "code": "BEST_CASH_IN_MONTH",
            "label": "현금 유입이 가장 많은 달(2026년 3월)",
            "value": 14000000,
            "unit": "KRW",
            "period": {"from": "2026-03-01", "to": "2026-03-31"},
        },
    ],
    "coverage": {"unclassifiedTransactionCount": 0, "unmatchedSettlementCount": 0},
    "sources": ["STORE"],
}

YEAR_OK = {
    "headline": "최근 1년 동안 10,000,000원이 남았어요.",
    "body": ["3월에 14,000,000원으로 가장 많이 들어왔어요."],
    "limitations": [],
    "followUpQuestions": [],
}


class FakeLlm:
    def __init__(self, result):
        self._result = result
        self.last_user: str | None = None
        self.last_schema: dict | None = None

    async def complete(self, *, system, user, schema_name, schema, temperature=None, timeout=None):
        self.last_user = user
        self.last_schema = schema
        return self._result


@pytest.fixture(autouse=True)
def _clear_overrides():
    yield
    app.dependency_overrides.clear()


def use(fake: FakeLlm) -> FakeLlm:
    app.dependency_overrides[llm] = lambda: fake
    return fake


def test_year_purpose_is_accepted_and_returns_sentences():
    use(FakeLlm(YEAR_OK))

    res = client.post("/internal/ai/narratives", json=YEAR_REQUEST)

    assert res.status_code == 200
    assert res.json()["headline"] == YEAR_OK["headline"]


def test_prompt_uses_the_year_guide_and_lists_metrics_verbatim():
    fake = use(FakeLlm(YEAR_OK))

    client.post("/internal/ai/narratives", json=YEAR_REQUEST)

    assert prompts._PURPOSE_GUIDE["DIAGNOSTICS_YEAR_SUMMARY"] in fake.last_user
    # 월 요약 지시가 섞이지 않는다.
    assert prompts._PURPOSE_GUIDE["DIAGNOSTICS_SUMMARY"] not in fake.last_user
    assert "10,000,000원" in fake.last_user
    assert "현금 유입이 가장 많은 달(2026년 3월): 14,000,000원 [BEST_CASH_IN_MONTH]" in fake.last_user


def test_year_guide_forbids_new_numbers_and_forecasts():
    guide = prompts._PURPOSE_GUIDE["DIAGNOSTICS_YEAR_SUMMARY"]

    assert "그대로" in guide
    assert "새 숫자" in guide
    assert "전망" in guide


def test_year_summary_keeps_the_plain_narrative_schema():
    """진단 요약과 같은 모양이다 — financial 은 headline·body·limitations 를 읽는다."""
    fake = use(FakeLlm(YEAR_OK))

    client.post("/internal/ai/narratives", json=YEAR_REQUEST)

    assert fake.last_schema is prompts.NARRATIVE_SCHEMA
