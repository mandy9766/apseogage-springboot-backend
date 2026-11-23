FROM python:3.12-slim AS build
WORKDIR /app

# uv 로 잠금 파일 기준 설치 — 재현 가능한 빌드
COPY --from=ghcr.io/astral-sh/uv:0.12.6 /uv /usr/local/bin/uv
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project

COPY app app
RUN uv sync --frozen --no-dev

FROM python:3.12-slim
WORKDIR /app

ENV TZ=Asia/Seoul
RUN apt-get update && apt-get install -y --no-install-recommends tzdata curl && \
    ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone && \
    rm -rf /var/lib/apt/lists/* && \
    useradd -m -u 1001 app

COPY --from=build --chown=app:app /app /app
ENV PATH="/app/.venv/bin:$PATH"
USER app

EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
