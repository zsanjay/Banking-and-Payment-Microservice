package com.zsanjay.banking.customer.ratelimit;

import com.zsanjay.banking.customer.CustomerProperties;
import com.zsanjay.banking.customer.api.CustomerApi;
import com.zsanjay.banking.customer.error.RateLimitExceededException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;

@Configuration
public class RateLimitConfiguration {

    @Bean
    WebMvcConfigurer rateLimitConfigurer(RateLimiter rateLimiter, CustomerProperties properties) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new CreateCustomerRateLimit(rateLimiter, properties.rateLimit()))
                        .addPathPatterns(CustomerApi.PATH_CREATE_CUSTOMER);
            }
        };
    }

    /** There is no authentication yet, so callers are told apart by IP address. */
    private record CreateCustomerRateLimit(RateLimiter rateLimiter, CustomerProperties.RateLimit limit)
            implements HandlerInterceptor {

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (!HttpMethod.POST.matches(request.getMethod())) {
                return true;
            }
            Duration wait = rateLimiter.acquire(
                    "createCustomer:" + request.getRemoteAddr(), limit.requests(), limit.window());
            if (wait.isPositive()) {
                throw new RateLimitExceededException(Math.ceilDiv(wait.toMillis(), 1000L));
            }
            return true;
        }
    }
}
