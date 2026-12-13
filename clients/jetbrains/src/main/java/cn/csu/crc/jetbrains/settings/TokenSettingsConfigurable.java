package cn.csu.crc.jetbrains.settings;

import cn.csu.crc.jetbrains.model.MeInfo;
import cn.csu.crc.jetbrains.service.ApiException;
import cn.csu.crc.jetbrains.service.ReviewApiClient;
import cn.csu.crc.jetbrains.service.TokenService;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import java.awt.BorderLayout;
import java.util.Objects;

/**
 * 设置页：服务地址、访问令牌（PasswordSafe）、评审选项与连接自测。
 */
public final class TokenSettingsConfigurable implements Configurable {

    private static final String[] SEVERITY_LEVELS = {"INFO", "MINOR", "MAJOR", "BLOCKER"};

    private JPanel panel;
    private JBTextField baseUrlField;
    private JPasswordField tokenField;
    private ComboBox<String> severityComboBox;
    private JBTextField ruleIdsField;
    private JBTextField repositoryIdField;
    private JCheckBox notificationsCheckBox;
    private JButton testButton;
    private JBLabel testResultLabel;
    private String initialToken = "";

    @Override
    public @Nls String getDisplayName() {
        return "CodeReview Copilot";
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            baseUrlField = new JBTextField();
            tokenField = new JPasswordField();
            severityComboBox = new ComboBox<>(SEVERITY_LEVELS);
            ruleIdsField = new JBTextField();
            repositoryIdField = new JBTextField();
            notificationsCheckBox = new JCheckBox("评审完成后弹出通知");
            testButton = new JButton("测试连接");
            testResultLabel = new JBLabel(" ");
            testButton.addActionListener(e -> testConnection());

            JPanel form = FormBuilder.createFormBuilder()
                    .addLabeledComponent(new JBLabel("服务地址："), baseUrlField, 1, false)
                    .addLabeledComponent(new JBLabel("访问令牌（设备令牌，crc_ 前缀）："), tokenField, 1, false)
                    .addLabeledComponent(new JBLabel("严重级别阈值："), severityComboBox, 1, false)
                    .addLabeledComponent(new JBLabel("启用规则 ID（逗号分隔，空为全部）："), ruleIdsField, 1, false)
                    .addLabeledComponent(new JBLabel("默认仓库 ID（可空）："), repositoryIdField, 1, false)
                    .addComponent(notificationsCheckBox)
                    .addComponent(testButton)
                    .addComponent(testResultLabel)
                    .addComponentFillVertically(new JPanel(), 0)
                    .getPanel();
            panel = new JPanel(new BorderLayout());
            panel.add(form, BorderLayout.CENTER);
        }
        return panel;
    }

    @Override
    public boolean isModified() {
        TokenSettingsState settings = TokenSettingsState.getInstance();
        String currentToken = currentToken();
        return !settings.getBaseUrl().equals(baseUrlField.getText().trim())
                || !Objects.equals(initialToken, currentToken)
                || !settings.getSeverityThreshold().equals(severityComboBox.getSelectedItem())
                || !settings.getRuleIds().equals(ruleIdsField.getText().trim())
                || !Objects.equals(repositoryIdText(settings), repositoryIdField.getText().trim())
                || settings.isNotificationsEnabled() != notificationsCheckBox.isSelected();
    }

    @Override
    public void apply() {
        TokenSettingsState settings = TokenSettingsState.getInstance();
        settings.setBaseUrl(baseUrlField.getText());
        TokenService.getInstance().setToken(currentToken());
        initialToken = currentToken();
        settings.setSeverityThreshold(String.valueOf(severityComboBox.getSelectedItem()));
        settings.setRuleIds(ruleIdsField.getText());
        String repo = repositoryIdField.getText().trim();
        try {
            settings.setRepositoryId(repo.isEmpty() ? null : Long.parseLong(repo));
        } catch (NumberFormatException ignored) {
            settings.setRepositoryId(null);
        }
        settings.setNotificationsEnabled(notificationsCheckBox.isSelected());
    }

    @Override
    public void reset() {
        TokenSettingsState settings = TokenSettingsState.getInstance();
        baseUrlField.setText(settings.getBaseUrl());
        String token = TokenService.getInstance().getToken();
        initialToken = token == null ? "" : token;
        tokenField.setText(initialToken);
        severityComboBox.setSelectedItem(settings.getSeverityThreshold());
        ruleIdsField.setText(settings.getRuleIds());
        repositoryIdField.setText(repositoryIdText(settings));
        notificationsCheckBox.setSelected(settings.isNotificationsEnabled());
        testResultLabel.setText(" ");
    }

    @Override
    public void disposeUIResources() {
        panel = null;
        baseUrlField = null;
        tokenField = null;
        severityComboBox = null;
        ruleIdsField = null;
        repositoryIdField = null;
        notificationsCheckBox = null;
        testButton = null;
        testResultLabel = null;
    }

    // ------------------------------------------------------------------ 工具

    private String currentToken() {
        return new String(tokenField.getPassword()).trim();
    }

    private static String repositoryIdText(TokenSettingsState settings) {
        Long repositoryId = settings.getRepositoryId();
        return repositoryId == null ? "" : String.valueOf(repositoryId);
    }

    /** 后台线程调用 /auth/me 验证地址与令牌。 */
    private void testConnection() {
        String baseUrl = baseUrlField.getText();
        String token = currentToken();
        testButton.setEnabled(false);
        testResultLabel.setText("正在测试连接…");
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            String result;
            try {
                MeInfo me = ReviewApiClient.getInstance().me(baseUrl, token);
                result = "连接成功：用户 " + me.userId() + "（" + me.authType() + "）";
            } catch (ApiException e) {
                result = "连接失败：" + e.getMessage();
            } catch (RuntimeException e) {
                result = "连接失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            String finalResult = result;
            ApplicationManager.getApplication().invokeLater(() -> {
                if (testResultLabel != null) {
                    testResultLabel.setText(finalResult);
                    testButton.setEnabled(true);
                }
            }, ModalityState.any());
        });
    }
}
