package com.zsanjay.banking.customer.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Fixed-window limit counted in Redis, so all instances of the service share it. */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final RateLimitCounterRepository counters;

    public RateLimiter(RateLimitCounterRepository counters) {
        this.counters = counters;
    }

    /**
     * Returns zero if the request is allowed, otherwise how long to wait. Requests are allowed when Redis is
     * unavailable: losing the limit for a while is better than refusing every customer.
     */
    public Duration acquire(String key, int requests, Duration window) {
        try {
            if (counters.increment(key, window) <= requests) {
                return Duration.ZERO;
            }
            // The window can end between the two calls, in which case the caller may retry at once.
            long remaining = counters.findById(key).map(RateLimitCounter::remainingMillis).orElse(1L);
            return Duration.ofMillis(Math.max(remaining, 1));
        } catch (DataAccessException e) {
            log.warn("Rate limiting skipped because Redis is unavailable: {}", e.getMessage());
            return Duration.ZERO;
        }
    }
}
