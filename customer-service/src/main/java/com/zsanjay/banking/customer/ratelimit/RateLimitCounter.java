package com.zsanjay.banking.customer.ratelimit;

import org.springframework.data.annotation.Id;
import org.springframework.data.redis.core.RedisHash;
import org.springframework.data.redis.core.TimeToLive;

import java.util.concurrent.TimeUnit;

/** The number of requests a caller made in the current window. Redis deletes it when the window ends. */
@RedisHash(RateLimitCounter.KEYSPACE)
public record RateLimitCounter(
        @Id String id,
        long count,
        @TimeToLive(unit = TimeUnit.MILLISECONDS) Long remainingMillis) {

    static final String KEYSPACE = "rate-limit";
}
