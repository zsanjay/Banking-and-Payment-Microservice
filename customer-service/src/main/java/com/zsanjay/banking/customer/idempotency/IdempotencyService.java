package com.zsanjay.banking.customer.idempotency;

import com.zsanjay.banking.customer.error.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Runs an operation at most once per key. The claim, the business write and the stored response share the caller's
 * transaction: a failure releases the key, and a concurrent duplicate waits on the primary key, then replays.
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository records;
    private final JsonMapper json;

    public IdempotencyService(IdempotencyRecordRepository records, JsonMapper json) {
        this.records = records;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public <T> T execute(String operation, String key, Object request, Class<T> responseType, Supplier<T> action) {
        String hash = sha256(json.writeValueAsString(request));
        boolean claimed = records.claim(operation, key, hash) == 1;
        IdempotencyRecord record = records.findById(new IdempotencyRecord.Key(operation, key)).orElseThrow();
        if (!claimed) {
            if (!record.getRequestHash().equals(hash)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This idempotency key was already used with a different request");
            }
            return json.readValue(record.getResponseBody(), responseType);
        }
        T response = action.get();
        record.complete(json.writeValueAsString(response));
        return response;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
