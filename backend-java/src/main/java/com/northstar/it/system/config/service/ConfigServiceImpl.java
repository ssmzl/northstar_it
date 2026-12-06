package com.northstar.it.system.config.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.system.config.dto.ConfigUpdateRequest;
import com.northstar.it.system.config.entity.SysConfig;
import com.northstar.it.system.config.mapper.SysConfigMapper;
import com.northstar.it.system.config.vo.ConfigVO;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 系统配置读取与维护。配置缓存 10 分钟，空结果使用短 TTL 占位防止穿透。
 */
@Service
public class ConfigServiceImpl implements ConfigService {

    private static final Logger log = LoggerFactory.getLogger(ConfigServiceImpl.class);

    private static final String CACHE_KEY = "northstar:config:all";
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final Duration EMPTY_CACHE_TTL = Duration.ofSeconds(60);

    private final SysConfigMapper configMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public ConfigServiceImpl(SysConfigMapper configMapper, StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper) {
        this.configMapper = configMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<ConfigVO> list() {
        return configMapper.selectList(Wrappers.<SysConfig>lambdaQuery().orderByAsc(SysConfig::getConfigKey))
                .stream()
                .map(item -> new ConfigVO(item.getConfigKey(), item.getConfigValue(), item.getValueType(),
                        item.getDescription(), item.getUpdatedAt()))
                .toList();
    }

    @Override
    @Transactional
    public void update(ConfigUpdateRequest request) {
        Long operatorId = SecurityUtils.currentUserId();
        for (ConfigUpdateRequest.Item item : request.getItems()) {
            SysConfig existing = configMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
                    .eq(SysConfig::getConfigKey, item.getConfigKey()));
            if (existing == null) {
                SysConfig config = new SysConfig();
                config.setConfigKey(item.getConfigKey());
                config.setConfigValue(item.getConfigValue());
                config.setValueType(item.getValueType() == null ? "STRING" : item.getValueType());
                config.setUpdatedBy(operatorId);
                configMapper.insert(config);
            } else {
                SysConfig update = new SysConfig();
                update.setId(existing.getId());
                update.setConfigValue(item.getConfigValue());
                update.setValueType(item.getValueType() == null ? existing.getValueType() : item.getValueType());
                update.setUpdatedBy(operatorId);
                configMapper.updateById(update);
            }
        }
        evictAfterCommit();
    }

    private void evictAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    redisTemplate.delete(CACHE_KEY);
                }
            });
        } else {
            redisTemplate.delete(CACHE_KEY);
        }
    }

    @Override
    public String getString(String key, String defaultValue) {
        String value = loadAll().get(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    @Override
    public int getInt(String key, int defaultValue) {
        String value = getString(key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            log.warn("配置项 {} 不是合法整数，使用默认值 {}", key, defaultValue);
            return defaultValue;
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        String value = getString(key, null);
        return value == null ? defaultValue : Boolean.parseBoolean(value.trim());
    }

    private Map<String, String> loadAll() {
        String cached = redisTemplate.opsForValue().get(CACHE_KEY);
        if (cached != null) {
            try {
                return objectMapper.readValue(cached, new TypeReference<Map<String, String>>() {
                });
            } catch (Exception ex) {
                log.warn("配置缓存反序列化失败，将回源数据库");
                redisTemplate.delete(CACHE_KEY);
            }
        }
        Map<String, String> values = new LinkedHashMap<>();
        configMapper.selectList(null).forEach(item -> values.put(item.getConfigKey(), item.getConfigValue()));
        try {
            Duration ttl = values.isEmpty() ? EMPTY_CACHE_TTL : CACHE_TTL;
            redisTemplate.opsForValue().set(CACHE_KEY, objectMapper.writeValueAsString(values), ttl);
        } catch (Exception ex) {
            log.warn("配置缓存写入失败", ex);
        }
        return values;
    }
}
