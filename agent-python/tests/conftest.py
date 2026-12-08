"""测试基线：强制使用 mock 模型，避免本地 .env 中的真实供应商配置影响断言。"""

import os

# 环境变量优先级高于 .env，保证本地配置了真实 Key 时单元测试仍然可离线、可重复
os.environ["LLM_PROVIDER"] = "mock"
os.environ["EMBEDDING_PROVIDER"] = "mock"
