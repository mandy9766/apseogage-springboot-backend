"""BE-008 / AI-I02 정산 가정 설명. 제공자 호출은 기존 dependency로 대체한다."""

import copy

from fastapi.testclient import TestClient
import pytest

from app.api.routes import llm
from app.main import app
from app.config import Settings
from app.llm.client import StructuredLlm


class RecordingLlm:
    async def complete(self, *, system, user, schema_name, schema, temperature=None, timeout=None):
        self.system, self.user = system, user
        return {
            "headline": "추정 실효 공제율은 2.0123%입니다.",
            "body": ["확인 전 추정 가정입니다."],
            "limitations": ["표본이 적으면 추정 조건이 달라질 수 있습니다."],
            "followUpQuestions": ["이 추정 조건을 확인해 주시겠어요?"],
        }


REQUEST = {
    "purpose": "SETTLEMENT_ASSUMPTION_REVIEW",
    "metrics": [
        {"code": "EFFECTIVE_DEDUCTION_RATE", "label": "추정 실효 공제율", "value": 2.0123, "unit": "PERCENT"},
        {"code": "SAMPLE_COUNT", "label": "근거 표본", "value": 3, "unit": "COUNT"},
    ],
    "sources": ["STORE"],
    "settlementReview": {
        "estimateStatus": "ESTIMATED", "decisionStatus": "NONE",
        "dayBasis": "CALENDAR_DAYS", "isMock": False,
    },
}


@pytest.fixture
def client():
    recorder = RecordingLlm()
    app.dependency_overrides[llm] = lambda: recorder
    with TestClient(app) as http:
        yield http, recorder
    app.dependency_overrides.clear()


def test_reuses_narratives_with_exact_rate_and_unconfirmed_context(client):
    http, recorder = client
    response = http.post("/internal/ai/narratives", json=REQUEST)
    assert response.status_code == 200
    assert "2.0123%" in recorder.user
    assert "EFFECTIVE_DEDUCTION_RATE: 추정 실효 공제율은 2.0123%입니다." in recorder.user
    assert "SAMPLE_COUNT: 일대일 대응 표본 수는 3건입니다." in recorder.user
    assert "미확정" in recorder.user
    assert "CALENDAR_DAYS" in recorder.user
    assert "추정" in recorder.system
    assert "입금" in recorder.system
    assert response.json()["followUpQuestions"]


@pytest.mark.parametrize("decision", ["CONFIRMED", "MODIFIED", "DEFERRED"])
def test_existing_decision_and_mock_data_do_not_become_current_approval(client, decision):
    http, recorder = client
    request = copy.deepcopy(REQUEST)
    request["settlementReview"].update(decisionStatus=decision, isMock=True)
    assert http.post("/internal/ai/narratives", json=request).status_code == 200
    assert f"기존 사용자 결정: {decision}" in recorder.user
    assert "미확정 추정" in recorder.user
    assert "샘플 자료" in recorder.user


def test_unconfigured_real_client_returns_unavailable_instead_of_generated_text(client):
    http, _ = client
    app.dependency_overrides[llm] = lambda: StructuredLlm(Settings(api_key=""))
    response = http.post("/internal/ai/narratives", json=REQUEST)
    assert response.status_code == 503
    assert response.json()["code"] == "AI_UNAVAILABLE"
    assert "headline" not in response.json()


@pytest.mark.parametrize("mutation", ["missing", "wrong_purpose", "business_days", "raw_account", "not_estimated"])
def test_rejects_invalid_or_misplaced_review_context(client, mutation):
    http, _ = client
    request = copy.deepcopy(REQUEST)
    if mutation == "missing":
        del request["settlementReview"]
    elif mutation == "wrong_purpose":
        request["purpose"] = "DIAGNOSTICS_SUMMARY"
    elif mutation == "business_days":
        request["settlementReview"]["dayBasis"] = "BUSINESS_DAYS"
    elif mutation == "not_estimated":
        request["settlementReview"]["estimateStatus"] = "INSUFFICIENT_DATA"
    else:
        request["settlementReview"]["accountNumber"] = "synthetic-account"
    assert http.post("/internal/ai/narratives", json=request).status_code == 400
