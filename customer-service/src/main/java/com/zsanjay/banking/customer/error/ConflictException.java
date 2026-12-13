package com.zsanjay.banking.customer.error;

/** The request is valid but clashes with current state. Mapped to 409. The message is shown to clients. */
public class ConflictException extends RuntimeException {

    private final String code;

    public ConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
