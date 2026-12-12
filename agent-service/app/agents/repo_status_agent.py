"""仓库状态 Agent：确认分支/commit、变更范围与文件清单（纯本地，基于请求元数据）。

真实 git 信息由后端在请求中提供（契约 RepositoryRef），本 Agent 负责规范化与摘要，
对应说明书 4.5.2「确认分支/commit、变更范围、文件清单」职责。
"""

from pydantic import BaseModel, Field

from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent


class RepoStatusOutput(BaseModel):
    repository_id: int
    branch: str = ""
    commit: str = ""
    file_count: int = 0
    paths: list[str] = Field(default_factory=list)


@register_agent
class RepoStatusAgent(BaseAgent):
    name = "repo-status"
    description = "确认分支/commit、变更范围与文件清单"
    output_schema = RepoStatusOutput

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        request = ctx.request
        repo = request.repository
        paths = [file.path for file in request.files]
        output = RepoStatusOutput(
            repository_id=repo.id,
            branch=repo.branch,
            commit=repo.commit,
            file_count=len(paths),
            paths=paths,
        )
        commit_short = repo.commit[:8] if repo.commit else "未知"
        summary = (
            f"仓库 #{repo.id}（分支 {repo.branch or '未知'}，commit {commit_short}）："
            f"本次评审 {len(paths)} 个文件"
        )
        return AgentProduct(agent=self.name, data=output.model_dump(), summary=summary)
