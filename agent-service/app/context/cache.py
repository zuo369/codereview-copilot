"""图谱磁盘序列化缓存（C2-4，说明书 361 行 MVP 路线）。

缓存键 = 仓库标识（id / branch / commit）+ 文件内容摘要：内容变化自动失效；
文件损坏或版本不兼容按未命中处理（返回 None，由调用方重建，不影响主流程）。
缓存目录由 settings.graph_cache_dir 配置（空 = ~/.crc/graphs），测试可指向临时目录。
"""

import hashlib
import os
import tempfile
from pathlib import Path

from ..config import settings
from ..schemas.review import FileContext, RepositoryRef
from .graph import CodeGraph

_CACHE_SUFFIX = ".json"


def cache_key(repository: RepositoryRef, files: list[FileContext]) -> str:
    """计算缓存键：仓库标识 + 按路径排序的文件内容摘要（SHA-256 前 32 位）。"""
    digest = hashlib.sha256()
    digest.update(f"{repository.id}|{repository.branch}|{repository.commit}".encode("utf-8"))
    for file_ctx in sorted(files, key=lambda item: item.path):
        digest.update(b"\x00" + file_ctx.path.encode("utf-8", "ignore"))
        digest.update(b"\x00" + file_ctx.content.encode("utf-8", "ignore"))
    return digest.hexdigest()[:32]


def cache_dir() -> Path:
    """缓存目录（不存在时自动创建）。"""
    base = settings.graph_cache_dir.strip()
    directory = Path(base) if base else Path.home() / ".crc" / "graphs"
    directory.mkdir(parents=True, exist_ok=True)
    return directory


def load_cached(key: str) -> CodeGraph | None:
    """读取缓存图谱；未命中、损坏或版本不兼容时返回 None（不抛异常）。"""
    path = cache_dir() / f"{key}{_CACHE_SUFFIX}"
    if not path.is_file():
        return None
    try:
        return CodeGraph.from_json(path.read_text(encoding="utf-8"))
    except (OSError, ValueError, KeyError):
        return None


def save_cached(key: str, graph: CodeGraph) -> Path:
    """原子写入缓存（临时文件 + 替换），返回缓存文件路径。"""
    directory = cache_dir()
    path = directory / f"{key}{_CACHE_SUFFIX}"
    fd, tmp_name = tempfile.mkstemp(dir=directory, suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            handle.write(graph.to_json())
        os.replace(tmp_name, path)
    except OSError:
        Path(tmp_name).unlink(missing_ok=True)
        raise
    return path


def clear_cache() -> int:
    """清空缓存目录下的图谱文件，返回删除数量。"""
    removed = 0
    for path in cache_dir().glob(f"*{_CACHE_SUFFIX}"):
        try:
            path.unlink()
            removed += 1
        except OSError:
            continue
    return removed
