package cn.csu.crc.jetbrains.inspection;

import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.service.ContextCollector;
import cn.csu.crc.jetbrains.toolwindow.ReviewSessionService;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 评审意见 Inspection：将会话快照中的 findings 映射为编辑器高亮。
 *
 * <p>严重级别映射：BLOCKER → 错误；MAJOR → 错误/警告；MINOR → 弱警告；INFO → 信息。</p>
 */
public final class CodeReviewInspection extends LocalInspectionTool {

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile psiFile = holder.getFile();
        Project project = psiFile.getProject();
        List<Finding> findings = project.getService(ReviewSessionService.class)
                .getSnapshot().findings();
        if (findings.isEmpty() || psiFile.getVirtualFile() == null) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        Document document = PsiDocumentManager.getInstance(project).getDocument(psiFile);
        if (document == null) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        String path = ContextCollector.getInstance(project).relativize(psiFile.getVirtualFile());
        int lineCount = Math.max(document.getLineCount(), 1);
        for (Finding finding : findings) {
            if (!path.equals(normalizePath(finding.filePath()))) {
                continue;
            }
            int startLine = clampLine(finding.startLine(), lineCount);
            int endLine = clampLine(Math.max(finding.endLine(), startLine), lineCount);
            int startOffset = document.getLineStartOffset(startLine - 1);
            int endOffset = document.getLineEndOffset(endLine - 1);
            if (endOffset <= startOffset) {
                continue;
            }
            holder.registerProblem(psiFile, buildMessage(finding),
                    highlightTypeOf(finding.severity()), new TextRange(startOffset, endOffset));
        }
        return PsiElementVisitor.EMPTY_VISITOR;
    }

    private static int clampLine(int line, int lineCount) {
        return Math.min(Math.max(line, 1), lineCount);
    }

    private static String normalizePath(String path) {
        return path == null ? "" : path.replace('\\', '/');
    }

    private static ProblemHighlightType highlightTypeOf(String severity) {
        if (severity == null) {
            return ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
        }
        return switch (severity) {
            case "BLOCKER" -> ProblemHighlightType.GENERIC_ERROR;
            case "MAJOR" -> ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
            case "MINOR" -> ProblemHighlightType.WEAK_WARNING;
            default -> ProblemHighlightType.INFORMATION;
        };
    }

    private static String buildMessage(Finding finding) {
        StringBuilder message = new StringBuilder();
        message.append(finding.title() == null || finding.title().isBlank()
                ? "代码评审问题" : finding.title());
        if (finding.message() != null && !finding.message().isBlank()) {
            message.append("：").append(finding.message());
        }
        if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
            message.append(" 建议：").append(finding.suggestion());
        }
        return message.toString();
    }
}
