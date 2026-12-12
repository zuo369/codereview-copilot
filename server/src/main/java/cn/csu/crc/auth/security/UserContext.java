package cn.csu.crc.auth.security;

import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;

/**
 * 请求级用户上下文（ThreadLocal）。
 *
 * <p>由 {@link JwtAuthFilter} 在认证通过后写入、请求结束后清理；
 * 控制器与业务层通过 {@link #require()} 获取当前用户，未认证时抛 1001。</p>
 */
public final class UserContext {

    private static final ThreadLocal<AuthPrincipal> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(AuthPrincipal principal) {
        HOLDER.set(principal);
    }

    /** 当前请求主体，未认证返回 null。 */
    public static AuthPrincipal get() {
        return HOLDER.get();
    }

    /** 当前请求主体，未认证抛 1001（防御式：正常路径下过滤器已拦截）。 */
    public static AuthPrincipal require() {
        AuthPrincipal principal = HOLDER.get();
        if (principal == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return principal;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
