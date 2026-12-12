package cn.csu.crc.jetbrains.action;

import cn.csu.crc.jetbrains.model.ReviewCreateRequest.FileContext;
import cn.csu.crc.jetbrains.service.ContextCollector;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「评审当前文件」：优先取编辑器内容（未保存修改也生效），否则读项目树中选中的文件。
 */
public final class ReviewCurrentFileAction extends AbstractReviewAction {

    @Override
    public void update(@NotNull AnActionEvent event) {
        boolean enabled = event.getProject() != null
                && (event.getData(CommonDataKeys.EDITOR) != null
                || event.getData(CommonDataKeys.VIRTUAL_FILE) != null);
        event.getPresentation().setEnabledAndVisible(enabled);
    }

    @Override
    protected List<FileContext> collect(AnActionEvent event, ContextCollector collector) {
        Editor editor = event.getData(CommonDataKeys.EDITOR);
        if (editor != null) {
            return List.of(collector.collectFromEditor(editor, false));
        }
        VirtualFile file = event.getData(CommonDataKeys.VIRTUAL_FILE);
        if (file == null || file.isDirectory()) {
            return null;
        }
        FileContext context = collector.collectFile(file);
        return context == null ? List.of() : List.of(context);
    }

    @Override
    protected String trigger() {
        return "file";
    }
}
