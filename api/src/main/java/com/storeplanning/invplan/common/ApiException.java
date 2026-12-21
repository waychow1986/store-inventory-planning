package com.storeplanning.invplan.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** 业务错误：映射为统一错误体 { code, message, param?, fieldErrors?, ...extra }。 */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final String param;
    private final List<FieldError> fieldErrors;
    private final Map<String, Object> extra = new LinkedHashMap<>();

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null, null);
    }

    public ApiException(HttpStatus status, String code, String message, String param, List<FieldError> fieldErrors) {
        super(message);
        this.status = status;
        this.code = code;
        this.param = param;
        this.fieldErrors = fieldErrors;
    }

    public static ApiException badQuery(String param, String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAM", "参数 " + param + "：" + reason, param, null);
    }

    public static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public static ApiException validation(String message, List<FieldError> errors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, null, errors);
    }

    public ApiException with(String key, Object value) {
        extra.put(key, value);
        return this;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String param() {
        return param;
    }

    public List<FieldError> fieldErrors() {
        return fieldErrors;
    }

    public Map<String, Object> extra() {
        return extra;
    }
}
