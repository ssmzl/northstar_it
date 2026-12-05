"""通用响应模型：JSON 字段使用 camelCase，与 Java 侧契约一致。"""

from typing import Generic, TypeVar

from pydantic import BaseModel, ConfigDict
from pydantic.alias_generators import to_camel

T = TypeVar("T")


class CamelModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)


class ApiResponse(CamelModel, Generic[T]):
    code: int = 0
    message: str = "success"
    data: T | None = None
    trace_id: str = ""
