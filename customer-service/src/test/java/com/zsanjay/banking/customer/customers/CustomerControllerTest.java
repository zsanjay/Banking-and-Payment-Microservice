package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.CustomerProperties;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.error.BusinessRuleException;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.ratelimit.RateLimitConfiguration;
import com.zsanjay.banking.customer.ratelimit.RateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.OffsetDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerController.class)
@Import(RateLimitConfiguration.class)
@EnableConfigurationProperties(CustomerProperties.class)
class CustomerControllerTest {

    private static final String REQUEST_ID = "3f2b8c1e-6d4a-4f7b-9a51-0c2d7e8f9a10";
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final String BODY = """
            {"firstName":"Asha","lastName":"Rao","email":"asha@example.com","externalId":"CRM-1",
             "phone":"+971501234567","nationality":"AE",
             "address":{"line1":"12 Palm Street","city":"Dubai","country":"AE"}}""";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private RateLimiter rateLimiter;

    @BeforeEach
    void allowRequests() {
        given(rateLimiter.acquire(anyString(), anyInt(), any())).willReturn(Duration.ZERO);
    }

    private static MockHttpServletRequestBuilder create(String body) {
        return post("/api/v1/customers").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void returns201WithLocationAndRequestId() throws Exception {
        given(customerService.create(eq("key-12345"), any())).willReturn(new CustomerResponse(
                "CRM-1", KycStatus.PENDING, 1L, OffsetDateTime.parse("2026-01-02T03:04:05Z")));

        mockMvc.perform(create(BODY).header("X-Request-Id", REQUEST_ID).header("Idempotency-Key", "key-12345"))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Location", "/api/v1/customers/CRM-1"))
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(content().json("""
                        {"externalId":"CRM-1","kycStatus":"PENDING","version":1,"createdAt":"2026-01-02T03:04:05Z"}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void returns400WhenRequiredFieldsAreMissing() throws Exception {
        mockMvc.perform(create("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Request-Id", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(7));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @CsvSource({
            "asha@example.com, not-an-email, email",
            "+971501234567, 0501234567, phone",
            "CRM-1, ../x, externalId",
            "Asha, '   ', firstName",
            "Asha, a\\u0000b, firstName",
            "Dubai, '', address.city",
            "'\"nationality\":\"AE\"', '\"nationality\":\"uae\"', nationality"})
    void returns400ForInvalidField(String valid, String invalid, String field) throws Exception {
        mockMvc.perform(create(BODY.replace(valid, invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @CsvSource({"X-Request-Id, not-a-uuid", "Idempotency-Key, short"})
    void returns400ForInvalidHeader(String name, String value) throws Exception {
        mockMvc.perform(create(BODY).header(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Request-Id", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1));
        verifyNoInteractions(customerService);
    }

    @Test
    void returns400ForMalformedJson() throws Exception {
        mockMvc.perform(create("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void returns409WhenEmailIsTaken() throws Exception {
        given(customerService.create(any(), any())).willThrow(new ConflictException("EMAIL_ALREADY_EXISTS", "Taken"));

        mockMvc.perform(create(BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void returns422WhenBusinessRuleIsBroken() throws Exception {
        given(customerService.create(any(), any()))
                .willThrow(new BusinessRuleException("UNSUPPORTED_NATIONALITY", "Not supported"));

        mockMvc.perform(create(BODY))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_NATIONALITY"));
    }

    @Test
    void returns429WhenRateLimitIsExceeded() throws Exception {
        given(rateLimiter.acquire(eq("createCustomer:127.0.0.1"), eq(20), eq(Duration.ofMinutes(1))))
                .willReturn(Duration.ofMillis(1500));

        mockMvc.perform(create(BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
        verifyNoInteractions(customerService);
    }

    @Test
    void returns500WithoutLeakingDetails() throws Exception {
        given(customerService.create(any(), any())).willThrow(new IllegalStateException("secret-detail"));

        mockMvc.perform(create(BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }
}
