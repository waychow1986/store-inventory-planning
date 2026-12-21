package com.storeplanning.invplan.common;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 读取并校验查询参数取值；名称与重复已由 {@link QueryParamInterceptor} 检查。 */
public final class QueryParams {
    private final Map<String, String[]> values;

    private QueryParams(Map<String, String[]> values) {
        this.values = values;
    }

    public static QueryParams of(HttpServletRequest request) {
        String q = request.getQueryString();
        return new QueryParams(q == null ? Map.of() : parseQuery(q));
    }

    static Map<String, String[]> parseQuery(String query) {
        Map<String, List<String>> tmp = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String k = decode(eq < 0 ? pair : pair.substring(0, eq));
            String v = eq < 0 ? "" : decode(pair.substring(eq + 1));
            tmp.computeIfAbsent(k, x -> new ArrayList<>()).add(v);
        }
        Map<String, String[]> out = new LinkedHashMap<>();
        tmp.forEach((k, v) -> out.put(k, v.toArray(String[]::new)));
        return out;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    public boolean has(String name) {
        return values.containsKey(name);
    }

    /** 可选字符串：出现时不能为空，长度 1..maxLen（去掉首尾空格后）。 */
    public String optString(String name, int maxLen) {
        if (!values.containsKey(name)) {
            return null;
        }
        String v = values.get(name)[0].trim();
        if (v.isEmpty()) {
            throw ApiException.badQuery(name, "不能为空");
        }
        if (v.length() > maxLen) {
            throw ApiException.badQuery(name, "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    public String requireString(String name, int maxLen) {
        String v = optString(name, maxLen);
        if (v == null) {
            throw ApiException.badQuery(name, "必须提供");
        }
        return v;
    }

    public int optInt(String name, int min, int max, int defaultValue, String rangeText) {
        if (!values.containsKey(name)) {
            return defaultValue;
        }
        String v = values.get(name)[0].trim();
        if (v.isEmpty()) {
            throw ApiException.badQuery(name, "不能为空");
        }
        if (!v.matches("-?\\d{1,10}")) {
            throw ApiException.badQuery(name, "必须是" + rangeText);
        }
        long n = Long.parseLong(v);
        if (n < min || n > max) {
            throw ApiException.badQuery(name, "必须是" + rangeText);
        }
        return (int) n;
    }

    public String optEnum(String name, Set<String> allowed) {
        if (!values.containsKey(name)) {
            return null;
        }
        String v = values.get(name)[0].trim();
        if (v.isEmpty()) {
            throw ApiException.badQuery(name, "不能为空");
        }
        if (!allowed.contains(v)) {
            throw ApiException.badQuery(name, "取值不在允许的范围内（" + String.join("、", allowed.stream().sorted().toList()) + "）");
        }
        return v;
    }

    public Paging paging() {
        int page = optInt("page", 1, Integer.MAX_VALUE, 1, "不小于 1 的整数");
        int size = optInt("size", 1, 200, 50, " 1～200 的整数");
        return new Paging(page, size);
    }

    public record Paging(int page, int size) {
        /** 偏移量按 long 计算：page 可取到 int 上限，(page − 1) × size 会超出 int。 */
        public long offset() {
            return (page - 1L) * size;
        }
    }
}
