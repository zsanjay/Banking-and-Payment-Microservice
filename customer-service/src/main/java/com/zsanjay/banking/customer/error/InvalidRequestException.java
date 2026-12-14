package com.zsanjay.banking.customer.error;

/** The request breaks a rule that the generated validation cannot check. Mapped to 400. The message is shown to clients. */
public class InvalidRequestException extends RuntimeException {

    private final String code;

    public InvalidRequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
