package com.wilton.playground.configuration;

import java.lang.reflect.Type;
import org.hibernate.type.format.AbstractJsonFormatMapper;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Hibernate {@link org.hibernate.type.format.FormatMapper} implementation for Jackson 3.x.
 *
 * <p>Hibernate 7.2's built-in {@code JacksonJsonFormatMapper} relies on Jackson 2.x
 * ({@code com.fasterxml.jackson}), which is not on the classpath since Spring Boot 4.x ships
 * Jackson 3.x ({@code tools.jackson}). This class bridges the gap so that
 * {@code @JdbcTypeCode(SqlTypes.JSON)} columns are serialized/deserialized correctly.
 *
 * @see <a href="https://discourse.hibernate.org/t/missing-formatmapper-for-json-format-with-jackson-3-x-hibernate-7-x/11819">
 *     Hibernate Discourse — Missing FormatMapper for JSON format with Jackson 3.x</a>
 */
public class Jackson3JsonFormatMapper extends AbstractJsonFormatMapper {
    private final ObjectMapper objectMapper;

    public Jackson3JsonFormatMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    @SuppressWarnings("unchecked")
    protected <T> T fromString(CharSequence charSequence, Type type) {
        try {
            return (T) objectMapper.readValue(charSequence.toString(), objectMapper.constructType(type));
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Could not deserialize JSON: " + e.getMessage(), e);
        }
    }

    @Override
    protected <T> String toString(T value, Type type) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Could not serialize to JSON: " + e.getMessage(), e);
        }
    }
}
