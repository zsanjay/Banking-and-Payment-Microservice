package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.CustomerApi;
import com.zsanjay.banking.customer.api.model.ChangeKycStatusRequest;
import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerDetailsResponse;
import com.zsanjay.banking.customer.api.model.CustomerExistsResponse;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.UpdateCustomerRequest;
import com.zsanjay.banking.customer.kyc.KycService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
public class CustomerController implements CustomerApi {

    private final CustomerService customerService;
    private final KycService kycService;

    public CustomerController(CustomerService customerService, KycService kycService) {
        this.customerService = customerService;
        this.kycService = kycService;
    }

    /** The request id is handled for every request by RequestIdFilter. */
    @Override
    public ResponseEntity<CustomerResponse> createCustomer(
            CreateCustomerRequest request, UUID requestId) {
        CustomerResponse customer = customerService.create(request);
        return ResponseEntity.created(URI.create(PATH_CREATE_CUSTOMER + "/" + customer.getExternalId())).body(customer);
    }

    /** The ETag and If-None-Match are handled for all customer GET requests by EtagConfiguration. */
    @Override
    public ResponseEntity<CustomerDetailsResponse> getCustomer(
            String externalId, UUID requestId, String ifNoneMatch) {
        return ResponseEntity.ok(customerService.get(externalId));
    }

    @Override
    public ResponseEntity<CustomerDetailsResponse> updateCustomer(
            String externalId, String ifMatch, UpdateCustomerRequest request, UUID requestId) {
        CustomerDetailsResponse customer = customerService.update(externalId, version(ifMatch), request);
        return ResponseEntity.ok().eTag(eTag(customer.getVersion())).body(customer);
    }

    @Override
    public ResponseEntity<Void> changeKycStatus(
            String externalId, String ifMatch, ChangeKycStatusRequest request, UUID requestId) {
        long newVersion = kycService.changeStatus(externalId, version(ifMatch), request);
        return ResponseEntity.noContent().eTag(eTag(newVersion)).build();
    }

    @Override
    public ResponseEntity<CustomerExistsResponse> customerExistsByExternalId(
            String externalId, UUID requestId, String ifNoneMatch) {
        return ResponseEntity.ok(new CustomerExistsResponse(customerService.existsByExternalId(externalId)));
    }

    @Override
    public ResponseEntity<CustomerExistsResponse> customerExistsByEmail(
            String email, UUID requestId, String ifNoneMatch) {
        return ResponseEntity.ok(new CustomerExistsResponse(customerService.existsByEmail(email)));
    }

    /** If-Match is a quoted number, as validated by the contract. */
    private static long version(String ifMatch) {
        return Long.parseLong(ifMatch.substring(1, ifMatch.length() - 1));
    }

    private static String eTag(long version) {
        return "\"" + version + "\"";
    }
}
