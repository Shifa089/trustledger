package com.trustledger.aml.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.trustledger.aml.KafkaTestClient;
import com.trustledger.aml.TestcontainersConfiguration;
import com.trustledger.aml.cases.application.AmlCaseService;
import com.trustledger.aml.cases.domain.CaseAction;
import com.trustledger.aml.cases.domain.CaseActionRepository;
import com.trustledger.aml.cases.domain.CaseActionType;
import com.trustledger.aml.facts.application.TransactionFactRecorder;
import com.trustledger.aml.shared.TrustLedgerException;
import com.trustledger.events.AmlCaseActionV1;
import com.trustledger.events.TransferCompletedV1;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-A-1 (the AML side): every completed officer action on a case reaches Kafka as {@link AmlCaseActionV1} through the
 * outbox ({@code aml.case_actions}); core-app's side is {@code AmlCaseActionAuditIT} there. Never the officer's notes,
 * and nothing for an action that was refused or rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CaseActionPublishingIT {

    private static final long ONE_LAKH = 10_000_000; // R3, MEDIUM: opens a case, requests no freeze
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Duration SETTLE = Duration.ofSeconds(2);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    TransactionFactRecorder recorder;

    @Autowired
    AmlCaseService cases;

    @Autowired
    CaseActionRepository actions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    KafkaContainer kafka;

    private final UUID officer = UUID.randomUUID();
    private UUID wallet;
    private UUID caseId;

    @BeforeEach
    void openCase() {
        wallet = UUID.randomUUID();
        recorder.record(new TransferCompletedV1(UUID.randomUUID(), Instant.now(), wallet, UUID.randomUUID(),
                UUID.randomUUID(), ONE_LAKH, "INR"));
        caseId = jdbc.sql("SELECT id FROM aml.cases WHERE wallet_id = :w").param("w", wallet)
                .query(UUID.class).single();
    }

    private List<CaseActionType> recorded() {
        return actions.findByCaseIdOrderByOccurredAtAscIdAsc(caseId).stream().map(CaseAction::getAction).toList();
    }

    @Test
    void assignEscalateAndTheStrDownloadArePublishedInOrderWithTheOfficer() {
        try (MDC.MDCCloseable ignored = MDC.putCloseable("correlationId", "aml-action-1")) {
            cases.assign(caseId, officer, null);
        }
        cases.escalate(caseId, officer, "Known mule account; seen before.");
        cases.strReport(caseId, officer);

        try (KafkaTestClient client = new KafkaTestClient(kafka)) {
            List<ConsumerRecord<String, byte[]>> records = client.readByKey(AmlCaseActionV1.TOPIC,
                    wallet.toString(), TIMEOUT, SETTLE);
            List<AmlCaseActionV1> events = records.stream()
                    .map(r -> JSON.readValue(r.value(), AmlCaseActionV1.class)).toList();

            assertThat(events).extracting(AmlCaseActionV1::action)
                    .containsExactly("ASSIGNED", "ESCALATED", "STR_DOWNLOADED");
            assertThat(events).allSatisfy(event -> {
                assertThat(event.caseId()).isEqualTo(caseId);
                assertThat(event.actorId()).isEqualTo(officer);
            });
            assertThat(KafkaTestClient.header(records.get(0), "correlationId")).isEqualTo("aml-action-1");
            assertThat(KafkaTestClient.header(records.get(0), "eventId"))
                    .isEqualTo(events.get(0).eventId().toString());
            assertThat(records).allSatisfy(r -> assertThat(new String(r.value())).doesNotContain("mule"));
        }
        assertThat(jdbc.sql("SELECT count(*) FROM aml.case_actions WHERE case_id = :c AND published_at IS NOT NULL")
                .param("c", caseId).query(Long.class).single()).isEqualTo(3);
    }

    @Test
    void closingAsAFalsePositiveIsRecorded() {
        cases.assign(caseId, officer, null);
        cases.closeAsFalsePositive(caseId, officer, "Employer bonus.");

        assertThat(recorded()).containsExactly(CaseActionType.ASSIGNED, CaseActionType.CLOSED_FALSE_POSITIVE);
    }

    @Test
    void theActorIsTheCallerNotTheAssignee() {
        cases.assign(caseId, officer, UUID.randomUUID());

        assertThat(actions.findByCaseIdOrderByOccurredAtAscIdAsc(caseId)).singleElement()
                .satisfies(action -> assertThat(action.getActorId()).isEqualTo(officer));
    }

    @Test
    void aRefusedActionRecordsNothing() {
        assertThatThrownBy(() -> cases.escalate(caseId, officer, "Not assigned yet."))
                .isInstanceOf(TrustLedgerException.class);
        assertThatThrownBy(() -> cases.strReport(caseId, officer)).isInstanceOf(TrustLedgerException.class);

        assertThat(recorded()).isEmpty();
    }

    @Test
    void aRolledBackActionRecordsNothing() {
        tx.executeWithoutResult(status -> {
            cases.assign(caseId, officer, null);
            status.setRollbackOnly();
        });

        assertThat(recorded()).isEmpty();
    }
}
