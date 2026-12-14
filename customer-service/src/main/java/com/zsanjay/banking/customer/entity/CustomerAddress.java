package com.zsanjay.banking.customer.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.zsanjay.banking.customer.api.model.Address;

/** Stored as JSON text. Renaming a component makes stored addresses unreadable without a migration. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CustomerAddress(
        String line1, String line2, String city, String state, String postalCode, String country) {

    static CustomerAddress from(Address address) {
        return new CustomerAddress(address.getLine1(), address.getLine2(), address.getCity(), address.getState(),
                address.getPostalCode(), address.getCountry());
    }
}
