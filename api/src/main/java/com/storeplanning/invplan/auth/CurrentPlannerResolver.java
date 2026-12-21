package com.storeplanning.invplan.auth;

import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.Messages;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** 控制器参数 CurrentPlanner：取自会话（由 SessionAuthFilter 放入请求属性），不接受请求内容指定。 */
public class CurrentPlannerResolver implements HandlerMethodArgumentResolver {
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(CurrentPlanner.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav, NativeWebRequest req,
                                  WebDataBinderFactory binderFactory) {
        Object p = req.getAttribute(SessionKeys.REQUEST_ATTR, RequestAttributes.SCOPE_REQUEST);
        if (p == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", Messages.UNAUTHENTICATED);
        }
        return p;
    }
}
