package com.wilton.playground.common.repository;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class DataJpaInfrastructureSmokeTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManager entityManager;

    @Test
    void contextLoads() {
        assertThat(entityManager).isNotNull();
    }

    @Test
    void flywayMigrationsRan() {
        Object result = entityManager
                .createNativeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'game'")
                .getSingleResult();
        assertThat(((Number) result).intValue()).isEqualTo(1);
    }

    @Test
    void postGisExtensionAvailable() {
        Object result =
                entityManager.createNativeQuery("SELECT PostGIS_Version()").getSingleResult();
        assertThat(result.toString()).isNotEmpty();
    }

    @Test
    void pgTrgmExtensionAvailable() {
        Object result = entityManager
                .createNativeQuery("SELECT similarity('test', 'test')")
                .getSingleResult();
        assertThat(result).isNotNull();
    }
}
