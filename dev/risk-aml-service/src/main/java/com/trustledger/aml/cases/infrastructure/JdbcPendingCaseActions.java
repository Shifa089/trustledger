package com.trustledger.aml.cases.infrastructure;

import com.trustledger.aml.cases.domain.PendingCaseActions;
import com.trustledger.events.AmlCaseActionV1;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link PendingCaseActions} in plain SQL: JPA has no {@code SKIP LOCKED}. Joins the caller's transaction. */
@Repository
class JdbcPendingCaseActions implements PendingCaseActions {

    private final JdbcClient jdbc;

    JdbcPendingCaseActions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Pending> claim(int limit) {
        return jdbc.sql("""
                        SELECT id, occurred_at, wallet_id, case_id, action, actor_id, correlation_id, attempts
                        FROM aml.case_actions
                        WHERE published_at IS NULL
                        ORDER BY occurred_at, id
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("limit", limit)
                .query((rs, row) -> new Pending(
                        new AmlCaseActionV1(
                                rs.getObject("id", UUID.class),
                                rs.getTimestamp("occurred_at").toInstant(),
                                rs.getObject("wallet_id", UUID.class),
                                rs.getObject("case_id", UUID.class),
                                rs.getString("action"),
                                rs.getObject("actor_id", UUID.class)),
                        rs.getString("correlation_id"),
                        rs.getInt("attempts")))
                .list();
    }

    @Override
    public void markPublished(UUID id, Instant publishedAt) {
        jdbc.sql("""
                        UPDATE aml.case_actions
                        SET published_at = :publishedAt, attempts = attempts + 1
                        WHERE id = :id AND published_at IS NULL
                        """)
                .param("publishedAt", Timestamp.from(publishedAt))
                .param("id", id)
                .update();
    }

    @Override
    public void markFailed(UUID id) {
        jdbc.sql("UPDATE aml.case_actions SET attempts = attempts + 1 WHERE id = :id AND published_at IS NULL")
                .param("id", id)
                .update();
    }
}
