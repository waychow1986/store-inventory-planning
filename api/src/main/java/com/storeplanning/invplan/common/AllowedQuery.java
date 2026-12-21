package com.storeplanning.invplan.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 声明接口接受的查询参数名；未声明的参数名、同一参数出现多次一律 400 INVALID_QUERY_PARAM。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AllowedQuery {
    String[] value() default {};
}
