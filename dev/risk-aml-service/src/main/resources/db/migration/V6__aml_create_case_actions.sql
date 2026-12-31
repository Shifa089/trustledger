-- FR-A-1 / FR-AML-4: the outbox for AmlCaseActionV1 (ADR 0008). Every officer action on a case (assign, close,
-- escalate, STR download) inserts a row in the same transaction; CaseActionRelay sends pending rows to Kafka after
-- the commit, and core-app adds them to its hash-chained audit trail. The row's id is the message's eventId, so a
-- re-send carries the same one. No officer notes here: they may quote personal data.
CREATE TABLE aml.case_actions (
    id             uuid        PRIMARY KEY,
    case_id        uuid        NOT NULL REFERENCES aml.cases (id),
    wallet_id      uuid        NOT NULL,
    action         varchar(32) NOT NULL,
    -- The officer's Keycloak user ID (the token's sub), as in aml.cases.assigned_to.
    actor_id       uuid        NOT NULL,
    correlation_id varchar(64),
    occurred_at    timestamptz NOT NULL,
    published_at   timestamptz,
    attempts       integer     NOT NULL DEFAULT 0,
    CONSTRAINT ck_case_actions_action
        CHECK (action IN ('ASSIGNED', 'CLOSED_FALSE_POSITIVE', 'ESCALATED', 'STR_DOWNLOADED')),
    CONSTRAINT ck_case_actions_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_case_actions_published_after CHECK (published_at IS NULL OR published_at >= occurred_at)
);

-- The relay's query: oldest pending first. Partial, so it stays as small as the backlog.
CREATE INDEX ix_case_actions_pending ON aml.case_actions (occurred_at) WHERE published_at IS NULL;
CREATE INDEX ix_case_actions_case ON aml.case_actions (case_id);
