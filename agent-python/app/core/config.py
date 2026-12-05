"""配置加载：全部来自环境变量，不在代码中写死密钥。"""

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", case_sensitive=False)

    app_env: str = "local"
    service_name: str = "northstar-agent"
    service_version: str = "0.1.0"
    log_level: str = "INFO"

    # 调用 Java 内部 API
    java_internal_base_url: str = "http://localhost:8080"
    internal_token: str = ""

    # 向量库与模型供应商
    qdrant_url: str = "http://localhost:6333"
    qdrant_collection: str = "northstar_knowledge"
    llm_provider: str = "mock"
    llm_api_key: str = ""
    llm_model: str = "deepseek-flash"


@lru_cache
def get_settings() -> Settings:
    return Settings()
