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

    # 模型配置（真实调用在 C2-5 接入）
    model_default: str = "ernie-4.0"
    ernie_api_key: str = ""
    ernie_secret_key: str = ""

    # mock 编排阶段间隔（毫秒），联调时可调小
    mock_stage_delay_ms: int = 400


settings = Settings()
