package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.model.Address;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record CustomerAddress(
        @Column(name = "address_line1", nullable = false) String line1,
        @Column(name = "address_line2") String line2,
        @Column(name = "address_city", nullable = false) String city,
        @Column(name = "address_state") String state,
        @Column(name = "address_postal_code") String postalCode,
        @Column(name = "address_country", nullable = false) String country) {

    static CustomerAddress from(Address address) {
        return new CustomerAddress(address.getLine1(), address.getLine2(), address.getCity(), address.getState(),
                address.getPostalCode(), address.getCountry());
    }
}
