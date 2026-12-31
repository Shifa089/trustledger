package com.trustledger.core;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.trustledger.core.identity.application.ConsentService;
import com.trustledger.core.identity.domain.ConsentChoice;
import com.trustledger.core.identity.domain.ConsentPurpose;
import com.trustledger.core.shared.seed.SeedConsentVersions;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Test support: the consent every customer needs before minimum KYC (FR-ID-3). The one place that knows how. */
public final class TestConsents {

    /** The version in application.yml ({@code trustledger.identity.policy-versions}). */
    public static final String VERSION = "2026-11-01";

    /** The same versions for the seeders. */
    public static final SeedConsentVersions SEED = new SeedConsentVersions(
            Map.of("TERMS", VERSION, "PRIVACY", VERSION));

    private TestConsents() {
    }

    /** Over HTTP, as the web app does it: accepts TERMS and PRIVACY for this token subject. */
    public static void accept(MockMvc mvc, String subject) throws Exception {
        mvc.perform(post("/api/v1/me/consents").with(ApiMockMvc.customer(subject))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"consents":[{"purpose":"TERMS","policyVersion":"%s","granted":true},
                                     {"purpose":"PRIVACY","policyVersion":"%s","granted":true}]}"""
                        .formatted(VERSION, VERSION)))
                .andExpect(status().isCreated());
    }

    /** Without HTTP, for tests that call the application services directly. */
    public static void accept(ConsentService consents, UUID userId) {
        consents.record(userId, List.of(new ConsentChoice(ConsentPurpose.TERMS, VERSION, true),
                new ConsentChoice(ConsentPurpose.PRIVACY, VERSION, true)), null);
    }
}
