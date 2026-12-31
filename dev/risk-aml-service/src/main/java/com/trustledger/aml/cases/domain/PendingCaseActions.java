package com.trustledger.aml.cases.domain;

import com.trustledger.events.AmlCaseActionV1;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The relay's view of the case-action outbox (ADR 0008): claim a batch of unsent actions, then mark each one sent or
 * failed. Must run inside a transaction: the claim is a row lock held until commit.
 */
public interface PendingCaseActions {

    /** Locks up to {@code limit} unsent actions, oldest first, with {@code FOR UPDATE SKIP LOCKED}. */
    List<Pending> claim(int limit);

    void markPublished(UUID id, Instant publishedAt);

    void markFailed(UUID id);

    /** One claimed action: the contract to send and the correlation ID for its header. */
    record Pending(AmlCaseActionV1 event, String correlationId, int attempts) {
    }
}
