package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByExternalId(String externalId);

    boolean existsByExternalId(String externalId);

    /** Uses lower() to match the unique index on lower(email). IgnoreCase in a method name would use upper(). */
    @Query("SELECT count(c) > 0 FROM Customer c WHERE lower(c.email) = lower(:email)")
    boolean existsByEmail(String email);
}
