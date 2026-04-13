package com.wilton.playground.common.repository;

import com.wilton.playground.common.test.TestConstants;
import java.util.Optional;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for all {@link DataJpaTest @DataJpaTest} integration tests.
 *
 * <p>The PostGIS container is started once per JVM via a static initializer rather than using
 * {@code @Testcontainers} and {@code @Container}. The {@code @Container} approach ties container
 * lifecycle management to each test class, which prevents Spring from caching the application
 * context across subclasses. This caused each of the 6+ test classes to create its own Spring
 * context and re-run Flyway migrations, inflating the test suite from ~20 seconds to 5+ minutes.
 * Starting the container eagerly in a static block allows all subclasses to share a single cached
 * context.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnableJpaAuditing
@Import(AbstractDataJpaTest.TestAuditingConfiguration.class)
public abstract class AbstractDataJpaTest {

    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));

    static {
        postgres.start();
    }

    @TestConfiguration
    static class TestAuditingConfiguration {
        @Bean
        public AuditorAware<Long> auditorAware() {
            return () -> Optional.of(TestConstants.TEST_AUDITOR_ID);
        }
    }
}
