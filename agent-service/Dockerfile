# CodeReview Copilot — Agent 服务镜像（C3-2）
# 构建：由 deploy/docker-compose.yml 统一构建（docker build ./agent-service 等效）
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /app

# 先装依赖（利用层缓存：仅 requirements 变化时才重装）
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app

EXPOSE 8000

# 单实例无状态服务；横向扩展时图谱缓存需外置（说明书 8.4 部署演进路径）
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
