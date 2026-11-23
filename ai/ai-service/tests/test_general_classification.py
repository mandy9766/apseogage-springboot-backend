from fastapi.testclient import TestClient
from app.main import app
from app.api.routes import llm
from tests.test_internal_ai import FakeLlm

client = TestClient(app)

def test_general_transaction_uses_real_category_and_no_recurring_evidence():
    fake = FakeLlm(result={"category": "FIXED_OPEX", "confidence": 0.91, "reason": "월세 지출 근거"})
    app.dependency_overrides[llm] = lambda: fake
    try:
        response = client.post("/internal/ai/transaction-classifications/general", json={"direction": "OUT", "memoKeywords": ["월세", "수수료"]})
        assert response.status_code == 200
        assert response.json()["category"] == "FIXED_OPEX"
        assert "occurrenceCount" not in fake.last_user
    finally:
        app.dependency_overrides.clear()

def test_general_rejects_empty_and_oversized_evidence():
    for keywords in ([" "], ["x" * 501], []):
        response = client.post("/internal/ai/transaction-classifications/general", json={"direction": "OUT", "memoKeywords": keywords})
        assert response.status_code == 400

def test_general_rejects_out_of_contract_llm_response():
    fake = FakeLlm(result={"category": "RENT", "confidence": 0.91, "reason": "월세"})
    app.dependency_overrides[llm] = lambda: fake
    try:
        response = client.post("/internal/ai/transaction-classifications/general", json={"direction": "OUT", "memoKeywords": ["월세"]})
        assert response.status_code == 422
    finally:
        app.dependency_overrides.clear()


def test_general_preserves_merchant_and_description_in_llm_prompt():
    fake = FakeLlm(result={"category": "MATERIAL_COST", "confidence": 0.9, "reason": "생두 납품"})
    app.dependency_overrides[llm] = lambda: fake
    try:
        response = client.post("/internal/ai/transaction-classifications/general", json={"direction": "OUT", "memoKeywords": ["합동커피상사", "9월 생두 납품", "계좌 110-123-456789"]})
        assert response.status_code == 200
        assert "합동커피상사" in fake.last_user
        assert "9월 생두 납품" in fake.last_user
        assert "110-123-456789" not in fake.last_user
    finally:
        app.dependency_overrides.clear()
