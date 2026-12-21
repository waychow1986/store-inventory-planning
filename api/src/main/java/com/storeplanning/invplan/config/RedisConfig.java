package com.storeplanning.invplan.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Redis 连接只取注入的接入字段 AIDH_DEP_REDIS_ADDRESS / AIDH_DEP_REDIS_PASSWORD。 */
@Configuration
public class RedisConfig {

    @Bean
    public RedisConnectionDetails redisConnectionDetails(
            @Value("${AIDH_DEP_REDIS_ADDRESS:localhost:6379}") String address,
            @Value("${AIDH_DEP_REDIS_PASSWORD:}") String password) {
        HostPort hp = HostPort.parse(address, 6379);
        return new RedisConnectionDetails() {
            @Override
            public String getPassword() {
                return password == null || password.isEmpty() ? null : password;
            }

            @Override
            public Standalone getStandalone() {
                return Standalone.of(hp.host(), hp.port());
            }
        };
    }
}
