package cn.csu.crc.jetbrains.action;

import cn.csu.crc.jetbrains.model.ReviewCreateRequest.FileContext;
import cn.csu.crc.jetbrains.service.ContextCollector;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「评审选区」：仅在编辑器存在选区时可用，只评审选中的行。
 */
public final class ReviewSelectionAction extends AbstractReviewAction {

    @Override
    public void update(@NotNull AnActionEvent event) {
        Editor editor = event.getData(CommonDataKeys.EDITOR);
        boolean enabled = event.getProject() != null && editor != null
                && editor.getSelectionModel().hasSelection();
        event.getPresentation().setEnabledAndVisible(enabled);
    }

    @Override
    protected List<FileContext> collect(AnActionEvent event, ContextCollector collector) {
        Editor editor = event.getData(CommonDataKeys.EDITOR);
        if (editor == null) {
            return null;
        }
        return List.of(collector.collectFromEditor(editor, true));
    }

    @Override
    protected String trigger() {
        return "selection";
    }
}
