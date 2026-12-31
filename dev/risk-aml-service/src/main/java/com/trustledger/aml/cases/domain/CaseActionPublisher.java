package com.trustledger.aml.cases.domain;

import com.trustledger.events.AmlCaseActionV1;

/** Sends one case action to core-app. Port; the Kafka adapter lives in {@code cases.messaging}. */
public interface CaseActionPublisher {

    /**
     * Sends and waits for the broker's acknowledgement.
     *
     * @param correlationId may be {@code null}
     * @throws RuntimeException if the broker did not acknowledge in time; the event stays pending
     */
    void publish(AmlCaseActionV1 event, String correlationId);
}
