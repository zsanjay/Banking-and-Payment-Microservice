package com.zsanjay.banking.customer.kyc;

import com.zsanjay.banking.customer.entity.KycStatusChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface KycStatusChangeRepository extends JpaRepository<KycStatusChange, UUID> {
}
