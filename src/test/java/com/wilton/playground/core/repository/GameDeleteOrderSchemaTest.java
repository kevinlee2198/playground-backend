package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class GameDeleteOrderSchemaTest extends AbstractDataJpaTest {

    private static final String LAST_TABLE_A_GAME_DELETE_REACHES = """
            SELECT c.conrelid::regclass::text
            FROM pg_trigger t JOIN pg_constraint c ON c.oid = t.tgconstraint
            WHERE c.contype = 'f' AND c.confrelid = 'game'::regclass
              AND t.tgrelid = 'game'::regclass AND (t.tgtype & 8) <> 0
            ORDER BY t.tgname COLLATE "C" DESC LIMIT 1
            """;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void deletingAGame_locksItsRevisionAfterItsOtherChildRows() {
        assertThat(jdbc.queryForObject(LAST_TABLE_A_GAME_DELETE_REACHES, String.class))
                .as("the table that references game and was created last; create new ones above game_revision")
                .isEqualTo("game_revision");
    }
}
