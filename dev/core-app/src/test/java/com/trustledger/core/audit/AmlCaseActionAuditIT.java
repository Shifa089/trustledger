package com.trustledger.core.audit;

import static com.trustledger.core.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;

import com.trustledger.core.ApiMockMvc;
import com.trustledger.core.KafkaTestConsumer;
import com.trustledger.core.TestcontainersConfiguration;
import com.trustledger.core.audit.application.AmlCaseActionAuditService;
import com.trustledger.core.audit.application.AuditVerificationService;
import com.trustledger.core.audit.domain.ChainVerification;
import com.trustledger.core.identity.IdentityApi;
import com.trustledger.core.identity.application.TokenIdentity;
import com.trustledger.core.identity.application.UserProvisioningService;
import com.trustledger.events.AmlCaseActionV1;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-A-1, core-app's half, with real Kafka and PostgreSQL: an {@link AmlCaseActionV1} record, shaped as
 * risk-aml-service's relay sends it, becomes one row of the hash chain, whoever the officer is and however often it is
 * delivered. risk-aml-service's half is its {@code CaseActionPublishingIT}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AmlCaseActionAuditIT {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    AmlCaseActionAuditService service;

    @Autowired
    AuditVerificationService verification;

    @Autowired
    UserProvisioningService users;

    @Autowired
    IdentityApi identity;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JsonMapper json;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    KafkaContainer kafka;

    AuditRows rows;

    @BeforeEach
    void setUp() {
        rows = new AuditRows(jdbc, json);
    }

    private static AmlCaseActionV1 event(String action, UUID officer) {
        // An hour ago: the officer acted while core-app was down.
        return new AmlCaseActionV1(UUID.randomUUID(), Instant.now().minus(1, ChronoUnit.HOURS), UUID.randomUUID(),
                UUID.randomUUID(), action, officer);
    }

    @Test
    void anOfficersActionArrivesOverKafkaWithItsOwnTimeActorAndCorrelationId() {
        String subject = ApiMockMvc.newSubject();
        UUID officerId = users.ensureUser(new TokenIdentity(subject, null, "Test Officer"));
        AmlCaseActionV1 event = event("ESCALATED", UUID.fromString(subject));

        send(event, "aml-audit-1");

        eventually(WAIT, () -> assertThat(rows.forEntity(event.caseId())).hasSize(1));
        AuditRows.Row row = rows.single(event.caseId(), "AML_CASE_ESCALATED");
        assertThat(row.event().entityType()).isEqualTo("AML_CASE");
        assertThat(row.event().actorId()).isEqualTo(officerId);
        assertThat(row.event().actorRole()).isEqualTo("COMPLIANCE_OFFICER");
        assertThat(row.event().correlationId()).isEqualTo("aml-audit-1");
        assertThat(row.event().ip()).isNull();
        assertThat(row.event().occurredAt()).isEqualTo(event.occurredAt().truncatedTo(ChronoUnit.MICROS));
        assertThat(row.event().after()).isEqualTo(Map.of("status", "ESCALATED",
                "walletId", event.walletId().toString(), "eventId", event.eventId().toString()));
        // Chained now, not an hour ago.
        assertThat(jdbc.queryForObject("select created_at from audit.audit_events where seq = ?",
                OffsetDateTime.class, row.seq()).toInstant()).isAfter(event.occurredAt().plusSeconds(3000));
        assertThat(verification.verify().status()).isEqualTo(ChainVerification.Status.OK);
    }

    @Test
    void anOfficerWhoNeverUsedCoreAppGetsAUserRow() {
        UUID officer = UUID.randomUUID();
        AmlCaseActionV1 event = event("STR_DOWNLOADED", officer);
        assertThat(identity.findUserId(officer.toString())).isEmpty();

        assertThat(service.record(event, null)).isTrue();

        UUID officerId = identity.findUserId(officer.toString()).orElseThrow();
        assertThat(rows.single(event.caseId(), "STR_REPORT_DOWNLOADED").event().actorId()).isEqualTo(officerId);
    }

    @Test
    void aRedeliveredEventIsRecordedOnce() {
        AmlCaseActionV1 event = event("ASSIGNED", UUID.randomUUID());

        assertThat(service.record(event, null)).isTrue();
        assertThat(service.record(event, null)).isFalse();

        assertThat(rows.forEntity(event.caseId())).hasSize(1);
        rows.assertChainIntact();
    }

    /** The claim and the row commit together: after a rollback the redelivery is recorded. */
    @Test
    void aRolledBackAttemptLeavesNothingAndTheRedeliveryIsRecorded() {
        AmlCaseActionV1 event = event("CLOSED_FALSE_POSITIVE", UUID.randomUUID());

        tx.executeWithoutResult(status -> {
            service.record(event, null);
            status.setRollbackOnly();
        });
        assertThat(rows.forEntity(event.caseId())).isEmpty();

        assertThat(service.record(event, null)).isTrue();
        assertThat(rows.single(event.caseId(), "AML_CASE_CLOSED").event().after())
                .containsEntry("status", "CLOSED_FALSE_POSITIVE");
    }

    @Test
    void anUnknownActionGoesToTheDeadLetterTopicInsteadOfBeingDropped() {
        AmlCaseActionV1 event = event("SOMETHING_NEW", UUID.randomUUID());

        send(event, null);

        try (KafkaTestConsumer consumer = new KafkaTestConsumer(kafka.getBootstrapServers(),
                AmlCaseActionV1.TOPIC + ".DLT")) {
            assertThat(consumer.recordsWithKey(event.walletId().toString(), 1, WAIT)).hasSize(1);
        }
        assertThat(rows.forEntity(event.caseId())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from audit.processed_events where event_id = ?", Long.class,
                event.eventId())).isZero();
    }

    /** As risk-aml-service's relay sends it: JSON, __TypeId__, eventId and correlationId headers, wallet as key. */
    private void send(AmlCaseActionV1 event, String correlationId) {
        ProducerRecord<String, byte[]> record = new ProducerRecord<>(AmlCaseActionV1.TOPIC,
                event.walletId().toString(), JSON.writeValueAsBytes(event));
        record.headers().add("__TypeId__", AmlCaseActionV1.class.getName().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventId", event.eventId().toString().getBytes(StandardCharsets.UTF_8));
        if (correlationId != null) {
            record.headers().add("correlationId", correlationId.getBytes(StandardCharsets.UTF_8));
        }
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.ACKS_CONFIG, "all"), new StringSerializer(), new ByteArraySerializer())) {
            producer.send(record);
        }
    }
}
