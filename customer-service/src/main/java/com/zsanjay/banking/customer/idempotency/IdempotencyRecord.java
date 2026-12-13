package com.zsanjay.banking.customer.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Created by {@link IdempotencyRecordRepository#claim}, then completed with the response in the same transaction. */
@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    @Embeddable
    public record Key(
            @Column(name = "operation") String operation,
            @Column(name = "idempotency_key") String idempotencyKey) {
    }

    @EmbeddedId
    private Key id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 64)
    private String requestHash;

    private String responseBody;

    protected IdempotencyRecord() {
    }

    public String getRequestHash() {
        return requestHash;
    }

    public String getResponseBody() {
        return responseBody;
    }

    void complete(String responseBody) {
        this.responseBody = responseBody;
    }
}
