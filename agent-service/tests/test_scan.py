"""C3-1 扫描接口测试：创建、SSE 阶段流、分批产出、失败降级、鉴权/400/404。"""

import json

import pytest
from fastapi.testclient import TestClient

from app.config import settings
from app.main import app

# 测试加速：扫描阶段间隔压到 1ms
settings.scan_stage_delay_ms = 1

TOKEN = {"X-Internal-Token": settings.internal_token}


@pytest.fixture()
def client():
    with TestClient(app) as test_client:
        yield test_client


def _consume_scan_stream(client, task_id: str) -> tuple[list[str], dict | None, dict | None]:
    """消费扫描 SSE：返回 (阶段序列, done payload, error payload)。"""
    stages: list[str] = []
    done: dict | None = None
    error: dict | None = None
    with client.stream("GET", f"/internal/v1/scans/{task_id}/stream", headers=TOKEN) as response:
        assert response.status_code == 200
        event_name = ""
        for line in response.iter_lines():
            if line.startswith("event: "):
                event_name = line.removeprefix("event: ")
            elif line.startswith("data: ") and event_name:
                data = json.loads(line.removeprefix("data: "))
                if event_name == "stage":
                    stages.append(data["stage"])
                elif event_name == "done":
                    done = data
                elif event_name == "error":
                    error = data
                if event_name in ("done", "error"):
                    break
    return stages, done, error


def test_scan_requires_internal_token(client):
    response = client.post("/internal/v1/scans", json={"repositoryUrl": "https://example.com/r.git"})
    assert response.status_code == 401
    assert response.json()["code"] == 1001


def test_unknown_scan_returns_3001(client):
    response = client.get("/internal/v1/scans/not-exist/stream", headers=TOKEN)
    assert response.status_code == 404
    assert response.json()["code"] == 3001


def test_full_scan_flow_batches_and_done(client):
    """全量模式：4 个示例文件 / 每批 2 个 → 2 个 ANALYZING 事件，done 携带 4 条 findings。"""
    created = client.post(
        "/internal/v1/scans",
        headers=TOKEN,
        json={"repositoryUrl": "https://example.com/repo.git", "mode": "FULL"},
    )
    assert created.status_code == 201
    task_id = created.json()["agentScanId"]

    stages, done, error = _consume_scan_stream(client, task_id)
    assert error is None
    assert done is not None, "未收到 done 事件"
    assert stages == [
        "QUEUED",
        "CONTEXT_BUILD",
        "CONTEXT_BUILD",
        "ANALYZING",
        "ANALYZING",
        "REPORTING",
    ]
    findings = done["findings"]
    assert len(findings) == 4
    assert findings[0]["filePath"] == "src/main/App.java"
    assert findings[0]["agentSource"] == "scan"
    assert findings[0]["severity"] in ("BLOCKER", "MAJOR", "MINOR", "INFO")
    assert "共扫描 4 个文件" in done["summary"]


def test_scan_with_given_files(client):
    """请求携带文件清单时按清单扫描（联调通路）。"""
    created = client.post(
        "/internal/v1/scans",
        headers=TOKEN,
        json={
            "repositoryUrl": "https://example.com/repo.git",
            "mode": "INCREMENTAL",
            "files": [
                {"path": "lib/a.py", "content": "print('a')"},
                {"path": "lib/b.py", "content": "print('b')"},
            ],
        },
    )
    assert created.status_code == 201
    task_id = created.json()["agentScanId"]

    stages, done, error = _consume_scan_stream(client, task_id)
    assert error is None and done is not None
    # 2 个文件 → 1 批
    assert stages.count("ANALYZING") == 1
    paths = [finding["filePath"] for finding in done["findings"]]
    assert paths == ["lib/a.py", "lib/b.py"]


def test_scan_invalid_repository_errors(client):
    created = client.post(
        "/internal/v1/scans",
        headers=TOKEN,
        json={"repositoryUrl": "https://invalid.example.com/repo.git"},
    )
    assert created.status_code == 201
    task_id = created.json()["agentScanId"]

    stages, done, error = _consume_scan_stream(client, task_id)
    assert done is None
    assert error is not None
    assert error["code"] == 5001


def test_scan_invalid_payload_returns_2001(client):
    response = client.post("/internal/v1/scans", headers=TOKEN, json={"repositoryUrl": ""})
    assert response.status_code == 422
    assert response.json()["code"] == 2001
