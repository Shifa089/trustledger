package com.trustledger.core.audit.infrastructure;

import com.trustledger.core.audit.domain.ProcessedAuditEvents;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Check and claim in one statement ({@code ON CONFLICT DO NOTHING}), in the caller's transaction. */
@Repository
class JdbcProcessedAuditEvents implements ProcessedAuditEvents {

    private final JdbcClient jdbc;

    JdbcProcessedAuditEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean markProcessed(UUID eventId, String topic, Instant processedAt) {
        return jdbc.sql("""
                        INSERT INTO audit.processed_events (event_id, topic, processed_at)
                        VALUES (:eventId, :topic, :processedAt)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("eventId", eventId)
                .param("topic", topic)
                .param("processedAt", Timestamp.from(processedAt))
                .update() == 1;
    }
}
