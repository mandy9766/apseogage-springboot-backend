"""설정. 환경변수로만 주입한다.

Secret 을 코드나 저장소에 두지 않는다 (CLAUDE.md §9).
`.env.example` 에는 빈 항목만 있고 실제 값은 배포 환경이 넣는다.
"""

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """LLM 제공자 설정.

    SSAFY GMS 프록시를 쓴다. OpenAI 호환 API 이므로 base_url 만 바꿔 붙는다.
    모델을 자유롭게 바꿀 수 있는 것이 GMS 의 장점이라 model 도 환경변수로 둔다.
    """

    model_config = SettingsConfigDict(env_prefix="LLM_", extra="ignore")

    # 비어 있으면 실제 호출을 하지 않는다 (아래 `configured` 참고).
    api_key: str = ""

    # GMS 는 OpenAI 기본 주소가 아니다. 명시하지 않으면 붙지 않는다.
    base_url: str = "https://gms.ssafy.io/gmsapi/api.openai.com/v1"

    model: str = "gpt-4o-mini"

    # 응답 예산 안에서 끝나야 한다. AI-11 의 LLM 단계 상한이 20초다
    # (API 공통규약 §13.5). 여기 값이 그보다 크면 소비자의 예산을 깨뜨린다.
    timeout_seconds: float = 20.0

    max_tokens: int = 2048

    # 창의성을 낮춘다. 같은 Safe Context 에 대해 답이 흔들리면
    # 사용자가 새로고침마다 다른 요약을 본다.
    temperature: float = 0.2

    @property
    def configured(self) -> bool:
        """실제 LLM 을 부를 수 있는 상태인지.

        키가 없으면 `503` 을 돌려준다. **가짜 문장을 만들어 돌려주지 않는다** —
        운영에 배포되면 사용자가 그것을 실제 분석으로 읽는다.
        """
        return bool(self.api_key.strip())


@lru_cache(maxsize=1)
def settings() -> Settings:
    """프로세스당 한 번만 읽는다."""
    return Settings()
