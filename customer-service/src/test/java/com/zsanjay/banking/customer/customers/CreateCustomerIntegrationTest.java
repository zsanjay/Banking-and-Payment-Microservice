package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.model.Address;
import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.error.BusinessRuleException;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.ratelimit.RateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs against real PostgreSQL and Redis. */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@Testcontainers(disabledWithoutDocker = true)
class CreateCustomerIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @Autowired
    private CustomerService customerService;

    @Autowired
    private RateLimiter rateLimiter;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE customer, idempotency_record").update();
    }

    private static CreateCustomerRequest request(String email, String externalId) {
        return new CreateCustomerRequest("Asha", "Rao", email, externalId, "+971501234567", "AE",
                new Address("12 Palm Street", "Dubai", "AE").line2("Apartment 4"));
    }

    private long customerCount() {
        return jdbc.sql("SELECT count(*) FROM customer").query(Long.class).single();
    }

    @Test
    void storesTheCustomer() {
        CustomerResponse response = customerService.create(null, request("asha@example.com", "CRM-1"));

        assertThat(response.getKycStatus()).isEqualTo(KycStatus.PENDING);
        assertThat(response.getVersion()).isEqualTo(1);
        var row = jdbc.sql("SELECT * FROM customer").query().singleRow();
        assertThat(row).containsEntry("external_id", "CRM-1").containsEntry("first_name", "Asha")
                .containsEntry("last_name", "Rao").containsEntry("email", "asha@example.com")
                .containsEntry("phone", "+971501234567").containsEntry("nationality", "AE")
                .containsEntry("address_line1", "12 Palm Street").containsEntry("address_line2", "Apartment 4")
                .containsEntry("address_city", "Dubai").containsEntry("address_state", null)
                .containsEntry("address_country", "AE").containsEntry("kyc_status", "PENDING")
                .containsEntry("version", 1L);
        assertThat(jdbc.sql("SELECT created_at FROM customer").query(OffsetDateTime.class).single())
                .isEqualTo(response.getCreatedAt());
    }

    @Test
    void rejectsDuplicateEmailIgnoringCaseWithoutLoggingIt(CapturedOutput output) {
        customerService.create(null, request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> customerService.create(null, request("ASHA@example.com", "CRM-2")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EMAIL_ALREADY_EXISTS"));
        assertThat(customerCount()).isEqualTo(1);
        assertThat(output.getAll()).doesNotContainIgnoringCase("asha@example.com");
    }

    @Test
    void rejectsDuplicateExternalId() {
        customerService.create(null, request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> customerService.create(null, request("other@example.com", "CRM-1")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EXTERNAL_ID_ALREADY_EXISTS"));
    }

    @Test
    void rejectsUnsupportedNationalityAndFreesTheKey() {
        CreateCustomerRequest request = request("asha@example.com", "CRM-1").nationality("ZZ");

        assertThatThrownBy(() -> customerService.create("key-12345", request))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo("UNSUPPORTED_NATIONALITY"));
        assertThat(customerCount()).isZero();

        customerService.create("key-12345", request.nationality("AE"));
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void replaysTheOriginalResponseForTheSameKey() {
        CustomerResponse first = customerService.create("key-12345", request("asha@example.com", "CRM-1"));
        CustomerResponse second = customerService.create("key-12345", request("asha@example.com", "CRM-1"));

        assertThat(second).isEqualTo(first);
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void rejectsTheSameKeyWithAnotherBody() {
        customerService.create("key-12345", request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> customerService.create("key-12345", request("other@example.com", "CRM-2")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void concurrentRequestsWithOneKeyCreateOneCustomer() throws Exception {
        Set<CustomerResponse> responses = new HashSet<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            List<Future<CustomerResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(
                        () -> customerService.create("key-12345", request("asha@example.com", "CRM-1"))));
            }
            for (Future<CustomerResponse> future : futures) {
                responses.add(future.get());
            }
        }
        assertThat(responses).hasSize(1);
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void countsConcurrentRequestsExactly() throws Exception {
        List<Future<Duration>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 100; i++) {
                futures.add(executor.submit(() -> rateLimiter.acquire("busy", 20, Duration.ofMinutes(1))));
            }
        }
        long allowed = 0;
        for (Future<Duration> future : futures) {
            allowed += future.get().isZero() ? 1 : 0;
        }
        assertThat(allowed).isEqualTo(20);
    }

    @Test
    void limitsRequestsPerCallerUntilTheWindowEnds() throws Exception {
        Duration window = Duration.ofMillis(500);
        assertThat(rateLimiter.acquire("a", 2, window)).isZero();
        assertThat(rateLimiter.acquire("a", 2, window)).isZero();
        Duration wait = rateLimiter.acquire("a", 2, window);
        assertThat(wait).isPositive().isLessThanOrEqualTo(window);
        assertThat(rateLimiter.acquire("b", 2, window)).isZero();

        Thread.sleep(wait.plusMillis(50));
        assertThat(rateLimiter.acquire("a", 2, window)).isZero();
    }
}
