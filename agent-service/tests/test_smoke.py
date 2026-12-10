"""C2-1 冒烟测试：鉴权、健康检查、契约校验错误码、评审任务全链路（mock 编排 + SSE）。"""

import json

import pytest
from fastapi.testclient import TestClient

from app.config import settings
from app.main import app

# 测试加速：mock 阶段间隔压到 1ms；熏烟全链路固定使用 mock 引擎（真实引擎由 test_orchestrator 覆盖）
settings.mock_stage_delay_ms = 1
settings.review_engine = "mock"

TOKEN = {"X-Internal-Token": settings.internal_token}

REQUEST_PAYLOAD = {
    "trigger": "selection",
    "repository": {"id": 1, "branch": "main", "commit": "abc1234"},
    "files": [
        {
            "path": "src/a.ts",
            "languageId": "typescript",
            "content": "export function add(a: number, b: number) {\n  return a + b;\n}\n",
            "selection": {"startLine": 1, "endLine": 3},
        }
    ],
    "options": {"severityThreshold": "INFO", "ruleIds": []},
}


@pytest.fixture()
def client():
    with TestClient(app) as test_client:
        yield test_client


def test_health_requires_internal_token(client):
    response = client.get("/internal/v1/health")
    assert response.status_code == 401
    assert response.json()["code"] == 1001


def test_health_ok(client):
    response = client.get("/internal/v1/health", headers=TOKEN)
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["model"]["default"] == settings.model_default


def test_models_list(client):
    response = client.get("/internal/v1/models", headers=TOKEN)
    assert response.status_code == 200
    ids = [model["id"] for model in response.json()["models"]]
    assert settings.model_default in ids


def test_invalid_payload_returns_2001(client):
    response = client.post("/internal/v1/reviews", headers=TOKEN, json={"trigger": "bogus"})
    assert response.status_code == 422
    assert response.json()["code"] == 2001


def test_unknown_task_returns_3001(client):
    response = client.get("/internal/v1/reviews/not-exist/stream", headers=TOKEN)
    assert response.status_code == 404
    assert response.json()["code"] == 3001


def test_review_full_flow(client):
    """完整链路：创建任务 → SSE 消费 stage/finding/done → 结果接口取回。"""
    created = client.post("/internal/v1/reviews", headers=TOKEN, json=REQUEST_PAYLOAD)
    assert created.status_code == 201
    task_id = created.json()["agentTaskId"]

    stages: list[str] = []
    findings: list[dict] = []
    done: dict | None = None
    with client.stream("GET", f"/internal/v1/reviews/{task_id}/stream", headers=TOKEN) as response:
        assert response.status_code == 200
        event_name = ""
        for line in response.iter_lines():
            if line.startswith("event: "):
                event_name = line.removeprefix("event: ")
            elif line.startswith("data: ") and event_name:
                data = json.loads(line.removeprefix("data: "))
                if event_name == "stage":
                    stages.append(data["stage"])
                elif event_name == "finding":
                    findings.append(data)
                elif event_name == "done":
                    done = data
                if event_name in ("done", "error"):
                    break

    assert done is not None, "未收到 done 事件"
    assert stages[:2] == ["QUEUED", "CONTEXT_BUILD"]
    assert "REVIEW_GENERATE" in stages
    assert len(findings) == 2
    assert findings[0]["filePath"] == "src/a.ts"
    assert findings[0]["agentSource"] == "review-agent"

    result = client.get(f"/internal/v1/reviews/{task_id}", headers=TOKEN)
    assert result.status_code == 200
    body = result.json()
    assert len(body["findings"]) == 2
    assert body["usage"]["promptTokens"] >= 0
