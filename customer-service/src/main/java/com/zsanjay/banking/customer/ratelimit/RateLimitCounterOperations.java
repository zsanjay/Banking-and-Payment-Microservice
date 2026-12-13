package com.zsanjay.banking.customer.ratelimit;

import java.time.Duration;

/** Counting cannot use save(): concurrent requests would read the same count and slip past the limit. */
interface RateLimitCounterOperations {

    /** Atomically adds one request, starting a new window if there is none, and returns the count so far. */
    long increment(String id, Duration window);
}
