package cn.csu.crc.jetbrains.service;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;

/**
 * 设备令牌存储：令牌保存在 IntelliJ PasswordSafe（操作系统钥匙串），不落明文配置文件。
 */
@Service(Service.Level.APP)
public final class TokenService {

    private static final String SERVICE_NAME = "CodeReview Copilot";
    private static final String KEY = "device-token";

    public static TokenService getInstance() {
        return ApplicationManager.getApplication().getService(TokenService.class);
    }

    private static CredentialAttributes attributes() {
        return new CredentialAttributes(SERVICE_NAME, KEY);
    }

    /** 返回已保存的令牌，未配置时返回 {@code null}。 */
    public String getToken() {
        return PasswordSafe.getInstance().getPassword(attributes());
    }

    /** 保存令牌；空白字符串等价于清除。 */
    public void setToken(String token) {
        if (token == null || token.isBlank()) {
            clearToken();
            return;
        }
        PasswordSafe.getInstance().setPassword(attributes(), token.trim());
    }

    public void clearToken() {
        PasswordSafe.getInstance().setPassword(attributes(), null);
    }
}
