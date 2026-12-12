"""轻量静态解析：从评审请求携带的文件内容构建代码知识图谱（C2-4）。

- Python：标准库 ast 精确解析（类、函数、import、调用、继承）；
- Java：正则启发式（class / 方法 / import / extends / implements / 调用）；
- TypeScript / JavaScript：正则启发式（class / function / 箭头函数 / import / extends / 调用）；
- 其他语言：仅保留文件节点（MVP 降级）。

跨文件符号解析分两轮：先收集全部节点与待解析引用（_PendingRef），
再按名称匹配连接 import / call / extends 边。同名符号全部连边（启发式）。

TODO(C3-2)：接入 tree-sitter 提升多语言解析精度；真实仓库拉取后全量建图。
"""

import ast
import re
from dataclasses import dataclass

from ..schemas.review import FileContext
from .graph import CodeGraph, Edge, EdgeKind, Node, NodeKind, build_node_id

# 简易语言别名（language_id 由前端上报，大小写不敏感）
_PYTHON_LANGS = {"python", "py"}
_JAVA_LANGS = {"java"}
_TS_LANGS = {"typescript", "ts", "javascript", "js", "tsx", "jsx"}

# Java/TS 调用提取时排除的语言关键字（不是函数调用）
_CALL_KEYWORDS = {
    "if", "for", "while", "switch", "catch", "return", "new", "throw",
    "synchronized", "super", "this", "typeof", "sizeof", "do", "else",
    "try", "finally", "case", "await", "function", "assert", "print",
}


@dataclass(slots=True)
class _PendingRef:
    """待解析引用：源节点 + 目标简单名 + 边类型（第二轮统一连边）。"""

    source: str
    name: str
    kind: EdgeKind


def build_graph(files: list[FileContext], project_name: str = "repository") -> CodeGraph:
    """从文件清单构建代码知识图谱（入口函数）。"""
    graph = CodeGraph()
    project_id = build_node_id(NodeKind.PROJECT, "", project_name)
    graph.add_node(Node(project_id, NodeKind.PROJECT, project_name))
    pending: list[_PendingRef] = []

    for file_ctx in files:
        path = file_ctx.path
        file_id = build_node_id(NodeKind.FILE, path)
        graph.add_node(Node(
            file_id, NodeKind.FILE, path.rsplit("/", 1)[-1], path=path,
            start_line=1, end_line=max(1, file_ctx.content.count("\n") + 1),
        ))
        graph.add_edge(Edge(project_id, file_id, EdgeKind.CONTAINS))

        lang = (file_ctx.language_id or "").lower()
        if lang in _PYTHON_LANGS:
            _parse_python(graph, file_id, path, file_ctx.content, pending)
        elif lang in _JAVA_LANGS:
            _parse_java(graph, file_id, path, file_ctx.content, pending)
        elif lang in _TS_LANGS:
            _parse_ts(graph, file_id, path, file_ctx.content, pending)
        # 其他语言：仅文件节点（MVP 降级）

    _resolve_refs(graph, pending)
    return graph


# ----------------------------------------------------------------------
# 引用解析（第二轮）
# ----------------------------------------------------------------------

def _resolve_refs(graph: CodeGraph, pending: list[_PendingRef]) -> None:
    for ref in pending:
        if ref.kind is EdgeKind.IMPORT:
            targets = _match_files(graph, ref.name)
        elif ref.kind is EdgeKind.CALL:
            targets = _match_symbols(graph, ref.name, NodeKind.FUNCTION)
        else:
            targets = _match_symbols(graph, ref.name, NodeKind.CLASS)
        for target in targets:
            if target.node_id != ref.source:
                graph.add_edge(Edge(ref.source, target.node_id, ref.kind))


def _match_files(graph: CodeGraph, module: str) -> list[Node]:
    """import 目标匹配：模块名（a.b.c → c）与文件名主干比对。"""
    simple = module.rsplit(".", 1)[-1].rsplit("/", 1)[-1].lower()
    if not simple:
        return []
    return [
        node for node in graph.nodes_of(NodeKind.FILE)
        if node.path.rsplit("/", 1)[-1].rsplit(".", 1)[0].lower() == simple
    ]


def _match_symbols(graph: CodeGraph, name: str, kind: NodeKind) -> list[Node]:
    """符号匹配：简单名或「类.方法」名的最后一段均可命中。"""
    simple = name.rsplit(".", 1)[-1]
    return [
        node for node in graph.nodes_of(kind)
        if node.name == name or node.name.rsplit(".", 1)[-1] == simple
    ]


# ----------------------------------------------------------------------
# Python（ast 精确解析）
# ----------------------------------------------------------------------

def _parse_python(graph: CodeGraph, file_id: str, path: str,
                  content: str, pending: list[_PendingRef]) -> None:
    try:
        tree = ast.parse(content)
    except SyntaxError:
        return  # 语法错误：保留文件节点（降级）
    _py_visit_body(graph, file_id, path, tree.body, class_id=None,
                   class_prefix="", pending=pending)


def _py_visit_body(graph: CodeGraph, file_id: str, path: str, body: list,
                   class_id: str | None, class_prefix: str,
                   pending: list[_PendingRef]) -> None:
    for node in body:
        if isinstance(node, ast.ClassDef):
            full_name = f"{class_prefix}{node.name}"
            cls_id = build_node_id(NodeKind.CLASS, path, full_name)
            graph.add_node(Node(
                cls_id, NodeKind.CLASS, full_name, path=path,
                start_line=node.lineno, end_line=getattr(node, "end_lineno", node.lineno) or node.lineno,
            ))
            parent_id = class_id or file_id
            graph.add_edge(Edge(parent_id, cls_id, EdgeKind.CONTAINS))
            for base in node.bases:
                base_name = _py_name_of(base)
                if base_name:
                    pending.append(_PendingRef(cls_id, base_name, EdgeKind.EXTENDS))
            _py_visit_body(graph, file_id, path, node.body, class_id=cls_id,
                           class_prefix=f"{full_name}.", pending=pending)
        elif isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            full_name = f"{class_prefix}{node.name}"
            fn_id = build_node_id(NodeKind.FUNCTION, path, full_name)
            graph.add_node(Node(
                fn_id, NodeKind.FUNCTION, full_name, path=path,
                start_line=node.lineno, end_line=getattr(node, "end_lineno", node.lineno) or node.lineno,
            ))
            parent_id = class_id or file_id
            graph.add_edge(Edge(parent_id, fn_id, EdgeKind.CONTAINS))
            for call in ast.walk(node):
                if isinstance(call, ast.Call):
                    callee = _py_name_of(call.func)
                    if callee:
                        pending.append(_PendingRef(fn_id, callee, EdgeKind.CALL))
        elif isinstance(node, ast.Import):
            for alias in node.names:
                pending.append(_PendingRef(file_id, alias.name, EdgeKind.IMPORT))
        elif isinstance(node, ast.ImportFrom):
            if node.module:
                pending.append(_PendingRef(file_id, node.module, EdgeKind.IMPORT))
            # from a.b import c：c 才是本地模块时以别名再匹配一次
            for alias in node.names:
                pending.append(_PendingRef(file_id, alias.name, EdgeKind.IMPORT))


def _py_name_of(expr: ast.expr) -> str:
    """提取表达式的最内层名字（self.save → save；models.User → User）。"""
    if isinstance(expr, ast.Name):
        return expr.id
    if isinstance(expr, ast.Attribute):
        return expr.attr
    return ""


# ----------------------------------------------------------------------
# Java（正则启发式）
# ----------------------------------------------------------------------

_JAVA_IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+)\s*;", re.MULTILINE)
_JAVA_CLASS_RE = re.compile(
    r"^\s*(?:(?:public|protected|private|final|abstract|static|sealed|non-sealed)\s+)*"
    r"(?:class|interface|enum|record)\s+(\w+)"
    r"(?:\s+extends\s+([\w.]+))?"
    r"(?:\s+implements\s+([\w.,\s]+?))?\s*\{?"
)
_JAVA_METHOD_RE = re.compile(
    r"^\s*(?:(?:public|protected|private|static|final|abstract|synchronized|native|"
    r"default|strictfp)\s+)*(?:[\w.<>\[\],?]+\s+)+(\w+)\s*\(([^)]*)\)\s*"
    r"(?:throws\s+[\w.,\s]+)?\{"
)
_JAVA_CALL_RE = re.compile(r"(?<![\w.])([A-Za-z_]\w*)\s*\(")


def _parse_java(graph: CodeGraph, file_id: str, path: str,
                content: str, pending: list[_PendingRef]) -> None:
    for match in _JAVA_IMPORT_RE.finditer(content):
        pending.append(_PendingRef(file_id, match.group(1), EdgeKind.IMPORT))

    lines = content.splitlines()

    # 第一遍：类声明（记录起始行，用于方法归属）
    class_spans: list[tuple[int, str, str]] = []  # (行号, 类名, class_id)
    for index, line in enumerate(lines):
        match = _JAVA_CLASS_RE.match(line)
        if not match:
            continue
        name = match.group(1)
        cls_id = build_node_id(NodeKind.CLASS, path, name)
        graph.add_node(Node(cls_id, NodeKind.CLASS, name, path=path, start_line=index + 1))
        graph.add_edge(Edge(file_id, cls_id, EdgeKind.CONTAINS))
        class_spans.append((index, name, cls_id))
        extends = match.group(2)
        if extends:
            pending.append(_PendingRef(cls_id, extends, EdgeKind.EXTENDS))
        implements = match.group(3) or ""
        for interface in implements.split(","):
            interface = interface.strip()
            if interface:
                pending.append(_PendingRef(cls_id, interface, EdgeKind.EXTENDS))

    # 第二遍：方法声明（归属最近的在前类声明）
    methods: list[tuple[int, int, str, str]] = []  # (起始行, 结束行, 简单名, fn_id)
    class_line_set = {span[0] for span in class_spans}
    for index, line in enumerate(lines):
        if index in class_line_set:
            continue
        match = _JAVA_METHOD_RE.match(line)
        if not match:
            continue
        simple = match.group(1)
        if simple in _CALL_KEYWORDS:
            continue
        owner_name, owner_id = _nearest_class(class_spans, index, file_id)
        full_name = f"{owner_name}.{simple}" if owner_name else simple
        fn_id = build_node_id(NodeKind.FUNCTION, path, full_name)
        graph.add_node(Node(fn_id, NodeKind.FUNCTION, full_name, path=path, start_line=index + 1))
        graph.add_edge(Edge(owner_id, fn_id, EdgeKind.CONTAINS))
        methods.append((index, len(lines), simple, fn_id))

    # 方法体边界 = 下一个方法起始行（或文件末行），用于归属调用
    bounded: list[tuple[int, int, str, str]] = []
    for order, (start, _, simple, fn_id) in enumerate(methods):
        end = methods[order + 1][0] if order + 1 < len(methods) else len(lines)
        bounded.append((start, end, simple, fn_id))
        graph.nodes[fn_id].end_line = max(start + 1, end)

    for start, end, simple, fn_id in bounded:
        segment = "\n".join(lines[start:end])
        for match in _JAVA_CALL_RE.finditer(segment):
            callee = match.group(1)
            if callee in _CALL_KEYWORDS or callee == simple:
                continue
            pending.append(_PendingRef(fn_id, callee, EdgeKind.CALL))


def _nearest_class(class_spans: list[tuple[int, str, str]], line_index: int,
                   file_id: str) -> tuple[str, str]:
    """返回 line_index 之前最近的类（类名, 节点 ID）；无类时挂文件节点。"""
    owner = ("", file_id)
    for start, name, cls_id in class_spans:
        if start <= line_index:
            owner = (name, cls_id)
        else:
            break
    return owner


# ----------------------------------------------------------------------
# TypeScript / JavaScript（正则启发式）
# ----------------------------------------------------------------------

_TS_IMPORT_RE = re.compile(
    r"^\s*import\s+(?:[\s\S]*?from\s+)?['\"]([^'\"]+)['\"]", re.MULTILINE
)
_TS_CLASS_RE = re.compile(
    r"^\s*(?:export\s+)?(?:default\s+)?(?:abstract\s+)?class\s+(\w+)"
    r"(?:\s+extends\s+([\w.]+))?"
)
_TS_FUNC_RE = re.compile(
    r"^\s*(?:export\s+)?(?:default\s+)?(?:async\s+)?function\s+(\w+)\s*\("
)
_TS_ARROW_RE = re.compile(
    r"^\s*(?:export\s+)?const\s+(\w+)\s*=\s*(?:async\s*)?(?:\([^)]*\)|\w+)\s*=>"
)


def _parse_ts(graph: CodeGraph, file_id: str, path: str,
              content: str, pending: list[_PendingRef]) -> None:
    for match in _TS_IMPORT_RE.finditer(content):
        pending.append(_PendingRef(file_id, match.group(1), EdgeKind.IMPORT))

    lines = content.splitlines()
    functions: list[tuple[int, int, str, str]] = []  # (起始, 结束, 简单名, fn_id)
    class_spans: list[tuple[int, str]] = []

    for index, line in enumerate(lines):
        class_match = _TS_CLASS_RE.match(line)
        if class_match:
            name = class_match.group(1)
            cls_id = build_node_id(NodeKind.CLASS, path, name)
            graph.add_node(Node(cls_id, NodeKind.CLASS, name, path=path, start_line=index + 1))
            graph.add_edge(Edge(file_id, cls_id, EdgeKind.CONTAINS))
            class_spans.append((index, name))
            extends = class_match.group(2)
            if extends:
                pending.append(_PendingRef(cls_id, extends, EdgeKind.EXTENDS))
            continue
        func_match = _TS_FUNC_RE.match(line) or _TS_ARROW_RE.match(line)
        if not func_match:
            continue
        name = func_match.group(1)
        fn_id = build_node_id(NodeKind.FUNCTION, path, name)
        graph.add_node(Node(fn_id, NodeKind.FUNCTION, name, path=path, start_line=index + 1))
        graph.add_edge(Edge(file_id, fn_id, EdgeKind.CONTAINS))
        functions.append((index, len(lines), name, fn_id))

    bounded: list[tuple[int, int, str, str]] = []
    for order, (start, _, name, fn_id) in enumerate(functions):
        end = functions[order + 1][0] if order + 1 < len(functions) else len(lines)
        # 函数体截止到后续类声明（类体调用归属尽量避免串扰）
        class_starts = [span[0] for span in class_spans if span[0] > start]
        if class_starts:
            end = min(end, class_starts[0])
        bounded.append((start, end, name, fn_id))
        graph.nodes[fn_id].end_line = max(start + 1, end)

    for start, end, name, fn_id in bounded:
        segment = "\n".join(lines[start:end])
        for match in _JAVA_CALL_RE.finditer(segment):
            callee = match.group(1)
            if callee in _CALL_KEYWORDS or callee == name:
                continue
            pending.append(_PendingRef(fn_id, callee, EdgeKind.CALL))
