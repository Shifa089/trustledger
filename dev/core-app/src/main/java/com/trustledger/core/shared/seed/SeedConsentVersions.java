package com.trustledger.core.shared.seed;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The policy versions the seeded users accept: the same {@code trustledger.identity.policy-versions} the identity module
 * enforces, read here again because {@code shared} depends on no module. Only the required purposes are seeded.
 */
@ConfigurationProperties("trustledger.identity")
public record SeedConsentVersions(Map<String, String> policyVersions) {

    private static final List<String> REQUIRED = List.of("TERMS", "PRIVACY");

    public SeedConsentVersions {
        Map<String, String> versions = new LinkedHashMap<>();
        if (policyVersions != null) {
            policyVersions.forEach((purpose, version) -> versions.put(purpose.toUpperCase(Locale.ROOT), version));
        }
        versions.keySet().retainAll(REQUIRED);
        if (!versions.keySet().containsAll(REQUIRED)) {
            throw new IllegalArgumentException("trustledger.identity.policy-versions needs " + REQUIRED);
        }
        policyVersions = Map.copyOf(versions);
    }
}
