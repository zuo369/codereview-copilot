package cn.csu.crc.jetbrains.action;

import cn.csu.crc.jetbrains.model.ReviewCreateRequest;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest.FileContext;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest.Options;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest.RepositoryRef;
import cn.csu.crc.jetbrains.service.ContextCollector;
import cn.csu.crc.jetbrains.service.ReviewTaskExecutor;
import cn.csu.crc.jetbrains.settings.TokenSettingsState;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * 评审动作基类：采集上下文 → 组装契约请求 → 交由 {@link ReviewTaskExecutor} 后台执行。
 */
public abstract class AbstractReviewAction extends AnAction {

    /** 评审触发方式（契约 trigger：selection / file / scan）。 */
    protected abstract String trigger();

    /** 采集上下文文件；返回 {@code null} 表示中止本次动作。 */
    protected abstract List<FileContext> collect(AnActionEvent event, ContextCollector collector);

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project == null) {
            return;
        }
        ContextCollector collector = ContextCollector.getInstance(project);
        List<FileContext> files = collect(event, collector);
        if (files == null) {
            return;
        }
        if (files.isEmpty()) {
            NotificationGroupManager.getInstance()
                    .getNotificationGroup(ReviewTaskExecutor.NOTIFICATION_GROUP)
                    .createNotification("没有可评审的内容", "请选中代码或打开一个源码文件后再试。",
                            NotificationType.WARNING)
                    .notify(project);
            return;
        }
        ReviewTaskExecutor.getInstance().start(project, buildRequest(collector, files));
    }

    private ReviewCreateRequest buildRequest(ContextCollector collector, List<FileContext> files) {
        TokenSettingsState settings = TokenSettingsState.getInstance();
        RepositoryRef repository = null;
        Long repositoryId = settings.getRepositoryId();
        if (repositoryId != null) {
            ContextCollector.GitInfo git = collector.gitInfo();
            repository = new RepositoryRef(repositoryId,
                    git == null ? null : git.branch(),
                    git == null ? null : git.commit());
        }
        List<FileContext> capped = files.size() > ContextCollector.MAX_PROJECT_FILES
                ? List.copyOf(files.subList(0, ContextCollector.MAX_PROJECT_FILES)) : files;
        Options options = new Options(settings.getSeverityThreshold(), parseRuleIds(settings.getRuleIds()));
        return new ReviewCreateRequest(trigger(), repository, capped, options);
    }

    /** {@code "1,2,3"} → {@code [1, 2, 3]}；非法片段忽略；空结果返回 {@code null}（使用默认规则集）。 */
    static List<Long> parseRuleIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // 忽略非法片段
            }
        }
        return ids.isEmpty() ? null : ids;
    }
}
