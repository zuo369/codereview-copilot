package cn.csu.crc.jetbrains.service;

import cn.csu.crc.jetbrains.model.ReviewCreateRequest.FileContext;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest.Selection;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 上下文采集：从编辑器 / 文件 / 项目源码提取评审输入，并采集 git 分支与提交信息。
 *
 * <p>PSI 与文档访问一律经 {@link ReadAction}；git 信息通过 {@code ProcessBuilder} 执行只读命令，
 * 3 秒超时，失败静默返回 {@code null}（review.repository 可省略）。</p>
 */
@Service(Service.Level.PROJECT)
public final class ContextCollector {

    /** 项目扫描上限，与契约 files 数组 1..20 对齐。 */
    public static final int MAX_PROJECT_FILES = 20;

    /** 单文件内容上限 64KB，超出截断。 */
    private static final int MAX_CONTENT_CHARS = 64 * 1024;

    private static final Set<String> SOURCE_EXTENSIONS = Set.of(
            "java", "kt", "kts", "py", "js", "jsx", "mjs", "cjs", "ts", "tsx",
            "go", "rs", "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "rb", "php",
            "swift", "sql");

    private final Project project;

    public ContextCollector(Project project) {
        this.project = project;
    }

    /** git 采集结果：分支名与短提交哈希。 */
    public record GitInfo(String branch, String commit) {
    }

    public static ContextCollector getInstance(Project project) {
        return project.getService(ContextCollector.class);
    }

    // ------------------------------------------------------------------ 采集

    /** 采集编辑器当前文件；{@code selectionOnly=true} 时附带选区行号（1-based）。 */
    public FileContext collectFromEditor(Editor editor, boolean selectionOnly) {
        Document document = editor.getDocument();
        VirtualFile vFile = FileDocumentManager.getInstance().getFile(document);
        return ReadAction.compute(() -> {
            String content = truncate(document.getText());
            Selection selection = null;
            if (selectionOnly) {
                SelectionModel model = editor.getSelectionModel();
                if (model.hasSelection()) {
                    int startLine = document.getLineNumber(model.getSelectionStart()) + 1;
                    int endOffset = Math.max(model.getSelectionEnd() - 1, model.getSelectionStart());
                    int endLine = document.getLineNumber(endOffset) + 1;
                    selection = new Selection(startLine, endLine);
                }
            }
            String path = vFile != null ? relativize(vFile)
                    : (editor.getVirtualFile() != null ? editor.getVirtualFile().getName() : "untitled");
            String language = vFile != null ? languageIdOf(vFile.getName()) : "plaintext";
            return new FileContext(path, language, content, selection, null);
        });
    }

    /** 采集单个文件内容；读取失败返回 {@code null}。 */
    public FileContext collectFile(VirtualFile vFile) {
        String content = ReadAction.compute(() -> {
            try {
                return truncate(VfsUtilCore.loadText(vFile));
            } catch (IOException e) {
                return null;
            }
        });
        if (content == null) {
            return null;
        }
        return new FileContext(relativize(vFile), languageIdOf(vFile.getName()), content, null, null);
    }

    /** 扫描项目源码文件（受索引忽略规则约束，最多 {@value #MAX_PROJECT_FILES} 个、单文件 64KB）。 */
    public List<FileContext> collectProjectSources() {
        ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        List<FileContext> files = new ArrayList<>();
        ReadAction.run(() -> index.iterateContent(vFile -> {
            if (files.size() >= MAX_PROJECT_FILES) {
                return false;
            }
            if (vFile.isDirectory() || !SOURCE_EXTENSIONS.contains(extensionOf(vFile.getName()))) {
                return true;
            }
            FileContext context = collectFile(vFile);
            if (context != null) {
                files.add(context);
            }
            return files.size() < MAX_PROJECT_FILES;
        }));
        return files;
    }

    // ------------------------------------------------------------------ git

    /** 读取当前分支与短提交哈希；非 git 项目或超时返回 {@code null}。 */
    public GitInfo gitInfo() {
        String basePath = resolveBasePath();
        if (basePath == null) {
            return null;
        }
        String branch = runGit(basePath, "rev-parse", "--abbrev-ref", "HEAD");
        String commit = runGit(basePath, "rev-parse", "--short", "HEAD");
        if (branch == null && commit == null) {
            return null;
        }
        return new GitInfo(branch, commit);
    }

    private String resolveBasePath() {
        VirtualFile baseDir = ProjectUtil.guessProjectDir(project);
        return baseDir != null ? baseDir.getPath() : project.getBasePath();
    }

    private static String runGit(String workDir, String... args) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command)
                    .directory(new File(workDir))
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return output.isEmpty() ? null : output;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    // ------------------------------------------------------------------ 工具

    /** 项目根相对路径，统一以 {@code /} 分隔。 */
    public String relativize(VirtualFile vFile) {
        String path = vFile.getPath();
        String basePath = project.getBasePath();
        if (basePath != null && path.startsWith(basePath)) {
            path = path.substring(basePath.length());
            while (path.startsWith("/") || path.startsWith("\\")) {
                path = path.substring(1);
            }
        }
        return path.replace('\\', '/');
    }

    private static String truncate(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= MAX_CONTENT_CHARS ? content : content.substring(0, MAX_CONTENT_CHARS);
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 文件名 → 契约 languageId（未知回退 plaintext）。 */
    public static String languageIdOf(String fileName) {
        return switch (extensionOf(fileName)) {
            case "java" -> "java";
            case "kt", "kts" -> "kotlin";
            case "py" -> "python";
            case "js", "jsx", "mjs", "cjs" -> "javascript";
            case "ts", "tsx" -> "typescript";
            case "go" -> "go";
            case "rs" -> "rust";
            case "c", "h" -> "c";
            case "cpp", "cc", "cxx", "hpp" -> "cpp";
            case "cs" -> "csharp";
            case "rb" -> "ruby";
            case "php" -> "php";
            case "swift" -> "swift";
            case "sql" -> "sql";
            case "xml" -> "xml";
            case "json" -> "json";
            case "yaml", "yml" -> "yaml";
            case "md" -> "markdown";
            default -> "plaintext";
        };
    }
}
