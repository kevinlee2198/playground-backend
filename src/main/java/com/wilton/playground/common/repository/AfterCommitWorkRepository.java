package com.wilton.playground.common.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The stored rows of Spring Modulith's event publications, for what its own registry cannot do. */
@Repository
public class AfterCommitWorkRepository {

    private final JdbcTemplate jdbcTemplate;

    @Autowired
    public AfterCommitWorkRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<String> findEventTypes() {
        return jdbcTemplate.queryForList("select distinct event_type from event_publication", String.class);
    }

    public void giveUp(UUID publicationId, int attempts) {
        jdbcTemplate.update(
                "update event_publication set completion_attempts = ? where id = ?", attempts, publicationId);
    }

    /**
     * Also gives the rows an event type that exists: Hibernate maps the column to a class, and one row that names none
     * fails every read of the table. The listener's id still names the lost type.
     */
    public void giveUpAll(String lostEventType, int attempts) {
        jdbcTemplate.update(
                "update event_publication set status = 'FAILED', completion_attempts = ?, event_type = ?"
                        + " where event_type = ?",
                attempts,
                Object.class.getName(),
                lostEventType);
    }
}
