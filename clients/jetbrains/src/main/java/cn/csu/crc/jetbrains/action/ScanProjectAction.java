package cn.csu.crc.jetbrains.action;

import cn.csu.crc.jetbrains.model.ReviewCreateRequest.FileContext;
import cn.csu.crc.jetbrains.service.ContextCollector;
import com.intellij.openapi.actionSystem.AnActionEvent;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「项目扫描」：采集项目源码（最多 20 个文件）批量评审。
 */
public final class ScanProjectAction extends AbstractReviewAction {

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabledAndVisible(event.getProject() != null);
    }

    @Override
    protected List<FileContext> collect(AnActionEvent event, ContextCollector collector) {
        return collector.collectProjectSources();
    }

    @Override
    protected String trigger() {
        return "scan";
    }
}
