package com.trustledger.core.identity;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A user recorded one or more consent decisions (FR-ID-3). Published in the same transaction for the audit trail
 * (FR-A-1). Holds what was decided for which policy version; the IP address stays in {@code identity.consents}.
 */
public record ConsentRecorded(UUID userId, List<Decision> decisions) {

    /** @param purpose the consent purpose's name, such as {@code TERMS} */
    public record Decision(String purpose, String policyVersion, boolean granted) {

        public Decision {
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(policyVersion, "policyVersion");
        }
    }

    public ConsentRecorded {
        Objects.requireNonNull(userId, "userId");
        decisions = List.copyOf(decisions);
    }
}
