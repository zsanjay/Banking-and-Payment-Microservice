package com.zsanjay.banking.customer.error;

/** The resource in the path does not exist. Mapped to 404. The message is shown to clients. */
public class NotFoundException extends RuntimeException {

    private final String code;

    public NotFoundException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
