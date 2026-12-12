package cn.csu.crc.jetbrains.toolwindow;

import cn.csu.crc.jetbrains.model.Finding;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * 结果窗口面板：状态栏 + 意见表格 + summary。
 *
 * <p>双击意见行跳转到对应文件与行号；数据源为项目级 {@link ReviewSessionService} 快照。</p>
 */
public final class ReviewToolWindowPanel extends JPanel implements Disposable {

    private static final String[] COLUMNS = {"级别", "类别", "位置", "问题"};

    private final Project project;
    private final SessionTableModel tableModel = new SessionTableModel();
    private final JBTable table = new JBTable(tableModel);
    private final JBLabel statusLabel = new JBLabel("尚未发起评审");
    private final JProgressBar progressBar = new JProgressBar();
    private final JBTextArea summaryArea = new JBTextArea();

    public ReviewToolWindowPanel(Project project) {
        super(new BorderLayout());
        this.project = project;
        initUi();
        project.getMessageBus().connect(this)
                .subscribe(ReviewSessionService.TOPIC, this::refresh);
        refresh(project.getService(ReviewSessionService.class).getSnapshot());
    }

    private void initUi() {
        progressBar.setIndeterminate(true);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(120, 16));

        JButton clearButton = new JButton("清除结果");
        clearButton.addActionListener(e -> project.getService(ReviewSessionService.class).clear());

        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setBorder(JBUI.Borders.empty(6, 8, 6, 8));
        top.add(statusLabel, BorderLayout.CENTER);
        JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        topRight.add(progressBar);
        topRight.add(clearButton);
        top.add(topRight, BorderLayout.EAST);

        table.setRowHeight(22);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(64);
        table.getColumnModel().getColumn(1).setPreferredWidth(96);
        table.getColumnModel().getColumn(2).setPreferredWidth(180);
        table.getColumnModel().getColumn(3).setPreferredWidth(320);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    navigateToSelected();
                }
            }
        });

        summaryArea.setEditable(false);
        summaryArea.setLineWrap(true);
        summaryArea.setWrapStyleWord(true);
        summaryArea.setRows(3);
        JBScrollPane summaryScroll = new JBScrollPane(summaryArea);
        summaryScroll.setPreferredSize(new Dimension(0, 90));

        add(top, BorderLayout.NORTH);
        add(new JBScrollPane(table), BorderLayout.CENTER);
        add(summaryScroll, BorderLayout.SOUTH);
    }

    /** 会话快照已在 EDT 发布，这里直接刷新。 */
    private void refresh(ReviewSessionService.SessionSnapshot snapshot) {
        if (!ApplicationManager.getApplication().isDispatchThread()) {
            ApplicationManager.getApplication().invokeLater(() -> refresh(snapshot));
            return;
        }
        tableModel.setFindings(snapshot.findings());
        switch (snapshot.status()) {
            case IDLE -> {
                statusLabel.setText("尚未发起评审");
                progressBar.setVisible(false);
            }
            case RUNNING -> {
                StringBuilder text = new StringBuilder("评审中");
                if (snapshot.reviewId() > 0) {
                    text.append("（任务 #").append(snapshot.reviewId()).append("）");
                }
                if (snapshot.stage() != null && !snapshot.stage().isBlank()) {
                    text.append("：").append(snapshot.stage());
                }
                if (snapshot.progress() != null) {
                    text.append(' ').append(snapshot.progress()).append('%');
                }
                if (snapshot.detail() != null && !snapshot.detail().isBlank()) {
                    text.append(" — ").append(snapshot.detail());
                }
                statusLabel.setText(text.toString());
                progressBar.setVisible(true);
                progressBar.setIndeterminate(snapshot.progress() == null);
                if (snapshot.progress() != null) {
                    progressBar.setValue(snapshot.progress());
                }
            }
            case DONE -> {
                statusLabel.setText("评审完成，共 " + snapshot.findings().size() + " 个问题"
                        + (snapshot.reviewId() > 0 ? "（任务 #" + snapshot.reviewId() + "）" : ""));
                progressBar.setVisible(false);
            }
            case FAILED -> {
                statusLabel.setText("评审失败：" + (snapshot.error() == null ? "未知错误" : snapshot.error()));
                progressBar.setVisible(false);
            }
        }
        summaryArea.setText(snapshot.summary() == null ? "" : snapshot.summary());
        summaryArea.setCaretPosition(0);
    }

    private void navigateToSelected() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= tableModel.getRowCount()) {
            return;
        }
        Finding finding = tableModel.get(row);
        VirtualFile base = ProjectUtil.guessProjectDir(project);
        if (base == null) {
            return;
        }
        VirtualFile file = base.findFileByRelativePath(finding.filePath());
        if (file == null) {
            return;
        }
        OpenFileDescriptor descriptor = new OpenFileDescriptor(project, file,
                Math.max(finding.startLine() - 1, 0), 0);
        FileEditorManager.getInstance(project).openTextEditor(descriptor, true);
    }

    @Override
    public void dispose() {
        // 消息总线连接随 Disposable 自动释放
    }

    /** 表格模型：只读意见列表。 */
    private static final class SessionTableModel extends AbstractTableModel {

        private List<Finding> findings = List.of();

        void setFindings(List<Finding> findings) {
            this.findings = findings == null ? List.of() : findings;
            fireTableDataChanged();
        }

        Finding get(int row) {
            return findings.get(row);
        }

        @Override
        public int getRowCount() {
            return findings.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            Finding finding = findings.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> finding.severity();
                case 1 -> finding.category();
                case 2 -> finding.filePath() + ":" + finding.startLine();
                default -> finding.title();
            };
        }
    }
}
