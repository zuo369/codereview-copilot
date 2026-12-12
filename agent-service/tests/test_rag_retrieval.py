"""图谱检索与提示词注入（C2-4）。

覆盖：调用链切片（依赖方向 + 影响面）、MCTS 关键路径、预算裁剪、
评审提示词「相关代码切片」注入与降级省略。
"""

from app.context.parser import build_graph
from app.context.retriever import retrieve
from app.orchestrator.context import build_review_messages
from app.schemas.review import FileContext, ReviewCreateRequest

MODELS_PY = '''\
class User:
    def save(self):
        self._normalize()
        return True

    def _normalize(self):
        return None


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

HANDLERS_PY = '''\
from app import service


def handle():
    return service.run()


def handle_retry():
    return service.run()
'''


def _files() -> list[FileContext]:
    return [
        FileContext(path="app/models.py", language_id="python", content=MODELS_PY),
        FileContext(path="app/service.py", language_id="python", content=SERVICE_PY),
        FileContext(path="app/handlers.py", language_id="python", content=HANDLERS_PY),
    ]


def _request() -> ReviewCreateRequest:
    return ReviewCreateRequest.model_validate({
        "trigger": "file",
        "repository": {"id": 1, "branch": "main", "commit": "abc12345"},
        "files": [{"path": "app/handlers.py", "languageId": "python", "content": HANDLERS_PY}],
        "options": {},
    })


# ----------------------------------------------------------------------
# 检索
# ----------------------------------------------------------------------

def test_retrieve_collects_cross_file_call_chain_slices():
    graph = build_graph(_files())
    result = retrieve(graph, ["app/handlers.py"])

    slice_paths = {item.path for item in result.slices}
    assert "app/service.py" in slice_paths, "依赖方向应收集 service.py"
    assert "app/models.py" in slice_paths, "两跳应收集 models.py（深度 2）"
    assert all(item.reason for item in result.slices), "切片应携带检索依据"

    # 目标文件本身不生成切片（文件内容已全文注入）
    assert "app/handlers.py" not in slice_paths

    # service.run 被两个目标函数调用：同一范围切片只出现一次
    run_slices = [item for item in result.slices if item.path == "app/service.py"]
    assert len(run_slices) == 1


def test_retrieve_mcts_key_path_starts_from_target_file():
    graph = build_graph(_files())
    result = retrieve(graph, ["app/handlers.py"])

    assert result.mcts_path, "MCTS 关键路径不应为空"
    assert result.mcts_path[0] == "function:app/handlers.py#handle", "路径应从目标文件函数出发"
    assert all(node_id in graph.nodes for node_id in result.mcts_path)
    assert result.stats["slices"] == len(result.slices)


def test_retrieve_budget_trims_large_slices():
    graph = build_graph(_files())
    full = retrieve(graph, ["app/handlers.py"], budget_lines=200)
    trimmed = retrieve(graph, ["app/handlers.py"], budget_lines=2)

    assert trimmed.stats["used_lines"] <= 2
    assert len(trimmed.slices) < len(full.slices)


def test_retrieve_without_target_functions_returns_empty():
    graph = build_graph(_files())
    result = retrieve(graph, ["not/in/graph.py"])

    assert result.slices == []
    assert result.mcts_path == []


# ----------------------------------------------------------------------
# 提示词注入
# ----------------------------------------------------------------------

def test_build_review_messages_injects_rag_slices():
    request = _request()
    artifacts = {
        "rag": {
            "mode": "graph",
            "slices": [
                {"path": "app/handlers.py", "start_line": 4, "end_line": 5,
                 "reason": "MCTS 关键路径（handlers.py#handle）"},
            ],
            "mcts_path": ["function:app/handlers.py#handle"],
        }
    }
    messages, info = build_review_messages(request, artifacts)

    user_content = messages[1]["content"]
    assert "【相关代码切片】" in user_content
    assert "app/handlers.py:4-5" in user_content
    assert "MCTS 关键路径" in user_content
    assert "return service.run()" in user_content, "切片应包含实际代码行"
    assert info["rag_slices"] == 1


def test_build_review_messages_omits_rag_section_when_fallback():
    request = _request()
    messages, info = build_review_messages(
        request, {"rag": {"mode": "fallback", "slices": [], "mcts_path": []}})

    assert "【相关代码切片】" not in messages[1]["content"]
    assert info["rag_slices"] == 0
