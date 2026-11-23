"""GMS(OpenAI 호환) 구조화 출력 클라이언트.

`httpx` 로 직접 부른다. OpenAI SDK 를 쓰지 않는 이유:

* 쓰는 것이 `chat/completions` 하나다. SDK 는 그 한 호출을 위해 큰 의존성을 들인다
* GMS 는 프록시라 SDK 가 기대하는 부가 엔드포인트(models, files 등)를 보장하지 않는다
* `httpx` 는 이미 의존성에 있다

호출 규약은 `docs/api-spec/common.md` §13.5 를 따른다 — **타임아웃은 호출자가 정한다.**
"""

from __future__ import annotations

import json
from typing import Any

import httpx

from app.config import Settings


class LlmError(RuntimeError):
    """LLM 호출 실패.

    메시지에 프롬프트나 응답 본문을 담지 않는다 (`AI-15` 명세 §6, `NFR-034`).
    """


class LlmUnavailable(LlmError):
    """장애·타임아웃·키 미설정. 소비자는 `503` 으로 받는다."""


class LlmRateLimited(LlmError):
    """제공자 사용량 제한. 소비자는 `429` 로 받는다."""


class LlmSchemaError(LlmError):
    """구조화 출력이 스키마를 지키지 않았다. 소비자는 `422` 로 받는다."""


class StructuredLlm:
    """JSON Schema 를 강제해 부른다.

    자유 텍스트를 받아 파싱하지 않는다. 파싱은 실패 모드가 많고, 실패하면
    "AI 가 뭔가 말했지만 쓸 수 없다"가 되어 사용자에게 설명할 수 없다.
    `response_format` 으로 스키마를 강제하면 실패가 명확한 오류로 온다.
    """

    def __init__(self, config: Settings, client: httpx.AsyncClient | None = None) -> None:
        self._config = config
        self._client = client

    async def complete(
        self,
        *,
        system: str,
        user: str,
        schema_name: str,
        schema: dict[str, Any],
        temperature: float | None = None,
        timeout: float | None = None,
    ) -> dict[str, Any]:
        """스키마에 맞는 JSON 을 돌려준다.

        :param temperature: 이 호출만 설정값을 덮어쓴다. `None`이면 설정값(`0.2`)을
            쓴다 — 전역 설정을 바꾸면 다른 호출의 표현력까지 함께 움직인다.
            `AI-I04`(탐색공간 축소)는 AI-011부터 한 라운드에 **성향이 다른 두 호출**을
            보낸다 — 안전형 `0.0`, 과감형 `0.7`. 재현 보장은 더 이상 `temperature=0`에
            기대지 않는다(Spec `2026-09-15-ai011-langgraph-parallel-reduction` §핵심 설계 4):
            숫자는 전부 결정론적 코드가 계산하고, 결과는 Job 멱등성과 저장으로 고정된다.
        :param timeout: 이 호출만 기다릴 최대 초. `None`이면 설정값(`20초`)을 쓴다.
            **루프 안에서 부르는 호출은 남은 예산을 넘겨야 한다** — 설정값이 총예산보다
            크면 라운드 하나가 예산을 통째로 넘겨버리고, 그때는 소비자가 먼저 연결을
            끊어 이미 줄여놓은 결과까지 버려진다 (`AI-I04` §4).
        :raises LlmUnavailable: 키 미설정 · 타임아웃 · 5xx · 네트워크 오류
        :raises LlmRateLimited: 429
        :raises LlmSchemaError: 응답이 JSON 이 아니거나 스키마를 벗어남
        """
        if not self._config.configured:
            # 가짜 문장을 만들어 돌려주지 않는다. 키가 없으면 없다고 알린다.
            raise LlmUnavailable("LLM_API_KEY 가 설정되지 않았다")

        payload = {
            "model": self._config.model,
            "messages": [
                # OpenAI 최신 규약의 `developer` 롤을 쓴다. GMS 예시도 이 형태다.
                {"role": "developer", "content": system},
                {"role": "user", "content": user},
            ],
            "max_tokens": self._config.max_tokens,
            "temperature": temperature if temperature is not None else self._config.temperature,
            "response_format": {
                "type": "json_schema",
                "json_schema": {
                    "name": schema_name,
                    "strict": True,
                    "schema": schema,
                },
            },
        }

        try:
            data = await self._post(payload, timeout)
        except httpx.TimeoutException as exc:
            raise LlmUnavailable("LLM 응답이 예산을 초과했다") from exc
        except httpx.HTTPError as exc:
            raise LlmUnavailable("LLM 호출에 실패했다") from exc

        return self._parse(data)

    async def _post(self, payload: dict[str, Any], timeout: float | None = None) -> dict[str, Any]:
        url = f"{self._config.base_url.rstrip('/')}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self._config.api_key}",
            "Content-Type": "application/json",
        }
        effective_timeout = timeout if timeout is not None else self._config.timeout_seconds

        if self._client is not None:
            # 주입된 클라이언트에도 호출별 상한을 건다 — 클라이언트 생성 시점의 값으로
            # 고정하면 루프가 남은 예산을 제어할 수 없다.
            response = await self._client.post(
                url, headers=headers, json=payload, timeout=effective_timeout)
        else:
            async with httpx.AsyncClient(timeout=effective_timeout) as client:
                response = await client.post(url, headers=headers, json=payload)

        if response.status_code == 429:
            raise LlmRateLimited("LLM 제공자 사용량 제한")
        if response.status_code >= 500:
            raise LlmUnavailable(f"LLM 제공자 오류 status={response.status_code}")
        if response.status_code >= 400:
            # 4xx 는 우리 요청이 잘못된 것이다. 스키마·모델명·토큰 상한을 본다.
            # 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다.
            raise LlmSchemaError(f"LLM 요청이 거절됐다 status={response.status_code}")

        try:
            return response.json()
        except (ValueError, UnicodeDecodeError) as exc:
            raise LlmSchemaError("LLM 제공자 응답이 JSON 이 아니다") from exc

    @staticmethod
    def _parse(data: dict[str, Any]) -> dict[str, Any]:
        """`choices[0].message.content` 의 JSON 문자열을 객체로 만든다."""
        try:
            content = data["choices"][0]["message"]["content"]
        except (KeyError, IndexError, TypeError) as exc:
            raise LlmSchemaError("LLM 응답 구조가 예상과 다르다") from exc

        if not isinstance(content, str) or not content.strip():
            # 안전 필터가 응답을 비우는 경우가 있다. 빈 값을 통과시키면
            # 빈 요약이 정상으로 나간다.
            raise LlmSchemaError("LLM 응답이 비어 있다")

        try:
            parsed = json.loads(content)
        except json.JSONDecodeError as exc:
            raise LlmSchemaError("LLM 응답이 JSON 이 아니다") from exc

        if not isinstance(parsed, dict):
            raise LlmSchemaError("LLM 응답이 객체가 아니다")

        return parsed
