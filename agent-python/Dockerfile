# Python Agent 服务镜像
# 构建：docker build -t northstar-agent:local ./agent-python

FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    TZ=Asia/Shanghai

WORKDIR /app

RUN useradd --create-home --shell /usr/sbin/nologin northstar

# 安装为普通包（非 editable），代码随镜像一起固化；改代码需重新构建镜像
COPY pyproject.toml ./
COPY app ./app
RUN pip install .

USER northstar
EXPOSE 8000

# 容器内必须监听 0.0.0.0，否则宿主与其他容器无法访问
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
