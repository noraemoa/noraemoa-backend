package com.noraemoa.songrec.config;

import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.cache.CacheProperties;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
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

  /**
   * 캐시 스탬피드 방지: 잠금을 거는 캐시 쓰기 도구로 바꾼다.
   * 기본(non-locking) 쓰기 도구는 @Cacheable(sync = true)여도 잠금이 없어, 키가 만료되는 순간 동시 요청이 모두 DB로 갔다
   * (2026-12-03 부하 측정, Spring Data Redis 3.5.6 바이트코드 확인).
   * - 잠금은 Redis 키(캐시 이름 단위)라 앱 서버가 여러 대여도 동작한다. 대신 한 키를 채우는 동안 같은 캐시의 다른 키 요청도 기다린다
   * - 잠금을 기다릴 때 50ms 간격으로 다시 확인한다
   * - 잠금 자체에 10초 TTL을 둔다: 잠금을 잡은 서버가 죽어도 잠금이 영원히 남지 않게
   */
  @Bean
  public RedisCacheManagerBuilderCustomizer lockingCacheWriter(RedisConnectionFactory connectionFactory) {
    return builder -> builder.cacheWriter(RedisCacheWriter.lockingRedisCacheWriter(
        connectionFactory,
        Duration.ofMillis(50),
        RedisCacheWriter.TtlFunction.just(Duration.ofSeconds(10)),
        BatchStrategies.keys()));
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
