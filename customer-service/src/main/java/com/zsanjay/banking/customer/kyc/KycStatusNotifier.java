package com.zsanjay.banking.customer.kyc;

import com.zsanjay.banking.customer.CustomerProperties;
import com.zsanjay.banking.customer.error.UpstreamException;
import com.zsanjay.banking.customer.requestid.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;

/** Tells another system about a KYC change. Any 2xx answer is success; everything else is a 502 for our caller. */
@Component
class KycStatusNotifier {

    private final RestClient client;
    private final CustomerProperties.KycNotification properties;

    KycStatusNotifier(CustomerProperties properties) {
        this.properties = properties.kycNotification();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(this.properties.connectTimeout()).build());
        requests.setReadTimeout(this.properties.readTimeout());
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    void send(KycStatusNotification notification) {
        HttpStatusCode status;
        try {
            status = client.post()
                    .uri(properties.url())
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
                        if (requestId != null) {
                            headers.set(RequestIdFilter.HEADER, requestId);
                        }
                    })
                    .body(notification)
                    .retrieve()
                    .toBodilessEntity()
                    .getStatusCode();
        } catch (RestClientException e) {
            throw failure(e);
        }
        if (!status.is2xxSuccessful()) {
            throw failure(new IllegalStateException("Unexpected status " + status));
        }
    }

    private static UpstreamException failure(Exception cause) {
        return new UpstreamException("UPSTREAM_FAILURE",
                "A system that must be told about this change did not accept it. The KYC status was not changed", cause);
    }
}
