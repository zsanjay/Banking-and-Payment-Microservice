package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.api.model.Address;
import com.zsanjay.banking.customer.api.model.ChangeKycStatusRequest;
import com.zsanjay.banking.customer.api.model.CreateCustomerRequest;
import com.zsanjay.banking.customer.api.model.CustomerDetailsResponse;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.api.model.UpdateCustomerRequest;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.error.InvalidRequestException;
import com.zsanjay.banking.customer.error.NotFoundException;
import com.zsanjay.banking.customer.error.UpstreamException;
import com.zsanjay.banking.customer.kyc.KycService;
import com.zsanjay.banking.customer.ratelimit.RateLimiter;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Runs against real PostgreSQL and Redis. */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@Testcontainers(disabledWithoutDocker = true)
class CustomerServiceIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    /** Stands in for the system that is notified of KYC changes. */
    static final HttpServer RECEIVER = startReceiver();
    static volatile HttpHandler receiverBehaviour;
    static final List<String> NOTIFICATIONS = new CopyOnWriteArrayList<>();

    private static HttpServer startReceiver() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/kyc", exchange -> {
                NOTIFICATIONS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                receiverBehaviour.handle(exchange);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void receiver(DynamicPropertyRegistry registry) {
        registry.add("customer.kyc-notification.url",
                () -> "http://localhost:" + RECEIVER.getAddress().getPort() + "/kyc");
        registry.add("customer.kyc-notification.read-timeout", () -> "500ms");
    }

    @AfterAll
    static void stopReceiver() {
        RECEIVER.stop(0);
    }

    @Autowired
    private KycService kycService;

    @Autowired
    private CustomerService customerService;

    @Autowired
    private RateLimiter rateLimiter;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void clean() {
        NOTIFICATIONS.clear();
        receiverBehaviour = exchange -> exchange.sendResponseHeaders(202, -1);
        jdbc.sql("TRUNCATE customers, kyc_status_change").update();
    }

    private static CreateCustomerRequest request(String email, String externalId) {
        return new CreateCustomerRequest("Asha", "Rao", email, externalId, "+971501234567",
                new Address("12 Palm Street", "Dubai", "AE").line2("Apartment 4"));
    }

    private long customerCount() {
        return jdbc.sql("SELECT count(*) FROM customers").query(Long.class).single();
    }

    @Test
    void rejectsDuplicateEmailIgnoringCaseWithoutLoggingIt(CapturedOutput output) {
        customerService.create(request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> customerService.create(request("ASHA@example.com", "CRM-2")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EMAIL_ALREADY_EXISTS"));
        assertThat(customerCount()).isEqualTo(1);
        assertThat(output.getAll()).doesNotContainIgnoringCase("asha@example.com");
    }

    @Test
    void rejectsDuplicateExternalId() {
        customerService.create(request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> customerService.create(request("other@example.com", "CRM-1")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EXTERNAL_ID_ALREADY_EXISTS"));
    }

    @Test
    void findsTheCustomerByExternalId() {
        customerService.create(request("asha@example.com", "CRM-1"));
        customerService.create(request("other@example.com", "CRM-2"));

        assertThat(customerService.get("CRM-1")).isEqualTo(new CustomerDetailsResponse(
                "CRM-1", "Asha", "Rao", "asha@example.com", KycStatus.PENDING, 1L));
        assertThatThrownBy(() -> customerService.get("CRM-3"))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.getCode()).isEqualTo("CUSTOMER_NOT_FOUND"));
    }

    @Test
    void findsExistingCustomersOnly() {
        customerService.create(request("Asha+bank@example.com", "CRM-1"));

        assertThat(customerService.existsByExternalId("CRM-1")).isTrue();
        assertThat(customerService.existsByExternalId("CRM-2")).isFalse();
        assertThat(customerService.existsByEmail("aSHA+bank@example.com")).isTrue();
        assertThat(customerService.existsByEmail("asha@example.com")).isFalse();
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

    @Test
    void updatesOnlyTheSuppliedFields() {
        customerService.create(request("asha@example.com", "CRM-1"));

        CustomerDetailsResponse updated = customerService.update("CRM-1", 1, new UpdateCustomerRequest()
                .phone("+971509999999").address(new Address("1 Main Street", "Abu Dhabi", "AE")));

        assertThat(updated.getVersion()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT * FROM customers").query().singleRow())
                .containsEntry("phone", "+971509999999")
                .containsEntry("address", "{\"line1\":\"1 Main Street\",\"city\":\"Abu Dhabi\",\"country\":\"AE\"}")
                .containsEntry("first_name", "Asha").containsEntry("last_name", "Rao")
                .containsEntry("email", "asha@example.com").containsEntry("version", 2);
        assertThat(customerService.update("CRM-1", 2, new UpdateCustomerRequest()
                .firstName("Asha Devi").lastName("Nair").email("ASHA@example.com")))
                .isEqualTo(new CustomerDetailsResponse(
                        "CRM-1", "Asha Devi", "Nair", "ASHA@example.com", KycStatus.PENDING, 3L));
    }

    @Test
    void updateWithSameValuesKeepsTheVersion() {
        customerService.create(request("asha@example.com", "CRM-1"));

        assertThat(customerService.update("CRM-1", 1, new UpdateCustomerRequest().phone("+971501234567")).getVersion())
                .isEqualTo(1);
    }

    @Test
    void rejectsUpdates() {
        customerService.create(request("asha@example.com", "CRM-1"));
        customerService.create(request("other@example.com", "CRM-2"));
        UpdateCustomerRequest phone = new UpdateCustomerRequest().phone("+971509999999");

        assertThatThrownBy(() -> customerService.update("CRM-3", 1, phone)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> customerService.update("CRM-1", 1, new UpdateCustomerRequest()))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> customerService.update("CRM-1", 2, phone))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("VERSION_MISMATCH"));
        assertThatThrownBy(() -> customerService.update(
                "CRM-1", 1, new UpdateCustomerRequest().email("OTHER@example.com")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EMAIL_ALREADY_EXISTS"));
        assertThat(customerService.get("CRM-1").getVersion()).isEqualTo(1);
    }

    @Test
    void onlyOneOfSeveralConcurrentUpdatesWins() throws Exception {
        customerService.create(request("asha@example.com", "CRM-1"));
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                String phone = "+97150000000" + i;
                futures.add(executor.submit(() -> {
                    start.await();
                    try {
                        customerService.update("CRM-1", 1, new UpdateCustomerRequest().phone(phone));
                        return "UPDATED";
                    } catch (ConflictException e) {
                        return e.getCode();
                    }
                }));
            }
            start.countDown();
        }
        List<String> results = new ArrayList<>();
        for (Future<String> future : futures) {
            results.add(future.get());
        }
        assertThat(results).containsOnly("UPDATED", "VERSION_MISMATCH").containsOnlyOnce("UPDATED");
        assertThat(customerService.get("CRM-1").getVersion()).isEqualTo(2);
    }

    private static ChangeKycStatusRequest kyc(KycStatus status, String reason) {
        return new ChangeKycStatusRequest(status, reason);
    }

    private void assertKycUnchanged(long version) {
        CustomerDetailsResponse customer = customerService.get("CRM-1");
        assertThat(customer.getKycStatus()).isEqualTo(KycStatus.PENDING);
        assertThat(customer.getVersion()).isEqualTo(version);
        assertThat(jdbc.sql("SELECT count(*) FROM kyc_status_change").query(Long.class).single()).isZero();
    }

    @Test
    void changesKycStatusNotifiesAndKeepsHistory() {
        customerService.create(request("asha@example.com", "CRM-1"));
        try {
            SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("officer-1", null));
            assertThat(kycService.changeStatus("CRM-1", 1, kyc(KycStatus.VERIFIED, "ID matched"))).isEqualTo(2);
            assertThat(kycService.changeStatus("CRM-1", 2, kyc(KycStatus.PENDING, "ID expired"))).isEqualTo(3);
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(customerService.get("CRM-1").getVersion()).isEqualTo(3);
        assertThat(NOTIFICATIONS).hasSize(2);
        assertThat(NOTIFICATIONS.getFirst())
                .contains("\"externalId\":\"CRM-1\"", "\"previousStatus\":\"PENDING\"", "\"kycStatus\":\"VERIFIED\"",
                        "\"version\":2", "\"eventId\":")
                .doesNotContain("ID matched");
        var history = jdbc.sql("SELECT * FROM kyc_status_change ORDER BY customer_version").query().listOfRows();
        assertThat(history).hasSize(2);
        assertThat(history.getFirst()).containsEntry("previous_status", "PENDING").containsEntry("new_status", "VERIFIED")
                .containsEntry("reason", "ID matched").containsEntry("changed_by", "officer-1")
                .containsEntry("customer_version", 2);
        assertThat(history.getLast()).containsEntry("new_status", "PENDING").containsEntry("reason", "ID expired");
    }

    @Test
    void refusesInvalidKycChangesWithoutNotifying() {
        customerService.create(request("asha@example.com", "CRM-1"));

        assertThatThrownBy(() -> kycService.changeStatus("CRM-1", 1, kyc(KycStatus.PENDING, "Again")))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.getCode()).isEqualTo("INVALID_TRANSITION"));
        assertThatThrownBy(() -> kycService.changeStatus("CRM-1", 2, kyc(KycStatus.VERIFIED, "ID matched")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> kycService.changeStatus("CRM-9", 1, kyc(KycStatus.VERIFIED, "ID matched")))
                .isInstanceOf(NotFoundException.class);
        assertThat(NOTIFICATIONS).isEmpty();
        assertKycUnchanged(1);

        kycService.changeStatus("CRM-1", 1, kyc(KycStatus.REJECTED, "No match"));
        assertThatThrownBy(() -> kycService.changeStatus("CRM-1", 2, kyc(KycStatus.VERIFIED, "ID matched")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void keepsKycStatusWhenTheReceiverFailsAndRepeatsTheEventOnRetry() {
        customerService.create(request("asha@example.com", "CRM-1"));
        List<HttpHandler> failures = List.of(
                exchange -> exchange.sendResponseHeaders(500, -1),
                exchange -> exchange.sendResponseHeaders(302, -1),
                exchange -> {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
        for (HttpHandler failure : failures) {
            receiverBehaviour = failure;
            assertThatThrownBy(() -> kycService.changeStatus("CRM-1", 1, kyc(KycStatus.VERIFIED, "ID matched")))
                    .isInstanceOf(UpstreamException.class);
            assertKycUnchanged(1);
        }

        receiverBehaviour = exchange -> exchange.sendResponseHeaders(200, -1);
        assertThat(kycService.changeStatus("CRM-1", 1, kyc(KycStatus.VERIFIED, "ID matched"))).isEqualTo(2);
        assertThat(new HashSet<>(NOTIFICATIONS)).hasSize(1);
    }

    @Test
    void refusesKycChangeWhenTheCustomerChangesDuringTheNotification() {
        customerService.create(request("asha@example.com", "CRM-1"));
        receiverBehaviour = exchange -> {
            customerService.update("CRM-1", 1, new UpdateCustomerRequest().phone("+971509999999"));
            exchange.sendResponseHeaders(200, -1);
        };

        assertThatThrownBy(() -> kycService.changeStatus("CRM-1", 1, kyc(KycStatus.VERIFIED, "ID matched")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("VERSION_MISMATCH"));
        assertKycUnchanged(2);
    }

    @Test
    void storesTheCustomer() {
        CustomerResponse response = customerService.create(request("asha@example.com", "CRM-1"));

        assertThat(response.getKycStatus()).isEqualTo(KycStatus.PENDING);
        assertThat(response.getVersion()).isEqualTo(1);
        assertThat(response.getCreatedAt()).isCloseToUtcNow(within(1, ChronoUnit.MINUTES));
        Timestamp createdAt = Timestamp.valueOf(response.getCreatedAt().toLocalDateTime());
        var row = jdbc.sql("SELECT * FROM customers").query().singleRow();
        assertThat(row).containsEntry("external_id", "CRM-1").containsEntry("first_name", "Asha")
                .containsEntry("last_name", "Rao").containsEntry("email", "asha@example.com")
                .containsEntry("phone", "+971501234567").containsEntry("kyc_status", "PENDING")
                .containsEntry("active", true).containsEntry("version", 1)
                .containsEntry("created_at", createdAt).containsEntry("updated_at", createdAt)
                .containsEntry("address", "{\"line1\":\"12 Palm Street\",\"line2\":\"Apartment 4\","
                        + "\"city\":\"Dubai\",\"country\":\"AE\"}");
        assertThat(row.get("id")).isInstanceOf(Long.class);
        assertThat((String) row.get("request_fingerprint")).matches("[0-9a-f]{64}");
    }

    @Test
    void updateChangesOnlyUpdatedAt() {
        customerService.create(request("asha@example.com", "CRM-1"));
        customerService.update("CRM-1", 1, new UpdateCustomerRequest().phone("+971509999999"));

        assertThat(jdbc.sql("SELECT updated_at > created_at FROM customers").query(Boolean.class).single()).isTrue();
    }

    @Test
    void repeatedRequestReturnsTheExistingCustomer() {
        CustomerResponse first = customerService.create(request("asha@example.com", "CRM-1"));

        assertThat(customerService.create(request("asha@example.com", "CRM-1"))).isEqualTo(first);
        assertThat(customerCount()).isEqualTo(1);

        customerService.update("CRM-1", 1, new UpdateCustomerRequest().email("new@example.com"));
        CustomerResponse afterUpdate = customerService.create(request("asha@example.com", "CRM-1"));
        assertThat(afterUpdate.getVersion()).isEqualTo(2);
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void concurrentRepeatsCreateOneCustomer() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CustomerResponse>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return customerService.create(request("asha@example.com", "CRM-1"));
                }));
            }
            start.countDown();
        }
        Set<CustomerResponse> responses = new HashSet<>();
        for (Future<CustomerResponse> future : futures) {
            responses.add(future.get());
        }
        assertThat(responses).hasSize(1);
        assertThat(customerCount()).isEqualTo(1);
    }
}
