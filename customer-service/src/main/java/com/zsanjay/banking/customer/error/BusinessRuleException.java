package com.zsanjay.banking.customer.error;

/** The request is well formed but breaks a business rule. Mapped to 422. The message is shown to clients. */
public class BusinessRuleException extends RuntimeException {

    private final String code;

    public BusinessRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
