package com.zsanjay.banking.customer.error;

/** A system this request depends on failed. Mapped to 502. Clients see the message, the cause is only logged. */
public class UpstreamException extends RuntimeException {

    private final String code;

    public UpstreamException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
