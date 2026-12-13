package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.KycStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "customer")
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String externalId;

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private String nationality;

    @Embedded
    private CustomerAddress address;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycStatus kycStatus = KycStatus.PENDING;

    /** The API contract starts versions at 1. Hibernate increments it on every update. */
    @Version
    @Column(nullable = false)
    private long version = 1;

    @Column(nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Customer() {
    }

    static Customer from(CreateCustomerRequest request, OffsetDateTime createdAt) {
        Customer customer = new Customer();
        customer.externalId = request.getExternalId();
        customer.firstName = request.getFirstName();
        customer.lastName = request.getLastName();
        customer.email = request.getEmail();
        customer.phone = request.getPhone();
        customer.nationality = request.getNationality();
        customer.address = CustomerAddress.from(request.getAddress());
        customer.createdAt = createdAt;
        return customer;
    }

    public String getExternalId() {
        return externalId;
    }

    public KycStatus getKycStatus() {
        return kycStatus;
    }

    public long getVersion() {
        return version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
