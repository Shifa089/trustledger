package com.trustledger.core.privacy;

import java.util.Objects;
import java.util.UUID;

/**
 * A customer asked for a copy of their data (FR-PR-2). Published in the transaction that stores the request, for the
 * audit trail (FR-A-1). The export itself is driven by the module's internal {@code DataExportRequested}, which stays
 * private because it is stored in the outbox under its own class name.
 */
public record PersonalDataExportRequested(UUID dataRequestId, UUID userId) {

    public PersonalDataExportRequested {
        Objects.requireNonNull(dataRequestId, "dataRequestId");
        Objects.requireNonNull(userId, "userId");
    }
}
