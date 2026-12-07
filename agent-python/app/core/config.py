"""配置加载：全部来自环境变量，不在代码中写死密钥。"""

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", case_sensitive=False)

    app_env: str = "local"
    service_name: str = "northstar-agent"
    service_version: str = "0.1.0"
    log_level: str = "INFO"

    # 对话模型：provider=mock 时无需任何 Key
    llm_provider: str = "mock"
    llm_base_url: str = ""
    llm_api_key: str = ""
    llm_model: str = "deepseek-flash"
    llm_timeout_seconds: float = 30.0
    llm_max_retries: int = 1
    llm_temperature: float = 0.2

    # Embedding 模型
    embedding_provider: str = "mock"
    embedding_base_url: str = ""
    embedding_api_key: str = ""
    embedding_model: str = ""
    embedding_dimension: int = 1024

    # 向量库
    qdrant_url: str = "http://localhost:6333"
    qdrant_collection: str = "northstar_knowledge"
    qdrant_api_key: str = ""
    qdrant_timeout_seconds: float = 10.0

    # 调用 Java 内部 API
    java_internal_base_url: str = "http://localhost:8080"
    internal_token: str = ""
    java_timeout_seconds: float = 3.0

    # 切片与检索
    chunk_size: int = 800
    chunk_overlap: int = 120
    retrieval_top_k: int = 5
    # Mock Embedding 使用词法特征哈希，相似度整体偏低；0.1 适合本地演示，真实嵌入可用 0.3
    score_threshold: float = 0.1

    # 限制与异步任务
    max_document_bytes: int = 20 * 1024 * 1024
    index_callback_retries: int = 3
    workflow_timeout_seconds: float = 120.0
    tool_timeout_seconds: float = 3.0

    @property
    def llm_model_configured(self) -> bool:
        return self.llm_provider == "mock" or bool(self.llm_api_key)

    @property
    def embedding_model_configured(self) -> bool:
        return self.embedding_provider == "mock" or bool(self.embedding_api_key)


@lru_cache
def get_settings() -> Settings:
    return Settings()
