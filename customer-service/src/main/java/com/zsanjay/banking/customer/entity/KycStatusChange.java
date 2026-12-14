package com.zsanjay.banking.customer.entity;

import com.zsanjay.banking.customer.api.model.KycStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One entry of the KYC audit trail. */
@Entity
@Immutable
@Table(name = "kyc_status_change")
public class KycStatusChange {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private Long customerId;

    /** The customer's version after the change. */
    @Column(nullable = false)
    private Integer customerVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycStatus newStatus;

    @Column(nullable = false)
    private String reason;

    @Column(nullable = false)
    private String changedBy;

    @Column(nullable = false)
    private OffsetDateTime changedAt;

    protected KycStatusChange() {
    }

    public KycStatusChange(Long customerId, Integer customerVersion, KycStatus previousStatus, KycStatus newStatus,
                           String reason, String changedBy, OffsetDateTime changedAt) {
        this.customerId = customerId;
        this.customerVersion = customerVersion;
        this.previousStatus = previousStatus;
        this.newStatus = newStatus;
        this.reason = reason;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }
}
