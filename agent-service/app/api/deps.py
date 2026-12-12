"""内部接口鉴权：校验 X-Internal-Token 头（常量时间比较，防时序攻击）。"""

import hmac

from fastapi import Header

from ..config import settings
from ..errors import ApiError


async def verify_internal_token(
    x_internal_token: str = Header(default="", alias="X-Internal-Token"),
) -> None:
    """校验后端传递的内部令牌；失败抛 1001（认证段错误码）。"""
    if not hmac.compare_digest(x_internal_token.encode(), settings.internal_token.encode()):
        raise ApiError(1001, "内部鉴权失败：X-Internal-Token 无效", status_code=401)
