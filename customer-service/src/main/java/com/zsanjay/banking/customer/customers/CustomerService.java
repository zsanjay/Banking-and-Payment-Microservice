package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.CustomerProperties;
import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.error.BusinessRuleException;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.idempotency.IdempotencyService;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final IdempotencyService idempotency;
    private final CustomerProperties properties;

    public CustomerService(
            CustomerRepository customers, IdempotencyService idempotency, CustomerProperties properties) {
        this.customers = customers;
        this.idempotency = idempotency;
        this.properties = properties;
    }

    /** The idempotency key is optional: without one, a retry gets a 409 rather than the original response. */
    @Transactional
    public CustomerResponse create(String idempotencyKey, CreateCustomerRequest request) {
        if (idempotencyKey == null) {
            return register(request);
        }
        return idempotency.execute(
                "createCustomer", idempotencyKey, request, CustomerResponse.class, () -> register(request));
    }

    private CustomerResponse register(CreateCustomerRequest request) {
        if (!properties.supportedNationalities().contains(request.getNationality())) {
            throw new BusinessRuleException("UNSUPPORTED_NATIONALITY", "This nationality is not supported");
        }
        // PostgreSQL keeps microseconds, so return exactly what is stored.
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        Customer customer = save(Customer.from(request, createdAt));
        return new CustomerResponse(
                customer.getExternalId(), customer.getKycStatus(), customer.getVersion(), customer.getCreatedAt());
    }

    /** Flushes at once, so that a duplicate is reported here and not when the transaction commits. */
    private Customer save(Customer customer) {
        try {
            return customers.saveAndFlush(customer);
        } catch (DataIntegrityViolationException e) {
            String constraint = e.getCause() instanceof ConstraintViolationException c ? c.getConstraintName() : null;
            if ("uq_customer_email".equals(constraint)) {
                throw new ConflictException("EMAIL_ALREADY_EXISTS", "A customer with this email already exists");
            }
            if ("uq_customer_external_id".equals(constraint)) {
                throw new ConflictException(
                        "EXTERNAL_ID_ALREADY_EXISTS", "A customer with this externalId already exists");
            }
            throw e;
        }
    }
}
