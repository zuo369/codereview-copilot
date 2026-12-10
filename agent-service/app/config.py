"""服务配置：全部来自环境变量（.env 可选，不入库）。

变量名与根目录 .env.example 对齐：INTERNAL_TOKEN / MODEL_DEFAULT / ERNIE_API_KEY 等。
"""

from pydantic_settings import BaseSettings, SettingsConfigDict

DEFAULT_DEV_TOKEN = "dev-internal-token"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    app_name: str = "codereview-agent-service"
    version: str = "0.1.0"

    # 内部鉴权：后端 ↔ Agent 服务共享令牌
    internal_token: str = DEFAULT_DEV_TOKEN

    # 模型配置（2026-12 千帆实测可用 ID；真实调用在 C2-5 接入）
    model_default: str = "ernie-5.1"
    ernie_api_key: str = ""
    ernie_secret_key: str = ""

    # 模型服务端点与调用参数（C2-5）
    # 文心：百度千帆 v2（OpenAI 兼容协议，Bearer 鉴权）
    ernie_base_url: str = "https://qianfan.baidubce.com/v2"
    # OpenAI 兼容预留（如 DeepSeek）：配置 base_url + api_key 即可启用
    openai_compat_base_url: str = ""
    openai_compat_api_key: str = ""
    llm_timeout_seconds: float = 60.0
    llm_max_retries: int = 2
    llm_backoff_base_seconds: float = 0.5

    # mock 编排阶段间隔（毫秒），联调时可调小
    mock_stage_delay_ms: int = 400


settings = Settings()
