package com.storeplanning.invplan.it;

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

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
}
