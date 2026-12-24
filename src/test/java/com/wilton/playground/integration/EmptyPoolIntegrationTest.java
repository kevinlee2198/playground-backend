package com.wilton.playground.integration;

import com.wilton.playground.core.repository.GameRepository;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
        properties = {"spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=1000"
        })
class EmptyPoolIntegrationTest extends AbstractErrorIntegrationTest {

    @Autowired
    private DataSource pool;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void aTransactionThatFindsNoConnection_isUnavailable() throws SQLException {
        assertUnavailableWithAnEmptyPool(gameRepository::count);
    }

    @Test
    void aStatementThatFindsNoConnection_isUnavailable() throws SQLException {
        assertUnavailableWithAnEmptyPool(() ->
                entityManager.createNativeQuery("select count(*) from game").getSingleResult());
    }

    private void assertUnavailableWithAnEmptyPool(Runnable step) throws SQLException {
        try (Connection _ = pool.getConnection();
                Connection _ = pool.getConnection()) {
            assertUnavailable(step);
        }
    }
}
