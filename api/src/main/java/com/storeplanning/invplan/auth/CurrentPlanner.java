package com.storeplanning.invplan.auth;

import java.io.Serializable;

/** 会话中的登录计划员。 */
public record CurrentPlanner(long id, String loginName, String displayName) implements Serializable {
}
