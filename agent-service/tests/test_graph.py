"""知识图谱构建与缓存（C2-4）。

覆盖：Python/Java/TS 建图（层级 / import / 调用 / 继承）、JSON 序列化往返、
磁盘缓存命中与失效、语法错误降级、边去重与端点约束。
"""

from pathlib import Path

from app.config import settings
from app.context.cache import cache_key, clear_cache, load_cached, save_cached
from app.context.graph import CodeGraph, Edge, EdgeKind, Node, NodeKind, build_node_id
from app.context.parser import build_graph
from app.schemas.review import FileContext, RepositoryRef

# ----------------------------------------------------------------------
# 样例源码
# ----------------------------------------------------------------------

MODELS_PY = '''\
from dataclasses import dataclass


class User:
    def save(self):
        self._normalize()
        return True

    def _normalize(self):
        return None


class Admin(User):
    pass


def load_user(name):
    user = User()
    user.save()
    return user
'''

SERVICE_PY = '''\
from app import models


def run():
    return models.load_user("x")
'''

BASE_JAVA = '''\
package com.example;

public abstract class BaseService {
    public boolean save(String name) {
        return true;
    }
}
'''

DEMO_JAVA = '''\
package com.example;

import java.util.List;
import com.example.BaseService;

public class Demo extends BaseService implements Runnable {
    private int count = 0;

    public void run() {
        helper();
        int x = count + 1;
    }

    private void helper() {
        System.out.println("hi");
    }
}
'''

UTILS_TS = '''\
export function helper(): void {
  console.log('x');
}
'''

MAIN_TS = '''\
import { helper } from './utils';

export function main(): void {
  run();
  helper();
}

const run = async () => {
  return 1;
};
'''


def _file(path: str, language: str, content: str) -> FileContext:
    return FileContext(path=path, language_id=language, content=content)


def _python_files() -> list[FileContext]:
    return [
        _file("app/models.py", "python", MODELS_PY),
        _file("app/service.py", "python", SERVICE_PY),
    ]


def _edges_of(graph: CodeGraph, kind: EdgeKind) -> set[tuple[str, str]]:
    return {(edge.source, edge.target) for edge in graph.edges if edge.kind is kind}


# ----------------------------------------------------------------------
# Python 建图
# ----------------------------------------------------------------------

def test_python_graph_captures_hierarchy_imports_and_calls():
    graph = build_graph(_python_files(), project_name="demo")

    node_ids = set(graph.nodes)
    assert "project:demo" in node_ids
    assert "file:app/models.py" in node_ids
    assert "class:app/models.py#User" in node_ids
    assert "class:app/models.py#Admin" in node_ids
    assert "function:app/models.py#User.save" in node_ids
    assert "function:app/models.py#load_user" in node_ids

    # 层级包含：方法挂在类下、类挂在文件下
    assert graph.parent_of("function:app/models.py#User.save").node_id == "class:app/models.py#User"
    assert graph.parent_of("class:app/models.py#User").node_id == "file:app/models.py"

    # 继承：Admin → User
    assert ("class:app/models.py#Admin", "class:app/models.py#User") in _edges_of(graph, EdgeKind.EXTENDS)

    # 跨文件 import：service.py → models.py（from app import models）
    assert ("file:app/service.py", "file:app/models.py") in _edges_of(graph, EdgeKind.IMPORT)

    # 调用边：save → _normalize；load_user → save（user.save() 按简单名匹配）
    call_edges = _edges_of(graph, EdgeKind.CALL)
    assert ("function:app/models.py#User.save", "function:app/models.py#User._normalize") in call_edges
    assert ("function:app/models.py#load_user", "function:app/models.py#User.save") in call_edges

    # 查询 API：save 的调用方包含 load_user 自身方法
    callers = {node.node_id for node in graph.callers("function:app/models.py#User.save")}
    assert "function:app/models.py#load_user" in callers


# ----------------------------------------------------------------------
# Java 建图
# ----------------------------------------------------------------------

def test_java_graph_captures_class_methods_extends_and_calls():
    graph = build_graph([
        _file("src/BaseService.java", "java", BASE_JAVA),
        _file("src/Demo.java", "java", DEMO_JAVA),
    ])

    assert "class:src/Demo.java#Demo" in graph.nodes
    assert "function:src/Demo.java#Demo.run" in graph.nodes
    assert "function:src/Demo.java#Demo.helper" in graph.nodes
    assert "function:src/BaseService.java#BaseService.save" in graph.nodes

    # 继承与 import
    assert ("class:src/Demo.java#Demo", "class:src/BaseService.java#BaseService") in _edges_of(
        graph, EdgeKind.EXTENDS)
    assert ("file:src/Demo.java", "file:src/BaseService.java") in _edges_of(graph, EdgeKind.IMPORT)

    # 方法归属与方法内调用
    assert graph.parent_of("function:src/Demo.java#Demo.run").node_id == "class:src/Demo.java#Demo"
    assert ("function:src/Demo.java#Demo.run", "function:src/Demo.java#Demo.helper") in _edges_of(
        graph, EdgeKind.CALL)


# ----------------------------------------------------------------------
# TypeScript 建图
# ----------------------------------------------------------------------

def test_ts_graph_captures_functions_and_calls():
    graph = build_graph([
        _file("web/utils.ts", "typescript", UTILS_TS),
        _file("web/main.ts", "typescript", MAIN_TS),
    ])

    assert "function:web/main.ts#main" in graph.nodes
    assert "function:web/main.ts#run" in graph.nodes
    assert "function:web/utils.ts#helper" in graph.nodes

    call_edges = _edges_of(graph, EdgeKind.CALL)
    assert ("function:web/main.ts#main", "function:web/main.ts#run") in call_edges
    assert ("function:web/main.ts#main", "function:web/utils.ts#helper") in call_edges
    assert ("file:web/main.ts", "file:web/utils.ts") in _edges_of(graph, EdgeKind.IMPORT)


# ----------------------------------------------------------------------
# 序列化 / 缓存 / 降级
# ----------------------------------------------------------------------

def test_graph_json_round_trip_preserves_nodes_and_edges():
    graph = build_graph(_python_files())
    restored = CodeGraph.from_json(graph.to_json())

    assert len(restored.nodes) == len(graph.nodes)
    assert len(restored.edges) == len(graph.edges)
    assert ("function:app/models.py#User.save", "function:app/models.py#User._normalize") in _edges_of(
        restored, EdgeKind.CALL)


def test_cache_hit_miss_and_invalidation(tmp_path, monkeypatch):
    monkeypatch.setattr(settings, "graph_cache_dir", str(tmp_path))
    repository = RepositoryRef(id=1, branch="main", commit="abc")
    files = _python_files()

    key = cache_key(repository, files)
    assert load_cached(key) is None, "首次构建前应未命中"

    graph = build_graph(files)
    save_cached(key, graph)
    cached = load_cached(key)
    assert cached is not None and len(cached.nodes) == len(graph.nodes)

    # 文件内容变化 → 缓存键变化 → 未命中
    changed = _python_files()
    changed[0].content += "\n# changed\n"
    changed_key = cache_key(repository, changed)
    assert changed_key != key
    assert load_cached(changed_key) is None

    # 缓存文件损坏 → 按未命中处理，不抛异常
    (Path(tmp_path) / f"{key}.json").write_text("{broken", encoding="utf-8")
    assert load_cached(key) is None

    assert clear_cache() == 1


def test_syntax_error_falls_back_to_file_node_only():
    graph = build_graph([_file("broken.py", "python", "def oops(:\n    pass\n")])

    assert "file:broken.py" in graph.nodes
    # 解析失败时无函数节点（除 project/file 外无符号）
    assert graph.nodes_of(NodeKind.FUNCTION) == []
    assert graph.nodes_of(NodeKind.CLASS) == []


def test_add_edge_requires_existing_endpoints_and_deduplicates():
    graph = CodeGraph()
    graph.add_node(Node("file:a.py", NodeKind.FILE, "a.py"))
    graph.add_node(Node("file:b.py", NodeKind.FILE, "b.py"))

    assert graph.add_edge(Edge("file:a.py", "file:b.py", EdgeKind.IMPORT)) is True
    # 重复边幂等忽略
    assert graph.add_edge(Edge("file:a.py", "file:b.py", EdgeKind.IMPORT)) is False
    assert len(graph.edges) == 1
    # 端点不存在：拒绝
    assert graph.add_edge(Edge("file:a.py", "file:ghost.py", EdgeKind.IMPORT)) is False
    # build_node_id 约定
    assert build_node_id(NodeKind.CLASS, "a.py", "A") == "class:a.py#A"
