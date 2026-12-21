package com.storeplanning.invplan.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

class QueryParamsTest {

    static class Handler {
        @AllowedQuery({"page", "size", "status"})
        public void list() {
        }
    }

    private MockHttpServletRequest req(String query) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/api/x");
        r.setQueryString(query);
        return r;
    }

    private HandlerMethod handler() throws Exception {
        Method m = Handler.class.getMethod("list");
        return new HandlerMethod(new Handler(), m);
    }

    @Test
    void unknownParameterIsRejectedWithItsName() throws Exception {
        assertThatThrownBy(() -> new QueryParamInterceptor().preHandle(req("foo=1"), new MockHttpServletResponse(), handler()))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.param()).isEqualTo("foo");
                    assertThat(e.getMessage()).isEqualTo("参数 foo：不支持的参数");
                });
    }

    @Test
    void duplicateParameterIsRejected() throws Exception {
        assertThatThrownBy(() -> new QueryParamInterceptor().preHandle(req("page=1&page=2"), new MockHttpServletResponse(), handler()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.param()).isEqualTo("page"));
    }

    @Test
    void pagingDefaultsAndBounds() {
        assertThat(QueryParams.of(req(null)).paging()).isEqualTo(new QueryParams.Paging(1, 50));
        assertThat(QueryParams.of(req("page=3&size=200")).paging()).isEqualTo(new QueryParams.Paging(3, 200));
        assertThatThrownBy(() -> QueryParams.of(req("page=0")).paging())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("参数 page：必须是不小于 1 的整数"));
        assertThatThrownBy(() -> QueryParams.of(req("size=201")).paging())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.param()).isEqualTo("size"));
        assertThatThrownBy(() -> QueryParams.of(req("size=abc")).paging()).isInstanceOf(ApiException.class);
    }

    /** 评审意见：page 很大时偏移量按 long 计算，不溢出为负数。 */
    @Test
    void offsetDoesNotOverflowForLargePages() {
        QueryParams.Paging p = QueryParams.of(req("page=10737420&size=200")).paging();
        assertThat(p.offset()).isEqualTo(2_147_483_800L);
        assertThat(QueryParams.of(req("page=" + Integer.MAX_VALUE + "&size=200")).paging().offset())
                .isEqualTo((Integer.MAX_VALUE - 1L) * 200L);
    }

    @Test
    void emptyValuesAreRejectedNotIgnored() {
        assertThatThrownBy(() -> QueryParams.of(req("status=")).optEnum("status", Set.of("A")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("参数 status：不能为空"));
        assertThatThrownBy(() -> QueryParams.of(req("status=B")).optEnum("status", Set.of("A")))
                .isInstanceOf(ApiException.class);
        assertThat(QueryParams.of(req("status=A")).optEnum("status", Set.of("A"))).isEqualTo("A");
    }

    @Test
    void errorMessageDoesNotEchoValue() {
        assertThatThrownBy(() -> QueryParams.of(req("page=%3Cscript%3E")).paging())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).doesNotContain("script"));
    }
}
