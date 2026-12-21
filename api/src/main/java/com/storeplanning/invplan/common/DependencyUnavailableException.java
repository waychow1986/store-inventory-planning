package com.storeplanning.invplan.common;

/** 外部依赖（MinIO、RabbitMQ、PowerJob 等）暂时不可用。 */
public class DependencyUnavailableException extends RuntimeException {
    public DependencyUnavailableException(String what, Throwable cause) {
        super(what, cause);
    }
}
