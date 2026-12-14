package com.zsanjay.banking.customer.kyc;

import com.zsanjay.banking.customer.api.model.ChangeKycStatusRequest;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.customers.CustomerService;
import com.zsanjay.banking.customer.entity.Customer;
import com.zsanjay.banking.customer.entity.KycStatusChange;
import com.zsanjay.banking.customer.error.InvalidRequestException;
import com.zsanjay.banking.customer.security.CurrentCaller;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

@Service
public class KycService {

    private static final Map<KycStatus, Set<KycStatus>> ALLOWED_TRANSITIONS = Map.of(
            KycStatus.PENDING, Set.of(KycStatus.VERIFIED, KycStatus.REJECTED),
            KycStatus.VERIFIED, Set.of(KycStatus.PENDING),
            KycStatus.REJECTED, Set.of(KycStatus.PENDING));

    private final CustomerService customers;
    private final KycStatusChangeRepository changes;
    private final KycStatusNotifier notifier;
    private final TransactionTemplate transaction;

    KycService(CustomerService customers, KycStatusChangeRepository changes, KycStatusNotifier notifier,
               TransactionTemplate transaction) {
        this.customers = customers;
        this.changes = changes;
        this.notifier = notifier;
        this.transaction = transaction;
    }

    /**
     * Returns the customer's new version. Deliberately not @Transactional: a slow receiver would hold a database
     * connection. The version is therefore checked again when saving. If the customer changed in between, the caller
     * gets a 409 although the receiver was notified, so the receiver must treat this service as the source of truth.
     */
    public long changeStatus(String externalId, long expectedVersion, ChangeKycStatusRequest request) {
        KycStatus previous = customers.findAtVersion(externalId, expectedVersion).getKycStatus();
        KycStatus next = request.getKycStatus();
        if (!ALLOWED_TRANSITIONS.get(previous).contains(next)) {
            throw new InvalidRequestException("INVALID_TRANSITION",
                    "The KYC status cannot change from " + previous + " to " + next);
        }
        notifier.send(KycStatusNotification.of(externalId, previous, next, expectedVersion + 1));
        return transaction.execute(status -> {
            Customer customer = customers.changeKycStatus(externalId, expectedVersion, next);
            changes.save(new KycStatusChange(customer.getId(), customer.getVersion(), previous, next,
                    request.getReason(), CurrentCaller.id(), OffsetDateTime.now(ZoneOffset.UTC)));
            return customer.getVersion().longValue();
        });
    }
}
