# 本地开发与部署

本文说明环境要求、两种启动方式、模型模式切换与常见配置问题。验证结果见
[verification.md](verification.md)，接口细节见 [api-contracts.md](api-contracts.md)。

## 1. 环境要求

- JDK 17：本机 `java` 仍指向 1.8，构建前需把 `JAVA_HOME` 指向 `C:\Users\lc\.jdks\ms-17.0.16`
- Maven 3.9+
- Node.js 20+ 与 npm（本机 Node 24 / npm 11）
- Python 3.11+
- Docker Desktop（Phase 2 起需要）

配置模板见 [.env.example](../.env.example)，复制为 `.env` 后填入本地值；`.env` 不提交到 Git。

## 2. 方式一：Docker Compose 一键启动（推荐）

```powershell
# 0. 准备配置
Copy-Item .env.example .env
# 必须填写：JWT_SECRET（≥32 字节）、INTERNAL_TOKEN；模型默认 mock，可不填 Key
# 国内网络建议设置：MAVEN_MIRROR_URL=https://maven.aliyun.com/repository/public

# 1. 启动全部服务（MySQL / Redis / RabbitMQ / Qdrant + Java + Python + 前端）
docker compose up -d --build
docker compose ps

# 2. 验证
# 前端：http://localhost:5173
# Java：http://localhost:8080/api/v1/health
# Python：http://localhost:8000/health
# 依赖明细：http://localhost:8080/actuator/health

# 3. 常用运维
docker compose logs -f backend-java
docker compose restart frontend   # 后端容器重建换 IP 后，Nginx 需重启重新解析服务名
docker compose down               # 停止，保留数据卷
docker compose down -v            # 清空数据库 / 向量库 / 上传文件（谨慎）
```

容器内地址全部走服务名，`.env` 中指向 localhost 的 `SPRING_DATASOURCE_URL` / `PYTHON_BASE_URL` 等
不会带进容器；`.env` 里只需要维护密码、令牌和模型配置。中间件镜像默认值即实测版本
（MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.2），离线可直接启动；如需换版本，
通过 `.env` 的 `MYSQL_IMAGE` / `REDIS_IMAGE` / `RABBITMQ_IMAGE` / `QDRANT_IMAGE` 覆盖即可。

### 2.1 镜像构建说明

| 服务 | 构建方式 | 备注 |
| --- | --- | --- |
| `backend-java` | Maven 多阶段构建，运行时只保留 JRE 与 Jar | 支持 `MAVEN_MIRROR_URL`；依赖缓存挂在 BuildKit `/root/.m2` |
| `agent-python` | `python:3.12-slim` + `pip install .` | 改代码必须重新构建镜像 |
| `frontend` | Node 构建静态产物，Nginx 托管 | `client_max_body_size 30m`，SSE 关闭代理缓冲 |

Maven Central 在本机实测约 57KB/s，冷构建可能很久；在 `.env` 中设置
`MAVEN_MIRROR_URL=https://maven.aliyun.com/repository/public` 后构建约 1 分钟（依赖已缓存时更快）。

## 3. 方式二：本机分别启动三端（开发调试）

```powershell
# 1. 只启动中间件
docker compose up -d mysql redis rabbitmq qdrant
docker compose ps

# 2. 把 .env 导入当前会话（Java 只读环境变量，不会自动读取 .env 文件）
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s].*=' } | ForEach-Object {
    $key, $value = $_ -split '=', 2
    Set-Item -Path "Env:$($key.Trim())" -Value $value.Trim()
}
# 关键变量：JWT_SECRET、INTERNAL_TOKEN（Java 与 Python 必须一致）、INTERNAL_BASE_URL、
# SPRING_DATASOURCE_*、SPRING_REDIS_*、SPRING_RABBITMQ_*、PYTHON_BASE_URL、UPLOAD_ROOT

# 3. Java（JAVA_HOME 指向 JDK 17）
$env:JAVA_HOME = "C:\Users\lc\.jdks\ms-17.0.16"
cd backend-java
mvn spring-boot:run

# 4. Python：首次安装依赖，之后只需启动
cd agent-python
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -e ".[dev]"
cd ..
# 回到仓库根目录启动，pydantic-settings 才会读到根目录的 .env（内部令牌与 Java 保持一致）
agent-python\.venv\Scripts\python.exe -m uvicorn app.main:app --app-dir agent-python --host 127.0.0.1 --port 8000

# 5. 前端
cd frontend
npm install
npm run dev
# http://localhost:5173 ，/api 由 Vite 代理到 http://localhost:8080
```

前端 Element Plus 为按需引入：模版里直接写 `<el-xxx>` 即可，`unplugin-vue-components` 会把组件与样式注入到该页面
（`src/components.d.ts` 由插件生成，随源码提交）；项目自有组件仍保持显式 `import`。
`ElMessage` / `ElMessageBox` / `ElLoading` 这类非模版用法继续显式导入，其样式已在 `main.ts` 引入，
新增同类 API 时需补一行 `element-plus/theme-chalk/el-*.css`，否则样式缺失但不报错。

注意：本机 3306 已被本地 MySQL 9.5 占用，因此 Compose 的 MySQL 宿主端口默认映射为 **3307**（容器内仍是 3306）。
`SPRING_DATASOURCE_URL` 默认也指向 `localhost:3307`，无需额外修改。

## 4. 模型配置与切换

`.env` 保持 `LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=mock` 时，索引、检索、问答、分诊与工作流全部可离线运行，
**不需要任何模型 API Key**；回答中的 `modelName` 为 `mock`，属于本地占位实现，不代表真实模型效果。

切换为 `openai_compatible` 需要配置：

```ini
LLM_PROVIDER=openai_compatible
LLM_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
LLM_API_KEY=...
LLM_MODEL=deepseek-v4.1-flash-1017

EMBEDDING_PROVIDER=openai_compatible
EMBEDDING_BASE_URL=https://api.siliconflow.cn/v1
EMBEDDING_API_KEY=...
EMBEDDING_MODEL=BAAI/bge-m3
EMBEDDING_DIMENSION=1024
```

- 容器模式：`docker compose up -d --force-recreate backend-java agent-python`
- 本机模式：重启两个进程
- 模型不可达时不会让请求失败：回答降级为模板文本并标记 `degraded=true`、`modelName=mock`
- Mock Embedding 的相似度整体偏低，`SCORE_THRESHOLD` 默认 0.1；接入真实嵌入模型后建议调回 0.3 左右并重新评估切片与 `topK`

## 5. 服务间令牌

同一台机器同时启动 Java 与 Python 时，务必保证两边的内部令牌一致：Java 读 `INTERNAL_TOKEN`，
Python 读同一键（根目录 `.env`），否则 `/internal/v1/**` 一律返回 `40101`。
容器模式下由 Compose 统一注入，不需要额外处理。

## 6. 测试命令

```powershell
# Java（JDK 17）
$env:JAVA_HOME = "C:\Users\lc\.jdks\ms-17.0.16"
cd backend-java; mvn -o test

# Python（单元测试强制 mock 模型，不需要 API Key）
agent-python\.venv\Scripts\python.exe -m pytest agent-python\tests

# 前端类型检查与构建
cd frontend; npm run type-check; npm run build
```
