package com.storeplanning.invplan.calc;

import com.storeplanning.invplan.config.AppProperties;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 测试用计算暂停开关（只在测试造数入口开放时生效）：键存在时计算消费者在“计算中”等待，最长 35 分钟。 */
@Component
public class CalcHold {
    public static final String KEY = "invplan:test:calc-hold";
    private static final Duration MAX = Duration.ofMinutes(35);
    private final StringRedisTemplate redis;
    private final AppProperties props;

    public CalcHold(StringRedisTemplate redis, AppProperties props) {
        this.redis = redis;
        this.props = props;
    }

    public void set(boolean held) {
        if (held) {
            redis.opsForValue().set(KEY, "1", MAX);
        } else {
            redis.delete(KEY);
        }
    }

    public boolean held() {
        return props.testSupportEnabled() && Boolean.TRUE.equals(redis.hasKey(KEY));
    }

    public void awaitRelease() throws InterruptedException {
        long deadline = System.nanoTime() + MAX.toNanos();
        while (held() && System.nanoTime() < deadline) {
            Thread.sleep(500);
        }
    }
}
