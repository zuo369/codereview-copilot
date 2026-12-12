package cn.csu.crc.jetbrains.settings;

import cn.csu.crc.jetbrains.service.ReviewApiClient;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 插件持久化设置（令牌本身存 PasswordSafe，不在此处）。
 *
 * <p>配置文件：{@code codereview-copilot.xml}。</p>
 */
@Service(Service.Level.APP)
@State(name = "CodeReviewCopilotSettings", storages = @Storage("codereview-copilot.xml"))
public final class TokenSettingsState implements PersistentStateComponent<TokenSettingsState.StateData> {

    /** 持久化字段（public 无参 Bean，供 XmlSerializer 序列化）。 */
    public static final class StateData {
        public String baseUrl = ReviewApiClient.DEFAULT_BASE_URL;
        public String severityThreshold = "INFO";
        public String ruleIds = "";
        public String repositoryId = "";
        public boolean notificationsEnabled = true;
    }

    private StateData state = new StateData();

    public static TokenSettingsState getInstance() {
        return ApplicationManager.getApplication().getService(TokenSettingsState.class);
    }

    @Override
    public @Nullable StateData getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull StateData state) {
        XmlSerializerUtil.copyBean(state, this.state);
    }

    public String getBaseUrl() {
        return ReviewApiClient.normalizeBaseUrl(state.baseUrl);
    }

    public void setBaseUrl(String baseUrl) {
        state.baseUrl = ReviewApiClient.normalizeBaseUrl(baseUrl);
    }

    /** 严重级别阈值：INFO / MINOR / MAJOR / BLOCKER。 */
    public String getSeverityThreshold() {
        return state.severityThreshold == null || state.severityThreshold.isBlank()
                ? "INFO" : state.severityThreshold;
    }

    public void setSeverityThreshold(String threshold) {
        state.severityThreshold = threshold;
    }

    /** 启用规则 ID，逗号分隔；空表示使用全部启用规则（服务端默认）。 */
    public String getRuleIds() {
        return state.ruleIds == null ? "" : state.ruleIds;
    }

    public void setRuleIds(String ruleIds) {
        state.ruleIds = ruleIds == null ? "" : ruleIds.trim();
    }

    /** 默认仓库 ID；为空表示不关联仓库。 */
    public Long getRepositoryId() {
        String raw = state.repositoryId;
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void setRepositoryId(Long repositoryId) {
        state.repositoryId = repositoryId == null ? "" : String.valueOf(repositoryId);
    }

    public boolean isNotificationsEnabled() {
        return state.notificationsEnabled;
    }

    public void setNotificationsEnabled(boolean enabled) {
        state.notificationsEnabled = enabled;
    }
}
