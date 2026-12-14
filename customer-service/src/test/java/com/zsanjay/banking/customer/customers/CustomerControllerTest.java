package com.zsanjay.banking.customer.customers;

import com.zsanjay.banking.customer.CustomerProperties;
import com.zsanjay.banking.customer.api.model.ChangeKycStatusRequest;
import com.zsanjay.banking.customer.api.model.CustomerDetailsResponse;
import com.zsanjay.banking.customer.api.model.CustomerResponse;
import com.zsanjay.banking.customer.api.model.KycStatus;
import com.zsanjay.banking.customer.api.model.UpdateCustomerRequest;
import com.zsanjay.banking.customer.error.ConflictException;
import com.zsanjay.banking.customer.error.InvalidRequestException;
import com.zsanjay.banking.customer.error.NotFoundException;
import com.zsanjay.banking.customer.error.UpstreamException;
import com.zsanjay.banking.customer.etag.EtagConfiguration;
import com.zsanjay.banking.customer.kyc.KycService;
import com.zsanjay.banking.customer.ratelimit.RateLimitConfiguration;
import com.zsanjay.banking.customer.ratelimit.RateLimiter;
import com.zsanjay.banking.customer.security.SecurityConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerController.class)
@Import({EtagConfiguration.class, RateLimitConfiguration.class, SecurityConfiguration.class})
@EnableConfigurationProperties(CustomerProperties.class)
class CustomerControllerTest {

    private static final String REQUEST_ID = "3f2b8c1e-6d4a-4f7b-9a51-0c2d7e8f9a10";
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final String ETAG_PATTERN = "\"[0-9a-f]+\"";
    private static final String BODY = """
            {"firstName":"Asha","lastName":"Rao","email":"asha@example.com","externalId":"CRM-1",
             "phone":"+971501234567",
             "address":{"line1":"12 Palm Street","city":"Dubai","country":"AE"}}""";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private KycService kycService;

    @MockitoBean
    private RateLimiter rateLimiter;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void allowRequests() {
        given(rateLimiter.acquire(anyString(), anyInt(), any())).willReturn(Duration.ZERO);
    }

    private static MockHttpServletRequestBuilder create(String body) {
        return post("/api/v1/customers").with(scope("customers:write"))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder read(String externalId) {
        return get("/api/v1/customers/{externalId}", externalId).with(scope("customers:read"));
    }

    private static RequestPostProcessor scope(String scope) {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_" + scope));
    }

    private String eTagOf(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
    }

    private void givenCustomer(long version) {
        given(customerService.get("CRM-1")).willReturn(new CustomerDetailsResponse(
                "CRM-1", "Asha", "Rao", "asha@example.com", KycStatus.PENDING, version));
    }

    @Test
    void returns201WithLocationAndRequestId() throws Exception {
        given(customerService.create(any())).willReturn(new CustomerResponse(
                "CRM-1", KycStatus.PENDING, 1L, OffsetDateTime.parse("2026-01-02T03:04:05Z")));

        mockMvc.perform(create(BODY).header("X-Request-Id", REQUEST_ID))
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
                .andExpect(jsonPath("$.errors.length()").value(6));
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
            "'\"country\":\"AE\"', '\"country\":\"uae\"', address.country"})
    void returns400ForInvalidField(String valid, String invalid, String field) throws Exception {
        mockMvc.perform(create(BODY.replace(valid, invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @CsvSource("X-Request-Id, not-a-uuid")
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
        given(customerService.create(any())).willThrow(new ConflictException("EMAIL_ALREADY_EXISTS", "Taken"));

        mockMvc.perform(create(BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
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
        given(customerService.create(any())).willThrow(new IllegalStateException("secret-detail"));

        mockMvc.perform(create(BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    @Test
    void createReturns401WithoutToken() throws Exception {
        mockMvc.perform(post("/api/v1/customers").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(customerService);
    }

    @Test
    void createReturns403WithOnlyReadScope() throws Exception {
        mockMvc.perform(create(BODY).with(scope("customers:read")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(customerService);
    }

    @Test
    void getReturns200WithETag() throws Exception {
        givenCustomer(3);

        mockMvc.perform(read("CRM-1").header("X-Request-Id", REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("ETag", matchesPattern(ETAG_PATTERN)))
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(content().json("""
                        {"externalId":"CRM-1","firstName":"Asha","lastName":"Rao","email":"asha@example.com",
                         "kycStatus":"PENDING","version":3}""", JsonCompareMode.STRICT));
    }

    @Test
    void getReturns304UntilTheCustomerChanges() throws Exception {
        givenCustomer(3);
        String eTag = eTagOf(read("CRM-1"));

        mockMvc.perform(read("CRM-1").header("If-None-Match", eTag))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", eTag))
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(content().string(""));

        givenCustomer(4);
        assertThat(eTagOf(read("CRM-1").header("If-None-Match", eTag))).isNotEqualTo(eTag);
    }

    @Test
    void getReturns400ForInvalidInput() throws Exception {
        mockMvc.perform(read("not valid!"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("externalId"));
        mockMvc.perform(read("CRM-1").header("X-Request-Id", "not-a-uuid")).andExpect(status().isBadRequest());
        verifyNoInteractions(customerService);
    }

    @Test
    void getReturns401WithoutToken() throws Exception {
        mockMvc.perform(get("/api/v1/customers/CRM-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("WWW-Authenticate", containsString("Bearer")))
                .andExpect(header().string("X-Request-Id", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(customerService);
    }

    @Test
    void getReturns401ForRejectedToken() throws Exception {
        given(jwtDecoder.decode("bad-token")).willThrow(new BadJwtException("Jwt expired"));

        mockMvc.perform(get("/api/v1/customers/CRM-1").header("Authorization", "Bearer bad-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(customerService);
    }

    @Test
    void getReturns403WithOnlyWriteScope() throws Exception {
        mockMvc.perform(get("/api/v1/customers/CRM-1").with(scope("customers:write")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("WWW-Authenticate", containsString("insufficient_scope")))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(customerService);
    }

    @Test
    void getReturns404ForUnknownCustomer() throws Exception {
        given(customerService.get("CRM-9")).willThrow(new NotFoundException("CUSTOMER_NOT_FOUND", "Not found"));

        mockMvc.perform(read("CRM-9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    }

    @Test
    void getReturns500WithoutLeakingDetails() throws Exception {
        given(customerService.get("CRM-1")).willThrow(new IllegalStateException("secret-detail"));

        mockMvc.perform(read("CRM-1"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    @Test
    void returns500WhenTokenCannotBeChecked() throws Exception {
        given(jwtDecoder.decode("token")).willThrow(new JwtException("secret-detail"));

        mockMvc.perform(get("/api/v1/customers/CRM-1").header("Authorization", "Bearer token"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    @Test
    void deniesEndpointsWithoutARule() throws Exception {
        mockMvc.perform(get("/api/v1/other").with(scope("customers:read"))).andExpect(status().isForbidden());
    }

    private static final String EXISTS_BY_ID = "/api/v1/customers/CRM-1/exists";
    private static final String EXISTS_BY_EMAIL = "/api/v1/customers/exists?email=asha%2Bbank@example.com";

    private static MockHttpServletRequestBuilder exists(String uri) {
        return get(URI.create(uri)).with(scope("customers:read"));
    }

    private void givenExists(boolean exists) {
        given(customerService.existsByExternalId("CRM-1")).willReturn(exists);
        given(customerService.existsByEmail("asha+bank@example.com")).willReturn(exists);
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTS_BY_ID, EXISTS_BY_EMAIL})
    void existsReturnsTrueWithETag(String uri) throws Exception {
        givenExists(true);

        mockMvc.perform(exists(uri).header("X-Request-Id", REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("ETag", matchesPattern(ETAG_PATTERN)))
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(content().json("{\"exists\":true}", JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTS_BY_ID, EXISTS_BY_EMAIL})
    void existsReturnsFalse(String uri) throws Exception {
        givenExists(false);

        mockMvc.perform(exists(uri))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"exists\":false}", JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTS_BY_ID, EXISTS_BY_EMAIL})
    void existsReturns304UntilTheAnswerChanges(String uri) throws Exception {
        givenExists(false);
        String eTag = eTagOf(exists(uri));

        mockMvc.perform(exists(uri).header("If-None-Match", eTag))
                .andExpect(status().isNotModified())
                .andExpect(content().string(""));

        givenExists(true);
        assertThat(eTagOf(exists(uri).header("If-None-Match", eTag))).isNotEqualTo(eTag);
    }

    @ParameterizedTest
    @CsvSource({
            "/api/v1/customers/not%20valid/exists, VALIDATION_FAILED",
            "/api/v1/customers/exists?email=nope, VALIDATION_FAILED",
            "/api/v1/customers/exists?email=, VALIDATION_FAILED",
            "/api/v1/customers/exists, BAD_REQUEST"})
    void existsReturns400ForInvalidInput(String uri, String code) throws Exception {
        mockMvc.perform(exists(uri))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTS_BY_ID, EXISTS_BY_EMAIL})
    void existsReturns401WithoutTokenAnd403WithOnlyWriteScope(String uri) throws Exception {
        mockMvc.perform(get(URI.create(uri)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get(URI.create(uri)).with(scope("customers:write")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTS_BY_ID, EXISTS_BY_EMAIL})
    void existsReturns500WithoutLeakingDetails(String uri) throws Exception {
        given(customerService.existsByExternalId(any())).willThrow(new IllegalStateException("secret-detail"));
        given(customerService.existsByEmail(any())).willThrow(new IllegalStateException("secret-detail"));

        mockMvc.perform(exists(uri))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    private static final String PHONE_UPDATE = "{\"phone\":\"+971509999999\"}";

    private static MockHttpServletRequestBuilder update(String ifMatch, String body) {
        MockHttpServletRequestBuilder request = patch("/api/v1/customers/CRM-1").with(scope("customers:write"))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return ifMatch == null ? request : request.header("If-Match", ifMatch);
    }

    @Test
    void updateReturns200WithNewVersionAsETag() throws Exception {
        given(customerService.update("CRM-1", 3, new UpdateCustomerRequest().phone("+971509999999")))
                .willReturn(new CustomerDetailsResponse(
                        "CRM-1", "Asha", "Rao", "asha@example.com", KycStatus.PENDING, 4L));

        mockMvc.perform(update("\"3\"", PHONE_UPDATE).header("X-Request-Id", REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("ETag", "\"4\""))
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(content().json("""
                        {"externalId":"CRM-1","firstName":"Asha","lastName":"Rao","email":"asha@example.com",
                         "kycStatus":"PENDING","version":4}""", JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"3", "W/\"3\"", "*", "\"019ecf7f69812c277c60c67e347dc69d4\"", "\"9999999999999999999\""})
    void updateReturns400ForInvalidIfMatch(String ifMatch) throws Exception {
        mockMvc.perform(update(ifMatch, PHONE_UPDATE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("ifMatch"));
        verifyNoInteractions(customerService);
    }

    @Test
    void updateReturns400WithoutIfMatch() throws Exception {
        mockMvc.perform(update(null, PHONE_UPDATE))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"phone\":\"0501234567\"} | phone",
            "{\"email\":\"nope\"} | email",
            "{\"firstName\":\" \"} | firstName",
            "{\"address\":{\"line1\":\"1 Main Street\",\"city\":\"Dubai\"}} | address.country"})
    void updateReturns400ForInvalidField(String body, String field) throws Exception {
        mockMvc.perform(update("\"3\"", body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(customerService);
    }

    @Test
    void updateReturns401WithoutTokenAnd403WithOnlyReadScope() throws Exception {
        mockMvc.perform(patch("/api/v1/customers/CRM-1").header("If-Match", "\"3\"")
                        .contentType(MediaType.APPLICATION_JSON).content(PHONE_UPDATE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(update("\"3\"", PHONE_UPDATE).with(scope("customers:read")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(customerService);
    }

    @Test
    void updateMapsServiceErrors() throws Exception {
        given(customerService.update(any(), anyLong(), any()))
                .willThrow(new InvalidRequestException("VALIDATION_FAILED", "Empty"))
                .willThrow(new NotFoundException("CUSTOMER_NOT_FOUND", "Not found"))
                .willThrow(new ConflictException("VERSION_MISMATCH", "Changed"))
                .willThrow(new ConflictException("EMAIL_ALREADY_EXISTS", "Taken"))
                .willThrow(new IllegalStateException("secret-detail"));

        expectError(update("\"3\"", PHONE_UPDATE), 400, "VALIDATION_FAILED");
        expectError(update("\"3\"", PHONE_UPDATE), 404, "CUSTOMER_NOT_FOUND");
        expectError(update("\"3\"", PHONE_UPDATE), 409, "VERSION_MISMATCH");
        expectError(update("\"3\"", PHONE_UPDATE), 409, "EMAIL_ALREADY_EXISTS");
        expectError(update("\"3\"", PHONE_UPDATE), 500, "INTERNAL_ERROR");
    }

    private void expectError(MockHttpServletRequestBuilder request, int status, String code) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    private static final String VERIFY = "{\"kycStatus\":\"VERIFIED\",\"reason\":\"ID matched\"}";

    private static MockHttpServletRequestBuilder changeKyc(String body) {
        return patch("/api/v1/customers/CRM-1/kyc-status").with(scope("customers:write"))
                .header("If-Match", "\"3\"").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void changeKycReturns204WithNewVersionAsETag() throws Exception {
        given(kycService.changeStatus("CRM-1", 3, new ChangeKycStatusRequest(KycStatus.VERIFIED, "ID matched")))
                .willReturn(4L);

        mockMvc.perform(changeKyc(VERIFY).header("X-Request-Id", REQUEST_ID))
                .andExpect(status().isNoContent())
                .andExpect(header().string("ETag", "\"4\""))
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"kycStatus\":\"VERIFIED\"} | VALIDATION_FAILED",
            "{\"kycStatus\":\"VERIFIED\",\"reason\":\" \"} | VALIDATION_FAILED",
            "{\"reason\":\"ID matched\"} | VALIDATION_FAILED",
            "{\"kycStatus\":\"UNKNOWN\",\"reason\":\"ID matched\"} | BAD_REQUEST"})
    void changeKycReturns400ForInvalidBody(String body, String code) throws Exception {
        mockMvc.perform(changeKyc(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(kycService);
    }

    @Test
    void changeKycReturns400WithoutIfMatch() throws Exception {
        mockMvc.perform(patch("/api/v1/customers/CRM-1/kyc-status").with(scope("customers:write"))
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(kycService);
    }

    @Test
    void changeKycReturns401WithoutTokenAnd403WithOnlyReadScope() throws Exception {
        mockMvc.perform(patch("/api/v1/customers/CRM-1/kyc-status").header("If-Match", "\"3\"")
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(changeKyc(VERIFY).with(scope("customers:read")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(kycService);
    }

    @Test
    void changeKycMapsServiceErrors() throws Exception {
        given(kycService.changeStatus(any(), anyLong(), any()))
                .willThrow(new InvalidRequestException("INVALID_TRANSITION", "Not allowed"))
                .willThrow(new NotFoundException("CUSTOMER_NOT_FOUND", "Not found"))
                .willThrow(new ConflictException("VERSION_MISMATCH", "Changed"))
                .willThrow(new UpstreamException("UPSTREAM_FAILURE", "Failed", new RuntimeException("secret-detail")))
                .willThrow(new IllegalStateException("secret-detail"));

        expectError(changeKyc(VERIFY), 400, "INVALID_TRANSITION");
        expectError(changeKyc(VERIFY), 404, "CUSTOMER_NOT_FOUND");
        expectError(changeKyc(VERIFY), 409, "VERSION_MISMATCH");
        expectError(changeKyc(VERIFY), 502, "UPSTREAM_FAILURE");
        expectError(changeKyc(VERIFY), 500, "INTERNAL_ERROR");
    }
}
