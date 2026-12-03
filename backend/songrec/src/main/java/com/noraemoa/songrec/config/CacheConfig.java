package com.noraemoa.songrec.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.cache.CacheProperties;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

/**
 * 개선 ②: 인기 플레이리스트 Redis 캐시.
 * - 값은 JSON으로 저장한다 (redis-cli로 내용을 읽을 수 있게)
 * - TTL 등 나머지 설정은 application.properties 의 spring.cache.redis.* 를 따른다
 * - Redis 오류는 로그만 남기고 원래 메서드(DB 조회)를 실행한다 (Redis 장애가 API 장애로 번지지 않게)
 */
@Slf4j
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

  @Bean
  public RedisCacheConfiguration redisCacheConfiguration(CacheProperties cacheProperties) {
    RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
        .serializeValuesWith(SerializationPair.fromSerializer(new GenericJackson2JsonRedisSerializer()));
    CacheProperties.Redis redis = cacheProperties.getRedis();
    if (redis.getTimeToLive() != null) {
      config = config.entryTtl(redis.getTimeToLive());
    }
    return config;
  }

  @Override
  public CacheErrorHandler errorHandler() {
    return new CacheErrorHandler() {
      @Override
      public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
        log.warn("캐시 조회 실패, DB로 조회: cache={}, key={}, error={}", cache.getName(), key, e.getMessage());
      }

      @Override
      public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
        log.warn("캐시 저장 실패: cache={}, key={}, error={}", cache.getName(), key, e.getMessage());
      }

      @Override
      public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
        log.warn("캐시 삭제 실패: cache={}, key={}, error={}", cache.getName(), key, e.getMessage());
      }

      @Override
      public void handleCacheClearError(RuntimeException e, Cache cache) {
        log.warn("캐시 비우기 실패: cache={}, error={}", cache.getName(), e.getMessage());
      }
    };
  }
}
