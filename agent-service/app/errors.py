"""统一业务异常：响应体对齐契约 ApiResponse（code/message/data）。"""


class ApiError(Exception):
    """业务异常，由 main.py 的异常处理器统一转为 ApiResponse 结构。"""

    def __init__(self, code: int, message: str, status_code: int = 400) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code
