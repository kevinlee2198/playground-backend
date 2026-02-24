package com.wilton.playground.configuration;

import org.hibernate.cfg.MappingSettings;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import tools.jackson.databind.ObjectMapper;

/**
 * Registers a {@link Jackson3JsonFormatMapper} with Hibernate so that {@code @JdbcTypeCode(SqlTypes.JSON)}
 * entity fields are correctly mapped to PostgreSQL {@code jsonb} columns using Jackson 3.x.
 */
@Configuration
@EnableJpaAuditing
public class JpaConfiguration {
    @Bean
    HibernatePropertiesCustomizer jsonFormatMapperCustomizer(ObjectMapper objectMapper) {
        return properties ->
                properties.put(MappingSettings.JSON_FORMAT_MAPPER, new Jackson3JsonFormatMapper(objectMapper));
    }
}
