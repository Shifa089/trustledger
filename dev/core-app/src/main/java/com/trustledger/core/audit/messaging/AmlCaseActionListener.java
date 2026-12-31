package com.trustledger.core.audit.messaging;

import com.trustledger.core.audit.application.AmlCaseActionAuditService;
import com.trustledger.core.shared.web.CorrelationIdFilter;
import com.trustledger.events.AmlCaseActionV1;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka adapter: officer actions from risk-aml-service into the audit trail. No logic here; failures propagate to the
 * container's error handler (retries, then {@code <topic>.DLT}, see {@code KafkaConsumerConfig}). The listener ID is
 * also its consumer group, so auditing keeps its own offsets and never competes with another module's listener.
 */
@Component
class AmlCaseActionListener {

    static final String CORRELATION_ID_HEADER = "correlationId";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final AmlCaseActionAuditService audit;

    AmlCaseActionListener(AmlCaseActionAuditService audit) {
        this.audit = audit;
    }

    /** {@code void}: a listener that returns a value is a request/reply listener to Spring Kafka. */
    @KafkaListener(id = "core-audit-aml-case-action", topics = AmlCaseActionV1.TOPIC)
    void onCaseAction(ConsumerRecord<String, AmlCaseActionV1> record) {
        String correlationId = correlationId(record);
        if (correlationId == null) {
            audit.record(record.value(), null);
            return;
        }
        try (MDC.MDCCloseable ignored = MDC.putCloseable(CorrelationIdFilter.MDC_KEY, correlationId)) {
            audit.record(record.value(), correlationId);
        }
    }

    /** The header's value if it is a plain token, otherwise {@code null}: it comes from another system. */
    static String correlationId(ConsumerRecord<?, ?> record) {
        Header header = record.headers().lastHeader(CORRELATION_ID_HEADER);
        if (header == null || header.value() == null) {
            return null;
        }
        String value = new String(header.value(), StandardCharsets.UTF_8);
        return SAFE_ID.matcher(value).matches() ? value : null;
    }
}
