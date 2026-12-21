package com.storeplanning.invplan.impact;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 预览绑定的登录会话：只保存会话标识的 SHA-256 摘要，不保存会话标识本身（计划 D-3）。 */
public final class SessionKey {
    private SessionKey() {
    }

    public static String digest(String sessionId) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest((sessionId == null ? "" : sessionId).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String of(HttpServletRequest request) {
        HttpSession s = request.getSession(false);
        return digest(s == null ? "" : s.getId());
    }
}
