package com.wilton.playground.report.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class ReportListIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void preferIndexes() {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");
    }

    @Test
    void theDecisions_areReadInOrderFromTheIndex() {
        assertThat(plan("SELECT * FROM report_action ORDER BY created_date DESC, id DESC LIMIT 21"))
                .anyMatch(line -> line.contains("Index Scan using report_action_newest_idx"))
                .noneMatch(line -> line.contains("Sort"));
    }

    @Test
    void theWaitingReports_areFoundWithoutReadingTheDecidedOnes() {
        assertThat(plan("SELECT case_id, min(created_date) FROM report WHERE action_id IS NULL GROUP BY case_id"))
                .anyMatch(line -> line.contains("Index Scan using report_waiting_idx"));
    }

    private List<String> plan(String sql) {
        return jdbc.queryForList("EXPLAIN (COSTS OFF) " + sql, String.class);
    }
}
