package com.zsanjay.banking.customer.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import tools.jackson.databind.json.JsonMapper;

@Converter
class CustomerAddressConverter implements AttributeConverter<CustomerAddress, String> {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Override
    public String convertToDatabaseColumn(CustomerAddress address) {
        return address == null ? null : JSON.writeValueAsString(address);
    }

    @Override
    public CustomerAddress convertToEntityAttribute(String json) {
        return json == null ? null : JSON.readValue(json, CustomerAddress.class);
    }
}
