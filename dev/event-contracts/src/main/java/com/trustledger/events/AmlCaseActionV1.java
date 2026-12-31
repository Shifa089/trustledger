package com.trustledger.events;

import java.time.Instant;
import java.util.UUID;

/**
 * A compliance officer acted on an AML case (FR-AML-4). Produced by risk-aml-service from its outbox, consumed by
 * core-app's audit module, which adds it to the hash-chained audit trail (FR-A-1, ADR 0008): the trail lives in one
 * place, whichever service the officer used.
 * <p>
 * Only who did what to which case: never the officer's notes, which may quote personal data. The correlation ID of the
 * officer's request travels in the {@code correlationId} header, like in every contract. Only completed actions are
 * sent; a refused attempt changes nothing and sends nothing.
 *
 * @param eventId    unique per action and stable across re-sends (consumers de-duplicate on it)
 * @param occurredAt when the officer acted (UTC)
 * @param walletId   the case's wallet; the message key, so one wallet's actions stay in order
 * @param caseId     the AML case
 * @param action     {@code "ASSIGNED"}, {@code "CLOSED_FALSE_POSITIVE"}, {@code "ESCALATED"} or
 *                   {@code "STR_DOWNLOADED"}. A string, not an enum, so an unknown value still reads and the consumer
 *                   decides what to do with it
 * @param actorId    the officer's Keycloak user ID (the token's {@code sub}); core-app maps it to its own user ID
 */
public record AmlCaseActionV1(UUID eventId, Instant occurredAt, UUID walletId, UUID caseId, String action,
        UUID actorId) {

    public static final String TOPIC = "trustledger.aml.case-action.v1";

    public AmlCaseActionV1 {
        Checks.required(eventId, "eventId");
        Checks.required(occurredAt, "occurredAt");
        Checks.required(walletId, "walletId");
        Checks.required(caseId, "caseId");
        Checks.notBlank(action, "action");
        Checks.required(actorId, "actorId");
    }
}
