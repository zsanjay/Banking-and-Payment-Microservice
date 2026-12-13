package com.zsanjay.banking.customer.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, IdempotencyRecord.Key> {

    /**
     * Returns 1 if the key was free and 0 if it is taken, waiting for a concurrent request that holds it. This is
     * native SQL because a failed save() would abort the transaction, and the original response could not be read.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO idempotency_record (operation, idempotency_key, request_hash)
            VALUES (:operation, :idempotencyKey, :requestHash)
            ON CONFLICT DO NOTHING
            """)
    int claim(String operation, String idempotencyKey, String requestHash);
}
