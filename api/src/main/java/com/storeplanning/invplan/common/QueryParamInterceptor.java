package com.storeplanning.invplan.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Set;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** 组织约定：未识别的查询参数名在本服务所有接口一律拒绝；同一参数出现不止一次也拒绝。 */
public class QueryParamInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        if (!hm.getBeanType().getPackageName().startsWith("com.storeplanning.invplan")) {
            return true;
        }
        AllowedQuery allowed = hm.getMethodAnnotation(AllowedQuery.class);
        Set<String> names = allowed == null ? Set.of() : Set.of(allowed.value());
        String query = request.getQueryString();
        if (query == null || query.isEmpty()) {
            return true;
        }
        Map<String, String[]> map = QueryParams.parseQuery(query);
        for (Map.Entry<String, String[]> e : map.entrySet()) {
            if (!names.contains(e.getKey())) {
                throw ApiException.badQuery(e.getKey(), "不支持的参数");
            }
            if (e.getValue().length > 1) {
                throw ApiException.badQuery(e.getKey(), "只能出现一次");
            }
        }
        return true;
    }
}
