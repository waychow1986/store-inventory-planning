package com.storeplanning.invplan.it;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.config.AppProperties;
import com.storeplanning.invplan.schedule.PowerJobRegistrar;
import com.storeplanning.invplan.schedule.ScheduleService;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;

/** 集成测试：对 dev 实例中本项目的库先 clean 再 migrate，得到确定的预置数据（仅 integration 配置允许 clean）。 */
@TestConfiguration
public class IntegrationTestConfig {
    @Bean
    public FlywayMigrationStrategy cleanMigrate() {
        return flyway -> {
            flyway.clean();
            flyway.migrate();
        };
    }

    /** 可设置读取延迟的定时规则服务（Feature 002 计划第 8 节：定时规则读取变慢时不拖住批次创建）；缺省不延迟。 */
    public static class DelayableScheduleService extends ScheduleService {
        public static volatile long delayMs;

        public DelayableScheduleService(PowerJobRegistrar registrar, Times times, AppProperties props, StringRedisTemplate redis) {
            super(registrar, times, props, redis);
        }

        @Override
        public ScheduleInfo read(CurrentPlanner planner) {
            long d = delayMs;
            if (d > 0) {
                try {
                    Thread.sleep(d);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return super.read(planner);
        }
    }

    @Bean
    @Primary
    public ScheduleService delayableScheduleService(PowerJobRegistrar registrar, Times times, AppProperties props, StringRedisTemplate redis) {
        return new DelayableScheduleService(registrar, times, props, redis);
    }
}
