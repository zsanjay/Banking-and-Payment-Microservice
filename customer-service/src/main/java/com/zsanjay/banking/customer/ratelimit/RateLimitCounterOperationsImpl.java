package com.zsanjay.banking.customer.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

/** Picked up by Spring Data as part of RateLimitCounterRepository. Writes the hash that @RedisHash reads. */
class RateLimitCounterOperationsImpl implements RateLimitCounterOperations {

    private static final RedisScript<Long> INCREMENT = RedisScript.of("""
            local count = redis.call('HINCRBY', KEYS[1], 'count', 1)
            if count == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redis;

    RateLimitCounterOperationsImpl(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long increment(String id, Duration window) {
        return redis.execute(INCREMENT, List.of(RateLimitCounter.KEYSPACE + ":" + id),
                String.valueOf(window.toMillis()));
    }
}
