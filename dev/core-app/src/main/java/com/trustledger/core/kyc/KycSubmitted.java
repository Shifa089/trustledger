package com.trustledger.core.kyc;

import java.util.Objects;
import java.util.UUID;

/**
 * A customer submitted a KYC case, MIN or FULL (FR-KYC-1/2). Published in the same transaction for the audit trail
 * (FR-A-1). Carries IDs only, no personal data.
 */
public record KycSubmitted(UUID caseId, UUID userId, KycLevel level) {

    public KycSubmitted {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(level, "level");
    }
}
