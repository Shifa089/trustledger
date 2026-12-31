package com.trustledger.aml.cases.domain;

import com.trustledger.events.AmlCaseActionV1;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hibernate.annotations.UuidGenerator;

/**
 * "This officer did this to this case", written in the same transaction as the action (the outbox, ADR 0008).
 * {@code CaseActionRelay} sends it as {@link AmlCaseActionV1} after the commit, so core-app's audit trail also covers
 * the AML console (FR-A-1). The ID is the message's {@code eventId}, fixed once.
 * <p>
 * Separate from {@link CaseEvent}, which says whether a case is open and is never sent for an assignment or a report
 * download. JPA only inserts and reads; the relay sets {@code published_at} and {@code attempts} with plain SQL.
 */
@Entity
@Table(name = "case_actions", schema = "aml")
public class CaseAction {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "case_id", nullable = false, updatable = false)
    private UUID caseId;

    @Column(name = "wallet_id", nullable = false, updatable = false)
    private UUID walletId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 32)
    private CaseActionType action;

    @Column(name = "actor_id", nullable = false, updatable = false)
    private UUID actorId;

    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected CaseAction() {
        // JPA
    }

    private CaseAction(AmlCase amlCase, CaseActionType action, UUID actorId, String correlationId, Instant now) {
        Objects.requireNonNull(amlCase, "amlCase");
        this.caseId = Objects.requireNonNull(amlCase.getId(), "case must be saved first");
        this.walletId = amlCase.getWalletId();
        this.action = Objects.requireNonNull(action, "action");
        this.actorId = Objects.requireNonNull(actorId, "actorId");
        // Comes from a request header: kept only if it is a plain token.
        this.correlationId = correlationId != null && SAFE_ID.matcher(correlationId).matches() ? correlationId : null;
        this.occurredAt = Objects.requireNonNull(now, "now");
    }

    public static CaseAction of(AmlCase amlCase, CaseActionType action, UUID actorId, String correlationId,
            Instant now) {
        return new CaseAction(amlCase, action, actorId, correlationId, now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCaseId() {
        return caseId;
    }

    public UUID getWalletId() {
        return walletId;
    }

    public CaseActionType getAction() {
        return action;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
