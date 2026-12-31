package com.trustledger.core.kyc;

import java.util.Objects;
import java.util.UUID;

/**
 * A compliance officer opened the customer's name, date of birth and PAN in clear while reviewing a case (FR-KYC-3).
 * Published in the reading transaction, so the audit row (FR-A-1) is written before the values leave the service: no
 * row, no reveal. Carries IDs only, never the values.
 */
public record KycIdentityRevealed(UUID caseId, UUID userId) {

    public KycIdentityRevealed {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(userId, "userId");
    }
}
