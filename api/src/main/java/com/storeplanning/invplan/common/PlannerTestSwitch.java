package com.storeplanning.invplan.common;

import com.storeplanning.invplan.config.AppProperties;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 只在测试造数入口开放时生效、按计划员登录名生效的开关（计划 3.9）：Redis 键 {prefix}:{loginName}，最长 35 分钟。
 * 没有注入测试令牌时一律视为关闭，读取失败也视为关闭。
 */
public class PlannerTestSwitch {
    public static final Duration MAX = Duration.ofMinutes(35);
    private final StringRedisTemplate redis;
    private final AppProperties props;
    private final String prefix;

    public PlannerTestSwitch(StringRedisTemplate redis, AppProperties props, String prefix) {
        this.redis = redis;
        this.props = props;
        this.prefix = prefix;
    }

    public String key(String loginName) {
        return prefix + ":" + loginName;
    }

    public void set(String loginName, boolean on) {
        if (on) {
            redis.opsForValue().set(key(loginName), "1", MAX);
        } else {
            redis.delete(key(loginName));
        }
    }

    public boolean on(String loginName) {
        if (!props.testSupportEnabled() || loginName == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(key(loginName)));
        } catch (RuntimeException e) {
            return false;
        }
    }
}
