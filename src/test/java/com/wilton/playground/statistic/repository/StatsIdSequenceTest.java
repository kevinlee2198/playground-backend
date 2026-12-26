package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import java.util.List;
import java.util.Map;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.PooledOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class StatsIdSequenceTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyStatsTable_drawsRisingIds_fromItsOwnSequence_notCachedPerConnection() {
        assertThat(statsEntities()).isNotEmpty().allSatisfy(entity -> {
            SequenceStyleGenerator generator = idGenerator(entity);
            String sequence = generator
                    .getDatabaseStructure()
                    .getPhysicalName()
                    .getObjectName()
                    .getText();

            assertThat(generator.getOptimizer()).isInstanceOf(PooledOptimizer.class);
            assertThat(sequence).isEqualTo(tableName(entity) + "_seq");
            assertThat(settings(sequence)).isEqualTo(Map.of("increment_by", 50L, "cache_size", 1L));
        });
    }

    private List<? extends Class<?>> statsEntities() {
        return entityManagerFactory.getMetamodel().getEntities().stream()
                .map(EntityType::getJavaType)
                .filter(AbstractStatistic.class::isAssignableFrom)
                .toList();
    }

    private SequenceStyleGenerator idGenerator(Class<?> entity) {
        return (SequenceStyleGenerator) entityManagerFactory
                .unwrap(SessionFactoryImplementor.class)
                .getMappingMetamodel()
                .getEntityDescriptor(entity)
                .getGenerator();
    }

    private static String tableName(Class<?> entity) {
        return entity.getAnnotation(Table.class).name();
    }

    private Map<String, Object> settings(String sequence) {
        return jdbc.queryForMap("SELECT increment_by, cache_size FROM pg_sequences WHERE sequencename = ?", sequence);
    }
}
