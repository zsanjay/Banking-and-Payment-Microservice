package com.zsanjay.banking.customer.entity;

import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.api.model.UpdateCustomerRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** The design is described in DBSchema.txt. */
@Entity
@Table(name = "customers")
public class Customer implements Persistable<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The API contract starts versions at 1. Hibernate increments it on every update. */
    @Version
    @Column(nullable = false)
    private Integer version = 1;

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    @Column(nullable = false)
    private String email;

    private String phone;

    @Convert(converter = CustomerAddressConverter.class)
    @Column(nullable = false)
    private CustomerAddress address;

    @Column(nullable = false, updatable = false)
    private String externalId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycStatus kycStatus = KycStatus.PENDING;

    @Column(nullable = false)
    private Boolean active = true;

    /** Identifies the request that created the customer, so that a repeat is told apart from a conflict. */
    @Column(nullable = false, updatable = false)
    private String requestFingerprint;

    /** UTC. */
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** UTC. */
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected Customer() {
    }

    public static Customer from(CreateCustomerRequest request, String requestFingerprint) {
        Customer customer = new Customer();
        customer.firstName = request.getFirstName();
        customer.lastName = request.getLastName();
        customer.email = request.getEmail();
        customer.phone = request.getPhone();
        customer.address = CustomerAddress.from(request.getAddress());
        customer.externalId = request.getExternalId();
        customer.requestFingerprint = requestFingerprint;
        return customer;
    }

    /** Null fields stay unchanged. Hibernate increments the version if anything differs. */
    public void update(UpdateCustomerRequest request) {
        if (request.getFirstName() != null) {
            firstName = request.getFirstName();
        }
        if (request.getLastName() != null) {
            lastName = request.getLastName();
        }
        if (request.getEmail() != null) {
            email = request.getEmail();
        }
        if (request.getPhone() != null) {
            phone = request.getPhone();
        }
        if (request.getAddress() != null) {
            address = CustomerAddress.from(request.getAddress());
        }
    }

    public void setKycStatus(KycStatus kycStatus) {
        this.kycStatus = kycStatus;
    }

    @PrePersist
    void onCreate() {
        createdAt = now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = now();
    }

    /** PostgreSQL keeps microseconds, so the entity holds exactly what is stored. */
    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    public Long getId() {
        return id;
    }

    /** Without this, Spring Data would take the preset version to mean that the customer is already stored. */
    @Override
    public boolean isNew() {
        return id == null;
    }

    public Integer getVersion() {
        return version;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getEmail() {
        return email;
    }

    public String getExternalId() {
        return externalId;
    }

    public KycStatus getKycStatus() {
        return kycStatus;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
