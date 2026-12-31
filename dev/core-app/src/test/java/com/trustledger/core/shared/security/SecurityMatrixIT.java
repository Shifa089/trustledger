package com.trustledger.core.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.trustledger.core.TestcontainersConfiguration;
import com.trustledger.core.shared.web.CorrelationIdFilter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Security matrix (SPEC §9 must-pass #11): 401 without a token, 403 with the wrong role, 200 with the
 * right one, for every path group. Tokens are mock JWTs carrying a Keycloak-style
 * {@code realm_access.roles} claim, run through the real {@link JwtRoleConverter}. Real Keycloak tokens
 * are covered by {@code KeycloakRealmIT}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SecurityMatrixIT {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        // Hand-built MockMvc only adds the filters it is given: the correlation filter first, then security.
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(new CorrelationIdFilter())
                .apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @CsvSource({
            // path group                                 role                expected
            "GET, /api/v1/compliance/probe,               NONE,               401",
            "GET, /api/v1/compliance/probe,               CUSTOMER,           403",
            "GET, /api/v1/compliance/probe,               COMPLIANCE_OFFICER, 200",
            "GET, /api/v1/compliance/probe,               ADMIN,              403",
            "GET, /api/v1/compliance/probe,               AUDITOR,            403",
            "GET, /api/v1/admin/probe,                    NONE,               401",
            "GET, /api/v1/admin/probe,                    CUSTOMER,           403",
            "GET, /api/v1/admin/probe,                    COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/admin/probe,                    ADMIN,              200",
            "GET, /api/v1/admin/probe,                    AUDITOR,            403",
            "GET, /api/v1/admin/ledger/accounts/PLATFORM:SUSPENSE/balance, NONE,           401",
            "GET, /api/v1/admin/ledger/accounts/PLATFORM:SUSPENSE/balance, CUSTOMER,       403",
            "GET, /api/v1/admin/ledger/accounts/PLATFORM:SUSPENSE/balance, COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/admin/ledger/accounts/PLATFORM:SUSPENSE/balance, ADMIN,          200",
            "GET, /api/v1/admin/ledger/accounts/PLATFORM:SUSPENSE/balance, AUDITOR,        200",
            "GET, /api/v1/audit/probe,                    NONE,               401",
            "GET, /api/v1/audit/probe,                    CUSTOMER,           403",
            "GET, /api/v1/audit/probe,                    COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/audit/probe,                    ADMIN,              403",
            "GET, /api/v1/audit/probe,                    AUDITOR,            200",
            // Audit trail (M10, Day 20): AUDITOR only, read-only.
            "GET, /api/v1/audit/events,                   NONE,               401",
            "GET, /api/v1/audit/events,                   NO_ROLES,           403",
            "GET, /api/v1/audit/events,                   CUSTOMER,           403",
            "GET, /api/v1/audit/events,                   COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/audit/events,                   ADMIN,              403",
            "GET, /api/v1/audit/events,                   AUDITOR,            200",
            "POST, /api/v1/audit/events,                  AUDITOR,            405",
            "GET, /api/v1/audit/verify,                   NONE,               401",
            "GET, /api/v1/audit/verify,                   CUSTOMER,           403",
            "GET, /api/v1/audit/verify,                   COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/audit/verify,                   ADMIN,              403",
            "GET, /api/v1/audit/verify,                   AUDITOR,            200",
            // Privacy (M10, Day 21, FR-PR-2): CUSTOMER only. POST as a CUSTOMER is covered by DataExportIT (202).
            "POST, /api/v1/me/data-export,                NONE,               401",
            "POST, /api/v1/me/data-export,                NO_ROLES,           403",
            "POST, /api/v1/me/data-export,                COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/me/data-export,                ADMIN,              403",
            "POST, /api/v1/me/data-export,                AUDITOR,            403",
            "GET, /api/v1/me/data-export,                 CUSTOMER,           403",
            "GET, /api/v1/me/data-requests,               NONE,               401",
            "GET, /api/v1/me/data-requests,               NO_ROLES,           403",
            // Past security; this MockMvc has no JIT filter, so the unprovisioned caller gets 404 (as for transfers).
            "GET, /api/v1/me/data-requests,               CUSTOMER,           404",
            "GET, /api/v1/me/data-requests,               COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/me/data-requests,               ADMIN,              403",
            "GET, /api/v1/me/data-requests,               AUDITOR,            403",
            "POST, /api/v1/me/data-requests,              CUSTOMER,           403",
            "POST, /api/v1/me/erasure-request,            NONE,               401",
            "POST, /api/v1/me/erasure-request,            NO_ROLES,           403",
            // Allowed: the matrix's caller is never provisioned (no JIT filter here), so the service answers 404.
            "POST, /api/v1/me/erasure-request,            CUSTOMER,           404",
            "POST, /api/v1/me/erasure-request,            COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/me/erasure-request,            ADMIN,              403",
            "POST, /api/v1/me/erasure-request,            AUDITOR,            403",
            "GET, /api/v1/me/erasure-request,             CUSTOMER,           403",
            // An endpoint with no role rule fails closed (Day 14 B, L3): refused for every role, even with a token.
            "GET, /api/v1/customer/probe,                 NONE,               401",
            "GET, /api/v1/customer/probe,                 NO_ROLES,           403",
            "GET, /api/v1/customer/probe,                 CUSTOMER,           403",
            "GET, /api/v1/customer/probe,                 COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/customer/probe,                 ADMIN,              403",
            "GET, /api/v1/customer/probe,                 AUDITOR,            403",
            "GET, /api/v1/test/method-secured,            CUSTOMER,           403",
            "GET, /api/v1/test/method-secured,            AUDITOR,            403",
            "GET, /api/v1/test/method-secured,            ADMIN,              200",
            // GET /ping has its own rule now: any signed-in user, even one without roles (it shows the roles).
            "GET, /api/v1/ping,                           NONE,               401",
            "GET, /api/v1/ping,                           NO_ROLES,           200",
            "GET, /api/v1/ping,                           CUSTOMER,           200",
            "GET, /api/v1/ping,                           AUDITOR,            200",
            "GET, /api/v1/me,                             NONE,               401",
            "GET, /api/v1/me,                             NO_ROLES,           200",
            "GET, /api/v1/me,                             CUSTOMER,           200",
            "GET, /api/v1/me,                             COMPLIANCE_OFFICER, 200",
            "GET, /api/v1/me,                             AUDITOR,            200",
            "GET, /api/v1/me/consents,                    NONE,               401",
            "GET, /api/v1/me/consents,                    CUSTOMER,           200",
            "GET, /api/v1/me/consents,                    COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/me/consents,                    ADMIN,              403",
            "GET, /api/v1/me/consents,                    AUDITOR,            403",
            "POST, /api/v1/me/consents,                   COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/kyc/min,                       NONE,               401",
            "POST, /api/v1/kyc/min,                       CUSTOMER,           400",
            "POST, /api/v1/kyc/min,                       COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/kyc/min,                       ADMIN,              403",
            "POST, /api/v1/kyc/min,                       AUDITOR,            403",
            "GET, /api/v1/kyc/me,                         NONE,               401",
            "GET, /api/v1/kyc/me,                         NO_ROLES,           403",
            "GET, /api/v1/kyc/me,                         COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/kyc/me,                         AUDITOR,            403",
            // Full KYC and documents: CUSTOMER only. No body / no multipart gets past security to 400 / 415.
            "POST, /api/v1/kyc/full,                      NONE,               401",
            "POST, /api/v1/kyc/full,                      CUSTOMER,           400",
            "POST, /api/v1/kyc/full,                      COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/kyc/full,                      ADMIN,              403",
            "POST, /api/v1/kyc/cases/00000000-0000-7000-8000-000000000001/documents, NONE,             401",
            "POST, /api/v1/kyc/cases/00000000-0000-7000-8000-000000000001/documents, CUSTOMER,         415",
            "POST, /api/v1/kyc/cases/00000000-0000-7000-8000-000000000001/documents, COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/kyc/cases/00000000-0000-7000-8000-000000000001/documents, AUDITOR,          403",
            // KYC review: COMPLIANCE_OFFICER only. Unknown case (or unprovisioned caller) is 404 past security.
            "GET, /api/v1/compliance/kyc-cases,           NONE,               401",
            "GET, /api/v1/compliance/kyc-cases,           CUSTOMER,           403",
            "GET, /api/v1/compliance/kyc-cases,           COMPLIANCE_OFFICER, 200",
            "GET, /api/v1/compliance/kyc-cases,           ADMIN,              403",
            "GET, /api/v1/compliance/kyc-cases,           AUDITOR,            403",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001, CUSTOMER,          403",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001, COMPLIANCE_OFFICER, 404",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/verify, NONE,      401",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/verify, CUSTOMER,  403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/verify, COMPLIANCE_OFFICER, 404",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/verify, ADMIN,     403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/approve, CUSTOMER, 403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/approve, COMPLIANCE_OFFICER, 404",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/approve, AUDITOR,  403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reject, CUSTOMER,  403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reject, COMPLIANCE_OFFICER, 400",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reveal, NONE, 401",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reveal, CUSTOMER, 403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reveal, ADMIN, 403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reveal, AUDITOR, 403",
            "POST, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/reveal, COMPLIANCE_OFFICER, 404",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/documents/00000000-0000-7000-8000-000000000001, NONE, 401",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/documents/00000000-0000-7000-8000-000000000001, CUSTOMER, 403",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/documents/00000000-0000-7000-8000-000000000001, ADMIN, 403",
            "GET, /api/v1/compliance/kyc-cases/00000000-0000-7000-8000-000000000001/documents/00000000-0000-7000-8000-000000000001, COMPLIANCE_OFFICER, 404",
            // Wallet (M4): own wallet for CUSTOMER (403 KYC_REQUIRED without one, past security);
            // freeze/unfreeze for COMPLIANCE_OFFICER (no body gets past security to 400).
            "GET, /api/v1/wallets/me,                     NONE,               401",
            "GET, /api/v1/wallets/me,                     NO_ROLES,           403",
            "GET, /api/v1/wallets/me,                     COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/wallets/me,                     ADMIN,              403",
            "GET, /api/v1/wallets/me,                     AUDITOR,            403",
            "GET, /api/v1/wallets/me/transactions,        NONE,               401",
            "GET, /api/v1/wallets/me/transactions,        NO_ROLES,           403",
            "GET, /api/v1/wallets/me/transactions,        COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/wallets/me/transactions,        ADMIN,              403",
            "GET, /api/v1/wallets/me/transactions,        AUDITOR,            403",
            // Limit usage (Day 30): CUSTOMER only; an unprovisioned customer has no wallet (403 KYC_REQUIRED).
            "GET, /api/v1/wallets/me/limit-usage,         NONE,               401",
            "GET, /api/v1/wallets/me/limit-usage,         NO_ROLES,           403",
            "GET, /api/v1/wallets/me/limit-usage,         COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/wallets/me/limit-usage,         ADMIN,              403",
            "GET, /api/v1/wallets/me/limit-usage,         AUDITOR,            403",
            // Day 32: an officer reads any wallet; an unknown ID gets past security to 404.
            "GET, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001, NONE,               401",
            "GET, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001, CUSTOMER,           403",
            "GET, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001, COMPLIANCE_OFFICER, 404",
            "GET, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001, ADMIN,              403",
            "GET, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001, AUDITOR,            403",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/freeze, NONE,     401",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/freeze, CUSTOMER, 403",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/freeze, COMPLIANCE_OFFICER, 400",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/freeze, ADMIN,    403",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/freeze, AUDITOR,  403",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/unfreeze, NONE,   401",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/unfreeze, CUSTOMER, 403",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/unfreeze, COMPLIANCE_OFFICER, 400",
            "POST, /api/v1/compliance/wallets/00000000-0000-7000-8000-000000000001/unfreeze, ADMIN,  403",
            "POST, /api/v1/transfers,                     NONE,               401",
            // Transfers (M6): no Idempotency-Key and no body gets a CUSTOMER past security to 400.
            "POST, /api/v1/transfers,                     CUSTOMER,           400",
            "POST, /api/v1/transfers,                     COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/transfers,                     ADMIN,              403",
            "POST, /api/v1/transfers,                     AUDITOR,            403",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, NONE,               401",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, NO_ROLES,           403",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, CUSTOMER,           404",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, ADMIN,              403",
            "GET, /api/v1/transfers/00000000-0000-7000-8000-000000000001, AUDITOR,            403",
            // Compliance review of held transfers (M6 part 3): officers only; an unknown ID gets them to 404.
            "GET, /api/v1/compliance/transfers,           NONE,               401",
            "GET, /api/v1/compliance/transfers,           CUSTOMER,           403",
            "GET, /api/v1/compliance/transfers,           COMPLIANCE_OFFICER, 200",
            "GET, /api/v1/compliance/transfers,           ADMIN,              403",
            "GET, /api/v1/compliance/transfers,           AUDITOR,            403",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/approve, NONE,     401",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/approve, CUSTOMER, 403",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/approve, COMPLIANCE_OFFICER, 404",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/approve, ADMIN,    403",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/approve, AUDITOR,  403",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/reject, NONE,      401",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/reject, CUSTOMER,  403",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/reject, COMPLIANCE_OFFICER, 404",
            "POST, /api/v1/compliance/transfers/00000000-0000-7000-8000-000000000001/reject, ADMIN,     403",
            "POST, /api/v1/topups,                        NONE,               401",
            // Top-ups (M7): no Idempotency-Key and no body gets a CUSTOMER past security to 400.
            "POST, /api/v1/topups,                        CUSTOMER,           400",
            "POST, /api/v1/topups,                        COMPLIANCE_OFFICER, 403",
            "POST, /api/v1/topups,                        ADMIN,              403",
            "GET, /api/v1/topups/00000000-0000-7000-8000-000000000001, NONE,               401",
            "GET, /api/v1/topups/00000000-0000-7000-8000-000000000001, CUSTOMER,           404",
            "GET, /api/v1/topups/00000000-0000-7000-8000-000000000001, COMPLIANCE_OFFICER, 403",
            "GET, /api/v1/topups/00000000-0000-7000-8000-000000000001, AUDITOR,            403",
            // The manual checkout page exists only with the local profile flag; without it, it is denied.
            "GET, /checkout.html,                         NONE,               401",
            "GET, /checkout.js,                           CUSTOMER,           403",
            "GET, /api/v1/ping,                           NONE,               401",
            "GET, /api/v1/ping,                           AUDITOR,            200",
            "POST, /api/v1/webhooks/probe,                NONE,               200",
            // Razorpay webhook (M7): public, so any caller reaches the HMAC check; no signature -> 400.
            "POST, /api/v1/webhooks/razorpay,             NONE,               400",
            "POST, /api/v1/webhooks/razorpay,             CUSTOMER,           400",
            "GET, /actuator/health,                       NONE,               200",
            // M12: probes are public; health components, metrics and info are ADMIN only; env is not exposed.
            "GET, /actuator/health/liveness,              NONE,               200",
            "GET, /actuator/health/readiness,             NONE,               200",
            "GET, /actuator/health/db,                    NONE,               401",
            "GET, /actuator/health/db,                    CUSTOMER,           403",
            "GET, /actuator/health/db,                    ADMIN,              200",
            "GET, /actuator/metrics,                      NONE,               401",
            "GET, /actuator/metrics,                      CUSTOMER,           403",
            "GET, /actuator/metrics,                      COMPLIANCE_OFFICER, 403",
            "GET, /actuator/metrics,                      AUDITOR,            403",
            "GET, /actuator/metrics,                      ADMIN,              200",
            "GET, /actuator/info,                         NONE,               401",
            "GET, /actuator/info,                         ADMIN,              200",
            "GET, /actuator/env,                          ADMIN,              404",
            "GET, /actuator/env,                          NONE,               401",
            "GET, /actuator/env,                          CUSTOMER,           403",
            "GET, /v3/api-docs,                           NONE,               401",
            "GET, /v3/api-docs,                           CUSTOMER,           200",
            "GET, /ping,                                  NONE,               401",
            "GET, /ping,                                  ADMIN,              403",
            "GET, /internal/anything,                     ADMIN,              403",
    })
    void enforcesRoleMatrix(String method, String path, String role, int expected) throws Exception {
        MockHttpServletRequestBuilder request = "POST".equals(method) ? post(path) : get(path);
        if (!"NONE".equals(role)) {
            request.with(token(role));
        }
        mvc.perform(request).andExpect(status().is(expected));
    }

    @Test
    void unauthenticatedIsProblemDetailWithBearerChallenge() throws Exception {
        mvc.perform(get("/api/v1/admin/probe").header(CorrelationIdFilter.HEADER, "sec-401"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(header().string(CorrelationIdFilter.HEADER, "sec-401"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://trustledger.dev/errors/unauthenticated"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/v1/admin/probe"))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.correlationId").value("sec-401"));
    }

    @Test
    void invalidBearerTokenIsRejectedByTheRealDecoder() throws Exception {
        mvc.perform(get("/api/v1/ping").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
                // The decoder's message describes the token; it must not leak into the response.
                .andExpect(jsonPath("$.detail").value("A valid bearer token is required."));
    }

    @Test
    void wrongRoleIsProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/admin/probe").with(token("CUSTOMER")).header(CorrelationIdFilter.HEADER, "sec-403"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://trustledger.dev/errors/access-denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.correlationId").value("sec-403"));
    }

    @Test
    void methodSecurityDenialIsTheSameProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/customer/method-secured").with(token("CUSTOMER")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    }

    @Test
    void pingShowsSubjectAndMappedRolesOnly() throws Exception {
        mvc.perform(get("/api/v1/ping").with(token("COMPLIANCE_OFFICER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pong"))
                .andExpect(jsonPath("$.subject").value("user-COMPLIANCE_OFFICER"))
                .andExpect(jsonPath("$.roles", contains("COMPLIANCE_OFFICER")));
    }

    @Test
    void corsPreflightFromAllowedOriginIsAccepted() throws Exception {
        mvc.perform(options("/api/v1/ping")
                        .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("POST")))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    void corsPreflightFromOtherOriginIsRejected() throws Exception {
        mvc.perform(options("/api/v1/ping")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void corsActualRequestExposesCorrelationId() throws Exception {
        mvc.perform(get("/api/v1/ping").with(token("CUSTOMER")).header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString(CorrelationIdFilter.HEADER)));
    }

    // Security headers on every kind of response: SecurityHeadersIT (M13).

    @Test
    void isStatelessNoSessionNoCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/ping").with(token("CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void webhookPostNeedsNoCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/webhooks/probe").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
    }

    /** A mock JWT as Keycloak would issue it, converted by the production {@link JwtRoleConverter}. */
    private static RequestPostProcessor token(String role) {
        List<String> roles = "NO_ROLES".equals(role) ? List.of("default-roles-trustledger")
                : List.of(role, "default-roles-trustledger", "offline_access");
        return jwt()
                .jwt(j -> j.subject("user-" + role).claim("realm_access", Map.of("roles", roles)))
                .authorities(new JwtRoleConverter());
    }
}
