-- FR-A-1, ADR 0008: officer actions in risk-aml-service reach the audit trail over Kafka (AmlCaseActionV1), at least
-- once. The event ID is claimed here in the same transaction as the audit row, so a redelivery adds nothing. A table of
-- its own, not a column on audit_events: that table is append-only and its columns are the hashed content.
CREATE TABLE audit.processed_events (
    event_id     uuid         PRIMARY KEY,
    topic        varchar(200) NOT NULL,
    processed_at timestamptz  NOT NULL
);
