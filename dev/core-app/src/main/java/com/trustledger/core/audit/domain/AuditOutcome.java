package com.trustledger.core.audit.domain;

/**
 * How an audited action ended. Stored as {@code after.outcome} by the {@code @Audited} aspect. A domain fact has no
 * outcome field: it is written in the business transaction, so its row exists only because the change committed. The
 * auditor's filter therefore counts every row that is not REJECTED as SUCCEEDED.
 */
public enum AuditOutcome {
    SUCCEEDED,
    /** Refused by a business rule ({@code TrustLedgerException}); nothing changed. */
    REJECTED
}
