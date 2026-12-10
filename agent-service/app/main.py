"""Agent 服务入口。

启动：uvicorn app.main:app --port 8000
"""

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from .api.internal import router as internal_router
from .config import DEFAULT_DEV_TOKEN, settings
from .errors import ApiError

logger = logging.getLogger("agent-service")


@asynccontextmanager
async def lifespan(_: FastAPI):
    if settings.internal_token == DEFAULT_DEV_TOKEN:
        logger.warning("INTERNAL_TOKEN 使用开发默认值，生产/联调环境必须通过环境变量覆盖")
    logger.info("%s v%s 启动完成", settings.app_name, settings.version)
    yield


app = FastAPI(
    title="CodeReview Copilot Agent Service",
    version=settings.version,
    lifespan=lifespan,
    docs_url="/internal/docs",  # 内部服务，文档挂在内网路径
    openapi_url="/internal/openapi.json",
)

app.include_router(internal_router)


@app.exception_handler(ApiError)
async def handle_api_error(_: Request, exc: ApiError) -> JSONResponse:
    """业务异常统一输出契约 ApiResponse 结构。"""
    return JSONResponse(
        status_code=exc.status_code,
        content={"code": exc.code, "message": exc.message, "data": None},
    )


@app.exception_handler(RequestValidationError)
async def handle_validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
    """参数校验失败 → 2001（参数段错误码）。"""
    return JSONResponse(
        status_code=422,
        content={"code": 2001, "message": f"请求参数不合法：{exc.errors()[:3]}", "data": None},
    )
