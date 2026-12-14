package com.zsanjay.banking.customer.kyc;

import com.zsanjay.banking.customer.api.model.KycStatus;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Sent to the other system. The reason is left out, because it is free text that may hold personal data.
 *
 * @param eventId the same when a failed change is retried, so that the receiver can ignore a repeat
 * @param version the version the customer gets once the change is saved
 */
record KycStatusNotification(
        UUID eventId, String externalId, KycStatus previousStatus, KycStatus kycStatus, long version) {

    static KycStatusNotification of(String externalId, KycStatus previousStatus, KycStatus kycStatus, long version) {
        String identity = externalId + ":" + version + ":" + kycStatus;
        UUID eventId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
        return new KycStatusNotification(eventId, externalId, previousStatus, kycStatus, version);
    }
}
