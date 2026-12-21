package com.storeplanning.invplan.auth;

import java.time.Duration;

/** “连续 2 小时没有操作”判定。 */
public final class SessionActivity {
    private SessionActivity() {
    }

    public static boolean idleExpired(Long lastActivityMillis, long nowMillis, Duration idle) {
        if (lastActivityMillis == null) {
            return true;
        }
        return nowMillis - lastActivityMillis > idle.toMillis();
    }

    /** 请求带了会话 Cookie、但服务端找不到会话：判为“登录已过期”；没有 Cookie：判为“未登录”。 */
    public static String classifyMissingSession(boolean hasSessionCookie) {
        return hasSessionCookie ? "SESSION_EXPIRED" : "UNAUTHENTICATED";
    }
}
