package com.trustledger.core.audit.domain;

import java.time.Instant;
import java.util.UUID;

/** Port for {@code audit.processed_events}: the inbox that keeps a redelivered Kafka event out of the chain. */
public interface ProcessedAuditEvents {

    /**
     * Claims the event for this transaction.
     *
     * @return {@code true} the first time; {@code false} if the event was already processed (a redelivery)
     */
    boolean markProcessed(UUID eventId, String topic, Instant processedAt);
}
