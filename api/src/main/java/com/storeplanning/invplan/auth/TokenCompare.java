package com.storeplanning.invplan.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** 令牌常量时间比较：两边各做 SHA-256 后用 MessageDigest.isEqual 比较，长度不同也不提前返回。 */
public final class TokenCompare {
    private TokenCompare() {
    }

    public static boolean matches(String provided, String expected) {
        if (expected == null || expected.isEmpty()) {
            return false;
        }
        byte[] a = sha256(provided == null ? "" : provided);
        byte[] b = sha256(expected);
        return MessageDigest.isEqual(a, b);
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
