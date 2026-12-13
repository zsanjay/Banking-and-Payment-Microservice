package com.zsanjay.banking.customer.ratelimit;

import org.springframework.data.repository.CrudRepository;

public interface RateLimitCounterRepository
        extends CrudRepository<RateLimitCounter, String>, RateLimitCounterOperations {
}
