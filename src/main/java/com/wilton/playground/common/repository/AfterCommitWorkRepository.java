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

    /**
     * Also gives the row an event type that fits any stored text: the library reads the event of every row again when
     * the server stops, and the failure would write the text to the log.
     */
    public void giveUp(UUID publicationId, int attempts) {
        jdbcTemplate.update(
                "update event_publication set completion_attempts = ?, event_type = ? where id = ?",
                attempts,
                Object.class.getName(),
                publicationId);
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
