"""앞서가게 AI Service.

경계 (CLAUDE.md 7):
  - 의도 / Decision Card / Constraint / SearchPolicy / 설명을 만든다.
  - 잔액 · 부족액 · 이자 · Cash Gap 을 계산하거나 수정하지 않는다.
  - DB 에 직접 접근하지 않는다.
  - 외부 LLM 에는 Safe Context 만 전달한다.
"""

import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError, ResponseValidationError
from fastapi.responses import JSONResponse
from pydantic import ValidationError

from app.api.routes import router as internal_router
from app.health import router as health_router
from app.tracing import RequestTracingMiddleware, configure_app_logging

log = logging.getLogger(__name__)

app = FastAPI(
    title="앞서가게 AI Service",
    version="0.1.0",
    docs_url="/docs",
    openapi_url="/openapi.json",
)

app.include_router(health_router)
app.include_router(internal_router)
configure_app_logging()
app.add_middleware(RequestTracingMiddleware)


def _error(status: int, code: str, message: str) -> JSONResponse:
    """계약이 정한 오류 봉투 (`internal/ai.md` §3, `common.md` §8).

    <b>`code` 와 `message` 만 담는다.</b> 아래 핸들러들이 이것만 쓰는 이유가
    이 모듈의 존재 이유다 — 기본 핸들러는 입력값을 되비친다.
    """
    return JSONResponse(status_code=status, content={"code": code, "message": message})


@app.exception_handler(RequestValidationError)
async def on_request_invalid(request: Request, exc: RequestValidationError) -> JSONResponse:
    """요청 형식 오류 → `400 VALIDATION_ERROR`.

    <b>FastAPI 기본 핸들러를 쓰지 않는 이유가 두 가지다.</b>

    1. **기본 핸들러는 입력값을 응답에 넣는다.** 모르는 필드에 계좌번호가 실려
       오면 그 값이 오류 본문으로 되돌아오고 호출자의 로그에 남는다
       (`NFR-034`, `NFR-006`, `FR-AI-019`). 실제로 그랬다 —
       ``{"type":"extra_forbidden","loc":["body","rawAccount"],
       "input":"<원문 그대로>"}``.
    2. **기본 상태 코드가 `422` 다.** 계약(`internal/ai.md` §3)은 형식 오류를
       `400`, 모델 출력 오류를 `422 AI_SCHEMA_ERROR` 로 나눠 놨다. 둘이 같은
       코드면 소비자가 "내가 잘못 보냈다"와 "모델이 이상하게 답했다"를
       구분하지 못한다 — 전자는 재시도해도 소용없고 후자는 재생성 대상이다.

    필드 경로에도 사용자 입력이 들어갈 수 있으므로 오류 개수만 기록한다.
    """
    # loc에도 사용자가 지정한 필드명이 포함된다. 값뿐 아니라 경로도 기록하지 않는다.
    log.warning("요청 형식 오류. errors=%d", len(exc.errors()))

    return _error(400, "VALIDATION_ERROR", "요청 형식이 올바르지 않습니다.")


@app.exception_handler(ResponseValidationError)
async def on_response_invalid(request: Request, exc: ResponseValidationError) -> JSONResponse:
    """응답 모델 검증 실패 → `422 AI_SCHEMA_ERROR`.

    모델이 계약과 다른 모양을 돌려줬다는 뜻이다. 그대로 두면 **미처리 `500`** 이
    나가고, 소비자는 그것을 제공자 장애로 읽어 `AI_UNAVAILABLE` 경로를 탄다 —
    재생성으로 회복될 수 있는 상황인데 장애로 처리된다.

    실제로 `{"headline": []}` 를 돌려주면 `500 Internal Server Error` 였다.
    """
    log.warning("응답 모델 검증 실패. path=%s", request.url.path)
    return _error(422, "AI_SCHEMA_ERROR", "자동 정리에 실패했습니다. 직접 입력해 주세요.")


@app.exception_handler(ValidationError)
async def on_model_invalid(request: Request, exc: ValidationError) -> JSONResponse:
    """라우터 안에서 응답 객체를 만들다 난 검증 오류 → `422 AI_SCHEMA_ERROR`.

    {@code ResponseValidationError} 는 FastAPI 가 `response_model` 로 직렬화할 때
    나고, 이쪽은 우리가 직접 `NarrativeResponse(**data)` 를 만들 때 난다.
    경로가 둘이라 둘 다 막는다.

    <b>모든 예외를 잡는 핸들러는 만들지 않는다.</b> 그러면 진짜 버그가 `422` 로
    위장돼 조용히 넘어간다. Pydantic 검증 오류만 잡는다.
    """
    log.warning("응답 구성 검증 실패. path=%s errors=%d", request.url.path, exc.error_count())
    return _error(422, "AI_SCHEMA_ERROR", "자동 정리에 실패했습니다. 직접 입력해 주세요.")
