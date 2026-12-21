package com.storeplanning.invplan.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.param.ParamValues;
import com.storeplanning.invplan.param.ParamVersionService;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 参数缓存：Redis 键 invplan:params:v{N} 存版本 N 的全部参数（版本内容不可变，缓存不会过时）。 */
@Component
public class ParamVersionCache {
    private static final Logger log = LoggerFactory.getLogger(ParamVersionCache.class);
    private static final Duration TTL = Duration.ofDays(30);
    private final StringRedisTemplate redis;
    private final ParamVersionService versions;
    private final ObjectMapper mapper;

    public ParamVersionCache(StringRedisTemplate redis, ParamVersionService versions, ObjectMapper mapper) {
        this.redis = redis;
        this.versions = versions;
        this.mapper = mapper;
    }

    /** 键带上版本的生成时刻：数据库被重建或还原后重新出现的同号版本不会读到旧内容。 */
    public static String key(int versionNo, long createdAtMillis) {
        return "invplan:params:v" + versionNo + ":" + createdAtMillis;
    }

    public Map<String, ParamValues> get(int versionNo) {
        String k = key(versionNo, versions.createdAtMillis(versionNo));
        try {
            String json = redis.opsForValue().get(k);
            if (json != null) {
                Map<String, int[]> raw = mapper.readValue(json, new TypeReference<Map<String, int[]>>() { });
                Map<String, ParamValues> out = new HashMap<>();
                raw.forEach((key, v) -> out.put(key, new ParamValues(v[0], v[1], v[2])));
                return out;
            }
        } catch (Exception e) {
            log.warn("读取参数缓存失败，改为从数据库还原（{}）", e.getClass().getSimpleName());
        }
        Map<String, ParamValues> loaded = versions.loadVersion(versionNo);
        try {
            Map<String, int[]> raw = new HashMap<>();
            loaded.forEach((key, v) -> raw.put(key, new int[] {v.safetyDays(), v.cycleDays(), v.moq()}));
            redis.opsForValue().set(k, mapper.writeValueAsString(raw), TTL);
        } catch (Exception e) {
            log.warn("写入参数缓存失败（{}）", e.getClass().getSimpleName());
        }
        return loaded;
    }
}
