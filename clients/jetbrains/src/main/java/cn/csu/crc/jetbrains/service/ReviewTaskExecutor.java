package cn.csu.crc.jetbrains.service;

import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest;
import cn.csu.crc.jetbrains.model.ReviewCreateResponse;
import cn.csu.crc.jetbrains.model.ReviewResult;
import cn.csu.crc.jetbrains.model.SseErrorEvent;
import cn.csu.crc.jetbrains.model.SseStageEvent;
import cn.csu.crc.jetbrains.settings.TokenSettingsState;
import cn.csu.crc.jetbrains.toolwindow.ReviewSessionService;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;

/**
 * 评审任务编排：激活结果窗口 → 创建任务 → 订阅 SSE → 回写会话状态。
 *
 * <p>网络调用一律在后台线程执行；失败通过会话快照与通知双通道反馈。</p>
 */
@Service(Service.Level.APP)
public final class ReviewTaskExecutor {

    public static final String TOOL_WINDOW_ID = "CodeReview Copilot";
    public static final String NOTIFICATION_GROUP = "CodeReview Copilot";

    public static ReviewTaskExecutor getInstance() {
        return ApplicationManager.getApplication().getService(ReviewTaskExecutor.class);
    }

    /** 后台发起一次评审；立即返回，结果经 {@link ReviewSessionService} 推送。 */
    public void start(Project project, ReviewCreateRequest request) {
        ReviewSessionService session = project.getService(ReviewSessionService.class);
        if (session.getSnapshot().status() == ReviewSessionService.Status.RUNNING) {
            notify(project, "已有评审任务进行中", "请等待当前评审完成后再发起新的评审。", NotificationType.WARNING);
            return;
        }
        String token = TokenService.getInstance().getToken();
        if (token == null || token.isBlank()) {
            session.fail("尚未配置访问令牌");
            notify(project, "尚未配置访问令牌",
                    "请在 Settings > Tools > CodeReview Copilot 中填写设备令牌。", NotificationType.ERROR);
            activateToolWindow(project);
            return;
        }
        String baseUrl = TokenSettingsState.getInstance().getBaseUrl();
        session.beginRequest();
        activateToolWindow(project);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ReviewApiClient client = ReviewApiClient.getInstance();
                ReviewCreateResponse created = client.createReview(baseUrl, token, request);
                session.reviewCreated(created.reviewId());
                client.streamReview(baseUrl, token, created.reviewId(), created.streamUrl(),
                        new SessionSseListener(session));
            } catch (ApiException e) {
                session.fail(e.getMessage());
                notify(project, "代码评审失败", e.getMessage(), NotificationType.ERROR);
            } catch (RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                session.fail("评审请求失败：" + message);
                notify(project, "代码评审失败", message, NotificationType.ERROR);
            }
        });
    }

    private void activateToolWindow(Project project) {
        ApplicationManager.getApplication().invokeLater(() -> {
            ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
            if (toolWindow != null) {
                toolWindow.activate(null, true);
            }
        });
    }

    private static void notify(Project project, String title, String content, NotificationType type) {
        if (project.isDisposed() || !TokenSettingsState.getInstance().isNotificationsEnabled()) {
            return;
        }
        NotificationGroupManager.getInstance()
                .getNotificationGroup(NOTIFICATION_GROUP)
                .createNotification(title, content, type)
                .notify(project);
    }

    /** 将 SSE 事件转发到项目级会话服务。 */
    private static final class SessionSseListener implements SseListener {

        private final ReviewSessionService session;

        private SessionSseListener(ReviewSessionService session) {
            this.session = session;
        }

        @Override
        public void onStreamOpened() {
            session.updateStage("CONNECTED", null, "已连接事件流，等待评审事件…");
        }

        @Override
        public void onStage(SseStageEvent event) {
            if (event != null) {
                session.updateStage(event.stage(), event.progress(), event.detail());
            }
        }

        @Override
        public void onFinding(Finding finding) {
            session.addFinding(finding);
        }

        @Override
        public void onDone(ReviewResult result) {
            session.complete(result);
        }

        @Override
        public void onError(SseErrorEvent error) {
            String message = error == null ? "评审失败"
                    : "[" + error.code() + "] " + (error.message() == null ? "评审失败" : error.message());
            session.fail(message);
        }

        @Override
        public void onFallback(String reason) {
            session.updateStage("FALLBACK", null, reason);
        }
    }
}
