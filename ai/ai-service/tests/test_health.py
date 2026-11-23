from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_returns_up():
    res = client.get("/health")
    assert res.status_code == 200
    body = res.json()
    assert body["service"] == "ai-service"
    assert body["status"] == "UP"


def test_health_time_is_kst():
    """전 구간 Asia/Seoul 고정 (docs 3-1). 응답 시각에 +09:00 offset 이 있어야 한다."""
    res = client.get("/health")
    assert "+09:00" in res.json()["checkedAt"]
