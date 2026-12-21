package com.storeplanning.invplan.common;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorBody(String code, String message, String param, List<FieldError> fieldErrors,
                        @JsonAnyGetter Map<String, Object> extra) {

    public static ErrorBody of(String code, String message) {
        return new ErrorBody(code, message, null, null, Map.of());
    }

    public static ErrorBody of(ApiException e) {
        return new ErrorBody(e.code(), e.getMessage(), e.param(), e.fieldErrors(), e.extra());
    }
}
