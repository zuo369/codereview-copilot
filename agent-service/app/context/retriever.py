"""图谱检索：调用链切片 + MCTS 关键路径 + 字符预算裁剪（C2-4）。

对齐说明书 4.4.2 / 8.3：RAG / 调用图 Agent 基于知识图谱定位关联代码，
产出切片列表（含调用链说明）注入评审上下文。

检索策略（纯本地启发式，无模型调用）：
1. 调用链切片：从目标文件内的函数出发，沿 call 出边（依赖方向，深度 2）
   与入边（影响面方向，深度 2）做 BFS，收集跨文件关联符号的代码范围；
2. MCTS 关键路径：以目标文件中最被调用的函数为根，在图上执行轻量
   蒙特卡洛树搜索（Selection / Expansion / Simulation / Backpropagation，
   固定随机种子可复现），输出访问价值最高的节点路径；
3. 预算裁剪：按优先级（距离近 > 远、跨文件加分）排序后按行数预算截断。
"""

import random
from dataclasses import dataclass

from .graph import CodeGraph, Node, NodeKind

# 切片总行数预算（与 context.py 的字符预算同量级：约 200 行源码）
DEFAULT_BUDGET_LINES = 200
# 调用链 BFS 最大深度（依赖 / 影响面）
MAX_CALL_DEPTH = 2
# MCTS 迭代预算与模拟游走步数（轻量版：毫秒级完成）
MCTS_ITERATIONS = 48
MCTS_ROLLOUT_STEPS = 4
MCTS_MAX_DEPTH = 4
# 固定种子：检索结果可复现（测试与演示稳定）
MCTS_SEED = 42


@dataclass(slots=True)
class RetrievedSlice:
    """检索到的代码切片（RagAgent 转为契约 RagSlice）。"""

    path: str
    start_line: int
    end_line: int
    reason: str
    priority: float = 0.0


@dataclass(slots=True)
class RetrievalResult:
    """一次检索的产物：切片列表 + MCTS 关键路径 + 统计信息。"""

    slices: list[RetrievedSlice]
    mcts_path: list[str]
    stats: dict[str, int]


def retrieve(
    graph: CodeGraph,
    target_paths: list[str],
    budget_lines: int = DEFAULT_BUDGET_LINES,
    mcts_iterations: int = MCTS_ITERATIONS,
) -> RetrievalResult:
    """执行调用链检索 + MCTS 关键路径 + 预算裁剪。"""
    target_set = set(target_paths)
    candidates: dict[tuple[str, int, int], RetrievedSlice] = {}

    # 1) 调用链切片（依赖方向 + 影响面方向）
    for node in _target_functions(graph, target_set):
        _walk_calls(graph, node, target_set, candidates)

    # 2) MCTS 关键路径：路径上跨目标文件的符号也纳入切片
    mcts_path = _mcts_key_path(graph, target_set, mcts_iterations)
    for node_id in mcts_path:
        node = graph.get(node_id)
        if node and node.kind in (NodeKind.FUNCTION, NodeKind.CLASS) \
                and node.path and node.path not in target_set:
            _add_candidate(candidates, node, reason=f"MCTS 关键路径（{_short(node)}）", priority=2.0)

    # 3) 预算裁剪：优先级降序，放不下的跳过（小切片仍可入选）
    ordered = sorted(candidates.values(), key=lambda item: (-item.priority, item.path, item.start_line))
    slices: list[RetrievedSlice] = []
    used_lines = 0
    for slice_item in ordered:
        size = slice_item.end_line - slice_item.start_line + 1
        if used_lines + size > budget_lines:
            continue
        slices.append(slice_item)
        used_lines += size

    stats = dict(graph.stats())
    stats.update({"candidates": len(candidates), "slices": len(slices), "used_lines": used_lines})
    return RetrievalResult(slices=slices, mcts_path=mcts_path, stats=stats)


# ----------------------------------------------------------------------
# 调用链切片
# ----------------------------------------------------------------------

def _target_functions(graph: CodeGraph, target_set: set[str]) -> list[Node]:
    """目标文件内的全部函数节点（检索起点）。"""
    return [
        node for node in graph.nodes_of(NodeKind.FUNCTION)
        if node.path in target_set
    ]


def _walk_calls(
    graph: CodeGraph,
    start: Node,
    target_set: set[str],
    candidates: dict[tuple[str, int, int], RetrievedSlice],
) -> None:
    """以 start 为起点收集依赖（callees）与影响面（callers）的跨文件切片。"""
    for direction, depth_bonus, label in (
        ("callee", 2.0, "被调用链引用"),
        ("caller", 1.5, "影响面调用方"),
    ):
        frontier: list[tuple[str, int]] = [(start.node_id, 0)]
        visited = {start.node_id}
        while frontier:
            node_id, depth = frontier.pop(0)
            if depth >= MAX_CALL_DEPTH:
                continue
            related = graph.callees(node_id) if direction == "callee" else graph.callers(node_id)
            for node in related:
                if node.node_id in visited:
                    continue
                visited.add(node.node_id)
                if node.path and node.path not in target_set:
                    _add_candidate(
                        candidates, node,
                        reason=f"{label}：{_short(start)}（深度 {depth + 1}）",
                        priority=depth_bonus - 0.3 * depth,
                    )
                frontier.append((node.node_id, depth + 1))


def _add_candidate(
    candidates: dict[tuple[str, int, int], RetrievedSlice],
    node: Node,
    reason: str,
    priority: float,
) -> None:
    """收集切片候选：同范围去重（保留更高优先级）。"""
    if not node.path:
        return
    key = (node.path, node.start_line, node.end_line)
    existing = candidates.get(key)
    if existing is None or existing.priority < priority:
        candidates[key] = RetrievedSlice(
            path=node.path,
            start_line=node.start_line,
            end_line=node.end_line,
            reason=reason,
            priority=priority,
        )


# ----------------------------------------------------------------------
# MCTS 关键路径
# ----------------------------------------------------------------------

def _mcts_key_path(graph: CodeGraph, target_set: set[str], iterations: int) -> list[str]:
    """轻量 MCTS：在图上定位关键代码路径。

    - Selection / Expansion：从根出发，优先扩展未访问邻居（深度上限 MCTS_MAX_DEPTH）；
    - Simulation：随机游走 MCTS_ROLLOUT_STEPS 步，累计终局价值；
    - Backpropagation：路径上节点价值回传（访问计数计入选择偏好）。

    返回从根到「累计价值最高」节点的路径（节点 ID 列表）。
    """
    roots = _target_functions(graph, target_set)
    if not roots:
        return []
    # 单根树简化：取目标文件内被调用最多的函数（无调用时取行数最多者）
    root = max(roots, key=lambda node: (len(graph.callers(node.node_id)),
                                        node.end_line - node.start_line))
    rng = random.Random(MCTS_SEED)

    visits: dict[str, int] = {}
    value: dict[str, float] = {}
    parents: dict[str, str] = {}
    neighbor_cache: dict[str, list[str]] = {}

    def _neighbors(node_id: str) -> list[str]:
        if node_id not in neighbor_cache:
            neighbor_cache[node_id] = [
                item.node_id for item in graph.adjacency(node_id) if item.node_id != node_id
            ]
        return neighbor_cache[node_id]

    for _ in range(iterations):
        path = [root.node_id]
        visits[root.node_id] = visits.get(root.node_id, 0) + 1
        current = root.node_id

        # Selection + Expansion
        for _depth in range(MCTS_MAX_DEPTH):
            neighbors = _neighbors(current)
            if not neighbors:
                break
            unvisited = [item for item in neighbors if item not in visits]
            chosen = rng.choice(unvisited) if unvisited else min(
                neighbors, key=lambda item: visits.get(item, 0))
            parents.setdefault(chosen, current)
            path.append(chosen)
            current = chosen
            visits[current] = visits.get(current, 0) + 1

        # Simulation：随机游走累计价值
        simulated = current
        reward = _node_value(graph, simulated, target_set)
        for _step in range(MCTS_ROLLOUT_STEPS):
            neighbors = _neighbors(simulated)
            if not neighbors:
                break
            simulated = rng.choice(neighbors)
            reward += _node_value(graph, simulated, target_set)

        # Backpropagation
        for node_id in path:
            value[node_id] = value.get(node_id, 0.0) + reward

    if not value:
        return [root.node_id]
    best = max(value, key=lambda node_id: value[node_id])
    chain = [best]
    while chain[-1] in parents and len(chain) < MCTS_MAX_DEPTH + 2:
        chain.append(parents[chain[-1]])
    if root.node_id not in chain:
        chain.append(root.node_id)
    return list(reversed(chain))


def _node_value(graph: CodeGraph, node_id: str, target_set: set[str]) -> float:
    """终局价值：跨目标文件 +1.0，入度（被调用次数）每题 0.2（上限 5）。"""
    node = graph.get(node_id)
    if node is None:
        return 0.0
    score = 0.0
    if node.path and node.path not in target_set:
        score += 1.0
    score += 0.2 * min(len(graph.callers(node_id)), 5)
    return score


def _short(node: Node) -> str:
    """节点短标签：文件名#符号名（切片 reason 用）。"""
    file_name = node.path.rsplit("/", 1)[-1] if node.path else "?"
    return f"{file_name}#{node.name}" if node.name else file_name
