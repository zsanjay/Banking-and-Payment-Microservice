package com.zsanjay.banking.customer.etag;

import com.zsanjay.banking.customer.api.CustomerApi;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

@Configuration
public class EtagConfiguration {

    /**
     * Adds an ETag, a hash of the body, to successful GET responses and answers a matching If-None-Match with 304.
     * It must run after the security filters: they add Cache-Control no-store, which would make this filter do nothing.
     */
    @Bean
    FilterRegistrationBean<ShallowEtagHeaderFilter> customerEtagFilter() {
        FilterRegistrationBean<ShallowEtagHeaderFilter> registration =
                new FilterRegistrationBean<>(new ShallowEtagHeaderFilter());
        registration.addUrlPatterns(CustomerApi.PATH_CREATE_CUSTOMER + "/*");
        registration.setOrder(Ordered.LOWEST_PRECEDENCE);
        return registration;
    }
}
