from datetime import datetime, timezone, timedelta

from fastapi import APIRouter

KST = timezone(timedelta(hours=9))

router = APIRouter()


@router.get("/health")
def health() -> dict:
    return {
        "service": "ai-service",
        "status": "UP",
        "checkedAt": datetime.now(KST).isoformat(),
    }
