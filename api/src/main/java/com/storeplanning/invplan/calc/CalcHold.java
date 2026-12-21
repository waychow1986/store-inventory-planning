package com.storeplanning.invplan.calc;

import com.storeplanning.invplan.config.AppProperties;
import java.time.Duration;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 测试用计算暂停开关（只在测试造数入口开放时生效）：键存在时计算消费者在“计算中”等待，最长 35 分钟。
 * 正在等待的批次号登记在 {@link #HELD_BATCHES_KEY} 中：同一队列上可能还有不遵守本开关的消费者（例如没有注入测试令牌的实例），
 * 端到端用例据此确认某一批确实被暂停。
 */
@Component
public class CalcHold {
    public static final String KEY = "invplan:test:calc-hold";
    public static final String HELD_BATCHES_KEY = "invplan:test:calc-held-batches";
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

    /** 正在被暂停开关挡住的批次号（升序）。 */
    public Set<String> heldBatchNos() {
        Set<String> members = redis.opsForSet().members(HELD_BATCHES_KEY);
        return members == null ? Set.of() : new TreeSet<>(members);
    }

    public void awaitRelease(String batchNo) throws InterruptedException {
        if (!held()) {
            return;
        }
        redis.opsForSet().add(HELD_BATCHES_KEY, batchNo);
        redis.expire(HELD_BATCHES_KEY, MAX);
        try {
            long deadline = System.nanoTime() + MAX.toNanos();
            while (held() && System.nanoTime() < deadline) {
                Thread.sleep(500);
            }
        } finally {
            redis.opsForSet().remove(HELD_BATCHES_KEY, batchNo);
        }
    }
}
