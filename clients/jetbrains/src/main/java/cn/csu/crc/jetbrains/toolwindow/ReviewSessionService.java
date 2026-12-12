package cn.csu.crc.jetbrains.toolwindow;

import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.model.ReviewResult;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.util.messages.Topic;

import java.util.ArrayList;
import java.util.List;

/**
 * 项目级评审会话状态：驱动结果窗口与 Inspection 展示。
 *
 * <p>所有事件在后台线程写入，快照经 {@link Topic} 异步发布（EDT），UI 只读快照。</p>
 */
@Service(Service.Level.PROJECT)
public final class ReviewSessionService {

    public enum Status {
        IDLE, RUNNING, DONE, FAILED
    }

    /** 不可变会话快照。 */
    public record SessionSnapshot(Status status, String stage, Integer progress, String detail,
                                  long reviewId, List<Finding> findings, String summary, String error) {

        public static SessionSnapshot idle() {
            return new SessionSnapshot(Status.IDLE, null, null, null, -1, List.of(), null, null);
        }
    }

    public interface Listener {
        void onSnapshot(SessionSnapshot snapshot);
    }

    public static final Topic<Listener> TOPIC =
            Topic.create("CodeReviewCopilotSession", Listener.class);

    private SessionSnapshot snapshot = SessionSnapshot.idle();

    public synchronized SessionSnapshot getSnapshot() {
        return snapshot;
    }

    /** 发起新评审：重置为 RUNNING / QUEUED。 */
    public synchronized void beginRequest() {
        publish(new SessionSnapshot(Status.RUNNING, "QUEUED", null, "已提交评审请求…",
                -1, List.of(), null, null));
    }

    /** 任务已创建，记录 reviewId。 */
    public synchronized void reviewCreated(long reviewId) {
        publish(new SessionSnapshot(Status.RUNNING, snapshot.stage(), snapshot.progress(),
                snapshot.detail(), reviewId, snapshot.findings(), snapshot.summary(), null));
    }

    /** 阶段进度更新（QUEUED / CONTEXT_BUILD / RAG_RETRIEVE / AGENT_REASONING / REVIEW_GENERATE…）。 */
    public synchronized void updateStage(String stage, Integer progress, String detail) {
        if (snapshot.status() != Status.RUNNING) {
            return;
        }
        publish(new SessionSnapshot(Status.RUNNING, stage, progress, detail,
                snapshot.reviewId(), snapshot.findings(), snapshot.summary(), null));
    }

    /** 流式追加一条意见。 */
    public synchronized void addFinding(Finding finding) {
        if (snapshot.status() != Status.RUNNING || finding == null) {
            return;
        }
        List<Finding> next = new ArrayList<>(snapshot.findings());
        next.add(finding);
        publish(new SessionSnapshot(Status.RUNNING, snapshot.stage(), snapshot.progress(),
                snapshot.detail(), snapshot.reviewId(), List.copyOf(next), snapshot.summary(), null));
    }

    /** 评审完成；done 事件未携带 findings 时沿用流式已收集结果。 */
    public synchronized void complete(ReviewResult result) {
        List<Finding> findings = result.findings() == null || result.findings().isEmpty()
                ? snapshot.findings() : result.findings();
        publish(new SessionSnapshot(Status.DONE, "DONE", 100, null,
                result.reviewId(), List.copyOf(findings), result.summary(), null));
    }

    /** 评审失败（含令牌未配置等前置错误）。 */
    public synchronized void fail(String message) {
        publish(new SessionSnapshot(Status.FAILED, "FAILED", null, null,
                snapshot.reviewId(), snapshot.findings(), snapshot.summary(), message));
    }

    /** 清空会话（结果窗口「清除」按钮）。 */
    public synchronized void clear() {
        publish(SessionSnapshot.idle());
    }

    private void publish(SessionSnapshot next) {
        snapshot = next;
        ApplicationManager.getApplication().invokeLater(() ->
                ApplicationManager.getApplication().getMessageBus()
                        .syncPublisher(TOPIC).onSnapshot(next));
    }
}
