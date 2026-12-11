"""代码知识图谱：轻量有向图模型与 JSON 序列化（C2-4）。

对齐说明书 4.4.2：解析仓库形成「项目 → 文件 → 类 → 函数」层级结构，
抽取 import / 调用 / 继承关系；MVP 阶段为内存有向图 + 磁盘序列化缓存
（见 cache.py），后续可迁移 Neo4j（仅替换持久层，查询 API 不变）。
"""

import json
from dataclasses import dataclass
from enum import Enum
from typing import Any

# 序列化格式版本：变更时旧缓存自动失效
GRAPH_SCHEMA_VERSION = 1


class NodeKind(str, Enum):
    """图谱节点类型（层级：project → file → class → function）。"""

    PROJECT = "project"
    FILE = "file"
    CLASS = "class"
    FUNCTION = "function"


class EdgeKind(str, Enum):
    """图谱边类型。"""

    CONTAINS = "contains"  # 层级包含（file→class、class→method、file→function）
    IMPORT = "import"  # 文件依赖（file→file）
    CALL = "call"  # 函数调用（function→function，启发式解析）
    EXTENDS = "extends"  # 继承 / 实现（class→class）


@dataclass(slots=True)
class Node:
    """图谱节点。

    node_id 形如 ``project:仓库名`` / ``file:src/App.java`` /
    ``class:src/App.java#App`` / ``function:src/App.java#App.main``。
    """

    node_id: str
    kind: NodeKind
    name: str
    path: str = ""
    start_line: int = 1
    end_line: int = 1


@dataclass(slots=True)
class Edge:
    """有向边（source → target）。"""

    source: str
    target: str
    kind: EdgeKind


def build_node_id(kind: NodeKind, path: str, name: str = "") -> str:
    """按约定生成节点 ID（确保符号在同一文件内可唯一定位）。"""
    if kind is NodeKind.PROJECT:
        return f"project:{name}"
    if kind is NodeKind.FILE:
        return f"file:{path}"
    return f"{kind.value}:{path}#{name}"


class CodeGraph:
    """轻量有向图：节点表 + 边表（含出入索引与去重集合）。

    边两端节点必须已存在（保持图闭合）；重复边（同 source/target/kind）幂等忽略。
    """

    def __init__(self) -> None:
        self.nodes: dict[str, Node] = {}
        self.edges: list[Edge] = []
        self._out: dict[str, list[Edge]] = {}
        self._in: dict[str, list[Edge]] = {}
        self._edge_keys: set[tuple[str, str, str]] = set()

    # ------------------------------------------------------------------
    # 构建
    # ------------------------------------------------------------------

    def add_node(self, node: Node) -> Node:
        """添加节点（同 ID 覆盖，便于重建时更新行号）。"""
        self.nodes[node.node_id] = node
        return node

    def add_edge(self, edge: Edge) -> bool:
        """添加边；端点不存在或重复时返回 False。"""
        if edge.source not in self.nodes or edge.target not in self.nodes:
            return False
        key = (edge.source, edge.target, edge.kind.value)
        if key in self._edge_keys:
            return False
        self._edge_keys.add(key)
        self.edges.append(edge)
        self._out.setdefault(edge.source, []).append(edge)
        self._in.setdefault(edge.target, []).append(edge)
        return True

    # ------------------------------------------------------------------
    # 查询
    # ------------------------------------------------------------------

    def get(self, node_id: str) -> Node | None:
        return self.nodes.get(node_id)

    def nodes_of(self, kind: NodeKind) -> list[Node]:
        return [node for node in self.nodes.values() if node.kind is kind]

    def lookup(self, name: str, kind: NodeKind | None = None,
               path: str | None = None) -> list[Node]:
        """按名称（及可选类型/路径）查找节点，用于跨文件符号解析。"""
        result = []
        for node in self.nodes.values():
            if node.name != name:
                continue
            if kind is not None and node.kind is not kind:
                continue
            if path is not None and node.path != path:
                continue
            result.append(node)
        return result

    def children(self, node_id: str) -> list[Node]:
        """层级包含的子节点（contains 出边）。"""
        return [
            self.nodes[edge.target]
            for edge in self._out.get(node_id, [])
            if edge.kind is EdgeKind.CONTAINS and edge.target in self.nodes
        ]

    def parent_of(self, node_id: str) -> Node | None:
        """层级包含的父节点（contains 入边，取第一个）。"""
        for edge in self._in.get(node_id, []):
            if edge.kind is EdgeKind.CONTAINS and edge.source in self.nodes:
                return self.nodes[edge.source]
        return None

    def callees(self, node_id: str) -> list[Node]:
        """出向函数调用（我调用了谁）。"""
        return self._targets(node_id, EdgeKind.CALL)

    def callers(self, node_id: str) -> list[Node]:
        """入向函数调用（谁调用了我）。"""
        return self._sources(node_id, EdgeKind.CALL)

    def adjacency(self, node_id: str) -> list[Node]:
        """无向邻域（任意边类型），供 MCTS 扩展使用。"""
        seen: dict[str, Node] = {}
        for edge in self._out.get(node_id, []):
            if edge.target in self.nodes:
                seen[edge.target] = self.nodes[edge.target]
        for edge in self._in.get(node_id, []):
            if edge.source in self.nodes:
                seen[edge.source] = self.nodes[edge.source]
        return list(seen.values())

    def stats(self) -> dict[str, int]:
        """节点/边计数（阶段摘要与指标用）。"""
        counts = {kind.value: 0 for kind in NodeKind}
        for node in self.nodes.values():
            counts[node.kind.value] += 1
        result = {"nodes": len(self.nodes), "edges": len(self.edges)}
        result.update({f"nodes_{key}": value for key, value in counts.items()})
        return result

    def _targets(self, node_id: str, kind: EdgeKind) -> list[Node]:
        return [
            self.nodes[edge.target]
            for edge in self._out.get(node_id, [])
            if edge.kind is kind and edge.target in self.nodes
        ]

    def _sources(self, node_id: str, kind: EdgeKind) -> list[Node]:
        return [
            self.nodes[edge.source]
            for edge in self._in.get(node_id, [])
            if edge.kind is kind and edge.source in self.nodes
        ]

    # ------------------------------------------------------------------
    # 序列化
    # ------------------------------------------------------------------

    def to_dict(self) -> dict[str, Any]:
        return {
            "version": GRAPH_SCHEMA_VERSION,
            "nodes": [
                {
                    "id": node.node_id,
                    "kind": node.kind.value,
                    "name": node.name,
                    "path": node.path,
                    "start_line": node.start_line,
                    "end_line": node.end_line,
                }
                for node in self.nodes.values()
            ],
            "edges": [
                {"source": edge.source, "target": edge.target, "kind": edge.kind.value}
                for edge in self.edges
            ],
        }

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "CodeGraph":
        graph = cls()
        for item in data.get("nodes", []):
            graph.add_node(Node(
                node_id=item["id"],
                kind=NodeKind(item["kind"]),
                name=item.get("name", ""),
                path=item.get("path", ""),
                start_line=int(item.get("start_line", 1)),
                end_line=int(item.get("end_line", 1)),
            ))
        for item in data.get("edges", []):
            graph.add_edge(Edge(
                source=item["source"],
                target=item["target"],
                kind=EdgeKind(item["kind"]),
            ))
        return graph

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), ensure_ascii=False, indent=1)

    @classmethod
    def from_json(cls, text: str) -> "CodeGraph":
        data = json.loads(text)
        if data.get("version") != GRAPH_SCHEMA_VERSION:
            raise ValueError(f"图谱缓存版本不兼容（期望 {GRAPH_SCHEMA_VERSION}）")
        return cls.from_dict(data)
