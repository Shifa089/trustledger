package com.trustledger.core.audit.application;

import com.trustledger.core.audit.domain.AuditActor;
import com.trustledger.core.audit.domain.AuditContext;
import com.trustledger.core.audit.domain.ProcessedAuditEvents;
import com.trustledger.core.identity.IdentityApi;
import com.trustledger.events.AmlCaseActionV1;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adds an officer's action in risk-aml-service to the hash chain (FR-A-1, ADR 0008). Idempotent: the event ID is claimed
 * in the same transaction as the audit row, so a redelivered event writes nothing.
 * <p>
 * The row's {@code occurred_at} is when the officer acted; {@code created_at} is when it was chained, a moment later.
 * The actor is our user ID for the officer's Keycloak ID. An officer who has only ever used the AML console has no user
 * row yet, so it is created here, exactly as their first request to core-app would.
 */
@Service
public class AmlCaseActionAuditService {

    private static final Logger log = LoggerFactory.getLogger(AmlCaseActionAuditService.class);
    private static final String OFFICER_ROLE = "COMPLIANCE_OFFICER"; // the only role the AML service lets in

    private final ProcessedAuditEvents processed;
    private final IdentityApi identity;
    private final AuditWriter writer;
    private final Clock clock;

    public AmlCaseActionAuditService(ProcessedAuditEvents processed, IdentityApi identity, AuditWriter writer,
            Clock clock) {
        this.processed = processed;
        this.identity = identity;
        this.writer = writer;
        this.clock = clock;
    }

    /**
     * @param correlationId the officer's request, or {@code null}
     * @return {@code false} for a redelivery that was already recorded
     * @throws IllegalArgumentException for an action this version doesn't know; the record ends in the dead-letter
     *                                  topic rather than being silently left out of the trail
     */
    @Transactional
    public boolean record(AmlCaseActionV1 event, String correlationId) {
        var entry = AuditEntries.of(event);
        if (!processed.markProcessed(event.eventId(), AmlCaseActionV1.TOPIC, clock.instant())) {
            log.info("AML case action already recorded event={}", event.eventId());
            return false;
        }
        UUID officerId = identity.ensureUserId(event.actorId().toString());
        writer.write(entry, new AuditContext(new AuditActor(officerId, OFFICER_ROLE), null, correlationId),
                event.occurredAt());
        log.info("AML case action recorded event={} case={} action={}", event.eventId(), event.caseId(),
                event.action());
        return true;
    }
}
