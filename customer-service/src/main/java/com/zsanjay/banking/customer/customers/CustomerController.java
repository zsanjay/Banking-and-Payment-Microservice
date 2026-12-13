package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.CustomerApi;
import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
public class CustomerController implements CustomerApi {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    /** The request id is handled for every request by RequestIdFilter. */
    @Override
    public ResponseEntity<CustomerResponse> createCustomer(
            CreateCustomerRequest request, UUID requestId, String idempotencyKey) {
        CustomerResponse customer = customerService.create(idempotencyKey, request);
        return ResponseEntity.created(URI.create(PATH_CREATE_CUSTOMER + "/" + customer.getExternalId())).body(customer);
    }
}
