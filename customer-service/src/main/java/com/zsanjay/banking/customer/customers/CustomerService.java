package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerDetailsResponse;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.api.model.UpdateCustomerRequest;
import com.zsanjay.banking.customer.entity.Customer;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.error.InvalidRequestException;
import com.zsanjay.banking.customer.error.NotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;

@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final RequestFingerprint requestFingerprint;

    CustomerService(CustomerRepository customers, RequestFingerprint requestFingerprint) {
        this.customers = customers;
        this.requestFingerprint = requestFingerprint;
    }

    /**
     * Repeating a request returns the customer it created. Deliberately not @Transactional: after a duplicate,
     * PostgreSQL aborts the transaction, and the existing customer could not be read in it.
     */
    public CustomerResponse create(CreateCustomerRequest request) {
        String fingerprint = requestFingerprint.of(request);
        return customers.findByExternalId(request.getExternalId())
                .map(existing -> replay(existing, fingerprint))
                .orElseGet(() -> register(request, fingerprint));
    }

    @Transactional(readOnly = true)
    public CustomerDetailsResponse get(String externalId) {
        return details(find(externalId));
    }

    /** Applies the update only if the customer still has the expected version, so no other update is overwritten. */
    @Transactional
    public CustomerDetailsResponse update(String externalId, long expectedVersion, UpdateCustomerRequest request) {
        if (request.equals(new UpdateCustomerRequest())) {
            throw new InvalidRequestException("VALIDATION_FAILED", "At least one updatable field is required");
        }
        Customer customer = findAtVersion(externalId, expectedVersion);
        customer.update(request);
        return details(save(customer));
    }

    /** Checks only the version. The caller decides whether the change is allowed, and records it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Customer changeKycStatus(String externalId, long expectedVersion, KycStatus kycStatus) {
        Customer customer = findAtVersion(externalId, expectedVersion);
        customer.setKycStatus(kycStatus);
        return save(customer);
    }

    @Transactional(readOnly = true)
    public Customer findAtVersion(String externalId, long expectedVersion) {
        Customer customer = find(externalId);
        if (customer.getVersion() != expectedVersion) {
            throw versionMismatch();
        }
        return customer;
    }

    @Transactional(readOnly = true)
    public boolean existsByExternalId(String externalId) {
        return customers.existsByExternalId(externalId);
    }

    /** Ignores case, like the uniqueness of emails. */
    @Transactional(readOnly = true)
    public boolean existsByEmail(String email) {
        return customers.existsByEmail(email);
    }

    private Customer find(String externalId) {
        return customers.findByExternalId(externalId).orElseThrow(
                () -> new NotFoundException("CUSTOMER_NOT_FOUND", "No customer has this externalId"));
    }

    private static CustomerDetailsResponse details(Customer customer) {
        return new CustomerDetailsResponse(
                customer.getExternalId(), customer.getFirstName(), customer.getLastName(),
                customer.getEmail(), customer.getKycStatus(), customer.getVersion().longValue());
    }

    private static ConflictException versionMismatch() {
        return new ConflictException(
                "VERSION_MISMATCH", "The customer has changed. Fetch it again and retry with its current version");
    }

    private CustomerResponse register(CreateCustomerRequest request, String fingerprint) {
        try {
            return response(save(Customer.from(request, fingerprint)));
        } catch (ConflictException e) {
            // The same request may have been sent twice at once. If so, the other one has created the customer.
            return customers.findByExternalId(request.getExternalId())
                    .map(existing -> replay(existing, fingerprint))
                    .orElseThrow(() -> e);
        }
    }

    private static CustomerResponse replay(Customer existing, String fingerprint) {
        if (!existing.getRequestFingerprint().equals(fingerprint)) {
            throw externalIdTaken();
        }
        return response(existing);
    }

    private static CustomerResponse response(Customer customer) {
        return new CustomerResponse(customer.getExternalId(), customer.getKycStatus(),
                customer.getVersion().longValue(), customer.getCreatedAt().atOffset(ZoneOffset.UTC));
    }

    private static ConflictException externalIdTaken() {
        return new ConflictException("EXTERNAL_ID_ALREADY_EXISTS", "A customer with this externalId already exists");
    }

    /** Flushes at once, so that a conflict is reported here and not when the transaction commits. */
    private Customer save(Customer customer) {
        try {
            return customers.saveAndFlush(customer);
        } catch (OptimisticLockingFailureException e) {
            // Another request updated the customer after it was read.
            throw versionMismatch();
        } catch (DataIntegrityViolationException e) {
            String constraint = e.getCause() instanceof ConstraintViolationException c ? c.getConstraintName() : null;
            if ("uniq_customers_email".equals(constraint)) {
                throw new ConflictException("EMAIL_ALREADY_EXISTS", "A customer with this email already exists");
            }
            if ("uniq_customer_external_id".equals(constraint)) {
                throw externalIdTaken();
            }
            throw e;
        }
    }
}
