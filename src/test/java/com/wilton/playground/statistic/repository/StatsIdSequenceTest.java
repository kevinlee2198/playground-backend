package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.StatSheets;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.PooledOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class StatsIdSequenceTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @EnumSource
    void everyStatsTable_drawsItsIds_fromItsOwnSequence(StatCategory category) {
        SequenceStyleGenerator generator = idGenerator(StatSheets.entityOf(category));
        String sequence = generator
                .getDatabaseStructure()
                .getPhysicalName()
                .getObjectName()
                .getText();

        assertThat(generator.getOptimizer()).isInstanceOf(PooledOptimizer.class);
        assertThat(sequence).isEqualTo(StatSheets.tableOf(category) + "_seq");
        assertThat(incrementOf(sequence)).isEqualTo(50);
    }

    private SequenceStyleGenerator idGenerator(Class<?> entity) {
        return (SequenceStyleGenerator) entityManagerFactory
                .unwrap(SessionFactoryImplementor.class)
                .getMappingMetamodel()
                .getEntityDescriptor(entity)
                .getGenerator();
    }

    private long incrementOf(String sequence) {
        return jdbc.queryForObject(
                "SELECT increment_by FROM pg_sequences WHERE sequencename = ?", Long.class, sequence);
    }
}
